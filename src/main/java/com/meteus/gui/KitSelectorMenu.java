package com.meteus.gui;

import com.meteus.kit.Kit;
import com.meteus.util.Messages;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class KitSelectorMenu extends Menu {

    /** 54칸 기준 7개씩 2~3줄 (10~16, 19~25, 28~34) — 14종이면 딱 두 줄. */
    private static final int[] KIT_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34
    };

    private static final int INFO = 4;
    private static final int CUSTOMIZE = 45;
    private static final int PREV_PAGE = 47;
    private static final int CLOSE = 49;
    private static final int NEXT_PAGE = 51;

    private final GuiServices g;
    private final Player player;
    private final List<Kit> kits;
    private final Map<Integer, Kit> slotToKit = new HashMap<>(16);
    private int page = 0;

    public KitSelectorMenu(GuiServices g, Player player) {
        this.g = g;
        this.player = player;
        this.kits = g.kitRegistry().orderedKits();
        this.inventory = Bukkit.createInventory(this, 54,
                Text.mini("<dark_gray>[ <yellow><bold>킷 선택</bold></yellow> <dark_gray>]</dark_gray>"));
        build();
    }

    private void build() {
        ItemStack border = pane(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack inner = pane(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < 54; i++) {
            int row = i / 9;
            int col = i % 9;
            inventory.setItem(i, (row == 0 || row == 5 || col == 0 || col == 8) ? border : inner);
        }

        inventory.setItem(INFO, infoItem());
        int totalPages = Math.max(1, (kits.size() + KIT_SLOTS.length - 1) / KIT_SLOTS.length);
        if (page >= totalPages) page = totalPages - 1;
        if (page < 0) page = 0;

        slotToKit.clear();
        int start = page * KIT_SLOTS.length;
        for (int i = 0; i < KIT_SLOTS.length; i++) {
            int idx = start + i;
            if (idx >= kits.size()) break;
            int slot = KIT_SLOTS[i];
            Kit kit = kits.get(idx);
            inventory.setItem(slot, icon(kit));
            slotToKit.put(slot, kit);
        }

        inventory.setItem(CUSTOMIZE, button(Material.CRAFTING_TABLE,
                "<aqua><bold>개인 킷 커스터마이징</bold></aqua>",
                List.of("<gray>내 개인 슬롯 배치를 편집합니다.</gray>",
                        "<gray>/kit 또는 /킷 으로도 열 수 있습니다.</gray>",
                        "",
                        "<aqua>▶ 클릭하여 커스터마이징</aqua>")));
        if (page > 0) {
            inventory.setItem(PREV_PAGE, button(Material.ARROW, "<yellow>◀ 이전 페이지</yellow>", List.of()));
        }
        if (page < totalPages - 1) {
            inventory.setItem(NEXT_PAGE, button(Material.ARROW, "<yellow>다음 페이지 ▶</yellow>", List.of()));
        }
        inventory.setItem(CLOSE, button(Material.BARRIER, "<red><bold>닫기</bold></red>", List.of()));
    }

    private ItemStack infoItem() {
        Kit selected = g.ffa().getKit(player);
        ItemStack item = ItemStack.of(Material.BOOK);
        item.editMeta(meta -> {
            meta.displayName(Text.item("<yellow><bold>킷 선택</bold></yellow>"));
            meta.lore(List.of(
                    Text.item("<gray>연습장에서 사용할 킷을 선택합니다.</gray>"),
                    currentKitLine(selected != null ? selected.displayName() : "없음"),
                    Text.item(""),
                    Text.item("<green>▶ 좌클릭</green> <gray>킷 선택</gray>"),
                    Text.item("<yellow>▶ 우클릭</yellow> <gray>개인 배치 커스터마이징</gray>"),
                    Text.item("<red>▶ Shift+우클릭</red> <gray>개인 배치 초기화</gray>")));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
        return item;
    }

    /** 정보 아이콘의 현재 선택 줄. 표시 이름의 {@code <} 는 태그가 되지 않는다. */
    public static Component currentKitLine(String displayName) {
        return Text.item("<gray>현재 선택: <white>" + Text.escape(displayName) + "</white></gray>");
    }

    private ItemStack icon(Kit kit) {
        int count = g.ffa().kitCount(kit);
        boolean selected = kit.equals(g.ffa().getKit(player));
        ItemStack item = KitIcons.of(kit);
        // 아이콘 수량을 사용자 수로 바꿔 1~5개씩 쌓여 보이던 어수선한 표시를 없앤다.
        item.setAmount(1);
        boolean crystalPresets = "VANILLA".equalsIgnoreCase(kit.id()) || "CRYSTAL".equalsIgnoreCase(kit.id());
        item.editMeta(meta -> {
            meta.displayName(Component.text((selected ? "✔ " : "") + kit.displayName(), kit.color())
                    .decoration(TextDecoration.BOLD, TextDecoration.State.TRUE));
            List<String> lore = new java.util.ArrayList<>();
            lore.add("<dark_gray>────────────────</dark_gray>");
            if (selected) lore.add("<green>현재 선택된 킷</green>");
            lore.add("<gray>사용 중: <white>" + count + "명</white></gray>");
            lore.add("");
            lore.add("<green>▶ 좌클릭</green> <gray>킷 선택</gray>");
            lore.add(crystalPresets
                    ? "<yellow>▶ 우클릭</yellow> <gray>바닐라 프리셋 관리</gray>"
                    : "<yellow>▶ 우클릭</yellow> <gray>개인 배치 커스터마이징</gray>");
            lore.add("<red>▶ Shift+우클릭</red> <gray>개인 배치 초기화</gray>");
            meta.lore(Text.lore(lore.toArray(new String[0])));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
        return item;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;
        String blocked = g.ffa() != null
                ? g.ffa().actionRestriction(player, "킷을 변경할", false)
                : null;
        if (blocked != null) {
            player.sendMessage(Text.mini("<red>" + blocked + "</red>"));
            return;
        }

        int slot = event.getRawSlot();
        if (slot == CLOSE) {
            player.closeInventory();
            return;
        }
        if (slot == PREV_PAGE && page > 0) {
            page--;
            build();
            return;
        }
        if (slot == NEXT_PAGE) {
            int totalPages = Math.max(1, (kits.size() + KIT_SLOTS.length - 1) / KIT_SLOTS.length);
            if (page < totalPages - 1) {
                page++;
                build();
            }
            return;
        }
        if (slot == CUSTOMIZE) {
            new KitCustomizeSelectMenu(g, player).open(player);
            return;
        }

        Kit kit = slotToKit.get(slot);
        if (kit == null) return;

        if (event.isShiftClick() && event.isRightClick()) {
            var stats = g.data() != null ? g.data().get(player.getUniqueId()) : null;
            if (stats != null) stats.clearLayout(kit);
            player.sendMessage(Text.mini("<gray>[킷] <white>" + Text.escape(kit.displayName())
                    + "</white> 개인 배치를 기본값으로 초기화했습니다.</gray>"));
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1f, 1f);
            build();
        } else if (event.isRightClick()) {
            if ("VANILLA".equalsIgnoreCase(kit.id()) || "CRYSTAL".equalsIgnoreCase(kit.id())) {
                new VanillaKitsMenu(g, player, kit).open(player);
            } else {
                new KitCustomizeMenu(g, player, kit).open(player);
            }
        } else {
            g.ffa().selectKit(player, kit);
            player.closeInventory();
        }
    }

    private ItemStack button(Material material, String name, List<String> lore) {
        ItemStack item = ItemStack.of(material);
        item.editMeta(meta -> {
            meta.displayName(Text.item(name));
            if (!lore.isEmpty()) meta.lore(Text.lore(lore.toArray(new String[0])));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
        return item;
    }

    private ItemStack pane(Material material) {
        ItemStack item = ItemStack.of(material);
        item.editMeta(meta -> {
            meta.displayName(Component.empty());
            meta.setHideTooltip(true);
        });
        return item;
    }
}
