package com.meteus.ranked;

/**
 * 레이팅 → 표시 티어 결정 규칙 (순수 함수). 종목 티어와 종합 티어가 같이 사용한다.
 *
 * <ol>
 *   <li>배치 미완료 → UNRANKED</li>
 *   <li>절대 티어(LT5~LT2): 보정 기준선 + 강등 버퍼 (승급은 기준선 도달 즉시, 강등은 기준선 − 버퍼 미만)</li>
 *   <li>고티어 검증 미통과 → 최대 LT3</li>
 *   <li>좌석(HT2/LT1/HT1): {@link SeatTable}에 있으면 덮어씀</li>
 *   <li>장기 미활동 → Retired (티어는 유지, 표시/집계만 분리)</li>
 * </ol>
 */
public final class TierPolicy {

    private TierPolicy() {}

    public enum Status { UNPLACED, PLACED, VERIFYING, SEAT, RETIRED }

    /**
     * @param state 저장된 히스테리시스 상태 (-1이면 처음 배치)
     * @param verified 고티어 검증 통과 여부
     * @param lastActive 마지막 활동 시각 (epoch ms)
     */
    public record Input(double rating, int state, boolean placed, int placementPlayed, int placementTotal,
                        boolean verified, int verifyPlayed, int verifyTotal, long lastActive) {}

    /**
     * @param nextThreshold 다음 티어 승급 기준 레이팅 (없으면 NaN)
     * @param demotionLine 이 레이팅 미만이면 강등 (없으면 NaN)
     * @param seatRank 좌석 티어일 때 좌석 순위 (아니면 0)
     */
    public record TierView(Tier tier, Status status, double rating, int state,
                           int placementPlayed, int placementTotal, int verifyPlayed, int verifyTotal,
                           int seatRank, double nextThreshold, double demotionLine) {

        public boolean placed() { return status != Status.UNPLACED; }
        public boolean retired() { return status == Status.RETIRED; }
        public long displayRating() { return Math.round(rating); }

        /** 레거시 색 코드 라벨: "§b[HT3]", "§7[배치 3/5]", "§8[RHT3]" */
        public String label() {
            return switch (status) {
                case UNPLACED -> "§7[배치 " + placementPlayed + "/" + placementTotal + "]";
                case RETIRED -> "§8[R" + tier.shortName() + "]";
                default -> tier.prefix();
            };
        }

        /** 라벨 + 레이팅: "§b[HT3] §f1842", 배치 중이면 라벨만. */
        public String labelWithRating() {
            if (!placed()) return label();
            return label() + " §f" + displayRating();
        }

        /** GUI용 고대비 라벨: 어두운 배경에서도 읽히는 색을 쓴다. */
        public String uiLabel() {
            return switch (status) {
                case UNPLACED -> "§7[배치 " + placementPlayed + "/" + placementTotal + "]";
                case RETIRED -> "§7[R" + tier.shortName() + "]";
                default -> tier.uiPrefix();
            };
        }

        /** GUI용 고대비 라벨 + 레이팅. */
        public String uiLabelWithRating() {
            if (!placed()) return uiLabel();
            return uiLabel() + " §f" + displayRating();
        }

        /** 다음 티어까지 남은 레이팅 (기준선이 없으면 -1). */
        public long pointsToNext() {
            return Double.isNaN(nextThreshold) ? -1 : Math.max(0, (long) Math.ceil(nextThreshold - rating));
        }

        /** 강등선까지 여유 (강등선이 없으면 -1). */
        public long marginToDemotion() {
            return Double.isNaN(demotionLine) ? -1 : Math.max(0, (long) Math.floor(rating - demotionLine));
        }

        /** 현재 절대 티어 구간 안 진행률 0~1 (좌석/최상위면 1). */
        public double progress() {
            if (!placed()) return (double) placementPlayed / Math.max(1, placementTotal);
            if (Double.isNaN(nextThreshold) || Double.isNaN(demotionLine)) return 1.0;
            double span = nextThreshold - demotionLine;
            if (span <= 0) return 1.0;
            return Math.max(0.0, Math.min(1.0, (rating - demotionLine) / span));
        }
    }

    /** 새 기준선 기준으로 히스테리시스 상태를 갱신. */
    public static int resolveState(int prevState, double rating, double[] thresholds, double buffer) {
        if (prevState < 0) {
            int idx = 0;
            for (double t : thresholds) {
                if (rating >= t) idx++;
            }
            return Math.min(idx, Tier.MAX_ABSOLUTE_INDEX);
        }
        int state = Math.min(prevState, Tier.MAX_ABSOLUTE_INDEX);
        while (state < Tier.MAX_ABSOLUTE_INDEX && rating >= thresholds[state]) state++;
        while (state > 0 && rating < thresholds[state - 1] - buffer) state--;
        return state;
    }

    public static TierView view(Input in, double[] thresholds, double buffer, int retiredAfterDays,
                                SeatTable.Entry seat, long now) {
        if (!in.placed()) {
            return new TierView(Tier.UNRANKED, Status.UNPLACED, in.rating(), -1,
                    in.placementPlayed(), in.placementTotal(), in.verifyPlayed(), in.verifyTotal(),
                    0, Double.NaN, Double.NaN);
        }

        int state = resolveState(in.state(), in.rating(), thresholds, buffer);
        boolean capped = !in.verified() && state > Tier.VERIFY_CAP_INDEX;
        int shown = capped ? Tier.VERIFY_CAP_INDEX : state;
        Tier tier = Tier.fromIndex(shown);
        Status status = capped ? Status.VERIFYING : Status.PLACED;

        boolean retired = now - in.lastActive() > retiredAfterDays * 86_400_000L;
        int seatRank = 0;
        if (retired) {
            status = Status.RETIRED;
        } else if (seat != null && seat.tier().isSeat() && !capped && state == Tier.MAX_ABSOLUTE_INDEX) {
            // 좌석표는 주기적으로 갱신되므로, 그 사이 LT2에서 떨어졌다면 좌석을 적용하지 않는다.
            tier = seat.tier();
            seatRank = seat.rank();
            status = Status.SEAT;
        }

        double next = Double.NaN;
        if (status != Status.SEAT && !capped && shown < Tier.MAX_ABSOLUTE_INDEX) next = thresholds[shown];
        double demote = shown > 0 ? thresholds[shown - 1] - buffer : Double.NaN;

        return new TierView(tier, status, in.rating(), state,
                in.placementPlayed(), in.placementTotal(), in.verifyPlayed(), in.verifyTotal(),
                seatRank, next, demote);
    }

    /** 종목 레이팅 상태에서 Input 생성. */
    public static Input kitInput(KitRating kr, RankedConfig cfg) {
        RankedConfig.Placement p = cfg.placement();
        int games = kr.games();
        boolean verified = games >= p.highTierMinMatches() && kr.rd() <= p.highTierMaxRd();
        return new Input(kr.rating(), kr.tierState(), games >= p.matches(), Math.min(games, p.matches()), p.matches(),
                verified, Math.min(games, p.highTierMinMatches()), p.highTierMinMatches(), kr.lastPlayed());
    }
}
