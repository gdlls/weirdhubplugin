package com.meteus.listener;

import com.meteus.combat.CombatTagService;
import com.meteus.game.FFAManager;
import com.meteus.gui.GameSelectorMenu;
import com.meteus.gui.RankedStatsMenu;
import com.meteus.gui.StatsMenu;
import com.meteus.lobby.LobbyService;
import com.meteus.pot.POTService;
import com.meteus.ranked.RankedService;
import com.meteus.uhc.UHCService;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.ItemStack;

public final class LobbyListener implements Listener {

    private final LobbyService lobbyService;
    private final UHCService uhcService;
    private final POTService potService;
    private final RankedService rankedService;
    private final FFAManager ffaManager;
    private final CombatTagService combatTagService;

    public LobbyListener(LobbyService lobbyService, UHCService uhcService, POTService potService,
                         RankedService rankedService, FFAManager ffaManager, CombatTagService combatTagService) {
        this.lobbyService = lobbyService;
        this.uhcService = uhcService;
        this.potService = potService;
        this.rankedService = rankedService;
        this.ffaManager = ffaManager;
        this.combatTagService = combatTagService;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!lobbyService.isLobbyWorld(player.getWorld())) return;

        if (!event.getAction().isRightClick()) return;

        ItemStack item = event.getItem();
        // event.getItem() 은 클릭 유형/버전에 따라 null 이 올 수 있다. null 이면 손에 든 아이템으로
        // 폴백하지 않으면 로비 핫바 클릭이 간헐적으로 묵살된다 (MenuListener 와 동일한 처리).
        if (item == null) item = player.getInventory().getItemInMainHand();
        if (item == null || item.getType().isAir()) return;

        // 슬롯 번호가 아니라 아이템 PDC 태그로 식별한다 (아이템이 밀려도 동작 유지).
        String action = lobbyService.lobbyActionOf(item);
        if (action == null) return;

        // 같은 우클릭이 양손 이벤트로 두 번 들어오면 랭크 큐 토글이 스스로 취소되므로,
        // 메인핸드에도 같은 로비 아이템이 있을 때만 오프핸드 이벤트를 건너뛴다.
        if (event.getHand() == org.bukkit.inventory.EquipmentSlot.OFF_HAND
                && action.equals(lobbyService.lobbyActionOf(player.getInventory().getItemInMainHand()))) {
            return;
        }

        event.setCancelled(true);
        try {
            event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
        } catch (Throwable ignored) {}
        try {
            event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        } catch (Throwable ignored) {}
        if (event.getClickedBlock() != null) {
            try {
                player.sendBlockChange(event.getClickedBlock().getLocation(), event.getClickedBlock().getBlockData());
            } catch (Throwable ignored) {}
        }

