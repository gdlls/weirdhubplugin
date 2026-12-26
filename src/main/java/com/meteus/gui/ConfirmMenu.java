package com.meteus.gui;

import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.plugin.Plugin;

/** 추방·위임·해산을 목록의 한 번 클릭으로 실행하지 않게 한다. */
final class ConfirmMenu extends Menu {
    private final Plugin plugin;
    private final Runnable confirm;
    private final Runnable cancel;
    private boolean handled;

    ConfirmMenu(Plugin plugin, String question, Runnable confirm, Runnable cancel) {
        this.plugin = plugin;
        this.confirm = confirm;
        this.cancel = cancel;
        inventory = Bukkit.createInventory(this, 27, Text.mini("<white>파티 관리 확인</white>"));
        inventory.setItem(4, MenuStyle.icon(Material.PAPER, "<white>" + Text.escape(question) + "</white>"));
        inventory.setItem(11, MenuStyle.icon(Material.GRAY_DYE, "<white>돌아가기</white>"));
        inventory.setItem(15, MenuStyle.icon(Material.RED_CONCRETE, "<red>확인</red>"));
    }

    @Override public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (handled || event.getClickedInventory() != inventory) return;
        int slot = event.getRawSlot();
        if (slot != 11 && slot != 15) return;
        handled = true;
        Bukkit.getScheduler().runTask(plugin, slot == 15 ? confirm : cancel);
    }
}
