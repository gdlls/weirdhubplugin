package com.meteus.uhc;

import com.meteus.game.MatchSpawns;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.lobby.LobbyService;
import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * UHC 500x500 오픈월드 서비스.
 * - 단일 고정 시드(FIXED_MAP_SEED)를 기반으로 영구 고정된 바닐라 자연 지형 유지.
 * - 마을/저택/고대 도시/시련의 방/폐허 차원문 등 구조물 생성 ON.
 * - 몹 자연 생성(괴물/동물) 엔진 레벨 및 리스너 레벨 완전 차단.
 * - 500x500 월드보더로 외곽을 막고, Y=202 고도 제한으로 천장을 대체한다.
 *   (예전 3겹 배리어 블록 300만 개를 쌓던 부트 작업을 제거해 첫 부팅/재시작 렉을 없앴다.)
 * - 10분 주기 리셋 시 월드 재생성 없이, 유저 설치/파괴 블록만 0초대 원자적 롤백(원상복구).
 * - UHC 킷 자동 지급 및 무한 리필.
 */
public final class UHCService {

    public static final String WORLD_NAME = "uhc_world";
    /** 난투장 월드보더 한 변. {@code WorldBorder#setSize} 에 그대로 넣는 직경이다. */
    public static final int MAP_SIZE = 500;
    public static final int HALF_SIZE = MAP_SIZE / 2; // 250
    /**
     * 맵 중심 Z. 보더 중심은 (0, -116), 플레이 범위는 x -250~250, z -366~134.
     */
    public static final int CENTER_Z = -116;
    public static final int MIN_Z = CENTER_Z - HALF_SIZE; // -366
    public static final int MAX_Z = CENTER_Z + HALF_SIZE; // 134
    /** 지상 최고 고도. 이 위로는 이동/텔레포트가 차단된다. */
    public static final int MAX_Y = 202;
    public static final int RESET_INTERVAL_SECONDS = 600; // 10분
    /**
     * 고정 시드. 플레이 보더는 500x500 이고, 시드 자체는 바꾸지 않는다.
     */
    public static final long FIXED_MAP_SEED = 8500081009970950196L;
    /** 맵 세대. 값을 올리면 기존 uhc_world 를 백업하고 새 시드로 재생성한다. */
    public static final int MAP_VERSION = 2;
    private static final String MAP_VERSION_FILE = ".meteus_map_version";

    private final Plugin plugin;
    private final KitRegistry kitRegistry;
    private final LobbyService lobbyService;
    private final UHCRollbackService rollbackService;
    private final Random random = new Random();

    private enum ArchiveStatus {
        UP_TO_DATE,
        CREATED_OR_ARCHIVED,
        LOCKED_KEEP_EXISTING
    }

    private World uhcWorld;
    private final AtomicInteger secondsUntilReset = new AtomicInteger(RESET_INTERVAL_SECONDS);
    private volatile boolean isResetting = false;
    private BukkitTask resetTask;
    private final java.util.Set<java.util.UUID> joiningUsers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Map<Long, Integer> spawnChunkRefs = new java.util.HashMap<>();

    public UHCService(Plugin plugin, KitRegistry kitRegistry, LobbyService lobbyService) {
        this.plugin = plugin;
        this.kitRegistry = kitRegistry;
        this.lobbyService = lobbyService;
        this.rollbackService = new UHCRollbackService();
    }

    public void shutdown() {
        if (pregenService != null) {
            pregenService.stop();
        }
        if (resetTask != null && !resetTask.isCancelled()) {
            resetTask.cancel();
        }
        if (rollbackService != null) {
            rollbackService.cancel();
            if (uhcWorld != null) {
                rollbackService.restoreAllSync(uhcWorld);
            }
        }
        if (uhcWorld != null) {
            try {
                com.meteus.util.ChunkTickets.removeAll(uhcWorld, plugin);
            } catch (Throwable ignored) {}
        }
        spawnPool.clear();
        spawnChunkRefs.clear();
        joiningUsers.clear();
    }

