package com.meteus.npc;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.ChunkLoadEvent;

/**
 * NPC 상호작용 및 클릭 이벤트 리스너.
 * Interaction 및 ArmorStand에 대한 좌클릭/우클릭을 감지하여
 * 해당 모드로 즉시 이동시키거나 큐에 등록합니다.
 */
public final class NpcListener implements Listener {

    /** 한 번의 우클릭에 interact-at + interact 패킷이 모두 와서 두 번 실행되는 것을 막는 간격. */
    private static final long CLICK_DEBOUNCE_MS = 250L;

    private final NpcService npcService;

    public NpcListener(NpcService npcService) {
        this.npcService = npcService;
    }

    private void click(HubNpc npc, Player player) {
        if (player == null) return;
        com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
        if (wp != null && wp.ruleService() != null && !wp.ruleService().isAccepted(player)) return;
        if (!npcService.tryConsumeClickDebounce(player.getUniqueId(), CLICK_DEBOUNCE_MS)) return;
        npc.handleClick(player, npcService);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent event) {
        Entity target = event.getRightClicked();
        HubNpc npc = npcService.getNpcByEntity(target);
        if (npc != null) {
            event.setCancelled(true);
            click(npc, event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityInteractAt(PlayerInteractAtEntityEvent event) {
        Entity target = event.getRightClicked();
        HubNpc npc = npcService.getNpcByEntity(target);
        if (npc != null) {
            event.setCancelled(true);
            click(npc, event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        Entity target = event.getEntity();
        HubNpc npc = npcService.getNpcByEntity(target);
        if (npc != null) {
            event.setCancelled(true);
            event.setDamage(0);
            if (event.getDamager() instanceof Player player) {
                click(npc, player);
            }
        }
    }

    /** 이전 버전이 청크에 저장해 둔 NPC 엔티티가 늦게 로드되면 현재 NPC와 겹치므로 제거한다. */
    @EventHandler
    public void onEntitiesLoad(org.bukkit.event.world.EntitiesLoadEvent event) {
        org.bukkit.NamespacedKey key = new org.bukkit.NamespacedKey(
                org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(getClass()), HubNpc.TAG_KEY);
        for (Entity entity : event.getEntities()) {
            if (entity.getPersistentDataContainer().has(key, org.bukkit.persistence.PersistentDataType.STRING)
                    && !npcService.isTrackedEntity(entity.getUniqueId())) {
                entity.remove();
            }
        }
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        npcService.clearClickDebounce(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        // 청크 로드 시 해당 청크에 위치한 NPC의 홀로그램/판정 엔티티가 살아 있는지 확인한다.
        // 예전에는 무조건 spawn() 을 호출해 청크가 로드될 때마다 TextDisplay/Interaction 을
        // 전부 파괴하고 새로 만들어 엔티티 churn 과 패킷 폭주를 일으켰다.
        for (HubNpc npc : npcService.getAllNpcs()) {
            org.bukkit.Location loc = npc.rawLocation();
            if (loc == null || loc.getWorld() == null || !loc.getWorld().equals(event.getWorld())) continue;
            if ((loc.getBlockX() >> 4) == event.getChunk().getX()
                    && (loc.getBlockZ() >> 4) == event.getChunk().getZ()) {
                npc.ensureSpawned(npc.type().getOnlineCount(npcService));
            }
        }
    }
}
