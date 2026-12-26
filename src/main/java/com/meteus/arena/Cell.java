package com.meteus.arena;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.List;

public final class Cell {

    /** Lightweight positional record. Pure data, no Bukkit API — safe to build on any thread. */
    public record BlockChange(int x, int y, int z, Material material) {}

    /** Cell lifecycle for the async prebuild pool. */
    public enum BuildState {
        /** Created but chunks not loaded and not building yet. */
        PENDING,
        /** Chunks are being loaded asynchronously. */
        CHUNK_LOADING,
        /** Chunks are loaded; build plan is generated; per-tick builder is applying blocks. */
        BUILDING,
        /** All blocks placed; safe to teleport players here. */
        READY
    }

    private final int index;
    private final World world;
    private final int centerX;
    private final int centerZ;
    /** Kit ID owning this cell. Null if unassigned. */
    private volatile String ownerKitId;
    private int floorY;
    private int floorThickness = 3;
    private final int bedrockY;
    private final int ceilingY;
    /**
     * 보이드 월드에서는 내부가 이미 전부 공기이므로 "내부 공기 청소" 블록 변경을
     * 생성할 필요가 없다. (반경 100 셀 기준 약 70만 개의 불필요한 BlockChange/메모리 절약)
     */
    private final boolean clearInteriorOnBuild;
    private int radius;
    private boolean barrierEnabled = true;
    private boolean isCircle = false;
    private boolean underwater = false;
    private Location spawn1;
    private Location spawn2;
    private final BlockRollback rollback = new BlockRollback();

    private volatile boolean built;
    private volatile boolean occupied;
    private volatile boolean forceLoaded;
    private int[] forcedChunkBounds;
    private volatile boolean clearInteriorOnce;
    /**
     * True if the configuration was changed and requires geometry rebuild.
     * Cleared when a new build plan matching the updated config is set.
     */
    private volatile boolean needsRebuild;
    /** 마지막으로 실제 완성된 지오메트리 — 설정 변경 시 옛 블록을 AIR로 청소하기 위해 보관. */
    private int builtRadius = -1;
    private int builtFloorY;
    private int builtFloorThickness;
    private boolean builtCircle;
    private boolean builtBarrier;
    private boolean builtUnderwater;
    private boolean hasBuiltGeometry;

    /** 비동기 청크 로드 요청 번호 — 늦게 끝난 이전 요청이 최신 빌드를 덮어쓰지 않도록 한다. */
    private final java.util.concurrent.atomic.AtomicInteger buildToken = new java.util.concurrent.atomic.AtomicInteger();

    // Build state
    private volatile BuildState buildState = BuildState.PENDING;
    // The current build plan. Generated on demand when the cell transitions to BUILDING.
    // Storing it avoids re-running the platform/wall math on every tick.
    private volatile List<BlockChange> buildPlan;
    // Index of the next block to place in buildPlan. Volatile + synchronized externally.
    private int buildProgress;
    private int buildTotal;

    // ------------------------------------------------------------------
    // 스트리밍 빌드 (운영 경로)
    //
    // 예전에는 셀마다 List<BlockChange> 를 통째로 만들어 두었다. 반경 100 셀 하나가 약 25만 개,
    // 동시에 25개 셀을 부트 프리빌드하면 BlockChange 객체만 640만 개(약 230MB)가 힙에 동시에
    // 존재해 GC 스파이크/힙 압박의 주원인이었다. 지오메트리는 좌표 계산만으로 결정되므로,
    // 16x16 청크 하나 분량만 담는 원시 int 버퍼를 재사용하며 그때그때 생성하도록 바꿨다.
    // (셀당 상주 메모리: 25만 객체 → 청크 버퍼 1개, 결과 블록/순서는 기존과 완전히 동일)
    //
    // packed int = (재료 인덱스 << 17) | (y << 8) | ((z & 15) << 4) | (x & 15)
    // ------------------------------------------------------------------
    private static final int STREAM_TAG_PLATFORM = 0;
    private static final int STREAM_TAG_FLOOR = 1;
    private static final int STREAM_TAG_WALL = 2;
    private static final int STREAM_TAG_AIR = 3;
    private static final int PHASE_NONE = 0;
    private static final int PHASE_CLEANUP = 1;
    private static final int PHASE_BUILD = 2;
    private static final int[] EMPTY_BATCH = new int[0];

    /** 격리 셀 벽/천장 규격 (generateBuildPlan 과 스트리밍 빌드가 공유). */
    static final int WALL_THICKNESS = 1;
    static final int WALL_HEIGHT = 18;

