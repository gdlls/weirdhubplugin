package com.meteus.gui;

import com.meteus.MeteusPlugin;
import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.*;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.MenuType;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** 친구 요청·파티 초대·듀얼·대항전에서 공유하는 대상 입력. */
public final class PlayerRequestInput {
    private final Plugin plugin;
    private final Player player;
    private final String title;
    private final Predicate<Player> eligible;
    private final Consumer<String> submit;
    private final Runnable back;

    private PlayerRequestInput(Plugin plugin, Player player, String title, Predicate<Player> eligible,
                               Consumer<String> submit, Runnable back) {
        this.plugin = plugin;
        this.player = player;
        this.title = title;
        this.eligible = eligible;
        this.submit = submit;
        this.back = back;
    }

    public static void open(Plugin plugin, Player player, String title, Predicate<Player> eligible,
                            Consumer<String> submit, Runnable back) {
        PlayerRequestInput input = new PlayerRequestInput(plugin, player, title, eligible, submit, back);
        // open() also runs from InventoryClickEvent: always change views next tick.
        input.later(input::show);
    }

    private static NamespacedKey preferenceKey(Plugin plugin) {
        return new NamespacedKey(plugin, "request_head_selection");
    }

    public static boolean usesHeads(Plugin plugin, Player player) {
        return player.getPersistentDataContainer().getOrDefault(preferenceKey(plugin), PersistentDataType.BYTE, (byte) 0) == 1;
    }

    public static void setUsesHeads(Plugin plugin, Player player, boolean heads) {
        player.getPersistentDataContainer().set(preferenceKey(plugin), PersistentDataType.BYTE, (byte) (heads ? 1 : 0));
    }

    public static boolean validNickname(String input) {
        return input != null && input.matches("[A-Za-z0-9_]{1,16}") && !input.equals("닉네임");
    }

    private boolean available() {
        if (!player.isOnline() || player.isDead()) return false;
        MeteusPlugin wp = MeteusPlugin.getInstance();
        return wp == null || wp.ffaManager() == null
                || wp.ffaManager().actionRestriction(player, "요청을 보낼", false) == null;
    }

