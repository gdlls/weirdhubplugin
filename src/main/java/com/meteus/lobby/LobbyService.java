package com.meteus.lobby;

import com.meteus.schematic.Schematic;
import com.meteus.util.Players;
import com.meteus.util.Text;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

public final class LobbyService {

    /** 로비 전용 핫바 아이템 식별용 PDC 키 (아레나 핫바 키와 별개). */
    public static final String ACTION_GAMES = "games";
    public static final String ACTION_RANKED = "ranked";
    public static final String ACTION_UHC = "uhc";
    public static final String ACTION_POT = "pot";
    public static final String ACTION_STATS = "stats";

    private final Plugin plugin;
    private World lobbyWorld;
    /** 접속 스폰 이벤트(비동기)에서도 읽히므로 volatile. */
    private volatile Location lobbySpawn;
    private LobbyChunkGenerator generator;
    private Schematic schematic;
    private NamespacedKey actionKey;
    private final Map<Integer, ItemStack> hotbar = new LinkedHashMap<>();
    /** 로비 인벤토리를 완전히 비울지 여부. 기본값은 "비움" (요청 사항). */
    private boolean giveHotbar;
    /** 로비 전용 비행 허용 여부 (lobby.allow-flight). 기본값은 허용. */
    private boolean allowFlight;
    private LobbyLaunchPad launchPad;

    public LobbyService(Plugin plugin) {
        this.plugin = plugin;
    }

    public void init() {
        actionKey = new NamespacedKey(plugin, "lobby_action");
        giveHotbar = plugin.getConfig().getBoolean("lobby.give-hotbar", false);
        allowFlight = plugin.getConfig().getBoolean("lobby.allow-flight", true);
        launchPad = new LobbyLaunchPad(plugin);
        buildHotbar();

        schematic = loadLobbySchematic();
        if (schematic != null) {
            generator = new LobbyChunkGenerator(schematic, 64, this::reloadLobbySchematic);
            plugin.getLogger().info("[Lobby] lobby.schem 로드 성공 (" + schematic.width() + "x"
                    + schematic.height() + "x" + schematic.length() + ")");
        } else {
            plugin.getLogger().warning("[Lobby] lobby.schem 파일을 찾을 수 없습니다.");
        }

        WorldCreator creator = new WorldCreator("lobby");
        if (generator != null) {
            creator.generator(generator);
        }
        creator.environment(World.Environment.NORMAL);
        creator.generateStructures(false);

        // 이미 로드되어 있으면(플러그인 리로드 등) 그 월드를 그대로 사용한다.
        lobbyWorld = org.bukkit.Bukkit.getWorld("lobby");
        if (lobbyWorld == null) {
            lobbyWorld = creator.createWorld();
        }
        if (lobbyWorld == null) {
            lobbyWorld = org.bukkit.Bukkit.getWorld("lobby");
        }
        if (lobbyWorld != null) {
            applyLobbyRules(lobbyWorld);
            double sx = plugin.getConfig().getDouble("lobby.spawn.x", 10.5);
            double sy = plugin.getConfig().getDouble("lobby.spawn.y", 101.0);
            double sz = plugin.getConfig().getDouble("lobby.spawn.z", -90.0);
            float syaw = (float) plugin.getConfig().getDouble("lobby.spawn.yaw", 0.0);
            float spitch = (float) plugin.getConfig().getDouble("lobby.spawn.pitch", 0.0);
            lobbySpawn = new Location(lobbyWorld, sx, sy, sz, syaw, spitch);
            lobbyWorld.setSpawnLocation(lobbySpawn.getBlockX(), lobbySpawn.getBlockY(), lobbySpawn.getBlockZ());
            preloadSpawnArea(lobbySpawn);
            releaseSchematicWhenGenerated();
            plugin.getLogger().info("[Lobby] 로비 월드 초기화 완료! 스폰 지점: " + lobbySpawn);
        } else {
            plugin.getLogger().severe("[Lobby] 로비 월드를 생성하거나 로드할 수 없습니다!");
        }
    }

