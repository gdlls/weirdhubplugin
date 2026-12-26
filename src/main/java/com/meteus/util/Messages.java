package com.meteus.util;

import net.kyori.adventure.text.Component;

public final class Messages {

    public static final String PREFIX = "<dark_gray>[<aqua>대결</aqua>]</dark_gray> <reset>";

    private Messages() {}

    private static Component m(String s) { return Text.mini(PREFIX + s); }

    /** MiniMessage 태그 깨짐/인젝션 방지 (킷명=어드민 입력, 닉네임). */
    private static String esc(String s) {
        return Text.escape(s);
    }

    public static Component kitSelected(String kit) { return m("<white>" + esc(kit) + "</white> <gray>킷을 선택했습니다.</gray>"); }
    public static Component kitLayoutReset(String kit) { return m("<white>" + esc(kit) + "</white> <gray>킷의 배치가 초기화되었습니다.</gray>"); }
    public static Component kitRequired() { return m("<red>먼저 킷을 선택하세요.</red>"); }
    public static Component kitSameOnly() { return m("<red>같은 킷을 사용하는 상대에게만 도전할 수 있습니다.</red>"); }
    public static Component kitNoneSelected() { return m("<red>선택된 킷이 없습니다.</red>"); }
    public static Component targetNoKit() { return m("<red>상대가 아직 킷을 선택하지 않았습니다.</red>"); }
    public static Component arenaFull() { return m("<red>사용 가능한 전투 공간이 없습니다. 잠시 후 다시 시도하세요.</red>"); }
    public static Component arenaPreparing() { return m("<yellow>격리 아레나를 준비하는 중입니다... 잠시만요.</yellow>"); }

    public static Component challengeSent(String target) {
        return m("<white>" + esc(target) + "</white><gray>님에게 대결을 신청했습니다. 상대가 수락하거나 맞받아치면 전투가 시작됩니다.</gray>");
    }
    public static Component challengeReceived(String challenger) {
        return m("<white>" + esc(challenger) + "</white><gray>님이 대결을 신청했습니다! </gray><yellow>[수락]</yellow><gray>을 클릭하거나 맞받아치면 시작됩니다.</gray>");
    }

    /** 대결 신청 알림: 건 사람 · 킷 · 라운드 수 · 수락/거절 버튼만. */
    public static Component duelInteractiveInvite(String challenger, com.meteus.game.DuelSettings settings) {
        String kitName = settings.kit() != null ? settings.kit().displayName() : "기본";
        return duelInvite(challenger, kitName, settings.targetWins());
    }

    public static Component duelInteractiveInvite(String challenger, String kitName) {
        return duelInvite(challenger, kitName, 1);
    }

    private static Component duelInvite(String challenger, String kitName, int wins) {
        return Text.mini("<dark_gray>[<aqua>듀얼</aqua>]</dark_gray> <white>" + esc(challenger) + "</white><gray> · </gray><white>" + esc(kitName)
                + "</white><gray> · </gray><white>" + wins + "선승제</white>  "
                + "<click:run_command:'/duel accept " + esc(challenger) + "'><hover:show_text:'<green>클릭하여 수락</green>'><green><bold>[수락]</bold></green></click> "
                + "<click:run_command:'/duel deny " + esc(challenger) + "'><hover:show_text:'<red>클릭하여 거절</red>'><red><bold>[거절]</bold></red></click>");
    }

    public static Component duelSent(String target, String kitName, int wins) {
        return m("<white>" + esc(target) + "</white><gray>님에게 대결 신청 · </gray><yellow>" + esc(kitName) + "</yellow><gray> · " + wins + "선승제</gray>");
    }

    public static Component duelSent(String target, String kitName) {
        return duelSent(target, kitName, 1);
    }

    public static Component roundWonTitle() { return Text.mini("<green><bold>라운드 승리</bold></green>"); }
    public static Component roundLostTitle() { return Text.mini("<red><bold>라운드 패배</bold></red>"); }
    public static Component roundSubtitle(int myWins, int oppWins, int targetWins) {
        return Text.mini("<white>" + myWins + " : " + oppWins + "</white> <gray>· " + targetWins + "선승</gray>");
    }

    public static Component roundBroadcast(String winner, int wWins, int lWins, int targetWins, int round) {
        return m("<yellow>[라운드 " + round + " 종료]</yellow> <white>" + esc(winner) + "</white><gray> 라운드 승리! </gray><dark_gray>(</dark_gray><gold><bold>" + wWins + " - " + lWins + "</bold></gold> <yellow>" + targetWins + "선승제</yellow><dark_gray>)</dark_gray>");
    }

    /** 1v1/랭크전 참가자에게만 보내는 라운드 종료 줄. FFA 접두사를 붙이지 않는다. */
    public static Component roundBroadcastPrivate(String winner, int wWins, int lWins, int targetWins, int round) {
        return Text.mini("<yellow>[라운드 " + round + " 종료]</yellow> <white>" + esc(winner) + "</white><gray> 라운드 승리! </gray><dark_gray>(</dark_gray><gold><bold>" + wWins + " - " + lWins + "</bold></gold> <yellow>" + targetWins + "선승제</yellow><dark_gray>)</dark_gray>");
    }

