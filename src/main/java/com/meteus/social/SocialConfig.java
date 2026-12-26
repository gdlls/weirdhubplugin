package com.meteus.social;

import org.bukkit.configuration.file.FileConfiguration;

/**
 * 친구·파티·파티 배틀 설정 스냅샷.
 *
 * <p>수치(인원 제한, 만료 시간, 쿨다운)는 전부 여기서만 읽는다. 서비스 코드에
 * 하드코딩된 숫자를 두지 않아 운영 중 config.yml 만 고쳐서 조정할 수 있다.</p>
 */
public final class SocialConfig {

    private final int maxFriends;
    private final int maxOutgoingRequests;
    private final int friendRequestExpireHours;

    private final int partyMaxSize;
    private final int partyInviteExpireSeconds;

    private final boolean battleEnabled;
    private final int battleCountdownSeconds;
    private final int battleResultSeconds;
    private final int battleArenaRadius;
    private final int battleMaxTeamSize;
    private final int battleChallengeExpireSeconds;
    private final int leagueMatchGapSeconds;
    private final int battleMatchTimeoutSeconds;
    private final String battleDefaultKit;

    public SocialConfig(FileConfiguration c) {
        // --- 친구 ---
        // 0 이하 = 무제한. 친구·파티 인원에는 제한을 두지 않는다.
        this.maxFriends = unlimited(c.getInt("social.friend.max-friends", 0));
        this.maxOutgoingRequests = unlimited(c.getInt("social.friend.max-outgoing-requests", 0));
        this.friendRequestExpireHours = clamp(c.getInt("social.friend.request-expire-hours", 168), 1, 24 * 365);

        // --- 파티 ---
        this.partyMaxSize = unlimited(c.getInt("social.party.max-size", 0));
        this.partyInviteExpireSeconds = clamp(c.getInt("social.party.invite-expire-seconds", 60), 5, 3600);

        // --- 파티 배틀 ---
        this.battleEnabled = c.getBoolean("social.battle.enabled", true);
        this.battleCountdownSeconds = clamp(c.getInt("social.battle.countdown-seconds", 3), 0, 15);
        this.battleResultSeconds = clamp(c.getInt("social.battle.result-seconds", 5), 1, 30);
        this.battleArenaRadius = clamp(c.getInt("social.battle.arena-radius", 60), 15, 200);
        this.battleMaxTeamSize = clamp(c.getInt("social.battle.max-team-size", 8), 1, 16);
        this.battleChallengeExpireSeconds = clamp(c.getInt("social.battle.challenge-expire-seconds", 60), 5, 600);
        this.leagueMatchGapSeconds = clamp(c.getInt("social.battle.league-match-gap-seconds", 7), 1, 30);
        // 승부가 나지 않는 교착(불사 킷 등)을 강제로 끊는 안전장치.
        this.battleMatchTimeoutSeconds = clamp(c.getInt("social.battle.match-timeout-seconds", 300), 30, 3600);
        // /pb random 처럼 킷을 생략했을 때 쓰는 기본 킷.
        String kit = c.getString("social.battle.default-kit", "SWORD");
        this.battleDefaultKit = (kit == null || kit.isBlank()) ? "SWORD" : kit.trim();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** 0 이하이면 사실상 무제한으로 취급한다. */
    private static int unlimited(int value) {
        return value <= 0 ? Integer.MAX_VALUE : value;
    }

    public int maxFriends() { return maxFriends; }
    public int maxOutgoingRequests() { return maxOutgoingRequests; }
    public int friendRequestExpireHours() { return friendRequestExpireHours; }

    public int partyMaxSize() { return partyMaxSize; }
    public int partyInviteExpireSeconds() { return partyInviteExpireSeconds; }

    public boolean battleEnabled() { return battleEnabled; }
    public int battleCountdownSeconds() { return battleCountdownSeconds; }
    public int battleResultSeconds() { return battleResultSeconds; }
    public int battleArenaRadius() { return battleArenaRadius; }
    public int battleMaxTeamSize() { return battleMaxTeamSize; }
    public int battleChallengeExpireSeconds() { return battleChallengeExpireSeconds; }
    public int leagueMatchGapSeconds() { return leagueMatchGapSeconds; }
    public int battleMatchTimeoutSeconds() { return battleMatchTimeoutSeconds; }
    public String battleDefaultKit() { return battleDefaultKit; }
}
