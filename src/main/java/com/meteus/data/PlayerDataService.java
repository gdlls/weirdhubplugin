package com.meteus.data;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

public final class PlayerDataService {

    private final Database db;
    private final Plugin plugin;
    private final Logger log;
    /**
     * 비동기 flush 스레드와 메인 스레드가 동시에 순회/수정하므로 반드시 동시성 맵을 쓴다.
     * (이전의 fastutil synchronize 래퍼는 순회 시 수동 락이 필요해 flush 중 CME 위험이 있었다.)
     */
    private final ConcurrentHashMap<UUID, PlayerStats> cache = new ConcurrentHashMap<>();
    /** UUID별 저장 체인 — 퇴장 저장이 끝나기 전 재접속 load가 구버전을 읽는 레이스 방지. */
    private final ConcurrentHashMap<UUID, CompletableFuture<Void>> pendingSaves = new ConcurrentHashMap<>();
    /** 캐시에서 빠졌지만 아직 DB에 반영되지 않은 퇴장 스냅샷. 실패한 저장도 여기 남긴다. */
    private final ConcurrentHashMap<UUID, PlayerStats> detachedDirty = new ConcurrentHashMap<>();
    /** queueSave 가 올릴 때마다 증가. 읽기 도중 퇴장 저장이 생기면 그 스냅샷은 버린다. */
    private final ConcurrentHashMap<UUID, Long> saveEpoch = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Object> publishGates = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, AtomicInteger> activeLoads = new ConcurrentHashMap<>();
    /**
     * DB 읽기가 끝난 뒤, 캐시에 반영하기 전에 실행된다. 운영 경로는 null.
     * 테스트가 그 사이에 unload 가 캐시를 지우고 저장을 예약하는 창을 연다.
     */
    public static volatile Runnable beforeStatsPublish;
    private final ExecutorService io;
    private volatile boolean shuttingDown;
    private org.bukkit.scheduler.BukkitTask flushTask;

    public PlayerDataService(Database db, Plugin plugin) {
        this.db = db;
        this.plugin = plugin;
        this.log = plugin.getLogger();
        this.io = db.ioExecutor();
    }

