package com.meteus;

import com.meteus.data.Database;
import com.meteus.rank.Rank;
import com.meteus.rank.RankRepository;
import com.meteus.rank.RankService;
import com.meteus.staff.MuteEntry;
import com.meteus.staff.MuteRepository;
import com.meteus.staff.MuteService;

import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * 랭크/채팅 금지 회귀 테스트 (서버 없이 실제 SQLite 로 실행).
 *
 * <p>검증 범위: 랭크 계층·별칭·탭 정렬 키·지급 가능 범위, 기간 파싱/표시,
 * {@code player_ranks}/{@code chat_mutes} 스키마와 저장·로드·삭제, 이름→UUID 조회.</p>
 */
public class RankStaffTest {

    private static final Logger LOG = Logger.getLogger("RankStaffTest");

    public static void main(String[] args) throws Exception {
        RankStaffTest t = new RankStaffTest();
        run("rankHierarchyAndAliases", t::rankHierarchyAndAliases);
        run("rankPrefixes", t::rankPrefixes);
        run("rankTabOrder", t::rankTabOrder);
        run("rankGrantRules", t::rankGrantRules);
        run("setRankAccess", t::setRankAccess);
        run("durationParsing", t::durationParsing);
        run("durationFormatting", t::durationFormatting);
        run("rankRepositoryRoundTrip", t::rankRepositoryRoundTrip);
        run("rankRepositoryFindByName", t::rankRepositoryFindByName);
        run("muteRepositoryRoundTrip", t::muteRepositoryRoundTrip);
        run("expiredMuteDeleteLeavesReplacement", t::expiredMuteDeleteLeavesReplacement);
        run("unloadKeepsOfflineRank", t::unloadKeepsOfflineRank);
        run("staleRankLoadDoesNotOverwriteSetRank", t::staleRankLoadDoesNotOverwriteSetRank);
        run("saveOpGrantedKeepsRankWrittenWhileItWaits", t::saveOpGrantedKeepsRankWrittenWhileItWaits);
        System.out.println("RankStaffTest: " + passed + " tests PASSED");
    }

    interface Body {
        void run() throws Exception;
    }

    private static int passed = 0;

    private static void run(String name, Body body) throws Exception {
        System.out.println("Running " + name + "...");
        body.run();
        passed++;
        System.out.println(name + " PASSED");
    }

    // ------------------------------------------------------------------ 랭크

    private void rankHierarchyAndAliases() {
        // 계층: DEFAULT < YOUTUBER < MODERATOR < ADMIN < OWNER
        check(Rank.DEFAULT.isAtLeast(Rank.DEFAULT), "DEFAULT >= DEFAULT");
        check(Rank.OWNER.isAtLeast(Rank.DEFAULT), "OWNER >= DEFAULT");
        check(!Rank.YOUTUBER.isAtLeast(Rank.MODERATOR), "YOUTUBER < MODERATOR");
        check(Rank.MODERATOR.isAtLeastAdmin() == false, "MODERATOR 는 어드민 아님");
        check(Rank.ADMIN.isAtLeastAdmin(), "ADMIN is admin");
        check(Rank.OWNER.isOwner(), "OWNER is owner");
        check(!Rank.YOUTUBER.isStaff(), "YOUTUBER 는 스태프 아님");
        check(Rank.MODERATOR.isStaff(), "MODERATOR 는 스태프");
        check(Rank.ADMIN.isStaff() && Rank.OWNER.isStaff(), "ADMIN/OWNER 스태프");

        // 권한 레벨
        check(Rank.DEFAULT.permissionLevel() == 0, "DEFAULT level 0");
        check(Rank.YOUTUBER.permissionLevel() == 0, "YOUTUBER level 0");
        check(Rank.MODERATOR.permissionLevel() == 2, "MODERATOR level 2");
        check(Rank.ADMIN.permissionLevel() == 4 && Rank.OWNER.permissionLevel() == 4, "ADMIN/OWNER level 4");

        // 별칭 파싱(영어/한글/축약)
        check(Rank.parse("youtuber") == Rank.YOUTUBER, "youtuber");
        check(Rank.parse("YT") == Rank.YOUTUBER, "YT");
        check(Rank.parse("유튜버") == Rank.YOUTUBER, "유튜버");
        check(Rank.parse("mod") == Rank.MODERATOR, "mod");
        check(Rank.parse("운영진") == Rank.MODERATOR, "운영진");
        check(Rank.parse("Admin") == Rank.ADMIN, "Admin");
        check(Rank.parse("관리자") == Rank.ADMIN, "관리자");
        check(Rank.parse("owner") == Rank.OWNER, "owner");
        check(Rank.parse("@owner") == Rank.OWNER, "@owner");
        check(Rank.parse("소유자") == Rank.OWNER, "소유자");
        check(Rank.parse("none") == Rank.DEFAULT, "none");
        check(Rank.parse("일반") == Rank.DEFAULT, "일반");
        check(Rank.parse("없는랭크") == null, "unknown -> null");
        check(Rank.parse("") == null, "empty -> null");
        check(Rank.parse(null) == null, "null -> null");
    }

