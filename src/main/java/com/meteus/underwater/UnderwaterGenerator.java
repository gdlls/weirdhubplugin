package com.meteus.underwater;

import org.bukkit.Material;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

import java.util.Random;

/** 50×50×50 물 공간을 6면 배리어로 밀폐한다. 청크 생성 시에만 블록을 채운다. */
public final class UnderwaterGenerator extends ChunkGenerator {
    /** 배리어 껍데기 블록 좌표. 생성기와 맵 이탈 판정이 같은 값을 공유한다. */
    public static final int MIN_X = -25, MAX_X = 26;
    public static final int MIN_Z = -25, MAX_Z = 26;
    public static final int MIN_Y = 9, MAX_Y = 60;

    public static Material materialAt(int x, int y, int z) {
        if (x < MIN_X || x > MAX_X || z < MIN_Z || z > MAX_Z || y < MIN_Y || y > MAX_Y) return Material.AIR;
        if (x == MIN_X || x == MAX_X || z == MIN_Z || z == MAX_Z || y == MIN_Y || y == MAX_Y) return Material.BARRIER;
        return Material.WATER;
    }

    /**
     * 플레이어가 배리어 껍데기 밖으로 완전히 빠져나갔는지. 천장에 머리를 박거나 바닥 배리어를
     * 밟는 정상적인 위치(수영 자세에서는 발이 y=60 바로 아래까지 올라간다)는 맵 이탈이 아니다.
     */
    public static boolean isOutsideMap(double x, double y, double z) {
        return x < MIN_X || x >= MAX_X + 1.0
                || z < MIN_Z || z >= MAX_Z + 1.0
                || y < MIN_Y || y >= MAX_Y + 1.0;
    }

    @Override
    public void generateNoise(WorldInfo info, Random random, int chunkX, int chunkZ, ChunkData data) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int wx = (chunkX << 4) + x;
                int wz = (chunkZ << 4) + z;
                if (wx < MIN_X || wx > MAX_X || wz < MIN_Z || wz > MAX_Z) continue;
                for (int y = MIN_Y; y <= MAX_Y; y++) data.setBlock(x, y, z, materialAt(wx, y, wz));
            }
        }
    }

    @Override public boolean shouldGenerateNoise() { return false; }
    @Override public boolean shouldGenerateSurface() { return false; }
    @Override public boolean shouldGenerateBedrock() { return false; }
    @Override public boolean shouldGenerateCaves() { return false; }
    @Override public boolean shouldGenerateDecorations() { return false; }
    @Override public boolean shouldGenerateMobs() { return false; }
    @Override public boolean shouldGenerateStructures() { return false; }
}
