package com.meteus.game;

import org.bukkit.Location;
import org.bukkit.World;

/**
 * 경기 스폰 좌표.
 *
 * <p>1대1과 팀전은 서로 마주 보게 세우고, 여럿이 하는 개인전은 맵 중앙에 모여 서게 한다.
 * 월드가 없어도 좌표만 계산할 수 있다.</p>
 */
public final class MatchSpawns {

    /** 동시에 벌어지는 1대1 이 같은 발판을 공유하지 않도록 둘레를 나눈 칸 수. */
    public static final int PAIR_SLOTS = 16;
    /** 개인전 뭉치는 중심에서 이 거리 안에만 선다. */
    public static final double FFA_CLUSTER_RADIUS = 2.4;

    private MatchSpawns() {}

    /** {@code (x,z)} 에서 {@code (tx,tz)} 를 바라보는 마인크래프트 yaw. */
    public static float yawToward(double x, double z, double tx, double tz) {
        double dx = tx - x;
        double dz = tz - z;
        if (dx == 0.0 && dz == 0.0) return 0f;
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** {@code from} 의 시선이 {@code to} 쪽을 향하면 true. 정면 60도 안. */
    public static boolean looksToward(Location from, Location to) {
        if (from == null || to == null) return false;
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double len = Math.hypot(dx, dz);
        if (len < 1.0e-6) return true;
        double rad = Math.toRadians(from.getYaw());
        double lookX = -Math.sin(rad);
        double lookZ = Math.cos(rad);
        return (lookX * dx + lookZ * dz) / len > 0.5;
    }

    /**
     * 중심은 개인전 자리로 비워 두고, 그 둘레에서 두 사람이 서로 마주 보게 선다.
     * {@code slot} 이 달라도 같은 두 좌표를 쓰지 않는다.
     */
    public static Location[] facingPair(World world, double centerX, double y, double centerZ, int slot, double radius) {
        int safeSlot = Math.max(0, slot);
        int ring = safeSlot / PAIR_SLOTS;
        double r = Math.max(6.0, radius - ring * 3.0);
        // Each pair already occupies both ends of a diameter. A full turn reuses
        // another match's two positions with its players swapped halfway through.
        double theta = (Math.floorMod(safeSlot, PAIR_SLOTS) + ring * 0.5) * (Math.PI / PAIR_SLOTS);
        double dx = Math.cos(theta) * r;
        double dz = Math.sin(theta) * r;
        double x1 = centerX + dx;
        double z1 = centerZ + dz;
        double x2 = centerX - dx;
        double z2 = centerZ - dz;
        return new Location[] {
                new Location(world, x1, y, z1, yawToward(x1, z1, x2, z2), 0f),
                new Location(world, x2, y, z2, yawToward(x2, z2, x1, z1), 0f)
        };
    }

    /**
     * 개인전 스폰. {@code index} 0 은 중심이고, 나머지는 중심에서 몇 블록 안에서 서로를 본다.
     */
    public static Location ffaCluster(Location center, int index) {
        if (center == null) return null;
        Location loc = center.clone();
        if (index > 0) {
            double angle = index * 2.399963229728653;
            double ring = Math.min(FFA_CLUSTER_RADIUS, 1.15 + (index % 4) * 0.4);
            loc.add(Math.cos(angle) * ring, 0.0, Math.sin(angle) * ring);
        }
        loc.setYaw(yawToward(loc.getX(), loc.getZ(), center.getX(), center.getZ()));
        loc.setPitch(0f);
        return loc;
    }
}