    private void rankPrefixes() {
        check(Rank.DEFAULT.prefix().equals(net.kyori.adventure.text.Component.empty()), "DEFAULT 접두사 없음");
        check(Rank.DEFAULT.tag().equals(net.kyori.adventure.text.Component.empty()), "DEFAULT 태그 없음");
        for (Rank rank : Rank.values()) {
            if (rank == Rank.DEFAULT) continue;
            String plain = com.meteus.util.Text.plain(rank.prefix());
            check(plain.contains(rank.name()), rank.name() + " 접두사에 이름 포함: " + plain);
            String tagged = com.meteus.util.Text.plain(rank.tag());
            check(tagged.equals(rank.name() + " "), rank.name() + " 태그 형태(대괄호 없음): " + tagged);
        }
    }

    private void rankTabOrder() {
        check(Rank.OWNER.tabOrder() < Rank.ADMIN.tabOrder(), "OWNER 가 ADMIN 보다 위");
        check(Rank.ADMIN.tabOrder() < Rank.MODERATOR.tabOrder(), "ADMIN 이 MODERATOR 보다 위");
        check(Rank.MODERATOR.tabOrder() < Rank.YOUTUBER.tabOrder(), "MODERATOR 가 YOUTUBER 보다 위");
        check(Rank.YOUTUBER.tabOrder() < Rank.DEFAULT.tabOrder(), "YOUTUBER 가 일반보다 위");
        check(Rank.DEFAULT.tabOrder() == Rank.values().length - 1, "일반이 맨 아래");
        // 팀 이름("r<정렬키>_<uuid12>")이 16자를 넘지 않아야 한다.
        String teamName = "r" + Rank.OWNER.tabOrder() + "_" + "0123456789ab";
        check(teamName.length() <= 16, "팀 이름 길이 16자 이하: " + teamName.length());
    }

    private void rankGrantRules() {
        check(Rank.OWNER.canManage(Rank.ADMIN), "OWNER → ADMIN 가능");
        check(Rank.ADMIN.canManage(Rank.MODERATOR), "ADMIN → MODERATOR 가능");
        check(Rank.ADMIN.canManage(Rank.YOUTUBER), "ADMIN → YOUTUBER 가능");
        check(Rank.ADMIN.canManage(Rank.DEFAULT), "ADMIN → DEFAULT 가능(회수)");
        check(!Rank.ADMIN.canManage(Rank.ADMIN), "ADMIN → ADMIN 불가");
        check(!Rank.ADMIN.canManage(Rank.OWNER), "ADMIN → OWNER 불가");
        check(!Rank.MODERATOR.canManage(Rank.MODERATOR), "MODERATOR → MODERATOR 불가");
        // 계층상 YOUTUBER 는 일반보다는 위지만, 명령 사용 권한(ADMIN 이상)은 별도로 판정된다.
        check(Rank.YOUTUBER.canManage(Rank.DEFAULT), "YOUTUBER 는 일반보다 위");
        check(!Rank.YOUTUBER.canManage(Rank.MODERATOR), "YOUTUBER → MODERATOR 불가");
    }

