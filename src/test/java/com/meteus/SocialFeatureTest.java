package com.meteus;

import com.meteus.battle.BattleTeam;
import com.meteus.battle.LeagueSchedule;
import com.meteus.social.SocialConfig;
import com.meteus.social.SocialText;
import com.meteus.util.Text;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 친구/파티/파티 배틀 회귀 테스트 (서버 없이 실행).
 *
 * <p>서버 인스턴스가 필요한 부분(GUI·텔레포트·셀 점유)은 게임 안에서만 검증할 수 있으므로,
 * 여기서는 <b>순수 로직</b>만 고정한다.</p>
 * <ul>
 *   <li>리그 일정 생성(모든 조합이 정확히 한 번씩)과 순위 정렬 규칙</li>
 *   <li>팀 라벨·전적 집계</li>
 *   <li>config.yml 의 social 설정 로딩과 범위 보정</li>
 *   <li>사용자 입력 이스케이프(MiniMessage 주입 차단)</li>
 *   <li>{@link com.meteus.social.Party} 승계 규칙</li>
 * </ul>
 */
public class SocialFeatureTest {

    private static int passed = 0;

    interface Body { void run() throws Exception; }

    public static void main(String[] args) throws Exception {
        run("leagueRoundRobinHasEveryPairExactlyOnce", SocialFeatureTest::leagueRoundRobinHasEveryPairExactlyOnce);
        run("leagueRoundRobinHandlesDegenerateSizes", SocialFeatureTest::leagueRoundRobinHandlesDegenerateSizes);
        run("leagueRankingSortsByWinsThenLosses", SocialFeatureTest::leagueRankingSortsByWinsThenLosses);
        run("leagueTeamCountCeilsDivision", SocialFeatureTest::leagueTeamCountCeilsDivision);
        run("battleTeamRecordsWinLoss", SocialFeatureTest::battleTeamRecordsWinLoss);
        run("battleTeamLabelsAreDistinct", SocialFeatureTest::battleTeamLabelsAreDistinct);
        run("socialConfigLoadsShippedDefaults", SocialFeatureTest::socialConfigLoadsShippedDefaults);
        run("socialConfigClampsOutOfRangeValues", SocialFeatureTest::socialConfigClampsOutOfRangeValues);
        run("socialConfigFallsBackWhenSectionMissing", SocialFeatureTest::socialConfigFallsBackWhenSectionMissing);
        run("chatBodyCannotInjectMiniMessage", SocialFeatureTest::chatBodyCannotInjectMiniMessage);
        run("sanitizeChatStripsLegacyColorCodes", SocialFeatureTest::sanitizeChatStripsLegacyColorCodes);
        run("escapeKeepsLiteralText", SocialFeatureTest::escapeKeepsLiteralText);
        run("socialTablesExistWithIndexes", SocialFeatureTest::socialTablesExistWithIndexes);
        run("socialTablesEnforcePrimaryKeys", SocialFeatureTest::socialTablesEnforcePrimaryKeys);
        run("staleFriendLoadDoesNotReviveBlocks", SocialFeatureTest::staleFriendLoadDoesNotReviveBlocks);

        // 파티 도메인 규칙(패키지 내부 접근이 필요해 별도 클래스에 모았다).
        passed += com.meteus.social.PartyLogicTest.runAll();

        // 명령어 별칭 표(한국어 이름 → 정식 이름) 검증.
        passed += com.meteus.command.SubCommandAliasTest.runAll();

        // 차단 가시성 규칙(양방향 숨김 + 게임 예외) 검증.
        passed += com.meteus.social.BlockVisibilityTest.runAll();

        System.out.println("SocialFeatureTest: " + passed + " tests PASSED");
    }

    private static void run(String name, Body body) throws Exception {
        System.out.println("Running " + name + "...");
        body.run();
        passed++;
        System.out.println(name + " PASSED");
    }

    // ------------------------------------------------------------------
    // 리그 일정
    // ------------------------------------------------------------------

