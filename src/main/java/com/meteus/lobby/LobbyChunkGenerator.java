package com.meteus.lobby;

import com.meteus.schematic.Schematic;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

import java.util.Random;

/**
 * Sponge Schematic 데이터를 기반으로 로비 월드의 청크를 즉시 생성하는 고성능 청크 생성기.
 * 청크가 로드/생성되는 순간 메모리 스케매틱에서 직접 블록을 주입하므로
 * 서버 기동 지연(Lag)이 0에 수렴하며, 생성된 청크는 표준 리전 파일에 영구 캐시됩니다.
 */
public final class LobbyChunkGenerator extends ChunkGenerator {

    /**
     * 메모리의 스케매틱. {@link #releaseSchematic()} 후에는 null 이고, 범위 안 청크를 다시 만들어야 할 때만
     * {@code reloader} 로 파일에서 다시 읽는다. 크기/원점은 아래 필드에 따로 두어 범위 판정에 스케매틱이 필요 없다.
     */
    private volatile Schematic schematic;
    private final java.util.function.Supplier<Schematic> reloader;
    private final int width;
    private final int height;
    private final int length;
    private final int originX;
    private final int originY;
    private final int originZ;

    public LobbyChunkGenerator(Schematic schematic, int originY) {
        this(schematic, originY, null);
    }

    public LobbyChunkGenerator(Schematic schematic, int originY, java.util.function.Supplier<Schematic> reloader) {
        this.schematic = schematic;
        this.reloader = reloader;
        this.width = schematic.width();
        this.height = schematic.height();
        this.length = schematic.length();
        this.originY = originY;
        this.originX = -(schematic.width() / 2);
        this.originZ = -(schematic.length() / 2);
    }

    public int originX() { return originX; }
    public int originY() { return originY; }
    public int originZ() { return originZ; }
    public int width() { return width; }
    public int height() { return height; }
    public int length() { return length; }

    /** 메모리에 없으면 파일에서 다시 읽는다 (해제 후 범위 안 청크를 새로 만들 때만 일어난다). */
    public Schematic schematic() {
        Schematic current = this.schematic;
        if (current == null && this.reloader != null) {
            synchronized (this) {
                current = this.schematic;
                if (current == null) {
                    current = this.reloader.get();
                    this.schematic = current;
                }
            }
        }
        return current;
    }

    /**
     * 스케매틱 범위의 청크가 모두 디스크에 있으면 메모리의 스케매틱(로비 기준 ~10MB)을 내린다.
     * 다시 읽을 방법이 없으면(리로더 없음) 아무것도 하지 않는다.
     */
    public boolean releaseSchematic() {
        if (this.reloader == null) {
            return false;
        }
        synchronized (this) {
            this.schematic = null;
        }
        return true;
    }

    @Override
    public boolean shouldGenerateNoise() {
        return false;
    }

    /**
     * 바닐라 지형이다. true 면 스케매틱 밖의 보이드와 공기 칸이 먼저 지형으로 채워진다.
     * {@code generateSurface} 는 이 값과 상관없이 호출된다.
     */
    @Override
    public boolean shouldGenerateSurface() {
        return false;
    }

    @Override
    public boolean shouldGenerateCaves() {
        return false;
    }

    @Override
    public boolean shouldGenerateDecorations() {
        return false;
    }

    @Override
    public boolean shouldGenerateMobs() {
        return false;
    }

    @Override
    public boolean shouldGenerateStructures() {
        return false;
    }

