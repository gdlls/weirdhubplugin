package com.meteus.ranked;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * config.yml {@code ranked:} 섹션. 키가 없거나 값이 잘못돼도 검증된 기본값으로 동작한다
 * (기존 서버의 config.yml에는 새 섹션이 없으므로 기본값이 곧 운영값이 된다).
 */
public final class RankedConfig {

    public record Glicko(double initialRating, double initialRd, double newKitRd, double newKitPriorWeight,
                         double initialVolatility, double tau, double minRd, double maxRd, double periodsPerDay,
                         double marginTwoZero, double marginTwoOne) {
        public Glicko2.Params params() { return new Glicko2.Params(tau, minRd, maxRd, periodsPerDay); }
    }

    public record Placement(int matches, int highTierMinMatches, double highTierMaxRd) {}

    public record Seats(int minPopulation, double lt1Share, int lt1Max, double ht2Share, int ht2Max,
                        int minMatches, double maxRd, int activeDays) {}

    public record Tiers(double[] targetTopShare, double[] defaultThresholds, double demotionBuffer,
                        int retiredAfterDays, int activeDays, Seats seats) {}

    public record Calibration(boolean enabled, LocalTime time, int minSample, double sampleMaxRd,
                              int sampleActiveDays, double smoothing, double maxDailyStep, double minBandWidth) {}

    public record Overall(int weightGamesCap, double[] defaultThresholds, double demotionBuffer) {}

    /** radius[i] = {대기 초, 허용 레이팅 차}. */
    public record Matchmaking(int[][] radius, double rdRadiusFactor) {
        public double radiusFor(long waitSeconds) {
            double r = radius[0][1];
            for (int[] step : radius) {
                if (waitSeconds >= step[0]) r = step[1];
            }
            return r;
        }
    }

    public record AntiAbuse(int pairWindowHours, double[] pairMultipliers, double minSecondsPerRound,
                            double noDamageMaxSeconds, int[] dodgeLockoutSeconds, int dodgeWindowMinutes) {
        /** 같은 상대와의 이전 경기 수(창 안)에 따른 배율. */
        public double pairMultiplier(int previousMatches) {
            int i = Math.max(0, Math.min(previousMatches, pairMultipliers.length - 1));
            return pairMultipliers[i];
        }
    }

    public static final int BOUNDARIES = 6;
    /**
     * 각 경계 <b>이상</b> 인원 비율 (LT5|HT5, HT5|LT4, LT4|HT4, HT4|LT3, LT3|HT3, HT3|LT2).
     *
     * <p>실제 PvP 티어리스트 분포에 맞춘 값이다.
     * <ul>
     *   <li>krtiers 실측: Pro 이상 35% · Expert 이상 13.9% · Veteran 이상 4.3% ·
     *       Elite 이상 2.0% · 상위 4개 티어(Master~Challenger) 합계 1.0%</li>
     *   <li>mctiers(HT/LT 시즌, 종목별 중위값): HT5 이상 78.8% · LT4 이상 49.1% ·
     *       HT4 이상 27.5% · LT3 이상 17.0% · HT3 이상 0.9%</li>
     * </ul>
     * 두 사이트가 일치하는 구간(krtiers 35/13.9/4.3/2.0%)을 그대로 쓰고,
     * 아래쪽 둘(LT5/HT5)은 mctiers 의 LT5:HT5 비율로 나눴다.
     * → LT5 26% · HT5 39% · LT4 21% · HT4 9.6% · LT3 2.3% · HT3 1% · LT2 이상 1.5%
     * (LT2 이상만 krtiers 1.0% 보다 살짝 넓게 — 인원이 적어도 LT2 자리가 비지 않게)</p>
     */
    private static final double[] DEFAULT_TOP_SHARE = {0.74, 0.35, 0.139, 0.043, 0.02, 0.015};
    /** 첫 보정 전(표본 부족 시) 기준선. 위 비율을 1500 중심 정규분포로 환산한 출발점. */
    private static final double[] DEFAULT_THRESHOLDS = {1420, 1540, 1630, 1720, 1790, 1830};

    private final List<String> officialKits;
    private final Glicko glicko;
    private final Placement placement;
    private final Tiers tiers;
    private final Calibration calibration;
    private final Overall overall;
    private final Matchmaking matchmaking;
    private final AntiAbuse antiAbuse;