    private void later(Runnable action) {
        Inventory expected = player.getOpenInventory().getTopInventory();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (available() && player.getOpenInventory().getTopInventory() == expected) action.run();
        });
    }

    private void show() {
        if (usesHeads(plugin, player)) new Heads().open(player);
        else new Nickname().open();
    }

    private final class Heads extends Menu {
        private final List<? extends Player> targets;
        private int page;
        private boolean busy;

        Heads() {
            targets = Bukkit.getOnlinePlayers().stream().filter(p -> !p.equals(player))
                    .filter(eligible).sorted(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER)).toList();
            inventory = Bukkit.createInventory(this, 54, Text.mini("<white>" + Text.escape(title) + "</white>"));
            render();
        }

        private void render() {
            inventory.clear();
            for (int i = 45; i < 54; i++) inventory.setItem(i, MenuStyle.pane());
            for (int i = 0; i < 45 && page * 45 + i < targets.size(); i++) {
                Player target = targets.get(page * 45 + i);
                inventory.setItem(i, SocialIcons.head(target.getUniqueId(), target.getName(), true,
                        List.of("<aqua>클릭하여 선택</aqua>")));
            }
            if (targets.isEmpty()) inventory.setItem(22, MenuStyle.icon(Material.PAPER, "<gray>선택할 플레이어가 없습니다.</gray>"));
            inventory.setItem(45, MenuStyle.icon(Material.ARROW, "<white>뒤로</white>"));
            if (page > 0) inventory.setItem(47, MenuStyle.icon(Material.ARROW, "<white>이전 페이지</white>"));
            inventory.setItem(49, MenuStyle.icon(Material.ANVIL, "<aqua>모루로 닉네임 입력</aqua>",
                    "<gray>기본 입력 방식도 모루로 변경합니다.</gray>"));
            if ((page + 1) * 45 < targets.size()) inventory.setItem(51, MenuStyle.icon(Material.ARROW, "<white>다음 페이지</white>"));
            inventory.setItem(53, MenuStyle.icon(Material.BARRIER, "<gray>닫기</gray>"));
        }

        @Override public void onClick(InventoryClickEvent event) {
            event.setCancelled(true);
            if (busy || event.getClickedInventory() != inventory) return;
            int slot = event.getRawSlot();
            if (slot == 53) { busy = true; later(player::closeInventory); }
            else if (slot == 45) { busy = true; later(back); }
            else if (slot == 49) {
                busy = true;
                setUsesHeads(plugin, player, false);
                later(PlayerRequestInput.this::show);
            } else if (slot == 47 && page > 0) { page--; render(); }
            else if (slot == 51 && (page + 1) * 45 < targets.size()) { page++; render(); }
            else if (slot >= 0 && slot < 45 && page * 45 + slot < targets.size()) {
                Player target = targets.get(page * 45 + slot);
                if (!target.isOnline() || !eligible.test(target)) {
                    player.sendMessage(Text.mini("<red>현재 선택할 수 없는 플레이어입니다.</red>"));
                    return;
                }
                busy = true;
                later(() -> { player.closeInventory(); submit.accept(target.getName()); });
            }
        }
    }

    /** Real Paper anvil view: rename packets update AnvilView#getRenameText(). */
    private final class Nickname implements Listener {
        private AnvilView view;
        private boolean busy;

        void open() {
            view = MenuType.ANVIL.builder().checkReachable(false)
                    .title(Text.mini("<white>" + Text.escape(title) + " · 닉네임 입력</white>")).build(player);
            Bukkit.getPluginManager().registerEvents(this, plugin);
            player.openInventory(view);
            // All three slots contain display items only. Click/drag never moves them.
            view.getTopInventory().setItem(0, MenuStyle.icon(Material.PLAYER_HEAD, "닉네임",
                    "<gray>위에 닉네임 입력 → 오른쪽 머리 클릭</gray>",
                    "<gray>이 머리를 클릭하면 목록 선택으로 전환합니다.</gray>"));
        }

        private boolean matches(Inventory inventory) { return view != null && inventory == view.getTopInventory(); }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void prepare(PrepareAnvilEvent event) {
            if (!matches(event.getInventory())) return;
            String name = view.getRenameText();
            boolean valid = validNickname(name);
            event.setResult(MenuStyle.icon(valid ? Material.PLAYER_HEAD : Material.BARRIER,
                    valid ? "<aqua>" + Text.escape(name) + "</aqua>" : "<gray>닉네임을 입력하세요</gray>",
                    valid ? "<gray>클릭하여 선택</gray>" : "<gray>영문·숫자·밑줄, 최대 16자</gray>"));
            view.setRepairCost(0);
            view.setRepairItemCountCost(0);
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void click(InventoryClickEvent event) {
            if (!matches(event.getInventory())) return;
            event.setCancelled(true);
            if (busy || !event.getWhoClicked().equals(player)) return;
            if (event.getRawSlot() == 0) {
                busy = true;
                setUsesHeads(plugin, player, true);
                later(PlayerRequestInput.this::show);
            } else if (event.getRawSlot() == 2 && validNickname(view.getRenameText())) {
                busy = true;
                String name = view.getRenameText();
                later(() -> { player.closeInventory(); submit.accept(name); });
            }
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void drag(InventoryDragEvent event) {
            if (matches(event.getInventory())) event.setCancelled(true);
        }

        @EventHandler
        public void close(InventoryCloseEvent event) {
            if (!matches(event.getInventory())) return;
            // Clear before vanilla returns input items to the inventory on close.
            HandlerList.unregisterAll(this);
            view.getTopInventory().clear();
            if (!busy && event.getReason() == InventoryCloseEvent.Reason.PLAYER) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (available() && player.getOpenInventory().getType() == InventoryType.CRAFTING) back.run();
                });
            }
            busy = true;
        }

        @EventHandler
        public void disable(PluginDisableEvent event) {
            if (event.getPlugin() != plugin) return;
            busy = true;
            view.getTopInventory().clear();
            if (matches(player.getOpenInventory().getTopInventory())) player.closeInventory();
            HandlerList.unregisterAll(this);
        }
    }
}
