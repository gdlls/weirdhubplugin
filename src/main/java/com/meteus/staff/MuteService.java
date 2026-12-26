package com.meteus.staff;

import com.meteus.MeteusPlugin;
import com.meteus.data.Database;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 채팅 뮤트 서비스.
 *
 * <ul>
 *   <li>기간제/영구 뮤트를 메모리 캐시 + {@code chat_mutes} 테이블에 보관한다(재시작 후 유지).</li>
 *   <li>만료된 뮤트는 조회 시점과 60초 주기 정리 작업에서 자동으로 사라진다.</li>
 *   <li>뮤트된 플레이어는 전체 채팅·친구/파티 채널·{@code /m} 귓속말을 보낼 수 없다.</li>
 * </ul>
 */
public final class MuteService {

    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY = 24 * HOUR;
    private static final long WEEK = 7 * DAY;

    private final MeteusPlugin plugin;
    private final MuteRepository repository;
    private final Map<UUID, MuteEntry> active = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastNotice = new ConcurrentHashMap<>();

    private final long defaultDurationMs;
    private final long maxDurationMs;
    private final long noticeCooldownMs;

    private BukkitTask purgeTask;

    public MuteService(MeteusPlugin plugin, Database database) {
        this.plugin = plugin;
        this.repository = new MuteRepository(database, plugin.getLogger());
        this.defaultDurationMs = clampDefault(plugin.getConfig().getString("staff.mute.default-duration", "1h"));
        this.maxDurationMs = clampMax(plugin.getConfig().getString("staff.mute.max-duration", "30d"));
        this.noticeCooldownMs = Math.max(1, plugin.getConfig().getInt("staff.mute.notice-cooldown-seconds", 3)) * 1000L;
    }

    /** 플러그인 없이 도움말 문장만 검증할 때 쓴다. 저장소는 연결하지 않는다. */
    MuteService(long defaultDurationMs) {
        this.plugin = null;
        this.repository = null;
        this.defaultDurationMs = defaultDurationMs;
        this.maxDurationMs = defaultDurationMs;
        this.noticeCooldownMs = 1_000L;
    }

    public void init() {
        if (repository == null) return;
        try {
            long now = System.currentTimeMillis();
            for (MuteEntry entry : repository.loadAll().values()) {
                if (entry.expired(now)) {
                    deleteAsync(entry.uuid(), entry.until());
                    continue;
                }
                active.put(entry.uuid(), entry);
            }
        } catch (SQLException e) {
            if (plugin != null) {
                plugin.getLogger().warning("[뮤트] 초기 로드 실패: " + e.getMessage());
            }
        }
        if (plugin != null) {
            purgeTask = Bukkit.getScheduler().runTaskTimer(plugin, this::purgeExpired, 20L * 60, 20L * 60);
        }
    }

    public void shutdown() {
        if (purgeTask != null) purgeTask.cancel();
        purgeTask = null;
        active.clear();
        lastNotice.clear();
    }

    // ------------------------------------------------------------------ 조회

    /** 현재 적용 중인 뮤트. 만료됐으면 정리하고 {@code null}. */
    public MuteEntry get(UUID uuid) {
        if (uuid == null) return null;
        MuteEntry entry = active.get(uuid);
        if (entry == null) return null;
        if (entry.expired(System.currentTimeMillis())) {
            // 그 사이 새 뮤트로 교체됐다면 지우지 않는다(조건부 삭제).
            if (active.remove(uuid, entry)) {
                deleteAsync(uuid, entry.until());
                lastNotice.remove(uuid);
            }
            return null;
        }
        return entry;
    }

    public boolean isMuted(UUID uuid) {
        return get(uuid) != null;
    }

    /** 만료되지 않은 뮤트를 닉네임(대소문자 무시)으로 메모리에서 찾는다. */
    public MuteEntry findActiveByName(String name) {
        if (name == null || name.isBlank()) return null;
        long now = System.currentTimeMillis();
        for (MuteEntry entry : active.values()) {
            if (!entry.expired(now) && entry.name().equalsIgnoreCase(name)) {
                return entry;
            }
        }
        return null;
    }