        handleLobbyAction(player, action);
    }

    /** 로비 핫바 액션 실행 (슬롯/아이템 타입과 무관). */
    private void handleLobbyAction(Player player, String action) {
        if (lobbyService != null && lobbyService.isTeleportingToLobby(player.getUniqueId())) return;
        if (ffaManager != null && (ffaManager.isInFight(player) || ffaManager.isSpectating(player))) return;
        var wpCheck = com.meteus.MeteusPlugin.getInstance();
        if (wpCheck != null && wpCheck.socialServices() != null && wpCheck.socialServices().battle() != null
                && wpCheck.socialServices().battle().isInBattle(player)) {
            return;
        }
        switch (action) {
            case LobbyService.ACTION_GAMES -> {
                new GameSelectorMenu(lobbyService, uhcService, potService, rankedService, ffaManager, combatTagService, player).open(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
            }
            case LobbyService.ACTION_RANKED -> {
                if (rankedService.isInQueue(player)) {
                    rankedService.leaveQueue(player);
                } else {
                    rankedService.joinQueue(player);
                }
            }
            case LobbyService.ACTION_UHC -> uhcService.joinUhc(player);
            case LobbyService.ACTION_POT -> potService.joinPot(player);
            case LobbyService.ACTION_STATS -> {
                var wp = com.meteus.MeteusPlugin.getInstance();
                if (wp != null && wp.guiServices() != null) {
                    StatsMenu.open(wp.guiServices(), player);
                } else {
                    new RankedStatsMenu(rankedService, player).open(player);
                }
                player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
            }
            default -> { }
        }
    }

    /** 로비 핫바 아이템(황금사과/포션 등)이 실제로 섭취되거나 소모되는 것을 막는다. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onConsume(org.bukkit.event.player.PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        if (!lobbyService.isLobbyWorld(player.getWorld())) return;
        if (lobbyService.lobbyActionOf(event.getItem()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(org.bukkit.event.inventory.InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!lobbyService.isLobbyWorld(player.getWorld())) return;
        if (event.getInventory().getHolder() instanceof com.meteus.gui.Menu) return;
        if (!player.isOp()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryDrag(org.bukkit.event.inventory.InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!lobbyService.isLobbyWorld(player.getWorld())) return;
        if (event.getInventory().getHolder() instanceof com.meteus.gui.Menu) return;
        if (!player.isOp()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwapHand(org.bukkit.event.player.PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (lobbyService.isLobbyWorld(player.getWorld()) && !player.isOp()) {
            event.setCancelled(true);
        }
    }

    public boolean isProtectedWorld(org.bukkit.World world) {
        if (world == null) return false;
        return (lobbyService != null && lobbyService.isLobbyWorld(world))
                || (potService != null && potService.isPotWorld(world)) || isUnderwaterWorld(world);
    }

    private boolean isUnderwaterWorld(org.bukkit.World world) {
        var wp = com.meteus.MeteusPlugin.getInstance();
        return wp != null && wp.underwaterService() != null && wp.underwaterService().isWorld(world);
    }

    private boolean canBypass(Player player) {
        return player != null && player.isOp() && player.getGameMode() == org.bukkit.GameMode.CREATIVE;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onMove(PlayerMoveEvent event) {
        // 시선만 돌린 이동 이벤트(초당 수십 회)는 위치 판정이 필요 없다.
        if (!event.hasChangedPosition()) return;
        Location to = event.getTo();
        if (to == null) return;
        Player player = event.getPlayer();
        if (player == null) return;

        if (lobbyService != null && lobbyService.isLobbyWorld(player.getWorld())) {
            com.meteus.lobby.LobbyLaunchPad launchPad = lobbyService.launchPad();
            if (launchPad != null) {
                com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
                launchPad.tryLaunch(player, to, lobbyService, wp != null ? wp.ruleService() : null);
            }
            // 1. 로비 바닥(Y < 50) 아래로 추락 시 로비 스폰으로 복귀
            if (to.getY() < 50.0) {
                lobbyService.teleportToLobby(player);
            }
            return;
        }

        // 2. POT 아레나 바닥(Y < 20) 아래로 추락 시 POT 스폰으로 복귀
        if (potService != null && potService.isPotWorld(player.getWorld())) {
            if (to.getY() < 20.0) {
                Location potSpawn = potService.randomSpawn();
                if (potSpawn != null) {
                    player.setFallDistance(0f);
                    player.teleport(potSpawn);
                }
            }
        }
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        if (lobbyService != null && lobbyService.launchPad() != null) {
            lobbyService.launchPad().clearPlayer(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(org.bukkit.event.player.PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        if (lobbyService != null && lobbyService.launchPad() != null) {
            lobbyService.launchPad().clearPlayer(player.getUniqueId());
        }
        com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
        if (lobbyService != null && lobbyService.isLobbyWorld(player.getWorld())) {
            // 게임모드/체력/효과/인벤토리/네임태그/비행 권한을 한 번에 로비 상태로 되돌린다.
            // (예전에는 핫바만 지급해서 연습장 상태가 일부 남을 수 있었다.)
            lobbyService.applyLobbyState(player);
            return;
        }
        // 로비에서 게임 월드로 넘어가면 로비 전용 비행 권한을 즉시 회수한다.
        if (lobbyService != null && lobbyService.isLobbyWorld(event.getFrom())) {
            lobbyService.clearLobbyFlight(player);
        }
        if (wp != null && wp.displayService() != null) {
            // 연습장 밖(UHC/POT/기타 월드)에서는 이전 킷 네임태그를 즉시 제거한다.
            boolean arenaWorld = wp.arenaService() != null && wp.arenaService().isArenaWorld(player.getWorld());
            if (arenaWorld && ffaManager != null) {
                wp.displayService().updateKit(player, ffaManager.getKit(player));
            } else {
                wp.displayService().clearKitTag(player);
            }
            wp.displayService().invalidateAndRefresh(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player
                && event.getCause() == EntityDamageEvent.DamageCause.FALL
                && lobbyService != null && lobbyService.launchPad() != null
                && lobbyService.launchPad().consumeFallProtection(player)) {
            event.setCancelled(true);
            return;
        }
        // 로비에서는 모든 데미지 차단
        if (lobbyService != null && lobbyService.isLobbyWorld(event.getEntity().getWorld())) {
            event.setCancelled(true);
            event.setDamage(0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        // 로비에서는 배고픔 무제한 고정
        if (lobbyService.isLobbyWorld(event.getEntity().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (isProtectedWorld(event.getPlayer().getWorld())) {
            if (!canBypass(event.getPlayer())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (isProtectedWorld(event.getPlayer().getWorld())) {
            if (!canBypass(event.getPlayer())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketEmpty(org.bukkit.event.player.PlayerBucketEmptyEvent event) {
        if (isProtectedWorld(event.getPlayer().getWorld())) {
            if (!canBypass(event.getPlayer())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketFill(org.bukkit.event.player.PlayerBucketFillEvent event) {
        if (isProtectedWorld(event.getPlayer().getWorld())) {
            if (!canBypass(event.getPlayer())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(org.bukkit.event.block.BlockExplodeEvent event) {
        if (isProtectedWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
            event.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(org.bukkit.event.entity.EntityExplodeEvent event) {
        if (isProtectedWorld(event.getLocation().getWorld())) {
            event.setCancelled(true);
            event.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockIgnite(org.bukkit.event.block.BlockIgniteEvent event) {
        if (isProtectedWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBurn(org.bukkit.event.block.BlockBurnEvent event) {
        if (isProtectedWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFluidFlow(org.bukkit.event.block.BlockFromToEvent event) {
        if (isProtectedWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockForm(org.bukkit.event.block.BlockFormEvent event) {
        if (isProtectedWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockFade(org.bukkit.event.block.BlockFadeEvent event) {
        if (isProtectedWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityChangeBlock(org.bukkit.event.entity.EntityChangeBlockEvent event) {
        if (isProtectedWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockInteract(PlayerInteractEvent event) {
        if (!isProtectedWorld(event.getPlayer().getWorld())) return;
        if (event.getAction() == org.bukkit.event.block.Action.PHYSICAL) {
            // 경작지 짓밟기 차단
            event.setCancelled(true);
            return;
        }
        if (event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            org.bukkit.block.Block b = event.getClickedBlock();
            if (b != null && !canBypass(event.getPlayer())) {
                event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
                if (isInteractiveBlock(b)) {
                    event.setCancelled(true);
                    try {
                        event.getPlayer().sendBlockChange(b.getLocation(), b.getBlockData());
                        if (b.getBlockData() instanceof org.bukkit.block.data.type.Door door) {
                            org.bukkit.block.Block otherPart = door.getHalf() == org.bukkit.block.data.Bisected.Half.BOTTOM
                                    ? b.getRelative(org.bukkit.block.BlockFace.UP)
                                    : b.getRelative(org.bukkit.block.BlockFace.DOWN);
                            event.getPlayer().sendBlockChange(otherPart.getLocation(), otherPart.getBlockData());
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    private boolean isInteractiveBlock(org.bukkit.block.Block b) {
        if (b == null) return false;
        org.bukkit.block.data.BlockData data = b.getBlockData();
        if (data instanceof org.bukkit.block.data.Openable) return true; // 다락문, 문, 울타리 문
        if (data instanceof org.bukkit.block.data.type.Switch) return true; // 레버, 버튼
        if (data instanceof org.bukkit.block.data.type.Bed) return true;
        if (data instanceof org.bukkit.block.data.type.Cake) return true;
        if (data instanceof org.bukkit.block.data.type.Candle) return true;
        if (data instanceof org.bukkit.block.data.type.Bell) return true;
        if (data instanceof org.bukkit.block.data.type.Lectern) return true;
        if (data instanceof org.bukkit.block.data.type.NoteBlock) return true;
        if (data instanceof org.bukkit.block.data.type.Jukebox) return true;
        if (data instanceof org.bukkit.block.data.type.DaylightDetector) return true;
        if (data instanceof org.bukkit.block.data.type.Comparator) return true;
        if (data instanceof org.bukkit.block.data.type.Repeater) return true;
        if (data instanceof org.bukkit.block.data.type.RespawnAnchor) return true;
        if (b.getState() instanceof org.bukkit.block.Container) return true;

        org.bukkit.Material t = b.getType();
        String name = t.name();
        if (name.endsWith("_TRAPDOOR") || name.endsWith("_DOOR") || name.endsWith("_GATE")
                || name.endsWith("_BUTTON") || name.endsWith("_BED") || name.endsWith("_CANDLE")
                || name.endsWith("_SHULKER_BOX") || name.startsWith("POTTED_")) {
            return true;
        }

        return isProtectedContainer(t)
                || t == org.bukkit.Material.LEVER
                || t == org.bukkit.Material.DRAGON_EGG
                || t == org.bukkit.Material.FLOWER_POT
                || t == org.bukkit.Material.CRAFTING_TABLE
                || t == org.bukkit.Material.CARTOGRAPHY_TABLE
                || t == org.bukkit.Material.SMITHING_TABLE
                || t == org.bukkit.Material.GRINDSTONE
                || t == org.bukkit.Material.LOOM
                || t == org.bukkit.Material.STONECUTTER;
    }

    private boolean isProtectedContainer(org.bukkit.Material t) {
        return t == org.bukkit.Material.CHEST || t == org.bukkit.Material.TRAPPED_CHEST
                || t == org.bukkit.Material.BARREL || t == org.bukkit.Material.HOPPER
                || t == org.bukkit.Material.DISPENSER || t == org.bukkit.Material.DROPPER
                || t == org.bukkit.Material.FURNACE || t == org.bukkit.Material.BLAST_FURNACE
                || t == org.bukkit.Material.SMOKER || t == org.bukkit.Material.BREWING_STAND
                || t == org.bukkit.Material.SHULKER_BOX || t.name().endsWith("_SHULKER_BOX")
                || t == org.bukkit.Material.BEACON || t == org.bukkit.Material.ANVIL
                || t == org.bukkit.Material.CHIPPED_ANVIL || t == org.bukkit.Material.DAMAGED_ANVIL
                || t == org.bukkit.Material.ENCHANTING_TABLE;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHangingBreak(org.bukkit.event.hanging.HangingBreakByEntityEvent event) {
        if (isProtectedWorld(event.getEntity().getWorld())) {
            if (!(event.getRemover() instanceof Player p && canBypass(p))) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamageByEntity(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        org.bukkit.entity.Entity target = event.getEntity();
        if (isProtectedWorld(target.getWorld())) {
            if (target instanceof org.bukkit.entity.ArmorStand || target instanceof org.bukkit.entity.ItemFrame
                    || target instanceof org.bukkit.entity.Painting || target instanceof org.bukkit.entity.Interaction
                    || target instanceof org.bukkit.entity.Display) {
                if (!(event.getDamager() instanceof Player p && canBypass(p))) {
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        Player p = event.getPlayer();
        if (lobbyService.isLobbyWorld(p.getWorld())) {
            event.setCancelled(true);
            return;
        }
        if ((potService != null && potService.isPotWorld(p.getWorld())) || isUnderwaterWorld(p.getWorld())) {
            org.bukkit.Material type = event.getItemDrop().getItemStack().getType();
            if (type != org.bukkit.Material.GLASS_BOTTLE && type != org.bukkit.Material.BOWL) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHangingPlace(org.bukkit.event.hanging.HangingPlaceEvent event) {
        if (isProtectedWorld(event.getEntity().getWorld())) {
            if (event.getPlayer() == null || !canBypass(event.getPlayer())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteractDecorativeEntity(org.bukkit.event.player.PlayerInteractEntityEvent event) {
        org.bukkit.entity.Entity target = event.getRightClicked();
        if (!isProtectedWorld(target.getWorld()) || canBypass(event.getPlayer())) return;
        if (target instanceof org.bukkit.entity.ArmorStand || target instanceof org.bukkit.entity.ItemFrame
                || target instanceof org.bukkit.entity.Painting) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteractAtArmorStand(org.bukkit.event.player.PlayerInteractAtEntityEvent event) {
        org.bukkit.entity.Entity target = event.getRightClicked();
        if (!isProtectedWorld(target.getWorld()) || canBypass(event.getPlayer())) return;
        if (target instanceof org.bukkit.entity.ArmorStand) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareCraft(org.bukkit.event.inventory.PrepareItemCraftEvent event) {
        for (var viewer : event.getViewers()) {
            if (viewer instanceof Player p && isProtectedWorld(p.getWorld()) && !canBypass(p)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortal(org.bukkit.event.player.PlayerPortalEvent event) {
        if (isProtectedWorld(event.getPlayer().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityPortal(org.bukkit.event.entity.EntityPortalEvent event) {
        if (isProtectedWorld(event.getEntity().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(org.bukkit.event.entity.EntityPickupItemEvent event) {
        org.bukkit.World w = event.getEntity().getWorld();
        if (!isProtectedWorld(w)) return;
        if (event.getEntity() instanceof Player p && canBypass(p)) return;
        // 수중전에서는 던진 삼지창을 다시 주울 수 있어야 한다 (줍기 차단에 걸리면 킷이 그대로 사라진다).
        if (isUnderwaterWorld(w) && event.getItem().getItemStack().getType() == org.bukkit.Material.TRIDENT) return;
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickupArrow(org.bukkit.event.player.PlayerPickupArrowEvent event) {
        if (!isProtectedWorld(event.getPlayer().getWorld())) return;
        if (canBypass(event.getPlayer())) return;
        // 충성 삼지창은 PlayerPickupArrowEvent 회수 판정을 통과해야 인벤토리로 돌아온다.
        if (isUnderwaterWorld(event.getPlayer().getWorld())
                && event.getArrow() instanceof org.bukkit.entity.Trident) return;
        event.setCancelled(true);
    }
}
