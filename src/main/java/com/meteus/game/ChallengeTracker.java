package com.meteus.game;

import com.meteus.kit.Kit;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ChallengeTracker {

    public record Challenge(UUID challenger, UUID target, DuelSettings settings, long expiresAt) {
        public boolean isExpired() {
            return System.currentTimeMillis() > expiresAt;
        }
        public Kit kit() {
            return settings != null ? settings.kit() : null;
        }
    }

    private final ConcurrentHashMap<UUID, Challenge> pending = new ConcurrentHashMap<>();

    public void record(UUID challenger, UUID target, DuelSettings settings, long ttlMillis) {
        pending.put(challenger, new Challenge(challenger, target, settings, System.currentTimeMillis() + ttlMillis));
    }

    public void record(UUID challenger, UUID target, Kit kit, long ttlMillis) {
        record(challenger, target, DuelSettings.fromKit(kit, 1), ttlMillis);
    }

    public UUID targetOf(UUID challenger) {
        Challenge c = pending.get(challenger);
        if (c == null) return null;
        if (c.isExpired()) {
            pending.remove(challenger, c);
            return null;
        }
        return c.target();
    }

    public Kit kitOf(UUID challenger) {
        Challenge c = pending.get(challenger);
        if (c == null) return null;
        if (c.isExpired()) {
            pending.remove(challenger, c);
            return null;
        }
        return c.kit();
    }

    public DuelSettings settingsOf(UUID challenger) {
        Challenge c = pending.get(challenger);
        if (c == null) return null;
        if (c.isExpired()) {
            pending.remove(challenger, c);
            return null;
        }
        return c.settings();
    }

    public Challenge getChallenge(UUID challenger) {
        Challenge c = pending.get(challenger);
        if (c == null) return null;
        if (c.isExpired()) {
            pending.remove(challenger, c);
            return null;
        }
        return c;
    }

    /**
     * 특정 대상(target)에게 특정 도전자(challenger)가 보낸 유효한 챌린지를 반환합니다.
     */
    public Challenge getIncomingChallenge(UUID target, UUID challenger) {
        Challenge c = pending.get(challenger);
        if (c == null) return null;
        if (c.isExpired()) {
            pending.remove(challenger, c);
            return null;
        }
        return c.target().equals(target) ? c : null;
    }

    /**
     * 특정 대상(target)에게 온 가장 최근의 유효한 챌린지를 반환합니다.
     */
    public Challenge getLatestIncoming(UUID target) {
        Challenge latest = null;
        for (var entry : pending.entrySet()) {
            Challenge c = entry.getValue();
            if (c.isExpired()) {
                pending.remove(entry.getKey(), c);
                continue;
            }
            if (c.target().equals(target)) {
                if (latest == null || c.expiresAt() > latest.expiresAt()) {
                    latest = c;
                }
            }
        }
        return latest;
    }

    public void clear(UUID uuid) {
        pending.remove(uuid);
        // 대상자로서의 챌린지도 정리
        pending.values().removeIf(c -> c.target().equals(uuid));
    }

    /** 셧다운 등 전체 정리용. */
    public void clearAll() {
        pending.clear();
    }

    /** 해당 플레이어가 보낸 신청만 제거한다. 들어온 다른 신청은 보존. */
    public void removeOutgoing(UUID challenger) {
        if (challenger != null) pending.remove(challenger);
    }

    /** 만료된 신청 일괄 제거 (주기적 호출용). 반환값: 제거된 개수. */
    public int purgeExpired() {
        int[] n = {0};
        pending.entrySet().removeIf(e -> {
            boolean exp = e.getValue().isExpired();
            if (exp) n[0]++;
            return exp;
        });
        return n[0];
    }
}
