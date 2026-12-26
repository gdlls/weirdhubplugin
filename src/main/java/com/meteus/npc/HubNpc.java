package com.meteus.npc;

import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 로비에 배치되는 단일 NPC 인스턴스.
 * - Visual: Citizens 플레이어 NPC (있으면) / 없으면 스킨을 입은 마네킹(전신) 폴백
 * - Hologram: TextDisplay (중앙 정렬 및 굵은 타이틀/온라인 인원)
 * - Hitbox: Interaction (1.0 x 2.0 블록 정밀 클릭 판정) + 몸통 엔티티 자체 히트박스
 */
public final class HubNpc {

    public static final String TAG_KEY = "npc_entity";

    private final Plugin plugin;
    private final NpcSkins skins;
    private final String id;
    private final NpcType type;
    private Location location;

    private UUID titleDisplayUuid;
    private UUID countDisplayUuid;
    private UUID interactionUuid;
    /** Citizens 미설치/실패 시 사용하는 스킨 외형(마네킹) 엔티티. */
    private UUID fallbackUuid;
    private volatile boolean fallbackWanted = true;
    /** 보는 사람별 스킨(전적 NPC): 플레이어 UUID → 그 사람에게만 보이는 몸통 엔티티. */
    private final Map<UUID, UUID> viewerBodies = new HashMap<>();
    /** 플레이어 UUID → 몸통에 실제로 적용된 textures. 바뀐 사람만 다시 만들기 위한 값. */
    private final Map<UUID, String> viewerHeads = new HashMap<>();

    // Direct Entity Reference Caches for 0-allocation and bypassing world.getEntity() lookups
    private TextDisplay titleDisplay;
    private TextDisplay countDisplay;
    private Interaction interaction;
    private Entity fallbackEntity;
    private final Map<UUID, Entity> viewerBodyEntities = new HashMap<>();

    private int lastCount = -1;
    // MEPER - cache the PDC key and reuse a scratch set; syncViewerVisuals runs every second.
    private volatile NamespacedKey cachedTagKey;
    private final Set<UUID> viewerScratch = new HashSet<>();

    public HubNpc(Plugin plugin, NpcSkins skins, String id, NpcType type, Location location) {
        this.plugin = plugin;
        this.skins = skins;
        this.id = id;
        this.type = type;
        this.location = location != null ? location.clone() : null;
    }

    private NamespacedKey tagKey() {
        NamespacedKey key = this.cachedTagKey;
        if (key == null) {
            key = new NamespacedKey(this.plugin, TAG_KEY);
            this.cachedTagKey = key;
        }
        return key;
    }

    public String id() { return id; }
    public NpcType type() { return type; }
    public Location location() { return location != null ? location.clone() : null; }
    public Location rawLocation() { return location; }

