package com.meteus.uhc;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * UHC 오픈월드 전용 원자적 롤백 서비스.
 * - FastUtil 원시 Long2ObjectMap을 적용하여 64비트 좌표 Long 오토박싱을 0으로 제거.
 * - 복원은 Bukkit API(조명/블록엔티티/클라이언트 동기화 정상 처리)로 청크 순서대로 틱 분할 수행.
 * - 플레이어의 블록 설치/파괴/양동이/물·용암 흐름/화재/폭발 전 '최초 원본 블록 상태'만 기록(putIfAbsent).
 */
public final class UHCRollbackService {

    /** 64비트 원시 long 키를 사용하여 Long 박싱 객체 0개 (Zero-Allocation) 달성 */
    private final Long2ObjectMap<BlockData> originalBlocks =
            Long2ObjectMaps.synchronize(new Long2ObjectOpenHashMap<>());
    /** 상자/표지판/스포너 등 블록 엔티티 콘텐츠가 있는 칸만 추가 보존. */
    private final Long2ObjectMap<BlockState> originalStates =
            Long2ObjectMaps.synchronize(new Long2ObjectOpenHashMap<>());
    private volatile BukkitTask activeRollbackTask;

    /**
     * 3D 좌표를 64비트 long 정수로 패킹.
     * X: 26비트 (-33,554,432 ~ +33,554,431)
     * Z: 26비트 (-33,554,432 ~ +33,554,431)
     * Y: 12비트 (-2,048 ~ +2,047)
     */
    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | ((long) (y & 0xFFF));
    }

    public static int unpackX(long key) {
        return (int) (key >> 38);
    }

    public static int unpackZ(long key) {
        return (int) ((key << 26) >> 38);
    }

    public static int unpackY(long key) {
        return (int) ((key << 52) >> 52);
    }

    /**
     * 해당 좌표가 이번 라운드에서 처음 수정될 때만 원본 상태를 보존.
     */
    public void record(int x, int y, int z, BlockData originalData) {
        if (originalData == null) return;
        originalBlocks.putIfAbsent(pack(x, y, z), originalData);
    }

    public void record(Block block, BlockData originalData) {
        if (block == null || originalData == null) return;
        record(block.getX(), block.getY(), block.getZ(), originalData);
    }

    public void record(BlockState replacedState) {
        if (replacedState == null) return;
        long key = pack(replacedState.getX(), replacedState.getY(), replacedState.getZ());
        if (originalBlocks.containsKey(key)) return;
        BlockData data = replacedState.getBlockData();
        if (originalBlocks.putIfAbsent(key, data) == null && replacedState instanceof TileState) {
            originalStates.putIfAbsent(key, replacedState);
        }
    }

    public void record(World world, int x, int y, int z) {
        if (world == null) return;
        long key = pack(x, y, z);
        if (originalBlocks.containsKey(key)) return;
        BlockData data = world.getBlockData(x, y, z);
        if (originalBlocks.putIfAbsent(key, data) == null && isTileSnapshotCandidate(data.getMaterial())) {
            try {
                BlockState state = world.getBlockAt(x, y, z).getState();
                if (state instanceof TileState) {
                    originalStates.putIfAbsent(key, state);
                }
            } catch (Throwable ignored) {}
        }
    }

    public void record(Block block) {
        if (block == null) return;
        // 이미 기록된 좌표면 BlockData 스냅샷(클론)을 만들지 않는다 — 유체 흐름이 매 틱 호출한다.
        long key = pack(block.getX(), block.getY(), block.getZ());
        if (originalBlocks.containsKey(key)) return;
        BlockData data = block.getBlockData();
        if (originalBlocks.putIfAbsent(key, data) == null && isTileSnapshotCandidate(data.getMaterial())) {
            try {
                BlockState state = block.getState();
                if (state instanceof TileState) {
                    originalStates.putIfAbsent(key, state);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static boolean isTileSnapshotCandidate(Material material) {
        if (material == null || material.isAir()) return false;
        String name = material.name();
        return material == Material.CHEST
                || material == Material.TRAPPED_CHEST
                || material == Material.BARREL
                || material == Material.FURNACE
                || material == Material.BLAST_FURNACE
                || material == Material.SMOKER
                || material == Material.HOPPER
                || material == Material.DISPENSER
                || material == Material.DROPPER
                || material == Material.BREWING_STAND
                || material == Material.SPAWNER
                || material == Material.LECTERN
                || material == Material.DECORATED_POT
                || material == Material.BEACON
                || material == Material.CAMPFIRE
                || material == Material.SOUL_CAMPFIRE
                || material == Material.JUKEBOX
                || material == Material.CHISELED_BOOKSHELF
                || material == Material.CRAFTER
                || material == Material.VAULT
                || material == Material.TRIAL_SPAWNER
                || name.endsWith("_SHULKER_BOX")
                || name.endsWith("_SIGN")
                || name.startsWith("SUSPICIOUS_");
    }

    public boolean isEmpty() {
        return originalBlocks.isEmpty();
    }

    public int size() {
        return originalBlocks.size();
    }

    public void clear() {
        originalBlocks.clear();
        originalStates.clear();
    }

    /**
     * UHC 월드 내 드랍 아이템, 날아간 화살, 경험치 구슬, 그리고 살아있는 몹(플레이어 제외)을 정리.
     */
    public void purgeEntities(World world) {
        if (world == null) return;
        for (Entity entity : world.getEntities()) {
            if (entity instanceof Item || entity instanceof AbstractArrow || entity instanceof ExperienceOrb) {
                entity.remove();
            } else if (entity instanceof LivingEntity && !(entity instanceof Player)) {
                entity.remove();
            }
        }
    }

    /**
     * 변경된 모든 블록을 원본 상태로 원상복구 (Bukkit API, 메인 스레드).
     *
     * <p>이전에는 NMS LevelChunkSection 팔레트에 직접 써서 빨랐지만, 그 경로는 조명/하이트맵/블록엔티티
     * 갱신을 전부 건너뛰어 리셋 후 빛 얼룩(설치했던 횃불 빛이 남거나 어두운 구멍), 유령 블록엔티티
     * (부순 상자 자리에 남은 컨테이너), 클라이언트 불일치가 생겼다. Bukkit setBlockData는 이를 모두
     * 정상 처리한다. 청크 순으로 정렬해 같은 청크를 연속 처리하고, 틱당 예산으로 분할해 TPS를 지킨다.
     */
    public synchronized void cancel() {
        BukkitTask task = activeRollbackTask;
        activeRollbackTask = null;
        if (task != null && !task.isCancelled()) {
            try { task.cancel(); } catch (Throwable ignored) {}
        }
    }

    public void rollbackAll(Plugin plugin, World world, Runnable onComplete) {
        cancel();
        if (world == null) {
            if (onComplete != null) onComplete.run();
            return;
        }

        // 잔여 엔티티 및 드랍템 먼저 일괄 정리
        purgeEntities(world);

        long[] keys = sortedKeysByChunk();
        if (keys.length == 0) {
            if (onComplete != null) onComplete.run();
            return;
        }

        if (keys.length <= BATCH_LIMIT || plugin == null || !plugin.isEnabled()) {
            restoreRange(world, keys, 0, keys.length);
            if (onComplete != null) onComplete.run();
            return;
        }

        final AtomicInteger index = new AtomicInteger(0);
        final BukkitTask[] rollbackHolder = new BukkitTask[1];
        rollbackHolder[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            BukkitTask self = rollbackHolder[0];
            if (!plugin.isEnabled()) {
                if (self != null) self.cancel();
                if (activeRollbackTask == self) activeRollbackTask = null;
                if (onComplete != null) onComplete.run();
                return;
            }
            int start = index.getAndAdd(BATCH_LIMIT);
            int end = Math.min(start + BATCH_LIMIT, keys.length);
            restoreRange(world, keys, start, end);
            if (end >= keys.length) {
                if (self != null) self.cancel();
                if (activeRollbackTask == self) activeRollbackTask = null;
                if (onComplete != null) onComplete.run();
            }
        }, 1L, 1L);
        activeRollbackTask = rollbackHolder[0];
    }

    private static final int BATCH_LIMIT = 4000;

    /** 기록된 좌표를 청크 단위로 묶이도록 정렬한 스냅샷 (같은 청크를 연속 처리해 청크 조회 비용 절감). */
    private long[] sortedKeysByChunk() {
        long[] keys;
        synchronized (originalBlocks) {
            keys = originalBlocks.keySet().toLongArray();
        }
        if (keys.length < 2) return keys;

        // 청크를 1차원 인덱스로 접은 뒤 (청크 인덱스 << 32 | 원본 배열 인덱스) 를 long 하나에 담아
        // 원시 정렬한다. 예전 구현은 long[] 전체를 Long[] 로 박싱해 Comparator 로 정렬했는데,
        // 블록이 수십만~수백만 개 쌓이면 리셋마다 그만큼의 Long 객체와 비교기 호출이 필요했다.
        // 이 클래스는 FastUtil 로 박싱을 0으로 만든 것이 설계 목표라 정렬 단계만 다시 박싱하던
        // 상태를 없앤다. 같은 청크 안의 처리 순서는 계약이 아니므로(청크 연속 처리만 보장) 임의 순서.
        int minCx = Integer.MAX_VALUE, maxCx = Integer.MIN_VALUE;
        int minCz = Integer.MAX_VALUE, maxCz = Integer.MIN_VALUE;
        for (long key : keys) {
            int cx = unpackX(key) >> 4;
            int cz = unpackZ(key) >> 4;
            if (cx < minCx) minCx = cx;
            if (cx > maxCx) maxCx = cx;
            if (cz < minCz) minCz = cz;
            if (cz > maxCz) maxCz = cz;
        }
        long rows = (long) maxCz - minCz + 1L;
        long chunkCount = ((long) maxCx - minCx + 1L) * rows;
        if (chunkCount > Integer.MAX_VALUE) {
            // 청크 인덱스가 32비트를 넘는 극단적 분포 — 좌표 순 원시 정렬로 대체한다.
            java.util.Arrays.sort(keys);
            return keys;
        }

        long[] packed = new long[keys.length];
        for (int i = 0; i < keys.length; i++) {
            long key = keys[i];
            long chunkIdx = ((long) (unpackX(key) >> 4) - minCx) * rows
                    + ((long) (unpackZ(key) >> 4) - minCz);
            packed[i] = (chunkIdx << 32) | i;
        }
        java.util.Arrays.sort(packed);

        long[] sorted = new long[keys.length];
        for (int i = 0; i < packed.length; i++) {
            sorted[i] = keys[(int) (packed[i] & 0xFFFFFFFFL)];
        }
        return sorted;
    }

    private void restoreRange(World world, long[] keys, int start, int end) {
        int count = end - start;
        if (count <= 0) return;

        // Phase 1: Single synchronized batch snapshot of BlockData (and optional TileState)
        BlockData[] batchData = new BlockData[count];
        BlockState[] batchStates = new BlockState[count];
        synchronized (originalBlocks) {
            for (int i = 0; i < count; i++) {
                long k = keys[start + i];
                batchData[i] = originalBlocks.get(k);
                batchStates[i] = originalStates.get(k);
            }
        }

        // Phase 2: Lock-free world application (listeners record with 0 contention)
        boolean[] restored = new boolean[count];
        for (int i = 0; i < count; i++) {
            BlockData data = batchData[i];
            if (data == null) continue;
            long key = keys[start + i];
            try {
                Block block = world.getBlockAt(unpackX(key), unpackY(key), unpackZ(key));
                block.setBlockData(data, false);
                if (batchStates[i] != null) {
                    batchStates[i].update(true, false);
                }
                restored[i] = true;
            } catch (Throwable ignored) {
                // 한 블록 실패가 전체 복원을 막지 않도록 격리.
            }
        }

        // Phase 3: Single synchronized batch clean of successfully restored blocks
        synchronized (originalBlocks) {
            for (int i = 0; i < count; i++) {
                if (restored[i]) {
                    long k = keys[start + i];
                    originalBlocks.remove(k, batchData[i]);
                    if (batchStates[i] != null) {
                        originalStates.remove(k, batchStates[i]);
                    }
                }
            }
        }
    }

    /**
     * 서버 셧다운/리로드 시 메인 스레드에서 안전하게 동기 복구.
     */
    public void restoreAllSync(World world) {
        if (world == null || originalBlocks.isEmpty()) return;
        purgeEntities(world);
        long[] keys = sortedKeysByChunk();
        restoreRange(world, keys, 0, keys.length);
    }
}
