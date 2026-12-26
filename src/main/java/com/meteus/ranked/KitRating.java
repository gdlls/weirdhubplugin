package com.meteus.ranked;

/**
 * 한 유저의 한 종목 레이팅 상태 (불변). 경기마다 새 객체로 교체해서
 * 비동기 렌더링(사이드바 등)이 항상 일관된 스냅샷을 읽게 한다.
 *
 * @param tierState 강등 버퍼(히스테리시스)를 위한 절대 티어 상태 (-1 미배치, 0 LT5 ~ 6 LT2)
 * @param lastPlayed 마지막 랭크 경기 시각 (epoch ms, 경기 전이면 생성 시각)
 */
public record KitRating(double rating, double rd, double volatility,
                        int wins, int losses, int streak, int bestStreak,
                        int tierState, Tier peakTier, double peakRating, long lastPlayed) {

    public KitRating {
        wins = Math.max(0, wins);
        losses = Math.max(0, losses);
        bestStreak = Math.max(0, bestStreak);
        tierState = Math.max(-1, Math.min(Tier.MAX_ABSOLUTE_INDEX, tierState));
        peakTier = peakTier != null ? peakTier : Tier.UNRANKED;
        if (!Double.isFinite(rating)) rating = 1500.0;
        if (!Double.isFinite(rd) || rd <= 0) rd = 350.0;
        if (!Double.isFinite(volatility) || volatility <= 0) volatility = 0.06;
        if (!Double.isFinite(peakRating)) peakRating = rating;
    }

    public static KitRating fresh(double rating, double rd, double volatility, long now) {
        return new KitRating(rating, rd, volatility, 0, 0, 0, 0, -1, Tier.UNRANKED, rating, now);
    }

    public int games() { return wins + losses; }

    public Glicko2.Rating glicko() { return new Glicko2.Rating(rating, rd, volatility); }

    public double elapsedDays(long now) {
        return games() == 0 ? 0.0 : Math.max(0L, now - lastPlayed) / 86_400_000.0;
    }

    public KitRating withState(int newState) {
        return new KitRating(rating, rd, volatility, wins, losses, streak, bestStreak, newState, peakTier, peakRating, lastPlayed);
    }

    public KitRating withRating(double newRating, double newRd) {
        return new KitRating(newRating, newRd, volatility, wins, losses, streak, bestStreak, tierState, peakTier, peakRating, lastPlayed);
    }

    public KitRating withPeak(Tier tier, double ratingValue) {
        Tier p = (tier != null && tier.index() > peakTier.index()) ? tier : peakTier;
        double nextPeak = Double.isFinite(ratingValue) ? Math.max(peakRating, ratingValue) : peakRating;
        return new KitRating(rating, rd, volatility, wins, losses, streak, bestStreak, tierState, p,
                nextPeak, lastPlayed);
    }

    /** 경기 결과 반영 (승패/연승/시각 + 새 Glicko 값). */
    public KitRating afterMatch(Glicko2.Rating next, boolean won, long now) {
        int newStreak = won ? (streak > 0 ? streak + 1 : 1) : (streak < 0 ? streak - 1 : -1);
        return new KitRating(next.rating(), next.rd(), next.volatility(),
                wins + (won ? 1 : 0), losses + (won ? 0 : 1),
                newStreak, Math.max(bestStreak, newStreak), tierState, peakTier, peakRating, now);
    }
}