    /**
     * 로비 핫바 (README 문서 기준 고정 슬롯).
     * PDC 태그로 식별하므로 슬롯이 밀리거나 아이템이 옮겨져도 동작이 유지된다.
     */
    private void buildHotbar() {
        hotbar.put(0, lobbyItem(Material.COMPASS, "<aqua><bold>게임 선택</bold></aqua>", ACTION_GAMES,
                "통합 게임 모드 선택 (/games)"));
        hotbar.put(1, lobbyItem(Material.NETHER_STAR, "<gradient:#FFAA00:#FF5500><bold>랭크전</bold></gradient>",
                ACTION_RANKED, "1v1 랭크 큐 등록 / 취소"));
        hotbar.put(4, lobbyItem(Material.GOLDEN_APPLE, "<green><bold>난투장</bold></green>", ACTION_UHC,
                "UHC 오픈월드 입장"));
        hotbar.put(5, lobbyItem(Material.SPLASH_POTION, "<light_purple><bold>POT</bold></light_purple>", ACTION_POT,
                "POT 아레나 입장"));
        hotbar.put(8, lobbyItem(Material.BOOK, "<yellow><bold>내 전적</bold></yellow>", ACTION_STATS,
                "내 티어 및 전체 전적"));
    }

    private ItemStack lobbyItem(Material type, String name, String action, String lore) {
        ItemStack item = new ItemStack(type);
        item.editMeta(meta -> {
            meta.displayName(Text.item(name));
            try {
                meta.lore(java.util.List.of(Text.item("<gray>" + lore + "</gray>")));
            } catch (Throwable ignored) {}
            try {
                // 장비/소비/설치로 오작동하지 않도록 숨김 플래그.
                meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
            } catch (Throwable ignored) {}
            if (actionKey != null) {
                meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
            }
        });
        return item;
    }

