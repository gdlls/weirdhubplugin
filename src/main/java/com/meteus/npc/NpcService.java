package com.meteus.npc;

import com.meteus.MeteusPlugin;
import com.meteus.arena.ArenaService;
import com.meteus.game.FFAManager;
import com.meteus.lobby.LobbyService;
import com.meteus.pot.POTService;
import com.meteus.ranked.RankedService;
import com.meteus.uhc.UHCService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 로비 NPC 및 홀로그램 라이프사이클 총괄 서비스.
 * - npcs.yml 저장 및 로드
 * - 로비 스폰 시 자동 6종 NPC(난투장, 랭크전, POT, 수중전, 연습장, 전적) 생성
 * - 실시간 1초 주기 홀로그램 접속자 카운트 갱신
 * - 엔티티 재부팅/청크 로드 안전성 및 고아 엔티티 자동 정리
 */
public final class NpcService implements NpcType.NpcContext {

    private final Plugin plugin;
    private final LobbyService lobbyService;
    private final UHCService uhcService;
    private final RankedService rankedService;
    private final FFAManager ffaManager;
    private final POTService potService;
    private final ArenaService arenaService;

    private final Map<String, HubNpc> npcs = new ConcurrentHashMap<>();
    private final File configFile;
    private BukkitTask updateTask;
    private NpcSkins skins;

    public NpcService(Plugin plugin, LobbyService lobbyService, UHCService uhcService,
                      RankedService rankedService, FFAManager ffaManager,
                      POTService potService, ArenaService arenaService) {
        this.plugin = plugin;
        this.lobbyService = lobbyService;
        this.uhcService = uhcService;
        this.rankedService = rankedService;
        this.ffaManager = ffaManager;
        this.potService = potService;
        this.arenaService = arenaService;
        this.configFile = new File(plugin.getDataFolder(), "npcs.yml");
    }

    public LobbyService lobbyService() { return lobbyService; }
    @Override public UHCService uhcService() { return uhcService; }
    @Override public RankedService rankedService() { return rankedService; }
    @Override public FFAManager ffaManager() { return ffaManager; }
    @Override public POTService potService() { return potService; }
    @Override public ArenaService arenaService() { return arenaService; }
    @Override public com.meteus.underwater.UnderwaterService underwaterService() {
        return plugin instanceof MeteusPlugin meteus ? meteus.underwaterService() : null;
    }

    private CitizensHook citizensHook;
    public CitizensHook citizensHook() { return citizensHook; }

    /** NPC 스킨 해석기 (닉네임 → textures). Citizens/폴백이 같은 데이터를 공유한다. */
    public NpcSkins skins() { return skins; }

