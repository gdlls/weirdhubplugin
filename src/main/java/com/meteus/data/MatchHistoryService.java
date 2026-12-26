package com.meteus.data;

import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.logging.Logger;

public final class MatchHistoryService {

    private static final Logger LOG = Logger.getLogger("Meteus-MatchHistory");

    public record MatchRecord(boolean won, String opponent, Kit kit, long timestamp) {}

    public record Page(List<MatchRecord> records, int total) {}

    private final Database db;
    private final KitRegistry registry;
    private final ExecutorService io;

    public MatchHistoryService(Database db, KitRegistry registry) {
        this.db = db;
        this.registry = registry;
        this.io = db.ioExecutor();
    }

    public void record(UUID winnerId, String winnerName, UUID loserId, String loserName, Kit kit) {
        record(winnerId, winnerName, loserId, loserName, kit, 1);
    }

    /**
     * @param winnerStreak 킬 시점의 연속 킬 수. 기간별 "연속 킬" 리더보드가
     *                     MAX(streak) 로 집계하므로 1로 고정하면 항상 1위 기록이 된다.
     */
    public void record(UUID winnerId, String winnerName, UUID loserId, String loserName, Kit kit, int winnerStreak) {
        if (winnerId == null || loserId == null || kit == null) return;
        String wName = winnerName != null ? winnerName : "알 수 없음";
        String lName = loserName != null ? loserName : "알 수 없음";
        int streak = Math.max(1, winnerStreak);
        db.runAsync(() -> {
            try (Connection c = db.getConnection()) {
                boolean origAutoCommit = c.getAutoCommit();
                c.setAutoCommit(false);
                try {
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO match_history(winner_uuid,winner_name,loser_uuid,loser_name,kit,ts) VALUES(?,?,?,?,?,?)")) {
                        ps.setString(1, winnerId.toString());
                        ps.setString(2, wName);
                        ps.setString(3, loserId.toString());
                        ps.setString(4, lName);
                        ps.setString(5, kit.id());
                        ps.setLong(6, System.currentTimeMillis());
                        ps.executeUpdate();
                    }
                    db.recordKill(c, winnerId, wName, loserId, streak);
                    c.commit();
                } catch (Throwable t) {
                    try { c.rollback(); } catch (SQLException ignored) {}
                    throw t;
                } finally {
                    try { c.setAutoCommit(origAutoCommit); } catch (SQLException ignored) {}
                }
            } catch (SQLException e) {
                LOG.warning("[Meteus] Failed to record match history: " + e.getMessage());
            }
        });
    }

    /**
     * Fetches one page of match history for {@code uuid} (newest first) along with the total
     * record count from one consistent connection/snapshot.
     */
    public CompletableFuture<Page> page(UUID uuid, int limit, int offset) {
        if (uuid == null) return CompletableFuture.completedFuture(new Page(List.of(), 0));
        int safeLimit = Math.max(0, limit);
        int safeOffset = Math.max(0, offset);
        try {
            return CompletableFuture.supplyAsync(() -> fetchPageAndCount(uuid, safeLimit, safeOffset), io);
        } catch (java.util.concurrent.RejectedExecutionException overloaded) {
            return CompletableFuture.completedFuture(new Page(List.of(), 0));
        }
    }

    private Page fetchPageAndCount(UUID uuid, int limit, int offset) {
        List<MatchRecord> out = new ArrayList<>();
        int total = 0;
        String u = uuid.toString();
        String sql = "SELECT id,winner_uuid,winner_name,loser_uuid,loser_name,kit,ts FROM ("
                + " SELECT id,winner_uuid,winner_name,loser_uuid,loser_name,kit,ts FROM match_history WHERE winner_uuid=?"
                + " UNION"
                + " SELECT id,winner_uuid,winner_name,loser_uuid,loser_name,kit,ts FROM match_history WHERE loser_uuid=?"
                + ") AS m ORDER BY ts DESC, id DESC LIMIT ? OFFSET ?";
        try (Connection c = db.getConnection()) {
            // One connection in auto-commit mode still gives each SELECT a different
            // snapshot. Keep rows and count in the same SQLite read transaction.
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, u);
                ps.setString(2, u);
                ps.setInt(3, limit);
                ps.setInt(4, offset);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        boolean won = u.equals(rs.getString("winner_uuid"));
                        String opponent = won ? rs.getString("loser_name") : rs.getString("winner_name");
                        String kitId = rs.getString("kit");
                        Kit kit = kitId != null ? registry.getKit(kitId) : null;
                        if (kit == null) kit = new Kit(kitId != null && !kitId.isBlank() ? kitId : "UNKNOWN");
                        out.add(new MatchRecord(won, opponent != null ? opponent : "알 수 없음", kit, rs.getLong("ts")));
                    }
                }
            }
            try (PreparedStatement psCount = c.prepareStatement(
                    "SELECT (SELECT COUNT(*) FROM match_history WHERE winner_uuid=?)"
                            + " + (SELECT COUNT(*) FROM match_history WHERE loser_uuid=? AND winner_uuid<>?)")) {
                psCount.setString(1, u);
                psCount.setString(2, u);
                psCount.setString(3, u);
                try (ResultSet rs = psCount.executeQuery()) {
                    if (rs.next()) total = rs.getInt(1);
                }
            }
            c.commit();
        } catch (SQLException e) {
            LOG.warning("[Meteus] Failed to query match history: " + e.getMessage());
        }
        return new Page(out, total);
    }

    public void shutdown() {
        // The shared query executor is owned and drained by Database.close().
    }
}
