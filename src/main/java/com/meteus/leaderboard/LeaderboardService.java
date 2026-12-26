package com.meteus.leaderboard;

import com.meteus.MeteusPlugin;
import com.meteus.data.Database;
import com.meteus.lobby.LobbyService;
import com.meteus.ranked.RankedService;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

public final class LeaderboardService {

    public record LeaderboardRow(String name, int value, String detail) {}

    /** 타이틀 + 필터 + 구분선 + 10위 + 구분선 + 안내 */
    public static final int MAX_ROWS = 10;
    public static final int LINE_COUNT = MAX_ROWS + 5;
    private static final String SEPARATOR = "<dark_gray>────────────</dark_gray>";

    private final MeteusPlugin plugin;
    private final Database database;
    private final LobbyService lobbyService;
    private final RankedService rankedService;

    private final Map<String, LeaderboardHologram> holograms = new ConcurrentHashMap<>();
    /** 홀로그램별 최신 렌더 요청 번호 — 늦게 끝난 이전 필터의 결과가 최신 화면을 덮지 않게 한다. */
    private final Map<String, java.util.concurrent.atomic.AtomicLong> renderGeneration = new ConcurrentHashMap<>();
    /** 주기 갱신 중복 방지: 이전 조회가 끝나지 않았으면 다음 주기 조회를 쌓지 않는다(느린 DB에서 작업 폭증 방지). */
    private final java.util.Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final ExecutorService io;
    private BukkitTask updateTask;

    public LeaderboardService(MeteusPlugin plugin, Database database, LobbyService lobbyService, RankedService rankedService) {
        this.plugin = plugin;
        this.database = database;
        this.lobbyService = lobbyService;
        this.rankedService = rankedService;
        this.io = database.ioExecutor();
    }

