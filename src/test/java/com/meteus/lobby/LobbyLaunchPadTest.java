package com.meteus.lobby;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 하이픽셀 스타일 로비 슬라임 발사대의 방향 벡터, 발밑 판정, 쿨다운, 예외 가드를 검증한다. */
public class LobbyLaunchPadTest {

    public static void main(String[] args) throws Exception {
        LobbyLaunchPadTest test = new LobbyLaunchPadTest();
        Method[] methods = LobbyLaunchPadTest.class.getDeclaredMethods();
        Arrays.sort(methods, Comparator.comparing(Method::getName));
        int passed = 0;
        for (Method method : methods) {
            if (method.getAnnotation(Test.class) == null || method.getParameterCount() != 0) continue;
            System.out.println("Running " + method.getName() + "...");
            try {
                method.invoke(test);
            } catch (java.lang.reflect.InvocationTargetException e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof Exception ex) throw ex;
                if (cause instanceof Error err) throw err;
                throw e;
            }
            passed++;
            System.out.println(method.getName() + " PASSED");
        }
        if (passed < 5) throw new IllegalStateException("launchpad tests did not all run: " + passed);
        System.out.println("LobbyLaunchPadTest: " + passed + " tests PASSED");
    }

    @Test
    public void computeLaunchVelocityFollowsFacingYaw() {
        double fwd = 2.6;
        double up = 1.02;

        // yaw=0: 남쪽(+Z)
        Vector south = LobbyLaunchPad.computeLaunchVelocity(0f, fwd, up);
        assertEquals(0.0, south.getX(), 1.0e-6);
        assertEquals(up, south.getY(), 1.0e-6);
        assertEquals(fwd, south.getZ(), 1.0e-6);

        // yaw=90: 서쪽(-X)
        Vector west = LobbyLaunchPad.computeLaunchVelocity(90f, fwd, up);
        assertEquals(-fwd, west.getX(), 1.0e-6);
        assertEquals(up, west.getY(), 1.0e-6);
        assertEquals(0.0, west.getZ(), 1.0e-6);

        // yaw=180: 북쪽(-Z)
        Vector north = LobbyLaunchPad.computeLaunchVelocity(180f, fwd, up);
        assertEquals(0.0, north.getX(), 1.0e-6);
        assertEquals(up, north.getY(), 1.0e-6);
        assertEquals(-fwd, north.getZ(), 1.0e-6);

        // yaw=-90: 동쪽(+X)
        Vector east = LobbyLaunchPad.computeLaunchVelocity(-90f, fwd, up);
        assertEquals(fwd, east.getX(), 1.0e-6);
        assertEquals(up, east.getY(), 1.0e-6);
        assertEquals(0.0, east.getZ(), 1.0e-6);

        // yaw=45: 남서 대각선(-X, +Z)
        Vector diag = LobbyLaunchPad.computeLaunchVelocity(45f, fwd, up);
        double expected = fwd / Math.sqrt(2.0);
        assertEquals(-expected, diag.getX(), 1.0e-6);
        assertEquals(up, diag.getY(), 1.0e-6);
        assertEquals(expected, diag.getZ(), 1.0e-6);

        // NaN yaw / 음수 속도는 안전하게 정리된다
        Vector sanitized = LobbyLaunchPad.computeLaunchVelocity(Float.NaN, -5.0, Double.NaN);
        assertTrue(Double.isFinite(sanitized.getX()));
        assertTrue(Double.isFinite(sanitized.getY()));
        assertTrue(Double.isFinite(sanitized.getZ()));
        assertEquals(0.0, sanitized.getY(), 1.0e-6);
    }

    @Test
    public void detectsSlimePadFootprintAndAvoidsUnloadedChunks() {
        FakeWorldState worldState = new FakeWorldState();
        // lobby.schem 의 3x3 발사대 위치 (9..11, 100, -86..-84)
        for (int x = 9; x <= 11; x++) {
            for (int z = -86; z <= -84; z++) {
                worldState.setBlock(x, 100, z, Material.SLIME_BLOCK);
            }
        }
        World world = worldState.worldProxy();

        // 정중앙에 서 있을 때
        assertTrue(LobbyLaunchPad.isSteppingOnSlimePad(world, new Location(world, 10.5, 101.0, -85.0)));
        // 슬라임 위 카펫(Y+0.0625) 또는 미세 점프 상태
        assertTrue(LobbyLaunchPad.isSteppingOnSlimePad(world, new Location(world, 10.5, 101.0625, -85.0)));
        // 블록 모서리 걸침: 중심은 x=12 이지만 히트박스(x-0.3 = 11.95 -> 11)가 슬라임에 닿음
        assertTrue(LobbyLaunchPad.isSteppingOnSlimePad(world, new Location(world, 12.25, 101.0, -85.0)));
        // 히트박스 밖 인접 블록
        assertFalse(LobbyLaunchPad.isSteppingOnSlimePad(world, new Location(world, 12.35, 101.0, -85.0)));
        // 옆 0.5칸 높은 반블록 위에서는 오작동하지 않음
        assertFalse(LobbyLaunchPad.isSteppingOnSlimePad(world, new Location(world, 11.5, 101.5, -85.0)));

        // 미로드 청크는 getBlockAt 을 호출하지 않고 false 반환
        worldState.chunkLoaded = false;
        int beforeCalls = worldState.getBlockAtCalls;
        assertFalse(LobbyLaunchPad.isSteppingOnSlimePad(world, new Location(world, 10.5, 101.0, -85.0)));
        assertEquals(beforeCalls, worldState.getBlockAtCalls);
    }

    @Test
    public void launchRespectsDirectionCooldownAndGuards() {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("lobby.launchpad.enabled", true);
        cfg.set("lobby.launchpad.forward-speed", 2.8);
        cfg.set("lobby.launchpad.upward-speed", 1.1);
        cfg.set("lobby.launchpad.cooldown-ms", 5000L);

        AtomicInteger effectCount = new AtomicInteger();
        LobbyLaunchPad pad = new LobbyLaunchPad(pluginProxy(cfg, false), (p, loc) -> effectCount.incrementAndGet());
        assertTrue(pad.isEnabled());
        assertEquals(2.8, pad.forwardSpeed(), 1.0e-9);
        assertEquals(1.1, pad.upwardSpeed(), 1.0e-9);
        assertEquals(5000L, pad.cooldownMs());

        FakeWorldState worldState = new FakeWorldState();
        worldState.setBlock(10, 100, -85, Material.SLIME_BLOCK);
        World world = worldState.worldProxy();

        FakePlayerState playerState = new FakePlayerState(UUID.randomUUID(), world);
        Player player = playerState.playerProxy();
        Location onPadFacingEast = new Location(world, 10.5, 101.0, -84.5, -90f, 35f);

        // 비로비 월드에서는 발사 안 됨
        assertFalse(pad.tryLaunch(player, onPadFacingEast, false, true));
        // 규칙 미동의 플레이어는 발사 안 됨
        assertFalse(pad.tryLaunch(player, onPadFacingEast, true, false));
        // 비행 중에는 발사 안 됨
        playerState.flying = true;
        assertFalse(pad.tryLaunch(player, onPadFacingEast, true, true));
        playerState.flying = false;
        // 관전 모드에서는 발사 안 됨
        playerState.gameMode = GameMode.SPECTATOR;
        assertFalse(pad.tryLaunch(player, onPadFacingEast, true, true));
        playerState.gameMode = GameMode.ADVENTURE;

        // 정상 발사: 동쪽(+X)으로 2.8, 위로 1.1
        playerState.fallDistance = 4.2f;
        assertTrue(pad.tryLaunch(player, onPadFacingEast, true, true));
        assertNotNull(playerState.velocity);
        assertEquals(2.8, playerState.velocity.getX(), 1.0e-6);
        assertEquals(1.1, playerState.velocity.getY(), 1.0e-6);
        assertEquals(0.0, playerState.velocity.getZ(), 1.0e-6);
        assertEquals(0.0f, playerState.fallDistance, 1.0e-6);
        assertEquals(1, effectCount.get());

        // 쿨다운 내 재시도는 차단
        playerState.velocity = null;
        assertFalse(pad.tryLaunch(player, onPadFacingEast, true, true));
        assertEquals(1, effectCount.get());

        // 낙하 보호 1회 소모 검증
        assertTrue(pad.consumeFallProtection(player));
        assertFalse(pad.consumeFallProtection(player));

        // clearPlayer 후 쿨다운 초기화되어 재발사 가능
        pad.clearPlayer(playerState.id);
        assertTrue(pad.tryLaunch(player, onPadFacingEast, true, true));
        assertEquals(2, effectCount.get());
    }

    @Test
    public void disabledLaunchPadDoesNothing() {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("lobby.launchpad.enabled", false);

        AtomicInteger effectCount = new AtomicInteger();
        LobbyLaunchPad pad = new LobbyLaunchPad(pluginProxy(cfg, false), (p, loc) -> effectCount.incrementAndGet());
        assertFalse(pad.isEnabled());

        FakeWorldState worldState = new FakeWorldState();
        worldState.setBlock(10, 100, -85, Material.SLIME_BLOCK);
        World world = worldState.worldProxy();

        FakePlayerState playerState = new FakePlayerState(UUID.randomUUID(), world);
        assertFalse(pad.tryLaunch(
                playerState.playerProxy(),
                new Location(world, 10.5, 101.0, -85.5, 0f, 0f),
                true,
                true));
    }

    @Test
    public void missingConfigUsesHypixelDefaults() {
        LobbyLaunchPad pad = new LobbyLaunchPad(pluginProxy(new YamlConfiguration(), false));
        assertTrue(pad.isEnabled());
        assertEquals(LobbyLaunchPad.DEFAULT_FORWARD_SPEED, pad.forwardSpeed(), 1.0e-9);
        assertEquals(LobbyLaunchPad.DEFAULT_UPWARD_SPEED, pad.upwardSpeed(), 1.0e-9);
        assertEquals(LobbyLaunchPad.DEFAULT_COOLDOWN_MS, pad.cooldownMs());
    }

    private static Plugin pluginProxy(FileConfiguration config, boolean enabled) {
        return (Plugin) Proxy.newProxyInstance(
                LobbyLaunchPadTest.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getConfig" -> config;
                    case "isEnabled" -> enabled;
                    default -> defaultReturn(method.getReturnType());
                });
    }

    private static final class FakeWorldState {
        final Map<Long, Material> blocks = new HashMap<>();
        boolean chunkLoaded = true;
        int getBlockAtCalls = 0;

        void setBlock(int x, int y, int z, Material type) {
            blocks.put(key(x, y, z), type);
        }

        Material getBlock(int x, int y, int z) {
            return blocks.getOrDefault(key(x, y, z), Material.AIR);
        }

        private static long key(int x, int y, int z) {
            return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
        }

        World worldProxy() {
            return (World) Proxy.newProxyInstance(
                    LobbyLaunchPadTest.class.getClassLoader(),
                    new Class<?>[]{World.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getMinHeight" -> -64;
                        case "getMaxHeight" -> 320;
                        case "isChunkLoaded" -> chunkLoaded;
                        case "getBlockAt" -> {
                            getBlockAtCalls++;
                            int x = (int) args[0];
                            int y = (int) args[1];
                            int z = (int) args[2];
                            Material type = getBlock(x, y, z);
                            yield blockProxy(type);
                        }
                        case "equals" -> proxy == args[0];
                        case "hashCode" -> System.identityHashCode(proxy);
                        default -> defaultReturn(method.getReturnType());
                    });
        }

        private static Block blockProxy(Material type) {
            return (Block) Proxy.newProxyInstance(
                    LobbyLaunchPadTest.class.getClassLoader(),
                    new Class<?>[]{Block.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getType" -> type;
                        default -> defaultReturn(method.getReturnType());
                    });
        }
    }

    private static final class FakePlayerState {
        final UUID id;
        final World world;
        GameMode gameMode = GameMode.ADVENTURE;
        boolean flying = false;
        boolean insideVehicle = false;
        float fallDistance = 0f;
        Vector velocity;

        FakePlayerState(UUID id, World world) {
            this.id = id;
            this.world = world;
        }

        Player playerProxy() {
            return (Player) Proxy.newProxyInstance(
                    LobbyLaunchPadTest.class.getClassLoader(),
                    new Class<?>[]{Player.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getUniqueId" -> id;
                        case "getWorld" -> world;
                        case "isFlying" -> flying;
                        case "getGameMode" -> gameMode;
                        case "isInsideVehicle" -> insideVehicle;
                        case "setVelocity" -> {
                            velocity = ((Vector) args[0]).clone();
                            yield null;
                        }
                        case "setFallDistance" -> {
                            fallDistance = (float) args[0];
                            yield null;
                        }
                        case "getFallDistance" -> fallDistance;
                        case "equals" -> proxy == args[0];
                        case "hashCode" -> System.identityHashCode(proxy);
                        default -> defaultReturn(method.getReturnType());
                    });
        }
    }

    private static Object defaultReturn(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0.0;
        return null;
    }
}