    public void init() {
        loadOrCreateUhcWorld();
        startResetTimer();
        refillSpawnPool();
        startPregen();
    }

    private UHCPregenService pregenService;

    /**
     * 월드보더 + 시야 여유분을 끝까지 생성해 둔다. 이미 끝난 맵은 마커만 확인하고 바로 돌아온다.
     * 여유분 기본값은 (서버 시야 거리 + 2) 청크라 보더 끝에서 바깥을 봐도 새 지형 생성이 일어나지 않는다.
     */
    private void startPregen() {
        if (uhcWorld == null || plugin == null) return;
        boolean enabled = true;
        int concurrency = 8;
        int margin = -1;
        long seed = FIXED_MAP_SEED;
        try {
            enabled = plugin.getConfig().getBoolean("uhc.pregen.enabled", true);
            concurrency = plugin.getConfig().getInt("uhc.pregen.concurrency", 8);
            margin = plugin.getConfig().getInt("uhc.pregen.margin-chunks", -1);
            seed = plugin.getConfig().getLong("uhc.seed", FIXED_MAP_SEED);
        } catch (Throwable ignored) {}
        if (!enabled) return;
        if (margin < 0) {
            margin = Math.max(uhcWorld.getViewDistance(), Bukkit.getViewDistance()) + 2;
        }
        pregenService = new UHCPregenService(plugin, uhcWorld, mapSignature(seed),
                -HALF_SIZE, HALF_SIZE, MIN_Z, MAX_Z, margin, concurrency);
        pregenService.start();
    }

    public World uhcWorld() {
        return uhcWorld;
    }

    public UHCRollbackService rollbackService() {
        return rollbackService;
    }

    public boolean isUhcWorld(World world) {
        return world != null && uhcWorld != null && world.equals(uhcWorld);
    }

    public int getSecondsUntilReset() {
        return secondsUntilReset.get();
    }

    public boolean isResetting() {
        return isResetting;
    }

    /**
     * UHC 월드 로드 또는 최초 1회 생성.
     * - 고정 시드(FIXED_MAP_SEED / uhc.seed)를 적용하여 모든 바이옴이 인근에 밀집된 최상의 맵 환경 보장.
     * - 구조물(마을/정글 피라미드/고대 도시/시련의 방 등) 생성 ON, 몹 자연 생성 차단.
     * - 500x500 월드보더 + Y=202 고도 제한으로 외곽/천장을 즉시 처리 (블록 300만 개 설치 없음).
     */
    private void loadOrCreateUhcWorld() {
        long seed = FIXED_MAP_SEED;
        try {
            if (plugin != null && plugin.getConfig() != null) {
                seed = plugin.getConfig().getLong("uhc.seed", FIXED_MAP_SEED);
            }
        } catch (Throwable ignored) {}

        // 기존 월드가 이전 세대(500x500/구조물 없음/예전 시드)라면 폴더를 백업하고 새로 만든다.
        // 삭제하지 않고 이름만 바꿔 보관하므로 되돌릴 수 있다.
        ArchiveStatus archiveStatus = archiveOutdatedWorld(seed);

        WorldCreator creator = new WorldCreator(WORLD_NAME);
        creator.environment(World.Environment.NORMAL);
        creator.generateStructures(true); // 마을/저택/고대 도시/시련의 방 등 모든 구조물 생성
        creator.seed(seed); // 모든 바이옴 고정 시드 적용
        uhcWorld = creator.createWorld();

        if (uhcWorld != null) {
            applyWorldSettings(uhcWorld);
            rollbackService.purgeEntities(uhcWorld);
            if (archiveStatus == ArchiveStatus.CREATED_OR_ARCHIVED) {
                writeMapVersion(uhcWorld, seed);
            } else if (archiveStatus == ArchiveStatus.LOCKED_KEEP_EXISTING) {
                plugin.getLogger().severe("[UHC] 구버전 난투장 폴더를 백업하지 못했습니다. 기존 맵을 그대로 사용하며 맵 버전 마커를 갱신하지 않습니다.");
            }
            plugin.getLogger().info("[UHC] UHC 올-바이옴 자연맵 로드 완료: " + uhcWorld.getName() + " (고정 시드: " + seed
                    + ", 크기: " + MAP_SIZE + "x" + MAP_SIZE + ", 구조물 ON, 월드보더 " + MAP_SIZE + ")");
        } else {
            plugin.getLogger().severe("[UHC] UHC 월드를 생성할 수 없습니다!");
        }
        prepareFallbackSpawn();
    }