    public void init() {
        purgeOrphanEntities();
        setupDefaultHolograms();

        // 3초마다 비동기 데이터 갱신 및 홀로그램 리프레시
        updateTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickUpdate, 20L, 60L);
        plugin.getLogger().info("[Leaderboard] 리더보드 홀로그램 4종 초기화 완료!");
    }

    public void shutdown() {
        if (updateTask != null && !updateTask.isCancelled()) {
            updateTask.cancel();
        }
        // The shared query executor is owned and drained by Database.close().
        for (LeaderboardHologram holo : holograms.values()) {
            holo.despawn();
        }
        holograms.clear();
        renderGeneration.clear();
        inFlight.clear();
        rowCache.clear();
        purgeOrphanEntities();
    }

    public LeaderboardHologram getHologramByEntity(Entity entity) {
        if (entity == null) return null;
        NamespacedKey key = new NamespacedKey(plugin, LeaderboardHologram.TAG_KEY);
        String id = entity.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id != null) {
            return holograms.get(id);
        }
        return null;
    }

    public boolean isTrackedEntity(UUID entityId) {
        for (LeaderboardHologram holo : holograms.values()) {
            if (holo.owns(entityId)) return true;
        }
        return false;
    }

    public MeteusPlugin plugin() { return plugin; }

    public Collection<LeaderboardHologram> getAllHolograms() {
        return Collections.unmodifiableCollection(holograms.values());
    }

    private void setupDefaultHolograms() {
        World world = lobbyService != null ? lobbyService.lobbyWorld() : null;
        if (world == null) world = Bukkit.getWorld("lobby");
        if (world == null) return;

        // 1. 현재 킬 수 리더보드: 58.5 93 -51.5 (우/좌클릭: 1일, 1달, 1년, 전체)
        Location locKills = new Location(world, 58.5, 93.0, -51.5);
        addHologram("kills", LeaderboardType.KILLS, locKills);

        // 2. 연킬 수 리더보드: 58.5 93 -47.5 (우/좌클릭: 1일, 1달, 1년, 전체)
        Location locStreak = new Location(world, 58.5, 93.0, -47.5);
        addHologram("streak", LeaderboardType.KILLSTREAK, locStreak);

        // 3. 현재 레이팅 랭킹: -37.5 93 -51.5 (우/좌클릭: SWORD, AXE, UHC, POT)
        Location locCategory = new Location(world, -37.5, 93.0, -51.5);
        addHologram("category_rating", LeaderboardType.CATEGORY_RATING, locCategory);

        // 4. 서버 전체 레이팅 랭킹: -37.5 93 -47.5 (전체 종합 랭킹)
        Location locOverall = new Location(world, -37.5, 93.0, -47.5);
        addHologram("overall_rating", LeaderboardType.OVERALL_RATING, locOverall);
    }

    private void addHologram(String id, LeaderboardType type, Location loc) {
        LeaderboardHologram holo = new LeaderboardHologram(plugin, id, type, loc);
        holograms.put(id, holo);
        if (loc != null && loc.getWorld() != null
                && loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
            holo.spawn();
        }
    }

    public void purgeOrphanEntities() {
        NamespacedKey key = new NamespacedKey(plugin, LeaderboardHologram.TAG_KEY);
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (entity.getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
                    entity.remove();
                }
            }
        }
    }

    public void handleClick(LeaderboardHologram holo, Player player, boolean isRightClick) {
        if (holo == null || player == null) return;

        if (isRightClick) {
            holo.nextFilter();
        } else {
            holo.prevFilter();
        }

        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1.0f, 1.2f);

        // 즉시 비동기 갱신 후 화면 반영 (클릭은 진행 중인 주기 갱신과 무관하게 바로 요청)
        renderSingle(holo, true);
    }

    public void tickUpdate() {
        // 홀로그램이 있는 로비에 아무도 없으면 DB 집계/엔티티 갱신을 하지 않는다.
        World world = lobbyService != null ? lobbyService.lobbyWorld() : null;
        if (world != null && world.getPlayerCount() == 0) return;
        for (LeaderboardHologram holo : holograms.values()) {
            Location loc = holo.location();
            if (loc == null || loc.getWorld() == null
                    || !loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
                continue;
            }
            renderSingle(holo, false);
        }
    }

    private void renderSingle(LeaderboardHologram holo, boolean force) {
        if (!force && !inFlight.add(holo.id())) return;
        if (force) inFlight.add(holo.id());
        // 필터는 요청 시점 값으로 고정한다(작업 도중 클릭으로 바뀌면 표/탭 표시가 서로 어긋났다).
        final String filter = holo.currentFilter();
        final long generation = renderGeneration
                .computeIfAbsent(holo.id(), k -> new java.util.concurrent.atomic.AtomicLong())
                .incrementAndGet();
        try {
            io.execute(() -> {
                List<Component> rendered;
                try {
                    List<LeaderboardRow> rows = fetchRows(holo.type(), filter);
                    rendered = buildHologramLines(holo, filter, rows);
                } catch (Throwable t) {
                    inFlight.remove(holo.id());
                    plugin.getLogger().warning("[Leaderboard] " + holo.id() + " 갱신 실패: " + t);
                    return;
                }
                if (!plugin.isEnabled()) {
                    // 플러그인 비활성/리로드 중에는 메인 태스크를 못 걸지만, inFlight 를 남기면
                    // 재활성화 후 이 홀로그램이 영구히 갱신되지 않는다.
                    inFlight.remove(holo.id());
                    return;
                }
                try {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        inFlight.remove(holo.id());
                        if (!holograms.containsKey(holo.id())) return;
                        var latest = renderGeneration.get(holo.id());
                        if (latest != null && latest.get() != generation) return; // 더 새 요청이 있음
                        Location loc = holo.location();
                        if (loc == null || loc.getWorld() == null
                                || !loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
                            return;
                        }
                        holo.updateDisplay(rendered);
                    });
                } catch (Throwable t) {
                    inFlight.remove(holo.id());
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            inFlight.remove(holo.id());
        }
    }

    /** 집계 결과 캐시 수명. 홀로그램은 3초마다 갱신되지만 순위표가 그만큼 자주 바뀔 필요는 없다. */
    private static final long ROW_CACHE_TTL_MS = 15_000L;
    private record CachedRows(long at, List<LeaderboardRow> rows) {}
    private final Map<String, CachedRows> rowCache = new ConcurrentHashMap<>();

    /**
     * kill_log는 계속 쌓이므로 "1년" 같은 기간 집계(GROUP BY)를 3초마다 × 홀로그램마다 다시 돌리면
     * DB 부하가 점점 커진다. 종류+필터별로 짧게 캐시해 같은 결과를 재사용한다(필터 전환 클릭도 즉시 응답).
     */
    private List<LeaderboardRow> fetchRows(LeaderboardType type, String filter) throws SQLException {
        String key = type.name() + '|' + filter;
        long nowMs = System.currentTimeMillis();
        CachedRows cached = rowCache.get(key);
        if (cached != null && nowMs - cached.at() < ROW_CACHE_TTL_MS) return cached.rows();
        List<LeaderboardRow> rows = List.copyOf(queryRowsStrict(type, filter));
        rowCache.put(key, new CachedRows(nowMs, rows));
        return rows;
    }

    private List<LeaderboardRow> queryRowsStrict(LeaderboardType type, String filter) throws SQLException {
        long now = System.currentTimeMillis();
        return switch (type) {
            case KILLS -> fetchKillsStrict(filter, now);
            case KILLSTREAK -> fetchStreaksStrict(filter, now);
            case CATEGORY_RATING -> fetchCategoryRating(filter);
            case OVERALL_RATING -> fetchOverallRating();
        };
    }

    private List<LeaderboardRow> queryRows(LeaderboardType type, String filter) {
        try {
            return queryRowsStrict(type, filter);
        } catch (SQLException e) {
            plugin.getLogger().warning("[Leaderboard] 집계 쿼리 실패(" + type + "/" + filter + "): " + e.getMessage());
            return List.of();
        }
    }

    private List<LeaderboardRow> fetchKillsStrict(String filter, long now) throws SQLException {
        List<LeaderboardRow> list = new ArrayList<>();
        if ("전체".equals(filter)) {
            String sql = "SELECT name, kills FROM player_stats WHERE kills > 0 ORDER BY kills DESC LIMIT 10";
            try (Connection conn = database.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new LeaderboardRow(rs.getString("name"), rs.getInt("kills"), "킬"));
                }
            }
            return list;
        }

        long threshold = switch (filter) {
            case "1일" -> now - 86_400_000L;
            case "1달" -> now - 86_400_000L * 30L;
            case "1년" -> now - 86_400_000L * 365L;
            default -> 0L;
        };

        String sql = """
            SELECT COALESCE(NULLIF((SELECT p.name FROM player_stats p WHERE p.uuid = kl.killer_uuid), ''), MAX(kl.killer_name)) as killer_name, COUNT(*) as cnt
            FROM kill_log kl
            WHERE kl.ts >= ?
            GROUP BY kl.killer_uuid
            ORDER BY cnt DESC
            LIMIT 10
        """;

        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, threshold);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new LeaderboardRow(rs.getString("killer_name"), rs.getInt("cnt"), "킬"));
                }
            }
        }

        return list;
    }

    private List<LeaderboardRow> fetchStreaksStrict(String filter, long now) throws SQLException {
        List<LeaderboardRow> list = new ArrayList<>();
        if ("전체".equals(filter)) {
            String sql = "SELECT name, best_killstreak FROM player_stats WHERE best_killstreak > 0 ORDER BY best_killstreak DESC LIMIT 10";
            try (Connection conn = database.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new LeaderboardRow(rs.getString("name"), rs.getInt("best_killstreak"), "연킬"));
                }
            }
            return list;
        }

        long threshold = switch (filter) {
            case "1일" -> now - 86_400_000L;
            case "1달" -> now - 86_400_000L * 30L;
            case "1년" -> now - 86_400_000L * 365L;
            default -> 0L;
        };

        String sql = """
            SELECT COALESCE(NULLIF((SELECT p.name FROM player_stats p WHERE p.uuid = kl.killer_uuid), ''), MAX(kl.killer_name)) as killer_name, MAX(kl.streak) as max_streak
            FROM kill_log kl
            WHERE kl.ts >= ?
            GROUP BY kl.killer_uuid
            ORDER BY max_streak DESC
            LIMIT 10
        """;

        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, threshold);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new LeaderboardRow(rs.getString("killer_name"), rs.getInt("max_streak"), "연킬"));
                }
            }
        }

        return list;
    }

    /** 선택한 기간의 행만 반환한다. 그 기간에 기록이 없으면 다른 기간으로 바꾸지 않는다. */
    public List<LeaderboardRow> rows(LeaderboardType type, String filter) {
        return queryRows(type, filter);
    }

    /** 종목별 레이팅 순위: 새 랭크 테이블(종목 인덱스) 기준. detail = 표시 티어 라벨(레거시 색 코드). */
    private List<LeaderboardRow> fetchCategoryRating(String kitId) {
        List<LeaderboardRow> list = new ArrayList<>();
        if (rankedService == null) return list;
        for (RankedService.LeaderRow r : rankedService.queryKitTop(kitId, MAX_ROWS)) {
            list.add(new LeaderboardRow(r.name(), (int) r.view().displayRating(), r.view().uiLabel()));
        }
        return list;
    }

    /** 서버 종합 순위: 공식 종목 판수 가중평균 종합 레이팅 + 종합 티어. */
    private List<LeaderboardRow> fetchOverallRating() {
        List<LeaderboardRow> list = new ArrayList<>();
        if (rankedService == null) return list;
        for (RankedService.LeaderRow r : rankedService.queryOverallTop(MAX_ROWS)) {
            list.add(new LeaderboardRow(r.name(), (int) r.view().displayRating(), r.view().uiLabel()));
        }
        return list;
    }

    /** 줄마다 별도 TextDisplay 로 그려지므로 항상 LINE_COUNT 개의 줄을 위에서 아래 순서로 반환한다. */
    private List<Component> buildHologramLines(LeaderboardHologram holo, String currentFilter, List<LeaderboardRow> rows) {
        List<Component> lines = new ArrayList<>(LINE_COUNT);

        // 1. 타이틀
        String title = switch (holo.type()) {
            case KILLS -> "<gradient:#FF5555:#FFAA00><bold>⚔ 킬 수 리더보드 ⚔</bold></gradient>";
            case KILLSTREAK -> "<gradient:#FF4500:#FFD700><bold>🔥 연킬 수 리더보드 🔥</bold></gradient>";
            case CATEGORY_RATING -> "<gradient:#00FFFF:#55FF55><bold>🛡 종목별 레이팅 🛡</bold></gradient>";
            case OVERALL_RATING -> "<gradient:#FFAA00:#FF5500><bold>👑 전체 레이팅 👑</bold></gradient>";
        };
        lines.add(Text.mini(title));

        // 2. 필터 선택 탭
        StringBuilder tabs = new StringBuilder();
        String[] filters = holo.type().filters();
        for (int i = 0; i < filters.length; i++) {
            String f = filters[i];
            if (i > 0) tabs.append(' ');
            if (f.equals(currentFilter)) {
                tabs.append("<yellow><bold><u>").append(f).append("</u></bold></yellow>");
            } else {
                tabs.append("<dark_gray>").append(f).append("</dark_gray>");
            }
        }
        lines.add(Text.mini(tabs.toString()));
        lines.add(Text.mini(SEPARATOR));

        // 3. 상위 10위 (기록이 없어도 줄 수를 고정해 홀로그램 높이를 유지)
        for (int i = 0; i < MAX_ROWS; i++) {
            if (i < rows.size()) {
                lines.add(buildRowLine(holo, rows.get(i), i + 1));
            } else if (rows.isEmpty() && i == 0) {
                lines.add(Text.mini("<gray>아직 기록이 없습니다.</gray>"));
            } else {
                lines.add(Component.empty());
            }
        }

        // 4. 하단 안내
        lines.add(Text.mini(SEPARATOR));
        lines.add(Text.mini(filters.length > 1
                ? "<gray>클릭하여 분류 변경</gray>"
                : "<gray>실시간 자동 갱신</gray>"));

        return lines;
    }

    private Component buildRowLine(LeaderboardHologram holo, LeaderboardRow row, int rank) {
        String rankColor = switch (rank) {
            case 1 -> "gold";
            case 2 -> "gray";
            case 3 -> "yellow";
            default -> "dark_gray";
        };
        boolean rating = holo.type() == LeaderboardType.OVERALL_RATING
                || holo.type() == LeaderboardType.CATEGORY_RATING;

        if (rating) {
            // detail = 티어 접두어(레거시 § 색상 코드 포함)
            Component line = Text.mini("<" + rankColor + ">" + rank + "</" + rankColor + "> ");
            if (row.detail() != null && !row.detail().isEmpty()) {
                line = line.append(Text.legacy(row.detail())).append(Component.space());
            }
            return line.append(Text.mini("<white>" + escape(row.name()) + "</white> <aqua>" + row.value() + "</aqua>"));
        }
        return Text.mini("<" + rankColor + ">" + rank + "</" + rankColor + "> <white>" + escape(row.name())
                + "</white> <yellow>" + row.value() + row.detail() + "</yellow>");
    }

    /** MiniMessage 태그로 오인될 수 있는 '<' 를 이스케이프한다. */
    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("<", "\\<");
    }
}
