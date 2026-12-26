package com.meteus.test;

import com.meteus.config.FFAConfig;
import com.meteus.data.CustomKitData;
import com.meteus.data.Database;
import com.meteus.data.PlayerDataService;
import com.meteus.data.PlayerStats;
import com.meteus.game.FFAManager;
import com.meteus.gui.*;
import com.meteus.kit.Kit;
import com.meteus.social.PartyService;
import com.meteus.social.SocialConfig;
import com.meteus.social.SocialServices;
import com.meteus.kit.KitRegistry;
import com.meteus.listener.ChatPromptListener;
import com.meteus.ui.DisplayService;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.ShulkerBox;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.*;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================================
 * Tier 5 Adversarial Coverage & Hardening Test Suite (Phase 2)
 * ============================================================================
 * Focus Areas:
 * 1. Exotic click types (DOUBLE_CLICK, NUMBER_KEY, DROP, CONTROL_DROP, MIDDLE, SWAP_OFFHAND)
 * 2. Inventory drag combinations (multi-slot catalog, equipment, shulker, cross-boundary)
 * 3. Menu transition races (rapid back/forward, chat prompt active, 4-level deep unwinding)
 * 4. Memory leak verification (static maps: EDITOR_INVENTORIES, FINISHING_EDITORS, PENDING_CLOSES)
 * ============================================================================
 */
public class Tier5GuiAdversarialTest {

    private static final Logger LOG = Logger.getLogger("Tier5AdversarialTest");
    private static boolean serverInitialized = false;

    @BeforeAll
    public static void setupGlobalServer() throws Exception {
        if (!serverInitialized) {
            VanillaKitEditorTest.setupGlobalServer();
            serverInitialized = true;
        }
    }

    @BeforeEach
    public void setupTest() throws Exception {
        setupGlobalServer();
    }

    public static void main(String[] args) throws Exception {
        setupGlobalServer();
        System.out.println("==================================================================");
        System.out.println("Starting Tier 5 GUI Adversarial Test Suite...");
        System.out.println("==================================================================");

        Tier5GuiAdversarialTest suite = new Tier5GuiAdversarialTest();
        Method[] methods = Tier5GuiAdversarialTest.class.getDeclaredMethods();
        List<Method> tests = new ArrayList<>();
        for (Method m : methods) {
            if (m.isAnnotationPresent(Test.class) || m.getName().startsWith("adversarial_")) {
                tests.add(m);
            }
        }
        tests.sort(Comparator.comparing(Method::getName));

        int passed = 0;
        int failed = 0;
        List<String> failures = new ArrayList<>();

        for (Method t : tests) {
            try {
                System.out.printf("Running %s...%n", t.getName());
                suite.setupTest();
                t.invoke(suite);
                passed++;
                System.out.printf("  [PASS] %s%n", t.getName());
            } catch (Throwable err) {
                failed++;
                Throwable cause = err.getCause() != null ? err.getCause() : err;
                failures.add(t.getName() + " -> " + cause.getMessage());
                System.err.printf("  [FAIL] %s: %s%n", t.getName(), cause.getMessage());
                cause.printStackTrace(System.err);
            }
        }

        System.out.println("==================================================================");
        System.out.printf("Tier 5 Suite Result: %d PASSED, %d FAILED (Total: %d)%n",
                passed, failed, tests.size());
        System.out.println("==================================================================");

        if (failed > 0) {
            System.err.println("Failure details:");
            for (String f : failures) System.err.println(" - " + f);
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------------
    // TEST HARNESS & CONTEXT HELPERS
    // ------------------------------------------------------------------------

    private static class TestContext {
        Database db;
        PlayerDataService data;
        KitRegistry kitRegistry;
        FFAManager ffa;
        GuiServices services;
        Plugin plugin;
        Kit vanillaKit;
        Kit crystalKit;
    }

    private static TestContext createTestContext() throws Exception {
        TestContext ctx = new TestContext();
        File dir = Files.createTempDirectory("meteus-tier5-test").toFile();
        dir.deleteOnExit();

        ctx.db = new Database(LOG);
        ctx.db.init(new File(dir, "stats.db").getAbsolutePath());

        ctx.plugin = (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getLogger" -> LOG;
                    case "isEnabled" -> true;
                    case "getName" -> "meteus";
                    case "namespace" -> "meteus";
                    case "getDataFolder" -> dir;
                    default -> null;
                }
        );

        ctx.data = new PlayerDataService(ctx.db, ctx.plugin);
        ctx.kitRegistry = new KitRegistry(ctx.plugin);

        ctx.vanillaKit = new Kit("VANILLA");
        ctx.vanillaKit.setDisplayName("Vanilla");
        ctx.vanillaKit.setIcon(Material.DIAMOND_SWORD);

        ctx.crystalKit = new Kit("CRYSTAL");
        ctx.crystalKit.setDisplayName("Crystal");
        ctx.crystalKit.setIcon(Material.END_CRYSTAL);

        Method putKit = KitRegistry.class.getDeclaredMethod("putKit", Kit.class);
        putKit.setAccessible(true);
        putKit.invoke(ctx.kitRegistry, ctx.vanillaKit);
        putKit.invoke(ctx.kitRegistry, ctx.crystalKit);

        FFAConfig config = new FFAConfig(new YamlConfiguration());
        DisplayService displays = new DisplayService(config);

        ctx.ffa = new FFAManager(ctx.plugin, config, ctx.kitRegistry, null, ctx.data, displays, null, null);
        ctx.services = GuiServices.create(ctx.plugin, ctx.kitRegistry, ctx.ffa, ctx.data, null);

        return ctx;
    }

    private static class MockPlayerData {
        final UUID uuid = UUID.randomUUID();
        final String name = "AdversarialTester";
        boolean isOnline = true;
        ItemStack cursor;
        InventoryView openView;
        final List<Component> messages = new ArrayList<>();
        final List<Sound> sounds = new ArrayList<>();
        final ItemStack[] storage = new ItemStack[41]; // 0..35 main, 36..39 armor, 40 offhand

        PlayerInventory playerInventory;
        Player player;
    }

    private static MockPlayerData createPlayerWithLobbyItems() {
        MockPlayerData data = new MockPlayerData();

        data.playerInventory = (PlayerInventory) Proxy.newProxyInstance(
                PlayerInventory.class.getClassLoader(),
                new Class<?>[]{PlayerInventory.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    return switch (name) {
                        case "getSize" -> 41;
                        case "getItem" -> {
                            int slot = (Integer) args[0];
                            if (slot < 0 || slot >= 41) yield null;
                            yield data.storage[slot] != null ? data.storage[slot].clone() : null;
                        }
                        case "setItem" -> {
                            int slot = (Integer) args[0];
                            if (slot >= 0 && slot < 41) {
                                ItemStack it = (ItemStack) args[1];
                                data.storage[slot] = it != null ? it.clone() : null;
                            }
                            yield null;
                        }
                        case "getContents" -> {
                            ItemStack[] copy = new ItemStack[41];
                            for (int i = 0; i < 41; i++) copy[i] = data.storage[i] != null ? data.storage[i].clone() : null;
                            yield copy;
                        }
                        case "setContents" -> {
                            ItemStack[] newContents = (ItemStack[]) args[0];
                            for (int i = 0; i < 41; i++) {
                                data.storage[i] = (newContents != null && i < newContents.length && newContents[i] != null) ? newContents[i].clone() : null;
                            }
                            yield null;
                        }
                        case "getArmorContents" -> {
                            ItemStack[] arm = new ItemStack[4];
                            for (int i = 0; i < 4; i++) arm[i] = data.storage[36 + i] != null ? data.storage[36 + i].clone() : null;
                            yield arm;
                        }
                        case "setArmorContents" -> {
                            ItemStack[] arm = (ItemStack[]) args[0];
                            for (int i = 0; i < 4; i++) {
                                data.storage[36 + i] = (arm != null && i < arm.length && arm[i] != null) ? arm[i].clone() : null;
                            }
                            yield null;
                        }
                        case "getHelmet" -> data.storage[39];
                        case "setHelmet" -> { data.storage[39] = (ItemStack) args[0]; yield null; }
                        case "getChestplate" -> data.storage[38];
                        case "setChestplate" -> { data.storage[38] = (ItemStack) args[0]; yield null; }
                        case "getLeggings" -> data.storage[37];
                        case "setLeggings" -> { data.storage[37] = (ItemStack) args[0]; yield null; }
                        case "getBoots" -> data.storage[36];
                        case "setBoots" -> { data.storage[36] = (ItemStack) args[0]; yield null; }
                        case "getItemInOffHand" -> data.storage[40];
                        case "setItemInOffHand" -> { data.storage[40] = (ItemStack) args[0]; yield null; }
                        case "firstEmpty" -> {
                            for (int i = 0; i < 36; i++) {
                                if (data.storage[i] == null || data.storage[i].getType().isAir()) yield i;
                            }
                            yield -1;
                        }
                        case "clear" -> {
                            Arrays.fill(data.storage, null);
                            yield null;
                        }
                        default -> null;
                    };
                }
        );

        data.player = (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    return switch (name) {
                        case "getUniqueId" -> data.uuid;
                        case "getName" -> data.name;
                        case "isOnline" -> data.isOnline;
                        case "isDead" -> false;
                        case "getGameMode" -> GameMode.SURVIVAL;
                        case "getInventory" -> data.playerInventory;
                        case "getItemOnCursor" -> data.cursor;
                        case "setItemOnCursor" -> {
                            data.cursor = (ItemStack) args[0];
                            yield null;
                        }
                        case "getOpenInventory" -> data.openView != null ? data.openView : createMockView(data.playerInventory, data.playerInventory, data.player);
                        case "openInventory" -> {
                            Inventory top = (Inventory) args[0];
                            data.openView = createMockView(top, data.playerInventory, data.player);
                            yield data.openView;
                        }
                        case "closeInventory" -> {
                            if (data.openView != null && data.openView.getTopInventory() != null) {
                                Inventory top = data.openView.getTopInventory();
                                if (top.getHolder() instanceof Menu menu) {
                                    menu.onClose(new InventoryCloseEvent(data.openView, InventoryCloseEvent.Reason.PLAYER));
                                }
                            }
                            data.openView = null;
                            yield null;
                        }
                        case "sendMessage" -> {
                            if (args[0] instanceof Component c) data.messages.add(c);
                            else if (args[0] instanceof String s) data.messages.add(Text.item(s));
                            yield null;
                        }
                        case "playSound" -> {
                            if (args != null) {
                                for (Object a : args) {
                                    if (a instanceof Sound s) data.sounds.add(s);
                                }
                            }
                            yield null;
                        }
                        case "getLocation" -> new Location(null, 0, 64, 0);
                        case "equals" -> proxy == args[0];
                        case "hashCode" -> data.uuid.hashCode();
                        case "toString" -> "MockPlayer[" + data.name + "]";
                        default -> null;
                    };
                }
        );

        // Put realistic lobby items: slot 0 compass, slot 1 clock, slot 4 nether star, slot 8 chest
        data.storage[0] = ItemStack.of(Material.COMPASS);
        data.storage[1] = ItemStack.of(Material.CLOCK);
        data.storage[4] = ItemStack.of(Material.NETHER_STAR);
        data.storage[8] = ItemStack.of(Material.CHEST);

        return data;
    }

