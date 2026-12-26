package com.meteus.lobby;

import com.meteus.rule.RuleService;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * 하이픽셀 스타일 로비 슬라임 발사대.
 * 로비 월드에서 플레이어가 슬라임 블록을 밟으면 바라보는 수평 방향(yaw)으로
 * 포물선을 그리며 튀어나가고, 슬라임/구름 파티클과 효과음을 재생한다.
 */
public final class LobbyLaunchPad {

    public static final double DEFAULT_FORWARD_SPEED = 2.6;
    public static final double DEFAULT_UPWARD_SPEED = 1.02;
    public static final long DEFAULT_COOLDOWN_MS = 500L;

    static final double PAD_DETECTION_FOOTPRINT = 0.3;
    static final double PAD_SURFACE_TOLERANCE = 0.45;
    private static final long FALL_PROTECTION_MS = 10_000L;
    private static final int TRAIL_MAX_TICKS = 24;
    private static final int TRAIL_GROUND_CHECK_DELAY_TICKS = 3;

    private final Plugin plugin;
    private final boolean enabled;
    private final double forwardSpeed;
    private final double upwardSpeed;
    private final long cooldownMs;
    private final BiConsumer<Player, Location> effectSink;

    private final Map<UUID, Long> lastLaunchAt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> fallProtectionUntil = new ConcurrentHashMap<>();

    public LobbyLaunchPad(Plugin plugin) {
        this(plugin, null);
    }

    LobbyLaunchPad(Plugin plugin, BiConsumer<Player, Location> effectSink) {
        this.plugin = plugin;
        this.effectSink = effectSink;
        ConfigurationSection sec = plugin != null && plugin.getConfig() != null
                ? plugin.getConfig().getConfigurationSection("lobby.launchpad")
                : null;
        this.enabled = sec == null || sec.getBoolean("enabled", true);
        this.forwardSpeed = sanitizeSpeed(sec != null ? sec.getDouble("forward-speed", DEFAULT_FORWARD_SPEED) : DEFAULT_FORWARD_SPEED, DEFAULT_FORWARD_SPEED);
        this.upwardSpeed = sanitizeSpeed(sec != null ? sec.getDouble("upward-speed", DEFAULT_UPWARD_SPEED) : DEFAULT_UPWARD_SPEED, DEFAULT_UPWARD_SPEED);
        long rawCooldown = sec != null ? sec.getLong("cooldown-ms", DEFAULT_COOLDOWN_MS) : DEFAULT_COOLDOWN_MS;
        this.cooldownMs = Math.max(0L, rawCooldown);
    }

    public boolean isEnabled() { return enabled; }
    public double forwardSpeed() { return forwardSpeed; }
    public double upwardSpeed() { return upwardSpeed; }
    public long cooldownMs() { return cooldownMs; }

    /**
     * 플레이어가 로비의 슬라임 블록을 밟고 있을 때 바라보는 방향으로 발사한다.
     *
     * @return 발사가 실제로 실행됐으면 true
     */
    public boolean tryLaunch(Player player, Location to, LobbyService lobbyService, RuleService ruleService) {
        if (player == null || lobbyService == null) return false;
        World targetWorld = (to != null && to.getWorld() != null) ? to.getWorld() : player.getWorld();
        boolean inLobby = lobbyService.isLobbyWorld(targetWorld);
        boolean ruleAccepted = ruleService == null || ruleService.isAccepted(player);
        return tryLaunch(player, to, inLobby, ruleAccepted);
    }

    /**
     * 로비 여부와 규칙 동의 여부를 직접 받아 발사를 시도한다 (단위 테스트 및 내부 공용 경로).
     */
    public boolean tryLaunch(Player player, Location to, boolean inLobbyWorld, boolean ruleAccepted) {
        if (!enabled || !inLobbyWorld || !ruleAccepted || player == null || to == null) return false;
        if (player.isFlying() || player.getGameMode() == GameMode.SPECTATOR || player.isInsideVehicle()) return false;
        if (!isSteppingOnSlimePad(to.getWorld(), to)) return false;

        long now = System.currentTimeMillis();
        UUID id = player.getUniqueId();
        Long last = lastLaunchAt.get(id);
        if (last != null && now - last < cooldownMs) return false;

        lastLaunchAt.put(id, now);
        fallProtectionUntil.put(id, now + FALL_PROTECTION_MS);

        Vector velocity = computeLaunchVelocity(to.getYaw(), forwardSpeed, upwardSpeed);
        player.setVelocity(velocity);
        player.setFallDistance(0f);

        if (effectSink != null) {
            effectSink.accept(player, to);
        } else if (org.bukkit.Bukkit.getServer() != null) {
            playLaunchEffects(player, to);
        }
        return true;
    }

    /**
     * 발사 후 착지할 때까지의 낙하 데미지를 한 번 흡수한다.
     * 로비 룰이 꺼진 상태이거나 로비 경계 밖으로 살짝 튀어도 안전하도록 보호한다.
     */
    public boolean consumeFallProtection(Player player) {
        if (player == null) return false;
        UUID id = player.getUniqueId();
        Long expire = fallProtectionUntil.get(id);
        if (expire == null) return false;
        fallProtectionUntil.remove(id, expire);
        return System.currentTimeMillis() <= expire;
    }

