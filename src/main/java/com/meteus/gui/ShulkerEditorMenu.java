package com.meteus.gui;

import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.ShulkerBox;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 셜커 상자 내부 편집 화면.
 *
 * <p>영상 기준: 위 3줄은 카탈로그(킷 에디터와 동일), 4~5줄은 빈 칸, 6줄 9열은 뒤로 버튼.
 * 셜커 내용물 27칸은 <b>플레이어 인벤토리 9~35번</b>을 그대로 쓰고, 핫바(0~8번)는 분홍 유리판으로 잠근다.</p>
 */
public final class ShulkerEditorMenu extends Menu {

    @Override
    public boolean hideItemStats() { return false; }

    private final GuiServices g;
    private final Player player;
    private final ItemStack shulkerItem;
    private final Consumer<ItemStack> onSave;
    private final Runnable onBack;
    private boolean navigating;
    private boolean saved;
    private boolean settled;

    private static final int SLOT_SCROLL_BANNER = 8;
    private static final int SLOT_BACK = 53;

    private static final int CATALOG_FIRST_COL = 1;
    private static final int CATALOG_COLS = 6;
    private static final int CATALOG_FIRST_ROW = 1;
    private static final int CATALOG_ROWS = 3;
    private static final int CATALOG_CAPACITY = CATALOG_COLS * CATALOG_ROWS;

    /** 셜커 내용물이 들어가는 플레이어 인벤토리 슬롯(9~35). */
    private static final int CONTENT_FIRST = 9;
    private static final int CONTENT_LAST = 35;

    private int activeCategory = 0;
    private int categoryPage = 0;
    private boolean cursorIsCopy;

    private final ItemStack[] savedPlayerInventory = new ItemStack[36];

    public ShulkerEditorMenu(GuiServices g, Player player, ItemStack shulkerItem, Consumer<ItemStack> onSave, Runnable onBack) {
        this.g = g;
        this.player = player;
        this.shulkerItem = shulkerItem != null ? shulkerItem.clone() : ItemStack.of(Material.SHULKER_BOX);
        this.onSave = onSave;
        this.onBack = onBack;
        this.inventory = Bukkit.createInventory(this, 54, Text.auto("§d✿ 셜커 상자 에디터"));

        loadToPlayerInventory();
        lockHotbar();
        buildTopCatalog();
    }

    // ---------------------------------------------------------------- 렌더링

    private void buildTopCatalog() {
        for (int r = CATALOG_FIRST_ROW; r < CATALOG_FIRST_ROW + CATALOG_ROWS; r++) {
            for (int c = 0; c < 8; c++) {
                inventory.setItem(r * 9 + c, null);
            }
        }

        List<ItemStack> catalog = KitCatalog.items(activeCategory);
        int slotIdx = 0;
        for (ItemStack it : catalog) {
            if (slotIdx >= CATALOG_CAPACITY) break;
            int row = slotIdx / CATALOG_COLS;
            int col = slotIdx % CATALOG_COLS;
            inventory.setItem((CATALOG_FIRST_ROW + row) * 9 + CATALOG_FIRST_COL + col, addCatalogLore(it.clone()));
            slotIdx++;
        }

        buildSidebar();

        ItemStack back = ItemStack.of(Material.BARRIER);
        back.editMeta(meta -> {
            meta.displayName(Text.item("§c◀ 뒤로가기"));
            meta.lore(List.of(Text.item("§7(셜커 상자 내용물이 저장됩니다)")));
        });
        inventory.setItem(SLOT_BACK, back);
    }

    private void buildSidebar() {
        if (categoryPage == 0) {
            ItemStack downBanner = KitEditorMenu.pageBanner(false);
            inventory.setItem(SLOT_SCROLL_BANNER, downBanner);

            inventory.setItem(17, categoryIcon(KitCatalog.icon(0), 0));
            inventory.setItem(26, categoryIcon(KitCatalog.icon(1), 1));
            inventory.setItem(35, categoryIcon(KitCatalog.icon(2), 2));
        } else {
            ItemStack upBanner = KitEditorMenu.pageBanner(true);
            inventory.setItem(SLOT_SCROLL_BANNER, upBanner);

            inventory.setItem(17, categoryIcon(KitCatalog.icon(3), 3));
            inventory.setItem(26, null);
            inventory.setItem(35, null);
        }
    }

