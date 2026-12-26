package com.meteus.gui;

import com.meteus.data.PlayerStats;
import com.meteus.kit.Kit;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Map;

/**
 * 킷 배치 편집기.
 * 일반 모드({@code globalMode = false}, /kit): 개인 {@link PlayerStats} 에 저장된다.
 * 관리자 모드({@code globalMode = true}, /kitadmin): {@code kits.yml} 기본 배치를 편집한다.
 */
public final class KitCustomizeMenu extends Menu {

    @Override
    public boolean hideItemStats() { return false; }

    private static final int RESET = 45;
    private static final int SAVE = 49;

    private final GuiServices g;
    private final Player player;
    private final Kit kit;
    private final boolean globalMode;
    private final Runnable onBack;
    private boolean saved;
    private boolean dirty;
    private boolean navigating;

    public KitCustomizeMenu(GuiServices g, Player player, Kit kit) {
        this(g, player, kit, false, () -> new KitCustomizeSelectMenu(g, player).open(player));
    }

    public KitCustomizeMenu(GuiServices g, Player player, Kit kit, boolean globalMode, Runnable onBack) {
        this.g = g;
        this.player = player;
        this.kit = kit;
        this.globalMode = globalMode;
        this.onBack = onBack;
        this.inventory = Bukkit.createInventory(this, 54, titleForMode(kit.displayName(), globalMode));
        build();
    }

    private static Component titleForMode(String displayName, boolean globalMode) {
        return Text.legacy("§8[ §9§l")
                .append(Component.text(displayName == null ? "" : displayName))
                .append(Text.legacy(globalMode ? " 기본 배치 §8] §c전체 공통" : " 배치 §8] §a개인 설정"));
    }

    private void build() {
        // Kit.items()/armor()/offHand()은 레지스트리의 실제 객체를 반환한다.
        // 여기서 PDC origin 태그를 직접 붙이면 킷 원본 아이템이 영구 오염되므로 반드시 복제한다.
        ItemStack[] items = cloneAll(kit.items());
        ItemStack[] armor = cloneAll(kit.armor());
        ItemStack offhand = kit.offHand() != null ? kit.offHand().clone() : null;

        ItemStack[] base = new ItemStack[41];
        System.arraycopy(items, 0, base, 0, 36);
        base[36] = armor[3]; // boots
        base[37] = armor[2]; // leggings
        base[38] = armor[1]; // chestplate
        base[39] = armor[0]; // helmet
        base[40] = offhand;

        Map<Integer, Integer> layout = kit.layout();
        if (!globalMode && g.data() != null) {
            PlayerStats stats = g.data().get(player.getUniqueId());
            if (stats != null) {
                Map<Integer, Integer> personal = stats.getLayout(kit);
                if (personal != null && !personal.isEmpty()) layout = personal;
            }
        }
        ItemStack[] placed = new ItemStack[41];
        for (int d = 0; d < 41; d++) {
            if (base[d] == null || base[d].getType().isAir()) continue;
            int target = layout.getOrDefault(d, d);
            if (target < 0 || target >= 41 || (target >= 36 && target <= 39 && target != d) || placed[target] != null) {
                target = d;
            }
            if (placed[target] != null) continue;
            // 편집 중에는 인챈트·공격력·포션 효과 등 실제 장비 정보를 유지한다.
            ItemStack display = MenuStyle.detailCopy(base[d]);
            if (display == null) continue;
            placed[target] = tag(display, d);
        }
        for (int i = 0; i < 41; i++) inventory.setItem(i, placed[i]);

        ItemStack filler = pane();
        for (int i = 41; i < 54; i++) {
            if (i == RESET || i == SAVE) continue;
            if (i >= 41 && i <= 44) {
                inventory.setItem(i, slotGuidePane());
            } else {
                inventory.setItem(i, filler);
            }
        }
        inventory.setItem(RESET, button(Material.BARRIER, "§c기본 배치로 초기화",
                globalMode ? "§7서버 전체 공통 배치를 기본값으로 되돌립니다."
                        : "§7내 개인 배치를 서버 기본값으로 되돌립니다."));
        inventory.setItem(SAVE, button(Material.LIME_DYE, "§a저장하고 닫기",
                globalMode ? "§7여기서 바꾼 배치는 §e서버 전체 공통§7으로 적용됩니다."
                        : "§7내 계정에만 저장되며 다른 플레이어에게 영향을 주지 않습니다."));
    }

