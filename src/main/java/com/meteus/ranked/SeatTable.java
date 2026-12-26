package com.meteus.ranked;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 좌석 티어(HT2 / LT1 / HT1) 스냅샷 (불변). LoL 그랜드마스터/챌린저처럼 자격자 중 순위로 배정한다.
 *
 * <p>자격자(LT2 상태 + 최소 판수 + 낮은 RD + 최근 활동)를 레이팅 내림차순으로 줄 세운 뒤
 * #1 → HT1, 다음 L1명 → LT1, 다음 H2명 → HT2. 나머지 자격자는 LT2 그대로.
 * 동점이면 직전 스냅샷에서 순위가 높던 사람이 앞선다 (보유자 우선).
 */
public final class SeatTable {

    public record Candidate(UUID uuid, double rating) {}

    /** rank: 자격자 중 순위 (1부터). tier: HT1/LT1/HT2 또는 LT2. */
    public record Entry(UUID uuid, double rating, Tier tier, int rank) {}

    public static final SeatTable EMPTY = new SeatTable(List.of(), 0);

    private final List<Entry> ordered;
    private final Map<UUID, Entry> byUuid;
    private final int population;

    private SeatTable(List<Entry> ordered, int population) {
        this.ordered = Collections.unmodifiableList(ordered);
        Map<UUID, Entry> map = new HashMap<>();
        for (Entry e : ordered) map.put(e.uuid(), e);
        this.byUuid = Collections.unmodifiableMap(map);
        this.population = population;
    }

    /**
     * @param eligible 좌석 자격자 (순서 무관)
     * @param population 해당 종목(또는 종합)의 활성 배치 완료 인원
     * @param previous 직전 스냅샷 (동점 처리용, null 허용)
     */
    public static SeatTable compute(List<Candidate> eligible, int population, RankedConfig.Seats cfg, SeatTable previous) {
        if (eligible.isEmpty() || population < cfg.minPopulation()) return new SeatTable(List.of(), population);
        SeatTable prev = previous != null ? previous : EMPTY;
        List<Candidate> sorted = new ArrayList<>(eligible);
        sorted.sort(Comparator.<Candidate>comparingDouble(c -> -c.rating())
                .thenComparingInt(c -> {
                    Entry e = prev.byUuid.get(c.uuid());
                    return e != null ? e.rank() : Integer.MAX_VALUE;
                })
                .thenComparing(Candidate::uuid));

        int lt1 = seatCount(cfg.lt1Share(), population, cfg.lt1Max());
        int ht2 = seatCount(cfg.ht2Share(), population, cfg.ht2Max());
        List<Entry> out = new ArrayList<>(sorted.size());
        for (int i = 0; i < sorted.size(); i++) {
            Candidate c = sorted.get(i);
            Tier t;
            if (i == 0) t = Tier.HT1;
            else if (i <= lt1) t = Tier.LT1;
            else if (i <= lt1 + ht2) t = Tier.HT2;
            else t = Tier.LT2;
            out.add(new Entry(c.uuid(), c.rating(), t, i + 1));
        }
        return new SeatTable(out, population);
    }

    static int seatCount(double share, int population, int max) {
        return (int) Math.max(1, Math.min(max, Math.round(share * population)));
    }

    /** 좌석 티어일 때만 반환 (LT2 자격자는 null). */
    public Entry seatOf(UUID uuid) {
        Entry e = byUuid.get(uuid);
        return e != null && e.tier().isSeat() ? e : null;
    }

    public UUID holderOf(Tier tier) {
        for (Entry e : ordered) {
            if (e.tier() == tier) return e.uuid();
        }
        return null;
    }

    public List<Entry> ordered() { return ordered; }
    public int population() { return population; }
}