    private int[] streamBatch = new int[0];
    private int streamBatchSize;
    private int streamBatchPending;
    private int streamBatchBase;
    private int streamBatchChunkX;
    private int streamBatchChunkZ;
    private int streamCursorChunkX;
    private int streamCursorChunkZ;
    private int streamMinChunkX;
    private int streamMaxChunkX;
    private int streamMinChunkZ;
    private int streamMaxChunkZ;
    private int streamPhase = PHASE_NONE;
    private boolean streamExhausted;
    /** 현재 단계 지오메트리. */
    private int phaseRadius;
    private int phaseFloorY;
    private int phaseFloorThickness;
    private boolean phaseCircle;
    private boolean phaseBarrier;
    private boolean phaseClearInterior;
    private boolean phaseUnderwater;
    private final Material[] phaseMaterials = new Material[4];

    public Cell(int index, World world, int centerX, int centerZ, int radius,
         int floorY, int bedrockY, int ceilingY) {
        // world == null is used by unit tests / pure-data callers: keep the previous
        // (clear-everything) behaviour there. In a void arena the interior is already air.
        this(index, world, centerX, centerZ, radius, floorY, bedrockY, ceilingY,
                world == null || (!"meteus_ffa".equalsIgnoreCase(world.getName()) && !(world.getGenerator() instanceof VoidArenaGenerator)));
    }

    /** Public for tests/benchmarks: allows forcing or suppressing the interior AIR clear pass. */
    public Cell(int index, World world, int centerX, int centerZ, int radius,
         int floorY, int bedrockY, int ceilingY, boolean clearInteriorOnBuild) {
        this.index = index;
        this.world = world;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.floorY = floorY;
        this.bedrockY = bedrockY;
        this.ceilingY = ceilingY;
        this.clearInteriorOnBuild = clearInteriorOnBuild;
        updateConfig(radius, true, false, floorY, 3);
    }

    public String ownerKitId() { return ownerKitId; }
    public void setOwnerKitId(String kitId) { this.ownerKitId = kitId; }

    public void updateConfig(int newRadius, boolean barrierEnabled, boolean isCircle,
                             int newFloorY, int newFloorThickness) {
        updateConfig(newRadius, barrierEnabled, isCircle, newFloorY, newFloorThickness, false);
    }

    public void updateConfig(int newRadius, boolean barrierEnabled, boolean isCircle,
                             int newFloorY, int newFloorThickness, boolean underwater) {
        boolean changed = this.radius != newRadius
                || this.barrierEnabled != barrierEnabled
                || this.isCircle != isCircle
                || this.floorY != newFloorY
                || this.floorThickness != newFloorThickness
                || this.underwater != underwater;
        this.radius = newRadius;
        this.barrierEnabled = barrierEnabled;
        this.isCircle = isCircle;
        this.floorY = newFloorY;
        this.floorThickness = newFloorThickness;
        this.underwater = underwater;
        if (underwater) {
            int height = underwaterHeight(newRadius, newFloorY, ceilingY);
            double spawnY = newFloorY + 1 + (height / 2.0) - 1.0;
            int spawnOffset = Math.max(2, Math.min(newRadius - 2, 12));
            this.spawn1 = new Location(world, centerX, spawnY, centerZ - spawnOffset, 0f, 0f);
            this.spawn2 = new Location(world, centerX, spawnY, centerZ + spawnOffset, 180f, 0f);
        } else {
            int spawnOffset = Math.max(2, Math.min(newRadius - 2, 10));
            this.spawn1 = new Location(world, centerX + 0.5, floorY + 1, centerZ - spawnOffset + 0.5, 0f, 0f);
            this.spawn2 = new Location(world, centerX + 0.5, floorY + 1, centerZ + spawnOffset + 0.5, 180f, 0f);
        }
        // Config changed → the currently cached build plan is invalid; reset to PENDING so the
        // pool's next acquire/replenish regenerates it. In-flight builds complete on the old plan.
        this.buildPlan = null;
        this.buildProgress = 0;
        // 진행 중이던 스트리밍 빌드도 무효화한다(다음 빌드가 새 설정으로 처음부터 시작).
        this.streamPhase = PHASE_NONE;
        this.streamExhausted = false;
        this.streamBatchSize = 0;
        this.streamBatchPending = 0;
        this.streamBatchBase = 0;
        // 설정이 실제로 바뀐 경우에만 stale 표시 (동일 설정 재적용 시 불필요한 재빌드 방지).
        if (changed) {
            this.needsRebuild = true;
        }
    }

    public boolean isBarrierEnabled() { return barrierEnabled; }
    public boolean isCircle() { return isCircle; }
    public boolean isUnderwater() { return underwater; }

    /** 수중 셀 내부 물 높이 (radius=25 → 정확히 50블록, 월드 상한 초과 방지). */
    public static int underwaterHeight(int radius, int floorY, int ceilingY) {
        int maxBlockY = Math.min(ceilingY - 1, 319);
        int maxAvail = Math.max(1, maxBlockY - 1 - floorY);
        return Math.min(maxAvail, Math.max(1, radius * 2));
    }

    public int index() { return index; }
    public World world() { return world; }
    public Location spawn1() { return spawn1.clone(); }
    public Location spawn2() { return spawn2.clone(); }
    public BlockRollback rollback() { return rollback; }