    /** /setrank 는 콘솔, 소유자, 랭크가 붙여 주지 않은 4단계 OP 만. 그 셋은 자기 랭크도 지정한다. */
    private void setRankAccess() {
        check(RankService.mayManageRanks(true, Rank.DEFAULT, false, 0), "콘솔");
        check(RankService.mayManageRanks(false, Rank.OWNER, false, 0), "OP 없는 소유자");
        check(RankService.mayManageRanks(false, Rank.OWNER, true, 4), "랭크 OP 인 소유자");
        check(RankService.mayManageRanks(false, Rank.DEFAULT, false, 4), "진또배기 4단계 OP");
        check(RankService.mayManageRanks(false, Rank.ADMIN, false, 4), "원래 4단계 OP 이면서 관리자 랭크");
        check(!RankService.mayManageRanks(false, Rank.ADMIN, true, 4), "랭크가 붙여 준 4단계 OP 는 불가");
        check(!RankService.mayManageRanks(false, Rank.ADMIN, false, 0), "OP 없는 관리자 랭크는 불가");
        check(!RankService.mayManageRanks(false, Rank.DEFAULT, false, 3), "3단계 OP 는 불가");
        check(RankService.mayManageRanks(false, Rank.YOUTUBER, false, 4), "유튜버여도 진또배기 4단계 OP 면 가능");
        check(!RankService.mayManageRanks(false, Rank.YOUTUBER, true, 4), "유튜버 + 랭크가 준 OP 는 불가");
        check(!RankService.mayManageRanks(false, Rank.MODERATOR, false, 2), "운영진/2단계 불가");
    }

    // ------------------------------------------------------------------ 뮤트 기간

    private void durationParsing() {
        check(eq(MuteService.parseDuration("30m"), 30 * 60_000L), "30m");
        check(eq(MuteService.parseDuration("2h"), 2 * 3_600_000L), "2h");
        check(eq(MuteService.parseDuration("1d"), 86_400_000L), "1d");
        check(eq(MuteService.parseDuration("1w"), 7 * 86_400_000L), "1w");
        check(eq(MuteService.parseDuration("45s"), 45_000L), "45s");
        check(eq(MuteService.parseDuration("10"), 10 * 60_000L), "숫자만 = 분");
        check(eq(MuteService.parseDuration("10분"), 10 * 60_000L), "10분");
        check(eq(MuteService.parseDuration("3시간"), 3 * 3_600_000L), "3시간");
        check(eq(MuteService.parseDuration("2일"), 2 * 86_400_000L), "2일");
        check(eq(MuteService.parseDuration("영구"), Long.MAX_VALUE), "영구");
        check(eq(MuteService.parseDuration("permanent"), Long.MAX_VALUE), "permanent");
        check(MuteService.parseDuration("abc") == null, "abc 무효");
        check(MuteService.parseDuration("0m") == null, "0m 무효");
        check(MuteService.parseDuration("-5m") == null, "-5m 무효");
        check(MuteService.parseDuration("") == null, "빈 값 무효");
    }

    private void durationFormatting() {
        check(!MuteService.formatDuration(Long.MAX_VALUE - 1).equals("0초"), "긴 유한 기간도 오버플로 없이 표시");
        check(MuteService.formatDuration(-1).equals("0초"), "음수 기간은 0초");
        check(MuteService.formatDuration(1).equals("1초"), "남은 밀리초는 올림");
        check(MuteService.formatDuration(Long.MAX_VALUE).equals("영구"), "영구 표시");
        check(MuteService.formatDuration(30_000L).equals("30초"), "30초 표시: " + MuteService.formatDuration(30_000L));
        check(MuteService.formatDuration(3_600_000L).equals("1시간"), "1시간 표시: " + MuteService.formatDuration(3_600_000L));
        check(MuteService.formatDuration(90_000L).equals("1분 30초"), "1분 30초 표시: " + MuteService.formatDuration(90_000L));
        check(MuteService.formatDuration(86_400_000L).equals("1일"), "1일 표시: " + MuteService.formatDuration(86_400_000L));
    }