    /**
     * 이전 맵(마커 없음/구버전)을 감지하면 월드를 언로드한 뒤 폴더명을 백업으로 바꾼다.
     * Paper 26 의 새 차원 저장 구조(<overworld>/dimensions/minecraft/uhc_world)까지 찾아서 처리한다.
     */
    private ArchiveStatus archiveOutdatedWorld(long seed) {
        File dir = resolveWorldFolder();
        if (dir == null) return ArchiveStatus.CREATED_OR_ARCHIVED; // 아직 월드가 없음 → 새로 생성

        String wanted = mapSignature(seed);
        File marker = new File(dir, MAP_VERSION_FILE);
        String current = "";
        if (marker.isFile()) {
            try {
                current = java.nio.file.Files.readString(marker.toPath()).trim();
            } catch (Throwable ignored) {}
        }
        if (wanted.equals(current)) return ArchiveStatus.UP_TO_DATE;

        World loaded = Bukkit.getWorld(WORLD_NAME);
        if (loaded != null) {
            if (!Bukkit.unloadWorld(loaded, true)) {
                plugin.getLogger().severe("[UHC] 구버전 난투장 월드를 언로드하지 못해(접속자 등) 백업을 건너뜁니다.");
                return ArchiveStatus.LOCKED_KEEP_EXISTING;
            }
            uhcWorld = null;
        }
        File backup = new File(dir.getParentFile(), dir.getName() + "_backup_v" + (current.isEmpty() ? "1" : current)
                .replace(':', '_') + "_" + System.currentTimeMillis());
        if (dir.renameTo(backup)) {
            plugin.getLogger().info("[UHC] 구버전 난투장 맵을 백업하고 새 맵을 생성합니다: " + backup.getName());
            return ArchiveStatus.CREATED_OR_ARCHIVED;
        }
        plugin.getLogger().severe("[UHC] 구버전 난투장 맵 백업 실패(파일 잠김). 기존 맵을 그대로 사용합니다: "
                + dir.getAbsolutePath());
        return ArchiveStatus.LOCKED_KEEP_EXISTING;
    }

    /**
     * Bukkit.getWorldContainer() 는 서버 루트를 가리키고, Paper 26 은 차원 월드를
     * <overworld folder>/dimensions/minecraft/<name> 에 저장한다. 두 레이아웃을 모두 찾는다.
     */
    private File resolveWorldFolder() {
        World loaded = Bukkit.getWorld(WORLD_NAME);
        if (loaded != null) return loaded.getWorldFolder();

        File container = Bukkit.getWorldContainer();
        if (container != null) {
            File direct = new File(container, WORLD_NAME);
            if (direct.isDirectory()) return direct;
        }

        for (World world : Bukkit.getWorlds()) {
            File folder = world.getWorldFolder();
            if (folder == null) continue;
            // Paper 26: <world>/dimensions/minecraft/<dimension> 의 형제 폴더가 uhc_world 다.
            File parent = folder.getParentFile();
            if (parent != null) {
                File sibling = new File(parent, WORLD_NAME);
                if (sibling.isDirectory()) return sibling;
            }
            // 구형 레이아웃: 월드 폴더 바로 아래에 차원 폴더가 있는 경우.
            File child = new File(folder, "dimensions/minecraft/" + WORLD_NAME);
            if (child.isDirectory()) return child;
        }

        if (container != null) {
            File fallback = new File(container, "dimensions/minecraft/" + WORLD_NAME);
            if (fallback.isDirectory()) return fallback;
        }
        return null;
    }

