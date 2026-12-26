package com.meteus.arena;

import com.meteus.config.FFAConfig;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ArenaService {

    private static final int CELL_RADIUS = 100;
    private static final int CELL_ORIGIN_X = 2048;
    private static final int CELL_ORIGIN_Z = 2048;
    private static final int CELL_COLUMNS = 16;
    private static final int MAX_CELLS = CELL_COLUMNS * 16;

    /**
     * 격리 셀 풀 (Paper 전용, 메인 스레드 동기 빌드).
     * 격리가 필요한 킷이 이 풀을 공유하지 않고 킷별 풀로 나눠 쓴다.
     * - 빌드는 매 틱 budget(blocksPerTick) 안에서 분할 적용 → 스파이크 없음.
     * - 청크는 동기 로드 후 BUILDING으로 전환 → 텔레포트 시 로딩 스파이크 없음.
     * - READY 셀의 청크는 force-load 유지 → 즉시 사용 가능.
     * - 부트 시 격리 킷 전부에 대해 cellsPerIsolationKit 만큼 미리 빌드.
     */

    private final Plugin plugin;
    private final FFAConfig config;
    private final KitRegistry kitRegistry;
    /** 실제 허브/셀 빌드에 사용하는 유효 바닥 Y. */
    private int floorY;
    private final int bedrockY;
    private final int platformRadius;
    private final int cellPoolTarget;     // [구버전 호환] config: arena.cell-pool-target
    private final int cellsPerIsolationKit; // config: arena.cells-per-isolation-kit (per-kit 풀 크기)
    private final int blocksPerTick;      // config: arena.blocks-per-tick
    private final int bootPrebuildStaggerTicks; // config: arena.boot-prebuild-stagger-ticks
    private final long bootEpochMillis;   // 부트 시각 (ms). READY 완료 로그에 경과 시간 표시용.
    private volatile boolean bootPreloadAnnounced = false;
    /**
     * 전용 아레나 월드가 확보됐는지. false 면 아레나는 비활성이고,
     * 물려받은 기존 월드에는 어떤 규칙/블록도 적용하지 않는다.
     */
    private volatile boolean arenaReady = true;
    private volatile int expectedBootCells = 0; // 부트 prebuild 목표 셀 수 (announce 기준)

    private World world;
    private Location hubSpawn;
    private Location sumoCenter;
    private Location sumoSpawn1;
    private Location sumoSpawn2;
    /** 모든 격리 셀 (위치 인덱스 유지용, cellAt() O(1) 룩업 기반). */
    private final List<Cell> cells = new ArrayList<>();
    /** Lock-free O(1) 조회를 위한 셀 스냅샷 배열. */
    private volatile Cell[] cellArray = new Cell[0];
    private volatile com.meteus.game.FFAManager ffaManager;
    /**
     * 킷 ID → 해당 킷 풀의 셀 리스트. 각 풀은 cellsPerIsolationKit 만큼의 셀로 구성되며,
     * 다른 킷과 절대 공유되지 않는다. 같은 풀 안에서는 비동기 재빌드 외에는 자리만 swap.
     */
    private final Map<String, List<Cell>> kitPools = new ConcurrentHashMap<>();
    private record BuildRequest(Cell cell, String what, Runnable onLoadFailed) {}
    private final java.util.ArrayDeque<BuildRequest> pendingBuildQueue = new java.util.ArrayDeque<>();
    private final java.util.Set<Integer> queuedCellIndices = new java.util.HashSet<>();
    private int activeBuildCount = 0;
    private static final int MAX_CONCURRENT_CELL_BUILDS = 2;
    /** 청크 로드가 연속으로 실패한 셀. 성공하면 지운다. */
    private final Map<Integer, Integer> cellLoadAttempts = new ConcurrentHashMap<>();

    public ArenaService(Plugin plugin, FFAConfig config, KitRegistry kitRegistry) {
        this.plugin = plugin;
        this.config = config;
        this.kitRegistry = kitRegistry;
        this.floorY = config.surfaceY();
        // 아레나 월드는 1.18+ 표준 환경(최저 Y=-64)으로 생성되므로 고정값 사용.
        this.bedrockY = -64;
        this.platformRadius = config.platformRadius();
        this.cellPoolTarget = config.cellPoolTarget();
        this.cellsPerIsolationKit = config.cellsPerIsolationKit();
        this.blocksPerTick = config.blocksPerTick();
        this.bootPrebuildStaggerTicks = config.bootPrebuildStaggerTicks();
        this.bootEpochMillis = System.currentTimeMillis();
    }

    public void setFfaManager(com.meteus.game.FFAManager ffaManager) {
        this.ffaManager = ffaManager;
    }

    public com.meteus.game.FFAManager ffaManager() {
        return ffaManager;
    }

    public World world() { return world; }
    public Location hubSpawn() { return hubSpawn.clone(); }
    public Location sumoCenter() { return sumoCenter != null ? sumoCenter.clone() : (hubSpawn != null ? hubSpawn.clone() : null); }
    public Location sumoSpawn1() { return sumoSpawn1 != null ? sumoSpawn1.clone() : (hubSpawn != null ? hubSpawn.clone() : null); }
    public Location sumoSpawn2() { return sumoSpawn2 != null ? sumoSpawn2.clone() : (hubSpawn != null ? hubSpawn.clone() : null); }
    public int floorY() { return floorY; }
    public int bedrockY() { return bedrockY; }

    /** [디버그/명령용] 킷 ID → 해당 킷 풀의 셀 리스트. 외부 수정 방지를 위해 복사본 반환. */
    public Map<String, List<Cell>> kitPools() {
        Map<String, List<Cell>> copy = new ConcurrentHashMap<>();
        for (Map.Entry<String, List<Cell>> e : kitPools.entrySet()) {
            copy.put(e.getKey(), List.copyOf(e.getValue()));
        }
        return java.util.Collections.unmodifiableMap(copy);
    }

    public boolean isArenaWorld(World w) { return arenaReady && w != null && w.equals(world); }

    public boolean isVoidWorld(World w) {
        if (w == null) return false;
        if (world != null && w.equals(world)) return true;
        if (config != null && config.worldName() != null && w.getName().equalsIgnoreCase(config.worldName())) return true;
        return w.getGenerator() instanceof VoidArenaGenerator;
    }

    /**
     * Paper 전용 아레나 월드 생성/로드.
     * {@code onEnable} 시점에 동기 호출한다.
     */
    private World tryCreateArenaWorld() {
        String name = config.worldName();
        try {
            org.bukkit.WorldCreator creator = new org.bukkit.WorldCreator(name);
            try {
                // 생성기가 하드코딩된 기본값(1/75) 대신 실제 config 지오메트리를 쓰게 한다.
                creator.generator(new VoidArenaGenerator(this, floorY, config.platformRadius(), config.cellSpacing()));
            } catch (Throwable ignored) {}
            try {
                creator.biomeProvider(new SingleBiomeProvider(org.bukkit.block.Biome.PLAINS));
            } catch (Throwable ignored) {}
            try {
                creator.environment(org.bukkit.World.Environment.NORMAL);
            } catch (Throwable ignored) {}
            try {
                creator.generateStructures(false);
            } catch (Throwable ignored) {}
            World created = creator.createWorld();
            if (created != null) {
                plugin.getLogger().info("[Arena] 전용 아레나 월드 '" + name + "' 생성/로드 성공 (Paper).");
                return created;
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("[Arena] 전용 월드 생성 실패 '" + name + "': " + t.getMessage());
        }
        return null;
    }

    public void init() {
        World targetWorld = Bukkit.getWorld(config.worldName());
        if (targetWorld == null) {
            targetWorld = tryCreateArenaWorld();
        }
        if (targetWorld == null) {
            // 비상 폴백: 첫 월드 사용 (Paper에선 전용 월드 생성이 원칙이라 여기로 오면 안 됨).
            World fallback = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
            if (fallback != null) {
                plugin.getLogger().warning("[Arena] 전용 월드 '" + config.worldName() + "' 없음 → 기존 월드 '"
                        + fallback.getName() + "'를 임시 아레나로 사용합니다.");
            }
            targetWorld = fallback;
        }
        if (targetWorld == null) {
            throw new IllegalStateException("Failed to find or create arena world (no worlds available on server)!");
        }
        world = targetWorld;
        if (targetWorld.getGenerator() instanceof VoidArenaGenerator vag) {
            vag.setArenaService(this);
        }

        // 전용 월드가 아니라 기존 월드를 물려받은 경우: 그 월드에 아레나 규칙/플랫폼/셀을
        // 절대 만들지 않는다. 예전에는 폴백 월드에 keepInventory·블록드랍 금지 같은 게임룰과
        // 반경 75 플랫폼 + y=150 배리어 천장을 실제로 설치해 서버 월드를 돌이킬 수 없이 망가뜨렸다.
        if (!config.worldName().equalsIgnoreCase(targetWorld.getName())) {
            arenaReady = false;
            hubSpawn = targetWorld.getSpawnLocation();
            plugin.getLogger().severe("[Arena] 전용 아레나 월드 '" + config.worldName()
                    + "'를 확보하지 못해 아레나 기능을 비활성화합니다. 기존 월드 '"
                    + targetWorld.getName() + "'는 수정하지 않습니다. config.yml 의 arena.world-name 을 확인하세요.");
            return;
        }

        applyWorldRules(world);
        // 예전 빌드는 force-load 를 썼고 그 목록이 월드의 chunks.dat 에 남아 재부팅 때 플러그인보다 먼저 되살아난다.
        // 이제는 저장되지 않는 단일 청크 티켓을 쓰므로, MEPER 에서는 남은 force-load 를 먼저 풀어 준다.
        if (com.meteus.util.ChunkTickets.isSingleChunk()) {
            try {
                for (org.bukkit.Chunk forced : world.getForceLoadedChunks()) {
                    forced.setForceLoaded(false);
                }
            } catch (Throwable ignored) {}
        }
        // 주의: 다른 월드(lobby/POT/UHC)의 게임룰은 각 서비스가 자신의 설정으로 관리한다.
        // 여기서 모든 월드에 아레나 규칙(자연회복 ON, keepInventory ON 등)을 덮어쓰면
        // UHC의 자연회복 OFF 같은 모드별 규칙이 깨진다.

        hubSpawn = new Location(world, 0.5, floorY + 1, 0.5, 0f, 0f);
        buildHubPlatform();
        sumoCenter = new Location(world, 500.5, floorY + 1, 0.5, 0f, 0f);
        sumoSpawn1 = new Location(world, 500.5, floorY + 1, -4.5, 0f, 0f);
        sumoSpawn2 = new Location(world, 500.5, floorY + 1, 4.5, 180f, 0f);
        buildSumoPlatform();
        try {
            world.setSpawnLocation(0, floorY + 1, 0);
            for (int cx = -3; cx <= 3; cx++) {
                for (int cz = -3; cz <= 3; cz++) {
                    world.getChunkAt(cx, cz);
                    com.meteus.util.ChunkTickets.add(world, cx, cz, plugin, "arena-hub", com.meteus.util.ChunkTickets.Kind.FORCE);
                }
            }
        } catch (Throwable ignored) {}

        // 셀 간격 vs 최대 격리 반경 교차 검증 (겹치면 롤백이 서로를 덮어씀).
        try {
            int maxR = 0;
            if (kitRegistry != null) {
                for (Kit k : kitRegistry.getKits()) {
                    if (k.requiresIsolation()) maxR = Math.max(maxR, k.isolationRadius());
                }
            }
            int need = maxR * 2 + 32;
            if (maxR > 0 && config.cellSpacing() < need) {
                plugin.getLogger().warning("[Arena] cell-spacing(" + config.cellSpacing()
                        + ")이 최대 격리 반경(" + maxR + ") 대비 부족합니다 (권장 ≥ " + need
                        + "). 셀이 겹쳐 롤백 오염이 생길 수 있습니다.");
            }
        } catch (Throwable ignored) {}

        // 동기 빌더 루프: 매 틱마다 BUILDING 상태 셀들에 blocksPerTick 안에서 분할 적용.
        startBuilderLoop();

        // 부트 시 격리(requiresIsolation=true) 킷 전부에 대해 각각 cellsPerIsolationKit 만큼의
        // 셀을 미리 빌드 시작. 부트가 끝나기 전에 매치 요청이 와도 즉시 READY 셀이 잡힌다.
        prebuildForAllIsolationKits();
    }

    private org.bukkit.scheduler.BukkitTask builderTask;
    private org.bukkit.scheduler.BukkitTask dynamicAdjustTask;
    private volatile org.bukkit.scheduler.BukkitTask oldHubCleanupTask;
    private final Map<Integer, Long> failedCellRetryAt = new ConcurrentHashMap<>();
    private final java.util.Properties persistedCellMeta = new java.util.Properties();
    private final Object cellMetaLock = new Object();
    /** tickBuilder runs on the main thread only, so this coordinate scratch can be reused safely. */
    private final int[] builderChunkCoords = new int[2];

    private void startBuilderLoop() {
        builderTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickBuilder, 1L, 1L);
        dynamicAdjustTask = Bukkit.getScheduler().runTaskTimer(plugin, this::adjustDynamicPools, 400L, 400L);
    }

    public void shutdown() {
        if (builderTask != null && !builderTask.isCancelled()) {
            builderTask.cancel();
        }
        if (dynamicAdjustTask != null && !dynamicAdjustTask.isCancelled()) {
            dynamicAdjustTask.cancel();
        }
        if (oldHubCleanupTask != null && !oldHubCleanupTask.isCancelled()) {
            oldHubCleanupTask.cancel();
        }
        // 셀별 스트리밍 버퍼/진행 상태와 빌드 티켓을 즉시 반납한다.
        // (남겨두면 죽은 ArenaService 인스턴스가 셀·월드 참조를 계속 붙잡는다.)
        synchronized (cells) {
            for (Cell c : cells) {
                try {
                    c.onBuildComplete();
                    if (world != null) forceKeepChunksLoaded(c, false);
                } catch (Throwable ignored) {}
            }
            cells.clear();
            kitPools.clear();
            cellArray = new Cell[0];
            synchronized (pendingBuildQueue) {
                pendingBuildQueue.clear();
                queuedCellIndices.clear();
                activeBuildCount = 0;
            }
        }
        if (world != null) {
            try {
                com.meteus.util.ChunkTickets.removeAll(world, plugin);
            } catch (Throwable ignored) {}
            int hubOuter = platformRadius + 3;
            for (int cx = Math.min(-3, (-hubOuter) >> 4); cx <= Math.max(3, hubOuter >> 4); cx++) {
                for (int cz = Math.min(-3, (-hubOuter) >> 4); cz <= Math.max(3, hubOuter >> 4); cz++) {
                    try {
                        com.meteus.util.ChunkTickets.remove(world, cx, cz, plugin, "arena-hub", com.meteus.util.ChunkTickets.Kind.FORCE);
                    } catch (Throwable ignored) {}
                }
            }
            for (java.util.Map.Entry<Integer, int[]> e : buildTickets.entrySet()) {
                try {
                    int[] b = e.getValue();
                    for (int cx = b[0]; cx <= b[1]; cx++) {
                        for (int cz = b[2]; cz <= b[3]; cz++) {
                            com.meteus.util.ChunkTickets.remove(world, cx, cz, plugin, "build-" + e.getKey(), com.meteus.util.ChunkTickets.Kind.TICKET);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        }
        buildTickets.clear();
    }

    /**
     * 동기 고속 빌더 (Paper 메인 스레드): 매 틱 모든 BUILDING 셀에 균등 분할 적용.
     * - 셀당 최소 4000블록 → 청크 1개를 한 틱에 처리.
     * - 이미 같은 타입이면 skip (AIR 청소·잔디 중복이 공짜 → 조명/물리 갱신 없음).
     */
    private void tickBuilder() {
        // Reuse a stable cell-array snapshot instead of allocating a temporary list on every build tick.
        Cell[] currentCells = cellArray;
        int remainingCells = 0;
        for (Cell cell : currentCells) {
            if (cell.buildState() == Cell.BuildState.BUILDING) remainingCells++;
        }
        if (remainingCells == 0) return;

        int remainingBudget = blocksPerTick;
        for (Cell cell : currentCells) {
            if (cell.buildState() != Cell.BuildState.BUILDING) continue;
            if (remainingBudget <= 0) break;
            int perCell = Math.max(1, remainingBudget / Math.max(1, remainingCells));
            remainingCells--;
            int count = cell.pollBuildBatch(perCell, builderChunkCoords);
            if (count <= 0) {
                if (cell.isBuildComplete()) {
                    handleCellBuildFinished(cell);
                }
                continue;
            }
            remainingBudget -= count;

            try {
                org.bukkit.Chunk chunk = world.getChunkAt(builderChunkCoords[0], builderChunkCoords[1]);
                int baseChunkX = builderChunkCoords[0] << 4;
                int baseChunkZ = builderChunkCoords[1] << 4;
                for (int i = 0; i < count; i++) {
                    int packed = cell.buildBatchValue(i);
                    int y = ((packed >>> 8) & 0xFFF) - 1024;
                    int lx = packed & 15;
                    int lz = (packed >>> 4) & 15;
                    try {
                        Material material = cell.buildBatchMaterial(packed);
                        int wx = baseChunkX | lx;
                        int wz = baseChunkZ | lz;
                        int fastResult = com.meteus.util.NmsUtil.setBlockTypeFast(world, wx, y, wz, material);
                        if (fastResult == -1 && world.getType(wx, y, wz) != material) {
                            org.bukkit.block.Block block = chunk.getBlock(lx, y, lz);
                            block.setType(material, false);
                        }
                    } catch (Throwable ignored) {}
                }
                // Move the cursor only after the complete batch has been applied.
                cell.commitBuildBatch();
                if (cell.isBuildComplete()) {
                    handleCellBuildFinished(cell);
                }
            } catch (Throwable t) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "[Arena] 셀 #" + cell.index() + " 빌드 중 오류", t);
            }
        }
    }
    private void handleCellBuildFinished(Cell cell) {
        int totalBlocks = cell.buildTotal();
        cell.onBuildComplete();
        cellLoadAttempts.remove(cell.index());
        releaseBuildTickets(cell.index(), buildTickets.remove(cell.index()));
        saveCellMeta(cell, false);
        int dynamicStandby;
        if ("PARTY_BATTLE".equals(cell.ownerKitId())) {
            dynamicStandby = 1;
        } else {
            Kit kit = (kitRegistry != null && cell.ownerKitId() != null) ? kitRegistry.getKit(cell.ownerKitId()) : null;
            dynamicStandby = kit != null ? getDynamicStandbyTarget(kit) : 1;
        }
        int activeReady = countActiveReady(cell.ownerKitId());
        boolean keepForceLoaded = activeReady < dynamicStandby;
        forceKeepChunksLoaded(cell, keepForceLoaded);
        plugin.getLogger().info("[Arena] 격리 셀 #" + cell.index() + " 빌드 완료 ("
                + totalBlocks + " 블록, forceLoaded=" + keepForceLoaded + "). 풀=" + poolSnapshot());
        onBuildSlotFreed();
        announceBootPreloadIfReady();
    }

    public int countActiveReady(String kitId) {
        if (kitId == null) return 0;
        List<Cell> pool = kitPools.get(kitId);
        if (pool == null) return 0;
        int count = 0;
        for (Cell c : pool) {
            if (c.isReady() && !c.isOccupied() && c.isForceLoaded()) {
                count++;
            }
        }
        return count;
    }

    /**
     * 부트 시 풀의 모든 셀이 READY가 된 첫 순간에 한 번만 "BOOT PRELOAD DONE"을 찍는다.
     * 서버가 접속을 받기 전에 격리 풀이 사용 가능 상태가 됐음을 운영자가 확인할 수 있게 한다.
     * 기준은 시간(기존 5초 컷 → 빌드 10초면 절대 안 찍힘)이 아니라 부트 목표 셀 수.
     */
    private void announceBootPreloadIfReady() {
        if (bootPreloadAnnounced) return;
        int expected = expectedBootCells > 0 ? expectedBootCells : cellPoolTarget;
        synchronized (cells) {
            int ready = 0;
            for (Cell c : cells) if (c.isReady()) ready++;
            if (ready < expected) return;
        }
        bootPreloadAnnounced = true;
        long elapsedSec = Math.max(0, (System.currentTimeMillis() - bootEpochMillis) / 1000);
        plugin.getLogger().info("[Arena] ★ BOOT PRELOAD DONE — 격리 풀 " + expected + "셀 모두 READY ("
                + elapsedSec + "초 경과, blocksPerTick=" + blocksPerTick + "). 서버가 격리 매치를 즉시 받을 수 있습니다.");
    }

    /**
     * 풀에 cellPoolTarget 만큼의 셀이 존재하도록 보충. 이미 풀이 가득 차면 no-op.
     * 안전하게 부트/리로드/KitAdmin 변경 시 모두 같은 경로로 호출 가능.
     */
    public void schedulePrebuildAllCells() {
        if (kitRegistry == null) {
            plugin.getLogger().warning("[Arena] KitRegistry 없음 — per-kit 프리로드 스킵.");
            return;
        }
        int kitsTouched = 0;
        for (Kit kit : kitRegistry.getKits()) {
            if (!kit.requiresIsolation()) continue;
            prebuildForKit(kit);
            kitsTouched++;
        }
        plugin.getLogger().info("[Arena] 격리 풀 prebuild 요청 — 격리 킷 " + kitsTouched + "개 (현재 풀 총 " + cells.size() + "셀).");
    }

    /**
     * 동접 수 및 킷 선택 인원수에 따라 예비 셀(standby cells) 목표치를 동적으로 산출.
     * - 동접 0~1명: 1v1 대결이 성립하지 않으므로 최소 1개만 예비로 유지 (첫 접속 매치 즉시 대응, 다운그레이드 방지).
     * - 동접 증가 시: 동접 규모와 해당 킷을 선택 중인 플레이어 수(kitDemand)를 고려하여 예비 셀 수를 1 ~ cellsPerIsolationKit 으로 탄력 조정.
     */
    public static int calculateStandbyTarget(int online, int kitDemand, int maxCells) {
        if (online <= 1) {
            return 1;
        }
        int baseCap = Math.max(1, maxCells);
        int playerBased = Math.min(baseCap, Math.max(1, online / 4));
        if (kitDemand >= 4) {
            playerBased = Math.max(playerBased, Math.min(baseCap, kitDemand / 2));
        } else if (kitDemand == 0 && online < 8) {
            playerBased = 1;
        }
        return Math.max(1, Math.min(baseCap, playerBased));
    }

    public int calculateDynamicStandbyTarget(int online, int kitDemand) {
        return calculateStandbyTarget(online, kitDemand, this.cellsPerIsolationKit);
    }

    public int getDynamicStandbyTarget(Kit kit) {
        int online = 0;
        try {
            org.bukkit.Server server = Bukkit.getServer();
            if (server != null) {
                online = server.getOnlinePlayers().size();
            }
        } catch (Throwable ignored) {}
        int demand = (ffaManager != null && kit != null) ? ffaManager.kitCount(kit) : -1;
        return calculateDynamicStandbyTarget(online, demand);
    }

    /**
     * 동접 수 및 킷별 수요에 따라 격리 셀 풀의 활성 예비 셀 수 조정.
     * - 활성 상태여야 할 셀은 청크 force-load 유지.
     * - 동접 감소로 남는 초과 예비 셀은 청크 force-load를 해제(hibernate)하여 청크 언로드 유도 -> RAM/CPU 절감.
     * - 부족한 셀은 비동기 빌드 시작.
     */
    public void adjustDynamicPools() {
        if (kitRegistry == null) return;
        synchronized (cells) {
            for (Kit kit : kitRegistry.getKits()) {
                if (!kit.requiresIsolation()) continue;
                List<Cell> pool = kitPools.get(kit.id());
                if (pool == null || pool.isEmpty()) {
                    prebuildForKit(kit);
                    continue;
                }
                int dynamicStandby = getDynamicStandbyTarget(kit);
                int activeReady = 0;
                int occupied = 0;
                for (Cell c : pool) {
                    if (c.isOccupied()) {
                        occupied++;
                        if (!c.isForceLoaded()) forceKeepChunksLoaded(c, true);
                    } else if (c.isReady()) {
                        if (activeReady < dynamicStandby) {
                            activeReady++;
                            if (!c.isForceLoaded()) forceKeepChunksLoaded(c, true);
                        } else {
                            if (c.isForceLoaded()) forceKeepChunksLoaded(c, false);
                        }
                    }
                }
                int needed = occupied + dynamicStandby;
                if (pool.size() < needed && cells.size() < MAX_CELLS) {
                    prebuildForKit(kit, needed);
                }
            }
            // PARTY_BATTLE 합성 풀(미등록 킷)도 동적 동면·보충 적용
            List<Cell> pbPool = kitPools.get("PARTY_BATTLE");
            if (pbPool != null && !pbPool.isEmpty()) {
                int pbActiveReady = 0;
                int pbOccupied = 0;
                for (Cell c : pbPool) {
                    if (c.isOccupied()) {
                        pbOccupied++;
                        if (!c.isForceLoaded()) forceKeepChunksLoaded(c, true);
                    } else if (c.isReady()) {
                        if (pbActiveReady < 1) {
                            pbActiveReady++;
                            if (!c.isForceLoaded()) forceKeepChunksLoaded(c, true);
                        } else if (c.isForceLoaded()) {
                            forceKeepChunksLoaded(c, false);
                        }
                    }
                }
                int pbNeeded = pbOccupied + 1;
                if (pbPool.size() < pbNeeded && pbPool.size() < Math.max(cellsPerIsolationKit, pbNeeded)) {
                    Cell sample = pbPool.get(0);
                    Kit synthetic = new Kit("PARTY_BATTLE");
                    synthetic.setRequiresIsolation(true);
                    synthetic.setIsolationRadius(sample.radius());
                    synthetic.setBarrierEnabled(sample.isBarrierEnabled());
                    synthetic.setArenaShape(sample.isCircle() ? "CIRCLE" : "SQUARE");
                    synthetic.setFloorY(sample.floorY());
                    synthetic.setFloorThickness(sample.floorThickness());
                    synthetic.setUnderwater(sample.isUnderwater());
                    prebuildForKit(synthetic, pbNeeded);
                }
            }
        }
    }

    /**
     * 부트 시 호출. KitRegistry에서 격리가 필요한 모든 킷을 찾아 격리 풀을 사전 빌드.
     * 빌드가 완료되면 활성 대기(dynamicStandby)를 제외한 잉여 셀은 즉시 동면(hibernate)되어 RAM/CPU를 절감.
     */
    public void prebuildForAllIsolationKits() {
        if (kitRegistry == null) {
            plugin.getLogger().warning("[Arena] KitRegistry 없음 — per-kit 프리로드 스킵.");
            return;
        }
        int kits = 0;
        int totalTarget = 0;
        for (Kit kit : kitRegistry.getKits()) {
            if (!kit.requiresIsolation()) continue;
            totalTarget += prebuildForKit(kit, cellsPerIsolationKit);
            kits++;
        }
        plugin.getLogger().info("[Arena] 부트 격리 풀 prebuild — 격리 킷 " + kits + "개, 총 " + totalTarget
                + "셀 비동기 시작 (동적 예비맵 최적화 및 동면 풀 적용).");
        expectedBootCells = totalTarget;
    }

    /**
     * 특정 킷의 풀을 desiredTotal 만큼 유지하도록 부족분을 스케줄.
     *
     * @return 새로 스케줄된 셀 개수
     */
    public int prebuildForKit(Kit kit, int desiredTotal) {
        synchronized (cells) {
            if (!arenaReady || kit == null || !kit.requiresIsolation()) return 0;
            List<Cell> pool = kitPools.computeIfAbsent(kit.id(), k -> new ArrayList<>());
            int existing = pool.size();
            if (existing >= desiredTotal) return 0;
            int want = desiredTotal - existing;

            // 1) 격리 해제(토글 OFF/킷 삭제)로 풀에서 빠졌지만 월드에 그대로 남아 있는 셀을 먼저 재입양한다.
            //    새 셀만 계속 만들면 cells 가 MAX_CELLS 까지 소진되어 결국 모든 킷이 "공간 없음"이 된다.
            int adopted = adoptOrphanCells(kit, pool, want);
            want -= adopted;

            // 2) 남은 수량만 새로 생성. 전역 한도(cells)는 신규 생성분에만 적용된다.
            int toAdd = Math.min(want, Math.max(0, MAX_CELLS - cells.size()));
            for (int i = 0; i < toAdd; i++) {
                startNewCellForKit(kit);
            }
            if (adopted > 0 || toAdd > 0) {
                plugin.getLogger().info("[Arena] 킷 '" + kit.id() + "' 셀 확보 (재사용=" + adopted
                        + ", 신규=" + toAdd + ", 목표=" + desiredTotal + ", 현재=" + (existing + adopted) + ")");
            }
            return adopted + toAdd;
        }
    }

    /**
     * 격리가 해제되면서 풀에서 빠진(ownerKitId == null) READY 셀 중 지오메트리가 같은 셀을 재사용한다.
     * 셀은 삭제/이동하지 않는 구조라, 풀 해제 후 슬롯을 되살릴 수 있는 유일한 경로다.
     */
    private int adoptOrphanCells(Kit kit, List<Cell> pool, int max) {
        if (max <= 0) return 0;
        int adopted = 0;
        long now = System.currentTimeMillis();
        for (Cell c : new ArrayList<>(cells)) {
            if (adopted >= max) break;
            if (c.isOccupied() || c.ownerKitId() != null || pool.contains(c)) continue;
            if (c.isReady() && cellMatchesKit(c, kit)) {
                c.setOwnerKitId(kit.id());
                pool.add(c);
                // 풀 해제 시 꺼두었던 force-load 를 다시 건다 (다시 사용할 셀이므로).
                forceKeepChunksLoaded(c, true);
                adopted++;
                continue;
            }
            // 과거 청크 로드 실패로 미빌드(PENDING) 상태가 된 고아 슬롯도 30초 후 재활용해 MAX_CELLS 누수 방지
            Long retryAt = failedCellRetryAt.get(c.index());
            if (!c.hasBuiltGeometry() && c.buildState() == Cell.BuildState.PENDING
                    && (retryAt == null || now >= retryAt)) {
                failedCellRetryAt.remove(c.index());
                c.setOwnerKitId(kit.id());
                c.updateConfig(kit.isolationRadius(), kit.isBarrierEnabled(), kit.isCircle(),
                        kit.floorY(), kit.floorThickness(), kit.isUnderwater());
                pool.add(c);
                rebuildCell(c);
                adopted++;
            }
        }
        return adopted;
    }

    public int prebuildForKit(Kit kit) {
        return prebuildForKit(kit, this.cellsPerIsolationKit);
    }

    /**
     * 토글 격리 OFF 또는 킷 삭제 시 호출. 해당 킷의 풀을 풀 맵에서 제거.
     * 셀 자체는 월드에 그대로 남겨둔다 (다음에 같은 킷으로 다시 ON 시 같은 위치를 재사용).
     * 점유 중인 셀은 즉시 owner를 떼지 않고 release 시점에 풀에서 빠지도록 둔다.
     */
    public void dropKitPool(Kit kit) {
        synchronized (cells) {
            if (kit == null) return;
            List<Cell> pool = kitPools.remove(kit.id());
            if (pool != null) {
                plugin.getLogger().info("[Arena] 킷 '" + kit.id() + "' 격리 풀 해제 (" + pool.size() + "셀 — 월드에는 유지)");
                for (Cell c : pool) {
                    if (!c.isOccupied()) {
                        c.setOwnerKitId(null);
                        // 풀에서 빠진 셀의 청크 force-load를 해제해야 RAM이 계속 점유되지 않는다.
                        forceKeepChunksLoaded(c, false);
                    }
                }
            }
        }
    }

    /**
     * 킷 어드민에서 격리 설정(반경/모양/배리어/바닥Y/두께) 변경 시 호출.
     * 그 킷 풀 안의 모든 셀을 새 설정으로 비동기 재빌드한다 — 다른 킷의 셀은 영향 없음.
     *
     * 동작:
     * - 비점유 + 현재 config가 새 설정과 다른 셀 → updateConfig + rebuildCell을 stagger로 스케줄
     * - 비점유 + 이미 새 config와 일치하는 셀 → no-op (재빌드 불필요)
     * - 점유 중인 셀 → updateConfig만 (다음 release 시점의 acquireCell에서 자동 재빌드)
     *
     * @return 새 설정으로 정렬된(또는 곧 정렬될) 셀 개수. 0이면 풀이 비어있거나 전부 일치.
     */
    public int rebuildAllCellsForKit(Kit kit) {
        synchronized (cells) {
            if (kit == null || !kit.requiresIsolation()) return 0;
            List<Cell> pool = kitPools.get(kit.id());
            if (pool == null || pool.isEmpty()) {
                // 풀이 아직 없음 → prebuild로 새 풀을 만든다.
                return prebuildForKit(kit);
            }
            int scheduledRebuilds = 0;
            int matchedNoOp = 0;
            int occupiedMarked = 0;
            int queueIdx = 0;
            int radius = kit.isolationRadius();
            boolean barrier = kit.isBarrierEnabled();
            boolean circle = kit.isCircle();
            int fY = kit.floorY();
            int thickness = kit.floorThickness();
            boolean underwater = kit.isUnderwater();
            // 순회 중 구조 변경 방지를 위해 스냅샷 순회.
            for (Cell c : new ArrayList<>(pool)) {
                if (c.isOccupied()) {
                    // 진행 중인 전투 셀의 지오메트리를 즉시 바꾸면, 월드 블록은 옛 설정인데
                    // contains()/cellAt() 만 새 반경·바닥으로 계산되어 보호/롤백 판정이 어긋난다.
                    // 설정 적용은 전투 종료 후 acquireCell 의 needsRebuild 경로에 맡긴다.
                    c.requestRebuild();
                    occupiedMarked++;
                    continue;
                }
                if (cellMatches(c, radius, barrier, circle, fY, thickness, underwater)) {
                    matchedNoOp++;
                    continue;
                }
                c.updateConfig(radius, barrier, circle, fY, thickness, underwater);
                // BUILDING 인 셀을 PENDING 으로만 바꾸면 tickBuilder 가 완료 처리를 하지 않아
                // activeBuildCount 가 내려가지 않고 이후 빌드가 영구히 큐에 남는다.
                invalidateInFlightBuild(c);
                // 재빌드가 예약된 셀을 READY로 남겨두면 acquireCell이 같은 셀을 즉시
                // 한 번 더 rebuild해 2배 비용을 쓰므로, 예약 즉시 사용 불가 상태로 표시한다.
                c.setBuildState(Cell.BuildState.PENDING);
                final int cellIdx = c.index();
                final int expectedToken = c.nextBuildToken();
                final int delay = bootPrebuildStaggerTicks * (queueIdx + 1);
                queueIdx++;
                Runnable startTask = () -> {
                    if (!plugin.isEnabled() || c.isOccupied() || !c.isCurrentBuildToken(expectedToken)) return;
                    try {
                        rebuildCell(c);
                    } catch (Throwable t) {
                        plugin.getLogger().warning("[Arena] 격리 셀 재빌드 실패 (kit=" + kit.id() + ", idx=" + cellIdx + "): " + t.getMessage());
                    }
                };
                if (delay <= 0) {
                    Bukkit.getScheduler().runTask(plugin, startTask);
                } else {
                    Bukkit.getScheduler().runTaskLater(plugin, startTask, delay);
                }
                scheduledRebuilds++;
            }
            plugin.getLogger().info("[Arena] 킷 '" + kit.id() + "' 격리 셀 재빌드: " + scheduledRebuilds + "개 스케줄, "
                    + matchedNoOp + "개 일치(noop), " + occupiedMarked + "개 점유중(전투 종료 후 재빌드 예약). "
                    + "config: r=" + radius + ", barrier=" + barrier + ", circle=" + circle
                    + ", floorY=" + fY + ", thickness=" + thickness);
            return scheduledRebuilds + occupiedMarked;
        }
    }


    private void startNewCellForKit(Kit kit) {
        if (!arenaReady) return;
        int nextIdx;
        synchronized (cells) {
            if (cells.size() >= MAX_CELLS) {
                plugin.getLogger().warning("[Arena] 격리 셀 최대치(" + MAX_CELLS + ") 도달 — 추가 생성 중단.");
                return;
            }
            nextIdx = cells.size();
        }
        // 셀 객체를 메인 스레드에서 즉시 킷의 config로 생성 (World 좌표 + 초기 빌드 plan = 매우 빠름).
        // 이후 rebuild 없이 곧바로 READY를 향해 빌드 — 킷 어드민에서 config를 바꿔도 이 셀은 그 킷 전용이므로
        // 다른 킷 매치의 rebuild 영향을 받지 않는다.
        Cell cell = createCell(nextIdx, kit);
        cell.setOwnerKitId(kit.id());

        // 킷 풀에 즉시 등록. 풀 사이즈가 차면 prebuildForKit이 더 이상 호출하지 않는다.
        List<Cell> pool = kitPools.computeIfAbsent(kit.id(), k -> new ArrayList<>());
        pool.add(cell);

        // 1) 청크를 비동기 로드(+빌드 티켓) → 2) 마진 정리 → 3) 스트리밍 빌드 시작.
        // 예전에는 셀당 ~170개 청크를 한 틱에 동기 로드/생성해 셀 하나 만들 때마다 서버가 멈칫했다.
        startChunkLoadAndBuild(cell, "빌드 (kit=" + kit.id() + ")", () -> onCellLoadFailed(cell, kit));
    }

    /**
     * 셀 영역 청크를 비동기로 로드하고(빌드가 끝날 때까지 플러그인 티켓으로 유지),
     * 모두 준비되면 메인 스레드에서 빌드 plan을 만들어 BUILDING으로 전환한다.
     * 같은 셀에 새 요청이 들어오면 이전 요청의 완료 콜백은 무시된다.
     */
    /**
     * 셀 영역 청크 비동기 로드 및 빌드를 큐잉.
     * 동시 빌드 셀 수를 MAX_CONCURRENT_CELL_BUILDS(1)로 제한하여
     * 수천 개 청크가 동시에 비동기 로딩되어 발생하는 OOM(OutOfMemoryError)을 원천 차단한다.
     * 한 셀씩 집중 빌드되므로 개별 셀의 READY 도달 속도도 15배 이상 향상된다.
     */
    private void startChunkLoadAndBuild(Cell cell, String what, Runnable onLoadFailed) {
        if (cell == null) return;
        synchronized (pendingBuildQueue) {
            if (cell.buildState() == Cell.BuildState.BUILDING || cell.buildState() == Cell.BuildState.CHUNK_LOADING) {
                return;
            }
            if (!queuedCellIndices.add(cell.index())) {
                return;
            }
            cell.setBuildState(Cell.BuildState.PENDING);
            pendingBuildQueue.addLast(new BuildRequest(cell, what, onLoadFailed));
            drainBuildQueue();
        }
    }

    private void drainBuildQueue() {
        synchronized (pendingBuildQueue) {
            while (activeBuildCount < MAX_CONCURRENT_CELL_BUILDS && !pendingBuildQueue.isEmpty()) {
                BuildRequest req = pendingBuildQueue.pollFirst();
                queuedCellIndices.remove(req.cell.index());
                activeBuildCount++;
                executeChunkLoadAndBuild(req.cell, req.what, () -> {
                    onBuildSlotFreed();
                    if (req.onLoadFailed != null) req.onLoadFailed.run();
                });
            }
        }
    }

    private void onBuildSlotFreed() {
        synchronized (pendingBuildQueue) {
            activeBuildCount = Math.max(0, activeBuildCount - 1);
            drainBuildQueue();
        }
    }

    /** 보이드 셀은 메모리에 지오메트리가 남아 있고 재빌드가 필요 없을 때만 완성으로 친다. */
    public static boolean voidShortcutSkipsRebuild(boolean voidWorld, boolean hasBuiltGeometry, boolean needsRebuild) {
        return voidWorld && hasBuiltGeometry && !needsRebuild;
    }

    private void executeChunkLoadAndBuild(Cell cell, String what, Runnable onLoadFailed) {
        final int token = cell.nextBuildToken();
        cell.setBuildState(Cell.BuildState.CHUNK_LOADING);
        // 이전 빌드가 잡아 둔 티켓은 새 범위로 다시 잡는다.
        releaseBuildTickets(cell.index(), buildTickets.remove(cell.index()));
        final int[] bounds = cellChunkBounds(cell);
        try {
            List<java.util.concurrent.CompletableFuture<org.bukkit.Chunk>> loads = new ArrayList<>();
            for (int cx = bounds[0]; cx <= bounds[1]; cx++) {
                for (int cz = bounds[2]; cz <= bounds[3]; cz++) {
                    loads.add(world.getChunkAtAsync(cx, cz, true));
                }
            }
            java.util.concurrent.CompletableFuture.allOf(loads.toArray(new java.util.concurrent.CompletableFuture[0]))
                    .whenComplete((v, err) -> runOnMain(() -> {
                        if (!cell.isCurrentBuildToken(token)) {
                            onBuildSlotFreed();
                            return; // 더 새 빌드 요청이 진행 중
                        }
                        if (err != null) {
                            plugin.getLogger().severe("[Arena] 셀 #" + cell.index() + " " + what + " 청크 로드 실패: " + err);
                            cell.setBuildState(Cell.BuildState.PENDING);
                            if (onLoadFailed != null) onLoadFailed.run();
                            else onBuildSlotFreed();
                            return;
                        }
                        // 이미 이 셀에 기록된 지오메트리와 청크가 같을 때만 다시 짓지 않는다.
                        // 재시작 직후 hasBuiltGeometry 가 거짓이면 디스크의 옛 반경을 현재 킷으로 찍지 않고 다시 짓는다.
                        if (voidShortcutSkipsRebuild(isVoidWorld(world), cell.hasBuiltGeometry(), cell.needsRebuild())) {
                            handleCellBuildFinished(cell);
                            return;
                        }

                        // 빌드 중 근처에 플레이어가 없어 청크가 언로드→(동기)재로드되는 것을 막는다.
                        addBuildTickets(cell.index(), bounds);
                        buildTickets.put(cell.index(), bounds);
                        try {
                            clearCellMargin(cell);
                            cell.startBuildStream();
                            cell.setBuildState(Cell.BuildState.BUILDING);
                            plugin.getLogger().info("[Arena] 격리 셀 #" + cell.index() + " " + what + " 시작 ("
                                    + cell.buildTotal() + " 블록, ~" + estimateBuildSeconds(cell) + "초 예상).");
                        } catch (Throwable inner) {
                            plugin.getLogger().severe("[Arena] 셀 #" + cell.index() + " " + what + " 시작 실패: " + inner.getMessage());
                            // onLoadFailed 래퍼가 슬롯을 반환하고, 풀에서 빼는 콜백까지 실행한다.
                            // onBuildSlotFreed 만 호출하면 셀이 PENDING 인 채로 킷 풀에 남는다.
                            onStreamStartFailed(cell, onLoadFailed);
                        }
                    }));
        } catch (Throwable syncErr) {
            plugin.getLogger().severe("[Arena] 셀 #" + cell.index() + " " + what + " 청크 요청 실패: " + syncErr.getMessage());
            cell.setBuildState(Cell.BuildState.PENDING);
            if (onLoadFailed != null) onLoadFailed.run();
            else onBuildSlotFreed();
        }
    }

    /** 셀 index → 빌드 동안 잡아 둔 청크 티켓 범위 [minCx, maxCx, minCz, maxCz]. */
    private final Map<Integer, int[]> buildTickets = new ConcurrentHashMap<>();

    private void addBuildTickets(int cellIndex, int[] bounds) {
        for (int cx = bounds[0]; cx <= bounds[1]; cx++) {
            for (int cz = bounds[2]; cz <= bounds[3]; cz++) {
                try {
                    com.meteus.util.ChunkTickets.add(world, cx, cz, plugin, "build-" + cellIndex, com.meteus.util.ChunkTickets.Kind.TICKET);
                } catch (Throwable ignored) {}
            }
        }
    }

    private void releaseBuildTickets(int cellIndex, int[] bounds) {
        if (bounds == null || world == null) return;
        for (int cx = bounds[0]; cx <= bounds[1]; cx++) {
            for (int cz = bounds[2]; cz <= bounds[3]; cz++) {
                try {
                    com.meteus.util.ChunkTickets.remove(world, cx, cz, plugin, "build-" + cellIndex, com.meteus.util.ChunkTickets.Kind.TICKET);
                } catch (Throwable ignored) {}
            }
        }
    }

    /** 빌드에 필요한 청크 범위. 보이드가 아니면 바깥 마진 정리 영역(+6)까지 포함한다. */
    private int[] cellChunkBounds(Cell cell) {
        int r = cell.radius();
        int pad = isVoidWorld(world) ? 1 : 7;
        return new int[]{
                (cell.centerX() - r - pad) >> 4, (cell.centerX() + r + pad) >> 4,
                (cell.centerZ() - r - pad) >> 4, (cell.centerZ() + r + pad) >> 4
        };
    }

    private void runOnMain(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    /**
     * 셀 풋프린트 바깥 링(6칸)을 AIR로 정리해 야생과 완전히 분리.
     * 보이드 월드에서는 전부 skip이라 사실상 no-op.
     */
    private void clearCellMargin(Cell cell) {
        if (isVoidWorld(world)) {
            return;
        }
        try {
            int r = cell.radius();
            int m = 6;
            int minX = cell.centerX() - r - m;
            int maxX = cell.centerX() + r + m;
            int minZ = cell.centerZ() - r - m;
            int maxZ = cell.centerZ() + r + m;
            int minY = cell.floorY() - 2;
            int maxY = cell.floorY() + (cell.isUnderwater()
                    ? Cell.underwaterHeight(r, cell.floorY(), cell.ceilingY()) : Cell.WALL_HEIGHT) + 2;
            int minChunkX = minX >> 4;
            int maxChunkX = maxX >> 4;
            int minChunkZ = minZ >> 4;
            int maxChunkZ = maxZ >> 4;
            boolean circle = cell.isCircle();
            int ccx = cell.centerX();
            int ccz = cell.centerZ();
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                    try {
                        org.bukkit.Chunk c = world.getChunkAt(cx, cz);
                        int sx = Math.max(minX, cx << 4);
                        int ex = Math.min(maxX, (cx << 4) + 15);
                        int sz = Math.max(minZ, cz << 4);
                        int ez = Math.min(maxZ, (cz << 4) + 15);
                        for (int x = sx; x <= ex; x++) {
                            for (int z = sz; z <= ez; z++) {
                                if (insideFootprint(x, z, ccx, ccz, r, circle)) continue;
                                for (int y = minY; y <= maxY; y++) {
                                    if (world.getType(x, y, z) != Material.AIR) {
                                        org.bukkit.block.Block margin = c.getBlock(x & 15, y, z & 15);
                                        margin.setType(Material.AIR, false);
                                    }
                                }
                            }
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
    }

    private static boolean insideFootprint(int x, int z, int ccx, int ccz, int r, boolean circle) {
        int dx = x - ccx;
        int dz = z - ccz;
        if (circle) return (dx * dx + dz * dz) <= (r + 1) * (r + 1);
        return Math.abs(dx) <= r && Math.abs(dz) <= r;
    }

    /**
     * 기존 셀을 새 설정으로 동기 재빌드.
     * KitAdmin이 격리 설정을 바꿨거나 acquireCell이 다른 설정으로 호출된 경우에 사용.
     */
    private void rebuildCell(Cell cell) {
        String owner = cell.ownerKitId();
        Kit kit = (kitRegistry != null && owner != null) ? kitRegistry.getKit(owner) : null;
        startChunkLoadAndBuild(cell, "재빌드", () -> onCellLoadFailed(cell, kit));
    }

    /**
     * 진행 중인 청크 로드/스트리밍을 무효로 한다.
     * CHUNK_LOADING 의 슬롯은 토큰이 바뀐 콜백이 반환하고, BUILDING 은 그 콜백이 이미 지났으므로 여기서 반환한다.
     */
    private void invalidateInFlightBuild(Cell cell) {
        if (cell == null) return;
        Cell.BuildState state = cell.buildState();
        if (state != Cell.BuildState.BUILDING && state != Cell.BuildState.CHUNK_LOADING) return;
        cell.nextBuildToken();
        releaseBuildTickets(cell.index(), buildTickets.remove(cell.index()));
        if (state == Cell.BuildState.BUILDING) onBuildSlotFreed();
    }

    /** 스트림 시작 실패. 청크 로드 실패 콜백과 같이 슬롯 반환과 셀 정리를 둘 다 한다. */
    private void onStreamStartFailed(Cell cell, Runnable onLoadFailed) {
        releaseBuildTickets(cell.index(), buildTickets.remove(cell.index()));
        cell.setBuildState(Cell.BuildState.PENDING);
        if (onLoadFailed != null) onLoadFailed.run();
        else onBuildSlotFreed();
    }

    /**
     * 로드/재빌드 실패. 몇 번은 다시 큐에 넣고, 그래도 실패하면
     * 지오메트리가 있으면 READY 고아로 둬서 adoptOrphanCells 가 가져가게 하고,
     * 한 번도 안 지어진 꼬리 셀은 목록에서 빼 MAX_CELLS 를 비운다.
     */
    private void onCellLoadFailed(Cell cell, Kit kit) {
        if (cell == null) return;
        int attempt = cellLoadAttempts.merge(cell.index(), 1, Integer::sum);
        if (attempt < 3 && kit != null) {
            cell.setOwnerKitId(kit.id());
            List<Cell> pool = kitPools.computeIfAbsent(kit.id(), k -> new ArrayList<>());
            synchronized (cells) {
                if (!pool.contains(cell)) pool.add(cell);
            }
            cell.setBuildState(Cell.BuildState.PENDING);
            Bukkit.getScheduler().runTaskLater(plugin, () -> startChunkLoadAndBuild(cell,
                    "재시도 (kit=" + kit.id() + ")", () -> onCellLoadFailed(cell, kit)), 20L);
            return;
        }
        cellLoadAttempts.remove(cell.index());
        synchronized (cells) {
            if (cell.ownerKitId() != null) {
                List<Cell> pool = kitPools.get(cell.ownerKitId());
                if (pool != null) pool.remove(cell);
            }
            cell.setOwnerKitId(null);
            if (!cell.isOccupied() && cell.hasBuiltGeometry()) {
                cell.setBuildState(Cell.BuildState.READY);
                return;
            }
            if (!cell.isOccupied() && !cells.isEmpty() && cells.get(cells.size() - 1) == cell) {
                cells.remove(cells.size() - 1);
                cellArray = cells.toArray(new Cell[0]);
                return;
            }
            failedCellRetryAt.put(cell.index(), System.currentTimeMillis() + 30_000L);
            cell.setBuildState(Cell.BuildState.PENDING);
        }
    }

    private long estimateBuildSeconds(Cell cell) {
        if (cell.buildTotal() == 0) return 0;
        long ticks = (cell.buildTotal() + blocksPerTick - 1) / blocksPerTick;
        return Math.max(1, ticks / 20);
    }

    private String poolSnapshot() {
        int ready = 0, building = 0, loading = 0;
        synchronized (cells) {
            for (Cell c : cells) {
                switch (c.buildState()) {
                    case READY -> ready++;
                    case BUILDING -> building++;
                    case CHUNK_LOADING, PENDING -> loading++;
                }
            }
        }
        return "ready=" + ready + "/building=" + building + "/loading=" + loading;
    }

    /**
     * READY 셀의 청크를 force-load로 유지.
     * 플레이어 TP 시 청크 로딩 스파이크가 생기지 않도록.
     * 전투 종료 후에도 해제하지 않음 (풀이 항상 즉시 사용 가능해야 하므로).
     */
    private void forceKeepChunksLoaded(Cell cell, boolean keep) {
        if (cell == null || world == null) return;
        // 이전에 잡아 둔 청크 범위가 있으면 (radius 변경 등으로 위치가 달라진 경우에도) 먼저 해제한다.
        int[] prevBounds = cell.forcedChunkBounds();
        int minSpawnCx = Math.min(cell.spawn1().getBlockX(), cell.spawn2().getBlockX()) >> 4;
        int maxSpawnCx = Math.max(cell.spawn1().getBlockX(), cell.spawn2().getBlockX()) >> 4;
        int minSpawnCz = Math.min(cell.spawn1().getBlockZ(), cell.spawn2().getBlockZ()) >> 4;
        int maxSpawnCz = Math.max(cell.spawn1().getBlockZ(), cell.spawn2().getBlockZ()) >> 4;
        int[] nextBounds = new int[]{minSpawnCx - 1, maxSpawnCx + 1, minSpawnCz - 1, maxSpawnCz + 1};
        if (prevBounds != null && (!keep || !java.util.Arrays.equals(prevBounds, nextBounds))) {
            for (int cx = prevBounds[0]; cx <= prevBounds[1]; cx++) {
                for (int cz = prevBounds[2]; cz <= prevBounds[3]; cz++) {
                    try {
                        com.meteus.util.ChunkTickets.remove(world, cx, cz, plugin, "cell-" + cell.index(), com.meteus.util.ChunkTickets.Kind.FORCE);
                    } catch (Throwable ignored) {}
                }
            }
            cell.setForcedChunkBounds(null);
        }
        cell.setForceLoaded(keep);
        if (!keep) {
            if (prevBounds == null) {
                for (int cx = nextBounds[0]; cx <= nextBounds[1]; cx++) {
                    for (int cz = nextBounds[2]; cz <= nextBounds[3]; cz++) {
                        try {
                            com.meteus.util.ChunkTickets.remove(world, cx, cz, plugin, "cell-" + cell.index(), com.meteus.util.ChunkTickets.Kind.FORCE);
                        } catch (Throwable ignored) {}
                    }
                }
            }
            return;
        }
        for (int cx = nextBounds[0]; cx <= nextBounds[1]; cx++) {
            for (int cz = nextBounds[2]; cz <= nextBounds[3]; cz++) {
                try {
                    com.meteus.util.ChunkTickets.add(world, cx, cz, plugin, "cell-" + cell.index(), com.meteus.util.ChunkTickets.Kind.FORCE);
                } catch (Throwable ignored) {}
            }
        }
        cell.setForcedChunkBounds(nextBounds);
    }

    private void applyWorldRules(World w) {
        if (w == null) return;
        w.setDifficulty(Difficulty.HARD);
        w.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        w.setGameRule(GameRules.ADVANCE_TIME, false);
        w.setGameRule(GameRules.ADVANCE_WEATHER, false);
        w.setGameRule(GameRules.SPAWN_MOBS, false);
        // 1.21.9+ 바닐라에서 doFireTick 게임룰은 제거되고 fireSpreadRadiusAroundPlayer로 대체됨.
        // 반경 0 = 불 번짐/블록 소각 없음 (구 doFireTick=false와 동일 효과).
        w.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        w.setGameRule(GameRules.RANDOM_TICK_SPEED, 0);
        w.setGameRule(GameRules.BLOCK_DROPS, false);
        w.setGameRule(GameRules.KEEP_INVENTORY, true);
        // 발전 과제(Advancement) 토스트/띵동 사운드 강제로 끔.
        // FFA 전투 중에 발전 과제가 뜨면 방해되므로 무조건 OFF.
        w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        w.setGameRule(GameRules.RAIDS, false);
        w.setGameRule(GameRules.SHOW_DEATH_MESSAGES, false);
        w.setGameRule(GameRules.NATURAL_HEALTH_REGENERATION, true);
        // 로케이터 바(다른 플레이어 위치 HUD) 비활성화 — FFA 위치 노출 방지.
        w.setGameRule(GameRules.LOCATOR_BAR, false);

        w.setTime(6000);
        w.setStorm(false);
        w.setThundering(false);
        w.setClearWeatherDuration(Integer.MAX_VALUE);
    }

    /**
     * 특정 킷의 풀에서 비점유 + READY 격리 셀을 빌려온다. 없으면 null.
     *
     * [per-kit 풀] 부트 시 격리가 필요한 모든 킷에 대해 cellsPerIsolationKit 만큼의 셀이 미리
     * 빌드되어 있으므로, 일반적인 운영 중에는 항상 즉시 셀이 잡힌다. 다음의 경우 null 반환:
     * - kit.requiresIsolation() == false (격리 매치가 아닌 경로에서 잘못 호출)
     * - 해당 킷 풀이 아직 없거나 아직 빌드 중 (토글 격리 ON 직후 첫 매치)
     * - 해당 킷 풀의 모든 셀이 점유 중 (같은 킷 동시 매치가 cellsPerIsolationKit 초과)
     *
     * 호출부(FFAManager.scheduleStartFightRetry)는 null을 받으면 잠시 후 재시도하다가
     * 한도를 넘기면 "공간 없음" 메시지를 보여준다.
     */
    public Cell acquireCell(Kit kit) {
        synchronized (cells) {
            if (kit == null || !kit.requiresIsolation()) return null;
            List<Cell> pool = kitPools.get(kit.id());
            if (pool == null || pool.isEmpty()) {
                // 풀이 아직 없음 (토글 격리 ON 직후 등) → 지금 만들고 다음 acquire 때 잡히도록.
                prebuildForKit(kit);
                return null;
            }
            // 1순위: 이미 활성(청크 force-load) 상태인 READY 셀 우선 선택
            // 2순위: 동면(hibernate) 상태인 READY 셀이 있다면 청크 즉시 활성화 후 사용
            Cell candidate = null;
            for (Cell c : new ArrayList<>(pool)) {
                if (c.isOccupied() || !c.isReady()) continue;
                // 설정이 바뀐 채 방치된 셀은 내보내지 않고 재빌드 후 다음 기회에.
                if (c.needsRebuild() || !cellMatchesKit(c, kit)) {
                    try {
                        if (!cellMatchesKit(c, kit)) {
                            c.updateConfig(kit.isolationRadius(), kit.isBarrierEnabled(), kit.isCircle(),
                                    kit.floorY(), kit.floorThickness(), kit.isUnderwater());
                        }
                        rebuildCell(c);
                    } catch (Throwable ignored) {}
                    continue;
                }
                if (c.isForceLoaded()) {
                    candidate = c;
                    break;
                } else if (candidate == null) {
                    candidate = c;
                }
            }
            if (candidate != null) {
                candidate.setOccupied(true);
                saveCellMeta(candidate, true);
                if (!candidate.isForceLoaded()) {
                    // 강제 로드 티켓만 걸면 청크는 비동기로 올라온다. 스폰 지점 청크는 텔레포트가
                    // 필요할 때 로드하므로, 예전처럼 셀 전체(~170청크)를 매치 시작 틱에 동기 로드하지 않는다.
                    forceKeepChunksLoaded(candidate, true);
                }
                // 소비된 만큼 다음 틱에 동적으로 보충
                try {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        try {
                            adjustDynamicPools();
                        } catch (Throwable ignored) {}
                    });
                } catch (Throwable ignored) {}
                return candidate;
            }
            // 풀이 가득 찼는데 모두 점유 중이거나 빌드 중: 예비 셀 확보를 위해 새 셀 빌드 큐잉
            int dynamicStandby = getDynamicStandbyTarget(kit);
            int occupied = 0;
            for (Cell c : pool) if (c.isOccupied()) occupied++;
            int needed = occupied + dynamicStandby;
            if ((pool.size() < needed || pool.size() < cellsPerIsolationKit) && cells.size() < MAX_CELLS) {
                startNewCellForKit(kit);
            }
            return null;
        }
    }

    private boolean cellMatchesKit(Cell c, Kit kit) {
        if (c == null || kit == null) return false;
        return cellMatches(c, kit.isolationRadius(), kit.isBarrierEnabled(), kit.isCircle(),
                kit.floorY(), kit.floorThickness(), kit.isUnderwater());
    }

    private static boolean cellMatches(Cell c, int radius, boolean barrierEnabled, boolean isCircle,
                                       int floorY, int floorThickness, boolean underwater) {
        return c.radius() == radius
                && c.isBarrierEnabled() == barrierEnabled
                && c.isCircle() == isCircle
                && c.floorY() == floorY
                && c.floorThickness() == floorThickness
                && c.isUnderwater() == underwater;
    }

    public void releaseCell(Cell cell) {
        if (cell == null) return;
        sweepEntities(cell);
        cell.rollback().restore(plugin, world, () -> {
            // 점유 해제를 먼저 한다 — repoolIfOrphaned 는 isOccupied() 로 "고아 셀 청크 언로드"를
            // 판단하므로, 순서가 반대면 고아 셀의 force-load 티켓과 isForceLoaded 플래그가 영구히 남는다.
            cell.setOccupied(false);
            saveCellMeta(cell, false);
            try {
                repoolIfOrphaned(cell);
            } catch (Throwable ignored) {}
            try {
                adjustDynamicPools();
            } catch (Throwable ignored) {}
        });
    }

    /**
     * 풀이 해제된 뒤 점유됐던 셀(고아)을 복구. 킷이 여전히 격리 킷이면 풀에 복귀시키고,
     * 아니면 무주로 둔다. 호출부는 cells 락 보유를 가정하지 않으므로 내부에서 획득.
     */
    private void repoolIfOrphaned(Cell cell) {
        String owner = cell.ownerKitId();
        if (owner == null) return;
        synchronized (cells) {
            if ("PARTY_BATTLE".equals(owner)) {
                List<Cell> pool = kitPools.computeIfAbsent(owner, k -> new ArrayList<>());
                if (!pool.contains(cell)) pool.add(cell);
                return;
            }
            Kit kit = null;
            if (kitRegistry != null) {
                try {
                    kit = kitRegistry.getKit(owner);
                } catch (Throwable ignored) {}
            }
            if (kit != null && kit.requiresIsolation()) {
                List<Cell> pool = kitPools.computeIfAbsent(owner, k -> new ArrayList<>());
                if (!pool.contains(cell)) pool.add(cell);
            } else {
                // 킷이 삭제/격리 해제됐으면 풀과 소유권을 함께 회수한다 (kitPools 잔류/이중 풀링 방지).
                List<Cell> stalePool = kitPools.get(owner);
                if (stalePool != null) stalePool.remove(cell);
                cell.setOwnerKitId(null);
                if (!cell.isOccupied()) forceKeepChunksLoaded(cell, false);
            }
        }
    }


    /** 라운드 사이 정리. 복원 완료 후 onComplete 실행 (텔레포트 체이닝용). */
    public void cleanCellBetweenRounds(Cell cell, Runnable onComplete) {
        if (cell == null) {
            if (onComplete != null) onComplete.run();
            return;
        }
        sweepEntities(cell);
        cell.rollback().restore(plugin, world, onComplete);
    }

    /** 총 생성된 셀 개수 (모든 빌드 상태 포함). */
    public int cellCount() {
        synchronized (cells) {
            return cells.size();
        }
    }

    /** 풀에 포함된 (CHUNK_LOADING/BUILDING/READY) 셀 수. */
    public int poolSize() {
        return countInPool();
    }

    /** READY 상태 셀 수. */
    public int readyCount() {
        synchronized (cells) {
            int n = 0;
            for (Cell c : cells) if (c.isReady()) n++;
            return n;
        }
    }

    /** 현재 격리 전투에 점유된 셀 개수. */
    public int occupiedCount() {
        synchronized (cells) {
            int n = 0;
            for (Cell c : cells) if (c.isOccupied()) n++;
            return n;
        }
    }

    private int countInPool() {
        synchronized (cells) {
            int n = 0;
            for (Cell c : cells) {
                if (c.buildState() == Cell.BuildState.READY
                        || c.buildState() == Cell.BuildState.BUILDING
                        || c.buildState() == Cell.BuildState.CHUNK_LOADING) {
                    n++;
                }
            }
            return n;
        }
    }

    /**
     * [per-kit 풀용] 새 격리 셀을 해당 킷의 config로 즉시 생성.
     * 좌표는 글로벌 그리드(CELL_ORIGIN_X/Z + col*spacing) 기반. 풀 맵 등록은 호출부(startNewCellForKit)에서.
     */
    private Cell createCell(int index, Kit kit) {
        int col = index % CELL_COLUMNS;
        int row = index / CELL_COLUMNS;
        int cx = CELL_ORIGIN_X + col * config.cellSpacing();
        int cz = CELL_ORIGIN_Z + row * config.cellSpacing();
        int radius = kit != null ? kit.isolationRadius() : CELL_RADIUS;
        int fY = kit != null ? kit.floorY() : floorY;
        int thickness = kit != null ? kit.floorThickness() : 3;
        boolean barrier = kit != null && kit.isBarrierEnabled();
        boolean circle = kit != null && kit.isCircle();
        boolean underwater = kit != null && kit.isUnderwater();
        boolean clearInterior = !isVoidWorld(world);
        Cell cell = new Cell(index, world, cx, cz, radius, fY, bedrockY, 320, clearInterior);
        // 즉시 킷의 config로 초기화 — 첫 빌드부터 올바른 모양/크기/배리어/수중으로 만들어진다.
        cell.updateConfig(radius, barrier, circle, fY, thickness, underwater);
        applyPersistedCellMeta(cell);
        synchronized (cells) {
            cells.add(cell);
            cellArray = cells.toArray(new Cell[0]);
        }
        return cell;
    }

    private void applyPersistedCellMeta(Cell cell) {
        if (world == null || cell == null) return;
        synchronized (cellMetaLock) {
            if (persistedCellMeta.isEmpty()) {
                java.io.File metaFile = new java.io.File(world.getWorldFolder(), ".meteus_cells.properties");
                if (metaFile.exists()) {
                    try (java.io.FileInputStream fis = new java.io.FileInputStream(metaFile)) {
                        persistedCellMeta.load(fis);
                    } catch (Throwable ignored) {}
                }
            }
            String raw = persistedCellMeta.getProperty("cell." + cell.index());
            if (raw == null || raw.isBlank()) return;
            try {
                String[] parts = raw.split(",");
                if (parts.length < 6) return;
                int pr = Integer.parseInt(parts[0].trim());
                int pf = Integer.parseInt(parts[1].trim());
                int pt = Integer.parseInt(parts[2].trim());
                boolean pc = Boolean.parseBoolean(parts[3].trim());
                boolean pb = Boolean.parseBoolean(parts[4].trim());
                boolean pDirty = Boolean.parseBoolean(parts[5].trim());
                boolean pWater = parts.length >= 7 && Boolean.parseBoolean(parts[6].trim());
                if (pr != cell.radius() || pf != cell.floorY() || pt != cell.floorThickness()
                        || pc != cell.isCircle() || pb != cell.isBarrierEnabled() || pWater != cell.isUnderwater()) {
                    cell.setPriorGeometry(pr, pf, pt, pc, pb, pWater);
                }
                if (pDirty) {
                    cell.setClearInteriorOnce(true);
                }
            } catch (Throwable ignored) {}
        }
    }

    private void saveCellMeta(Cell cell, boolean dirty) {
        if (world == null || cell == null) return;
        String val = cell.radius() + "," + cell.floorY() + "," + cell.floorThickness()
                + "," + cell.isCircle() + "," + cell.isBarrierEnabled() + "," + dirty
                + "," + cell.isUnderwater();
        java.io.File metaFile = new java.io.File(world.getWorldFolder(), ".meteus_cells.properties");
        synchronized (cellMetaLock) {
            persistedCellMeta.setProperty("cell." + cell.index(), val);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(metaFile)) {
                persistedCellMeta.store(fos, "Meteus cell geometry/recovery state");
            } catch (Throwable ignored) {}
        }
    }

    /** 허브 대기자가 플랫폼에서 너무 멀리 벗어났는지 (야생 방랑 방지). */
    public boolean isOutsideHub(Location loc, int margin) {
        if (loc == null || loc.getWorld() == null || !loc.getWorld().equals(world)) return false;
        int dx = Math.abs(loc.getBlockX());
        int dz = Math.abs(loc.getBlockZ());
        int limit = platformRadius + Math.max(0, margin);
        return dx > limit || dz > limit;
    }

    public Cell cellAtGrid(int col, int row) {
        if (col < 0 || col >= CELL_COLUMNS || row < 0) return null;
        int index = row * CELL_COLUMNS + col;
        Cell[] arr = cellArray;
        if (arr == null || index < 0 || index >= arr.length) return null;
        return arr[index];
    }

    public Cell cellAt(int x, int y, int z) {
        int relX = x - CELL_ORIGIN_X;
        int relZ = z - CELL_ORIGIN_Z;
        int col = Math.floorDiv(relX + config.cellSpacing() / 2, config.cellSpacing());
        int row = Math.floorDiv(relZ + config.cellSpacing() / 2, config.cellSpacing());
        if (col < 0 || col >= CELL_COLUMNS || row < 0) return null;
        int index = row * CELL_COLUMNS + col;
        // 불변식: cells 리스트의 "위치" == Cell#index (createCell 이 nextIdx = cells.size() 로 만들고
        // 뒤에만 추가하기 때문). 그래서 아래처럼 cellArray 를 위치로 직접 인덱싱할 수 있다.
        // ⚠ cells 에서 원소를 중간 삭제하면 이후 위치가 모두 밀려 이 조회가 "다른 셀"을 반환한다.
        // 셀을 폐기해야 할 때는 리스트에서 빼지 말고(현재 청크 로드 실패 경로가 그렇게 한다),
        // 자리와 인덱스를 유지한 채 상태만 PENDING 으로 두어야 한다.
        Cell[] arr = cellArray;
        if (index < 0 || index >= arr.length) return null;
        Cell cell = arr[index];
        return (cell != null && cell.contains(x, y, z)) ? cell : null;
    }

    public Cell cellAt(Location loc) {
        if (loc.getWorld() != world) return null;
        return cellAt(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
    }

    /**
     * 셀 내 비-플레이어 엔티티 정리 (Paper 메인 스레드 동기).
     * 전월드 엔티티 순회(O(전체)) 대신 BoundingBox 쿼리(O(주변) + 청크 필터)로 스윕.
     * 스윕 범위는 Y=bedrock~320 (엘리트라 이탈·상공 체류물 포함).
     */
    private void sweepEntities(Cell cell) {
        if (cell == null || world == null) return;
        int r = cell.radius();
        int ccx = cell.centerX();
        int ccz = cell.centerZ();
        try {
            org.bukkit.util.BoundingBox box = new org.bukkit.util.BoundingBox(
                    ccx - r - 8, bedrockY, ccz - r - 8,
                    ccx + r + 8, 320, ccz + r + 8);
            for (Entity e : world.getNearbyEntities(box, e -> !(e instanceof Player))) {
                try {
                    e.remove();
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    /**
     * 허브 플랫폼 동기 빌드 (Paper 메인 스레드, onEnable 시점).
     * <ul>
     *   <li>바닥 전층: 최저 Y(-64)에 베드락 1겹, 그 위부터 floorY-1까지 흙, floorY에 잔디 블록.</li>
     *   <li>방벽: 경계에서 두께 3칸, floorY+1 ~ ceilingY(150)까지 배리어로 완전 밀폐
     *       (보이드/야생 이탈·외부 투사체 차단). 배리어는 투명하므로 시야/포션 궤적 방해 없음.</li>
     *   <li>천장: ceilingY에 배리어 1겹 (윗베드락 낙하/엔더진주 탈출 차단).</li>
     * </ul>
     */
    private void buildHubPlatform() {
        int hubRadius = platformRadius;
        int wallThickness = 3;
        // VoidArenaGenerator 와 동일한 공식. (floorY 가 150 이상이면 허브 천장이 바닥을 덮어써
        // 벽이 0칸만 만들어지던 버그 방지)
        int ceilingY = Math.min(319, Math.max(150, floorY + 18));
        int outer = hubRadius + wallThickness;
        final boolean voidWorld = isVoidWorld(world);
        boolean hubBuildFailed = false;

        // 허브는 한 번만 만들면 되므로 마커로 재부팅 시 블록 순회를 생략한다.
        java.io.File hubMarker = new java.io.File(world.getWorldFolder(), ".meteus_hub");
        String hubSignature = platformRadius + "_" + floorY + "_" + bedrockY;
        boolean hubAlreadyBuilt = false;
        try {
            hubAlreadyBuilt = hubMarker.exists()
                    && hubSignature.equals(java.nio.file.Files.readString(hubMarker.toPath()).trim());
        } catch (Throwable ignored) {}
        if (hubAlreadyBuilt) {
            // 청크 force-load는 서버 재시작마다 다시 설정해야 한다.
            int minCx = (-outer) >> 4;
            int maxCx = outer >> 4;
            int minCz = (-outer) >> 4;
            int maxCz = outer >> 4;
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    try {
                        com.meteus.util.ChunkTickets.add(world, cx, cz, plugin, "arena-hub", com.meteus.util.ChunkTickets.Kind.FORCE);
                    } catch (Throwable ignored) {}
                }
            }
            plugin.getLogger().info("[Arena] 허브 플랫폼이 이미 구축되어 있어 재생성을 생략합니다 (marker).");
            return;
        }

        int minChunkX = (-outer) >> 4;
        int maxChunkX = outer >> 4;
        int minChunkZ = (-outer) >> 4;
        int maxChunkZ = outer >> 4;
        int minWorldY = bedrockY;
        // 마커는 있는데 서명이 다르면 "설정이 바뀌어 다시 그리는" 경우다. 이때는 이전 설정으로
        // 이미 깔려 있는 블록(예: 예전 반경의 배리어 링)을 반드시 지워야 한다. 보이드 월드는
        // 내부가 원래 공기라 첫 빌드에서는 아래 공기 청소를 생략하지만, 재생성에서는 생략하면
        // 반경을 늘렸을 때 예전 링이 새 허브 안에 보이지 않는 벽으로 남는다.
        final boolean rebuildOnChangedSignature = !hubAlreadyBuilt && hubMarker.exists();
        // 반경이 줄어든 경우: 새 반경 밖에는 예전 허브(잔디 바닥·배리어 링)가 그대로 남아 "끝없는 평지"로 보인다.
        // 아래 재빌드는 새 반경 안쪽만 다시 그리므로, 바깥 옛 지형은 따로 틱 분할로 치운다.
        final int[] oldGeometry = rebuildOnChangedSignature ? parseHubSignature(hubMarker) : null;
        final boolean shrinkCleanup = oldGeometry != null && oldGeometry[0] > hubRadius;
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                try {
                    org.bukkit.Chunk c = world.getChunkAt(cx, cz);
                    try {
                        com.meteus.util.ChunkTickets.add(world, cx, cz, plugin, "arena-hub", com.meteus.util.ChunkTickets.Kind.FORCE);
                    } catch (Throwable ignored) {
                    }
                    int startX = Math.max(-outer, cx << 4);
                    int endX = Math.min(outer, (cx << 4) + 15);
                    int startZ = Math.max(-outer, cz << 4);
                    int endZ = Math.min(outer, (cz << 4) + 15);
                    for (int x = startX; x <= endX; x++) {
                        int lx = x & 15;
                        for (int z = startZ; z <= endZ; z++) {
                            int lz = z & 15;
                            int ax = Math.abs(x);
                            int az = Math.abs(z);
                            boolean inside = ax <= hubRadius && az <= hubRadius;
                            boolean inWallRing = (ax > hubRadius && ax <= outer) || (az > hubRadius && az <= outer);
                            if (inside) {
                                // 바닥 전층: 베드락 1겹 + 흙 + 잔디.
                                org.bukkit.block.Block floorBlock = c.getBlock(lx, minWorldY, lz);
                                if (floorBlock.getType() != Material.BEDROCK) {
                                    floorBlock.setType(Material.BEDROCK, false);
                                }
                                for (int y = minWorldY + 1; y < floorY; y++) {
                                    org.bukkit.block.Block fill = c.getBlock(lx, y, lz);
                                    if (fill.getType() != Material.DIRT) {
                                        fill.setType(Material.DIRT, false);
                                    }
                                }
                                org.bukkit.block.Block surface = c.getBlock(lx, floorY, lz);
                                if (surface.getType() != Material.GRASS_BLOCK) {
                                    surface.setType(Material.GRASS_BLOCK, false);
                                }
                                // 내부 공기 (바닥 위 ~ 천장 아래).
                                // 보이드 월드는 이미 전부 공기이므로 수백만 회의 getBlock/setType을 생략.
                                if (!voidWorld || rebuildOnChangedSignature) {
                                    for (int y = floorY + 1; y < ceilingY; y++) {
                                        org.bukkit.block.Block inner = c.getBlock(lx, y, lz);
                                        if (inner.getType() != Material.AIR) {
                                            inner.setType(Material.AIR, false);
                                        }
                                    }
                                }
                            }
                            if (inWallRing) {
                                // 방벽: 두께 3칸, 바닥 위부터 천장까지 배리어.
                                for (int y = floorY + 1; y <= ceilingY; y++) {
                                    org.bukkit.block.Block wall = c.getBlock(lx, y, lz);
                                    if (wall.getType() != Material.BARRIER) {
                                        wall.setType(Material.BARRIER, false);
                                    }
                                }
                            }
                            if (ax <= outer && az <= outer) {
                                // 천장: 배리어 1겹 (경계 포함 전체).
                                org.bukkit.block.Block ceilBlock = c.getBlock(lx, ceilingY, lz);
                                if (ceilBlock.getType() != Material.BARRIER) {
                                    ceilBlock.setType(Material.BARRIER, false);
                                }
                            }
                            if (!inside && !voidWorld) {
                                // 밖(방벽 바깥): 방벽 위 잔여 블록만 정리. 보이드는 생략.
                                for (int y = ceilingY + 1; y <= ceilingY + 10; y++) {
                                    org.bukkit.block.Block above = c.getBlock(lx, y, lz);
                                    if (above.getType() != Material.AIR) {
                                        above.setType(Material.AIR, false);
                                    }
                                }
                            }
                        }
                    }
                    // 허브 내 비-플레이어 엔티티 정리
                    try {
                        for (Entity e : c.getEntities()) {
                            if (!(e instanceof Player)
                                    && Math.abs(e.getLocation().getBlockX()) <= hubRadius
                                    && Math.abs(e.getLocation().getBlockZ()) <= hubRadius) {
                                e.remove();
                            }
                        }
                    } catch (Throwable ignored) {}
                } catch (Throwable t) {
                    hubBuildFailed = true;
                    plugin.getLogger().warning("[Arena] Error building hub chunk at (" + cx + ", " + cz + "): " + t.getMessage());
                }
            }
        }
        if (hubBuildFailed) {
            // 일부 청크가 실패했다면 마커를 남기지 않는다 — 다음 기동에서 다시 시도해야 한다.
            plugin.getLogger().warning("[Arena] 허브 빌드 일부 실패 — 마커를 기록하지 않습니다(다음 기동 시 재시도).");
        } else if (shrinkCleanup) {
            // 옛 지형 정리가 끝난 뒤에만 마커를 갱신한다. 도중에 서버가 꺼지면 다음 기동에서 다시 정리한다.
            scheduleOldHubCleanup(oldGeometry[0], oldGeometry[1], outer, hubMarker, hubSignature);
        } else {
            try {
                java.nio.file.Files.writeString(hubMarker.toPath(), hubSignature);
            } catch (Throwable ignored) {}
        }
        plugin.getLogger().info("[Arena] 허브 빌드 완료: " + (hubRadius * 2 + 1) + "x" + (hubRadius * 2 + 1)
                + " 평지 (바닥 y=" + floorY + ", 베드락 y=" + minWorldY + ", 방벽 두께 " + wallThickness
                + ", 천장 y=" + ceilingY + ").");
    }

    /** 마커 "반경_바닥Y_베드락Y" → {반경, 바닥Y}. 읽을 수 없으면 null. */
    private static int[] parseHubSignature(java.io.File marker) {
        try {
            String[] parts = java.nio.file.Files.readString(marker.toPath()).trim().split("_");
            if (parts.length < 2) return null;
            return new int[]{Integer.parseInt(parts[0]), Integer.parseInt(parts[1])};
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 줄어든 허브 바깥의 옛 지형(바닥층·방벽 링·천장)을 치운다.
     * 틱당 약 20ms 예산으로 청크 단위로 나눠 처리해 메인 스레드가 오래 멈추지 않는다.
     */
    private void scheduleOldHubCleanup(int oldRadius, int oldFloorY, int newOuter,
                                       java.io.File marker, String newSignature) {
        final int oldOuter = oldRadius + 3;
        final int oldCeil = Math.max(150, oldFloorY + 18);
        final java.util.ArrayDeque<int[]> todo = new java.util.ArrayDeque<>();
        for (int cx = (-oldOuter) >> 4; cx <= oldOuter >> 4; cx++) {
            for (int cz = (-oldOuter) >> 4; cz <= oldOuter >> 4; cz++) {
                int sx = cx << 4, sz = cz << 4;
                boolean fullyInsideNew = sx >= -newOuter && sx + 15 <= newOuter
                        && sz >= -newOuter && sz + 15 <= newOuter;
                if (!fullyInsideNew) todo.add(new int[]{cx, cz});
            }
        }
        plugin.getLogger().info("[Arena] 허브 반경 축소(" + oldRadius + " → " + (newOuter - 3)
                + ") — 바깥 옛 지형 정리 시작 (청크 " + todo.size() + "개, 틱 분할).");
        final org.bukkit.scheduler.BukkitTask[] cleanupHolder = new org.bukkit.scheduler.BukkitTask[1];
        cleanupHolder[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long deadline = System.nanoTime() + 20_000_000L;
            while (!todo.isEmpty() && System.nanoTime() < deadline) {
                int[] c = todo.poll();
                try {
                    clearOldHubChunk(c[0], c[1], oldRadius, oldFloorY, oldCeil, newOuter);
                } catch (Throwable t) {
                    plugin.getLogger().warning("[Arena] 옛 허브 정리 실패 (" + c[0] + ", " + c[1] + "): " + t.getMessage());
                }
            }
            if (todo.isEmpty()) {
                if (cleanupHolder[0] != null) cleanupHolder[0].cancel();
                oldHubCleanupTask = null;
                try {
                    java.nio.file.Files.writeString(marker.toPath(), newSignature);
                } catch (Throwable ignored) {}
                plugin.getLogger().info("[Arena] 옛 허브 지형 정리 완료.");
            }
        }, 1L, 1L);
        oldHubCleanupTask = cleanupHolder[0];
    }

    private void clearOldHubChunk(int cx, int cz, int oldRadius, int oldFloorY, int oldCeil, int newOuter) {
        final int oldOuter = oldRadius + 3;
        org.bukkit.Chunk chunk = world.getChunkAt(cx, cz);
        for (int lx = 0; lx < 16; lx++) {
            int ax = Math.abs((cx << 4) + lx);
            for (int lz = 0; lz < 16; lz++) {
                int az = Math.abs((cz << 4) + lz);
                if (ax <= newOuter && az <= newOuter) continue;   // 새 허브 영역은 방금 다시 그렸다
                if (ax > oldOuter || az > oldOuter) continue;     // 옛 허브 밖
                for (int y = bedrockY; y <= oldFloorY; y++) clearToAir(chunk, lx, y, lz);
                if (ax > oldRadius || az > oldRadius) {
                    for (int y = oldFloorY + 1; y <= oldCeil; y++) clearToAir(chunk, lx, y, lz);
                } else {
                    clearToAir(chunk, lx, oldCeil, lz);
                }
            }
        }
    }

    private static void clearToAir(org.bukkit.Chunk chunk, int lx, int y, int lz) {
        org.bukkit.block.Block b = chunk.getBlock(lx, y, lz);
        if (b.getType() != Material.AIR) b.setType(Material.AIR, false);
    }

    private void buildSumoPlatform() {
        if (world == null) return;
        int cx = 500;
        int cz = 0;
        int radius = 13;
        int thickness = 3;

        java.io.File sumoMarker = new java.io.File(world.getWorldFolder(), ".meteus_sumo");
        String sumoSignature = radius + "_" + floorY + "_" + thickness;
        String previousSignature = null;
        try {
            if (sumoMarker.exists()) {
                previousSignature = java.nio.file.Files.readString(sumoMarker.toPath()).trim();
            }
        } catch (Throwable ignored) {}
        boolean alreadyBuilt = sumoSignature.equals(previousSignature);

        int minChunkX = (cx - radius - 2) >> 4;
        int maxChunkX = (cx + radius + 2) >> 4;
        int minChunkZ = (cz - radius - 2) >> 4;
        int maxChunkZ = (cz + radius + 2) >> 4;
        for (int chX = minChunkX; chX <= maxChunkX; chX++) {
            for (int chZ = minChunkZ; chZ <= maxChunkZ; chZ++) {
                try {
                    world.getChunkAt(chX, chZ);
                    com.meteus.util.ChunkTickets.add(world, chX, chZ, plugin, "arena-sumo", com.meteus.util.ChunkTickets.Kind.FORCE);
                } catch (Throwable ignored) {}
            }
        }

        if (alreadyBuilt) {
            plugin.getLogger().info("[Arena] 스모 플랫폼이 이미 구축되어 있어 재생성을 생략합니다 (marker).");
            return;
        }

        boolean sumoBuildFailed = false;
        int[] previous = parseSumoSignature(previousSignature);
        if (previous != null) {
            try {
                clearSumoDisc(previous[0], cx, cz, previous[1], previous[2]);
            } catch (Throwable t) {
                sumoBuildFailed = true;
                plugin.getLogger().warning("[Arena] Error clearing previous sumo platform: " + t.getMessage());
            }
        }

        double rSq = (radius + 0.5) * (radius + 0.5);
        for (int chX = minChunkX; chX <= maxChunkX && !sumoBuildFailed; chX++) {
            for (int chZ = minChunkZ; chZ <= maxChunkZ; chZ++) {
                try {
                    org.bukkit.Chunk c = world.getChunkAt(chX, chZ);
                    int startX = Math.max(cx - radius - 2, chX << 4);
                    int endX = Math.min(cx + radius + 2, (chX << 4) + 15);
                    int startZ = Math.max(cz - radius - 2, chZ << 4);
                    int endZ = Math.min(cz + radius + 2, (chZ << 4) + 15);

                    for (int x = startX; x <= endX; x++) {
                        int lx = x & 15;
                        double dx = x - cx;
                        for (int z = startZ; z <= endZ; z++) {
                            int lz = z & 15;
                            double dz = z - cz;
                            boolean inside = (dx * dx + dz * dz) <= rSq;

                            if (inside) {
                                for (int y = floorY - thickness + 1; y < floorY; y++) {
                                    org.bukkit.block.Block b = c.getBlock(lx, y, lz);
                                    if (b.getType() != Material.SMOOTH_STONE) {
                                        b.setType(Material.SMOOTH_STONE, false);
                                    }
                                }
                                org.bukkit.block.Block top = c.getBlock(lx, floorY, lz);
                                if (top.getType() != Material.SMOOTH_QUARTZ) {
                                    top.setType(Material.SMOOTH_QUARTZ, false);
                                }
                            }
                        }
                    }
                } catch (Throwable t) {
                    sumoBuildFailed = true;
                    plugin.getLogger().warning("[Arena] Error building sumo platform chunk at (" + chX + ", " + chZ + "): " + t.getMessage());
                    break;
                }
            }
        }

        if (sumoBuildFailed) {
            // 허브 플랫폼과 같이, 일부만 만들어진 상태를 완료로 기록하지 않는다.
            plugin.getLogger().warning("[Arena] 스모 플랫폼 빌드 일부 실패 — 마커를 기록하지 않습니다(다음 기동 시 재시도).");
            return;
        }
        try {
            java.nio.file.Files.writeString(sumoMarker.toPath(), sumoSignature);
        } catch (Throwable ignored) {}
        plugin.getLogger().info("[Arena] 고정 스모 플랫폼(반경 13m 원형) 빌드 완료.");
    }

    /** 서명이 바뀐 스모 원반을 지운다. 돌/석영만 걷어 내므로 다른 블록은 남긴다. */
    private void clearSumoDisc(int radius, int cx, int cz, int discFloorY, int discThickness) {
        double rSq = (radius + 0.5) * (radius + 0.5);
        int minChunkX = (cx - radius - 2) >> 4;
        int maxChunkX = (cx + radius + 2) >> 4;
        int minChunkZ = (cz - radius - 2) >> 4;
        int maxChunkZ = (cz + radius + 2) >> 4;
        int minY = discFloorY - discThickness + 1;
        int maxY = discFloorY;
        for (int chX = minChunkX; chX <= maxChunkX; chX++) {
            for (int chZ = minChunkZ; chZ <= maxChunkZ; chZ++) {
                org.bukkit.Chunk c = world.getChunkAt(chX, chZ);
                int startX = Math.max(cx - radius - 2, chX << 4);
                int endX = Math.min(cx + radius + 2, (chX << 4) + 15);
                int startZ = Math.max(cz - radius - 2, chZ << 4);
                int endZ = Math.min(cz + radius + 2, (chZ << 4) + 15);
                for (int x = startX; x <= endX; x++) {
                    int lx = x & 15;
                    double dx = x - cx;
                    for (int z = startZ; z <= endZ; z++) {
                        int lz = z & 15;
                        double dz = z - cz;
                        if ((dx * dx + dz * dz) > rSq) continue;
                        for (int y = minY; y <= maxY; y++) {
                            org.bukkit.block.Block block = c.getBlock(lx, y, lz);
                            Material type = block.getType();
                            if (type == Material.SMOOTH_STONE || type == Material.SMOOTH_QUARTZ) {
                                block.setType(Material.AIR, false);
                            }
                        }
                    }
                }
            }
        }
    }

    private static int[] parseSumoSignature(String signature) {
        if (signature == null || signature.isEmpty()) return null;
        String[] parts = signature.split("_");
        if (parts.length != 3) return null;
        try {
            int radius = Integer.parseInt(parts[0]);
            int discFloor = Integer.parseInt(parts[1]);
            int thickness = Integer.parseInt(parts[2]);
            if (radius < 1 || radius > 4096 || thickness < 1 || thickness > 128
                    || discFloor < -2048 || discFloor > 2048) {
                return null;
            }
            return new int[]{radius, discFloor, thickness};
        } catch (NumberFormatException e) {
            return null;
        }
    }

}
