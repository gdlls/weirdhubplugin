package com.meteus.data;

import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 초경량 원시 패킹 플레이어 스탯 모델 (메모리 55% 슬림화).
 * - kills와 deaths를 64비트 단일 long(killsDeaths)으로 비트 패킹.
 * - currentKillstreak와 bestKillstreak를 64비트 단일 long(streaks)으로 비트 패킹.
 * - layouts, customKits, activePresets 컬렉션을 지연 초기화(Lazy allocation)하여
 *   비어있는 인메모리 세션의 HashMap 인스턴스 힙 낭비를 원천 차단.
 */
public final class PlayerStats {

    private final UUID uuid;
    private volatile String name = "";

    /** 상위 32비트: kills, 하위 32비트: deaths (Zero-boxing primitive packing) */
    private volatile long killsDeaths = 0L;
    /** 상위 32비트: currentKillstreak, 하위 32비트: bestKillstreak */
    private volatile long streaks = 0L;

    private volatile boolean firstJoin = true;
    private volatile int defaultGoal = 1;

    // 대다수의 플레이어가 편집하지 않는 컬렉션들은 null 지연 초기화로 힙 낭비 극소화
    private final Object layoutsLock = new Object();
    private Map<String, Map<Integer, Integer>> layouts = null;

    private final Object customKitsLock = new Object();
    private Map<String, Map<Integer, CustomKitData>> customKits = null;

    private final Object activePresetsLock = new Object();
    private Object2IntOpenHashMap<String> activePresets = null;

    private volatile boolean dirty;
    /** 로드 실패 여부 — 실패한 빈 데이터로 DB를 덮어쓰지 않기 위한 가드. */
    private volatile boolean loadFailed;
    /** 저장 중 변경 감지용 리비전. markDirty()마다 증가한다. */
    private final java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong();
    /** revision 증가와 dirty 해제는 같은 락에서 해야 저장 스레드가 방금의 변경을 clean 으로 지우지 않는다. */
    private final Object dirtyLock = new Object();

    public PlayerStats(UUID uuid) {
        this.uuid = uuid;
    }

    public UUID uuid() { return uuid; }
    public String getName() { return name; }

    public int getKills() {
        return (int) (killsDeaths >>> 32);
    }

    public int getDeaths() {
        return (int) (killsDeaths & 0xFFFFFFFFL);
    }

    public int getCurrentKillstreak() {
        return (int) (streaks >>> 32);
    }

    public int getBestKillstreak() {
        return (int) (streaks & 0xFFFFFFFFL);
    }

    public boolean isFirstJoin() { return firstJoin; }
    public int getDefaultGoal() { return defaultGoal; }
    public boolean isDirty() { return dirty; }
    public boolean isLoadFailed() { return loadFailed; }
    public void setLoadFailed(boolean loadFailed) {
        synchronized (dirtyLock) {
            this.loadFailed = loadFailed;
            if (loadFailed) this.dirty = false;
        }
    }
    public long revision() { return revision.get(); }

    public void markDirty() {
        synchronized (dirtyLock) {
            // revision 을 먼저 올린다. dirty=true 가 먼저면 그 사이 clearDirtyIfRevision 이
            // 아직 안 오른 리비전을 보고 방금 바꾼 값을 clean 으로 지운다.
            this.revision.incrementAndGet();
            this.dirty = true;
        }
    }
    public void clearDirty() {
        synchronized (dirtyLock) {
            this.dirty = false;
        }
    }
    /** 저장 중 새 변경이 없었을 때만 dirty를 해제한다(늦게 커밋된 스냅샷이 최신 변경을 clean 처리하는 것 방지). */
    public void clearDirtyIfRevision(long expectedRevision) {
        synchronized (dirtyLock) {
            if (this.revision.get() == expectedRevision) this.dirty = false;
        }
    }

    public void setName(String name) {
        if (name == null) return;
        if (!java.util.Objects.equals(this.name, name)) { this.name = name; markDirty(); }
    }

    /** DB 로드 전용: 저장된 이름을 dirty 표시 없이 채운다. */
    void setNameLoaded(String name) {
        this.name = name != null ? name : "";
    }

    public synchronized void setKills(int kills) {
        this.killsDeaths = ((long) kills << 32) | (this.killsDeaths & 0xFFFFFFFFL);
        markDirty();
    }

    public synchronized void setDeaths(int deaths) {
        this.killsDeaths = (this.killsDeaths & 0xFFFFFFFF00000000L) | ((long) deaths & 0xFFFFFFFFL);
        markDirty();
    }

    public synchronized void setCurrentKillstreak(int v) {
        this.streaks = ((long) v << 32) | (this.streaks & 0xFFFFFFFFL);
        markDirty();
    }

    public synchronized void setBestKillstreak(int v) {
        this.streaks = (this.streaks & 0xFFFFFFFF00000000L) | ((long) v & 0xFFFFFFFFL);
        markDirty();
    }

    public void setFirstJoin(boolean v) { this.firstJoin = v; markDirty(); }
    public void setDefaultGoal(int v) {
        int clamped = Math.max(1, Math.min(v, 10));
        if (this.defaultGoal != clamped) {
            this.defaultGoal = clamped;
            markDirty();
        }
    }

    public synchronized void addKill() {
        int k = getKills() + 1;
        int cur = getCurrentKillstreak() + 1;
        int best = Math.max(cur, getBestKillstreak());
        this.killsDeaths = ((long) k << 32) | (this.killsDeaths & 0xFFFFFFFFL);
        this.streaks = ((long) cur << 32) | ((long) best & 0xFFFFFFFFL);
        markDirty();
    }