    private Schematic loadLobbySchematic() {
        File file = findLobbySchematic();
        if (file != null && file.exists()) {
            try {
                plugin.getLogger().info("[Lobby] 파일에서 lobby.schem 로딩 시작: " + file.getAbsolutePath());
                return Schematic.load(file);
            } catch (Throwable t) {
                plugin.getLogger().warning("[Lobby] lobby.schem 파일 로드 실패: " + t.getMessage());
            }
        }

        // JAR 내부 리소스에서 탐색
        try {
            java.io.InputStream res = plugin.getResource("lobby.schem");
            if (res != null) {
                try (java.io.InputStream in = res) {
                    plugin.getLogger().info("[Lobby] JAR 리소스에서 lobby.schem 로딩 중...");
                    Schematic s = Schematic.load(in);
                    try {
                        plugin.saveResource("lobby.schem", false);
                    } catch (Throwable ignored) {}
                    return s;
                }
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("[Lobby] JAR 리소스 lobby.schem 로드 실패: " + t.getMessage());
        }

        return null;
    }

    /** 해제한 스케매틱을 다시 읽는다 (월드 생성 스레드에서 호출될 수 있다). */
    private Schematic reloadLobbySchematic() {
        plugin.getLogger().info("[Lobby] 스케매틱 범위의 청크를 새로 만들어야 해서 lobby.schem 을 다시 읽습니다.");
        return loadLobbySchematic();
    }

    /**
     * 로비 스케매틱(RLE 로도 ~10MB)은 아직 디스크에 없는 로비 청크를 만들 때만 쓴다.
     * 스케매틱 범위의 청크를 한 번 모두 만들어 저장했으면 마커를 남기고 메모리에서 내린다. 범위 청크가 나중에
     * 다시 필요해지면(월드 파일 삭제 등) 생성기가 파일에서 다시 읽는다.
     */
    private void releaseSchematicWhenGenerated() {
        if (generator == null || lobbyWorld == null) return;
        final File marker = new File(lobbyWorld.getWorldFolder(), ".meper_lobby_generated");
        final String signature = lobbySchematicSignature();
        try {
            if (marker.isFile() && signature.equals(java.nio.file.Files.readString(marker.toPath()).trim())) {
                releaseLobbySchematic();
                return;
            }
        } catch (Throwable ignored) {
            // 마커를 못 읽으면 아래에서 다시 만든다.
        }
        final int minCX = generator.originX() >> 4;
        final int maxCX = (generator.originX() + generator.width() - 1) >> 4;
        final int minCZ = generator.originZ() >> 4;
        final int maxCZ = (generator.originZ() + generator.length() - 1) >> 4;
        final java.util.ArrayDeque<long[]> pending = new java.util.ArrayDeque<>();
        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                pending.add(new long[] {cx, cz});
            }
        }
        final int total = pending.size();
        final java.util.concurrent.atomic.AtomicInteger inFlight = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger failed = new java.util.concurrent.atomic.AtomicInteger();
        final World world = lobbyWorld;
        plugin.getLogger().info("[Lobby] 스케매틱 범위 청크 " + total + "개를 한 번 생성해 저장한 뒤 스케매틱을 메모리에서 내립니다.");
        new org.bukkit.scheduler.BukkitRunnable() {
            @Override
            public void run() {
                while (inFlight.get() < 8 && !pending.isEmpty()) {
                    final long[] next = pending.poll();
                    inFlight.incrementAndGet();
                    world.getChunkAtAsync((int) next[0], (int) next[1], true).whenComplete((chunk, error) -> {
                        if (error != null || chunk == null) {
                            failed.incrementAndGet();
                        }
                        inFlight.decrementAndGet();
                    });
                }
                if (pending.isEmpty() && inFlight.get() == 0) {
                    cancel();
                    if (failed.get() > 0) {
                        plugin.getLogger().warning("[Lobby] 스케매틱 범위 청크 " + failed.get() + "개 생성 실패 — 스케매틱을 유지합니다.");
                        return;
                    }
                    world.save();
                    try {
                        java.nio.file.Files.writeString(marker.toPath(), signature);
                    } catch (Throwable t) {
                        plugin.getLogger().warning("[Lobby] 생성 마커 저장 실패: " + t.getMessage());
                    }
                    releaseLobbySchematic();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void releaseLobbySchematic() {
        if (generator != null && generator.releaseSchematic()) {
            schematic = null;
            plugin.getLogger().info("[Lobby] 로비 청크가 모두 저장되어 있어 lobby.schem 을 메모리에서 내렸습니다.");
        }
    }

    /** 스케매틱 파일이 바뀌면 마커가 무효가 되도록 크기와 파일 정보를 묶는다. */
    private String lobbySchematicSignature() {
        final File file = findLobbySchematic();
        final String dims = generator.width() + "x" + generator.height() + "x" + generator.length() + "@" + generator.originY();
        if (file == null) {
            return "1:jar:" + dims;
        }
        return "1:" + dims + ":" + file.length() + ":" + file.lastModified();
    }

    private File findLobbySchematic() {
        // 1. plugin data folder
        File f1 = new File(plugin.getDataFolder(), "lobby.schem");
        if (f1.exists()) return f1;
        // 2. server root folder
        File f2 = new File("lobby.schem");
        if (f2.exists()) return f2;
        // 3. run folder
        File f3 = new File("run", "lobby.schem");
        if (f3.exists()) return f3;
        return null;
    }

    public void applyLobbyRules(World world) {
        if (world == null) return;
        world.setDifficulty(Difficulty.PEACEFUL);
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        world.setGameRule(GameRules.KEEP_INVENTORY, true);
        world.setGameRule(GameRules.FALL_DAMAGE, false);
        world.setGameRule(GameRules.SHOW_DEATH_MESSAGES, false);
        // 발전 과제 토스트/달성 채팅 알림 금지.
        world.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        world.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        world.setGameRule(GameRules.RANDOM_TICK_SPEED, 0);
        // 위치 표시줄(플레이어 추적 HUD)은 전투 월드에서만 켠다.
        world.setGameRule(GameRules.LOCATOR_BAR, false);
        world.setTime(6000);
        world.setStorm(false);
        world.setThundering(false);
    }

    /**
     * 로비 스폰 주변 청크를 미리 로드한다.
     * 다른 월드(아레나/UHC/POT)에서 접속해 돌아오는 플레이어를 텔레포트할 때
     * 대상 청크가 로드되지 않아 텔레포트가 조용히 실패하는 경우를 막는다.
     */
    private void preloadSpawnArea(Location spawn) {
        if (spawn == null || spawn.getWorld() == null) return;
        World world = spawn.getWorld();
        int cx = spawn.getBlockX() >> 4;
        int cz = spawn.getBlockZ() >> 4;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                try {
                    world.getChunkAt(cx + dx, cz + dz);
                    if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                        if (com.meteus.util.ChunkTickets.isSingleChunk() && world.isChunkForceLoaded(cx + dx, cz + dz)) {
                            // 예전 버전이 남긴 force-load(chunks.dat 에 저장됨)는 풀고 단일 청크 티켓으로 바꾼다.
                            world.setChunkForceLoaded(cx + dx, cz + dz, false);
                        }
                        com.meteus.util.ChunkTickets.add(world, cx + dx, cz + dz, plugin, "lobby-spawn", com.meteus.util.ChunkTickets.Kind.FORCE);
                    }
                } catch (Throwable ignored) {}
            }
        }
    }

