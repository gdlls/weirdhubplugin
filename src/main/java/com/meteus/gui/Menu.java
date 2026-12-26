package com.meteus.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

public abstract class Menu implements InventoryHolder {

    protected Inventory inventory;

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    /** Paper 전용: 메인 스레드에서 직접 openInventory. */
    public void open(Player player) {
        if (player == null || !player.isOnline()) return;
        player.openInventory(inventory);
    }

    public abstract void onClick(InventoryClickEvent event);

    /**
     * 기본 드래그 정책: 읽기 전용 메뉴가 열려 있을 때는 양쪽 인벤토리 드래그를 모두 차단한다.
     * GUI에 드래그로 넣은 아이템이 유실되거나 비동기 메뉴 오픈 시 하단 인벤토리 상태가 어긋나는 것을 방지한다.
     * 상단/하단 인벤토리 편집이 필요한 메뉴(KitEditorMenu, ShulkerEditorMenu, KitAdminInventoryEditorMenu)는 오버라이드한다.
     */
    public void onDrag(InventoryDragEvent event) {
        event.setCancelled(true);
    }

    public void onClose(InventoryCloseEvent event) {}

    /**
     * 메뉴 아이콘의 공격력/공격 속도 등 아이템 스탯 툴팁을 숨길지 여부.
     * 실제 아이템을 편집·저장하는 에디터 메뉴는 반드시 false 로 오버라이드한다
     * (그렇지 않으면 HIDE_ATTRIBUTES 플래그가 킷 원본 아이템에 저장된다).
     */
    public boolean hideItemStats() {
        return true;
    }
}