    public void clearPlayer(UUID id) {
        if (id == null) return;
        lastLaunchAt.remove(id);
        fallProtectionUntil.remove(id);
    }

    public void clearAll() {
        lastLaunchAt.clear();
        fallProtectionUntil.clear();
    }

    /**
     * 플레이어 시선 yaw 를 기준으로 수평 발사 벡터 + 상승 Y 속도를 계산한다.
     * 고개를 숙여 발밑의 슬라임을 보면서 밟아도 수평 방향이 0으로 무너지지 않도록 yaw 만 사용한다.
     */
    public static Vector computeLaunchVelocity(float yaw, double forwardSpeed, double upwardSpeed) {
        double safeForward = sanitizeSpeed(forwardSpeed, 0.0);
        double safeUpward = sanitizeSpeed(upwardSpeed, 0.0);
        double yawRad = Math.toRadians(yaw);
        if (!Double.isFinite(yawRad)) {
            return new Vector(0.0, safeUpward, safeForward);
        }
        double dx = -Math.sin(yawRad);
        double dz = Math.cos(yawRad);
        return new Vector(dx * safeForward, safeUpward, dz * safeForward);
    }

    /**
     * 플레이어 히트박스(±0.3) 발밑 또는 발 위치에 슬라임 블록이 있는지 판정한다.
     * 미로드 청크는 건너뛰어 동기 청크 로드를 유발하지 않는다.
     */
    public static boolean isSteppingOnSlimePad(World world, Location to) {
        if (world == null || to == null) return false;
        int bx = to.getBlockX();
        int by = to.getBlockY();
        int bz = to.getBlockZ();
        boolean checkBelow = (to.getY() - by) <= PAD_SURFACE_TOLERANCE;

        if (checkBelow && isSlimeBlockAt(world, bx, by - 1, bz)) {
            return true;
        }

        double px = to.getX();
        double pz = to.getZ();
        int minX = (int) Math.floor(px - PAD_DETECTION_FOOTPRINT);
        int maxX = (int) Math.floor(px + PAD_DETECTION_FOOTPRINT);
        int minZ = (int) Math.floor(pz - PAD_DETECTION_FOOTPRINT);
        int maxZ = (int) Math.floor(pz + PAD_DETECTION_FOOTPRINT);
        if (minX == bx && maxX == bx && minZ == bz && maxZ == bz) {
            return false;
        }

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (x == bx && z == bz) continue;
                if (checkBelow && isSlimeBlockAt(world, x, by - 1, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isSlimeBlockAt(World world, int x, int y, int z) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) return false;
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return false;
        return world.getBlockAt(x, y, z).getType() == Material.SLIME_BLOCK;
    }

    private static double sanitizeSpeed(double value, double fallback) {
        if (!Double.isFinite(value) || value < 0.0) return fallback;
        return value;
    }

    private void playLaunchEffects(Player player, Location to) {
        World world = to.getWorld();
        if (world == null) return;

        world.playSound(to, Sound.ENTITY_SLIME_JUMP, 1.0f, 1.0f);
        world.playSound(to, Sound.ENTITY_SLIME_SQUISH, 0.8f, 1.15f);
        world.playSound(to, Sound.ENTITY_BAT_TAKEOFF, 0.7f, 0.9f);

        Location burstLoc = to.clone().add(0.0, 0.1, 0.0);
        world.spawnParticle(Particle.ITEM_SLIME, burstLoc, 24, 0.35, 0.1, 0.35, 0.08);
        world.spawnParticle(Particle.CLOUD, burstLoc, 14, 0.3, 0.1, 0.3, 0.06);
        world.spawnParticle(Particle.POOF, burstLoc, 8, 0.25, 0.08, 0.25, 0.04);

        if (plugin == null || !plugin.isEnabled()) return;
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            @SuppressWarnings("deprecation")
            public void run() {
                ticks++;
                if (!player.isOnline()
                        || !world.equals(player.getWorld())
                        || player.isFlying()
                        || player.getGameMode() == GameMode.SPECTATOR
                        || ticks > TRAIL_MAX_TICKS) {
                    cancel();
                    return;
                }
                // 발사 직후 1~2틱 동안은 클라이언트 이동 패킷이 아직 도착하지 않아 isOnGround()가 true일 수 있다.
                if (ticks > TRAIL_GROUND_CHECK_DELAY_TICKS && ((Entity) player).isOnGround()) {
                    cancel();
                    return;
                }
                Location trailLoc = player.getLocation().add(0.0, 0.15, 0.0);
                World currentWorld = trailLoc.getWorld();
                if (currentWorld == null) return;
                currentWorld.spawnParticle(Particle.CLOUD, trailLoc, 3, 0.15, 0.08, 0.15, 0.02);
                if ((ticks & 1) == 0) {
                    currentWorld.spawnParticle(Particle.ITEM_SLIME, trailLoc, 2, 0.15, 0.08, 0.15, 0.02);
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }
}