    private static InventoryView createMockView(Inventory top, Inventory bottom, Player player) {
        return (InventoryView) Proxy.newProxyInstance(
                InventoryView.class.getClassLoader(),
                new Class<?>[]{InventoryView.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getTopInventory" -> top;
                    case "getBottomInventory" -> bottom;
                    case "getPlayer" -> player;
                    case "getTitle" -> "MockView";
                    case "title" -> Component.text("MockView");
                    case "convertSlot" -> {
                        int raw = (Integer) args[0];
                        if (raw < top.getSize()) yield raw;
                        yield raw - top.getSize();
                    }
                    default -> null;
                }
        );
    }

    private static class TestClickEvent extends InventoryClickEvent {
        private final Inventory clicked;
        private final ItemStack current;
        private final ItemStack cursor;
        private final int slot;
        private final int rawSlot;
        private int hotbarButton = -1;

        TestClickEvent(InventoryView view, int rawSlot, int slot, ClickType click, InventoryAction action,
                        Inventory clicked, ItemStack current, ItemStack cursor) {
            super(view, InventoryType.SlotType.CONTAINER, rawSlot, click, action);
            this.rawSlot = rawSlot;
            this.slot = slot;
            this.clicked = clicked;
            this.current = current;
            this.cursor = cursor;
        }

        public void setHotbarButton(int btn) { this.hotbarButton = btn; }
        @Override public int getHotbarButton() { return hotbarButton; }
        @Override public Inventory getClickedInventory() { return clicked; }
        @Override public ItemStack getCurrentItem() { return current; }
        @Override public ItemStack getCursor() { return cursor; }
        @Override public int getSlot() { return slot; }
        @Override public int getRawSlot() { return rawSlot; }
    }

    private static class TestDragEvent extends InventoryDragEvent {
        private final Set<Integer> rawSlots;
        private final ItemStack oldCursor;

        TestDragEvent(InventoryView view, Set<Integer> rawSlots, ItemStack oldCursor) {
            super(view, ItemStack.of(Material.STONE), oldCursor != null ? oldCursor : ItemStack.of(Material.STONE), false, Map.of());
            this.rawSlots = rawSlots;
            this.oldCursor = oldCursor;
        }

        @Override public Set<Integer> getRawSlots() { return rawSlots; }
        @Override public ItemStack getOldCursor() { return oldCursor; }
    }

    private static TestClickEvent click(Menu menu, Player player, int rawSlot, ClickType clickType, InventoryAction action) {
        InventoryView view = player.getOpenInventory();
        assertNotNull(view, "Cannot click when player has no open inventory view");
        int topSize = view.getTopInventory().getSize();
        Inventory clickedInv = (rawSlot >= 0 && rawSlot < topSize) ? view.getTopInventory() : (rawSlot >= 0 ? player.getInventory() : null);
        int slot = (rawSlot >= 0 && rawSlot < topSize) ? rawSlot : (rawSlot >= 0 ? rawSlot - topSize : -1);
        ItemStack current = (clickedInv != null && slot >= 0) ? clickedInv.getItem(slot) : null;
        ItemStack cursor = player.getItemOnCursor();

        TestClickEvent event = new TestClickEvent(view, rawSlot, slot, clickType, action, clickedInv, current, cursor);
        menu.onClick(event);
        return event;
    }