    /** 만료가 임박한 순서. */
    public List<MuteEntry> activeMutes() {
        purgeExpired();
        List<MuteEntry> out = new ArrayList<>(active.values());
        out.sort(Comparator.comparingLong(MuteEntry::until));
        return out;
    }

    public long defaultDurationMs() {
        return defaultDurationMs;
    }

    public long maxDurationMs() {
        return maxDurationMs;
    }

    // ------------------------------------------------------------------ 변경

    /**
     * 뮤트를 적용한다.
     *
     * @param durationMs 0 이하면 기본 기간, 최대 기간을 넘으면 최대 기간으로 보정된다.
     *                   {@link Long#MAX_VALUE} 는 영구.
     */
    public MuteEntry mute(UUID uuid, String name, long durationMs, String reason, String staffName) {
        if (uuid == null) return null;
        long now = System.currentTimeMillis();
        long duration = durationMs;
        if (duration == Long.MAX_VALUE) {
            // 영구
        } else {
            if (duration <= 0) duration = defaultDurationMs;
            duration = Math.min(duration, maxDurationMs);
        }
        long until = (duration == Long.MAX_VALUE || now > Long.MAX_VALUE - duration)
                ? Long.MAX_VALUE
                : now + duration;
        MuteEntry entry = new MuteEntry(uuid, name, until, reason == null ? "" : reason.trim(), staffName, now);
        active.put(uuid, entry);
        saveAsync(entry);
        return entry;
    }

    /** @return 해제했으면 true (적용 중인 뮤트가 없었으면 false) */
    public boolean unmute(UUID uuid) {
        if (uuid == null) return false;
        boolean had = active.remove(uuid) != null;
        lastNotice.remove(uuid);
        deleteAsync(uuid);
        return had;
    }