    /**
     * 복제 없이 거리 제곱을 구한다. 매 블록 이동마다 호출되는 경로에서
     * location() 이 매번 Location 을 새로 만들던 비용을 없앤다.
     */
    public double distanceSquared(Location from) {
        Location l = this.location;
        if (l == null || from == null || l.getWorld() != from.getWorld()) return Double.MAX_VALUE;
        double dx = l.getX() - from.getX();
        double dy = l.getY() - from.getY();
        double dz = l.getZ() - from.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    public void setLocation(Location loc) { this.location = loc != null ? loc.clone() : null; }

    public UUID titleDisplayUuid() { return titleDisplayUuid; }
    public UUID countDisplayUuid() { return countDisplayUuid; }
    public UUID interactionUuid() { return interactionUuid; }
    public UUID fallbackUuid() { return fallbackUuid; }

    /** 현재 이 NPC가 소유한 (플러그인이 만든) 엔티티인지. */
    public synchronized boolean owns(UUID entityId) {
        return entityId != null && (entityId.equals(titleDisplayUuid)
                || entityId.equals(countDisplayUuid) || entityId.equals(interactionUuid)
                || entityId.equals(fallbackUuid) || viewerBodies.containsValue(entityId));
    }

    private TextDisplay getValidTitleDisplay(World world) {
        if (titleDisplay != null && titleDisplay.isValid()) return titleDisplay;
        if (titleDisplayUuid != null && world != null) {
            Entity found = world.getEntity(titleDisplayUuid);
            if (found instanceof TextDisplay td && td.isValid()) {
                titleDisplay = td;
                return td;
            }
        }
        titleDisplay = null;
        return null;
    }

    private TextDisplay getValidCountDisplay(World world) {
        if (countDisplay != null && countDisplay.isValid()) return countDisplay;
        if (countDisplayUuid != null && world != null) {
            Entity found = world.getEntity(countDisplayUuid);
            if (found instanceof TextDisplay td && td.isValid()) {
                countDisplay = td;
                return td;
            }
        }
        countDisplay = null;
        return null;
    }

    private Interaction getValidInteraction(World world) {
        if (interaction != null && interaction.isValid()) return interaction;
        if (interactionUuid != null && world != null) {
            Entity found = world.getEntity(interactionUuid);
            if (found instanceof Interaction inter && inter.isValid()) {
                interaction = inter;
                return inter;
            }
        }
        interaction = null;
        return null;
    }

    private Entity getValidFallback(World world) {
        if (fallbackEntity != null && fallbackEntity.isValid()) return fallbackEntity;
        if (fallbackUuid != null && world != null) {
            Entity found = world.getEntity(fallbackUuid);
            if (found != null && found.isValid()) {
                fallbackEntity = found;
                return found;
            }
        }
        fallbackEntity = null;
        return null;
    }

    public synchronized boolean isSpawned() {
        Location loc = this.location;
        if (loc == null || loc.getWorld() == null) return false;
        World world = loc.getWorld();
        if (!world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) return false;
        return getValidTitleDisplay(world) != null
                && getValidCountDisplay(world) != null
                && getValidInteraction(world) != null;
    }

    /** 청크 재로드 등으로 홀로그램/판정/폴백 외형이 사라졌을 때만 재생성한다(미로드 청크는 동기 로드 금지). */
    public synchronized void ensureSpawned(int onlineCount) {
        Location loc = this.location;
        if (loc == null || loc.getWorld() == null) return;
        World world = loc.getWorld();
        if (!world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) return;
        if (!isSpawned()) {
            spawn(onlineCount);
        } else if (type.perViewerSkin()) {
            // 전적 NPC: 접속/월드 이동/청크 정리 때마다 각자 자기 머리를 다시 맞춘다.
            syncViewerVisuals();
        } else if (fallbackWanted && !fallbackAlive()) {
            // Citizens 없이 폴백 머리로 버티는 서버에서 청크 정리·/kill 등으로 몸체만
            // 사라지면 "홀로그램만 떠 있는 유령 NPC"가 됐다. 머리만 다시 붙인다.
            spawnFallbackVisual(world, tagKey());
        }
        updateHologram(onlineCount);
    }

    private boolean fallbackAlive() {
        if (fallbackUuid == null) return false;
        World world = location != null ? location.getWorld() : null;
        return world != null && getValidFallback(world) != null;
    }

    /** 스킨이 늦게 도착했을 때(비동기 닉네임 조회) 외형만 다시 만든다. */
    public synchronized void refreshVisual() {
        if (!fallbackWanted) return;
        if (location == null || location.getWorld() == null) return;
        World world = location.getWorld();
        if (!world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) return;
        if (type.perViewerSkin()) {
            // 스킨이 늦게 도착했을 때: 바뀐 사람의 머리만 다시 만든다(전체 재생성 금지).
            syncViewerVisuals();
            return;
        }
        spawnFallbackVisual(world, new NamespacedKey(plugin, TAG_KEY));
    }

    public synchronized void refreshViewerVisualOnly() {
        if (!fallbackWanted || !type.perViewerSkin()) return;
        if (location == null || location.getWorld() == null) return;
        if (!location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) return;
        syncViewerVisuals();
    }

    public synchronized void spawn() {
        spawn(0);
    }

    public synchronized void spawn(int initialCount) {
        if (location == null || location.getWorld() == null) return;
        despawn();
        lastCount = initialCount;

        World world = location.getWorld();
        NamespacedKey key = tagKey();

        // 1. Title TextDisplay (대형 메인 타이틀: 2.4배 확 키워서 온라인보다 훨씬 돋보이게 렌더링)
        Location titleLoc = location.clone().add(0, 2.50, 0);
        this.titleDisplay = world.spawn(titleLoc, TextDisplay.class, td -> {
            td.setBillboard(Display.Billboard.CENTER);
            td.setShadowed(true);
            td.setBackgroundColor(Color.fromARGB(0, 0, 0, 0)); // 완전 투명 배경
            td.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(),
                    new Vector3f(2.4f, 2.4f, 2.4f), // 글씨 확 키움
                    new AxisAngle4f()
            ));
            td.text(type.titleComponent());
            td.setPersistent(false);
            td.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        });
        titleDisplayUuid = titleDisplay.getUniqueId();