    /** 2~8팀 풀리그: 모든 조합이 정확히 한 번씩, 각 팀은 (팀수-1) 경기. */
    private static void leagueRoundRobinHasEveryPairExactlyOnce() {
        for (int teams = 2; teams <= 8; teams++) {
            List<int[]> schedule = LeagueSchedule.roundRobin(teams);
            assertEquals(LeagueSchedule.matchCount(teams), schedule.size(),
                    teams + "팀 경기 수가 n(n-1)/2 와 다릅니다");

            Set<String> seen = new HashSet<>();
            int[] appearances = new int[teams];
            for (int[] pair : schedule) {
                assertEquals(2, pair.length);
                int a = Math.min(pair[0], pair[1]);
                int b = Math.max(pair[0], pair[1]);
                assertTrue(a >= 0 && b < teams, "팀 인덱스 범위를 벗어났습니다: " + a + "," + b);
                assertTrue(a != b, "자기 자신과의 경기가 포함되었습니다");
                assertTrue(seen.add(a + "-" + b), "중복 대진: " + a + "-" + b);
                appearances[a]++;
                appearances[b]++;
            }
            assertEquals(teams * (teams - 1) / 2, seen.size());
            for (int i = 0; i < teams; i++) {
                assertEquals(teams - 1, appearances[i], i + "팀의 경기 수가 잘못되었습니다");
            }
        }
    }

    private static void leagueRoundRobinHandlesDegenerateSizes() {
        assertTrue(LeagueSchedule.roundRobin(0).isEmpty());
        assertTrue(LeagueSchedule.roundRobin(1).isEmpty());
        assertEquals(0, LeagueSchedule.matchCount(1));
        assertEquals(1, LeagueSchedule.matchCount(2));
    }

    /** 승수 내림차순 → 패수 오름차순 → 팀 인덱스 오름차순. */
    private static void leagueRankingSortsByWinsThenLosses() {
        int[] wins = {1, 3, 3, 0};
        int[] losses = {2, 1, 2, 3};
        int[] ranked = LeagueSchedule.ranking(wins, losses);
        assertEquals(4, ranked.length);
        // 3승 1패(1번) → 3승 2패(2번) → 1승 2패(0번) → 0승 3패(3번)
        assertEquals(List.of(1, 2, 0, 3),
                List.of(ranked[0], ranked[1], ranked[2], ranked[3]));

        // 완전 동률이면 팀 인덱스가 빠른 쪽이 위.
        int[] tie = LeagueSchedule.ranking(new int[]{2, 2}, new int[]{1, 1});
        assertEquals(0, tie[0]);
        assertEquals(1, tie[1]);
    }

    private static void leagueTeamCountCeilsDivision() {
        assertEquals(1, LeagueSchedule.teamCount(2, 4));
        assertEquals(2, LeagueSchedule.teamCount(4, 2));
        assertEquals(3, LeagueSchedule.teamCount(5, 2), "자투리 인원은 마지막 팀으로");
        assertEquals(3, LeagueSchedule.teamCount(9, 4));
        assertEquals(0, LeagueSchedule.teamCount(0, 2), "출전 인원이 없으면 팀도 없다");
    }

    // ------------------------------------------------------------------
    // 팀
    // ------------------------------------------------------------------

    private static void battleTeamRecordsWinLoss() {
        BattleTeam team = new BattleTeam(0);
        assertEquals(0, team.wins());
        assertEquals(0, team.losses());
        assertEquals(0, team.played());

        team.recordWin();
        team.recordWin();
        team.recordLoss();
        assertEquals(2, team.wins());
        assertEquals(1, team.losses());
        assertEquals(3, team.played());

        String line = team.scoreLine();
        assertNotNull(line);
        assertTrue(line.contains("2"), "순위표에 승수가 표시되어야 합니다: " + line);
        assertTrue(line.contains("1"), "순위표에 패수가 표시되어야 합니다: " + line);
    }

    private static void battleTeamLabelsAreDistinct() {
        Set<String> labels = new HashSet<>();
        for (int i = 0; i < 8; i++) {
            BattleTeam team = new BattleTeam(i);
            assertTrue(labels.add(team.label()), "팀 라벨이 중복됩니다: " + team.label());
            assertNotNull(team.display());
            assertNotNull(team.colorTag());
            assertNotNull(team.debugId());
        }
        assertEquals(8, labels.size());
    }