    private ItemStack categoryIcon(ItemStack item, int catIndex) {
        item.editMeta(meta -> {
            meta.displayName(Text.item(KitCatalog.name(catIndex)));
        });
        return item;
    }

    private ItemStack addCatalogLore(ItemStack item) {
        item.editMeta(meta -> {
            List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.add(Text.item(" "));
        lore.add(Text.item("§6ⓘ 인벤토리로 가져와 편집할 수 있습니다."));
            meta.lore(lore);
            meta.getPersistentDataContainer().set(new org.bukkit.NamespacedKey("meteus", "kit_editor_item"),
                    org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    // ------------------------------------------------------- 내용물 <-> 인벤토리

    private void loadToPlayerInventory() {
        Inventory pInv = player.getInventory();
        for (int i = 0; i < 36; i++) {
            savedPlayerInventory[i] = pInv.getItem(i);
            pInv.setItem(i, null);
        }
        if (shulkerItem.getItemMeta() instanceof BlockStateMeta bsm && bsm.getBlockState() instanceof ShulkerBox box) {
            ItemStack[] contents = box.getInventory().getContents();
            for (int i = 0; i < Math.min(27, contents.length); i++) {
                if (contents[i] != null && !contents[i].getType().isAir()) {
                    pInv.setItem(CONTENT_FIRST + i, addEditorLore(contents[i].clone()));
                }
            }
        }
    }

    private void lockHotbar() {
        ItemStack locked = ItemStack.of(Material.PINK_STAINED_GLASS_PANE);
        locked.editMeta(meta -> {
            meta.displayName(Text.item(" "));
            meta.setHideTooltip(true);
        });
        for (int i = 0; i < 9; i++) {
            player.getInventory().setItem(i, locked);
        }
    }

    private void saveToShulker() {
        if (!(shulkerItem.getItemMeta() instanceof BlockStateMeta bsm) || !(bsm.getBlockState() instanceof ShulkerBox box)) {
            return;
        }
        Inventory boxInv = box.getInventory();
        boxInv.clear();
        Inventory pInv = player.getInventory();
        for (int i = 0; i < 27; i++) {
            ItemStack it = pInv.getItem(CONTENT_FIRST + i);
            if (it != null && !it.getType().isAir()) {
                boxInv.setItem(i, cleanEditorLore(it.clone()));
            }
        }
        box.update();
        bsm.setBlockState(box);
        shulkerItem.setItemMeta(bsm);
    }

    private ItemStack addEditorLore(ItemStack item) {
        return KitEditorMenu.addEditorLore(item, false);
    }

    /** 편집 안내 문구만 제거하고 원래 아이템의 설명은 보존한다. */
    private ItemStack cleanEditorLore(ItemStack item) {
        return KitEditorMenu.cleanItem(item);
    }

    private void restorePlayerInventory() {
        for (int i = 0; i < 36; i++) {
            player.getInventory().setItem(i, savedPlayerInventory[i]);
        }
    }

    public static boolean isShulkerBox(Material material) {
        if (material == null) return false;
        if (material.name().endsWith("SHULKER_BOX")) return true;
        try {
            return org.bukkit.Tag.SHULKER_BOXES.isTagged(material);
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ------------------------------------------------------------- 이벤트

    @Override
    public void onClick(InventoryClickEvent event) {
        ClickType click = event.getClick();
        if (click == ClickType.NUMBER_KEY || click == ClickType.SWAP_OFFHAND) {
            event.setCancelled(true);
            return;
        }

        int raw = event.getRawSlot();
        if (event.getAction() == org.bukkit.event.inventory.InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
            return;
        }
        if (raw < 0) {
            event.setCancelled(true);
            if (click == ClickType.LEFT || click == ClickType.RIGHT || click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
                player.setItemOnCursor(null);
                cursorIsCopy = false;
            }
            return;
        }

        // 잠근 핫바 (플레이어 인벤토리 raw 81~89)
        if (raw >= 81 && raw <= 89) {
            event.setCancelled(true);
            return;
        }

        if (raw >= 0 && raw < 54) {
            // 페이지 전환
            if (raw == SLOT_SCROLL_BANNER) {
                event.setCancelled(true);
                categoryPage = categoryPage == 0 ? 1 : 0;
                activeCategory = KitEditorMenu.categoryForPage(categoryPage, activeCategory);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
                buildTopCatalog();
                return;
            }

            // 카테고리
            if (categoryPage == 0 && (raw == 17 || raw == 26 || raw == 35)) {
                event.setCancelled(true);
                activeCategory = raw == 17 ? 0 : raw == 26 ? 1 : 2;
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1f);
                buildTopCatalog();
                return;
            }
            if (categoryPage == 1 && raw == 17) {
                event.setCancelled(true);
                activeCategory = 3;
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1f);
                buildTopCatalog();
                return;
            }

            // 뒤로
            if (raw == SLOT_BACK) {
                event.setCancelled(true);
                if (player.getItemOnCursor() != null && !player.getItemOnCursor().getType().isAir()) {
                    player.sendMessage(Text.auto("§c커서의 아이템을 보관함에 놓거나 버린 뒤 저장하세요."));
                    return;
                }
                navigating = true;
                settleContents();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1f);
                saveTarget();
                if (onBack != null) onBack.run();
                return;
            }

            // 카탈로그 클릭 -> 셜커 내용물(보관함)로 이동
            int row = raw / 9;
            int col = raw % 9;
            boolean inCatalog = row >= CATALOG_FIRST_ROW && row < CATALOG_FIRST_ROW + CATALOG_ROWS
                    && col >= CATALOG_FIRST_COL && col < CATALOG_FIRST_COL + CATALOG_COLS;
            if (inCatalog) {
                event.setCancelled(true);
                ItemStack catItem = inventory.getItem(raw);
                if (catItem != null && !catItem.getType().isAir()) {
                    if (isShulkerBox(catItem.getType())) {
                        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                        player.sendMessage(Text.auto("§c셜커 상자 안에는 다른 셜커 상자를 넣을 수 없습니다."));
                        return;
                    }
                    ItemStack toGive = addEditorLore(cleanEditorLore(catItem.clone()));
                    if (event.isShiftClick()) {
                        int empty = firstEmptyContentSlot();
                        if (empty >= 0) player.getInventory().setItem(empty, toGive);
                        else player.sendMessage(Text.auto("§c보관함이 가득 찼습니다."));
                    } else if ((click == ClickType.LEFT || click == ClickType.RIGHT)
                            && (event.getCursor() == null || event.getCursor().getType().isAir())) {
                        player.setItemOnCursor(toGive);
                        cursorIsCopy = true;
                    }
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.7f, 1.2f);
                }
                return;
            }

            // 나머지 상단 칸은 장식/여백
            event.setCancelled(true);
            return;
        }

        // 보관함의 우클릭 복제와 버리기는 킷 에디터와 동일하다.
        if (raw >= 54 && raw <= 80) {
            ItemStack cursor = event.getCursor();
            if (cursor != null && !cursor.getType().isAir() && isShulkerBox(cursor.getType())) {
                event.setCancelled(true);
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                player.sendMessage(Text.auto("§c셜커 상자 안에는 다른 셜커 상자를 넣을 수 없습니다."));
                return;
            }
            ItemStack current = event.getCurrentItem();
            if ((click == ClickType.DROP || click == ClickType.CONTROL_DROP) && current != null) {
                event.setCancelled(true);
                player.getInventory().setItem(event.getSlot(), null);
                return;
            }
            if (click == ClickType.RIGHT && current != null && !current.getType().isAir()
                    && (event.getCursor() == null || event.getCursor().getType().isAir())) {
                event.setCancelled(true);
                player.setItemOnCursor(current.clone());
                cursorIsCopy = true;
                return;
            }
            if (event.getCursor() == null || event.getCursor().getType().isAir()) {
                cursorIsCopy = false;
            } else if ((click == ClickType.LEFT || click == ClickType.RIGHT)
                    && current != null && !current.getType().isAir()
                    && !current.isSimilar(event.getCursor())) {
                if (firstEmptyContentSlot() < 0) {
                    event.setCancelled(true);
                    return;
                }
                cursorIsCopy = false;
            }
        }

        // 보관함(셜커 내용물) 시프트 클릭 -> 아이템 편집
        if (event.isShiftClick() && raw >= 54 && raw <= 80
                && (event.getCursor() == null || event.getCursor().getType().isAir())) {
            ItemStack clicked = event.getCurrentItem();
            if (clicked != null && !clicked.getType().isAir()) {
                event.setCancelled(true);
                saveToShulker();
                navigating = true;
                int playerSlot = event.getSlot();
                new ItemEditorMenu(g, player, cleanEditorLore(clicked.clone()), updated -> {
                    player.getInventory().setItem(playerSlot, addEditorLore(updated));
                    saveToShulker();
                }, () -> {
                    restorePlayerInventory();
                    new ShulkerEditorMenu(g, player, shulkerItem, onSave, onBack).open(player);
                }).open(player);
            } else {
                event.setCancelled(true);
            }
        } else if (event.isShiftClick()) {
            event.setCancelled(true);
        }
    }

    private int firstEmptyContentSlot() {
        Inventory pInv = player.getInventory();
        for (int i = CONTENT_FIRST; i <= CONTENT_LAST; i++) {
            ItemStack it = pInv.getItem(i);
            if (it == null || it.getType().isAir()) return i;
        }
        return -1;
    }

    @Override
    public void onDrag(InventoryDragEvent event) {
        if (cursorIsCopy) {
            event.setCancelled(true);
            return;
        }
        ItemStack dragged = event.getOldCursor();
        if (dragged != null && isShulkerBox(dragged.getType())) {
            event.setCancelled(true);
            return;
        }
        for (int slot : event.getRawSlots()) {
            if (slot < 54 || (slot >= 81 && slot <= 89)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    private void settleContents() {
        if (settled) return;
        settled = true;
        returnCursorToContents();
        saveToShulker();
        restorePlayerInventory();
    }

    /**
     * 실제 커서 스택은 셜커 내용물로 되돌린 뒤 커서를 비운다.
     * 빈 칸이 없어도 커서에 남겨 두면, 이어서 복원되는 플레이어 인벤토리와 함께 킷 아이템이 남는다.
     * 복사본과 셜커 상자는 내용물에 넣지 않는다.
     */
    private void returnCursorToContents() {
        ItemStack cursor = player.getItemOnCursor();
        if (cursor != null && !cursor.getType().isAir() && !cursorIsCopy && !isShulkerBox(cursor.getType())) {
            Inventory pInv = player.getInventory();
            for (int i = CONTENT_FIRST; i <= CONTENT_LAST; i++) {
                ItemStack slot = pInv.getItem(i);
                if (slot == null || slot.getType().isAir()) {
                    pInv.setItem(i, cursor.clone());
                    cursor = null;
                    break;
                }
                int max = slot.getMaxStackSize();
                if (max > 1 && slot.isSimilar(cursor) && slot.getAmount() < max) {
                    int move = Math.min(max - slot.getAmount(), cursor.getAmount());
                    slot.setAmount(slot.getAmount() + move);
                    pInv.setItem(i, slot);
                    int left = cursor.getAmount() - move;
                    if (left <= 0) {
                        cursor = null;
                        break;
                    }
                    cursor.setAmount(left);
                }
            }
        }
        player.setItemOnCursor(null);
        cursorIsCopy = false;
    }

    private void saveTarget() {
        if (onSave != null) onSave.accept(shulkerItem);
        saved = true;
    }

    public void finishOnQuit() {
        navigating = true;
        if (!saved) {
            settleContents();
            saveTarget();
        }
        if (onBack != null) onBack.run();
        KitEditorMenu.closeIfStillHere(player, this);
    }

    @Override
    public void onClose(InventoryCloseEvent event) {
        if (navigating) return;
        settleContents();
        saveTarget();
        KitEditorMenu.scheduleParent(player, g.plugin(), onBack);
    }
}