    public boolean isBuilt() { return built; }
    void markBuilt() { this.built = true; }

    public boolean isOccupied() { return occupied; }
    void setOccupied(boolean occupied) { this.occupied = occupied; }

    public boolean isForceLoaded() { return forceLoaded; }
    public void setForceLoaded(boolean forceLoaded) { this.forceLoaded = forceLoaded; }

    public int[] forcedChunkBounds() { return forcedChunkBounds; }
    public void setForcedChunkBounds(int[] bounds) { this.forcedChunkBounds = bounds; }

    public void setClearInteriorOnce(boolean clearInteriorOnce) { this.clearInteriorOnce = clearInteriorOnce; }

    public void setPriorGeometry(int radius, int floorY, int floorThickness, boolean circle, boolean barrier) {
        setPriorGeometry(radius, floorY, floorThickness, circle, barrier, false);
    }

    public void setPriorGeometry(int radius, int floorY, int floorThickness, boolean circle, boolean barrier, boolean underwater) {
        this.builtRadius = radius;
        this.builtFloorY = floorY;
        this.builtFloorThickness = floorThickness;
        this.builtCircle = circle;
        this.builtBarrier = barrier;
        this.builtUnderwater = underwater;
        this.hasBuiltGeometry = true;
    }

    public int centerX() { return centerX; }
    public int centerZ() { return centerZ; }
    public int radius() { return radius; }
    /** 격리셀 바닥 Y. */
    public int floorY() { return floorY; }
    int floorThickness() { return floorThickness; }
    int bedrockY() { return bedrockY; }
    int ceilingY() { return ceilingY; }

    public boolean contains(int x, int y, int z) {
        int dx = x - centerX;
        int dz = z - centerZ;
        if (underwater) {
            int maxY = floorY + underwaterHeight(radius, floorY, ceilingY);
            if (y <= floorY || y > maxY) return false;
            if (isCircle) {
                double r = radius + 0.5;
                return (dx * dx + dz * dz) <= r * r;
            }
            return dx >= -radius && dx < radius && dz >= -radius && dz < radius;
        }
        if (y <= bedrockY || y >= ceilingY) return false;
        if (isCircle) {
            // 플랫폼/배리어 생성과 동일한 (radius + 0.5) 기준을 써야 가장자리 블록이
            // 셀 밖으로 오판되어 파괴 불가/롤백 누락되는 일이 없다.
            double r = radius + 0.5;
            return (dx * dx + dz * dz) <= r * r;
        } else {
            return Math.abs(dx) <= radius && Math.abs(dz) <= radius;
        }
    }