    // ------------------------------------------------------------------
    // 설정
    // ------------------------------------------------------------------

    private static void socialConfigLoadsShippedDefaults() throws Exception {
        try (InputStream in = SocialFeatureTest.class.getResourceAsStream("/config.yml")) {
            assertNotNull(in, "config.yml 이 테스트 클래스패스에 없습니다");
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            SocialConfig cfg = new SocialConfig(yaml);

            assertEquals(Integer.MAX_VALUE, cfg.maxFriends(), "0 = 무제한");
            assertEquals(Integer.MAX_VALUE, cfg.maxOutgoingRequests(), "0 = 무제한");
            assertEquals(168, cfg.friendRequestExpireHours());
            assertEquals(Integer.MAX_VALUE, cfg.partyMaxSize(), "0 = 무제한");
            assertEquals(60, cfg.partyInviteExpireSeconds());
            assertTrue(cfg.battleEnabled());
            assertEquals(3, cfg.battleCountdownSeconds());
            assertEquals(5, cfg.battleResultSeconds());
            assertEquals(60, cfg.battleArenaRadius());
            assertEquals(8, cfg.battleMaxTeamSize());
            assertEquals(60, cfg.battleChallengeExpireSeconds());
            assertEquals(7, cfg.leagueMatchGapSeconds());
            assertEquals(300, cfg.battleMatchTimeoutSeconds());
            assertEquals("SWORD", cfg.battleDefaultKit());
        }
    }

    private static void socialConfigClampsOutOfRangeValues() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("social.friend.max-friends", 0);
        yaml.set("social.party.max-size", 9999);
        yaml.set("social.party.invite-expire-seconds", 0);
        yaml.set("social.battle.countdown-seconds", 99);
        yaml.set("social.battle.arena-radius", 5);
        SocialConfig cfg = new SocialConfig(yaml);

