package com.meteus.gui;

import com.meteus.data.CustomKitData;
import com.meteus.data.PlayerStats;
import com.meteus.kit.Kit;
import com.meteus.util.Messages;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

public final class VanillaKitsMenu extends Menu {

    /** 영상 기준: 위 줄(2행)에 프리셋 1~3, 아래 줄(4행)에 프리셋 4~6, 6행 가운데에 닫기. */
    private static final int[] PRESET_SLOTS = {11, 13, 15, 29, 31, 33};
    private static final int CLOSE_SLOT = 49;

    private final GuiServices g;
    private final Player player;
    private final Kit kit;

    public VanillaKitsMenu(GuiServices g, Player player, Kit kit) {
        this.g = g;
        this.player = player;
        this.kit = kit;
        this.inventory = Bukkit.createInventory(this, 54, menuTitle(kit.displayName()));

        build();
    }

    /** 인벤토리 제목. 킷 표시 이름은 색 코드로 해석하지 않는다. */
    public static Component menuTitle(String displayName) {
        return Text.legacy("§9✿ ")
                .append(Component.text(displayName == null ? "" : displayName))
                .append(Text.legacy(" 킷 목록"));
    }

    /** 프리셋 아이콘 이름. 플레이어 킷 이름은 글자로 남긴다. */
    public static Component presetLabel(boolean active, String name) {
        return Text.legacy(active ? "§a§l✔ " : "§f§l")
                .append(Component.text(name == null ? "" : name))
                .decoration(TextDecoration.ITALIC, false);
    }

    /** "VANILLA" -> "Vanilla" (영상 타이틀과 동일한 표기). */
    private static String englishName(Kit kit) {
        String id = kit.id().toLowerCase(java.util.Locale.ROOT);
        if (id.isEmpty()) return id;
        StringBuilder sb = new StringBuilder();
        boolean upper = true;
        for (char ch : id.toCharArray()) {
            if (ch == '_' || ch == '-') {
                sb.append(' ');
                upper = true;
                continue;
            }
            sb.append(upper ? Character.toUpperCase(ch) : ch);
            upper = false;
        }
        return sb.toString();
    }

    private void build() {
        inventory.clear();

        PlayerStats stats = g.data().get(player.getUniqueId());
        Map<Integer, CustomKitData> presets = stats.getCustomKits(kit.id());
        int activeIdx = stats.getActivePresetIndex(kit.id());

        for (int i = 0; i < PRESET_SLOTS.length; i++) {
            int presetIdx = i;
            CustomKitData data = presets.get(presetIdx);
            int slot = PRESET_SLOTS[i];
            if (data != null) {
                inventory.setItem(slot, createPresetItem(presetIdx, data, activeIdx == presetIdx));
            } else {
                inventory.setItem(slot, presetIdx < 3 ? createEmptyKitItem(presetIdx) : createEmptySlotItem(presetIdx));
            }
        }

        ItemStack close = ItemStack.of(Material.BARRIER);
        close.editMeta(meta -> meta.displayName(Text.item("§c◀ 뒤로가기")));
        inventory.setItem(CLOSE_SLOT, close);
    }

    private ItemStack createPresetItem(int idx, CustomKitData data, boolean isActive) {
        ItemStack item = ItemStack.of(Material.WRITABLE_BOOK);
        item.editMeta(meta -> {
            meta.displayName(presetLabel(isActive, data.getName()));
            meta.lore(java.util.List.of(
                    Text.item("§7상태: " + (isActive ? "§a[ 활성화됨 ]" : "§7[ 비활성화 ]")),
                    Text.item(" "),
                    Text.item("§a▶ 좌클릭으로 킷 선택"),
                    Text.item("§e▶ 우클릭으로 킷 편집"),
                    Text.item("§c▶ Shift+우클릭으로 킷 삭제")
            ));
            if (isActive) meta.setEnchantmentGlintOverride(true);
        });
        return item;
    }

    private ItemStack createEmptyKitItem(int idx) {
        ItemStack item = ItemStack.of(Material.WRITABLE_BOOK);
        item.editMeta(meta -> {
            meta.displayName(Text.item("§f§l빈 킷"));
            meta.lore(java.util.List.of(
                    Text.item("§a+ 클릭하여 킷 생성")
            ));
        });
        return item;
    }

    private ItemStack createEmptySlotItem(int idx) {
        ItemStack item = ItemStack.of(Material.PINK_STAINED_GLASS_PANE);
        item.editMeta(meta -> {
            meta.displayName(Text.item("§d빈 슬롯 §8#" + (idx + 1)));
            meta.lore(java.util.List.of(Text.item("§a+ 클릭하여 킷 생성")));
        });
        return item;
    }

    @Override
    public boolean hideItemStats() { return false; }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;

        int raw = event.getRawSlot();
        if (raw == CLOSE_SLOT) {
            player.closeInventory();
            return;
        }

        int clickedPresetIdx = -1;
        for (int i = 0; i < PRESET_SLOTS.length; i++) {
            if (PRESET_SLOTS[i] == raw) {
                clickedPresetIdx = i;
                break;
            }
        }

        if (clickedPresetIdx < 0) return;

        PlayerStats stats = g.data().get(player.getUniqueId());
        CustomKitData existing = stats.getCustomKit(kit.id(), clickedPresetIdx);

        if (existing == null) {
            // Create new kit
            final int idx = clickedPresetIdx;
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
            new KitEditorMenu(g, player, kit, idx, () -> {
                new VanillaKitsMenu(g, player, kit).open(player);
            }).open(player);
            return;
        }

        // Shift+Right click: delete
        if (event.isShiftClick() && event.isRightClick()) {
            stats.deleteCustomKit(kit.id(), clickedPresetIdx);
            player.sendMessage(Text.mini("<gray>[킷] <white>" + Text.escape(existing.getName()) + "</white> 프리셋을 삭제했습니다.</gray>"));
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1f, 1f);
            build();
            return;
        }

        // Right click: edit
        if (event.isRightClick()) {
            final int idx = clickedPresetIdx;
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
            new KitEditorMenu(g, player, kit, idx, () -> {
                new VanillaKitsMenu(g, player, kit).open(player);
            }).open(player);
            return;
        }

        // Left click: select
        stats.setActivePresetIndex(kit.id(), clickedPresetIdx);
        g.ffa().selectKit(player, kit);
        player.sendMessage(Messages.kitSelected(existing.getName()));
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.5f);
        player.closeInventory();
    }

}
