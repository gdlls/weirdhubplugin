package com.meteus.arena;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.plugin.Plugin;

/**
 * 경기 중 파괴/설치된 블록의 원본 상태를 모아 두었다가 라운드 종료 시 되돌린다.
 *
 * <p>예전에는 {@code Map<Block, BlockData>} 로 {@link Block} 객체를 키로 보관했다.
 * Block 은 월드/청크 참조를 들고 있는 무거운 객체라 블록 하나당 수백 바이트가 쌓였고,
 * 해시 계산도 매번 좌표 필드 접근이었다. 지금은 좌표를 long 하나로 패킹해 보관하므로
 * 같은 블록을 16바이트 남짓으로 기억한다(피해야 할 대표적 GC 압박 지점).</p>
 */
public final class BlockRollback {

    /** Minecraft BlockPos 방식: x(26) | z(26) | y(12). y 는 [-2048, 2047] 를 커버. */
    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    /** 삽입 순서를 유지해 복원 시 최근 변경부터 되돌린다(기존 동작과 동일). */
    private final Long2ObjectLinkedOpenHashMap<BlockData> original = new Long2ObjectLinkedOpenHashMap<>();

    public synchronized void record(int x, int y, int z, BlockData originalData) {
        if (originalData == null) return;
        this.original.putIfAbsent(key(x, y, z), originalData);
    }

    public synchronized void record(World world, int x, int y, int z) {
        if (world == null) return;
        long key = key(x, y, z);
        if (original.containsKey(key)) return;
        original.put(key, world.getBlockData(x, y, z));
    }

    public synchronized void record(Block block) {
        if (block == null) return;
        long key = key(block.getX(), block.getY(), block.getZ());
        if (original.containsKey(key)) return;
        original.put(key, block.getBlockData());
    }

    public synchronized void record(Block block, BlockData original) {
        if (block == null || original == null) return;
        this.original.putIfAbsent(key(block.getX(), block.getY(), block.getZ()), original);
    }

    public synchronized boolean isEmpty() {
        return original.isEmpty();
    }

    public synchronized int size() {
        return original.size();
    }

    public synchronized void clear() {
        original.clear();
    }

    /** Paper 전용: 메인 스레드에서 동기 복원 후 onComplete 실행. */
    public synchronized void restore(Plugin plugin, World world, Runnable onComplete) {
        if (original.isEmpty()) {
            if (onComplete != null) onComplete.run();
            return;
        }
        if (world == null) {
            // 월드가 사라졌다면 복원할 대상도 없다 — 상태만 비우고 종료.
            original.clear();
            if (onComplete != null) onComplete.run();
            return;
        }

        Long2ObjectLinkedOpenHashMap<BlockData> copy = new Long2ObjectLinkedOpenHashMap<>(original);
        original.clear();

        long[] keys = new long[copy.size()];
        BlockData[] data = new BlockData[copy.size()];
        int i = 0;
        for (var entry : copy.long2ObjectEntrySet()) {
            keys[i] = entry.getLongKey();
            data[i] = entry.getValue();
            i++;
        }
        for (int idx = keys.length - 1; idx >= 0; idx--) {
            try {
                long k = keys[idx];
                int x = (int) (k >> 38);
                int z = (int) ((k << 26) >> 38);
                int y = (int) ((k << 52) >> 52);
                // 물리 연산 없이 되돌린다(RegionAccessor#setBlockData 는 물리 적용 = 연쇄 갱신 폭발).
                world.getBlockAt(x, y, z).setBlockData(data[idx], false);
            } catch (Throwable ignored) {
                // 한 블록 실패가 전체 복원을 막지 않도록 격리.
            }
        }
        if (onComplete != null) onComplete.run();
    }
}
