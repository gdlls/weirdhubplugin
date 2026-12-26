package com.meteus.command;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 명령어 별칭 표 검증 (서버 없이 실행).
 *
 * <p>플레이어가 실제로 치는 한국어 이름이 정식 이름으로 정확히 연결되는지,
 * 별칭끼리 충돌하지 않는지, 탭 완성·오타 제안이 기대대로 동작하는지를 고정한다.</p>
 */
public final class SubCommandAliasTest {

    private SubCommandAliasTest() {}

    public static int runAll() {
        int passed = 0;

        System.out.println("Running everyKoreanNameResolvesToCanonical...");
        everyKoreanNameResolvesToCanonical();
        passed++;
        System.out.println("everyKoreanNameResolvesToCanonical PASSED");

        System.out.println("Running friendAliasesResolve...");
        friendAliasesResolve();
        passed++;
        System.out.println("friendAliasesResolve PASSED");

        System.out.println("Running partyAliasesResolve...");
        partyAliasesResolve();
        passed++;
        System.out.println("partyAliasesResolve PASSED");

        System.out.println("Running battleAliasesResolve...");
        battleAliasesResolve();
        passed++;
        System.out.println("battleAliasesResolve PASSED");

        System.out.println("Running channelAliasesResolve...");
        channelAliasesResolve();
        passed++;
        System.out.println("channelAliasesResolve PASSED");

        System.out.println("Running ignoreAliasesResolve...");
        ignoreAliasesResolve();
        passed++;
        System.out.println("ignoreAliasesResolve PASSED");

        System.out.println("Running aliasesAreCaseInsensitive...");
        aliasesAreCaseInsensitive();
        passed++;
        System.out.println("aliasesAreCaseInsensitive PASSED");

        System.out.println("Running unknownTokensAreNotKnown...");
        unknownTokensAreNotKnown();
        passed++;
        System.out.println("unknownTokensAreNotKnown PASSED");

        System.out.println("Running completionShowsKoreanFirst...");
        completionShowsKoreanFirst();
        passed++;
        System.out.println("completionShowsKoreanFirst PASSED");

        System.out.println("Running nearestSuggestsTypos...");
        nearestSuggestsTypos();
        passed++;
        System.out.println("nearestSuggestsTypos PASSED");

        System.out.println("Running helpLinesCoverEveryEntry...");
        helpLinesCoverEveryEntry();
        passed++;
        System.out.println("helpLinesCoverEveryEntry PASSED");

        return passed;
    }

    /**
     * 가장 중요한 규칙: 표에 적힌 한국어 이름은 반드시 그 항목의 정식 이름으로 풀려야 한다.
     * 한국어 이름이 겹치면 나중 항목이 앞 항목을 덮어써서 이 검사에 걸린다.
     */
    private static void everyKoreanNameResolvesToCanonical() {
        for (String label : List.of("friend", "party", "battle", "channel", "ignore")) {
            SubCommands subs = subsOf(label);
            for (SubCommands.Entry e : subs.entries()) {
                assertEquals(e.canonical(), subs.resolve(e.korean()),
                        label + ": 한국어 이름 '" + e.korean() + "' 이 다른 항목을 가리킵니다");
                assertEquals(e.canonical(), subs.resolve(e.canonical()),
                        label + ": 정식 이름 '" + e.canonical() + "' 왕복 변환 실패");
            }
        }
    }

    private static void friendAliasesResolve() {
        SubCommands subs = SocialCommands.FriendCommand.SUBS;
        expect(subs, "추가", "add");
        expect(subs, "요청", "add");
        expect(subs, "수락", "accept");
        expect(subs, "승낙", "accept");
        expect(subs, "거절", "deny");
        expect(subs, "취소", "cancel");
        expect(subs, "삭제", "remove");
        expect(subs, "차단", "block");
        expect(subs, "해제", "unblock");
        expect(subs, "목록", "list");
        expect(subs, "채팅", "chat");
        expect(subs, "도움말", "help");
        expect(subs, "?", "help");
        expect(subs, "gui", "menu");
    }

    private static void partyAliasesResolve() {
        SubCommands subs = SocialCommands.PartyCommand.SUBS;
        expect(subs, "생성", "create");
        expect(subs, "만들기", "create");
        expect(subs, "초대", "invite");
        expect(subs, "참가", "join");
        expect(subs, "입장", "join");
        expect(subs, "수락", "accept");
        expect(subs, "거절", "deny");
        expect(subs, "나가기", "leave");
        expect(subs, "탈퇴", "leave");
        expect(subs, "추방", "kick");
        expect(subs, "강퇴", "kick");
        expect(subs, "위임", "transfer");
        expect(subs, "공개", "public");
        expect(subs, "비공개", "private");
        expect(subs, "정보", "info");
        expect(subs, "해산", "disband");
        expect(subs, "배틀", "battle");
        expect(subs, "채팅", "chat");
    }

    private static void battleAliasesResolve() {
        SubCommands subs = SocialCommands.BattleCommand.SUBS;
        expect(subs, "내전", "random");
        expect(subs, "랜덤", "random");
        expect(subs, "도전", "invite");
        expect(subs, "도전장", "invite");
        expect(subs, "수락", "accept");
        expect(subs, "거절", "deny");
        expect(subs, "리그", "league");
        expect(subs, "리그전", "league");
        expect(subs, "이탈", "leave");
        expect(subs, "나가기", "leave");
        expect(subs, "상태", "status");
        expect(subs, "help", "help");
    }