    private ItemStack slotGuidePane() {
        ItemStack item = ItemStack.of(Material.GRAY_STAINED_GLASS_PANE);
        item.editMeta(meta -> {
            meta.displayName(Text.item("§7[슬롯 안내]"));
            meta.lore(Text.lore(
                    "§e36: 신발  §737: 바지  §e38: 갑옷  §739: 투구  §b40: 왼손",
                    "§8방어구 칸(36~39)에는 해당 부위 원본 장비만 둘 수 있습니다."));
        });
        return item;
    }

    private static ItemStack[] cloneAll(ItemStack[] src) {
        ItemStack[] out = new ItemStack[src != null ? src.length : 0];
        if (src == null) return out;
        for (int i = 0; i < src.length; i++) out[i] = src[i] != null ? src[i].clone() : null;
        return out;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        if (globalMode && !player.isOp() && !player.hasPermission("meteus.admin")) {
            event.setCancelled(true);
            player.closeInventory();
            return;
        }
        if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR
                || event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY
                || event.getClick() != ClickType.LEFT) {
            // 좌클릭 외 우클릭 반쪽 분할/드롭/핫키 스왑/모두 모으기는 origin 태그 복제를 일으키므로 차단한다.
            int raw = event.getRawSlot();
            if (raw == RESET || raw == SAVE) {
                // 버튼 좌클릭만 아래에서 처리.
            } else {
                event.setCancelled(true);
                return;
            }
        }
        int raw = event.getRawSlot();
        if (raw >= 41 && raw < 54) {
            event.setCancelled(true);
            if (raw == RESET && event.getClick() == ClickType.LEFT) {
                player.setItemOnCursor(null);
                if (globalMode) {
                    kit.clearLayout();
                    g.kitRegistry().saveKits();
                    player.sendMessage(layoutResetMessage(kit.displayName()));
                } else {
                    PlayerStats stats = g.data() != null ? g.data().get(player.getUniqueId()) : null;
                    if (stats != null) stats.clearLayout(kit);
                    player.sendMessage(Text.mini("<gray>[킷] <white>" + Text.escape(kit.displayName())
                            + "</white> 개인 배치를 기본값으로 초기화했습니다.</gray>"));
                }
                dirty = false;
                saved = false;
                build();
            } else if (raw == SAVE && event.getClick() == ClickType.LEFT) {
                dirty = true;
                save();
                navigating = true;
                player.closeInventory();
                if (onBack != null && player.isOnline()) {
                    Bukkit.getScheduler().runTask(g.plugin(), () -> {
                        if (player.isOnline()) onBack.run();
                    });
                }
            }
            return;
        }
        if (event.getClickedInventory() != inventory || raw < 0 || raw >= 41) {
            event.setCancelled(true);
            return;
        }