    private String mapSignature(long seed) {
        int version = MAP_VERSION;
        try {
            if (plugin != null && plugin.getConfig() != null) {
                version = plugin.getConfig().getInt("uhc.map-version", MAP_VERSION);
            }
        } catch (Throwable ignored) {}
        return version + ":" + seed;
    }

    private void writeMapVersion(World world, long seed) {
        if (world == null) return;
        try {
            File dir = world.getWorldFolder();
            if (!dir.exists()) dir.mkdirs();
            java.nio.file.Files.writeString(new File(dir, MAP_VERSION_FILE).toPath(), mapSignature(seed));
        } catch (Throwable t) {
            plugin.getLogger().warning("[UHC] 맵 버전 마커 저장 실패: " + t.getMessage());
        }
    }

    private void applyWorldSettings(World w) {
        // 3겹 배리어 블록 대신 월드보더로 500x500 외곽을 즉시 막는다.
        // 블록 300만 개를 첫 부팅에 설치/저장하던 병목(수 분 소요)을 제거했다.
        try {
            org.bukkit.WorldBorder border = w.getWorldBorder();
            border.setCenter(0.0, CENTER_Z);
            border.setSize(MAP_SIZE);
            border.setWarningDistance(5);
            border.setWarningTime(0);
            border.setDamageAmount(0.0);
            border.setDamageBuffer(0.0);
        } catch (Throwable t) {
            plugin.getLogger().warning("[UHC] 월드보더 설정 실패: " + t.getMessage());
        }
        w.setDifficulty(Difficulty.HARD);
        w.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
            w.setGameRule(GameRules.NATURAL_HEALTH_REGENERATION, false); // UHC 자연 회복 OFF
        w.setGameRule(GameRules.ADVANCE_TIME, true);
        w.setGameRule(GameRules.ADVANCE_WEATHER, false);
        // 난투장은 킷 전투다. 끄면 처치할 때마다 상대 인벤토리가 바닥에 전부 떨어진다.
        w.setGameRule(GameRules.KEEP_INVENTORY, true);
        w.setGameRule(GameRules.SHOW_DEATH_MESSAGES, true);
        // 발전 과제 토스트/달성 채팅 알림 금지.
        w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        w.setGameRule(GameRules.SPAWN_MOBS, false); // 몹 스폰 OFF
        // 난투장은 넓은 오픈월드라 위치 표시줄을 켠다.
        w.setGameRule(GameRules.LOCATOR_BAR, true);
        w.setSpawnFlags(false, false); // 바닐라 몹 스폰 틱(몬스터/동물) 완전 차단
        w.setStorm(false);
        w.setThundering(false);
        w.setTime(1000);
    }

