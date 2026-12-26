package com.meteus.arena;

import org.bukkit.Material;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;

/**
 * Paper 멀티스레드 비동기 청크 생성기 (Moonrise Worker Pool).
 *
 * <p>허브(0,0), 스모 플랫폼(500,0), 그리고 모든 격리 셀(2048, 2048 그리드)을
 * 청크가 생성되는 시점에 백그라운드 워커 스레드에서 직접 주입합니다.
 * 이로 인해 메인 스레드는 블록 세팅 연산을 단 0ms도 수행하지 않으며,
 * 서버 틱 지연이나 틱 스파이크가 원천적으로 0이 됩니다.</p>
 */
public final class VoidArenaGenerator extends ChunkGenerator {

    private static final int DEFAULT_FLOOR_Y = 1;
    private static final int DEFAULT_HUB_RADIUS = 75;
    private static final int WALL_THICKNESS = 3;
    private static final int DEFAULT_CEILING_Y = 150;

    // 셀 그리드 규격 (ArenaService 와 완전 일치)
    public static final int CELL_ORIGIN_X = 2048;
    public static final int CELL_ORIGIN_Z = 2048;
    public static final int CELL_COLUMNS = 16;
    public static final int DEFAULT_CELL_SPACING = 2000;

    private final int floorY;
    private final int hubRadius;
    private final int ceilingY;
    private final int cellSpacing;
    private ArenaService arenaService;
    private BiomeProvider biomeProvider;

    public VoidArenaGenerator() {
        this(null, DEFAULT_FLOOR_Y, DEFAULT_HUB_RADIUS, DEFAULT_CELL_SPACING);
    }

    public VoidArenaGenerator(int floorY, int hubRadius) {
        this(null, floorY, hubRadius, DEFAULT_CELL_SPACING);
    }

    public VoidArenaGenerator(ArenaService arenaService, int floorY, int hubRadius, int cellSpacing) {
        this.arenaService = arenaService;
        this.floorY = Math.max(-60, Math.min(280, floorY));
        this.hubRadius = Math.max(16, hubRadius);
        this.ceilingY = Math.min(319, Math.max(DEFAULT_CEILING_Y, this.floorY + 18));
        // ArenaService 가 셀을 배치하는 간격과 같아야 한다. 더 큰 값으로 올리면
        // 청크가 다른 칸으로 분류되고, 보이드 빠른 경로는 그 결과를 완성으로 받아들인다.
        this.cellSpacing = Math.max(1, cellSpacing);
    }