    public RankedConfig(ConfigurationSection root, Logger log) {
        ConfigurationSection s = root != null ? root : new MemoryConfiguration();

        List<String> kits = new ArrayList<>();
        for (String k : s.getStringList("official-kits")) {
            String n = RankedData.normalizeKit(k);
            if (!kits.contains(n)) kits.add(n);
        }
        if (kits.isEmpty()) kits.addAll(List.of("SWORD", "AXE", "UHC", "POT"));
        this.officialKits = List.copyOf(kits);

        double initialRd = clamp(s.getDouble("glicko.initial-rd", 350), 50, 500);
        double maxRd = clamp(s.getDouble("glicko.max-rd", 350), 100, 500);
        double minRd = clamp(s.getDouble("glicko.min-rd", 65), 30, maxRd);
        this.glicko = new Glicko(
                s.getDouble("glicko.initial-rating", 1500),
                Math.min(initialRd, maxRd),
                clamp(s.getDouble("glicko.new-kit-rd", 300), minRd, maxRd),
                clamp(s.getDouble("glicko.new-kit-prior-weight", 0.5), 0, 1),
                clamp(s.getDouble("glicko.initial-volatility", 0.06), 0.01, 0.2),
                clamp(s.getDouble("glicko.tau", 0.5), 0.2, 1.5),
                minRd, maxRd,
                clamp(s.getDouble("glicko.rating-periods-per-day", 1.0), 0.01, 50),
                clamp(s.getDouble("glicko.margin.two-zero", 1.10), 0.5, 2.0),
                clamp(s.getDouble("glicko.margin.two-one", 0.90), 0.5, 2.0));

        int placementMatches = Math.max(1, s.getInt("placement.matches", 5));
        this.placement = new Placement(
                placementMatches,
                Math.max(placementMatches, s.getInt("placement.high-tier-min-matches", 15)),
                clamp(s.getDouble("placement.high-tier-max-rd", 100), minRd, maxRd));

        double[] shares = doubles(s, "tiers.target-top-share", DEFAULT_TOP_SHARE);
        if (!validShares(shares)) {
            warn(log, "tiers.target-top-share 값이 올바르지 않아 기본값을 사용합니다 (6개, 1>a>b>...>0).");
            shares = DEFAULT_TOP_SHARE.clone();
        }
        double[] defaults = monotone(doubles(s, "tiers.default-thresholds", DEFAULT_THRESHOLDS), DEFAULT_THRESHOLDS, log, "tiers.default-thresholds");
        Seats seats = new Seats(
                Math.max(2, s.getInt("tiers.seats.min-kit-population", 20)),
                clamp(s.getDouble("tiers.seats.lt1-share", 0.001), 0, 0.2),
                Math.max(1, s.getInt("tiers.seats.lt1-max", 3)),
                clamp(s.getDouble("tiers.seats.ht2-share", 0.002), 0, 0.3),
                Math.max(1, s.getInt("tiers.seats.ht2-max", 10)),
                Math.max(placementMatches, s.getInt("tiers.seats.min-matches", 15)),
                clamp(s.getDouble("tiers.seats.max-rd", 100), minRd, maxRd),
                Math.max(1, s.getInt("tiers.seats.active-days", 14)));
        this.tiers = new Tiers(shares, defaults,
                clamp(s.getDouble("tiers.demotion-buffer", 30), 0, 300),
                Math.max(7, s.getInt("tiers.retired-after-days", 60)),
                Math.max(1, s.getInt("tiers.active-days", 30)),
                seats);

        LocalTime time;
        String timeText = s.getString("calibration.time", "05:00");
        try {
            if (timeText == null) throw new DateTimeParseException("null", "", 0);
            time = LocalTime.parse(timeText.trim());
        } catch (DateTimeParseException e) {
            warn(log, "calibration.time 형식이 잘못되어 05:00을 사용합니다 (HH:mm).");
            time = LocalTime.of(5, 0);
        }
        this.calibration = new Calibration(
                s.getBoolean("calibration.enabled", true),
                time,
                Math.max(5, s.getInt("calibration.min-sample", 30)),
                clamp(s.getDouble("calibration.sample-max-rd", 110), minRd, maxRd),
                Math.max(1, s.getInt("calibration.sample-active-days", 30)),
                clamp(s.getDouble("calibration.smoothing", 0.25), 0.01, 1.0),
                clamp(s.getDouble("calibration.max-daily-step", 15), 1, 500),
                clamp(s.getDouble("calibration.min-band-width", 40), 1, 300));

        this.overall = new Overall(
                Math.max(1, s.getInt("overall.weight-games-cap", 50)),
                monotone(doubles(s, "overall.default-thresholds", DEFAULT_THRESHOLDS), DEFAULT_THRESHOLDS, log, "overall.default-thresholds"),
                clamp(s.getDouble("overall.demotion-buffer", 30), 0, 300));

        this.matchmaking = new Matchmaking(
                radius(s.getList("matchmaking.radius"), log),
                clamp(s.getDouble("matchmaking.rd-radius-factor", 0.5), 0, 3));

        double[] pair = doubles(s, "anti-abuse.pair-multipliers", new double[]{1, 1, 1, 0.5, 0.25, 0});
        for (int i = 0; i < pair.length; i++) pair[i] = clamp(pair[i], 0, 1);
        if (pair.length == 0) pair = new double[]{1};
        int[] dodge = ints(s, "anti-abuse.dodge-lockout-seconds", new int[]{60, 300, 900});
        if (dodge.length == 0) dodge = new int[]{60};
        this.antiAbuse = new AntiAbuse(
                Math.max(1, s.getInt("anti-abuse.pair-window-hours", 24)),
                pair,
                clamp(s.getDouble("anti-abuse.min-seconds-per-round", 8), 0, 120),
                clamp(s.getDouble("anti-abuse.no-damage-max-seconds", 45), 0, 600),
                dodge,
                Math.max(1, s.getInt("anti-abuse.dodge-window-minutes", 60)));
    }

