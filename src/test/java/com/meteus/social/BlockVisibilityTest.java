package com.meteus.social;

/**
 * 차단 가시성 규칙 테스트(순수 함수만 검증).
 *
 * <p>실제 hidePlayer 패킷은 서버가 필요하므로, 여기서는 "언제 숨기로 결정하는가"라는
 * 판정 자체를 고정한다. 이 규칙이 바뀌면 (서로 안 보이기 / 게임 예외) 플레이어 체감이
 * 통째로 달라지므로 회귀 방지 가치가 크다.</p>
 */
public final class BlockVisibilityTest {

    private BlockVisibilityTest() {}

    public static int runAll() {
        int passed = 0;

        System.out.println("Running blockedPairIsHiddenBothWays...");
        blockedPairIsHiddenBothWays();
        passed++;
        System.out.println("blockedPairIsHiddenBothWays PASSED");

        System.out.println("Running gameContextOverridesBlock...");
        gameContextOverridesBlock();
        passed++;
        System.out.println("gameContextOverridesBlock PASSED");

        System.out.println("Running unrelatedPairIsVisible...");
        unrelatedPairIsVisible();
        passed++;
        System.out.println("unrelatedPairIsVisible PASSED");

        return passed;
    }

    /** 내가 차단했든, 상대가 나를 차단했든 결과는 "서로 안 보임"으로 같아야 한다. */
    private static void blockedPairIsHiddenBothWays() {
        assertTrue(SocialVisibility.hideFor(true, false, false), "내가 차단 → 숨김");
        assertTrue(SocialVisibility.hideFor(false, true, false), "상대가 차단 → 숨김(양방향)");
        assertTrue(SocialVisibility.hideFor(true, true, false), "서로 차단 → 숨김");
    }

    /** 같은 파티/같은 팀/같은 경기처럼 봐야 하는 맥락에서는 차단보다 예외가 우선한다. */
    private static void gameContextOverridesBlock() {
        assertFalse(SocialVisibility.hideFor(true, false, true), "같은 파티 → 보임");
        assertFalse(SocialVisibility.hideFor(true, true, true), "서로 차단이어도 경기 중 → 보임");
    }

    /** 차단 관계가 아니면 어떤 경우에도 숨기지 않는다. */
    private static void unrelatedPairIsVisible() {
        assertFalse(SocialVisibility.hideFor(false, false, false), "차단 없음 → 보임");
        assertFalse(SocialVisibility.hideFor(false, false, true), "차단 없음(예외 포함) → 보임");
    }

    private static void assertTrue(boolean value, String label) {
        if (!value) throw new AssertionError("기대: 숨김 — " + label);
    }

    private static void assertFalse(boolean value, String label) {
        if (value) throw new AssertionError("기대: 보임 — " + label);
    }
}
