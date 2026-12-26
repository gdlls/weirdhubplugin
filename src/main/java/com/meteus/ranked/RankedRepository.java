package com.meteus.ranked;

import com.meteus.data.Database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * 랭크 시스템 SQL 전담 (SQLite). 모든 메서드는 메인 스레드가 아닌 곳에서 호출한다.
 *
 * <p>스키마 v2: 종목별 행 정규화. 구버전 {@code player_ranked} 테이블은 읽지도 쓰지도 않고
 * 백업으로만 남긴다 (전체 초기화 결정).
 */
public final class RankedRepository {

    public static final int SCHEMA_VERSION = 2;

    /** 리더보드/표본용 종목 행. */
    public record KitRow(UUID uuid, String kit, KitRating rating) {}

    public record MatchLog(long ts, String kit, UUID winner, UUID loser, int winnerRounds, int loserRounds,
                           long durationMs, double winnerBefore, double winnerRdBefore, double winnerAfter,
                           double loserBefore, double loserRdBefore, double loserAfter,
                           double expected, double multiplier, String flags) {}

    public record PairMatch(UUID winner, UUID loser, long ts) {}

    private static final String KIT_COLUMNS =
            "uuid, kit, rating, rd, volatility, wins, losses, streak, best_streak, tier_state, peak_tier, peak_rating, last_played";

    private final Database database;
    private final Logger log;

    public RankedRepository(Database database, Logger log) {
        this.database = database;
        this.log = log;
    }

    // ==================== schema ====================

