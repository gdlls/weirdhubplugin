package com.meteus.gui;

import com.meteus.kit.Kit;
import com.meteus.util.Text;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

import java.util.LinkedHashMap;
import java.util.Map;

public final class KitAdminColorMenu extends Menu {

    private final GuiServices g;
    private final Player player;
    private final Kit kit;

    private static final Map<NamedTextColor, Material> COLOR_MATERIALS = new LinkedHashMap<>();

    static {
        COLOR_MATERIALS.put(NamedTextColor.WHITE, Material.WHITE_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.GRAY, Material.LIGHT_GRAY_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.DARK_GRAY, Material.GRAY_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.BLACK, Material.BLACK_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.RED, Material.RED_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.DARK_RED, Material.NETHER_WART_BLOCK);
        COLOR_MATERIALS.put(NamedTextColor.GOLD, Material.ORANGE_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.YELLOW, Material.YELLOW_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.GREEN, Material.LIME_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.DARK_GREEN, Material.GREEN_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.AQUA, Material.LIGHT_BLUE_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.DARK_AQUA, Material.CYAN_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.BLUE, Material.BLUE_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.LIGHT_PURPLE, Material.PINK_CONCRETE);
        COLOR_MATERIALS.put(NamedTextColor.DARK_PURPLE, Material.PURPLE_CONCRETE);
    }

    public KitAdminColorMenu(GuiServices g, Player player, Kit kit) {
        this.g = g;
        this.player = player;
        this.kit = kit;
        this.inventory = Bukkit.createInventory(this, 27, Text.auto("§8[ §d킷 색상 변경 §8]"));
        build();
    }

    private void build() {
        ItemStack filler = filler();
        for (int i = 0; i < inventory.getSize(); i++) inventory.setItem(i, filler);

        int slot = 0;
        for (Map.Entry<NamedTextColor, Material> entry : COLOR_MATERIALS.entrySet()) {
            NamedTextColor color = entry.getKey();
            Material mat = entry.getValue();

            boolean isCurrent = kit.color().equals(color);
            ItemStack item = ItemStack.of(mat);
            item.editMeta(meta -> {
                meta.displayName(Text.item(color, (isCurrent ? "✔ " : "") + color.toString().toUpperCase()));
                meta.lore(Text.lore(
                        "§7클릭하여 킷 색상을",
                        "§f" + color.toString().toUpperCase() + "§7(으)로 변경합니다.",
                        isCurrent ? "§a[현재 적용됨]" : ""
                ));
            });
            inventory.setItem(slot++, item);
        }

        // Back button
        ItemStack back = ItemStack.of(Material.ARROW);
        back.editMeta(meta -> meta.displayName(Text.item("§c◀ 돌아가기")));
        inventory.setItem(26, back);
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;

        int slot = event.getRawSlot();
        if (slot == 26) {
            new KitAdminEditMenu(g, player, kit).open(player);
            return;
        }

        int index = 0;
        for (NamedTextColor color : COLOR_MATERIALS.keySet()) {
            if (index == slot) {
                kit.setColor(color);
                g.kitRegistry().saveKits();
                g.ffa().refreshDisplaysForKit(kit);
                player.sendMessage("§a킷 색상이 " + color.toString() + "(으)로 변경되었습니다.");
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.2f);
                new KitAdminEditMenu(g, player, kit).open(player);
                return;
            }
            index++;
        }
    }

    private ItemStack filler() {
        ItemStack item = ItemStack.of(Material.BLACK_STAINED_GLASS_PANE);
        item.editMeta(meta -> {
            meta.displayName(Text.item(" "));
            meta.setHideTooltip(true);
        });
        return item;
    }
}