    // ------------------------------------------------------------------ DB

    private void rankRepositoryRoundTrip() throws Exception {
        Database db = freshDb();
        try {
            RankRepository repo = new RankRepository(db, LOG);
            UUID a = UUID.randomUUID();
            UUID b = UUID.randomUUID();
            repo.save(new RankRepository.Entry(a, "Steve", Rank.ADMIN, true, 1000L, "CONSOLE"));
            repo.save(new RankRepository.Entry(b, "Alex", Rank.MODERATOR, false, 2000L, "Steve"));

            RankRepository.Entry loaded = repo.load(a);
            check(loaded != null, "행 로드");
            check(loaded.rank() == Rank.ADMIN, "랭크 보존: " + loaded.rank());
            check(loaded.opGranted(), "op 플래그 보존");
            check("Steve".equals(loaded.name()), "이름 보존");
            check("CONSOLE".equals(loaded.updatedBy()), "처리자 보존");

            Map<UUID, RankRepository.Entry> all = repo.loadAll();
            check(all.size() == 2, "전체 로드 개수: " + all.size());
            check(all.get(b).rank() == Rank.MODERATOR, "MODERATOR 보존");

            // 랭크 변경 시 기존 OP 플래그가 유지되는지
            repo.save(new RankRepository.Entry(a, "Steve", Rank.DEFAULT, true, 3000L, "Steve"));
            check(repo.load(a).rank() == Rank.DEFAULT, "DEFAULT 로 변경");
            check(repo.load(a).opGranted(), "OP 플래그 유지");

            // OP 플래그만 갱신(행이 없으면 DEFAULT 행 생성)
            UUID c = UUID.randomUUID();
            repo.saveOpGranted(c, "Herobrine", true, "system(rank)");
            RankRepository.Entry created = repo.load(c);
            check(created != null && created.rank() == Rank.DEFAULT, "OP 플래그용 기본 행 생성");
            check(created.opGranted(), "새 행 OP 플래그");
            repo.saveOpGranted(c, "Herobrine", false, "system(rank)");
            check(!repo.load(c).opGranted(), "OP 플래그 회수");

            repo.delete(a);
            check(repo.load(a) == null, "행 삭제");
        } finally {
            db.close();
        }
    }