    /** @return 이번 기동에서 v2 시스템이 처음 초기화됐으면 true */
    public boolean createSchema() throws SQLException {
        try (Connection c = database.getConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS ranked_kit_rating (
                    uuid TEXT NOT NULL,
                    kit TEXT NOT NULL,
                    rating REAL NOT NULL,
                    rd REAL NOT NULL,
                    volatility REAL NOT NULL,
                    wins INTEGER NOT NULL DEFAULT 0,
                    losses INTEGER NOT NULL DEFAULT 0,
                    streak INTEGER NOT NULL DEFAULT 0,
                    best_streak INTEGER NOT NULL DEFAULT 0,
                    tier_state INTEGER NOT NULL DEFAULT -1,
                    peak_tier TEXT NOT NULL DEFAULT 'UNRANKED',
                    peak_rating REAL NOT NULL DEFAULT 0,
                    last_played INTEGER NOT NULL,
                    PRIMARY KEY (uuid, kit)
                )
            """);
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_rkr_kit_rating ON ranked_kit_rating(kit, rating DESC)");
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_rkr_kit_last ON ranked_kit_rating(kit, last_played DESC)");
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS ranked_profile (
                    uuid TEXT PRIMARY KEY,
                    overall_state INTEGER NOT NULL DEFAULT -1,
                    peak_overall_tier TEXT NOT NULL DEFAULT 'UNRANKED',
                    peak_overall_rating REAL NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL DEFAULT 0
                )
            """);
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS ranked_thresholds (
                    scope TEXT NOT NULL,
                    boundary INTEGER NOT NULL,
                    value REAL NOT NULL,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (scope, boundary)
                )
            """);
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS ranked_match_log (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    ts INTEGER NOT NULL,
                    kit TEXT NOT NULL,
                    winner_uuid TEXT NOT NULL,
                    loser_uuid TEXT NOT NULL,
                    w_rounds INTEGER, l_rounds INTEGER, duration_ms INTEGER,
                    w_before REAL, w_rd_before REAL, w_after REAL,
                    l_before REAL, l_rd_before REAL, l_after REAL,
                    expected REAL, multiplier REAL, flags TEXT
                )
            """);
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_rml_ts ON ranked_match_log(ts DESC)");
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_rml_winner ON ranked_match_log(winner_uuid, ts DESC)");
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_rml_loser ON ranked_match_log(loser_uuid, ts DESC)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS ranked_meta (key TEXT PRIMARY KEY, value TEXT)");
        }
        String version = meta("schema_version");
        if (version == null) {
            setMeta("schema_version", String.valueOf(SCHEMA_VERSION));
            setMeta("reset_at", String.valueOf(System.currentTimeMillis()));
            return true;
        }
        return false;
    }

    public String meta(String key) throws SQLException {
        try (Connection c = database.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT value FROM ranked_meta WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public void setMeta(String key, String value) throws SQLException {
        try (Connection c = database.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO ranked_meta(key, value) VALUES(?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        }
    }

    /** 구버전 테이블 행 수 (초기화 로그용, 없으면 -1). */
    public int legacyRowCount() {
        try (Connection c = database.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM player_ranked")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            return -1;
        }
    }

    // ==================== profile load / save ====================

    /** 행이 없으면 빈 프로필. DB 오류는 그대로 던져서 호출부가 저장 차단을 걸 수 있게 한다. */
    public RankedData load(UUID uuid) throws SQLException {
        RankedData data = new RankedData(uuid);
        try (Connection c = database.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                collapseAliasRows(c, uuid, data);
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT overall_state, peak_overall_tier, peak_overall_rating FROM ranked_profile WHERE uuid = ?")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        data.loadProfile(rs.getInt(1), Tier.fromString(rs.getString(2)), rs.getDouble(3));
                    }
                }
            }
        }
        return data;
    }

    public void save(RankedData data) throws SQLException {
        try (Connection c = database.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO ranked_kit_rating (" + KIT_COLUMNS + ") "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT(uuid, kit) DO UPDATE SET rating = excluded.rating, rd = excluded.rd, "
                        + "volatility = excluded.volatility, wins = excluded.wins, losses = excluded.losses, "
                        + "streak = excluded.streak, best_streak = excluded.best_streak, tier_state = excluded.tier_state, "
                        + "peak_tier = excluded.peak_tier, peak_rating = excluded.peak_rating, last_played = excluded.last_played")) {
                    for (Map.Entry<String, KitRating> e : data.kits().entrySet()) {
                        KitRating k = e.getValue();
                        ps.setString(1, data.uuid().toString());
                        ps.setString(2, e.getKey());
                        ps.setDouble(3, k.rating());
                        ps.setDouble(4, k.rd());
                        ps.setDouble(5, k.volatility());
                        ps.setInt(6, k.wins());
                        ps.setInt(7, k.losses());
                        ps.setInt(8, k.streak());
                        ps.setInt(9, k.bestStreak());
                        ps.setInt(10, k.tierState());
                        ps.setString(11, k.peakTier().name());
                        ps.setDouble(12, k.peakRating());
                        ps.setLong(13, k.lastPlayed());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                deleteNonCanonicalRows(c, data.uuid(), data.kits().keySet());
                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO ranked_profile (uuid, overall_state, peak_overall_tier, peak_overall_rating, updated_at)
                        VALUES (?, ?, ?, ?, ?)
                        ON CONFLICT(uuid) DO UPDATE SET overall_state = excluded.overall_state,
                            peak_overall_tier = excluded.peak_overall_tier,
                            peak_overall_rating = excluded.peak_overall_rating, updated_at = excluded.updated_at
                        """)) {
                    ps.setString(1, data.uuid().toString());
                    ps.setInt(2, data.overallState());
                    ps.setString(3, data.peakOverallTier().name());
                    ps.setDouble(4, data.peakOverallRating());
                    ps.setLong(5, System.currentTimeMillis());
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }

    /** 관리자 초기화: kit == null이면 전 종목 + 프로필 삭제. */
    public void delete(UUID uuid, String kit) throws SQLException {
        try (Connection c = database.getConnection()) {
            if (kit == null) {
                boolean auto = c.getAutoCommit();
                c.setAutoCommit(false);
                try {
                    try (PreparedStatement ps = c.prepareStatement("DELETE FROM ranked_kit_rating WHERE uuid = ?")) {
                        ps.setString(1, uuid.toString());
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = c.prepareStatement("DELETE FROM ranked_profile WHERE uuid = ?")) {
                        ps.setString(1, uuid.toString());
                        ps.executeUpdate();
                    }
                    c.commit();
                } catch (SQLException e) {
                    c.rollback();
                    throw e;
                } finally {
                    c.setAutoCommit(auto);
                }
            } else {
                String norm = RankedData.normalizeKit(kit);
                java.util.List<String> raws = new java.util.ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT kit FROM ranked_kit_rating WHERE uuid = ?")) {
                    ps.setString(1, uuid.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String raw = rs.getString(1);
                            if (norm.equals(RankedData.normalizeKit(raw))) raws.add(raw);
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM ranked_kit_rating WHERE uuid = ? AND kit = ?")) {
                    for (String raw : raws) {
                        ps.setString(1, uuid.toString());
                        ps.setString(2, raw);
                        ps.addBatch();
                    }
                    if (!raws.isEmpty()) ps.executeBatch();
                }
            }
        }
    }

    // ==================== thresholds ====================

    public Map<String, double[]> loadThresholds() throws SQLException {
        Map<String, double[]> out = new HashMap<>();
        Map<String, boolean[]> seen = new HashMap<>();
        try (Connection c = database.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT scope, boundary, value FROM ranked_thresholds")) {
            while (rs.next()) {
                int b = rs.getInt(2);
                if (b < 0 || b >= RankedConfig.BOUNDARIES) continue;
                String scope = rs.getString(1);
                if (scope == null) continue;
                out.computeIfAbsent(scope, k -> new double[RankedConfig.BOUNDARIES])[b] = rs.getDouble(3);
                seen.computeIfAbsent(scope, k -> new boolean[RankedConfig.BOUNDARIES])[b] = true;
            }
        }
        // 경계가 하나라도 빠지면 빈 칸은 0이다. 0이 맨 앞이면 단조 증가로 보여서
        // 손상된 기준선이 그대로 티어에 쓰인다. 여섯 경계가 다 있고 증가할 때만 남긴다.
        out.entrySet().removeIf(e -> {
            boolean[] present = seen.get(e.getKey());
            if (present == null) return true;
            for (boolean bit : present) if (!bit) return true;
            double[] arr = e.getValue();
            for (int i = 1; i < arr.length; i++) if (!(arr[i] > arr[i - 1])) return true;
            return false;
        });
        return out;
    }

    public void saveThresholds(Map<String, double[]> thresholds, long ts) throws SQLException {
        try (Connection c = database.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO ranked_thresholds (scope, boundary, value, updated_at) VALUES (?, ?, ?, ?)
                    ON CONFLICT(scope, boundary) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at
                    """)) {
                for (Map.Entry<String, double[]> e : thresholds.entrySet()) {
                    double[] v = e.getValue();
                    for (int i = 0; i < v.length; i++) {
                        ps.setString(1, e.getKey());
                        ps.setInt(2, i);
                        ps.setDouble(3, v[i]);
                        ps.setLong(4, ts);
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }

    // ==================== queries ====================

    public List<String> distinctKits() throws SQLException {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        try (Connection c = database.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT DISTINCT kit FROM ranked_kit_rating")) {
            while (rs.next()) out.add(RankedData.normalizeKit(rs.getString(1)));
        }
        return new ArrayList<>(out);
    }

    /** 보정 표본: 배치 완료 & RD 상한 이하 & 기간 내 활동. 같은 종목의 별칭 행은 한 명당 하나. */
    public double[] sample(Collection<String> kits, int minGames, double maxRd, long activeSince) throws SQLException {
        List<String> keys = expandKits(kits);
        if (keys.isEmpty()) return new double[0];
        Map<String, KitRating> best = new HashMap<>();
        try (Connection c = database.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT uuid, kit, rating, wins, losses, last_played FROM ranked_kit_rating WHERE kit IN ("
                             + placeholders(keys.size()) + ") AND wins + losses >= ? AND rd <= ? AND last_played >= ?")) {
            int i = bindKits(ps, keys);
            ps.setInt(i++, minGames);
            ps.setDouble(i++, maxRd);
            ps.setLong(i, activeSince);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID uuid = parseUuid(rs.getString(1));
                    if (uuid == null) continue;
                    String norm = RankedData.normalizeKit(rs.getString(2));
                    KitRating rating = new KitRating(rs.getDouble(3), 350, 0.06,
                            rs.getInt(4), rs.getInt(5), 0, 0, -1, Tier.UNRANKED, 0, rs.getLong(6));
                    String key = uuid + "\0" + norm;
                    KitRating prev = best.get(key);
                    if (prev == null || preferKitRow(rating, prev)) best.put(key, rating);
                }
            }
        }
        double[] out = new double[best.size()];
        int n = 0;
        for (KitRating rating : best.values()) out[n++] = rating.rating();
        return out;
    }

    public int activePopulation(String kit, int minGames, long activeSince) throws SQLException {
        List<String> keys = expandKits(java.util.List.of(kit));
        if (keys.isEmpty()) return 0;
        try (Connection c = database.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(DISTINCT uuid) FROM ranked_kit_rating WHERE kit IN (" + placeholders(keys.size())
                             + ") AND wins + losses >= ? AND last_played >= ?")) {
            int i = bindKits(ps, keys);
            ps.setInt(i++, minGames);
            ps.setLong(i, activeSince);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** 한 종목의 행 (레이팅 내림차순). limit ≤ 0이면 전부. 별칭 행은 유저당 경기 수가 많은 쪽만. */
    public List<KitRow> kitRows(String kit, int minGames, long activeSince, int limit) throws SQLException {
        List<String> keys = expandKits(java.util.List.of(kit));
        if (keys.isEmpty()) return List.of();
        Map<UUID, KitRow> best = new LinkedHashMap<>();
        try (Connection c = database.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT " + KIT_COLUMNS + " FROM ranked_kit_rating WHERE kit IN (" + placeholders(keys.size())
                             + ") AND wins + losses >= ? AND last_played >= ?")) {
            int i = bindKits(ps, keys);
            ps.setInt(i++, minGames);
            ps.setLong(i, activeSince);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    KitRow row = readKitRow(rs);
                    if (row == null) continue;
                    KitRow prev = best.get(row.uuid());
                    if (prev == null || preferKitRow(row.rating(), prev.rating())) best.put(row.uuid(), row);
                }
            }
        }
        List<KitRow> out = new ArrayList<>(best.values());
        out.sort((a, b) -> {
            int cmp = Double.compare(b.rating().rating(), a.rating().rating());
            if (cmp != 0) return cmp;
            cmp = Integer.compare(b.rating().wins(), a.rating().wins());
            if (cmp != 0) return cmp;
            return a.uuid().compareTo(b.uuid());
        });
        if (limit > 0 && out.size() > limit) return new ArrayList<>(out.subList(0, limit));
        return out;
    }

    /** 공식 종목 행을 유저별로 묶어서 반환 (종합 계산용). 별칭은 정규 키 하나로 합친다. */
    public Map<UUID, Map<String, KitRating>> groupedRows(Collection<String> kits, int minGames, long activeSince) throws SQLException {
        Map<UUID, Map<String, KitRating>> out = new LinkedHashMap<>();
        List<String> keys = expandKits(kits);
        if (keys.isEmpty()) return out;
        try (Connection c = database.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT " + KIT_COLUMNS + " FROM ranked_kit_rating WHERE kit IN (" + placeholders(keys.size())
                             + ") AND wins + losses >= ? AND last_played >= ?")) {
            int i = bindKits(ps, keys);
            ps.setInt(i++, minGames);
            ps.setLong(i, activeSince);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    KitRow row = readKitRow(rs);
                    if (row == null) continue;
                    Map<String, KitRating> kitsOf = out.computeIfAbsent(row.uuid(), u -> new HashMap<>());
                    KitRating prev = kitsOf.get(row.kit());
                    if (prev == null || preferKitRow(row.rating(), prev)) kitsOf.put(row.kit(), row.rating());
                }
            }
        }
        return out;
    }

    public Map<UUID, Integer> overallStates() throws SQLException {
        Map<UUID, Integer> out = new HashMap<>();
        try (Connection c = database.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT uuid, overall_state FROM ranked_profile")) {
            while (rs.next()) {
                UUID u = parseUuid(rs.getString(1));
                if (u != null) out.put(u, rs.getInt(2));
            }
        }
        return out;
    }

    /** 기준선 변경 후 오프라인 유저의 히스테리시스 상태 일괄 반영. */
    public void updateKitStates(List<KitRow> changed) throws SQLException {
        if (changed.isEmpty()) return;
        try (Connection c = database.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement("UPDATE ranked_kit_rating SET tier_state = ? WHERE uuid = ? AND kit = ?")) {
                for (KitRow r : changed) {
                    if (r.uuid() == null || r.rating() == null) continue;
                    // 조회는 별칭을 정규 키로 합치므로, 상태도 그 정규 키의 옛 이름 행에 같이 써야 한다.
                    for (String key : RankedData.storedKitKeys(r.kit())) {
                        ps.setInt(1, r.rating().tierState());
                        ps.setString(2, r.uuid().toString());
                        ps.setString(3, key);
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }

    public void updateOverallStates(Map<UUID, Integer> states) throws SQLException {
        if (states.isEmpty()) return;
        try (Connection c = database.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO ranked_profile (uuid, overall_state, updated_at) VALUES (?, ?, ?)
                    ON CONFLICT(uuid) DO UPDATE SET overall_state = excluded.overall_state, updated_at = excluded.updated_at
                    """)) {
                long now = System.currentTimeMillis();
                for (Map.Entry<UUID, Integer> e : states.entrySet()) {
                    ps.setString(1, e.getKey().toString());
                    ps.setInt(2, e.getValue());
                    ps.setLong(3, now);
                    ps.addBatch();
                }
                ps.executeBatch();
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }

    public Map<UUID, String> names(Collection<UUID> uuids) throws SQLException {
        Map<UUID, String> out = new HashMap<>();
        if (uuids.isEmpty()) return out;
        List<UUID> list = new ArrayList<>(uuids);
        for (int from = 0; from < list.size(); from += 500) {
            List<UUID> chunk = list.subList(from, Math.min(list.size(), from + 500));
            String in = String.join(",", java.util.Collections.nCopies(chunk.size(), "?"));
            try (Connection c = database.getConnection();
                 PreparedStatement ps = c.prepareStatement("SELECT uuid, name FROM player_stats WHERE uuid IN (" + in + ")")) {
                for (int i = 0; i < chunk.size(); i++) ps.setString(i + 1, chunk.get(i).toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        UUID u = parseUuid(rs.getString(1));
                        String n = rs.getString(2);
                        if (u != null && n != null && !n.isBlank()) out.put(u, n);
                    }
                }
            }
        }
        return out;
    }

    // ==================== match log ====================

    public void logMatch(MatchLog m) throws SQLException {
        try (Connection c = database.getConnection();
             PreparedStatement ps = c.prepareStatement("""
                     INSERT INTO ranked_match_log (ts, kit, winner_uuid, loser_uuid, w_rounds, l_rounds, duration_ms,
                         w_before, w_rd_before, w_after, l_before, l_rd_before, l_after, expected, multiplier, flags)
                     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                     """)) {
            ps.setLong(1, m.ts());
            ps.setString(2, m.kit());
            ps.setString(3, m.winner().toString());
            ps.setString(4, m.loser().toString());
            ps.setInt(5, m.winnerRounds());
            ps.setInt(6, m.loserRounds());
            ps.setLong(7, m.durationMs());
            ps.setDouble(8, m.winnerBefore());
            ps.setDouble(9, m.winnerRdBefore());
            ps.setDouble(10, m.winnerAfter());
            ps.setDouble(11, m.loserBefore());
            ps.setDouble(12, m.loserRdBefore());
            ps.setDouble(13, m.loserAfter());
            ps.setDouble(14, m.expected());
            ps.setDouble(15, m.multiplier());
            ps.setString(16, m.flags());
            ps.executeUpdate();
        }
    }

    public List<PairMatch> recentMatches(long since) throws SQLException {
        List<PairMatch> out = new ArrayList<>();
        try (Connection c = database.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT winner_uuid, loser_uuid, ts FROM ranked_match_log WHERE ts >= ? ORDER BY ts")) {
            ps.setLong(1, since);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    UUID w = parseUuid(rs.getString(1));
                    UUID l = parseUuid(rs.getString(2));
                    if (w != null && l != null) out.add(new PairMatch(w, l, rs.getLong(3)));
                }
            }
        }
        return out;
    }

    // ==================== helpers ====================

    /**
     * CRYSTAL/VANILLA 처럼 정규화 키가 같은 행이 둘이면 경기 수가 많은 쪽(같으면 나중 경기)만 남긴다.
     * 진 행을 지우지 않으면 다음 로드가 옛 레이팅을 정규 행 위에 다시 덮어쓴다.
     */
    private void collapseAliasRows(Connection c, UUID uuid, RankedData data) throws SQLException {
        Map<String, KitRating> best = new LinkedHashMap<>();
        List<String> raws = new ArrayList<>();
        boolean rewrite = false;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT " + KIT_COLUMNS + " FROM ranked_kit_rating WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String raw = rs.getString("kit");
                    raws.add(raw);
                    KitRow row = readKitRow(rs);
                    if (row == null) continue;
                    String norm = row.kit();
                    if (raw == null || !raw.equals(norm)) rewrite = true;
                    KitRating prev = best.get(norm);
                    if (prev == null) {
                        best.put(norm, row.rating());
                    } else {
                        rewrite = true;
                        if (preferKitRow(row.rating(), prev)) best.put(norm, row.rating());
                    }
                }
            }
        }
        for (Map.Entry<String, KitRating> e : best.entrySet()) {
            data.loadKit(e.getKey(), e.getValue());
        }
        if (!rewrite) return;
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM ranked_kit_rating WHERE uuid = ? AND kit = ?")) {
            for (String raw : raws) {
                if (raw == null) continue;
                ps.setString(1, uuid.toString());
                ps.setString(2, raw);
                ps.addBatch();
            }
            if (!raws.isEmpty()) ps.executeBatch();
        }
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO ranked_kit_rating (" + KIT_COLUMNS + ") "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (Map.Entry<String, KitRating> e : best.entrySet()) {
                KitRating k = e.getValue();
                ps.setString(1, uuid.toString());
                ps.setString(2, e.getKey());
                ps.setDouble(3, k.rating());
                ps.setDouble(4, k.rd());
                ps.setDouble(5, k.volatility());
                ps.setInt(6, k.wins());
                ps.setInt(7, k.losses());
                ps.setInt(8, k.streak());
                ps.setInt(9, k.bestStreak());
                ps.setInt(10, k.tierState());
                ps.setString(11, k.peakTier().name());
                ps.setDouble(12, k.peakRating());
                ps.setLong(13, k.lastPlayed());
                ps.addBatch();
            }
            if (!best.isEmpty()) ps.executeBatch();
        }
    }

    private static boolean preferKitRow(KitRating candidate, KitRating current) {
        if (candidate.games() != current.games()) return candidate.games() > current.games();
        return candidate.lastPlayed() > current.lastPlayed();
    }

    /** 정규 키와 같은 레이팅으로 이어져야 하는 저장 키. 빈 입력이면 빈 목록. */
    private static List<String> expandKits(Collection<String> kits) {
        if (kits == null || kits.isEmpty()) return List.of();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String kit : kits) {
            if (kit == null || kit.isBlank()) continue;
            for (String stored : RankedData.storedKitKeys(kit)) {
                out.add(stored);
                out.add(stored.toLowerCase(Locale.ROOT));
            }
        }
        return new ArrayList<>(out);
    }

    private static String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    private static int bindKits(PreparedStatement ps, List<String> keys) throws SQLException {
        int i = 1;
        for (String key : keys) ps.setString(i++, key);
        return i;
    }

    /** 정규 키로 저장된 종목의 옛 이름 행을 지운다. */
    private void deleteNonCanonicalRows(Connection c, UUID uuid, java.util.Set<String> canonical) throws SQLException {
        if (canonical == null || canonical.isEmpty()) return;
        List<String> drop = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT kit FROM ranked_kit_rating WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String raw = rs.getString(1);
                    String norm = RankedData.normalizeKit(raw);
                    if (canonical.contains(norm) && (raw == null || !raw.equals(norm))) drop.add(raw);
                }
            }
        }
        if (drop.isEmpty()) return;
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM ranked_kit_rating WHERE uuid = ? AND kit = ?")) {
            for (String raw : drop) {
                ps.setString(1, uuid.toString());
                ps.setString(2, raw);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private KitRow readKitRow(ResultSet rs) throws SQLException {
        UUID uuid = parseUuid(rs.getString("uuid"));
        if (uuid == null) return null;
        KitRating kr = new KitRating(
                rs.getDouble("rating"), rs.getDouble("rd"), rs.getDouble("volatility"),
                rs.getInt("wins"), rs.getInt("losses"), rs.getInt("streak"), rs.getInt("best_streak"),
                rs.getInt("tier_state"), Tier.fromString(rs.getString("peak_tier")), rs.getDouble("peak_rating"),
                rs.getLong("last_played"));
        return new KitRow(uuid, RankedData.normalizeKit(rs.getString("kit")), kr);
    }

    private UUID parseUuid(String s) {
        try {
            return s != null ? UUID.fromString(s) : null;
        } catch (IllegalArgumentException e) {
            if (log != null) log.fine("[Ranked] 잘못된 UUID 행 무시: " + s);
            return null;
        }
    }
}