    public boolean contains(Location loc) {
        return loc.getWorld() == world && contains(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
    }

    // ---- Async build state ----

    /** 새 빌드(청크 로드) 요청을 시작하고 그 번호를 돌려준다. 이전 요청은 무효가 된다. */
    public int nextBuildToken() { return buildToken.incrementAndGet(); }
    public boolean isCurrentBuildToken(int token) { return buildToken.get() == token; }

    public BuildState buildState() { return buildState; }
    public void setBuildState(BuildState state) { this.buildState = state; }
    public boolean isReady() { return buildState == BuildState.READY; }

    /**
     * 점유 중인 셀의 설정 변경을 "지금 적용하지 않고" 예약만 한다.
     * 진행 중인 전투의 블록을 건드리지 않고, 전투 종료 후 acquireCell 의 needsRebuild 경로가
     * 새 설정으로 updateConfig + rebuild 를 수행한다.
     */
    public void requestRebuild() { this.needsRebuild = true; }

    /**
     * Generates the block-change plan for this cell's current geometry configuration.
     * Pure data calculations, safe to call from any thread.
     *
     * <p>The plan is emitted in chunk-major order (all blocks of one chunk together).
     * This lets {@link #pollNextChunkBatch(int, int[])} group work without a full
     * O(n log n) sort of up to ~1M records on the server thread (the old implementation
     * sorted every plan and cost 100+ ms per radius-100 cell).
     */
    public List<BlockChange> generateBuildPlan() {
        List<BlockChange> plan;
        Material buildPlatform = underwater ? Material.AIR : Material.DIRT;
        Material buildFloor = underwater ? Material.BARRIER : Material.GRASS_BLOCK;
        Material buildInterior = underwater ? Material.WATER : Material.AIR;
        // 보이드 월드에서 설정(반경/모양/바닥/배리어/수중)이 바뀌면 마지막으로 완성된 옛
        // 지오메트리를 AIR로 청소해야 줄어든 반경 밖의 옛 벽/바닥/물이 남지 않는다.
        if (hasBuiltGeometry && builtRadius > 0 && !clearInteriorOnBuild) {
            plan = generatePlan(builtRadius, builtFloorY, builtFloorThickness, builtCircle, builtBarrier,
                    false, builtUnderwater, Material.AIR, Material.AIR, Material.AIR, Material.AIR);
            plan.addAll(generatePlan(radius, floorY, floorThickness, isCircle, barrierEnabled,
                    clearInteriorOnBuild && floorY < 80, underwater, buildPlatform, buildFloor, Material.BARRIER, buildInterior));
        } else {
            plan = generatePlan(radius, floorY, floorThickness, isCircle, barrierEnabled,
                    clearInteriorOnBuild && floorY < 80, underwater, buildPlatform, buildFloor, Material.BARRIER, buildInterior);
        }
        return plan;
    }

    /**
     * Chunk-major 지오메트리 plan 생성. material 인자를 AIR로 넘기면 청소 plan이 된다.
     */
    private List<BlockChange> generatePlan(int radius, int floorY, int floorThickness,
                                           boolean isCircle, boolean barrierEnabled, boolean clearInterior,
                                           boolean underwater,
                                           Material platformMat, Material floorMat, Material wallMat, Material interiorMat) {
        final int maxBlockY = Math.min(ceilingY - 1, 319);
        final int ceilY = underwater
                ? floorY + underwaterHeight(radius, floorY, ceilingY)
                : Math.min(maxBlockY - 1, floorY + WALL_HEIGHT);
        final int topCeilingY = ceilY + 1;
        final int platformBottomY = Math.max(bedrockY, floorY - floorThickness);
        final boolean barrier = barrierEnabled;
        final int outer = radius + WALL_THICKNESS;
        final double circleR2 = (radius + 0.5) * (radius + 0.5);
        final double circleOuterR2 = (radius + WALL_THICKNESS + 0.5) * (radius + WALL_THICKNESS + 0.5);

        List<BlockChange> plan = new ArrayList<>(65536);

        int minChunkX = (centerX - outer) >> 4;
        int maxChunkX = (centerX + outer) >> 4;
        int minChunkZ = (centerZ - outer) >> 4;
        int maxChunkZ = (centerZ + outer) >> 4;

        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            int startX = Math.max(centerX - outer, chunkX << 4);
            int endX = Math.min(centerX + outer, (chunkX << 4) + 15);
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                int startZ = Math.max(centerZ - outer, chunkZ << 4);
                int endZ = Math.min(centerZ + outer, (chunkZ << 4) + 15);
                for (int z = startZ; z <= endZ; z++) {
                    int dz = z - centerZ;
                    int adz = Math.abs(dz);
                    int platformDx = -1;
                    int innerDx = 0;
                    int outerDx = -1;
                    if (isCircle) {
                        if (adz <= radius) {
                            platformDx = (int) Math.sqrt(circleR2 - (double) dz * dz);
                        }
                        double outerDx2 = circleOuterR2 - (double) dz * dz;
                        if (outerDx2 >= 0) {
                            outerDx = (int) Math.sqrt(outerDx2);
                            double innerDx2 = circleR2 - (double) dz * dz;
                            innerDx = innerDx2 > 0 ? (int) Math.sqrt(innerDx2) : 0;
                        }
                    }
                    for (int x = startX; x <= endX; x++) {
                        int dx = x - centerX;
                        int adx = Math.abs(dx);
                        boolean inside;
                        boolean outside;
                        boolean wallColumn;
                        boolean ceilingColumn;
                        if (isCircle) {
                            inside = platformDx >= 0 && adx <= platformDx;
                            outside = outerDx >= 0 && adx <= outerDx;
                            wallColumn = barrier && outerDx >= 0 && adx > innerDx && adx <= outerDx;
                            ceilingColumn = barrier && outside;
                        } else if (underwater) {
                            inside = dx >= -radius && dx < radius && dz >= -radius && dz < radius;
                            outside = dx >= -outer && dx < outer && dz >= -outer && dz < outer;
                            wallColumn = barrier && outside && !inside;
                            ceilingColumn = barrier && outside;
                        } else {
                            inside = adx <= radius && adz <= radius;
                            outside = adx <= outer && adz <= outer;
                            wallColumn = barrier && outside && (adx > radius || adz > radius);
                            ceilingColumn = barrier && outside;
                        }
                        if (underwater) {
                            if (barrier ? outside : inside) {
                                plan.add(new BlockChange(x, floorY, z, floorMat));
                            }
                            if (inside) {
                                for (int y = floorY + 1; y <= ceilY; y++) {
                                    plan.add(new BlockChange(x, y, z, interiorMat));
                                }
                            }
                        } else if (inside) {
                            for (int y = platformBottomY; y < floorY; y++) {
                                plan.add(new BlockChange(x, y, z, platformMat));
                            }
                            plan.add(new BlockChange(x, floorY, z, floorMat));
                            if (clearInterior) {
                                for (int y = floorY + 1; y <= ceilY; y++) {
                                    plan.add(new BlockChange(x, y, z, interiorMat));
                                }
                            }
                        }
                        if (wallColumn) {
                            for (int y = floorY + 1; y <= ceilY; y++) {
                                plan.add(new BlockChange(x, y, z, wallMat));
                            }
                        }
                        if (ceilingColumn) {
                            plan.add(new BlockChange(x, topCeilingY, z, wallMat));
                        }
                    }
                }
            }
        }
        return plan;
    }

    public void setBuildPlan(List<BlockChange> plan) {
        this.buildPlan = plan;
        this.buildProgress = 0;
        this.buildTotal = (plan != null) ? plan.size() : 0;
        // 새 plan은 현재 config 기준으로 생성됐으므로 stale 표시 해제.
        this.needsRebuild = false;
    }

    /**
     * 빌드가 완료되었을 때 호출되어 대용량 빌드 상태(레거시 plan / 청크 버퍼)를 즉시 해제합니다.
     */
    public synchronized void onBuildComplete() {
        if (this.buildPlan != null) {
            this.buildTotal = this.buildPlan.size();
            this.buildPlan = null;
        }
        // 청크 버퍼(수십 KB/셀)와 스트리밍 커서를 반납한다.
        this.streamPhase = PHASE_NONE;
        this.streamExhausted = false;
        this.streamBatch = EMPTY_BATCH;
        this.streamBatchSize = 0;
        this.streamBatchPending = 0;
        this.streamBatchBase = 0;
        this.buildState = BuildState.READY;
        this.built = true;
        // 다음 리빌드에서 청소할 "실제 완성된" 지오메트리를 기록한다.
        this.builtRadius = this.radius;
        this.builtFloorY = this.floorY;
        this.builtFloorThickness = this.floorThickness;
        this.builtCircle = this.isCircle;
        this.builtBarrier = this.barrierEnabled;
        this.builtUnderwater = this.underwater;
        this.hasBuiltGeometry = true;
        this.clearInteriorOnce = false;
    }

    /** config는 바뀌었지만 지오메트리는 아직 옛 설정인지 여부. */
    public boolean needsRebuild() { return needsRebuild; }

    public boolean hasBuiltGeometry() { return hasBuiltGeometry; }

    /**
     * 단일 청크에 속한 블록 변경 배치를 꺼낸다.
     * Paper 메인 스레드 동기 빌더에서 호출된다.
     */
    public synchronized List<BlockChange> pollNextChunkBatch(int maxBlocks, int[] outChunkCoords) {
        List<BlockChange> plan = this.buildPlan;
        if (plan == null) return null;
        int total = plan.size();
        int idx = buildProgress;
        if (idx >= total) return null;

        BlockChange first = plan.get(idx);
        int targetCx = first.x() >> 4;
        int targetCz = first.z() >> 4;
        outChunkCoords[0] = targetCx;
        outChunkCoords[1] = targetCz;

        int end = idx;
        while (end < total && (end - idx) < maxBlocks) {
            BlockChange bc = plan.get(end);
            if ((bc.x() >> 4) != targetCx || (bc.z() >> 4) != targetCz) {
                break;
            }
            end++;
        }

        List<BlockChange> batch = plan.subList(idx, end);
        buildProgress = end;
        return batch;
    }

    public int buildProgress() { return buildProgress; }
    public int buildTotal() { return buildPlan == null ? buildTotal : buildPlan.size(); }

    // ------------------------------------------------------------------
    // 스트리밍 빌드 API (운영 경로)
    // ------------------------------------------------------------------

    /**
     * 스트리밍 빌드를 시작하고 전체 블록 수(옛 지오메트리 청소 + 신규)를 반환한다.
     * 대용량 plan 리스트를 만들지 않으므로 셀당 상주 메모리가 사실상 0에 가깝다.
     *
     * <p>Paper 메인 스레드에서 호출한다.</p>
     */
    public synchronized int startBuildStream() {
        // 옛 지오메트리 청소는 월드 종류와 무관하게 필요하다(비-보이드 월드에 남은 옛 벽/바닥이 대표적).
        boolean cleanupPhase = hasBuiltGeometry && builtRadius > 0;
        boolean clearInterior = (clearInteriorOnBuild || clearInteriorOnce) && floorY < 80;
        this.buildPlan = null;
        this.buildProgress = 0;
        this.streamExhausted = false;

        int total = 0;
        if (cleanupPhase) {
            total += countPlan(builtRadius, builtFloorY, builtFloorThickness, builtCircle, builtBarrier, false, builtUnderwater);
        }
        total += countPlan(radius, floorY, floorThickness, isCircle, barrierEnabled, clearInterior, underwater);
        this.buildTotal = total;
        this.needsRebuild = false;

        // 한 청크에 담길 수 있는 최대 블록 수만큼만 버퍼를 잡는다(셀 1개 = 수십 KB).
        int wallH = underwater ? underwaterHeight(radius, floorY, ceilingY) : WALL_HEIGHT;
        int perColumn = underwater
                ? (wallH + 2)
                : ((floorThickness + 2) + (clearInterior ? WALL_HEIGHT : 0) + WALL_HEIGHT + 1);
        if (cleanupPhase && builtUnderwater) {
            perColumn = Math.max(perColumn, underwaterHeight(builtRadius, builtFloorY, ceilingY) + 2);
        }
        int needed = Math.max(1024, 256 * Math.max(1, perColumn));
        if (streamBatch.length < needed) {
            streamBatch = new int[needed];
        }

        if (cleanupPhase) {
            beginPhase(PHASE_CLEANUP, builtRadius, builtFloorY, builtFloorThickness, builtCircle, builtBarrier,
                    false, builtUnderwater, Material.AIR, Material.AIR, Material.AIR, Material.AIR);
        } else {
            beginPhase(PHASE_BUILD, radius, floorY, floorThickness, isCircle, barrierEnabled, clearInterior, underwater,
                    underwater ? Material.AIR : Material.DIRT,
                    underwater ? Material.BARRIER : Material.GRASS_BLOCK,
                    Material.BARRIER,
                    underwater ? Material.WATER : Material.AIR);
        }
        return total;
    }

    private void beginPhase(int phase, int phaseRadius, int phaseFloorY, int phaseFloorThickness,
                            boolean circle, boolean barrier, boolean clearInterior, boolean underwater,
                            Material platformMat, Material floorMat, Material wallMat, Material interiorMat) {
        this.streamPhase = phase;
        this.phaseRadius = phaseRadius;
        this.phaseFloorY = phaseFloorY;
        this.phaseFloorThickness = phaseFloorThickness;
        this.phaseCircle = circle;
        this.phaseBarrier = barrier;
        this.phaseClearInterior = clearInterior;
        this.phaseUnderwater = underwater;
        this.phaseMaterials[STREAM_TAG_PLATFORM] = platformMat;
        this.phaseMaterials[STREAM_TAG_FLOOR] = floorMat;
        this.phaseMaterials[STREAM_TAG_WALL] = wallMat;
        this.phaseMaterials[STREAM_TAG_AIR] = interiorMat;

        int outer = phaseRadius + WALL_THICKNESS;
        this.streamMinChunkX = (centerX - outer) >> 4;
        this.streamMaxChunkX = (centerX + outer) >> 4;
        this.streamMinChunkZ = (centerZ - outer) >> 4;
        this.streamMaxChunkZ = (centerZ + outer) >> 4;
        this.streamCursorChunkX = streamMinChunkX;
        this.streamCursorChunkZ = streamMinChunkZ;
        this.streamBatchSize = 0;
        this.streamBatchPending = 0;
        this.streamBatchBase = 0;
    }

    /**
     * 다음 배치(한 청크 분량, 최대 {@code maxBlocks}개)를 만들어 준다.
     * Paper 메인 스레드 동기 빌더에서만 호출된다.
     *
     * <p>커서는 <b>적용 확정({@link #commitBuildBatch()}) 전에는 움직이지 않는다.</b>
     * 청크 로드/블록 적용이 실패하면 같은 배치가 다음 호출에서 그대로 다시 나오므로
     * 블록이 영구히 누락된 채 셀이 READY 로 넘어가는 일이 없다.</p>
     *
     * @return 배치 크기. 0 이면 더 이상 적용할 블록이 없다(완료 또는 미시작).
     */
    public synchronized int pollBuildBatch(int maxBlocks, int[] outChunkCoords) {
        int n;
        if (streamBatchPending > 0) {
            // 지난 배치가 확정되지 않았다 → 같은 구간을 다시 내준다(멱등 적용).
            n = Math.min(maxBlocks, streamBatchPending);
        } else {
            if (streamPhase == PHASE_NONE || streamBatch.length == 0) return 0;
            if (streamBatchBase >= streamBatchSize && !generateBatch()) return 0;
            n = Math.min(maxBlocks, streamBatchSize - streamBatchBase);
        }
        if (n <= 0) return 0;
        outChunkCoords[0] = streamBatchChunkX;
        outChunkCoords[1] = streamBatchChunkZ;
        streamBatchPending = n;
        return n;
    }

    /** 마지막 {@link #pollBuildBatch} 배치의 i번째 packed 블록. */
    public int buildBatchValue(int i) { return streamBatch[streamBatchBase + i]; }

    /** packed 블록의 재료(현재 단계 기준). */
    public Material buildBatchMaterial(int packed) { return phaseMaterials[packed >>> 20]; }

    /** 마지막 배치를 월드에 모두 적용한 뒤 호출한다. 커서와 진행도가 여기서만 전진한다. */
    public synchronized void commitBuildBatch() {
        if (streamBatchPending <= 0) return;
        streamBatchBase += streamBatchPending;
        buildProgress += streamBatchPending;
        streamBatchPending = 0;
    }

    public synchronized boolean isBuildComplete() {
        if (streamPhase != PHASE_NONE || streamBatch.length > 0) {
            return streamExhausted && streamBatchPending == 0 && streamBatchBase >= streamBatchSize;
        }
        List<BlockChange> plan = this.buildPlan;
        return plan != null && buildProgress >= plan.size();
    }

    /** 다음 청크 배치를 만든다. 모든 단계가 끝났으면 false. */
    private boolean generateBatch() {
        while (streamPhase != PHASE_NONE) {
            if (streamCursorChunkX > streamMaxChunkX) {
                if (!advancePhase()) {
                    streamExhausted = true;
                    return false;
                }
                continue;
            }
            int cx = streamCursorChunkX;
            int cz = streamCursorChunkZ;
            streamBatchSize = 0;
            streamBatchPending = 0;
            streamBatchBase = 0;
            emitChunk(cx, cz);
            if (++streamCursorChunkZ > streamMaxChunkZ) {
                streamCursorChunkZ = streamMinChunkZ;
                streamCursorChunkX++;
            }
            if (streamBatchSize > 0) {
                streamBatchChunkX = cx;
                streamBatchChunkZ = cz;
                return true;
            }
        }
        streamExhausted = true;
        return false;
    }

    /** 청소 단계 → 빌드 단계로 넘어간다. 더 남은 단계가 없으면 false. */
    private boolean advancePhase() {
        if (streamPhase == PHASE_CLEANUP) {
            boolean clearInterior = (clearInteriorOnBuild || clearInteriorOnce) && floorY < 80;
            beginPhase(PHASE_BUILD, radius, floorY, floorThickness, isCircle, barrierEnabled, clearInterior, underwater,
                    underwater ? Material.AIR : Material.DIRT,
                    underwater ? Material.BARRIER : Material.GRASS_BLOCK,
                    Material.BARRIER,
                    underwater ? Material.WATER : Material.AIR);
            return true;
        }
        streamPhase = PHASE_NONE;
        return false;
    }

    /**
     * 한 청크 분량의 블록 변경을 {@code streamBatch} 에 채운다.
     * 블록 순서는 {@link #generateBuildPlan()} 과 완전히 동일하다(청크 내부: z → x → y).
     */
    private void emitChunk(int chunkX, int chunkZ) {
        final int outer = phaseRadius + WALL_THICKNESS;
        final int maxBlockY = Math.min(ceilingY - 1, 319);
        final boolean water = phaseUnderwater;
        final int ceilY = water
                ? phaseFloorY + underwaterHeight(phaseRadius, phaseFloorY, ceilingY)
                : Math.min(maxBlockY - 1, phaseFloorY + WALL_HEIGHT);
        final int topCeilingY = ceilY + 1;
        final int platformBottomY = Math.max(bedrockY, phaseFloorY - phaseFloorThickness);
        final double circleR2 = (phaseRadius + 0.5) * (phaseRadius + 0.5);
        final double circleOuterR2 = (phaseRadius + WALL_THICKNESS + 0.5) * (phaseRadius + WALL_THICKNESS + 0.5);
        final boolean circle = phaseCircle;
        final boolean barrier = phaseBarrier;

        int startX = Math.max(centerX - outer, chunkX << 4);
        int endX = Math.min(centerX + outer, (chunkX << 4) + 15);
        int startZ = Math.max(centerZ - outer, chunkZ << 4);
        int endZ = Math.min(centerZ + outer, (chunkZ << 4) + 15);

        for (int z = startZ; z <= endZ; z++) {
            int dz = z - centerZ;
            int adz = Math.abs(dz);
            int platformDx = -1;
            int innerDx = 0;
            int outerDx = -1;
            if (circle) {
                if (adz <= phaseRadius) {
                    platformDx = (int) Math.sqrt(circleR2 - (double) dz * dz);
                }
                double outerDx2 = circleOuterR2 - (double) dz * dz;
                if (outerDx2 >= 0) {
                    outerDx = (int) Math.sqrt(outerDx2);
                    double innerDx2 = circleR2 - (double) dz * dz;
                    innerDx = innerDx2 > 0 ? (int) Math.sqrt(innerDx2) : 0;
                }
            }
            for (int x = startX; x <= endX; x++) {
                int dx = x - centerX;
                int adx = Math.abs(dx);
                boolean inside;
                boolean outside;
                boolean wallColumn;
                boolean ceilingColumn;
                if (circle) {
                    inside = platformDx >= 0 && adx <= platformDx;
                    outside = outerDx >= 0 && adx <= outerDx;
                    wallColumn = barrier && outerDx >= 0 && adx > innerDx && adx <= outerDx;
                    ceilingColumn = barrier && outside;
                } else if (water) {
                    inside = dx >= -phaseRadius && dx < phaseRadius && dz >= -phaseRadius && dz < phaseRadius;
                    outside = dx >= -outer && dx < outer && dz >= -outer && dz < outer;
                    wallColumn = barrier && outside && !inside;
                    ceilingColumn = barrier && outside;
                } else {
                    inside = adx <= phaseRadius && adz <= phaseRadius;
                    outside = adx <= outer && adz <= outer;
                    wallColumn = barrier && outside && (adx > phaseRadius || adz > phaseRadius);
                    ceilingColumn = barrier && outside;
                }
                if (water) {
                    if (barrier ? outside : inside) {
                        push(STREAM_TAG_FLOOR, x, phaseFloorY, z);
                    }
                    if (inside) {
                        for (int y = phaseFloorY + 1; y <= ceilY; y++) {
                            push(STREAM_TAG_AIR, x, y, z);
                        }
                    }
                } else if (inside) {
                    for (int y = platformBottomY; y < phaseFloorY; y++) {
                        push(STREAM_TAG_PLATFORM, x, y, z);
                    }
                    push(STREAM_TAG_FLOOR, x, phaseFloorY, z);
                    if (phaseClearInterior) {
                        for (int y = phaseFloorY + 1; y <= ceilY; y++) {
                            push(STREAM_TAG_AIR, x, y, z);
                        }
                    }
                }
                if (wallColumn) {
                    for (int y = phaseFloorY + 1; y <= ceilY; y++) {
                        push(STREAM_TAG_WALL, x, y, z);
                    }
                }
                if (ceilingColumn) {
                    push(STREAM_TAG_WALL, x, topCeilingY, z);
                }
            }
        }
    }

    private void push(int tag, int x, int y, int z) {
        if (streamBatchSize == streamBatch.length) {
            streamBatch = java.util.Arrays.copyOf(streamBatch, Math.max(1024, streamBatch.length << 1));
        }
        streamBatch[streamBatchSize++] = (tag << 20) | ((y + 1024) << 8) | ((z & 15) << 4) | (x & 15);
    }

    /**
     * {@link #emitChunk} 와 동일한 규칙으로 블록 수만 센다(로그/ETA/예산 배분용).
     * 실제 배치 개수와의 일치는 테스트(testCellStreamMatchesBuildPlan)가 보증한다.
     */
    private int countPlan(int planRadius, int planFloorY, int planFloorThickness,
                          boolean circle, boolean barrier, boolean clearInterior, boolean water) {
        final int outer = planRadius + WALL_THICKNESS;
        final int maxBlockY = Math.min(ceilingY - 1, 319);
        final int ceilY = water
                ? planFloorY + underwaterHeight(planRadius, planFloorY, ceilingY)
                : Math.min(maxBlockY - 1, planFloorY + WALL_HEIGHT);
        final int bottomY = Math.max(bedrockY, planFloorY - planFloorThickness);
        final int dirtLayers = Math.max(0, planFloorY - bottomY);
        final int interiorLayers = (water || clearInterior) ? Math.max(0, ceilY - planFloorY) : 0;
        final int wallLayers = Math.max(0, ceilY - planFloorY);
        final double circleR2 = (planRadius + 0.5) * (planRadius + 0.5);
        final double circleOuterR2 = (planRadius + WALL_THICKNESS + 0.5) * (planRadius + WALL_THICKNESS + 0.5);
        final int insideCount = dirtLayers + 1 + interiorLayers;
        int count = 0;
        for (int z = centerZ - outer; z <= centerZ + outer; z++) {
            int dz = z - centerZ;
            int adz = Math.abs(dz);
            int platformDx = -1;
            int innerDx = 0;
            int outerDx = -1;
            if (circle) {
                if (adz <= planRadius) {
                    platformDx = (int) Math.sqrt(circleR2 - (double) dz * dz);
                }
                double outerDx2 = circleOuterR2 - (double) dz * dz;
                if (outerDx2 >= 0) {
                    outerDx = (int) Math.sqrt(outerDx2);
                    double innerDx2 = circleR2 - (double) dz * dz;
                    innerDx = innerDx2 > 0 ? (int) Math.sqrt(innerDx2) : 0;
                }
            }
            for (int x = centerX - outer; x <= centerX + outer; x++) {
                int dx = x - centerX;
                int adx = Math.abs(dx);
                boolean inside;
                boolean outside;
                boolean wallColumn;
                boolean ceilingColumn;
                if (circle) {
                    inside = platformDx >= 0 && adx <= platformDx;
                    outside = outerDx >= 0 && adx <= outerDx;
                    wallColumn = barrier && outerDx >= 0 && adx > innerDx && adx <= outerDx;
                    ceilingColumn = barrier && outside;
                } else if (water) {
                    inside = dx >= -planRadius && dx < planRadius && dz >= -planRadius && dz < planRadius;
                    outside = dx >= -outer && dx < outer && dz >= -outer && dz < outer;
                    wallColumn = barrier && outside && !inside;
                    ceilingColumn = barrier && outside;
                } else {
                    inside = adx <= planRadius && adz <= planRadius;
                    outside = adx <= outer && adz <= outer;
                    wallColumn = barrier && outside && (adx > planRadius || adz > planRadius);
                    ceilingColumn = barrier && outside;
                }
                if (water) {
                    if (barrier ? outside : inside) count += 1;
                    if (inside) count += interiorLayers;
                } else if (inside) {
                    count += insideCount;
                }
                if (wallColumn) count += wallLayers;
                if (ceilingColumn) count += 1;
            }
        }
        return count;
    }
}