    private static TestDragEvent drag(Menu menu, Player player, Set<Integer> rawSlots, ItemStack oldCursor) {
        InventoryView view = player.getOpenInventory();
        assertNotNull(view, "Cannot drag when player has no open inventory view");
        TestDragEvent event = new TestDragEvent(view, rawSlots, oldCursor);
        menu.onDrag(event);
        return event;
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, ItemStack[]> getEditorInventories() throws Exception {
        Field f = KitEditorMenu.class.getDeclaredField("EDITOR_INVENTORIES");
        f.setAccessible(true);
        return (Map<UUID, ItemStack[]>) f.get(null);
    }

    @SuppressWarnings("unchecked")
    private static Set<UUID> getFinishingEditors() throws Exception {
        Field f = KitEditorMenu.class.getDeclaredField("FINISHING_EDITORS");
        f.setAccessible(true);
        return (Set<UUID>) f.get(null);
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, Runnable> getPendingCloses() throws Exception {
        Field f = KitEditorMenu.class.getDeclaredField("PENDING_CLOSES");
        f.setAccessible(true);
        return (Map<UUID, Runnable>) f.get(null);
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, ?> getPendingPrompts() throws Exception {
        Field f = ChatPromptListener.class.getDeclaredField("PENDING_PROMPTS");
        f.setAccessible(true);
        return (Map<UUID, ?>) f.get(null);
    }

    // ========================================================================
    // FOCUS 1: EXOTIC CLICK TYPES
    // ========================================================================

    @Test
    public void adversarial_01_KitEditor_NumberKey_OnEquipmentSlots_Cancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);

        // Top equipment slots: 47=helmet, 48=chestplate, 49=leggings, 50=boots, 51=offhand
        for (int slot : new int[]{47, 48, 49, 50, 51}) {
            TestClickEvent ev = click(menu, p.player, slot, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP);
            ev.setHotbarButton(0);
            assertTrue(ev.isCancelled(), "NumberKey swap on equipment slot " + slot + " must be cancelled!");
        }

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    @Test
    public void adversarial_02_KitEditor_NumberKey_OnCatalogAndControls_Cancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);

        // Catalog slots: 10..15, 19..24, 28..33
        int[] sampleCatalog = {10, 11, 19, 28, 33};
        for (int slot : sampleCatalog) {
            TestClickEvent ev = click(menu, p.player, slot, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP);
            ev.setHotbarButton(1);
            assertTrue(ev.isCancelled(), "NumberKey swap on catalog slot " + slot + " must be cancelled!");
        }

        // Controls: 8 (banner), 17, 26, 35 (sidebar categories), 45 (armor set), 53 (back)
        for (int slot : new int[]{8, 17, 26, 35, 45, 53}) {
            TestClickEvent ev = click(menu, p.player, slot, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP);
            ev.setHotbarButton(2);
            assertTrue(ev.isCancelled(), "NumberKey swap on control slot " + slot + " must be cancelled!");
        }

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    @Test
    public void adversarial_03_KitEditor_SwapOffhand_BlockedEverywhere() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);

