package com.meteus.listener;

import com.meteus.game.FFAManager;
import com.meteus.gui.GuiServices;
import com.meteus.gui.KitCustomizeSelectMenu;
import com.meteus.gui.KitSelectorMenu;
import com.meteus.gui.Menu;
import com.meteus.gui.StatsMenu;
import com.meteus.gui.VanillaKitsMenu;
import com.meteus.kit.Kit;
import com.meteus.ui.HotbarItems;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public final class MenuListener implements Listener {

    private final GuiServices gui;
    private final FFAManager ffa;
    private final HotbarItems hotbar;

    public MenuListener(GuiServices gui, FFAManager ffa, HotbarItems hotbar) {
        this.gui = gui;
        this.ffa = ffa;
        this.hotbar = hotbar;
    }

    /**
     * Handles hotbar item interactions in the hub.
     * Cancels vanilla use actions (item consumption, block interaction) and executes hotbar commands.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        // 물리(압력판 등)는 핫바와 무관.
        if (action == Action.PHYSICAL) return;
        // 메뉴는 우클릭으로만 연다. 좌클릭(공격/스윙)까지 메뉴로 처리하면
        // 연습장에서 상대를 때리려는 클릭에 킷 선택 창이 튀어나온다.
        if (!action.isRightClick()) return;

        // 1) 이벤트 발생 손에 해당하는 아이템만 조회한다 (메인손 클릭에 왼손 핫바가 발동하지 않도록 분리).
        Player player = event.getPlayer();
        com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
        if (wp != null && wp.ruleService() != null && !wp.ruleService().isAccepted(player)) return;

        EquipmentSlot hand = event.getHand();
        ItemStack handItem = null;
        try {
            handItem = (hand == EquipmentSlot.OFF_HAND)
                    ? player.getInventory().getItemInOffHand()
                    : (event.getItem() != null ? event.getItem() : player.getInventory().getItemInMainHand());
        } catch (Throwable ignored) {
            handItem = event.getItem();
        }
        String hotbarAction = hotbar.actionOf(handItem);
        if (hotbarAction == null) return;

        // 2) 바닐라 사용 원천 차단: 엔더의 눈 발사, 상자 열기, 검 막기 등 전부 방지.
        //    setCancelled만으로는 1.21에서 눈이 발사되므로 Use DENY 2종이 필수.
        try {
            event.setUseInteractedBlock(Event.Result.DENY);
        } catch (Throwable ignored) {}
        try {
            event.setUseItemInHand(Event.Result.DENY);
        } catch (Throwable ignored) {}
        event.setCancelled(true);

        if (hand == EquipmentSlot.OFF_HAND) {
            // 메인손에도 핫바 아이템이 들려 있다면 메인손 이벤트에서 1회만 처리.
            if (hotbar.actionOf(player.getInventory().getItemInMainHand()) != null) return;
        }

        if (ffa.isInFight(player)) return;
        if (wp != null && wp.socialServices() != null && wp.socialServices().battle() != null
                && wp.socialServices().battle().isInBattle(player)) return;
        if (wp != null && wp.arenaService() != null && !wp.arenaService().isArenaWorld(player.getWorld())) return;
        // 연습장에 막 들어온 직후의 클릭(입장 클릭)으로 메뉴가 저절로 열리지 않게 한다.
        if (ffa.isHubMenuLocked(player.getUniqueId())) return;

        // 쿨다운 오버레이(아이템 위 시계)는 표시하지 않는다 — 연타 방지는 서버 측 처리만으로 충분.
        try {
            player.updateInventory();
        } catch (Throwable ignored) {}

        handleAction(player, hotbarAction);
    }

    /** 엔티티 우클릭(주민 등)으로 핫바 아이템이 소모되는 것 방지 + 핫바 동작도 수행. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
        if (wp != null && wp.ruleService() != null && !wp.ruleService().isAccepted(player)) return;
        String hotbarAction = null;
        try {
            // 손에 든 아이템 기준 (이 이벤트에는 getItem 개념이 없어 직접 조회).
            if (event.getHand() == EquipmentSlot.HAND) {
                hotbarAction = hotbar.actionOf(player.getInventory().getItemInMainHand());
            } else {
                hotbarAction = hotbar.actionOf(player.getInventory().getItemInOffHand());
            }
        } catch (Throwable ignored) {}
        if (hotbarAction == null) return;
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.OFF_HAND) return;
        // 엔티티 우클릭은 아이템 소모만 막는다. 여기서 메뉴까지 열면
        // 연습장에서 상대나 NPC를 우클릭할 때 킷 선택 창이 같이 떠 버린다.
    }

    private void handleAction(Player player, String hotbarAction) {
        switch (hotbarAction) {
            case HotbarItems.KIT_SELECT -> new KitSelectorMenu(gui, player).open(player);
            case HotbarItems.KIT_CUSTOMIZE -> new KitCustomizeSelectMenu(gui, player).open(player);
            case HotbarItems.SPECTATE -> ffa.toggleSpectate(player);
            case HotbarItems.MATCH_HISTORY, HotbarItems.STATS -> StatsMenu.open(gui, player);
            default -> { }
        }
    }

    /**
     * 일반 메뉴 아이콘에서는 스펙을 숨기고, 킷·장비 편집 화면에서는 표시한다.
     * 각 메뉴가 아이콘을 새로 그리는 경우에도 열리는 순간 일괄 적용되므로 누락이 없다.
     * (재질 ID 와 "구성 요소 N개" 는 클라이언트 F3+H 고급 툴팁에서만 보이므로
     *  플러그인이 만들 수 있는 부분은 여기서 모두 숨긴다.)
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getInventory().getHolder() instanceof Menu menu)) return;
        var inv = event.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType().isAir()) continue;
            try {
                ItemMeta meta = item.getItemMeta();
                if (meta == null) continue;
                if (menu.hideItemStats()) com.meteus.gui.MenuStyle.applyHideFlags(meta);
                else com.meteus.gui.MenuStyle.showItemStats(meta);
                item.setItemMeta(meta);
            } catch (Throwable ignored) {}
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof Menu menu) {
            if (event.getWhoClicked() instanceof Player p) {
                com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
                if (wp != null && wp.ruleService() != null && !wp.ruleService().isAccepted(p)) {
                    event.setCancelled(true);
                    return;
                }
            }
            menu.onClick(event);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Menu menu) {
            if (event.getWhoClicked() instanceof Player p) {
                com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
                if (wp != null && wp.ruleService() != null && !wp.ruleService().isAccepted(p)) {
                    event.setCancelled(true);
                    return;
                }
            }
            menu.onDrag(event);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof Menu menu) {
            menu.onClose(event);
        }
    }
}
