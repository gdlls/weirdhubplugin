package com.meteus;

import com.meteus.arena.ArenaService;
import com.meteus.arena.Cell;
import com.meteus.battle.BattleMode;
import com.meteus.battle.BattleSession;
import com.meteus.battle.BattleTeam;
import com.meteus.battle.PartyBattleService;
import com.meteus.config.FFAConfig;
import com.meteus.data.Database;
import com.meteus.data.PlayerDataService;
import com.meteus.data.PlayerStats;
import com.meteus.game.FFAManager;
import com.meteus.game.FightSession;
import com.meteus.game.VisibilityService;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.listener.CreeperKitListener;
import com.meteus.rule.RuleConfig;
import com.meteus.rule.RuleService;
import com.meteus.uhc.UHCRollbackListener;
import com.meteus.uhc.UHCRollbackService;
import com.meteus.uhc.UHCService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 데이터 계층/롤백/가시성 회귀 테스트 (서버 없이 실제 SQLite + JDK Proxy 스텁으로 실행).
 */
public class DataLayerTest {

    private static final Logger LOG = Logger.getLogger("DataLayerTest");

    public static void main(String[] args) throws Exception {
        DataLayerTest t = new DataLayerTest();
        run("roundTripAndNoSaveOnUnchangedLogin", t::roundTripAndNoSaveOnUnchangedLogin);
        run("placeholderIsNeverPersisted", t::placeholderIsNeverPersisted);
        run("queryExecutorRejectsAfterShutdown", t::queryExecutorRejectsAfterShutdown);
        run("querySaturationDoesNotRunOnCaller", t::querySaturationDoesNotRunOnCaller);
        run("loadReplacesPlaceholder", t::loadReplacesPlaceholder);
        run("loadFailureBlocksSave", t::loadFailureBlocksSave);
        run("concurrentFlushAndUnloadKeepsLatestValue", t::concurrentFlushAndUnloadKeepsLatestValue);
        run("uhcRollbackRestoresEverythingGroupedByChunk", t::uhcRollbackRestoresEverythingGroupedByChunk);
        run("uhcRollbackGroupsLargeMixedCoordinateSetByChunk", t::uhcRollbackGroupsLargeMixedCoordinateSetByChunk);
        run("visibilityRevealsRejoinedHiddenPlayer", t::visibilityRevealsRejoinedHiddenPlayer);
        run("dailyAndMonthlyDeathRanksFollowKillLog", t::dailyAndMonthlyDeathRanksFollowKillLog);
        run("dirtyFlagSurvivesConcurrentClear", t::dirtyFlagSurvivesConcurrentClear);
        run("failedReloadDoesNotPoisonCache", t::failedReloadDoesNotPoisonCache);
        run("corruptCustomKitBlocksSave", t::corruptCustomKitBlocksSave);
        run("acceptedRulesSurviveStaleLoad", t::acceptedRulesSurviveStaleLoad);
        run("acceptSurvivesRejoinBeforeInsert", t::acceptSurvivesRejoinBeforeInsert);
        run("failedAcceptInsertStaysPending", t::failedAcceptInsertStaysPending);
        run("acceptStaysWhenInsertCommitsBeforeApply", t::acceptStaysWhenInsertCommitsBeforeApply);
        run("quitDuringLoadKeepsDirtySnapshot", t::quitDuringLoadKeepsDirtySnapshot);
        run("failedQuitSaveRejoinKeepsSnapshot", t::failedQuitSaveRejoinKeepsSnapshot);
        run("rejectedReconnectKeepsUnsavedStats", t::rejectedReconnectKeepsUnsavedStats);
        run("partiallyCorruptLayoutsAreNotOverwritten", t::partiallyCorruptLayoutsAreNotOverwritten);
        run("historyRowsAndCountShareSnapshot", t::historyRowsAndCountShareSnapshot);
        run("structureGrowRecordsCurrentBlock", t::structureGrowRecordsCurrentBlock);
        run("failedCellLoadReleasesTailSlot", t::failedCellLoadReleasesTailSlot);
        run("buildingAbortReleasesBuildSlot", t::buildingAbortReleasesBuildSlot);
        run("streamStartFailureRunsCleanup", t::streamStartFailureRunsCleanup);
        run("withdrawnBattlePlayerIsNotRestored", t::withdrawnBattlePlayerIsNotRestored);
        run("databaseRecreatesMissingDataFolder", t::databaseRecreatesMissingDataFolder);
        run("databaseFailsFastWhenStorageIsUnavailable", t::databaseFailsFastWhenStorageIsUnavailable);
        run("creeperKitAutoIgniteAppliesOnlyToActiveCreeperKit", t::creeperKitAutoIgniteAppliesOnlyToActiveCreeperKit);
        System.out.println("DataLayerTest: " + passed + " tests PASSED");
    }

    interface Body { void run() throws Exception; }

    private void queryExecutorRejectsAfterShutdown() throws Exception {
        Database db = new Database(LOG);
        db.close();
        assertThrows(java.util.concurrent.RejectedExecutionException.class,
                () -> java.util.concurrent.CompletableFuture.supplyAsync(() -> 1, db.ioExecutor()));
        PlayerDataService service = new PlayerDataService(db, fakePlugin());
        assertTrue(service.load(UUID.randomUUID(), "Closed").get(1, java.util.concurrent.TimeUnit.SECONDS).isLoadFailed());
    }

