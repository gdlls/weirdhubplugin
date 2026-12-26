package com.meteus.staff;

import java.util.UUID;

/**
 * 채팅 뮤트 한 건.
 *
 * @param until     해제 시각(epoch ms). {@link Long#MAX_VALUE} 는 영구.
 * @param reason    사유(빈 문자열 허용)
 * @param staffName 처리한 운영진 이름
 */
public record MuteEntry(UUID uuid, String name, long until, String reason, String staffName, long createdAt) {

    public MuteEntry {
        name = name != null ? name : "";
        reason = reason != null ? reason : "";
        staffName = staffName != null ? staffName : "";
    }

    public boolean permanent() {
        return until == Long.MAX_VALUE;
    }

    public boolean expired(long now) {
        return !permanent() && now >= until;
    }

    public long remainingMs(long now) {
        if (permanent()) return Long.MAX_VALUE;
        return Math.max(0L, until - now);
    }
}
