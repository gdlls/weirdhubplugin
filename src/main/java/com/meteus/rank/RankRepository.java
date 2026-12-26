package com.meteus.rank;

import com.meteus.data.Database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * rank 시스템 SQL 전담(SQLite). SQL 한 줄짜리 단발 쿼리만 다룬다.
 *
 * <p>스키마는 {@link Database#createTables()} 에서 만든다({@code player_ranks}).
 * 랭크는 지급/회수 빈도가 매우 낮으므로 캐시 갱신 시점에 동기로 한 번 쓰고,
 * 실패해도 게임 진행은 막지 않는다(로그만 남김).</p>
 */
public final class RankRepository {

    /** DB 한 행. {@code rank} 는 항상 유효한 {@link Rank}(미상 값은 DEFAULT 로 보정). */
    public record Entry(UUID uuid, String name, Rank rank, boolean opGranted, long updatedAt, String updatedBy) {}

    private final Database database;
    private final Logger log;

    public RankRepository(Database database, Logger log) {
        this.database = database;
        this.log = log;
    }

    public Map<UUID, Entry> loadAll() throws SQLException {
        String sql = "SELECT uuid, name, rank, op_granted, updated_at, updated_by FROM player_ranks";
        Map<UUID, Entry> out = new HashMap<>();
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Entry entry = read(rs);
                if (entry != null) out.put(entry.uuid(), entry);
            }
        }
        return out;
    }

    public Entry load(UUID uuid) throws SQLException {
        if (uuid == null) return null;
        String sql = "SELECT uuid, name, rank, op_granted, updated_at, updated_by FROM player_ranks WHERE uuid = ?";
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    public void save(Entry entry) throws SQLException {
        if (entry == null || entry.uuid() == null || entry.rank() == null) return;
        String sql = "INSERT OR REPLACE INTO player_ranks(uuid, name, rank, op_granted, updated_at, updated_by)"
                + " VALUES(?, ?, ?, ?, ?, ?)";
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, entry.uuid().toString());
            ps.setString(2, entry.name() != null ? entry.name() : "");
            ps.setString(3, entry.rank().name());
            ps.setInt(4, entry.opGranted() ? 1 : 0);
            ps.setLong(5, entry.updatedAt());
            ps.setString(6, entry.updatedBy() != null ? entry.updatedBy() : "");
            ps.executeUpdate();
        }
    }

    /**
     * OP 부여 플래그만 갱신한다. 행이 없으면 DEFAULT 랭크 행을 만들어 플래그를 보존한다
     * (서버 재시작 후에도 "우리가 준 OP" 만 회수할 수 있도록).
     *
     * <p>한 문장으로 쓴다. 읽은 행을 통째로 다시 넣으면, 그 사이에 {@link #save} 된 새 랭크가
     * 예전 랭크로 돌아간다. 랭크와 이름은 이미 있는 행에서 건드리지 않는다.</p>
     */
    public void saveOpGranted(UUID uuid, String name, boolean granted, String updatedBy) throws SQLException {
        if (uuid == null) return;
        String sql = "INSERT INTO player_ranks(uuid, name, rank, op_granted, updated_at, updated_by)"
                + " VALUES(?, ?, ?, ?, ?, ?)"
                + " ON CONFLICT(uuid) DO UPDATE SET"
                + " op_granted = excluded.op_granted,"
                + " updated_at = excluded.updated_at,"
                + " updated_by = excluded.updated_by";
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name != null ? name : "");
            ps.setString(3, Rank.DEFAULT.name());
            ps.setInt(4, granted ? 1 : 0);
            ps.setLong(5, System.currentTimeMillis());
            ps.setString(6, updatedBy != null ? updatedBy : "");
            ps.executeUpdate();
        }
    }

    public void updateNameIfPresent(UUID uuid, String name) throws SQLException {
        if (uuid == null || name == null || name.isBlank()) return;
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement("UPDATE player_ranks SET name = ? WHERE uuid = ? AND (name IS NULL OR name <> ?)")) {
            ps.setString(1, name);
            ps.setString(2, uuid.toString());
            ps.setString(3, name);
            ps.executeUpdate();
        }
    }

    public void delete(UUID uuid) throws SQLException {
        if (uuid == null) return;
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM player_ranks WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            ps.executeUpdate();
        }
    }

    /**
     * 이름으로 UUID 를 찾는다(오프라인 랭크 지급용).
     * 랭크 기록 → 스탯 기록 순으로 보고, 가장 최근에 쓰인 행을 우선한다.
     */
    public UUID findUuidByName(String name) {
        if (name == null || name.isBlank()) return null;
        UUID fromRanks = queryUuid("SELECT uuid FROM player_ranks WHERE LOWER(name) = LOWER(?)"
                + " ORDER BY updated_at DESC LIMIT 1", name);
        if (fromRanks != null) return fromRanks;
        return queryUuid("SELECT uuid FROM player_stats WHERE LOWER(name) = LOWER(?)"
                + " ORDER BY rowid DESC LIMIT 1", name);
    }

    /** UUID 로 저장된 마지막 이름을 찾는다(없으면 null). */
    public String findName(UUID uuid) {
        if (uuid == null) return null;
        String fromRanks = queryName("SELECT name FROM player_ranks WHERE uuid = ? LIMIT 1", uuid);
        if (fromRanks != null && !fromRanks.isBlank()) return fromRanks;
        return queryName("SELECT name FROM player_stats WHERE uuid = ? LIMIT 1", uuid);
    }

    // ------------------------------------------------------------------ helpers

    private UUID queryUuid(String sql, String name) {
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String raw = rs.getString(1);
                return raw == null ? null : UUID.fromString(raw);
            }
        } catch (SQLException | IllegalArgumentException e) {
            log.warning("[랭크] 이름 조회 실패(" + name + "): " + e.getMessage());
            return null;
        }
    }

    private String queryName(String sql, UUID uuid) {
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (SQLException e) {
            log.warning("[랭크] 이름 조회 실패(" + uuid + "): " + e.getMessage());
            return null;
        }
    }

    private static Entry read(ResultSet rs) throws SQLException {
        String uuid = rs.getString("uuid");
        if (uuid == null) return null;
        UUID id;
        try {
            id = UUID.fromString(uuid);
        } catch (IllegalArgumentException e) {
            return null;
        }
        Rank rank = Rank.parse(rs.getString("rank"));
        if (rank == null) rank = Rank.DEFAULT;
        return new Entry(id, rs.getString("name"), rank, rs.getInt("op_granted") != 0,
                rs.getLong("updated_at"), rs.getString("updated_by"));
    }
}