    private void querySaturationDoesNotRunOnCaller() throws Exception {
        Database db = new Database(LOG);
        var pool = (java.util.concurrent.ThreadPoolExecutor) db.ioExecutor();
        var release = new java.util.concurrent.CountDownLatch(1);
        try {
            for (int i = 0; i < pool.getMaximumPoolSize(); i++) {
                pool.execute(() -> {
                    try { release.await(); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                });
            }
            while (pool.getQueue().offer(() -> {})) { }
            var ran = new AtomicBoolean();
            assertThrows(java.util.concurrent.RejectedExecutionException.class, () -> pool.execute(() -> ran.set(true)));
            assertFalse(ran.get(), "DB overload must not run queries on the server tick thread");
        } finally {
            release.countDown();
            db.close();
        }
    }

    private static int passed = 0;

    private static void run(String name, Body body) throws Exception {
        System.out.println("Running " + name + "...");
        body.run();
        passed++;
        System.out.println(name + " PASSED");
    }

    // ------------------------------------------------------------------ helpers

    private static Plugin fakePlugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
                (proxy, method, a) -> switch (method.getName()) {
                    case "getLogger" -> LOG;
                    case "isEnabled" -> true;
                    case "getName" -> "MeteusTest";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == a[0];
                    case "toString" -> "FakePlugin";
                    default -> null;
                });
    }

    private static Database freshDb() throws Exception {
        File dir = Files.createTempDirectory("meteus-test").toFile();
        dir.deleteOnExit();
        Database db = new Database(LOG);
        db.init(new File(dir, "stats.db").getAbsolutePath());
        return db;
    }

    private static int dbKills(Database db, UUID uuid) throws Exception {
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT kills FROM player_stats WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        }
    }

    // ------------------------------------------------------------------ PlayerDataService

    void roundTripAndNoSaveOnUnchangedLogin() throws Exception {
        Database db = freshDb();
        Plugin plugin = fakePlugin();
        UUID id = UUID.randomUUID();

        PlayerDataService s1 = new PlayerDataService(db, plugin);
        PlayerStats first = s1.load(id, "Alice").join();
        assertFalse(first.isLoadFailed());
        assertTrue(first.isDirty(), "신규 유저는 행 생성을 위해 저장 대상이어야 한다");
        first.addKill();
        first.addKill();
        s1.unload(id);
        s1.shutdown();
        assertEquals(2, dbKills(db, id));

        PlayerDataService s2 = new PlayerDataService(db, plugin);
        PlayerStats again = s2.load(id, "Alice").join();
        assertEquals(2, again.getKills());
        assertEquals("Alice", again.getName());
        assertFalse(again.isDirty(), "이름이 같으면 접속만으로 저장(전체 DELETE/INSERT)이 일어나면 안 된다");

        PlayerStats renamed = s2.load(id, "Alicia").join();
        assertTrue(renamed.isDirty(), "닉네임 변경은 저장되어야 한다");
        s2.shutdown();
        db.close();
    }

    void placeholderIsNeverPersisted() throws Exception {
        Database db = freshDb();
        Plugin plugin = fakePlugin();
        UUID id = UUID.randomUUID();

        PlayerDataService s = new PlayerDataService(db, plugin);
        PlayerStats placeholder = s.get(id);
        assertTrue(placeholder.isLoadFailed(), "로드 전 get()은 저장이 막힌 임시 객체여야 한다");
        assertNull(s.peek(UUID.randomUUID()), "peek는 캐시 항목을 만들지 않아야 한다");
        placeholder.addKill();
        s.unload(id);
        s.shutdown();
        assertEquals(-1, dbKills(db, id), "임시 객체가 DB 행을 만들거나 덮어쓰면 안 된다");
        db.close();
    }

    void loadReplacesPlaceholder() throws Exception {
        Database db = freshDb();
        Plugin plugin = fakePlugin();
        UUID id = UUID.randomUUID();

        PlayerDataService seed = new PlayerDataService(db, plugin);
        PlayerStats st = seed.load(id, "Bob").join();
        for (int i = 0; i < 5; i++) st.addKill();
        seed.unload(id);
        seed.shutdown();

        PlayerDataService s = new PlayerDataService(db, plugin);
        PlayerStats placeholder = s.get(id);
        placeholder.addKill(); // 임시 객체가 dirty여도
        PlayerStats loaded = s.load(id, "Bob").join();
        assertNotSame(placeholder, loaded, "로드 결과가 임시 객체를 대체해야 한다");
        assertEquals(5, loaded.getKills());
        assertSame(loaded, s.get(id));
        s.shutdown();
        assertEquals(5, dbKills(db, id));
        db.close();
    }

    void loadFailureBlocksSave() throws Exception {
        Database db = freshDb();
        Plugin plugin = fakePlugin();
        UUID id = UUID.randomUUID();

        PlayerDataService seed = new PlayerDataService(db, plugin);
        PlayerStats st = seed.load(id, "Carol").join();
        for (int i = 0; i < 7; i++) st.addKill();
        seed.unload(id);
        seed.shutdown();
        assertEquals(7, dbKills(db, id));

        try (Connection c = db.getConnection(); Statement stmt = c.createStatement()) {
            stmt.execute("ALTER TABLE player_custom_kits RENAME TO player_custom_kits_bak");
        }
        PlayerDataService s = new PlayerDataService(db, plugin);
        PlayerStats failed = s.load(id, "Carol").join();
        assertTrue(failed.isLoadFailed());
        failed.addKill();
        s.unload(id);
        s.shutdown();
        try (Connection c = db.getConnection(); Statement stmt = c.createStatement()) {
            stmt.execute("ALTER TABLE player_custom_kits_bak RENAME TO player_custom_kits");
        }
        assertEquals(7, dbKills(db, id), "로드 실패한 기본값이 실제 행을 덮어쓰면 안 된다");
        db.close();
    }

    void concurrentFlushAndUnloadKeepsLatestValue() throws Exception {
        Database db = freshDb();
        Plugin plugin = fakePlugin();
        PlayerDataService s = new PlayerDataService(db, plugin);
        int players = 40;
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < players; i++) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            s.load(id, "P" + i).join();
        }
        // flush(비공개)를 백그라운드에서 계속 돌리면서 메인 스레드처럼 킬을 올리고 퇴장시킨다.
        java.lang.reflect.Method flush = PlayerDataService.class.getDeclaredMethod("flushDirty");
        flush.setAccessible(true);
        java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicReference<Throwable> flushError = new java.util.concurrent.atomic.AtomicReference<>();
        Thread flusher = new Thread(() -> {
            while (!stop.get()) {
                try {
                    flush.invoke(s);
                } catch (Throwable t) {
                    flushError.set(t);
                    return;
                }
            }
        });
        flusher.start();
        for (int round = 0; round < 25; round++) {
            for (UUID id : ids) s.get(id).addKill();
        }
        for (UUID id : ids) s.unload(id);
        stop.set(true);
        flusher.join();
        assertNull(flushError.get(), "flush 중 동시 수정 예외가 나면 안 된다");
        s.shutdown();
        for (UUID id : ids) assertEquals(25, dbKills(db, id), "마지막 값이 저장되어야 한다 (늦은 저장이 덮어쓰면 안 됨)");
        db.close();
    }

    // ------------------------------------------------------------------ UHC rollback

    record SetCall(int x, int y, int z, BlockData data) {}

    @SuppressWarnings("unchecked")
    private static <T> T stub(Class<T> type, java.lang.reflect.InvocationHandler h) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, h);
    }

    /** setBlockData 호출 순서를 기록하는 World 스텁. */
    private static World recordingWorld(List<SetCall> calls) {
        return stub(World.class, (proxy, m, a) -> switch (m.getName()) {
            case "getEntities" -> List.of();
            case "getBlockAt" -> {
                int x = (int) a[0], y = (int) a[1], z = (int) a[2];
                yield stub(Block.class, (bp, bm, ba) -> {
                    if (bm.getName().equals("setBlockData")) calls.add(new SetCall(x, y, z, (BlockData) ba[0]));
                    return null;
                });
            }
            case "hashCode" -> 1;
            case "equals" -> proxy == a[0];
            default -> null;
        });
    }

    void uhcRollbackRestoresEverythingGroupedByChunk() {
        List<SetCall> calls = new ArrayList<>();
        World world = recordingWorld(calls);
        BlockData stone = stub(BlockData.class, (p, m, a) -> m.getName().equals("hashCode") ? 2 : m.getName().equals("equals") ? p == a[0] : null);
        BlockData dirt = stub(BlockData.class, (p, m, a) -> m.getName().equals("hashCode") ? 3 : m.getName().equals("equals") ? p == a[0] : null);

        UHCRollbackService svc = new UHCRollbackService();
        // 서로 다른 청크를 섞어서 기록 (음수 좌표 포함)
        svc.record(100, 64, 100, stone);
        svc.record(-5, -60, -5, dirt);
        svc.record(101, 65, 101, dirt);
        svc.record(-20, 70, 300, stone);
        svc.record(100, 64, 100, dirt); // 최초 원본만 보존되어야 한다
        assertEquals(4, svc.size());

        boolean[] done = {false};
        svc.rollbackAll(null, world, () -> done[0] = true);
        assertTrue(done[0]);
        assertEquals(4, calls.size());
        assertTrue(svc.isEmpty());
        for (SetCall c : calls) {
            if (c.x() == 100 && c.z() == 100) assertSame(stone, c.data(), "최초 원본 상태로 복원");
        }
        // 같은 청크(6,6)의 두 블록은 연속해서 처리된다.
        int idxA = -1, idxB = -1;
        for (int i = 0; i < calls.size(); i++) {
            if (calls.get(i).x() == 100) idxA = i;
            if (calls.get(i).x() == 101) idxB = i;
        }
        assertEquals(1, Math.abs(idxA - idxB));
        // 좌표 패킹 왕복 (음수 포함)
        long key = UHCRollbackService.pack(-20, -60, 300);
        assertEquals(-20, UHCRollbackService.unpackX(key));
        assertEquals(-60, UHCRollbackService.unpackY(key));
        assertEquals(300, UHCRollbackService.unpackZ(key));
    }

    /**
     * 대량 + 음수 좌표에서도 "같은 청크는 연속 처리" 계약이 유지되는지 확인한다.
     * 청크 정렬을 박싱 없는(원시 long) 방식으로 바꾼 경로의 회귀 방지용.
     */
    void uhcRollbackGroupsLargeMixedCoordinateSetByChunk() {
        List<SetCall> calls = new ArrayList<>();
        World world = recordingWorld(calls);
        BlockData stone = stub(BlockData.class, (p, m, a) ->
                m.getName().equals("hashCode") ? 2 : m.getName().equals("equals") ? p == a[0] : null);

        UHCRollbackService svc = new UHCRollbackService();
        java.util.Random rnd = new java.util.Random(20240607L);
        for (int i = 0; i < 800; i++) {
            svc.record(rnd.nextInt(600) - 300, 60 + rnd.nextInt(20), rnd.nextInt(600) - 300, stone);
        }
        int recorded = svc.size();
        assertTrue(recorded > 100, "정렬 경로를 타려면 데이터가 충분히 많아야 한다");

        svc.rollbackAll(null, world, null);
        assertEquals(recorded, calls.size(), "기록한 블록이 모두 복원돼야 한다");
        assertTrue(svc.isEmpty());

        java.util.Set<Long> closed = new java.util.HashSet<>();
        long prevChunk = Long.MIN_VALUE;
        for (SetCall c : calls) {
            long chunk = (((long) (c.x() >> 4)) << 32) ^ ((c.z() >> 4) & 0xFFFFFFFFL);
            if (chunk == prevChunk) continue;
            assertTrue(closed.add(chunk),
                    "같은 청크(" + (c.x() >> 4) + "," + (c.z() >> 4) + ")가 나뉘어 처리되면 안 된다");
            prevChunk = chunk;
        }
    }

    /**
     * 하루/한달 데스 순위는 kill_log 의 victim_uuid 집계다. 킬 순위(killer_uuid)와 숫자가 달라도
     * 전적 요약은 그 순위를 돌려줘야 하고, 데스가 0이면 순위도 0이다.
     */
    void dailyAndMonthlyDeathRanksFollowKillLog() throws Exception {
        Database db = freshDb();
        Plugin plugin = fakePlugin();
        PlayerDataService svc = new PlayerDataService(db, plugin);
        UUID reaper = UUID.randomUUID();
        UUID alpha = UUID.randomUUID();
        UUID bravo = UUID.randomUUID();
        UUID charlie = UUID.randomUUID();
        UUID delta = UUID.randomUUID();
        UUID echo = UUID.randomUUID();
        UUID dummy = UUID.randomUUID();

        // 오늘 데스: dummy 7, Alpha 4, Bravo 2, Charlie 2. 오늘 킬: Reaper 8, Bravo 6, Alpha 1.
        // 데스 순위를 killer_uuid 로 세면 Alpha(데스 4)는 Reaper·Bravo 에게 밀려 3위가 된다.
        for (int i = 0; i < 4; i++) db.recordKill(reaper, "Reaper", alpha, 1);
        for (int i = 0; i < 2; i++) db.recordKill(reaper, "Reaper", bravo, 1);
        for (int i = 0; i < 2; i++) db.recordKill(reaper, "Reaper", charlie, 1);
        db.recordKill(alpha, "Alpha", dummy, 1);
        for (int i = 0; i < 6; i++) db.recordKill(bravo, "Bravo", dummy, 1);

        long todayStart = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        long monthStart = java.time.YearMonth.now().atDay(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        boolean monthHasEarlierDay = monthStart < todayStart;
        if (monthHasEarlierDay) {
            try (Connection c = db.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "INSERT INTO kill_log(killer_uuid, killer_name, victim_uuid, streak, ts) VALUES(?, ?, ?, ?, ?)")) {
                for (int i = 0; i < 10; i++) {
                    ps.setString(1, reaper.toString());
                    ps.setString(2, "Reaper");
                    ps.setString(3, echo.toString());
                    ps.setInt(4, 1);
                    ps.setLong(5, monthStart);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }

        PlayerDataService.StatsSummary a = svc.statsSummaryAsync(alpha).join();
        PlayerDataService.StatsSummary b = svc.statsSummaryAsync(bravo).join();
        PlayerDataService.StatsSummary c = svc.statsSummaryAsync(charlie).join();
        PlayerDataService.StatsSummary d = svc.statsSummaryAsync(delta).join();

        assertEquals(4, a.dailyDeaths());
        assertEquals(2, a.dailyDeathsRank());
        assertEquals(1, a.dailyKills());
        assertEquals(3, a.dailyKillsRank());
        assertEquals(2, b.dailyDeaths());
        assertEquals(3, b.dailyDeathsRank());
        assertEquals(6, b.dailyKills());
        assertEquals(2, b.dailyKillsRank());
        assertEquals(2, c.dailyDeaths());
        assertEquals(3, c.dailyDeathsRank(), "같은 데스 수는 같은 순위");
        assertEquals(0, d.dailyDeaths());
        assertEquals(0, d.dailyDeathsRank());

        if (monthHasEarlierDay) {
            PlayerDataService.StatsSummary e = svc.statsSummaryAsync(echo).join();
            assertEquals(0, e.dailyDeaths());
            assertEquals(0, e.dailyDeathsRank());
            assertEquals(10, e.monthlyDeaths());
            assertEquals(1, e.monthlyDeathsRank());
            assertEquals(4, a.monthlyDeaths());
            assertEquals(3, a.monthlyDeathsRank(), "이번 달의 이전 사망이 한달 데스 순위에 포함된다");
        } else {
            assertEquals(a.dailyDeathsRank(), a.monthlyDeathsRank());
            assertEquals(b.dailyDeathsRank(), b.monthlyDeathsRank());
        }

        svc.shutdown();
        db.close();
    }

    // ------------------------------------------------------------------ visibility

    void visibilityRevealsRejoinedHiddenPlayer() {
        List<String> log = new ArrayList<>();
        UUID viewerId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        Player viewer = fakePlayer(viewerId, "viewer", log);
        Player target = fakePlayer(targetId, "target", log);
        VisibilityService vis = new VisibilityService(fakePlugin());

        vis.hide(viewer, target);
        assertEquals(List.of("viewer.hide(target)"), log);
        vis.hide(viewer, target);
        assertEquals(1, log.size(), "같은 상태 재요청은 no-op");

        // 숨겨진 쪽(target)이 퇴장 → 재접속. Bukkit은 viewer 쪽 숨김을 유지하므로 show가 실제로 실행돼야 한다.
        vis.clearPlayer(targetId);
        vis.show(viewer, target);
        assertEquals("viewer.show(target)", log.get(log.size() - 1), "재접속한 플레이어가 영구히 안 보이면 안 된다");

        // 보는 쪽(viewer)이 퇴장하면 새 Player 객체라 모두 보이는 상태로 시작한다 → 다시 숨길 때 실제 호출.
        vis.hide(viewer, target);
        int before = log.size();
        vis.clearPlayer(viewerId);
        vis.hide(viewer, target);
        assertEquals(before + 1, log.size());
    }

    void dirtyFlagSurvivesConcurrentClear() throws Exception {
        UUID id = UUID.randomUUID();
        for (int i = 0; i < 4000; i++) {
            PlayerStats stats = new PlayerStats(id);
            long before = stats.revision();
            CyclicBarrier barrier = new CyclicBarrier(2);
            Thread writer = new Thread(() -> {
                try {
                    barrier.await();
                    stats.addKill();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            writer.start();
            barrier.await();
            stats.clearDirtyIfRevision(before);
            writer.join();
            if (stats.getKills() == 1) {
                assertTrue(stats.isDirty(), "킬이 반영됐으면 dirty 가 남아 다음 저장이 그 킬을 써야 한다");
            }
        }
    }

    void failedReloadDoesNotPoisonCache() throws Exception {
        Database db = freshDb();
        PlayerDataService svc = new PlayerDataService(db, fakePlugin());
        UUID id = UUID.randomUUID();
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO player_stats(uuid, name, kills) VALUES (?, ?, 3)")) {
            ps.setString(1, id.toString());
            ps.setString(2, "Alpha");
            ps.executeUpdate();
        }
        PlayerStats first = svc.load(id, "Alpha").join();
        first.addKill();
        assertEquals(4, first.getKills());
        assertTrue(first.isDirty());
        try (Statement st = db.getConnection().createStatement()) {
            st.execute("ALTER TABLE player_stats RENAME TO player_stats_hidden");
        }
        PlayerStats second = svc.load(id, "Alpha").join();
        assertSame(first, second);
        assertFalse(second.isLoadFailed(), "조회 실패가 살아있는 프로필을 저장 금지로 만들면 안 된다");
        assertEquals(4, second.getKills());
        assertTrue(second.isDirty());
        db.close();
    }

    void corruptCustomKitBlocksSave() throws Exception {
        Database db = freshDb();
        PlayerDataService svc = new PlayerDataService(db, fakePlugin());
        UUID id = UUID.randomUUID();
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO player_custom_kits(uuid, kit_id, preset_index, name, data, is_active) VALUES (?, 'SWORD', 0, 'kit', ?, 1)")) {
            ps.setString(1, id.toString());
            ps.setString(2, "!!!!");
            ps.executeUpdate();
        }
        PlayerStats stats = svc.load(id, "Alpha").join();
        assertTrue(stats.isLoadFailed(), "깨진 킷 데이터는 빈 프로필로 저장되면 안 된다");
        stats.addKill();
        svc.saveAllBlocking();
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT data FROM player_custom_kits WHERE uuid = ?")) {
            ps.setString(1, id.toString());
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("!!!!", rs.getString(1));
            }
        }
        db.close();
    }

    void acceptedRulesSurviveStaleLoad() throws Exception {
        Database db = freshDb();
        RuleService rules = new RuleService(db, new RuleConfig(new YamlConfiguration()));
        UUID id = UUID.randomUUID();
        Player player = stub(Player.class, (proxy, method, args) -> switch (method.getName()) {
            case "isOnline" -> true;
            case "getUniqueId" -> id;
            case "getName" -> "Alpha";
            case "hashCode" -> id.hashCode();
            case "equals" -> proxy == args[0];
            default -> null;
        });
        try {
            rules.accept(player);
        } catch (Throwable ignored) {
            // 로비 텔레포트는 서버가 없으면 여기서 끊긴다. 동의 표시는 그 전에 올라간다.
        }
        assertTrue(rules.isAccepted(id), "accept 가 메모리에 동의를 올려야 한다");
        assertTrue(rules.loadPlayer(id).join(), "DB 반영 전의 로드가 동의를 지우면 안 된다");
        assertTrue(rules.isAccepted(id));
        db.setRulesAccepted(id, "Alpha", System.currentTimeMillis());
        try {
            rules.reset(id);
        } catch (Throwable ignored) {
        }
        assertFalse(rules.isAccepted(id));
        assertFalse(rules.loadPlayer(id).join(), "초기화 직후 로드가 동의를 되살리면 안 된다");
        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1);
        db.runAsync(() -> {
            holding.countDown();
            try {
                if (!hold.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new IllegalStateException("reset did not release the writer");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        });
        assertTrue(holding.await(5, java.util.concurrent.TimeUnit.SECONDS), "writer should block before the next accept");
        try {
            rules.accept(player);
        } catch (Throwable ignored) {
        }
        assertTrue(rules.isAccepted(id), "다시 동의하면 메모리에 올라가야 한다");
        try {
            rules.reset(id);
        } catch (Throwable ignored) {
        }
        assertFalse(rules.isAccepted(id));
        hold.countDown();
        java.util.concurrent.CountDownLatch writer = new java.util.concurrent.CountDownLatch(1);
        db.runAsync(writer::countDown);
        assertTrue(writer.await(5, java.util.concurrent.TimeUnit.SECONDS), "동의 쓰기가 끝나야 한다");
        assertFalse(db.hasAcceptedRules(id), "초기화 뒤에 끝난 동의 저장이 행을 되살리면 안 된다");

        java.util.concurrent.CountDownLatch holdQuit = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch holdingQuit = new java.util.concurrent.CountDownLatch(1);
        db.runAsync(() -> {
            holdingQuit.countDown();
            try {
                if (!holdQuit.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new IllegalStateException("quit did not release the writer");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        });
        assertTrue(holdingQuit.await(5, java.util.concurrent.TimeUnit.SECONDS), "writer should block before quit");
        try {
            rules.accept(player);
        } catch (Throwable ignored) {
        }
        rules.unloadPlayer(id);
        assertFalse(rules.isAccepted(id), "퇴장하면 메모리 동의는 비운다");
        holdQuit.countDown();
        java.util.concurrent.CountDownLatch afterQuit = new java.util.concurrent.CountDownLatch(1);
        db.runAsync(afterQuit::countDown);
        assertTrue(afterQuit.await(5, java.util.concurrent.TimeUnit.SECONDS), "퇴장 뒤 동의 저장이 끝나야 한다");
        assertTrue(db.hasAcceptedRules(id), "퇴장 전에 동의한 기록은 DB 에 남아야 한다");
        db.close();
    }

    void acceptSurvivesRejoinBeforeInsert() throws Exception {
        Database db = freshDb();
        RuleService rules = new RuleService(db, new RuleConfig(new YamlConfiguration()));
        UUID id = UUID.randomUUID();
        Player player = rulePlayer(id);
        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1);
        db.runAsync(() -> {
            holding.countDown();
            try {
                if (!hold.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new IllegalStateException("rejoin did not release the writer");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        });
        assertTrue(holding.await(5, java.util.concurrent.TimeUnit.SECONDS), "writer should block before accept");
        try {
            rules.accept(player);
        } catch (Throwable ignored) {
        }
        rules.unloadPlayer(id);
        assertFalse(rules.isAccepted(id), "퇴장하면 메모리 동의는 비운다");
        assertFalse(db.hasAcceptedRules(id), "insert 가 막혀 있는 동안에는 동의 행이 없다");
        assertTrue(rules.loadPlayer(id).join(), "DB insert 전에 다시 접속해도 동의는 유지된다");
        assertTrue(rules.isAccepted(id));
        hold.countDown();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        db.runAsync(done::countDown);
        assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS), "동의 쓰기가 끝나야 한다");
        assertTrue(db.hasAcceptedRules(id), "늦게 끝난 insert 가 동의 행을 남긴다");
        db.close();
    }

    void failedAcceptInsertStaysPending() throws Exception {
        Database db = freshDb();
        RuleService rules = new RuleService(db, new RuleConfig(new YamlConfiguration()));
        UUID id = UUID.randomUUID();
        Player player = rulePlayer(id);
        try (Statement st = db.getConnection().createStatement()) {
            st.execute("ALTER TABLE rules_accepted RENAME TO rules_accepted_hidden");
        }
        try {
            rules.accept(player);
        } catch (Throwable ignored) {
        }
        for (int i = 0; i < 8; i++) {
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            db.runAsync(done::countDown);
            assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS), "실패한 동의 쓰기가 끝나야 한다");
        }
        rules.unloadPlayer(id);
        assertTrue(rules.loadPlayer(id).join(), "실패한 insert 가 동의 예약을 지우면 안 된다");
        try (Statement st = db.getConnection().createStatement()) {
            st.execute("ALTER TABLE rules_accepted_hidden RENAME TO rules_accepted");
        }
        assertFalse(db.hasAcceptedRules(id), "실패한 insert 는 행을 만들지 않는다");
        db.close();
    }

    void acceptStaysWhenInsertCommitsBeforeApply() throws Exception {
        Database db = freshDb();
        RuleService rules = new RuleService(db, new RuleConfig(new YamlConfiguration()));
        UUID id = UUID.randomUUID();
        Player player = rulePlayer(id);
        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1);
        db.runAsync(() -> {
            holding.countDown();
            try {
                if (!hold.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new IllegalStateException("hook did not release the writer");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        });
        assertTrue(holding.await(5, java.util.concurrent.TimeUnit.SECONDS), "writer should block before accept");
        try {
            rules.accept(player);
        } catch (Throwable ignored) {
        }
        rules.unloadPlayer(id);
        RuleService.beforeRulesApply = () -> {
            hold.countDown();
            java.util.concurrent.CountDownLatch committed = new java.util.concurrent.CountDownLatch(1);
            db.runAsync(committed::countDown);
            try {
                if (!committed.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new IllegalStateException("insert did not commit before apply");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        };
        try {
            assertTrue(rules.loadPlayer(id).join(), "SELECT 이후 insert 가 커밋돼도 이번 접속은 동의 상태여야 한다");
            assertTrue(rules.isAccepted(id));
            assertTrue(db.hasAcceptedRules(id));
        } finally {
            RuleService.beforeRulesApply = null;
            hold.countDown();
            db.close();
        }
    }

    private static Player rulePlayer(UUID id) {
        return stub(Player.class, (proxy, method, args) -> switch (method.getName()) {
            case "isOnline" -> true;
            case "getUniqueId" -> id;
            case "getName" -> "Alpha";
            case "hashCode" -> id.hashCode();
            case "equals" -> proxy == args[0];
            default -> null;
        });
    }

    void quitDuringLoadKeepsDirtySnapshot() throws Exception {
        Database db = freshDb();
        Plugin plugin = fakePlugin();
        UUID id = UUID.randomUUID();
        PlayerDataService s = new PlayerDataService(db, plugin);
        try {
            PlayerStats st = s.load(id, "Quiter").join();
            st.setKills(1);
            s.saveAllBlocking();
            assertEquals(1, dbKills(db, id));
            assertFalse(st.isDirty());
            st.setKills(9);
            java.util.concurrent.atomic.AtomicBoolean once = new java.util.concurrent.atomic.AtomicBoolean();
            PlayerDataService.beforeStatsPublish = () -> {
                if (!once.compareAndSet(false, true)) return;
                s.unload(id);
            };
            PlayerStats back = s.load(id, "Quiter").join();
            assertEquals(9, back.getKills(), "DB 읽기 뒤에 퇴장해도 이번 접속은 메모리의 퇴장 스냅샷이어야 한다");
            assertSame(st, back);
            s.shutdown();
            assertEquals(9, dbKills(db, id));
        } finally {
            PlayerDataService.beforeStatsPublish = null;
            db.close();
        }
    }

    void failedQuitSaveRejoinKeepsSnapshot() throws Exception {
        Database db = freshDb();
        Plugin plugin = fakePlugin();
        UUID id = UUID.randomUUID();
        PlayerDataService s = new PlayerDataService(db, plugin);
        try {
            PlayerStats st = s.load(id, "Quiter").join();
            st.setKills(4);
            try (Statement stmt = db.getConnection().createStatement()) {
                stmt.execute("ALTER TABLE player_stats RENAME TO player_stats_hidden");
            }
            s.unload(id);
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            db.runAsync(done::countDown);
            assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS), "실패한 퇴장 저장이 끝나야 한다");
            try (Statement stmt = db.getConnection().createStatement()) {
                stmt.execute("ALTER TABLE player_stats_hidden RENAME TO player_stats");
            }
            assertEquals(-1, dbKills(db, id), "실패한 저장은 행을 만들지 않는다");
            s.discard(id); // a denied login must also preserve an already-detached failed save
            PlayerStats back = s.load(id, "Quiter").join();
            assertEquals(4, back.getKills(), "저장이 실패해도 재접속은 퇴장 스냅샷을 유지해야 한다");
            s.shutdown();
            assertEquals(4, dbKills(db, id));
        } finally {
            PlayerDataService.beforeStatsPublish = null;
            db.close();
        }
    }

    void rejectedReconnectKeepsUnsavedStats() throws Exception {
        Database db = freshDb();
        PlayerDataService service = new PlayerDataService(db, fakePlugin());
        UUID id = UUID.randomUUID();
        try {
            PlayerStats stats = service.load(id, "Reconnect").join();
            stats.setKills(17);
            // A rescued quit snapshot is now cached by pre-login, then login is denied.
            service.discard(id);
            assertNull(service.peek(id));
            assertEquals(17, service.load(id, "Reconnect").join().getKills());
            service.discard(id);
            service.shutdown();
            assertEquals(17, dbKills(db, id), "denied logins must retain dirty data for retry/shutdown");
        } finally {
            db.close();
        }
    }

    void partiallyCorruptLayoutsAreNotOverwritten() throws Exception {
        for (String damaged : List.of("SWORD:0>1;POT:not-a-slot", "SWORD:0>1;POT:9>999",
                "SWORD:0>1;POT:one>2", "SWORD:0>1;POT:,")) {
            assertCorruptLayoutPreserved(damaged);
        }
    }

    private void assertCorruptLayoutPreserved(String damaged) throws Exception {
        Database db = freshDb();
        PlayerDataService service = new PlayerDataService(db, fakePlugin());
        UUID id = UUID.randomUUID();
        try {
            try (Connection c = db.getConnection(); PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO player_stats(uuid, name, kills, kit_layouts) VALUES(?,?,?,?)")) {
                ps.setString(1, id.toString());
                ps.setString(2, "Damaged");
                ps.setInt(3, 23);
                ps.setString(4, damaged);
                ps.executeUpdate();
            }
            PlayerStats loaded = service.load(id, "Damaged").join();
            assertTrue(loaded.isLoadFailed(), "a valid first layout must not hide damage in a later layout");
            loaded.addKill();
            service.shutdown();
            try (Connection c = db.getConnection(); PreparedStatement ps = c.prepareStatement(
                    "SELECT kills,kit_layouts FROM player_stats WHERE uuid=?")) {
                ps.setString(1, id.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(23, rs.getInt(1));
                    assertEquals(damaged, rs.getString(2));
                }
            }
        } finally {
            db.close();
        }
    }

    void historyRowsAndCountShareSnapshot() throws Exception {
        Database db = freshDb();
        UUID id = UUID.randomUUID();
        UUID opponent = UUID.randomUUID();
        try {
            Runnable insert = () -> {
                try (Connection c = db.getConnection(); PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO match_history(winner_uuid,loser_uuid,kit,ts) VALUES(?,?,?,?)")) {
                    ps.setString(1, id.toString());
                    ps.setString(2, opponent.toString());
                    ps.setString(3, "SWORD");
                    ps.setLong(4, 1234L);
                    ps.executeUpdate();
                } catch (java.sql.SQLException ex) {
                    throw new IllegalStateException(ex);
                }
            };
            insert.run();
            var once = new AtomicBoolean();
            KitRegistry registry = new KitRegistry(null) {
                @Override public Kit getKit(String kitId) {
                    // Commit a match after rows were selected, before the count query.
                    if (once.compareAndSet(false, true)) insert.run();
                    return new Kit(kitId);
                }
            };
            var history = new com.meteus.data.MatchHistoryService(db, registry);
            var first = history.page(id, 10, 0).get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(once.get());
            assertEquals(1, first.records().size());
            assertEquals(1, first.total(), "a concurrently committed match belongs to the next page query");
            var next = history.page(id, 10, 0).get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(2, next.records().size());
            assertEquals(2, next.total());
        } finally {
            db.close();
        }
    }

    void structureGrowRecordsCurrentBlock() throws Exception {
        List<SetCall> calls = new ArrayList<>();
        BlockData air = stub(BlockData.class, (p, m, a) -> m.getName().equals("hashCode") ? 2 : m.getName().equals("equals") ? p == a[0] : null);
        BlockData log = stub(BlockData.class, (p, m, a) -> m.getName().equals("hashCode") ? 3 : m.getName().equals("equals") ? p == a[0] : null);
        World world = stub(World.class, (proxy, m, a) -> switch (m.getName()) {
            case "getBlockData" -> air;
            case "getEntities" -> List.of();
            case "getBlockAt" -> {
                int x = (int) a[0], y = (int) a[1], z = (int) a[2];
                yield stub(Block.class, (bp, bm, ba) -> {
                    if (bm.getName().equals("setBlockData")) calls.add(new SetCall(x, y, z, (BlockData) ba[0]));
                    return null;
                });
            }
            case "getName" -> "uhc_world";
            case "hashCode" -> 1;
            case "equals" -> proxy == a[0];
            default -> null;
        });
        UHCService uhc = new UHCService(fakePlugin(), null, null);
        Field worldField = UHCService.class.getDeclaredField("uhcWorld");
        worldField.setAccessible(true);
        worldField.set(uhc, world);
        UHCRollbackService rollback = new UHCRollbackService();
        BlockState grown = stub(BlockState.class, (p, m, a) -> switch (m.getName()) {
            case "getX" -> 3;
            case "getY" -> 64;
            case "getZ" -> 5;
            case "getBlockData" -> log;
            case "hashCode" -> 4;
            case "equals" -> p == a[0];
            default -> null;
        });
        StructureGrowEvent event = new StructureGrowEvent(new Location(world, 3, 64, 5), TreeType.TREE, true, null, List.of(grown));
        new UHCRollbackListener(uhc, rollback).onStructureGrow(event);
        assertEquals(1, rollback.size());
        rollback.rollbackAll(null, world, null);
        assertEquals(1, calls.size());
        assertSame(air, calls.get(0).data(), "원본은 월드에 있던 블록이어야 한다");
    }

    void failedCellLoadReleasesTailSlot() throws Exception {
        ArenaService arena = new ArenaService(fakePlugin(), new FFAConfig(new YamlConfiguration()), new KitRegistry(null));
        Cell cell = new Cell(0, null, 0, 0, 8, 64, -64, 80);
        List<Cell> cells = cellsOf(arena);
        cells.add(cell);
        invoke(arena, "onCellLoadFailed", new Class<?>[]{Cell.class, com.meteus.kit.Kit.class}, cell, null);
        assertTrue(cells.isEmpty(), "한 번도 지어지지 않은 꼬리 셀은 슬롯을 돌려줘야 한다");
    }

    void buildingAbortReleasesBuildSlot() throws Exception {
        ArenaService arena = new ArenaService(fakePlugin(), new FFAConfig(new YamlConfiguration()), new KitRegistry(null));
        Cell cell = new Cell(0, null, 0, 0, 8, 64, -64, 80);
        cell.setBuildState(Cell.BuildState.BUILDING);
        Field count = ArenaService.class.getDeclaredField("activeBuildCount");
        count.setAccessible(true);
        count.setInt(arena, 1);
        invoke(arena, "invalidateInFlightBuild", new Class<?>[]{Cell.class}, cell);
        assertEquals(0, count.getInt(arena), "BUILDING 을 중단하면 빌드 슬롯이 돌아와야 한다");
    }

    void streamStartFailureRunsCleanup() throws Exception {
        ArenaService arena = new ArenaService(fakePlugin(), new FFAConfig(new YamlConfiguration()), new KitRegistry(null));
        Cell cell = new Cell(0, null, 0, 0, 8, 64, -64, 80);
        AtomicBoolean cleaned = new AtomicBoolean();
        invoke(arena, "onStreamStartFailed", new Class<?>[]{Cell.class, Runnable.class}, cell, (Runnable) () -> cleaned.set(true));
        assertTrue(cleaned.get(), "스트림 시작 실패는 풀 정리 콜백을 실행해야 한다");
        assertEquals(Cell.BuildState.PENDING, cell.buildState());
    }

    void withdrawnBattlePlayerIsNotRestored() throws Exception {
        UUID left = UUID.randomUUID();
        UUID stay = UUID.randomUUID();
        BattleTeam team = new BattleTeam(0);
        team.add(left, "left");
        team.add(stay, "stay");
        Constructor<BattleSession> ctor = BattleSession.class.getDeclaredConstructor(
                BattleMode.class, com.meteus.kit.Kit.class, List.class, List.class);
        ctor.setAccessible(true);
        BattleSession session = ctor.newInstance(BattleMode.RANDOM, null, List.of(team), List.of(new int[]{0, 0}));
        session.withdraw(left);
        assertFalse(PartyBattleService.returnsToLobby(session, left));
        assertTrue(PartyBattleService.returnsToLobby(session, stay));

        AtomicBoolean leftTouched = new AtomicBoolean();
        java.util.Map<UUID, Player> online = new java.util.HashMap<>();
        online.put(left, stub(Player.class, (p, m, a) -> {
            leftTouched.set(true);
            if (m.getName().equals("hashCode")) return left.hashCode();
            if (m.getName().equals("equals")) return p == a[0];
            if (m.getName().equals("isOnline")) return true;
            return null;
        }));
        online.put(stay, stub(Player.class, (p, m, a) -> {
            if (m.getName().equals("hashCode")) return stay.hashCode();
            if (m.getName().equals("equals")) return p == a[0];
            if (m.getName().equals("isOnline")) return true;
            if (m.getName().equals("getActivePotionEffects")) return List.of();
            if (m.getName().equals("getAttribute")) return null;
            return null;
        }));
        if (Bukkit.getServer() == null) {
            Server server = stub(Server.class, (p, m, a) -> {
                if (m.getName().equals("getPlayer") && a != null && a.length == 1 && a[0] instanceof UUID id) {
                    return online.get(id);
                }
                if (m.getName().equals("getLogger")) return LOG;
                if (m.getReturnType() == String.class) return "test";
                if (m.getReturnType() == boolean.class) return false;
                if (m.getReturnType() == int.class) return 0;
                if (m.getName().equals("hashCode")) return 1;
                if (m.getName().equals("equals")) return p == a[0];
                return null;
            });
            // setServer 는 ServerBuildInfo 를 읽는다. 유닛 테스트에는 그 구현이 없다.
            Field serverField = Bukkit.class.getDeclaredField("server");
            serverField.setAccessible(true);
            serverField.set(null, server);
        }
        PartyBattleService battles = new PartyBattleService(fakePlugin(), null, null, null, null, null, null, null);
        Method send = PartyBattleService.class.getDeclaredMethod("sendEveryoneToLobby", BattleSession.class);
        send.setAccessible(true);
        try {
            send.invoke(battles, session);
        } catch (Throwable ignored) {
            // 남는 플레이어의 reset 은 스텁이 중간에서 끊긴다.
        }
        assertFalse(leftTouched.get(), "이탈한 플레이어를 다시 로비로 보내면 안 된다");
    }

    // ------------------------------------------------------------------ Database 자가복구 / 크리퍼 킷 태그

    /** data folder 가 없거나 런타임에 사라져도 폴더와 테이블을 다시 만들고 풀 타임아웃을 기다리지 않는다. */
    void databaseRecreatesMissingDataFolder() throws Exception {
        File root = Files.createTempDirectory("meteus-heal").toFile();
        File dataDir = new File(root, "plugins/meteus"); // 아직 없는 중첩 폴더
        Database db = new Database(LOG);
        db.init(new File(dataDir, "stats.db").getAbsolutePath());
        try {
            assertTrue(dataDir.isDirectory(), "init 이 데이터 폴더를 만들어야 한다");
            assertEquals(-1, dbKills(db, UUID.randomUUID()), "테이블이 있어야 쿼리가 통한다");

            // 런타임 삭제: Windows 는 열린 SQLite 파일을 지울 수 없으므로 지워질 때만 검증한다(Linux 서버 상황).
            Field dsField = Database.class.getDeclaredField("dataSource");
            dsField.setAccessible(true);
            ((com.zaxxer.hikari.HikariDataSource) dsField.get(db)).getHikariPoolMXBean().softEvictConnections();
            Thread.sleep(300);
            deleteTree(dataDir);
            if (!dataDir.exists()) {
                long start = System.currentTimeMillis();
                assertEquals(-1, dbKills(db, UUID.randomUUID()));
                assertTrue(dataDir.isDirectory(), "데이터 폴더가 다시 만들어져야 한다");
                assertTrue(System.currentTimeMillis() - start < 3_000, "복구는 풀 타임아웃을 기다리지 않아야 한다");
            }
        } finally {
            db.close();
        }
    }

    /** 저장소를 열 수 없으면 접속 경로가 풀 타임아웃(여러 번)을 기다리지 않고 바로 실패해야 한다. */
    void databaseFailsFastWhenStorageIsUnavailable() throws Exception {
        File root = Files.createTempDirectory("meteus-failfast").toFile();
        File blocker = new File(root, "blocker");
        Files.writeString(blocker.toPath(), "not a directory"); // 이 아래에는 폴더를 만들 수 없다
        Database db = new Database(LOG);
        db.init(new File(blocker, "stats.db").getAbsolutePath());
        try {
            long start = System.currentTimeMillis();
            int failures = 0;
            for (int i = 0; i < 8; i++) {
                try (Connection c = db.getConnection()) {
                    fail("열 수 없는 저장소에서 연결이 열리면 안 된다");
                } catch (java.sql.SQLException expected) {
                    failures++;
                }
            }
            assertEquals(8, failures);
            // 첫 실패(풀 타임아웃 3초) 이후 나머지는 즉시 실패한다 → 8번 합쳐도 8초 미만(예전: 80초).
            assertTrue(System.currentTimeMillis() - start < 8_000, "연속 실패가 누적 대기하면 로그인이 멈춘다");
        } finally {
            db.close();
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }

    /** 크리퍼 킷 자동 점화는 아레나에서 실제로 크리퍼 킷 전투 중일 때만 활성화된다. */
    @SuppressWarnings("unchecked")
    void creeperKitAutoIgniteAppliesOnlyToActiveCreeperKit() throws Exception {
        Kit creeper = new Kit("CREEPER");
        Kit sword = new Kit("CLASSIC");
        assertTrue(CreeperKitListener.isCreeperKit(creeper));
        assertTrue(CreeperKitListener.isCreeperKit(new Kit("creeper")));
        assertFalse(CreeperKitListener.isCreeperKit(sword));
        assertFalse(CreeperKitListener.isCreeperKit(null));
        assertEquals(24, CreeperKitListener.computeCreeperMaxFuseTicks(20, true, 4));
        assertEquals(20, CreeperKitListener.computeCreeperMaxFuseTicks(20, false, 4));
        assertEquals(0.0, CreeperKitListener.computeDrift(0, 15));
        assertEquals(0.02, CreeperKitListener.computeDrift(20, 20), 1e-9);

        World arenaWorld = stub(World.class, (p, m, a) -> switch (m.getName()) {
            case "getName" -> "meteus_ffa";
            case "hashCode" -> 101;
            case "equals" -> p == a[0];
            default -> null;
        });
        World uhcWorld = stub(World.class, (p, m, a) -> switch (m.getName()) {
            case "getName" -> "uhc_world";
            case "hashCode" -> 202;
            case "equals" -> p == a[0];
            default -> null;
        });

        Plugin plugin = fakePlugin();
        ArenaService arena = new ArenaService(plugin, new FFAConfig(new YamlConfiguration()), null);
        Field worldF = ArenaService.class.getDeclaredField("world");
        worldF.setAccessible(true);
        worldF.set(arena, arenaWorld);
        Field readyF = ArenaService.class.getDeclaredField("arenaReady");
        readyF.setAccessible(true);
        readyF.setBoolean(arena, true);

        FFAManager ffa = new FFAManager(plugin, new FFAConfig(new YamlConfiguration()), null, arena, null, null, null, null);
        PartyBattleService battle = new PartyBattleService(plugin, null, null, null, arena, ffa, null, null);
        CreeperKitListener listener = new CreeperKitListener(plugin, ffa, battle);

        UUID p1Id = UUID.randomUUID();
        UUID p2Id = UUID.randomUUID();
        AtomicBoolean p1Online = new AtomicBoolean(true);
        AtomicBoolean p1Dead = new AtomicBoolean(false);
        final org.bukkit.GameMode[] p1Mode = { org.bukkit.GameMode.SURVIVAL };
        final World[] p1World = { arenaWorld };
        Player p1 = stub(Player.class, (p, m, a) -> switch (m.getName()) {
            case "getUniqueId" -> p1Id;
            case "getName" -> "Tester1";
            case "isOnline" -> p1Online.get();
            case "isDead" -> p1Dead.get();
            case "getGameMode" -> p1Mode[0];
            case "getWorld" -> p1World[0];
            case "hashCode" -> p1Id.hashCode();
            case "equals" -> p == a[0];
            default -> null;
        });

        // 1. 허브 대기(전투 중 아님) — 크리퍼 킷을 골라두었더라도 자동 점화 비활성
        Field kitsField = FFAManager.class.getDeclaredField("kits");
        kitsField.setAccessible(true);
        ((java.util.Map<UUID, Kit>) kitsField.get(ffa)).put(p1Id, creeper);
        assertFalse(listener.isActiveCreeperKitPlayer(p1));

        // 2. 1v1 카운트다운 중 — 아직 전투 시작 전이므로 비활성
        FightSession ffaSession = new FightSession(p1Id, p2Id, creeper, null, null);
        Field fightsField = FFAManager.class.getDeclaredField("fights");
        fightsField.setAccessible(true);
        ((java.util.Map<UUID, FightSession>) fightsField.get(ffa)).put(p1Id, ffaSession);
        assertFalse(listener.isActiveCreeperKitPlayer(p1));

        // 3. 1v1 크리퍼 킷 FIGHTING 중 — 활성
        ffaSession.setState(FightSession.State.FIGHTING);
        assertTrue(listener.isActiveCreeperKitPlayer(p1));

        // 4. 아레나가 아닌 다른 월드(UHC/로비 등) — 비활성
        p1World[0] = uhcWorld;
        assertFalse(listener.isActiveCreeperKitPlayer(p1));
        p1World[0] = arenaWorld;

        // 5. 크리에이티브/관전 모드/관전자/동결 상태 — 비활성
        p1Mode[0] = org.bukkit.GameMode.CREATIVE;
        assertFalse(listener.isActiveCreeperKitPlayer(p1));
        p1Mode[0] = org.bukkit.GameMode.SPECTATOR;
        assertFalse(listener.isActiveCreeperKitPlayer(p1));
        p1Mode[0] = org.bukkit.GameMode.SURVIVAL;
        p1Dead.set(true);
        assertFalse(listener.isActiveCreeperKitPlayer(p1));
        p1Dead.set(false);
        assertTrue(listener.isActiveCreeperKitPlayer(p1));

        // 6. 다른 킷(CLASSIC) 전투 — 비활성
        ((java.util.Map<UUID, FightSession>) fightsField.get(ffa)).put(p1Id,
                new FightSession(p1Id, p2Id, sword, null, null));
        ((java.util.Map<UUID, FightSession>) fightsField.get(ffa)).get(p1Id).setState(FightSession.State.FIGHTING);
        assertFalse(listener.isActiveCreeperKitPlayer(p1));
        ((java.util.Map<UUID, FightSession>) fightsField.get(ffa)).remove(p1Id);

        // 7. 파티 배틀에서 크리퍼 킷 FIGHTING 중 — 활성 / 다른 킷 — 비활성
        BattleTeam team = new BattleTeam(0);
        team.add(p1Id, "Tester1");
        Constructor<BattleSession> ctor = BattleSession.class.getDeclaredConstructor(
                BattleMode.class, Kit.class, List.class, List.class);
        ctor.setAccessible(true);
        BattleSession battleCreeper = ctor.newInstance(BattleMode.RANDOM, creeper, List.of(team), List.of(new int[]{0, 1}));
        battleCreeper.setCurrentMatch(new int[]{0, 1});
        Field byPlayerField = PartyBattleService.class.getDeclaredField("byPlayer");
        byPlayerField.setAccessible(true);
        ((java.util.Map<UUID, BattleSession>) byPlayerField.get(battle)).put(p1Id, battleCreeper);
        assertFalse(listener.isActiveCreeperKitPlayer(p1)); // COUNTDOWN
        battleCreeper.setPhase(BattleSession.Phase.FIGHTING);
        assertTrue(listener.isActiveCreeperKitPlayer(p1));  // FIGHTING + CREEPER

        BattleSession battleSword = ctor.newInstance(BattleMode.RANDOM, sword, List.of(team), List.of(new int[]{0, 1}));
        battleSword.setCurrentMatch(new int[]{0, 1});
        battleSword.setPhase(BattleSession.Phase.FIGHTING);
        ((java.util.Map<UUID, BattleSession>) byPlayerField.get(battle)).put(p1Id, battleSword);
        assertFalse(listener.isActiveCreeperKitPlayer(p1)); // FIGHTING + CLASSIC
    }

    @SuppressWarnings("unchecked")
    private static List<Cell> cellsOf(ArenaService arena) throws Exception {
        Field field = ArenaService.class.getDeclaredField("cells");
        field.setAccessible(true);
        return (List<Cell>) field.get(arena);
    }

    private static void invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        method.invoke(target, args);
    }

    private static Player fakePlayer(UUID id, String name, List<String> log) {
        return stub(Player.class, (proxy, m, a) -> switch (m.getName()) {
            case "getUniqueId" -> id;
            case "getName" -> name;
            case "isOnline" -> true;
            case "hidePlayer" -> { log.add(name + ".hide(" + ((Player) a[1]).getName() + ")"); yield null; }
            case "showPlayer" -> { log.add(name + ".show(" + ((Player) a[1]).getName() + ")"); yield null; }
            case "hashCode" -> id.hashCode();
            case "equals" -> proxy == a[0];
            case "toString" -> name;
            default -> null;
        });
    }
}
