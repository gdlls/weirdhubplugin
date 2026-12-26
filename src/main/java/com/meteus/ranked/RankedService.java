package com.meteus.ranked;

import com.meteus.data.Database;
import com.meteus.game.DuelSettings;
import com.meteus.game.FFAManager;
import com.meteus.game.FightSession;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 랭크전 서비스: 큐/매칭, 경기 판정, 저장, 티어 기준선 보정, 좌석 갱신.
 *
 * <ul>
 *   <li><b>레이팅</b>: 종목별 Glicko-2 ({@link Glicko2}), Bo3 점수차 배율, 비활동 RD 증가</li>
 *   <li><b>티어</b>: 매일 보정되는 기준선 + 강등 버퍼 + 좌석제 ({@link TierPolicy}, {@link TierCalibrator}, {@link SeatTable})</li>
 *   <li><b>종합</b>: 공식 종목 판수 가중평균 + 같은 규칙의 종합 티어 ({@link OverallRating})</li>
 *   <li><b>어뷰징</b>: 같은 상대 반복 대전 감쇄, 비정상 경기 승자 미반영, 시작 전 이탈 큐 잠금</li>
 * </ul>
 */
public final class RankedService {

    public static final String SCOPE_POOLED = "POOLED";
    public static final String SCOPE_OVERALL = "OVERALL";
    private static final long DAY_MS = 86_400_000L;
    private static final long SEAT_BROADCAST_COOLDOWN_MS = 5 * 60_000L;

    /** 리더보드 한 줄. */
    public record LeaderRow(UUID uuid, String name, TierPolicy.TierView view, int wins, int losses) {}

    /** 티어표: 범위(종목/종합)별 기준선과 활성 인원 분포. */
    public record Distribution(String scope, double[] thresholds, Map<Tier, Integer> counts, int total) {}

    private record PairKey(UUID a, UUID b) {
        static PairKey of(UUID x, UUID y) {
            return x.compareTo(y) < 0 ? new PairKey(x, y) : new PairKey(y, x);
        }
    }

    private final Plugin plugin;
    private final KitRegistry kitRegistry;
    private final RankedRepository repo;
    private final RankedNotifier notifier = new RankedNotifier();
    private volatile RankedConfig config;
    private FFAManager ffaManager;

    private final Map<UUID, RankedData> cache = new ConcurrentHashMap<>();
    private final List<UUID> queue = new CopyOnWriteArrayList<>();
    private final Map<UUID, Long> queueJoinTimes = new ConcurrentHashMap<>();
    private final Map<UUID, String> queueKits = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> activeRankedMatches = new ConcurrentHashMap<>();
    private final Map<UUID, String> activeRankedKits = new ConcurrentHashMap<>();
    private final Map<UUID, Long> matchStartTimes = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> lastOpponents = new ConcurrentHashMap<>();
    private final Map<PairKey, Deque<Long>> pairHistory = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Long>> dodgeHistory = new ConcurrentHashMap<>();
    private final Map<UUID, Long> queueLockedUntil = new ConcurrentHashMap<>();

    /**
     * 테스트 전용. null 이면 {@link #inPartyBattle(Player)} 가 파티 전투 서비스에 직접 물어본다.
     * 운영 코드는 이 값을 넣지 않는다.
     */
    public static volatile java.util.function.Predicate<Player> partyBattleOverride;

    /** 범위(종목명/POOLED/OVERALL) → 기준선 6개. 통째로 교체하는 불변 맵. */
    private volatile Map<String, double[]> thresholds = Map.of();
    private volatile Map<String, SeatTable> kitSeats = Map.of();
    private volatile SeatTable overallSeats = SeatTable.EMPTY;
    private volatile boolean seatsInitialized = false;
    private final Map<String, Long> seatBroadcastAt = new ConcurrentHashMap<>();
    private final AtomicBoolean seatRefreshQueued = new AtomicBoolean(false);
    /** 진행 중인 갱신 뒤에 한 번 더 돌릴 요청. 갱신 중에 들어온 최신 요청을 버리지 않는다. */
    private final AtomicBoolean seatRefreshAgain = new AtomicBoolean(false);
    /**
     * 좌석 갱신 실행기. 운영에서는 null 이라 {@link #io} 를 쓴다.
     * 테스트가 갱신 도중 재요청을 고정할 때만 넣는다.
     */
    public static volatile java.util.concurrent.Executor seatRefreshRunner;
    private volatile LocalDate lastCalibrationDate;
    /** 보정 1회만 큐에 넣기 위한 가드. DB가 느려 1분 틱보다 오래 걸려도 중복 실행하지 않는다. */
    private final java.util.concurrent.atomic.AtomicBoolean calibrationRunning = new java.util.concurrent.atomic.AtomicBoolean();

