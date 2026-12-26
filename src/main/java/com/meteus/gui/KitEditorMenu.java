package com.meteus.gui;

import com.meteus.data.CustomKitData;
import com.meteus.kit.Kit;
import com.meteus.util.Messages;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.DyeColor;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class KitEditorMenu extends Menu {

    @Override
    public boolean hideItemStats() { return false; }

    private static final int SLOT_SCROLL_BANNER = 8;

    /** 카탈로그는 사이드바(9번째 열)를 비우고 2~7번째 열(6칸) x 2~4번째 행(3줄) = 18칸을 쓴다. */
    private static final int CATALOG_FIRST_COL = 1;
    private static final int CATALOG_COLS = 6;
    private static final int CATALOG_FIRST_ROW = 1;
    private static final int CATALOG_ROWS = 3;
    private static final int CATALOG_CAPACITY = CATALOG_COLS * CATALOG_ROWS;

    private static final int SLOT_ARMOR_SET = 45;
    private static final int SLOT_HELMET = 47;
    private static final int SLOT_CHESTPLATE = 48;
    private static final int SLOT_LEGGINGS = 49;
    private static final int SLOT_BOOTS = 50;
    private static final int SLOT_OFFHAND = 51;
    private static final int SLOT_BACK = 53;

    private static final NamespacedKey EDITOR_KEY = new NamespacedKey("meteus", "kit_editor_item");

    private final GuiServices g;
    private final Player player;
    private final Kit kit;
    private final int presetIndex;
    private CustomKitData customKit;
    private final Runnable onBack;

    private int activeCategory = 0; // 0=Weaponry, 1=Utilities, 2=Potions, 3=Miscellaneous
    private int categoryPage = 0;   // 0=page 1, 1=page 2
    private boolean navigatingSubMenu = false;
    private boolean cursorIsCopy;
    private boolean finished;
    private final ItemStack[] savedPlayerContents;
    private static final java.util.Map<java.util.UUID, ItemStack[]> EDITOR_INVENTORIES = new java.util.HashMap<>();
    private static final java.util.Set<java.util.UUID> FINISHING_EDITORS = new java.util.HashSet<>();
    private static final java.util.Map<java.util.UUID, Runnable> PENDING_CLOSES = new java.util.HashMap<>();

    static void scheduleParent(Player player, org.bukkit.plugin.Plugin plugin, Runnable onBack) {
        if (onBack == null || isFinishing(player) || !player.isOnline()) return;
        PENDING_CLOSES.put(player.getUniqueId(), onBack);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (PENDING_CLOSES.remove(player.getUniqueId(), onBack) && player.isOnline()) onBack.run();
        });
    }

    static boolean isFinishing(Player player) { return FINISHING_EDITORS.contains(player.getUniqueId()); }

    /**
     * 종료 순회 중에는 부모가 열린 뒤에 그 부모를 닫지 않는다.
     * 부모가 열리지 않아 아직 이 화면이면 닫아서 순회가 킷 저장과 인벤토리 복구로 가게 한다.
     */
    static void closeIfStillHere(Player player, Object menu) {
        if (!isFinishing(player)) {
            player.closeInventory();
            return;
        }
        Object holder = player.getOpenInventory().getTopInventory().getHolder();
        if (holder == menu) player.closeInventory();
    }

    static void showOriginalHotbar(Player player) {
        ItemStack[] original = EDITOR_INVENTORIES.get(player.getUniqueId());
        if (original == null) return;
        for (int i = 0; i < 9 && i < original.length; i++) {
            player.getInventory().setItem(i, original[i] == null ? null : original[i].clone());
        }
    }

    static void showOriginalFullInventory(Player player) {
        ItemStack[] original = EDITOR_INVENTORIES.get(player.getUniqueId());
        if (original == null) return;
        for (int i = 0; i < 36 && i < original.length; i++) {
            player.getInventory().setItem(i, original[i] == null ? null : original[i].clone());
        }
    }

    public static void finishOnQuit(Player player) {
        if (!EDITOR_INVENTORIES.containsKey(player.getUniqueId())) return;
        // 하위 화면의 콜백을 순서대로 확정하고 최상위 킷 저장까지 동기적으로 마친다.
        FINISHING_EDITORS.add(player.getUniqueId());
        try {
            for (int i = 0; i < 8 && EDITOR_INVENTORIES.containsKey(player.getUniqueId()); i++) {
                Object holder = player.getOpenInventory().getTopInventory().getHolder();
                if (holder instanceof ItemEditorMenu menu) menu.finishOnQuit();
                else if (holder instanceof EnchantmentsMenu menu) menu.finishOnQuit();
                else if (holder instanceof MaterialMenu menu) menu.finishOnQuit();
                else if (holder instanceof ShulkerEditorMenu menu) menu.finishOnQuit();
                else if (holder instanceof ArmorTrimMenu menu) menu.finishOnQuit();
                else if (holder instanceof KitEditorMenu) player.closeInventory();
                else if (PENDING_CLOSES.containsKey(player.getUniqueId())) {
                    PENDING_CLOSES.remove(player.getUniqueId()).run();
                } else {
                    ItemStack[] original = EDITOR_INVENTORIES.remove(player.getUniqueId());
                    if (original != null) {
                        player.getInventory().setContents(original);
                        player.setItemOnCursor(null);
                    }
                }
            }
        } finally {
            FINISHING_EDITORS.remove(player.getUniqueId());
            PENDING_CLOSES.remove(player.getUniqueId());
        }
    }

    public KitEditorMenu(GuiServices g, Player player, Kit kit, int presetIndex, Runnable onBack) {
        this.g = g;
        this.player = player;
        this.kit = kit;
        this.presetIndex = presetIndex;
        this.onBack = onBack;

        CustomKitData existing = g.data().get(player.getUniqueId()).getCustomKit(kit.id(), presetIndex);
        if (existing != null) {
            this.customKit = existing.clone();
        } else {
            this.customKit = new CustomKitData("이름 없는 킷 #" + (presetIndex + 1));
            // Populate from kit defaults respecting kit's global layout
            ItemStack[] defItems = kit.items();
            Map<Integer, Integer> defLayout = kit.layout();
            for (int i = 0; i < Math.min(36, defItems.length); i++) {
                if (defItems[i] == null) continue;
                int targetSlot = defLayout.getOrDefault(i, i);
                if (targetSlot < 0 || targetSlot >= 36 || this.customKit.getItems()[targetSlot] != null) {
                    targetSlot = i;
                }
                if (this.customKit.getItems()[targetSlot] == null) {
                    this.customKit.setItem(targetSlot, defItems[i].clone());
                }
            }
            ItemStack[] defArmor = kit.armor();
            if (defArmor != null && defArmor.length >= 4) {
                // Kit.armor: 0=helmet, 1=chestplate, 2=leggings, 3=boots
                this.customKit.setArmor(3, defArmor[0]); // helmet
                this.customKit.setArmor(2, defArmor[1]); // chestplate
                this.customKit.setArmor(1, defArmor[2]); // leggings
                this.customKit.setArmor(0, defArmor[3]); // boots
            }
            this.customKit.setOffHand(kit.offHand());
        }

        this.inventory = Bukkit.createInventory(this, 54, editorTitle(customKit.getName()));

        // 첫 진입 시에만 실제 인벤토리를 보관한다. 하위 메뉴를 거쳐도 같은 스냅샷을 쓴다.
        savedPlayerContents = EDITOR_INVENTORIES.computeIfAbsent(player.getUniqueId(), id -> cloneContents(player.getInventory().getContents()));
        setupPlayerInventory();
        buildTopCatalog();
        buildEquipmentRow();
    }

    private static ItemStack[] cloneContents(ItemStack[] contents) {
        ItemStack[] copy = new ItemStack[contents.length];
        for (int i = 0; i < contents.length; i++) copy[i] = contents[i] == null ? null : contents[i].clone();
        return copy;
    }

    private void restorePlayerContents() {
        EDITOR_INVENTORIES.remove(player.getUniqueId());
        if (!g.ffa().isInFight(player)) player.getInventory().setContents(savedPlayerContents);
    }

    private void setupPlayerInventory() {
        Inventory pInv = player.getInventory();
        pInv.clear();
        for (int i = 0; i < 36; i++) {
            ItemStack it = customKit.getItems()[i];
            if (it != null && !it.getType().isAir()) {
                pInv.setItem(i, addEditorLore(it.clone(), false));
            }
        }
    }

    private void buildTopCatalog() {
        // 카탈로그 영역(2~7열 x 2~4행)만 비운다. 1행/5행은 그대로 두어 장비 줄과 겹치지 않게 한다.
        for (int r = CATALOG_FIRST_ROW; r < CATALOG_FIRST_ROW + CATALOG_ROWS; r++) {
            for (int c = 0; c < 8; c++) {
                inventory.setItem(r * 9 + c, null);
            }
        }

        List<ItemStack> catalog = getCatalogItems(activeCategory);
        int slotIdx = 0;
        for (ItemStack it : catalog) {
            if (slotIdx >= CATALOG_CAPACITY) break;
            int row = slotIdx / CATALOG_COLS;
            int col = slotIdx % CATALOG_COLS;
            int targetSlot = (CATALOG_FIRST_ROW + row) * 9 + CATALOG_FIRST_COL + col;
            inventory.setItem(targetSlot, addCatalogLore(it.clone()));
            slotIdx++;
        }

        // 사이드바(9번째 열)
        buildSidebar();
    }

    private void buildSidebar() {
        if (categoryPage == 0) {
            // 1행 9열: 검은 배너의 초록 ↓ (다음 페이지)
            ItemStack downBanner = pageBanner(false);
            inventory.setItem(SLOT_SCROLL_BANNER, downBanner);

            inventory.setItem(17, createCategoryIcon(KitCatalog.icon(0), KitCatalog.name(0), 0));
            inventory.setItem(26, createCategoryIcon(KitCatalog.icon(1), KitCatalog.name(1), 1));
            inventory.setItem(35, createCategoryIcon(KitCatalog.icon(2), KitCatalog.name(2), 2));
        } else {
            // 1행 9열: 검은 배너의 빨강 ↑ (이전 페이지)
            ItemStack upBanner = pageBanner(true);
            inventory.setItem(SLOT_SCROLL_BANNER, upBanner);

            inventory.setItem(17, createCategoryIcon(KitCatalog.icon(3), KitCatalog.name(3), 3));
            inventory.setItem(26, null);
            inventory.setItem(35, null);
        }
    }

    /** 창 제목. 킷 이름의 {@code <} 는 색 코드로 해석하지 않는다. */
    public static Component editorTitle(String name) {
        return Text.legacy("§4✿ ")
                .append(Text.legacy("§c킷 에디터 "))
                .append(Component.text("(", NamedTextColor.DARK_GRAY))
                .append(Component.text(name == null ? "" : name, NamedTextColor.DARK_GRAY))
                .append(Component.text(")", NamedTextColor.DARK_GRAY));
    }

    /**
     * 현재 페이지에 그 카테고리가 없으면 그 페이지의 첫 카테고리를 고른다.
     * 페이지를 넘길 때 아이템 칸이 다른 페이지의 카테고리를 유지하지 않게 한다.
     */
    public static int categoryForPage(int page, int activeCategory) {
        int[] cats = KitCatalog.categoriesOnPage(page);
        for (int c : cats) {
            if (c == activeCategory) return activeCategory;
        }
        return cats.length == 0 ? activeCategory : cats[0];
    }

    static ItemStack pageBanner(boolean previous) {
        ItemStack banner = ItemStack.of(Material.BLACK_BANNER);
        banner.editMeta(BannerMeta.class, meta -> {
            DyeColor color = previous ? DyeColor.RED : DyeColor.LIME;
            meta.addPattern(new Pattern(color, PatternType.STRIPE_CENTER));
            meta.addPattern(new Pattern(color, previous ? PatternType.TRIANGLE_TOP : PatternType.TRIANGLE_BOTTOM));
            meta.displayName(Text.item(previous ? "§c↑ 이전 페이지" : "§f↓ 다음 페이지"));
        });
        return banner;
    }

    private ItemStack createCategoryIcon(ItemStack item, String name, int catIndex) {
        item.editMeta(meta -> meta.displayName(Text.item(name)));
        return item;
    }

    private void buildEquipmentRow() {
        // 45번: 영상에서 기능이 확인되지 않았으므로 사용자 요구사항 R2에 따라 빈 칸으로 유지
        inventory.setItem(SLOT_ARMOR_SET, null);

        // Armor slots (customKit.getArmor(): 3=helmet, 2=chestplate, 1=leggings, 0=boots)
        ItemStack helm = customKit.getArmor()[3];
        inventory.setItem(SLOT_HELMET, helm != null && !helm.getType().isAir() ? addEditorLore(helm.clone(), true) : emptyArmorSlot(Material.IRON_HELMET, "§7투구 슬롯"));

        ItemStack chest = customKit.getArmor()[2];
        inventory.setItem(SLOT_CHESTPLATE, chest != null && !chest.getType().isAir() ? addEditorLore(chest.clone(), true) : emptyArmorSlot(Material.IRON_CHESTPLATE, "§7흉갑 슬롯"));

        ItemStack legs = customKit.getArmor()[1];
        inventory.setItem(SLOT_LEGGINGS, legs != null && !legs.getType().isAir() ? addEditorLore(legs.clone(), true) : emptyArmorSlot(Material.IRON_LEGGINGS, "§7레깅스 슬롯"));

        ItemStack boots = customKit.getArmor()[0];
        inventory.setItem(SLOT_BOOTS, boots != null && !boots.getType().isAir() ? addEditorLore(boots.clone(), true) : emptyArmorSlot(Material.IRON_BOOTS, "§7부츠 슬롯"));

        ItemStack offhand = customKit.getOffHand();
        inventory.setItem(SLOT_OFFHAND, offhand != null && !offhand.getType().isAir() ? addEditorLore(offhand.clone(), true) : emptyArmorSlot(Material.SHIELD, "§7보조무기 슬롯"));

        // 52번은 비워 둔다(영상과 동일). 53번: 뒤로(배리어)
        ItemStack back = ItemStack.of(Material.BARRIER);
        back.editMeta(meta -> {
            meta.displayName(Text.item("§c◀ 뒤로가기"));
            meta.lore(List.of(Text.item("§7(킷이 자동 저장됩니다)")));
        });
        inventory.setItem(SLOT_BACK, back);
    }

    private ItemStack emptyArmorSlot(Material icon, String name) {
        ItemStack it = ItemStack.of(icon);
        it.editMeta(meta -> {
            meta.displayName(Text.item(name));
            meta.lore(List.of(Text.item("§8(아이템을 클릭하여 장착)")));
        });
        return it;
    }

    private List<ItemStack> getCatalogItems(int category) {
        return KitCatalog.items(category);
    }

    private ItemStack addCatalogLore(ItemStack item) {
        item.editMeta(meta -> {
            List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.add(Text.item(" "));
            lore.add(Text.item("§6ⓘ 인벤토리로 가져와 편집할 수 있습니다."));
            meta.lore(lore);
            meta.getPersistentDataContainer().set(EDITOR_KEY, PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    private static boolean isBlankLore(Component line) {
        return line == null || net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                .plainText().serialize(line).trim().isEmpty();
    }

    static ItemStack addEditorLore(ItemStack item, boolean isArmorOrOffhand) {
        if (item == null || item.getType().isAir()) return item;
        item = cleanItem(item);
        item.editMeta(meta -> {
            List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.add(Text.item(" "));
            if (isArmorOrOffhand) {
                lore.add(Text.item("§6✿ 편집: §7클릭"));
                lore.add(Text.item("§c✕ 버리기: §7Q키(Drop)"));
            } else {
                lore.add(Text.item("§6✿ 편집: §7Shift+클릭"));
                lore.add(Text.item("§d◐ 복사: §7우클릭"));
                lore.add(Text.item("§c✕ 버리기: §7Q키(Drop)"));
            }
            meta.lore(lore);
            meta.getPersistentDataContainer().set(EDITOR_KEY, PersistentDataType.BYTE, (byte) (isArmorOrOffhand ? 3 : 2));
        });
        return item;
    }

    static ItemStack cleanItem(ItemStack item) {
        if (item == null || item.getType().isAir()) return item;
        ItemStack clean = item.clone();
        clean.editMeta(meta -> {
            Byte kind = meta.getPersistentDataContainer().get(EDITOR_KEY, PersistentDataType.BYTE);
            if (kind != null && meta.hasLore()) {
                List<Component> lore = new ArrayList<>(meta.lore());
                int count = kind == 1 ? 1 : (kind == 3 ? 2 : 3);
                // 이전 버전은 장비 안내에도 2를 사용했다.
                if (kind == 2 && lore.size() >= 2) {
                    String beforeLast = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                            .plainText().serialize(lore.get(lore.size() - 2));
                    if (beforeLast.contains("Edit:") || beforeLast.contains("편집:")) count = 2;
                }
                if (lore.size() >= count) {
                    int start = lore.size() - count;
                    lore.subList(start, lore.size()).clear();
                    if (!lore.isEmpty() && isBlankLore(lore.get(lore.size() - 1))) lore.remove(lore.size() - 1);
                }
                meta.lore(lore.isEmpty() ? null : lore);
            }
            meta.getPersistentDataContainer().remove(EDITOR_KEY);
        });
        return clean;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        Inventory clickedInv = event.getClickedInventory();

        // Check if top inventory controls were clicked
        if (raw >= 0 && raw < 54) {
            // Scroll banner
            if (raw == SLOT_SCROLL_BANNER) {
                event.setCancelled(true);
                categoryPage = (categoryPage == 0) ? 1 : 0;
                activeCategory = categoryForPage(categoryPage, activeCategory);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
                buildTopCatalog();
                return;
            }

            // Categories on sidebar
            if (categoryPage == 0) {
                if (raw == 17) { event.setCancelled(true); activeCategory = 0; player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1f); buildTopCatalog(); return; }
                if (raw == 26) { event.setCancelled(true); activeCategory = 1; player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1f); buildTopCatalog(); return; }
                if (raw == 35) { event.setCancelled(true); activeCategory = 2; player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1f); buildTopCatalog(); return; }
            } else {
                if (raw == 17) { event.setCancelled(true); activeCategory = 3; player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1f); buildTopCatalog(); return; }
            }

            // Back button
            if (raw == SLOT_BACK) {
                event.setCancelled(true);
                saveAndExit();
                return;
            }

            // 45번 슬롯 클릭 시 아무 동작도 하지 않는다 (빈 칸 유지)
            if (raw == SLOT_ARMOR_SET) {
                event.setCancelled(true);
                return;
            }

            // Armor / Offhand slot editing or discarding
            if (raw == SLOT_HELMET || raw == SLOT_CHESTPLATE || raw == SLOT_LEGGINGS || raw == SLOT_BOOTS || raw == SLOT_OFFHAND) {
                event.setCancelled(true);
                int armorIdx = (raw == SLOT_HELMET) ? 3 : (raw == SLOT_CHESTPLATE) ? 2 : (raw == SLOT_LEGGINGS) ? 1 : (raw == SLOT_BOOTS) ? 0 : -1;
                ItemStack current = (armorIdx >= 0) ? customKit.getArmor()[armorIdx] : customKit.getOffHand();
                ItemStack cursor = event.getCursor();
                if (cursor != null && !cursor.getType().isAir()) {
                    if (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) return;
                    ItemStack replacement = cleanItem(cursor);
                    String type = replacement.getType().name();
                    boolean valid = switch (raw) {
                        case SLOT_HELMET -> type.endsWith("_HELMET");
                        case SLOT_CHESTPLATE -> type.endsWith("_CHESTPLATE") || replacement.getType() == Material.ELYTRA;
                        case SLOT_LEGGINGS -> type.endsWith("_LEGGINGS");
                        case SLOT_BOOTS -> type.endsWith("_BOOTS");
                        default -> true;
                    };
                    if (!valid) return;
                    if (current != null && !current.getType().isAir()) {
                        int empty = player.getInventory().firstEmpty();
                        if (empty < 0 || empty >= 36) return;
                    }
                    if (armorIdx >= 0) customKit.setArmor(armorIdx, replacement);
                    else customKit.setOffHand(replacement);
                    player.setItemOnCursor(current == null || current.getType().isAir() ? null : addEditorLore(current, false));
                    cursorIsCopy = false;
                    buildEquipmentRow();
                    return;
                }

                if (event.getClick() == ClickType.DROP || event.getClick() == ClickType.CONTROL_DROP) {
                    // Discard
                    if (armorIdx >= 0) customKit.setArmor(armorIdx, null);
                    else customKit.setOffHand(null);
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.8f, 1.5f);
                    buildEquipmentRow();
                    return;
                }

                if (current != null && !current.getType().isAir()) {
                    // Open Item Editor for armor/offhand
                    savePlayerInventoryToKit();
                    g.data().get(player.getUniqueId()).setCustomKit(kit.id(), presetIndex, customKit.clone());
                    navigatingSubMenu = true;
                    new ItemEditorMenu(g, player, cleanItem(current), updated -> {
                        if (armorIdx >= 0) customKit.setArmor(armorIdx, updated);
                        else customKit.setOffHand(updated);
                        g.data().get(player.getUniqueId()).setCustomKit(kit.id(), presetIndex, customKit.clone());
                    }, () -> {
                        new KitEditorMenu(g, player, kit, presetIndex, onBack).open(player);
                    }).open(player);
                }
                return;
            }

            // 카탈로그 아이템 클릭 -> 인벤토리로 옮겨 편집
            int row = raw / 9;
            int col = raw % 9;
            boolean inCatalog = row >= CATALOG_FIRST_ROW && row < CATALOG_FIRST_ROW + CATALOG_ROWS
                    && col >= CATALOG_FIRST_COL && col < CATALOG_FIRST_COL + CATALOG_COLS;
            if (inCatalog) {
                event.setCancelled(true);
                ItemStack catItem = inventory.getItem(raw);
                if (catItem != null && !catItem.getType().isAir()) {
                    ItemStack toGive = addEditorLore(cleanItem(catItem), false);
                    if (event.isShiftClick()) {
                        int firstEmpty = player.getInventory().firstEmpty();
                        if (firstEmpty >= 0 && firstEmpty < 36) {
                            player.getInventory().setItem(firstEmpty, toGive);
                        } else {
                            player.sendMessage(Text.auto("§c인벤토리가 가득 찼습니다."));
                        }
                    } else if ((event.getClick() == ClickType.LEFT || event.getClick() == ClickType.RIGHT)
                            && (event.getCursor() == null || event.getCursor().getType().isAir())) {
                        // 카탈로그는 무한 원본: 커서로 복사해 원하는 보관함/장비 칸에 놓는다.
                        player.setItemOnCursor(toGive);
                        cursorIsCopy = true;
                    }
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.7f, 1.2f);
                }
                return;
            }

            event.setCancelled(true);
            return;
        }

        // Interacting with player inventory
        if (clickedInv == player.getInventory()) {
            if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
                event.setCancelled(true);
                return;
            }
            int slot = event.getSlot();
            // 방어구(36~39)/왼손(40) 슬롯은 저장 대상이 아니므로 클릭을 막는다.
            // 허용하면 장비를 옮겼다가 close 시 저장/초기화 과정에서 아이템이 사라진다.
            if (slot >= 36) {
                event.setCancelled(true);
                return;
            }
            if (event.getClick() == ClickType.SWAP_OFFHAND) {
                event.setCancelled(true);
                return;
            }
            ItemStack current = player.getInventory().getItem(slot);

            // Shift-Click: Edit item
            if (event.isShiftClick() && current != null && !current.getType().isAir()
                    && (event.getCursor() == null || event.getCursor().getType().isAir())) {
                event.setCancelled(true);
                savePlayerInventoryToKit();
                g.data().get(player.getUniqueId()).setCustomKit(kit.id(), presetIndex, customKit.clone());
                navigatingSubMenu = true;
                ItemStack clean = cleanItem(current);
                new ItemEditorMenu(g, player, clean, updated -> {
                    customKit.setItem(slot, updated);
                    g.data().get(player.getUniqueId()).setCustomKit(kit.id(), presetIndex, customKit.clone());
                }, () -> {
                    new KitEditorMenu(g, player, kit, presetIndex, onBack).open(player);
                }).open(player);
                return;
            }
            if (event.isShiftClick()) {
                event.setCancelled(true);
                return;
            }

            // Right-Click: Copy item
            if (event.getClick() == ClickType.RIGHT && current != null && !current.getType().isAir()) {
                if (event.getCursor() == null || event.getCursor().getType().isAir()) {
                    event.setCancelled(true);
                    player.setItemOnCursor(current.clone());
                    cursorIsCopy = true;
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.6f, 1.4f);
                    return;
                }
            }

            if (event.getCursor() == null || event.getCursor().getType().isAir()) {
                cursorIsCopy = false;
            } else if ((event.getClick() == ClickType.LEFT || event.getClick() == ClickType.RIGHT)
                    && current != null && !current.getType().isAir()
                    && !current.isSimilar(event.getCursor())) {
                int empty = player.getInventory().firstEmpty();
                if (empty < 0 || empty >= 36) {
                    // 복사본을 놓으면 칸의 실제 아이템이 커서로 밀린다. 빈 칸이 없으면
                    // 그 아이템을 되돌릴 곳이 없어 저장할 때 사라진다.
                    event.setCancelled(true);
                    return;
                }
                cursorIsCopy = false; // placing a copy swapped a real item onto the cursor
            }

            // Drop key: Discard item
            if (event.getClick() == ClickType.DROP || event.getClick() == ClickType.CONTROL_DROP) {
                event.setCancelled(true);
                player.getInventory().setItem(slot, null);
                player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.6f, 1.6f);
                return;
            }
        } else if (raw < 0) {
            // 밖으로 던진 편집 아이템이 월드에 복제되지 않도록 버린다.
            event.setCancelled(true);
            if (event.getClick() == ClickType.LEFT || event.getClick() == ClickType.RIGHT
                    || event.getClick() == ClickType.DROP || event.getClick() == ClickType.CONTROL_DROP) {
                player.setItemOnCursor(null);
                cursorIsCopy = false;
            }
        }
    }

    private void savePlayerInventoryToKit() {
        for (int i = 0; i < 36; i++) {
            ItemStack it = player.getInventory().getItem(i);
            customKit.setItem(i, it != null && !it.getType().isAir() ? cleanItem(it) : null);
        }
    }

    private void settleCursorItem() {
        ItemStack cursor = player.getItemOnCursor();
        if (cursor != null && !cursor.getType().isAir()) {
            if (!cursorIsCopy) {
                Inventory pInv = player.getInventory();
                ItemStack remaining = cursor.clone();
                int max = remaining.getMaxStackSize();
                if (max > 1) {
                    for (int i = 0; i < 36; i++) {
                        ItemStack slot = pInv.getItem(i);
                        if (slot != null && slot.isSimilar(remaining) && slot.getAmount() < max) {
                            int move = Math.min(max - slot.getAmount(), remaining.getAmount());
                            slot.setAmount(slot.getAmount() + move);
                            pInv.setItem(i, slot);
                            int left = remaining.getAmount() - move;
                            if (left <= 0) {
                                remaining = null;
                                break;
                            }
                            remaining.setAmount(left);
                        }
                    }
                }
                if (remaining != null && remaining.getAmount() > 0) {
                    int empty = pInv.firstEmpty();
                    if (empty >= 0 && empty < 36) {
                        pInv.setItem(empty, remaining);
                    }
                }
            }
            player.setItemOnCursor(null);
            cursorIsCopy = false;
        }
    }

    private void saveAndExit() {
        // 더블클릭 등으로 두 번째 호출이 오면 이미 복원된 로비 인벤토리를 킷으로 덮어쓰므로 한 번만 실행한다.
        if (finished) return;
        finished = true;
        navigatingSubMenu = true;
        settleCursorItem();
        savePlayerInventoryToKit();
        g.data().get(player.getUniqueId()).setCustomKit(kit.id(), presetIndex, customKit.clone());
        g.data().get(player.getUniqueId()).setActivePresetIndex(kit.id(), presetIndex);
        player.sendMessage(Messages.kitSelected(customKit.getName() + " 저장 완료"));
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1.2f);
        restorePlayerContents();
        player.setItemOnCursor(null);
        if (onBack != null) onBack.run();
    }

    @Override
    public void onClose(InventoryCloseEvent event) {
        if (navigatingSubMenu || finished) return;
        finished = true;
        settleCursorItem();
        savePlayerInventoryToKit();
        g.data().get(player.getUniqueId()).setCustomKit(kit.id(), presetIndex, customKit.clone());
        g.data().get(player.getUniqueId()).setActivePresetIndex(kit.id(), presetIndex);
        restorePlayerContents();
        player.setItemOnCursor(null);
    }

    @Override
    public void onDrag(InventoryDragEvent event) {
        if (cursorIsCopy) {
            event.setCancelled(true);
            return;
        }
        int topSize = inventory.getSize();
        for (int raw : event.getRawSlots()) {
            if (raw < topSize || raw > 89) {
                event.setCancelled(true);
                return;
            }
        }
    }
}
