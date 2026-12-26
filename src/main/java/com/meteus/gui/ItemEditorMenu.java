package com.meteus.gui;

import com.meteus.listener.ChatPromptListener;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class ItemEditorMenu extends Menu {

    @Override
    public boolean hideItemStats() { return false; }

    /** 버튼 종류. 영상 기준 배치 순서는 강화 템플릿 → 마법 부여 → 재질 변경. */
    private enum ButtonKind { ARMOR_TRIM, ENCHANT, CHANGE_TYPE, SHULKER_EDITOR }

    private final GuiServices g;
    private final Player player;
    private ItemStack targetItem;
    private final Consumer<ItemStack> onSave;
    private final Runnable onBack;
    private final ItemStack[] savedStorage = new ItemStack[36];
    private boolean storageRestored;
    private boolean saved;
    /** 하위 메뉴/이름 입력으로 이동할 때 true — onClose에서 중복 저장/재오픈을 막는다. */
    private boolean navigating;

    private static final int CENTER_SLOT = 13;
    /**
     * 영상 기준: 버튼은 5행(36~44번)의 가운데(40번)를 중심으로 2칸 간격으로 배치된다.
     * 1개 = 40, 2개 = 39·41, 3개 = 38·40·42.
     */
    private static final int BUTTON_ROW_CENTER = 40;
    private static final int BUTTON_ROW_FIRST = 36;
    private static final int BUTTON_ROW_LAST = 44;
    private static final int BACK_SLOT = 53;

    private static final int[] RING_SLOTS = {3, 4, 5, 12, 14, 21, 22, 23};

    private final Map<Integer, ButtonKind> buttonSlots = new LinkedHashMap<>();

    public ItemEditorMenu(GuiServices g, Player player, ItemStack targetItem, Consumer<ItemStack> onSave, Runnable onBack) {
        this(g, player, targetItem, onSave, onBack, null);
    }

    private ItemEditorMenu(GuiServices g, Player player, ItemStack targetItem, Consumer<ItemStack> onSave, Runnable onBack,
                           ItemStack[] existingStorage) {
        this.g = g;
        this.player = player;
        this.targetItem = targetItem != null ? targetItem.clone() : ItemStack.of(Material.AIR);
        this.onSave = onSave;
        this.onBack = onBack;
        this.inventory = Bukkit.createInventory(this, 54, Text.auto("§d✿ 아이템 에디터"));

        if (existingStorage != null) {
            for (int i = 0; i < savedStorage.length; i++) {
                savedStorage[i] = existingStorage[i] == null ? null : existingStorage[i].clone();
                player.getInventory().setItem(i, null);
            }
        } else {
            for (int i = 0; i < savedStorage.length; i++) {
                ItemStack item = player.getInventory().getItem(i);
                savedStorage[i] = item == null ? null : item.clone();
                player.getInventory().setItem(i, null);
            }
        }
        KitEditorMenu.showOriginalHotbar(player);
        build();
    }

    private void build() {
        inventory.clear();
        buttonSlots.clear();

        // 가운데 3x3 틀(하늘색 유리판)
        ItemStack ringPane = ItemStack.of(Material.LIGHT_BLUE_STAINED_GLASS_PANE);
        ringPane.editMeta(meta -> {
            meta.displayName(Text.item(" "));
            meta.setHideTooltip(true);
        });
        for (int slot : RING_SLOTS) {
            inventory.setItem(slot, ringPane);
        }

        // 편집 대상 아이템
        ItemStack centerDisplay = targetItem.clone();
        centerDisplay.editMeta(meta -> {
            List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.add(Text.item(" "));
            lore.add(Text.item("§6✎ Shift+클릭하여 이름 변경"));
            meta.lore(lore);
        });
        inventory.setItem(CENTER_SLOT, centerDisplay);

        Material mat = targetItem.getType();
        String name = mat.name();

        List<ButtonKind> buttons = new ArrayList<>();
        if (isArmor(mat)) buttons.add(ButtonKind.ARMOR_TRIM);
        if (canEnchant(mat)) buttons.add(ButtonKind.ENCHANT);
        if (canChangeMaterial(mat)) buttons.add(ButtonKind.CHANGE_TYPE);
        if (name.endsWith("SHULKER_BOX")) buttons.add(ButtonKind.SHULKER_EDITOR);

        // 40번을 가운데로 두고 좌우 대칭(2칸 간격)으로 배치한다.
        int count = buttons.size();
        for (int i = 0; i < count; i++) {
            int slot = BUTTON_ROW_CENTER + (2 * i - (count - 1));
            if (slot < BUTTON_ROW_FIRST || slot > BUTTON_ROW_LAST) continue;
            ButtonKind kind = buttons.get(i);
            buttonSlots.put(slot, kind);
            inventory.setItem(slot, createButton(kind));
        }

        // Back button
        ItemStack back = ItemStack.of(Material.BARRIER);
        back.editMeta(meta -> {
            meta.displayName(Text.item("§c◀ 뒤로가기"));
            meta.lore(List.of(Text.item("§7(변경사항이 저장됩니다)")));
        });
        inventory.setItem(BACK_SLOT, back);
    }

    private ItemStack createButton(ButtonKind kind) {
        ItemStack item = switch (kind) {
            // 영상의 실제 아이템 id는 nether_star + 커스텀 모델(강화 템플릿 모양)이다.
            // 리소스팩 없이 모양을 맞추기 위해 강화 템플릿 아이콘을 쓴다.
            case ARMOR_TRIM -> ItemStack.of(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE);
            case ENCHANT -> ItemStack.of(Material.ENCHANTING_TABLE);
            case CHANGE_TYPE -> ItemStack.of(Material.NETHERITE_SCRAP);
            case SHULKER_EDITOR -> ItemStack.of(Material.SHULKER_BOX);
        };
        item.editMeta(meta -> {
            switch (kind) {
                case ARMOR_TRIM -> meta.displayName(Text.item("§6갑옷 장식 변경"));
                case ENCHANT -> meta.displayName(Text.item("§d마법 부여"));
                case CHANGE_TYPE -> meta.displayName(Text.item("§6재질 변경"));
                case SHULKER_EDITOR -> meta.displayName(Text.item("§d셜커 상자 에디터"));
            }
        });
        return item;
    }

    private static boolean isArmor(Material mat) {
        String n = mat.name();
        return n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS")
                || n.endsWith("_BOOTS") || mat == Material.TURTLE_HELMET;
    }

    private boolean canEnchant(Material mat) {
        String n = mat.name();
        return n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS")
                || n.endsWith("_SWORD") || n.endsWith("_AXE") || n.endsWith("_PICKAXE") || n.endsWith("_SHOVEL") || n.endsWith("_HOE") || n.endsWith("_SPEAR")
                || mat == Material.BOW || mat == Material.CROSSBOW || mat == Material.TRIDENT || mat == Material.MACE
                || mat == Material.SHIELD || mat == Material.ELYTRA || mat == Material.TURTLE_HELMET;
    }

    private boolean canChangeMaterial(Material mat) {
        String n = mat.name();
        return n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS")
                || n.endsWith("_SWORD") || n.endsWith("_AXE") || n.endsWith("_PICKAXE") || n.endsWith("_SHOVEL") || n.endsWith("_HOE") || n.endsWith("_SPEAR")
                || mat == Material.TURTLE_HELMET;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;

        int raw = event.getRawSlot();
        if (raw == BACK_SLOT) {
            navigating = true;
            restoreStorage();
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1f);
            saveTarget();
            if (onBack != null) onBack.run();
            return;
        }

        // Shift click on center item to rename
        if (raw == CENTER_SLOT && event.isShiftClick()) {
            navigating = true;
            // 채팅 입력 중에는 킷/셜커/분홍 유리판 인벤토리 대신 플레이어의 실제 원래 인벤토리를 복원해 누출을 차단한다.
            KitEditorMenu.showOriginalFullInventory(player);
            player.closeInventory();
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
            ChatPromptListener.prompt(player, "아이템의 새 이름을 입력하세요 (색상 코드 & 지원, 'reset' 입력 시 기본 이름):", input -> {
                if (g.plugin() == null || !g.plugin().isEnabled()) return;
                org.bukkit.Bukkit.getScheduler().runTask(g.plugin(), () -> {
                    if (!player.isOnline()) return;
                    if (KitCustomizeSelectMenu.canCustomizeKit(g, player) != null) {
                        KitEditorMenu.finishOnQuit(player);
                        return;
                    }
                    targetItem.editMeta(meta -> {
                        if (input.equalsIgnoreCase("reset") || input.equalsIgnoreCase("초기화")) {
                            meta.displayName(null);
                        } else {
                            meta.displayName(displayNameFromChat(input));
                        }
                    });
                    saveTarget();
                    new ItemEditorMenu(g, player, targetItem, onSave, onBack, savedStorage).open(player);
                });
            }, () -> {
                if (g.plugin() == null || !g.plugin().isEnabled()) return;
                org.bukkit.Bukkit.getScheduler().runTask(g.plugin(), () -> {
                    if (!player.isOnline()) return;
                    if (KitCustomizeSelectMenu.canCustomizeKit(g, player) != null) {
                        KitEditorMenu.finishOnQuit(player);
                        return;
                    }
                    new ItemEditorMenu(g, player, targetItem, onSave, onBack, savedStorage).open(player);
                });
            });
            return;
        }

        ButtonKind kind = buttonSlots.get(raw);
        if (kind == null) return;

        switch (kind) {
            case ENCHANT -> {
                navigating = true;
                restoreStorage();
                player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.8f, 1f);
                new EnchantmentsMenu(g, player, targetItem, updated -> this.targetItem = updated, () ->
                        new ItemEditorMenu(g, player, targetItem, onSave, onBack).open(player)).open(player);
            }
            case CHANGE_TYPE -> {
                navigating = true;
                restoreStorage();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1f);
                new MaterialMenu(g, player, targetItem, updated -> this.targetItem = updated, () ->
                        new ItemEditorMenu(g, player, targetItem, onSave, onBack).open(player)).open(player);
            }
            case ARMOR_TRIM -> {
                navigating = true;
                restoreStorage();
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_NETHERITE, 0.8f, 1f);
                new ArmorTrimMenu(g, player, targetItem, updated -> this.targetItem = updated, () ->
                        new ItemEditorMenu(g, player, targetItem, onSave, onBack).open(player)).open(player);
            }
            case SHULKER_EDITOR -> {
                navigating = true;
                restoreStorage();
                player.playSound(player.getLocation(), Sound.BLOCK_SHULKER_BOX_OPEN, 0.8f, 1f);
                new ShulkerEditorMenu(g, player, targetItem, updated -> this.targetItem = updated, () ->
                        new ItemEditorMenu(g, player, targetItem, onSave, onBack).open(player)).open(player);
            }
        }
    }

    /**
     * 채팅으로 받은 아이템 이름. {@code &} 색·형식 코드만 적용하고, MiniMessage 클릭·호버·글꼴 태그는 해석하지 않는다.
     */
    public static Component displayNameFromChat(String input) {
        if (input == null) return Component.empty();
        return Text.legacy(Text.ampersandColors(input));
    }

    private void saveTarget() {
        if (onSave != null) onSave.accept(targetItem);
        saved = true;
    }

    /** 다음 틱에 다시 열 수 없는 종료 상황에서도 변경 내용을 부모 프리셋에 반영한다. */
    public void finishOnQuit() {
        navigating = true;
        restoreStorage();
        if (!saved) saveTarget();
        if (onBack != null) onBack.run();
        KitEditorMenu.closeIfStillHere(player, this);
    }

    private void restoreStorage() {
        if (storageRestored) return;
        storageRestored = true;
        for (int i = 0; i < savedStorage.length; i++) player.getInventory().setItem(i, savedStorage[i]);
    }

    @Override
    public void onClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (navigating) return;
        restoreStorage();
        // ESC/명령어로 닫혀도 편집 내용을 잃지 않고 부모(킷 에디터/프리셋)로 돌아간다.
        saveTarget();
        KitEditorMenu.scheduleParent(player, g.plugin(), onBack);
    }
}