        ItemStack cursor = event.getCursor();
        int cursorOrigin = readOrigin(cursor);
        if (raw >= 36 && raw <= 39 && cursorOrigin >= 0 && cursorOrigin != raw) {
            event.setCancelled(true);
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
            player.sendMessage(Text.mini("<red>방어구 칸에는 해당 부위 원본 장비만 둘 수 있습니다.</red>"));
            return;
        }
        dirty = true;
    }

    /**
     * 드래그 전면 차단: origin 태그가 붙은 가상 아이템을 여러 슬롯에 분배하면
     * 태그가 복제되어 저장 시 레이아웃이 꼬이고, 플레이어 인벤토리로 새어나가
     * 실물 아이템처럼 유지될 수 있다(복제). 배치는 좌클릭으로만 허용한다.
     */
    @Override
    public void onDrag(InventoryDragEvent event) {
        event.setCancelled(true);
    }

    @Override
    public void onClose(InventoryCloseEvent event) {
        if (dirty) {
            save();
        }
        player.setItemOnCursor(null);
        if (!navigating && onBack != null && player.isOnline()) {
            Bukkit.getScheduler().runTask(g.plugin(), () -> {
                if (player.isOnline()) onBack.run();
            });
        }
    }

    private void save() {
        if (saved) return;
        saved = true;
        if (globalMode && !player.isOp() && !player.hasPermission("meteus.admin")) return;
        // 저장/닫기 시점에 커서에 들려 있는 가상 아이템도 인벤토리로 돌려놓는다.
        // (저장 직후 커서를 비우면 그 아이템의 배치 변경이 통째로 유실된다.)
        ItemStack cursor = player.getItemOnCursor();
        int cursorOrigin = readOrigin(cursor);
        if (cursorOrigin >= 0 && !containsOrigin(cursorOrigin)) {
            int slot = cursorOrigin;
            if (slot >= 41 || inventory.getItem(slot) != null) slot = firstFreeSlot();
            if (slot >= 0) inventory.setItem(slot, cursor);
        }
        if (cursorOrigin >= 0) {
            player.setItemOnCursor(null);
        }
        Map<Integer, Integer> map = new HashMap<>();
        for (int i = 0; i < 41; i++) {
            int origin = readOrigin(inventory.getItem(i));
            if (origin >= 0) {
                if (i >= 36 && i <= 39 && origin != i) continue;
                map.put(origin, i);
            }
        }
        map.entrySet().removeIf(e -> e.getKey().equals(e.getValue()));
        if (globalMode) {
            kit.setLayout(map);
            g.kitRegistry().saveKits();
            player.sendMessage(layoutSavedMessage(kit.displayName()));
        } else {
            PlayerStats stats = g.data() != null ? g.data().get(player.getUniqueId()) : null;
            if (stats != null) {
                stats.setLayout(kit, map);
            }
            player.sendMessage(Text.mini("<gray>[킷] <white>" + Text.escape(kit.displayName())
                    + "</white> 개인 배치를 <green>저장했습니다.</green>"));
        }
    }

    private ItemStack tag(ItemStack item, int origin) {
        item.editMeta(meta -> meta.getPersistentDataContainer().set(g.originKey(), PersistentDataType.INTEGER, origin));
        return item;
    }

    private boolean containsOrigin(int origin) {
        for (int i = 0; i < 41; i++) {
            if (readOrigin(inventory.getItem(i)) == origin) return true;
        }
        return false;
    }

    private int firstFreeSlot() {
        for (int i = 0; i < 41; i++) {
            if (inventory.getItem(i) == null) return i;
        }
        return -1;
    }

    private int readOrigin(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return -1;
        Integer v = item.getItemMeta().getPersistentDataContainer().get(g.originKey(), PersistentDataType.INTEGER);
        return v == null ? -1 : v;
    }

    /** 인벤토리 제목. 킷 표시 이름은 색 코드로 해석하지 않는다. */
    public static Component layoutTitle(String displayName) {
        return Text.legacy("§8[ §9§l")
                .append(Component.text(displayName == null ? "" : displayName))
                .append(Text.legacy(" 배치 §8] §7전체 공통"));
    }

    /** 배치 초기화 안내. 표시 이름의 {@code <} 와 {@code \} 는 글자로 남긴다. */
    public static Component layoutResetMessage(String displayName) {
        return Text.mini("<gray>[킷] <white>" + Text.escape(displayName)
                + "</white> 배치를 기본값으로 초기화했습니다. <dark_gray>(전체 공통)</dark_gray>");
    }

    /** 배치 저장 안내. 표시 이름의 {@code <} 와 {@code \} 는 글자로 남긴다. */
    public static Component layoutSavedMessage(String displayName) {
        return Text.mini("<green>[킷] <white>" + Text.escape(displayName)
                + "</white> 배치를 저장했습니다. <dark_gray>(서버 전체 공통)</dark_gray>");
    }

    private ItemStack button(Material mat, String name, String lore) {
        ItemStack item = ItemStack.of(mat);
        item.editMeta(meta -> {
            meta.displayName(Text.item(name));
            meta.lore(Text.lore(lore));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
        return item;
    }

    private ItemStack pane() {
        ItemStack item = ItemStack.of(Material.GRAY_STAINED_GLASS_PANE);
        item.editMeta(meta -> {
            meta.displayName(Text.item(" "));
            meta.setHideTooltip(true);
        });
        return item;
    }
}