        // 2. Count TextDisplay (하단 온라인 카운트: 1.0배 정갈하게 배치)
        Location countLoc = location.clone().add(0, 2.12, 0);
        this.countDisplay = world.spawn(countLoc, TextDisplay.class, td -> {
            td.setBillboard(Display.Billboard.CENTER);
            td.setShadowed(true);
            td.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            td.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(),
                    new Vector3f(1.0f, 1.0f, 1.0f),
                    new AxisAngle4f()
            ));
            td.text(type.buildOnlineLine(Math.max(0, initialCount)));
            td.setPersistent(false);
            td.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        });
        countDisplayUuid = countDisplay.getUniqueId();

        // 3. Interaction (Click Box) — Citizens 가 없어도 클릭은 항상 동작한다.
        this.interaction = world.spawn(location, Interaction.class, inter -> {
            inter.setInteractionWidth(1.0f);
            inter.setInteractionHeight(2.0f);
            inter.setResponsive(true);
            inter.setPersistent(false);
            inter.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        });
        interactionUuid = interaction.getUniqueId();

        // 4. Fallback 외형 — Citizens 가 없거나 API 로드에 실패해도
        //    스킨을 입은 전신 마네킹이 서도록 띄운다.
        //    전적 NPC 는 보는 사람마다 자기 스킨이어야 하므로 인원별로 따로 띄운다.
        if (type.perViewerSkin()) {
            syncViewerVisuals();
        } else {
            spawnFallbackVisual(world, key);
        }
    }

    /**
     * Citizens 미사용 시의 외형.
     *
     * <p>예전에는 <b>투명 아머스탠드 머리에 스킨 머리만</b> 씌웠기 때문에 NPC 가
     * "대가리만 둥둥 떠 있는" 모습이었다. 지금은 플레이어 스킨을 그대로 입는
     * {@link Mannequin} 으로 몸통까지 세운다(마네킹을 못 쓰는 서버에서만 머리 폴백).</p>
     *
     * <p>몸통에도 {@code npc_entity} PDC 를 붙여 클릭 판정이 그대로 동작한다.</p>
     */
    private void spawnFallbackVisual(World world, NamespacedKey key) {
        if (!fallbackWanted) return;
        removeFallbackVisual();
        NpcSkins.Skin skin = skins != null ? skins.skinFor(type) : null;
        Entity body;
        try {
            body = spawnBody(world, key, skin, location.clone(), true);
        } catch (Throwable t) {
            // 예전에는 조용히 삼켜서 "NPC 몸체가 아예 없는데 로그도 없는" 상태가 됐다.
            body = null;
            plugin.getLogger().warning("[NPC] '" + id + "' 폴백 외형 생성 실패: " + t);
        }
        fallbackEntity = body;
        fallbackUuid = body != null ? body.getUniqueId() : null;
        if (body == null) {
            plugin.getLogger().warning("[NPC] '" + id + "' 외형을 만들지 못했습니다 — 홀로그램만 보일 수 있습니다.");
        }
    }

    private void removeFallbackVisual() {
        if (fallbackEntity != null) {
            try { fallbackEntity.remove(); } catch (Throwable ignored) {}
            fallbackEntity = null;
        }
        if (fallbackUuid != null) {
            World world = location != null ? location.getWorld() : null;
            removeEntity(world, fallbackUuid);
            fallbackUuid = null;
        }
    }

    /**
     * 보는 사람별 스킨 외형을 현재 로비 인원에 맞춘다 (전적 NPC 전용).
     *
     * <p>엔티티는 항상 플러그인이 만들고 {@code visible-by-default=false} 로 띄운 뒤
     * 본인에게만 {@code showEntity} 한다. 그래서 다른 사람에게는 이 몸이 아예 보이지 않고,
     * 새로 접속한 사람에게도 자동으로 가려진 상태로 전달된다.</p>
     */
    private synchronized void syncViewerVisuals() {
        if (!fallbackWanted || location == null || location.getWorld() == null) return;
        World world = location.getWorld();
        NamespacedKey key = tagKey();

        Set<UUID> present = this.viewerScratch;
        present.clear();
        for (Player player : world.getPlayers()) {
            UUID playerId = player.getUniqueId();
            present.add(playerId);

            NpcSkins.Skin skin = skins != null ? skins.skinOfPlayer(player) : null;
            String wanted = skin != null && skin.hasTexture() ? skin.textures() : "";
            // 아직 스킨이 없으면 "" 로 정규화한다. null 로 두면 매 초 "스킨이 바뀌었다"고 오판해
            // 몸통을 계속 새로 만든다.
            String applied = viewerHeads.getOrDefault(playerId, "");

            Entity existing = viewerBodyEntities.get(playerId);
            if (existing != null && !existing.isValid()) {
                existing = null;
            }
            if (existing == null) {
                UUID bodyId = viewerBodies.get(playerId);
                if (bodyId != null) {
                    Entity found = world.getEntity(bodyId);
                    if (found != null && found.isValid()) {
                        existing = found;
                        viewerBodyEntities.put(playerId, found);
                    }
                }
            }

            if (existing == null || !existing.isValid() || !wanted.equals(applied)) {
                // 처음 만들거나, 스킨 조회가 늦게 끝나 몸통을 바꿔야 하는 경우에만 다시 만든다.
                if (existing != null) {
                    try { existing.remove(); } catch (Throwable ignored) {}
                    removeEntity(world, existing.getUniqueId());
                }
                Entity body = spawnViewerBody(world, key, skin);
                if (body == null) continue;
                viewerBodies.put(playerId, body.getUniqueId());
                viewerBodyEntities.put(playerId, body);
                viewerHeads.put(playerId, wanted);
                // 생성 직후 한 번만 보여준다. 매 초 다시 보내면 클라이언트가 엔티티를 재생성해 깜빡인다.
                player.showEntity(plugin, body);
            }
        }

        // 로비를 떠난(로그아웃/월드 이동) 사람의 몸통은 남겨두지 않는다.
        for (Iterator<Map.Entry<UUID, UUID>> it = viewerBodies.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, UUID> entry = it.next();
            if (present.contains(entry.getKey())) continue;
            Entity cached = viewerBodyEntities.remove(entry.getKey());
            if (cached != null) {
                try { cached.remove(); } catch (Throwable ignored) {}
            }
            removeEntity(world, entry.getValue());
            viewerHeads.remove(entry.getKey());
            it.remove();
        }
    }

    /** 보는 사람 1명의 몸통. 스킨을 아직 못 구했으면 기본 스킨으로 띄운다. */
    private Entity spawnViewerBody(World world, NamespacedKey key, NpcSkins.Skin skin) {
        try {
            return spawnBody(world, key, skin, location.clone(), false);
        } catch (Throwable t) {
            plugin.getLogger().warning("[NPC] '" + id + "' 플레이어별 외형 생성 실패: " + t);
            return null;
        }
    }

    /**
     * 스킨을 입은 NPC 몸통 엔티티.
     *
     * <p>{@link Mannequin} 은 플레이어와 같은 모델/스킨을 가진 엔티티라
     * 머리만 덩그러니 뜨던 문제 없이 전신 NPC 가 된다.</p>
     *
     * @param visibleByDefault false 면 아무에게도 보이지 않고, {@code showEntity} 한 사람에게만 보인다.
     */
    private Entity spawnBody(World world, NamespacedKey key, NpcSkins.Skin skin, Location at,
                             boolean visibleByDefault) {
        try {
            return world.spawn(at, Mannequin.class, mannequin -> {
                mannequin.setPersistent(false);
                mannequin.setGravity(false);
                mannequin.setInvulnerable(true);
                mannequin.setSilent(true);
                mannequin.setCollidable(false);
                mannequin.setCustomNameVisible(false);
                try {
                    mannequin.setAI(false);
                } catch (Throwable ignored) {}
                try {
                    mannequin.setImmovable(true);
                } catch (Throwable ignored) {}
                try {
                    // 마네킹 하단에 붙는 기본 설명 라벨 제거 (네임태그가 NPC 홀로그램과 겹친다).
                    mannequin.setDescription(Component.empty());
                } catch (Throwable ignored) {}
                try {
                    mannequin.setVisibleByDefault(visibleByDefault);
                } catch (Throwable ignored) {}
                var profile = type.createProfile(skin);
                if (profile != null) {
                    try {
                        mannequin.setProfile(profile);
                    } catch (Throwable ignored) {}
                }
                mannequin.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
            });
        } catch (Throwable t) {
            // 마네킹을 지원하지 않는 서버(구버전)에서는 예전처럼 스킨 머리만이라도 띄운다.
            plugin.getLogger().warning("[NPC] '" + id + "' 마네킹 생성 실패(" + t + ") — 스킨 머리로 대체합니다.");
            return spawnHeadStand(world, key, skin, at, visibleByDefault);
        }
    }

    /** 최후 폴백: 투명 아머스탠드 + 스킨 헤드(머리만 보인다). */
    private Entity spawnHeadStand(World world, NamespacedKey key, NpcSkins.Skin skin, Location at,
                                  boolean visibleByDefault) {
        ArmorStand stand = world.spawn(at, ArmorStand.class, as -> {
            as.setInvisible(true);
            as.setBasePlate(false);
            as.setArms(false);
            as.setGravity(false);
            as.setInvulnerable(true);
            as.setSilent(true);
            as.setCollidable(false);
            as.setCanPickupItems(false);
            as.setPersistent(false);
            try {
                as.setVisibleByDefault(visibleByDefault);
            } catch (Throwable ignored) {}
            as.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        });
        var equipment = stand.getEquipment();
        if (equipment != null) {
            ItemStack head = type.createHead(skin);
            if (head != null) equipment.setHelmet(head);
            ItemStack chest = type.createChestplate();
            if (chest != null) equipment.setChestplate(chest);
            ItemStack legs = type.createLeggings();
            if (legs != null) equipment.setLeggings(legs);
            ItemStack boots = type.createBoots();
            if (boots != null) equipment.setBoots(boots);
        }
        return stand;
    }

    private synchronized void removeViewerVisuals() {
        if (viewerBodies.isEmpty() && viewerBodyEntities.isEmpty()) return;
        World world = location != null ? location.getWorld() : null;
        for (Entity body : viewerBodyEntities.values()) {
            if (body != null) {
                try { body.remove(); } catch (Throwable ignored) {}
            }
        }
        viewerBodyEntities.clear();
        for (UUID standId : viewerBodies.values()) {
            removeEntity(world, standId);
        }
        viewerBodies.clear();
        viewerHeads.clear();
    }

    /**
     * Citizens 사용 가능 여부에 따라 폴백 외형을 켜고 끈다.
     * Citizens 가 있으면 진짜 플레이어 NPC 가 보이므로 중복되지 않게 숨긴다.
     */
    public synchronized void setFallbackVisible(boolean visible) {
        this.fallbackWanted = visible;
        if (!visible) {
            removeFallbackVisual();
            removeViewerVisuals();
            return;
        }
        if (location == null || location.getWorld() == null) return;
        if (type.perViewerSkin()) {
            syncViewerVisuals();
            return;
        }
        if (getValidFallback(location.getWorld()) == null) {
            spawnFallbackVisual(location.getWorld(), tagKey());
        }
    }

    public boolean fallbackVisible() {
        return fallbackUuid != null;
    }

    public synchronized void despawn() {
        World world = location != null ? location.getWorld() : null;
        if (titleDisplay != null) {
            try { titleDisplay.remove(); } catch (Throwable ignored) {}
            titleDisplay = null;
        }
        if (titleDisplayUuid != null) {
            removeEntity(world, titleDisplayUuid);
            titleDisplayUuid = null;
        }
        if (countDisplay != null) {
            try { countDisplay.remove(); } catch (Throwable ignored) {}
            countDisplay = null;
        }
        if (countDisplayUuid != null) {
            removeEntity(world, countDisplayUuid);
            countDisplayUuid = null;
        }
        if (interaction != null) {
            try { interaction.remove(); } catch (Throwable ignored) {}
            interaction = null;
        }
        if (interactionUuid != null) {
            removeEntity(world, interactionUuid);
            interactionUuid = null;
        }
        removeFallbackVisual();
        removeViewerVisuals();
    }

    /**
     * 저장된 월드가 null 이거나 언로드됐더라도 엔티티를 찾아 제거한다.
     */
    private static void removeEntity(World world, UUID entityId) {
        Entity found = null;
        if (world != null) {
            try {
                found = world.getEntity(entityId);
            } catch (Throwable ignored) {}
        }
        if (found == null) {
            try {
                found = org.bukkit.Bukkit.getEntity(entityId);
            } catch (Throwable ignored) {}
        }
        if (found != null) {
            try {
                found.remove();
            } catch (Throwable ignored) {}
        }
    }

    public synchronized void updateHologram(int onlineCount) {
        if (location == null || location.getWorld() == null) return;
        World world = location.getWorld();
        if (!world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) return;

        TextDisplay td = getValidCountDisplay(world);
        if (td != null) {
            if (onlineCount == lastCount) return;
            lastCount = onlineCount;
            td.text(type.buildOnlineLine(onlineCount));
        } else {
            spawn(onlineCount);
        }
    }

    public void handleClick(org.bukkit.entity.Player player, NpcType.NpcContext ctx) {
        if (player == null || ctx == null) return;
        type.execute(player, ctx);
    }
}