    private static void channelAliasesResolve() {
        SubCommands subs = SocialCommands.ChannelCommand.SUBS;
        expect(subs, "전체", "global");
        expect(subs, "친구", "friend");
        expect(subs, "파티", "party");
        expect(subs, "g", "global");
        expect(subs, "f", "friend");
        expect(subs, "p", "party");
    }

    private static void ignoreAliasesResolve() {
        SubCommands subs = SocialCommands.IgnoreCommand.SUBS;
        expect(subs, "목록", "menu");
        expect(subs, "추가", "add");
        expect(subs, "차단", "add");
        expect(subs, "해제", "remove");
        expect(subs, "삭제", "remove");
        expect(subs, "도움말", "help");
        expect(subs, "block", "add");
        expect(subs, "unblock", "remove");
    }

    private static void aliasesAreCaseInsensitive() {
        SubCommands subs = SocialCommands.PartyCommand.SUBS;
        expect(subs, "INVITE", "invite");
        expect(subs, "Inv", "invite");
        expect(subs, " 초대 ", "invite");
    }

    private static void unknownTokensAreNotKnown() {
        SubCommands subs = SocialCommands.PartyCommand.SUBS;
        assertFalse(subs.isKnown("asdf"));
        assertFalse(subs.isKnown(""));
        assertFalse(subs.isKnown(null));
        assertTrue(subs.isKnown("초대"));
        assertTrue(subs.isKnown("invite"));
    }

    /** 탭 완성은 한국어를 먼저, 같은 항목의 영어 이름을 뒤에 붙인다. */
    private static void completionShowsKoreanFirst() {
        SubCommands subs = SocialCommands.PartyCommand.SUBS;
        List<String> korean = subs.completion("추");
        assertTrue(korean.contains("추방"), "한국어 접두사로 추방이 나와야 합니다: " + korean);

        List<String> all = subs.completion("");
        int koreanInvite = all.indexOf("초대");
        int englishInvite = all.indexOf("invite");
        assertTrue(koreanInvite >= 0 && englishInvite >= 0, "초대/invite 둘 다 있어야 합니다: " + all);
        assertTrue(koreanInvite < englishInvite, "한국어 이름이 영어보다 먼저여야 합니다: " + all);
    }

    private static void nearestSuggestsTypos() {
        SubCommands friends = SocialCommands.FriendCommand.SUBS;
        SubCommands parties = SocialCommands.PartyCommand.SUBS;
        assertEquals("accept", friends.nearest("acceot"));
        assertEquals("수락", friends.nearest("수락x"), "한 글자 오타는 제안되어야 합니다");
        assertEquals("초대", parties.nearest("초대x"), "한 글자 오타는 제안되어야 합니다");
        // 너무 짧거나 전혀 다른 입력은 제안하지 않는다.
        assertEquals(null, friends.nearest("zz"));
        assertEquals(null, friends.nearest("qqqqqqqq"));
    }

    private static void helpLinesCoverEveryEntry() {
        for (String label : List.of("friend", "party", "battle", "channel", "ignore")) {
            SubCommands subs = subsOf(label);
            List<SubCommands.Entry> entries = subs.entries();
            List<String> lines = subs.helpLines("테스트");
            assertEquals(entries.size(), lines.size(), label + ": 도움말 줄 수가 항목 수와 다릅니다");
            for (int i = 0; i < entries.size(); i++) {
                SubCommands.Entry entry = entries.get(i);
                String line = lines.get(i);
                assertTrue(line.startsWith("<white>/테스트"), label + ": 도움말 형식 오류: " + line);
                assertFalse(line.contains("null"), label + ": 설명이 비었습니다: " + line);
                // 도움말은 한국어 이름만 보여 준다. 영어 정식 이름은 별칭으로만 동작한다.
                if (entry.korean() != null && !entry.korean().isEmpty()) {
                    assertTrue(line.contains(entry.korean()), label + ": 한국어 별칭이 누락되었습니다: " + line);
                    assertFalse(line.contains("(" + entry.canonical() + ")"),
                            label + ": 도움말에 영어 이름이 중복 노출되었습니다: " + line);
                } else {
                    assertTrue(line.contains(entry.canonical()), label + ": 정식 명령어가 누락되었습니다: " + line);
                }
            }
        }
    }

    private static SubCommands subsOf(String label) {
        return switch (label) {
            case "friend" -> SocialCommands.FriendCommand.SUBS;
            case "party" -> SocialCommands.PartyCommand.SUBS;
            case "battle" -> SocialCommands.BattleCommand.SUBS;
            case "channel" -> SocialCommands.ChannelCommand.SUBS;
            case "ignore" -> SocialCommands.IgnoreCommand.SUBS;
            default -> throw new IllegalArgumentException(label);
        };
    }

    private static void expect(SubCommands subs, String input, String canonical) {
        assertEquals(canonical, subs.resolve(input), "'" + input + "' 이 '" + canonical + "' 로 풀려야 합니다");
    }
}
