package com.meteus.gui;

import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.plugin.Plugin;

/** 플레이어 PDC에 저장하므로 재접속·재시작 뒤에도 입력 방식이 유지된다. */
public final class RequestSettingsMenu extends Menu {
    private final Plugin plugin;
    private final Player player;
    private final Runnable back;

    public RequestSettingsMenu(Plugin plugin, Player player, Runnable back) {
        this.plugin = plugin;
        this.player = player;
        this.back = back;
        inventory = Bukkit.createInventory(this, 27, Text.mini("<white>요청 설정</white>"));
        render();
    }

    private void render() {
        boolean heads = PlayerRequestInput.usesHeads(plugin, player);
        inventory.setItem(11, MenuStyle.icon(Material.ANVIL, "<white>모루에 닉네임 입력</white>",
                heads ? "<gray>클릭하여 선택</gray>" : "<aqua>현재 선택됨 · 기본값</aqua>",
                "<gray>친구 요청·파티 초대·듀얼·대항전에 적용</gray>"));
        inventory.setItem(15, MenuStyle.icon(Material.PLAYER_HEAD, "<white>플레이어 머리 클릭</white>",
                heads ? "<aqua>현재 선택됨</aqua>" : "<gray>클릭하여 선택</gray>",
                "<gray>접속 중인 플레이어 목록에서 선택합니다.</gray>"));
        inventory.setItem(22, MenuStyle.icon(Material.ARROW, "<white>뒤로</white>"));
    }

    @Override public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;
        int slot = event.getRawSlot();
        if (slot == 11 || slot == 15) {
            PlayerRequestInput.setUsesHeads(plugin, player, slot == 15);
            render();
        } else if (slot == 22) Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory() == inventory) back.run();
        });
    }
}
