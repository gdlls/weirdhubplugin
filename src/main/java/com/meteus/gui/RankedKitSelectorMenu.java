package com.meteus.gui;

import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.ranked.KitRating;
import com.meteus.ranked.RankedData;
import com.meteus.ranked.RankedNotifier;
import com.meteus.ranked.RankedService;
import com.meteus.ranked.TierPolicy;
import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.List;

public final class RankedKitSelectorMenu extends Menu {

    private static final int SLOT_INFO = 4;
    private static final int SLOT_SWORD = 10;
    private static final int SLOT_AXE = 12;
    private static final int SLOT_UHC = 14;
    private static final int SLOT_POT = 16;
    private static final int SLOT_OTHERS = 22;
    private static final int SLOT_CLOSE = 26;

    private final RankedService rankedService;
    private final KitRegistry kitRegistry;
    private final Player player;

    public RankedKitSelectorMenu(RankedService rankedService, KitRegistry kitRegistry, Player player) {
        this.rankedService = rankedService;
        this.kitRegistry = kitRegistry;
        this.player = player;
        this.inventory = Bukkit.createInventory(this, 27,
                Text.mini("<dark_gray>[ <aqua><bold>랭크전 종목 선택</bold></aqua> <dark_gray>]"));
        build();
    }

    private void build() {
        ItemStack filler = pane();
        for (int i = 0; i < 27; i++) inventory.setItem(i, filler);

        RankedData data = rankedService.getOrCreate(player);
        boolean inQueue = rankedService.isInQueue(player);
        String queuedKit = inQueue ? rankedService.getQueuedKit(player.getUniqueId()) : null;

        inventory.setItem(SLOT_INFO, info());
        inventory.setItem(SLOT_SWORD, kitItem(Material.DIAMOND_SWORD, "SWORD",
                data, inQueue, "SWORD".equalsIgnoreCase(queuedKit)));
        inventory.setItem(SLOT_AXE, kitItem(Material.DIAMOND_AXE, "AXE",
                data, inQueue, "AXE".equalsIgnoreCase(queuedKit)));
        inventory.setItem(SLOT_UHC, kitItem(Material.GOLDEN_APPLE, "UHC",
                data, inQueue, "UHC".equalsIgnoreCase(queuedKit)));
        inventory.setItem(SLOT_POT, potItem(data, inQueue,
                "POT".equalsIgnoreCase(queuedKit) || "DPOT".equalsIgnoreCase(queuedKit)));

        inventory.setItem(SLOT_OTHERS, simple(Material.CHEST, "<aqua><bold>기타 종목</bold></aqua>", List.of(
                "<gray>바닐라, 네더라이트 폿(NPOT), MACE, 스모 등</gray>",
                "<gray>다른 모든 종목으로 랭크 매칭을 진행합니다.</gray>",
                "",
                "<aqua>▶ 클릭하여 기타 종목 보기</aqua>")));
        inventory.setItem(SLOT_CLOSE, simple(Material.BARRIER, "<red><bold>닫기</bold></red>", List.of()));
    }

