package com.meteus.npc;

import com.meteus.MeteusPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Citizens 연동 훅.
 *
 * <p>구형 아머스탠드 본체를 없애고 Citizens 플레이어 NPC가 로비 NPC의 외형을 담당한다.
 * Citizens 클래스는 서버에 항상 있다고 가정할 수 없으므로 전부 리플렉션으로 접근한다
 * (플러그인 컴파일 타임 의존성 없음).</p>
 *
 * <ul>
 *   <li>구형 NPC 스킨헤드의 textures base64 → Citizens SkinTrait 로 그대로 이전</li>
 *   <li>NPC 머리 위 네임태그(NAME PLATE) 숨김</li>
 *   <li>NPCRightClickEvent / NPCLeftClickEvent 를 Bukkit PluginManager 로 동적 등록</li>
 *   <li>기존에 만들어진 구형 Citizens NPC(난투장/랭크전/pot/연습장/내 전적) 재사용·정리</li>
 * </ul>
 */
public final class CitizensHook {

    private static final long CLICK_DEBOUNCE_MS = 250L;

    private final MeteusPlugin plugin;
    private final NpcService npcService;
    private final Map<Integer, String> npcIdToHubId = new ConcurrentHashMap<>();
    /** 스킨 적용 실패 경고를 1회만 남기기 위한 키 집합. */
    private final Set<String> skinWarnings = ConcurrentHashMap.newKeySet();
    private final Listener listener = new Listener() {};

    private boolean available;
    /** Citizens 가 saves.yml 의 NPC 를 모두 읽기 전에 createNPC 하면 매 부팅마다 중복 NPC 가 쌓인다. */
    private volatile boolean initialSyncDone;
    private BukkitTask initialSyncTask;
    private int initialSyncTicks;
    private ClassLoader citizensLoader;
    private Class<?> npcClass;
    private Class<?> registryClass;
    private Class<?> skinTraitClass;
    private Class<?> metadataClass;
    /** net.citizensnpcs.trait.Gravity — 없으면 null (구버전 Citizens). */
    private Class<?> gravityTraitClass;
    private Object registry;
    private BukkitTask nameplateTask;

    public CitizensHook(MeteusPlugin plugin, NpcService npcService) {
        this.plugin = plugin;
        this.npcService = npcService;
    }

    public boolean isAvailable() {
        return available;
    }

    public void init() {
        Plugin citizens = Bukkit.getPluginManager().getPlugin("Citizens");
        if (citizens == null || !citizens.isEnabled()) {
            plugin.getLogger().info("[CitizensHook] Citizens 플러그인이 없어 마네킹(전신) 폴백 외형을 사용합니다. "
                    + "(홀로그램/클릭 판정은 정상 동작)");
            return;
        }
        try {
            // Paper 플러그인은 클래스로더가 격리되어 있어 Class.forName 만으로는 Citizens API가 보이지 않는다.
            // Citizens 플러그인의 클래스로더로 API/이벤트/SkinTrait 클래스를 로드한다.
            citizensLoader = citizens.getClass().getClassLoader();
            Class<?> apiClass = Class.forName("net.citizensnpcs.api.CitizensAPI", true, citizensLoader);
            registryClass = Class.forName("net.citizensnpcs.api.npc.NPCRegistry", true, citizensLoader);
            npcClass = Class.forName("net.citizensnpcs.api.npc.NPC", true, citizensLoader);
            skinTraitClass = Class.forName("net.citizensnpcs.trait.SkinTrait", true, citizensLoader);
            metadataClass = Class.forName("net.citizensnpcs.api.npc.NPC$Metadata", true, citizensLoader);
            try {
                gravityTraitClass = Class.forName("net.citizensnpcs.trait.Gravity", true, citizensLoader);
            } catch (Throwable ignored) {
                gravityTraitClass = null;
            }
            registry = apiClass.getMethod("getNPCRegistry").invoke(null);
            if (registry == null) throw new IllegalStateException("NPCRegistry is null");

            available = true;
            registerClickEvents();
            // Citizens 는 onEnable 직후 saves.yml 을 비동기로 읽는다. 그 전에 동기화하면
            // 기존 NPC 를 못 찾고 새로 만들어 부팅할 때마다 5개씩 중복이 쌓인다.
            scheduleInitialSync(citizens);
            // Citizens/클라이언트 상태에 따라 네임태그가 다시 보이는 경우를 주기적으로 막는다.
            nameplateTask = Bukkit.getScheduler().runTaskTimer(plugin, this::enforceNameplates, 40L, 40L);
        } catch (Throwable t) {
            available = false;
            plugin.getLogger().warning("[CitizensHook] Citizens API 로드 실패: " + t);
        }
    }