    /** 랭크 DB 작업 전용 단일 스레드: 저장 순서 보장 + SQLite 쓰기 경합 방지. */
    // Keep persistence ordered while bounding queued references. Caller-runs applies backpressure
    // only after the 1,024-entry queue fills instead of allowing a slow SQLite file to grow memory.
    private final ExecutorService io = new java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS, new java.util.concurrent.ArrayBlockingQueue<>(1024), r -> {
                Thread t = new Thread(r, "Meteus-RankedIO");
                t.setDaemon(true);
                return t;
            }, (task, pool) -> {
                // CallerRunsPolicy silently discards work after shutdown, leaving
                // supplyAsync futures (and calibration guards) pending forever.
                if (pool.isShutdown() || task instanceof QueryTask) {
                    throw new java.util.concurrent.RejectedExecutionException("Ranked IO is unavailable");
                }
                task.run();
            });
    /** UUID별 저장 체인 — 퇴장 저장이 끝나기 전 재접속 로드가 구버전을 읽는 레이스 방지. */
    private final Map<UUID, CompletableFuture<Void>> pendingSaves = new ConcurrentHashMap<>();
    /** 캐시에서 빠졌지만 아직 DB에 반영되지 않은 퇴장 스냅샷. 실패한 저장도 여기 남긴다. */
    private final Map<UUID, RankedData> detachedDirty = new ConcurrentHashMap<>();
    /** chain/save 가 올릴 때마다 증가. 읽기 도중 퇴장 저장이 생기면 그 스냅샷은 버린다. */
    private final Map<UUID, Long> saveEpoch = new ConcurrentHashMap<>();
    private final Map<UUID, Object> publishGates = new ConcurrentHashMap<>();
    private final AtomicLong loadSeq = new AtomicLong();
    private final Map<UUID, Long> activeLoads = new ConcurrentHashMap<>();
    /**
     * DB 읽기가 끝난 뒤, 캐시에 반영하기 전에 실행된다. 운영 경로는 null.
     * 테스트가 그 사이에 unload 가 캐시를 지우고 저장을 예약하는 창을 연다.
     */
    public static volatile Runnable beforeRankedPublish;
    /** DB 로드 실패 UUID — 실패한 기본값이 실제 행을 덮어쓰지 못하게 저장을 차단한다. */
    private final Set<UUID> loadFailures = ConcurrentHashMap.newKeySet();
    private volatile boolean shuttingDown;

    private BukkitTask queueMatcherTask;
    private BukkitTask autoSaverTask;
    private BukkitTask maintenanceTask;

    public RankedService(Plugin plugin, Database database, KitRegistry kitRegistry) {
        this.plugin = plugin;
        this.kitRegistry = kitRegistry;
        this.repo = new RankedRepository(database, plugin.getLogger());
        this.config = new RankedConfig(plugin.getConfig().getConfigurationSection("ranked"), plugin.getLogger());
    }

    public void setFfaManager(FFAManager ffaManager) {
        this.ffaManager = ffaManager;
    }

    public RankedConfig config() { return config; }

    // ==================== lifecycle ====================

    public void init() {
        try {
            if (repo.createSchema()) {
                int legacy = repo.legacyRowCount();
                plugin.getLogger().info("[Ranked] 새 레이팅 시스템(v" + RankedRepository.SCHEMA_VERSION
                        + ") 초기화 완료 — 모든 유저가 배치부터 시작합니다."
                        + (legacy >= 0 ? " 구버전 player_ranked " + legacy + "행은 백업으로 보존합니다." : ""));
            }
            String last = repo.meta("last_calibration");
            if (last != null) lastCalibrationDate = LocalDate.parse(last);
        } catch (Exception e) {
            plugin.getLogger().severe("[Ranked] 랭크 테이블 준비 실패: " + e.getMessage());
        }
        try {
            thresholds = Map.copyOf(repo.loadThresholds());
        } catch (Exception e) {
            plugin.getLogger().warning("[Ranked] 저장된 티어 기준선 로드 실패, 기본값 사용: " + e.getMessage());
        }
        io.execute(this::preloadPairHistory);
        queueMatcherTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickQueue, 20L, 20L);
        autoSaverTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            if (shuttingDown) return;
            for (RankedData d : cache.values()) {
                if (shuttingDown) return;
                if (d.isDirty() && !pendingSaves.containsKey(d.uuid())) save(d);
            }
            for (RankedData d : detachedDirty.values()) {
                if (shuttingDown) return;
                if (d.isDirty() && !pendingSaves.containsKey(d.uuid())) save(d);
            }
        }, 1200L, 1200L);
        // 1분마다: 보정 시각 확인, 5분마다 좌석 갱신(활동 만료 반영)
        final int[] minutes = {0};
        maintenanceTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            if (shuttingDown) return;
            if (shouldCalibrateNow() && calibrationRunning.compareAndSet(false, true)) {
                io.execute(() -> {
                    try {
                        runCalibration(null);
                    } catch (Throwable t) {
                        plugin.getLogger().log(java.util.logging.Level.WARNING, "[Ranked] 정기 보정 실패", t);
                    } finally {
                        calibrationRunning.set(false);
                    }
                });
            }
            if (++minutes[0] % 5 == 0) {
                requestSeatRefresh(true);
                pruneAntiAbuseState();
            }
        }, 20L * 60, 20L * 60);
        requestSeatRefresh();
    }

    public void shutdown() {
        if (queueMatcherTask != null) queueMatcherTask.cancel();
        if (autoSaverTask != null) autoSaverTask.cancel();
        if (maintenanceTask != null) maintenanceTask.cancel();
        shuttingDown = true;
        try {
            CompletableFuture<?>[] pending = pendingSaves.values().toArray(new CompletableFuture<?>[0]);
            if (pending.length > 0) CompletableFuture.allOf(pending).get(10, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
        io.shutdown();
        try {
            if (!io.awaitTermination(10, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("[Ranked] 저장 스레드가 10초 내 종료되지 않았습니다 — 강제 중단 후 남은 데이터를 동기 저장합니다.");
                io.shutdownNow();
                io.awaitTermination(3, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            io.shutdownNow();
            Thread.currentThread().interrupt();
        }
        saveAllBlocking();
        queue.clear();
        queueJoinTimes.clear();
        queueKits.clear();
        activeRankedMatches.clear();
        activeRankedKits.clear();
        matchStartTimes.clear();
        cache.clear();
        detachedDirty.clear();
        pendingSaves.clear();
        publishGates.clear();
        saveEpoch.clear();
        activeLoads.clear();
    }

    // ==================== load / save ====================

    public CompletableFuture<RankedData> load(UUID uuid) {
        if (uuid == null) return CompletableFuture.completedFuture(null);
        long token = loadSeq.incrementAndGet();
        activeLoads.put(uuid, token);
        return loadAfterQuitSave(uuid, 0, token).whenComplete((data, failure) -> {
            activeLoads.remove(uuid, token);
            cleanupTracking(uuid);
        });
    }

    /** 로그인 거부/타임아웃 등 세션 취소 시 비동기 로드가 캐시에 남지 않게 폐기한다. */
    public void discard(UUID uuid) {
        if (uuid == null) return;
        // Invalidating the generation also rejects late publications, without
        // retaining every rejected login UUID until its next successful login.
        activeLoads.remove(uuid);
        unload(uuid);
    }

    private Object publishGate(UUID uuid) {
        return publishGates.computeIfAbsent(uuid, id -> new Object());
    }

    private void cleanupTracking(UUID uuid) {
        if (uuid == null) return;
        if (!cache.containsKey(uuid) && !detachedDirty.containsKey(uuid)
                && !pendingSaves.containsKey(uuid) && !activeLoads.containsKey(uuid)) {
            publishGates.remove(uuid);
            saveEpoch.remove(uuid);
        }
    }

    /**
     * 퇴장 저장이 큐에 있는 동안에는 그 저장이 끝난 뒤에 읽는다.
     * 읽기 도중 에폭이 바뀌었거나 캐시 밖에 더러운 스냅샷이 있으면 DB 사본을 올리지 않는다.
     */
    private CompletableFuture<RankedData> loadAfterQuitSave(UUID uuid, int attempt, long token) {
        if (!Long.valueOf(token).equals(activeLoads.get(uuid))) {
            cleanupTracking(uuid);
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> pending = pendingSaves.get(uuid);
        if (pending != null && !pending.isDone()) {
            if (attempt >= 24) {
                RankedData rescued = detachedDirty.get(uuid);
                if (rescued != null) return CompletableFuture.completedFuture(rescued);
                RankedData existing = cache.get(uuid);
                if (existing != null) return CompletableFuture.completedFuture(existing);
                return CompletableFuture.completedFuture(failedPlaceholder(uuid));
            }
            return pending.exceptionally(t -> null).thenCompose(v -> loadAfterQuitSave(uuid, attempt + 1, token));
        }
        if (shuttingDown || io.isShutdown()) {
            return CompletableFuture.completedFuture(cache.get(uuid));
        }
        long seen = saveEpoch.getOrDefault(uuid, 0L);
        return queryAsync(() -> {
            if (!Long.valueOf(token).equals(activeLoads.get(uuid))) {
                return null;
            }
            RankedData fromDb = loadFromDb(uuid);
            Runnable hook = beforeRankedPublish;
            if (hook != null) hook.run();
            return publishLoaded(uuid, fromDb, seen, token);
        }).thenCompose(data -> {
            if (data != null || !Long.valueOf(token).equals(activeLoads.get(uuid)) || attempt >= 24) {
                activeLoads.remove(uuid, token);
                if (data == null) cleanupTracking(uuid);
                return CompletableFuture.completedFuture(data != null ? data : cache.get(uuid));
            }
            return loadAfterQuitSave(uuid, attempt + 1, token);
        });
    }

    private RankedData failedPlaceholder(UUID uuid) {
        loadFailures.add(uuid);
        RankedData failed = new RankedData(uuid);
        failed.setLoadFailed(true);
        RankedData prev = cache.putIfAbsent(uuid, failed);
        return prev != null ? prev : failed;
    }

    /** @return 다시 읽어야 하면 null */
    private RankedData publishLoaded(UUID uuid, RankedData fromDb, long seen, long token) {
        synchronized (publishGate(uuid)) {
            if (!Long.valueOf(token).equals(activeLoads.get(uuid))) {
                return null;
            }
            RankedData rescued = detachedDirty.get(uuid);
            if (rescued != null && !rescued.isLoadFailed() && rescued.isDirty()) {
                detachedDirty.remove(uuid, rescued);
                RankedData installed = cache.compute(uuid, (id, existing) -> {
                    if (existing == null || existing.isLoadFailed() || !existing.isDirty()) return rescued;
                    return existing;
                });
                if (installed != rescued && rescued.isDirty()) detachedDirty.put(uuid, rescued);
                loadFailures.remove(uuid);
                return installed;
            }
            CompletableFuture<Void> inFlight = pendingSaves.get(uuid);
            boolean pending = inFlight != null && !inFlight.isDone();
            if (pending || saveEpoch.getOrDefault(uuid, 0L) != seen) {
                return null;
            }
            if (fromDb != null && fromDb.isLoadFailed()) {
                RankedData existing = cache.get(uuid);
                if (existing != null) return existing;
                loadFailures.add(uuid);
                RankedData prev = cache.putIfAbsent(uuid, fromDb);
                return prev != null ? prev : fromDb;
            }
            // 원자적 병합: 저장이 막힌 임시 객체이거나 변경이 없으면 DB 상태로 교체, 진행 중 변경은 보존.
            loadFailures.remove(uuid);
            return cache.compute(uuid, (id, old) ->
                    (old == null || old.isLoadFailed() || !old.isDirty()) ? fromDb : old);
        }
    }

    private RankedData loadFromDb(UUID uuid) {
        try {
            return repo.load(uuid);
        } catch (Exception e) {
            plugin.getLogger().warning("[Ranked] 데이터 로드 실패 (" + uuid + "): " + e.getMessage());
            RankedData existing = cache.get(uuid);
            // 쓸 만한 캐시가 남아 있으면 저장을 막지 않는다(막으면 세션 내내 저장이 사라진다).
            if (existing != null) return existing;
            RankedData failed = new RankedData(uuid);
            failed.setLoadFailed(true);
            return failed;
        }
    }

    /** 오프라인 유저 조회 (캐시에 넣지 않음). */
    public CompletableFuture<RankedData> loadOffline(UUID uuid) {
        RankedData cached = cache.get(uuid);
        if (cached != null) return CompletableFuture.completedFuture(cached);
        return queryAsync(() -> {
            try {
                return repo.load(uuid);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    public void saveSync(RankedData data) {
        if (data == null) return;
        if (data.isLoadFailed() || loadFailures.contains(data.uuid())) {
            plugin.getLogger().warning("[Ranked] 로드 실패 상태라 저장을 건너뜁니다 (" + data.uuid() + ") — 기존 DB 행 보존.");
            return;
        }
        long revisionAtStart = data.revision();
        try {
            repo.save(data);
            data.clearDirtyIfRevision(revisionAtStart);
            if (!data.isDirty()) {
                detachedDirty.remove(data.uuid(), data);
            } else if (cache.get(data.uuid()) != data) {
                detachedDirty.put(data.uuid(), data);
            }
        } catch (Exception e) {
            if (!data.isLoadFailed() && cache.get(data.uuid()) != data) {
                detachedDirty.put(data.uuid(), data);
            }
            plugin.getLogger().warning("[Ranked] 데이터 저장 실패 (" + data.uuid() + "): " + e.getMessage());
        }
    }

    public void save(RankedData data) {
        if (data == null) return;
        if (data.isLoadFailed() || loadFailures.contains(data.uuid())) return;
        if (shuttingDown) {
            saveEpoch.merge(data.uuid(), 1L, Long::sum);
            saveSync(data);
            return;
        }
        chain(data.uuid(), () -> saveSync(data));
    }

    /** UUID별 IO 작업을 순서대로 이어 붙인다. */
    private void chain(UUID id, Runnable task) {
        saveEpoch.merge(id, 1L, Long::sum);
        if (shuttingDown || io.isShutdown()) {
            task.run();
            return;
        }
        // 메인(경기 종료/퇴장)과 비동기(자동 저장) 스레드가 동시에 이어 붙여도 체인이 끊기지 않도록 원자적으로 연결.
        CompletableFuture<Void> next = pendingSaves.compute(id, (k, prev) ->
                (prev != null ? prev.exceptionally(t -> null) : CompletableFuture.<Void>completedFuture(null))
                        .thenRunAsync(task, io));
        next.whenComplete((v, t) -> {
            pendingSaves.remove(id, next);
            cleanupTracking(id);
        });
    }

    public void saveAllBlocking() {
        List<RankedData> snapshot = new ArrayList<>(cache.values());
        for (RankedData extra : detachedDirty.values()) {
            boolean seen = false;
            for (RankedData already : snapshot) {
                if (already == extra) {
                    seen = true;
                    break;
                }
            }
            if (!seen) snapshot.add(extra);
        }
        for (RankedData d : snapshot) {
            if (d.isDirty() && !d.isLoadFailed() && !loadFailures.contains(d.uuid())) saveSync(d);
        }
    }

    public RankedData get(UUID uuid) {
        return uuid != null ? cache.get(uuid) : null;
    }

    public RankedData getOrCreate(Player player) {
        if (player == null) return null;
        UUID id = player.getUniqueId();
        RankedData data = cache.computeIfAbsent(id, u -> {
            // 로드되지 않은 상태에서 만든 기본값이 저장되면 실제 레이팅 행을 덮어쓴다.
            // 저장을 막은 임시 객체를 쓰고, 백그라운드 로드가 끝나면 실제 데이터로 교체된다.
            plugin.getLogger().warning("[Ranked] 로드 전 데이터 요청 (" + u + ") — 임시 데이터 사용 후 다시 로드합니다.");
            RankedData placeholder = new RankedData(u);
            placeholder.setLoadFailed(true);
            if (!shuttingDown) load(u);
            return placeholder;
        });
        // 주의: loadFailures 에 있다고 캐시된 정상 데이터를 loadFailed 로 표시하면 안 된다.
        // setLoadFailed(true) 는 dirty 까지 지워서, 일시적 DB 오류 한 번으로 그 세션의
        // 모든 경기 결과 저장이 조용히 스킵된다(레이팅/전적 유실).
        // 로드 실패분은 placeholder 생성 시점에 이미 loadFailed=true 로 표시되어 있다.
        return data;
    }

    public void unload(UUID uuid) {
        queue.remove(uuid);
        queueJoinTimes.remove(uuid);
        queueKits.remove(uuid);
        // activeRankedMatches / lastOpponents 는 양방향 대칭 매핑이다.
        // 한쪽만 지우면 상대가 영구히 "매치 중"으로 고립된다.
        UUID partner = activeRankedMatches.remove(uuid);
        if (partner != null && uuid.equals(activeRankedMatches.get(partner))) {
            activeRankedMatches.remove(partner);
            activeRankedKits.remove(partner);
            matchStartTimes.remove(partner);
        }
        activeRankedKits.remove(uuid);
        matchStartTimes.remove(uuid);
        UUID lastOpponent = lastOpponents.remove(uuid);
        if (lastOpponent != null) lastOpponents.remove(lastOpponent, uuid);
        // 회피 이력은 퇴장해도 유지한다. 여기서 지우면 재접속으로 누적 잠금 단계를
        // 초기화할 수 있다. 창 밖 기록은 pruneAntiAbuseState 가 주기적으로 정리한다.
        Long lockedUntil = queueLockedUntil.get(uuid);
        if (lockedUntil != null && lockedUntil <= System.currentTimeMillis()) queueLockedUntil.remove(uuid, lockedUntil);
        RankedData quitting = null;
        synchronized (publishGate(uuid)) {
            RankedData data = cache.remove(uuid);
            boolean keep = data != null && data.isDirty() && !data.isLoadFailed() && !loadFailures.contains(uuid);
            if (keep) {
                detachedDirty.put(uuid, data);
                quitting = data;
            }
            loadFailures.remove(uuid);
        }
        if (quitting != null) {
            save(quitting);
        } else {
            cleanupTracking(uuid);
        }
    }

    // ==================== rating / tier views ====================

    public double[] thresholdsFor(String kit) {
        Map<String, double[]> t = thresholds;
        double[] v = t.get(RankedData.normalizeKit(kit));
        if (v == null) v = t.get(SCOPE_POOLED);
        return v != null ? v : config.tiers().defaultThresholds();
    }

    public double[] overallThresholds() {
        double[] v = thresholds.get(SCOPE_OVERALL);
        return v != null ? v : config.overall().defaultThresholds();
    }

    public SeatTable kitSeats(String kit) {
        return kitSeats.getOrDefault(RankedData.normalizeKit(kit), SeatTable.EMPTY);
    }

    public SeatTable overallSeats() { return overallSeats; }

    /** 처음 하는 종목의 시작 레이팅: 다른 배치 완료 종목 평균을 일부 반영한 사전값. */
    KitRating priorFor(RankedData data, String kit, long now) {
        RankedConfig.Glicko g = config.glicko();
        double sum = 0, weight = 0;
        if (data != null) {
            for (Map.Entry<String, KitRating> e : data.kits().entrySet()) {
                if (e.getKey().equals(kit)) continue;
                KitRating k = e.getValue();
                if (k.games() < config.placement().matches()) continue;
                double w = Math.min(k.games(), config.overall().weightGamesCap());
                sum += w * k.rating();
                weight += w;
            }
        }
        if (weight <= 0) return KitRating.fresh(g.initialRating(), g.initialRd(), g.initialVolatility(), now);
        double mean = sum / weight;
        double prior = g.initialRating() + g.newKitPriorWeight() * (mean - g.initialRating());
        return KitRating.fresh(prior, g.newKitRd(), g.initialVolatility(), now);
    }

    private KitRating kitOrPrior(RankedData data, String kit, long now) {
        KitRating k = data != null ? data.kit(kit) : null;
        return k != null ? k : priorFor(data, kit, now);
    }

    public TierPolicy.TierView viewOf(UUID uuid, String kit, KitRating kr, long now) {
        String k = RankedData.normalizeKit(kit);
        SeatTable.Entry seat = uuid != null ? kitSeats(k).seatOf(uuid) : null;
        return TierPolicy.view(TierPolicy.kitInput(kr, config), thresholdsFor(k), config.tiers().demotionBuffer(),
                config.tiers().retiredAfterDays(), seat, now);
    }

    public TierPolicy.TierView kitView(RankedData data, String kit) {
        long now = System.currentTimeMillis();
        String k = RankedData.normalizeKit(kit);
        return viewOf(data != null ? data.uuid() : null, k, kitOrPrior(data, k, now), now);
    }

    public TierPolicy.TierView kitView(UUID uuid, String kit) {
        RankedData data = get(uuid);
        return data != null ? kitView(data, kit) : viewOf(uuid, kit, priorFor(null, RankedData.normalizeKit(kit), System.currentTimeMillis()), System.currentTimeMillis());
    }

    public OverallRating.Result overallRating(RankedData data) {
        return OverallRating.compute(data != null ? data.kits() : Map.of(), config, System.currentTimeMillis());
    }

    public TierPolicy.TierView overallView(RankedData data) {
        long now = System.currentTimeMillis();
        OverallRating.Result r = OverallRating.compute(data != null ? data.kits() : Map.of(), config, now);
        int state = data != null ? data.overallState() : -1;
        SeatTable.Entry seat = data != null ? overallSeats.seatOf(data.uuid()) : null;
        return TierPolicy.view(OverallRating.input(r, state, config), overallThresholds(),
                config.overall().demotionBuffer(), config.tiers().retiredAfterDays(), seat, now);
    }

    public TierPolicy.TierView overallView(UUID uuid) {
        return overallView(get(uuid));
    }

    /** 매칭용 레이팅/RD (처음 하는 종목이면 사전값). */
    private double[] matchmakingRating(RankedData data, String kit, long now) {
        KitRating k = kitOrPrior(data, kit, now);
        double rd = Glicko2.currentRd(k.rd(), k.volatility(), k.elapsedDays(now), config.glicko().params());
        return new double[]{k.rating(), rd};
    }

    // ==================== queue / matchmaking ====================

    public boolean isInQueue(Player player) {
        return player != null && queue.contains(player.getUniqueId());
    }

    public String getQueuedKit(UUID uuid) {
        return queueKits.getOrDefault(uuid, "SWORD");
    }

    public int getQueueCount(String kitId) {
        String n = RankedData.normalizeKit(kitId);
        int count = 0;
        for (UUID u : queue) {
            if (n.equalsIgnoreCase(queueKits.getOrDefault(u, "SWORD"))) count++;
        }
        return count;
    }

    public int getQueueSize() {
        return queue.size();
    }

    public int getInGameOrQueueCount() {
        return queue.size() + (activeRankedMatches.size() / 2);
    }

    /** 큐 거절 문구. 레거시 색 코드는 글자로 남지 않는다. */
    public static Component alreadyInQueueMessage() {
        return com.meteus.util.Text.legacy("§c이미 랭크 큐에 등록되어 있습니다.");
    }

    public static Component alreadyInMatchMessage() {
        return com.meteus.util.Text.legacy("§c이미 진행 중인 랭크 매치가 있습니다.");
    }

    public static Component fightingBlocksQueueMessage() {
        return com.meteus.util.Text.legacy("§c전투 중이거나 관전 중에는 랭크 큐에 등록할 수 없습니다.");
    }

    public static Component partyBattleBlocksQueueMessage() {
        return com.meteus.util.Text.legacy("§c파티 전투 중에는 랭크 큐에 등록할 수 없습니다.");
    }

    public static Component partyBattleDropsQueueMessage() {
        return com.meteus.util.Text.legacy("§c파티 전투 중에는 랭크 큐에 있을 수 없습니다.");
    }

    /** 종목 이름에 들어 있는 {@code §} 와 {@code <} 는 색 코드로 해석하지 않는다. */
    public static Component unknownKitMessage(String kitId) {
        return com.meteus.util.Text.legacy("§c존재하지 않거나 지원하지 않는 랭크 종목입니다: ")
                .append(Component.text(kitId == null ? "" : kitId));
    }

    public static Component missingKitMessage() {
        return com.meteus.util.Text.legacy("§c[랭크전] 대결 킷을 찾을 수 없어 매치를 시작하지 못했습니다.");
    }

    public boolean joinQueue(Player player) {
        return joinQueue(player, "SWORD");
    }

    public boolean joinQueue(Player player, String kitId) {
        if (player == null) return false;
        UUID uuid = player.getUniqueId();
        if (isInQueue(player)) {
            player.sendMessage(alreadyInQueueMessage());
            return false;
        }
        // 셀 대기 중에는 isInFight 가 아직 거짓이다. 여기서 다시 넣으면 activeRankedMatches 의
        // 한쪽만 다른 상대으로 덮이고, 이전 상대는 경기가 끝나도 매치 중으로 남는다.
        if (isRankedMatch(uuid)) {
            player.sendMessage(alreadyInMatchMessage());
            return false;
        }
        if (ffaManager != null && ffaManager.isInFight(player)) {
            player.sendMessage(com.meteus.util.Text.legacy(
                    "§c1v1 전투 중에는 랭크 큐에 등록할 수 없습니다. 경기가 끝난 뒤 다시 시도하세요."));
            return false;
        }
        if (ffaManager != null && ffaManager.isSpectating(player)) {
            player.sendMessage(com.meteus.util.Text.legacy(
                    "§c관전 중에는 랭크 큐에 등록할 수 없습니다. /spectate 로 관전을 먼저 종료하세요."));
            return false;
        }
        // 파티 전투 중 매칭되면 startFight 가 양쪽 랭크 상태를 취소하고, 큐에서는 이미 빠진 뒤다.
        if (inPartyBattle(player)) {
            player.sendMessage(partyBattleBlocksQueueMessage());
            return false;
        }
        long lockedUntil = queueLockedUntil.getOrDefault(uuid, 0L);
        long now = System.currentTimeMillis();
        if (lockedUntil > now) {
            notifier.queueLocked(player, (lockedUntil - now + 999) / 1000);
            return false;
        }

        String targetKit = RankedData.normalizeKit(kitId);
        if (resolveKit(targetKit) == null) {
            player.sendMessage(unknownKitMessage(targetKit));
            return false;
        }

        RankedData data = getOrCreate(player);
        queue.add(uuid);
        queueKits.put(uuid, targetKit);
        queueJoinTimes.put(uuid, now);
        notifier.queueJoined(player, kitDisplay(targetKit));
        return true;
    }

    /**
     * 이미 대기 중이면 종목을 바꾼다. 새 종목이 없으면 기존 대기를 그대로 둔다.
     * 같은 종목이면 나갔다가 다시 등록한다.
     */
    public boolean switchQueue(Player player, String kitId) {
        if (player == null) return false;
        if (!isInQueue(player)) return joinQueue(player, kitId);
        String next = RankedData.normalizeKit(kitId);
        if (resolveKit(next) == null) {
            player.sendMessage(unknownKitMessage(next));
            return false;
        }
        leaveQueue(player);
        return joinQueue(player, next);
    }

    public boolean leaveQueue(Player player) {
        if (player == null) return false;
        boolean removed = queue.remove(player.getUniqueId());
        queueJoinTimes.remove(player.getUniqueId());
        queueKits.remove(player.getUniqueId());
        if (removed) notifier.queueLeft(player);
        return removed;
    }

    private boolean inPartyBattle(Player player) {
        if (player == null) return false;
        java.util.function.Predicate<Player> hook = partyBattleOverride;
        if (hook != null) return hook.test(player);
        if (!(plugin instanceof com.meteus.MeteusPlugin hub)) return false;
        com.meteus.social.SocialServices social = hub.socialServices();
        return social != null && social.battle() != null && social.battle().isInBattle(player);
    }

    private Kit resolveKit(String kitId) {
        if (kitRegistry == null) return null;
        Kit kit = kitRegistry.getKit(kitId);
        if (kit == null && kitId.equalsIgnoreCase("POT")) kit = kitRegistry.getKit("DPOT");
        return kit;
    }

    public String kitDisplay(String kitId) {
        String k = RankedData.normalizeKit(kitId);
        return switch (k) {
            case "SWORD" -> "🗡 소드";
            case "AXE" -> "🪓 도끼";
            case "UHC" -> "🪣 UHC";
            case "POT" -> "🧪 POT";
            case "NPOT" -> {
                Kit kit = resolveKit("NPOT");
                yield kit != null ? "🧪 " + kit.displayName() : "🧪 네더라이트 폿";
            }
            default -> {
                Kit kit = resolveKit(k);
                yield kit != null ? kit.displayName() : k;
            }
        };
    }

    private double searchRadius(long waitSec, double rd) {
        return config.matchmaking().radiusFor(waitSec) + config.matchmaking().rdRadiusFactor() * rd;
    }

    private void tickQueue() {
        if (queue.isEmpty()) return;
        long now = System.currentTimeMillis();

        List<Player> valid = new ArrayList<>();
        var wp = com.meteus.MeteusPlugin.getInstance();
        for (UUID u : queue) {
            Player p = Bukkit.getPlayer(u);
            boolean battle = inPartyBattle(p);
            boolean inAllowedWorld = wp == null
                    || (wp.lobbyService() != null && wp.lobbyService().isLobbyWorld(p != null ? p.getWorld() : null))
                    || (p != null && ffaManager != null && ffaManager.isWaitingInHub(p));
            if (p != null && p.isOnline() && inAllowedWorld && !battle && (ffaManager == null || !ffaManager.isInFight(p))) {
                valid.add(p);
            } else {
                queue.remove(u);
                queueJoinTimes.remove(u);
                queueKits.remove(u);
                if (battle && p != null && p.isOnline()) {
                    p.sendMessage(partyBattleDropsQueueMessage());
                }
            }
        }

        Map<UUID, double[]> mm = new HashMap<>();
        for (Player p : valid) {
            UUID id = p.getUniqueId();
            String k = queueKits.getOrDefault(id, "SWORD");
            double[] rr = matchmakingRating(get(id), k, now);
            mm.put(id, rr);
            long waitSec = (now - queueJoinTimes.getOrDefault(id, now)) / 1000L;
            notifier.searching(p, kitDisplay(k), waitSec, Math.round(searchRadius(waitSec, rr[1])));
        }
        if (valid.size() < 2) return;

        Player bestP1 = null, bestP2 = null;
        String matchKit = null;
        double minDiff = Double.MAX_VALUE;
        for (int i = 0; i < valid.size(); i++) {
            for (int j = i + 1; j < valid.size(); j++) {
                Player p1 = valid.get(i);
                Player p2 = valid.get(j);
                String k1 = queueKits.getOrDefault(p1.getUniqueId(), "SWORD");
                String k2 = queueKits.getOrDefault(p2.getUniqueId(), "SWORD");
                if (!k1.equalsIgnoreCase(k2)) continue;

                double[] r1 = mm.get(p1.getUniqueId());
                double[] r2 = mm.get(p2.getUniqueId());
                double diff = Math.abs(r1[0] - r2[0]);
                long wait1 = (now - queueJoinTimes.getOrDefault(p1.getUniqueId(), now)) / 1000L;
                long wait2 = (now - queueJoinTimes.getOrDefault(p2.getUniqueId(), now)) / 1000L;
                double allowed = Math.max(searchRadius(wait1, r1[1]), searchRadius(wait2, r2[1]));
                if (diff > allowed) continue;

                // 직전 상대와 즉시 재매칭 회피 (다른 후보가 있을 때만)
                UUID last1 = lastOpponents.get(p1.getUniqueId());
                if (last1 != null && last1.equals(p2.getUniqueId()) && valid.size() > 2 && Math.min(wait1, wait2) < 15) continue;

                if (diff < minDiff) {
                    minDiff = diff;
                    bestP1 = p1;
                    bestP2 = p2;
                    matchKit = k1;
                }
            }
        }

        if (bestP1 != null) {
            Long join1 = queueJoinTimes.get(bestP1.getUniqueId());
            Long join2 = queueJoinTimes.get(bestP2.getUniqueId());
            String k1 = queueKits.getOrDefault(bestP1.getUniqueId(), matchKit);
            String k2 = queueKits.getOrDefault(bestP2.getUniqueId(), matchKit);
            for (Player p : List.of(bestP1, bestP2)) {
                queue.remove(p.getUniqueId());
                queueJoinTimes.remove(p.getUniqueId());
                queueKits.remove(p.getUniqueId());
            }
            if (!startRankedMatch(bestP1, bestP2, matchKit)) {
                requeueIfEligible(bestP1, join1, k1);
                requeueIfEligible(bestP2, join2, k2);
            }
        }
    }

    private void requeueIfEligible(Player p, Long joinedAt, String kitId) {
        if (p == null || !p.isOnline() || inPartyBattle(p)) return;
        if (ffaManager != null && ffaManager.isInFight(p)) return;
        UUID id = p.getUniqueId();
        if (!queue.contains(id)) queue.add(id);
        queueKits.put(id, kitId != null ? kitId : "SWORD");
        queueJoinTimes.put(id, joinedAt != null ? joinedAt : System.currentTimeMillis());
    }

    private boolean startRankedMatch(Player p1, Player p2, String kitId) {
        if (p1 == null || p2 == null || !p1.isOnline() || !p2.isOnline()) return false;
        if (ffaManager == null || ffaManager.isInFight(p1) || ffaManager.isInFight(p2)) return false;
        if (inPartyBattle(p1) || inPartyBattle(p2)) return false;

        Kit kit = resolveKit(kitId);
        if (kit == null) {
            Component msg = missingKitMessage();
            p1.sendMessage(msg);
            p2.sendMessage(msg);
            return false;
        }

        UUID id1 = p1.getUniqueId();
        UUID id2 = p2.getUniqueId();
        getOrCreate(p1);
        getOrCreate(p2);
        activeRankedMatches.put(id1, id2);
        activeRankedMatches.put(id2, id1);
        activeRankedKits.put(id1, kitId);
        activeRankedKits.put(id2, kitId);
        long now = System.currentTimeMillis();
        matchStartTimes.put(id1, now);
        matchStartTimes.put(id2, now);

        String display = kitDisplay(kitId);
        notifier.matchFound(p1, p2, display);
        notifier.matchFound(p2, p1, display);

        ffaManager.startFight(p1, p2, DuelSettings.fromKit(kit, 2));
        return true;
    }

    /** 카운트다운 종료 후 실제 교전이 시작된 시각으로 맞춘다. */
    public void markMatchCombatStart(UUID a, UUID b) {
        long now = System.currentTimeMillis();
        if (a != null && activeRankedMatches.containsKey(a)) matchStartTimes.put(a, now);
        if (b != null && activeRankedMatches.containsKey(b)) matchStartTimes.put(b, now);
    }

    public boolean isRankedMatch(UUID playerId) {
        return playerId != null && activeRankedMatches.containsKey(playerId);
    }

    public UUID activeOpponent(UUID playerId) {
        return playerId != null ? activeRankedMatches.get(playerId) : null;
    }

    public String getActiveRankedKit(UUID playerId) {
        return activeRankedKits.get(playerId);
    }

    public void cancelActiveMatch(UUID a, UUID b) {
        if (a == null || b == null) return;
        if (b.equals(activeRankedMatches.get(a)) && a.equals(activeRankedMatches.get(b))) {
            activeRankedMatches.remove(a);
            activeRankedMatches.remove(b);
            activeRankedKits.remove(a);
            activeRankedKits.remove(b);
            matchStartTimes.remove(a);
            matchStartTimes.remove(b);
        }
    }

    /** 랭크 매치 카운트다운 중 이탈: 레이팅 변동 없이 큐 잠금 (1시간 안에 누적될수록 길어짐). */
    public void recordDodge(UUID quitter, UUID opponent) {
        if (quitter == null || !isRankedMatch(quitter)) return;
        RankedConfig.AntiAbuse aa = config.antiAbuse();
        long now = System.currentTimeMillis();
        final long[] lockSeconds = {aa.dodgeLockoutSeconds()[0]};
        dodgeHistory.compute(quitter, (u, hist) -> {
            if (hist == null) hist = new ArrayDeque<>();
            long window = aa.dodgeWindowMinutes() * 60_000L;
            while (!hist.isEmpty() && now - hist.peekFirst() > window) hist.pollFirst();
            hist.addLast(now);
            int idx = Math.min(hist.size() - 1, aa.dodgeLockoutSeconds().length - 1);
            lockSeconds[0] = aa.dodgeLockoutSeconds()[idx];
            return hist;
        });
        queueLockedUntil.put(quitter, now + lockSeconds[0] * 1000L);
        Player q = Bukkit.getPlayer(quitter);
        if (q != null && q.isOnline()) notifier.dodgePenalty(q, lockSeconds[0]);
        Player o = opponent != null ? Bukkit.getPlayer(opponent) : null;
        if (o != null && o.isOnline()) notifier.dodged(o);
    }

    // ==================== match result ====================

    public void handleMatchEnd(Player winner, Player loser, int winnerScore, int loserScore) {
        handleMatchEnd(winner, loser, winnerScore, loserScore, null);
    }

    public void handleMatchEnd(Player winner, Player loser, int winnerScore, int loserScore, FightSession session) {
        if (winner == null || loser == null) return;
        UUID wId = winner.getUniqueId();
        UUID lId = loser.getUniqueId();
        if (!lId.equals(activeRankedMatches.get(wId)) || !wId.equals(activeRankedMatches.get(lId))) return;

        activeRankedMatches.remove(wId);
        activeRankedMatches.remove(lId);
        String kit = activeRankedKits.remove(wId);
        String other = activeRankedKits.remove(lId);
        if (kit == null) kit = other;
        kit = RankedData.normalizeKit(kit);
        Long start = matchStartTimes.remove(wId);
        matchStartTimes.remove(lId);
        long now = System.currentTimeMillis();
        long durationMs = start != null ? now - start : 60_000L;

        RankedConfig cfg = config;
        RankedConfig.AntiAbuse aa = cfg.antiAbuse();
        Glicko2.Params params = cfg.glicko().params();

        RankedData wData = getOrCreate(winner);
        RankedData lData = getOrCreate(loser);
        KitRating wk = kitOrPrior(wData, kit, now);
        KitRating lk = kitOrPrior(lData, kit, now);
        TierPolicy.TierView wBefore = viewOf(wId, kit, wk, now);
        TierPolicy.TierView lBefore = viewOf(lId, kit, lk, now);

        double wRdNow = Glicko2.currentRd(wk.rd(), wk.volatility(), wk.elapsedDays(now), params);
        double lRdNow = Glicko2.currentRd(lk.rd(), lk.volatility(), lk.elapsedDays(now), params);
        double wExpected = Glicko2.expected(wk.rating(), lk.rating(), lRdNow);
        double lExpected = Glicko2.expected(lk.rating(), wk.rating(), wRdNow);

        // 어뷰징 판정
        double pairMult = aa.pairMultiplier(recordPairAndCountPrevious(wId, lId, now, aa));
        int rounds = Math.max(1, winnerScore + loserScore);
        Kit kitObj = resolveKit(kit);
        boolean ultraShortKit = "SUMO".equalsIgnoreCase(kit)
                || (kitObj != null && kitObj.isVoidEliminationEnabled());
        int winnerHits = session != null ? session.totalHitsOf(wId) : -1;
        int loserHits = session != null ? session.totalHitsOf(lId) : -1;
        int totalHits = (winnerHits >= 0 && loserHits >= 0) ? (winnerHits + loserHits) : -1;
        boolean noCombat = totalHits == 0 && durationMs < aa.noDamageMaxSeconds() * 1000.0;
        boolean tooFast = !ultraShortKit
                && durationMs < aa.minSecondsPerRound() * 1000.0 * rounds
                && (totalHits < 0 || totalHits < rounds);
        boolean abnormal = ultraShortKit
                ? (totalHits == 0 && durationMs < aa.minSecondsPerRound() * 1000.0)
                : (noCombat || tooFast);
        double margin = winnerScore >= 2
                ? (loserScore == 0 ? cfg.glicko().marginTwoZero() : cfg.glicko().marginTwoOne())
                : 1.0;

        Glicko2.Rating wNext = wk.glicko();
        Glicko2.Rating lNext = lk.glicko();
        boolean wFrozen = false, lFrozen = false;
        String note = null;
        List<String> flags = new ArrayList<>();
        if (pairMult <= 0.0) {
            wFrozen = lFrozen = true;
            note = "단시간 같은 상대와의 반복 대전 한도 초과 — 이번 경기는 레이팅에 반영되지 않습니다.";
            flags.add("PAIR_LIMIT");
        } else if (abnormal) {
            wFrozen = lFrozen = true;
            note = "비정상 경기(실제 교전 없음 또는 초단시간 종료) — 양측 레이팅이 반영되지 않습니다.";
            flags.add("ABNORMAL");
        } else {
            lNext = Glicko2.update(lk.glicko(), lk.elapsedDays(now), wk.rating(), wRdNow, 0.0, margin * pairMult, params);
            wNext = Glicko2.update(wk.glicko(), wk.elapsedDays(now), lk.rating(), lRdNow, 1.0, margin * pairMult, params);
            if (pairMult < 1.0) flags.add("PAIR_x" + pairMult);
        }

        // 레이팅이 얼면 승패도 기록하지 않는다.
        KitRating wAfter = wFrozen ? wk : finalizeKit(wk.afterMatch(wNext, true, now), kit, cfg);
        KitRating lAfter = lFrozen ? lk : finalizeKit(lk.afterMatch(lNext, false, now), kit, cfg);
        wData.putKit(kit, wAfter);
        lData.putKit(kit, lAfter);
        TierPolicy.TierView wView = viewOf(wId, kit, wAfter, now);
        TierPolicy.TierView lView = viewOf(lId, kit, lAfter, now);
        if (!wFrozen && wView.placed()) wData.putKit(kit, wAfter.withPeak(wView.tier(), wAfter.rating()));
        if (!lFrozen && lView.placed()) lData.putKit(kit, lAfter.withPeak(lView.tier(), lAfter.rating()));
        updateOverall(wData);
        updateOverall(lData);

        save(wData);
        save(lData);
        final RankedRepository.MatchLog log = new RankedRepository.MatchLog(now, kit, wId, lId, winnerScore, loserScore,
                durationMs, wk.rating(), wRdNow, wAfter.rating(), lk.rating(), lRdNow, lAfter.rating(),
                wExpected, pairMult * margin, String.join(",", flags));
        io.execute(() -> {
            try {
                repo.logMatch(log);
            } catch (Exception e) {
                plugin.getLogger().warning("[Ranked] 경기 로그 기록 실패: " + e.getMessage());
            }
        });
        requestSeatRefresh();

        long wDelta = Math.round(wAfter.rating()) - Math.round(wk.rating());
        long lDelta = Math.round(lAfter.rating()) - Math.round(lk.rating());
        notifier.result(winner, new RankedNotifier.Outcome(wBefore, wView, true, wExpected, wDelta, wFrozen, note, pairMult, wAfter.streak()),
                winner.getName(), loser.getName());
        notifier.result(loser, new RankedNotifier.Outcome(lBefore, lView, false, lExpected, lDelta, lFrozen, note, pairMult, lAfter.streak()),
                winner.getName(), loser.getName());
    }

    /** 배치 완료 여부에 따라 히스테리시스 상태 갱신. */
    private KitRating finalizeKit(KitRating k, String kit, RankedConfig cfg) {
        if (k.games() < cfg.placement().matches()) return k.withState(-1);
        int state = TierPolicy.resolveState(k.tierState(), k.rating(), thresholdsFor(kit), cfg.tiers().demotionBuffer());
        return k.withState(state);
    }

    /** 종합 히스테리시스 상태와 최고 기록 갱신. */
    private void updateOverall(RankedData data) {
        RankedConfig cfg = config;
        OverallRating.Result r = OverallRating.compute(data.kits(), cfg, System.currentTimeMillis());
        if (!r.placed()) {
            data.setOverallState(-1);
            return;
        }
        data.setOverallState(TierPolicy.resolveState(data.overallState(), r.rating(), overallThresholds(), cfg.overall().demotionBuffer()));
        TierPolicy.TierView v = overallView(data);
        if (v.placed() && !v.retired()) data.updateOverallPeak(v.tier(), r.rating());
    }

    private int recordPairAndCountPrevious(UUID a, UUID b, long now, RankedConfig.AntiAbuse aa) {
        PairKey key = PairKey.of(a, b);
        long window = aa.pairWindowHours() * 3_600_000L;
        final int[] previous = {0};
        pairHistory.compute(key, (k, times) -> {
            if (times == null) times = new ArrayDeque<>();
            while (!times.isEmpty() && now - times.peekFirst() > window) times.pollFirst();
            previous[0] = times.size();
            times.addLast(now);
            return times;
        });
        lastOpponents.put(a, b);
        lastOpponents.put(b, a);
        return previous[0];
    }

    /**
     * 반복 대전 이력/회피 기록/대기열 잠금은 플레이어·조합마다 쌓이기만 하므로
     * 만료분을 주기적으로 걷어낸다(프로세스 수명 동안 무한 증가 방지).
     */
    private void pruneAntiAbuseState() {
        try {
            long now = System.currentTimeMillis();
            long pairWindow = config.antiAbuse().pairWindowHours() * 3_600_000L;
            for (PairKey key : pairHistory.keySet()) {
                pairHistory.computeIfPresent(key, (k, times) -> {
                    while (!times.isEmpty() && now - times.peekFirst() > pairWindow) times.pollFirst();
                    return times.isEmpty() ? null : times;
                });
            }
            // recordDodge 와 같은 dodge-window-minutes. pair-window-hours 로 지우면
            // 회피 창이 더 길 때 다음 탈주 잠금이 실제 횟수보다 짧게 계산된다.
            long dodgeWindow = config.antiAbuse().dodgeWindowMinutes() * 60_000L;
            for (UUID key : dodgeHistory.keySet()) {
                dodgeHistory.computeIfPresent(key, (k, times) -> {
                    while (!times.isEmpty() && now - times.peekFirst() > dodgeWindow) times.pollFirst();
                    return times.isEmpty() ? null : times;
                });
            }
            queueLockedUntil.entrySet().removeIf(en -> en.getValue() <= now);
        } catch (Throwable t) {
            plugin.getLogger().warning("[Ranked] 안티어뷰즈 상태 정리 실패: " + t.getMessage());
        }
    }

    private void preloadPairHistory() {
        try {
            long since = System.currentTimeMillis() - config.antiAbuse().pairWindowHours() * 3_600_000L;
            for (RankedRepository.PairMatch m : repo.recentMatches(since)) {
                pairHistory.compute(PairKey.of(m.winner(), m.loser()), (k, times) -> {
                    if (times == null) {
                        times = new ArrayDeque<>();
                        times.addLast(m.ts());
                        return times;
                    }
                    // 시작 직후 이미 매치가 진행되어 최신 ts가 먼저 들어갔다면 오름차순 유지
                    if (times.isEmpty() || m.ts() >= times.peekLast()) {
                        times.addLast(m.ts());
                    } else if (m.ts() <= times.peekFirst()) {
                        times.addFirst(m.ts());
                    } else {
                        List<Long> sorted = new ArrayList<>(times);
                        sorted.add(m.ts());
                        sorted.sort(Long::compareTo);
                        times.clear();
                        times.addAll(sorted);
                    }
                    return times;
                });
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[Ranked] 최근 대전 기록 로드 실패 (반복 대전 감쇄는 지금부터 집계): " + e.getMessage());
        }
    }

    // ==================== seats ====================

    /** 좌석 재계산은 전 종목·전 플레이어 집계라 경기 종료마다 돌리면 저장 큐가 밀린다. */
    private static final long SEAT_REFRESH_MIN_INTERVAL_MS = 60_000L;
    private final java.util.concurrent.atomic.AtomicLong lastSeatRefreshAt = new java.util.concurrent.atomic.AtomicLong(0L);

    /** 좌석 재계산 요청 (IO 스레드에서 디바운스 실행). */
    public void requestSeatRefresh() {
        requestSeatRefresh(false);
    }

    /**
     * @param force true 면 최소 간격 제한을 무시한다(유지보수 틱/설정 변경 등).
     */
    public void requestSeatRefresh(boolean force) {
        if (shuttingDown) return;
        long now = System.currentTimeMillis();
        if (force) {
            lastSeatRefreshAt.set(now);
        } else {
            long last = lastSeatRefreshAt.get();
            if (now - last < SEAT_REFRESH_MIN_INTERVAL_MS) return;
            if (!lastSeatRefreshAt.compareAndSet(last, now)) return;
        }
        if (!seatRefreshQueued.compareAndSet(false, true)) {
            seatRefreshAgain.set(true);
            return;
        }
        scheduleSeatRefresh();
    }

    private void scheduleSeatRefresh() {
        java.util.concurrent.Executor runner = seatRefreshRunner;
        if (runner != null) runner.execute(this::drainSeatRefresh);
        else io.execute(this::drainSeatRefresh);
    }

    private void drainSeatRefresh() {
        try {
            refreshSeatsNow();
        } catch (Throwable t) {
            plugin.getLogger().warning("[Ranked] 좌석 갱신 실패: " + t.getMessage());
        } finally {
            seatRefreshQueued.set(false);
            if (seatRefreshAgain.compareAndSet(true, false) && !shuttingDown) {
                if (seatRefreshQueued.compareAndSet(false, true)) {
                    scheduleSeatRefresh();
                } else {
                    seatRefreshAgain.set(true);
                }
            }
        }
    }

    private void refreshSeatsNow() {
        try {
            RankedConfig cfg = config;
            long now = System.currentTimeMillis();
            RankedConfig.Seats seatCfg = cfg.tiers().seats();
            RankedConfig.Placement pl = cfg.placement();
            long activeSince = now - cfg.tiers().activeDays() * DAY_MS;
            long seatSince = now - seatCfg.activeDays() * DAY_MS;
            double buffer = cfg.tiers().demotionBuffer();

            Map<String, SeatTable> oldKit = kitSeats;
            Map<String, SeatTable> newKit = new HashMap<>();
            for (String kit : repo.distinctKits()) {
                int population = repo.activePopulation(kit, pl.matches(), activeSince);
                List<SeatTable.Candidate> candidates = new ArrayList<>();
                if (population >= seatCfg.minPopulation()) {
                    double[] t = thresholdsFor(kit);
                    for (RankedRepository.KitRow row : repo.kitRows(kit, seatCfg.minMatches(), seatSince, 200)) {
                        KitRating k = row.rating();
                        if (k.rd() > seatCfg.maxRd() || k.rd() > pl.highTierMaxRd() || k.games() < pl.highTierMinMatches()) continue;
                        if (TierPolicy.resolveState(k.tierState(), k.rating(), t, buffer) == Tier.MAX_ABSOLUTE_INDEX) {
                            candidates.add(new SeatTable.Candidate(row.uuid(), k.rating()));
                        }
                    }
                }
                newKit.put(kit, SeatTable.compute(candidates, population, seatCfg, oldKit.get(kit)));
            }

            Map<UUID, Map<String, KitRating>> grouped = repo.groupedRows(cfg.officialKits(), pl.matches(),
                    now - cfg.tiers().retiredAfterDays() * DAY_MS);
            Map<UUID, Integer> states = repo.overallStates();
            double[] ot = overallThresholds();
            int population = 0;
            List<SeatTable.Candidate> overallCandidates = new ArrayList<>();
            for (Map.Entry<UUID, Map<String, KitRating>> e : grouped.entrySet()) {
                OverallRating.Result r = OverallRating.compute(e.getValue(), cfg, now);
                if (!r.placed()) continue;
                if (r.lastActive() >= activeSince) population++;
                if (!r.verified() || r.lastActive() < seatSince || r.officialGames() < seatCfg.minMatches()) continue;
                int state = TierPolicy.resolveState(states.getOrDefault(e.getKey(), -1), r.rating(), ot, cfg.overall().demotionBuffer());
                if (state == Tier.MAX_ABSOLUTE_INDEX) overallCandidates.add(new SeatTable.Candidate(e.getKey(), r.rating()));
            }
            SeatTable oldOverall = overallSeats;
            SeatTable newOverall = SeatTable.compute(overallCandidates, population, seatCfg, oldOverall);

            kitSeats = Map.copyOf(newKit);
            overallSeats = newOverall;

            if (seatsInitialized) {
                for (Map.Entry<String, SeatTable> e : newKit.entrySet()) {
                    SeatTable before = oldKit.getOrDefault(e.getKey(), SeatTable.EMPTY);
                    announceIfNewHolder(e.getKey(), kitDisplay(e.getKey()) + " 종목", before, e.getValue(), now);
                }
                announceIfNewHolder(SCOPE_OVERALL, "서버 종합", oldOverall, newOverall, now);
            }
            seatsInitialized = true;
        } catch (Exception e) {
            plugin.getLogger().warning("[Ranked] 좌석(HT2/LT1/HT1) 갱신 실패: " + e.getMessage());
        }
    }

    private void announceIfNewHolder(String scope, String scopeDisplay, SeatTable before, SeatTable after, long now) {
        UUID prev = before.holderOf(Tier.HT1);
        UUID next = after.holderOf(Tier.HT1);
        if (next == null || next.equals(prev)) return;
        Long last = seatBroadcastAt.get(scope);
        if (last != null && now - last < SEAT_BROADCAST_COOLDOWN_MS) return;
        seatBroadcastAt.put(scope, now);
        Bukkit.getScheduler().runTask(plugin, () -> {
            String name = Bukkit.getOfflinePlayer(next).getName();
            notifier.seatBroadcast(name != null ? name : next.toString().substring(0, 8), scopeDisplay, Tier.HT1);
        });
    }

    // ==================== calibration ====================

    private boolean shouldCalibrateNow() {
        RankedConfig.Calibration cal = config.calibration();
        if (!cal.enabled()) return false;
        LocalDate today = LocalDate.now();
        if (today.equals(lastCalibrationDate)) return false;
        return !LocalTime.now().isBefore(cal.time());
    }

    /** 관리자 수동 보정. 결과 보고서를 반환. */
    public CompletableFuture<String> calibrateNowAsync() {
        if (!calibrationRunning.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture("이미 보정이 실행 중입니다.");
        }
        return queryAsync(() -> runCalibration(LocalDate.now()))
                .whenComplete((report, failure) -> calibrationRunning.set(false));
    }

    /**
     * 기준선 보정 1회 (IO 스레드). 종목별 → POOLED → OVERALL 순으로 계산하고,
     * 바뀐 기준선으로 오프라인 유저 상태를 일괄 반영한 뒤 좌석을 다시 계산한다.
     */
    private String runCalibration(LocalDate markDate) {
        RankedConfig cfg = config;
        RankedConfig.Calibration cal = cfg.calibration();
        double[] shares = cfg.tiers().targetTopShare();
        long now = System.currentTimeMillis();
        long since = now - cal.sampleActiveDays() * DAY_MS;
        int minGames = cfg.placement().matches();
        StringBuilder report = new StringBuilder();
        try {
            Map<String, double[]> current = thresholds;
            Map<String, double[]> next = new HashMap<>(current);

            double[] pooled = repo.sample(cfg.officialKits(), minGames, cal.sampleMaxRd(), since);
            TierCalibrator.Result pr = TierCalibrator.calibrate(
                    current.getOrDefault(SCOPE_POOLED, cfg.tiers().defaultThresholds()), pooled, null, cal, shares);
            next.put(SCOPE_POOLED, pr.thresholds());
            report.append(line(SCOPE_POOLED, pr));

            Set<String> kits = new LinkedHashSet<>(cfg.officialKits());
            kits.addAll(repo.distinctKits());
            for (String kit : kits) {
                double[] own = repo.sample(List.of(kit), minGames, cal.sampleMaxRd(), since);
                boolean hasOwn = current.containsKey(kit);
                double[] base = hasOwn ? current.get(kit) : current.getOrDefault(SCOPE_POOLED, cfg.tiers().defaultThresholds());
                TierCalibrator.Result r = TierCalibrator.calibrate(base, own, hasOwn ? pooled : null, cal, shares);
                if (r.source() == TierCalibrator.Source.KIT || hasOwn) {
                    next.put(kit, r.thresholds());
                    report.append(line(kit, r));
                } else {
                    report.append(String.format(Locale.ROOT, "§7%s: 표본 %d명 → 통합 기준선 사용%n", kit, own.length));
                }
            }

            Map<UUID, Map<String, KitRating>> grouped = repo.groupedRows(cfg.officialKits(), minGames, since);
            List<Double> overallSample = new ArrayList<>();
            for (Map<String, KitRating> kitsOf : grouped.values()) {
                OverallRating.Result r = OverallRating.compute(kitsOf, cfg, now);
                if (!r.placed() || r.lastActive() < since) continue;
                boolean established = kitsOf.values().stream().anyMatch(k -> k.games() >= minGames && k.rd() <= cal.sampleMaxRd());
                if (established) overallSample.add(r.rating());
            }
            TierCalibrator.Result or = TierCalibrator.calibrate(
                    current.getOrDefault(SCOPE_OVERALL, cfg.overall().defaultThresholds()),
                    overallSample.stream().mapToDouble(Double::doubleValue).toArray(), null, cal, shares);
            next.put(SCOPE_OVERALL, or.thresholds());
            report.append(line(SCOPE_OVERALL, or));

            repo.saveThresholds(next, now);
            thresholds = Map.copyOf(next);
            LocalDate date = markDate != null ? markDate : LocalDate.now();
            lastCalibrationDate = date;
            repo.setMeta("last_calibration", date.toString());

            int changed = reapplyStatesOffline(cfg);
            Bukkit.getScheduler().runTask(plugin, this::reapplyStatesOnline);
            refreshSeatsNow();
            plugin.getLogger().info("[Ranked] 티어 기준선 보정 완료 (오프라인 상태 변경 " + changed + "건)\n"
                    + report.toString().replaceAll("§.", ""));
            report.append("§7오프라인 유저 티어 상태 갱신: ").append(changed).append("건");
        } catch (Exception e) {
            plugin.getLogger().warning("[Ranked] 티어 기준선 보정 실패: " + e.getMessage());
            report.append("§c보정 실패: ").append(e.getMessage());
        }
        return report.toString();
    }

    private static String line(String scope, TierCalibrator.Result r) {
        String src = switch (r.source()) {
            case KIT -> "자체 표본";
            case POOLED -> "통합 표본";
            case KEPT -> "표본 부족, 유지";
        };
        long[] rounded = Arrays.stream(r.thresholds()).mapToLong(Math::round).toArray();
        return String.format(Locale.ROOT, "§e%s§7: %s (%d명) → %s%n", scope, src, r.sampleSize(), Arrays.toString(rounded));
    }

    /** 캐시에 없는(오프라인) 유저의 종목/종합 상태를 새 기준선으로 갱신. */
    private int reapplyStatesOffline(RankedConfig cfg) throws Exception {
        Set<UUID> online = Set.copyOf(cache.keySet());
        int changed = 0;
        double buffer = cfg.tiers().demotionBuffer();
        for (String kit : repo.distinctKits()) {
            double[] t = thresholdsFor(kit);
            List<RankedRepository.KitRow> updates = new ArrayList<>();
            for (RankedRepository.KitRow row : repo.kitRows(kit, cfg.placement().matches(), 0L, 0)) {
                if (online.contains(row.uuid())) continue;
                KitRating k = row.rating();
                int s = TierPolicy.resolveState(k.tierState(), k.rating(), t, buffer);
                if (s != k.tierState()) updates.add(new RankedRepository.KitRow(row.uuid(), kit, k.withState(s)));
            }
            repo.updateKitStates(updates);
            changed += updates.size();
        }
        Map<UUID, Integer> states = repo.overallStates();
        Map<UUID, Integer> overallUpdates = new HashMap<>();
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Map<String, KitRating>> e : repo.groupedRows(cfg.officialKits(), cfg.placement().matches(), 0L).entrySet()) {
            if (online.contains(e.getKey())) continue;
            OverallRating.Result r = OverallRating.compute(e.getValue(), cfg, now);
            if (!r.placed()) continue;
            int prev = states.getOrDefault(e.getKey(), -1);
            int s = TierPolicy.resolveState(prev, r.rating(), overallThresholds(), cfg.overall().demotionBuffer());
            if (s != prev) overallUpdates.put(e.getKey(), s);
        }
        repo.updateOverallStates(overallUpdates);
        return changed + overallUpdates.size();
    }

    /** 온라인(캐시) 유저 상태를 새 기준선으로 갱신 (메인 스레드). */
    private void reapplyStatesOnline() {
        RankedConfig cfg = config;
        for (RankedData data : cache.values()) {
            if (data.isLoadFailed()) continue;
            for (Map.Entry<String, KitRating> e : data.kits().entrySet()) {
                KitRating k = e.getValue();
                if (k.games() < cfg.placement().matches()) continue;
                int s = TierPolicy.resolveState(k.tierState(), k.rating(), thresholdsFor(e.getKey()), cfg.tiers().demotionBuffer());
                if (s != k.tierState()) data.putKit(e.getKey(), k.withState(s));
            }
            updateOverall(data);
            if (data.isDirty()) save(data);
        }
    }

    // ==================== leaderboards / distribution (블로킹: 메인 스레드에서 호출 금지) ====================

    public List<LeaderRow> queryKitTop(String kitId, int limit) {
        int safeLimit = Math.max(1, limit);
        String kit = RankedData.normalizeKit(kitId);
        long now = System.currentTimeMillis();
        long retiredSince = now - config.tiers().retiredAfterDays() * DAY_MS;
        int minGames = config.placement().matches();
        List<LeaderRow> out = new ArrayList<>();
        try {
            List<RankedRepository.KitRow> rows = repo.kitRows(kit, minGames, retiredSince, 0);
            Map<UUID, KitRating> merged = new HashMap<>();
            for (RankedRepository.KitRow row : rows) {
                merged.put(row.uuid(), row.rating());
            }
            for (RankedData live : cache.values()) {
                if (live.isLoadFailed()) continue;
                KitRating kr = live.kit(kit);
                if (kr != null && kr.games() >= minGames && kr.lastPlayed() >= retiredSince) {
                    merged.put(live.uuid(), kr);
                } else if (kr == null) {
                    merged.remove(live.uuid());
                }
            }
            List<Map.Entry<UUID, KitRating>> sorted = new ArrayList<>(merged.entrySet());
            sorted.sort((a, b) -> {
                int cmp = Double.compare(b.getValue().rating(), a.getValue().rating());
                return cmp != 0 ? cmp : Integer.compare(b.getValue().wins(), a.getValue().wins());
            });
            if (sorted.size() > safeLimit) sorted = sorted.subList(0, safeLimit);
            List<UUID> uuids = sorted.stream().map(Map.Entry::getKey).toList();
            Map<UUID, String> names = repo.names(uuids);
            for (Map.Entry<UUID, KitRating> e : sorted) {
                KitRating k = e.getValue();
                out.add(new LeaderRow(e.getKey(), nameOf(e.getKey(), names), viewOf(e.getKey(), kit, k, now), k.wins(), k.losses()));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[Ranked] 종목 랭킹 조회 실패: " + e.getMessage());
        }
        return out;
    }

    /** 종합 랭킹은 전 유저 집계라 홀로그램(3초 주기) 호출에 대비해 짧게 캐시한다. */
    private record OverallTopCache(long at, int limit, List<LeaderRow> rows) {}
    private volatile OverallTopCache overallTopCache;
    private static final long OVERALL_TOP_TTL_MS = 10_000L;

    public List<LeaderRow> queryOverallTop(int limit) {
        int safeLimit = Math.max(1, limit);
        OverallTopCache c = overallTopCache;
        long now = System.currentTimeMillis();
        if (c != null && c.limit() >= safeLimit && now - c.at() < OVERALL_TOP_TTL_MS) {
            return c.rows().subList(0, Math.min(safeLimit, c.rows().size()));
        }
        List<LeaderRow> rows = computeOverallTop(safeLimit, now);
        overallTopCache = new OverallTopCache(now, safeLimit, List.copyOf(rows));
        return rows;
    }

    private List<LeaderRow> computeOverallTop(int limit, long now) {
        RankedConfig cfg = config;
        List<LeaderRow> out = new ArrayList<>();
        try {
            Map<UUID, Map<String, KitRating>> grouped = repo.groupedRows(cfg.officialKits(), cfg.placement().matches(),
                    now - cfg.tiers().retiredAfterDays() * DAY_MS);
            Map<UUID, Integer> states = repo.overallStates();
            List<LeaderRow> all = new ArrayList<>();
            for (Map.Entry<UUID, Map<String, KitRating>> e : grouped.entrySet()) {
                UUID u = e.getKey();
                RankedData live = cache.get(u);
                Map<String, KitRating> kits = live != null ? live.kits() : e.getValue();
                int state = live != null ? live.overallState() : states.getOrDefault(u, -1);
                OverallRating.Result r = OverallRating.compute(kits, cfg, now);
                TierPolicy.TierView v = TierPolicy.view(OverallRating.input(r, state, cfg), overallThresholds(),
                        cfg.overall().demotionBuffer(), cfg.tiers().retiredAfterDays(), overallSeats.seatOf(u), now);
                if (!v.placed() || v.retired()) continue;
                int w = 0, l = 0;
                for (Map.Entry<String, KitRating> k : kits.entrySet()) {
                    if (!cfg.isOfficial(k.getKey())) continue;
                    w += k.getValue().wins();
                    l += k.getValue().losses();
                }
                all.add(new LeaderRow(u, null, v, w, l));
            }
            all.sort((a, b) -> {
                int c = Double.compare(b.view().rating(), a.view().rating());
                return c != 0 ? c : Integer.compare(b.wins(), a.wins());
            });
            List<LeaderRow> top = all.subList(0, Math.min(Math.max(1, limit), all.size()));
            Map<UUID, String> names = repo.names(top.stream().map(LeaderRow::uuid).toList());
            for (LeaderRow r : top) out.add(new LeaderRow(r.uuid(), nameOf(r.uuid(), names), r.view(), r.wins(), r.losses()));
        } catch (Exception e) {
            plugin.getLogger().warning("[Ranked] 종합 랭킹 조회 실패: " + e.getMessage());
        }
        return out;
    }

    /** 티어표: 활성(30일) 배치 완료 유저의 표시 티어 분포. scope = 종목명 또는 OVERALL. */
    public Distribution queryDistribution(String scope) {
        RankedConfig cfg = config;
        long now = System.currentTimeMillis();
        long since = now - cfg.tiers().activeDays() * DAY_MS;
        Map<Tier, Integer> counts = new EnumMap<>(Tier.class);
        int total = 0;
        boolean overall = SCOPE_OVERALL.equalsIgnoreCase(scope);
        String kit = overall ? SCOPE_OVERALL : RankedData.normalizeKit(scope);
        try {
            if (overall) {
                long overallSince = now - cfg.tiers().retiredAfterDays() * DAY_MS;
                Map<UUID, Integer> states = repo.overallStates();
                for (Map.Entry<UUID, Map<String, KitRating>> e : repo.groupedRows(cfg.officialKits(), cfg.placement().matches(), overallSince).entrySet()) {
                    OverallRating.Result r = OverallRating.compute(e.getValue(), cfg, now);
                    if (!r.placed() || r.lastActive() < since) continue;
                    TierPolicy.TierView v = TierPolicy.view(OverallRating.input(r, states.getOrDefault(e.getKey(), -1), cfg),
                            overallThresholds(), cfg.overall().demotionBuffer(), cfg.tiers().retiredAfterDays(),
                            overallSeats.seatOf(e.getKey()), now);
                    if (!v.placed() || v.retired()) continue;
                    counts.merge(v.tier(), 1, Integer::sum);
                    total++;
                }
            } else {
                for (RankedRepository.KitRow row : repo.kitRows(kit, cfg.placement().matches(), since, 0)) {
                    TierPolicy.TierView v = viewOf(row.uuid(), kit, row.rating(), now);
                    if (!v.placed() || v.retired()) continue;
                    counts.merge(v.tier(), 1, Integer::sum);
                    total++;
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[Ranked] 티어 분포 조회 실패: " + e.getMessage());
        }
        double[] t = overall ? overallThresholds() : thresholdsFor(kit);
        return new Distribution(kit, t.clone(), counts, total);
    }

    public CompletableFuture<List<LeaderRow>> topKitAsync(String kit, int limit) {
        return queryAsync(() -> queryKitTop(kit, limit));
    }

    public CompletableFuture<List<LeaderRow>> topOverallAsync(int limit) {
        return queryAsync(() -> queryOverallTop(limit));
    }

    public CompletableFuture<Distribution> distributionAsync(String scope) {
        return queryAsync(() -> queryDistribution(scope));
    }

    private <T> CompletableFuture<T> queryAsync(java.util.function.Supplier<T> query) {
        try {
            // Keep queries in the ordered IO lane, but reject them on saturation
            // instead of making the command/tick thread execute SQLite work.
            return CompletableFuture.supplyAsync(query, task -> io.execute(new QueryTask(task)));
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
    }

    private record QueryTask(Runnable task) implements Runnable {
        @Override
        public void run() {
            task.run();
        }
    }

    private String nameOf(UUID uuid, Map<UUID, String> names) {
        String n = names.get(uuid);
        if (n != null) return n;
        Player p = Bukkit.getPlayer(uuid);
        if (p != null) return p.getName();
        return uuid.toString().substring(0, 8);
    }

    // ==================== admin ====================

    /** 관리자 레이팅 설정. 히스테리시스 없이 새 레이팅 기준으로 티어 상태를 다시 잡는다. */
    public KitRating adminSetRating(Player target, String kitId, double rating, Double rd) {
        if (!Double.isFinite(rating)) rating = config.glicko().initialRating();
        rating = Math.max(0.0, Math.min(4000.0, rating));
        String kit = RankedData.normalizeKit(kitId);
        long now = System.currentTimeMillis();
        RankedData data = getOrCreate(target);
        KitRating base = kitOrPrior(data, kit, now);
        double newRd = (rd != null && Double.isFinite(rd))
                ? Math.max(config.glicko().minRd(), Math.min(config.glicko().maxRd(), rd))
                : base.rd();
        KitRating next = base.withRating(rating, newRd);
        int state = next.games() >= config.placement().matches()
                ? TierPolicy.resolveState(-1, rating, thresholdsFor(kit), config.tiers().demotionBuffer())
                : -1;
        next = next.withState(state);
        data.putKit(kit, next);
        TierPolicy.TierView v = viewOf(target.getUniqueId(), kit, next, now);
        if (v.placed()) {
            next = next.withPeak(v.tier(), next.rating());
            data.putKit(kit, next);
        }
        updateOverall(data);
        overallTopCache = null;
        save(data);
        requestSeatRefresh();
        return next;
    }

    /** 관리자 초기화: kit == null이면 전 종목. 온라인/오프라인 모두 지원. */
    public void adminReset(UUID uuid, String kitId) {
        String kit = kitId != null ? RankedData.normalizeKit(kitId) : null;
        if (kit == null) {
            loadFailures.remove(uuid);
            detachedDirty.remove(uuid);
        }
        RankedData data = cache.get(uuid);
        if (data != null) {
            if (kit == null) {
                data.clearKitsClean();
            } else {
                data.removeKit(kit);
                updateOverall(data);
            }
        }
        overallTopCache = null;
        chain(uuid, () -> {
            try {
                repo.delete(uuid, kit);
            } catch (Exception e) {
                plugin.getLogger().warning("[Ranked] 초기화 실패 (" + uuid + "): " + e.getMessage());
            }
        });
        if (data != null && kit != null) save(data);
        requestSeatRefresh();
    }
}
