package com.meteus.rule;

import com.meteus.MeteusPlugin;
import com.meteus.listener.ConnectionListener;
import com.meteus.util.Text;
import io.papermc.paper.event.connection.PlayerConnectionValidateLoginEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.vehicle.VehicleEnterEvent;

import java.util.UUID;

public final class RuleListener implements Listener {

    private final MeteusPlugin plugin;
    private final RuleService ruleService;

    public RuleListener(MeteusPlugin plugin, RuleService ruleService) {
        this.plugin = plugin;
        this.ruleService = ruleService;
    }

    // MONITOR: 다른 플러그인이 이미 거부한 접속은 조회하지 않는다(캐시 누수 방지).
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        com.meteus.util.PreLoginWait.await(ruleService.loadPlayer(event.getUniqueId()), plugin.getLogger(), "rules");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onValidateLogin(PlayerConnectionValidateLoginEvent event) {
        if (event.isAllowed()) return;
        UUID id = ConnectionListener.profileId(event.getConnection());
        if (id == null) return;
        Player online = Bukkit.getPlayer(id);
        if (online != null && online.isOnline()) return;
        ruleService.unloadPlayer(id);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!ruleService.isLoaded(player.getUniqueId())) {
            // 중복 접속/일시적 오류 등으로 pre-login 결과가 없는 경우: 비동기 재조회 후 판정한다.
            ruleService.loadPlayer(player.getUniqueId()).thenAccept(accepted -> {
                if (plugin == null || !plugin.isEnabled()) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline() && !ruleService.isAccepted(player)) handleNotAccepted(player);
                });
            });
            return;
        }
        if (!ruleService.isAccepted(player)) handleNotAccepted(player);
    }

    private void handleNotAccepted(Player player) {
        ruleService.applyRestrictions(player);
        // 요청 사항: 메시지는 안 뜨고 GUI만 열리도록 수정
        if (ruleService.config().isAutoOpenGui() && plugin != null && plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && !ruleService.isAccepted(player)) {
                    ruleService.openGui(player);
                }
            }, 2L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        ruleService.unloadPlayer(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(PlayerMoveEvent event) {
        if (!ruleService.config().isBlockMovement()) return;
        Player player = event.getPlayer();
        if (ruleService.isAccepted(player)) return;

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;

        // X, Y, Z 좌표 이동 감지 시 취소 (시선 회전 Yaw, Pitch는 허용하여 답답함 완화)
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            Location reset = from.clone();
            reset.setYaw(to.getYaw());
            reset.setPitch(to.getPitch());
            event.setTo(reset);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!ruleService.config().isBlockMovement() && !ruleService.config().isBlockInteract()) return;
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onVehicleEnter(VehicleEnterEvent event) {
        if (!ruleService.config().isBlockMovement() && !ruleService.config().isBlockInteract()) return;
        if (event.getEntered() instanceof Player p && !ruleService.isAccepted(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!ruleService.config().isBlockBreak()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!ruleService.config().isBlockPlace()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (!ruleService.config().isBlockPlace()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (!ruleService.config().isBlockBreak()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (!ruleService.config().isBlockInteract()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!ruleService.config().isBlockInteract()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent event) {
        if (!ruleService.config().isBlockInteract()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (!ruleService.config().isBlockInteract()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player p && !ruleService.isAccepted(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFish(PlayerFishEvent event) {
        if (!ruleService.config().isBlockInteract()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (!ruleService.config().isBlockInteract() && !ruleService.config().isBlockDamage()) return;
        if (event.getEntity().getShooter() instanceof Player p && !ruleService.isAccepted(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        if (!ruleService.config().isBlockDamage()) return;
        if (event.getEntity() instanceof Player p && !ruleService.isAccepted(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (!ruleService.config().isBlockDamage()) return;
        Player damager = resolvePlayerDamager(event.getDamager());
        if (damager != null && !ruleService.isAccepted(damager)) {
            event.setCancelled(true);
            return;
        }
        if (event.getEntity() instanceof Player victim && !ruleService.isAccepted(victim)) {
            event.setCancelled(true);
        }
    }

    private static Player resolvePlayerDamager(Entity entity) {
        if (entity instanceof Player p) return p;
        if (entity instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        if (entity instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p) return p;
        if (entity instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Player p) return p;
        return null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (!ruleService.config().isBlockItemDropPickup()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent event) {
        if (!ruleService.config().isBlockItemDropPickup()) return;
        if (event.getEntity() instanceof Player p && !ruleService.isAccepted(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        if (!ruleService.config().isBlockInventoryClick()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onItemHeld(PlayerItemHeldEvent event) {
        if (!ruleService.config().isBlockInventoryClick()) return;
        if (!ruleService.isAccepted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        // 1. 규칙 동의 GUI 클릭 처리
        if (event.getInventory().getHolder() instanceof RuleMenuHolder) {
            event.setCancelled(true);
            int rawSlot = event.getRawSlot();
            if (rawSlot == 11) {
                // 동의 버튼 클릭
                ruleService.accept(player);
            } else if (rawSlot == 15) {
                // 거절 버튼 클릭
                ruleService.handleDecline(player);
            }
            return;
        }

        // 2. 미동의 플레이어의 일반 인벤토리 조작 차단
        if (ruleService.config().isBlockInventoryClick() && !ruleService.isAccepted(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof RuleMenuHolder) {
            event.setCancelled(true);
            return;
        }
        if (event.getWhoClicked() instanceof Player player && ruleService.config().isBlockInventoryClick()) {
            if (!ruleService.isAccepted(player)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (!player.isOnline()) return;

        if (event.getInventory().getHolder() instanceof RuleMenuHolder) {
            // 아직 동의하지 않았는데 닫힌 경우 재오픈 설정에 따라 다시 오픈
            if (!ruleService.isAccepted(player) && ruleService.config().isReopenGuiOnClose()) {
                ruleService.markReopening(player.getUniqueId());
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    ruleService.clearReopening(player.getUniqueId());
                    if (player.isOnline() && !ruleService.isAccepted(player)) {
                        ruleService.openGui(player);
                    }
                }, 2L);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!ruleService.config().isBlockChat()) return;
        Player player = event.getPlayer();
        if (!ruleService.isAccepted(player)) {
            event.setCancelled(true);
            player.sendMessage(Text.auto(ruleService.config().getChatBlocked()));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        if (!ruleService.config().isBlockCommands()) return;
        Player player = event.getPlayer();
        if (ruleService.isAccepted(player)) return;

        String raw = event.getMessage();
        if (raw == null || raw.length() <= 1) return;

        String body = raw.substring(1).trim();
        String cmd = body.split(" ")[0].toLowerCase();
        if (cmd.contains(":")) {
            cmd = cmd.substring(cmd.indexOf(':') + 1);
        }

        // 허용된 명령어 목록에 있는지 확인
        if (!ruleService.config().getAllowedCommands().contains(cmd)) {
            event.setCancelled(true);
            player.sendMessage(Text.auto(ruleService.config().getCommandBlocked()));
        }
    }
}
