package com.meteus.ranked;

import java.util.Arrays;

/**
 * 티어 기준선 자동 보정 (순수 함수).
 *
 * <p>활성 확정 유저 레이팅의 상위 비율(74/35/13.9/4.3/2/1.5%)을 목표로 삼고,
 * 하루에 {@code smoothing × 차이}만큼(최대 {@code maxStep}) 천천히 따라간다.
 * 기준선은 항상 오름차순이며 인접 간격은 {@code minBand} 이상으로 유지된다.
 */
public final class TierCalibrator {

    private TierCalibrator() {}

    public enum Source { KIT, POOLED, KEPT }

    public record Result(double[] thresholds, Source source, int sampleSize) {}

    /** 정렬된 표본의 분위수 (선형 보간, q ∈ [0,1]). */
    public static double quantile(double[] sorted, double q) {
        if (sorted.length == 0) throw new IllegalArgumentException("empty sample");
        double pos = Math.max(0.0, Math.min(1.0, q)) * (sorted.length - 1);
        int lo = (int) Math.floor(pos);
        int hi = Math.min(lo + 1, sorted.length - 1);
        double frac = pos - lo;
        return sorted[lo] * (1.0 - frac) + sorted[hi] * frac;
    }

    /** 표본에서 목표 기준선 계산. topShare[i] = 해당 경계 이상 인원 비율. */
    public static double[] targets(double[] sample, double[] topShare) {
        double[] sorted = sample.clone();
        Arrays.sort(sorted);
        double[] out = new double[topShare.length];
        for (int i = 0; i < topShare.length; i++) {
            out[i] = quantile(sorted, 1.0 - topShare[i]);
        }
        return out;
    }

    /** 현재 기준선을 목표 쪽으로 감쇠 이동 + 단조성/최소 간격 보장. */
    public static double[] step(double[] current, double[] target, double smoothing, double maxStep, double minBand) {
        double[] next = new double[current.length];
        for (int i = 0; i < current.length; i++) {
            double move = smoothing * (target[i] - current[i]);
            next[i] = current[i] + Math.max(-maxStep, Math.min(maxStep, move));
        }
        return enforceBands(next, minBand);
    }

    public static double[] enforceBands(double[] values, double minBand) {
        double[] out = values.clone();
        for (int i = 1; i < out.length; i++) {
            if (out[i] < out[i - 1] + minBand) out[i] = out[i - 1] + minBand;
        }
        return out;
    }

    /**
     * 보정 한 회차. 자기 표본이 충분하면 그것을, 아니면 통합 표본을, 둘 다 부족하면 현재값 유지.
     */
    public static Result calibrate(double[] current, double[] ownSample, double[] pooledSample,
                                   RankedConfig.Calibration cal, double[] topShare) {
        if (ownSample != null && ownSample.length >= cal.minSample()) {
            double[] base = enforceBands(current, cal.minBandWidth());
            double[] t = targets(ownSample, topShare);
            return new Result(step(base, t, cal.smoothing(), cal.maxDailyStep(), cal.minBandWidth()), Source.KIT, ownSample.length);
        }
        if (pooledSample != null && pooledSample.length >= cal.minSample()) {
            double[] base = enforceBands(current, cal.minBandWidth());
            double[] t = targets(pooledSample, topShare);
            return new Result(step(base, t, cal.smoothing(), cal.maxDailyStep(), cal.minBandWidth()), Source.POOLED, pooledSample.length);
        }
        return new Result(current.clone(), Source.KEPT, ownSample != null ? ownSample.length : 0);
    }
}
