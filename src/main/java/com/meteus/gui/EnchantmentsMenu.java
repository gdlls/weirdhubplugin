package com.meteus.gui;

import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 마법 부여 편집 화면.
 *
 * <p>영상 84~95초: 5행 화면에 인챈트 아이콘을 배치하고, 마지막 행의
 * 39번은 Reset(그라인드스톤), 41번은 Back(배리어)이다.</p>
 */
public final class EnchantmentsMenu extends Menu {

    @Override
    public boolean hideItemStats() { return false; }

    public record EnchInfo(Enchantment ench, String koreanName, Material icon, int maxLevel, Set<Enchantment> conflicts) {}

    private final GuiServices g;
    private final Player player;
    private final ItemStack targetItem;
    private final Consumer<ItemStack> onSave;
    private final Runnable onBack;
    private final ItemStack[] savedStorage = new ItemStack[36];
    private boolean navigating;
    private boolean saved;
    private boolean storageRestored;
    private final List<EnchInfo> applicableEnchants = new ArrayList<>();

    /** 아이콘은 2행(10~16, 19~25)에 7개씩 배치한다. */
    private static final int GRID_FIRST_ROW = 1;
    private static final int GRID_FIRST_COL = 1;
    private static final int GRID_COLS = 7;
    private static final int GRID_ROWS = 2;

    private static final int RESET_SLOT = 39;
    private static final int BACK_SLOT = 41;

    public EnchantmentsMenu(GuiServices g, Player player, ItemStack targetItem, Consumer<ItemStack> onSave, Runnable onBack) {
        this.g = g;
        this.player = player;
        this.targetItem = targetItem != null ? targetItem.clone() : ItemStack.of(Material.AIR);
        this.onSave = onSave;
        this.onBack = onBack;
        this.inventory = Bukkit.createInventory(this, 45, Text.auto("§d✿ 마법 부여"));

        initApplicableEnchants();
        orderForVideo();
        saveAndClearStorage();
        build();
    }