        // Armor slot, catalog slot, control slot, and player inventory slot (e.g. 54)
        for (int slot : new int[]{47, 10, 53, 54, 60, 80}) {
            TestClickEvent ev = click(menu, p.player, slot, ClickType.SWAP_OFFHAND, InventoryAction.HOTBAR_SWAP);
            assertTrue(ev.isCancelled(), "SWAP_OFFHAND on slot " + slot + " must be cancelled!");
        }

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    @Test
    public void adversarial_04_KitEditor_CollectToCursor_DoubleClick_Cancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);

        // When COLLECT_TO_CURSOR fires in player inventory
        TestClickEvent ev = click(menu, p.player, 54, ClickType.DOUBLE_CLICK, InventoryAction.COLLECT_TO_CURSOR);
        assertTrue(ev.isCancelled(), "COLLECT_TO_CURSOR double-click in player inventory must be cancelled!");

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    @Test
    public void adversarial_05_KitEditor_DropAndControlDrop_DiscardsCleanly() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);

        // Put an item in player inventory slot 0 (raw 54)
        p.player.getInventory().setItem(0, ItemStack.of(Material.GOLDEN_APPLE, 64));

        // DROP key on slot 54
        TestClickEvent dropEv = click(menu, p.player, 54, ClickType.DROP, InventoryAction.DROP_ONE_SLOT);
        assertTrue(dropEv.isCancelled(), "Drop event in player inventory must be cancelled (handled internally)!");
        assertNull(p.player.getInventory().getItem(0), "Slot must be cleared upon drop key discard!");

        // Put item in slot 1 and CONTROL_DROP
        p.player.getInventory().setItem(1, ItemStack.of(Material.ENDER_PEARL, 16));
        TestClickEvent ctrlDropEv = click(menu, p.player, 55, ClickType.CONTROL_DROP, InventoryAction.DROP_ALL_SLOT);
        assertTrue(ctrlDropEv.isCancelled(), "CONTROL_DROP event in player inventory must be cancelled!");
        assertNull(p.player.getInventory().getItem(1), "Slot must be cleared upon control_drop discard!");

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    @Test
    public void adversarial_06_KitEditor_OutsideClick_ClearsCursorWithoutWorldDrop() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);

        p.player.setItemOnCursor(ItemStack.of(Material.NETHERITE_SWORD));
        TestClickEvent outsideEv = click(menu, p.player, -999, ClickType.LEFT, InventoryAction.DROP_ALL_CURSOR);
        assertTrue(outsideEv.isCancelled(), "Outside click must be cancelled to prevent world item drop!");
        assertNull(p.player.getItemOnCursor(), "Cursor item must be settled/cleared on outside click!");

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    @Test
    public void adversarial_07_ShulkerEditor_AllExoticClicks_CancelledOnHotbarAndOffhand() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, p.player, shulker, updated -> {}, () -> {});
        menu.open(p.player);

        // ClickType.NUMBER_KEY anywhere
        for (int raw : new int[]{10, 54, 81, 85, 89}) {
            TestClickEvent ev1 = click(menu, p.player, raw, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP);
            assertTrue(ev1.isCancelled(), "NumberKey in ShulkerEditor must be cancelled at slot " + raw);

            TestClickEvent ev2 = click(menu, p.player, raw, ClickType.SWAP_OFFHAND, InventoryAction.HOTBAR_SWAP);
            assertTrue(ev2.isCancelled(), "SWAP_OFFHAND in ShulkerEditor must be cancelled at slot " + raw);
        }

        // Locked hotbar slots: 81..89 cannot be dropped
        for (int hotbarSlot = 81; hotbarSlot <= 89; hotbarSlot++) {
            TestClickEvent dropEv = click(menu, p.player, hotbarSlot, ClickType.DROP, InventoryAction.DROP_ONE_SLOT);
            assertTrue(dropEv.isCancelled(), "DROP on locked shulker hotbar must be cancelled!");

            TestClickEvent ctrlEv = click(menu, p.player, hotbarSlot, ClickType.CONTROL_DROP, InventoryAction.DROP_ALL_SLOT);
            assertTrue(ctrlEv.isCancelled(), "CONTROL_DROP on locked shulker hotbar must be cancelled!");
        }

        // COLLECT_TO_CURSOR in ShulkerEditor
        TestClickEvent doubleEv = click(menu, p.player, 54, ClickType.DOUBLE_CLICK, InventoryAction.COLLECT_TO_CURSOR);
        assertTrue(doubleEv.isCancelled(), "COLLECT_TO_CURSOR in ShulkerEditor must be cancelled!");

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    @Test
    public void adversarial_08_SubEditors_AllClicks_Cancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();
        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);

        // ItemEditorMenu
        ItemEditorMenu itemMenu = new ItemEditorMenu(ctx.services, p.player, sword, u -> {}, () -> {});
        itemMenu.open(p.player);
        for (ClickType ct : List.of(ClickType.NUMBER_KEY, ClickType.SWAP_OFFHAND, ClickType.DOUBLE_CLICK, ClickType.DROP, ClickType.MIDDLE)) {
            TestClickEvent ev = click(itemMenu, p.player, 13, ct, InventoryAction.PICKUP_ALL);
            assertTrue(ev.isCancelled(), "ItemEditorMenu click with " + ct + " must be cancelled!");
        }
        itemMenu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));

        // EnchantmentsMenu
        EnchantmentsMenu enchMenu = new EnchantmentsMenu(ctx.services, p.player, sword, u -> {}, () -> {});
        enchMenu.open(p.player);
        for (ClickType ct : List.of(ClickType.NUMBER_KEY, ClickType.SWAP_OFFHAND, ClickType.DOUBLE_CLICK, ClickType.DROP, ClickType.MIDDLE)) {
            TestClickEvent ev = click(enchMenu, p.player, 10, ct, InventoryAction.PICKUP_ALL);
            assertTrue(ev.isCancelled(), "EnchantmentsMenu click with " + ct + " must be cancelled!");
        }
        enchMenu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));

        // MaterialMenu
        MaterialMenu matMenu = new MaterialMenu(ctx.services, p.player, sword, u -> {}, () -> {});
        matMenu.open(p.player);
        for (ClickType ct : List.of(ClickType.NUMBER_KEY, ClickType.SWAP_OFFHAND, ClickType.DOUBLE_CLICK, ClickType.DROP, ClickType.MIDDLE)) {
            TestClickEvent ev = click(matMenu, p.player, 10, ct, InventoryAction.PICKUP_ALL);
            assertTrue(ev.isCancelled(), "MaterialMenu click with " + ct + " must be cancelled!");
        }
        matMenu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));

        // ArmorTrimMenu
        ItemStack helmet = ItemStack.of(Material.NETHERITE_HELMET);
        ArmorTrimMenu trimMenu = new ArmorTrimMenu(ctx.services, p.player, helmet, u -> {}, () -> {});
        trimMenu.open(p.player);
        for (ClickType ct : List.of(ClickType.NUMBER_KEY, ClickType.SWAP_OFFHAND, ClickType.DOUBLE_CLICK, ClickType.DROP, ClickType.MIDDLE)) {
            TestClickEvent ev = click(trimMenu, p.player, 0, ct, InventoryAction.PICKUP_ALL);
            assertTrue(ev.isCancelled(), "ArmorTrimMenu click with " + ct + " must be cancelled!");
        }
        trimMenu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    // ========================================================================
    // FOCUS 2: INVENTORY DRAG COMBINATIONS
    // ========================================================================

    @Test
    public void adversarial_09_KitEditor_MultiSlotDrag_Boundaries() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);

        // 1. Dragging top catalog only
        TestDragEvent d1 = drag(menu, p.player, Set.of(10, 11, 12, 19, 20), ItemStack.of(Material.STONE));
        assertTrue(d1.isCancelled(), "Drag strictly in top catalog must be cancelled!");

        // 2. Dragging equipment slots
        TestDragEvent d2 = drag(menu, p.player, Set.of(47, 48, 49), ItemStack.of(Material.NETHERITE_HELMET));
        assertTrue(d2.isCancelled(), "Drag across equipment slots must be cancelled!");

        // 3. Boundary drag: slot 53 (barrier) and slot 54 (first player slot)
        TestDragEvent d3 = drag(menu, p.player, Set.of(53, 54), ItemStack.of(Material.STONE));
        assertTrue(d3.isCancelled(), "Cross boundary drag (53..54) must be cancelled!");

        // 4. Boundary drag: slot 0 (top corner) and slot 89 (player hotbar end)
        TestDragEvent d4 = drag(menu, p.player, Set.of(0, 89), ItemStack.of(Material.STONE));
        assertTrue(d4.isCancelled(), "Cross boundary drag (0..89) must be cancelled!");

        // 5. Drag strictly within player inventory (54..89) must be allowed
        TestDragEvent d5 = drag(menu, p.player, Set.of(54, 55, 56, 70, 85), ItemStack.of(Material.GOLDEN_APPLE));
        assertFalse(d5.isCancelled(), "Player inventory drag strictly within 54..89 must be allowed!");

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    @Test
    public void adversarial_10_ShulkerEditor_Drag_ExoticCombinations() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, p.player, shulker, u -> {}, () -> {});
        menu.open(p.player);

        // 1. Dragging a Shulker Box item into shulker storage slots (54..60) MUST be cancelled
        TestDragEvent d1 = drag(menu, p.player, Set.of(54, 55, 56), ItemStack.of(Material.RED_SHULKER_BOX));
        assertTrue(d1.isCancelled(), "Dragging a Shulker Box into Shulker storage must be cancelled!");

        // 2. Dragging into locked hotbar (81..89)
        TestDragEvent d2 = drag(menu, p.player, Set.of(81, 82, 83), ItemStack.of(Material.GOLDEN_APPLE));
        assertTrue(d2.isCancelled(), "Dragging into locked hotbar (81..89) must be cancelled!");

        // 3. Dragging spanning storage (54..80) and hotbar (81..89)
        TestDragEvent d3 = drag(menu, p.player, Set.of(80, 81), ItemStack.of(Material.GOLDEN_APPLE));
        assertTrue(d3.isCancelled(), "Boundary drag spanning storage (80) and locked hotbar (81) must be cancelled!");

        // 4. Dragging spanning catalog (< 54) and storage (54..80)
        TestDragEvent d4 = drag(menu, p.player, Set.of(50, 54), ItemStack.of(Material.GOLDEN_APPLE));
        assertTrue(d4.isCancelled(), "Boundary drag spanning catalog and storage must be cancelled!");

        // 5. Drag strictly within shulker storage (54..80) must be allowed
        TestDragEvent d5 = drag(menu, p.player, Set.of(54, 55, 56, 75, 80), ItemStack.of(Material.GOLDEN_APPLE));
        assertFalse(d5.isCancelled(), "Drag strictly within shulker storage (54..80) must be allowed!");

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    // ========================================================================
    // FOCUS 3: MENU TRANSITION RACES & NESTED UNWINDING
    // ========================================================================

    @Test
    public void adversarial_11_KitEditor_RapidDoubleClickBack_PreservesKitData() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        // Preset 0 has initial diamond sword
        CustomKitData initialData = new CustomKitData("TestPreset");
        initialData.setItem(0, ItemStack.of(Material.DIAMOND_SWORD));
        ctx.data.get(p.uuid).setCustomKit(ctx.vanillaKit.id(), 0, initialData);

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);

        // Edit item at slot 0: place Netherite Sword
        p.player.getInventory().setItem(0, ItemStack.of(Material.NETHERITE_SWORD));

        // Rapid click 1: slot 53 (Back / Save)
        click(menu, p.player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        // Rapid click 2: slot 53 (fired again in same tick or packet burst)
        click(menu, p.player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        // Verify that custom kit preset does NOT contain lobby COMPASS at slot 0!
        CustomKitData savedKit = ctx.data.get(p.uuid).getCustomKit(ctx.vanillaKit.id(), 0);
        assertNotNull(savedKit, "Saved kit must not be null");
        ItemStack slot0 = savedKit.getItems()[0];
        assertNotNull(slot0, "Slot 0 must not be null");
        assertNotEquals(Material.COMPASS, slot0.getType(),
                "CRITICAL BUG: Double clicking Back must NEVER overwrite custom kit with restored lobby items!");
        assertEquals(Material.NETHERITE_SWORD, slot0.getType(),
                "Saved kit must preserve edited NETHERITE_SWORD!");
    }

    @Test
    public void adversarial_12_ChatPrompt_QuitWhilePromptActive_CleansUp() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        ItemStack item = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu itemMenu = new ItemEditorMenu(ctx.services, p.player, item, u -> {}, () -> {});
        itemMenu.open(p.player);

        // Shift click center item (slot 13) to trigger chat rename
        click(itemMenu, p.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        // Chat prompt is now active
        assertTrue(getPendingPrompts().containsKey(p.uuid), "Prompt must be registered for player");

        // Player disconnects while prompt is active
        ChatPromptListener.cancelPrompt(p.player);
        KitEditorMenu.finishOnQuit(p.player);

        assertFalse(getPendingPrompts().containsKey(p.uuid), "Pending prompt must be removed on quit");
        assertFalse(getEditorInventories().containsKey(p.uuid), "Editor inventories must be cleaned up on quit");
    }

    @Test
    public void adversarial_13_NestedUnwinding_4LevelsDeep_OnQuit() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        // Level 1: KitEditorMenu
        KitEditorMenu kitMenu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        kitMenu.open(p.player);
        assertTrue(getEditorInventories().containsKey(p.uuid), "Level 1: KitEditorMenu registered in EDITOR_INVENTORIES");

        // Prepare Shulker item with an inner Diamond Sword
        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        BlockStateMeta bsm = (BlockStateMeta) shulker.getItemMeta();
        ShulkerBox box = (ShulkerBox) bsm.getBlockState();
        box.getInventory().setItem(0, ItemStack.of(Material.DIAMOND_SWORD));
        bsm.setBlockState(box);
        shulker.setItemMeta(bsm);

        // Level 2: ItemEditorMenu for Shulker Box
        ItemEditorMenu shulkerItemEditor = new ItemEditorMenu(ctx.services, p.player, shulker, updatedShulker -> {
            p.player.getInventory().setItem(0, updatedShulker);
        }, () -> kitMenu.open(p.player));
        shulkerItemEditor.open(p.player);

        // Level 3: ShulkerEditorMenu (entering shulker contents)
        ShulkerEditorMenu shulkerEditor = new ShulkerEditorMenu(ctx.services, p.player, shulker, updatedShulker -> {
            p.player.getInventory().setItem(0, updatedShulker);
        }, () -> shulkerItemEditor.open(p.player));
        shulkerEditor.open(p.player);

        // Level 4: ItemEditorMenu for inner Diamond Sword inside shulker
        ItemStack innerSword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu innerItemEditor = new ItemEditorMenu(ctx.services, p.player, innerSword, updatedSword -> {
            // Updated sword inside shulker
            updatedSword.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);
        }, () -> shulkerEditor.open(p.player));
        innerItemEditor.open(p.player);

        assertEquals(innerItemEditor, p.player.getOpenInventory().getTopInventory().getHolder(),
                "Player must be currently 4 levels deep in sub-editors");

        // Player disconnects while 4 levels deep!
        KitEditorMenu.finishOnQuit(p.player);

        // Verify:
        // 1. Static maps are completely cleaned up
        assertFalse(getEditorInventories().containsKey(p.uuid), "EDITOR_INVENTORIES must not leak UUID key");
        assertFalse(getFinishingEditors().contains(p.uuid), "FINISHING_EDITORS must not leak UUID key");
        assertFalse(getPendingCloses().containsKey(p.uuid), "PENDING_CLOSES must not leak UUID key");

        // 2. Player's original lobby inventory is restored
        assertEquals(Material.COMPASS, p.player.getInventory().getItem(0).getType(),
                "Lobby item (Compass) must be restored to player inventory slot 0 on quit!");
        assertEquals(Material.CLOCK, p.player.getInventory().getItem(1).getType(),
                "Lobby item (Clock) must be restored to player inventory slot 1 on quit!");
    }

    @Test
    public void adversarial_14_ScheduleParent_DisconnectBetweenTicks_Safety() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu kitMenu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        kitMenu.open(p.player);

        ItemEditorMenu subMenu = new ItemEditorMenu(ctx.services, p.player, ItemStack.of(Material.DIAMOND_SWORD), u -> {}, () -> {
            kitMenu.open(p.player);
        });
        subMenu.open(p.player);

        // Close subMenu with ESC (triggers scheduleParent)
        subMenu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));

        // Now player disconnects before the scheduler task runs!
        KitEditorMenu.finishOnQuit(p.player);

        assertFalse(getPendingCloses().containsKey(p.uuid), "PENDING_CLOSES must be cleaned up");
        assertFalse(getEditorInventories().containsKey(p.uuid), "EDITOR_INVENTORIES must be cleaned up");
    }

    // ========================================================================
    // FOCUS 4: MEMORY LEAK VERIFICATION
    // ========================================================================

    @Test
    public void adversarial_15_StaticMaps_NormalSaveAndExit_Clean() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);
        assertTrue(getEditorInventories().containsKey(p.uuid));

        // Normal Back click (saveAndExit)
        click(menu, p.player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertFalse(getEditorInventories().containsKey(p.uuid), "EDITOR_INVENTORIES must be clean after saveAndExit");
        assertFalse(getFinishingEditors().contains(p.uuid), "FINISHING_EDITORS must be empty");
        assertFalse(getPendingCloses().containsKey(p.uuid), "PENDING_CLOSES must be empty");
    }

    @Test
    public void adversarial_16_StaticMaps_EscClose_Clean() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);
        assertTrue(getEditorInventories().containsKey(p.uuid));

        // ESC close
        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));

        assertFalse(getEditorInventories().containsKey(p.uuid), "EDITOR_INVENTORIES must be clean after onClose");
        assertFalse(getFinishingEditors().contains(p.uuid), "FINISHING_EDITORS must be empty");
        assertFalse(getPendingCloses().containsKey(p.uuid), "PENDING_CLOSES must be empty");
    }

    @Test
    public void adversarial_17_StaticMaps_QuitFromSubEditors_Clean() throws Exception {
        TestContext ctx = createTestContext();

        // 1. Quit from ItemEditorMenu
        {
            MockPlayerData p = createPlayerWithLobbyItems();
            KitEditorMenu km = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
            km.open(p.player);
            ItemEditorMenu em = new ItemEditorMenu(ctx.services, p.player, ItemStack.of(Material.DIAMOND_SWORD), u -> {}, () -> km.open(p.player));
            em.open(p.player);
            KitEditorMenu.finishOnQuit(p.player);
            assertFalse(getEditorInventories().containsKey(p.uuid), "Clean after quit from ItemEditorMenu");
        }

        // 2. Quit from EnchantmentsMenu
        {
            MockPlayerData p = createPlayerWithLobbyItems();
            KitEditorMenu km = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
            km.open(p.player);
            EnchantmentsMenu em = new EnchantmentsMenu(ctx.services, p.player, ItemStack.of(Material.DIAMOND_SWORD), u -> {}, () -> km.open(p.player));
            em.open(p.player);
            KitEditorMenu.finishOnQuit(p.player);
            assertFalse(getEditorInventories().containsKey(p.uuid), "Clean after quit from EnchantmentsMenu");
        }

        // 3. Quit from MaterialMenu
        {
            MockPlayerData p = createPlayerWithLobbyItems();
            KitEditorMenu km = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
            km.open(p.player);
            MaterialMenu mm = new MaterialMenu(ctx.services, p.player, ItemStack.of(Material.DIAMOND_SWORD), u -> {}, () -> km.open(p.player));
            mm.open(p.player);
            KitEditorMenu.finishOnQuit(p.player);
            assertFalse(getEditorInventories().containsKey(p.uuid), "Clean after quit from MaterialMenu");
        }

        // 4. Quit from ArmorTrimMenu
        {
            MockPlayerData p = createPlayerWithLobbyItems();
            KitEditorMenu km = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
            km.open(p.player);
            ArmorTrimMenu tm = new ArmorTrimMenu(ctx.services, p.player, ItemStack.of(Material.NETHERITE_HELMET), u -> {}, () -> km.open(p.player));
            tm.open(p.player);
            KitEditorMenu.finishOnQuit(p.player);
            assertFalse(getEditorInventories().containsKey(p.uuid), "Clean after quit from ArmorTrimMenu");
        }

        // 5. Quit from ShulkerEditorMenu
        {
            MockPlayerData p = createPlayerWithLobbyItems();
            KitEditorMenu km = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
            km.open(p.player);
            ShulkerEditorMenu sm = new ShulkerEditorMenu(ctx.services, p.player, ItemStack.of(Material.SHULKER_BOX), u -> {}, () -> km.open(p.player));
            sm.open(p.player);
            KitEditorMenu.finishOnQuit(p.player);
            assertFalse(getEditorInventories().containsKey(p.uuid), "Clean after quit from ShulkerEditorMenu");
        }
    }

    @Test
    public void adversarial_18_StaticMaps_ConcurrentPlayers_ZeroLeaks() throws Exception {
        TestContext ctx = createTestContext();
        List<MockPlayerData> players = new ArrayList<>();

        for (int i = 0; i < 5; i++) {
            MockPlayerData p = createPlayerWithLobbyItems();
            players.add(p);
            KitEditorMenu km = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, i % 6, () -> {});
            km.open(p.player);
        }

        assertEquals(5, getEditorInventories().size(), "All 5 players must be tracked concurrently");

        // Player 0 saves normally
        KitEditorMenu km0 = (KitEditorMenu) players.get(0).player.getOpenInventory().getTopInventory().getHolder();
        click(km0, players.get(0).player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        // Player 1 closes via ESC
        KitEditorMenu km1 = (KitEditorMenu) players.get(1).player.getOpenInventory().getTopInventory().getHolder();
        km1.onClose(new InventoryCloseEvent(players.get(1).player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));

        // Player 2 quits directly
        KitEditorMenu.finishOnQuit(players.get(2).player);

        // Player 3 navigates to ItemEditor and quits
        ItemEditorMenu em3 = new ItemEditorMenu(ctx.services, players.get(3).player, ItemStack.of(Material.DIAMOND_SWORD), u -> {}, () -> {});
        em3.open(players.get(3).player);
        KitEditorMenu.finishOnQuit(players.get(3).player);

        // Player 4 navigates to ShulkerEditor and quits
        ShulkerEditorMenu sm4 = new ShulkerEditorMenu(ctx.services, players.get(4).player, ItemStack.of(Material.SHULKER_BOX), u -> {}, () -> {});
        sm4.open(players.get(4).player);
        KitEditorMenu.finishOnQuit(players.get(4).player);

        // Assert all static maps are completely clean
        assertTrue(getEditorInventories().isEmpty(), "EDITOR_INVENTORIES must have 0 leaks across concurrent sessions");
        assertTrue(getFinishingEditors().isEmpty(), "FINISHING_EDITORS must have 0 leaks across concurrent sessions");
        assertTrue(getPendingCloses().isEmpty(), "PENDING_CLOSES must have 0 leaks across concurrent sessions");
    }

    @Test
    public void adversarial_19_KitSelectorAndCustomize_ExoticClicks_Cancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        // KitSelectorMenu
        KitSelectorMenu selector = new KitSelectorMenu(ctx.services, p.player);
        selector.open(p.player);
        for (ClickType ct : List.of(ClickType.NUMBER_KEY, ClickType.SWAP_OFFHAND, ClickType.DOUBLE_CLICK, ClickType.DROP, ClickType.MIDDLE)) {
            TestClickEvent ev = click(selector, p.player, 10, ct, InventoryAction.PICKUP_ALL);
            assertTrue(ev.isCancelled(), "KitSelectorMenu click with " + ct + " must be cancelled!");
        }
        selector.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));

        // KitCustomizeSelectMenu
        KitCustomizeSelectMenu customizer = new KitCustomizeSelectMenu(ctx.services, p.player);
        customizer.open(p.player);
        for (ClickType ct : List.of(ClickType.NUMBER_KEY, ClickType.SWAP_OFFHAND, ClickType.DOUBLE_CLICK, ClickType.DROP, ClickType.MIDDLE)) {
            TestClickEvent ev = click(customizer, p.player, 10, ct, InventoryAction.PICKUP_ALL);
            assertTrue(ev.isCancelled(), "KitCustomizeSelectMenu click with " + ct + " must be cancelled!");
        }
        customizer.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    @Test
    public void adversarial_20_ShulkerEditor_NestedItemEditor_OnQuit_Commit() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        BlockStateMeta bsm = (BlockStateMeta) shulker.getItemMeta();
        ShulkerBox box = (ShulkerBox) bsm.getBlockState();
        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        box.getInventory().setItem(0, sword);
        bsm.setBlockState(box);
        shulker.setItemMeta(bsm);

        // Open ShulkerEditorMenu
        ShulkerEditorMenu sm = new ShulkerEditorMenu(ctx.services, p.player, shulker, u -> {}, () -> {});
        sm.open(p.player);

        // Open nested ItemEditorMenu for the sword in slot 0 (raw 54)
        ItemEditorMenu em = new ItemEditorMenu(ctx.services, p.player, sword, updated -> {
            updated.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);
            p.player.getInventory().setItem(9, updated);
        }, () -> sm.open(p.player));
        em.open(p.player);

        // Quit while nested
        KitEditorMenu.finishOnQuit(p.player);

        assertTrue(getEditorInventories().isEmpty(), "No leaks in nested shulker quit");
    }

    @Test
    public void adversarial_21_Slot45_AllClicks_And_CursorPlacements_Cancelled_RemainsNull() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);

        // 1. Initially slot 45 MUST be strictly null (empty)
        assertNull(menu.getInventory().getItem(45), "Slot 45 must be null initially");

        // 2. Test all ClickType values with empty cursor on slot 45
        ClickType[] clickTypes = {
                ClickType.LEFT, ClickType.RIGHT, ClickType.SHIFT_LEFT, ClickType.SHIFT_RIGHT,
                ClickType.WINDOW_BORDER_LEFT, ClickType.WINDOW_BORDER_RIGHT, ClickType.MIDDLE,
                ClickType.NUMBER_KEY, ClickType.DOUBLE_CLICK, ClickType.DROP, ClickType.CONTROL_DROP,
                ClickType.SWAP_OFFHAND
        };

        for (ClickType ct : clickTypes) {
            TestClickEvent ev = click(menu, p.player, 45, ct, InventoryAction.PICKUP_ALL);
            assertTrue(ev.isCancelled(), "ClickType " + ct + " on slot 45 must be cancelled!");
            assertNull(menu.getInventory().getItem(45), "Slot 45 must remain null after " + ct);
            assertTrue(p.player.getItemOnCursor() == null || p.player.getItemOnCursor().getType().isAir(),
                    "Cursor must remain empty when clicking slot 45 with " + ct);
        }

        // 3. Test placing items into slot 45 with various items on cursor
        Material[] testMaterials = {Material.DIAMOND, Material.NETHERITE_CHESTPLATE, Material.DIRT, Material.SHIELD};
        for (Material mat : testMaterials) {
            p.player.setItemOnCursor(ItemStack.of(mat, 10));
            for (ClickType ct : List.of(ClickType.LEFT, ClickType.RIGHT, ClickType.SHIFT_LEFT, ClickType.MIDDLE)) {
                TestClickEvent ev = click(menu, p.player, 45, ct, InventoryAction.PLACE_ALL);
                assertTrue(ev.isCancelled(), "Placing " + mat + " into slot 45 with " + ct + " must be cancelled!");
                assertNull(menu.getInventory().getItem(45), "Slot 45 must remain null after place attempt with " + mat);
                assertNotNull(p.player.getItemOnCursor(), "Item must not be placed into slot 45");
                assertEquals(mat, p.player.getItemOnCursor().getType());
            }
            p.player.setItemOnCursor(null);
        }

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
        assertNull(menu.getInventory().getItem(45), "Slot 45 must remain null after menu close");
    }

    @Test
    public void adversarial_22_Slot45_NumberKey_SwapOffhand_ShiftClick_Drag_Integrity() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);

        // 1. NumberKey swap on slot 45 for all hotbar buttons 0..8
        for (int button = 0; button <= 8; button++) {
            p.player.getInventory().setItem(button, ItemStack.of(Material.DIAMOND_SWORD, 1));
            TestClickEvent ev = click(menu, p.player, 45, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP);
            ev.setHotbarButton(button);
            assertTrue(ev.isCancelled(), "NumberKey (button " + button + ") on slot 45 must be cancelled!");
            assertNull(menu.getInventory().getItem(45), "Slot 45 must remain null after hotbar swap attempt");
            assertEquals(Material.DIAMOND_SWORD, p.player.getInventory().getItem(button).getType(),
                    "Hotbar item in slot " + button + " must not move to slot 45");
        }

        // 2. SWAP_OFFHAND on slot 45
        TestClickEvent offhandEv = click(menu, p.player, 45, ClickType.SWAP_OFFHAND, InventoryAction.HOTBAR_SWAP);
        assertTrue(offhandEv.isCancelled(), "SWAP_OFFHAND on slot 45 must be cancelled!");
        assertNull(menu.getInventory().getItem(45), "Slot 45 must remain null after offhand swap attempt");

        // 3. Shift-click from all 36 player inventory slots (raw 54..89)
        for (int i = 0; i < 36; i++) {
            p.player.getInventory().setItem(i, ItemStack.of(Material.GOLDEN_APPLE, 5));
            TestClickEvent shiftEv = click(menu, p.player, 54 + i, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
            assertTrue(shiftEv.isCancelled(), "Shift-click in player inventory must be cancelled from jumping to top");
            assertNull(menu.getInventory().getItem(45), "Slot 45 must remain null after shift-click from slot " + i);
            menu.open(p.player);
        }

        // 4. Drag events involving slot 45
        TestDragEvent d1 = drag(menu, p.player, Set.of(45), ItemStack.of(Material.DIAMOND_BLOCK, 10));
        assertTrue(d1.isCancelled(), "Drag on slot 45 must be cancelled!");
        assertNull(menu.getInventory().getItem(45), "Slot 45 must remain null after drag");

        TestDragEvent d2 = drag(menu, p.player, Set.of(45, 47, 48), ItemStack.of(Material.EMERALD, 10));
        assertTrue(d2.isCancelled(), "Drag on slot 45 + equipment must be cancelled!");
        assertNull(menu.getInventory().getItem(45), "Slot 45 must remain null after multi drag");

        TestDragEvent d3 = drag(menu, p.player, Set.of(45, 54), ItemStack.of(Material.GOLD_INGOT, 10));
        assertTrue(d3.isCancelled(), "Cross-boundary drag on slot 45 + 54 must be cancelled!");
        assertNull(menu.getInventory().getItem(45), "Slot 45 must remain null after cross boundary drag");

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
        assertNull(menu.getInventory().getItem(45), "Slot 45 must remain null after close");
    }

    @Test
    public void adversarial_23_ArmorTrim_NonVipPlayer_Patterns_Materials_Grindstone_Save() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        ItemStack chestplate = ItemStack.of(Material.NETHERITE_CHESTPLATE);
        final ItemStack[] savedChest = new ItemStack[1];

        // 1. Open ItemEditorMenu and verify ARMOR_TRIM button is present
        ItemEditorMenu itemMenu = new ItemEditorMenu(ctx.services, p.player, chestplate,
                updated -> savedChest[0] = updated, () -> {});
        itemMenu.open(p.player);

        ItemStack trimButton = itemMenu.getInventory().getItem(38);
        assertNotNull(trimButton, "ARMOR_TRIM button must exist for netherite chestplate");
        assertEquals(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, trimButton.getType());

        // 2. Open ArmorTrimMenu directly as a standard non-VIP player
        ArmorTrimMenu trimMenu = new ArmorTrimMenu(ctx.services, p.player, chestplate,
                updated -> savedChest[0] = updated, () -> {});
        trimMenu.open(p.player);

        assertEquals(54, trimMenu.getInventory().getSize());

        // Preview item at slot 22
        ItemStack preview = trimMenu.getInventory().getItem(22);
        assertNotNull(preview, "Slot 22 preview item must exist");
        assertTrue(preview.getItemMeta() instanceof ArmorMeta, "Preview meta must be ArmorMeta");
        ArmorMeta am = (ArmorMeta) preview.getItemMeta();
        assertNotNull(am.getTrim(), "Preview must have initial trim");

        // 3. Click through pattern slots 0..17 as standard player
        for (int slot = 0; slot < 18; slot++) {
            TestClickEvent ev = click(trimMenu, p.player, slot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertTrue(ev.isCancelled(), "Pattern slot " + slot + " click must be cancelled");
            ItemStack updatedPreview = trimMenu.getInventory().getItem(22);
            assertNotNull(updatedPreview);
            ArmorMeta updatedMeta = (ArmorMeta) updatedPreview.getItemMeta();
            assertNotNull(updatedMeta.getTrim(), "Pattern click on slot " + slot + " must set trim");
        }

        // 4. Click through material slots 27..36 as standard player
        for (int slot = 27; slot < 37; slot++) {
            TestClickEvent ev = click(trimMenu, p.player, slot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertTrue(ev.isCancelled(), "Material slot " + slot + " click must be cancelled");
            ItemStack updatedPreview = trimMenu.getInventory().getItem(22);
            assertNotNull(updatedPreview);
            ArmorMeta updatedMeta = (ArmorMeta) updatedPreview.getItemMeta();
            assertNotNull(updatedMeta.getTrim(), "Material click on slot " + slot + " must set trim");
        }

        // 5. Test Grindstone at slot 40 clears trim
        TestClickEvent grindEv = click(trimMenu, p.player, 40, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertTrue(grindEv.isCancelled(), "Grindstone click must be cancelled");
        ItemStack clearedPreview = trimMenu.getInventory().getItem(22);
        assertNotNull(clearedPreview);
        ArmorMeta clearedMeta = (ArmorMeta) clearedPreview.getItemMeta();
        assertNull(clearedMeta.getTrim(), "Grindstone must clear armor trim from preview");

        // 6. Apply a new pattern (slot 0) and material (slot 29)
        click(trimMenu, p.player, 0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        click(trimMenu, p.player, 29, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        // 7. Click Back button at slot 44 -> saves target item
        TestClickEvent backEv = click(trimMenu, p.player, 44, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertTrue(backEv.isCancelled(), "Back button click must be cancelled");
        assertNotNull(savedChest[0], "Saved chestplate must be emitted by onSave");
        assertTrue(savedChest[0].getItemMeta() instanceof ArmorMeta, "Saved meta must be ArmorMeta");
        ArmorMeta savedMeta = (ArmorMeta) savedChest[0].getItemMeta();
        assertNotNull(savedMeta.getTrim(), "Saved item must contain applied trim");
    }

    @Test
    public void adversarial_24_Shield_ItemEditor_NoBannerEditButton() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();

        ItemStack shield = ItemStack.of(Material.SHIELD);
        final ItemStack[] savedShield = new ItemStack[1];

        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, p.player, shield,
                updated -> savedShield[0] = updated, () -> {});
        menu.open(p.player);

        Inventory inv = menu.getInventory();
        assertEquals(54, inv.getSize(), "Top inventory size must be 54");

        // Verify Center Slot 13 has the shield
        ItemStack center = inv.getItem(13);
        assertNotNull(center, "Slot 13 must contain target shield");
        assertEquals(Material.SHIELD, center.getType());

        // Verify Slot 40 has ENCHANT
        ItemStack enchantBtn = inv.getItem(40);
        assertNotNull(enchantBtn, "Slot 40 must have Enchant button");
        assertEquals(Material.ENCHANTING_TABLE, enchantBtn.getType());

        // Verify Slot 53 has Back Barrier
        ItemStack backBtn = inv.getItem(53);
        assertNotNull(backBtn, "Slot 53 must have Back barrier");
        assertEquals(Material.BARRIER, backBtn.getType());

        // Inspect EVERY SINGLE SLOT in the 54-slot menu
        for (int slot = 0; slot < 54; slot++) {
            ItemStack item = inv.getItem(slot);
            if (item == null || item.getType().isAir()) continue;

            String typeName = item.getType().name();
            assertFalse(typeName.contains("BANNER"),
                    "Slot " + slot + " contains banner material: " + typeName + " (BANNER EDITING MUST BE EXCLUDED)");
            assertFalse(typeName.contains("PATTERN"),
                    "Slot " + slot + " contains pattern material: " + typeName);

            if (item.hasItemMeta()) {
                if (item.getItemMeta().hasDisplayName()) {
                    String disp = item.getItemMeta().getDisplayName().toLowerCase();
                    assertFalse(disp.contains("banner") || disp.contains("배너") || disp.contains("현수막"),
                            "Slot " + slot + " display name mentions banner: " + disp);
                }
                if (item.getItemMeta().hasLore()) {
                    for (String line : item.getItemMeta().getLore()) {
                        String lower = line.toLowerCase();
                        assertFalse(lower.contains("banner") || lower.contains("배너") || lower.contains("현수막"),
                                "Slot " + slot + " lore mentions banner: " + line);
                    }
                }
            }
        }

        // Test non-navigating slot click
        TestClickEvent paneClick = click(menu, p.player, 3, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertTrue(paneClick.isCancelled(), "Clicking frame pane must be cancelled");

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
    }

    @Test
    public void adversarial_25_PartyBattleModeClickUsesPlacedSlot() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();
        MockPlayerData p2 = createPlayerWithLobbyItems();

        Map<UUID, Player> online = new HashMap<>();
        online.put(p.uuid, p.player);
        Field serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        Server origServer = (Server) serverField.get(null);
        Server wrappedServer = (Server) Proxy.newProxyInstance(
                Server.class.getClassLoader(),
                new Class<?>[]{Server.class},
                (proxy, method, args) -> {
                    if ("getPlayer".equals(method.getName()) && args != null && args.length == 1 && args[0] instanceof UUID id) {
                        return online.get(id);
                    }
                    try {
                        return method.invoke(origServer, args);
                    } catch (java.lang.reflect.InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                }
        );
        serverField.set(null, wrappedServer);
        try {
            SocialConfig config = new SocialConfig(new YamlConfiguration());
            PartyService partyService = new PartyService(ctx.plugin, config);
            partyService.create(p.player);
            com.meteus.social.Party party = partyService.partyOf(p.player);

            var battle = new com.meteus.battle.PartyBattleService(ctx.plugin, config,
                    partyService, ctx.kitRegistry, null, ctx.ffa, null, ctx.data);
            SocialServices social = new SocialServices(ctx.plugin, null,
                    partyService, null, battle, ctx.kitRegistry, config, null);
            PartyBattleMenu menu = new PartyBattleMenu(social, p.player);
            menu.open(p.player);

            click(menu, p.player, 20, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertEquals("KIT", battleStage(menu), "슬롯 20의 랜덤 모드를 고르면 킷 단계로 가야 한다");

            click(menu, p.player, 0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertEquals("MODE", battleStage(menu));

            click(menu, p.player, 24, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertEquals("TEAM_SIZE", battleStage(menu), "슬롯 24의 리그를 고르면 팀 인원 단계로 가야 한다");

            click(menu, p.player, 19, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertEquals("TEAM_SIZE", battleStage(menu), "1인 파티에서는 1인 팀(팀 1개)으로 진행되면 안 된다");

            java.lang.reflect.Method add = com.meteus.social.Party.class.getDeclaredMethod("add", java.util.UUID.class, String.class);
            add.setAccessible(true);
            add.invoke(party, p2.uuid, p2.player.getName());
            online.put(p2.uuid, p2.player);

            click(menu, p.player, 0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertEquals("MODE", battleStage(menu));

            click(menu, p.player, 24, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertEquals("TEAM_SIZE", battleStage(menu));

            click(menu, p.player, 19, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertEquals("KIT", battleStage(menu), "2인 이상일 때 슬롯 19의 1인 팀을 고르면 킷 단계로 가야 한다");
        } finally {
            serverField.set(null, origServer);
        }
    }

    @Test
    public void adversarial_26_FullInventoryCopySwapKeepsRealStack() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();
        KitEditorMenu menu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        menu.open(p.player);
        p.player.getInventory().setItem(0, ItemStack.of(Material.DIAMOND_SWORD));
        for (int i = 1; i < 36; i++) p.player.getInventory().setItem(i, ItemStack.of(Material.OAK_PLANKS));

        TestClickEvent copy = click(menu, p.player, 54, ClickType.RIGHT, InventoryAction.PICKUP_HALF);
        assertTrue(copy.isCancelled());
        assertEquals(Material.DIAMOND_SWORD, p.player.getItemOnCursor().getType());

        TestClickEvent swap = click(menu, p.player, 55, ClickType.LEFT, InventoryAction.SWAP_WITH_CURSOR);
        assertTrue(swap.isCancelled(), "빈 칸이 없으면 복사본으로 실제 아이템을 밀어내면 안 된다");
        assertEquals(Material.OAK_PLANKS, p.player.getInventory().getItem(1).getType());

        menu.onClose(new InventoryCloseEvent(p.player.getOpenInventory(), InventoryCloseEvent.Reason.PLAYER));
        CustomKitData saved = ctx.data.get(p.uuid).getCustomKit(ctx.vanillaKit.id(), 0);
        assertNotNull(saved);
        assertEquals(Material.OAK_PLANKS, saved.getItems()[1].getType(), "저장본이 복사본으로 바뀌면 안 된다");
        assertEquals(Material.DIAMOND_SWORD, saved.getItems()[0].getType());
    }

    @Test
    public void adversarial_27_NestedQuitPersistsShulkerEdit() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p = createPlayerWithLobbyItems();
        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        BlockStateMeta bsm = (BlockStateMeta) shulker.getItemMeta();
        ShulkerBox box = (ShulkerBox) bsm.getBlockState();
        box.getInventory().setItem(0, ItemStack.of(Material.DIAMOND_SWORD));
        bsm.setBlockState(box);
        shulker.setItemMeta(bsm);

        KitEditorMenu kitMenu = new KitEditorMenu(ctx.services, p.player, ctx.vanillaKit, 0, () -> {});
        kitMenu.open(p.player);
        p.player.getInventory().setItem(0, shulker);
        click(kitMenu, p.player, 54, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        ItemEditorMenu itemMenu = (ItemEditorMenu) p.player.getOpenInventory().getTopInventory().getHolder();
        int shulkerButton = -1;
        for (int slot = 0; slot < 54; slot++) {
            if (slot == 13) continue;
            ItemStack icon = itemMenu.getInventory().getItem(slot);
            if (icon != null && icon.getType() == Material.SHULKER_BOX) shulkerButton = slot;
        }
        assertTrue(shulkerButton >= 0, "셜커 편집 버튼이 있어야 한다");
        click(itemMenu, p.player, shulkerButton, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertTrue(p.player.getOpenInventory().getTopInventory().getHolder() instanceof ShulkerEditorMenu);
        click((Menu) p.player.getOpenInventory().getTopInventory().getHolder(), p.player, 63,
                ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        ItemEditorMenu inner = (ItemEditorMenu) p.player.getOpenInventory().getTopInventory().getHolder();
        Field target = ItemEditorMenu.class.getDeclaredField("targetItem");
        target.setAccessible(true);
        target.set(inner, ItemStack.of(Material.GOLDEN_SWORD));

        KitEditorMenu.finishOnQuit(p.player);

        CustomKitData saved = ctx.data.get(p.uuid).getCustomKit(ctx.vanillaKit.id(), 0);
        assertNotNull(saved, "종료 순회가 킷 저장까지 가야 한다");
        ItemStack stored = saved.getItems()[0];
        assertEquals(Material.SHULKER_BOX, stored.getType());
        BlockStateMeta storedMeta = (BlockStateMeta) stored.getItemMeta();
        ShulkerBox storedBox = (ShulkerBox) storedMeta.getBlockState();
        assertEquals(Material.GOLDEN_SWORD, storedBox.getInventory().getItem(0).getType(),
                "셜커 안의 수정이 킷에 남아 있어야 한다");
    }

    private static String battleStage(PartyBattleMenu menu) throws Exception {
        Field stage = PartyBattleMenu.class.getDeclaredField("stage");
        stage.setAccessible(true);
        return stage.get(menu).toString();
    }
}
