package com.meteus.ui;

import com.meteus.config.FFAConfig;
import com.meteus.kit.Kit;
import com.meteus.rank.Rank;
import com.meteus.rank.RankService;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Paper 1.21.11 전용 디스플레이 서비스 (Bukkit Scoreboard 기반).
 *
 * <ul>
 *   <li>사이드바: 플레이어별 Scoreboard + Objective(SIDEBAR). 줄 수대로만 표시, 여백 패딩 없음.</li>
 *   <li>네임태그 {@code [랭크] 이름 | 킷}: 같은 보드 위 팀 prefix(랭크) / suffix(킷).
 *       입장/킷·랭크 변경/퇴장 시 전원 보드에 동기화.</li>
 *   <li>탭: playerListName 에 랭크 태그를 직접 붙인다. 커스텀 리스트 이름은 팀 접두사를
 *       덮어쓰므로, 머리 위 네임태그(팀 prefix)와 별도로 탭에도 {@code [ RANK ] 이름} 이 보이게 한다.
 *       팀 이름은 {@code r<정렬키>_<uuid>} 라서 OWNER → ADMIN → MODERATOR → YOUTUBER → 일반 순으로 정렬된다.</li>
 * </ul>
 */
public final class DisplayService {

    private static final String OBJ_NAME = "wh";
    private static final String HP_OBJ_NAME = "wh_hp";
    private static final int MAX_LINES = 15;
    private static final String[] ENTRIES = {
            "§0§r", "§1§r", "§2§r", "§3§r", "§4§r",
            "§5§r", "§6§r", "§7§r", "§8§r", "§9§r",
            "§a§r", "§b§r", "§c§r", "§d§r", "§e§r"
    };

    private final FFAConfig config;
    private final Component hubTitle;
    private final Component lobbyTitle;
    private final Component uhcTitle;
    private final Component potTitle;
    private final Component ffaTitle;
    private final Component rankedTitle;
    private final Component duelTitle;
    private final Component battleTitle;
    private final Component tabHeader;
    private final Component addressComponent;
    private final Map<UUID, Kit> kitOf = new ConcurrentHashMap<>();
    private final Map<UUID, Scoreboard> boards = new ConcurrentHashMap<>();
    private final Map<UUID, Component[]> lastSidebar = new ConcurrentHashMap<>();
    private final Map<Kit, Component> suffixCache = new ConcurrentHashMap<>();
    /** 랭크 접두사/사이드바 티어 줄은 값 가짓수가 적으므로 라벨별로 한 번만 만든다. */
    private final Map<Rank, Component> teamPrefixCache = new ConcurrentHashMap<>();
    /** 사이드바 종합 티어 줄 — 티어 라벨+레이팅이 같은 동안 재사용한다. */
    private final Map<String, Component> tierLineCache = new ConcurrentHashMap<>();
    /** 랭크 표시를 담당하는 서비스(기동 순서상 나중에 주입될 수 있어 null 허용). */
    private volatile RankService ranks;
    /** 1초 갱신 루프에서 동일 내용을 다시 만들지 않기 위한 값 시그니처 (FastUtil 호환 및 동시성 안전). */
    private final Map<UUID, Long> lastSidebarSignature = new ConcurrentHashMap<>();
    /** 메인 스레드의 동기 갱신이 진행 중인 오래된 워커 결과를 무효화한다. */
    private final Map<UUID, Long> sidebarGeneration = new ConcurrentHashMap<>();
    /** 탭 푸터는 온라인 수가 바뀔 때만 재전송. */
    private final Map<UUID, Integer> lastTabOnline = new ConcurrentHashMap<>();
    /** 복싱 타수/골든헤드 등 전투 액션바가 랭크 점수 액션바에 덮이지 않도록 짧은 유예 시각(ms)을 둔다. */
    private final Map<UUID, Long> actionBarSuppressedUntil = new ConcurrentHashMap<>();
    /** 이전 배치가 아직 진행 중이면 새 배치를 만들지 않는다 (랙 시 배치 무한 적체 방지). */
    private final java.util.concurrent.atomic.AtomicBoolean sidebarBatchInFlight =
            new java.util.concurrent.atomic.AtomicBoolean();
    private volatile String cachedTps = "20.0";
    private volatile long cachedTpsAt;
    private volatile Component cachedTabFooter;
    private volatile int cachedTabFooterOnline = -1;

    /**
     * 캡처한 불변 데이터만 렌더링하는 제한된 워커 풀. Bukkit 객체에는 접근하지 않는다.
     */
    private static final int SIDEBAR_WORKER_COUNT = Math.max(1,
            Math.min(8, Runtime.getRuntime().availableProcessors() / 4));
    private final java.util.concurrent.ExecutorService asyncSidebarExecutor =
            java.util.concurrent.Executors.newFixedThreadPool(
                    SIDEBAR_WORKER_COUNT,
                    r -> {
                        Thread t = new Thread(r, "Meteus-SidebarWorker");
                        t.setDaemon(true);
                        return t;
                    });

    /** 워커가 Bukkit/플러그인 상태를 다시 조회하지 않도록 메인 스레드에서 만든 입력값. */
    private record SidebarRenderInput(
            UUID playerUuid, long generation, int mode, String playerName, String tps,
            int kills, int deaths, int streak, int bestStreak, double winRate, int playerCount,
            String kitName, int myWins, int opponentWins, int targetWins, String opponentName,
            java.util.List<DuelParticipant> redTeam, java.util.List<DuelParticipant> blueTeam,
            java.util.List<com.meteus.ranked.TierPolicy.TierView> kitViews,
            com.meteus.ranked.TierPolicy.TierView overallTier,
            String teamALabel, String teamBLabel, String teamAColor, String teamBColor
    ) {}

    private record DuelParticipant(String name, int ping, boolean alive) {}

    /** 비동기 렌더링 결과 스냅샷 DTO */
    public record SidebarSnapshot(
            UUID playerUuid,
            long generation,
            Component title,
            List<Component> lines,
            long signature,
            boolean isRankedActionBar,
            Component actionBarMsg,
            /** 렌더링 당시의 모드 (0=랭크전, 1=로비, 2=난투장, 3=POT, 4=연습장, 5=듀얼, 6=폴백, 7=팀전). */
            int mode
    ) {}

    public DisplayService(FFAConfig config) {
        this.config = config;
        this.hubTitle = Text.mini("<gradient:#FFEB84:#FFB908><bold>METEUS</bold></gradient>");
        this.lobbyTitle = Text.mini("<gradient:#FFEB84:#FFB908><bold>METEUS</bold></gradient>");
        this.uhcTitle = Text.mini("<gradient:#55FF55:#C2FFC2><bold>난투장</bold></gradient>");
        this.potTitle = Text.mini("<gradient:#FF55FF:#FFC2FF><bold>POT</bold></gradient>");
        this.ffaTitle = Text.mini("<gradient:#55FFFF:#C2FFFF><bold>연습장</bold></gradient>");
        this.rankedTitle = Text.mini("<gradient:#FFAA00:#FF5500><bold>랭크전</bold></gradient>");
        this.duelTitle = Text.mini("<aqua><bold>듀얼</bold></aqua>");
        this.battleTitle = Text.mini("<aqua><bold>팀전</bold></aqua>");
        this.tabHeader = Text.mini("<newline><gradient:#FFEB84:#FFB908><bold>METEUS</bold></gradient> <dark_gray>|</dark_gray> <gray>PVP NETWORK</gray><newline>");
        this.addressComponent = Text.mini("<gray>" + escape(config.serverAddress()) + "</gray>");
    }

    public void invalidateKit(Kit kit) {
        if (kit != null) suffixCache.remove(kit);
    }

