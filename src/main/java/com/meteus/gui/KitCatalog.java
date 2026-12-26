package com.meteus.gui;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.List;

/**
 * 킷/셜커 에디터 위쪽 카탈로그.
 *
 * <p>영상(2026 08 26 21 31 44) 기준으로 카테고리는 두 페이지에 나뉜다.
 * 1페이지: Weaponry / Utilities / Potions, 2페이지: Miscellaneous.</p>
 */
public final class KitCatalog {

    private KitCatalog() {}

    public static final int PAGES = 2;

    /** 페이지별 카테고리 인덱스. */
    public static int[] categoriesOnPage(int page) {
        return page == 0 ? new int[]{0, 1, 2} : new int[]{3};
    }

    /** 카테고리 표시 이름(사이드바 툴팁). */
    public static String name(int category) {
        return switch (category) {
            case 0 -> "§c✿ 무기/방어구";
            case 1 -> "§6✿ 유틸리티";
            case 2 -> "§d✿ 포션";
            default -> "§f✿ 기타 아이템";
        };
    }

    /** 카테고리 사이드바 아이콘. */
    public static ItemStack icon(int category) {
        return switch (category) {
            case 0 -> ItemStack.of(Material.DIAMOND_SWORD);
            case 1 -> ItemStack.of(Material.ENDER_PEARL);
            case 2 -> potionIcon(Material.SPLASH_POTION, PotionType.LONG_FIRE_RESISTANCE);
            default -> ItemStack.of(Material.NETHER_STAR);
        };
    }