    public void init() {
        // 0. 스킨 해석기 — NPC 를 만들기 전에 준비해야 스폰 시점에 올바른 머리가 붙는다.
        skins = new NpcSkins(plugin);
        skins.init(this::onSkinsResolved);

        // 1. 이전 실행에서 잔존한 고아 엔티티 정리
        purgeOrphanEntities();

        // 2. npcs.yml 로드 또는 로비 스폰 기반 기본 생성
        loadNpcs();
        addUnderwaterNpcOnce();

        // 3. Citizens 훅 초기화 (Citizens 플러그인 존재 시 Citizens NPC로 연동)
        citizensHook = new CitizensHook((MeteusPlugin) plugin, this);
        citizensHook.init();

        // API 가 떠 있어도 본체 동기화 전에는 마네킹을 끄지 않는다.
        // CitizensHook.syncNpc 가 본체가 실제로 선 뒤에만 폴백을 숨긴다.
        keepMannequinUntilCitizensBody(citizensHook != null && citizensHook.isAvailable());

        // 4. 실시간 홀로그램 인원 갱신 타이머 시작 (1초 주기)
        updateTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickHolograms, 20L, 20L);
        plugin.getLogger().info("[NPC] 로비 NPC & 홀로그램 서비스 활성화 완료 (총 " + npcs.size() + "개 로드)");
    }

    public void shutdown() {
        if (updateTask != null && !updateTask.isCancelled()) {
            updateTask.cancel();
        }
        if (citizensHook != null) citizensHook.shutdown();
        for (HubNpc npc : npcs.values()) {
            npc.despawn();
        }
        npcs.clear();
        if (skins != null) skins.close();
        purgeOrphanEntities();
    }

    /**
     * Citizens API 가 떠 있어도 본체가 스폰되기 전에는 마네킹을 숨기지 않는다.
     * {@link CitizensHook#syncNpc} 가 본체가 실제로 선 뒤에만 폴백을 끈다.
     * 전적 NPC 는 Citizens 본체를 만들지 않으므로, 여기서 끄면 몸통이 사라진다.
     */
    void keepMannequinUntilCitizensBody(boolean citizensApiAvailable) {
        if (citizensApiAvailable) return;
        for (HubNpc npc : npcs.values()) {
            npc.setFallbackVisible(true);
        }
    }

    public Collection<HubNpc> getAllNpcs() {
        return Collections.unmodifiableCollection(npcs.values());
    }

    public HubNpc getNpc(String id) {
        if (id == null) return null;
        return npcs.get(id.toLowerCase(Locale.ROOT));
    }

    /** 엔티티가 현재 살아 있는 NPC 구성 요소인지. */
    public boolean isTrackedEntity(java.util.UUID entityId) {
        for (HubNpc npc : npcs.values()) {
            if (npc.owns(entityId)) return true;
        }
        return false;
    }

    public HubNpc getNpcByEntity(Entity entity) {
        if (entity == null) return null;
        NamespacedKey key = new NamespacedKey(plugin, HubNpc.TAG_KEY);
        String npcId = entity.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (npcId != null) {
            return npcs.get(npcId.toLowerCase(Locale.ROOT));
        }
        return null;
    }

    public HubNpc createNpc(String id, NpcType type, Location loc) {
        HubNpc npc = createNpcInternal(id, type, loc);
        if (npc != null) saveNpcs();
        return npc;
    }

    /** 배치 생성(기본 NPC 6종)에서 매번 yml 저장하지 않도록 분리한 내부 생성기. */
    private HubNpc createNpcInternal(String id, NpcType type, Location loc) {
        if (id == null || type == null || loc == null) return null;
        String lowerId = id.toLowerCase(Locale.ROOT);

        HubNpc existing = npcs.get(lowerId);
        if (existing != null) {
            existing.despawn();
        }

        HubNpc npc = new HubNpc(plugin, skins, lowerId, type, loc);
        npcs.put(lowerId, npc);
        if (skins != null) {
            skins.setViewerChangeListener(this::onViewerSkinsResolved);
        }
        if (citizensHook != null && citizensHook.isAvailable()) {
            citizensHook.syncNpc(npc);
        }
        if (loc.getWorld() != null && loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
            npc.spawn(type.getOnlineCount(this));
        }
        keepMannequinUntilCitizensBody(citizensHook != null && citizensHook.isAvailable());
        return npc;
    }

    private final java.util.Map<java.util.UUID, Long> sharedClickDebounce = new java.util.concurrent.ConcurrentHashMap<>();

    public boolean tryConsumeClickDebounce(java.util.UUID uuid, long windowMs) {
        if (uuid == null) return false;
        long now = System.currentTimeMillis();
        Long last = sharedClickDebounce.get(uuid);
        if (last != null && now - last < windowMs) return false;
        sharedClickDebounce.put(uuid, now);
        return true;
    }

    public void clearClickDebounce(java.util.UUID uuid) {
        if (uuid != null) sharedClickDebounce.remove(uuid);
    }

    private void onViewerSkinsResolved() {
        for (HubNpc npc : npcs.values()) {
            npc.refreshViewerVisualOnly();
        }
    }

    /** NPC 위치/스킨 변경을 Citizens 본체에 즉시 반영한다. */
    public void syncCitizens(HubNpc npc) {
        if (citizensHook != null) citizensHook.syncNpc(npc);
    }

    /**
     * config.yml 의 {@code npc.skins} 를 다시 읽어 스킨을 재적용한다.
     * (닉네임을 바꾼 뒤 서버를 재시작하지 않아도 되도록)
     */
    public void reloadSkins() {
        if (skins == null) return;
        skins.reload();
        onSkinsResolved();
    }

    /**
     * 스킨 해석이 끝났을 때(비동기 Mojang 조회 완료 포함) 모든 NPC 외형을 다시 맞춘다.
     * 메인 스레드에서만 호출된다.
     */
    private void onSkinsResolved() {
        if (npcs.isEmpty()) return;
        int updated = 0;
        for (HubNpc npc : npcs.values()) {
            npc.refreshVisual();
            if (citizensHook != null) citizensHook.syncNpc(npc);
            updated++;
        }
        if (updated > 0) {
            plugin.getLogger().info("[NPC] 스킨 재적용 완료 (" + updated + "개 NPC)");
        }
    }

    public boolean removeNpc(String id) {
        if (id == null) return false;
        String lowerId = id.toLowerCase(Locale.ROOT);
        HubNpc npc = npcs.remove(lowerId);
        if (npc != null) {
            npc.despawn();
            if (citizensHook != null) citizensHook.removeNpc(lowerId);
            saveNpcs();
            return true;
        }
        return false;
    }

    public void removeAllNpcs() {
        for (HubNpc npc : npcs.values()) {
            npc.despawn();
        }
        npcs.clear();
        if (citizensHook != null) citizensHook.removeAll();
        saveNpcs();
    }

    public void respawnAll() {
        for (HubNpc npc : npcs.values()) {
            Location loc = npc.location();
            if (loc != null && loc.getWorld() != null
                    && loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
                npc.spawn(npc.type().getOnlineCount(this));
            }
        }
        if (citizensHook != null) citizensHook.syncAll();
    }

    public void tickHolograms() {
        for (HubNpc npc : npcs.values()) {
            int online = npc.type().getOnlineCount(this);
            // ensureSpawned 가 홀로그램 갱신까지 하므로, 사라진 외형 복구와
            // 전적 NPC 의 플레이어별 스킨 동기화가 1초마다 함께 처리된다.
            npc.ensureSpawned(online);
        }
    }

    public void purgeOrphanEntities() {
        NamespacedKey key = new NamespacedKey(plugin, HubNpc.TAG_KEY);
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (entity.getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
                    entity.remove();
                }
            }
        }
    }

    private void loadNpcs() {
        npcs.clear();
        if (!configFile.exists()) {
            setupDefaultLobbyNpcs();
            return;
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile);
        ConfigurationSection section = config.getConfigurationSection("npcs");
        if (section == null) {
            // "npcs" 키 자체가 없을 때만 기본 NPC 를 만든다.
            setupDefaultLobbyNpcs();
            return;
        }
        if (section.getKeys(false).isEmpty()) {
            // 관리자가 모든 NPC 를 삭제해 저장한 빈 섹션은 존중해야 한다.
            // (예전에는 재시작마다 기본 NPC 5개가 되살아났다.)
            return;
        }

        for (String key : section.getKeys(false)) {
            ConfigurationSection sec = section.getConfigurationSection(key);
            if (sec == null) continue;

            String typeStr = sec.getString("type");
            NpcType type = NpcType.match(typeStr);
            if (type == null) continue;

            String worldName = sec.getString("world", "lobby");
            World world = Bukkit.getWorld(worldName);
            if (world == null && lobbyService != null && lobbyService.lobbyWorld() != null) {
                world = lobbyService.lobbyWorld();
            }
            if (world == null) continue;

            double x = sec.getDouble("x");
            double y = sec.getDouble("y");
            double z = sec.getDouble("z");
            float yaw = (float) sec.getDouble("yaw", 180.0);
            float pitch = (float) sec.getDouble("pitch", 0.0);

            Location loc = new Location(world, x, y, z, yaw, pitch);
            HubNpc npc = new HubNpc(plugin, skins, key.toLowerCase(Locale.ROOT), type, loc);
            npcs.put(npc.id(), npc);
            npc.spawn();
            npc.updateHologram(type.getOnlineCount(this));
        }
    }

    private void addUnderwaterNpcOnce() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile);
        if (config.getBoolean("underwater-npc-added", false)) return;
        if (npcs.values().stream().noneMatch(npc -> npc.type() == NpcType.UNDERWATER)) {
            World world = lobbyService != null ? lobbyService.lobbyWorld() : Bukkit.getWorld("lobby");
            if (world == null) return;
            createNpcInternal("수중전", NpcType.UNDERWATER, new Location(world, 19, 95, -43, 180f, 0f));
        }
        saveNpcs();
    }

    private void setupDefaultLobbyNpcs() {
        World world = lobbyService != null ? lobbyService.lobbyWorld() : null;
        if (world == null) {
            Location spawn = lobbyService != null ? lobbyService.lobbySpawn() : null;
            if (spawn != null) world = spawn.getWorld();
        }
        if (world == null) {
            world = Bukkit.getWorld("lobby");
        }
        if (world == null) return;

        // 유저 요청 정확한 좌표 및 시야:
        // 난투장 NPC 10.5 95 -42.5 시야 180 0
        // 랭크전 NPC 5 95 -42 시야 180 0
        // POT NPC 16 95 -42 시야 180 0
        // 연습장 NPC 2 95 -43 시야 180 0
        Location locNantou = new Location(world, 10.5, 95.0, -42.5, 180f, 0f);
        Location locRanked = new Location(world, 5.0, 95.0, -42.0, 180f, 0f);
        Location locPot = new Location(world, 16.0, 95.0, -42.0, 180f, 0f);
        Location locPractice = new Location(world, 2.0, 95.0, -43.0, 180f, 0f);
        Location locStats = new Location(world, 28.5, 101.06250, -93.5, 90f, 0f);

        // 6회 저장 대신 한 번만 저장한다 (부트 시 불필요한 YAML I/O 제거).
        createNpcInternal("난투장", NpcType.FIELDFIGHT, locNantou);
        createNpcInternal("랭크전", NpcType.DUEL, locRanked);
        createNpcInternal("pot", NpcType.POT, locPot);
        createNpcInternal("수중전", NpcType.UNDERWATER, new Location(world, 19, 95, -43, 180f, 0f));
        createNpcInternal("연습장", NpcType.FFA, locPractice);
        createNpcInternal("전적", NpcType.STATS, locStats);
        saveNpcs();

        plugin.getLogger().info("[NPC] 로비 기본 NPC 6종(난투장, 랭크전, POT, 수중전, 연습장, 전적) 지정 좌표로 자동 생성 완료!");
    }

    public void saveNpcs() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("underwater-npc-added", true);
        ConfigurationSection section = config.createSection("npcs");

        for (HubNpc npc : npcs.values()) {
            ConfigurationSection sec = section.createSection(npc.id());
            sec.set("type", npc.type().name());
            Location loc = npc.location();
            if (loc != null && loc.getWorld() != null) {
                sec.set("world", loc.getWorld().getName());
                sec.set("x", loc.getX());
                sec.set("y", loc.getY());
                sec.set("z", loc.getZ());
                sec.set("yaw", loc.getYaw());
                sec.set("pitch", loc.getPitch());
            }
        }

        try {
            config.save(configFile);
        } catch (IOException e) {
            plugin.getLogger().warning("[NPC] npcs.yml 저장 실패: " + e.getMessage());
        }
    }
}
