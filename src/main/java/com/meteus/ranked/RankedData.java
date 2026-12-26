package com.meteus.ranked;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 한 유저의 랭크 프로필: 종목별 {@link KitRating} + 종합 티어 상태.
 *
 * <p>종목 상태는 불변 객체를 통째로 교체하므로 비동기 스레드에서 읽어도 안전하다.
 * dirty/revision은 저장 중 다시 변경된 경우 dirty를 지우지 않기 위한 장치다.
 */
public final class RankedData {

    private final UUID uuid;
    private final Map<String, KitRating> kits = new ConcurrentHashMap<>();
    private volatile int overallState = -1;
    private volatile Tier peakOverallTier = Tier.UNRANKED;
    private volatile double peakOverallRating = 0.0;

    private volatile boolean dirty = false;
    private volatile boolean loadFailed = false;
    private final AtomicLong revision = new AtomicLong();

    public RankedData(UUID uuid) {
        this.uuid = uuid;
    }

    /** DPOT/POTION → POT, CRYSTAL → VANILLA, NPOT 독립 유지, 빈 값 → SWORD. */
    public static String normalizeKit(String kitId) {
        if (kitId == null || kitId.isBlank()) return "SWORD";
        String upper = kitId.trim().toUpperCase(Locale.ROOT);
        if (upper.equals("DPOT") || upper.equals("POTION")) return "POT";
        // 크리스탈 → 바닐라 개명: 예전 종목명으로 저장된 레이팅도 이어지게 정규화한다.
        if (upper.equals("CRYSTAL")) return "VANILLA";
        return upper;
    }

    /** 정규화된 종목과 같은 행으로 합쳐야 하는 저장 키. */
    public static java.util.List<String> storedKitKeys(String kitId) {
        String normalized = normalizeKit(kitId);
        if (normalized.equals("VANILLA")) return java.util.List.of("VANILLA", "CRYSTAL");
        if (normalized.equals("POT")) return java.util.List.of("POT", "DPOT", "POTION");
        return java.util.List.of(normalized);
    }

    public UUID uuid() { return uuid; }

    /** 해당 종목 상태 (한 번도 안 했으면 null). */
    public KitRating kit(String kitId) {
        return kits.get(normalizeKit(kitId));
    }

    public Map<String, KitRating> kits() {
        return Collections.unmodifiableMap(kits);
    }

    public void putKit(String kitId, KitRating rating) {
        kits.put(normalizeKit(kitId), rating);
        touch();
    }

    /** DB 로드 전용 (dirty 표시 안 함). */
    void loadKit(String kitId, KitRating rating) {
        kits.put(normalizeKit(kitId), rating);
    }

    public boolean removeKit(String kitId) {
        boolean removed = kits.remove(normalizeKit(kitId)) != null;
        if (removed) touch();
        return removed;
    }

    public void clearKits() {
        kits.clear();
        overallState = -1;
        peakOverallTier = Tier.UNRANKED;
        peakOverallRating = 0.0;
        touch();
    }

    public void clearKitsClean() {
        synchronized (dirtyLock) {
            kits.clear();
            overallState = -1;
            peakOverallTier = Tier.UNRANKED;
            peakOverallRating = 0.0;
            this.loadFailed = false;
            this.dirty = false;
            this.revision.incrementAndGet();
        }
    }

    public int wins(String kitId) {
        KitRating k = kit(kitId);
        return k != null ? k.wins() : 0;
    }

    public int losses(String kitId) {
        KitRating k = kit(kitId);
        return k != null ? k.losses() : 0;
    }

    public int totalWins() {
        int w = 0;
        for (KitRating k : kits.values()) w += k.wins();
        return w;
    }

    public int totalLosses() {
        int l = 0;
        for (KitRating k : kits.values()) l += k.losses();
        return l;
    }

    public int overallState() { return overallState; }
    public Tier peakOverallTier() { return peakOverallTier; }
    public double peakOverallRating() { return peakOverallRating; }

    public void setOverallState(int state) {
        if (this.overallState != state) {
            this.overallState = state;
            touch();
        }
    }

    public void updateOverallPeak(Tier tier, double rating) {
        boolean changed = false;
        if (tier.index() > peakOverallTier.index()) {
            peakOverallTier = tier;
            changed = true;
        }
        if (tier.isRanked() && rating > peakOverallRating) {
            peakOverallRating = rating;
            changed = true;
        }
        if (changed) touch();
    }

    /** DB 로드 전용. */
    void loadProfile(int overallState, Tier peakTier, double peakRating) {
        this.overallState = overallState;
        this.peakOverallTier = peakTier != null ? peakTier : Tier.UNRANKED;
        this.peakOverallRating = peakRating;
    }

    public boolean isDirty() { return dirty; }
    public boolean isLoadFailed() { return loadFailed; }
    public void setLoadFailed(boolean loadFailed) {
        synchronized (dirtyLock) {
            this.loadFailed = loadFailed;
            if (loadFailed) this.dirty = false;
        }
    }
    public long revision() { return revision.get(); }
    /** 저장 스레드가 호출. revision 비교와 dirty 해제가 touch()와 원자적이어야 한다. */
    public void clearDirtyIfRevision(long expectedRevision) {
        synchronized (dirtyLock) {
            if (this.revision.get() == expectedRevision) this.dirty = false;
        }
    }
    public void markDirty() { touch(); }

    private final Object dirtyLock = new Object();

    private void touch() {
        synchronized (dirtyLock) {
            if (this.loadFailed) return;
            // revision 을 먼저 올린다. 순서가 반대면 dirty=true 직후(아직 revision 증가 전)에
            // 저장 스레드가 clearDirtyIfRevision 을 실행해 방금 바뀐 값을 clean 으로 되돌릴 수 있다.
            this.revision.incrementAndGet();
            this.dirty = true;
        }
    }
}
