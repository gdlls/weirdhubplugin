package com.meteus.uhc;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.block.SpongeAbsorbEvent;
import org.bukkit.event.block.TNTPrimeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.ItemStack;

/**
 * UHC 월드 내 모든 블록 변경(설치/파괴/흐름/화재/폭발/양동이) 실시간 추적 리스너.
 * 최초 원본 상태만 보존하여, 10분 주기 리셋 시 완벽한 초기 상태로 원상복구.
 */
public final class UHCRollbackListener implements Listener {

    private final UHCService uhcService;
    private final UHCRollbackService rollbackService;

    public UHCRollbackListener(UHCService uhcService, UHCRollbackService rollbackService) {
        this.uhcService = uhcService;
        this.rollbackService = rollbackService;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        if (event instanceof org.bukkit.event.block.BlockMultiPlaceEvent multi) {
            // 침대/문 등 2칸 블록은 나머지 칸의 원본도 보존해야 리셋 후 반쪽 블록이 남지 않는다.
            for (BlockState replaced : multi.getReplacedBlockStates()) {
                rollbackService.record(replaced);
            }
        }
        rollbackService.record(event.getBlockReplacedState());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreakProtect(BlockBreakEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;

        // 경계 배리어 및 기반암 파괴 방지
        if (b.getType() == Material.BARRIER || b.getType() == Material.BEDROCK) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        rollbackService.record(b);
        recordNeighborsAndCascades(b);
    }

    private void recordNeighborsAndCascades(Block origin) {
        World w = origin.getWorld();
        int bx = origin.getX(), by = origin.getY(), bz = origin.getZ();
        for (BlockFace face : NEIGHBORS) {
            int nx = bx + face.getModX();
            int ny = by + face.getModY();
            int nz = bz + face.getModZ();
            if (ny < w.getMinHeight() || ny >= w.getMaxHeight()) continue;
            if (w.getType(nx, ny, nz).isAir()) continue;
            rollbackService.record(w, nx, ny, nz);
        }
        // 사탕수수/대나무/선인장/비계/덩굴 등 수직 연쇄 블록 기록
        int maxY = w.getMaxHeight();
        for (int y = by + 1; y < maxY; y++) {
            Material m = w.getType(bx, y, bz);
            if (!isUpwardCascade(m)) break;
            rollbackService.record(w, bx, y, bz);
        }
        int minY = w.getMinHeight();
        for (int y = by - 1; y >= minY; y--) {
            Material m = w.getType(bx, y, bz);
            if (!isDownwardCascade(m)) break;
            rollbackService.record(w, bx, y, bz);
        }
    }

    private static boolean isUpwardCascade(Material m) {
        return m == Material.SUGAR_CANE
                || m == Material.CACTUS
                || m == Material.BAMBOO
                || m == Material.BAMBOO_SAPLING
                || m == Material.KELP
                || m == Material.KELP_PLANT
                || m == Material.TWISTING_VINES
                || m == Material.TWISTING_VINES_PLANT
                || m == Material.SCAFFOLDING
                || m == Material.CHORUS_PLANT
                || m == Material.CHORUS_FLOWER;
    }

    private static boolean isDownwardCascade(Material m) {
        return m == Material.VINE
                || m == Material.WEEPING_VINES
                || m == Material.WEEPING_VINES_PLANT
                || m == Material.CAVE_VINES
                || m == Material.CAVE_VINES_PLANT
                || m == Material.POINTED_DRIPSTONE
                || m == Material.HANGING_ROOTS;
    }

    private static final BlockFace[] NEIGHBORS = {
            BlockFace.UP, BlockFace.DOWN,
            BlockFace.NORTH, BlockFace.SOUTH,
            BlockFace.EAST, BlockFace.WEST
    };

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        // getBlock()은 이미 액체가 놓일 칸(물 채움 블록이면 클릭한 블록 자체)이다.
        // 여기서 다시 getRelative를 하면 한 칸 바깥을 기록해 실제 설치된 물/용암 원천이 리셋되지 않는다.
        Block target = event.getBlock();
        if (!uhcService.isUhcWorld(target.getWorld())) return;
        rollbackService.record(target);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        rollbackService.record(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFluidFlow(BlockFromToEvent event) {
        Block to = event.getToBlock();
        if (!uhcService.isUhcWorld(to.getWorld())) return;
        rollbackService.record(to);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockForm(BlockFormEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        rollbackService.record(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        rollbackService.record(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        rollbackService.record(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        rollbackService.record(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        rollbackService.record(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (!uhcService.isUhcWorld(event.getLocation().getWorld())) return;
        for (Block b : event.blockList()) {
            rollbackService.record(b);
            recordNeighborsAndCascades(b);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (!uhcService.isUhcWorld(event.getBlock().getWorld())) return;
        for (Block b : event.blockList()) {
            rollbackService.record(b);
            recordNeighborsAndCascades(b);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLeavesDecay(LeavesDecayEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        rollbackService.record(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockFertilize(BlockFertilizeEvent event) {
        Block b = event.getBlock();
        World w = b.getWorld();
        if (!uhcService.isUhcWorld(w)) return;
        rollbackService.record(b);
        for (BlockState bs : event.getBlocks()) {
            rollbackService.record(w, bs.getX(), bs.getY(), bs.getZ());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpongeAbsorb(SpongeAbsorbEvent event) {
        Block b = event.getBlock();
        World w = b.getWorld();
        if (!uhcService.isUhcWorld(w)) return;
        rollbackService.record(b);
        for (BlockState bs : event.getBlocks()) {
            rollbackService.record(w, bs.getX(), bs.getY(), bs.getZ());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTntPrime(TNTPrimeEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        rollbackService.record(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onToolBlockModify(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block clicked = event.getClickedBlock();
        if (clicked == null || !uhcService.isUhcWorld(clicked.getWorld())) return;
        ItemStack item = event.getItem();
        if (item == null || !isBlockTransformTool(item.getType())) return;
        rollbackService.record(clicked);
    }

    private static boolean isBlockTransformTool(Material m) {
        if (m == Material.HONEYCOMB || m == Material.SHEARS || m == Material.BRUSH) return true;
        String name = m.name();
        return name.endsWith("_HOE") || name.endsWith("_SHOVEL") || name.endsWith("_AXE");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStructureGrow(StructureGrowEvent event) {
        if (!uhcService.isUhcWorld(event.getLocation().getWorld())) return;
        // getBlocks() 는 자라난 뒤의 상태다. 그걸 원본으로 남기면 리셋이 나무를 다시 심는다.
        org.bukkit.World world = event.getWorld();
        for (BlockState bs : event.getBlocks()) {
            rollbackService.record(world, bs.getX(), bs.getY(), bs.getZ());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityChangeBlock(org.bukkit.event.entity.EntityChangeBlockEvent event) {
        Block b = event.getBlock();
        if (!uhcService.isUhcWorld(b.getWorld())) return;
        // 낙하 모래/자갈, 엔더맨 등이 옮기는 블록도 원상복구 대상에 포함.
        rollbackService.record(b);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(org.bukkit.event.block.BlockPistonExtendEvent event) {
        if (!uhcService.isUhcWorld(event.getBlock().getWorld())) return;
        recordPiston(event.getBlock(), event.getDirection(), event.getBlocks());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(org.bukkit.event.block.BlockPistonRetractEvent event) {
        if (!uhcService.isUhcWorld(event.getBlock().getWorld())) return;
        recordPiston(event.getBlock(), event.getDirection(), event.getBlocks());
    }

    /**
     * 피스톤이 밀거나 당길 때 변하는 모든 칸을 기록한다.
     * (확장/수축의 방향 표기가 달라도 이동 전 위치 + 양쪽 이웃을 모두 남긴다)
     */
    private void recordPiston(Block piston, org.bukkit.block.BlockFace dir, java.util.List<Block> moved) {
        org.bukkit.World w = piston.getWorld();
        int px = piston.getX(), py = piston.getY(), pz = piston.getZ();
        rollbackService.record(w, px, py, pz);
        rollbackService.record(w, px + dir.getModX(), py + dir.getModY(), pz + dir.getModZ());
        for (Block b : moved) {
            int bx = b.getX(), by = b.getY(), bz = b.getZ();
            rollbackService.record(w, bx, by, bz);
            rollbackService.record(w, bx + dir.getModX(), by + dir.getModY(), bz + dir.getModZ());
            rollbackService.record(w, bx - dir.getModX(), by - dir.getModY(), bz - dir.getModZ());
        }
    }
}
