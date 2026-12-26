package com.meteus.test;

import com.meteus.data.CustomKitData;
import com.meteus.gui.Menu;
import com.meteus.gui.ShulkerEditorMenu;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.ShulkerBox;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================================
 * Milestone 2 Challenger Adversarial Test Suite
 * ============================================================================
 * Target: CustomKitData Serialization Hardening & ShulkerEditorMenu Nesting Invariant.
 *
 * Focus Areas:
 * 1. Corrupted & Edge-Case Serialization Testing:
 *    - Deserialization with itemCount = 45 (>36) to prove stream desynchronization elimination.
 *    - Deserialization with armorCount = 10 (>4) to verify stream alignment for offHand.
 *    - Deserialization with len = 100,000,000 / Integer.MAX_VALUE (>MAX_ITEM_BYTES) OOM attack prevention.
 *    - Deserialization with truncated item bytes and mid-payload EOF.
 *    - Deserialization with negative counts (itemCount < 0, armorCount < 0) and excessive counts.
 *    - Deserialization with legacy format boundaries.
 * 2. Shulker Box Deep Preservation:
 *    - Full round-trip serialization of Shulker Box with 27 diverse, rich items (enchanted weapons,
 *      armor with trims, potion stacks, stackables, custom names/lore).
 *    - Kit equipping verification preserving Shulker Box contents in player inventory.
 * 3. Shulker Nesting Invariant:
 *    - All 17 Shulker Box material variants recognized by isShulkerBox.
 *    - Catalog click & shift-click prevention.
 *    - Content slot click with cursor shulker prevention.
 *    - Dragging shulker box across storage slots prevention.
 *    - Cursor settlement discard prevention of shulker nesting.
 *    - Hotbar lock and number key swap prevention.
 * ============================================================================
 */
public class ChallengerM2SerializationTest {

    @BeforeAll
    public static void setup() throws Exception {
        VanillaKitEditorTest.setupGlobalServer();
    }

    public static void main(String[] args) throws Exception {
        setup();
        ChallengerM2SerializationTest suite = new ChallengerM2SerializationTest();
        System.out.println("==================================================================");
        System.out.println("Starting Milestone 2 Challenger Adversarial Test Suite...");
        System.out.println("==================================================================");

        int passed = 0;
        int failed = 0;
        List<String> failures = new ArrayList<>();

        Method[] methods = ChallengerM2SerializationTest.class.getDeclaredMethods();
        List<Method> tests = new ArrayList<>();
        for (Method m : methods) {
            if (m.getName().startsWith("adversarial_")) {
                tests.add(m);
            }
        }
        tests.sort(Comparator.comparing(Method::getName));

        for (Method t : tests) {
            try {
                System.out.printf("Running %s...%n", t.getName());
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
        System.out.printf("Milestone 2 Challenger Suite Result: %d PASSED, %d FAILED (Total: %d)%n",
                passed, failed, tests.size());
        System.out.println("==================================================================");

        if (failed > 0) {
            System.err.println("Failure details:");
            for (String f : failures) System.err.println(" - " + f);
            System.exit(1);
        }
    }

    // ========================================================================
    // FOCUS 1: CORRUPTED & EDGE-CASE SERIALIZATION TESTING
    // ========================================================================

    /**
     * EMPIRICAL VERIFICATION 1.1:
     * Test deserializing payload with itemCount = 45 (>36) to prove stream desynchronization
     * is completely eliminated and armor/offhand items are read correctly.
     */
    @Test
    public void adversarial_01_itemCount45_streamDesyncEliminated() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        dos.writeShort(0x574B); // Magic
        dos.writeByte(1);      // Version
        dos.writeUTF("Desync_Item45_Kit");
        dos.writeInt(45);      // itemCount = 45 (>36)

        // 45 items: 0..35 are STONE with amount i+1, 36..44 are extra GOLD_INGOT
        for (int i = 0; i < 36; i++) {
            writeItem(dos, ItemStack.of(Material.STONE, i + 1));
        }
        for (int i = 36; i < 45; i++) {
            writeItem(dos, ItemStack.of(Material.GOLD_INGOT, 64));
        }

        // 4 armor items
        dos.writeInt(4);
        writeItem(dos, ItemStack.of(Material.NETHERITE_BOOTS));      // 0
        writeItem(dos, ItemStack.of(Material.NETHERITE_LEGGINGS));   // 1
        writeItem(dos, ItemStack.of(Material.NETHERITE_CHESTPLATE)); // 2
        writeItem(dos, ItemStack.of(Material.NETHERITE_HELMET));     // 3

        // 1 offhand item
        writeItem(dos, ItemStack.of(Material.TOTEM_OF_UNDYING));

        dos.flush();
        String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        CustomKitData kit = CustomKitData.deserialize(base64);
        assertNotNull(kit, "CustomKitData must successfully deserialize payload with itemCount = 45");
        assertEquals("Desync_Item45_Kit", kit.getName());

        ItemStack[] items = kit.getItems();
        assertEquals(36, items.length);
        for (int i = 0; i < 36; i++) {
            assertNotNull(items[i], "Slot " + i + " must not be null");
            assertEquals(Material.STONE, items[i].getType());
            assertEquals(i + 1, items[i].getAmount());
        }

        ItemStack[] armor = kit.getArmor();
        assertEquals(4, armor.length);
        assertNotNull(armor[0], "Boots must not be null");
        assertEquals(Material.NETHERITE_BOOTS, armor[0].getType(), "Boots must match");
        assertNotNull(armor[1], "Leggings must not be null");
        assertEquals(Material.NETHERITE_LEGGINGS, armor[1].getType(), "Leggings must match");
        assertNotNull(armor[2], "Chestplate must not be null");
        assertEquals(Material.NETHERITE_CHESTPLATE, armor[2].getType(), "Chestplate must match");
        assertNotNull(armor[3], "Helmet must not be null");
        assertEquals(Material.NETHERITE_HELMET, armor[3].getType(), "Helmet must match");

        ItemStack offhand = kit.getOffHand();
        assertNotNull(offhand, "Offhand must not be null (stream alignment preserved)");
        assertEquals(Material.TOTEM_OF_UNDYING, offhand.getType(),
                "Offhand must be TOTEM_OF_UNDYING, proving remaining 9 items were consumed without stream desync");
    }

    /**
     * EMPIRICAL VERIFICATION 1.2:
     * Test deserializing payload with armorCount = 10 (>4) to prove stream desynchronization
     * is completely eliminated for offhand parsing.
     */
    @Test
    public void adversarial_02_armorCount10_streamDesyncEliminated() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        dos.writeShort(0x574B);
        dos.writeByte(1);
        dos.writeUTF("Desync_Armor10_Kit");
        dos.writeInt(36);
        for (int i = 0; i < 36; i++) {
            writeItem(dos, ItemStack.of(Material.DIAMOND, 1));
        }

        dos.writeInt(10); // armorCount = 10 (>4)
        writeItem(dos, ItemStack.of(Material.DIAMOND_BOOTS));      // 0
        writeItem(dos, ItemStack.of(Material.DIAMOND_LEGGINGS));   // 1
        writeItem(dos, ItemStack.of(Material.DIAMOND_CHESTPLATE)); // 2
        writeItem(dos, ItemStack.of(Material.DIAMOND_HELMET));     // 3
        for (int i = 4; i < 10; i++) {
            writeItem(dos, ItemStack.of(Material.EMERALD, 16));
        }

        writeItem(dos, ItemStack.of(Material.ENCHANTED_GOLDEN_APPLE));

        dos.flush();
        String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        CustomKitData kit = CustomKitData.deserialize(base64);
        assertNotNull(kit, "CustomKitData must successfully deserialize payload with armorCount = 10");

        ItemStack[] armor = kit.getArmor();
        assertEquals(4, armor.length);
        assertEquals(Material.DIAMOND_BOOTS, armor[0].getType());
        assertEquals(Material.DIAMOND_LEGGINGS, armor[1].getType());
        assertEquals(Material.DIAMOND_CHESTPLATE, armor[2].getType());
        assertEquals(Material.DIAMOND_HELMET, armor[3].getType());

        ItemStack offhand = kit.getOffHand();
        assertNotNull(offhand, "Offhand must be successfully read despite armorCount = 10");
        assertEquals(Material.ENCHANTED_GOLDEN_APPLE, offhand.getType(),
                "Offhand must be ENCHANTED_GOLDEN_APPLE, proving extra 6 armor items were consumed properly");
    }