    public World lobbyWorld() { return lobbyWorld; }
    public Location lobbySpawn() { return lobbySpawn != null ? lobbySpawn.clone() : null; }
    public LobbyLaunchPad launchPad() { return launchPad; }

    private final java.util.Set<java.util.UUID> teleportingToLobby = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public boolean isTeleportingToLobby(java.util.UUID uuid) {
        return uuid != null && teleportingToLobby.contains(uuid);
    }

    public boolean isLobbyWorld(World world) {
        return world != null && lobbyWorld != null && world.equals(lobbyWorld);
    }

    /** 로비 핫바 아이템이면 액션 문자열, 아니면 null. */
    public String lobbyActionOf(ItemStack item) {
        if (item == null || item.getType().isAir() || actionKey == null) return null;
        try {
            if (!item.hasItemMeta()) return null;
            ItemMeta meta = item.getItemMeta();
            return meta.getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public boolean isLobbyItem(ItemStack item) {
        return lobbyActionOf(item) != null;
    }

    /**
     * 비활성화 시 로비 스폰 주변 force-load 를 해제한다.
     * (해제하지 않으면 플러그인을 다시 켜기 전까지 청크 9개가 계속 로드된 채로 남는다)
     */
    public void shutdown() {
        try {
            if (lobbyWorld != null && lobbySpawn != null) {
                int cx = lobbySpawn.getBlockX() >> 4;
                int cz = lobbySpawn.getBlockZ() >> 4;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        try {
                            com.meteus.util.ChunkTickets.remove(lobbyWorld, cx + dx, cz + dz, plugin, "lobby-spawn", com.meteus.util.ChunkTickets.Kind.FORCE);
                        } catch (Throwable ignored) {}
                    }
                }
            }
        } catch (Throwable ignored) {}
        if (launchPad != null) launchPad.clearAll();
        hotbar.clear();
    }

    /** 로비 스폰으로 이동 + 로비 상태 적용. */
    public void teleportToLobby(Player player) {
        if (player == null || !player.isOnline() || lobbySpawn == null || player.isDead()) return;
        if (player.isInsideVehicle()) {
            player.leaveVehicle();
        }

        boolean teleported = false;
        // 월드가 바뀌는 텔레포트는 PlayerChangedWorldEvent 리스너가 이미 applyLobbyState 를 호출한다.
        boolean sameWorld = lobbySpawn.getWorld() != null && lobbySpawn.getWorld().equals(player.getWorld());
        teleportingToLobby.add(player.getUniqueId());
        try {
            if (lobbySpawn.getWorld() != null) {
                lobbySpawn.getWorld().getChunkAt(lobbySpawn.getBlockX() >> 4, lobbySpawn.getBlockZ() >> 4);
            }
            teleported = player.teleport(lobbySpawn);
        } catch (Throwable t) {
            plugin.getLogger().warning("[Lobby] " + player.getName() + " 로비 텔레포트 실패: " + t.getMessage());
        } finally {
            teleportingToLobby.remove(player.getUniqueId());
        }
        // 텔레포트가 취소/실패했는데 전투 탈주·상태 초기화를 실행하면 다른 월드에서 장비/대결이 손실된다.
        if (!teleported) {
            plugin.getLogger().fine("[Lobby] " + player.getName() + " 로비 텔레포트가 거부되어 상태 적용을 건너뜁니다.");
            return;
        }
        try {
            com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
            if (wp != null && wp.ffaManager() != null) {
                if (wp.ffaManager().isInFight(player)) {
                    wp.ffaManager().handleLobbyTransferEscape(player);
                }
                wp.ffaManager().exitSpectateOnLeave(player);
            }
            if (wp != null && wp.socialServices() != null && wp.socialServices().battle() != null
                    && wp.socialServices().battle().isInBattle(player)) {
                wp.socialServices().battle().onWorldChange(player);
            }
        } catch (Throwable ignored) {}
        // 같은 월드 안에서의 이동이면 리스너가 불리지 않으므로 여기서 적용한다.
        if (sameWorld) {
            applyLobbyState(player);
        }
    }