    private void rankRepositoryFindByName() throws Exception {
        Database db = freshDb();
        try {
            RankRepository repo = new RankRepository(db, LOG);
            UUID ranked = UUID.randomUUID();
            UUID statsOnly = UUID.randomUUID();
            repo.save(new RankRepository.Entry(ranked, "Notch", Rank.OWNER, false, 1000L, "CONSOLE"));
            try (Connection c = db.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "INSERT INTO player_stats(uuid, name, kills, deaths) VALUES(?, ?, 0, 0)")) {
                ps.setString(1, statsOnly.toString());
                ps.setString(2, "jeb_");
                ps.executeUpdate();
            }
            check(ranked.equals(repo.findUuidByName("notch")), "랭크 기록에서 대소문자 무시 조회");
            check(statsOnly.equals(repo.findUuidByName("JEB_")), "스탯 기록에서 조회");
            check(repo.findUuidByName("Unknown") == null, "없는 이름 -> null");
            check("Notch".equals(repo.findName(ranked)), "UUID → 이름");
            check("jeb_".equals(repo.findName(statsOnly)), "스탯만 있는 UUID → 이름");
        } finally {
            db.close();
        }
    }

    private void muteRepositoryRoundTrip() throws Exception {
        Database db = freshDb();
        try {
            MuteRepository repo = new MuteRepository(db, LOG);
            long now = System.currentTimeMillis();
            UUID a = UUID.randomUUID();
            MuteEntry entry = new MuteEntry(a, "Griefer", now + 60_000L, "스팸", "Mod", now);
            repo.save(entry);

            Map<UUID, MuteEntry> all = repo.loadAll();
            check(all.size() == 1, "뮤트 전체 로드");
            MuteEntry loaded = all.get(a);
            check(loaded != null, "뮤트 행 로드");
            check(loaded.until() == entry.until(), "해제 시각 보존");
            check("스팸".equals(loaded.reason()), "사유 보존");
            check("Mod".equals(loaded.staffName()), "처리자 보존");
            check(!loaded.expired(now), "만료 전");
            check(loaded.expired(now + 120_000L), "만료 후");
            check(loaded.remainingMs(now) == 60_000L, "남은 시간: " + loaded.remainingMs(now));

            MuteEntry permanent = new MuteEntry(UUID.randomUUID(), "Perm", Long.MAX_VALUE, "", "Owner", now);
            check(permanent.permanent() && !permanent.expired(Long.MAX_VALUE - 1), "영구 뮤트 만료 없음");

            repo.delete(a);
            check(repo.loadAll().isEmpty(), "뮤트 삭제");

            // 스키마가 실제로 만들어졌는지 확인
            try (Connection c = db.getConnection(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT name FROM sqlite_master WHERE type='table' AND name IN ('player_ranks','chat_mutes')")) {
                int count = 0;
                while (rs.next()) count++;
                check(count == 2, "스키마 테이블 2개 존재: " + count);
            }
        } finally {
            db.close();
        }
    }

    private void expiredMuteDeleteLeavesReplacement() throws Exception {
        Database db = freshDb();
        try {
            MuteRepository repo = new MuteRepository(db, LOG);
            UUID id = UUID.randomUUID();
            long now = System.currentTimeMillis();
            MuteEntry expired = new MuteEntry(id, "Griefer", 1L, "old", "Mod", 0L);
            MuteEntry replacement = new MuteEntry(id, "Griefer", now + 60_000L, "new", "Mod", now);
            repo.save(expired);
            repo.delete(id, expired.until());
            check(repo.loadAll().isEmpty(), "만료된 until 과 같은 행은 지워진다");
            repo.save(replacement);
            repo.delete(id, expired.until());
            MuteEntry left = repo.loadAll().get(id);
            check(left != null && left.until() == replacement.until(), "새 뮤트의 until 은 옛 삭제에 지워지면 안 된다");
            check("new".equals(left.reason()), "새 사유 유지");
            repo.delete(id);
            check(repo.loadAll().isEmpty(), "명시적 해제는 행을 지운다");
        } finally {
            db.close();
        }
    }

    private void unloadKeepsOfflineRank() throws Exception {
        Database db = freshDb();
        try {
            UUID id = UUID.randomUUID();
            RankRepository repo = new RankRepository(db, LOG);
            repo.save(new RankRepository.Entry(id, "Owner", Rank.OWNER, true, 1L, "CONSOLE"));
            RankService ranks = new RankService(db, LOG);
            ranks.load(id);
            check(ranks.rankOf(id) == Rank.OWNER, "로드된 랭크");
            ranks.unload(id);
            check(ranks.rankOf(id) == Rank.OWNER, "퇴장 후에도 오프라인 계층 검사는 OWNER 를 본다");
            check("Owner".equals(ranks.nameOf(id)), "이름 캐시도 남는다");
        } finally {
            db.close();
        }
    }

    private void staleRankLoadDoesNotOverwriteSetRank() throws Exception {
        Database db = freshDb();
        try {
            UUID id = UUID.randomUUID();
            RankRepository repo = new RankRepository(db, LOG);
            repo.save(new RankRepository.Entry(id, "Mod", Rank.MODERATOR, false, 1L, "CONSOLE"));
            RankService ranks = new RankService(db, LOG);
            RankService.beforeCachePublish = () -> ranks.setRank(id, "Mod", Rank.OWNER, "admin");
            ranks.load(id);
            check(ranks.rankOf(id) == Rank.OWNER, "쿼리 도중 지급한 랭크를 늦은 로드가 덮으면 안 된다");
            RankRepository.Entry stored = repo.load(id);
            check(stored != null && stored.rank() == Rank.OWNER, "DB 에도 OWNER 가 남아야 한다");
        } finally {
            RankService.beforeCachePublish = null;
            db.close();
        }
    }

    private void saveOpGrantedKeepsRankWrittenWhileItWaits() throws Exception {
        Database db = freshDb();
        try {
            RankRepository repo = new RankRepository(db, LOG);
            UUID id = UUID.randomUUID();
            repo.save(new RankRepository.Entry(id, "Steve", Rank.MODERATOR, false, 1L, "CONSOLE"));

            CountDownLatch reached = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            AtomicReference<Throwable> error = new AtomicReference<>();
            Thread worker = new Thread(() -> {
                try {
                    repo.saveOpGranted(id, "Stale", true, "system(rank)");
                } catch (Throwable t) {
                    error.set(t);
                }
            }, "rank-op-writer");
            Field field = Database.class.getDeclaredField("dataSource");
            field.setAccessible(true);
            HikariDataSource real = (HikariDataSource) field.get(db);
            field.set(db, new RankWriteGate(real, worker, reached, release));
            worker.start();
            check(reached.await(5, TimeUnit.SECONDS), "saveOpGranted 가 쓰기에 도달하지 않았다");
            repo.save(new RankRepository.Entry(id, "Alex", Rank.OWNER, false, 2L, "CONSOLE"));
            release.countDown();
            worker.join(5000);
            if (error.get() != null) throw new AssertionError("saveOpGranted failed", error.get());
            check(!worker.isAlive(), "saveOpGranted 가 끝나지 않았다");

            RankRepository.Entry stored = repo.load(id);
            check(stored != null && stored.rank() == Rank.OWNER,
                    "OP 플래그 저장이 기다리는 동안 기록된 랭크를 되돌리면 안 된다: " + (stored == null ? null : stored.rank()));
            check(stored.opGranted(), "OP 플래그는 켜져야 한다");
            check("Alex".equals(stored.name()), "기다리는 동안 바뀐 이름은 유지된다: " + stored.name());
        } finally {
            db.close();
        }
    }

    /**
     * 워커의 player_ranks INSERT 가 실행되기 직전에 멈춘다.
     * 그 사이 다른 연결이 랭크를 바꾸면, 플래그 쓰기는 그 랭크를 덮어쓰지 않아야 한다.
     */
    private static final class RankWriteGate extends HikariDataSource {
        private final HikariDataSource real;
        private final Thread worker;
        private final CountDownLatch reached;
        private final CountDownLatch release;

        RankWriteGate(HikariDataSource real, Thread worker, CountDownLatch reached, CountDownLatch release) {
            this.real = real;
            this.worker = worker;
            this.reached = reached;
            this.release = release;
        }

        @Override
        public Connection getConnection() throws SQLException {
            Connection raw = real.getConnection();
            if (Thread.currentThread() != worker) return raw;
            return (Connection) Proxy.newProxyInstance(RankStaffTest.class.getClassLoader(), new Class<?>[]{Connection.class},
                    (proxy, method, args) -> guard(raw, method, args));
        }

        private Object guard(Connection raw, java.lang.reflect.Method method, Object[] args) throws Throwable {
            if ("prepareStatement".equals(method.getName()) && args != null && args.length > 0 && args[0] instanceof String sql
                    && sql.contains("player_ranks") && sql.contains("INSERT") && reached.getCount() > 0) {
                reached.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new SQLException("rank write was not released");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("rank write wait interrupted", e);
                }
            }
            try {
                return method.invoke(raw, args);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException re) throw re;
                if (cause instanceof Error err) throw err;
                if (cause instanceof SQLException se) throw se;
                throw new RuntimeException(cause);
            }
        }

        @Override
        public void close() {
            try {
                real.close();
            } finally {
                super.close();
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static Database freshDb() throws Exception {
        File dir = Files.createTempDirectory("meteus-rank-test").toFile();
        dir.deleteOnExit();
        Database db = new Database(LOG);
        db.init(new File(dir, "stats.db").getAbsolutePath());
        return db;
    }

    private static boolean eq(Long value, long expected) {
        return value != null && value == expected;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
