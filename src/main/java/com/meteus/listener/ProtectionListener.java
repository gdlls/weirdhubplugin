package com.meteus.listener;

import com.meteus.arena.ArenaService;
import com.meteus.arena.Cell;
import com.meteus.game.FFAManager;
import com.meteus.game.FightSession;
import com.meteus.kit.Kit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerDropItemEvent;

import java.util.List;

public final class ProtectionListener implements Listener {

    private final FFAManager ffa;
    private final ArenaService arena;
    private final com.meteus.ui.HotbarItems hotbar;

    private com.meteus.battle.PartyBattleService partyBattle;

    public ProtectionListener(FFAManager ffa, ArenaService arena) {
        this(ffa, arena, null);
    }

    public ProtectionListener(FFAManager ffa, ArenaService arena, com.meteus.ui.HotbarItems hotbar) {
        this.ffa = ffa;
        this.arena = arena;
        this.hotbar = hotbar;
    }

    public void setPartyBattle(com.meteus.battle.PartyBattleService partyBattle) {
        this.partyBattle = partyBattle;
    }

    private Cell buildCell(Player player, Block b) {
        // 파티 배틀도 같은 셀 롤백 파이프라인을 쓴다(전투 진행 중 + 킷이 지형 파괴 허용 시만).
        if (partyBattle != null && partyBattle.isFighting(player)) {
            Cell battleCell = partyBattle.cellOf(player);
            if (battleCell != null) {
                Kit battleKit = partyBattle.kitOf(player);
                if (battleKit != null && battleKit.isMapDamaging()
                        && battleCell.contains(b.getX(), b.getY(), b.getZ())) {
                    return battleCell;
                }
            }
        }
        FightSession session = ffa.getFight(player);
        if (session == null || !session.isFighting()) return null;
        Kit kit = session.kit() != null ? session.kit() : ffa.getKit(player);
        if (kit == null || !kit.isMapDamaging()) return null;
        Cell cell = session.cell();
        return (cell != null && cell.contains(b.getX(), b.getY(), b.getZ())) ? cell : null;
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent event) {
        if (event.isCancelled()) return;
        Player p = event.getPlayer();

        // 골든 헤드는 모든 월드(UHC/POT/연습장/로비)에서 설치할 수 없다.
        // 우클릭은 CombatListener/UhcPotCombatListener 가 "섭취"로 처리한다.
        if (com.meteus.util.Players.isGoldenHead(event.getItemInHand())) {
            event.setCancelled(true);
            return;
        }

        if (!arena.isArenaWorld(p.getWorld())) return;
        Cell cell = buildCell(p, event.getBlock());
        if (cell != null) {
            if (event instanceof org.bukkit.event.block.BlockMultiPlaceEvent multi) {
                // 침대/문 등 2칸 블록: 나머지 칸도 기록하지 않으면 롤백 후 반쪽 블록이 남는다.
                for (org.bukkit.block.BlockState replaced : multi.getReplacedBlockStates()) {
                    if (!cell.contains(replaced.getX(), replaced.getY(), replaced.getZ())) {
                        event.setCancelled(true);
                        return;
                    }
                }
                for (org.bukkit.block.BlockState replaced : multi.getReplacedBlockStates()) {
                    cell.rollback().record(replaced.getBlock(), replaced.getBlockData());
                }
            }
            cell.rollback().record(event.getBlock(), event.getBlockReplacedState().getBlockData());
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler
    public void onBreak(BlockBreakEvent event) {
        if (event.isCancelled()) return;
        Player p = event.getPlayer();
        if (!arena.isArenaWorld(p.getWorld())) return;
        Block b = event.getBlock();
        if (b.getType() == Material.BEDROCK || b.getType() == Material.BARRIER) {
            event.setCancelled(true);
            return;
        }
        Cell cell = buildCell(p, b);
        if (cell != null) {
            cell.rollback().record(b);
            // 블록은 라운드 종료 시 롤백으로 복원된다. 여기서 별도 드랍을 만들면
            // (특히 셜커박스) 원본 복원 + 드랍이 겹쳐 아이템이 복제된다.
            event.setDropItems(false);
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (event.isCancelled()) return;
        Player p = event.getPlayer();
        if (!arena.isArenaWorld(p.getWorld())) return;
        Cell cell = buildCell(p, event.getBlock());
        if (cell != null) {
            cell.rollback().record(event.getBlock());
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (event.isCancelled()) return;
        Player p = event.getPlayer();
        if (!arena.isArenaWorld(p.getWorld())) return;
        Cell cell = buildCell(p, event.getBlock());
        if (cell != null) {
            cell.rollback().record(event.getBlock());
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler
    public void onEntityExplode(EntityExplodeEvent event) {
        if (!arena.isArenaWorld(event.getEntity().getWorld())) return;
        Location loc = event.getLocation();
        clip(event.blockList(), arena.cellAt(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()));
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent event) {
        if (!arena.isArenaWorld(event.getBlock().getWorld())) return;
        Block b = event.getBlock();
        clip(event.blockList(), arena.cellAt(b.getX(), b.getY(), b.getZ()));
    }

    @EventHandler
    public void onFluidFlow(BlockFromToEvent event) {
        if (event.isCancelled()) return;
        if (!arena.isArenaWorld(event.getBlock().getWorld())) return;
        Block to = event.getToBlock();
        Cell cell = arena.cellAt(to.getX(), to.getY(), to.getZ());
        if (cell == null || !isMapDamaging(cell)) {
            event.setCancelled(true);
            return;
        }
        cell.rollback().record(to);
    }

    @EventHandler
    public void onBlockForm(BlockFormEvent event) {
        if (event.isCancelled()) return;
        if (!arena.isArenaWorld(event.getBlock().getWorld())) return;
        Block b = event.getBlock();
        Cell cell = arena.cellAt(b.getX(), b.getY(), b.getZ());
        if (cell == null || !isMapDamaging(cell)) {
            event.setCancelled(true);
            return;
        }
        cell.rollback().record(b);
    }

    @EventHandler
    public void onBlockBurn(org.bukkit.event.block.BlockBurnEvent event) {
        if (event.isCancelled()) return;
        if (!arena.isArenaWorld(event.getBlock().getWorld())) return;
        Block b = event.getBlock();
        Cell cell = arena.cellAt(b.getX(), b.getY(), b.getZ());
        if (cell == null || !isMapDamaging(cell)) {
            event.setCancelled(true);
            return;
        }
        cell.rollback().record(b);
    }

    @EventHandler
    public void onBlockFade(org.bukkit.event.block.BlockFadeEvent event) {
        if (event.isCancelled()) return;
        if (!arena.isArenaWorld(event.getBlock().getWorld())) return;
        Block b = event.getBlock();
        Cell cell = arena.cellAt(b.getX(), b.getY(), b.getZ());
        if (cell == null || !isMapDamaging(cell)) {
            event.setCancelled(true);
            return;
        }
        cell.rollback().record(b);
    }

    @EventHandler
    public void onPlayerPortal(org.bukkit.event.player.PlayerPortalEvent event) {
        if (arena.isArenaWorld(event.getPlayer().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityPortal(org.bukkit.event.entity.EntityPortalEvent event) {
        if (arena.isArenaWorld(event.getEntity().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPrepareCraft(org.bukkit.event.inventory.PrepareItemCraftEvent event) {
        for (var viewer : event.getViewers()) {
            if (viewer instanceof Player p && arena.isArenaWorld(p.getWorld()) && !inActiveFight(p)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler
    public void onInventoryOpen(org.bukkit.event.inventory.InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player p)) return;
        if (!arena.isArenaWorld(p.getWorld())) return;
        if (event.getInventory().getHolder() instanceof com.meteus.gui.Menu) return;
        if (!inActiveFight(p) && event.getInventory().getLocation() != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onHangingBreak(org.bukkit.event.hanging.HangingBreakByEntityEvent event) {
        if (arena.isArenaWorld(event.getEntity().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteractEntity(org.bukkit.event.player.PlayerInteractEntityEvent event) {
        Player p = event.getPlayer();
        if (!arena.isArenaWorld(p.getWorld())) return;
        var target = event.getRightClicked();
        if (target instanceof org.bukkit.entity.ArmorStand
                || target instanceof org.bukkit.entity.ItemFrame
                || target instanceof org.bukkit.entity.Painting) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityDamageDecorative(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        var target = event.getEntity();
        if (!arena.isArenaWorld(target.getWorld())) return;
        if (target instanceof org.bukkit.entity.ArmorStand
                || target instanceof org.bukkit.entity.ItemFrame
                || target instanceof org.bukkit.entity.Painting
                || target instanceof org.bukkit.entity.Interaction
                || target instanceof org.bukkit.entity.Display) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onIgnite(BlockIgniteEvent event) {
        if (event.isCancelled()) return;
        if (arena.isArenaWorld(event.getBlock().getWorld())) event.setCancelled(true);
    }

    /**
     * 허브 인벤토리 고정: 대기/관전 중에는 핫바 이동·장비 교체·드래그를 전부 차단.
     * (메뉴 GUI는 MenuListener가 처리하므로 holder가 Menu면 손대지 않음)
     * 전투 중에는 허용 (킷 정리/포션 버리기(GLASS_BOTTLE/BOWL) 등은 onDrop에서 별도 처리).
     */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = false)
    public void onHubInventoryClick(org.bukkit.event.inventory.InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) return;
        if (!arena.isArenaWorld(p.getWorld())) return;
        if (event.getInventory().getHolder() instanceof com.meteus.gui.Menu) return;
        if (inActiveFight(p)) return;
        // 허브/관전: 핫바 관련 클릭은 무조건 차단. 그 외도 인벤 정리 꼬임 방지를 위해 차단.
        boolean involvesHotbar = false;
        try {
            if (hotbar != null) {
                involvesHotbar = hotbar.isHotbarItem(event.getCurrentItem())
                        || hotbar.isHotbarItem(event.getCursor())
                        || (event.getHotbarButton() >= 0);
            } else {
                involvesHotbar = true;
            }
        } catch (Throwable ignored) {
            involvesHotbar = true;
        }
        if (involvesHotbar) {
            event.setCancelled(true);
            // 숫자키 스왑 등으로 커서가 꼬였을 때 클라 동기화.
            try {
                p.updateInventory();
            } catch (Throwable ignored) {}
        } else {
            // 핫바 외 클릭도 허브에서는 차단 (방어막 없이 인벤이 비는 사고 방지).
            // 단, 크리에이티브가 아닌 서바이벌 허브에서는 사실상 핫바 외 아이템이 없으므로 동일 처리.
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = false)
    public void onHubInventoryDrag(org.bukkit.event.inventory.InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) return;
        if (!arena.isArenaWorld(p.getWorld())) return;
        if (event.getInventory().getHolder() instanceof com.meteus.gui.Menu) return;
        if (inActiveFight(p)) return;
        event.setCancelled(true);
    }

    /** F키 양손 스왑으로 핫바가 비는 것 방지 (허브/관전). */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = false)
    public void onSwapHand(org.bukkit.event.player.PlayerSwapHandItemsEvent event) {
        Player p = event.getPlayer();
        if (!arena.isArenaWorld(p.getWorld())) return;
        if (inActiveFight(p)) return;
        event.setCancelled(true);
    }

    /** 허브에서 진주 등이 발사돼도 텔레포트 자체를 차단 (발사 캔슬 백업). */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPearlTeleport(org.bukkit.event.player.PlayerTeleportEvent event) {
        // 1.21.2+에서 코러스 열매 텔레포트는 CHORUS_FRUIT(삭제 예정) 대신 CONSUMABLE_EFFECT로 발생한다.
        if (event.getCause() != org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                && event.getCause() != org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT) return;
        Player p = event.getPlayer();
        if (!arena.isArenaWorld(p.getWorld())) return;
        if (!inActiveFight(p)) {
            event.setCancelled(true);
        }
    }

    /** 허브에서 엔더의 눈(EnderSignal) 소환 자체를 차단 — MenuListener DENY의 백업. */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = false)
    public void onEyeSpawn(org.bukkit.event.entity.EntitySpawnEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.EnderSignal)) return;
        if (!arena.isArenaWorld(event.getEntity().getWorld())) return;
        // 격리셀/허브 어디서든 엔더눈 소환은 허용하지 않음 (킷에 눈이 없음).
        event.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        Player p = event.getPlayer();
        if (arena.isArenaWorld(p.getWorld())) {
            if (!inActiveFight(p)) {
                event.setCancelled(true);
            } else {
                Material type = event.getItemDrop().getItemStack().getType();
                if (type != Material.GLASS_BOTTLE && type != Material.BOWL) {
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && arena.isArenaWorld(p.getWorld())) {
            if (!inActiveFight(p)) {
                event.setCancelled(true);
            } else {
                Cell cell = arena.cellAt(event.getItem().getLocation());
                Cell own = activeFightCell(p);
                if (cell != null && !cell.equals(own)) {
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler
    public void onPickupArrow(org.bukkit.event.player.PlayerPickupArrowEvent event) {
        Player p = event.getPlayer();
        if (arena.isArenaWorld(p.getWorld())) {
            if (!inActiveFight(p)) {
                event.setCancelled(true);
            } else {
                Cell cell = arena.cellAt(event.getArrow().getLocation());
                Cell own = activeFightCell(p);
                if (cell != null && !cell.equals(own)) {
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler
    public void onPickupExperience(com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent event) {
        Player p = event.getPlayer();
        if (arena.isArenaWorld(p.getWorld())) {
            if (!inActiveFight(p)) {
                event.setCancelled(true);
            } else {
                Cell cell = arena.cellAt(event.getExperienceOrb().getLocation());
                Cell own = activeFightCell(p);
                if (cell != null && !cell.equals(own)) {
                    event.setCancelled(true);
                    return;
                }
                if (!allowsExpPickup(p)) {
                    event.setCancelled(true);
                    return;
                }
                // 경험치 흡수 딜레이 제거 (빠릿빠릿한 흡수)
                p.setExpCooldown(0);
            }
        }
    }

    @EventHandler
    public void onPistonExtend(org.bukkit.event.block.BlockPistonExtendEvent event) {
        if (event.isCancelled()) return;
        if (!arena.isArenaWorld(event.getBlock().getWorld())) return;
        Cell cell = arena.cellAt(event.getBlock().getLocation());
        if (!recordPiston(cell, event.getBlock(), event.getBlocks(), event.getDirection())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPistonRetract(org.bukkit.event.block.BlockPistonRetractEvent event) {
        if (event.isCancelled()) return;
        if (!arena.isArenaWorld(event.getBlock().getWorld())) return;
        Cell cell = arena.cellAt(event.getBlock().getLocation());
        if (!recordPiston(cell, event.getBlock(), event.getBlocks(), event.getDirection())) {
            event.setCancelled(true);
        }
    }

    /**
     * 피스톤이 움직이는 블록의 원래 칸뿐 아니라 밀려 들어가는 칸과 피스톤 머리 칸까지 기록한다.
     * (원래 칸만 기록하면 롤백 후에도 밀려난 복사본이 목적지에 그대로 남는다.)
     * 이동 방향 표기가 확장/수축 이벤트마다 달라도 빠짐없도록 양방향 이웃을 모두 기록한다
     * — 바뀌지 않은 칸을 기록해도 같은 값으로 복원될 뿐이라 무해하다.
     * 맵 파괴 불가 셀이면 false(취소).
     */
    private boolean recordPiston(Cell cell, Block piston, List<Block> moved, org.bukkit.block.BlockFace direction) {
        if (!isMapDamaging(cell)) return false;
        org.bukkit.block.BlockFace opposite = direction.getOppositeFace();
        var rollback = cell.rollback();
        rollback.record(piston.getRelative(direction));
        for (Block b : moved) {
            rollback.record(b);
            rollback.record(b.getRelative(direction));
            rollback.record(b.getRelative(opposite));
        }
        return true;
    }

    @EventHandler
    public void onEntityChangeBlock(org.bukkit.event.entity.EntityChangeBlockEvent event) {
        if (event.isCancelled()) return;
        if (!arena.isArenaWorld(event.getBlock().getWorld())) return;
        Cell cell = arena.cellAt(event.getBlock().getLocation());
        if (cell == null || !isMapDamaging(cell)) {
            event.setCancelled(true);
            return;
        }
        cell.rollback().record(event.getBlock());
    }

    @EventHandler
    public void onEntityBlockForm(org.bukkit.event.block.EntityBlockFormEvent event) {
        if (event.isCancelled()) return;
        if (!arena.isArenaWorld(event.getBlock().getWorld())) return;
        Cell cell = arena.cellAt(event.getBlock().getLocation());
        if (cell == null || !isMapDamaging(cell)) {
            event.setCancelled(true);
            return;
        }
        cell.rollback().record(event.getBlock());
    }

    @EventHandler
    public void onBlockSpread(org.bukkit.event.block.BlockSpreadEvent event) {
        if (event.isCancelled()) return;
        if (!arena.isArenaWorld(event.getBlock().getWorld())) return;
        Block b = event.getBlock();
        Cell cell = arena.cellAt(b.getX(), b.getY(), b.getZ());
        if (cell == null || !isMapDamaging(cell)) {
            event.setCancelled(true);
            return;
        }
        cell.rollback().record(b);
    }

    /**
     * 1v1 {@code FIGHTING} 과 파티 배틀 {@code FIGHTING} 은 같은 전투 예외다.
     * 배틀 참가자는 FightSession 이 없어서, 여기가 허브 잠금으로 남아 있으면
     * 인벤토리 정리, 엔더 진주, 유리병 버리기가 경기 중에 전부 막힌다.
     */
    private boolean inActiveFight(Player player) {
        FightSession session = ffa.getFight(player);
        if (session != null && session.isFighting()) return true;
        return partyBattle != null && partyBattle.isFighting(player);
    }

    private Cell activeFightCell(Player player) {
        FightSession session = ffa.getFight(player);
        if (session != null && session.isFighting()) return session.cell();
        return partyBattle != null ? partyBattle.cellOf(player) : null;
    }

    private boolean allowsExpPickup(Player player) {
        FightSession session = ffa.getFight(player);
        if (session != null && session.isFighting()) {
            if (session.settings() != null) return session.settings().expAbsorption();
            Kit kit = session.kit();
            return kit == null || kit.isExpAbsorption();
        }
        Kit kit = partyBattle != null ? partyBattle.kitOf(player) : null;
        return kit == null || kit.isExpAbsorption();
    }

    private boolean isMapDamaging(Cell cell) {
        if (cell == null) return false;
        if (partyBattle != null && partyBattle.isBattleCell(cell)) {
            return partyBattle.isMapDamagingCell(cell);
        }
        for (FightSession session : ffa.getActiveFights()) {
            if (session.isFighting() && cell.equals(session.cell())) {
                Kit kit = session.kit();
                return kit != null && kit.isMapDamaging();
            }
        }
        return false;
    }

    private void clip(List<Block> blocks, Cell cell) {
        boolean canDamage = isMapDamaging(cell);
        blocks.removeIf(b -> {
            if (cell == null || !cell.contains(b.getX(), b.getY(), b.getZ())) return true;
            if (!canDamage) return true;
            Material t = b.getType();
            if (t == Material.BEDROCK || t == Material.BARRIER) return true;
            cell.rollback().record(b);
            return false;
        });
    }
}