    public void shutdown() {
        if (nameplateTask != null && !nameplateTask.isCancelled()) nameplateTask.cancel();
        if (initialSyncTask != null && !initialSyncTask.isCancelled()) initialSyncTask.cancel();
        if (!available) return;
        for (Integer id : new ArrayList<>(npcIdToHubId.keySet())) {
            try {
                Object npc = getById(id);
                if (npc != null) npcClass.getMethod("despawn").invoke(npc);
            } catch (Throwable ignored) {}
        }
        npcIdToHubId.clear();
    }

    /**
     * Citizens 가 저장된 NPC 를 모두 로드할 때까지 기다렸다가 최초 동기화를 수행한다.
     * - saves.yml 에 NPC 가 없으면 2초 후 바로 생성
     * - NPC 가 있으면 레지스트리 로드 수가 기대치에 도달할 때까지 최대 60초 대기
     */
    private void scheduleInitialSync(Plugin citizens) {
        int expected = countSavedNpcs(citizens);
        initialSyncTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!available || initialSyncDone) return;
            initialSyncTicks += 10;
            int loaded = allNpcs().size();
            if (loaded == 0) {
                if ((expected == 0 && initialSyncTicks >= 40) || initialSyncTicks >= 1200) {
                    finishInitialSync();
                }
                return;
            }
            if (loaded >= expected || expected == 0 || initialSyncTicks >= 1200) {
                finishInitialSync();
            }
        }, 20L, 10L);
    }

    private void finishInitialSync() {
        if (initialSyncTask != null && !initialSyncTask.isCancelled()) initialSyncTask.cancel();
        initialSyncDone = true;
        syncAll();
        plugin.getLogger().info("[CitizensHook] Citizens NPC 모드 활성화 (" + npcIdToHubId.size() + "개 연동)");
    }

    /** Citizens saves.yml 의 NPC 수 (아직 파일이 없으면 0). */
    private int countSavedNpcs(Plugin citizens) {
        try {
            File file = new File(citizens.getDataFolder(), "saves.yml");
            if (!file.isFile()) return 0;
            org.bukkit.configuration.file.YamlConfiguration yaml =
                    org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
            // Citizens 버전에 따라 npc 가 리스트(구형) 또는 id 키 맵(신형)으로 저장된다.
            org.bukkit.configuration.ConfigurationSection section = yaml.getConfigurationSection("npc");
            if (section != null) return section.getKeys(false).size();
            return yaml.getMapList("npc").size();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** 모든 로비 NPC의 Citizens 본체를 현재 위치/스킨으로 동기화한다. */
    public void syncAll() {
        if (!available || !initialSyncDone) return;
        for (HubNpc npc : npcService.getAllNpcs()) {
            syncNpc(npc);
        }
    }

    /** NPC 하나의 Citizens 본체를 생성하거나 갱신한다. */
    public void syncNpc(HubNpc hub) {
        if (!available || !initialSyncDone || hub == null) return;
        if (hub.type() != null && hub.type().perViewerSkin()) {
            // 전적 NPC 는 보는 사람마다 스킨이 달라야 하는데 Citizens NPC 는 스킨이 하나뿐이다.
            // 예전에 만들어진 Citizens 본체가 남아 있으면 스티브 몸통이 겹치므로 정리하고,
            // 플러그인 엔티티(인원별 전신 마네킹)로만 그린다.
            destroyMatches(hub);
            hub.setFallbackVisible(true);
            return;
        }
        try {
            List<Object> matches = findMatches(hub);
            Object npc = matches.isEmpty() ? null : matches.get(0);
            // 같은 타입의 구형/중복 NPC는 정리한다.
            for (int i = 1; i < matches.size(); i++) {
                try {
                    npcClass.getMethod("destroy").invoke(matches.get(i));
                } catch (Throwable ignored) {}
            }

            String keyName = "wh_" + hub.id();
            if (npc == null) {
                npc = registryClass.getMethod("createNPC", EntityType.class, String.class)
                        .invoke(registry, EntityType.PLAYER, keyName);
            }
            if (npc == null) return;

            try {
                npcClass.getMethod("setName", String.class).invoke(npc, keyName);
            } catch (Throwable ignored) {}
            try {
                npcClass.getMethod("setProtected", boolean.class).invoke(npc, true);
            } catch (Throwable ignored) {}
            try {
                npcClass.getMethod("setUseMinecraftAI", boolean.class).invoke(npc, false);
            } catch (Throwable ignored) {}
            try {
                // Citizens 자체 이름 홀로그램도 끈다 (아래 TextDisplay 홀로그램만 사용).
                npcClass.getMethod("setAlwaysUseNameHologram", boolean.class).invoke(npc, false);
            } catch (Throwable ignored) {}
            disableGravity(npc);

            hideNameplate(npc);
            place(npc, hub.location());
            // 스킨은 반드시 "스폰된 뒤"에 적용한다. Citizens 의 SkinTrait 는 스킨이 바뀌면
            // 실제 플레이어 엔티티(cosmetic entity)에 반영하는데, 스폰 전에 바꾸면 그 시점에는
            // 엔티티가 없어 변경이 조용히 무시될 수 있다. (→ NPC 가 스티브로 남던 원인)
            if (!applySkin(npc, hub.type()) && !skinLookupPending(hub.type())) {
                warnOnce(hub.type().name(),
                        "[CitizensHook] '" + hub.id() + "' 스킨 적용 실패 — 기본 스킨으로 표시됩니다. "
                                + "config.yml 의 npc.skins." + hub.type().name() + " 닉네임을 확인하세요.");
            }
            hideNameplate(npc);
            if (spawned(npc)) {
                // Citizens 본체가 실제로 서 있을 때만 마네킹 폴백을 숨긴다.
                hub.setFallbackVisible(false);
            } else {
                hub.setFallbackVisible(true);
            }

            int id = (int) npcClass.getMethod("getId").invoke(npc);
            npcIdToHubId.put(id, hub.id());
        } catch (Throwable t) {
            plugin.getLogger().warning("[CitizensHook] NPC '" + hub.id() + "' 동기화 실패: " + t);
            // Citizens 외형 생성 실패 시 최소한 마네킹이라도 보이게 한다.
            hub.setFallbackVisible(true);
        }
    }

    public void removeNpc(String hubId) {
        if (!available || hubId == null) return;
        Integer found = null;
        for (Map.Entry<Integer, String> e : npcIdToHubId.entrySet()) {
            if (e.getValue().equalsIgnoreCase(hubId)) {
                found = e.getKey();
                break;
            }
        }
        if (found == null) {
            // 매핑이 아직 없어도 같은 이름/타입으로 찾아 정리한다.
            HubNpc hub = npcService.getNpc(hubId);
            NpcType type = hub != null ? hub.type() : null;
            for (Object npc : allNpcs()) {
                if (matchesHub(npc, hubId, type)) {
                    try {
                        npcClass.getMethod("destroy").invoke(npc);
                    } catch (Throwable ignored) {}
                }
            }
            return;
        }
        try {
            Object npc = getById(found);
            if (npc != null) npcClass.getMethod("destroy").invoke(npc);
        } catch (Throwable ignored) {}
        npcIdToHubId.remove(found);
    }

    public void removeAll() {
        if (!available) return;
        for (Integer id : new ArrayList<>(npcIdToHubId.keySet())) {
            try {
                Object npc = getById(id);
                if (npc != null) npcClass.getMethod("destroy").invoke(npc);
            } catch (Throwable ignored) {}
        }
        npcIdToHubId.clear();
    }

    // ---------- Citizens internals ----------

    /**
     * 로비 NPC 는 제자리에 서 있기만 하므로 중력을 끈다. Citizens 는 중력이 켜진 플레이어 NPC 마다 매 틱
     * 낙하 물리(이동·충돌 계산)를 돌리는데, 중력 트레잇을 끄면 그 계산을 건너뛴다. 위치는 place() 가 정한다.
     */
    private void disableGravity(Object npc) {
        if (gravityTraitClass == null) return;
        try {
            Object gravity = npcClass.getMethod("getOrAddTrait", Class.class).invoke(npc, gravityTraitClass);
            gravityTraitClass.getMethod("setHasGravity", boolean.class).invoke(gravity, false);
        } catch (Throwable ignored) {}
    }

    private List<Object> allNpcs() {
        List<Object> out = new ArrayList<>();
        try {
            for (Object npc : (Iterable<?>) registry) out.add(npc);
        } catch (Throwable ignored) {}
        return out;
    }

    private Object getById(int id) {
        try {
            // NPCRegistry#getById(int) — 없으면 null.
            return registryClass.getMethod("getById", int.class).invoke(registry, id);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private List<Object> findMatches(HubNpc hub) {
        List<Object> out = new ArrayList<>();
        for (Object npc : allNpcs()) {
            if (matchesHub(npc, hub.id(), hub.type())) out.add(npc);
        }
        // 정확한 이름(wh_<id>)이 있으면 그걸 첫 번째로 올린다.
        String wanted = "wh_" + hub.id().toLowerCase(Locale.ROOT);
        out.sort((a, b) -> Boolean.compare(!wanted.equalsIgnoreCase(nameOf(a)), !wanted.equalsIgnoreCase(nameOf(b))));
        return out;
    }

    private boolean matchesHub(Object npc, String hubId, NpcType type) {
        String name = nameOf(npc);
        if (name == null || name.isEmpty()) return false;
        String targetWh = "wh_" + hubId;
        if (name.equalsIgnoreCase(targetWh) || name.equalsIgnoreCase(hubId)) return true;
        // 이미 다른 허브 NPC 소유(`wh_<다른ID>`) 이거나 이미 다른 ID 에 매핑된 Citizens NPC 는 가로채지 않는다.
        if (name.toLowerCase(Locale.ROOT).startsWith("wh_")) return false;
        try {
            int id = (int) npcClass.getMethod("getId").invoke(npc);
            String mapped = npcIdToHubId.get(id);
            if (mapped != null && !mapped.equalsIgnoreCase(hubId)) return false;
        } catch (Throwable ignored) {}
        return type != null && NpcType.match(name) == type;
    }

    private String nameOf(Object npc) {
        try {
            return (String) npcClass.getMethod("getName").invoke(npc);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void place(Object npc, Location loc) throws Exception {
        if (loc == null || loc.getWorld() == null) return;
        boolean spawned = (boolean) npcClass.getMethod("isSpawned").invoke(npc);
        if (!spawned) {
            npcClass.getMethod("spawn", Location.class).invoke(npc, loc);
        } else {
            Object entity = npcClass.getMethod("getEntity").invoke(npc);
            if (entity instanceof Entity e) {
                e.teleport(loc);
            } else {
                // 엔티티가 아직 없으면 despawn 후 새 위치로 스폰.
                npcClass.getMethod("despawn").invoke(npc);
                npcClass.getMethod("spawn", Location.class).invoke(npc, loc);
            }
        }
        hideNameplate(npc);
    }

    /** 이 허브 NPC 에 해당하는 Citizens NPC(구형/중복 포함)를 모두 제거한다. */
    private void destroyMatches(HubNpc hub) {
        for (Object npc : findMatches(hub)) {
            try {
                npcClass.getMethod("destroy").invoke(npc);
            } catch (Throwable ignored) {}
        }
    }

    /** 스킨을 아직 Mojang 에서 조회 중인 상태 — 실패가 아니라 대기다. */
    private boolean skinLookupPending(NpcType type) {
        NpcSkins skins = npcService.skins();
        return skins != null && skins.originFor(type) == NpcSkins.Origin.FETCHING;
    }

    /** Citizens NPC 가 실제로 스폰되어 서 있는지. 확인 불가면 true(폴백 중복 방지). */
    private boolean spawned(Object npc) {
        try {
            return (boolean) npcClass.getMethod("isSpawned").invoke(npc);
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * Citizens NPC 에 스킨을 적용한다.
     *
     * <p>{@link NpcSkins} 가 해석한 textures(+서명)를 그대로 넘기고, 데이터가 없으면
     * 닉네임 조회로 폴백한다. 예전 구현은 모든 예외를 {@code catch (Throwable ignored)} 로
     * 삼켜서 "스킨이 왜 안 붙는지" 알 방법이 없었다.</p>
     *
     * @return 스킨 데이터를 넘겼으면 true, 스킨이 없거나 실패하면 false
     */
    private boolean applySkin(Object npc, NpcType type) {
        if (skinTraitClass == null || type == null) return false;

        NpcSkins.Skin skin = npcService.skins() != null ? npcService.skins().skinFor(type) : null;
        String lookup = skin != null ? skin.ownerName() : null;
        if (lookup == null || lookup.isBlank()) lookup = type.skinProfileName();

        try {
            Object trait = npcClass.getMethod("getOrAddTrait", Class.class).invoke(npc, skinTraitClass);

            if (skin != null && skin.hasTexture()) {
                if (!NpcSkins.hasTexturesJson(skin.textures())) {
                    throw new IllegalArgumentException("textures base64 형식 오류");
                }
                // Citizens 는 이 값을 스폰 시점에 엔티티 프로필로 복사한다.
                skinTraitClass.getMethod("setSkinPersistent", String.class, String.class, String.class)
                        .invoke(trait, lookup != null ? lookup : type.id(),
                                skin.signatureOrEmpty(), skin.textures());
                return true;
            }

            if (lookup == null || lookup.isBlank()) {
                // 전적(STATS) NPC 처럼 스킨 소스가 아직 없는 경우.
                return false;
            }
            setSkinName(trait, lookup);
            return true;
        } catch (Throwable t) {
            warnOnce(type.name(), "[CitizensHook] '" + type.name() + "' 스킨 적용 실패(" + t
                    + ") — 닉네임 조회로 재시도합니다.");
            if (lookup == null || lookup.isBlank()) return false;
            try {
                Object trait = npcClass.getMethod("getOrAddTrait", Class.class).invoke(npc, skinTraitClass);
                setSkinName(trait, lookup);
                return true;
            } catch (Throwable t2) {
                warnOnce(type.name() + ":name", "[CitizensHook] '" + type.name()
                        + "' 닉네임 스킨 조회도 실패: " + t2);
                return false;
            }
        }
    }

    /** Citizens 버전에 따라 존재하는 setSkinName 시그니처를 골라 호출한다. */
    private void setSkinName(Object trait, String name) throws Exception {
        try {
            skinTraitClass.getMethod("setSkinName", String.class, boolean.class).invoke(trait, name, true);
        } catch (NoSuchMethodException e) {
            skinTraitClass.getMethod("setSkinName", String.class).invoke(trait, name);
        }
    }

    /** 같은 문제로 로그가 매 틱 도배되지 않도록 1회만 남긴다. */
    private void warnOnce(String key, String message) {
        if (skinWarnings.add(key)) plugin.getLogger().warning(message);
    }

    /**
     * NPC 머리 위 네임태그를 숨긴다.
     * Citizens 의 Metadata.NAMEPLATE_VISIBLE 과 자체 이름 홀로그램을 모두 끄고,
     * 엔티티 customNameVisible 도 주기적으로 강제 해제한다.
     */
    private void hideNameplate(Object npc) {
        Object data = null;
        try {
            data = npcClass.getMethod("data").invoke(npc);
        } catch (Throwable ignored) {}
        if (data != null) {
            setPersistent(data, metadata("NAMEPLATE_VISIBLE"), Boolean.FALSE);
            setPersistent(data, metadata("ALWAYS_USE_NAME_HOLOGRAM"), Boolean.FALSE);
        }
        forceHideEntityName(npc);
    }

    /** Citizens 버전별로 존재하는 Metadata enum 상수를 안전하게 꺼낸다. */
    private Object metadata(String name) {
        if (metadataClass == null) return null;
        try {
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object value = Enum.valueOf((Class<? extends Enum>) metadataClass, name);
            return value;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * MetadataStore#setPersistent(NPC.Metadata, Object) 를 정확히 호출한다.
     * 예전 구현은 2인자 메서드를 이름만 보고 찾다가 setPersistent(String, Object) 를
     * 골라 enum 키를 String 자리에 넘겼고, 예외가 조용히 무시되어 네임태그가 계속 보였다.
     */
    private void setPersistent(Object data, Object key, Object value) {
        if (data == null || key == null || metadataClass == null) return;
        try {
            Method method = data.getClass().getMethod("setPersistent", metadataClass, Object.class);
            method.setAccessible(true);
            method.invoke(data, key, value);
            return;
        } catch (Throwable ignored) {}
        try {
            // 구현체가 인터페이스 메서드를 노출하지 않는 경우를 위한 폴백.
            Class<?> store = npcClass.getMethod("data").getReturnType();
            store.getMethod("setPersistent", metadataClass, Object.class).invoke(data, key, value);
        } catch (Throwable ignored) {}
    }

    private void forceHideEntityName(Object npc) {
        try {
            Object entity = npcClass.getMethod("getEntity").invoke(npc);
            if (entity instanceof Entity e) e.setCustomNameVisible(false);
        } catch (Throwable ignored) {}
    }

    private void enforceNameplates() {
        if (!available) return;
        for (Integer id : npcIdToHubId.keySet()) {
            try {
                Object npc = getById(id);
                if (npc != null) forceHideEntityName(npc);
            } catch (Throwable ignored) {}
        }
    }

    private void registerClickEvents() {
        for (String className : List.of("net.citizensnpcs.api.event.NPCRightClickEvent",
                "net.citizensnpcs.api.event.NPCLeftClickEvent")) {
            try {
                Class<?> eventClass = Class.forName(className, true, citizensLoader);
                @SuppressWarnings("unchecked")
                Class<? extends Event> typed = (Class<? extends Event>) eventClass;
                Bukkit.getPluginManager().registerEvent(typed, listener, EventPriority.NORMAL,
                        (l, event) -> handleClick(event), plugin);
            } catch (Throwable ignored) {}
        }
    }

    private void handleClick(Event event) {
        try {
            Object npc = event.getClass().getMethod("getNPC").invoke(event);
            Object clicker = event.getClass().getMethod("getClicker").invoke(event);
            if (!(clicker instanceof Player player) || npc == null) return;

            int id = (int) npcClass.getMethod("getId").invoke(npc);
            String hubId = npcIdToHubId.get(id);
            HubNpc hub = hubId != null ? npcService.getNpc(hubId) : null;
            if (hub == null) {
                // 매핑이 없을 때(재시작 직후 등) 이름/타입으로 보정.
                NpcType type = NpcType.match(nameOf(npc));
                if (type != null) {
                    for (HubNpc candidate : npcService.getAllNpcs()) {
                        if (candidate.type() == type) {
                            hub = candidate;
                            npcIdToHubId.put(id, candidate.id());
                            break;
                        }
                    }
                }
            }
            if (hub == null) return;
            com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
            if (wp != null && wp.ruleService() != null && !wp.ruleService().isAccepted(player)) return;
            if (!npcService.tryConsumeClickDebounce(player.getUniqueId(), CLICK_DEBOUNCE_MS)) return;
            hub.handleClick(player, npcService);
        } catch (Throwable ignored) {}
    }

}