    /**
     * EMPIRICAL VERIFICATION 1.3:
     * Test deserializing payload with len = 100_000_000 (>MAX_ITEM_BYTES) to prove
     * OOM allocation attack is prevented cleanly without throwing OutOfMemoryError.
     */
    @Test
    public void adversarial_03_oomPrevented_len100Million() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        dos.writeShort(0x574B);
        dos.writeByte(1);
        dos.writeUTF("OOM_Attack_Kit");
        dos.writeInt(1); // 1 item

        // Malicious excessive length: 100 MB
        dos.writeInt(100_000_000);
        dos.write(new byte[64]); // Only provide 64 bytes

        dos.flush();
        String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        CustomKitData kit = CustomKitData.deserialize(base64);
        assertNull(kit, "Payload with len = 100,000,000 must be rejected as null without OOM allocation");
    }

    /**
     * EMPIRICAL VERIFICATION 1.4:
     * Test deserializing payload with len = Integer.MAX_VALUE to prove integer overflow / OOM attack is prevented.
     */
    @Test
    public void adversarial_04_oomPrevented_lenIntegerMax() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        dos.writeShort(0x574B);
        dos.writeByte(1);
        dos.writeUTF("OOM_IntMax_Kit");
        dos.writeInt(1);

        dos.writeInt(Integer.MAX_VALUE);
        dos.write(new byte[32]);

        dos.flush();
        String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        CustomKitData kit = CustomKitData.deserialize(base64);
        assertNull(kit, "Payload with len = Integer.MAX_VALUE must be safely rejected as null");
    }

    /**
     * EMPIRICAL VERIFICATION 1.5:
     * Test boundary at MAX_ITEM_BYTES + 1 (2,097,153 bytes).
     */
    @Test
    public void adversarial_05_oomPrevented_lenJustAboveMaxItemBytes() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        dos.writeShort(0x574B);
        dos.writeByte(1);
        dos.writeUTF("Boundary_Kit");
        dos.writeInt(1);

        // Exactly MAX_ITEM_BYTES + 1
        dos.writeInt(CustomKitData.MAX_ITEM_BYTES + 1);
        dos.write(new byte[16]);

        dos.flush();
        String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        CustomKitData kit = CustomKitData.deserialize(base64);
        assertNull(kit, "Payload exceeding MAX_ITEM_BYTES by 1 byte must be rejected as null");
    }

    /**
     * EMPIRICAL VERIFICATION 1.6:
     * Test truncated item bytes to prove truncated streams are cleanly rejected.
     */
    @Test
    public void adversarial_06_truncatedStream_incompleteItemBytesRejected() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        dos.writeShort(0x574B);
        dos.writeByte(1);
        dos.writeUTF("TruncatedItem_Kit");
        dos.writeInt(1);

        dos.writeInt(500); // Claims 500 bytes
        dos.write(new byte[50]); // Only writes 50 bytes

        dos.flush();
        String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        CustomKitData kit = CustomKitData.deserialize(base64);
        assertNull(kit, "Payload with incomplete item bytes must be rejected as null");
    }

    /**
     * EMPIRICAL VERIFICATION 1.7:
     * Test truncated payload with EOF occurring in the middle of item stream or armor stream.
     */
    @Test
    public void adversarial_07_truncatedStream_eofMidPayloadRejected() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        dos.writeShort(0x574B);
        dos.writeByte(1);
        dos.writeUTF("EofMid_Kit");
        dos.writeInt(36);

        // Only write 10 items instead of 36
        for (int i = 0; i < 10; i++) {
            writeItem(dos, ItemStack.of(Material.DIRT));
        }

        dos.flush();
        String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        CustomKitData kit = CustomKitData.deserialize(base64);
        assertNull(kit, "Payload truncated before all items are written must return null");
    }

    /**
     * EMPIRICAL VERIFICATION 1.8:
     * Test negative counts (itemCount < 0) are cleanly rejected.
     */
    @Test
    public void adversarial_08_negativeCounts_itemCountNegative() throws Exception {
        int[] negativeCases = new int[]{-1, -2, -100, Integer.MIN_VALUE};
        for (int count : negativeCases) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            DataOutputStream dos = new DataOutputStream(baos);

            dos.writeShort(0x574B);
            dos.writeByte(1);
            dos.writeUTF("NegItem_Kit");
            dos.writeInt(count);

            dos.flush();
            String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

            CustomKitData kit = CustomKitData.deserialize(base64);
            assertNull(kit, "itemCount = " + count + " must return null");
        }
    }

    /**
     * EMPIRICAL VERIFICATION 1.9:
     * Test negative counts (armorCount < 0) are cleanly rejected.
     */
    @Test
    public void adversarial_09_negativeCounts_armorCountNegative() throws Exception {
        int[] negativeCases = new int[]{-1, -4, -100, Integer.MIN_VALUE};
        for (int count : negativeCases) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            DataOutputStream dos = new DataOutputStream(baos);

            dos.writeShort(0x574B);
            dos.writeByte(1);
            dos.writeUTF("NegArmor_Kit");
            dos.writeInt(0); // 0 items
            dos.writeInt(count); // negative armor count

            dos.flush();
            String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

            CustomKitData kit = CustomKitData.deserialize(base64);
            assertNull(kit, "armorCount = " + count + " must return null");
        }
    }

    /**
     * EMPIRICAL VERIFICATION 1.10:
     * Test upper bounds: itemCount > 1000 and armorCount > 100 are rejected.
     */
    @Test
    public void adversarial_10_excessiveCounts_upperBoundsExceeded() throws Exception {
        // itemCount = 1001
        {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            DataOutputStream dos = new DataOutputStream(baos);
            dos.writeShort(0x574B);
            dos.writeByte(1);
            dos.writeUTF("ExcessItem_Kit");
            dos.writeInt(1001);
            dos.flush();

            CustomKitData kit = CustomKitData.deserialize(Base64.getEncoder().encodeToString(baos.toByteArray()));
            assertNull(kit, "itemCount = 1001 must return null");
        }

        // armorCount = 101
        {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            DataOutputStream dos = new DataOutputStream(baos);
            dos.writeShort(0x574B);
            dos.writeByte(1);
            dos.writeUTF("ExcessArmor_Kit");
            dos.writeInt(0);
            dos.writeInt(101);
            dos.flush();

            CustomKitData kit = CustomKitData.deserialize(Base64.getEncoder().encodeToString(baos.toByteArray()));
            assertNull(kit, "armorCount = 101 must return null");
        }
    }

    /**
     * EMPIRICAL VERIFICATION 1.11:
     * Test legacy Java deserializer boundary hardening against negative or excessive counts.
     */
    @Test
    public void adversarial_11_legacyDeserializer_negativeAndExcessiveRejected() throws Exception {
        // Negative itemCount in legacy format
        {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ObjectOutputStream oos = new ObjectOutputStream(baos);
            oos.writeUTF("LegacyNegItem");
            oos.writeInt(-1);
            oos.flush();

            CustomKitData kit = CustomKitData.deserialize(Base64.getEncoder().encodeToString(baos.toByteArray()));
            assertNull(kit, "Legacy format with itemCount < 0 must return null");
        }

        // Negative armorCount in legacy format
        {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ObjectOutputStream oos = new ObjectOutputStream(baos);
            oos.writeUTF("LegacyNegArmor");
            oos.writeInt(0); // 0 items
            oos.writeInt(-1); // negative armor count
            oos.flush();

            CustomKitData kit = CustomKitData.deserialize(Base64.getEncoder().encodeToString(baos.toByteArray()));
            assertNull(kit, "Legacy format with armorCount < 0 must return null");
        }

        // Excessive itemCount > 1000 in legacy format
        {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ObjectOutputStream oos = new ObjectOutputStream(baos);
            oos.writeUTF("LegacyExcessItem");
            oos.writeInt(1005);
            oos.flush();

            CustomKitData kit = CustomKitData.deserialize(Base64.getEncoder().encodeToString(baos.toByteArray()));
            assertNull(kit, "Legacy format with itemCount > 1000 must return null");
        }
    }

    /**
     * EMPIRICAL VERIFICATION 1.12:
     * Test malformed Base64, null, blank, and random garbage strings are handled cleanly.
     */
    @Test
    public void adversarial_12_malformedBase64AndEmptyStringsHandledCleanly() {
        assertNull(CustomKitData.deserialize(null));
        assertNull(CustomKitData.deserialize(""));
        assertNull(CustomKitData.deserialize("   \n\t  "));
        assertNull(CustomKitData.deserialize("!@#InvalidBase64$%%^"));
        assertNull(CustomKitData.deserialize("AAAA")); // 4 bytes of 0x00
        assertNull(CustomKitData.deserialize(Base64.getEncoder().encodeToString(new byte[]{0x12, 0x34, 0x56})));
    }

    /**
     * EMPIRICAL VERIFICATION 1.13:
     * Test zero counts (itemCount = 0, armorCount = 0, offhand = null) produce a valid empty kit.
     */
    @Test
    public void adversarial_13_zeroCounts_emptyKitHandledCleanly() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        dos.writeShort(0x574B);
        dos.writeByte(1);
        dos.writeUTF("Empty_Kit");
        dos.writeInt(0); // 0 items
        dos.writeInt(0); // 0 armor
        writeItem(dos, null); // null offhand

        dos.flush();
        String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        CustomKitData kit = CustomKitData.deserialize(base64);
        assertNotNull(kit, "Empty kit payload must deserialize successfully");
        assertEquals("Empty_Kit", kit.getName());
        assertEquals(36, kit.getItems().length);
        assertEquals(4, kit.getArmor().length);
        assertNull(kit.getOffHand());
    }

    // ========================================================================
    // FOCUS 2: SHULKER BOX DEEP PRESERVATION
    // ========================================================================

    /**
     * EMPIRICAL VERIFICATION 2.1:
     * Verify full round-trip serialization of a Shulker Box containing 27 diverse items:
     * - Enchanted Netherite sword (Sharpness V, Fire Aspect II, Looting III)
     * - Armor with trims (Netherite Chestplate with Silence Amethyst trim, Netherite Leggings with Dune Diamond trim)
     * - Potion stacks, Bows with Infinity, Elytra with Mending, Totems, End Crystals, Custom Name/Lore food.
     */
    @Test
    public void adversarial_14_shulkerBoxDeepPreservation_27DiverseItemsRoundTrip() throws Exception {
        ItemStack shulker = ItemStack.of(Material.PURPLE_SHULKER_BOX);
        BlockStateMeta bsm = (BlockStateMeta) shulker.getItemMeta();
        ShulkerBox box = (ShulkerBox) bsm.getBlockState();
        Inventory innerInv = box.getInventory();

        // 0: Netherite Sword (Sharpness V, Fire Aspect II, Looting III)
        ItemStack sword = ItemStack.of(Material.NETHERITE_SWORD);
        sword.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("sharpness")), 5);
        sword.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("fire_aspect")), 2);
        sword.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("looting")), 3);
        innerInv.setItem(0, sword);

        // 1: Diamond Helmet (Protection IV, Aqua Affinity, Respiration III)
        ItemStack helmet = ItemStack.of(Material.DIAMOND_HELMET);
        helmet.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("protection")), 4);
        helmet.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("aqua_affinity")), 1);
        helmet.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("respiration")), 3);
        innerInv.setItem(1, helmet);

        // 2: Netherite Chestplate with ArmorTrim (Amethyst + Silence)
        ItemStack chest = ItemStack.of(Material.NETHERITE_CHESTPLATE);
        ArmorMeta chestMeta = (ArmorMeta) chest.getItemMeta();
        chestMeta.setTrim(new ArmorTrim(TrimMaterial.AMETHYST, TrimPattern.SILENCE));
        chest.setItemMeta(chestMeta);
        innerInv.setItem(2, chest);

        // 3: Bow (Power V, Flame, Infinity)
        ItemStack bow = ItemStack.of(Material.BOW);
        bow.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("power")), 5);
        bow.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("flame")), 1);
        bow.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("infinity")), 1);
        innerInv.setItem(3, bow);

        // 4: Crossbow (Multishot, Quick Charge III)
        ItemStack crossbow = ItemStack.of(Material.CROSSBOW);
        crossbow.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("multishot")), 1);
        crossbow.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("quick_charge")), 3);
        innerInv.setItem(4, crossbow);

        // 5: Splash Potion
        ItemStack potion = ItemStack.of(Material.SPLASH_POTION, 1);
        ItemMeta potMeta = potion.getItemMeta();
        potMeta.lore(List.of(Text.item("§aHealing II")));
        potion.setItemMeta(potMeta);
        innerInv.setItem(5, potion);

        // 6: Enchanted Golden Apple x 64
        innerInv.setItem(6, ItemStack.of(Material.ENCHANTED_GOLDEN_APPLE, 64));
        // 7: End Crystal x 64
        innerInv.setItem(7, ItemStack.of(Material.END_CRYSTAL, 64));
        // 8: Respawn Anchor x 64
        innerInv.setItem(8, ItemStack.of(Material.RESPAWN_ANCHOR, 64));
        // 9: Glowstone x 64
        innerInv.setItem(9, ItemStack.of(Material.GLOWSTONE, 64));
        // 10: Obsidian x 64
        innerInv.setItem(10, ItemStack.of(Material.OBSIDIAN, 64));
        // 11: Totem of Undying x 1
        innerInv.setItem(11, ItemStack.of(Material.TOTEM_OF_UNDYING, 1));
        // 12: Golden Apple x 64
        innerInv.setItem(12, ItemStack.of(Material.GOLDEN_APPLE, 64));
        // 13: Ender Pearl x 16
        innerInv.setItem(13, ItemStack.of(Material.ENDER_PEARL, 16));

        // 14: Diamond Pickaxe (Efficiency V, Fortune III)
        ItemStack pick = ItemStack.of(Material.DIAMOND_PICKAXE);
        pick.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("efficiency")), 5);
        pick.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("fortune")), 3);
        innerInv.setItem(14, pick);

        // 15: Elytra (Mending, Unbreaking III)
        ItemStack elytra = ItemStack.of(Material.ELYTRA);
        elytra.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("mending")), 1);
        elytra.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("unbreaking")), 3);
        innerInv.setItem(15, elytra);

        // 16: Firework Rocket x 64
        innerInv.setItem(16, ItemStack.of(Material.FIREWORK_ROCKET, 64));
        // 17: Shield (Unbreaking III)
        ItemStack shield = ItemStack.of(Material.SHIELD);
        shield.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("unbreaking")), 3);
        innerInv.setItem(17, shield);

        // 18: Arrow x 64
        innerInv.setItem(18, ItemStack.of(Material.ARROW, 64));
        // 19: Experience Bottle x 64
        innerInv.setItem(19, ItemStack.of(Material.EXPERIENCE_BOTTLE, 64));

        // 20: Netherite Leggings (Blast Protection IV, Dune Diamond trim)
        ItemStack legs = ItemStack.of(Material.NETHERITE_LEGGINGS);
        legs.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("blast_protection")), 4);
        ArmorMeta legsMeta = (ArmorMeta) legs.getItemMeta();
        legsMeta.setTrim(new ArmorTrim(TrimMaterial.DIAMOND, TrimPattern.DUNE));
        legs.setItemMeta(legsMeta);
        innerInv.setItem(20, legs);

        // 21: Netherite Boots (Feather Falling IV, Depth Strider III)
        ItemStack boots = ItemStack.of(Material.NETHERITE_BOOTS);
        boots.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("feather_falling")), 4);
        boots.addUnsafeEnchantment(Enchantment.getByKey(NamespacedKey.minecraft("depth_strider")), 3);
        innerInv.setItem(21, boots);

        // 22: Cobweb x 64
        innerInv.setItem(22, ItemStack.of(Material.COBWEB, 64));
        // 23: Chorus Fruit x 64
        innerInv.setItem(23, ItemStack.of(Material.CHORUS_FRUIT, 64));
        // 24: Wind Charge x 64
        innerInv.setItem(24, ItemStack.of(Material.WIND_CHARGE, 64));
        // 25: Spectral Arrow x 64
        innerInv.setItem(25, ItemStack.of(Material.SPECTRAL_ARROW, 64));

        // 26: Golden Carrot with custom Display Name and Lore
        ItemStack carrot = ItemStack.of(Material.GOLDEN_CARROT, 64);
        ItemMeta carrotMeta = carrot.getItemMeta();
        carrotMeta.displayName(Text.auto("§6Super Carrot"));
        carrotMeta.lore(List.of(Text.item("§7Legendary emergency food"), Text.item("§eRestores full health")));
        carrot.setItemMeta(carrotMeta);
        innerInv.setItem(26, carrot);

        // Save box back into shulker item
        box.update();
        bsm.setBlockState(box);
        shulker.setItemMeta(bsm);

        // Place into CustomKitData
        CustomKitData kit = new CustomKitData("DeepShulkerKit");
        kit.setItem(0, shulker);
        kit.setArmor(0, ItemStack.of(Material.NETHERITE_BOOTS));
        kit.setArmor(1, ItemStack.of(Material.NETHERITE_LEGGINGS));
        kit.setArmor(2, ItemStack.of(Material.NETHERITE_CHESTPLATE));
        kit.setArmor(3, ItemStack.of(Material.NETHERITE_HELMET));
        kit.setOffHand(ItemStack.of(Material.TOTEM_OF_UNDYING));

        // Round-trip serialization
        String base64 = kit.serialize();
        CustomKitData restoredKit = CustomKitData.deserialize(base64);

        assertNotNull(restoredKit, "Restored kit must not be null");
        ItemStack restoredShulker = restoredKit.getItems()[0];
        assertNotNull(restoredShulker, "Restored shulker must not be null");
        assertEquals(Material.PURPLE_SHULKER_BOX, restoredShulker.getType());

        BlockStateMeta restoredBsm = (BlockStateMeta) restoredShulker.getItemMeta();
        assertNotNull(restoredBsm, "Restored shulker must have BlockStateMeta");
        ShulkerBox restoredBox = (ShulkerBox) restoredBsm.getBlockState();
        Inventory restoredInv = restoredBox.getInventory();

        // Verify all 27 slots
        // 0: Netherite Sword enchants
        ItemStack rSword = restoredInv.getItem(0);
        assertNotNull(rSword);
        assertEquals(Material.NETHERITE_SWORD, rSword.getType());
        assertEquals(5, rSword.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("sharpness"))));
        assertEquals(2, rSword.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("fire_aspect"))));
        assertEquals(3, rSword.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("looting"))));

        // 1: Diamond Helmet enchants
        ItemStack rHelm = restoredInv.getItem(1);
        assertNotNull(rHelm);
        assertEquals(Material.DIAMOND_HELMET, rHelm.getType());
        assertEquals(4, rHelm.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("protection"))));

        // 2: Netherite Chestplate Trim
        ItemStack rChest = restoredInv.getItem(2);
        assertNotNull(rChest);
        assertEquals(Material.NETHERITE_CHESTPLATE, rChest.getType());
        ArmorMeta rChestMeta = (ArmorMeta) rChest.getItemMeta();
        assertNotNull(rChestMeta.getTrim(), "Chestplate trim must be preserved");
        assertEquals(TrimMaterial.AMETHYST, rChestMeta.getTrim().getMaterial());
        assertEquals(TrimPattern.SILENCE, rChestMeta.getTrim().getPattern());

        // 3: Bow
        ItemStack rBow = restoredInv.getItem(3);
        assertNotNull(rBow);
        assertEquals(5, rBow.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("power"))));
        assertEquals(1, rBow.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("infinity"))));

        // 4: Crossbow
        ItemStack rCross = restoredInv.getItem(4);
        assertNotNull(rCross);
        assertEquals(3, rCross.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("quick_charge"))));

        // 5: Splash Potion
        ItemStack rPot = restoredInv.getItem(5);
        assertNotNull(rPot);
        assertEquals(Material.SPLASH_POTION, rPot.getType());

        // 6..13: Stacks
        assertEquals(64, restoredInv.getItem(6).getAmount());
        assertEquals(Material.ENCHANTED_GOLDEN_APPLE, restoredInv.getItem(6).getType());
        assertEquals(64, restoredInv.getItem(7).getAmount());
        assertEquals(Material.END_CRYSTAL, restoredInv.getItem(7).getType());
        assertEquals(64, restoredInv.getItem(8).getAmount());
        assertEquals(Material.RESPAWN_ANCHOR, restoredInv.getItem(8).getType());
        assertEquals(1, restoredInv.getItem(11).getAmount());
        assertEquals(Material.TOTEM_OF_UNDYING, restoredInv.getItem(11).getType());
        assertEquals(16, restoredInv.getItem(13).getAmount());
        assertEquals(Material.ENDER_PEARL, restoredInv.getItem(13).getType());

        // 14: Pickaxe
        ItemStack rPick = restoredInv.getItem(14);
        assertNotNull(rPick);
        assertEquals(5, rPick.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("efficiency"))));

        // 15: Elytra
        ItemStack rElytra = restoredInv.getItem(15);
        assertNotNull(rElytra);
        assertEquals(1, rElytra.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("mending"))));

        // 20: Netherite Leggings Trim & Enchants
        ItemStack rLegs = restoredInv.getItem(20);
        assertNotNull(rLegs);
        assertEquals(4, rLegs.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("blast_protection"))));
        ArmorMeta rLegsMeta = (ArmorMeta) rLegs.getItemMeta();
        assertNotNull(rLegsMeta.getTrim(), "Leggings trim must be preserved");
        assertEquals(TrimMaterial.DIAMOND, rLegsMeta.getTrim().getMaterial());
        assertEquals(TrimPattern.DUNE, rLegsMeta.getTrim().getPattern());

        // 21: Boots
        ItemStack rBoots = restoredInv.getItem(21);
        assertNotNull(rBoots);
        assertEquals(4, rBoots.getEnchantmentLevel(Enchantment.getByKey(NamespacedKey.minecraft("feather_falling"))));

        // 22..25 Stacks
        assertEquals(64, restoredInv.getItem(22).getAmount());
        assertEquals(64, restoredInv.getItem(23).getAmount());
        assertEquals(64, restoredInv.getItem(24).getAmount());
        assertEquals(64, restoredInv.getItem(25).getAmount());

        // 26: Golden Carrot Name & Lore
        ItemStack rCarrot = restoredInv.getItem(26);
        assertNotNull(rCarrot);
        assertEquals(Material.GOLDEN_CARROT, rCarrot.getType());
        assertEquals(64, rCarrot.getAmount());
        ItemMeta rCarrotMeta = rCarrot.getItemMeta();
        assertNotNull(rCarrotMeta.displayName(), "Display name must be preserved");
        String plainName = PlainTextComponentSerializer.plainText().serialize(rCarrotMeta.displayName());
        assertTrue(plainName.contains("Super Carrot"), "Display name must contain 'Super Carrot'");
        assertNotNull(rCarrotMeta.lore(), "Lore must be preserved");
        assertEquals(2, rCarrotMeta.lore().size(), "Lore must have 2 lines");
    }

    /**
     * EMPIRICAL VERIFICATION 2.2:
     * Verify applying CustomKitData with deep Shulker Box to Player equips the Shulker Box
     * into player inventory slot 0 with all 27 items completely intact.
     */
    @Test
    public void adversarial_15_shulkerBoxAppliedToPlayer_FullIntegrity() throws Exception {
        ItemStack shulker = ItemStack.of(Material.PURPLE_SHULKER_BOX);
        BlockStateMeta bsm = (BlockStateMeta) shulker.getItemMeta();
        ShulkerBox box = (ShulkerBox) bsm.getBlockState();
        Inventory innerInv = box.getInventory();

        innerInv.setItem(0, ItemStack.of(Material.NETHERITE_SWORD));
        innerInv.setItem(13, ItemStack.of(Material.ENDER_PEARL, 16));
        innerInv.setItem(26, ItemStack.of(Material.TOTEM_OF_UNDYING, 1));
        box.update();
        bsm.setBlockState(box);
        shulker.setItemMeta(bsm);

        CustomKitData kit = new CustomKitData("PlayerEquipKit");
        kit.setItem(0, shulker);
        kit.setArmor(0, ItemStack.of(Material.DIAMOND_BOOTS));
        kit.setArmor(1, ItemStack.of(Material.DIAMOND_LEGGINGS));
        kit.setArmor(2, ItemStack.of(Material.DIAMOND_CHESTPLATE));
        kit.setArmor(3, ItemStack.of(Material.DIAMOND_HELMET));
        kit.setOffHand(ItemStack.of(Material.SHIELD));

        String base64 = kit.serialize();
        CustomKitData deserialized = CustomKitData.deserialize(base64);
        assertNotNull(deserialized);

        MockPlayerData mockPlayer = createMockPlayer();
        deserialized.applyTo(mockPlayer.player, null);

        // Inspect player inventory slot 0
        ItemStack pItem = mockPlayer.playerInventory.getItem(0);
        assertNotNull(pItem);
        assertEquals(Material.PURPLE_SHULKER_BOX, pItem.getType());

        BlockStateMeta pBsm = (BlockStateMeta) pItem.getItemMeta();
        assertNotNull(pBsm);
        ShulkerBox pBox = (ShulkerBox) pBsm.getBlockState();
        assertEquals(Material.NETHERITE_SWORD, pBox.getInventory().getItem(0).getType());
        assertEquals(16, pBox.getInventory().getItem(13).getAmount());
        assertEquals(Material.TOTEM_OF_UNDYING, pBox.getInventory().getItem(26).getType());
    }

    // ========================================================================
    // FOCUS 3: SHULKER NESTING INVARIANT
    // ========================================================================

    /**
     * EMPIRICAL VERIFICATION 3.1:
     * Verify all 17 Shulker Box material variants are recognized by ShulkerEditorMenu.isShulkerBox.
     */
    @Test
    public void adversarial_16_isShulkerBox_all17ColorsRecognized() {
        Material[] allShulkers = new Material[]{
                Material.SHULKER_BOX,
                Material.WHITE_SHULKER_BOX,
                Material.ORANGE_SHULKER_BOX,
                Material.MAGENTA_SHULKER_BOX,
                Material.LIGHT_BLUE_SHULKER_BOX,
                Material.YELLOW_SHULKER_BOX,
                Material.LIME_SHULKER_BOX,
                Material.PINK_SHULKER_BOX,
                Material.GRAY_SHULKER_BOX,
                Material.LIGHT_GRAY_SHULKER_BOX,
                Material.CYAN_SHULKER_BOX,
                Material.PURPLE_SHULKER_BOX,
                Material.BLUE_SHULKER_BOX,
                Material.BROWN_SHULKER_BOX,
                Material.GREEN_SHULKER_BOX,
                Material.RED_SHULKER_BOX,
                Material.BLACK_SHULKER_BOX
        };

        assertEquals(17, allShulkers.length, "Minecraft must have exactly 17 shulker box materials");
        for (Material shulkerMat : allShulkers) {
            assertTrue(ShulkerEditorMenu.isShulkerBox(shulkerMat),
                    "ShulkerEditorMenu.isShulkerBox must return true for " + shulkerMat.name());
        }
    }

    /**
     * EMPIRICAL VERIFICATION 3.2:
     * Verify non-shulker materials return false from ShulkerEditorMenu.isShulkerBox.
     */
    @Test
    public void adversarial_17_isShulkerBox_nonShulkerMaterialsRejected() {
        Material[] nonShulkers = new Material[]{
                Material.CHEST,
                Material.TRAPPED_CHEST,
                Material.ENDER_CHEST,
                Material.BARREL,
                Material.BUNDLE,
                Material.NETHERITE_CHESTPLATE,
                Material.DIAMOND_SWORD,
                Material.BOW,
                Material.GOLDEN_APPLE,
                Material.AIR
        };

        for (Material nonShulker : nonShulkers) {
            assertFalse(ShulkerEditorMenu.isShulkerBox(nonShulker),
                    "ShulkerEditorMenu.isShulkerBox must return false for " + nonShulker.name());
        }
        assertFalse(ShulkerEditorMenu.isShulkerBox(null), "Null material must return false");
    }

    /**
     * EMPIRICAL VERIFICATION 3.3:
     * Verify clicking a Shulker Box in the catalog (raw slot 10) is strictly prohibited:
     * - Left click must be cancelled and not place shulker on cursor.
     */
    @Test
    public void adversarial_18_shulkerNesting_catalogClickStrictlyProhibited() {
        MockPlayerData mockPlayer = createMockPlayer();
        ItemStack shulker = ItemStack.of(Material.PURPLE_SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(null, mockPlayer.player, shulker, null, null);
        menu.open(mockPlayer.player);

        // Artificially place a YELLOW_SHULKER_BOX in catalog slot 10
        menu.getInventory().setItem(10, ItemStack.of(Material.YELLOW_SHULKER_BOX));

        // Click slot 10
        TestClickEvent ev = click(menu, mockPlayer.player, 10, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertTrue(ev.isCancelled(), "Clicking a Shulker Box in catalog must be cancelled");
        assertNull(mockPlayer.cursor, "Cursor must not receive Shulker Box from catalog");
    }

    /**
     * EMPIRICAL VERIFICATION 3.4:
     * Verify shift-clicking a Shulker Box in catalog is strictly prohibited:
     * - Must be cancelled and must NOT be added to any of the 27 internal shulker storage slots (9..35).
     */
    @Test
    public void adversarial_19_shulkerNesting_catalogShiftClickStrictlyProhibited() {
        MockPlayerData mockPlayer = createMockPlayer();
        ItemStack shulker = ItemStack.of(Material.PURPLE_SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(null, mockPlayer.player, shulker, null, null);
        menu.open(mockPlayer.player);

        menu.getInventory().setItem(10, ItemStack.of(Material.CYAN_SHULKER_BOX));

        TestClickEvent ev = click(menu, mockPlayer.player, 10, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        assertTrue(ev.isCancelled(), "Shift-clicking a Shulker Box in catalog must be cancelled");

        // Verify none of player inventory slots 9..35 have CYAN_SHULKER_BOX
        for (int i = 9; i <= 35; i++) {
            ItemStack it = mockPlayer.playerInventory.getItem(i);
            assertFalse(it != null && it.getType() == Material.CYAN_SHULKER_BOX,
                    "Internal shulker slot " + i + " must not receive CYAN_SHULKER_BOX");
        }
    }

    /**
     * EMPIRICAL VERIFICATION 3.5:
     * Verify content slot click with cursor Shulker Box is strictly prohibited across all 27 slots (raw 54..80).
     */
    @Test
    public void adversarial_20_shulkerNesting_contentSlotClickWithCursorShulkerProhibited() {
        MockPlayerData mockPlayer = createMockPlayer();
        ItemStack shulker = ItemStack.of(Material.PURPLE_SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(null, mockPlayer.player, shulker, null, null);
        menu.open(mockPlayer.player);

        // Player holds a LIME_SHULKER_BOX on cursor
        mockPlayer.cursor = ItemStack.of(Material.LIME_SHULKER_BOX);

        // Try clicking across all content slots (raw 54 to 80)
        for (int raw = 54; raw <= 80; raw++) {
            TestClickEvent ev = click(menu, mockPlayer.player, raw, ClickType.LEFT, InventoryAction.PLACE_ALL);
            assertTrue(ev.isCancelled(), "Clicking slot " + raw + " with shulker on cursor must be cancelled");

            int pSlot = raw - 54 + 9; // Slot 9..35 in player inventory
            ItemStack content = mockPlayer.playerInventory.getItem(pSlot);
            assertFalse(content != null && content.getType() == Material.LIME_SHULKER_BOX,
                    "Slot " + pSlot + " must not receive LIME_SHULKER_BOX");
        }
    }

    /**
     * EMPIRICAL VERIFICATION 3.6:
     * Verify dragging any Shulker Box across shulker content slots is cancelled in onDrag.
     */
    @Test
    public void adversarial_21_shulkerNesting_dragShulkerAcrossContentSlotsBlocked() {
        MockPlayerData mockPlayer = createMockPlayer();
        ItemStack shulker = ItemStack.of(Material.PURPLE_SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(null, mockPlayer.player, shulker, null, null);
        menu.open(mockPlayer.player);

        // Dragging a PINK_SHULKER_BOX across internal storage slots 54, 55, 56
        TestDragEvent dragEvent = drag(menu, mockPlayer.player, Set.of(54, 55, 56), ItemStack.of(Material.PINK_SHULKER_BOX));
        assertTrue(dragEvent.isCancelled(), "Dragging a Shulker Box across content slots must be cancelled");
    }

    /**
     * EMPIRICAL VERIFICATION 3.7:
     * Verify cursor settlement (settleContents / finishOnQuit / onClose) NEVER inserts a cursor shulker box
     * into internal storage slots 9..35 or into the saved Shulker Box BlockStateMeta.
     */
    @Test
    public void adversarial_22_shulkerNesting_cursorSettleProhibitsShulkerInsertion() throws Exception {
        MockPlayerData mockPlayer = createMockPlayer();
        ItemStack shulker = ItemStack.of(Material.PURPLE_SHULKER_BOX);
        final ItemStack[] savedShulker = new ItemStack[1];

        ShulkerEditorMenu menu = new ShulkerEditorMenu(null, mockPlayer.player, shulker,
                updated -> savedShulker[0] = updated, null);
        menu.open(mockPlayer.player);

        // Player holds a RED_SHULKER_BOX on cursor (e.g. from an anomaly)
        mockPlayer.cursor = ItemStack.of(Material.RED_SHULKER_BOX);

        // Invoke finishOnQuit (which calls settleContents and saveTarget)
        menu.finishOnQuit();

        // 1. Player storage slots 9..35 must not contain RED_SHULKER_BOX
        for (int i = 9; i <= 35; i++) {
            ItemStack it = mockPlayer.playerInventory.getItem(i);
            assertFalse(it != null && it.getType() == Material.RED_SHULKER_BOX,
                    "Player storage slot " + i + " must not contain RED_SHULKER_BOX after settleContents");
        }

        // 2. Saved shulker BlockStateMeta must not contain RED_SHULKER_BOX
        assertNotNull(savedShulker[0], "Saved shulker must be committed");
        BlockStateMeta bsm = (BlockStateMeta) savedShulker[0].getItemMeta();
        ShulkerBox box = (ShulkerBox) bsm.getBlockState();
        for (int i = 0; i < 27; i++) {
            ItemStack inner = box.getInventory().getItem(i);
            assertFalse(inner != null && inner.getType() == Material.RED_SHULKER_BOX,
                    "Inner shulker slot " + i + " must NOT contain RED_SHULKER_BOX");
        }
    }

    /**
     * EMPIRICAL VERIFICATION 3.8:
     * Verify hotbar is strictly locked and number key / offhand swaps are cancelled.
     */
    @Test
    public void adversarial_23_shulkerNesting_hotbarLockedAndNumberKeySwapBlocked() {
        MockPlayerData mockPlayer = createMockPlayer();
        ItemStack shulker = ItemStack.of(Material.PURPLE_SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(null, mockPlayer.player, shulker, null, null);
        menu.open(mockPlayer.player);

        // 1. Hotbar slots 81..89 must be PINK_STAINED_GLASS_PANE
        for (int raw = 81; raw <= 89; raw++) {
            TestClickEvent ev = click(menu, mockPlayer.player, raw, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertTrue(ev.isCancelled(), "Clicking locked hotbar slot " + raw + " must be cancelled");
        }

        // 2. NUMBER_KEY click must be cancelled
        TestClickEvent numKeyEv = click(menu, mockPlayer.player, 54, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP);
        assertTrue(numKeyEv.isCancelled(), "NUMBER_KEY swap must be cancelled");

        // 3. SWAP_OFFHAND ('F') click must be cancelled
        TestClickEvent offhandEv = click(menu, mockPlayer.player, 54, ClickType.SWAP_OFFHAND, InventoryAction.HOTBAR_SWAP);
        assertTrue(offhandEv.isCancelled(), "SWAP_OFFHAND swap must be cancelled");

        // 4. COLLECT_TO_CURSOR must be cancelled
        TestClickEvent collectEv = click(menu, mockPlayer.player, 54, ClickType.LEFT, InventoryAction.COLLECT_TO_CURSOR);
        assertTrue(collectEv.isCancelled(), "COLLECT_TO_CURSOR action must be cancelled");
    }

    /**
     * A full shulker with a real remainder on the cursor must merge that remainder back
     * before the player's own inventory is restored. Leaving it on the cursor leaks kit items.
     */
    @Test
    public void adversarial_24_cursorRemainderMergesBackBeforeInventoryRestore() throws Exception {
        MockPlayerData mockPlayer = createMockPlayer();
        mockPlayer.storage[0] = ItemStack.of(Material.DIAMOND);

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        BlockStateMeta bsm = (BlockStateMeta) shulker.getItemMeta();
        ShulkerBox box = (ShulkerBox) bsm.getBlockState();
        for (int i = 0; i < 27; i++) {
            box.getInventory().setItem(i, ItemStack.of(Material.ARROW, 64));
        }
        box.update();
        bsm.setBlockState(box);
        shulker.setItemMeta(bsm);

        final ItemStack[] saved = new ItemStack[1];
        ShulkerEditorMenu menu = new ShulkerEditorMenu(null, mockPlayer.player, shulker,
                updated -> saved[0] = updated, null);
        menu.open(mockPlayer.player);

        ItemStack placed = mockPlayer.playerInventory.getItem(9);
        assertNotNull(placed, "Shulker slot 0 must load into player slot 9");
        ItemStack remainder = placed.clone();
        placed.setAmount(1);
        remainder.setAmount(63);
        mockPlayer.playerInventory.setItem(9, placed);
        mockPlayer.cursor = remainder;

        menu.finishOnQuit();

        assertTrue(mockPlayer.cursor == null || mockPlayer.cursor.getType().isAir(),
                "Cursor must be clear after settle so the kit stack cannot survive the restore");
        ItemStack hotbar = mockPlayer.playerInventory.getItem(0);
        assertNotNull(hotbar);
        assertEquals(Material.DIAMOND, hotbar.getType(), "The player's own hotbar item must be restored");
        ItemStack leaked = mockPlayer.playerInventory.getItem(9);
        assertTrue(leaked == null || leaked.getType().isAir(),
                "Kit arrows must not remain in the restored player inventory");

        assertNotNull(saved[0]);
        BlockStateMeta savedMeta = (BlockStateMeta) saved[0].getItemMeta();
        ShulkerBox savedBox = (ShulkerBox) savedMeta.getBlockState();
        ItemStack first = savedBox.getInventory().getItem(0);
        assertNotNull(first);
        assertEquals(Material.ARROW, first.getType());
        assertEquals(64, first.getAmount(), "The 63-arrow remainder must merge back into the shulker");
        for (int i = 1; i < 27; i++) {
            ItemStack stack = savedBox.getInventory().getItem(i);
            assertNotNull(stack, "Slot " + i);
            assertEquals(64, stack.getAmount(), "Slot " + i + " must stay a full stack");
        }
    }

    // ========================================================================
    // TEST HARNESS & MOCK UTILITIES
    // ========================================================================

    private static void writeItem(DataOutputStream dos, ItemStack item) throws IOException {
        if (item == null || item.getType().isAir()) {
            dos.writeInt(0);
        } else {
            byte[] bytes = item.serializeAsBytes();
            dos.writeInt(bytes.length);
            dos.write(bytes);
        }
    }

    private static class MockPlayerData {
        UUID uuid = UUID.randomUUID();
        String name = "ChallengerPlayer";
        ItemStack[] storage = new ItemStack[41]; // 0..35 items, 36..39 armor, 40 offhand
        ItemStack cursor = null;
        InventoryView openView = null;
        Player player;
        PlayerInventory playerInventory;
        List<Component> messages = new ArrayList<>();
        List<Sound> sounds = new ArrayList<>();
    }

    private static MockPlayerData createMockPlayer() {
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
                        case "getItemInOffHand" -> data.storage[40];
                        case "setItemInOffHand" -> { data.storage[40] = (ItemStack) args[0]; yield null; }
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
                        case "isOnline" -> true;
                        case "getInventory" -> data.playerInventory;
                        case "getItemOnCursor" -> data.cursor;
                        case "setItemOnCursor" -> {
                            data.cursor = (ItemStack) args[0];
                            yield null;
                        }
                        case "getOpenInventory" -> data.openView;
                        case "openInventory" -> {
                            Inventory top = (Inventory) args[0];
                            data.openView = createMockInventoryView(top, data.playerInventory, data.player);
                            yield data.openView;
                        }
                        case "closeInventory" -> {
                            data.openView = null;
                            yield null;
                        }
                        case "sendMessage" -> {
                            if (args[0] instanceof Component c) data.messages.add(c);
                            yield null;
                        }
                        case "playSound" -> {
                            if (args != null && args.length > 1 && args[1] instanceof Sound s) data.sounds.add(s);
                            yield null;
                        }
                        case "getLocation" -> new Location(null, 0, 64, 0);
                        case "getGameMode" -> GameMode.SURVIVAL;
                        case "setHealth", "setFoodLevel", "setSaturation", "setExhaustion" -> null;
                        case "equals" -> proxy == args[0];
                        case "hashCode" -> data.uuid.hashCode();
                        case "toString" -> "MockPlayer[" + data.name + "]";
                        default -> null;
                    };
                }
        );

        return data;
    }

    private static InventoryView createMockInventoryView(Inventory top, Inventory bottom, Player player) {
        return (InventoryView) Proxy.newProxyInstance(
                InventoryView.class.getClassLoader(),
                new Class<?>[]{InventoryView.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getTopInventory" -> top;
                    case "getBottomInventory" -> bottom;
                    case "getPlayer" -> player;
                    case "getType" -> top.getType();
                    case "countSlots" -> top.getSize() + bottom.getSize();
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

        TestClickEvent(InventoryView view, int rawSlot, int slot, ClickType click, InventoryAction action,
                       Inventory clicked, ItemStack current, ItemStack cursor) {
            super(view, InventoryType.SlotType.CONTAINER, rawSlot, click, action);
            this.rawSlot = rawSlot;
            this.slot = slot;
            this.clicked = clicked;
            this.current = current;
            this.cursor = cursor;
        }

        @Override public Inventory getClickedInventory() { return clicked; }
        @Override public ItemStack getCurrentItem() { return current; }
        @Override public ItemStack getCursor() { return cursor; }
        @Override public int getSlot() { return slot; }
        @Override public int getRawSlot() { return rawSlot; }
    }

    private static class TestDragEvent extends InventoryDragEvent {
        private final Set<Integer> rawSlots;
        private final ItemStack oldCursor;
        private boolean cancelled;

        TestDragEvent(InventoryView view, Set<Integer> rawSlots, ItemStack oldCursor) {
            super(view, ItemStack.of(Material.STONE), oldCursor, false, Map.of());
            this.rawSlots = rawSlots;
            this.oldCursor = oldCursor;
            this.cancelled = false;
        }

        @Override public Set<Integer> getRawSlots() { return rawSlots; }
        @Override public ItemStack getOldCursor() { return oldCursor; }
        @Override public boolean isCancelled() { return cancelled; }
        @Override public void setCancelled(boolean toCancel) { this.cancelled = toCancel; }
    }

    private static TestClickEvent click(Menu menu, Player player, int rawSlot, ClickType clickType, InventoryAction action) {
        InventoryView view = player.getOpenInventory();
        assertNotNull(view, "Player must have an open view");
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
        assertNotNull(view, "Player must have an open view");
        TestDragEvent event = new TestDragEvent(view, rawSlots, oldCursor);
        menu.onDrag(event);
        return event;
    }
}
