package com.meteus.uhc;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.event.world.ChunkLoadEvent;

/**
 * UHC 월드 보호 및 몹 자연생성 완전 차단 리스너.
 * - 몹 자연 생성(괴물, 동물, 슬라임, 팬텀, 습격, 주민 등) 일체 차단
 * - 청크 로드 시 잔존 몹 자동 제거
 * - 500x500 월드보더 경계 및 Y=202 고도 제한 이탈 방지
 * - 맵 롤백 중 블록 수정 차단
 */
public final class UHCProtectionListener implements Listener {

    private final UHCService uhcService;
    /** 경계 이탈 보정/메시지 스팸 방지 (UUID → 마지막 처리 시각). */
    private final java.util.Map<java.util.UUID, Long> lastCorrection = new java.util.concurrent.ConcurrentHashMap<>();

    public UHCProtectionListener(UHCService uhcService) {
        this.uhcService = uhcService;
    }

    /**
     * UHC 월드 내 모든 몹 자연 생성을 완전 차단 (CUSTOM/관리자 소환 제외).
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (!uhcService.isUhcWorld(event.getLocation().getWorld())) return;

        // 플러그인/관리자의 의도적 소환(CUSTOM, /summon = COMMAND) 외에
        // 모든 자연생성(NATURAL, CHUNK_GEN, SPAWNER 등) 차단
        CreatureSpawnEvent.SpawnReason reason = event.getSpawnReason();
        if (reason != CreatureSpawnEvent.SpawnReason.CUSTOM
                && reason != CreatureSpawnEvent.SpawnReason.COMMAND) {
            event.setCancelled(true);
        }
    }

    /**
     * 지형 청크 로드 시 지형과 함께 생성되었던 잔존 몹/동물 자동 소거.
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onChunkLoad(ChunkLoadEvent event) {
        if (!uhcService.isUhcWorld(event.getWorld())) return;
        for (Entity entity : event.getChunk().getEntities()) {
            if (entity instanceof LivingEntity && !(entity instanceof Player)) {
                entity.remove();
            }
        }
    }

    private static boolean isWithinBounds(Location loc) {
        if (loc == null) return false;
        int x = loc.getBlockX();
        int z = loc.getBlockZ();
        int y = loc.getBlockY();
        return x >= -UHCService.HALF_SIZE && x <= UHCService.HALF_SIZE
                && z >= UHCService.MIN_Z && z <= UHCService.MAX_Z
                && y <= UHCService.MAX_Y;
    }

    private void sendBorderWarning(Player player) {
        long now = System.currentTimeMillis();
        Long last = lastCorrection.get(player.getUniqueId());
        if (last != null && now - last < 1000L) return;
        lastCorrection.put(player.getUniqueId(), now);
        player.sendMessage(com.meteus.util.Text.legacy(
                "§c월드 경계(500x500)와 높이 제한(Y=" + UHCService.MAX_Y + ") 밖으로 나갈 수 없습니다."));
    }

    /**
     * 500x500 월드보더 경계 및 Y=202 고도 제한 이탈 방지.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) return;
        Player player = event.getPlayer();
        if (!uhcService.isUhcWorld(player.getWorld())) return;

        Location to = event.getTo();
        if (to == null || isWithinBounds(to)) return;

        player.setFallDistance(0f);
        Location from = event.getFrom();
        if (isWithinBounds(from)) {
            event.setTo(from);
            sendBorderWarning(player);
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastCorrection.get(player.getUniqueId());
        if (last != null && now - last < 1000L) {
            event.setCancelled(true);
            return;
        }
        Location safe = uhcService.findSafeSurfaceLocation();
        if (safe != null) {
            event.setTo(safe);
        } else {
            event.setCancelled(true);
        }
        sendBorderWarning(player);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location to = event.getTo();
        if (to == null || !uhcService.isUhcWorld(to.getWorld())) return;
        if (isWithinBounds(to)) return;
        Player player = event.getPlayer();
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND
                && (player.isOp() || player.hasPermission("meteus.admin"))) {
            return;
        }
        event.setCancelled(true);
        player.setFallDistance(0f);
        sendBorderWarning(player);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onVehicleMove(VehicleMoveEvent event) {
        Location to = event.getTo();
        if (!uhcService.isUhcWorld(to.getWorld()) || isWithinBounds(to)) return;
        boolean hasPlayer = false;
        for (Entity passenger : event.getVehicle().getPassengers()) {
            if (passenger instanceof Player p) {
                hasPlayer = true;
                sendBorderWarning(p);
            }
        }
        if (!hasPlayer) return;
        Location back = isWithinBounds(event.getFrom()) ? event.getFrom() : uhcService.findSafeSurfaceLocation();
        if (back != null) {
            event.getVehicle().teleport(back);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!uhcService.isUhcWorld(event.getBlock().getWorld())) return;
        if (uhcService.isResetting()) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(com.meteus.util.Text.legacy("§e[난투장] 맵 초기화 중에는 블록을 설치할 수 없습니다."));
            return;
        }
        if (!isWithinBounds(event.getBlock().getLocation())) {
            event.setCancelled(true);
            sendBorderWarning(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreakDuringReset(BlockBreakEvent event) {
        if (!uhcService.isUhcWorld(event.getBlock().getWorld())) return;
        if (uhcService.isResetting()) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(com.meteus.util.Text.legacy("§e[난투장] 맵 초기화 중에는 블록을 부술 수 없습니다."));
        }
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        lastCorrection.remove(event.getPlayer().getUniqueId());
    }
}
