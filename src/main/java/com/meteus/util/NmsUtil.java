package com.meteus.util;

import org.bukkit.entity.Player;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class NmsUtil {

    private static final Logger LOGGER = Logger.getLogger("Meteus-NMS");

    private static MethodHandle getHandleHandle;
    private static volatile MethodHandle fastBlockSetterHandle;
    private static Field attackStrengthTickerField;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            Class<?> craftPlayerClass = Class.forName("org.bukkit.craftbukkit.entity.CraftPlayer");
            Method getHandleMethod = craftPlayerClass.getMethod("getHandle");
            getHandleHandle = lookup.unreflect(getHandleMethod);

            // attackStrengthTicker는 1.21 Mojmap에서 LivingEntity에 선언됨 (Player 아님).
            // 상위 클래스 체인을 타고 탐색해야 버전에 관계없이 찾는다.
            Class<?> nmsPlayerClass = Class.forName("net.minecraft.world.entity.player.Player");
            for (Class<?> c = nmsPlayerClass; c != null; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getName().equals("attackStrengthTicker") && f.getType() == int.class) {
                        f.setAccessible(true);
                        attackStrengthTickerField = f;
                        break;
                    }
                }
                if (attackStrengthTickerField != null) break;
            }
            if (attackStrengthTickerField == null) {
                LOGGER.log(Level.WARNING, "attackStrengthTicker not found — attack cooldown preservation disabled.");
            }
        } catch (Throwable t) {
            LOGGER.log(Level.WARNING, "Failed to initialize NMS player handles: " + t.getMessage());
        }
    }

    static {
        try {
            Class<?> bridge = Class.forName("io.papermc.paper.util.MeperFastBlockAccess");
            Method setter = bridge.getMethod("setBlockTypeFast",
                    org.bukkit.World.class, int.class, int.class, int.class, org.bukkit.Material.class);
            fastBlockSetterHandle = MethodHandles.publicLookup().unreflect(setter);
        } catch (Throwable ignored) {
            // Vanilla Paper and other forks use the normal Bukkit Block API fallback.
        }
    }

    private NmsUtil() {}

    /**
     * Uses MEPER's no-physics block setter without allocating a CraftBlock per coordinate.
     * Returns {@code -1} when the MEPER bridge is unavailable so callers can use Bukkit normally.
     */
    public static int setBlockTypeFast(org.bukkit.World world, int x, int y, int z, org.bukkit.Material material) {
        MethodHandle setter = fastBlockSetterHandle;
        if (setter == null) return -1;
        try {
            return (int) setter.invokeExact(world, x, y, z, material);
        } catch (Throwable t) {
            fastBlockSetterHandle = null;
            LOGGER.log(Level.WARNING, "MEPER block bridge failed; falling back to Bukkit Block API.", t);
            return -1;
        }
    }

    /**
     * Paper의 GlobalConfiguration에서 속성스왑과 방패스턴에 필요한 설정을 런타임에 적용합니다.
     * - updateEquipmentOnPlayerActions = false (속성스왑 허용)
     * - skipVanillaDamageTickWhenShieldBlocked = true (방패 방어 시 무적 틱 스킵, 켜 둔다)
     */
    public static void applyPaperCombatSettings() {
        try {
            Class<?> configClass = Class.forName("io.papermc.paper.configuration.GlobalConfiguration");
            Method getMethod = configClass.getMethod("get");
            Object config = getMethod.invoke(null);
            if (config == null) return;

            Field unsupportedField = configClass.getField("unsupportedSettings");
            Object unsupported = unsupportedField.get(config);
            if (unsupported == null) return;

            Class<?> unsupportedClass = unsupported.getClass();
            try {
                Field updateEquipField = unsupportedClass.getField("updateEquipmentOnPlayerActions");
                updateEquipField.setBoolean(unsupported, false);
                LOGGER.info("Successfully set updateEquipmentOnPlayerActions = false (Attribute Swapping Enabled)");
            } catch (NoSuchFieldException e) {
                // Ignore if not present in this build
            }

            try {
                Field skipDamageTickField = unsupportedClass.getField("skipVanillaDamageTickWhenShieldBlocked");
                skipDamageTickField.setBoolean(unsupported, true);
                LOGGER.info("Successfully set skipVanillaDamageTickWhenShieldBlocked = true (Shield Stun Optimization)");
            } catch (NoSuchFieldException e) {
                // Ignore if not present in this build
            }
        } catch (Throwable t) {
            LOGGER.log(Level.INFO, "Could not apply Paper combat settings via reflection: " + t.getMessage());
        }
    }

    /**
     * 플레이어의 공격 쿨다운(게이지)을 즉시 100% 완충시킵니다.
     * 방패 파괴 직후 바로 공격할 수 있게 하거나 속성 스왑 시 사용.
     *
     * <p><b>반드시 메인 스레드에서 호출.</b> NMS 엔티티 직접 쓰기이므로
     * 비동기 호출 시 데이터 레이스가 발생한다.
     */
    public static void setAttackCooldownFull(Player player) {
        setAttackStrengthTicker(player, 100);
    }

    /** 스왑 전 실제 경과 틱을 보존한다. 쿨다운 비율 * 20은 무기별 공격 속도를 무시한다. */
    public static int getAttackStrengthTicker(Player player) {
        if (player == null || !player.isOnline()) return 0;
        try {
            if (getHandleHandle != null && attackStrengthTickerField != null) {
                return Math.max(0, attackStrengthTickerField.getInt(getHandleHandle.invoke(player)));
            }
        } catch (Throwable ignored) {}
        // Paper getAttackCooldown() includes a half-tick interpolation offset.
        return Math.max(0, Math.round(player.getAttackCooldown() * player.getCooldownPeriod() - 0.5f));
    }

    /**
     * 플레이어의 attackStrengthTicker 값을 설정합니다.
     *
     * <p><b>반드시 메인 스레드에서 호출.</b>
     */
    public static void setAttackStrengthTicker(Player player, int ticker) {
        if (player == null || !player.isOnline()) return;
        try {
            if (getHandleHandle != null && attackStrengthTickerField != null) {
                Object nmsPlayer = getHandleHandle.invoke(player);
                if (nmsPlayer != null) {
                    attackStrengthTickerField.setInt(nmsPlayer, ticker);
                }
            }
        } catch (Throwable ignored) {}
    }
}
