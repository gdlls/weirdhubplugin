package com.meteus.gui;

import com.meteus.kit.Kit;
import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.ItemStack;

public final class KitAdminInventoryEditorMenu extends Menu {

    @Override
    public boolean hideItemStats() { return false; }

    private final GuiServices g;
    private final Player player;
    private final Kit kit;
    private boolean saved = false;
    private boolean cancelled = false;

    public KitAdminInventoryEditorMenu(GuiServices g, Player player, Kit kit) {
        this.g = g;
        this.player = player;
        this.kit = kit;
        this.inventory = Bukkit.createInventory(this, 54, Text.legacy("§8[ §c킷 편집: " + kit.id() + " 인벤토리 §8]"));
        build();
    }

    private void build() {
        // Load main 36 items (slots 0 ~ 35)
        ItemStack[] items = kit.items();
        if (items != null) {
            for (int i = 0; i < 36 && i < items.length; i++) {
                if (items[i] != null) inventory.setItem(i, items[i].clone());
            }
        }

        // Load 4 armor items (slots 36 ~ 39)
        ItemStack[] armor = kit.armor();
        if (armor != null) {
            for (int i = 0; i < 4 && i < armor.length; i++) {
                if (armor[i] != null) inventory.setItem(36 + i, armor[i].clone());
            }
        }

        // Load Offhand (slot 40)
        if (kit.offHand() != null) {
            inventory.setItem(40, kit.offHand().clone());
        }

        // Divider (slots 41 ~ 44)
        for (int i = 41; i <= 44; i++) {
            inventory.setItem(i, dividerPane());
        }

        // Control Bar (slots 45 ~ 53)
        for (int i = 46; i <= 52; i++) {
            if (i != 49) inventory.setItem(i, fillerPane());
        }

        // Slot 45: Save Button
        ItemStack saveBtn = ItemStack.of(Material.EMERALD_BLOCK);
        saveBtn.editMeta(meta -> {
            meta.displayName(Text.item("§a§l[ 💾 킷 인벤토리 저장 ]"));
            meta.lore(Text.lore(
                    "§7현재 GUI에 설정된 아이템/방어구를",
                    "§7킷 §e" + kit.id() + "§7의 인벤토리로 저장합니다.",
                    "",
                    "§e▶ 클릭하여 저장 후 돌아가기"
            ));
        });
        inventory.setItem(45, saveBtn);

        // Slot 49: Help Button
        ItemStack helpBtn = ItemStack.of(Material.BOOK);
        helpBtn.editMeta(meta -> {
            meta.displayName(Text.item("§e§l[ 💡 편집 슬롯 안내 ]"));
            meta.lore(Text.lore(
                    "§7- 슬롯 0 ~ 35 : 킷 메인 인벤토리 (36칸)",
                    "§7- 슬롯 36 : 🪖 투구 (Helmet)",
                    "§7- 슬롯 37 : 👕 갑옷 (Chestplate)",
                    "§7- 슬롯 38 : 👖 레깅스 (Leggings)",
                    "§7- 슬롯 39 : 👢 신발 (Boots)",
                    "§7- 슬롯 40 : 🛡 왼손 (Offhand)",
                    "",
                    "§a아이템을 자유롭게 배치/수정한 후 저장하세요."
            ));
        });
        inventory.setItem(49, helpBtn);

        // Slot 53: Cancel Button
        ItemStack cancelBtn = ItemStack.of(Material.BARRIER);
        cancelBtn.editMeta(meta -> {
            meta.displayName(Text.item("§c§l[ ✖ 취소 및 돌아가기 ]"));
            meta.lore(Text.lore(
                    "§7변경 사항을 저장하지 않고",
                    "§7킷 편집 메뉴로 돌아갑니다.",
                    "",
                    "§c▶ 클릭하여 취소"
            ));
        });
        inventory.setItem(53, cancelBtn);
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        if (!player.isOp() && !player.hasPermission("meteus.admin")) {
            event.setCancelled(true);
            cancelled = true;
            player.setItemOnCursor(null);
            player.closeInventory();
            return;
        }
        if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
            return;
        }
        int rawSlot = event.getRawSlot();
        if (rawSlot >= 41 && rawSlot < 54) {
            event.setCancelled(true);
            if (rawSlot == 45) { // Save Button
                saved = true;
                settleCursorToTop();
                saveToKit();
                player.closeInventory();
                openParentLater();
            } else if (rawSlot == 53) { // Cancel Button
                cancelled = true;
                player.setItemOnCursor(null);
                player.closeInventory();
                player.sendMessage("§c[!] 킷 인벤토리 편집이 취소되었습니다.");
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 0.8f);
                openParentLater();
            }
        }
    }

    @Override
    public void onDrag(InventoryDragEvent event) {
        for (int slot : event.getRawSlots()) {
            if (slot >= 41 && slot < 54) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @Override
    public void onClose(InventoryCloseEvent event) {
        if (!saved && !cancelled) {
            saved = true;
            settleCursorToTop();
            saveToKit();
            openParentLater();
        }
    }

    private void settleCursorToTop() {
        ItemStack cursor = player.getItemOnCursor();
        if (cursor == null || cursor.getType().isAir()) return;
        for (int i = 0; i <= 40; i++) {
            ItemStack existing = inventory.getItem(i);
            if (existing == null || existing.getType().isAir()) {
                inventory.setItem(i, cursor.clone());
                break;
            }
        }
        player.setItemOnCursor(null);
    }

    private void openParentLater() {
        if (g.plugin() == null || !g.plugin().isEnabled()) return;
        Bukkit.getScheduler().runTask(g.plugin(), () -> {
            if (player.isOnline()) new KitAdminEditMenu(g, player, kit).open(player);
        });
    }

    private void saveToKit() {
        ItemStack[] items = new ItemStack[36];
        for (int i = 0; i < 36; i++) {
            ItemStack item = inventory.getItem(i);
            items[i] = (item != null && !item.getType().isAir()) ? item.clone() : null;
        }
        kit.setItems(items);

        ItemStack[] armor = new ItemStack[4];
        for (int i = 0; i < 4; i++) {
            ItemStack armorItem = inventory.getItem(36 + i);
            armor[i] = (armorItem != null && !armorItem.getType().isAir()) ? armorItem.clone() : null;
        }
        kit.setArmor(armor);

        ItemStack offHandItem = inventory.getItem(40);
        kit.setOffHand((offHandItem != null && !offHandItem.getType().isAir()) ? offHandItem.clone() : null);

        g.kitRegistry().saveKits();
        player.sendMessage("§a[!] 킷 §e" + kit.id() + "§a의 인벤토리가 성공적으로 저장되었습니다!");
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
    }

    private ItemStack dividerPane() {
        ItemStack item = ItemStack.of(Material.GRAY_STAINED_GLASS_PANE);
        item.editMeta(meta -> {
            meta.displayName(Text.item("§8▲ 36:투구 37:갑옷 38:바지 39:신발 40:왼손"));
            meta.setHideTooltip(false);
        });
        return item;
    }

    private ItemStack fillerPane() {
        ItemStack item = ItemStack.of(Material.BLACK_STAINED_GLASS_PANE);
        item.editMeta(meta -> {
            meta.displayName(Text.item(" "));
            meta.setHideTooltip(true);
        });
        return item;
    }
}