    public void setArenaService(ArenaService arenaService) {
        this.arenaService = arenaService;
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(@NotNull WorldInfo worldInfo) {
        if (biomeProvider == null) {
            biomeProvider = new SingleBiomeProvider(Biome.PLAINS);
        }
        return biomeProvider;
    }

    @Override
    public void generateSurface(@NotNull WorldInfo worldInfo, @NotNull java.util.Random random, int chunkX, int chunkZ, @NotNull ChunkData chunkData) {
        // 1. 허브 플랫폼 (0, 0)
        generateHub(worldInfo, chunkX, chunkZ, chunkData);

        // 2. 고정 스모 플랫폼 (500, 0)
        generateSumo(worldInfo, chunkX, chunkZ, chunkData);

        // 3. 격리 아레나 셀 그리드 (2048, 2048) - 멀티스레드 워커 스레드 직접 생성
        generateCell(worldInfo, chunkX, chunkZ, chunkData);
    }

    private void generateHub(WorldInfo worldInfo, int chunkX, int chunkZ, ChunkData chunkData) {
        int minWorldY = worldInfo.getMinHeight();
        int wallThickness = WALL_THICKNESS;
        int outer = hubRadius + wallThickness;
        int ceilY = Math.min(ceilingY, worldInfo.getMaxHeight() - 1);

        int startX = chunkX << 4;
        int endX = startX + 15;
        int startZ = chunkZ << 4;
        int endZ = startZ + 15;

        if (endX < -outer || startX > outer || endZ < -outer || startZ > outer) {
            return;
        }

        for (int lx = 0; lx < 16; lx++) {
            int x = startX + lx;
            int ax = Math.abs(x);
            for (int lz = 0; lz < 16; lz++) {
                int z = startZ + lz;
                int az = Math.abs(z);

                boolean inside = ax <= hubRadius && az <= hubRadius;
                boolean inWallRing = ax <= outer && az <= outer && (ax > hubRadius || az > hubRadius);

                if (inside) {
                    chunkData.setBlock(lx, minWorldY, lz, Material.BEDROCK);
                    for (int y = minWorldY + 1; y < floorY; y++) {
                        chunkData.setBlock(lx, y, lz, Material.DIRT);
                    }
                    chunkData.setBlock(lx, floorY, lz, Material.GRASS_BLOCK);
                }

                if (inWallRing) {
                    for (int y = floorY + 1; y <= ceilY; y++) {
                        chunkData.setBlock(lx, y, lz, Material.BARRIER);
                    }
                }

                if (ax <= outer && az <= outer) {
                    chunkData.setBlock(lx, ceilY, lz, Material.BARRIER);
                }
            }
        }
    }

    private void generateSumo(WorldInfo worldInfo, int chunkX, int chunkZ, ChunkData chunkData) {
        int cx = 500;
        int cz = 0;
        int radius = 13;
        int thickness = 3;
        double rSq = (radius + 0.5) * (radius + 0.5);

        int startX = chunkX << 4;
        int endX = startX + 15;
        int startZ = chunkZ << 4;
        int endZ = startZ + 15;

        if (endX < cx - radius || startX > cx + radius || endZ < cz - radius || startZ > cz + radius) {
            return;
        }

        for (int lx = 0; lx < 16; lx++) {
            int x = startX + lx;
            double dx = x - cx;
            for (int lz = 0; lz < 16; lz++) {
                int z = startZ + lz;
                double dz = z - cz;
                if ((dx * dx + dz * dz) <= rSq) {
                    int bottom = Math.max(worldInfo.getMinHeight(), floorY - thickness + 1);
                    for (int y = bottom; y < floorY; y++) {
                        chunkData.setBlock(lx, y, lz, Material.SMOOTH_STONE);
                    }
                    chunkData.setBlock(lx, floorY, lz, Material.SMOOTH_QUARTZ);
                }
            }
        }
    }

    private void generateCell(WorldInfo worldInfo, int chunkX, int chunkZ, ChunkData chunkData) {
        int startX = chunkX << 4;
        int endX = startX + 15;
        int startZ = chunkZ << 4;
        int endZ = startZ + 15;

        // 청크 중심을 기준으로 가장 가까운 셀 인덱스 탐색
        int midX = startX + 8;
        int midZ = startZ + 8;
        int relX = midX - CELL_ORIGIN_X;
        int relZ = midZ - CELL_ORIGIN_Z;
        int col = Math.floorDiv(relX + cellSpacing / 2, cellSpacing);
        int row = Math.floorDiv(relZ + cellSpacing / 2, cellSpacing);

        // 풀은 16x16 칸이다. 그 밖은 관리되는 셀이 아니므로 플랫폼을 굽지 않는다.
        if (col < 0 || col >= CELL_COLUMNS || row < 0 || row >= CELL_COLUMNS) {
            return;
        }

        Cell cell = (arenaService != null) ? arenaService.cellAtGrid(col, row) : null;
        int cRadius = cell != null ? cell.radius() : 100;
        int cFloorY = cell != null ? cell.floorY() : floorY;
        int cThickness = cell != null ? cell.floorThickness() : 3;
        boolean cCircle = cell != null && cell.isCircle();
        boolean cBarrier = cell == null || cell.isBarrierEnabled();
        boolean cUnderwater = cell != null && cell.isUnderwater();
        // 셀이 이미 있으면 그 중심을 쓴다. 간격으로 다시 계산하면 풀 좌표와 어긋난다.
        int ccx = cell != null ? cell.centerX() : CELL_ORIGIN_X + col * cellSpacing;
        int ccz = cell != null ? cell.centerZ() : CELL_ORIGIN_Z + row * cellSpacing;

        int outer = cRadius + Cell.WALL_THICKNESS;
        if (endX < ccx - outer || startX > ccx + outer || endZ < ccz - outer || startZ > ccz + outer) {
            return;
        }

        int minWorldY = worldInfo.getMinHeight();
        int maxWorldY = worldInfo.getMaxHeight() - 1;
        int ceilY = cUnderwater
                ? cFloorY + Cell.underwaterHeight(cRadius, cFloorY, maxWorldY + 1)
                : Math.min(maxWorldY - 1, cFloorY + Cell.WALL_HEIGHT);
        int ceilingY = ceilY + 1;
        int platformBottomY = Math.max(minWorldY, cFloorY - cThickness);
        double circleR2 = (cRadius + 0.5) * (cRadius + 0.5);
        double circleOuterR2 = (cRadius + Cell.WALL_THICKNESS + 0.5) * (cRadius + Cell.WALL_THICKNESS + 0.5);

        for (int lz = 0; lz < 16; lz++) {
            int z = startZ + lz;
            int dz = z - ccz;
            int adz = Math.abs(dz);
            int platformDx = -1;
            int innerDx = 0;
            int outerDx = -1;
            if (cCircle) {
                if (adz <= cRadius) {
                    platformDx = (int) Math.sqrt(circleR2 - (double) dz * dz);
                }
                double outerDx2 = circleOuterR2 - (double) dz * dz;
                if (outerDx2 >= 0) {
                    outerDx = (int) Math.sqrt(outerDx2);
                    double innerDx2 = circleR2 - (double) dz * dz;
                    innerDx = innerDx2 > 0 ? (int) Math.sqrt(innerDx2) : 0;
                }
            }
            for (int lx = 0; lx < 16; lx++) {
                int x = startX + lx;
                int dx = x - ccx;
                int adx = Math.abs(dx);
                boolean inside;
                boolean outside;
                boolean wallColumn;
                boolean ceilingColumn;
                if (cCircle) {
                    inside = platformDx >= 0 && adx <= platformDx;
                    outside = outerDx >= 0 && adx <= outerDx;
                    wallColumn = cBarrier && outerDx >= 0 && adx > innerDx && adx <= outerDx;
                    ceilingColumn = cBarrier && outside;
                } else if (cUnderwater) {
                    inside = dx >= -cRadius && dx < cRadius && dz >= -cRadius && dz < cRadius;
                    outside = dx >= -outer && dx < outer && dz >= -outer && dz < outer;
                    wallColumn = cBarrier && outside && !inside;
                    ceilingColumn = cBarrier && outside;
                } else {
                    inside = adx <= cRadius && adz <= cRadius;
                    outside = adx <= outer && adz <= outer;
                    wallColumn = cBarrier && outside && (adx > cRadius || adz > cRadius);
                    ceilingColumn = cBarrier && outside;
                }

                if (cUnderwater) {
                    if (cBarrier ? outside : inside) {
                        chunkData.setBlock(lx, cFloorY, lz, Material.BARRIER);
                    }
                    if (inside) {
                        for (int y = cFloorY + 1; y <= ceilY; y++) {
                            chunkData.setBlock(lx, y, lz, Material.WATER);
                        }
                    }
                } else if (inside) {
                    for (int y = platformBottomY; y < cFloorY; y++) {
                        chunkData.setBlock(lx, y, lz, Material.DIRT);
                    }
                    chunkData.setBlock(lx, cFloorY, lz, Material.GRASS_BLOCK);
                }

                if (wallColumn) {
                    for (int y = cFloorY + 1; y <= ceilY; y++) {
                        chunkData.setBlock(lx, y, lz, Material.BARRIER);
                    }
                }

                if (ceilingColumn) {
                    chunkData.setBlock(lx, ceilingY, lz, Material.BARRIER);
                }
            }
        }
    }

    @Override public boolean shouldGenerateNoise() { return false; }
    /** 바닐라 지형이다. true 면 셀 밖의 보이드가 먼저 지형으로 채워진다. generateSurface 는 이 값과 상관없이 호출된다. */
    @Override public boolean shouldGenerateSurface() { return false; }
    @Override public boolean shouldGenerateCaves() { return false; }
    @Override public boolean shouldGenerateDecorations() { return false; }
    @Override public boolean shouldGenerateMobs() { return false; }
    @Override public boolean shouldGenerateStructures() { return false; }
}