    /**
     * 킷 이름/색상이 관리자에 의해 변경됐을 때 이미 온라인인 플레이어의
     * 네임태그 팀 suffix와 탭 리스트 이름을 즉시 다시 반영한다.
     */
    public void refreshKitSuffix(Kit kit) {
        if (kit == null) return;
        invalidateKit(kit);
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (kitOf.get(player.getUniqueId()) != kit) continue;
            try {
                applyListName(player, kit);
                broadcastTeamToAll(player);
            } catch (Throwable ignored) {}
        }
    }

    /**
     * 랭크 서비스 주입 — 탭 정렬 키, 네임태그 접두사, 사이드바 종합 티어 줄의 표시 여부가 여기서 결정된다.
     * 기동 순서상 나중에 주입되므로 이미 온라인인 플레이어의 캐시를 함께 무효화한다.
     */
    public void setRanks(RankService ranks) {
        this.ranks = ranks;
        teamPrefixCache.clear();
        tierLineCache.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                invalidateSidebar(player);
            } catch (Throwable ignored) {}
        }
    }

    /** 랭크가 바뀐 플레이어의 탭/네임태그/사이드바를 즉시 다시 그린다. */
    public void refreshRank(Player player) {
        if (player == null || !player.isOnline()) return;
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            try {
                Scoreboard board = boards.get(viewer.getUniqueId());
                if (board == null) continue;
                upsertTeam(board, player, kitOf.get(player.getUniqueId()));
            } catch (Throwable ignored) {}
        }
        try {
            applyListName(player, kitOf.get(player.getUniqueId()));
        } catch (Throwable ignored) {}
        invalidateAndRefresh(player);
    }

    private Rank rankOf(UUID uuid) {
        RankService service = ranks;
        return service == null ? Rank.DEFAULT : service.rankOf(uuid);
    }

    /** 팀 prefix — 랭크 태그 {@code [ ADMIN ] }. 일반 유저는 빈 컴포넌트(기존 동작 유지). */
    private Component teamPrefix(Player player) {
        Rank rank = rankOf(player.getUniqueId());
        if (rank.isDefault()) return Component.empty();
        return teamPrefixCache.computeIfAbsent(rank, Rank::tag);
    }

    public void add(Player player, Kit kit) {
        if (player == null) return;
        if (kit != null) kitOf.put(player.getUniqueId(), kit);
        else kit = kitOf.get(player.getUniqueId());
        try {
            Scoreboard board = getOrCreateBoard(player);
            applyListName(player, kit);
            syncAllTeams(board);
            broadcastTeamToAll(player);
            lastSidebarSignature.remove(player.getUniqueId());
            lastSidebar.remove(player.getUniqueId());
            player.setScoreboard(board);
            // 현재 월드에 맞는 보드를 바로 그린다.
            // 예전에는 입장 직후 무조건 허브(킷/연속킬) 보드를 그려서, 로비에 잠깐
            // 연습장 분위기의 보드가 보이거나 1초 갱신 전까지 잘못된 보드가 남았다.
            com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
            if (wp != null) {
                updateAutoSidebar(player, wp);
            } else {
                showSidebar(player.getUniqueId(), board, hubTitle(), hubLines(kit, 0, 0));
            }
            sendTab(player);
        } catch (Throwable ignored) {}
    }

    public void add(Player player) {
        add(player, kitOf.get(player.getUniqueId()));
    }

    /** 전투 액션바(복싱 타수, 골든헤드, 시작 알림 등)가 랭크 점수 액션바에 덮이지 않게 일정 시간 유예한다. */
    public void suppressActionBar(UUID uuid, long millis) {
        if (uuid == null || millis <= 0L) return;
        long until = System.currentTimeMillis() + millis;
        actionBarSuppressedUntil.merge(uuid, until, Math::max);
    }

    private boolean isActionBarSuppressed(UUID uuid) {
        if (uuid == null) return false;
        Long until = actionBarSuppressedUntil.get(uuid);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            actionBarSuppressedUntil.remove(uuid, until);
            return false;
        }
        return true;
    }

    public void updateHpDisplay(Player player, boolean show) {
        if (player == null || !player.isOnline()) return;
        try {
            Scoreboard board = getOrCreateBoard(player);
            if (board == null) return;
            if (!show) {
                Objective existing = board.getObjective(HP_OBJ_NAME);
                if (existing != null) existing.unregister();
                return;
            }
            Objective obj = board.getObjective(HP_OBJ_NAME);
            if (obj == null) {
                obj = board.registerNewObjective(HP_OBJ_NAME, Criteria.HEALTH,
                        Component.text("❤", NamedTextColor.RED), org.bukkit.scoreboard.RenderType.INTEGER);
                obj.setDisplaySlot(DisplaySlot.BELOW_NAME);
            }
            for (Player target : Bukkit.getOnlinePlayers()) {
                try {
                    int hp = (int) Math.ceil(target.getHealth() + target.getAbsorptionAmount());
                    obj.getScore(target.getName()).setScore(Math.max(0, hp));
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    public void updateKit(Player player, Kit kit) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        Kit previous = kitOf.get(id);
        if (kit == null) {
            if (previous == null) return;
            kitOf.remove(id);
        } else {
            if (previous == kit) return;
            kitOf.put(id, kit);
        }
        try {
            applyListName(player, kit);
            broadcastTeamToAll(player);
        } catch (Throwable ignored) {}
    }

    /**
     * 로비/UHC/POT 등 연습장 밖에서 킷 네임태그를 제거한다.
     * 연습장에서 고른 킷이 로비 네임태그에 그대로 남던 버그의 핵심 수정.
     */
    public void clearKitTag(Player player) {
        if (player == null) return;
        if (kitOf.remove(player.getUniqueId()) == null) return;
        try {
            applyListName(player, null);
            broadcastTeamToAll(player);
        } catch (Throwable ignored) {}
    }

    /**
     * 월드 이동 직후 이전 월드의 사이드바 캐시를 버린다.
     * 캐시를 남겨두면 "내용이 같다"는 이유로 갱신이 생략되어
     * 로비에 연습장/듀얼 보드가 그대로 남는 문제가 생긴다.
     */
    public void invalidateSidebar(Player player) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        sidebarGeneration.merge(id, 1L, Long::sum);
        lastSidebar.remove(id);
        lastSidebarSignature.remove(id);
        lastTabOnline.remove(id);
    }

    /** 캐시를 버리고 현재 월드 기준 보드로 즉시 다시 그린다. */
    public void invalidateAndRefresh(Player player) {
        if (player == null || !player.isOnline()) return;
        invalidateSidebar(player);
        com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
        if (wp != null) {
            updateAutoSidebar(player, wp);
        }
    }

    public void hideSidebar(Player player) {
        if (player == null) return;
        Scoreboard board = boards.get(player.getUniqueId());
        if (board != null) {
            try {
                Objective obj = board.getObjective(OBJ_NAME);
                if (obj != null) {
                    obj.unregister();
                }
            } catch (Throwable ignored) {}
        }
        // 사이드바를 지웠으므로 "값이 같다"는 이유로 다음 갱신이 생략되면 빈 화면이 유지된다.
        // showSidebar 의 중복 렌더 스킵은 lastSidebar 만 비교하므로 두 캐시를 반드시 함께 버린다.
        // (시그니처만 지우면 이전과 똑같은 내용이 다시 렌더될 때 스킵되어, unregister 된
        //  Objective 가 재등록되지 않고 사이드바가 영구히 사라진 채로 남는다.)
        lastSidebar.remove(player.getUniqueId());
        lastSidebarSignature.remove(player.getUniqueId());
    }

    private String formatTps() {
        // 모든 플레이어가 같은 틱에 갱신되므로 0.5초 캐시로 String.format 호출을 1/N로 줄인다.
        long now = System.currentTimeMillis();
        if (now - cachedTpsAt < 500L) return cachedTps;
        try {
            double[] tps = Bukkit.getTPS();
            double cur = Math.min(20.0, Math.max(0.0, tps[0]));
            cachedTps = String.format(java.util.Locale.ROOT, "%.1f", cur);
        } catch (Throwable ignored) {
            cachedTps = "20.0";
        }
        cachedTpsAt = now;
        return cachedTps;
    }

    private static long signature(java.util.UUID uuid, int mode, int a, int b, int c, int d, int e, String tps) {
        long h = mode;
        h = h * 31 + a;
        h = h * 31 + b;
        h = h * 31 + c;
        h = h * 31 + d;
        h = h * 31 + e;
        h = h * 31 + (tps != null ? tps.hashCode() : 0);
        // 사이드바 상단 티어 줄은 모든 보드에 들어가므로, 티어/레이팅이 바뀌면
        // 모드와 무관하게 시그니처가 달라져야 다음 갱신에서 다시 그려진다.
        h = h * 31 + overallTierHash(uuid);
        return h;
    }

    /** Pure signature variant used by async renderers with a main-thread captured tier view. */
    private static long signature(UUID uuid, int mode, int a, int b, int c, int d, int e, String tps,
                                  com.meteus.ranked.TierPolicy.TierView overallTier) {
        long h = mode;
        h = h * 31 + a;
        h = h * 31 + b;
        h = h * 31 + c;
        h = h * 31 + d;
        h = h * 31 + e;
        h = h * 31 + (tps != null ? tps.hashCode() : 0);
        h = h * 31 + tierViewHash(overallTier);
        return h;
    }

    private static long tierViewHash(com.meteus.ranked.TierPolicy.TierView view) {
        if (view == null) return 0L;
        return 31L * (view.uiLabel() != null ? view.uiLabel().hashCode() : 0)
                + (view.placed() ? view.displayRating() : 0);
    }

    /** 사이드바 티어 줄(종합 티어) 변경 감지용 해시. 조회 실패 시 0. */
    private static long overallTierHash(java.util.UUID uuid) {
        com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
        com.meteus.ranked.RankedService rs = wp != null ? wp.rankedService() : null;
        if (rs == null || uuid == null) return 0L;
        try {
            com.meteus.ranked.TierPolicy.TierView v = rs.overallView(uuid);
            if (v == null) return 0L;
            return 31L * (v.uiLabel() != null ? v.uiLabel().hashCode() : 0) + (v.placed() ? v.displayRating() : 0);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private boolean sidebarUnchanged(UUID uuid, long sig) {
        Long previous = lastSidebarSignature.get(uuid);
        return previous != null && previous == sig;
    }

    /** 실제로 보드를 다시 그린 뒤에만 호출한다 (실패한 렌더로 캐시를 오염시키지 않기 위해). */
    private void markSidebarRendered(UUID uuid, long sig) {
        lastSidebarSignature.put(uuid, sig);
    }

    /** 사이드바 모드 → 월드 카테고리 (0/4/5/7=아레나, 2=난투장, 3=POT, 나머지=로비). */
    private static int modeCategory(int mode) {
        return switch (mode) {
            case 0, 4, 5, 7 -> 1;
            case 2 -> 2;
            case 3 -> 3;
            case 8 -> 4;
            default -> 0;
        };
    }

    /** 현재 월드의 카테고리. */
    private static int currentCategory(com.meteus.MeteusPlugin plugin, World world) {
        if (plugin == null) return 0;
        if (plugin.arenaService() != null && plugin.arenaService().isArenaWorld(world)) return 1;
        if (plugin.uhcService() != null && plugin.uhcService().isUhcWorld(world)) return 2;
        if (plugin.potService() != null && plugin.potService().isPotWorld(world)) return 3;
        if (plugin.underwaterService() != null && plugin.underwaterService().isWorld(world)) return 4;
        return 0;
    }

    /**
     * 메인 스레드에서 Bukkit/게임 상태를 불변 값으로 캡처한 뒤, 워커가 변경된 줄만 렌더링한다.
     * 모든 Scoreboard/Bukkit API 호출은 다시 메인 스레드에서만 수행한다.
     */
    public void scheduleAsyncSidebarUpdate(com.meteus.MeteusPlugin plugin) {
        if (plugin == null || !plugin.isEnabled() || asyncSidebarExecutor.isShutdown()) return;
        if (!sidebarBatchInFlight.compareAndSet(false, true)) return;

        try {
            String tps = formatTps();
            int uhcCount = plugin.uhcService() != null && plugin.uhcService().uhcWorld() != null
                    ? plugin.uhcService().uhcWorld().getPlayerCount() : 0;
            int potCount = plugin.potService() != null && plugin.potService().potWorld() != null
                    ? plugin.potService().potWorld().getPlayerCount() : 0;
            List<SidebarRenderInput> inputs = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player == null || !player.isOnline()) continue;
                try {
                    SidebarRenderInput input = captureSidebarInput(player, plugin, tps, uhcCount, potCount);
                    if (input != null) inputs.add(input);
                } catch (Throwable ignored) {}
            }
            if (inputs.isEmpty()) {
                sidebarBatchInFlight.set(false);
                return;
            }

            int workerCount = Math.min(inputs.size(), SIDEBAR_WORKER_COUNT);
            List<java.util.concurrent.CompletableFuture<List<SidebarSnapshot>>> parts = new ArrayList<>(workerCount);
            for (int worker = 0; worker < workerCount; worker++) {
                final int workerIndex = worker;
                parts.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    List<SidebarSnapshot> rendered = new ArrayList<>();
                    for (int i = workerIndex; i < inputs.size(); i += workerCount) {
                        try {
                            rendered.add(renderSnapshot(inputs.get(i)));
                        } catch (Throwable ignored) {}
                    }
                    return rendered;
                }, asyncSidebarExecutor));
            }
            java.util.concurrent.CompletableFuture.allOf(parts.toArray(java.util.concurrent.CompletableFuture[]::new))
                    .thenApply(ignored -> {
                        List<SidebarSnapshot> snapshots = new ArrayList<>(inputs.size());
                        for (var part : parts) snapshots.addAll(part.join());
                        return snapshots;
                    })
                    .whenComplete((snapshots, failure) -> {
                        if (failure != null || snapshots == null || snapshots.isEmpty() || !plugin.isEnabled()) {
                            sidebarBatchInFlight.set(false);
                            return;
                        }
                        try {
                            Bukkit.getScheduler().runTask(plugin, () -> {
                                try {
                                    if (!plugin.isEnabled()) return;
                                    if (lastSidebarSignature.size() > 32) {
                                        lastSidebarSignature.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
                                    }
                                    for (SidebarSnapshot snapshot : snapshots) {
                                        Player player = Bukkit.getPlayer(snapshot.playerUuid());
                                        if (player != null && player.isOnline()) applySnapshot(player, snapshot);
                                    }
                                } finally {
                                    // 적용까지 끝난 뒤 다음 배치를 허용해 오래된 보드가 최신 보드를 덮지 않게 한다.
                                    sidebarBatchInFlight.set(false);
                                }
                            });
                        } catch (Throwable ignored) {
                            sidebarBatchInFlight.set(false);
                        }
                    });
        } catch (Throwable ignored) {
            sidebarBatchInFlight.set(false);
        }
    }

    private SidebarRenderInput captureSidebarInput(Player player, com.meteus.MeteusPlugin plugin, String tps,
                                                    int uhcCount, int potCount) {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Sidebar input must be captured on the server thread");
        if (player == null || !player.isOnline() || plugin == null) return null;
        UUID uuid = player.getUniqueId();
        long generation = sidebarGeneration.merge(uuid, 1L, Long::sum);
        World world = player.getWorld();
        boolean inArena = plugin.arenaService() != null && plugin.arenaService().isArenaWorld(world);

        if (inArena && plugin.ffaManager() != null && plugin.ffaManager().isInFight(player)) {
            com.meteus.game.FightSession session = plugin.ffaManager().getFight(player);
            // 연습장 전투는 듀얼 보드로 바꾸지 않는다. 아래 연습장 보드를 그대로 쓴다.
            if (session != null && !session.isPractice()) {
                lastSidebarSignature.remove(uuid);
                UUID oppId = session.opponentOf(uuid);
                Player opponent = oppId != null ? Bukkit.getPlayer(oppId) : null;
                boolean rankedMatch = plugin.rankedService() != null && plugin.rankedService().isRankedMatch(uuid);
                String opponentName = opponent != null && opponent.isOnline() ? opponent.getName()
                        : (oppId != null && Bukkit.getOfflinePlayer(oppId).getName() != null
                        ? Bukkit.getOfflinePlayer(oppId).getName() : "상대");
                String kitName = session.kit() != null ? session.kit().displayName() : "-";
                if (rankedMatch) {
                    com.meteus.ranked.TierPolicy.TierView overallTier = null;
                    try {
                        overallTier = plugin.rankedService().overallView(uuid);
                    } catch (Throwable ignored) {}
                    return new SidebarRenderInput(uuid, generation, 0, player.getName(), tps,
                            0, 0, 0, 0, 0, 0, kitName, session.winsOf(uuid),
                            oppId != null ? session.winsOf(oppId) : 0,
                            session.targetWins(), opponentName, List.of(), List.of(), List.of(), overallTier,
                            null, null, null, null);
                }
                return new SidebarRenderInput(uuid, generation, 5, player.getName(), tps,
                        0, 0, 0, 0, 0, 0, kitName,
                        session.p1Wins(), session.p2Wins(), session.targetWins(), opponentName,
                        captureDuelTeam(session.p1()), captureDuelTeam(session.p2()), List.of(), null,
                        null, null, null, null);
            }
        }

        SidebarRenderInput battle = captureBattleInput(player, plugin, tps, generation);
        if (battle != null) return battle;

        com.meteus.data.PlayerStats stats = plugin.dataService() != null ? plugin.dataService().peek(uuid) : null;
        int kills = stats != null ? stats.getKills() : 0;
        int deaths = stats != null ? stats.getDeaths() : 0;
        int streak = stats != null ? stats.getCurrentKillstreak() : 0;
        int bestStreak = stats != null ? stats.getBestKillstreak() : 0;
        double winRate = stats != null ? stats.winRate() : 0.0;

        int mode;
        int count = 0;
        if (plugin.lobbyService() != null && plugin.lobbyService().isLobbyWorld(world)) {
            mode = 1;
        } else if (plugin.uhcService() != null && plugin.uhcService().isUhcWorld(world)) {
            mode = 2;
            count = uhcCount;
        } else if (plugin.potService() != null && plugin.potService().isPotWorld(world)) {
            mode = 3;
            count = potCount;
        } else if (plugin.underwaterService() != null && plugin.underwaterService().isWorld(world)) {
            mode = 8;
            count = plugin.underwaterService().world().getPlayerCount();
        } else if (inArena) {
            mode = 4;
        } else {
            mode = 6;
        }

        com.meteus.ranked.RankedService ranked = plugin.rankedService();
        com.meteus.ranked.TierPolicy.TierView overallTier = null;
        List<com.meteus.ranked.TierPolicy.TierView> kitViews = List.of();
        if (ranked != null) {
            try { overallTier = ranked.overallView(uuid); } catch (Throwable ignored) {}
            if (mode == 1 || mode == 6) {
                com.meteus.ranked.RankedData data = ranked.get(uuid);
                List<com.meteus.ranked.TierPolicy.TierView> captured = new ArrayList<>(LOBBY_KITS.length);
                for (String kit : LOBBY_KITS) {
                    try { captured.add(ranked.kitView(data, kit)); }
                    catch (Throwable ignored) { captured.add(null); }
                }
                kitViews = java.util.Collections.unmodifiableList(captured);
            }
        }

        int extra = switch (mode) {
            case 2, 3, 8 -> count;
            case 4 -> Double.hashCode(winRate);
            default -> 0;
        };
        long signature = signature(uuid, mode, kills, deaths, streak, bestStreak, extra, tps, overallTier);
        if ((mode == 1 || mode == 6) && ranked != null) signature = signature * 31 + rankedSignature(kitViews);
        int onlineCount = Bukkit.getOnlinePlayers().size();
        if (!java.util.Objects.equals(lastTabOnline.get(uuid), onlineCount)) {
            sendTab(player);
        }
        Long previous = lastSidebarSignature.get(uuid);
        if (previous != null && previous == signature) return null;
        return new SidebarRenderInput(uuid, generation, mode, player.getName(), tps, kills, deaths, streak,
                bestStreak, winRate, count, "-", 0, 0, 0, "상대", List.of(), List.of(), kitViews, overallTier,
                null, null, null, null);
    }

    /** 팀전 중이면 팀전 보드 입력. 아니면 null. 메인 스레드에서만 호출한다. */
    private SidebarRenderInput captureBattleInput(Player player, com.meteus.MeteusPlugin plugin, String tps, long generation) {
        if (player == null || plugin == null || plugin.socialServices() == null) return null;
        com.meteus.battle.PartyBattleService battle = plugin.socialServices().battle();
        if (battle == null || !battle.isInBattle(player)) return null;
        com.meteus.battle.BattleSession session = battle.sessionOf(player);
        if (session == null) return null;
        java.util.List<com.meteus.battle.BattleTeam> current = session.currentTeams();
        com.meteus.battle.BattleTeam teamA = !current.isEmpty() ? current.get(0)
                : (session.teams().isEmpty() ? null : session.teams().get(0));
        com.meteus.battle.BattleTeam teamB = current.size() > 1 ? current.get(1)
                : (session.teams().size() > 1 ? session.teams().get(1) : null);
        String kitName = session.kit() != null ? session.kit().displayName() : "-";
        String modeLabel = session.mode() != null ? session.mode().label() : "팀전";
        int match = Math.max(0, session.matchIndex() + 1);
        int total = Math.max(match, session.totalMatches());
        return new SidebarRenderInput(player.getUniqueId(), generation, 7, battle.progressLine(player), tps,
                0, 0, 0, 0, 0, 0, kitName, match, total, 0, modeLabel,
                captureBattleTeam(session, teamA), captureBattleTeam(session, teamB), List.of(), null,
                teamA != null ? teamA.label() + (teamA.contains(player.getUniqueId()) ? " (내 팀)" : "") : "1팀",
                teamB != null ? teamB.label() + (teamB.contains(player.getUniqueId()) ? " (내 팀)" : "") : "2팀",
                teamA != null ? teamA.colorTag() : "aqua", teamB != null ? teamB.colorTag() : "red");
    }

    private static List<DuelParticipant> captureBattleTeam(com.meteus.battle.BattleSession session,
                                                           com.meteus.battle.BattleTeam team) {
        if (session == null || team == null) return List.of();
        List<DuelParticipant> out = new ArrayList<>();
        for (java.util.UUID id : team.members()) {
            if (session.isWithdrawn(id)) continue;
            Player member = Bukkit.getPlayer(id);
            String name = team.nameOf(id);
            if ((name == null || name.isBlank()) && member != null) name = member.getName();
            if (name == null || name.isBlank()) name = "알 수 없음";
            int ping = 0;
            try {
                if (member != null) ping = member.getPing();
            } catch (Throwable ignored) {}
            boolean alive = member != null && member.isOnline() && !session.isEliminated(id);
            out.add(new DuelParticipant(name, ping, alive));
        }
        return out;
    }

    /** Bukkit 플레이어 값을 메인 스레드에서 평범한 불변 값으로 바꿔 워커로 전달한다. */
    private static List<DuelParticipant> captureDuelTeam(UUID playerId) {
        Player player = playerId != null ? Bukkit.getPlayer(playerId) : null;
        if (player == null || !player.isOnline()) return List.of();
        int ping;
        try { ping = player.getPing(); } catch (Throwable ignored) { ping = 0; }
        boolean alive;
        try { alive = !player.isDead(); } catch (Throwable ignored) { alive = false; }
        return List.of(new DuelParticipant(player.getName(), ping, alive));
    }

    /** 워커 스레드 전용: 이 경로에서는 Bukkit이나 게임 서비스 API를 호출하지 않는다. */
    private SidebarSnapshot renderSnapshot(SidebarRenderInput input) {
        UUID uuid = input.playerUuid();
        if (input.mode() == 5) {
            List<Component> lines = duelLines(input.kitName(), input.redTeam(), input.blueTeam(),
                    input.myWins(), input.opponentWins(), input.targetWins());
            return new SidebarSnapshot(uuid, input.generation(), duelTitle, lines, matchSignature(input), false, null, 5);
        }
        if (input.mode() == 7) {
            List<Component> lines = battleLines(input.opponentName(), input.kitName(),
                    input.teamALabel(), input.teamBLabel(), input.teamAColor(), input.teamBColor(), input.redTeam(), input.blueTeam(),
                    input.myWins(), input.opponentWins(), input.playerName());
            return new SidebarSnapshot(uuid, input.generation(), battleTitle, lines, matchSignature(input), false, null, 7);
        }

        // 랭크전은 사이드바를 쓰지 않고 액션바에 스코어만 띄운다.
        if (input.mode() == 0) {
            return new SidebarSnapshot(uuid, input.generation(), null, null, matchSignature(input), true,
                    rankedScoreBar(input.playerName(), input.myWins(), input.opponentName(), input.opponentWins()), 0);
        }

        int extra = switch (input.mode()) {
            case 2, 3, 8 -> input.playerCount();
            case 4 -> Double.hashCode(input.winRate());
            default -> 0;
        };
        long signature = signature(uuid, input.mode(), input.kills(), input.deaths(), input.streak(),
                input.bestStreak(), extra, input.tps(), input.overallTier());
        List<Component> lines;
        Component title;
        switch (input.mode()) {
            case 1 -> {
                title = lobbyTitle;
                lines = lobbyLines(input.kills(), input.deaths(), input.streak(), input.bestStreak(), input.kitViews(), input.tps());
                signature = signature * 31 + rankedSignature(input.kitViews());
            }
            case 2 -> {
                title = uhcTitle;
                lines = ffaOrPotOrUhcLines(input.kills(), input.deaths(), input.streak(), input.bestStreak(), input.playerCount(), input.tps());
            }
            case 3 -> {
                title = potTitle;
                lines = ffaOrPotOrUhcLines(input.kills(), input.deaths(), input.streak(), input.bestStreak(), input.playerCount(), input.tps());
            }
            case 8 -> {
                title = Text.mini("<gradient:#3399FF:#55FFFF><bold>수중전</bold></gradient>");
                lines = ffaOrPotOrUhcLines(input.kills(), input.deaths(), input.streak(), input.bestStreak(), input.playerCount(), input.tps());
            }
            case 4 -> {
                title = ffaTitle;
                lines = practiceLines(input.kills(), input.deaths(), input.winRate(), input.streak(), input.bestStreak(), input.tps());
            }
            default -> {
                title = lobbyTitle;
                lines = lobbyLines(input.kills(), input.deaths(), input.streak(), input.bestStreak(), input.kitViews(), input.tps());
                signature = signature * 31 + rankedSignature(input.kitViews());
            }
        }
        return new SidebarSnapshot(uuid, input.generation(), title, lines, signature, false, null, input.mode());
    }
    /**
     * 메인 스레드에서 렌더링 완료된 스냅샷 주입 (0.01ms 즉각 반영).
     */
    public void applySnapshot(Player player, SidebarSnapshot snap) {
        if (player == null || !player.isOnline() || snap == null) return;
        try {
            if (!java.util.Objects.equals(sidebarGeneration.get(snap.playerUuid()), snap.generation())) return;
            // 렌더링(비동기)과 적용(메인 스레드) 사이에 월드가 바뀐 경우, 이전 월드의 보드를
            // 덮어쓰지 않는다. (로비에 연습장/듀얼 보드가 뜨는 경쟁 상태 방지)
            com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
            if (wp != null) {
                if (snap.mode() == 7) {
                    boolean inBattle = wp.socialServices() != null && wp.socialServices().battle() != null
                            && wp.socialServices().battle().isInBattle(player);
                    if (!inBattle) {
                        lastSidebarSignature.remove(snap.playerUuid());
                        return;
                    }
                } else if (modeCategory(snap.mode()) != currentCategory(wp, player.getWorld())) {
                    lastSidebarSignature.remove(snap.playerUuid());
                    return;
                }
            }
            if (snap.isRankedActionBar()) {
                hideSidebar(player);
                boolean boxingMatch = wp != null && wp.ffaManager() != null
                        && wp.ffaManager().getFight(player) != null
                        && wp.ffaManager().getFight(player).kit() != null
                        && wp.ffaManager().getFight(player).kit().id().equalsIgnoreCase("BOXING");
                if (snap.actionBarMsg() != null && !boxingMatch && !isActionBarSuppressed(player.getUniqueId())) {
                    player.sendActionBar(snap.actionBarMsg());
                }
            } else if (snap.title() != null && snap.lines() != null) {
                Scoreboard board = getOrCreateBoard(player);
                if (board != null && showSidebar(snap.playerUuid(), board, snap.title(), snap.lines())) {
                    // 비동기 배치는 여러 스레드에서 완료 순서가 뒤바뀔 수 있다. 실제로 그린
                    // 스냅샷의 시그니처를 여기서 확정해야, 늦게 도착한 옛 스냅샷이 보드를 덮은 뒤
                    // 다음 틱이 "변경 없음"으로 스킵하며 낡은 보드가 남는 일을 막을 수 있다.
                    if (snap.signature() != 0L) markSidebarRendered(snap.playerUuid(), snap.signature());
                }
            }
            sendTab(player);
        } catch (Throwable ignored) {}
    }

    public void updateAutoSidebar(Player player, com.meteus.MeteusPlugin plugin) {
        if (player == null || !player.isOnline() || plugin == null) return;
        final UUID uuid = player.getUniqueId();
        sidebarGeneration.merge(uuid, 1L, Long::sum);
        World world = player.getWorld();
        boolean inArena = plugin.arenaService() != null && plugin.arenaService().isArenaWorld(world);

        // 1. 듀얼 / 랭크전. 연습장 전투는 여기 넣지 않는다 — 아래 연습장 보드를 유지한다.
        if (inArena && plugin.ffaManager() != null && plugin.ffaManager().isInFight(player)) {
            com.meteus.game.FightSession session = plugin.ffaManager().getFight(player);
            if (session != null && !session.isPractice()) {
                // 전투가 끝나면 연습장/로비 보드가 "값이 같다"로 스킵되지 않게 시그니처를 지운다.
                lastSidebarSignature.remove(player.getUniqueId());
                Player opp = Bukkit.getPlayer(session.opponentOf(player.getUniqueId()));
                boolean isRanked = plugin.rankedService() != null && plugin.rankedService().isRankedMatch(player.getUniqueId());
                if (isRanked) updateRankedSidebar(player, opp, session);
                else updateDuelSidebar(player, opp, session);
                return;
            }
        }
        if (showBattleSidebar(player, plugin)) return;

        Scoreboard board = getOrCreateBoard(player);
        if (board == null) return;

        String tps = formatTps();
        com.meteus.data.PlayerStats stats = plugin.dataService() != null ? plugin.dataService().peek(player.getUniqueId()) : null;
        int kills = stats != null ? stats.getKills() : 0;
        int deaths = stats != null ? stats.getDeaths() : 0;
        int streak = stats != null ? stats.getCurrentKillstreak() : 0;
        int bestStreak = stats != null ? stats.getBestKillstreak() : 0;

        // 2. 로비 월드
        if (plugin.lobbyService() != null && plugin.lobbyService().isLobbyWorld(world)) {
            com.meteus.ranked.RankedService rs = plugin.rankedService();
            com.meteus.ranked.RankedData rData = rs != null ? rs.get(player.getUniqueId()) : null;
            long sig = signature(uuid, 1, kills, deaths, streak, bestStreak, 0, tps) * 31 + rankedSignature(rs, rData);
            if (sidebarUnchanged(player.getUniqueId(), sig)) {
                sendTab(player);
                return;
            }
            List<Component> lines = lobbyLines(kills, deaths, streak, bestStreak, rs, rData, tps);
            if (showSidebar(player.getUniqueId(), board, lobbyTitle, lines)) {
                markSidebarRendered(player.getUniqueId(), sig);
            }
            sendTab(player);
            return;
        }

        // 3. 난투장 월드 (오픈월드 UHC)
        if (plugin.uhcService() != null && plugin.uhcService().isUhcWorld(world)) {
            int uhcCount = plugin.uhcService().uhcWorld() != null ? plugin.uhcService().uhcWorld().getPlayerCount() : 0;
            long sig = signature(uuid, 2, kills, deaths, streak, bestStreak, uhcCount, tps);
            if (sidebarUnchanged(player.getUniqueId(), sig)) {
                sendTab(player);
                return;
            }
            List<Component> lines = ffaOrPotOrUhcLines(kills, deaths, streak, bestStreak, uhcCount, tps);
            if (showSidebar(player.getUniqueId(), board, uhcTitle, lines)) {
                markSidebarRendered(player.getUniqueId(), sig);
            }
            sendTab(player);
            return;
        }

        // 4. POT 아레나 월드
        if (plugin.potService() != null && plugin.potService().isPotWorld(world)) {
            int potCount = plugin.potService().potWorld() != null ? plugin.potService().potWorld().getPlayerCount() : 0;
            long sig = signature(uuid, 3, kills, deaths, streak, bestStreak, potCount, tps);
            if (sidebarUnchanged(player.getUniqueId(), sig)) {
                sendTab(player);
                return;
            }
            List<Component> lines = ffaOrPotOrUhcLines(kills, deaths, streak, bestStreak, potCount, tps);
            if (showSidebar(player.getUniqueId(), board, potTitle, lines)) {
                markSidebarRendered(player.getUniqueId(), sig);
            }
            sendTab(player);
            return;
        }

        if (plugin.underwaterService() != null && plugin.underwaterService().isWorld(world)) {
            int count = plugin.underwaterService().world().getPlayerCount();
            long sig = signature(uuid, 8, kills, deaths, streak, bestStreak, count, tps);
            if (!sidebarUnchanged(uuid, sig)) {
                List<Component> lines = ffaOrPotOrUhcLines(kills, deaths, streak, bestStreak, count, tps);
                if (showSidebar(uuid, board, Text.mini("<gradient:#3399FF:#55FFFF><bold>수중전</bold></gradient>"), lines)) {
                    markSidebarRendered(uuid, sig);
                }
            }
            sendTab(player);
            return;
        }

        // 5. 1v1 연습장 / 아레나 월드 — 아레나에서만 연습장 보드를 쓴다.
        if (inArena) {
            double winRate = stats != null ? stats.winRate() : 0.0;
            long sig = signature(uuid, 4, kills, deaths, streak, bestStreak, Double.hashCode(winRate), tps);
            if (sidebarUnchanged(player.getUniqueId(), sig)) {
                sendTab(player);
                return;
            }
            List<Component> lines = practiceLines(kills, deaths, winRate, streak, bestStreak, tps);
            if (showSidebar(player.getUniqueId(), board, ffaTitle, lines)) {
                markSidebarRendered(player.getUniqueId(), sig);
            }
            sendTab(player);
            return;
        }

        // 6. 그 밖의 월드(기본 월드 등) → 로비 보드로 폴백.
        //    예전에는 여기서 연습장 보드가 그려져, 로비가 아닌 월드에서 "연습장" 사이드바가 뜨는 원인이었다.
        com.meteus.ranked.RankedService rs = plugin.rankedService();
        com.meteus.ranked.RankedData rData = rs != null ? rs.get(player.getUniqueId()) : null;
        long sig = signature(uuid, 6, kills, deaths, streak, bestStreak, 0, tps) * 31 + rankedSignature(rs, rData);
        if (sidebarUnchanged(player.getUniqueId(), sig)) {
            sendTab(player);
            return;
        }
        List<Component> lines = lobbyLines(kills, deaths, streak, bestStreak, rs, rData, tps);
        if (showSidebar(player.getUniqueId(), board, lobbyTitle, lines)) {
            markSidebarRendered(player.getUniqueId(), sig);
        }
        sendTab(player);
    }

    public void updateSidebar(Player player, Kit kit, int kills, int streak) {
        if (player == null) return;
        sidebarGeneration.merge(player.getUniqueId(), 1L, Long::sum);
        if (kit != null) kitOf.put(player.getUniqueId(), kit);
        try {
            Scoreboard board = getOrCreateBoard(player);
            showSidebar(player.getUniqueId(), board, hubTitle(), hubLines(kit, kills, streak));
            sendTab(player);
        } catch (Throwable ignored) {}
    }

    public void updateRankedSidebar(Player player, Player opponent, com.meteus.game.FightSession session) {
        if (player == null || session == null) return;
        sidebarGeneration.merge(player.getUniqueId(), 1L, Long::sum);
        com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
        if (wp == null || wp.arenaService() == null || !wp.arenaService().isArenaWorld(player.getWorld())) {
            if (wp != null) updateAutoSidebar(player, wp);
            return;
        }
        try {
            UUID oppId = session.opponentOf(player.getUniqueId());
            int myWins = session.winsOf(player.getUniqueId());
            int oppWins = oppId != null ? session.winsOf(oppId) : 0;
            String oppName = opponent != null ? opponent.getName()
                    : (oppId != null && Bukkit.getOfflinePlayer(oppId).getName() != null
                    ? Bukkit.getOfflinePlayer(oppId).getName() : "상대");
            // 랭크전에서는 스코어보드를 없애고 액션바에 현재 스코어만 표시한다.
            hideSidebar(player);
            boolean boxing = session.kit() != null && session.kit().id().equalsIgnoreCase("BOXING");
            if (!boxing && !isActionBarSuppressed(player.getUniqueId())) {
                player.sendActionBar(rankedScoreBar(player.getName(), myWins, oppName, oppWins));
            }
            sendTab(player);
        } catch (Throwable ignored) {}
    }

    /** 랭크전 액션바: {@code 닉 : 승 / 상대닉 : 승}. */
    private static Component rankedScoreBar(String self, int myWins, String opponent, int oppWins) {
        return Text.mini("<white>" + escape(self) + "</white> <gray>:</gray> <green><bold>" + myWins + "</bold></green>"
                + " <dark_gray>/</dark_gray> "
                + "<white>" + escape(opponent) + "</white> <gray>:</gray> <red><bold>" + oppWins + "</bold></red>");
    }

    /** 팀전이면 팀전 보드를 그리고 true. 팀전이 아니면 세대 번호를 건드리지 않는다. */
    private boolean showBattleSidebar(Player player, com.meteus.MeteusPlugin plugin) {
        if (player == null || plugin == null || plugin.socialServices() == null) return false;
        com.meteus.battle.PartyBattleService battle = plugin.socialServices().battle();
        if (battle == null || !battle.isInBattle(player)) return false;
        long generation = sidebarGeneration.merge(player.getUniqueId(), 1L, Long::sum);
        SidebarRenderInput input = captureBattleInput(player, plugin, formatTps(), generation);
        if (input == null) return false;
        try {
            SidebarSnapshot snap = renderSnapshot(input);
            Scoreboard board = getOrCreateBoard(player);
            if (board != null && snap.title() != null && snap.lines() != null) {
                showSidebar(player.getUniqueId(), board, snap.title(), snap.lines());
            }
            sendTab(player);
        } catch (Throwable ignored) {}
        return true;
    }

    public void updateDuelSidebar(Player player, Player opponent, com.meteus.game.FightSession session) {
        if (player == null || session == null) return;
        sidebarGeneration.merge(player.getUniqueId(), 1L, Long::sum);
        com.meteus.MeteusPlugin wpArena = com.meteus.MeteusPlugin.getInstance();
        // 연습장 전투와 랭크전은 듀얼 보드를 쓰지 않는다.
        if (session.isPractice()) {
            if (wpArena != null) updateAutoSidebar(player, wpArena);
            return;
        }
        if (wpArena != null && wpArena.rankedService() != null
                && wpArena.rankedService().isRankedMatch(player.getUniqueId())) {
            updateRankedSidebar(player, opponent, session);
            return;
        }
        // 아레나 밖(로비/난투장/POT)에서는 잔여 세션이 있어도 듀얼 보드를 띄우지 않는다.
        if (wpArena == null || wpArena.arenaService() == null
                || !wpArena.arenaService().isArenaWorld(player.getWorld())) {
            if (wpArena != null) updateAutoSidebar(player, wpArena);
            return;
        }
        try {

            Scoreboard board = getOrCreateBoard(player);
            String kitName = session.kit() != null ? session.kit().displayName() : "-";
            int targetWins = session.targetWins();

            List<DuelParticipant> redTeam = captureDuelTeam(session.p1());
            List<DuelParticipant> blueTeam = captureDuelTeam(session.p2());

            int p1Wins = session.p1Wins();
            int p2Wins = session.p2Wins();

            showSidebar(player.getUniqueId(), board, duelTitle, duelLines(kitName, redTeam, blueTeam, p1Wins, p2Wins, targetWins));
            sendTab(player);
        } catch (Throwable ignored) {}
    }

    public void updateTab(Player player) {
        if (player == null) return;
        try {
            sendTab(player);
        } catch (Throwable ignored) {}
    }

    /** 접속/퇴장 직후 모든 온라인 플레이어의 Tab 온라인 인원수를 즉시 갱신한다. */
    public void refreshOnlineTabCount() {
        for (Player online : Bukkit.getOnlinePlayers()) {
            updateTab(online);
        }
    }

    public void remove(Player player) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        kitOf.remove(id);
        boards.remove(id);
        lastSidebar.remove(id);
        lastSidebarSignature.remove(id);
        sidebarGeneration.remove(id);
        lastTabOnline.remove(id);
        actionBarSuppressedUntil.remove(id);
        String suffix = uuidSuffix(player);
        String entry = player.getName();
        // 전원 보드에서 내 팀 제거. 팀 이름에는 랭크 정렬 키가 들어가므로
        // 이름으로 직접 찾지 않고 "<uuid 접미사>" 로 끝나는 팀을 모두 정리한다.
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.getUniqueId().equals(id)) continue;
            try {
                // boards 에 없는 보드는 우리 팀이 존재할 수 없다(메인 보드 오염 방지).
                Scoreboard board = boards.get(viewer.getUniqueId());
                if (board == null) continue;
                removeTeamsFor(board, entry, suffix);
            } catch (Throwable ignored) {}
        }
        try {
            if (player.isOnline()) {
                player.playerListName(null);
                try {
                    player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    /** 보드에서 해당 UUID 의 팀(이전 랭크 팀 포함)을 모두 제거한다. */
    private static void removeTeamsFor(Scoreboard board, String entry, String suffix) {
        final String ending = "_" + suffix;
        for (Team team : new ArrayList<>(board.getTeams())) {
            if (!team.getName().endsWith(ending)) continue;
            try {
                if (team.hasEntry(entry)) team.removeEntry(entry);
                if (team.getEntries().isEmpty()) team.unregister();
            } catch (Throwable ignored) {}
        }
    }

    /** 랭크 변경으로 팀 이름(정렬 키)이 달라졌을 때 이전 팀에 남은 항목을 지운다. */
    private static void removeStaleTeams(Scoreboard board, String entry, String keepTeam, String suffix) {
        final String ending = "_" + suffix;
        for (Team team : new ArrayList<>(board.getTeams())) {
            if (team.getName().equals(keepTeam)) continue;
            if (!team.getName().endsWith(ending)) continue;
            try {
                if (team.hasEntry(entry)) team.removeEntry(entry);
                if (team.getEntries().isEmpty()) team.unregister();
            } catch (Throwable ignored) {}
        }
    }

    // ---------- board core ----------

    private Scoreboard getOrCreateBoard(Player player) {
        Scoreboard board = boards.get(player.getUniqueId());
        if (board == null) {
            var sm = Bukkit.getScoreboardManager();
            if (sm == null) return null;
            board = sm.getNewScoreboard();
            boards.put(player.getUniqueId(), board);
        }
        return board;
    }

    /** 사이드바를 줄 수 그대로 표시. 남는 구 스코어는 반드시 제거(여백줄 방지). */
    private boolean showSidebar(UUID uuid, Scoreboard board, Component title, List<Component> lines) {
        // 동일 내용 재렌더 스킵: refreshDisplays가 여러 경로에서 중복 호출돼도 패킷은 1회만.
        List<Component> rendered = withRankLine(uuid, lines);
        Component[] cached = lastSidebar.get(uuid);
        if (cached != null && cached.length == rendered.size() + 1
                && cached[0].equals(title) && equalsLines(cached, rendered)) {
            return true;
        }
        Component[] snapshot = new Component[rendered.size() + 1];
        snapshot[0] = title;
        for (int i = 0; i < rendered.size(); i++) snapshot[i + 1] = rendered.get(i);

        int count = Math.min(rendered.size(), Math.min(ENTRIES.length, MAX_LINES));
        Objective obj = board.getObjective(OBJ_NAME);
        if (obj == null) {
            try {
                obj = board.registerNewObjective(OBJ_NAME, Criteria.DUMMY, title);
            } catch (Throwable ignored) {}
            if (obj != null) {
                try {
                    obj.setDisplaySlot(DisplaySlot.SIDEBAR);
                } catch (Throwable ignored) {}
            }
        } else {
            try {
                obj.displayName(title);
            } catch (Throwable ignored) {}
        }
        if (obj == null) return false;
        // 현재 줄 기록.
        for (int i = 0; i < count; i++) {
            String entry = ENTRIES[i];
            Component line = rendered.get(i);
            if (line == null) line = Component.empty();
            try {
                var score = obj.getScore(entry);
                score.setScore(count - i);
                try {
                    score.customName(line);
                } catch (Throwable ignored) {
                }
            } catch (Throwable ignored) {}
        }
        // 남는 구 엔트리 제거.
        for (int i = count; i < ENTRIES.length; i++) {
            try {
                board.resetScores(ENTRIES[i]);
            } catch (Throwable ignored) {}
        }
        // Only remember the rendered lines after the objective and every score were applied. Caching
        // before a failed objective registration made the next update think the sidebar was current.
        lastSidebar.put(uuid, snapshot);
        return true;
    }

    /** 내 보드에 전원 팀이 있도록 동기화 (구→신). */
    private void syncAllTeams(Scoreboard board) {
        for (Player target : Bukkit.getOnlinePlayers()) {
            try {
                upsertTeam(board, target, kitOf.get(target.getUniqueId()));
            } catch (Throwable ignored) {}
        }
    }

    /** 전원 보드에 내 팀을 반영 (신→구). */
    private void broadcastTeamToAll(Player target) {
        Kit kit = kitOf.get(target.getUniqueId());
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            try {
                Scoreboard board = getOrCreateBoard(viewer);
                upsertTeam(board, target, kit);
            } catch (Throwable ignored) {}
        }
    }

    private void upsertTeam(Scoreboard board, Player target, Kit kit) {
        String teamName = tagName(target);
        String entry = target.getName();
        Team team = board.getTeam(teamName);
        if (team == null) {
            // 랭크가 바뀌면 팀 이름(정렬 키)이 달라지므로, 새 팀을 만들기 전에 이전 팀을 정리한다.
            removeStaleTeams(board, entry, teamName, uuidSuffix(target));
            try {
                team = board.registerNewTeam(teamName);
            } catch (IllegalArgumentException dup) {
                team = board.getTeam(teamName);
                if (team == null) return;
            }
        }
        // 값이 같으면 다시 쓰지 않는다 — 팀 속성을 쓸 때마다 팀 갱신 패킷이 나가므로
        // 입장/킷 변경 시 (온라인 수 × 4) 개의 중복 패킷이 발생했다.
        try {
            Component prefix = teamPrefix(target);
            if (!prefix.equals(team.prefix())) team.prefix(prefix);
        } catch (Throwable ignored) {}
        try {
            NamedTextColor nameColor = rankOf(target.getUniqueId()).isDefault() ? NamedTextColor.GRAY : NamedTextColor.WHITE;
            // Team color is what colors the player's actual in-world nametag.
            // Use value equality because scoreboard implementations may return an
            // equivalent NamedTextColor instance rather than the same reference.
            if (!nameColor.equals(team.color())) team.color(nameColor);
        } catch (Throwable ignored) {}
        try {
            Component suffix = suffix(kit);
            if (!suffix.equals(team.suffix())) team.suffix(suffix);
        } catch (Throwable ignored) {}
        try {
            if (team.getOption(Team.Option.NAME_TAG_VISIBILITY) != Team.OptionStatus.ALWAYS) {
                team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.ALWAYS);
            }
        } catch (Throwable ignored) {}
        try {
            if (team.getOption(Team.Option.COLLISION_RULE) != Team.OptionStatus.NEVER) {
                team.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.NEVER);
            }
        } catch (Throwable ignored) {}
        try {
            if (!team.hasEntry(entry)) team.addEntry(entry);
        } catch (Throwable ignored) {}
    }

    // ---------- content builders ----------

    private Component hubTitle() {
        return hubTitle;
    }

    private static final String[] LOBBY_KITS = {"SWORD", "AXE", "UHC", "POT"};
    private static final String[] LOBBY_KIT_LABELS = {"🗡 소드", "🪓 도끼", "🪣 UHC", "🧪 POT"};

    /** 로비 사이드바 변경 감지용: 종목별 표시 티어/레이팅이 바뀌면 값이 달라진다. */
    private static long rankedSignature(com.meteus.ranked.RankedService rs, com.meteus.ranked.RankedData rData) {
        if (rs == null) return 0L;
        long h = 17;
        for (String kit : LOBBY_KITS) {
            com.meteus.ranked.TierPolicy.TierView v = null;
            try {
                v = rs.kitView(rData, kit);
            } catch (Throwable ignored) {}
            if (v == null) {
                h = h * 31 + 7;
                continue;
            }
            h = h * 31 + (v.uiLabel() != null ? v.uiLabel().hashCode() : 0);
            h = h * 31 + (v.placed() ? v.displayRating() : 0);
        }
        return h;
    }

    private static long rankedSignature(List<com.meteus.ranked.TierPolicy.TierView> views) {
        if (views == null || views.isEmpty()) return 0L;
        long h = 17;
        for (com.meteus.ranked.TierPolicy.TierView view : views) {
            if (view == null) {
                h = h * 31 + 7;
                continue;
            }
            h = h * 31 + (view.uiLabel() != null ? view.uiLabel().hashCode() : 0);
            h = h * 31 + (view.placed() ? view.displayRating() : 0);
        }
        return h;
    }

    /** 메인 스레드 갱신 경로에서도 동일한 순수 렌더러를 사용한다. */
    private List<Component> lobbyLines(int kills, int deaths, int streak, int bestStreak,
                                       com.meteus.ranked.RankedService rs,
                                       com.meteus.ranked.RankedData data, String tps) {
        if (rs == null) return lobbyLines(kills, deaths, streak, bestStreak, List.of(), tps);
        List<com.meteus.ranked.TierPolicy.TierView> views = new ArrayList<>(LOBBY_KITS.length);
        for (String kit : LOBBY_KITS) {
            try { views.add(rs.kitView(data, kit)); }
            catch (Throwable ignored) { views.add(null); }
        }
        return lobbyLines(kills, deaths, streak, bestStreak, java.util.Collections.unmodifiableList(views), tps);
    }

    private List<Component> lobbyLines(int kills, int deaths, int streak, int bestStreak,
                                       List<com.meteus.ranked.TierPolicy.TierView> kitViews, String tps) {
        List<Component> out = new ArrayList<>(13);
        out.add(Component.text(" "));
        out.add(Text.mini("<white>킬 : </white><yellow>" + kills + "</yellow>"));
        out.add(Text.mini("<white>데스 : </white><yellow>" + deaths + "</yellow>"));
        out.add(Text.mini("<white>현재 연킬 : </white><green>" + streak + "</green>"));
        out.add(Text.mini("<white>최대 연킬 : </white><green>" + bestStreak + "</green>"));
        out.add(Component.text("  "));

        for (int i = 0; i < LOBBY_KITS.length; i++) {
            Component line = Text.mini("<white>" + LOBBY_KIT_LABELS[i] + " : </white>");
            com.meteus.ranked.TierPolicy.TierView v =
                    kitViews != null && i < kitViews.size() ? kitViews.get(i) : null;
            if (v == null) {
                // 종목 하나의 조회가 실패해도 보드 전체가 비지 않도록 해당 줄만 대체한다.
                line = line.append(Text.legacy("§7-"));
            } else {
                line = line.append(Text.legacy(v.placed() ? v.uiLabel() + " §b" + v.displayRating() : v.uiLabel()));
            }
            out.add(line);
        }
        out.add(Component.text("   "));
        out.add(Text.mini("<white>TPS : </white><green>" + tps + "</green>"));
        out.add(addressComponent);
        out.add(Component.text("    ")); // 하단 여백 한 칸
        return out;
    }

    private List<Component> practiceLines(int kills, int deaths, double winRate, int streak, int bestStreak, String tps) {
        List<Component> out = new ArrayList<>(12);
        out.add(Component.text(" "));
        out.add(Text.mini("<white>킬 : </white><yellow>" + kills + "</yellow>"));
        out.add(Text.mini("<white>데스 : </white><yellow>" + deaths + "</yellow>"));
        out.add(Text.mini("<white>승률 : </white><yellow>" + String.format(java.util.Locale.ROOT, "%.1f%%", winRate) + "</yellow>"));
        out.add(Component.text("  ")); // 킬데스 승률과 연킬 중간 줄 띄움
        out.add(Text.mini("<white>현재 연킬 : </white><green>" + streak + "</green>"));
        out.add(Text.mini("<white>최대 연킬 : </white><green>" + bestStreak + "</green>"));
        out.add(Component.text("   "));
        out.add(Text.mini("<white>TPS : </white><green>" + tps + "</green>"));
        out.add(addressComponent);
        out.add(Component.text("    ")); // 하단 여백 한 칸
        return out;
    }

    private List<Component> ffaOrPotOrUhcLines(int kills, int deaths, int streak, int bestStreak, int count, String tps) {
        List<Component> out = new ArrayList<>(13);
        out.add(Component.text(" "));
        out.add(Text.mini("<white>킬 : </white><yellow>" + kills + "</yellow>"));
        out.add(Text.mini("<white>데스 : </white><yellow>" + deaths + "</yellow>"));
        int total = kills + deaths;
        double winRate = total > 0 ? ((double) kills / total) * 100.0 : 0.0;
        out.add(Text.mini("<white>승률 : </white><yellow>" + String.format(java.util.Locale.ROOT, "%.1f%%", winRate) + "</yellow>"));
        out.add(Component.text("  ")); // 킬데스 승률과 연킬 중간 줄 띄움
        out.add(Text.mini("<white>현재 연킬 : </white><green>" + streak + "</green>"));
        out.add(Text.mini("<white>최대 연킬 : </white><green>" + bestStreak + "</green>"));
        out.add(Text.mini("<white>플레이 인원 수 : </white><green>" + count + "명</green>"));
        out.add(Component.text("   "));
        out.add(Text.mini("<white>TPS : </white><green>" + tps + "</green>"));
        out.add(addressComponent);
        out.add(Component.text("    ")); // 하단 여백 한 칸
        return out;
    }

    private List<Component> rankedLines(String kitName, String self, int myWins, String opponent, int oppWins, int targetWins, String tps) {
        List<Component> out = new ArrayList<>(12);
        out.add(Component.text(" "));
        out.add(Text.mini("<white>킷 : </white><yellow>" + escape(kitName) + "</yellow>"));
        out.add(Text.mini("<white>" + escape(self) + " : </white><green>" + myWins + "</green>"));
        out.add(Text.mini("<white>" + escape(opponent) + " : </white><red>" + oppWins + "</red>"));
        out.add(Text.mini("<white>선승 : </white><gold>" + targetWins + "</gold>"));
        out.add(Component.text("  "));
        out.add(Text.mini("<white>TPS : </white><green>" + tps + "</green>"));
        out.add(addressComponent);
        out.add(Component.text("   "));
        return out;
    }

    private List<Component> battleLines(String modeLabel, String kitName, String teamA, String teamB,
                                        String colorA, String colorB,
                                        List<DuelParticipant> aTeam, List<DuelParticipant> bTeam,
                                        int match, int total, String status) {
        List<Component> out = new ArrayList<>(14);
        int combined = (aTeam != null ? aTeam.size() : 0) + (bTeam != null ? bTeam.size() : 0);
        // Four player rows + the rank line still leave room for the full footer (15 lines).
        boolean showIndividual = combined <= 4;
        out.add(Component.text(" "));
        out.add(Text.mini("<white>킷 : </white><yellow>" + escape(kitName) + "</yellow>"));
        out.add(Text.mini("<white>방식 : </white><yellow>" + escape(modeLabel) + "</yellow>"));
        out.add(Text.mini("<white>상태 : </white><yellow>" + escape(status) + "</yellow>"));
        appendTeamBlock(out, teamA == null ? "1팀" : teamA, colorA == null ? "aqua" : colorA, aTeam, showIndividual);
        appendTeamBlock(out, teamB == null ? "2팀" : teamB, colorB == null ? "red" : colorB, bTeam, showIndividual);
        if (total > 1) {
            out.add(Text.mini("<white>경기 : </white><gold>" + match + "</gold><gray>/</gray><gold>" + total + "</gold>"));
        }
        out.add(Component.text("  "));
        out.add(addressComponent);
        out.add(Component.text("   "));
        return out;
    }

    private static void appendTeamBlock(List<Component> out, String label, String color,
                                        List<DuelParticipant> team, boolean showIndividual) {
        List<DuelParticipant> members = team == null ? List.of() : team;
        long alive = members.stream().filter(DuelParticipant::alive).count();
        out.add(Text.mini("<" + color + ">" + escape(label) + " : </" + color
                + "><green>" + alive + "</green><gray>/</gray><white>" + members.size() + "명</white>"));
        if (showIndividual) {
            for (DuelParticipant member : members) {
                out.add(Text.mini("  <white>" + escape(member.name()) + " : </white><green>"
                        + member.ping() + "ms</green>" + (member.alive() ? "" : " <gray>탈락</gray>")));
            }
        }
    }

    private static long matchSignature(SidebarRenderInput input) {
        long h = input.mode();
        h = h * 31 + input.myWins();
        h = h * 31 + input.opponentWins();
        h = h * 31 + input.targetWins();
        h = h * 31 + (input.kitName() != null ? input.kitName().hashCode() : 0);
        h = h * 31 + (input.opponentName() != null ? input.opponentName().hashCode() : 0);
        h = h * 31 + (input.teamALabel() != null ? input.teamALabel().hashCode() : 0);
        h = h * 31 + (input.teamBLabel() != null ? input.teamBLabel().hashCode() : 0);
        h = h * 31 + (input.teamAColor() != null ? input.teamAColor().hashCode() : 0);
        h = h * 31 + (input.teamBColor() != null ? input.teamBColor().hashCode() : 0);
        if (input.mode() == 7) {
            h = h * 31 + (input.playerName() != null ? input.playerName().hashCode() : 0);
        }
        h = h * 31 + teamHash(input.redTeam());
        h = h * 31 + teamHash(input.blueTeam());
        return h;
    }

    private static long teamHash(List<DuelParticipant> team) {
        if (team == null) return 0L;
        long h = team.size();
        for (DuelParticipant member : team) {
            if (member == null) continue;
            h = h * 31 + (member.name() != null ? member.name().hashCode() : 0);
            h = h * 31 + member.ping();
            h = h * 31 + (member.alive() ? 1 : 0);
        }
        return h;
    }

    private List<Component> duelLines(String kitName, List<DuelParticipant> redTeam, List<DuelParticipant> blueTeam,
                                      int redScore, int blueScore, int targetWins) {
        List<Component> out = new ArrayList<>(15);
        out.add(Component.text(" "));
        out.add(Text.mini("<white>킷 : </white><yellow>" + escape(kitName) + "</yellow>"));

        boolean detail = (redTeam.size() <= 4 && blueTeam.size() <= 4 && (redTeam.size() + blueTeam.size()) <= 4);
        if (detail) {
            out.add(Text.mini("<red>레드팀 :</red>"));
            for (DuelParticipant p : redTeam) {
                out.add(Text.mini("  <white>" + escape(p.name()) + " : </white><green>" + p.ping() + "ms</green>"));
            }
            out.add(Text.mini("<blue>블루팀 :</blue>"));
            for (DuelParticipant p : blueTeam) {
                out.add(Text.mini("  <white>" + escape(p.name()) + " : </white><green>" + p.ping() + "ms</green>"));
            }
        } else {
            long redAlive = redTeam.stream().filter(DuelParticipant::alive).count();
            long blueAlive = blueTeam.stream().filter(DuelParticipant::alive).count();
            out.add(Text.mini("<red>레드팀 : </red><green>" + redAlive + "명</green>"));
            out.add(Text.mini("<blue>블루팀 : </blue><green>" + blueAlive + "명</green>"));
        }

        if (out.size() <= 9) out.add(Component.text(" "));
        out.add(Text.mini("<white>현재 스코어 : </white><gold>" + redScore + " - " + blueScore + "</gold>"));
        out.add(Text.mini("<white>승리 점수 : </white><yellow>" + targetWins + "</yellow>"));
        if (out.size() <= 11) out.add(Component.text("  "));
        out.add(addressComponent);
        out.add(Component.text("   ")); // 하단 여백 한 칸
        return out;
    }

    private List<Component> hubLines(Kit kit, int kills, int streak) {
        List<Component> out = new ArrayList<>(7);
        out.add(Component.text(" "));
        out.add(Text.mini("<white>킷 : </white><yellow>"
                + escape(kit == null ? "미선택" : kit.displayName()) + "</yellow>"));
        out.add(Text.mini("<white>킬 : </white><yellow>" + kills + "</yellow>"));
        out.add(Text.mini("<white>연속 : </white><green>" + streak + "</green>"));
        out.add(Component.text("  "));
        out.add(addressComponent);
        out.add(Component.text("   ")); // 하단 여백 한 칸
        return out;
    }

    // ---------- shared ----------

    private void applyListName(Player player, Kit kit) {
        try {
            Rank rank = rankOf(player.getUniqueId());
            NamedTextColor nameColor = rank.isDefault() ? NamedTextColor.GRAY : NamedTextColor.WHITE;
            Component name = Component.text(player.getName(), nameColor);
            // 1.21 탭은 display name 이 있으면 팀 접두사를 붙이지 않는다. 랭크는 여기 직접 넣는다.
            if (!rank.isDefault()) name = rank.tag().append(name);
            player.playerListName(name.append(suffix(kit)));
        } catch (Throwable ignored) {}
    }

    private void sendTab(Player player) {
        try {
            int online = Bukkit.getOnlinePlayers().size();
            Integer previous = lastTabOnline.get(player.getUniqueId());
            if (previous != null && previous == online) return;
            lastTabOnline.put(player.getUniqueId(), online);
            Component footer = cachedTabFooter;
            if (footer == null || cachedTabFooterOnline != online) {
                footer = Text.mini("<newline><gray>접속자 <dark_gray>»</dark_gray> <white>" + online
                        + "</white></gray><newline><gradient:#FFEB84:#FFB908>" + escape(config.serverAddress()) + "</gradient><newline>");
                cachedTabFooter = footer;
                cachedTabFooterOnline = online;
            }
            player.sendPlayerListHeaderAndFooter(tabHeader, footer);
        } catch (Throwable ignored) {}
    }

    private Component suffix(Kit kit) {
        if (kit == null) return Component.empty();
        return suffixCache.computeIfAbsent(kit, k ->
                Component.text(" | ", NamedTextColor.GRAY).append(Component.text(k.displayName(), k.color())));
    }

    /**
     * 사이드바 상단에 <b>종합 티어 한 줄</b>을 넣는다.
     *
     * <p>{@code 랭크: [티어]} 형식으로 한 줄만 보여준다
     * (예: {@code 랭크: §b[HT3]}, 배치 중이면 {@code 랭크: §7[배치 2/5]}).</p>
     *
     * <p>첫 줄이 여백이면 그 아래에, 아니면 맨 위에 넣고, 15줄을 넘으면 꼬리 여백을 잘라낸다.</p>
     */
    private List<Component> withRankLine(UUID uuid, List<Component> lines) {
        RankService service = ranks;
        if (service == null || lines == null || lines.isEmpty() || !service.config().sidebarLine()) return lines;
        Component tier = tierLine(uuid);
        if (tier == null) return lines;
        int insertAt = 0;
        if (lines.get(0) != null && Text.plain(lines.get(0)).isBlank()) insertAt = 1;
        List<Component> out = new ArrayList<>(lines.size() + 1);
        out.addAll(lines.subList(0, insertAt));
        out.add(tier);
        out.addAll(lines.subList(insertAt, lines.size()));
        if (out.size() > MAX_LINES) return new ArrayList<>(out.subList(0, MAX_LINES));
        return out;
    }

    /**
     * 사이드바에 표시할 종합 티어 줄. 랭크 서비스/랭크 데이터가 없으면 null (줄 생략).
     * 티어 이름(입문·썩은물 등)은 붙이지 않고 {@code 랭크: [티어]} 형식으로만 표시한다.
     * 배치를 마치기 전에는 티어 대신 배치 진행도({@code 랭크: [배치 2/5]})를 보여준다.
     */
    private Component tierLine(UUID uuid) {
        com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
        com.meteus.ranked.RankedService rs = wp != null ? wp.rankedService() : null;
        if (rs == null || uuid == null) return null;
        com.meteus.ranked.TierPolicy.TierView view;
        try {
            view = rs.overallView(uuid);
        } catch (Throwable ignored) {
            return null;
        }
        if (view == null) return null;
        // 라벨+레이팅이 같은 동안은 컴포넌트를 재사용한다(초당 재렌더 시 할당 절약).
        // 레이팅이 계속 바뀌면 키가 늘어나므로 커지면 한 번 비워 메모리를 고정한다.
        if (tierLineCache.size() > 512) tierLineCache.clear();
        String key = view.uiLabel() + '|' + (view.placed() ? view.displayRating() : -1);
        return tierLineCache.computeIfAbsent(key, k -> Text.legacy("§7랭크: " + view.uiLabel()));
    }

    private static boolean equalsLines(Component[] cached, List<Component> lines) {
        for (int i = 0; i < lines.size(); i++) {
            Component c = cached[i + 1];
            Component l = lines.get(i);
            if (c == null ? l != null : !c.equals(l)) return false;
        }
        return true;
    }

    /**
     * 팀 이름 = 랭크 정렬 키 + UUID 접미사.
     * 탭 목록은 클라이언트가 팀 이름 → 플레이어 이름 순으로 정렬하므로,
     * 정렬 키가 작은 랭크(OWNER)가 목록 맨 위에 온다.
     */
    private String tagName(Player player) {
        return "r" + rankOf(player.getUniqueId()).tabOrder() + "_" + uuidSuffix(player);
    }

    private static String uuidSuffix(Player player) {
        return player.getUniqueId().toString().replace("-", "").substring(0, 12);
    }

    /** 랭크 전투 점수 액션바. 닉네임은 MiniMessage로 해석하지 않는다. */
    public static Component rankedScoreLine(String self, int myWins, String opponent, int oppWins) {
        return Text.mini("<white><bold>" + escape(self) + "</bold> : <yellow>" + myWins
                + "</yellow> <dark_gray>/</dark_gray> <bold>" + escape(opponent)
                + "</bold> : <yellow>" + oppWins + "</yellow></white>");
    }

    private static String escape(String s) {
        if (s == null) return "";
        // Text.escape 와 동일한 규칙(백슬래시 먼저, 닫는 괄호는 이스케이프하지 않음).
        return com.meteus.util.Text.escape(s);
    }

    public void shutdown() {
        // 진행 중인 배치가 플러그인 비활성화 이후에 메인 스레드 작업을 예약하지 못하도록
        // 즉시 중단하고, 플레이어별 캐시/보드를 모두 버린다(리로드 시 누수 방지).
        try {
            asyncSidebarExecutor.shutdownNow();
            asyncSidebarExecutor.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable ignored) {}
        sidebarBatchInFlight.set(false);
        boards.clear();
        kitOf.clear();
        lastSidebar.clear();
        lastSidebarSignature.clear();
        sidebarGeneration.clear();
        lastTabOnline.clear();
        actionBarSuppressedUntil.clear();
        suffixCache.clear();
        tierLineCache.clear();
    }
}
