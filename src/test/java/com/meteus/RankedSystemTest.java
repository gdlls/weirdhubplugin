package com.meteus;

import com.meteus.config.FFAConfig;
import com.meteus.data.Database;
import com.meteus.game.DuelSettings;
import com.meteus.game.FFAManager;
import com.meteus.game.FightSession;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.ranked.Glicko2;
import com.meteus.ranked.KitRating;
import com.meteus.ranked.OverallRating;
import com.meteus.ranked.RankedConfig;
import com.meteus.ranked.RankedData;
import com.meteus.ranked.RankedRepository;
import com.meteus.ranked.RankedService;
import com.meteus.ranked.SeatTable;
import com.meteus.ranked.Tier;
import com.meteus.ranked.TierCalibrator;
import com.meteus.ranked.TierPolicy;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 랭크 레이팅 시스템 검증. Windows 유니코드 경로에서 Gradle 테스트 워커가 깨지는 문제 때문에
 * {@link CombatAndDuelTest}와 같이 main()으로 실행한다 ({@code gradlew verifyRanked}).
 */
public class RankedSystemTest {

    private static final long DAY = 86_400_000L;
    private static final RankedConfig CFG = RankedConfig.defaults();
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        RankedSystemTest t = new RankedSystemTest();
        run("glickoPaperExample", t::glickoPaperExample);
        run("glickoSymmetryAndFloor", t::glickoSymmetryAndFloor);
        run("glickoUncertainOpponentMovesVeteranLess", t::glickoUncertainOpponentMovesVeteranLess);
        run("inactivityRdGrowth", t::inactivityRdGrowth);
        run("configDefaultsAndBundledYaml", t::configDefaultsAndBundledYaml);
        run("configRejectsInvalidValues", t::configRejectsInvalidValues);
        run("hysteresisTransitions", t::hysteresisTransitions);
        run("tierViewPlacementVerifySeatRetired", t::tierViewPlacementVerifySeatRetired);
        run("calibrationHitsTargetShares", t::calibrationHitsTargetShares);
        run("calibrationDampingAndFallback", t::calibrationDampingAndFallback);
        run("seatAssignment", t::seatAssignment);
        run("overallWeightedAverage", t::overallWeightedAverage);
        run("antiAbuseMultipliers", t::antiAbuseMultipliers);
        run("dodgePruneKeepsHistoryInsideDodgeWindow", t::dodgePruneKeepsHistoryInsideDodgeWindow);
        run("kitRatingMatchProgression", t::kitRatingMatchProgression);
        run("repositoryRoundTripAndReset", t::repositoryRoundTripAndReset);
        run("aliasKitRowsCollapseToPlayedRating", t::aliasKitRowsCollapseToPlayedRating);
        run("aliasQueriesKeepPlayedRating", t::aliasQueriesKeepPlayedRating);
        run("partialThresholdsAreDiscarded", t::partialThresholdsAreDiscarded);
        run("partyBattleBlocksRankedQueue", t::partyBattleBlocksRankedQueue);
        run("switchQueueKeepsPreviousKitWhenNextIsUnknown", t::switchQueueKeepsPreviousKitWhenNextIsUnknown);
        run("activeRankedMatchBlocksRequeue", t::activeRankedMatchBlocksRequeue);
        run("lateCellRetryKeepsLiveRankedPair", t::lateCellRetryKeepsLiveRankedPair);
        run("quitDuringLoadKeepsRankedSnapshot", t::quitDuringLoadKeepsRankedSnapshot);
        run("failedQuitSaveRejoinKeepsRankedSnapshot", t::failedQuitSaveRejoinKeepsRankedSnapshot);
        run("queriesAfterShutdownFinishWithFailure", t::queriesAfterShutdownFinishWithFailure);
        run("saturatedQueriesNeverRunOnCaller", t::saturatedQueriesNeverRunOnCaller);
        run("discardedLoadCannotPublishOrRetainTracking", t::discardedLoadCannotPublishOrRetainTracking);
        run("discardedFailedReadDoesNotRetainFailure", t::discardedFailedReadDoesNotRetainFailure);
        run("npotDistinctAndAbnormalSumoExempt", t::npotDistinctAndAbnormalSumoExempt);
        run("integratedSimulationDistribution", t::integratedSimulationDistribution);
        System.out.println("RankedSystemTest: " + passed + " tests PASSED");
    }

    @FunctionalInterface
    interface Check {
        void run() throws Exception;
    }

    private static void run(String name, Check c) throws Exception {
        System.out.println("Running " + name + "...");
        c.run();
        passed++;
        System.out.println(name + " PASSED");
    }

    private static Glicko2.Params params(double minRd) {
        return new Glicko2.Params(0.5, minRd, 350, 1.0);
    }

    // ==================== Glicko-2 ====================

    void glickoPaperExample() {
        // Glickman (2013) "Example of the Glicko-2 system": 1464.06 / 151.52 / 0.05999
        Glicko2.Rating r = Glicko2.updatePeriod(new Glicko2.Rating(1500, 200, 0.06), 1.0, List.of(
                new Glicko2.Result(1400, 30, 1),
                new Glicko2.Result(1550, 100, 0),
                new Glicko2.Result(1700, 300, 0)), 1.0, params(1));
        assertEquals(1464.06, r.rating(), 0.05, "rating");
        assertEquals(151.52, r.rd(), 0.05, "rd");
        assertEquals(0.05999, r.volatility(), 0.0001, "volatility");
    }

    void glickoSymmetryAndFloor() {
        Glicko2.Params p = CFG.glicko().params();
        Glicko2.Rating a = new Glicko2.Rating(1600, 65, 0.06);
        Glicko2.Rating b = new Glicko2.Rating(1600, 65, 0.06);
        Glicko2.Rating aw = Glicko2.update(a, 0, b.rating(), b.rd(), 1, 1.0, p);
        Glicko2.Rating bl = Glicko2.update(b, 0, a.rating(), a.rd(), 0, 1.0, p);
        double gain = aw.rating() - 1600, loss = bl.rating() - 1600;
        assertTrue(gain > 9 && gain < 14, "equal veterans gain ~±11.6, got " + gain);
        assertEquals(gain, -loss, 1e-9, "equal opponents → symmetric");
        assertEquals(65, aw.rd(), 1e-9, "RD floor applied");

        // 2:0 배율이 2:1보다 크게 반영
        double g20 = Glicko2.update(a, 0, 1600, 65, 1, CFG.glicko().marginTwoZero(), p).rating() - 1600;
        double g21 = Glicko2.update(a, 0, 1600, 65, 1, CFG.glicko().marginTwoOne(), p).rating() - 1600;
        assertTrue(g20 > g21, "2:0 > 2:1");

        // 강한 상대를 이기면 더 많이, 약한 상대를 이기면 적게
        double vsStrong = Glicko2.update(a, 0, 1750, 65, 1, 1, p).rating() - 1600;
        double vsWeak = Glicko2.update(a, 0, 1450, 65, 1, 1, p).rating() - 1600;
        assertTrue(vsStrong > gain && gain > vsWeak && vsWeak > 0, "upset rewards more");

        // 배율 0이면 레이팅 불변
        assertEquals(1600, Glicko2.update(a, 0, 1600, 65, 1, 0.0, p).rating(), 1e-9);
    }

    void glickoUncertainOpponentMovesVeteranLess() {
        Glicko2.Params p = CFG.glicko().params();
        Glicko2.Rating vet = new Glicko2.Rating(1500, 65, 0.06);
        double vsVet = Glicko2.update(vet, 0, 1500, 65, 1, 1, p).rating() - 1500;
        double vsNew = Glicko2.update(vet, 0, 1500, 350, 1, 1, p).rating() - 1500;
        assertTrue(vsNew < vsVet, "beating an unknown (RD 350) is weaker evidence: " + vsNew + " < " + vsVet);
        Glicko2.Rating newbie = Glicko2.update(new Glicko2.Rating(1500, 350, 0.06), 0, 1500, 65, 1, 1, p);
        assertTrue(newbie.rating() - 1500 > 120, "new player converges fast");
        assertTrue(newbie.rd() < 260 && newbie.rd() > 230, "RD after first game ~249: " + newbie.rd());
    }

    void inactivityRdGrowth() {
        Glicko2.Params p = CFG.glicko().params();
        assertEquals(104, Glicko2.currentRd(65, 0.06, 60, p), 1.5, "60 days");
        assertEquals(65, Glicko2.currentRd(65, 0.06, 0, p), 1e-9);
        assertEquals(350, Glicko2.currentRd(65, 0.06, 100_000, p), 1e-9, "capped at max RD");
        KitRating fresh = KitRating.fresh(1500, 350, 0.06, 0);
        assertEquals(0.0, fresh.elapsedDays(10 * DAY), 1e-9, "no elapsed time before first game");
    }

    // ==================== config ====================

    void configDefaultsAndBundledYaml() throws Exception {
        assertEquals(List.of("SWORD", "AXE", "UHC", "POT"), CFG.officialKits());
        assertEquals(65, CFG.glicko().minRd());
        assertEquals(5, CFG.placement().matches());
        assertArrayEquals(new double[]{1420, 1540, 1630, 1720, 1790, 1830}, CFG.tiers().defaultThresholds());
        assertEquals(100, CFG.matchmaking().radiusFor(0));
        assertEquals(275, CFG.matchmaking().radiusFor(25));
        assertEquals(600, CFG.matchmaking().radiusFor(999));

        File yml = new File("src/main/resources/config.yml");
        YamlConfiguration y = new YamlConfiguration();
        try (InputStreamReader in = new InputStreamReader(Files.newInputStream(yml.toPath()), StandardCharsets.UTF_8)) {
            y.load(in);
        }
        RankedConfig bundled = new RankedConfig(y.getConfigurationSection("ranked"), Logger.getLogger("test"));
        assertArrayEquals(CFG.tiers().targetTopShare(), bundled.tiers().targetTopShare(), 1e-12, "bundled shares = defaults");
        assertArrayEquals(CFG.tiers().defaultThresholds(), bundled.tiers().defaultThresholds(), 1e-12);
        assertEquals(CFG.glicko().minRd(), bundled.glicko().minRd());
        assertEquals(CFG.tiers().seats().minPopulation(), bundled.tiers().seats().minPopulation());
        assertEquals(CFG.calibration().time(), bundled.calibration().time());
        assertArrayEquals(CFG.antiAbuse().pairMultipliers(), bundled.antiAbuse().pairMultipliers(), 1e-12);
        assertTrue(bundled.isOfficial("dpot"), "DPOT normalizes to POT");
    }

    void configRejectsInvalidValues() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("ranked.tiers.target-top-share", List.of(0.5, 0.6, 0.2, 0.1, 0.05, 0.01)); // 단조 아님
        y.set("ranked.tiers.default-thresholds", List.of(1500, 1400, 1600, 1700, 1800, 1900)); // 오름차순 아님
        y.set("ranked.calibration.time", "25:99");
        y.set("ranked.glicko.min-rd", -10);
        y.set("ranked.matchmaking.radius", List.of("bad"));
        RankedConfig c = new RankedConfig(y.getConfigurationSection("ranked"), null);
        assertArrayEquals(CFG.tiers().targetTopShare(), c.tiers().targetTopShare(), 1e-12);
        assertArrayEquals(CFG.tiers().defaultThresholds(), c.tiers().defaultThresholds(), 1e-12);
        assertEquals(5, c.calibration().time().getHour());
        assertEquals(30, c.glicko().minRd(), "clamped to 30");
        assertEquals(100, c.matchmaking().radiusFor(0));
    }

    // ==================== tiers ====================

    void hysteresisTransitions() {
        double[] t = CFG.tiers().defaultThresholds(); // 1420 1540 1630 1720 1790 1830
        assertEquals(0, TierPolicy.resolveState(-1, 1100, t, 30), "first placement: LT5");
        assertEquals(2, TierPolicy.resolveState(-1, 1550, t, 30), "first placement: LT4");
        assertEquals(6, TierPolicy.resolveState(-1, 2500, t, 30), "max absolute: LT2");
        assertEquals(2, TierPolicy.resolveState(2, 1520, t, 30), "inside buffer keeps LT4");
        assertEquals(1, TierPolicy.resolveState(2, 1500, t, 30), "below buffer demotes");
        assertEquals(3, TierPolicy.resolveState(2, 1630, t, 30), "promotion at threshold");
        assertEquals(5, TierPolicy.resolveState(2, 1800, t, 30), "multi-step promotion");
        assertEquals(1, TierPolicy.resolveState(4, 1500, t, 30), "multi-step demotion");
        double[] shifted = {1470, 1570, 1660, 1750, 1820, 1860};
        assertEquals(2, TierPolicy.resolveState(2, 1545, shifted, 30), "threshold move inside buffer keeps tier");
        assertEquals(1, TierPolicy.resolveState(2, 1535, shifted, 30), "threshold move beyond buffer demotes");
    }

    void tierViewPlacementVerifySeatRetired() {
        double[] t = CFG.tiers().defaultThresholds();
        long now = 1000 * DAY;
        UUID u = UUID.randomUUID();

        KitRating placing = new KitRating(1800, 150, 0.06, 2, 1, 0, 0, -1, Tier.UNRANKED, 0, now);
        TierPolicy.TierView v = TierPolicy.view(TierPolicy.kitInput(placing, CFG), t, 30, 60, null, now);
        assertEquals(Tier.UNRANKED, v.tier());
        assertEquals("§7[배치 3/5]", v.label());

        KitRating strongButNew = new KitRating(2100, 120, 0.06, 8, 2, 0, 0, 6, Tier.UNRANKED, 0, now);
        v = TierPolicy.view(TierPolicy.kitInput(strongButNew, CFG), t, 30, 60, null, now);
        assertEquals(Tier.LT3, v.tier(), "high tiers need verification");
        assertEquals(TierPolicy.Status.VERIFYING, v.status());

        KitRating verified = new KitRating(2100, 80, 0.06, 30, 5, 0, 0, 6, Tier.UNRANKED, 0, now);
        v = TierPolicy.view(TierPolicy.kitInput(verified, CFG), t, 30, 60, null, now);
        assertEquals(Tier.LT2, v.tier());
        assertTrue(Double.isNaN(v.nextThreshold()));
        assertEquals(2100 - (1830 - 30), v.marginToDemotion(), "LT2 demotes below HT3|LT2 boundary - buffer");

        SeatTable.Entry seat = new SeatTable.Entry(u, 2100, Tier.HT1, 1);
        v = TierPolicy.view(TierPolicy.kitInput(verified, CFG), t, 30, 60, seat, now);
        assertEquals(Tier.HT1, v.tier());
        assertEquals(1, v.seatRank());

        // 좌석표가 낡아도 LT2에서 떨어진 유저에게 좌석을 주지 않음
        KitRating dropped = verified.withRating(1650, 80).withState(6);
        v = TierPolicy.view(TierPolicy.kitInput(dropped, CFG), t, 30, 60, seat, now);
        assertEquals(Tier.HT4, v.tier());

        KitRating idle = new KitRating(1700, 80, 0.06, 30, 5, 0, 0, 3, Tier.UNRANKED, 0, now - 61 * DAY);
        v = TierPolicy.view(TierPolicy.kitInput(idle, CFG), t, 30, 60, seat, now);
        assertEquals(TierPolicy.Status.RETIRED, v.status());
        assertEquals("§8[RHT4]", v.label());

        KitRating mid = new KitRating(1560, 80, 0.06, 30, 5, 0, 0, 2, Tier.UNRANKED, 0, now);
        v = TierPolicy.view(TierPolicy.kitInput(mid, CFG), t, 30, 60, null, now);
        assertEquals(Tier.LT4, v.tier());
        assertEquals(70, v.pointsToNext());
        assertEquals(50, v.marginToDemotion());
        assertTrue(v.progress() > 0 && v.progress() < 1);
    }

    // ==================== calibration ====================

    void calibrationHitsTargetShares() {
        Random rnd = new Random(1);
        double[] sample = new double[4000];
        for (int i = 0; i < sample.length; i++) sample[i] = 1450 + rnd.nextGaussian() * 300;
        double[] shares = CFG.tiers().targetTopShare();
        double[] targets = TierCalibrator.targets(sample, shares);
        for (int b = 0; b < shares.length; b++) {
            int above = 0;
            for (double s : sample) if (s >= targets[b]) above++;
            assertEquals(shares[b], (double) above / sample.length, 0.01, "boundary " + b);
        }
        // 감쇠 적용해도 반복하면 목표로 수렴
        double[] cur = CFG.tiers().defaultThresholds();
        for (int day = 0; day < 200; day++) {
            cur = TierCalibrator.calibrate(cur, sample, null, CFG.calibration(), shares).thresholds();
        }
        for (int b = 0; b < shares.length; b++) assertEquals(targets[b], cur[b], 2.0, "converged boundary " + b);
        assertEquals(1000.0, TierCalibrator.quantile(new double[]{1000, 2000}, 0.0), 1e-9);
        assertEquals(1500.0, TierCalibrator.quantile(new double[]{1000, 2000}, 0.5), 1e-9);
    }

    void calibrationDampingAndFallback() {
        RankedConfig.Calibration cal = CFG.calibration();
        double[] shares = CFG.tiers().targetTopShare();
        double[] cur = CFG.tiers().defaultThresholds();
        double[] high = new double[100];
        for (int i = 0; i < high.length; i++) high[i] = 3000 + i;

        TierCalibrator.Result r = TierCalibrator.calibrate(cur, high, null, cal, shares);
        assertEquals(TierCalibrator.Source.KIT, r.source());
        for (int b = 0; b < cur.length; b++) assertEquals(cur[b] + cal.maxDailyStep(), r.thresholds()[b], 1e-9, "max step");

        double[] tiny = {1500, 1600};
        r = TierCalibrator.calibrate(cur, tiny, high, cal, shares);
        assertEquals(TierCalibrator.Source.POOLED, r.source(), "own sample too small → pooled");
        r = TierCalibrator.calibrate(cur, tiny, tiny, cal, shares);
        assertEquals(TierCalibrator.Source.KEPT, r.source());
        assertArrayEquals(cur, r.thresholds(), 1e-9);

        double[] squeezed = TierCalibrator.enforceBands(new double[]{1500, 1500, 1510, 1700, 1700, 1700}, 40);
        for (int i = 1; i < squeezed.length; i++) assertTrue(squeezed[i] - squeezed[i - 1] >= 40 - 1e-9, "min band");
    }

    // ==================== seats / overall ====================

    void seatAssignment() {
        RankedConfig.Seats seats = CFG.tiers().seats();
        List<SeatTable.Candidate> c = new ArrayList<>();
        for (int i = 0; i < 12; i++) c.add(new SeatTable.Candidate(new UUID(0, i), 2000 + i * 10));

        assertTrue(SeatTable.compute(c, 19, seats, null).ordered().isEmpty(), "population < 20 → no seats");

        SeatTable t = SeatTable.compute(c, 1000, seats, null); // LT1 0.1% = 1석, HT2 0.2% = 2석
        assertEquals(new UUID(0, 11), t.holderOf(Tier.HT1), "highest rating is HT1");
        long lt1 = t.ordered().stream().filter(e -> e.tier() == Tier.LT1).count();
        long ht2 = t.ordered().stream().filter(e -> e.tier() == Tier.HT2).count();
        long lt2 = t.ordered().stream().filter(e -> e.tier() == Tier.LT2).count();
        assertEquals(1, lt1);
        assertEquals(2, ht2);
        assertEquals(8, lt2);
        assertNull(t.seatOf(new UUID(0, 0)), "LT2 qualifier is not a seat");

        SeatTable small = SeatTable.compute(c.subList(0, 2), 40, seats, null); // 최소 1석씩
        assertEquals(Tier.HT1, small.ordered().get(0).tier());
        assertEquals(Tier.LT1, small.ordered().get(1).tier());

        // 동점이면 기존 보유자 유지
        UUID a = new UUID(1, 1), b = new UUID(1, 2);
        SeatTable prev = SeatTable.compute(List.of(new SeatTable.Candidate(b, 2100), new SeatTable.Candidate(a, 2000)), 100, seats, null);
        SeatTable tie = SeatTable.compute(List.of(new SeatTable.Candidate(a, 2100), new SeatTable.Candidate(b, 2100)), 100, seats, prev);
        assertEquals(b, tie.holderOf(Tier.HT1), "incumbent keeps HT1 on tie");
    }

    void overallWeightedAverage() {
        long now = 500 * DAY;
        Map<String, KitRating> kits = new HashMap<>();
        kits.put("SWORD", new KitRating(1900, 65, 0.06, 30, 20, 0, 0, 4, Tier.UNRANKED, 0, now));
        kits.put("AXE", new KitRating(1500, 140, 0.06, 3, 2, 0, 0, 1, Tier.UNRANKED, 0, now));
        kits.put("CRYSTAL", new KitRating(2500, 65, 0.06, 100, 0, 0, 0, 6, Tier.UNRANKED, 0, now)); // 비공식
        kits.put("UHC", new KitRating(1000, 300, 0.06, 2, 1, 0, 0, -1, Tier.UNRANKED, 0, now)); // 배치 중
        OverallRating.Result r = OverallRating.compute(kits, CFG, now);
        assertTrue(r.placed());
        assertEquals((50 * 1900 + 5 * 1500) / 55.0, r.rating(), 1e-9, "games-capped weighted mean");
        assertEquals(2, r.kitsCounted());
        assertTrue(r.verified(), "SWORD passes high-tier gate");

        kits.put("POT", new KitRating(1200, 65, 0.06, 40, 40, 0, 0, 0, Tier.UNRANKED, 0, now - 61 * DAY)); // Retired
        assertEquals((50 * 1900 + 5 * 1500) / 55.0, OverallRating.compute(kits, CFG, now).rating(), 1e-9, "retired kit excluded");

        OverallRating.Result none = OverallRating.compute(Map.of("SWORD", KitRating.fresh(1500, 350, 0.06, now)), CFG, now);
        assertFalse(none.placed());
    }

    void antiAbuseMultipliers() {
        RankedConfig.AntiAbuse aa = CFG.antiAbuse();
        assertEquals(1.0, aa.pairMultiplier(0));
        assertEquals(1.0, aa.pairMultiplier(2));
        assertEquals(0.5, aa.pairMultiplier(3));
        assertEquals(0.25, aa.pairMultiplier(4));
        assertEquals(0.0, aa.pairMultiplier(5));
        assertEquals(0.0, aa.pairMultiplier(50));
        assertArrayEquals(new int[]{60, 300, 900}, aa.dodgeLockoutSeconds());
    }

    /**
     * 회피 창이 페어 창보다 길면, 페어 창은 지났지만 회피 창 안에 있는 탈주 시각이
     * pruneAntiAbuseState 이후에도 남아 있어야 한다. 회피 창 밖 기록은 제거된다.
     */
    void dodgePruneKeepsHistoryInsideDodgeWindow() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("ranked.anti-abuse.pair-window-hours", 1);
        yaml.set("ranked.anti-abuse.dodge-window-minutes", 180);
        Logger log = Logger.getLogger("dodge-prune");
        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getLogger" -> log;
                    case "getConfig" -> yaml;
                    case "isEnabled" -> true;
                    case "getName" -> "MeteusTest";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "FakePlugin";
                    default -> null;
                });
        Database db = new Database(log);
        RankedService svc = new RankedService(plugin, db, new KitRegistry(null));
        try {
            assertEquals(1, svc.config().antiAbuse().pairWindowHours());
            assertEquals(180, svc.config().antiAbuse().dodgeWindowMinutes());

            long now = System.currentTimeMillis();
            long insideDodge = now - 90L * 60_000L;
            long outsideDodge = now - 181L * 60_000L;
            UUID keep = UUID.randomUUID();
            UUID drop = UUID.randomUUID();

            Field histField = RankedService.class.getDeclaredField("dodgeHistory");
            histField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<UUID, Deque<Long>> hist = (Map<UUID, Deque<Long>>) histField.get(svc);
            hist.put(keep, new ArrayDeque<>(List.of(insideDodge)));
            hist.put(drop, new ArrayDeque<>(List.of(outsideDodge)));

            Method prune = RankedService.class.getDeclaredMethod("pruneAntiAbuseState");
            prune.setAccessible(true);
            prune.invoke(svc);

            Deque<Long> kept = hist.get(keep);
            assertNotNull(kept);
            assertEquals(List.of(insideDodge), List.copyOf(kept));
            assertNull(hist.get(drop));

            // 퇴장해도 회피 이력이 남아야 재접속으로 누적 잠금 단계를 우회할 수 없다.
            svc.unload(keep);
            assertNotNull(hist.get(keep));
        } finally {
            svc.shutdown();
            db.close();
        }
    }

    void partyBattleBlocksRankedQueue() throws Exception {
        Plugin plugin = rankedPlugin();
        Database db = new Database(Logger.getLogger("party-queue"));
        File dir = Files.createTempDirectory("ranked-party-queue").toFile();
        db.init(new File(dir, "stats.db").getAbsolutePath());
        KitRegistry kits = new KitRegistry(null);
        Field kitMap = KitRegistry.class.getDeclaredField("kits");
        kitMap.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, Kit> registered = (Map<String, Kit>) kitMap.get(kits);
        registered.put("SWORD", new Kit("SWORD"));
        RankedService svc = new RankedService(plugin, db, kits);
        UUID id = UUID.randomUUID();
        Player player = fakePlayer(id);
        try {
            RankedService.partyBattleOverride = p -> true;
            assertFalse(svc.joinQueue(player, "SWORD"));
            Field queue = RankedService.class.getDeclaredField("queue");
            queue.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<UUID> waiting = (List<UUID>) queue.get(svc);
            assertFalse(waiting.contains(id));

            RankedService.partyBattleOverride = p -> false;
            try {
                svc.joinQueue(player, "SWORD");
            } catch (ExceptionInInitializerError | NoClassDefFoundError ignored) {
                // 등록 성공 경로는 효과음을 낸다. 이 테스트에는 서버 레지스트리가 없다.
            }
            assertTrue(waiting.contains(id), "파티 전투가 아니면 같은 킷으로 큐에 들어간다");
        } finally {
            RankedService.partyBattleOverride = null;
            svc.shutdown();
            db.close();
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    void switchQueueKeepsPreviousKitWhenNextIsUnknown() throws Exception {
        Plugin plugin = rankedPlugin();
        Database db = new Database(Logger.getLogger("switch-queue"));
        File dir = Files.createTempDirectory("ranked-switch-queue").toFile();
        db.init(new File(dir, "stats.db").getAbsolutePath());
        KitRegistry kits = new KitRegistry(null);
        Field kitMap = KitRegistry.class.getDeclaredField("kits");
        kitMap.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, Kit> registered = (Map<String, Kit>) kitMap.get(kits);
        registered.put("SWORD", new Kit("SWORD"));
        RankedService svc = new RankedService(plugin, db, kits);
        UUID id = UUID.randomUUID();
        Player player = fakePlayer(id);
        try {
            try {
                svc.joinQueue(player, "SWORD");
            } catch (ExceptionInInitializerError | NoClassDefFoundError ignored) {
                // 등록 알림의 효과음이 서버 레지스트리 없이 초기화에 실패한다. 큐 등록 자체는 그 전에 끝난다.
            }
            assertEquals("SWORD", svc.getQueuedKit(id));
            assertFalse(svc.switchQueue(player, "NO_SUCH_KIT"));
            assertEquals("SWORD", svc.getQueuedKit(id), "없는 종목으로 바꾸면 기존 대기가 지워지면 안 된다");
        } finally {
            svc.shutdown();
            db.close();
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    void activeRankedMatchBlocksRequeue() throws Exception {
        Plugin plugin = rankedPlugin();
        Database db = new Database(Logger.getLogger("requeue"));
        RankedService svc = new RankedService(plugin, db, new KitRegistry(null));
        try {
            UUID id = UUID.randomUUID();
            UUID partner = UUID.randomUUID();
            Map<UUID, UUID> matches = rankedMatches(svc);
            matches.put(id, partner);
            matches.put(partner, id);

            assertFalse(svc.joinQueue(fakePlayer(id), "SWORD"));

            Field queue = RankedService.class.getDeclaredField("queue");
            queue.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<UUID> waiting = (List<UUID>) queue.get(svc);
            assertFalse(waiting.contains(id), "셀을 기다리는 랭크 매치 중 재입장을 받으면 매핑이 갈라진다");
            assertEquals(partner, matches.get(id));
            assertEquals(id, matches.get(partner));
        } finally {
            svc.shutdown();
            db.close();
        }
    }

    void lateCellRetryKeepsLiveRankedPair() throws Exception {
        Plugin plugin = rankedPlugin();
        Database db = new Database(Logger.getLogger("cell-retry"));
        RankedService svc = new RankedService(plugin, db, new KitRegistry(null));
        try {
            UUID a = UUID.randomUUID();
            UUID b = UUID.randomUUID();
            Map<UUID, UUID> matches = rankedMatches(svc);
            matches.put(a, b);
            matches.put(b, a);

            FFAManager ffa = new FFAManager(plugin, new FFAConfig(new YamlConfiguration()), null, null, null, null, null, null);
            ffa.setRankedService(svc);
            Kit kit = new Kit("SWORD");
            FightSession session = new FightSession(a, b, kit, null);
            Field fights = FFAManager.class.getDeclaredField("fights");
            fights.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<UUID, FightSession> live = (Map<UUID, FightSession>) fights.get(ffa);
            live.put(a, session);
            live.put(b, session);

            Player p1 = fakePlayer(a);
            Player p2 = fakePlayer(b);
            ffa.startFight(p1, p2, DuelSettings.fromKit(kit, 2));
            assertEquals(b, matches.get(a), "이미 붙은 페어의 startFight 가 랭크 매핑을 지우면 결과가 저장되지 않는다");
            assertEquals(a, matches.get(b));

            Method resume = FFAManager.class.getDeclaredMethod("resumeStartFight",
                    Player.class, Player.class, DuelSettings.class, int.class, Location.class, Location.class, boolean.class);
            resume.setAccessible(true);
            Location loc = new Location(null, 0, 0, 0);
            resume.invoke(ffa, p1, p2, DuelSettings.fromKit(kit, 2), 1, loc, loc, false);
            assertEquals(b, matches.get(a), "늦은 셀 재시도가 같은 페어의 랭크 매핑을 지우면 안 된다");
            assertEquals(a, matches.get(b));

            UUID c = UUID.randomUUID();
            live.put(a, new FightSession(a, c, kit, null));
            live.remove(b);
            resume.invoke(ffa, p1, p2, DuelSettings.fromKit(kit, 2), 1, loc, loc, false);
            assertNull(matches.get(a), "다른 상대와 싸우는 중이면 시작하지 못한 랭크 매칭은 풀려야 한다");
            assertNull(matches.get(b));
        } finally {
            svc.shutdown();
            db.close();
        }
    }

    private static Map<UUID, UUID> rankedMatches(RankedService svc) throws Exception {
        Field matches = RankedService.class.getDeclaredField("activeRankedMatches");
        matches.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<UUID, UUID> map = (Map<UUID, UUID>) matches.get(svc);
        return map;
    }

    private static Plugin rankedPlugin() {
        YamlConfiguration yaml = new YamlConfiguration();
        Logger log = Logger.getLogger("ranked-plugin");
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getLogger" -> log;
                    case "getConfig" -> yaml;
                    case "isEnabled" -> true;
                    case "getName" -> "MeteusTest";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "FakePlugin";
                    default -> null;
                });
    }

    private static Player fakePlayer(UUID id) {
        Location loc = new Location(null, 0, 0, 0);
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "isOnline" -> true;
                    case "getName" -> "p";
                    case "getLocation" -> loc;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "FakePlayer";
                    default -> null;
                });
    }

    void quitDuringLoadKeepsRankedSnapshot() throws Exception {
        File dir = Files.createTempDirectory("ranked-quit-window").toFile();
        Database db = new Database(Logger.getLogger("ranked-quit-window"));
        db.init(new File(dir, "stats.db").getAbsolutePath());
        new RankedRepository(db, Logger.getLogger("ranked-quit-window")).createSchema();
        RankedService svc = new RankedService(rankedPlugin(), db, new KitRegistry(null));
        UUID id = UUID.randomUUID();
        try {
            RankedData first = svc.load(id).join();
            long now = System.currentTimeMillis();
            first.putKit("SWORD", new KitRating(1800, 80, 0.06, 7, 1, 1, 1, 1, Tier.HT4, 1800, now));
            boolean[] once = {false};
            RankedService.beforeRankedPublish = () -> {
                if (once[0]) return;
                once[0] = true;
                svc.unload(id);
            };
            RankedData again = svc.load(id).join();
            assertEquals(7, again.wins("SWORD"), "DB 읽기 뒤에 퇴장해도 이번 로드는 메모리의 승수를 유지해야 한다");
            assertSame(first, again);
        } finally {
            RankedService.beforeRankedPublish = null;
            svc.shutdown();
            db.close();
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    void failedQuitSaveRejoinKeepsRankedSnapshot() throws Exception {
        File dir = Files.createTempDirectory("ranked-quit-fail").toFile();
        Logger log = Logger.getLogger("ranked-quit-fail");
        Database db = new Database(log);
        db.init(new File(dir, "stats.db").getAbsolutePath());
        new RankedRepository(db, log).createSchema();
        RankedService svc = new RankedService(rankedPlugin(), db, new KitRegistry(null));
        UUID id = UUID.randomUUID();
        try {
            RankedData first = svc.load(id).join();
            long now = System.currentTimeMillis();
            first.putKit("SWORD", new KitRating(1600, 90, 0.06, 4, 0, 1, 1, 1, Tier.LT5, 1600, now));
            try (Statement st = db.getConnection().createStatement()) {
                st.execute("ALTER TABLE ranked_kit_rating RENAME TO ranked_kit_rating_hidden");
            }
            svc.unload(id);
            Field ioField = RankedService.class.getDeclaredField("io");
            ioField.setAccessible(true);
            java.util.concurrent.ExecutorService rankedIo =
                    (java.util.concurrent.ExecutorService) ioField.get(svc);
            rankedIo.submit(() -> { }).get(5, java.util.concurrent.TimeUnit.SECONDS);
            try (Statement st = db.getConnection().createStatement()) {
                st.execute("ALTER TABLE ranked_kit_rating_hidden RENAME TO ranked_kit_rating");
            }
            assertEquals(0, new RankedRepository(db, log).load(id).wins("SWORD"), "실패한 저장은 승수를 쓰지 않는다");
            RankedData again = svc.load(id).join();
            assertEquals(4, again.wins("SWORD"), "저장이 실패해도 재접속은 퇴장 스냅샷의 승수를 유지해야 한다");
        } finally {
            RankedService.beforeRankedPublish = null;
            svc.shutdown();
            db.close();
            File[] files = dir.listFiles();
            if (files != null) for (File f : files) f.delete();
            dir.delete();
        }
    }

    private static java.util.concurrent.ThreadPoolExecutor rankedIo(RankedService service) throws Exception {
        Field field = RankedService.class.getDeclaredField("io");
        field.setAccessible(true);
        return (java.util.concurrent.ThreadPoolExecutor) field.get(service);
    }

    private static void assertRejected(java.util.concurrent.CompletableFuture<?> future) {
        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> future.get(2, java.util.concurrent.TimeUnit.SECONDS));
        assertInstanceOf(java.util.concurrent.RejectedExecutionException.class, failure.getCause());
    }

    void queriesAfterShutdownFinishWithFailure() throws Exception {
        Database db = new Database(Logger.getLogger("ranked-closed"));
        RankedService svc = new RankedService(rankedPlugin(), db, new KitRegistry(null));
        try {
            svc.shutdown();
            assertRejected(svc.loadOffline(UUID.randomUUID()));
            assertRejected(svc.topKitAsync("SWORD", 10));
            assertRejected(svc.topOverallAsync(10));
            assertRejected(svc.distributionAsync("SWORD"));
            assertRejected(svc.calibrateNowAsync());
            assertRejected(svc.calibrateNowAsync()); // rejection must release the calibration guard
        } finally {
            db.close();
        }
    }

    void saturatedQueriesNeverRunOnCaller() throws Exception {
        Database db = new Database(Logger.getLogger("ranked-saturated"));
        RankedService svc = new RankedService(rankedPlugin(), db, new KitRegistry(null));
        var started = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var io = rankedIo(svc);
        try {
            io.execute(() -> {
                started.countDown();
                try { release.await(); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            assertTrue(started.await(2, java.util.concurrent.TimeUnit.SECONDS));
            while (io.getQueue().offer(() -> {})) { }
            // No DB was initialized: reaching a query on the calling thread would
            // fail with a different cause (or return a misleading empty result).
            assertRejected(svc.loadOffline(UUID.randomUUID()));
            assertRejected(svc.topKitAsync("SWORD", 10));
            assertRejected(svc.topOverallAsync(10));
            assertRejected(svc.distributionAsync("SWORD"));
            assertRejected(svc.load(UUID.randomUUID()));
            assertRejected(svc.calibrateNowAsync());
            assertRejected(svc.calibrateNowAsync());
        } finally {
            release.countDown();
            svc.shutdown();
            db.close();
        }
    }

    void discardedLoadCannotPublishOrRetainTracking() throws Exception {
        File dir = Files.createTempDirectory("ranked-discard").toFile();
        Database db = new Database(Logger.getLogger("ranked-discard"));
        db.init(new File(dir, "stats.db").getAbsolutePath());
        new RankedRepository(db, Logger.getLogger("ranked-discard")).createSchema();
        RankedService svc = new RankedService(rankedPlugin(), db, new KitRegistry(null));
        UUID id = UUID.randomUUID();
        var read = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        try {
            RankedService.beforeRankedPublish = () -> {
                read.countDown();
                try { release.await(); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            };
            var stale = svc.load(id);
            assertTrue(read.await(2, java.util.concurrent.TimeUnit.SECONDS));
            rejectLogin(svc, db, id);
            release.countDown();
            assertNull(stale.get(2, java.util.concurrent.TimeUnit.SECONDS));
            assertNull(svc.get(id));
            for (int i = 0; i < 128; i++) svc.discard(UUID.randomUUID());
            for (Field field : RankedService.class.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                Object value = field.get(svc);
                if (value instanceof Map<?, ?> map) assertTrue(map.isEmpty(), field.getName());
                if (value instanceof java.util.Set<?> set) assertTrue(set.isEmpty(), field.getName());
            }
            RankedService.beforeRankedPublish = null;
            assertNotNull(svc.load(id).get(2, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            release.countDown();
            RankedService.beforeRankedPublish = null;
            svc.shutdown();
            db.close();
            for (File file : dir.listFiles()) file.delete();
            dir.delete();
        }
    }

    void discardedFailedReadDoesNotRetainFailure() throws Exception {
        Database db = new Database(Logger.getLogger("ranked-discard-failed"));
        RankedService svc = new RankedService(rankedPlugin(), db, new KitRegistry(null));
        UUID id = UUID.randomUUID();
        try {
            // The uninitialized DB makes the read fail before the publication hook.
            RankedService.beforeRankedPublish = () -> svc.discard(id);
            assertNull(svc.load(id).get(2, java.util.concurrent.TimeUnit.SECONDS));
            Field failures = RankedService.class.getDeclaredField("loadFailures");
            failures.setAccessible(true);
            assertTrue(((java.util.Set<?>) failures.get(svc)).isEmpty(),
                    "a cancelled read must not restore a login failure marker after discard");
        } finally {
            RankedService.beforeRankedPublish = null;
            svc.shutdown();
            db.close();
        }
    }

    private static void rejectLogin(RankedService svc, Database db, UUID id) throws Exception {
        Field serverField = org.bukkit.Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        Object original = serverField.get(null);
        var server = Proxy.newProxyInstance(org.bukkit.Server.class.getClassLoader(),
                new Class<?>[]{org.bukkit.Server.class}, (proxy, method, args) ->
                        method.getName().equals("getOnlinePlayers") ? List.of() : null);
        com.meteus.listener.ConnectionListener listener;
        try {
            serverField.set(null, server);
            Plugin plugin = rankedPlugin();
            listener = new com.meteus.listener.ConnectionListener(plugin, null,
                    new com.meteus.data.PlayerDataService(db, plugin), null, svc, null, null, null, null);
        } finally {
            serverField.set(null, original);
        }
        var profile = Proxy.newProxyInstance(com.destroystokyo.paper.profile.PlayerProfile.class.getClassLoader(),
                new Class<?>[]{com.destroystokyo.paper.profile.PlayerProfile.class}, (proxy, method, args) ->
                        method.getName().equals("getId") ? id : null);
        var connection = (io.papermc.paper.connection.PlayerConfigurationConnection) Proxy.newProxyInstance(
                io.papermc.paper.connection.PlayerConfigurationConnection.class.getClassLoader(),
                new Class<?>[]{io.papermc.paper.connection.PlayerConfigurationConnection.class},
                (proxy, method, args) -> method.getName().equals("getProfile") ? profile : null);
        listener.onValidateLogin(new io.papermc.paper.event.connection.PlayerConnectionValidateLoginEvent(
                connection, net.kyori.adventure.text.Component.text("rejected")));
    }

    void kitRatingMatchProgression() {
        KitRating k = KitRating.fresh(1500, 350, 0.06, 0);
        k = k.afterMatch(new Glicko2.Rating(1600, 250, 0.06), true, DAY);
        k = k.afterMatch(new Glicko2.Rating(1650, 200, 0.06), true, 2 * DAY);
        assertEquals(2, k.streak());
        k = k.afterMatch(new Glicko2.Rating(1600, 180, 0.06), false, 3 * DAY);
        assertEquals(-1, k.streak());
        assertEquals(2, k.bestStreak());
        assertEquals(3, k.games());
        assertEquals(3 * DAY, k.lastPlayed());
        k = k.withPeak(Tier.HT4, 1650).withPeak(Tier.LT4, 1700);
        assertEquals(Tier.HT4, k.peakTier(), "peak tier never decreases");
        assertEquals(1700, k.peakRating(), 1e-9);
        assertEquals("POT", RankedData.normalizeKit("dpot"));
        assertEquals("SWORD", RankedData.normalizeKit(" "));
    }

    // ==================== repository (SQLite) ====================

    void repositoryRoundTripAndReset() throws Exception {
        File dir = Files.createTempDirectory("ranked-test").toFile();
        File dbFile = new File(dir, "stats.db");
        Database db = new Database(Logger.getLogger("test"));
        db.init(dbFile.getAbsolutePath());
        try {
            try (Connection c = db.getConnection(); Statement st = c.createStatement()) {
                st.executeUpdate("CREATE TABLE player_ranked (uuid VARCHAR(36) PRIMARY KEY, tier VARCHAR(16), elo INT, kit_stats TEXT)");
                st.executeUpdate("INSERT INTO player_ranked VALUES ('00000000-0000-0000-0000-000000000001', 'HT3', 1500, 'SWORD:1500:10:2')");
            }
            RankedRepository repo = new RankedRepository(db, Logger.getLogger("test"));
            assertTrue(repo.createSchema(), "first boot initializes v2");
            assertFalse(repo.createSchema(), "second boot does not reset again");
            assertEquals(1, repo.legacyRowCount(), "legacy table preserved untouched");
            assertNotNull(repo.meta("reset_at"));

            UUID u = UUID.randomUUID();
            assertTrue(repo.load(u).kits().isEmpty(), "everyone starts fresh");

            RankedData d = new RankedData(u);
            long now = System.currentTimeMillis();
            d.putKit("SWORD", new KitRating(1777.5, 88.2, 0.061, 12, 8, 3, 5, 3, Tier.HT4, 1790, now));
            d.putKit("dpot", new KitRating(1400, 140, 0.06, 4, 3, -1, 2, 1, Tier.HT5, 1450, now));
            d.setOverallState(2);
            d.updateOverallPeak(Tier.LT4, 1650);
            repo.save(d);

            RankedData back = repo.load(u);
            assertEquals(d.kit("SWORD"), back.kit("SWORD"), "kit round-trip");
            assertEquals(d.kit("POT"), back.kit("POT"), "DPOT stored as POT");
            assertEquals(2, back.overallState());
            assertEquals(Tier.LT4, back.peakOverallTier());

            assertEquals(1, repo.activePopulation("SWORD", 5, now - DAY));
            assertEquals(1, repo.kitRows("SWORD", 5, 0, 10).size());
            assertEquals(1, repo.kitRows("POT", 5, 0, 10).size(), "POT has 7 games → placed");
            assertEquals(0, repo.kitRows("POT", 8, 0, 10).size(), "min games filter");
            assertEquals(1, repo.sample(List.of("SWORD", "POT"), 5, 110, now - DAY).length, "POT RD 140 excluded from sample");
            assertEquals(2, repo.groupedRows(CFG.officialKits(), 5, 0).get(u).size());

            Map<String, double[]> th = new HashMap<>();
            th.put("SWORD", new double[]{1100, 1400, 1550, 1700, 1850, 2000});
            repo.saveThresholds(th, now);
            assertArrayEquals(th.get("SWORD"), repo.loadThresholds().get("SWORD"), 1e-9);

            repo.logMatch(new RankedRepository.MatchLog(now, "SWORD", u, UUID.randomUUID(), 2, 1, 40_000,
                    1700, 80, 1710, 1690, 80, 1680, 0.51, 0.9, ""));
            assertEquals(1, repo.recentMatches(now - 1000).size());

            repo.delete(u, "POT");
            assertNull(repo.load(u).kit("POT"));
            repo.delete(u, null);
            assertTrue(repo.load(u).kits().isEmpty());
            try (Connection c = db.getConnection(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM ranked_profile")) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }
        } finally {
            db.close();
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    void aliasKitRowsCollapseToPlayedRating() throws Exception {
        File dir = Files.createTempDirectory("ranked-alias").toFile();
        Database db = new Database(Logger.getLogger("alias"));
        db.init(new File(dir, "stats.db").getAbsolutePath());
        try {
            RankedRepository repo = new RankedRepository(db, Logger.getLogger("alias"));
            repo.createSchema();
            UUID id = UUID.randomUUID();
            long now = System.currentTimeMillis();
            insertKitRow(db, id, "CRYSTAL", 1200, 10, 0, now - 5_000);
            insertKitRow(db, id, "VANILLA", 1800, 1, 0, now);
            RankedData loaded = repo.load(id);
            assertNotNull(loaded.kit("VANILLA"));
            assertEquals(1200, loaded.kit("VANILLA").rating(), 1e-6, "경기 수가 많은 옛 행이 남는다");
            assertEquals(10, loaded.kit("VANILLA").wins());
            try (Connection c = db.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT kit, rating FROM ranked_kit_rating WHERE uuid = ?")) {
                ps.setString(1, id.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals("VANILLA", rs.getString(1));
                    assertEquals(1200, rs.getDouble(2), 1e-6);
                    assertFalse(rs.next(), "CRYSTAL 별칭 행은 로드 때 지워진다");
                }
            }
            insertKitRow(db, id, "CRYSTAL", 900, 0, 0, now);
            repo.delete(id, "VANILLA");
            assertNull(repo.load(id).kit("VANILLA"), "VANILLA 초기화는 CRYSTAL 별칭도 지운다");
        } finally {
            db.close();
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    /** 로드로 합치기 전에도 리더보드/표본/인원/종합 조회는 별칭 행을 정규 종목으로 센다. */
    void aliasQueriesKeepPlayedRating() throws Exception {
        File dir = Files.createTempDirectory("ranked-alias-query").toFile();
        Database db = new Database(Logger.getLogger("alias-query"));
        db.init(new File(dir, "stats.db").getAbsolutePath());
        try {
            RankedRepository repo = new RankedRepository(db, Logger.getLogger("alias-query"));
            repo.createSchema();
            UUID id = UUID.randomUUID();
            long now = System.currentTimeMillis();
            insertKitRow(db, id, "CRYSTAL", 1200, 10, 0, now - 5_000);
            insertKitRow(db, id, "VANILLA", 1800, 1, 0, now);
            insertKitRow(db, id, "DPOT", 1600, 8, 1, now);

            assertEquals(1, repo.activePopulation("VANILLA", 1, 0));
            assertEquals(1, repo.activePopulation("CRYSTAL", 1, 0));
            assertEquals(1, repo.activePopulation("POT", 1, 0));
            List<String> kits = repo.distinctKits();
            assertTrue(kits.contains("VANILLA"));
            assertTrue(kits.contains("POT"));
            assertFalse(kits.contains("CRYSTAL"));
            assertFalse(kits.contains("DPOT"));

            List<RankedRepository.KitRow> vanilla = repo.kitRows("VANILLA", 1, 0, 10);
            assertEquals(1, vanilla.size());
            assertEquals("VANILLA", vanilla.get(0).kit());
            assertEquals(1200, vanilla.get(0).rating().rating(), 1e-6);
            assertEquals(10, vanilla.get(0).rating().wins());

            double[] vanillaSample = repo.sample(List.of("VANILLA"), 1, 500, 0);
            assertEquals(1, vanillaSample.length);
            assertEquals(1200, vanillaSample[0], 1e-6);
            Map<UUID, Map<String, KitRating>> grouped = repo.groupedRows(List.of("VANILLA", "POT"), 1, 0);
            assertEquals(1200, grouped.get(id).get("VANILLA").rating(), 1e-6);
            assertEquals(1600, grouped.get(id).get("POT").rating(), 1e-6);
            assertEquals(2, grouped.get(id).size());

            repo.updateKitStates(List.of(new RankedRepository.KitRow(id, "VANILLA", vanilla.get(0).rating().withState(4))));
            try (Connection c = db.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT kit, tier_state FROM ranked_kit_rating WHERE uuid = ? AND kit IN ('CRYSTAL', 'VANILLA') ORDER BY kit")) {
                ps.setString(1, id.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals("CRYSTAL", rs.getString(1));
                    assertEquals(4, rs.getInt(2));
                    assertTrue(rs.next());
                    assertEquals("VANILLA", rs.getString(1));
                    assertEquals(4, rs.getInt(2));
                }
            }
        } finally {
            db.close();
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    /** 맨 앞 경계만 빠진 배열은 0으로 채워져 단조 증가처럼 보이므로 버린다. */
    void partialThresholdsAreDiscarded() throws Exception {
        File dir = Files.createTempDirectory("ranked-thresholds").toFile();
        Database db = new Database(Logger.getLogger("thresholds"));
        db.init(new File(dir, "stats.db").getAbsolutePath());
        try {
            RankedRepository repo = new RankedRepository(db, Logger.getLogger("thresholds"));
            repo.createSchema();
            long now = System.currentTimeMillis();
            try (Connection c = db.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "INSERT INTO ranked_thresholds(scope, boundary, value, updated_at) VALUES (?, ?, ?, ?)")) {
                for (int b = 1; b < RankedConfig.BOUNDARIES; b++) {
                    ps.setString(1, "SWORD");
                    ps.setInt(2, b);
                    ps.setDouble(3, 1400 + b * 50.0);
                    ps.setLong(4, now);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            assertNull(repo.loadThresholds().get("SWORD"));

            double[] full = {1100, 1400, 1550, 1700, 1850, 2000};
            repo.saveThresholds(Map.of("SWORD", full), now);
            assertArrayEquals(full, repo.loadThresholds().get("SWORD"), 1e-9);
        } finally {
            db.close();
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    private static void insertKitRow(Database db, UUID id, String kit, double rating, int wins, int losses, long played)
            throws Exception {
        try (Connection c = db.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO ranked_kit_rating(uuid, kit, rating, rd, volatility, wins, losses, streak, best_streak, tier_state, peak_tier, peak_rating, last_played) "
                             + "VALUES (?, ?, ?, 200, 0.06, ?, ?, 0, 0, -1, 'UNRANKED', ?, ?)")) {
            ps.setString(1, id.toString());
            ps.setString(2, kit);
            ps.setDouble(3, rating);
            ps.setInt(4, wins);
            ps.setInt(5, losses);
            ps.setDouble(6, rating);
            ps.setLong(7, played);
            ps.executeUpdate();
        }
    }

    void npotDistinctAndAbnormalSumoExempt() throws Exception {
        assertEquals("NPOT", RankedData.normalizeKit("NPOT"), "NPOT must remain distinct from POT");
        assertEquals("POT", RankedData.normalizeKit("DPOT"), "DPOT maps to canonical POT ranked ladder");
        assertEquals("NPOT", KitRegistry.canonicalKitId("NPOT"));
        assertTrue(KitRegistry.DISPLAY_ORDER.contains("NPOT"));

        Plugin plugin = rankedPlugin();
        Database db = new Database(Logger.getLogger("sumo-abnormal"));
        File dir = Files.createTempDirectory("ranked-sumo-abnormal").toFile();
        db.init(new File(dir, "stats.db").getAbsolutePath());
        KitRegistry kits = new KitRegistry(null);
        Kit sumo = new Kit("SUMO");
        sumo.setVoidEliminationEnabled(true);
        Method putKit = KitRegistry.class.getDeclaredMethod("putKit", Kit.class);
        putKit.setAccessible(true);
        putKit.invoke(kits, sumo);

        RankedService svc = new RankedService(plugin, db, kits);
        try {
            Field matchesF = RankedService.class.getDeclaredField("activeRankedMatches");
            matchesF.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<UUID, UUID> matches = (Map<UUID, UUID>) matchesF.get(svc);

            Field kitsF = RankedService.class.getDeclaredField("activeRankedKits");
            kitsF.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<UUID, String> matchKits = (Map<UUID, String>) kitsF.get(svc);

            Field startsF = RankedService.class.getDeclaredField("matchStartTimes");
            startsF.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<UUID, Long> starts = (Map<UUID, Long>) startsF.get(svc);

            UUID a = UUID.randomUUID();
            UUID b = UUID.randomUUID();
            Player p1 = fakePlayer(a);
            Player p2 = fakePlayer(b);

            // Fast SUMO match WITH combat hits (>= 1): must NOT be frozen as abnormal
            matches.put(a, b);
            matches.put(b, a);
            matchKits.put(a, "SUMO");
            matchKits.put(b, "SUMO");
            starts.put(a, System.currentTimeMillis() - 500L);
            starts.put(b, System.currentTimeMillis() - 500L);
            FightSession validSumo = new FightSession(a, b, sumo, null);
            validSumo.addHit(a);
            try {
                svc.handleMatchEnd(p1, p2, 1, 0, validSumo);
            } catch (ExceptionInInitializerError | NoClassDefFoundError ignored) {
                // Rating is recorded before RankedNotifier touches org.bukkit.Sound.
            }
            assertEquals(1, svc.getOrCreate(p1).kit("SUMO").wins(), "Real SUMO knock-off with hits must count");
            assertEquals(1, svc.getOrCreate(p2).kit("SUMO").losses());

            // Fast SUMO match with ZERO hits: abuse check freezes both
            UUID c = UUID.randomUUID();
            UUID d = UUID.randomUUID();
            Player p3 = fakePlayer(c);
            Player p4 = fakePlayer(d);
            matches.put(c, d);
            matches.put(d, c);
            matchKits.put(c, "SUMO");
            matchKits.put(d, "SUMO");
            starts.put(c, System.currentTimeMillis() - 500L);
            starts.put(d, System.currentTimeMillis() - 500L);
            FightSession zeroHitSumo = new FightSession(c, d, sumo, null);
            try {
                svc.handleMatchEnd(p3, p4, 1, 0, zeroHitSumo);
            } catch (ExceptionInInitializerError | NoClassDefFoundError ignored) {
                // Rating is recorded before RankedNotifier touches org.bukkit.Sound.
            }
            assertEquals(0, svc.getOrCreate(p3).kit("SUMO").wins(), "Zero-hit instant end must freeze rating");
            assertEquals(0, svc.getOrCreate(p4).kit("SUMO").losses());
        } finally {
            svc.shutdown();
            db.close();
            File[] files = dir.listFiles();
            if (files != null) for (File f : files) f.delete();
            dir.delete();
        }
    }

    // ==================== integrated simulation ====================

    void integratedSimulationDistribution() {
        RankedSimulation.Metrics m = RankedSimulation.run(CFG, 7, 350, 150, 150, 3.0);
        System.out.println("  " + m);
        assertTrue(m.activePlayers() > 200);
        assertEquals(26, m.share(Tier.LT5), 5, "LT5 ≈ 26%");
        assertEquals(39, m.share(Tier.HT5), 6, "HT5 ≈ 39%");
        assertEquals(21, m.share(Tier.LT4), 5, "LT4 ≈ 21%");
        assertEquals(9.6, m.share(Tier.HT4), 4, "HT4 ≈ 9.6%");
        assertEquals(2.3, m.share(Tier.LT3), 2.5, "LT3 ≈ 2.3%");
        assertEquals(1.0, m.share(Tier.HT3), 1.5, "HT3 ≈ 1%");
        double top = m.share(Tier.LT2) + m.share(Tier.HT2) + m.share(Tier.LT1) + m.share(Tier.HT1);
        assertTrue(top > 0.3 && top < 2.5, "LT2+ ≈ 1%, got " + top);
        assertTrue(m.share(Tier.HT1) > 0 && m.share(Tier.HT1) < 0.6, "exactly one HT1 seat");
        assertTrue(m.accuracyWithin1() > 97, "tier within one of true skill");
        assertTrue(m.accuracyExact() > 70, "exact tier accuracy");
        assertTrue(m.yoyoPer100() < 1.0, "hysteresis keeps yo-yo rare");
        assertTrue(m.meanDailyThresholdMove() < 6, "thresholds move slowly");
        assertTrue(m.veteranAbsDelta() > 7 && m.veteranAbsDelta() < 16, "veteran per-game change");
    }
}