    private ItemStack info() {
        ItemStack item = ItemStack.of(Material.NETHER_STAR);
        item.editMeta(meta -> {
            meta.displayName(Text.item("<aqua><bold>랭크전 1v1</bold></aqua>"));
            meta.lore(Text.lore(
                    "<gray>종목을 선택하면 매칭 대기열에 등록됩니다.</gray>",
                    "<gray>같은 종목을 다시 누르면 대기열이 취소됩니다.</gray>",
                    "",
                    "<gray>· 라운드: <yellow>2</yellow></gray>",
                    "<gray>· 배치 <yellow>5</yellow>판 완료 후 티어 확정</gray>"));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
        return item;
    }

    private ItemStack kitItem(Material material, String kitId, RankedData data,
                              boolean inQueue, boolean current) {
        ItemStack item = ItemStack.of(material);
        applyLore(item, kitId, data, inQueue, current);
        return item;
    }

    private ItemStack potItem(RankedData data, boolean inQueue, boolean current) {
        ItemStack item = ItemStack.of(Material.SPLASH_POTION);
        item.editMeta(PotionMeta.class, meta -> meta.setBasePotionType(PotionType.STRONG_HEALING));
        applyLore(item, "POT", data, inQueue, current);
        return item;
    }

    private void applyLore(ItemStack item, String kitId, RankedData data, boolean inQueue, boolean current) {
        Kit kit = kitRegistry.getKit(kitId);
        String display = kit != null ? kit.displayName() : kitId;
        TierPolicy.TierView view = rankedService.kitView(data, kitId);
        KitRating kr = data != null ? data.kit(kitId) : null;
        int wins = kr != null ? kr.wins() : 0;
        int losses = kr != null ? kr.losses() : 0;
        int streak = kr != null ? kr.streak() : 0;
        int waiting = rankedService.getQueueCount(kitId);

        List<String> lore = new ArrayList<>();
        lore.add("<dark_gray>────────────────</dark_gray>");
        // RankedService.startRankedMatch 는 항상 2선승제(DuelSettings.fromKit(kit, 2))로 시작한다.
        lore.add("<gray>라운드: <yellow>2</yellow></gray>");
        // 배치 전에는 "내 티어: [미배치]" 와 "배치 n/5" 가 겹치지 않도록 한 줄만 보여준다.
        if (!view.placed()) {
            lore.add("<gray>배치: <yellow>" + view.placementPlayed() + "/" + view.placementTotal() + "판</yellow></gray>");
        } else {
            lore.add("§7내 티어: " + view.uiLabelWithRating() + " §8" + view.tier().tierTitle());
            String progress = RankedNotifier.progressLine(view);
            if (!progress.isEmpty()) lore.add("<dark_gray>" + progress + "</dark_gray>");
        }
        lore.add("<gray>전적: <green>" + wins + "승</green> <red>" + losses + "패</red></gray>");
        if (streak > 0) lore.add("<gray>연승: <gold>" + streak + "연승</gold></gray>");
        lore.add("<gray>대기 인원: <yellow>" + waiting + "명</yellow></gray>");
        lore.add("");
        if (current) lore.add("<red>▶ 클릭하여 대기열 취소</red>");
        else if (inQueue) lore.add("<yellow>▶ 클릭하여 종목 변경</yellow>");
        else lore.add("<green>▶ 클릭하여 대기열 등록</green>");

        item.editMeta(meta -> {
            meta.displayName(RankedOtherKitsMenu.kitButtonName(display, kitId));
            meta.lore(Text.lore(lore.toArray(new String[0])));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;

        int slot = event.getRawSlot();
        if (slot == SLOT_CLOSE) {
            player.closeInventory();
            return;
        }
        if (slot == SLOT_OTHERS) {
            new RankedOtherKitsMenu(rankedService, kitRegistry, player).open(player);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1.2f);
            return;
        }

        String selectedKit = switch (slot) {
            case SLOT_SWORD -> "SWORD";
            case SLOT_AXE -> "AXE";
            case SLOT_UHC -> "UHC";
            case SLOT_POT -> "POT";
            default -> null;
        };
        if (selectedKit == null) return;

        player.closeInventory();
        if (rankedService.isInQueue(player)) {
            String cur = rankedService.getQueuedKit(player.getUniqueId());
            rankedService.leaveQueue(player);
            if (!selectedKit.equalsIgnoreCase(cur)) rankedService.joinQueue(player, selectedKit);
        } else {
            rankedService.joinQueue(player, selectedKit);
        }
    }

    private ItemStack simple(Material material, String name, List<String> lore) {
        ItemStack item = ItemStack.of(material);
        item.editMeta(meta -> {
            meta.displayName(Text.item(name));
            if (!lore.isEmpty()) meta.lore(Text.lore(lore.toArray(new String[0])));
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