    /** 만료된 뮤트를 정리한다(60초 주기 + 목록 조회 시). */
    public void purgeExpired() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, MuteEntry> e : active.entrySet()) {
            if (!e.getValue().expired(now)) continue;
            if (active.remove(e.getKey(), e.getValue())) {
                deleteAsync(e.getKey(), e.getValue().until());
                lastNotice.remove(e.getKey());
            }
        }
    }

    // ------------------------------------------------------------------ 알림

    /** 뮤트된 플레이어에게 남은 시간/사유를 알린다(같은 문구 반복은 3초에 한 번). */
    public void notifyMuted(Player player) {
        if (player == null) return;
        MuteEntry entry = get(player.getUniqueId());
        if (entry == null) return;
        long now = System.currentTimeMillis();
        // 쿨다운을 먼저 확인한다. (액션바보다 먼저 확인해야 3초 제한이 무력화되지 않음)
        final boolean[] shouldSend = {false};
        lastNotice.compute(player.getUniqueId(), (k, prev) -> {
            if (prev != null && now - prev < noticeCooldownMs) return prev;
            shouldSend[0] = true;
            return now;
        });
        if (!shouldSend[0]) return;
        String remaining = formatDuration(entry.remainingMs(now));
        try {
            player.sendActionBar(Text.mini("<red>채팅이 제한된 상태입니다.</red> <gray>남은 시간: </gray><white>"
                    + remaining + "</white>"));
        } catch (Throwable ignored) {}

        Component msg = Text.mini("<red><bold>채팅 금지</bold></red> <dark_gray>|</dark_gray> <gray>남은 시간: </gray>"
                + "<white>" + remaining + "</white>");
        if (!entry.reason().isEmpty()) {
            msg = msg.append(Text.mini(" <dark_gray>|</dark_gray> <gray>사유: </gray><white>"
                    + Text.escape(entry.reason()) + "</white>"));
        }
        player.sendMessage(msg);
    }

    // ------------------------------------------------------------------ 파싱/표시

    /**
     * 기간 문자열을 ms 로 바꾼다.
     * 지원: {@code 30s}, {@code 10m}, {@code 2h}, {@code 7d}, {@code 1w}, 숫자만(분),
     * 그리고 {@code perm}/{@code permanent}/{@code 영구}/{@code 무기한} → {@link Long#MAX_VALUE}.
     *
     * @return 해석 불가면 null
     */
    public static Long parseDuration(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return null;
        switch (s) {
            case "perm", "perma", "permanent", "forever", "영구", "무기한", "영구정지" -> {
                return Long.MAX_VALUE;
            }
            default -> { }
        }
        long multiplier;
        String number;
        if (s.endsWith("시간")) {
            multiplier = HOUR;
            number = s.substring(0, s.length() - 2);
        } else if (s.endsWith("분")) {
            multiplier = MINUTE;
            number = s.substring(0, s.length() - 1);
        } else if (s.endsWith("초")) {
            multiplier = 1000L;
            number = s.substring(0, s.length() - 1);
        } else if (s.endsWith("일")) {
            multiplier = DAY;
            number = s.substring(0, s.length() - 1);
        } else if (s.endsWith("주")) {
            multiplier = WEEK;
            number = s.substring(0, s.length() - 1);
        } else if (s.endsWith("w")) {
            multiplier = WEEK;
            number = s.substring(0, s.length() - 1);
        } else if (s.endsWith("d")) {
            multiplier = DAY;
            number = s.substring(0, s.length() - 1);
        } else if (s.endsWith("h")) {
            multiplier = HOUR;
            number = s.substring(0, s.length() - 1);
        } else if (s.endsWith("m")) {
            multiplier = MINUTE;
            number = s.substring(0, s.length() - 1);
        } else if (s.endsWith("s")) {
            multiplier = 1000L;
            number = s.substring(0, s.length() - 1);
        } else {
            // 단위가 없으면 분으로 해석한다.
            multiplier = MINUTE;
            number = s;
        }
        number = number.trim();
        if (number.isEmpty() || !number.chars().allMatch(Character::isDigit)) return null;
        long value;
        try {
            value = Long.parseLong(number);
        } catch (NumberFormatException e) {
            return null;
        }
        if (value <= 0) return null;
        if (value > Long.MAX_VALUE / multiplier) return Long.MAX_VALUE;
        return value * multiplier;
    }

    /** {@code 1일 2시간 3분} 형태. 영구는 {@code 영구}. */
    public static String formatDuration(long ms) {
        if (ms == Long.MAX_VALUE) return "영구";
        long positiveMillis = Math.max(0L, ms);
        long totalSeconds = positiveMillis / 1000L + (positiveMillis % 1000L == 0 ? 0 : 1);
        if (totalSeconds < 60) return totalSeconds + "초";
        long days = totalSeconds / 86_400L;
        long hours = (totalSeconds % 86_400L) / 3_600L;
        long minutes = (totalSeconds % 3_600L) / 60L;
        long seconds = totalSeconds % 60L;
        StringBuilder sb = new StringBuilder();
        if (days > 0) sb.append(days).append("일 ");
        if (hours > 0) sb.append(hours).append("시간 ");
        if (minutes > 0) sb.append(minutes).append("분 ");
        if (seconds > 0 && days == 0) sb.append(seconds).append("초");
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ 내부

    private long clampDefault(String raw) {
        Long parsed = parseDuration(raw);
        if (parsed == null || parsed == Long.MAX_VALUE) return HOUR;
        return Math.max(1000L, parsed);
    }

    private long clampMax(String raw) {
        Long parsed = parseDuration(raw);
        if (parsed == null) return 30 * DAY;
        if (parsed == Long.MAX_VALUE) return Long.MAX_VALUE;
        return Math.max(defaultDurationMs, parsed);
    }

    private void saveAsync(MuteEntry entry) {
        if (repository == null || entry == null) return;
        Runnable task = () -> {
            try {
                repository.save(entry);
            } catch (SQLException e) {
                if (plugin != null) {
                    plugin.getLogger().warning("[뮤트] 저장 실패(" + entry.uuid() + "): " + e.getMessage());
                }
            }
        };
        if (plugin != null && plugin.database() != null) {
            plugin.database().runAsync(task);
        } else {
            task.run();
        }
    }

    private void deleteAsync(UUID uuid) {
        if (repository == null || uuid == null) return;
        if (plugin != null && plugin.database() != null) {
            plugin.database().runAsync(() -> repository.delete(uuid));
        } else {
            repository.delete(uuid);
        }
    }

    private void deleteAsync(UUID uuid, long until) {
        if (repository == null || uuid == null) return;
        if (plugin != null && plugin.database() != null) {
            plugin.database().runAsync(() -> repository.delete(uuid, until));
        } else {
            repository.delete(uuid, until);
        }
    }
}
