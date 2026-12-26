package com.meteus.staff;

import com.meteus.data.Database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/** {@code chat_mutes} 테이블 전담. 뮤트는 서버 재시작 후에도 유지된다. */
public final class MuteRepository {

    private final Database database;
    private final Logger log;

    public MuteRepository(Database database, Logger log) {
        this.database = database;
        this.log = log;
    }

    public Map<UUID, MuteEntry> loadAll() throws SQLException {
        String sql = "SELECT uuid, name, until, reason, staff_name, created_at FROM chat_mutes";
        Map<UUID, MuteEntry> out = new HashMap<>();
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                MuteEntry entry = read(rs);
                if (entry != null) out.put(entry.uuid(), entry);
            }
        }
        return out;
    }

    public void save(MuteEntry entry) throws SQLException {
        if (entry == null || entry.uuid() == null) return;
        String sql = "INSERT OR REPLACE INTO chat_mutes(uuid, name, until, reason, staff_name, created_at)"
                + " VALUES(?, ?, ?, ?, ?, ?)";
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, entry.uuid().toString());
            ps.setString(2, entry.name() != null ? entry.name() : "");
            ps.setLong(3, entry.until());
            ps.setString(4, entry.reason() != null ? entry.reason() : "");
            ps.setString(5, entry.staffName() != null ? entry.staffName() : "");
            ps.setLong(6, entry.createdAt());
            ps.executeUpdate();
        }
    }

    public void delete(UUID uuid) {
        delete(uuid, null);
    }

    /**
     * 만료된 행만 지운다. {@code until} 이 같아야 하므로, 그 사이 저장된 새 뮤트는 남는다.
     */
    public void delete(UUID uuid, long until) {
        delete(uuid, Long.valueOf(until));
    }

    private void delete(UUID uuid, Long until) {
        if (uuid == null) return;
        String sql = until == null
                ? "DELETE FROM chat_mutes WHERE uuid = ?"
                : "DELETE FROM chat_mutes WHERE uuid = ? AND until = ?";
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            if (until != null) ps.setLong(2, until);
            ps.executeUpdate();
        } catch (SQLException e) {
            if (log != null) log.warning("[뮤트] 삭제 실패(" + uuid + "): " + e.getMessage());
        }
    }

    private static MuteEntry read(ResultSet rs) throws SQLException {
        String raw = rs.getString("uuid");
        if (raw == null) return null;
        UUID uuid;
        try {
            uuid = UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
        return new MuteEntry(uuid, rs.getString("name"), rs.getLong("until"), rs.getString("reason"),
                rs.getString("staff_name"), rs.getLong("created_at"));
    }
}