    @Override
    public void generateSurface(WorldInfo worldInfo, Random random, int chunkX, int chunkZ, ChunkData chunkData) {
        int minWorldX = chunkX << 4;
        int maxWorldX = minWorldX + 15;
        int minWorldZ = chunkZ << 4;
        int maxWorldZ = minWorldZ + 15;

        int schemMaxX = originX + width - 1;
        int schemMaxZ = originZ + length - 1;

        // 청크가 스케매틱 영역과 전혀 겹치지 않으면 패스 (보이드 유지)
        if (maxWorldX < originX || minWorldX > schemMaxX || maxWorldZ < originZ || minWorldZ > schemMaxZ) {
            return;
        }
        final Schematic schematic = this.schematic();
        if (schematic == null) {
            return;
        }

        int startX = Math.max(minWorldX, originX);
        int endX = Math.min(maxWorldX, schemMaxX);
        int startZ = Math.max(minWorldZ, originZ);
        int endZ = Math.min(maxWorldZ, schemMaxZ);

        int minSX = startX - originX;
        int maxSX = endX - originX;
        int minSZ = startZ - originZ;
        int maxSZ = endZ - originZ;

        int schemWidth = schematic.width();
        int schemLength = schematic.length();
        int schemHeight = schematic.height();

        int worldMinY = worldInfo.getMinHeight();
        int worldMaxY = worldInfo.getMaxHeight();

        // RLE 런 단위 순차 접근: 공기 런은 통째로 건너뛰고, 같은 블록의 연속 구간만 setBlock 한다.
        // 런은 행(=한 개의 (y,z) 줄, 폭 width) 경계를 넘어 이어질 수 있으므로
        // 반드시 "이 청크가 담당하는 x 구간"으로 잘라내야 한다.
        int runCount = schematic.runCount();
        for (int sy = 0; sy < schemHeight; sy++) {
            int worldY = originY + sy;
            if (worldY < worldMinY || worldY >= worldMaxY) {
                continue;
            }
            int yBase = sy * schemLength;
            for (int sz = minSZ; sz <= maxSZ; sz++) {
                int lz = (sz + originZ) & 15;
                int row = yBase + sz;
                int rowBase = row * schemWidth;
                int rowFrom = rowBase + minSX;
                int rowTo = rowBase + maxSX + 1;
                int run = schematic.firstRunOfRow(row);
                while (run < runCount && schematic.runStart(run) < rowTo) {
                    int runIdx = run++;
                    int from = Math.max(schematic.runStart(runIdx), rowFrom);
                    int to = Math.min(schematic.runEnd(runIdx), rowTo);
                    if (from >= to) continue;
                    BlockData bd = schematic.blockDataOf(schematic.runValue(runIdx) & 0xFFFF);
                    if (bd == null) continue; // 공기 런은 건너뛴다.
                    for (int index = from; index < to; index++) {
                        int sx = index - rowBase;
                        chunkData.setBlock((sx + originX) & 15, worldY, lz, bd);
                    }
                }
            }
        }
    }

    /**
     * 로비 월드의 최적 스폰 지점 계산.
     * 스케매틱 중심 주변에서 안전한 지표면(Solid)을 탐색하여 Location 반환.
     */
    public Location findSafeSpawn(World world) {
        final Schematic schematic = this.schematic();
        if (schematic == null) {
            return new Location(world, originX + width / 2 + 0.5, originY + 11.0, originZ + length / 2 + 0.5, 0f, 0f);
        }
        int centerSX = schematic.width() / 2;
        int centerSZ = schematic.length() / 2;

        int bestSX = centerSX;
        int bestSZ = centerSZ;
        int bestSY = findSafeColumnY(schematic, bestSX, bestSZ);

        // 중심 컬럼에 안전한 발판이 없으면 반경 24 이내 탐색
        if (bestSY < 0) {
            int maxFound = -1;
            for (int r = 1; r <= 24; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        int h = findSafeColumnY(schematic, centerSX + dx, centerSZ + dz);
                        if (h > maxFound) {
                            maxFound = h;
                            bestSX = centerSX + dx;
                            bestSZ = centerSZ + dz;
                            bestSY = h;
                        }
                    }
                }
                if (maxFound >= 0) break;
            }
        }

        if (bestSY < 0) bestSY = Math.max(0, schematic.getHighestSolidY(centerSX, centerSZ));
        if (bestSY < 0) bestSY = 10; // 폴백

        double wx = originX + bestSX + 0.5;
        double wy = originY + bestSY + 1.0;
        double wz = originZ + bestSZ + 0.5;

        return new Location(world, wx, wy, wz, 0f, 0f);
    }

    private static int findSafeColumnY(Schematic schematic, int sx, int sz) {
        if (sx < 0 || sx >= schematic.width() || sz < 0 || sz >= schematic.length()) return -1;
        for (int y = schematic.height() - 3; y >= 0; y--) {
            if (schematic.isAir(sx, y, sz)) continue;
            org.bukkit.Material mat = schematic.paletteMaterial(schematic.paletteId(sx, y, sz));
            if (mat == null || mat == org.bukkit.Material.BARRIER
                    || mat == org.bukkit.Material.LAVA || mat == org.bukkit.Material.WATER
                    || mat == org.bukkit.Material.MAGMA_BLOCK || mat == org.bukkit.Material.CACTUS
                    || mat == org.bukkit.Material.FIRE || mat == org.bukkit.Material.SOUL_FIRE) {
                continue;
            }
            if (schematic.isAir(sx, y + 1, sz) && schematic.isAir(sx, y + 2, sz)) {
                return y;
            }
        }
        return -1;
    }
}