    public static Component matchVictoryBroadcast(String winner, String loser, int wWins, int lWins, int targetWins) {
        return Text.mini("<gold>🏆</gold> <white><bold>" + esc(winner) + "</bold></white><gray>님이 </gray><white>" + esc(loser) + "</white><gray>님을 꺾고 대결에서 최종 승리했습니다! </gray><dark_gray>(</dark_gray><gold><bold>" + wWins + " - " + lWins + "</bold></gold><dark_gray>)</dark_gray>");
    }

    public static Component duelDeclinedSender(String target) {
        return m("<white>" + esc(target) + "</white><gray>님이 대결 신청을 거절했습니다.</gray>");
    }

    public static Component duelDeclinedTarget(String challenger) {
        return m("<white>" + esc(challenger) + "</white><gray>님의 대결 신청을 거절했습니다.</gray>");
    }

    public static Component noPendingDuel() {
        return m("<red>수락하거나 거절할 대기 중인 대결 신청이 없습니다.</red>");
    }

    public static Component cannotDuelSelf() {
        return m("<red>자기 자신에게는 대결을 신청할 수 없습니다.</red>");
    }

    public static Component playerBusy() {
        return m("<red>상대방이 현재 전투 중이거나 관전 중입니다.</red>");
    }
    public static Component targetInOtherMode() {
        return m("<red>상대방이 지금은 대결할 수 없는 상태입니다.</red>");
    }

    public static Component fightStart(String opponent) { return m("<white>" + esc(opponent) + "</white><gray>님과의 전투를 시작합니다!</gray>"); }
    public static Component fightEnd() { return m("<gray>전투가 종료되었습니다.</gray>"); }
    public static Component youWon(String loser, int kills) {
        return m("<green>승리!</green> <white>" + esc(loser) + "</white><gray>님을 처치했습니다. </gray><dark_gray>(킬 </dark_gray><white>" + kills + "</white><dark_gray>)</dark_gray>");
    }
    public static Component youLost(String winner) { return m("<red>패배!</red> <white>" + esc(winner) + "</white><gray>님에게 졌습니다.</gray>"); }
    /**
     * 킬로그. 죽은 사람은 빨강, 잡은 사람은 초록. 모든 킬(1v1·랭크·연습장·POT·난투장·파티 배틀·탈주)이 이 한 형식을 쓴다.
     *
     * @param detail 괄호 안에 붙일 부가 정보(남은 하트, 스코어, 탈주 등). null/빈 문자열이면 생략.
     */
    public static Component killLog(String victim, String killer, String detail) {
        return Text.mini("<red>☠ " + esc(victim) + "</red><gray>님이 </gray><green>⚔ " + esc(killer)
                + "</green><gray>님에게 살해당했습니다</gray>" + killDetail(detail));
    }

    public static Component killLog(String victim, String killer) {
        return killLog(victim, killer, null);
    }

    /** 잡은 사람이 없는 사망(낙사·용암·탈주 등). 죽은 사람만 빨강. */
    public static Component deathLog(String victim, String detail) {
        return Text.mini("<red>☠ " + esc(victim) + "</red><gray>님이 사망했습니다</gray>" + killDetail(detail));
    }

    private static String killDetail(String detail) {
        if (detail == null || detail.isBlank()) return "";
        return " <dark_gray>(</dark_gray><gray>" + esc(detail) + "</gray><dark_gray>)</dark_gray>";
    }

    /** 1v1 단판 종료용: 승자의 남은 하트를 부가 정보로 붙인다. */
    public static Component killBroadcast(String victim, String killer, String hearts) {
        return killLog(victim, killer, hearts == null ? null : hearts + " ❤");
    }
    public static Component combatBlockedCountdown() { return m("<red>카운트다운 중에는 공격할 수 없습니다.</red>"); }
    public static Component cannotAttackWaiting() { return m("<red>전투 중이 아닐 때는 공격할 수 없습니다.</red>"); }

    public static Component countdownFreeze() { return Component.empty(); }
    public static Component fightTitle() { return Text.mini("<green><bold>시작!</bold></green>"); }
    /** 연습장 전투 시작. 액션바 대신 초록색 타이틀("시작!")로 띄운다. */
    public static Component practiceStartTitle() { return fightTitle(); }
    public static Component countdownNumber(int n) { return Text.mini("<yellow><bold>" + n + "</bold></yellow>"); }
    /** 모든 모드 공통 카운트다운 부제. */
    public static Component countdownSubtitle() { return Text.mini("<gray>곧 시작합니다</gray>"); }
    public static Component wonTitle() { return Text.mini("<green><bold>승리</bold></green>"); }
    public static Component defeatTitle() { return Text.mini("<red><bold>패배</bold></red>"); }
    public static Component wonSubtitle(String loser) { return Text.mini("<white>" + esc(loser) + "</white><gray> 처치</gray>"); }
    public static Component defeatSubtitle(String winner) { return Text.mini("<white>" + esc(winner) + "</white><gray>에게 패배</gray>"); }

    public static Component spectateOn() { return m("<gray>관전 모드가 </gray><green>활성화</green><gray>되었습니다. </gray><dark_gray>(/hub 로 종료)</dark_gray>"); }
    public static Component spectateOff() { return m("<gray>관전 모드가 </gray><red>비활성화</red><gray>되었습니다.</gray>"); }
    public static Component spectateBlocked() { return m("<red>전투 중에는 관전할 수 없습니다.</red>"); }
}
