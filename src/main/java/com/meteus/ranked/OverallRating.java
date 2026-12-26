package com.meteus.ranked;

import java.util.Map;

/**
 * 종합 레이팅 = 공식 종목 레이팅의 판수 가중평균 (순수 함수).
 *
 * <p>대상: 공식 종목 중 배치 완료 & Retired 아닌 종목. 가중치 = min(판수, cap).
 * 많이 플레이한 종목일수록 크게 반영되고, 다른 종목을 몇 판 해봐도 종합이 크게 흔들리지 않는다.
 * 모든 공식 종목이 Retired면 전체 배치 종목으로 계산하고 Retired로 표시한다.
 */
public final class OverallRating {

    private OverallRating() {}

    /**
     * @param placementPlayed 아직 배치 전이면 가장 많이 진행한 공식 종목의 배치 진행 수
     * @param verifyPlayed 고티어 검증 진행도 (공식 종목 중 최대 판수, 상한 적용)
     */
    public record Result(double rating, boolean placed, boolean verified, int officialGames,
                         int placementPlayed, int verifyPlayed, long lastActive, int kitsCounted) {}

    public static Result compute(Map<String, KitRating> kits, RankedConfig cfg, long now) {
        RankedConfig.Placement p = cfg.placement();
        long retiredMs = cfg.tiers().retiredAfterDays() * 86_400_000L;
        int cap = cfg.overall().weightGamesCap();

        double activeSum = 0, activeWeight = 0;
        double allSum = 0, allWeight = 0;
        boolean placed = false, verified = false;
        int officialGames = 0, maxGames = 0, maxActiveGames = 0, counted = 0;
        long lastActive = 0L;

        for (Map.Entry<String, KitRating> e : kits.entrySet()) {
            if (!cfg.isOfficial(e.getKey())) continue;
            KitRating kr = e.getValue();
            int games = kr.games();
            officialGames += games;
            maxGames = Math.max(maxGames, games);
            if (games < p.matches()) continue;

            placed = true;
            lastActive = Math.max(lastActive, kr.lastPlayed());
            double w = Math.min(games, cap);
            allSum += w * kr.rating();
            allWeight += w;
            if (now - kr.lastPlayed() > retiredMs) continue;

            activeSum += w * kr.rating();
            activeWeight += w;
            counted++;
            maxActiveGames = Math.max(maxActiveGames, games);
            if (games >= p.highTierMinMatches() && kr.rd() <= p.highTierMaxRd()) verified = true;
        }

        double rating;
        if (activeWeight > 0) rating = activeSum / activeWeight;
        else if (allWeight > 0) rating = allSum / allWeight;
        else rating = cfg.glicko().initialRating();

        int verifyBasis = counted > 0 ? maxActiveGames : maxGames;
        return new Result(rating, placed, verified, officialGames,
                Math.min(maxGames, p.matches()), Math.min(verifyBasis, p.highTierMinMatches()), lastActive, counted);
    }

    public static TierPolicy.Input input(Result r, int state, RankedConfig cfg) {
        RankedConfig.Placement p = cfg.placement();
        return new TierPolicy.Input(r.rating(), state, r.placed(), r.placementPlayed(), p.matches(),
                r.verified(), r.verifyPlayed(), p.highTierMinMatches(), r.lastActive());
    }
}