    private void initApplicableEnchants() {
        applicableEnchants.clear();
        Material mat = targetItem.getType();
        String name = mat.name();

        if (name.endsWith("_HELMET") || mat == Material.TURTLE_HELMET) {
            applicableEnchants.add(new EnchInfo(Enchantment.PROTECTION, "보호", Material.DIAMOND_CHESTPLATE, 4, Set.of(Enchantment.FIRE_PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.RESPIRATION, "호흡", Material.GLASS_BOTTLE, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.AQUA_AFFINITY, "친수성", Material.LAPIS_LAZULI, 1, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.FIRE_PROTECTION, "화염으로부터 보호", Material.BLAZE_POWDER, 4, Set.of(Enchantment.PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.PROJECTILE_PROTECTION, "발사체로부터 보호", Material.ARROW, 4, Set.of(Enchantment.PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.BLAST_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.BLAST_PROTECTION, "폭발로부터 보호", Material.TNT, 4, Set.of(Enchantment.PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.THORNS, "가시", Material.CACTUS, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        } else if (name.endsWith("_CHESTPLATE")) {
            applicableEnchants.add(new EnchInfo(Enchantment.PROTECTION, "보호", Material.DIAMOND_CHESTPLATE, 4, Set.of(Enchantment.FIRE_PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.FIRE_PROTECTION, "화염으로부터 보호", Material.BLAZE_POWDER, 4, Set.of(Enchantment.PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.PROJECTILE_PROTECTION, "발사체로부터 보호", Material.ARROW, 4, Set.of(Enchantment.PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.BLAST_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.BLAST_PROTECTION, "폭발로부터 보호", Material.TNT, 4, Set.of(Enchantment.PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.THORNS, "가시", Material.CACTUS, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        } else if (name.endsWith("_LEGGINGS")) {
            applicableEnchants.add(new EnchInfo(Enchantment.PROTECTION, "보호", Material.DIAMOND_CHESTPLATE, 4, Set.of(Enchantment.FIRE_PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.FIRE_PROTECTION, "화염으로부터 보호", Material.BLAZE_POWDER, 4, Set.of(Enchantment.PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.PROJECTILE_PROTECTION, "발사체로부터 보호", Material.ARROW, 4, Set.of(Enchantment.PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.BLAST_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.BLAST_PROTECTION, "폭발로부터 보호", Material.TNT, 4, Set.of(Enchantment.PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.THORNS, "가시", Material.CACTUS, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.SWIFT_SNEAK, "신속한 잠행", Material.ECHO_SHARD, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        } else if (name.endsWith("_BOOTS")) {
            applicableEnchants.add(new EnchInfo(Enchantment.PROTECTION, "보호", Material.DIAMOND_CHESTPLATE, 4, Set.of(Enchantment.FIRE_PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.FEATHER_FALLING, "가벼운 착지", Material.FEATHER, 4, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.DEPTH_STRIDER, "물갈퀴", Material.PUFFERFISH, 3, Set.of(Enchantment.FROST_WALKER)));
            applicableEnchants.add(new EnchInfo(Enchantment.FROST_WALKER, "차가운 걸음", Material.ICE, 2, Set.of(Enchantment.DEPTH_STRIDER)));
            applicableEnchants.add(new EnchInfo(Enchantment.SOUL_SPEED, "영혼 가속", Material.SOUL_SAND, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.FIRE_PROTECTION, "화염으로부터 보호", Material.BLAZE_POWDER, 4, Set.of(Enchantment.PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.PROJECTILE_PROTECTION, "발사체로부터 보호", Material.ARROW, 4, Set.of(Enchantment.PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.BLAST_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.BLAST_PROTECTION, "폭발로부터 보호", Material.TNT, 4, Set.of(Enchantment.PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.PROJECTILE_PROTECTION)));
            applicableEnchants.add(new EnchInfo(Enchantment.THORNS, "가시", Material.CACTUS, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        } else if (mat == Material.ELYTRA || mat == Material.SHIELD) {
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.VANISHING_CURSE, "소실 저주", Material.ENDER_EYE, 1, Set.of()));
        } else if (name.endsWith("_SWORD")) {
            applicableEnchants.add(new EnchInfo(Enchantment.SHARPNESS, "날카로움", Material.QUARTZ, 5, Set.of(Enchantment.SMITE, Enchantment.BANE_OF_ARTHROPODS)));
            applicableEnchants.add(new EnchInfo(Enchantment.SMITE, "강타", Material.ROTTEN_FLESH, 5, Set.of(Enchantment.SHARPNESS, Enchantment.BANE_OF_ARTHROPODS)));
            applicableEnchants.add(new EnchInfo(Enchantment.BANE_OF_ARTHROPODS, "살충", Material.SPIDER_EYE, 5, Set.of(Enchantment.SHARPNESS, Enchantment.SMITE)));
            applicableEnchants.add(new EnchInfo(Enchantment.SWEEPING_EDGE, "휩쓸기", Material.IRON_SWORD, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.KNOCKBACK, "밀치기", Material.SLIME_BALL, 2, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.FIRE_ASPECT, "발화", Material.FIRE_CHARGE, 2, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.LOOTING, "약탈", Material.GOLD_INGOT, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        } else if (name.endsWith("_AXE")) {
            applicableEnchants.add(new EnchInfo(Enchantment.SHARPNESS, "날카로움", Material.QUARTZ, 5, Set.of(Enchantment.SMITE, Enchantment.BANE_OF_ARTHROPODS)));
            applicableEnchants.add(new EnchInfo(Enchantment.SMITE, "강타", Material.ROTTEN_FLESH, 5, Set.of(Enchantment.SHARPNESS, Enchantment.BANE_OF_ARTHROPODS)));
            applicableEnchants.add(new EnchInfo(Enchantment.BANE_OF_ARTHROPODS, "살충", Material.SPIDER_EYE, 5, Set.of(Enchantment.SHARPNESS, Enchantment.SMITE)));
            applicableEnchants.add(new EnchInfo(Enchantment.EFFICIENCY, "효율", Material.REDSTONE, 5, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.SILK_TOUCH, "섬세한 손길", Material.STRING, 1, Set.of(Enchantment.FORTUNE)));
            applicableEnchants.add(new EnchInfo(Enchantment.FORTUNE, "행운", Material.EMERALD, 3, Set.of(Enchantment.SILK_TOUCH)));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        } else if (mat == Material.MACE) {
            applicableEnchants.add(new EnchInfo(Enchantment.DENSITY, "육중", Material.IRON_INGOT, 5, Set.of(Enchantment.BREACH, Enchantment.SMITE, Enchantment.BANE_OF_ARTHROPODS)));
            applicableEnchants.add(new EnchInfo(Enchantment.BREACH, "방어구 관통", Material.FLINT, 4, Set.of(Enchantment.DENSITY, Enchantment.SMITE, Enchantment.BANE_OF_ARTHROPODS)));
            applicableEnchants.add(new EnchInfo(Enchantment.WIND_BURST, "바람 돌진", Material.WIND_CHARGE, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.SMITE, "강타", Material.ROTTEN_FLESH, 5, Set.of(Enchantment.DENSITY, Enchantment.BREACH, Enchantment.BANE_OF_ARTHROPODS)));
            applicableEnchants.add(new EnchInfo(Enchantment.BANE_OF_ARTHROPODS, "살충", Material.SPIDER_EYE, 5, Set.of(Enchantment.DENSITY, Enchantment.BREACH, Enchantment.SMITE)));
            applicableEnchants.add(new EnchInfo(Enchantment.FIRE_ASPECT, "발화", Material.FIRE_CHARGE, 2, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        } else if (mat == Material.TRIDENT) {
            applicableEnchants.add(new EnchInfo(Enchantment.IMPALING, "찌르기", Material.PRISMARINE_SHARD, 5, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.RIPTIDE, "급류", Material.WATER_BUCKET, 3, Set.of(Enchantment.LOYALTY, Enchantment.CHANNELING)));
            applicableEnchants.add(new EnchInfo(Enchantment.LOYALTY, "충성", Material.LEAD, 3, Set.of(Enchantment.RIPTIDE)));
            applicableEnchants.add(new EnchInfo(Enchantment.CHANNELING, "집뢰", Material.LIGHTNING_ROD, 1, Set.of(Enchantment.RIPTIDE)));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        } else if (mat == Material.BOW) {
            applicableEnchants.add(new EnchInfo(Enchantment.POWER, "힘", Material.FLINT, 5, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.PUNCH, "밀어내기", Material.GLISTERING_MELON_SLICE, 2, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.FLAME, "화염", Material.MAGMA_CREAM, 1, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.INFINITY, "무한", Material.ARROW, 1, Set.of(Enchantment.MENDING)));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of(Enchantment.INFINITY)));
        } else if (mat == Material.CROSSBOW) {
            applicableEnchants.add(new EnchInfo(Enchantment.QUICK_CHARGE, "빠른 장전", Material.SUGAR, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MULTISHOT, "다중 발사", Material.ARROW, 1, Set.of(Enchantment.PIERCING)));
            applicableEnchants.add(new EnchInfo(Enchantment.PIERCING, "관통", Material.SPECTRAL_ARROW, 4, Set.of(Enchantment.MULTISHOT)));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        } else if (name.endsWith("_SPEAR")) {
            applicableEnchants.add(new EnchInfo(Enchantment.SHARPNESS, "날카로움", Material.QUARTZ, 5, Set.of(Enchantment.SMITE, Enchantment.BANE_OF_ARTHROPODS)));
            applicableEnchants.add(new EnchInfo(Enchantment.SMITE, "강타", Material.ROTTEN_FLESH, 5, Set.of(Enchantment.SHARPNESS, Enchantment.BANE_OF_ARTHROPODS)));
            applicableEnchants.add(new EnchInfo(Enchantment.BANE_OF_ARTHROPODS, "살충", Material.SPIDER_EYE, 5, Set.of(Enchantment.SHARPNESS, Enchantment.SMITE)));
            applicableEnchants.add(new EnchInfo(Enchantment.KNOCKBACK, "밀치기", Material.SLIME_BALL, 2, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.FIRE_ASPECT, "발화", Material.FIRE_CHARGE, 2, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.LOOTING, "약탈", Material.GOLD_INGOT, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.LUNGE, "돌진", Material.GOLDEN_SPEAR, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        } else if (name.endsWith("_PICKAXE") || name.endsWith("_SHOVEL") || name.endsWith("_HOE")) {
            applicableEnchants.add(new EnchInfo(Enchantment.EFFICIENCY, "효율", Material.REDSTONE, 5, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.SILK_TOUCH, "섬세한 손길", Material.STRING, 1, Set.of(Enchantment.FORTUNE)));
            applicableEnchants.add(new EnchInfo(Enchantment.FORTUNE, "행운", Material.EMERALD, 3, Set.of(Enchantment.SILK_TOUCH)));
            applicableEnchants.add(new EnchInfo(Enchantment.UNBREAKING, "내구성", Material.OBSIDIAN, 3, Set.of()));
            applicableEnchants.add(new EnchInfo(Enchantment.MENDING, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of()));
        }
    }

    private void saveAndClearStorage() {
        for (int i = 0; i < savedStorage.length; i++) {
            ItemStack item = player.getInventory().getItem(i);
            savedStorage[i] = item == null ? null : item.clone();
            player.getInventory().setItem(i, null);
        }
        KitEditorMenu.showOriginalHotbar(player);
    }

    private void restoreStorage() {
        if (storageRestored) return;
        storageRestored = true;
        for (int i = 0; i < savedStorage.length; i++) player.getInventory().setItem(i, savedStorage[i]);
    }

    private void orderForVideo() {
        Material mat = targetItem.getType();
        String name = mat.name();
        List<Enchantment> order;
        if (name.endsWith("_HELMET")) {
            order = List.of(Enchantment.PROTECTION, Enchantment.VANISHING_CURSE, Enchantment.FIRE_PROTECTION,
                    Enchantment.BINDING_CURSE, Enchantment.PROJECTILE_PROTECTION, Enchantment.AQUA_AFFINITY,
                    Enchantment.BLAST_PROTECTION, Enchantment.MENDING, Enchantment.RESPIRATION,
                    Enchantment.THORNS, Enchantment.UNBREAKING);
        } else if (name.endsWith("_SWORD")) {
            order = List.of(Enchantment.KNOCKBACK, Enchantment.VANISHING_CURSE, Enchantment.BANE_OF_ARTHROPODS,
                    Enchantment.LOOTING, Enchantment.SMITE, Enchantment.MENDING, Enchantment.FIRE_ASPECT,
                    Enchantment.SWEEPING_EDGE, Enchantment.SHARPNESS, Enchantment.UNBREAKING);
        } else if (name.endsWith("_SPEAR")) {
            order = List.of(Enchantment.KNOCKBACK, Enchantment.VANISHING_CURSE, Enchantment.BANE_OF_ARTHROPODS,
                    Enchantment.LOOTING, Enchantment.SMITE, Enchantment.LUNGE, Enchantment.MENDING,
                    Enchantment.FIRE_ASPECT, Enchantment.SHARPNESS, Enchantment.UNBREAKING);
        } else if (mat == Material.MACE) {
            order = List.of(Enchantment.DENSITY, Enchantment.BREACH, Enchantment.VANISHING_CURSE,
                    Enchantment.BANE_OF_ARTHROPODS, Enchantment.WIND_BURST, Enchantment.SMITE,
                    Enchantment.MENDING, Enchantment.FIRE_ASPECT, Enchantment.UNBREAKING);
        } else if (mat == Material.TRIDENT) {
            order = List.of(Enchantment.IMPALING, Enchantment.LOYALTY, Enchantment.VANISHING_CURSE,
                    Enchantment.CHANNELING, Enchantment.RIPTIDE, Enchantment.MENDING, Enchantment.UNBREAKING);
        } else if (mat == Material.BOW) {
            order = List.of(Enchantment.POWER, Enchantment.FLAME, Enchantment.VANISHING_CURSE,
                    Enchantment.INFINITY, Enchantment.MENDING, Enchantment.PUNCH, Enchantment.UNBREAKING);
        } else if (mat == Material.SHIELD || mat == Material.ELYTRA) {
            order = List.of(Enchantment.VANISHING_CURSE, Enchantment.MENDING, Enchantment.UNBREAKING);
        } else if (name.endsWith("_PICKAXE") || name.endsWith("_SHOVEL") || name.endsWith("_HOE")) {
            order = List.of(Enchantment.SILK_TOUCH, Enchantment.VANISHING_CURSE, Enchantment.MENDING,
                    Enchantment.EFFICIENCY, Enchantment.FORTUNE, Enchantment.UNBREAKING);
        } else if (name.endsWith("_AXE")) {
            order = List.of(Enchantment.SILK_TOUCH, Enchantment.VANISHING_CURSE, Enchantment.BANE_OF_ARTHROPODS,
                    Enchantment.SMITE, Enchantment.MENDING, Enchantment.SHARPNESS, Enchantment.EFFICIENCY,
                    Enchantment.FORTUNE, Enchantment.UNBREAKING);
        } else if (name.endsWith("_CHESTPLATE") || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS")) {
            order = new ArrayList<>();
            for (EnchInfo info : applicableEnchants) order.add(info.ench());
            order.add(1, Enchantment.VANISHING_CURSE);
            order.add(2, Enchantment.BINDING_CURSE);
        } else if (mat == Material.CROSSBOW) {
            order = List.of(Enchantment.QUICK_CHARGE, Enchantment.VANISHING_CURSE, Enchantment.MULTISHOT,
                    Enchantment.PIERCING, Enchantment.MENDING, Enchantment.UNBREAKING);
        } else {
            return;
        }
        List<EnchInfo> existing = new ArrayList<>(applicableEnchants);
        applicableEnchants.clear();
        for (Enchantment enchantment : order) {
            EnchInfo original = existing.stream().filter(info -> info.ench().equals(enchantment)).findFirst().orElse(null);
            applicableEnchants.add(videoInfo(enchantment, original));
        }
    }

    private EnchInfo videoInfo(Enchantment enchantment, EnchInfo original) {
        if (enchantment.equals(Enchantment.VANISHING_CURSE)) return new EnchInfo(enchantment, "소실 저주", Material.ENDER_EYE, 1, Set.of());
        if (enchantment.equals(Enchantment.BINDING_CURSE)) return new EnchInfo(enchantment, "귀속 저주", Material.IRON_BARS, 1, Set.of());
        if (enchantment.equals(Enchantment.LUNGE)) return new EnchInfo(enchantment, "돌진", Material.GOLDEN_SPEAR, 3, Set.of());
        if (original == null) {
            // The spear shares its weapon enchantments with swords.
            if (enchantment.equals(Enchantment.KNOCKBACK)) return new EnchInfo(enchantment, "밀치기", Material.STICK, 2, Set.of());
            if (enchantment.equals(Enchantment.LOOTING)) return new EnchInfo(enchantment, "약탈", Material.GOLD_INGOT, 3, Set.of());
            if (enchantment.equals(Enchantment.FIRE_ASPECT)) return new EnchInfo(enchantment, "발화", Material.FLINT_AND_STEEL, 2, Set.of());
            if (enchantment.equals(Enchantment.SHARPNESS)) return new EnchInfo(enchantment, "날카로움", Material.IRON_SWORD, 5, Set.of(Enchantment.SMITE, Enchantment.BANE_OF_ARTHROPODS));
            if (enchantment.equals(Enchantment.SMITE)) return new EnchInfo(enchantment, "강타", Material.ROTTEN_FLESH, 5, Set.of(Enchantment.SHARPNESS, Enchantment.BANE_OF_ARTHROPODS));
            if (enchantment.equals(Enchantment.BANE_OF_ARTHROPODS)) return new EnchInfo(enchantment, "살충", Material.SPIDER_EYE, 5, Set.of(Enchantment.SHARPNESS, Enchantment.SMITE));
            if (enchantment.equals(Enchantment.MENDING)) return new EnchInfo(enchantment, "수선", Material.EXPERIENCE_BOTTLE, 1, Set.of());
            if (enchantment.equals(Enchantment.UNBREAKING)) return new EnchInfo(enchantment, "내구성", Material.OBSIDIAN, 3, Set.of());
            throw new IllegalStateException("Missing enchantment: " + enchantment);
        }
        Material icon = original.icon();
        if (enchantment.equals(Enchantment.PROTECTION)) icon = Material.IRON_CHESTPLATE;
        else if (enchantment.equals(Enchantment.AQUA_AFFINITY)) icon = Material.FIRE_CORAL;
        else if (enchantment.equals(Enchantment.RESPIRATION)) icon = Material.LAPIS_LAZULI;
        else if (enchantment.equals(Enchantment.KNOCKBACK)) icon = Material.STICK;
        else if (enchantment.equals(Enchantment.SWEEPING_EDGE)) icon = Material.SHEARS;
        else if (enchantment.equals(Enchantment.SHARPNESS)) icon = Material.IRON_SWORD;
        else if (enchantment.equals(Enchantment.FIRE_ASPECT)) icon = Material.FLINT_AND_STEEL;
        else if (enchantment.equals(Enchantment.EFFICIENCY)) icon = Material.IRON_PICKAXE;
        else if (enchantment.equals(Enchantment.FORTUNE)) icon = Material.DIAMOND;
        else if (enchantment.equals(Enchantment.BREACH)) icon = Material.IRON_AXE;
        else if (enchantment.equals(Enchantment.LOYALTY)) icon = Material.ENDER_PEARL;
        else if (enchantment.equals(Enchantment.CHANNELING)) icon = Material.LIGHTNING_ROD;
        else if (enchantment.equals(Enchantment.POWER)) icon = Material.ARROW;
        else if (enchantment.equals(Enchantment.FLAME)) icon = Material.BLAZE_POWDER;
        else if (enchantment.equals(Enchantment.INFINITY)) icon = Material.BOW;
        else if (enchantment.equals(Enchantment.LUNGE)) icon = Material.GOLDEN_SPEAR;
        else if (enchantment.equals(Enchantment.PUNCH)) icon = Material.GLISTERING_MELON_SLICE;
        return new EnchInfo(enchantment, original.koreanName(), icon, original.maxLevel(), original.conflicts());
    }

    private void build() {
        inventory.clear();

        // 아이콘 2행 배치 (회색 유리판 채움 없음 — 영상 스타일)
        for (int i = 0; i < applicableEnchants.size() && i < GRID_COLS * GRID_ROWS; i++) {
            inventory.setItem(slotForIndex(i), createEnchButton(applicableEnchants.get(i)));
        }

        // Reset
        ItemStack reset = ItemStack.of(Material.GRINDSTONE);
        reset.editMeta(meta -> meta.displayName(Text.item("§a⟳ §e초기화")));
        inventory.setItem(RESET_SLOT, reset);

        // Back
        ItemStack back = ItemStack.of(Material.BARRIER);
        back.editMeta(meta -> {
            meta.displayName(Text.item("§c◀ 뒤로가기"));
        });
        inventory.setItem(BACK_SLOT, back);
    }

    /** 0-based 순번 -> GUI 슬롯(2행 x 7열, 10~16 / 19~25). */
    private static int slotForIndex(int index) {
        int row = index / GRID_COLS;
        int col = index % GRID_COLS;
        return (GRID_FIRST_ROW + row) * 9 + GRID_FIRST_COL + col;
    }

    private int indexForSlot(int slot) {
        for (int i = 0; i < GRID_COLS * GRID_ROWS; i++) {
            if (slotForIndex(i) == slot) return i;
        }
        return -1;
    }

    private ItemStack createEnchButton(EnchInfo info) {
        ItemStack item = ItemStack.of(info.icon());
        int currentLevel = targetItem.getEnchantmentLevel(info.ench());

        item.editMeta(meta -> {
            meta.displayName(Text.item("§6" + info.koreanName()));
            List<Component> lore = new ArrayList<>();
            lore.add(Text.item("§7Level: " + (currentLevel > 0 ? "§a" : "§c") + currentLevel + "§7/" + info.maxLevel()));
            for (EnchInfo other : applicableEnchants) {
                if (info.conflicts().contains(other.ench()) && targetItem.getEnchantmentLevel(other.ench()) > 0) {
                    lore.add(Text.item(" "));
                    lore.add(Text.item("§cConflicts with " + other.koreanName() + "!"));
                    break;
                }
            }
            lore.add(Text.item(" "));
            lore.add(Text.item("§7▲ Click to cycle level"));
            meta.lore(lore);
            if (currentLevel > 0) meta.setEnchantmentGlintOverride(true);
        });
        return item;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;

        int raw = event.getRawSlot();
        if (raw == BACK_SLOT) {
            navigating = true;
            restoreStorage();
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1f);
            saveTarget();
            if (onBack != null) onBack.run();
            return;
        }

        if (raw == RESET_SLOT) {
            // 그라인드스톤은 적용 가능 목록에 없는 인챈트까지 전부 제거한다.
            for (Enchantment ench : new java.util.HashSet<>(targetItem.getEnchantments().keySet())) {
                targetItem.removeEnchantment(ench);
            }
            player.playSound(player.getLocation(), Sound.BLOCK_GRINDSTONE_USE, 1f, 1f);
            build();
            return;
        }

        int index = indexForSlot(raw);
        if (index >= 0 && index < applicableEnchants.size()) {
            EnchInfo info = applicableEnchants.get(index);
            int current = targetItem.getEnchantmentLevel(info.ench());
            int next = (current + 1) > info.maxLevel() ? 0 : current + 1;

            if (next > 0) {
                // 영상은 충돌을 경고한다. 충돌 중인 인챈트를 자동으로 지우지 않는다.
                if (info.conflicts().stream().anyMatch(conf -> targetItem.getEnchantmentLevel(conf) > 0)) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.5f, 1f);
                    return;
                }
                targetItem.addUnsafeEnchantment(info.ench(), next);
                player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.8f, 1.2f);
            } else {
                targetItem.removeEnchantment(info.ench());
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 0.8f);
            }
            build();
        }
    }

    private void saveTarget() {
        if (onSave != null) onSave.accept(targetItem);
        saved = true;
    }

    public void finishOnQuit() {
        navigating = true;
        restoreStorage();
        if (!saved) saveTarget();
        if (onBack != null) onBack.run();
        KitEditorMenu.closeIfStillHere(player, this);
    }

    @Override
    public void onClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (navigating) return;
        restoreStorage();
        // ESC로 닫혀도 부모 에디터로 돌아가 편집 상태를 유지한다.
        saveTarget();
        KitEditorMenu.scheduleParent(player, g.plugin(), onBack);
    }
}