    /** 텔레포트 없이 로비 상태(게임모드/체력/인벤토리/비행/사이드바)만 적용한다. */
    public void applyLobbyState(Player player) {
        if (player == null || !player.isOnline()) return;
        player.setGameMode(GameMode.ADVENTURE);
        // 전투 카운트다운의 무적, 관전의 무한 투명화/비행, COMBO 킷의 공격 속도 등은 플레이어 데이터에
        // 저장되므로, 해당 상태에서 퇴장 후 재접속하면 로비·난투장까지 그대로 따라왔다. 로비 진입 시 전부 초기화.
        Players.reset(player);
        player.setInvulnerable(false);
        // 게임모드 변경이 서버 측 abilities(mayfly)를 덮어쓰므로 반드시 setGameMode() 뒤에 적용한다.
        applyLobbyFlight(player);
        player.setCollidable(true);
        try {
            player.removePotionEffect(PotionEffectType.INVISIBILITY);
        } catch (Throwable ignored) {}
        giveLobbyHotbar(player);
        // 이전 월드(아레나/난투장)의 사이드바/네임태그 캐시를 버리고 로비 보드로 즉시 다시 그린다.
        try {
            com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
            if (wp != null) {
                if (wp.displayService() != null) {
                    wp.displayService().clearKitTag(player);
                    wp.displayService().invalidateSidebar(player);
                }
                if (wp.ffaManager() != null) wp.ffaManager().refreshDisplays(player);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * 로비 전용 비행 상태를 적용한다 (`lobby.allow-flight`).
     *
     * <p>허용이면 {@code setAllowFlight(true)}만 켜 두고 실제 비행 여부는 플레이어에게 맡긴다
     * (스페이스 두 번으로 비행 토글). 이미 비행 중이면 그대로 유지해서, 로비에서 상태가
     * 다시 적용될 때(리스폰·월드 재진입 등) 공중에서 뚝 떨어지지 않게 한다.</p>
     *
     * <p>게임모드 변경은 서버 측 abilities(mayfly)를 덮어쓰므로 반드시 {@code setGameMode()} 뒤에 호출한다.</p>
     */
    private void applyLobbyFlight(Player player) {
        if (allowFlight) {
            player.setAllowFlight(true);
            player.setFallDistance(0f);
            return;
        }
        player.setFlying(false);
        player.setAllowFlight(false);
    }

    /** 로비에서 비행이 허용되는지 (`lobby.allow-flight`). */
    public boolean lobbyFlightEnabled() {
        return allowFlight;
    }

    /**
     * 로비를 떠날 때 로비 전용 비행 권한을 회수한다.
     * UHC/POT/아레나 같은 게임 월드에 비행이 그대로 남으면 경기가 무의미해지므로 월드 이동 즉시 끈다.
     * 크리에이티브·관전(SPECTATOR)은 다른 이유로 비행하는 상태이므로 건드리지 않는다.
     */
    public void clearLobbyFlight(Player player) {
        if (player == null || !player.isOnline()) return;
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) return;
        if (player.isFlying()) player.setFlying(false);
        if (player.getAllowFlight()) player.setAllowFlight(false);
        // 공중에서 권한을 회수해도 낙하 피해가 누적되지 않도록 초기화.
        player.setFallDistance(0f);
    }

    /**
     * 로비 인벤토리 정리. 아레나 핫바/킷 아이템은 절대 남기지 않는다.
     * lobby.give-hotbar: false (기본) 이면 인벤토리를 완전히 비운 상태로 유지한다.
     */
    public void giveLobbyHotbar(Player player) {
        if (player == null) return;
        var inv = player.getInventory();
        inv.clear();
        try {
            inv.setArmorContents(null);
        } catch (Throwable ignored) {}
        try {
            inv.setItemInOffHand(null);
        } catch (Throwable ignored) {}
        try {
            player.setItemOnCursor(null);
        } catch (Throwable ignored) {}
        if (giveHotbar) {
            for (Map.Entry<Integer, ItemStack> entry : hotbar.entrySet()) {
                try {
                    inv.setItem(entry.getKey(), entry.getValue().clone());
                } catch (Throwable ignored) {}
            }
        }
        try {
            player.updateInventory();
        } catch (Throwable ignored) {}
    }

}
