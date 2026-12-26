package com.meteus;

import com.meteus.ranked.Glicko2;
import com.meteus.ranked.KitRating;
import com.meteus.ranked.RankedConfig;
import com.meteus.ranked.SeatTable;
import com.meteus.ranked.Tier;
import com.meteus.ranked.TierCalibrator;
import com.meteus.ranked.TierPolicy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * 랭크 시스템 통합 시뮬레이션 (실제 Glicko2 / TierPolicy / TierCalibrator / SeatTable 사용).
 *
 * <p>가상 모집단: 실력 ~ N(0, skillSd), 개인별 실력 성장, 활동량 차이, 신규 유입(평균보다 약간 약함)/이탈.
 * 매일 48회 큐 타이밍마다 대기 인원을 레이팅순으로 짝지어 Bo3 경기를 치르고, 하루 1회 기준선을 보정한다.
 * 마지막 30일 동안 표시 티어 분포, 실제 실력 대비 정확도, 티어 변동/요요 빈도를 측정한다.
 *
 * <p>실행: {@code gradlew rankedSimulation}
 */
public final class RankedSimulation {

    private static final long DAY_MS = 86_400_000L;
    private static final long EPOCH = 1_700_000_000_000L;
    private static final int ROUNDS_PER_DAY = 48;