    /** 카테고리별 아이템 목록(영상 순서 그대로). */
    public static List<ItemStack> items(int category) {
        List<ItemStack> list = new ArrayList<>();
        switch (category) {
            case 0 -> { // Weaponry
                // 방어구
                list.add(ench(Material.NETHERITE_HELMET, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.RESPIRATION, 3), e(Enchantment.AQUA_AFFINITY, 1)));
                list.add(ench(Material.NETHERITE_CHESTPLATE, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)));
                list.add(ench(Material.NETHERITE_LEGGINGS, e(Enchantment.BLAST_PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.SWIFT_SNEAK, 3)));
                list.add(ench(Material.NETHERITE_BOOTS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.FEATHER_FALLING, 4), e(Enchantment.DEPTH_STRIDER, 3), e(Enchantment.SOUL_SPEED, 3)));
                list.add(ench(Material.SHIELD, e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)));
                list.add(ItemStack.of(Material.ELYTRA));

                // 무기
                list.add(ench(Material.NETHERITE_SWORD, e(Enchantment.SHARPNESS, 5), e(Enchantment.UNBREAKING, 3), e(Enchantment.SWEEPING_EDGE, 3), e(Enchantment.KNOCKBACK, 1)));
                list.add(ench(Material.NETHERITE_AXE, e(Enchantment.SHARPNESS, 5), e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3)));
                list.add(ench(Material.TRIDENT, e(Enchantment.RIPTIDE, 3), e(Enchantment.IMPALING, 5), e(Enchantment.UNBREAKING, 3)));
                list.add(ench(Material.MACE, e(Enchantment.DENSITY, 5), e(Enchantment.UNBREAKING, 3)));
                list.add(ench(Material.BOW, e(Enchantment.POWER, 5), e(Enchantment.FLAME, 1), e(Enchantment.PUNCH, 2), e(Enchantment.INFINITY, 1), e(Enchantment.UNBREAKING, 3)));
                list.add(chargedSlowFallingCrossbow());

                // 도구 & 투척류
                list.add(ench(Material.NETHERITE_PICKAXE, e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3)));
                list.add(ench(Material.NETHERITE_SHOVEL, e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3)));
                list.add(ench(Material.NETHERITE_SPEAR, e(Enchantment.LUNGE, 3), e(Enchantment.SHARPNESS, 5), e(Enchantment.UNBREAKING, 3)));
                list.add(ItemStack.of(Material.FIREWORK_ROCKET, 64));
                list.add(ItemStack.of(Material.ARROW, 64));
                list.add(ItemStack.of(Material.SPECTRAL_ARROW, 64));
            }
            case 1 -> { // Utilities
                list.add(ItemStack.of(Material.ENDER_PEARL, 16));
                list.add(ItemStack.of(Material.GOLDEN_APPLE, 64));
                list.add(ItemStack.of(Material.ENCHANTED_GOLDEN_APPLE, 64));
                list.add(ItemStack.of(Material.OBSIDIAN, 64));
                list.add(ItemStack.of(Material.END_CRYSTAL, 64));
                list.add(ItemStack.of(Material.RESPAWN_ANCHOR, 64));
                list.add(ItemStack.of(Material.GLOWSTONE, 64));
                list.add(ItemStack.of(Material.TOTEM_OF_UNDYING));
                list.add(ItemStack.of(Material.COBWEB, 64));
                list.add(ItemStack.of(Material.EXPERIENCE_BOTTLE, 64));
                list.add(ItemStack.of(Material.WIND_CHARGE, 64));
            }
            case 2 -> { // Potions
                list.add(splash(PotionType.STRONG_SWIFTNESS));
                list.add(splash(PotionType.STRONG_STRENGTH));
                list.add(splash(PotionType.STRONG_HEALING));
                list.add(splash(PotionType.STRONG_HARMING));
                list.add(splash(PotionType.SLOW_FALLING));
                list.add(splash(PotionType.STRONG_TURTLE_MASTER));
                list.add(splash(PotionType.LONG_FIRE_RESISTANCE));
                list.add(splash(PotionType.STRONG_REGENERATION));
                list.add(drinkPotion(PotionType.STRONG_SWIFTNESS));
                list.add(drinkPotion(PotionType.STRONG_STRENGTH));
                list.add(drinkPotion(PotionType.STRONG_TURTLE_MASTER));
            }
            default -> { // Miscellaneous
                list.add(ItemStack.of(Material.OAK_LOG, 64));
                list.add(ItemStack.of(Material.HONEY_BLOCK, 64));
                list.add(ItemStack.of(Material.BLUE_ICE, 64));
                list.add(ItemStack.of(Material.SPONGE, 64));
                list.add(ItemStack.of(Material.SAND, 64));
                list.add(ItemStack.of(Material.GRAVEL, 64));
                list.add(ItemStack.of(Material.CRAFTING_TABLE));
                list.add(ItemStack.of(Material.ANVIL));
                list.add(ItemStack.of(Material.ENDER_CHEST));
                list.add(ItemStack.of(Material.REDSTONE_BLOCK, 64));
                list.add(ItemStack.of(Material.SHULKER_BOX));
                list.add(ItemStack.of(Material.POINTED_DRIPSTONE));
                list.add(ItemStack.of(Material.SCAFFOLDING, 64));
                list.add(ItemStack.of(Material.END_ROD, 64));
                list.add(ItemStack.of(Material.ARMOR_STAND));
                list.add(ItemStack.of(Material.SHEARS));
            }
        }
        return list;
    }

    private static record Ench(Enchantment ench, int level) {}

    private static Ench e(Enchantment ench, int level) { return new Ench(ench, level); }

    private static ItemStack ench(Material m, Ench... enchants) {
        ItemStack it = ItemStack.of(m);
        it.editMeta(meta -> {
            for (Ench e : enchants) meta.addEnchant(e.ench(), e.level(), true);
        });
        return it;
    }

    private static ItemStack potionIcon(Material material, PotionType type) {
        ItemStack it = ItemStack.of(material);
        it.editMeta(PotionMeta.class, pm -> pm.setBasePotionType(type));
        return it;
    }

    private static ItemStack splash(PotionType type) {
        ItemStack it = ItemStack.of(Material.SPLASH_POTION);
        it.editMeta(PotionMeta.class, pm -> pm.setBasePotionType(type));
        return it;
    }

    private static ItemStack drinkPotion(PotionType type) {
        ItemStack it = ItemStack.of(Material.POTION);
        it.editMeta(PotionMeta.class, pm -> pm.setBasePotionType(type));
        return it;
    }

    private static ItemStack tippedArrow(PotionType type, int amount) {
        ItemStack it = ItemStack.of(Material.TIPPED_ARROW, amount);
        it.editMeta(PotionMeta.class, pm -> pm.setBasePotionType(type));
        return it;
    }

    private static ItemStack chargedSlowFallingCrossbow() {
        ItemStack arrow = tippedArrow(PotionType.SLOW_FALLING, 1);
        ItemStack cb = ench(Material.CROSSBOW,
                e(Enchantment.MULTISHOT, 1), e(Enchantment.QUICK_CHARGE, 3),
                e(Enchantment.UNBREAKING, 3));
        cb.editMeta(CrossbowMeta.class, cm -> {
            cm.addChargedProjectile(arrow);
            cm.addChargedProjectile(arrow);
            cm.addChargedProjectile(arrow);
        });
        return cb;
    }
}
