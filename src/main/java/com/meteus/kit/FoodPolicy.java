package com.meteus.kit;

import org.bukkit.entity.Player;

public final class FoodPolicy {

    private static final int FULL = 20;

    private FoodPolicy() {}

    public static void apply(Player player, Kit kit) {
        apply(player, shouldLock(kit));
    }

    public static void apply(Player player, boolean hungerLocked) {
        player.setFoodLevel(FULL);
        if (hungerLocked) {
            player.setSaturation(0f);
            player.setExhaustion(0f);
        } else {
            player.setSaturation(FULL);
        }
    }

    public static void lock(Player player) {
        player.setFoodLevel(FULL);
        player.setSaturation(0f);
        player.setExhaustion(0f);
    }

    public static boolean shouldLock(Kit kit) {
        if (kit == null) return true;
        return kit.isHungerLocked();
    }
}
