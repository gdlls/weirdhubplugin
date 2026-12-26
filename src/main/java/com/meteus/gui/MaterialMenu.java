package com.meteus.gui;

import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class MaterialMenu extends Menu {

    @Override
    public boolean hideItemStats() { return false; }

    private final GuiServices g;
    private final Player player;
    private final ItemStack targetItem;
    private final Consumer<ItemStack> onSave;
    private final Runnable onBack;
    private final ItemStack[] savedStorage = new ItemStack[36];
    private boolean navigating;
    private boolean storageRestored;
    private final List<Material> availableMaterials = new ArrayList<>();

    public MaterialMenu(GuiServices g, Player player, ItemStack targetItem, Consumer<ItemStack> onSave, Runnable onBack) {
        this.g = g;
        this.player = player;
        this.targetItem = targetItem != null ? targetItem.clone() : ItemStack.of(Material.AIR);
        this.onSave = onSave;
        this.onBack = onBack;
        this.inventory = Bukkit.createInventory(this, 27, Text.auto("§d✿ 재질 변경"));

        for (int i = 0; i < savedStorage.length; i++) {
            ItemStack item = player.getInventory().getItem(i);
            savedStorage[i] = item == null ? null : item.clone();
            player.getInventory().setItem(i, null);
        }
        KitEditorMenu.showOriginalHotbar(player);
        initMaterials();
        build();
    }

    private void initMaterials() {
        availableMaterials.clear();
        Material mat = targetItem.getType();
        String name = mat.name();

        if (name.endsWith("_HELMET") || mat == Material.TURTLE_HELMET) {
            // 영상 101~103초: 투구는 다른 재질과 달리 마지막에 거북 등딱지도 있다.
            availableMaterials.addAll(List.of(
                    Material.LEATHER_HELMET, Material.CHAINMAIL_HELMET, Material.GOLDEN_HELMET,
                    Material.IRON_HELMET, Material.DIAMOND_HELMET, Material.NETHERITE_HELMET,
                    Material.TURTLE_HELMET
            ));
        } else if (name.endsWith("_CHESTPLATE")) {
            availableMaterials.addAll(List.of(
                    Material.LEATHER_CHESTPLATE, Material.CHAINMAIL_CHESTPLATE, Material.GOLDEN_CHESTPLATE,
                    Material.IRON_CHESTPLATE, Material.DIAMOND_CHESTPLATE, Material.NETHERITE_CHESTPLATE
            ));
        } else if (name.endsWith("_LEGGINGS")) {
            availableMaterials.addAll(List.of(
                    Material.LEATHER_LEGGINGS, Material.CHAINMAIL_LEGGINGS, Material.GOLDEN_LEGGINGS,
                    Material.IRON_LEGGINGS, Material.DIAMOND_LEGGINGS, Material.NETHERITE_LEGGINGS
            ));
        } else if (name.endsWith("_BOOTS")) {
            availableMaterials.addAll(List.of(
                    Material.LEATHER_BOOTS, Material.CHAINMAIL_BOOTS, Material.GOLDEN_BOOTS,
                    Material.IRON_BOOTS, Material.DIAMOND_BOOTS, Material.NETHERITE_BOOTS
            ));
        } else if (name.endsWith("_SWORD")) {
            availableMaterials.addAll(List.of(
                    Material.WOODEN_SWORD, Material.STONE_SWORD, Material.GOLDEN_SWORD,
                    Material.IRON_SWORD, Material.DIAMOND_SWORD, Material.NETHERITE_SWORD
            ));
        } else if (name.endsWith("_AXE")) {
            availableMaterials.addAll(List.of(
                    Material.WOODEN_AXE, Material.STONE_AXE, Material.GOLDEN_AXE,
                    Material.IRON_AXE, Material.DIAMOND_AXE, Material.NETHERITE_AXE
            ));
        } else if (name.endsWith("_PICKAXE")) {
            availableMaterials.addAll(List.of(
                    Material.WOODEN_PICKAXE, Material.STONE_PICKAXE, Material.GOLDEN_PICKAXE,
                    Material.IRON_PICKAXE, Material.DIAMOND_PICKAXE, Material.NETHERITE_PICKAXE
            ));
        } else if (name.endsWith("_SHOVEL")) {
            availableMaterials.addAll(List.of(
                    Material.WOODEN_SHOVEL, Material.STONE_SHOVEL, Material.GOLDEN_SHOVEL,
                    Material.IRON_SHOVEL, Material.DIAMOND_SHOVEL, Material.NETHERITE_SHOVEL
            ));
        } else if (name.endsWith("_HOE")) {
            availableMaterials.addAll(List.of(
                    Material.WOODEN_HOE, Material.STONE_HOE, Material.GOLDEN_HOE,
                    Material.IRON_HOE, Material.DIAMOND_HOE, Material.NETHERITE_HOE
            ));
        } else if (name.endsWith("_SPEAR")) {
            availableMaterials.addAll(List.of(
                    Material.WOODEN_SPEAR, Material.STONE_SPEAR, Material.GOLDEN_SPEAR,
                    Material.IRON_SPEAR, Material.DIAMOND_SPEAR, Material.NETHERITE_SPEAR
            ));
        }
    }

    private void build() {
        inventory.clear();

        // 아이콘은 바닐라 아이템 그대로 두어 클라이언트 언어로 이름/능력치가 표시되게 한다.
        for (int i = 0; i < availableMaterials.size(); i++) {
            inventory.setItem(10 + i, ItemStack.of(availableMaterials.get(i)));
        }
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType().isAir() || clicked.getType() == Material.GRAY_STAINED_GLASS_PANE) return;

        Material selected = clicked.getType();
        if (availableMaterials.contains(selected)) {
            // Transform targetItem to selected type preserving ItemMeta
            ItemStack transformed = targetItem.withType(selected);

            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
            navigating = true;
            restoreStorage();
            if (onSave != null) onSave.accept(transformed);
            if (onBack != null) onBack.run();
        }
    }

    private void restoreStorage() {
        if (storageRestored) return;
        storageRestored = true;
        for (int i = 0; i < savedStorage.length; i++) player.getInventory().setItem(i, savedStorage[i]);
    }

    public void finishOnQuit() {
        navigating = true;
        restoreStorage();
        if (onBack != null) onBack.run();
        KitEditorMenu.closeIfStillHere(player, this);
    }

    @Override
    public void onClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (navigating) return;
        restoreStorage();
        KitEditorMenu.scheduleParent(player, g.plugin(), onBack);
    }
}
