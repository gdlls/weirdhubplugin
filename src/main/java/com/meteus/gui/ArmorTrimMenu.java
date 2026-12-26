package com.meteus.gui;

import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;

import java.util.List;
import java.util.function.Consumer;

public final class ArmorTrimMenu extends Menu {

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
    private boolean saved;

    private static final int BACK_SLOT = 44;
    private static final int REMOVE_TRIM_SLOT = 40;

    private static final List<TrimPattern> PATTERNS = List.of(
            TrimPattern.SENTRY, TrimPattern.DUNE, TrimPattern.COAST, TrimPattern.WILD,
            TrimPattern.WARD, TrimPattern.EYE, TrimPattern.VEX, TrimPattern.TIDE,
            TrimPattern.SNOUT, TrimPattern.RIB, TrimPattern.SPIRE, TrimPattern.WAYFINDER,
            TrimPattern.RAISER, TrimPattern.SHAPER, TrimPattern.HOST, TrimPattern.SILENCE,
            TrimPattern.FLOW, TrimPattern.BOLT
    );

    private static final List<TrimMaterial> MATERIALS = List.of(
            TrimMaterial.QUARTZ, TrimMaterial.IRON, TrimMaterial.NETHERITE, TrimMaterial.REDSTONE,
            TrimMaterial.COPPER, TrimMaterial.GOLD, TrimMaterial.EMERALD, TrimMaterial.DIAMOND,
            TrimMaterial.LAPIS, TrimMaterial.AMETHYST
    );

    private static final List<Material> MATERIAL_ICONS = List.of(
            Material.QUARTZ, Material.IRON_INGOT, Material.NETHERITE_INGOT, Material.REDSTONE,
            Material.COPPER_INGOT, Material.GOLD_INGOT, Material.EMERALD, Material.DIAMOND,
            Material.LAPIS_LAZULI, Material.AMETHYST_SHARD
    );

    private TrimPattern selectedPattern = TrimPattern.SILENCE;
    private TrimMaterial selectedMaterial = TrimMaterial.NETHERITE;
    /** 미리보기에 선택 트림을 표시할지. 제거 버튼을 누르면 실제 대상처럼 표시하지 않는다. */
    private boolean previewTrim = true;

    public ArmorTrimMenu(GuiServices g, Player player, ItemStack targetItem, Consumer<ItemStack> onSave, Runnable onBack) {
        this.g = g;
        this.player = player;
        this.targetItem = targetItem != null ? targetItem.clone() : ItemStack.of(Material.AIR);
        this.onSave = onSave;
        this.onBack = onBack;
        this.inventory = Bukkit.createInventory(this, 54, Text.auto("§b✿ 갑옷 장식"));
        for (int i = 0; i < savedStorage.length; i++) {
            ItemStack item = player.getInventory().getItem(i);
            savedStorage[i] = item == null ? null : item.clone();
            player.getInventory().setItem(i, null);
        }
        KitEditorMenu.showOriginalHotbar(player);

        if (this.targetItem.getItemMeta() instanceof ArmorMeta am && am.hasTrim()) {
            ArmorTrim trim = am.getTrim();
            if (trim != null) {
                selectedPattern = trim.getPattern();
                selectedMaterial = trim.getMaterial();
            }
        }

        build();
    }

    @SuppressWarnings("removal")
    private void build() {
        inventory.clear();

        // Patterns: rows 0 & 1 (slots 0..17)
        for (int i = 0; i < PATTERNS.size() && i < 18; i++) {
            TrimPattern p = PATTERNS.get(i);
            ItemStack icon = ItemStack.of(Material.COAST_ARMOR_TRIM_SMITHING_TEMPLATE);
            icon.editMeta(meta -> {
                meta.displayName(Text.item((p == selectedPattern ? "§a§l✔ " : "§f") + formatKey(p.getKey().value())));
                if (p == selectedPattern) meta.setEnchantmentGlintOverride(true);
            });
            inventory.setItem(i, icon);
        }

        // Materials: slots 27..36 (rows 3-4)
        for (int i = 0; i < MATERIALS.size() && i < 10; i++) {
            TrimMaterial m = MATERIALS.get(i);
            Material iconMat = MATERIAL_ICONS.get(i);
            ItemStack icon = ItemStack.of(iconMat);
            icon.editMeta(meta -> {
                meta.displayName(Text.item((m == selectedMaterial ? "§a§l✔ " : "§f") + formatKey(m.getKey().value())));
                if (m == selectedMaterial) meta.setEnchantmentGlintOverride(true);
            });
            inventory.setItem(27 + i, icon);
        }

        // Center preview item at slot 22
        ItemStack preview = targetItem.clone();
        if (previewTrim && preview.getItemMeta() instanceof ArmorMeta am) {
            am.setTrim(new ArmorTrim(selectedMaterial, selectedPattern));
            preview.setItemMeta(am);
        }
        inventory.setItem(22, preview);

        // Remove trim button
        ItemStack remove = ItemStack.of(Material.GRINDSTONE);
        remove.editMeta(meta -> {
            meta.displayName(Text.item("§c트림 제거"));
            meta.lore(List.of(Text.item("§7방어구의 트림을 제거합니다.")));
        });
        inventory.setItem(REMOVE_TRIM_SLOT, remove);

        // Back button
        ItemStack back = ItemStack.of(Material.BARRIER);
        back.editMeta(meta -> {
            meta.displayName(Text.item("§c◀ 뒤로가기"));
            meta.lore(List.of(Text.item("§7(변경사항이 저장됩니다)")));
        });
        inventory.setItem(BACK_SLOT, back);
    }

    private String formatKey(String key) {
        String[] parts = key.split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!p.isEmpty()) {
                sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1).toLowerCase()).append(" ");
            }
        }
        return sb.toString().trim();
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

        if (raw == REMOVE_TRIM_SLOT) {
            if (targetItem.getItemMeta() instanceof ArmorMeta am) {
                am.setTrim(null);
                targetItem.setItemMeta(am);
            }
            previewTrim = false;
            player.playSound(player.getLocation(), Sound.BLOCK_GRINDSTONE_USE, 1f, 1f);
            build();
            return;
        }

        // Clicked a pattern
        if (raw >= 0 && raw < PATTERNS.size()) {
            selectedPattern = PATTERNS.get(raw);
            applyTrim();
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            build();
            return;
        }

        // Clicked a material
        if (raw >= 27 && raw < 27 + MATERIALS.size()) {
            selectedMaterial = MATERIALS.get(raw - 27);
            applyTrim();
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            build();
        }
    }

    private void applyTrim() {
        if (targetItem.getItemMeta() instanceof ArmorMeta am) {
            am.setTrim(new ArmorTrim(selectedMaterial, selectedPattern));
            targetItem.setItemMeta(am);
        }
        previewTrim = true;
    }

    private void restoreStorage() {
        if (storageRestored) return;
        storageRestored = true;
        for (int i = 0; i < savedStorage.length; i++) player.getInventory().setItem(i, savedStorage[i]);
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
        saveTarget();
        KitEditorMenu.scheduleParent(player, g.plugin(), onBack);
    }
}