    private void startResetTimer() {
        resetTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (secondsUntilReset.decrementAndGet() <= 0) {
                resetUhcMap();
            }
        }, 20L, 20L);
    }

    /**
     * 10분 주기 맵 원상복구 (최적화 롤백):
     * - 월드를 언로드/삭제하지 않고 고정 맵 유지.
     * - 사용자가 설치/파괴/변형한 블록만 초고속(수 ms)으로 원본 복원.
     * - 바닥에 떨어진 잔여 아이템 및 화살 완전 정리.
     * - 참가자 위치와 상태는 유지.
     */
    public synchronized void resetUhcMap() {
        secondsUntilReset.set(RESET_INTERVAL_SECONDS);
        if (isResetting) return;
        // 블록 변경 기록이 없어도 리셋 주기에는 잔여 드랍/화살/몹을 정리한다.
        // (블록 복원 작업만 생략하고, 엔티티 정리는 README의 10분 리셋 계약대로 유지)
        if (rollbackService.isEmpty()) {
            rollbackService.purgeEntities(uhcWorld);
            return;
        }

        isResetting = true;

        plugin.getLogger().info("[UHC] 10분 주기 맵 원상복구(초기화) 시작!");
        if (uhcWorld != null) {
            for (Player player : uhcWorld.getPlayers()) {
                player.sendMessage(Text.legacy("§e[난투장] 변경된 블록을 초기화하고 있습니다."));
            }
        }

        try {
            rollbackService.rollbackAll(plugin, uhcWorld, () -> {
                plugin.getLogger().info("[UHC] 맵 원상복구 완료! (지형 고정 유지, 소요시간 0초대, 랙 없음)");
                secondsUntilReset.set(RESET_INTERVAL_SECONDS);
                isResetting = false;
            });
        } catch (Throwable t) {
            // 예외로 완료 콜백이 실행되지 않으면 isResetting 이 true 로 고정되어
            // 이후 모든 참가가 "맵 초기화 중"으로 영구 차단된다.
            isResetting = false;
            plugin.getLogger().log(java.util.logging.Level.SEVERE,
                    "[UHC] 맵 원상복구 요청 실패 — 초기화 플래그를 해제합니다.", t);
        }
    }

    /**
     * 플레이어를 UHC 월드의 안전한 지표면으로 입장시키고 UHC 킷을 지급합니다.
     */
    public void joinUhc(Player player) {
        if (player == null || !player.isOnline()) return;
        if (!joiningUsers.add(player.getUniqueId())) return;
        joinUhcAttempt(player, 0);
    }

    private boolean canEnterUhc(Player player) {
        if (uhcWorld == null || isResetting) {
            player.sendMessage(Text.legacy("§c현재 난투장 맵 초기화 중입니다. 잠시 후 다시 시도해주세요."));
            return false;
        }
        var wp = com.meteus.MeteusPlugin.getInstance();
        if (wp != null && wp.ffaManager() != null) {
            if (wp.ffaManager().isInFight(player)) {
                player.sendMessage(Text.legacy("§c전투 중에는 난투장으로 이동할 수 없습니다."));
                return false;
            }
            if (wp.ffaManager().isSpectating(player)) {
                player.sendMessage(Text.legacy("§c관전 중에는 난투장으로 이동할 수 없습니다. (/spectate 종료 후 이용)"));
                return false;
            }
        }
        if (wp != null && wp.partyBattleService() != null && wp.partyBattleService().isInBattle(player)) {
            player.sendMessage(Text.legacy("§c팀전 중에는 난투장으로 이동할 수 없습니다."));
            return false;
        }
        if (wp != null && wp.combatTagService() != null && wp.combatTagService().isInCombat(player)) {
            player.sendMessage(Text.legacy("§c전투 태그 중에는 난투장으로 이동할 수 없습니다."));
            return false;
        }
        return true;
    }

    private void joinUhcAttempt(Player player, int attempt) {
        java.util.UUID id = player.getUniqueId();
        if (!player.isOnline() || !canEnterUhc(player)) {
            joiningUsers.remove(id);
            return;
        }
        Location safeLoc = uhcFfaSpawn();
        if (safeLoc == null) {
            if (attempt >= 20 || plugin == null || !plugin.isEnabled()) {
                joiningUsers.remove(id);
                player.sendMessage(Text.legacy("§c난투장 안전 지점을 찾지 못했습니다. 잠시 후 다시 시도해주세요."));
                return;
            }
            // 중앙 청크나 대체 스폰이 아직 없으면 최대 20회(약 10초)까지만 대기한다.
            try {
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!player.isOnline()) {
                        joiningUsers.remove(id);
                        return;
                    }
                    joinUhcAttempt(player, attempt + 1);
                }, 10L);
            } catch (Throwable t) {
                joiningUsers.remove(id);
            }
            return;
        }
        var wp = com.meteus.MeteusPlugin.getInstance();
        // 비동기 텔레포트 성공 후에야 랭크 큐 제거 및 인벤토리/상태 초기화를 적용한다.
        player.teleportAsync(safeLoc).whenComplete((ok, err) -> {
            Runnable apply = () -> {
                joiningUsers.remove(id);
                if (err != null || !Boolean.TRUE.equals(ok) || !player.isOnline() || !isUhcWorld(player.getWorld())) {
                    if (player.isOnline()) {
                        player.sendMessage(Text.legacy("§c난투장으로 이동할 수 없습니다."));
                    }
                    return;
                }
                if (wp != null && wp.rankedService() != null) wp.rankedService().leaveQueue(player);
                com.meteus.util.Players.reset(player);
                player.setGameMode(GameMode.SURVIVAL);
                giveUhcKit(player);
            };
            if (Bukkit.isPrimaryThread() || plugin == null || !plugin.isEnabled()) {
                apply.run();
            } else {
                Bukkit.getScheduler().runTask(plugin, apply);
            }
        });
    }

    public void giveUhcKit(Player player) {
        Kit uhcKit = kitRegistry.getKit("UHC");
        if (uhcKit != null) {
            uhcKit.apply(player);
        }
    }

    /**
     * 난투장 입장 좌표. 개인전이므로 맵 중앙에 모여 선다.
     * 중심 청크가 아직 없으면 null 을 돌려 호출자가 다시 시도하게 하고, 그때는 랜덤 좌표로 흩지 않는다.
     * 중심 기둥이 안전하지 않을 때만 기존 분산 스폰을 쓴다.
     */
    private Location uhcFfaSpawn() {
        Location center = readyCenterColumn();
        if (center != null) {
            Location clustered = MatchSpawns.ffaCluster(center, uhcOccupants());
            if (isSafeSpot(clustered)) return clustered;
            if (isSafeSpot(center)) return center.clone();
            return findSafeSurfaceLocation();
        }
        if (centerChunkPending()) return null;
        return findSafeSurfaceLocation();
    }

    private int uhcOccupants() {
        try {
            return uhcWorld == null ? 0 : Math.max(0, uhcWorld.getPlayerCount());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** 중앙 기둥. 청크가 없으면 동기 로드하지 않고 null. */
    private Location readyCenterColumn() {
        if (uhcWorld == null) return null;
        Location cached = fallbackSpawn;
        if (cached != null && isSafeSpot(cached)) return cached.clone();
        int chunkZ = CENTER_Z >> 4;
        boolean loaded;
        try {
            loaded = uhcWorld.isChunkLoaded(0, chunkZ);
        } catch (Throwable ignored) {
            return null;
        }
        if (!loaded) return null;
        try {
            Location found = scanColumn(0, CENTER_Z);
            if (found != null) fallbackSpawn = found.clone();
            return found;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 중앙 청크 로드가 아직 안 끝났으면 true. 이미 실패로 확정된 뒤에는 분산 스폰으로 넘긴다. */
    private boolean centerChunkPending() {
        if (uhcWorld == null || fallbackSpawn != null) return false;
        try {
            return !uhcWorld.isChunkLoaded(0, CENTER_Z >> 4);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 안전한 지표면 좌표. 미리 비동기로 찾아 둔 후보(청크가 플러그인 티켓으로 로드 유지됨)를 우선 쓰고,
     * 후보가 없을 때만 예전 방식(동기 탐색)으로 대체한다. 리스폰 이벤트처럼 즉시 좌표가 필요한 곳에서도
     * 메인 스레드가 청크 생성/로드를 기다리지 않게 하기 위함.
     */
    public Location findSafeSurfaceLocation() {
        if (uhcWorld == null) return null;
        try {
            Location pooled;
            while ((pooled = spawnPool.poll()) != null) {
                Location chosen = pooled;
                if (!isSafeSpot(chosen)) {
                    // 건축 등으로 막힌 후보를 버릴 때는 청크 티켓도 함께 반납한다.
                    // (예전에는 버려진 후보의 티켓이 영구히 남아 청크가 계속 로드된 상태였다.)
                    releaseSpawnTicket(chosen);
                    continue;
                }
                // 다음 사용자가 도착해 청크를 붙잡을 시간을 준 뒤 티켓 해제.
                Bukkit.getScheduler().runTaskLater(plugin, () -> releaseSpawnTicket(chosen), 200L);
                return chosen.clone();
            }
            // 풀이 비었을 때 예전에는 25개 기둥을 동기 스캔해 청크를 강제 생성했다
            // (한 틱에 수 초 프리즈). 지금은 init 에서 미리 구해 둔 좌표를 즉시 돌려준다.
            Location fallback = this.fallbackSpawn;
            return fallback != null && isSafeSpot(fallback) ? fallback.clone() : null;
        } finally {
            refillSpawnPool();
        }
    }

    /**
     * 풀 고갈 시 즉시 돌려줄 "중앙 기둥" 좌표. init 에서 청크를 비동기 로드한 뒤 한 번만 계산하고,
     * 그 청크는 플러그인 티켓으로 계속 로드 상태를 유지한다(리스폰 경로 동기 로드 방지).
     */
    private volatile Location fallbackSpawn;

    private void prepareFallbackSpawn() {
        if (uhcWorld == null || plugin == null) return;
        final int cx = 0;
        final int cz = CENTER_Z >> 4;
        uhcWorld.getChunkAtAsync(cx, cz, true).thenAccept(chunk -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (uhcWorld == null) return;
            try {
                com.meteus.util.ChunkTickets.add(uhcWorld, cx, cz, plugin, "uhc-fallback", com.meteus.util.ChunkTickets.Kind.TICKET);
                Location found = scanColumn(0, CENTER_Z);
                if (found != null) {
                    fallbackSpawn = found;
                }
            } catch (Throwable ignored) {}
        }));
    }

    /** 월드보더 안쪽(가장자리 50블록 여유) 랜덤 X. */
    private int randomSpawnX() {
        return -HALF_SIZE + 50 + random.nextInt(MAP_SIZE - 100);
    }

    /** 월드보더 안쪽(가장자리 50블록 여유) 랜덤 Z. */
    private int randomSpawnZ() {
        return MIN_Z + 50 + random.nextInt(MAP_SIZE - 100);
    }

    /** 해당 x,z 기둥에서 위에서부터 첫 안전 지면을 찾는다 (청크가 로드돼 있어야 저렴). */
    private Location scanColumn(int rx, int rz) {
        for (int y = 195; y >= -50; y--) {
            Material groundType = uhcWorld.getType(rx, y, rz);
            if (isSafeGround(groundType)) {
                Block above1 = uhcWorld.getBlockAt(rx, y + 1, rz);
                Block above2 = uhcWorld.getBlockAt(rx, y + 2, rz);
                if (isPassable(above1) && isPassable(above2)) {
                    return new Location(uhcWorld, rx + 0.5, y + 1.0, rz + 0.5);
                }
            }
        }
        return null;
    }

    private static boolean isSafeGround(Material gt) {
        return gt.isSolid() && gt != Material.BARRIER && gt != Material.LAVA && gt != Material.FIRE
                && gt != Material.MAGMA_BLOCK && gt != Material.CACTUS;
    }

    /** 미리 찾아 둔 좌표가 그 사이 플레이어 건축 등으로 막히지 않았는지 확인 (청크 로드 상태에서만). */
    private boolean isSafeSpot(Location loc) {
        if (loc == null || loc.getWorld() == null) return false;
        int x = loc.getBlockX(), y = loc.getBlockY(), z = loc.getBlockZ();
        if (!uhcWorld.isChunkLoaded(x >> 4, z >> 4)) return false;
        return isSafeGround(uhcWorld.getType(x, y - 1, z))
                && isPassable(uhcWorld.getBlockAt(x, y, z))
                && isPassable(uhcWorld.getBlockAt(x, y + 1, z));
    }

    private static final int SPAWN_POOL_TARGET = 12;
    private final java.util.concurrent.ConcurrentLinkedQueue<Location> spawnPool = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final AtomicInteger spawnSearches = new AtomicInteger();

    /** 후보 좌표가 목표 개수보다 적으면 비동기 청크 로드로 새 후보를 찾는다. */
    private void refillSpawnPool() {
        if (uhcWorld == null || plugin == null || !plugin.isEnabled()) return;
        int missing = SPAWN_POOL_TARGET - spawnPool.size() - spawnSearches.get();
        for (int i = 0; i < missing; i++) {
            spawnSearches.incrementAndGet();
            searchSpawnAsync(0);
        }
    }

    /**
     * 후보 좌표 1개를 비동기로 찾는다. spawnSearches 는 "진행 중인 검색 수"라
     * <b>모든 경로에서 정확히 한 번</b> 반납돼야 한다. 이월(재시도) 시에는 재시도가
     * 카운터를 이어받으므로 여기서 반납하지 않는다. 하나라도 새면 refillSpawnPool 이
     * "아직 검색 중"으로 오판해 풀이 영구히 비고, 그 뒤 모든 입장/리스폰이
     * 메인 스레드 동기 스캔(scanSafeSurfaceSync)으로 떨어진다.
     */
    private void searchSpawnAsync(int attempt) {
        if (uhcWorld == null || !plugin.isEnabled() || attempt >= 25) {
            spawnSearches.decrementAndGet();
            return;
        }
        int rx = randomSpawnX();
        int rz = randomSpawnZ();
        java.util.concurrent.CompletableFuture<org.bukkit.Chunk> load;
        try {
            load = uhcWorld.getChunkAtAsync(rx >> 4, rz >> 4, true);
        } catch (Throwable t) {
            // 월드 언로드 중 등 동기 예외 — 카운터를 즉시 반납한다.
            spawnSearches.decrementAndGet();
            return;
        }
        load.whenComplete((chunk, err) -> {
            try {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Location found = null;
                    try {
                        found = (err == null && chunk != null && uhcWorld != null) ? scanColumn(rx, rz) : null;
                        if (found != null) {
                            // 사용 전까지 청크를 로드 상태로 유지해 텔레포트/리스폰 시 동기 로드가 없게 한다.
                            acquireSpawnTicket(rx >> 4, rz >> 4);
                            spawnPool.add(found);
                        }
                    } catch (Throwable ignored) {
                        found = null;
                    }
                    if (found == null) {
                        searchSpawnAsync(attempt + 1);
                    } else {
                        spawnSearches.decrementAndGet();
                    }
                });
            } catch (Throwable t) {
                // 플러그인 비활성 등으로 메인 태스크를 걸 수 없는 경우 — 카운터를 반납한다.
                spawnSearches.decrementAndGet();
            }
        });
    }

    private void acquireSpawnTicket(int cx, int cz) {
        if (uhcWorld == null) return;
        long key = ((long) cx << 32) | (cz & 0xFFFFFFFFL);
        int prev = spawnChunkRefs.getOrDefault(key, 0);
        spawnChunkRefs.put(key, prev + 1);
        if (prev == 0) {
            com.meteus.util.ChunkTickets.add(uhcWorld, cx, cz, plugin, "uhc-spawn", com.meteus.util.ChunkTickets.Kind.TICKET);
        }
    }

    private void releaseSpawnTicket(Location loc) {
        if (uhcWorld == null || loc == null) return;
        int cx = loc.getBlockX() >> 4, cz = loc.getBlockZ() >> 4;
        long key = ((long) cx << 32) | (cz & 0xFFFFFFFFL);
        Integer prev = spawnChunkRefs.get(key);
        if (prev == null) return;
        if (prev <= 1) {
            spawnChunkRefs.remove(key);
            try {
                com.meteus.util.ChunkTickets.remove(uhcWorld, cx, cz, plugin, "uhc-spawn", com.meteus.util.ChunkTickets.Kind.TICKET);
            } catch (Throwable ignored) {}
        } else {
            spawnChunkRefs.put(key, prev - 1);
        }
    }

    private boolean isPassable(Block block) {
        Material type = block.getType();
        return type.isAir() || (block.isPassable() && type != Material.LAVA && type != Material.WATER && type != Material.FIRE);
    }
}
