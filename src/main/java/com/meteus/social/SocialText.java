package com.meteus.social;

import com.meteus.util.Text;
import net.kyori.adventure.text.Component;

/**
 * 친구·파티·팀전 공용 메시지 템플릿.
 *
 * <p>친구·파티·팀전의 접두사는 아쿠아, 본문은 회색, 이름·값은 흰색을 쓴다.
 * 사용자 입력(닉네임/채팅)은 반드시 {@link Text#escape(String)} 를 거친다.</p>
 */
public final class SocialText {

    public static final String FRIEND_PREFIX = "<dark_gray>[<aqua>친구</aqua>]</dark_gray> <reset>";
    public static final String PARTY_PREFIX = "<dark_gray>[<aqua>파티</aqua>]</dark_gray> <reset>";
    public static final String BATTLE_PREFIX = "<dark_gray>[<aqua>팀전</aqua>]</dark_gray> <reset>";
    public static final String BLOCK_PREFIX = "<dark_gray>[<red>차단</red>]</dark_gray> <reset>";
    public static final String PREFIX = FRIEND_PREFIX;

    public static final String SEP = "<dark_gray>──────────────────────</dark_gray>";

    private SocialText() {}

    public static Component friend(String msg) { return Text.mini(FRIEND_PREFIX + msg); }
    public static Component party(String msg) { return Text.mini(PARTY_PREFIX + msg); }
    public static Component battle(String msg) { return Text.mini(BATTLE_PREFIX + msg); }
    public static Component block(String msg) { return Text.mini(BLOCK_PREFIX + msg); }

    /** 민트색 클릭 버튼. hover/command 내 작은따옴표는 이스케이프해 MiniMessage 파싱을 깨지 않는다. */
    public static String button(String label, String command, String hover, String color) {
        String safeCmd = command == null ? "" : command.replace("\\", "\\\\").replace("'", "\\'");
        String safeHover = hover == null ? "" : hover.replace("\\", "\\\\").replace("'", "\\'");
        return "<click:run_command:'" + safeCmd + "'>"
                + "<hover:show_text:'" + safeHover + "'>"
                + "<" + color + ">" + label + "</" + color + ">"
                + "</hover></click>";
    }

    /** 친구 요청 알림(수락/거절 버튼 포함). */
    public static Component friendRequest(String fromName) {
        String n = Text.escape(fromName);
        return Text.mini(FRIEND_PREFIX + "<white>" + n + "</white><gray>님이 친구 요청을 보냈습니다.</gray><newline>"
                + "  " + button("[수락]", "/friend accept " + n, "클릭하여 친구 요청을 수락합니다", "green")
                + " "
                + button("[거절]", "/friend deny " + n, "클릭하여 친구 요청을 거절합니다", "red")
                + " "
                + button("[차단]", "/friend block " + n, "이 플레이어의 요청을 모두 무시합니다", "gray"));
    }

    /** 파티 초대 알림(수락/거절 버튼 포함). */
    public static Component partyInvite(String inviterName) {
        String i = Text.escape(inviterName);
        return Text.mini(PARTY_PREFIX + "<white>" + i + "</white><gray>님이 파티에 초대했습니다.</gray><newline>"
                + "  " + button("[수락]", "/party accept", "클릭하여 파티에 참가합니다", "green")
                + " "
                + button("[거절]", "/party deny", "클릭하여 초대를 거절합니다", "red"));
    }

    /** 파티 대항전 도전장. */
    public static Component battleChallenge(String challengerLeader, String kitName, int size) {
        String c = Text.escape(challengerLeader);
        String k = Text.escape(kitName);
        return Text.mini(BATTLE_PREFIX + "<white>" + c + "</white><gray>님의 도전 · </gray><yellow>" + k + "</yellow>"
                + "<gray> · " + size + "명</gray><newline>"
                + "  " + button("[수락]", "/pb accept", "클릭하여 파티 대항전을 수락합니다", "green")
                + " "
                + button("[거절]", "/pb deny", "클릭하여 도전장을 거절합니다", "red"));
    }

    /** 파티 전용 채팅 한 줄. */
    public static Component partyChat(String name, String message) {
        return partyChat(name, message, false);
    }

    public static Component partyChat(String name, String message, boolean defaultRank) {
        String color = defaultRank ? "gray" : "white";
        return Text.mini("<#55FFFF>[파티]</#55FFFF> <" + color + ">" + Text.escape(name) + "</" + color + "><gray>: </gray>"
                + "<#C2FFFF>" + Text.escape(message) + "</#C2FFFF>");
    }

    /** 친구 전용 채팅 한 줄. */
    public static Component friendChat(String name, String message) {
        return friendChat(name, message, false);
    }

    public static Component friendChat(String name, String message, boolean defaultRank) {
        String color = defaultRank ? "gray" : "white";
        return Text.mini("<aqua>[친구]</aqua> <" + color + ">" + Text.escape(name) + "</" + color + "><gray>: </gray>"
                + "<#A8E8EA>" + Text.escape(message) + "</#A8E8EA>");
    }
}