    /** 전 항목 기본값 (테스트/설정 누락용). */
    public static RankedConfig defaults() {
        return new RankedConfig(null, null);
    }

    public List<String> officialKits() { return officialKits; }
    public boolean isOfficial(String kit) { return officialKits.contains(RankedData.normalizeKit(kit)); }
    public Glicko glicko() { return glicko; }
    public Placement placement() { return placement; }
    public Tiers tiers() { return tiers; }
    public Calibration calibration() { return calibration; }
    public Overall overall() { return overall; }
    public Matchmaking matchmaking() { return matchmaking; }
    public AntiAbuse antiAbuse() { return antiAbuse; }

    // ---------------- parsing helpers ----------------

    private static double clamp(double v, double lo, double hi) {
        if (Double.isNaN(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }

    private static double[] doubles(ConfigurationSection s, String path, double[] def) {
        List<?> raw = s.getList(path);
        if (raw == null || raw.isEmpty()) return def.clone();
        double[] out = new double[raw.size()];
        for (int i = 0; i < raw.size(); i++) {
            Object o = raw.get(i);
            try {
                out[i] = (o instanceof Number n) ? n.doubleValue() : Double.parseDouble(String.valueOf(o).trim());
            } catch (NumberFormatException e) {
                return def.clone();
            }
        }
        return out;
    }

    private static int[] ints(ConfigurationSection s, String path, int[] def) {
        double[] d = doubles(s, path, Arrays.stream(def).asDoubleStream().toArray());
        int[] out = new int[d.length];
        for (int i = 0; i < d.length; i++) out[i] = (int) Math.max(0, Math.round(d[i]));
        return out;
    }

    private static boolean validShares(double[] shares) {
        if (shares.length != BOUNDARIES) return false;
        double prev = 1.0;
        for (double v : shares) {
            if (!(v > 0 && v < prev)) return false;
            prev = v;
        }
        return true;
    }

    private static double[] monotone(double[] values, double[] def, Logger log, String path) {
        if (values.length != BOUNDARIES) {
            warn(log, path + " 는 6개 값이어야 해서 기본값을 사용합니다.");
            return def.clone();
        }
        for (int i = 1; i < values.length; i++) {
            if (!(values[i] > values[i - 1])) {
                warn(log, path + " 는 오름차순이어야 해서 기본값을 사용합니다.");
                return def.clone();
            }
        }
        return values;
    }

    private static int[][] radius(List<?> raw, Logger log) {
        int[][] def = {{0, 100}, {10, 175}, {20, 275}, {35, 400}, {60, 600}};
        if (raw == null || raw.isEmpty()) return def;
        List<int[]> steps = new ArrayList<>();
        for (Object o : raw) {
            if (!(o instanceof List<?> pair) || pair.size() < 2) {
                warn(log, "matchmaking.radius 형식이 잘못되어 기본값을 사용합니다 ([[초, 반경], ...]).");
                return def;
            }
            try {
                int sec = (int) Double.parseDouble(String.valueOf(pair.get(0)).trim());
                int rad = (int) Double.parseDouble(String.valueOf(pair.get(1)).trim());
                steps.add(new int[]{Math.max(0, sec), Math.max(1, rad)});
            } catch (NumberFormatException e) {
                warn(log, "matchmaking.radius 형식이 잘못되어 기본값을 사용합니다 ([[초, 반경], ...]).");
                return def;
            }
        }
        steps.sort((a, b) -> Integer.compare(a[0], b[0]));
        steps.get(0)[0] = 0;
        return steps.toArray(new int[0][]);
    }

    private static void warn(Logger log, String msg) {
        if (log != null) log.warning("[Ranked] " + msg);
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "RankedConfig{kits=%s, minRd=%.0f, placement=%d, thresholds=%s}",
                officialKits, glicko.minRd(), placement.matches(), Arrays.toString(tiers.defaultThresholds()));
    }
}