    public void start() {
        flushTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::flushDirty, 100L, 100L);
    }

    /**
     * 온라인 플레이어의 스탯. 정상 흐름에서는 pre-login 단계의 {@link #load}가 항상 먼저 채운다.
     * 캐시에 없으면(로드 예외/레이스) DB 상태를 모르는 것이므로 저장이 차단된 임시 객체를 돌려준다
     * — 빈 기본값이 실제 DB 행을 0으로 덮어쓰는 데이터 손실을 원천 차단.
     */
    public PlayerStats get(UUID uuid) {
        return cache.computeIfAbsent(uuid, id -> {
            log.warning("[Meteus] stats requested before load for " + id + " — using unsaved placeholder.");
            PlayerStats placeholder = new PlayerStats(id);
            placeholder.setLoadFailed(true);
            return placeholder;
        });
    }

    /** 캐시 조회만 한다(없으면 null). 표시/비동기 경로에서 퇴장한 플레이어 항목을 되살리지 않기 위해 사용. */
    public PlayerStats peek(UUID uuid) {
        return uuid != null ? cache.get(uuid) : null;
    }

    /** 로그인 거부 시 캐시를 비운다. 이전 세션의 미저장 전적은 재시도용으로 유지한다. */
    public void discard(UUID uuid) {
        if (uuid == null) return;
        synchronized (publishGate(uuid)) {
            saveEpoch.merge(uuid, 1L, Long::sum);
            PlayerStats removed = cache.remove(uuid);
            // A rejected reconnect must not erase a rescued or failed quit save.
            if (removed != null && removed.isDirty() && !removed.isLoadFailed()) {
                detachedDirty.put(uuid, removed);
            }
        }
        cleanupTrackingIfIdle(uuid);
    }

    /**
     * 전적 GUI 의 {@code (N등)} 표시용 순위 (1위 = 1). 기록이 0 이면 0 (= 순위 없음).
     * {@code player_stats} 를 한 번만 훑어 킬/데스/최고 연킬 순위를 함께 구한다.
     */
    public record Ranks(int kills, int deaths, int bestStreak) {
        public static final Ranks EMPTY = new Ranks(0, 0, 0);
    }

    /**
     * 밤티 스타일 전적 GUI 요약 데이터.
     */
    public record StatsSummary(
            int kills, int killsRank,
            int deaths, int deathsRank,
            int bestStreak, int bestStreakRank,
            int currentStreak,
            int dailyKills, int dailyKillsRank,
            int monthlyKills, int monthlyKillsRank,
            int dailyDeaths, int dailyDeathsRank,
            int monthlyDeaths, int monthlyDeathsRank
    ) {
        public static final StatsSummary EMPTY = new StatsSummary(
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    /**
     * 상세 전적 요약(일일/월간 킬데스 포함)을 비동기로 조회한다.
     */
    public CompletableFuture<StatsSummary> statsSummaryAsync(UUID uuid) {
        try {
            PlayerStats stats = peek(uuid);
            int kills = stats != null ? stats.getKills() : 0;
            int deaths = stats != null ? stats.getDeaths() : 0;
            int best = stats != null ? stats.getBestKillstreak() : 0;
            int current = stats != null ? stats.getCurrentKillstreak() : 0;
            return CompletableFuture.supplyAsync(() -> querySummary(uuid, kills, deaths, best, current), io)
                    .exceptionally(t -> new StatsSummary(kills, 0, deaths, 0, best, 0, current, 0, 0, 0, 0, 0, 0, 0, 0));
        } catch (Throwable t) {
            return CompletableFuture.completedFuture(StatsSummary.EMPTY);
        }
    }

    private StatsSummary querySummary(UUID uuid, int kills, int deaths, int best, int current) {
        String uStr = uuid.toString();
        long todayStart = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        long monthStart = java.time.YearMonth.now().atDay(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();

        int kRank = 0, dRank = 0, bRank = 0;
        int dKills = 0, mKills = 0, dDeaths = 0, mDeaths = 0;
        int dKillsRank = 0, mKillsRank = 0, dDeathsRank = 0, mDeathsRank = 0;

        try (Connection c = db.getConnection()) {
            // 1. 전체 순위
            String sql1 = "SELECT"
                    + " (SELECT COUNT(*) FROM player_stats WHERE kills > ?),"
                    + " (SELECT COUNT(*) FROM player_stats WHERE deaths > ?),"
                    + " (SELECT COUNT(*) FROM player_stats WHERE best_killstreak > ?)";
            try (PreparedStatement ps = c.prepareStatement(sql1)) {
                ps.setInt(1, kills);
                ps.setInt(2, deaths);
                ps.setInt(3, best);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        kRank = kills > 0 ? rs.getInt(1) + 1 : 0;
                        dRank = deaths > 0 ? rs.getInt(2) + 1 : 0;
                        bRank = best > 0 ? rs.getInt(3) + 1 : 0;
                    }
                }
            }

            // 2. 일일/월간 킬
            String sql2 = "SELECT"
                    + " (SELECT COUNT(*) FROM kill_log WHERE killer_uuid = ? AND ts >= ?),"
                    + " (SELECT COUNT(*) FROM kill_log WHERE killer_uuid = ? AND ts >= ?)";
            try (PreparedStatement ps = c.prepareStatement(sql2)) {
                ps.setString(1, uStr);
                ps.setLong(2, todayStart);
                ps.setString(3, uStr);
                ps.setLong(4, monthStart);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        dKills = rs.getInt(1);
                        mKills = rs.getInt(2);
                    }
                }
            }

            // 3. 일일/월간 데스
            String sql3 = "SELECT"
                    + " (SELECT COUNT(*) FROM kill_log WHERE victim_uuid = ? AND ts >= ?),"
                    + " (SELECT COUNT(*) FROM kill_log WHERE victim_uuid = ? AND ts >= ?)";
            try (PreparedStatement ps = c.prepareStatement(sql3)) {
                ps.setString(1, uStr);
                ps.setLong(2, todayStart);
                ps.setString(3, uStr);
                ps.setLong(4, monthStart);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        dDeaths = rs.getInt(1);
                        mDeaths = rs.getInt(2);
                    }
                }
            }

            // 4. 일일/월간 킬 순위 (기록이 있을 때만)
            if (dKills > 0) {
                String rankSql = "SELECT COUNT(*) FROM (SELECT killer_uuid, COUNT(*) as c FROM kill_log WHERE ts >= ? GROUP BY killer_uuid HAVING c > ?)";
                try (PreparedStatement ps = c.prepareStatement(rankSql)) {
                    ps.setLong(1, todayStart);
                    ps.setInt(2, dKills);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) dKillsRank = rs.getInt(1) + 1;
                    }
                }
            }
            if (mKills > 0) {
                String rankSql = "SELECT COUNT(*) FROM (SELECT killer_uuid, COUNT(*) as c FROM kill_log WHERE ts >= ? GROUP BY killer_uuid HAVING c > ?)";
                try (PreparedStatement ps = c.prepareStatement(rankSql)) {
                    ps.setLong(1, monthStart);
                    ps.setInt(2, mKills);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) mKillsRank = rs.getInt(1) + 1;
                    }
                }
            }
            // 데스 순위는 킬과 같은 동순위 규칙(더 많은 사람 수 + 1). victim_uuid 로 세지 않으면
            // 전적 GUI 의 하루/한달 데스 순위가 기록이 있어도 0 으로 남는다.
            if (dDeaths > 0) {
                String rankSql = "SELECT COUNT(*) FROM (SELECT victim_uuid, COUNT(*) as c FROM kill_log WHERE ts >= ? GROUP BY victim_uuid HAVING c > ?)";
                try (PreparedStatement ps = c.prepareStatement(rankSql)) {
                    ps.setLong(1, todayStart);
                    ps.setInt(2, dDeaths);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) dDeathsRank = rs.getInt(1) + 1;
                    }
                }
            }
            if (mDeaths > 0) {
                String rankSql = "SELECT COUNT(*) FROM (SELECT victim_uuid, COUNT(*) as c FROM kill_log WHERE ts >= ? GROUP BY victim_uuid HAVING c > ?)";
                try (PreparedStatement ps = c.prepareStatement(rankSql)) {
                    ps.setLong(1, monthStart);
                    ps.setInt(2, mDeaths);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) mDeathsRank = rs.getInt(1) + 1;
                    }
                }
            }
        } catch (SQLException e) {
            log.warning("[Meteus] Failed to query stats summary for " + uuid + ": " + e.getMessage());
        }

        return new StatsSummary(
                kills, kRank, deaths, dRank, best, bRank, current,
                dKills, dKillsRank, mKills, mKillsRank,
                dDeaths, dDeathsRank, mDeaths, mDeathsRank
        );
    }

    /**
     * 킬/데스/최고 연킬 전체 순위를 비동기로 조회한다.
     * GUI 를 여는 순간에만 호출되고, 실패해도 {@link Ranks#EMPTY} 로 떨어져 화면은 정상 표시된다.
     */
    public CompletableFuture<Ranks> ranksAsync(UUID uuid) {
        try {
            PlayerStats stats = peek(uuid);
            int kills = stats != null ? stats.getKills() : 0;
            int deaths = stats != null ? stats.getDeaths() : 0;
            int best = stats != null ? stats.getBestKillstreak() : 0;
            if (kills <= 0 && deaths <= 0 && best <= 0) return CompletableFuture.completedFuture(Ranks.EMPTY);
            return CompletableFuture.supplyAsync(() -> queryRanks(kills, deaths, best), io)
                    .exceptionally(t -> Ranks.EMPTY);
        } catch (Throwable t) {
            // 순위는 표시용 — 어떤 이유로 실패해도 GUI 는 정상으로 열려야 한다.
            return CompletableFuture.completedFuture(Ranks.EMPTY);
        }
    }

    private Ranks queryRanks(int kills, int deaths, int best) {
        String sql = "SELECT"
                + " (SELECT COUNT(*) FROM player_stats WHERE kills > ?),"
                + " (SELECT COUNT(*) FROM player_stats WHERE deaths > ?),"
                + " (SELECT COUNT(*) FROM player_stats WHERE best_killstreak > ?)";
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, kills);
            ps.setInt(2, deaths);
            ps.setInt(3, best);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return Ranks.EMPTY;
                // 동점자는 같은 순위로 두고, 0 기록은 순위를 표시하지 않는다.
                return new Ranks(
                        kills > 0 ? rs.getInt(1) + 1 : 0,
                        deaths > 0 ? rs.getInt(2) + 1 : 0,
                        best > 0 ? rs.getInt(3) + 1 : 0);
            }
        } catch (SQLException e) {
            log.warning("[Meteus] Failed to query ranks: " + e.getMessage());
            return Ranks.EMPTY;
        }
    }

    public CompletableFuture<PlayerStats> load(UUID uuid, String name) {
        if (uuid == null) return CompletableFuture.completedFuture(null);
        activeLoads.computeIfAbsent(uuid, k -> new AtomicInteger()).incrementAndGet();
        return loadAfterQuitSave(uuid, name, 0).whenComplete((r, t) -> {
            AtomicInteger cnt = activeLoads.get(uuid);
            if (cnt != null && cnt.decrementAndGet() <= 0) {
                activeLoads.remove(uuid, cnt);
                cleanupTrackingIfIdle(uuid);
            }
        });
    }

    private void cleanupTrackingIfIdle(UUID uuid) {
        if (uuid == null) return;
        if (!cache.containsKey(uuid)
                && !detachedDirty.containsKey(uuid)
                && !pendingSaves.containsKey(uuid)
                && !activeLoads.containsKey(uuid)) {
            saveEpoch.remove(uuid);
            publishGates.remove(uuid);
        }
    }

    private Object publishGate(UUID uuid) {
        return publishGates.computeIfAbsent(uuid, id -> new Object());
    }

    /**
     * 퇴장 저장이 큐에 있는 동안에는 그 저장이 끝난 뒤에 읽는다.
     * 읽기가 끝난 뒤 에폭이 바뀌었거나, 캐시 밖에 더러운 스냅샷이 있으면 DB 사본을 올리지 않는다.
     * 실패한 퇴장 저장은 행을 갱신하지 않으므로 메모리 스냅샷을 그대로 다시 캐시에 둔다.
     */
    private CompletableFuture<PlayerStats> loadAfterQuitSave(UUID uuid, String name, int attempt) {
        if (attempt > 32) {
            log.warning("[Meteus] loadAfterQuitSave exceeded max retries for " + uuid + " — returning unsaved placeholder.");
            PlayerStats placeholder = new PlayerStats(uuid);
            placeholder.setLoadFailed(true);
            return CompletableFuture.completedFuture(placeholder);
        }
        CompletableFuture<Void> pending = pendingSaves.get(uuid);
        if (pending != null && !pending.isDone() && attempt <= 16) {
            return pending.exceptionally(t -> null).thenCompose(v -> loadAfterQuitSave(uuid, name, attempt + 1));
        }
        long seen = saveEpoch.getOrDefault(uuid, 0L);
        try {
            return CompletableFuture.supplyAsync(() -> {
                PlayerStats fromDb = loadFromDb(uuid);
                Runnable hook = beforeStatsPublish;
                if (hook != null) hook.run();
                return publishLoaded(uuid, name, fromDb, seen);
            }, io).thenCompose(stats -> stats != null
                    ? CompletableFuture.completedFuture(stats)
                    : loadAfterQuitSave(uuid, name, attempt + 1));
        } catch (java.util.concurrent.RejectedExecutionException e) {
            PlayerStats placeholder = new PlayerStats(uuid);
            placeholder.setLoadFailed(true);
            return CompletableFuture.completedFuture(placeholder);
        }
    }

    /** @return 다시 읽어야 하면 null */
    private PlayerStats publishLoaded(UUID uuid, String name, PlayerStats fromDb, long seen) {
        synchronized (publishGate(uuid)) {
            PlayerStats rescued = detachedDirty.get(uuid);
            if (rescued != null && !rescued.isLoadFailed() && rescued.isDirty()) {
                detachedDirty.remove(uuid, rescued);
                rescued.setName(name);
                PlayerStats installed = cache.compute(uuid, (id, existing) -> {
                    if (existing == null || existing.isLoadFailed() || !existing.isDirty()) return rescued;
                    return existing;
                });
                if (installed != rescued && rescued.isDirty()) detachedDirty.put(uuid, rescued);
                return installed;
            }
            boolean pending = false;
            CompletableFuture<Void> inFlight = pendingSaves.get(uuid);
            if (inFlight != null && !inFlight.isDone()) pending = true;
            if (pending || saveEpoch.getOrDefault(uuid, 0L) != seen) {
                return null;
            }
            // DB에 저장된 이름과 같으면 dirty가 되지 않는다 → 접속할 때마다 불필요한 전체 저장(킷 DELETE/INSERT) 방지.
            fromDb.setName(name);
            // 느린 로드가 재접속자의 새 stats를 덮지 않도록 병합 (dirty면 기존 유지).
            return cache.compute(uuid, (id, existing) -> {
                if (existing == null) return fromDb;
                // 재조회가 실패해도 이미 있는 정상 프로필을 저장 금지로 바꾸지 않는다.
                // 바꾸면 그 세션의 킬이 flush/unload 에서 영구히 빠진다.
                if (fromDb.isLoadFailed()) return existing;
                // 저장이 막힌 임시 객체이거나 아직 변경이 없으면 방금 읽은 DB 상태로 교체.
                if (existing.isLoadFailed() || !existing.isDirty()) return fromDb;
                return existing;
            });
        }
    }

    private PlayerStats loadFromDb(UUID uuid) {
        PlayerStats stats = new PlayerStats(uuid);
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM player_stats WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    stats.setNameLoaded(rs.getString("name"));
                    stats.setKills(rs.getInt("kills"));
                    stats.setDeaths(rs.getInt("deaths"));
                    stats.setCurrentKillstreak(rs.getInt("current_killstreak"));
                    stats.setBestKillstreak(rs.getInt("best_killstreak"));
                    stats.setFirstJoin(rs.getInt("first_join") == 1);
                    try {
                        stats.setDefaultGoal(rs.getInt("default_goal"));
                    } catch (SQLException ignored) {
                        stats.setDefaultGoal(1);
                    }
                    String layouts = rs.getString("kit_layouts");
                    // 비어 있지 않은데 한 칸도 복원되지 않으면 손상이다. 빈 맵으로 저장하면 원본이 지워진다.
                    if (layouts != null && !layouts.isBlank()) {
                        Map<String, Map<Integer, Integer>> parsedLayouts = LayoutCodec.deserializeForStorage(layouts);
                        if (parsedLayouts.isEmpty()) {
                            stats.setLoadFailed(true);
                        } else {
                            stats.loadLayouts(layouts);
                        }
                    }
                }
            }

            try (PreparedStatement psKits = conn.prepareStatement(
                    "SELECT kit_id, preset_index, name, data, is_active FROM player_custom_kits WHERE uuid = ?")) {
                psKits.setString(1, uuid.toString());
                try (ResultSet rsKits = psKits.executeQuery()) {
                    while (rsKits.next()) {
                        String kitId = com.meteus.kit.KitRegistry.canonicalKitId(rsKits.getString("kit_id"));
                        int presetIdx = rsKits.getInt("preset_index");
                        String data = rsKits.getString("data");
                        int isActive = rsKits.getInt("is_active");
                        CustomKitData kitData = CustomKitData.deserialize(data);
                        if (kitData == null) {
                            // deserialize 는 깨진 페이로드를 삼키고 null 을 돌려준다. 예외가 아니면
                            // 아래 clearDirty 가 일부만 담긴 프로필을 저장 가능하게 만든다.
                            if (data != null && !data.isBlank()) stats.setLoadFailed(true);
                            continue;
                        }
                        stats.setCustomKit(kitId, presetIdx, kitData);
                        if (isActive == 1) {
                            stats.setActivePresetIndex(kitId, presetIdx);
                        }
                    }
                }
            }
        } catch (SQLException | RuntimeException e) {
            // 로드 실패(손상된 레이아웃/킷 데이터 포함)를 "신규 유저"로 취급하면 5초 뒤 빈 데이터가 실제 행을 덮어쓴다.
            log.warning("[Meteus] load failed for " + uuid + ": " + e);
            stats.setLoadFailed(true);
        }
        stats.clearDirty();
        return stats;
    }

    public void unload(UUID uuid) {
        if (uuid == null) return;
        // 캐시 제거는 퇴장 이벤트 스레드(메인)에서 즉시 수행한다.
        // 기존에는 제거가 IO 스레드로 미뤄져, 빠른 재접속의 load() 이후에 remove가 실행되면
        // 재접속자의 stats가 강제 퇴거되고 이후 빈 stats가 DB를 덮어쓰는 레이스가 있었다.
        // 제거와 저장 예약을 같은 락에서 끝낸다. 그 사이에 로드가 DB 사본을 올리지 못한다.
        synchronized (publishGate(uuid)) {
            PlayerStats stats = cache.remove(uuid);
            if (stats == null || !stats.isDirty() || stats.isLoadFailed()) {
                // clean unload: queueSave skipped, clean tracking after gate exits
            } else {
                detachedDirty.put(uuid, stats);
                queueSave(stats);
                return;
            }
        }
        cleanupTrackingIfIdle(uuid);
    }

    private void flushDirty() {
        if (shuttingDown) return;
        for (PlayerStats stats : cache.values()) {
            // 이미 저장이 진행/대기 중이면 같은 객체를 다시 줄 세우지 않는다(느린 DB에서 체인이 무한히 길어지는 것 방지).
            if (stats.isDirty() && !stats.isLoadFailed() && !pendingSaves.containsKey(stats.uuid())) {
                queueSave(stats);
            }
        }
        for (PlayerStats stats : detachedDirty.values()) {
            if (stats.isDirty() && !stats.isLoadFailed() && !pendingSaves.containsKey(stats.uuid())) {
                queueSave(stats);
            }
        }
    }

    /** 같은 UUID의 저장을 pendingSaves 체인으로 직렬화한다(늦은 flush가 최신 값을 덮어쓰는 것 방지). */
    private void queueSave(PlayerStats stats) {
        UUID uuid = stats.uuid();
        saveEpoch.merge(uuid, 1L, Long::sum);
        // 메인(퇴장)과 비동기(flush) 스레드가 동시에 체인을 잇더라도 원자적으로 연결되도록 compute 사용.
        CompletableFuture<Void> next = pendingSaves.compute(uuid, (id, prev) ->
                (prev != null ? prev.exceptionally(t -> null) : CompletableFuture.<Void>completedFuture(null))
                        .thenRunAsync(() -> saveInternal(stats), db.writerExecutor()));
        next.whenComplete((v, t) -> {
            pendingSaves.remove(uuid, next);
            cleanupTrackingIfIdle(uuid);
        });
    }

    public void saveAllBlocking() {
        List<PlayerStats> snapshot = new ArrayList<>(cache.values());
        for (PlayerStats extra : detachedDirty.values()) {
            boolean seen = false;
            for (PlayerStats already : snapshot) {
                if (already == extra) {
                    seen = true;
                    break;
                }
            }
            if (!seen) snapshot.add(extra);
        }
        for (PlayerStats stats : snapshot) {
            if (stats.isDirty() && !stats.isLoadFailed()) saveInternal(stats);
        }
    }

    public void shutdown() {
        shuttingDown = true;
        if (flushTask != null && !flushTask.isCancelled()) flushTask.cancel();
        // 퇴장 시 예약된 비동기 저장 체인이 남아 있으면 DB가 닫히기 전에 모두 기다린다.
        boolean pendingDrained = false;
        try {
            CompletableFuture<?>[] pending = pendingSaves.values().toArray(new CompletableFuture<?>[0]);
            if (pending.length > 0) {
                CompletableFuture.allOf(pending).get(15, java.util.concurrent.TimeUnit.SECONDS);
            }
            pendingDrained = true;
        } catch (Exception e) {
            log.warning("[Meteus] waiting for pending player saves failed: " + e);
        }
        // Run remaining dirty saves on the serialized DBWriter thread so they cannot race in-flight writes.
        try {
            CompletableFuture.runAsync(this::saveAllBlocking, db.writerExecutor())
                    .get(15, java.util.concurrent.TimeUnit.SECONDS);
        } catch (java.util.concurrent.RejectedExecutionException shutdownEx) {
            if (pendingDrained) {
                saveAllBlocking();
            }
        } catch (Exception e) {
            log.warning("[Meteus] shutdown saveAllBlocking timed out/failed: " + e);
            if (pendingDrained) {
                saveAllBlocking();
            }
        }
        // The shared query executor is owned and drained by Database.close().
    }

    private void saveInternal(PlayerStats stats) {
        if (stats.isLoadFailed()) return;
        long revisionAtStart = stats.revision();
        try (Connection conn = db.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement("""
                    INSERT INTO player_stats
                        (uuid, name, kills, deaths, current_killstreak, best_killstreak, first_join, default_goal, kit_layouts)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(uuid) DO UPDATE SET
                        name=excluded.name, kills=excluded.kills, deaths=excluded.deaths,
                        current_killstreak=excluded.current_killstreak, best_killstreak=excluded.best_killstreak,
                        first_join=excluded.first_join, default_goal=excluded.default_goal, kit_layouts=excluded.kit_layouts
                    """)) {
                    ps.setString(1, stats.uuid().toString());
                    ps.setString(2, stats.getName());
                    ps.setInt(3, stats.getKills());
                    ps.setInt(4, stats.getDeaths());
                    ps.setInt(5, stats.getCurrentKillstreak());
                    ps.setInt(6, stats.getBestKillstreak());
                    ps.setInt(7, stats.isFirstJoin() ? 1 : 0);
                    ps.setInt(8, stats.getDefaultGoal());
                    ps.setString(9, stats.serializeLayouts());
                    ps.executeUpdate();
                }

                try (PreparedStatement psDel = conn.prepareStatement("DELETE FROM player_custom_kits WHERE uuid = ?")) {
                    psDel.setString(1, stats.uuid().toString());
                    psDel.executeUpdate();
                }

                var allCustom = stats.getAllCustomKits();
                if (!allCustom.isEmpty()) {
                    try (PreparedStatement psIns = conn.prepareStatement(
                            "INSERT INTO player_custom_kits (uuid, kit_id, preset_index, name, data, is_active) VALUES (?, ?, ?, ?, ?, ?)")) {
                        for (var entry : allCustom.entrySet()) {
                            String kitId = entry.getKey();
                            int activeIdx = stats.getActivePresetIndex(kitId);
                            for (var presetEntry : entry.getValue().entrySet()) {
                                psIns.setString(1, stats.uuid().toString());
                                psIns.setString(2, kitId);
                                psIns.setInt(3, presetEntry.getKey());
                                psIns.setString(4, presetEntry.getValue().getName());
                                psIns.setString(5, presetEntry.getValue().serialize());
                                psIns.setInt(6, presetEntry.getKey() == activeIdx ? 1 : 0);
                                psIns.addBatch();
                            }
                        }
                        psIns.executeBatch();
                    }
                }
                conn.commit();
                // 저장 도중 새 변경이 없었을 때만 dirty 해제. (늦게 끝난 저장이 최신 변경을 clean 처리하지 않도록)
                stats.clearDirtyIfRevision(revisionAtStart);
                if (!stats.isDirty()) {
                    detachedDirty.remove(stats.uuid(), stats);
                } else if (cache.get(stats.uuid()) != stats) {
                    detachedDirty.put(stats.uuid(), stats);
                }
            } catch (Throwable t) {
                try {
                    conn.rollback();
                } catch (SQLException e) {
                    log.warning("[Meteus] rollback failed for " + stats.uuid() + ": " + e.getMessage());
                }
                throw t;
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException e) {
                    log.warning("[Meteus] restore autoCommit failed for " + stats.uuid() + ": " + e.getMessage());
                }
            }
        } catch (SQLException e) {
            stats.markDirty();
            retainDetachedIfUncached(stats);
            log.warning("[Meteus] save failed for " + stats.uuid() + ": " + e.getMessage());
        } catch (RuntimeException e) {
            stats.markDirty();
            retainDetachedIfUncached(stats);
            log.warning("[Meteus] save failed (data) for " + stats.uuid() + ": " + e.getMessage());
        }
    }

    /** 캐시에 없는 실패 스냅샷은 flush 가 다시 집을 수 있게 남겨 둔다. */
    private void retainDetachedIfUncached(PlayerStats stats) {
        if (stats.isLoadFailed()) return;
        if (cache.get(stats.uuid()) == stats) return;
        detachedDirty.put(stats.uuid(), stats);
    }
}