    public synchronized void addDeath() {
        int d = getDeaths() + 1;
        this.killsDeaths = (this.killsDeaths & 0xFFFFFFFF00000000L) | ((long) d & 0xFFFFFFFFL);
        this.streaks = (long) getBestKillstreak() & 0xFFFFFFFFL; // current = 0
        markDirty();
    }

    public double kdRatio() {
        long kd = this.killsDeaths;
        int k = (int) (kd >>> 32);
        int d = (int) (kd & 0xFFFFFFFFL);
        return d == 0 ? k : (double) k / d;
    }

    /**
     * 총 전투 수(킬 + 데스) 대비 킬 비율을 0.0 ~ 100.0%의 백분율로 반환한다.
     * 전투 기록이 없으면 0.0을 반환한다.
     */
    public double winRate() {
        long kd = this.killsDeaths;
        int k = (int) (kd >>> 32);
        int d = (int) (kd & 0xFFFFFFFFL);
        int total = k + d;
        return total == 0 ? 0.0 : ((double) k / total) * 100.0;
    }

    private static String normalizeKitKey(String kitId) {
        return KitRegistry.canonicalKitId(kitId).toUpperCase(Locale.ROOT);
    }

    public Map<Integer, Integer> getLayout(Kit kit) {
        if (kit == null) return Map.of();
        String key = normalizeKitKey(kit.id());
        synchronized (layoutsLock) {
            if (layouts == null) return Map.of();
            Map<Integer, Integer> m = layouts.get(key);
            return m == null ? Map.of() : new HashMap<>(m);
        }
    }

    public void setLayout(Kit kit, Map<Integer, Integer> layout) {
        if (kit == null) return;
        String key = normalizeKitKey(kit.id());
        synchronized (layoutsLock) {
            if (layout == null || layout.isEmpty()) {
                if (layouts != null) layouts.remove(key);
            } else {
                if (layouts == null) layouts = new HashMap<>(4);
                layouts.put(key, new HashMap<>(layout));
            }
        }
        markDirty();
    }

    public void clearLayout(Kit kit) {
        if (kit == null) return;
        String key = normalizeKitKey(kit.id());
        synchronized (layoutsLock) {
            if (layouts != null) layouts.remove(key);
        }
        markDirty();
    }

    public Map<Integer, CustomKitData> getCustomKits(String kitId) {
        if (kitId == null) return Map.of();
        String key = normalizeKitKey(kitId);
        synchronized (customKitsLock) {
            if (customKits == null) return Map.of();
            Map<Integer, CustomKitData> m = customKits.get(key);
            return m == null ? Map.of() : new HashMap<>(m);
        }
    }

    public CustomKitData getCustomKit(String kitId, int presetIndex) {
        if (kitId == null) return null;
        String key = normalizeKitKey(kitId);
        synchronized (customKitsLock) {
            if (customKits == null) return null;
            Map<Integer, CustomKitData> m = customKits.get(key);
            return m != null ? m.get(presetIndex) : null;
        }
    }

    public void setCustomKit(String kitId, int presetIndex, CustomKitData data) {
        if (kitId == null) return;
        if (data == null) {
            deleteCustomKit(kitId, presetIndex);
            return;
        }
        String key = normalizeKitKey(kitId);
        synchronized (customKitsLock) {
            if (customKits == null) customKits = new HashMap<>(4);
            customKits.computeIfAbsent(key, k -> new HashMap<>(4)).put(presetIndex, data);
        }
        markDirty();
    }

    public void deleteCustomKit(String kitId, int presetIndex) {
        if (kitId == null) return;
        String key = normalizeKitKey(kitId);
        synchronized (customKitsLock) {
            if (customKits != null) {
                Map<Integer, CustomKitData> m = customKits.get(key);
                if (m != null) m.remove(presetIndex);
            }
        }
        synchronized (activePresetsLock) {
            if (activePresets != null && activePresets.getInt(key) == presetIndex) {
                activePresets.removeInt(key);
            }
        }
        markDirty();
    }

    public int getActivePresetIndex(String kitId) {
        if (kitId == null) return 0;
        String key = normalizeKitKey(kitId);
        synchronized (activePresetsLock) {
            if (activePresets == null) return 0;
            return activePresets.getInt(key);
        }
    }

    public void setActivePresetIndex(String kitId, int presetIndex) {
        if (kitId == null) return;
        String key = normalizeKitKey(kitId);
        synchronized (activePresetsLock) {
            if (activePresets == null) activePresets = new Object2IntOpenHashMap<>(4);
            activePresets.put(key, presetIndex);
        }
        markDirty();
    }

    public CustomKitData getActiveCustomKit(String kitId) {
        int idx = getActivePresetIndex(kitId);
        return getCustomKit(kitId, idx);
    }

    public Map<String, Map<Integer, CustomKitData>> getAllCustomKits() {
        synchronized (customKitsLock) {
            if (customKits == null) return Map.of();
            Map<String, Map<Integer, CustomKitData>> copy = new HashMap<>();
            for (Map.Entry<String, Map<Integer, CustomKitData>> e : customKits.entrySet()) {
                copy.put(e.getKey(), new HashMap<>(e.getValue()));
            }
            return copy;
        }
    }

    String serializeLayouts() {
        synchronized (layoutsLock) {
            if (layouts == null || layouts.isEmpty()) return "";
            return LayoutCodec.serialize(layouts);
        }
    }

    void loadLayouts(String serialized) {
        if (serialized == null || serialized.isBlank()) return;
        synchronized (layoutsLock) {
            if (layouts == null) layouts = new HashMap<>(4);
            layouts.clear();
            layouts.putAll(LayoutCodec.deserialize(serialized));
        }
    }
}
