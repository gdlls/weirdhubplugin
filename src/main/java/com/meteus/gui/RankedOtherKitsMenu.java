package com.meteus.gui;

import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.ranked.RankedData;
import com.meteus.ranked.RankedService;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class RankedOtherKitsMenu extends Menu {

    private final RankedService rankedService;
    private final KitRegistry kitRegistry;
    private final Player player;
    private final List<Kit> otherKits = new ArrayList<>();
    private final java.util.Map<Integer, Kit> slotToKit = new java.util.HashMap<>(16);

    private static final Set<String> MAIN_KITS = Set.of("SWORD", "AXE", "UHC", "DPOT", "POT");
    private static final int[] KIT_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34
    };

    public RankedOtherKitsMenu(RankedService rankedService, KitRegistry kitRegistry, Player player) {
        this.rankedService = rankedService;
        this.kitRegistry = kitRegistry;
        this.player = player;

        for (Kit k : kitRegistry.orderedKits()) {
            if (!MAIN_KITS.contains(k.id().toUpperCase(java.util.Locale.ROOT))) {
                otherKits.add(k);
            }
        }

        this.inventory = Bukkit.createInventory(this, 45, title());
        build();
    }

    /** 창 제목. 레거시 색 코드를 글자로 보여 주지 않는다. */
    public static Component title() {
        return Text.legacy("§8[ §6§l기타 종목 랭크전 선택 §8]");
    }

    /** 종목 버튼 이름. 표시 이름과 킷 ID의 {@code <} 는 태그가 되지 않는다. */
    public static Component kitButtonName(String displayName, String kitId) {
        return Text.item("<yellow><bold>" + Text.escape(displayName)
                + "</bold></yellow> <dark_gray>(" + Text.escape(kitId) + ")</dark_gray>");
    }

    private void build() {
        ItemStack filler = MenuStyle.pane(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < 45; i++) inventory.setItem(i, filler);
        inventory.setItem(4, createItem(Material.NETHER_STAR, "§e§l기타 종목 랭크전",
                List.of("§7원하는 종목을 골라 매칭 대기열에 등록합니다.", "§7라운드: §e2")));

        RankedData data = rankedService.getOrCreate(player);
        boolean inQueue = rankedService.isInQueue(player);
        String queuedKit = inQueue ? rankedService.getQueuedKit(player.getUniqueId()) : null;

        slotToKit.clear();
        for (int i = 0; i < otherKits.size() && i < KIT_SLOTS.length; i++) {
            Kit kit = otherKits.get(i);
            String kitId = kit.id();
            com.meteus.ranked.TierPolicy.TierView view = rankedService.kitView(data, kitId);
            com.meteus.ranked.KitRating kr = data != null ? data.kit(kitId) : null;
            int wins = kr != null ? kr.wins() : 0;
            int losses = kr != null ? kr.losses() : 0;
            int streak = kr != null ? kr.streak() : 0;
            int waiting = rankedService.getQueueCount(kitId);
            boolean isCur = kitId.equalsIgnoreCase(queuedKit);

            List<String> lore = new ArrayList<>();
            lore.add("<dark_gray>────────────────</dark_gray>");
            lore.add("<gray>라운드: <yellow>2</yellow></gray>");
            // 배치 전에는 티어/배치 문구가 겹치지 않게 한 줄만 표시.
            if (!view.placed()) {
                lore.add("<gray>배치: <yellow>" + view.placementPlayed() + "/" + view.placementTotal() + "판</yellow></gray>");
            } else {
                lore.add("§7내 티어: " + view.uiLabelWithRating() + " §8" + view.tier().tierTitle());
            }
            lore.add("<gray>전적: <green>" + wins + "승</green> <red>" + losses + "패</red></gray>");
            if (streak > 0) lore.add("<gray>연승: <gold>" + streak + "연승</gold></gray>");
            lore.add("<gray>대기 인원: <yellow>" + waiting + "명</yellow></gray>");
            lore.add("");
            if (isCur) lore.add("<red>▶ 클릭하여 대기열 취소</red>");
            else lore.add("<green>▶ 클릭하여 대기열 등록</green>");

            ItemStack icon = KitIcons.of(kit);
            icon.editMeta(meta -> {
                meta.displayName(kitButtonName(kit.displayName(), kitId));
                meta.lore(Text.lore(lore.toArray(new String[0])));
                meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
            });
            inventory.setItem(KIT_SLOTS[i], icon);
            slotToKit.put(KIT_SLOTS[i], kit);
        }

        // 36번: 뒤로가기
        inventory.setItem(36, createItem(Material.ARROW, "§a◀ 메인 4종목으로 돌아가기", List.of("§7소드, 도끼, UHC, POT 선택 화면으로 복귀합니다.")));
        // 44번: 닫기
        inventory.setItem(44, createItem(Material.BARRIER, "§c닫기", null));
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;

        int slot = event.getRawSlot();
        if (slot == 44) {
            player.closeInventory();
            return;
        }

        if (slot == 36) {
            new RankedKitSelectorMenu(rankedService, kitRegistry, player).open(player);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
            return;
        }

        Kit kit = slotToKit.get(slot);
        if (kit != null) {
            String selectedKit = kit.id();
            String selectedNorm = RankedData.normalizeKit(selectedKit);
            player.closeInventory();
            if (rankedService.isInQueue(player)) {
                String cur = rankedService.getQueuedKit(player.getUniqueId());
                rankedService.leaveQueue(player);
                if (!selectedNorm.equalsIgnoreCase(cur)) {
                    rankedService.joinQueue(player, selectedKit);
                }
            } else {
                rankedService.joinQueue(player, selectedKit);
            }
        }
    }

    private ItemStack createItem(Material mat, String name, List<String> lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(com.meteus.util.Text.item(name));
            if (lore != null) {
                meta.lore(lore.stream().map(com.meteus.util.Text::item).toList());
            }
            meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
        }
        return item;
    }
}
