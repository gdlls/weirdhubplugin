package com.meteus.ui;

import com.meteus.config.FFAConfig;
import com.meteus.util.Text;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.LinkedHashMap;
import java.util.Map;

public final class HotbarItems {

    public static final String KIT_SELECT = "kit_select";
    public static final String SPECTATE = "spectate";
    public static final String KIT_CUSTOMIZE = "kit_customize";
    public static final String MATCH_HISTORY = "match_history";
    public static final String STATS = "stats";

    private final NamespacedKey actionKey;
    private final Map<Integer, ItemStack> items = new LinkedHashMap<>();
    /**
     * 핫바 템플릿 재질 집합. getItemMeta() 는 매번 NBT/PDC 를 통째로 복제하므로,
     * 클릭마다(그것도 커서 포함 2회) 복제하지 않도록 재질로 먼저 걸러낸다.
     */
    private final java.util.Set<org.bukkit.Material> hotbarTypes =
            java.util.EnumSet.noneOf(org.bukkit.Material.class);

    public HotbarItems(Plugin plugin, FFAConfig config) {
        this.actionKey = new NamespacedKey(plugin, "hotbar_action");
        for (FFAConfig.HotbarEntry entry : config.hotbar()) {
            ItemStack item = ItemStack.of(entry.type());
            item.editMeta(meta -> {
                meta.displayName(Text.item(entry.name()));
                meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, entry.action());
                // 허브템이 장비/소비/설치로 오작동하지 않게 숨김 플래그 + 설명.
                try {
                    meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
                } catch (Throwable ignored) {}
                try {
                    meta.lore(java.util.List.of(Text.item("<gray>클릭하여 사용</gray>")));
                } catch (Throwable ignored) {}
            });
            items.put(entry.slot(), item);
            hotbarTypes.add(entry.type());
        }
    }

    /** Paper 전용: 메인 스레드에서 호출. */
    public void give(Player player) {
        try { player.setItemOnCursor(null); } catch (Throwable ignored) {}
        player.getInventory().clear();
        for (Map.Entry<Integer, ItemStack> entry : items.entrySet()) {
            player.getInventory().setItem(entry.getKey(), entry.getValue().clone());
        }
    }

    public String actionOf(ItemStack item) {
        if (item == null) return null;
        if (!hotbarTypes.contains(item.getType())) return null;
        try {
            if (!item.hasItemMeta()) return null;
            return item.getItemMeta().getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public boolean isHotbarItem(ItemStack item) {
        return actionOf(item) != null;
    }
}