        assertEquals(Integer.MAX_VALUE, cfg.maxFriends(), "0 = 무제한");
        assertEquals(9999, cfg.partyMaxSize(), "인원 제한 없이 설정값을 그대로 사용");
        assertEquals(5, cfg.partyInviteExpireSeconds());
        assertEquals(15, cfg.battleCountdownSeconds());
        assertEquals(15, cfg.battleArenaRadius());
    }

    private static void socialConfigFallsBackWhenSectionMissing() {
        SocialConfig cfg = new SocialConfig(new YamlConfiguration());
        // social 절이 없으면 기본값으로 동작해야 한다(구버전 config.yml 마이그레이션 대비).
        assertEquals(Integer.MAX_VALUE, cfg.maxFriends());
        assertEquals(Integer.MAX_VALUE, cfg.partyMaxSize());
        assertTrue(cfg.battleEnabled());
        assertEquals("SWORD", cfg.battleDefaultKit());
    }

    // ------------------------------------------------------------------
    // 텍스트 안전성
    // ------------------------------------------------------------------

    /** 채팅 본문에 MiniMessage 태그를 넣어도 서식이 주입되지 않아야 한다. */
    private static void chatBodyCannotInjectMiniMessage() {
        String evil = "<red><bold>해킹</bold></red>";
        String plain = Text.plain(SocialText.friendChat("보낸이", evil));
        assertTrue(plain.contains(evil), "본문이 그대로 보여야 합니다: " + plain);
        assertTrue(plain.contains("보낸이"));
        assertTrue(plain.startsWith("[친구]"), "친구 채널 접두사가 유지되어야 합니다: " + plain);

        String partyPlain = Text.plain(SocialText.partyChat("보낸이", evil));
        assertTrue(partyPlain.contains(evil), "파티 본문도 그대로 보여야 합니다: " + partyPlain);
        assertTrue(partyPlain.startsWith("[파티]"));

        // 닉네임 쪽도 동일해야 한다.
        String namePlain = Text.plain(SocialText.partyChat(evil, "안녕"));
        assertTrue(namePlain.contains(evil), "닉네임도 주입되면 안 됩니다: " + namePlain);
    }

    private static void sanitizeChatStripsLegacyColorCodes() {
        assertEquals("빨강", Text.sanitizeChat("§c빨강"));
        assertEquals("a  b", Text.sanitizeChat("  a §b b  "), "앞뒤 공백만 정리하고 내부 공백은 유지");
        assertEquals("", Text.sanitizeChat(null));
    }

    private static void escapeKeepsLiteralText() {
        String raw = "<red>x</red> \\ 끝";
        String plain = Text.plain(Text.mini(Text.escape(raw)));
        assertEquals(raw, plain, "이스케이프 후에도 원문 그대로 보여야 합니다");
        assertFalse(plain.isEmpty());
    }

    // ------------------------------------------------------------------
    // 저장소(DDL)
    // ------------------------------------------------------------------

    private static com.meteus.data.Database freshDb() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("meteus-social-test").toFile();
        dir.deleteOnExit();
        com.meteus.data.Database db = new com.meteus.data.Database(
                java.util.logging.Logger.getLogger("SocialFeatureTest"));
        db.init(new java.io.File(dir, "social.db").getAbsolutePath());
        return db;
    }

    /** 친구/요청/차단 테이블과 인덱스가 실제로 생성되는지 확인한다(DDL 오타 방지). */
    private static void socialTablesExistWithIndexes() throws Exception {
        com.meteus.data.Database db = freshDb();
        try (java.sql.Connection c = db.getConnection()) {
            Set<String> tables = new HashSet<>();
            try (java.sql.PreparedStatement ps = c.prepareStatement(
                    "SELECT name FROM sqlite_master WHERE type='table'");
                 java.sql.ResultSet rs = ps.executeQuery()) {
                while (rs.next()) tables.add(rs.getString(1));
            }
            assertTrue(tables.contains("friend_links"), "friend_links 테이블이 없습니다: " + tables);
            assertTrue(tables.contains("friend_requests"), "friend_requests 테이블이 없습니다: " + tables);
            assertTrue(tables.contains("player_blocks"), "player_blocks 테이블이 없습니다: " + tables);

            Set<String> indexes = new HashSet<>();
            try (java.sql.PreparedStatement ps = c.prepareStatement(
                    "SELECT name FROM sqlite_master WHERE type='index'");
                 java.sql.ResultSet rs = ps.executeQuery()) {
                while (rs.next()) indexes.add(rs.getString(1));
            }
            assertTrue(indexes.contains("idx_friend_links_b"), "역방향 조회 인덱스 누락: " + indexes);
            assertTrue(indexes.contains("idx_friend_requests_to"), "받은 요청 인덱스 누락: " + indexes);
            assertTrue(indexes.contains("idx_player_blocks_blocked"), "차단 역방향 인덱스 누락: " + indexes);
        } finally {
            db.close();
        }
    }

    /**
     * 접속 로드가 쿼리 도중 퇴장과 겹치면, 늦게 끝난 로드가 차단 캐시와 카운트를 되살리면 안 된다.
     */
    private static void staleFriendLoadDoesNotReviveBlocks() throws Exception {
        com.meteus.data.Database db = freshDb();
        java.util.UUID owner = java.util.UUID.randomUUID();
        com.meteus.social.FriendService service = new com.meteus.social.FriendService(
                db, new SocialConfig(new YamlConfiguration()));
        try (java.sql.Connection c = db.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO player_blocks(uuid,name,blocked_uuid,blocked_name,ts) VALUES(?,?,?,?,?)")) {
            for (int i = 0; i < 2; i++) {
                ps.setString(1, owner.toString());
                ps.setString(2, "Owner");
                ps.setString(3, java.util.UUID.randomUUID().toString());
                ps.setString(4, "Blocked" + i);
                ps.setLong(5, 1L);
                ps.executeUpdate();
            }
        }
        java.util.concurrent.CountDownLatch reached = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        com.meteus.social.FriendService.beforeCachePublish = () -> {
            reached.countDown();
            try {
                if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new IllegalStateException("unload did not release the load");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        };
        Thread loader = new Thread(() -> service.load(owner, "Owner"), "friend-load");
        try {
            loader.start();
            assertTrue(reached.await(5, java.util.concurrent.TimeUnit.SECONDS), "load should reach cache publish");
            service.unload(owner);
            release.countDown();
            loader.join(5000);
            assertFalse(loader.isAlive(), "load should finish after unload");
            assertFalse(service.isLoaded(owner), "퇴장한 플레이어가 로드된 채로 남으면 안 된다");
            assertEquals(0, service.totalBlockedRelations(), "퇴장 뒤에 끝난 로드가 차단 수를 되살렸다");
        } finally {
            com.meteus.social.FriendService.beforeCachePublish = null;
            release.countDown();
            loader.join(5000);
        }
        service.load(owner, "Owner");
        assertEquals(2, service.totalBlockedRelations(), "다시 접속하면 저장된 차단이 보여야 한다");
        service.unload(owner);
        assertEquals(0, service.totalBlockedRelations(), "정상 퇴장은 차단 수를 0으로 돌려야 한다");
        db.close();
    }

    /** 같은 관계를 두 번 넣으면 PK 로 거부되어야 한다(FriendService 의 중복 방지 전제). */
    private static void socialTablesEnforcePrimaryKeys() throws Exception {
        com.meteus.data.Database db = freshDb();
        String a = java.util.UUID.randomUUID().toString();
        String b = java.util.UUID.randomUUID().toString();
        try (java.sql.Connection c = db.getConnection()) {
            String linkSql = "INSERT INTO friend_links(uuid_a,uuid_b,name_a,name_b,since) VALUES(?,?,?,?,?)";
            try (java.sql.PreparedStatement ps = c.prepareStatement(linkSql)) {
                ps.setString(1, a);
                ps.setString(2, b);
                ps.setString(3, "A");
                ps.setString(4, "B");
                ps.setLong(5, System.currentTimeMillis());
                assertEquals(1, ps.executeUpdate());
            }
            try (java.sql.PreparedStatement ps = c.prepareStatement(linkSql)) {
                ps.setString(1, a);
                ps.setString(2, b);
                ps.setString(3, "A");
                ps.setString(4, "B");
                ps.setLong(5, System.currentTimeMillis());
                ps.executeUpdate();
                throw new AssertionError("중복 friend_links 삽입이 허용되었습니다");
            } catch (java.sql.SQLException expected) {
                // PK 중복 → 정상
            }

            String reqSql = "INSERT INTO friend_requests(from_uuid,from_name,to_uuid,to_name,ts) VALUES(?,?,?,?,?)";
            try (java.sql.PreparedStatement ps = c.prepareStatement(reqSql)) {
                ps.setString(1, a);
                ps.setString(2, "A");
                ps.setString(3, b);
                ps.setString(4, "B");
                ps.setLong(5, System.currentTimeMillis());
                assertEquals(1, ps.executeUpdate());
            }
            try (java.sql.PreparedStatement ps = c.prepareStatement(reqSql)) {
                ps.setString(1, a);
                ps.setString(2, "A");
                ps.setString(3, b);
                ps.setString(4, "B");
                ps.setLong(5, System.currentTimeMillis());
                ps.executeUpdate();
                throw new AssertionError("중복 friend_requests 삽입이 허용되었습니다");
            } catch (java.sql.SQLException expected) {
                // PK 중복 → 정상
            }

            String blockSql = "INSERT INTO player_blocks(uuid,name,blocked_uuid,blocked_name,ts) VALUES(?,?,?,?,?)";
            try (java.sql.PreparedStatement ps = c.prepareStatement(blockSql)) {
                ps.setString(1, a);
                ps.setString(2, "A");
                ps.setString(3, b);
                ps.setString(4, "B");
                ps.setLong(5, System.currentTimeMillis());
                assertEquals(1, ps.executeUpdate());
            }
            try (java.sql.PreparedStatement ps = c.prepareStatement(blockSql)) {
                ps.setString(1, a);
                ps.setString(2, "A");
                ps.setString(3, b);
                ps.setString(4, "B");
                ps.setLong(5, System.currentTimeMillis());
                ps.executeUpdate();
                throw new AssertionError("중복 player_blocks 삽입이 허용되었습니다");
            } catch (java.sql.SQLException expected) {
                // PK 중복 → 정상
            }
        } finally {
            db.close();
        }
    }
}
