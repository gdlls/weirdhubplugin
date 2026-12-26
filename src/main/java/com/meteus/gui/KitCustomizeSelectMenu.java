package com.meteus.gui;

import com.meteus.kit.Kit;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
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

/**
 * /kit · /킷 — 개인 킷 배치 커스터마이징 진입 메뉴.
 * 여기서 저장한 배치는 플레이어 개인 DB에 저장되어 본인 경기에만 적용된다.
 */
public final class KitCustomizeSelectMenu extends Menu {

    private static final int[] KIT_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34
    };

    private static final int INFO = 4;
    private static final int PREV_PAGE = 45;
    private static final int CLOSE = 49;
    private static final int NEXT_PAGE = 53;

    private final GuiServices g;
    private final Player player;
    private final List<Kit> kits;
    private final Map<Integer, Kit> slotToKit = new HashMap<>(16);
    private int page = 0;

    public KitCustomizeSelectMenu(GuiServices g, Player player) {
        this.g = g;
        this.player = player;
        this.kits = g.kitRegistry().orderedKits();
        this.inventory = Bukkit.createInventory(this, 54,
                Text.mini("<dark_gray>[ <aqua><bold>킷 커스터마이징</bold></aqua> <dark_gray>]</dark_gray>"));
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

        ItemStack info = ItemStack.of(Material.CRAFTING_TABLE);
        info.editMeta(meta -> {
            meta.displayName(Text.item("<aqua><bold>개인 킷 커스터마이징</bold></aqua>"));
            meta.lore(Text.lore(
                    "<gray>아이템 배치를 편집할 킷을 선택하세요.</gray>",
                    "<gray>여기서 바꾼 배치는 <white>개인(내 계정)</white>에게만 적용됩니다.</gray>",
                    "",
                    "<aqua>▶ 클릭하여 편집</aqua>"));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
        inventory.setItem(INFO, info);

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

        if (page > 0) {
            ItemStack prev = ItemStack.of(Material.ARROW);
            prev.editMeta(meta -> meta.displayName(Text.item("<yellow>◀ 이전 페이지</yellow>")));
            inventory.setItem(PREV_PAGE, prev);
        }
        if (page < totalPages - 1) {
            ItemStack next = ItemStack.of(Material.ARROW);
            next.editMeta(meta -> meta.displayName(Text.item("<yellow>다음 페이지 ▶</yellow>")));
            inventory.setItem(NEXT_PAGE, next);
        }

        ItemStack close = ItemStack.of(Material.BARRIER);
        close.editMeta(meta -> meta.displayName(Text.item("<red><bold>닫기</bold></red>")));
        inventory.setItem(CLOSE, close);
    }

    /** 킷 아이콘 이름. 표시 이름은 색 태그로 해석하지 않는다. */
    public static Component kitIconName(String displayName, net.kyori.adventure.text.format.TextColor color) {
        Component name = Component.text(displayName == null ? "" : displayName);
        if (color != null) name = name.color(color);
        return name.decorate(TextDecoration.BOLD);
    }

    /** 킷 ID 줄. ID의 {@code <} 는 태그가 되지 않는다. */
    public static Component kitIdLine(String kitId) {
        return Text.item("<gray>킷 ID: <dark_gray>" + Text.escape(kitId) + "</dark_gray></gray>");
    }

    private ItemStack icon(Kit kit) {
        ItemStack item = KitIcons.of(kit);
        item.editMeta(meta -> {
            meta.displayName(kitIconName(kit.displayName(), kit.color()));
            meta.lore(java.util.List.of(
                    kitIdLine(kit.id()),
                    Text.item(""),
                    Text.item("<aqua>▶ 클릭하여 배치 편집</aqua>")));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
        return item;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;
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
        Kit kit = slotToKit.get(slot);
        if (kit == null) return;
        String blocked = canCustomizeKit(g, player);
        if (blocked != null) {
            player.sendMessage(Text.mini("<red>" + blocked + "</red>"));
            return;
        }
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1.2f);
        if ("VANILLA".equalsIgnoreCase(kit.id()) || "CRYSTAL".equalsIgnoreCase(kit.id())) {
            new VanillaKitsMenu(g, player, kit).open(player);
        } else {
            new KitCustomizeMenu(g, player, kit, false, () -> open(player)).open(player);
        }
    }

    /** 편집할 수 있으면 null, 막혀 있으면 플레이어 상태에 맞는 안내 문장. */
    static String canCustomizeKit(GuiServices g, Player player) {
        if (g.ffa() != null) {
            // 관전 중에도 킷 편집은 허용한다. 실제 전투 중일 때만 막는다.
            return g.ffa().customizeRestriction(player, "킷을 편집할");
        }
        return null;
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