    public record Metrics(Map<Tier, Double> distributionPct, double accuracyExact, double accuracyWithin1,
                          double changesPer100, double yoyoPer100, double meanDailyThresholdMove,
                          double veteranAbsDelta, int activePlayers, double[] thresholds) {

        public double share(Tier t) { return distributionPct.getOrDefault(t, 0.0); }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            for (int i = Tier.LT5.index(); i <= Tier.HT1.index(); i++) {
                Tier t = Tier.fromIndex(i);
                sb.append(String.format(Locale.ROOT, "%s %.2f%%  ", t.name(), share(t)));
            }
            return String.format(Locale.ROOT,
                    "active=%d%n  dist: %s%n  accuracy exact=%.1f%% within1=%.1f%% | tierChanges/100=%.2f yoyo/100=%.3f"
                            + " | thresholdMove/day=%.2f | veteran |delta|=%.1f%n  thresholds=%s",
                    activePlayers, sb, accuracyExact, accuracyWithin1, changesPer100, yoyoPer100,
                    meanDailyThresholdMove, veteranAbsDelta,
                    Arrays.toString(Arrays.stream(thresholds).mapToLong(Math::round).toArray()));
        }
    }

    private static final class Sim {
        final UUID id = UUID.randomUUID();
        double theta0, improve, lambda, endDay;
        KitRating kr;
        int changes, yoyo, lastChangeGames = -99, lastChangeDir;

        double theta() {
            return theta0 + improve * (1 - Math.exp(-kr.games() / 80.0));
        }
    }

    private RankedSimulation() {}

    public static Metrics run(RankedConfig cfg, long seed, double skillSd, int days, int initialPlayers, double arrivalsPerDay) {
        Random rnd = new Random(seed);
        List<Sim> players = new ArrayList<>();
        Glicko2.Params params = cfg.glicko().params();
        double[] shares = cfg.tiers().targetTopShare();
        double buffer = cfg.tiers().demotionBuffer();
        int placement = cfg.placement().matches();
        double[] thresholds = cfg.tiers().defaultThresholds().clone();

        for (int i = 0; i < initialPlayers; i++) players.add(newPlayer(rnd, skillSd, 0.0, 0.0, cfg));

        Map<Tier, Integer> dist = new EnumMap<>(Tier.class);
        int distSamples = 0, accN = 0, accExact = 0, accWithin = 0;
        double thresholdMove = 0;
        int thresholdMoveDays = 0;
        double vetDelta = 0;
        int vetN = 0;
        SeatTable seats = SeatTable.EMPTY;

        for (int day = 0; day < days; day++) {
            int arrivals = (int) arrivalsPerDay + (rnd.nextDouble() < arrivalsPerDay - (int) arrivalsPerDay ? 1 : 0);
            for (int i = 0; i < arrivals; i++) players.add(newPlayer(rnd, skillSd, -50.0, day, cfg));

            for (int r = 0; r < ROUNDS_PER_DAY; r++) {
                double t = day + (double) r / ROUNDS_PER_DAY;
                long now = EPOCH + (long) (t * DAY_MS);
                List<Sim> queue = new ArrayList<>();
                for (Sim p : players) {
                    if (p.endDay > t && rnd.nextDouble() < p.lambda / ROUNDS_PER_DAY) queue.add(p);
                }
                queue.sort((a, b) -> Double.compare(a.kr.rating(), b.kr.rating()));
                for (int i = 0; i + 1 < queue.size(); i += 2) {
                    double d = play(queue.get(i), queue.get(i + 1), now, rnd, cfg, params, thresholds, buffer, placement);
                    if (d >= 0) {
                        vetDelta += d;
                        vetN++;
                    }
                }
            }

            long now = EPOCH + (long) ((day + 1) * DAY_MS);
            long sampleSince = now - cfg.calibration().sampleActiveDays() * DAY_MS;
            List<Double> sample = new ArrayList<>();
            for (Sim p : players) {
                if (p.kr.games() >= placement && p.kr.rd() <= cfg.calibration().sampleMaxRd() && p.kr.lastPlayed() >= sampleSince) {
                    sample.add(p.kr.rating());
                }
            }
            if (cfg.calibration().enabled()) {
                double[] before = thresholds;
                thresholds = TierCalibrator.calibrate(thresholds, sample.stream().mapToDouble(Double::doubleValue).toArray(),
                        null, cfg.calibration(), shares).thresholds();
                if (day >= days / 2) {
                    double m = 0;
                    for (int i = 0; i < before.length; i++) m += Math.abs(thresholds[i] - before[i]);
                    thresholdMove += m / before.length;
                    thresholdMoveDays++;
                }
                for (Sim p : players) {
                    if (p.kr.games() >= placement) setState(p, TierPolicy.resolveState(p.kr.tierState(), p.kr.rating(), thresholds, buffer));
                }
            }

            if (day >= days - 30) {
                long activeSince = now - cfg.tiers().activeDays() * DAY_MS;
                long seatSince = now - cfg.tiers().seats().activeDays() * DAY_MS;
                List<Sim> active = new ArrayList<>();
                List<SeatTable.Candidate> candidates = new ArrayList<>();
                for (Sim p : players) {
                    if (p.kr.games() < placement || p.kr.lastPlayed() < activeSince) continue;
                    active.add(p);
                    TierPolicy.Input in = TierPolicy.kitInput(p.kr, cfg);
                    if (in.verified() && p.kr.games() >= cfg.tiers().seats().minMatches() && p.kr.rd() <= cfg.tiers().seats().maxRd()
                            && p.kr.lastPlayed() >= seatSince && p.kr.tierState() == Tier.MAX_ABSOLUTE_INDEX) {
                        candidates.add(new SeatTable.Candidate(p.id, p.kr.rating()));
                    }
                }
                seats = SeatTable.compute(candidates, active.size(), cfg.tiers().seats(), seats);
                double[] skills = active.stream().mapToDouble(Sim::theta).sorted().toArray();
                for (Sim p : active) {
                    TierPolicy.TierView v = TierPolicy.view(TierPolicy.kitInput(p.kr, cfg), thresholds, buffer,
                            cfg.tiers().retiredAfterDays(), seats.seatOf(p.id), now);
                    dist.merge(v.tier(), 1, Integer::sum);
                    distSamples++;
                    if (p.kr.games() >= 30) {
                        int trueIdx = trueTierIndex(skills, p.theta(), shares);
                        int shown = Math.min(v.tier().index(), Tier.MAX_ABSOLUTE_INDEX);
                        accN++;
                        if (shown == trueIdx) accExact++;
                        if (Math.abs(shown - trueIdx) <= 1) accWithin++;
                    }
                }
            }
        }

        Map<Tier, Double> pct = new EnumMap<>(Tier.class);
        for (Map.Entry<Tier, Integer> e : dist.entrySet()) pct.put(e.getKey(), 100.0 * e.getValue() / Math.max(1, distSamples));
        long vetGames = 0, changes = 0, yoyo = 0;
        for (Sim p : players) {
            if (p.kr.games() < 60) continue;
            vetGames += p.kr.games();
            changes += p.changes;
            yoyo += p.yoyo;
        }
        return new Metrics(pct, 100.0 * accExact / Math.max(1, accN), 100.0 * accWithin / Math.max(1, accN),
                100.0 * changes / Math.max(1, vetGames), 100.0 * yoyo / Math.max(1, vetGames),
                thresholdMove / Math.max(1, thresholdMoveDays), vetDelta / Math.max(1, vetN),
                Math.round((float) distSamples / 30), thresholds);
    }

    private static Sim newPlayer(Random rnd, double skillSd, double shift, double day, RankedConfig cfg) {
        Sim p = new Sim();
        p.theta0 = shift + rnd.nextGaussian() * skillSd;
        p.improve = rnd.nextDouble() * 250;
        p.lambda = Math.min(12, Math.exp(Math.log(1.8) + 0.8 * rnd.nextGaussian()));
        p.endDay = day - 70 * Math.log(1 - rnd.nextDouble());
        RankedConfig.Glicko g = cfg.glicko();
        p.kr = KitRating.fresh(g.initialRating(), g.initialRd(), g.initialVolatility(), EPOCH + (long) (day * DAY_MS));
        return p;
    }

    /** Bo3 한 경기. 반환값: 베테랑(30판+) 레이팅 변화 절댓값 (해당 없으면 -1). */
    private static double play(Sim a, Sim b, long now, Random rnd, RankedConfig cfg, Glicko2.Params params,
                               double[] thresholds, double buffer, int placement) {
        double matchP = 1.0 / (1.0 + Math.pow(10, -(a.theta() - b.theta()) / 400.0));
        double lo = 0, hi = 1;
        for (int i = 0; i < 40; i++) {
            double m = (lo + hi) / 2;
            if (m * m * (3 - 2 * m) < matchP) lo = m;
            else hi = m;
        }
        double roundP = (lo + hi) / 2;
        int wa = 0, wb = 0;
        while (wa < 2 && wb < 2) {
            if (rnd.nextDouble() < roundP) wa++;
            else wb++;
        }
        boolean aWon = wa == 2;
        double margin = (aWon ? wb : wa) == 0 ? cfg.glicko().marginTwoZero() : cfg.glicko().marginTwoOne();

        KitRating ka = a.kr, kb = b.kr;
        double rdA = Glicko2.currentRd(ka.rd(), ka.volatility(), ka.elapsedDays(now), params);
        double rdB = Glicko2.currentRd(kb.rd(), kb.volatility(), kb.elapsedDays(now), params);
        Glicko2.Rating na = Glicko2.update(ka.glicko(), ka.elapsedDays(now), kb.rating(), rdB, aWon ? 1 : 0, margin, params);
        Glicko2.Rating nb = Glicko2.update(kb.glicko(), kb.elapsedDays(now), ka.rating(), rdA, aWon ? 0 : 1, margin, params);

        double vet = -1;
        if (ka.games() >= 30) vet = Math.abs(na.rating() - ka.rating());
        a.kr = ka.afterMatch(na, aWon, now);
        b.kr = kb.afterMatch(nb, !aWon, now);
        for (Sim p : List.of(a, b)) {
            if (p.kr.games() >= placement) setState(p, TierPolicy.resolveState(p.kr.tierState(), p.kr.rating(), thresholds, buffer));
        }
        return vet;
    }

    private static void setState(Sim p, int state) {
        int prev = p.kr.tierState();
        if (prev >= 0 && state != prev) {
            p.changes++;
            int dir = state > prev ? 1 : -1;
            if (p.lastChangeDir == -dir && p.kr.games() - p.lastChangeGames <= 5) p.yoyo++;
            p.lastChangeDir = dir;
            p.lastChangeGames = p.kr.games();
        }
        p.kr = p.kr.withState(state);
    }

    private static int trueTierIndex(double[] sortedSkills, double skill, double[] topShare) {
        int below = Arrays.binarySearch(sortedSkills, skill);
        if (below < 0) below = -below - 1;
        double top = 1.0 - (double) below / sortedSkills.length;
        int idx = 0;
        for (double s : topShare) {
            if (top <= s) idx++;
        }
        return idx;
    }

    public static void main(String[] args) {
        RankedConfig cfg = RankedConfig.defaults();
        System.out.println("== default config, skill sd 350, 150 days, 150 players + 3/day arrivals");
        System.out.println("  " + run(cfg, 7, 350, 150, 150, 3.0));
        System.out.println("== skill sd 250");
        System.out.println("  " + run(cfg, 7, 250, 150, 150, 3.0));
        System.out.println("== skill sd 450");
        System.out.println("  " + run(cfg, 7, 450, 150, 150, 3.0));
        System.out.println("== small server (40 players + 0.6/day arrivals)");
        System.out.println("  " + run(cfg, 11, 350, 150, 40, 0.6));
        System.out.println("== one year");
        System.out.println("  " + run(cfg, 7, 350, 365, 150, 3.0));
    }
}
