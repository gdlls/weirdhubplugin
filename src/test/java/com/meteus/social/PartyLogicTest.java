package com.meteus.social;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link Party} 도메인 규칙 테스트 (서버 없이 실행).
 *
 * <p>파티장 자동 승계는 "접속 중인 멤버를 가입 순서대로" 고르는 규칙이라
 * 접속 여부를 술어로 주입하는 오버로드를 그대로 검증한다.</p>
 */
public final class PartyLogicTest {

    private PartyLogicTest() {}

    public static int runAll() {
        int passed = 0;
        System.out.println("Running partyCreatesWithLeaderAsFirstMember...");
        partyCreatesWithLeaderAsFirstMember();
        passed++;
        System.out.println("partyCreatesWithLeaderAsFirstMember PASSED");

        System.out.println("Running partyMembersKeepJoinOrder...");
        partyMembersKeepJoinOrder();
        passed++;
        System.out.println("partyMembersKeepJoinOrder PASSED");

        System.out.println("Running leaderSuccessionPrefersOnlineInJoinOrder...");
        leaderSuccessionPrefersOnlineInJoinOrder();
        passed++;
        System.out.println("leaderSuccessionPrefersOnlineInJoinOrder PASSED");

        System.out.println("Running leaderSuccessionReturnsNullWhenNoOnlineMembers...");
        leaderSuccessionReturnsNullWhenNoOnlineMembers();
        passed++;
        System.out.println("leaderSuccessionReturnsNullWhenNoOnlineMembers PASSED");

        System.out.println("Running leaderSuccessionReturnsNullWhenAlone...");
        leaderSuccessionReturnsNullWhenAlone();
        passed++;
        System.out.println("leaderSuccessionReturnsNullWhenAlone PASSED");

        System.out.println("Running setLeaderOnlyAcceptsMembers...");
        setLeaderOnlyAcceptsMembers();
        passed++;
        System.out.println("setLeaderOnlyAcceptsMembers PASSED");

        System.out.println("Running duplicateAddIsIgnoredAndRemoveWorks...");
        duplicateAddIsIgnoredAndRemoveWorks();
        passed++;
        System.out.println("duplicateAddIsIgnoredAndRemoveWorks PASSED");

        return passed;
    }

    private static void partyCreatesWithLeaderAsFirstMember() {
        UUID leader = UUID.randomUUID();
        Party party = new Party(leader, "리더");
        assertEquals(1, party.size());
        assertEquals(leader, party.leaderId());
        assertEquals("리더", party.leaderName());
        assertTrue(party.isLeader(leader));
        assertTrue(party.contains(leader));
        assertFalse(party.isOpen());
    }

    private static void partyMembersKeepJoinOrder() {
        UUID leader = UUID.randomUUID();
        Party party = new Party(leader, "리더");
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        assertTrue(party.add(a, "가"));
        assertTrue(party.add(b, "나"));

        List<UUID> order = new ArrayList<>(party.memberNames().keySet());
        assertEquals(List.of(leader, a, b), order);
        assertEquals("나", party.nameOf(b));
        assertEquals(3, party.size());
    }

    private static void leaderSuccessionPrefersOnlineInJoinOrder() {
        UUID leader = UUID.randomUUID();
        Party party = new Party(leader, "리더");
        UUID offlineFirst = UUID.randomUUID();
        UUID onlineSecond = UUID.randomUUID();
        UUID onlineThird = UUID.randomUUID();
        party.add(offlineFirst, "오프라인");
        party.add(onlineSecond, "접속1");
        party.add(onlineThird, "접속2");

        // 가입 순서상 첫 멤버는 오프라인이므로, 접속 중인 두 번째 멤버가 승계한다.
        UUID next = party.nextLeaderCandidate(leader,
                id -> id.equals(onlineSecond) || id.equals(onlineThird));
        assertEquals(onlineSecond, next);

        next = party.nextLeaderCandidate(leader, id -> id.equals(onlineThird));
        assertEquals(onlineThird, next);
    }

    private static void leaderSuccessionReturnsNullWhenNoOnlineMembers() {
        UUID leader = UUID.randomUUID();
        Party party = new Party(leader, "리더");
        UUID first = UUID.randomUUID();
        party.add(first, "첫멤버");

        // 접속 중인 남은 멤버가 없으면 승계 불가 → 호출부가 유령 파티를 해산한다.
        assertNull(party.nextLeaderCandidate(leader, id -> false));
    }

    private static void leaderSuccessionReturnsNullWhenAlone() {
        UUID leader = UUID.randomUUID();
        Party party = new Party(leader, "리더");
        // 남은 멤버가 없으면 승계 불가 → 호출부가 파티를 해산한다.
        assertNull(party.nextLeaderCandidate(leader, id -> true));
    }

    private static void setLeaderOnlyAcceptsMembers() {
        UUID leader = UUID.randomUUID();
        Party party = new Party(leader, "리더");
        UUID member = UUID.randomUUID();
        party.add(member, "멤버");

        party.setLeader(UUID.randomUUID());
        assertEquals(leader, party.leaderId(), "비멤버에게는 위임되면 안 된다");

        party.setLeader(member);
        assertEquals(member, party.leaderId());
        assertTrue(party.isLeader(member));
        assertFalse(party.isLeader(leader));
    }

    private static void duplicateAddIsIgnoredAndRemoveWorks() {
        UUID leader = UUID.randomUUID();
        Party party = new Party(leader, "리더");
        UUID member = UUID.randomUUID();
        assertTrue(party.add(member, "멤버"));
        assertFalse(party.add(member, "멤버2"));
        assertEquals("멤버", party.nameOf(member));

        assertTrue(party.remove(member));
        assertFalse(party.contains(member));
        assertEquals(1, party.size());
        assertFalse(party.remove(member));
    }
}
