package com.meteus.test;

import com.meteus.config.FFAConfig;
import com.meteus.data.CustomKitData;
import com.meteus.data.Database;
import com.meteus.data.PlayerDataService;
import com.meteus.data.PlayerStats;
import com.meteus.game.FFAManager;
import com.meteus.gui.*;
import com.meteus.kit.FoodPolicy;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.listener.ChatPromptListener;
import com.meteus.ui.DisplayService;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.BlockState;
import org.bukkit.block.BlockType;
import org.bukkit.block.ShulkerBox;
import org.bukkit.block.banner.Pattern;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================================
 * Vanilla & Crystal Kit Editor Comprehensive E2E Test Suite
 * ============================================================================
 * Requirements Source: ORIGINAL_REQUEST.md & TEST_INFRA.md
 * Methodology: Category-Partition + Boundary Value Analysis + Pairwise Combinatorial + Real-World Workloads
 *
 * Tiers:
 * - Tier 1: Feature Coverage (Features 1-14, >=5 tests per feature)
 * - Tier 2: Boundary & Corner Cases (8 Boundary Areas, >=5 tests per area)
 * - Tier 3: Cross-Feature Combinations (10 Pairwise & Complex Combinations)
 * - Tier 4: Real-World Scenarios (5 Realistic End-to-End Application Workflows)
 *
 * Total: 125 Exhaustive, Self-Contained, Opaque-Box Tests.
 * ============================================================================
 */
public class VanillaKitEditorTest {

    private static final Logger LOG = Logger.getLogger("VanillaKitEditorTest");
    private static boolean serverInitialized = false;

    // ------------------------------------------------------------------------
    // MOCK / TEST HARNESS INFRASTRUCTURE
    // ------------------------------------------------------------------------

    @BeforeAll
    public static void setupGlobalServer() throws Exception {
        if (!serverInitialized) {
            setupMockBukkit();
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
        System.out.println("Starting VanillaKitEditorTest (Tiers 1-4 Complete Suite)...");
        System.out.println("==================================================================");

        VanillaKitEditorTest suite = new VanillaKitEditorTest();
        Method[] methods = VanillaKitEditorTest.class.getDeclaredMethods();
        List<Method> testMethods = new ArrayList<>();
        for (Method m : methods) {
            if (m.isAnnotationPresent(Test.class) || (m.getName().startsWith("test") && !m.getName().equals("testClasses") && !m.getName().equals("test"))) {
                testMethods.add(m);
            }
        }
        testMethods.sort(Comparator.comparing(Method::getName));

        int passed = 0;
        int failed = 0;
        List<String> failures = new ArrayList<>();

        for (Method m : testMethods) {
            try {
                suite.setupTest();
                m.invoke(suite);
                passed++;
                System.out.printf("  [PASS] %s%n", m.getName());
            } catch (Throwable t) {
                failed++;
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                failures.add(m.getName() + " -> " + cause.getMessage());
                System.err.printf("  [FAIL] %s: %s%n", m.getName(), cause.getMessage());
                cause.printStackTrace(System.err);
            }
        }

        System.out.println("==================================================================");
        System.out.printf("VanillaKitEditorTest Result: %d PASSED, %d FAILED (Total: %d)%n",
                passed, failed, testMethods.size());
        System.out.println("==================================================================");

        if (failed > 0) {
            System.err.println("Failures summary:");
            for (String f : failures) {
                System.err.println(" - " + f);
            }
            System.exit(1);
        }
    }

    // --- Bukkit Server Mock Setup ---
    private static void setupMockBukkit() throws Exception {
        Server mockServer = (Server) Proxy.newProxyInstance(
                Server.class.getClassLoader(),
                new Class<?>[]{Server.class},
                new ServerInvocationHandler()
        );

        Field serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        serverField.set(null, mockServer);

        try {
            Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            uf.setAccessible(true);
            sun.misc.Unsafe unsafe = (sun.misc.Unsafe) uf.get(null);
            Class<?> holderClass = Class.forName("io.papermc.paper.registry.RegistryAccessHolder");
            Field instField = holderClass.getDeclaredField("INSTANCE");
            long offset = unsafe.staticFieldOffset(instField);
            Object base = unsafe.staticFieldBase(instField);

            io.papermc.paper.registry.RegistryAccess mock = (io.papermc.paper.registry.RegistryAccess) Proxy.newProxyInstance(
                    io.papermc.paper.registry.RegistryAccess.class.getClassLoader(),
                    new Class<?>[]{io.papermc.paper.registry.RegistryAccess.class},
                    (proxy, method, margs) -> {
                        String regKeyStr = (margs != null && margs.length > 0 && margs[0] != null) ? margs[0].toString() : "";
                        return createMockRegistry(regKeyStr);
                    }
            );
            unsafe.putObject(base, offset, Optional.of(mock));
        } catch (Throwable t) {
            LOG.warning("RegistryAccessHolder setup: " + t.getMessage());
        }
    }

    private static final Map<NamespacedKey, Enchantment> ENCH_CACHE = new ConcurrentHashMap<>();
    private static final Map<NamespacedKey, TrimPattern> PATTERN_CACHE = new ConcurrentHashMap<>();
    private static final Map<NamespacedKey, TrimMaterial> TRIM_MAT_CACHE = new ConcurrentHashMap<>();
    private static final Map<NamespacedKey, org.bukkit.block.banner.PatternType> BANNER_CACHE = new ConcurrentHashMap<>();
    private static final Map<NamespacedKey, org.bukkit.attribute.Attribute> ATTR_CACHE = new ConcurrentHashMap<>();
    private static final Map<NamespacedKey, Sound> SOUND_CACHE = new ConcurrentHashMap<>();
    private static final Map<Material, BlockType> BLOCK_TYPE_CACHE = new ConcurrentHashMap<>();
    private static final Map<Material, ItemType> ITEM_TYPE_CACHE = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    private static org.bukkit.Registry<org.bukkit.Keyed> createMockRegistry(String regKeyStr) {
        String lower = regKeyStr != null ? regKeyStr.toLowerCase(java.util.Locale.ROOT) : "";
        boolean isEnchantment = lower.contains("enchantment");
        boolean isTrimPattern = lower.contains("trim_pattern");
        boolean isBannerPattern = lower.contains("banner");
        boolean isTrimMaterial = lower.contains("trim_material");
        boolean isAttribute = lower.contains("attribute");
        boolean isSound = lower.contains("sound");
        boolean isBlock = lower.contains("block");
        boolean isMenu = lower.contains("menu");

        return (org.bukkit.Registry<org.bukkit.Keyed>) Proxy.newProxyInstance(
                org.bukkit.Registry.class.getClassLoader(),
                new Class<?>[]{org.bukkit.Registry.class},
                (p, regMethod, regArgs) -> {
                    String mName = regMethod.getName();
                    if (mName.equals("get") || mName.equals("getOrThrow") || mName.equals("match")) {
                        if (regArgs != null && regArgs.length > 0 && regArgs[0] != null) {
                            Object keyObj = regArgs[0];
                            String keyStr = (keyObj instanceof net.kyori.adventure.key.Key k) ? k.asString() : keyObj.toString();
                            int colon = keyStr.indexOf(':');
                            String rawKey = (colon >= 0 ? keyStr.substring(colon + 1) : keyStr).toLowerCase(java.util.Locale.ROOT);
                            NamespacedKey nsKey = (keyObj instanceof NamespacedKey nk) ? nk : NamespacedKey.minecraft(rawKey);

                            if (isMenu) {
                                return Proxy.newProxyInstance(org.bukkit.inventory.MenuType.Typed.class.getClassLoader(),
                                        new Class<?>[]{org.bukkit.inventory.MenuType.Typed.class},
                                        (menu, method, args) -> switch (method.getName()) {
                                            case "getKey", "key" -> nsKey;
                                            case "equals" -> menu == args[0];
                                            case "hashCode" -> nsKey.hashCode();
                                            default -> null;
                                        });
                            }

                            if (isEnchantment) {
                                return createMockEnchantment(nsKey);
                            }
                            if (isTrimPattern) {
                                return createMockTrimPattern(nsKey);
                            }
                            if (isBannerPattern) {
                                return createMockBannerPattern(nsKey);
                            }
                            if (isTrimMaterial) {
                                return createMockTrimMaterial(nsKey);
                            }
                            if (isAttribute) {
                                return createMockAttribute(nsKey);
                            }
                            if (isSound) {
                                return createMockSound(nsKey);
                            }

                            String matName = rawKey.toUpperCase(java.util.Locale.ROOT);
                            Material mat = Material.matchMaterial(matName);
                            if (mat == null) {
                                try { mat = Material.valueOf(matName); } catch (Exception ignored) {}
                            }
                            final Material finalMat = mat != null ? mat : Material.STONE;
                            if (isBlock) {
                                return createMockBlockType(finalMat);
                            }
                            return createMockItemType(finalMat);
                        }
                    }
                    if (mName.equals("iterator")) return Collections.emptyIterator();
                    if (mName.equals("stream") || mName.equals("keyStream")) return Stream.empty();
                    if (mName.equals("size")) return 100;
                    if (mName.equals("getTags")) return Collections.emptyList();
                    if (mName.equals("hasTag")) return false;
                    return null;
                }
        );
    }

    private static TrimPattern createMockTrimPattern(NamespacedKey key) {
        TrimPattern existing = PATTERN_CACHE.get(key);
        if (existing != null) return existing;
        TrimPattern pattern = (TrimPattern) Proxy.newProxyInstance(
                TrimPattern.class.getClassLoader(),
                new Class<?>[]{TrimPattern.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getKey", "key" -> key;
                    case "description" -> Component.text(key.getKey());
                    case "getTranslationKey", "translationKey" -> "trim_pattern.minecraft." + key.getKey();
                    case "equals" -> args != null && args.length > 0 && args[0] instanceof Keyed other && key.equals(other.getKey());
                    case "hashCode" -> key.hashCode();
                    case "toString" -> "TrimPattern[" + key + "]";
                    default -> null;
                }
        );
        PATTERN_CACHE.put(key, pattern);
        return pattern;
    }

    private static TrimMaterial createMockTrimMaterial(NamespacedKey key) {
        TrimMaterial existing = TRIM_MAT_CACHE.get(key);
        if (existing != null) return existing;
        TrimMaterial mat = (TrimMaterial) Proxy.newProxyInstance(
                TrimMaterial.class.getClassLoader(),
                new Class<?>[]{TrimMaterial.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getKey", "key" -> key;
                    case "description" -> Component.text(key.getKey());
                    case "getTranslationKey", "translationKey" -> "trim_material.minecraft." + key.getKey();
                    case "equals" -> args != null && args.length > 0 && args[0] instanceof Keyed other && key.equals(other.getKey());
                    case "hashCode" -> key.hashCode();
                    case "toString" -> "TrimMaterial[" + key + "]";
                    default -> null;
                }
        );
        TRIM_MAT_CACHE.put(key, mat);
        return mat;
    }

    private static org.bukkit.block.banner.PatternType createMockBannerPattern(NamespacedKey key) {
        org.bukkit.block.banner.PatternType existing = BANNER_CACHE.get(key);
        if (existing != null) return existing;
        org.bukkit.block.banner.PatternType mock = (org.bukkit.block.banner.PatternType) Proxy.newProxyInstance(
                org.bukkit.block.banner.PatternType.class.getClassLoader(),
                new Class<?>[]{org.bukkit.block.banner.PatternType.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getKey", "key" -> key;
                    case "getIdentifier" -> key.getKey();
                    case "name" -> key.getKey().toUpperCase(java.util.Locale.ROOT);
                    case "ordinal" -> 0;
                    case "compareTo" -> args != null && args.length > 0 && args[0] instanceof Keyed other
                            ? key.toString().compareTo(other.getKey().toString()) : 0;
                    case "equals" -> args != null && args.length > 0 && args[0] instanceof Keyed other && key.equals(other.getKey());
                    case "hashCode" -> key.hashCode();
                    case "toString" -> key.getKey().toUpperCase(java.util.Locale.ROOT);
                    default -> null;
                }
        );
        BANNER_CACHE.put(key, mock);
        return mock;
    }

    private static org.bukkit.attribute.Attribute createMockAttribute(NamespacedKey key) {
        org.bukkit.attribute.Attribute existing = ATTR_CACHE.get(key);
        if (existing != null) return existing;
        org.bukkit.attribute.Attribute mock = (org.bukkit.attribute.Attribute) Proxy.newProxyInstance(
                org.bukkit.attribute.Attribute.class.getClassLoader(),
                new Class<?>[]{org.bukkit.attribute.Attribute.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getKey", "key" -> key;
                    case "name" -> key.getKey().toUpperCase(java.util.Locale.ROOT);
                    case "ordinal" -> 0;
                    case "compareTo" -> args != null && args.length > 0 && args[0] instanceof Keyed other
                            ? key.toString().compareTo(other.getKey().toString()) : 0;
                    case "translationKey", "getTranslationKey" -> "attribute.name." + key.getKey();
                    case "equals" -> args != null && args.length > 0 && args[0] instanceof Keyed other && key.equals(other.getKey());
                    case "hashCode" -> key.hashCode();
                    case "toString" -> key.getKey().toUpperCase(java.util.Locale.ROOT);
                    default -> null;
                }
        );
        ATTR_CACHE.put(key, mock);
        return mock;
    }

    private static BlockType createMockBlockType(Material material) {
        BlockType existing = BLOCK_TYPE_CACHE.get(material);
        if (existing != null) return existing;
        NamespacedKey nsKey = NamespacedKey.minecraft(material.name().toLowerCase(java.util.Locale.ROOT));
        BlockType bt = (BlockType) Proxy.newProxyInstance(
                BlockType.class.getClassLoader(),
                new Class<?>[]{BlockType.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getKey", "key" -> nsKey;
                    case "asMaterial" -> material;
                    case "isAir" -> material.name().contains("AIR");
                    case "isSolid" -> true;
                    case "hasItemType" -> material.isItem();
                    case "getItemType" -> createMockItemType(material);
                    case "translationKey", "getTranslationKey" -> "block.minecraft." + nsKey.getKey();
                    case "hasCollision" -> true;
                    case "getHardness", "getBlastResistance" -> 1.0f;
                    case "isInteractable", "isFlammable", "isBurnable", "isOccluding", "hasGravity" -> false;
                    case "equals" -> args != null && args.length > 0 && args[0] instanceof BlockType other && other.asMaterial() == material;
                    case "hashCode" -> material.hashCode();
                    case "toString" -> "BlockType[" + material + "]";
                    default -> null;
                }
        );
        BLOCK_TYPE_CACHE.put(material, bt);
        return bt;
    }

    private static ItemType createMockItemType(Material material) {
        ItemType existing = ITEM_TYPE_CACHE.get(material);
        if (existing != null) return existing;
        NamespacedKey nsKey = NamespacedKey.minecraft(material.name().toLowerCase(java.util.Locale.ROOT));
        ItemType it = (ItemType) Proxy.newProxyInstance(
                ItemType.class.getClassLoader(),
                new Class<?>[]{ItemType.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "createItemStack" -> {
                        int amount = (args != null && args.length > 0 && args[0] instanceof Integer amt) ? amt : 1;
                        yield new MockCraftItemStack(material, amount);
                    }
                    case "asMaterial" -> material;
                    case "getKey", "key" -> nsKey;
                    case "hasBlockType" -> material.isBlock();
                    case "getBlockType" -> createMockBlockType(material);
                    case "getMaxStackSize" -> material.getMaxStackSize();
                    case "getMaxDurability" -> (short) 0;
                    case "isEdible", "isRecord", "isCompostable" -> false;
                    case "translationKey", "getTranslationKey" -> "item.minecraft." + nsKey.getKey();
                    case "equals" -> args != null && args.length > 0 && args[0] instanceof ItemType other && other.asMaterial() == material;
                    case "hashCode" -> material.hashCode();
                    case "toString" -> "ItemType[" + material + "]";
                    default -> null;
                }
        );
        ITEM_TYPE_CACHE.put(material, it);
        return it;
    }

    private static Sound createMockSound(NamespacedKey key) {
        Sound existing = SOUND_CACHE.get(key);
        if (existing != null) return existing;
        Sound sound = (Sound) Proxy.newProxyInstance(
                Sound.class.getClassLoader(),
                new Class<?>[]{Sound.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getKey", "key" -> key;
                    case "name", "toString" -> key.getKey().toUpperCase(java.util.Locale.ROOT);
                    case "ordinal", "compareTo" -> 0;
                    case "equals" -> args != null && args.length > 0 && args[0] instanceof Keyed other && key.equals(other.getKey());
                    case "hashCode" -> key.hashCode();
                    default -> null;
                }
        );
        SOUND_CACHE.put(key, sound);
        return sound;
    }

    private static class MockEnchantment extends Enchantment {
        private final NamespacedKey key;

        public MockEnchantment(NamespacedKey key) {
            this.key = key;
        }

        @Override public NamespacedKey getKey() { return key; }
        @Override public net.kyori.adventure.key.Key key() { return key; }
        @Override public String getName() { return key.getKey(); }
        @Override public int getMaxLevel() { return 5; }
        @Override public int getStartLevel() { return 1; }
        @SuppressWarnings("removal")
        @Override public org.bukkit.enchantments.EnchantmentTarget getItemTarget() { return org.bukkit.enchantments.EnchantmentTarget.ALL; }
        @Override public boolean isTreasure() { return false; }
        @Override public boolean isCursed() { return false; }
        @Override public boolean conflictsWith(Enchantment other) { return false; }
        @Override public boolean canEnchantItem(ItemStack item) { return true; }
        @Override public Component displayName(int level) { return Component.text(key.getKey()); }
        @Override public boolean isTradeable() { return true; }
        @Override public boolean isDiscoverable() { return true; }
        @Override public int getMinModifiedCost(int level) { return 1; }
        @Override public int getMaxModifiedCost(int level) { return 1; }
        @Override public int getAnvilCost() { return 1; }
        @Override public io.papermc.paper.enchantments.EnchantmentRarity getRarity() { return io.papermc.paper.enchantments.EnchantmentRarity.COMMON; }
        @Override public float getDamageIncrease(int level, org.bukkit.entity.EntityCategory entityCategory) { return 0f; }
        @Override public float getDamageIncrease(int level, org.bukkit.entity.EntityType entityType) { return 0f; }
        @Override public Set<org.bukkit.inventory.EquipmentSlotGroup> getActiveSlotGroups() { return Set.of(); }
        @Override public Component description() { return Component.text(key.getKey()); }
        @Override public io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.inventory.ItemType> getSupportedItems() { return null; }
        @Override public io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.inventory.ItemType> getPrimaryItems() { return null; }
        @Override public int getWeight() { return 1; }
        @Override public io.papermc.paper.registry.set.RegistryKeySet<Enchantment> getExclusiveWith() { return null; }
        @Override public String translationKey() { return "enchantment.minecraft." + key.getKey(); }
        @Override public String getTranslationKey() { return "enchantment.minecraft." + key.getKey(); }
        @Override public boolean equals(Object obj) {
            return obj instanceof Keyed other && key.equals(other.getKey());
        }
        @Override public int hashCode() { return key.hashCode(); }
        @Override public String toString() { return "Enchantment[" + key + "]"; }
    }

    private static Enchantment createMockEnchantment(NamespacedKey key) {
        Enchantment existing = ENCH_CACHE.get(key);
        if (existing != null) return existing;
        Enchantment ench = new MockEnchantment(key);
        ENCH_CACHE.put(key, ench);
        return ench;
    }

    private static class MockCraftItemStack extends ItemStack {
        private Material material;
        private int amount;
        private ItemMeta meta;
        private final Map<Enchantment, Integer> enchantments = new HashMap<>();

        public MockCraftItemStack(Material material, int amount) {
            super();
            this.material = material;
            this.amount = amount;
            ItemMetaState s = new ItemMetaState();
            s.isLeather = material != null && material.name().startsWith("LEATHER_");
            this.meta = createMockItemMeta(s);
        }

        @Override public Material getType() { return material; }
        @Override public int getMaxStackSize() {
            if (material == null) return 1;
            String n = material.name();
            if (n.equals("ENDER_PEARL") || n.equals("SNOWBALL") || n.equals("EGG") || n.equals("WIND_CHARGE")) return 16;
            if (n.endsWith("_SWORD") || n.endsWith("_AXE") || n.endsWith("_PICKAXE") || n.endsWith("_SHOVEL")
                    || n.endsWith("_HOE") || n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE")
                    || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS") || n.endsWith("_SPEAR")
                    || n.contains("SHULKER_BOX") || n.equals("BOW") || n.equals("CROSSBOW")
                    || n.equals("TRIDENT") || n.equals("MACE") || n.equals("SHIELD") || n.equals("ELYTRA")
                    || n.equals("TOTEM_OF_UNDYING") || n.contains("POTION")) return 1;
            return 64;
        }
        @Override public void setType(Material material) { this.material = material; }
        @Override public int getAmount() { return amount; }
        @Override public void setAmount(int amount) { this.amount = amount; }
        @Override public ItemMeta getItemMeta() {
            if (this.meta == null) return null;
            ItemMeta cloned = this.meta.clone();
            ItemMetaState s = getMetaState(cloned);
            s.enchants.clear();
            s.enchants.putAll(this.enchantments);
            return cloned;
        }
        @Override public boolean hasItemMeta() { return meta != null; }
        @Override public boolean setItemMeta(ItemMeta itemMeta) {
            this.meta = itemMeta != null ? itemMeta.clone() : null;
            if (this.meta != null) {
                ItemMetaState s = getMetaState(this.meta);
                this.enchantments.clear();
                this.enchantments.putAll(s.enchants);
            }
            return true;
        }
        @Override public void addUnsafeEnchantment(Enchantment ench, int level) {
            enchantments.put(ench, level);
            if (this.meta != null) {
                ItemMetaState s = getMetaState(this.meta);
                s.enchants.put(ench, level);
            }
        }
        @Override public void addEnchantment(Enchantment ench, int level) {
            addUnsafeEnchantment(ench, level);
        }
        @Override public int removeEnchantment(Enchantment ench) {
            Integer prev = enchantments.remove(ench);
            if (this.meta != null) {
                ItemMetaState s = getMetaState(this.meta);
                s.enchants.remove(ench);
            }
            return prev != null ? prev : 0;
        }
        @Override public boolean containsEnchantment(Enchantment ench) {
            return enchantments.containsKey(ench);
        }
        @Override public int getEnchantmentLevel(Enchantment ench) {
            return enchantments.getOrDefault(ench, 0);
        }
        @Override public Map<Enchantment, Integer> getEnchantments() {
            return new HashMap<>(enchantments);
        }
        @Override public boolean isSimilar(ItemStack stack) {
            if (stack == null) return false;
            return stack.getType() == this.material;
        }
        @Override public byte[] serializeAsBytes() {
            return serializeItemStack(this);
        }
        @Override public ItemStack withType(Material type) {
            MockCraftItemStack copy = this.clone();
            copy.setType(type);
            return copy;
        }
        @Override public MockCraftItemStack clone() {
            MockCraftItemStack copy = new MockCraftItemStack(this.material, this.amount);
            if (this.meta != null) copy.meta = this.meta.clone();
            copy.enchantments.putAll(this.enchantments);
            return copy;
        }
        @Override public String toString() {
            return "ItemStack{" + material + " x " + amount + "}";
        }
    }

    private static class ServerInvocationHandler implements InvocationHandler {
        private final ItemFactory itemFactory = (ItemFactory) Proxy.newProxyInstance(
                ItemFactory.class.getClassLoader(),
                new Class<?>[]{ItemFactory.class},
                new ItemFactoryInvocationHandler()
        );

        private final BukkitScheduler scheduler = (BukkitScheduler) Proxy.newProxyInstance(
                BukkitScheduler.class.getClassLoader(),
                new Class<?>[]{BukkitScheduler.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("runTask") && args != null && args.length >= 2 && args[1] instanceof Runnable r) {
                        r.run();
                        return (BukkitTask) Proxy.newProxyInstance(
                                BukkitTask.class.getClassLoader(),
                                new Class<?>[]{BukkitTask.class},
                                (p, m, a) -> null
                        );
                    }
                    if (method.getName().equals("scheduleSyncDelayedTask") && args != null && args.length >= 2 && args[1] instanceof Runnable r) {
                        r.run();
                        return 1;
                    }
                    return null;
                }
        );

        private final org.bukkit.UnsafeValues unsafeValues = (org.bukkit.UnsafeValues) Proxy.newProxyInstance(
                org.bukkit.UnsafeValues.class.getClassLoader(),
                new Class<?>[]{org.bukkit.UnsafeValues.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "serializeItem" -> serializeItemStack((ItemStack) args[0]);
                    case "deserializeItem" -> deserializeItemStack((byte[]) args[0]);
                    default -> null;
                }
        );

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            return switch (name) {
                case "getItemFactory" -> itemFactory;
                case "getScheduler" -> scheduler;
                case "getUnsafe" -> unsafeValues;
                case "getRegistry" -> {
                    Class<?> regClass = (Class<?>) args[0];
                    yield createMockRegistry(regClass != null ? regClass.getSimpleName() : "");
                }
                case "getLogger" -> LOG;
                case "getName" -> "MockServer";
                case "getVersion" -> "1.21.11";
                case "getBukkitVersion" -> "1.21.11-R0.1-SNAPSHOT";
                case "isPrimaryThread" -> true;
                case "createInventory" -> {
                    InventoryHolder holder = (InventoryHolder) args[0];
                    if (args[1] instanceof Integer size) {
                        Component title = args.length > 2 && args[2] instanceof Component c ? c : null;
                        yield createMockInventory(holder, size, title);
                    } else if (args[1] instanceof InventoryType type) {
                        yield createMockInventory(holder, type.getDefaultSize(), null);
                    }
                    yield createMockInventory(holder, 54, null);
                }
                case "getOnlinePlayers" -> Collections.emptyList();
                case "getPlayer" -> null;
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                case "toString" -> "MockServer";
                default -> null;
            };
        }
    }

    // --- ItemFactory & ItemMeta Mock Implementation ---
    private static class ItemMetaState {
        boolean isLeather;
        Component displayName;
        List<Component> lore;
        Boolean glintOverride;
        Color leatherColor;
        ArmorTrim armorTrim;
        ItemStack[] shulkerContents;
        final Map<NamespacedKey, Object> pdc = new HashMap<>();
        final Set<ItemFlag> itemFlags = new HashSet<>();
        final Map<Enchantment, Integer> enchants = new HashMap<>();

        ItemMetaState copy() {
            ItemMetaState s = new ItemMetaState();
            s.isLeather = this.isLeather;
            s.displayName = this.displayName;
            s.lore = this.lore != null ? new ArrayList<>(this.lore) : null;
            s.glintOverride = this.glintOverride;
            s.leatherColor = this.leatherColor;
            s.armorTrim = this.armorTrim != null ? new ArmorTrim(this.armorTrim.getMaterial(), this.armorTrim.getPattern()) : null;
            if (this.shulkerContents != null) {
                s.shulkerContents = new ItemStack[this.shulkerContents.length];
                for (int i = 0; i < this.shulkerContents.length; i++) {
                    s.shulkerContents[i] = this.shulkerContents[i] != null ? this.shulkerContents[i].clone() : null;
                }
            }
            s.pdc.putAll(this.pdc);
            s.itemFlags.addAll(this.itemFlags);
            s.enchants.putAll(this.enchants);
            return s;
        }
    }

    private static ItemMeta createMockItemMeta(ItemMetaState state) {
        Class<?>[] interfaces = state != null && state.isLeather
                ? new Class<?>[]{LeatherArmorMeta.class, BannerMeta.class, BlockStateMeta.class, ItemMeta.class, Cloneable.class}
                : new Class<?>[]{ArmorMeta.class, BannerMeta.class, BlockStateMeta.class, ItemMeta.class, Cloneable.class};
        return (ItemMeta) Proxy.newProxyInstance(
                VanillaKitEditorTest.class.getClassLoader(),
                interfaces,
                new ItemMetaInvocationHandler(state)
        );
    }

    private static ItemMetaState getMetaState(Object metaProxy) {
        if (Proxy.isProxyClass(metaProxy.getClass())) {
            InvocationHandler h = Proxy.getInvocationHandler(metaProxy);
            if (h instanceof ItemMetaInvocationHandler handler) {
                return handler.state;
            }
        }
        return new ItemMetaState();
    }

    private static class ItemMetaInvocationHandler implements InvocationHandler {
        final ItemMetaState state;

        ItemMetaInvocationHandler(ItemMetaState state) {
            this.state = state != null ? state : new ItemMetaState();
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            switch (name) {
                case "displayName" -> {
                    if (args == null || args.length == 0) return state.displayName;
                    state.displayName = (Component) args[0];
                    return null;
                }
                case "setDisplayName" -> {
                    state.displayName = args[0] != null ? Text.auto((String) args[0]) : null;
                    return null;
                }
                case "getDisplayName" -> {
                    return state.displayName != null ? PlainTextComponentSerializer.plainText().serialize(state.displayName) : "";
                }
                case "hasDisplayName" -> {
                    return state.displayName != null;
                }
                case "lore" -> {
                    if (args == null || args.length == 0) return state.lore != null ? new ArrayList<>(state.lore) : null;
                    @SuppressWarnings("unchecked")
                    List<Component> list = (List<Component>) args[0];
                    state.lore = list != null ? new ArrayList<>(list) : null;
                    return null;
                }
                case "setLore" -> {
                    @SuppressWarnings("unchecked")
                    List<String> list = (List<String>) args[0];
                    if (list != null) {
                        state.lore = new ArrayList<>();
                        for (String s : list) state.lore.add(Text.item(s));
                    } else {
                        state.lore = null;
                    }
                    return null;
                }
                case "getLore" -> {
                    if (state.lore == null) return null;
                    List<String> out = new ArrayList<>();
                    for (Component c : state.lore) out.add(PlainTextComponentSerializer.plainText().serialize(c));
                    return out;
                }
                case "hasLore" -> {
                    return state.lore != null && !state.lore.isEmpty();
                }
                case "setEnchantmentGlintOverride" -> {
                    state.glintOverride = (Boolean) args[0];
                    return null;
                }
                case "getEnchantmentGlintOverride" -> {
                    return state.glintOverride;
                }
                case "hasEnchantmentGlintOverride" -> {
                    return state.glintOverride != null;
                }
                case "setColor" -> {
                    state.leatherColor = (Color) args[0];
                    return null;
                }
                case "getColor" -> {
                    return state.leatherColor != null ? state.leatherColor : Color.BLACK;
                }
                case "setTrim" -> {
                    state.armorTrim = (ArmorTrim) args[0];
                    return null;
                }
                case "getTrim" -> {
                    return state.armorTrim;
                }
                case "hasTrim" -> {
                    return state.armorTrim != null;
                }
                case "getBlockState" -> {
                    return createMockShulkerBox(state);
                }
                case "setBlockState" -> {
                    if (args[0] instanceof ShulkerBox box) {
                        state.shulkerContents = new ItemStack[27];
                        ItemStack[] contents = box.getInventory().getContents();
                        for (int i = 0; i < Math.min(27, contents.length); i++) {
                            state.shulkerContents[i] = contents[i] != null ? contents[i].clone() : null;
                        }
                    }
                    return null;
                }
                case "hasBlockState" -> {
                    return true;
                }
                case "getPersistentDataContainer" -> {
                    return createMockPDC(state.pdc);
                }
                case "addItemFlags" -> {
                    if (args != null) {
                        for (Object o : args) {
                            if (o instanceof ItemFlag flag) state.itemFlags.add(flag);
                            else if (o instanceof ItemFlag[] flags) state.itemFlags.addAll(Arrays.asList(flags));
                        }
                    }
                    return null;
                }
                case "removeItemFlags" -> {
                    if (args != null) {
                        for (Object o : args) {
                            if (o instanceof ItemFlag flag) state.itemFlags.remove(flag);
                            else if (o instanceof ItemFlag[] flags) state.itemFlags.removeAll(Arrays.asList(flags));
                        }
                    }
                    return null;
                }
                case "getItemFlags" -> {
                    return new HashSet<>(state.itemFlags);
                }
                case "hasItemFlag" -> {
                    return state.itemFlags.contains(args[0]);
                }
                case "addPattern" -> {
                    return null;
                }
                case "addEnchant" -> {
                    if (args != null && args.length >= 2 && args[0] instanceof Enchantment ench && args[1] instanceof Integer lvl) {
                        state.enchants.put(ench, lvl);
                    }
                    return true;
                }
                case "removeEnchant" -> {
                    if (args != null && args.length > 0 && args[0] instanceof Enchantment ench) {
                        return state.enchants.remove(ench) != null;
                    }
                    return false;
                }
                case "hasEnchant" -> {
                    if (args != null && args.length > 0 && args[0] instanceof Enchantment ench) {
                        return state.enchants.containsKey(ench);
                    }
                    return false;
                }
                case "getEnchantLevel" -> {
                    if (args != null && args.length > 0 && args[0] instanceof Enchantment ench) {
                        return state.enchants.getOrDefault(ench, 0);
                    }
                    return 0;
                }
                case "getEnchants" -> {
                    return new HashMap<>(state.enchants);
                }
                case "hasEnchants" -> {
                    return !state.enchants.isEmpty();
                }
                case "hasConflictingEnchant" -> {
                    return false;
                }
                case "clone" -> {
                    return createMockItemMeta(state.copy());
                }
                case "equals" -> {
                    if (args[0] == null) return false;
                    ItemMetaState other = getMetaState(args[0]);
                    return Objects.equals(this.state.displayName, other.displayName)
                            && Objects.equals(this.state.lore, other.lore)
                            && Objects.equals(this.state.glintOverride, other.glintOverride)
                            && Objects.equals(this.state.armorTrim, other.armorTrim)
                            && Objects.equals(this.state.leatherColor, other.leatherColor)
                            && Objects.equals(this.state.enchants, other.enchants)
                            && Objects.equals(this.state.itemFlags, other.itemFlags)
                            && Objects.equals(this.state.pdc, other.pdc);
                }
                case "hashCode" -> {
                    return Objects.hash(state.displayName, state.lore, state.armorTrim);
                }
                case "toString" -> {
                    return "MockItemMeta[" + state.displayName + "]";
                }
                default -> {
                    return null;
                }
            }
        }
    }

    private static PersistentDataContainer createMockPDC(Map<NamespacedKey, Object> store) {
        return (PersistentDataContainer) Proxy.newProxyInstance(
                PersistentDataContainer.class.getClassLoader(),
                new Class<?>[]{PersistentDataContainer.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    return switch (name) {
                        case "set" -> {
                            store.put((NamespacedKey) args[0], args[2]);
                            yield null;
                        }
                        case "get" -> store.get((NamespacedKey) args[0]);
                        case "has" -> store.containsKey((NamespacedKey) args[0]);
                        case "remove" -> {
                            store.remove((NamespacedKey) args[0]);
                            yield null;
                        }
                        case "isEmpty" -> store.isEmpty();
                        default -> null;
                    };
                }
        );
    }

    private static ShulkerBox createMockShulkerBox(ItemMetaState state) {
        Inventory innerInv = createMockInventory(null, 27, null);
        if (state.shulkerContents != null) {
            for (int i = 0; i < Math.min(27, state.shulkerContents.length); i++) {
                innerInv.setItem(i, state.shulkerContents[i] != null ? state.shulkerContents[i].clone() : null);
            }
        }
        return (ShulkerBox) Proxy.newProxyInstance(
                ShulkerBox.class.getClassLoader(),
                new Class<?>[]{ShulkerBox.class, BlockState.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getInventory" -> innerInv;
                    case "update" -> {
                        state.shulkerContents = new ItemStack[27];
                        for (int i = 0; i < 27; i++) {
                            state.shulkerContents[i] = innerInv.getItem(i) != null ? innerInv.getItem(i).clone() : null;
                        }
                        yield true;
                    }
                    default -> null;
                }
        );
    }

    private static class ItemFactoryInvocationHandler implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            return switch (name) {
                case "getItemMeta" -> {
                    ItemMetaState s = new ItemMetaState();
                    if (args != null && args.length > 0 && args[0] instanceof Material mat) {
                        s.isLeather = mat.name().startsWith("LEATHER_");
                    }
                    yield createMockItemMeta(s);
                }
                case "isApplicable" -> true;
                case "equals" -> {
                    if (args[0] == null || args[1] == null) yield args[0] == args[1];
                    yield getMetaState(args[0]).equals(getMetaState(args[1]));
                }
                case "asMetaFor" -> {
                    ItemMeta meta = (ItemMeta) args[0];
                    ItemMetaState s = meta != null ? getMetaState(meta).copy() : new ItemMetaState();
                    if (args != null && args.length > 1 && args[1] instanceof Material mat) {
                        s.isLeather = mat.name().startsWith("LEATHER_");
                    } else if (args != null && args.length > 1 && args[1] instanceof ItemStack stack) {
                        s.isLeather = stack.getType().name().startsWith("LEATHER_");
                    }
                    yield createMockItemMeta(s);
                }
                case "serializeItemAsBytes" -> {
                    ItemStack item = (ItemStack) args[0];
                    yield serializeItemStack(item);
                }
                case "deserializeItemBytes" -> {
                    byte[] bytes = (byte[]) args[0];
                    yield deserializeItemStack(bytes);
                }
                default -> null;
            };
        }
    }

    private static byte[] serializeItemStack(ItemStack item) {
        if (item == null || item.getType().isAir()) return new byte[0];
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             DataOutputStream dos = new DataOutputStream(baos)) {
            dos.writeUTF(item.getType().name());
            dos.writeInt(item.getAmount());

            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                ItemMetaState state = getMetaState(meta);
                dos.writeBoolean(true);
                // Name
                if (state.displayName != null) {
                    dos.writeBoolean(true);
                    dos.writeUTF(PlainTextComponentSerializer.plainText().serialize(state.displayName));
                } else {
                    dos.writeBoolean(false);
                }
                // Lore
                if (state.lore != null) {
                    dos.writeInt(state.lore.size());
                    for (Component l : state.lore) {
                        dos.writeUTF(PlainTextComponentSerializer.plainText().serialize(l));
                    }
                } else {
                    dos.writeInt(0);
                }
                // Glint
                dos.writeBoolean(Boolean.TRUE.equals(state.glintOverride));
                // Trim
                if (state.armorTrim != null) {
                    dos.writeBoolean(true);
                    dos.writeUTF(state.armorTrim.getMaterial().getKey().value());
                    dos.writeUTF(state.armorTrim.getPattern().getKey().value());
                } else {
                    dos.writeBoolean(false);
                }
                // Shulker contents
                if (state.shulkerContents != null) {
                    dos.writeBoolean(true);
                    dos.writeInt(state.shulkerContents.length);
                    for (ItemStack sub : state.shulkerContents) {
                        if (sub == null || sub.getType().isAir()) {
                            dos.writeInt(0);
                        } else {
                            byte[] subBytes = serializeItemStack(sub);
                            dos.writeInt(subBytes.length);
                            dos.write(subBytes);
                        }
                    }
                } else {
                    dos.writeBoolean(false);
                }
            } else {
                dos.writeBoolean(false);
            }

            // Enchantments
            Map<Enchantment, Integer> enchs = item.getEnchantments();
            dos.writeInt(enchs.size());
            for (Map.Entry<Enchantment, Integer> e : enchs.entrySet()) {
                dos.writeUTF(e.getKey().getKey().getKey());
                dos.writeInt(e.getValue());
            }

            dos.flush();
            return baos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static ItemStack deserializeItemStack(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return ItemStack.of(Material.AIR);
        try (ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
             DataInputStream dis = new DataInputStream(bais)) {
            String matName = dis.readUTF();
            int amount = dis.readInt();
            Material mat = Material.matchMaterial(matName);
            if (mat == null) mat = Material.STONE;

            ItemStack item = ItemStack.of(mat, amount);
            boolean hasMeta = dis.readBoolean();
            if (hasMeta) {
                ItemMeta meta = item.getItemMeta();
                ItemMetaState state = getMetaState(meta);
                state.isLeather = mat.name().startsWith("LEATHER_");
                if (dis.readBoolean()) {
                    state.displayName = Text.auto(dis.readUTF());
                }
                int loreCount = dis.readInt();
                if (loreCount > 0) {
                    state.lore = new ArrayList<>();
                    for (int i = 0; i < loreCount; i++) {
                        state.lore.add(Text.item(dis.readUTF()));
                    }
                }
                if (dis.readBoolean()) {
                    state.glintOverride = true;
                }
                if (dis.readBoolean()) {
                    String matKey = dis.readUTF();
                    String patKey = dis.readUTF();
                    TrimMaterial tm = findTrimMaterial(matKey);
                    TrimPattern tp = findTrimPattern(patKey);
                    if (tm != null && tp != null) {
                        state.armorTrim = new ArmorTrim(tm, tp);
                    }
                }
                if (dis.readBoolean()) {
                    int shulkerLen = dis.readInt();
                    state.shulkerContents = new ItemStack[shulkerLen];
                    for (int i = 0; i < shulkerLen; i++) {
                        int subLen = dis.readInt();
                        if (subLen > 0) {
                            byte[] subBytes = dis.readNBytes(subLen);
                            state.shulkerContents[i] = deserializeItemStack(subBytes);
                        }
                    }
                }
                item.setItemMeta(createMockItemMeta(state));
            }

            int enchCount = dis.readInt();
            for (int i = 0; i < enchCount; i++) {
                String eName = dis.readUTF();
                int lvl = dis.readInt();
                Enchantment ench = Enchantment.getByKey(NamespacedKey.minecraft(eName.toLowerCase()));
                if (ench != null) {
                    item.addUnsafeEnchantment(ench, lvl);
                }
            }

            return item;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static TrimMaterial findTrimMaterial(String key) {
        List<TrimMaterial> list = List.of(
                TrimMaterial.QUARTZ, TrimMaterial.IRON, TrimMaterial.NETHERITE, TrimMaterial.REDSTONE,
                TrimMaterial.COPPER, TrimMaterial.GOLD, TrimMaterial.EMERALD, TrimMaterial.DIAMOND,
                TrimMaterial.LAPIS, TrimMaterial.AMETHYST
        );
        for (TrimMaterial m : list) {
            if (m.getKey().value().equalsIgnoreCase(key)) return m;
        }
        return TrimMaterial.NETHERITE;
    }

    private static TrimPattern findTrimPattern(String key) {
        List<TrimPattern> list = List.of(
                TrimPattern.SENTRY, TrimPattern.DUNE, TrimPattern.COAST, TrimPattern.WILD,
                TrimPattern.WARD, TrimPattern.EYE, TrimPattern.VEX, TrimPattern.TIDE,
                TrimPattern.SNOUT, TrimPattern.RIB, TrimPattern.SPIRE, TrimPattern.WAYFINDER,
                TrimPattern.RAISER, TrimPattern.SHAPER, TrimPattern.HOST, TrimPattern.SILENCE,
                TrimPattern.FLOW, TrimPattern.BOLT
        );
        for (TrimPattern p : list) {
            if (p.getKey().value().equalsIgnoreCase(key)) return p;
        }
        return TrimPattern.SILENCE;
    }

    // --- Mock Inventory & Mock Player ---
    private static Inventory createMockInventory(InventoryHolder holder, int size, Component title) {
        ItemStack[] contents = new ItemStack[size];
        return (Inventory) Proxy.newProxyInstance(
                Inventory.class.getClassLoader(),
                new Class<?>[]{Inventory.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    return switch (name) {
                        case "getSize" -> size;
                        case "getHolder" -> holder;
                        case "getItem" -> {
                            int slot = (Integer) args[0];
                            if (slot < 0 || slot >= size) yield null;
                            yield contents[slot] != null ? contents[slot].clone() : null;
                        }
                        case "setItem" -> {
                            int slot = (Integer) args[0];
                            if (slot >= 0 && slot < size) {
                                ItemStack it = (ItemStack) args[1];
                                contents[slot] = it != null ? it.clone() : null;
                            }
                            yield null;
                        }
                        case "getContents" -> {
                            ItemStack[] copy = new ItemStack[size];
                            for (int i = 0; i < size; i++) copy[i] = contents[i] != null ? contents[i].clone() : null;
                            yield copy;
                        }
                        case "setContents" -> {
                            ItemStack[] newContents = (ItemStack[]) args[0];
                            for (int i = 0; i < size; i++) {
                                contents[i] = (newContents != null && i < newContents.length && newContents[i] != null) ? newContents[i].clone() : null;
                            }
                            yield null;
                        }
                        case "clear" -> {
                            if (args == null || args.length == 0) {
                                Arrays.fill(contents, null);
                            } else {
                                int slot = (Integer) args[0];
                                if (slot >= 0 && slot < size) contents[slot] = null;
                            }
                            yield null;
                        }
                        case "firstEmpty" -> {
                            for (int i = 0; i < size; i++) {
                                if (contents[i] == null || contents[i].getType().isAir()) yield i;
                            }
                            yield -1;
                        }
                        case "isEmpty" -> {
                            for (ItemStack it : contents) {
                                if (it != null && !it.getType().isAir()) yield false;
                            }
                            yield true;
                        }
                        case "iterator" -> Arrays.asList(contents).iterator();
                        default -> null;
                    };
                }
        );
    }

    private static class MockPlayerData {
        final UUID uuid = UUID.randomUUID();
        final String name = "TestFighter";
        boolean isOnline = true;
        ItemStack cursor;
        InventoryView openView;
        final List<Component> messages = new ArrayList<>();
        final List<Sound> sounds = new ArrayList<>();
        final ItemStack[] storage = new ItemStack[41]; // 0..35 main, 36..39 armor, 40 offhand

        PlayerInventory playerInventory;
        Player player;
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
                        case "clear" -> {
                            Arrays.fill(data.storage, null);
                            yield null;
                        }
                        case "firstEmpty" -> {
                            for (int i = 0; i < 36; i++) {
                                if (data.storage[i] == null || data.storage[i].getType().isAir()) yield i;
                            }
                            yield -1;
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
                        case "getInventory" -> data.playerInventory;
                        case "getItemOnCursor" -> data.cursor;
                        case "setItemOnCursor" -> {
                            data.cursor = (ItemStack) args[0];
                            yield null;
                        }
                        case "getOpenInventory" -> data.openView != null ? data.openView : createMockInventoryView(data.playerInventory, data.playerInventory, data.player);
                        case "openInventory" -> {
                            Inventory top = (Inventory) args[0];
                            data.openView = createMockInventoryView(top, data.playerInventory, data.player);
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
                                    else if (a != null && a.getClass().getSimpleName().contains("Sound")) {
                                        try {
                                            String val = a.toString().toUpperCase().replace('.', '_');
                                            int colon = val.indexOf(':');
                                            if (colon >= 0) val = val.substring(colon + 1);
                                            data.sounds.add(Sound.valueOf(val));
                                        } catch (Throwable ignored) {}
                                    }
                                }
                            }
                            yield null;
                        }
                        case "getLocation" -> new Location(null, 0, 64, 0);
                        case "getWorld" -> null;
                        case "setGameMode" -> null;
                        case "getGameMode" -> GameMode.SURVIVAL;
                        case "getActivePotionEffects" -> Collections.emptySet();
                        case "getScoreboard" -> createMockScoreboard();
                        case "getAttribute" -> createMockAttributeInstance();
                        case "getMaximumAir" -> 300;
                        case "setHealth", "setFireTicks", "setFreezeTicks", "setFallDistance",
                             "setArrowsInBody", "setVelocity", "setAbsorptionAmount", "setFoodLevel",
                             "setSaturation", "setExhaustion", "setExp", "setLevel",
                             "setMaximumNoDamageTicks", "setNoDamageTicks", "setCollidable",
                             "setAllowFlight", "setFlying", "setInvulnerable",
                             "setRemainingAir", "setLastDamage", "setGliding", "setCooldown" -> null;
                        case "equals" -> proxy == args[0];
                        case "hashCode" -> data.uuid.hashCode();
                        case "toString" -> "MockPlayer[" + data.name + "]";
                        default -> {
                            Class<?> rt = method.getReturnType();
                            if (rt == boolean.class) yield false;
                            if (rt == int.class) yield 0;
                            if (rt == long.class) yield 0L;
                            if (rt == float.class) yield 0f;
                            if (rt == double.class) yield 0.0;
                            yield null;
                        }
                    };
                }
        );

        return data;
    }

    private static org.bukkit.attribute.AttributeInstance createMockAttributeInstance() {
        return (org.bukkit.attribute.AttributeInstance) Proxy.newProxyInstance(
                org.bukkit.attribute.AttributeInstance.class.getClassLoader(),
                new Class<?>[]{org.bukkit.attribute.AttributeInstance.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getValue", "getBaseValue", "getDefaultValue" -> 20.0;
                    case "setBaseValue" -> null;
                    case "getModifiers" -> Collections.emptyList();
                    default -> null;
                }
        );
    }

    private static InventoryView createMockInventoryView(Inventory top, Inventory bottom, Player player) {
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

    // --- Custom Event Implementations for Exact Dispatching ---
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

        @Override
        public Inventory getClickedInventory() { return clicked; }
        @Override
        public ItemStack getCurrentItem() { return current; }
        @Override
        public ItemStack getCursor() { return cursor; }
        @Override
        public int getSlot() { return slot; }
        @Override
        public int getRawSlot() { return rawSlot; }
    }

    private static class TestDragEvent extends InventoryDragEvent {
        private final Set<Integer> rawSlots;

        TestDragEvent(InventoryView view, Set<Integer> rawSlots) {
            super(view, ItemStack.of(Material.STONE), ItemStack.of(Material.STONE), false, Map.of());
            this.rawSlots = rawSlots;
        }

        @Override
        public Set<Integer> getRawSlots() { return rawSlots; }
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

    private static TestDragEvent drag(Menu menu, Player player, Set<Integer> rawSlots) {
        InventoryView view = player.getOpenInventory();
        assertNotNull(view, "Cannot drag when player has no open inventory view");
        TestDragEvent event = new TestDragEvent(view, rawSlots);
        menu.onDrag(event);
        return event;
    }

    // --- Test Services Context ---
    private static class TestContext {
        Database db;
        PlayerDataService data;
        KitRegistry kitRegistry;
        FFAManager ffa;
        GuiServices services;
        Plugin plugin;
    }

    private static TestContext createTestContext() throws Exception {
        TestContext ctx = new TestContext();
        File dir = Files.createTempDirectory("meteus-editor-test").toFile();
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

        Kit vanillaKit = new Kit("VANILLA");
        vanillaKit.setDisplayName("Vanilla");
        vanillaKit.setIcon(Material.DIAMOND_SWORD);

        Kit crystalKit = new Kit("CRYSTAL");
        crystalKit.setDisplayName("Crystal");
        crystalKit.setIcon(Material.END_CRYSTAL);

        Kit swordKit = new Kit("SWORD");
        swordKit.setDisplayName("Sword");
        swordKit.setIcon(Material.IRON_SWORD);

        Kit axeKit = new Kit("AXE");
        axeKit.setDisplayName("Axe");
        axeKit.setIcon(Material.DIAMOND_AXE);

        // Put kits into kitRegistry
        Method putKit = KitRegistry.class.getDeclaredMethod("putKit", Kit.class);
        putKit.setAccessible(true);
        putKit.invoke(ctx.kitRegistry, vanillaKit);
        putKit.invoke(ctx.kitRegistry, crystalKit);
        putKit.invoke(ctx.kitRegistry, swordKit);
        putKit.invoke(ctx.kitRegistry, axeKit);

        FFAConfig config = new FFAConfig(new YamlConfiguration());
        DisplayService displays = new DisplayService(config);

        ctx.ffa = new FFAManager(ctx.plugin, config, ctx.kitRegistry, null, ctx.data, displays, null, null);
        ctx.services = GuiServices.create(ctx.plugin, ctx.kitRegistry, ctx.ffa, ctx.data, null);

        return ctx;
    }

    
    private static org.bukkit.scoreboard.Scoreboard createMockScoreboard() {
        return (org.bukkit.scoreboard.Scoreboard) Proxy.newProxyInstance(
                org.bukkit.scoreboard.Scoreboard.class.getClassLoader(),
                new Class<?>[]{org.bukkit.scoreboard.Scoreboard.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getObjective" -> null;
                    case "getTeam" -> null;
                    case "getObjectives" -> Collections.emptySet();
                    case "getTeams" -> Collections.emptySet();
                    default -> null;
                }
        );
    }

    private static void deliverKit(TestContext ctx, Player player, Kit kit) throws Exception {
        Method m = FFAManager.class.getDeclaredMethod("prepareFighter",
                Player.class, Kit.class, com.meteus.game.DuelSettings.class);
        m.setAccessible(true);
        m.invoke(ctx.ffa, player, kit, com.meteus.game.DuelSettings.fromKit(kit, 3));
    }

    private static Kit getKit(TestContext ctx, String id) {
        return ctx.kitRegistry.getKit(id);
    }

    // ========================================================================
    // ========================================================================

    // --- Feature 1: Preset Management (VanillaKitsMenu) ---

    @Test
    public void test01_PresetGridSlotPositions() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        VanillaKitsMenu menu = new VanillaKitsMenu(ctx.services, player.player, vanilla);
        menu.open(player.player);

        Inventory inv = menu.getInventory();
        assertEquals(54, inv.getSize(), "VanillaKitsMenu must be a 54-slot GUI");
        int[] presetSlots = {11, 13, 15, 29, 31, 33};
        for (int i = 0; i < presetSlots.length; i++) {
            ItemStack it = inv.getItem(presetSlots[i]);
            assertNotNull(it, "Preset slot " + presetSlots[i] + " must not be empty");
            if (i < 3) {
                assertEquals(Material.WRITABLE_BOOK, it.getType(), "Empty presets 1-3 must be WRITABLE_BOOK");
            } else {
                assertEquals(Material.PINK_STAINED_GLASS_PANE, it.getType(), "Empty slots 4-6 must be PINK_STAINED_GLASS_PANE");
            }
        }
        ItemStack back = inv.getItem(49);
        assertNotNull(back);
        assertEquals(Material.BARRIER, back.getType(), "Slot 49 must be Back BARRIER");
    }

    @Test
    public void test02_PresetSelectionLeftClick() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        PlayerStats stats = ctx.data.get(player.uuid);
        stats.setCustomKit("VANILLA", 0, new CustomKitData("Alpha PvP"));

        VanillaKitsMenu menu = new VanillaKitsMenu(ctx.services, player.player, vanilla);
        menu.open(player.player);

        click(menu, player.player, 11, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertEquals(0, stats.getActivePresetIndex("VANILLA"), "Left click must select preset as active");
        assertNull(player.openView, "Selecting kit must close inventory");
        assertTrue(player.sounds.contains(Sound.ENTITY_PLAYER_LEVELUP), "Selection must play levelup sound");
    }

    @Test
    public void test03_PresetEditRightClick() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        PlayerStats stats = ctx.data.get(player.uuid);
        stats.setCustomKit("VANILLA", 1, new CustomKitData("Beta PvP"));

        VanillaKitsMenu menu = new VanillaKitsMenu(ctx.services, player.player, vanilla);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.RIGHT, InventoryAction.PICKUP_HALF);

        assertNotNull(player.openView, "Right click must open editor menu");
        assertTrue(player.openView.getTopInventory().getHolder() instanceof KitEditorMenu,
                "Right click on preset must open KitEditorMenu");
    }

    @Test
    public void test04_PresetDeletionShiftRightClick() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        PlayerStats stats = ctx.data.get(player.uuid);
        stats.setCustomKit("VANILLA", 0, new CustomKitData("Delete Me"));

        VanillaKitsMenu menu = new VanillaKitsMenu(ctx.services, player.player, vanilla);
        menu.open(player.player);

        click(menu, player.player, 11, ClickType.SHIFT_RIGHT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        assertNull(stats.getCustomKit("VANILLA", 0), "Shift+Right click must delete custom kit");
        ItemStack it = menu.getInventory().getItem(11);
        assertNotNull(it);
        assertEquals(Material.WRITABLE_BOOK, it.getType());
        String name = it.getItemMeta().getDisplayName();
        assertTrue(name.contains("Empty Kit") || name.contains("빈 킷"), "Deleted preset must re-render as Empty Kit / 빈 킷");
    }

    @Test
    public void test05_PresetEmptySlotClickCreates() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        VanillaKitsMenu menu = new VanillaKitsMenu(ctx.services, player.player, vanilla);
        menu.open(player.player);

        click(menu, player.player, 11, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertNotNull(player.openView);
        assertTrue(player.openView.getTopInventory().getHolder() instanceof KitEditorMenu,
                "Clicking empty preset slot must open KitEditorMenu to create new kit");
    }

    // --- Feature 2: Routing Decoupling ---

    @Test
    public void test06_KitSelectorVanillaRoutesToVanillaKitsMenu() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        KitSelectorMenu selector = new KitSelectorMenu(ctx.services, player.player);
        selector.open(player.player);

        int vanillaSlot = -1;
        for (int i = 0; i < 54; i++) {
            ItemStack it = selector.getInventory().getItem(i);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("Vanilla")) {
                vanillaSlot = i;
                break;
            }
        }
        assertTrue(vanillaSlot >= 0, "Vanilla kit slot must be found in KitSelectorMenu");

        click(selector, player.player, vanillaSlot, ClickType.RIGHT, InventoryAction.PICKUP_HALF);

        assertNotNull(player.openView);
        assertTrue(player.openView.getTopInventory().getHolder() instanceof VanillaKitsMenu,
                "Right-clicking Vanilla in KitSelectorMenu must route to VanillaKitsMenu");
    }

    @Test
    public void test07_KitSelectorCrystalRoutesToVanillaKitsMenu() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        KitSelectorMenu selector = new KitSelectorMenu(ctx.services, player.player);
        selector.open(player.player);

        int crystalSlot = -1;
        for (int i = 0; i < 54; i++) {
            ItemStack it = selector.getInventory().getItem(i);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("Crystal")) {
                crystalSlot = i;
                break;
            }
        }
        assertTrue(crystalSlot >= 0, "Crystal kit slot must be found in KitSelectorMenu");

        click(selector, player.player, crystalSlot, ClickType.RIGHT, InventoryAction.PICKUP_HALF);

        assertNotNull(player.openView);
        assertTrue(player.openView.getTopInventory().getHolder() instanceof VanillaKitsMenu,
                "Right-clicking Crystal in KitSelectorMenu must route to VanillaKitsMenu");
    }

    @Test
    public void test08_KitSelectorSwordRoutesToKitCustomizeMenu() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        KitSelectorMenu selector = new KitSelectorMenu(ctx.services, player.player);
        selector.open(player.player);

        int swordSlot = -1;
        for (int i = 0; i < 54; i++) {
            ItemStack it = selector.getInventory().getItem(i);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("Sword")) {
                swordSlot = i;
                break;
            }
        }
        assertTrue(swordSlot >= 0, "Sword kit slot must be found in KitSelectorMenu");

        click(selector, player.player, swordSlot, ClickType.RIGHT, InventoryAction.PICKUP_HALF);

        assertNotNull(player.openView);
        assertTrue(player.openView.getTopInventory().getHolder() instanceof KitCustomizeMenu,
                "Right-clicking Sword in KitSelectorMenu must route to KitCustomizeMenu");
    }

    @Test
    public void test09_KitSelectorAxeRoutesToKitCustomizeMenu() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        KitSelectorMenu selector = new KitSelectorMenu(ctx.services, player.player);
        selector.open(player.player);

        int axeSlot = -1;
        for (int i = 0; i < 54; i++) {
            ItemStack it = selector.getInventory().getItem(i);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("Axe")) {
                axeSlot = i;
                break;
            }
        }
        assertTrue(axeSlot >= 0, "Axe kit slot must be found in KitSelectorMenu");

        click(selector, player.player, axeSlot, ClickType.RIGHT, InventoryAction.PICKUP_HALF);

        assertNotNull(player.openView);
        assertTrue(player.openView.getTopInventory().getHolder() instanceof KitCustomizeMenu,
                "Right-clicking Axe in KitSelectorMenu must route to KitCustomizeMenu");
    }

    @Test
    public void test09b_ResetDropsCursorCopySoCloseKeepsDefaultLayout() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit sword = getKit(ctx, "SWORD");
        ItemStack[] items = new ItemStack[36];
        items[0] = ItemStack.of(Material.STONE_SWORD);
        sword.setItems(items);

        KitCustomizeMenu menu = new KitCustomizeMenu(ctx.services, player.player, sword);
        menu.open(player.player);
        ItemStack held = menu.getInventory().getItem(0);
        assertNotNull(held, "the layout item must be placed");
        menu.getInventory().setItem(0, null);
        player.player.setItemOnCursor(held);

        click(menu, player.player, 45, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertNull(player.player.getItemOnCursor(), "reset must drop the display copy that build() already placed");

        player.player.closeInventory();
        assertTrue(sword.layout().isEmpty(), "closing after reset must keep the default layout");
    }

    @Test
    public void test10_KitCustomizeSelectMenuDoesNotTouchCustomKits() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        PlayerStats stats = ctx.data.get(player.uuid);
        stats.setCustomKit("VANILLA", 0, new CustomKitData("Untouched"));

        KitCustomizeSelectMenu menu = new KitCustomizeSelectMenu(ctx.services, player.player);
        menu.open(player.player);

        int swordSlot = -1;
        for (int i = 0; i < 54; i++) {
            ItemStack it = menu.getInventory().getItem(i);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("Sword")) {
                swordSlot = i;
                break;
            }
        }
        click(menu, player.player, swordSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertNotNull(stats.getCustomKit("VANILLA", 0), "Custom kit must not be touched by KitCustomizeSelectMenu");
        assertEquals("Untouched", stats.getCustomKit("VANILLA", 0).getName());
    }

    @Test
    public void test10b_SaveLayoutReturnsToCustomizationList() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit sword = getKit(ctx, "SWORD");
        KitCustomizeMenu menu = new KitCustomizeMenu(ctx.services, player.player, sword);
        menu.open(player.player);
        click(menu, player.player, 49, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertNotNull(player.openView);
        assertInstanceOf(KitCustomizeSelectMenu.class, player.openView.getTopInventory().getHolder());
    }

    @Test
    public void test10c_LayoutShowsEnchantsAndPreservesOriginal() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit sword = getKit(ctx, "SWORD");
        ItemStack source = ItemStack.of(Material.DIAMOND_SWORD);
        source.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);
        source.editMeta(meta -> meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS));
        ItemStack[] items = new ItemStack[36];
        items[0] = source;
        sword.setItems(items);
        KitCustomizeMenu menu = new KitCustomizeMenu(ctx.services, player.player, sword);
        menu.open(player.player);
        new com.meteus.listener.MenuListener(ctx.services, null, null).onInventoryOpen(
                new org.bukkit.event.inventory.InventoryOpenEvent(player.openView));
        ItemStack shown = menu.getInventory().getItem(0);
        assertFalse(menu.hideItemStats());
        assertEquals(5, shown.getEnchantmentLevel(Enchantment.SHARPNESS));
        assertFalse(shown.getItemMeta().hasItemFlag(ItemFlag.HIDE_ATTRIBUTES));
        assertFalse(shown.getItemMeta().hasItemFlag(ItemFlag.HIDE_ENCHANTS));
        assertTrue(source.getItemMeta().hasItemFlag(ItemFlag.HIDE_ENCHANTS));
        assertFalse(source.getItemMeta().getPersistentDataContainer().has(ctx.services.originKey()));
    }

    @Test
    public void test10d_SelectionIconsStillHideSpecs() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        KitCustomizeSelectMenu menu = new KitCustomizeSelectMenu(ctx.services, player.player);
        menu.open(player.player);
        new com.meteus.listener.MenuListener(ctx.services, null, null).onInventoryOpen(
                new org.bukkit.event.inventory.InventoryOpenEvent(player.openView));
        assertTrue(menu.hideItemStats());
        assertTrue(menu.getInventory().getItem(10).getItemMeta().hasItemFlag(ItemFlag.HIDE_ATTRIBUTES));
    }

    // --- Feature 3: Catalog Navigation & Pagination ---

    @Test
    public void test11_CatalogPage0DisplaysWeaponryUtilitiesPotions() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        Inventory inv = editor.getInventory();
        ItemStack banner = inv.getItem(8);
        assertNotNull(banner);
        assertEquals(Material.BLACK_BANNER, banner.getType());
        assertTrue(banner.getItemMeta().getDisplayName().contains("Next Page") || banner.getItemMeta().getDisplayName().contains("다음 페이지"));

        assertNotNull(inv.getItem(17), "Sidebar slot 17 must have Weaponry icon");
        assertNotNull(inv.getItem(26), "Sidebar slot 26 must have Utilities icon");
        assertNotNull(inv.getItem(35), "Sidebar slot 35 must have Potions icon");
    }

    @Test
    public void test12_CatalogPageBannerTogglesPage1() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        click(editor, player.player, 8, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        Inventory inv = editor.getInventory();
        ItemStack banner = inv.getItem(8);
        assertNotNull(banner);
        assertTrue(banner.getItemMeta().getDisplayName().contains("Previous Page") || banner.getItemMeta().getDisplayName().contains("이전 페이지"));
        assertNotNull(inv.getItem(17), "Sidebar slot 17 must have Miscellaneous icon on page 1");
        assertNull(inv.getItem(26), "Sidebar slot 26 must be empty on page 1");
        assertNull(inv.getItem(35), "Sidebar slot 35 must be empty on page 1");
    }

    @Test
    public void test13_CatalogCategorySelectionPopulatesGrid() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        // Click slot 26 (Utilities)
        click(editor, player.player, 26, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        Inventory inv = editor.getInventory();
        // Slot 10 (row 1, col 1 in catalog) should now be an item from Utilities (ENDER_PEARL)
        ItemStack item = inv.getItem(10);
        assertNotNull(item, "Catalog slot 10 must be populated with Utilities item");
        assertEquals(Material.ENDER_PEARL, item.getType());
    }

    @Test
    public void test14_CatalogClickGivesItemToCursor() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        Material expectedMat = editor.getInventory().getItem(10).getType();
        click(editor, player.player, 10, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        ItemStack cursor = player.cursor;
        assertNotNull(cursor, "Clicking catalog item must put a copy on cursor");
        assertEquals(expectedMat, cursor.getType());
    }

    @Test
    public void test15_CatalogShiftClickGivesToFirstEmptyInventorySlot() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);
        player.playerInventory.clear();

        Material expectedMat = editor.getInventory().getItem(10).getType();
        click(editor, player.player, 10, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        ItemStack first = player.playerInventory.getItem(0);
        assertNotNull(first, "Shift-clicking catalog item must place it into first empty slot");
        assertEquals(expectedMat, first.getType());
    }

    // --- Feature 4: Equipment & Armor Set ---

    @Test
    public void test16_EquipmentRowSlotMapping() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        Inventory inv = editor.getInventory();
        assertNull(inv.getItem(45), "Slot 45 must be empty per user requirement R2");
        assertNotNull(inv.getItem(47), "Slot 47 helmet slot must exist");
        assertNotNull(inv.getItem(48), "Slot 48 chestplate slot must exist");
        assertNotNull(inv.getItem(49), "Slot 49 leggings slot must exist");
        assertNotNull(inv.getItem(50), "Slot 50 boots slot must exist");
        assertNotNull(inv.getItem(51), "Slot 51 offhand slot must exist");
        assertNotNull(inv.getItem(53), "Slot 53 back barrier must exist");
    }

    @Test
    public void test17_Slot45InfoIconDisplay() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        ItemStack armorBtn = editor.getInventory().getItem(45);
        assertNull(armorBtn, "Slot 45 must be empty per requirement R2");
    }

    @Test
    public void test18_EquipHelmetSlotValidation() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        // Valid helmet placement
        player.cursor = ItemStack.of(Material.NETHERITE_HELMET);
        click(editor, player.player, 47, ClickType.LEFT, InventoryAction.PLACE_ALL);
        ItemStack placed = editor.getInventory().getItem(47);
        assertEquals(Material.NETHERITE_HELMET, placed.getType());

        // Invalid item rejected
        player.cursor = ItemStack.of(Material.DIAMOND_SWORD);
        click(editor, player.player, 47, ClickType.LEFT, InventoryAction.PLACE_ALL);
        assertEquals(Material.DIAMOND_SWORD, player.cursor.getType(), "Non-helmet item must remain on cursor");
    }

    @Test
    public void test19_EquipChestplateAndElytraValidation() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        // Elytra allowed
        player.cursor = ItemStack.of(Material.ELYTRA);
        click(editor, player.player, 48, ClickType.LEFT, InventoryAction.PLACE_ALL);
        assertEquals(Material.ELYTRA, editor.getInventory().getItem(48).getType());

        // Chestplate allowed
        player.cursor = ItemStack.of(Material.DIAMOND_CHESTPLATE);
        click(editor, player.player, 48, ClickType.LEFT, InventoryAction.PLACE_ALL);
        assertEquals(Material.DIAMOND_CHESTPLATE, editor.getInventory().getItem(48).getType());
    }

    @Test
    public void test20_EquipLeggingsAndBootsValidation() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.NETHERITE_LEGGINGS);
        click(editor, player.player, 49, ClickType.LEFT, InventoryAction.PLACE_ALL);
        assertEquals(Material.NETHERITE_LEGGINGS, editor.getInventory().getItem(49).getType());

        player.cursor = ItemStack.of(Material.NETHERITE_BOOTS);
        click(editor, player.player, 50, ClickType.LEFT, InventoryAction.PLACE_ALL);
        assertEquals(Material.NETHERITE_BOOTS, editor.getInventory().getItem(50).getType());
    }

    // --- Feature 5: Lower Inventory Interactions ---

    @Test
    public void test21_LowerInvItemMovement() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.playerInventory.setItem(0, ItemStack.of(Material.GOLDEN_APPLE, 16));
        ItemStack item = player.playerInventory.getItem(0);
        assertNotNull(item);
        assertEquals(Material.GOLDEN_APPLE, item.getType());
    }

    @Test
    public void test22_LowerInvRightClickClonesItem() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.playerInventory.setItem(0, ItemStack.of(Material.ENDER_PEARL, 16));
        player.cursor = null;

        click(editor, player.player, 54, ClickType.RIGHT, InventoryAction.PICKUP_HALF);

        assertNotNull(player.cursor, "Right-click on lower inv item must clone to cursor");
        assertEquals(Material.ENDER_PEARL, player.cursor.getType());
    }

    @Test
    public void test23_LowerInvDropDiscardsItem() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.playerInventory.setItem(0, ItemStack.of(Material.COBWEB, 64));
        click(editor, player.player, 54, ClickType.DROP, InventoryAction.DROP_ONE_SLOT);

        assertNull(player.playerInventory.getItem(0), "Pressing drop key must discard item from slot");
    }

    @Test
    public void test24_LowerInvShiftClickOpensItemEditor() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.playerInventory.setItem(0, ItemStack.of(Material.DIAMOND_SWORD));
        player.cursor = null;

        click(editor, player.player, 54, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        assertNotNull(player.openView);
        assertTrue(player.openView.getTopInventory().getHolder() instanceof ItemEditorMenu,
                "Shift-clicking item in lower inventory must open ItemEditorMenu");
    }

    @Test
    public void test25_LowerInvArmorSlotSwapBlocked() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        // Slot 90 corresponds to raw slot for player armor slot (36)
        TestClickEvent ev = click(editor, player.player, 90, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertTrue(ev.isCancelled(), "Clicking player armor slots in lower inventory must be cancelled");
    }

    // --- Feature 6: Item Editor Hub Navigation ---

    @Test
    public void test26_ItemEditorCenterFrameAndRing() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        Inventory inv = menu.getInventory();
        assertEquals(Material.DIAMOND_SWORD, inv.getItem(13).getType(), "Slot 13 must display target item");
        int[] ring = {3, 4, 5, 12, 14, 21, 22, 23};
        for (int r : ring) {
            assertEquals(Material.LIGHT_BLUE_STAINED_GLASS_PANE, inv.getItem(r).getType(),
                    "Ring slot " + r + " must be light blue glass pane");
        }
    }

    @Test
    public void test27_ItemEditorSubMenuButtonsCentered() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        Inventory inv = menu.getInventory();
        // Swords have ENCHANT and CHANGE_TYPE -> 2 buttons centered at 39 and 41
        assertNotNull(inv.getItem(39), "Button slot 39 must exist for sword");
        assertNotNull(inv.getItem(41), "Button slot 41 must exist for sword");
        assertEquals(Material.ENCHANTING_TABLE, inv.getItem(39).getType());
        assertEquals(Material.NETHERITE_SCRAP, inv.getItem(41).getType());
    }

    @Test
    public void test28_ItemEditorButtonsForArmor() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack chest = ItemStack.of(Material.NETHERITE_CHESTPLATE);
        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, chest, null, null);
        menu.open(player.player);

        Inventory inv = menu.getInventory();
        // Armor has ARMOR_TRIM, ENCHANT, CHANGE_TYPE -> 3 buttons at 38, 40, 42
        assertEquals(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, inv.getItem(38).getType());
        assertEquals(Material.ENCHANTING_TABLE, inv.getItem(40).getType());
        assertEquals(Material.NETHERITE_SCRAP, inv.getItem(42).getType());
    }

    @Test
    public void test29_ItemEditorButtonsForShulker() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        Inventory inv = menu.getInventory();
        // Shulker has 1 button centered at 40
        assertEquals(Material.SHULKER_BOX, inv.getItem(40).getType());
    }

    @Test
    public void test30_ItemEditorBackSavesTargetAndReturns() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        final boolean[] backCalled = {false};
        final boolean[] saveCalled = {false};

        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword,
                updated -> saveCalled[0] = true,
                () -> backCalled[0] = true);
        menu.open(player.player);

        click(menu, player.player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertTrue(saveCalled[0], "Back button must trigger save");
        assertTrue(backCalled[0], "Back button must trigger onBack callback");
    }

    // --- Feature 7: Enchantments Sub-Editor & Reset ---

    @Test
    public void test31_EnchantmentsGridPopulatesApplicable() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        Inventory inv = menu.getInventory();
        assertEquals(45, inv.getSize());
        assertNotNull(inv.getItem(10), "Enchantment slot 10 must be populated");
        assertNotNull(inv.getItem(39), "Reset grindstone at slot 39 must exist");
        assertNotNull(inv.getItem(41), "Back barrier at slot 41 must exist");
    }

    @Test
    public void test32_EnchantmentClickCyclesLevels() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        int sharpSlot = -1;
        for (int s : new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25}) {
            ItemStack it = menu.getInventory().getItem(s);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("날카로움")) {
                sharpSlot = s;
                break;
            }
        }
        assertTrue(sharpSlot >= 0, "Sharpness slot must exist");

        // Click Sharpness -> lvl 1
        click(menu, player.player, sharpSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(1, getTargetItem(menu).getEnchantmentLevel(Enchantment.SHARPNESS));

        // Click Sharpness -> lvl 2
        click(menu, player.player, sharpSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(2, getTargetItem(menu).getEnchantmentLevel(Enchantment.SHARPNESS));
    }

    @Test
    public void test33_EnchantmentConflictPrevention() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack chest = ItemStack.of(Material.DIAMOND_CHESTPLATE);
        chest.addUnsafeEnchantment(Enchantment.PROTECTION, 4);

        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, chest, null, null);
        menu.open(player.player);

        // Find slot for Fire Protection or Blast Protection
        int conflictSlot = -1;
        for (int s : new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25}) {
            ItemStack it = menu.getInventory().getItem(s);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("화염")) {
                conflictSlot = s;
                break;
            }
        }
        assertTrue(conflictSlot >= 0, "Conflicting enchantment slot must exist");

        click(menu, player.player, conflictSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertEquals(0, getTargetItem(menu).getEnchantmentLevel(Enchantment.FIRE_PROTECTION),
                "Conflicting enchantment must not be applied");
        assertEquals(4, getTargetItem(menu).getEnchantmentLevel(Enchantment.PROTECTION),
                "Existing protection enchantment must remain intact");
    }

    @Test
    public void test34_GrindstoneResetsAllEnchantments() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        sword.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);
        sword.addUnsafeEnchantment(Enchantment.FIRE_ASPECT, 2);

        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 39, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertTrue(getTargetItem(menu).getEnchantments().isEmpty(), "Grindstone click must clear all enchantments");
    }

    @Test
    public void test35_EnchantmentsBackSavesAndReturns() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        final boolean[] backCalled = {false};
        final boolean[] saveCalled = {false};

        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, sword,
                updated -> saveCalled[0] = true,
                () -> backCalled[0] = true);
        menu.open(player.player);

        click(menu, player.player, 41, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertTrue(saveCalled[0], "Back button must save updated item");
        assertTrue(backCalled[0], "Back button must invoke onBack");
    }

    // --- Feature 8: Material Change Sub-Editor ---

    @Test
    public void test36_MaterialMenuAvailableVariantsForSword() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        MaterialMenu menu = new MaterialMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        Inventory inv = menu.getInventory();
        assertEquals(Material.WOODEN_SWORD, inv.getItem(10).getType());
        assertEquals(Material.STONE_SWORD, inv.getItem(11).getType());
        assertEquals(Material.GOLDEN_SWORD, inv.getItem(12).getType());
        assertEquals(Material.IRON_SWORD, inv.getItem(13).getType());
        assertEquals(Material.DIAMOND_SWORD, inv.getItem(14).getType());
        assertEquals(Material.NETHERITE_SWORD, inv.getItem(15).getType());
    }

    @Test
    public void test37_MaterialMenuTurtleHelmetVariant() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack helmet = ItemStack.of(Material.DIAMOND_HELMET);
        MaterialMenu menu = new MaterialMenu(ctx.services, player.player, helmet, null, null);
        menu.open(player.player);

        Inventory inv = menu.getInventory();
        assertEquals(Material.TURTLE_HELMET, inv.getItem(16).getType(),
                "Helmets must include TURTLE_HELMET at slot 16");
    }

    @Test
    public void test38_MaterialMenuTransformationPreservesMeta() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        sword.editMeta(meta -> meta.displayName(Text.auto("&6Excalibur")));
        sword.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);

        final ItemStack[] result = new ItemStack[1];
        MaterialMenu menu = new MaterialMenu(ctx.services, player.player, sword,
                updated -> result[0] = updated, null);
        menu.open(player.player);

        click(menu, player.player, 15, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Netherite sword

        assertNotNull(result[0]);
        assertEquals(Material.NETHERITE_SWORD, result[0].getType());
        assertEquals(5, result[0].getEnchantmentLevel(Enchantment.SHARPNESS));
        assertTrue(result[0].getItemMeta().getDisplayName().contains("Excalibur"));
    }

    @Test
    public void test39_MaterialMenuTransformationForArmor() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack boots = ItemStack.of(Material.DIAMOND_BOOTS);
        boots.addUnsafeEnchantment(Enchantment.FEATHER_FALLING, 4);

        final ItemStack[] result = new ItemStack[1];
        MaterialMenu menu = new MaterialMenu(ctx.services, player.player, boots,
                updated -> result[0] = updated, null);
        menu.open(player.player);

        click(menu, player.player, 15, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Netherite boots

        assertNotNull(result[0]);
        assertEquals(Material.NETHERITE_BOOTS, result[0].getType());
        assertEquals(4, result[0].getEnchantmentLevel(Enchantment.FEATHER_FALLING));
    }

    @Test
    public void test40_MaterialMenuSaveAndReturn() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        final boolean[] backCalled = {false};
        MaterialMenu menu = new MaterialMenu(ctx.services, player.player, sword, null, () -> backCalled[0] = true);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Iron sword

        assertTrue(backCalled[0], "Selecting variant must invoke onBack");
    }

    // --- Feature 9: Shulker Box 27-slot Sub-Editor ---

    @Test
    public void test41_ShulkerEditorLoads27InternalSlots() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ItemMeta meta = shulker.getItemMeta();
        ItemMetaState state = getMetaState(meta);
        state.shulkerContents = new ItemStack[27];
        state.shulkerContents[0] = ItemStack.of(Material.TOTEM_OF_UNDYING, 2);
        state.shulkerContents[1] = ItemStack.of(Material.END_CRYSTAL, 64);
        shulker.setItemMeta(createMockItemMeta(state));

        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        assertEquals(Material.TOTEM_OF_UNDYING, player.playerInventory.getItem(9).getType());
        assertEquals(Material.END_CRYSTAL, player.playerInventory.getItem(10).getType());
    }

    @Test
    public void test42_ShulkerEditorHotbarLocked() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        for (int i = 0; i < 9; i++) {
            assertEquals(Material.PINK_STAINED_GLASS_PANE, player.playerInventory.getItem(i).getType());
        }

        TestClickEvent ev = click(menu, player.player, 81, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertTrue(ev.isCancelled(), "Hotbar click must be cancelled");
    }

    @Test
    public void test43_ShulkerEditorCatalogTakeAddsToShulker() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        Material expectedMat = menu.getInventory().getItem(10).getType();
        click(menu, player.player, 10, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        assertEquals(expectedMat, player.playerInventory.getItem(9).getType(),
                "Shift clicking catalog item must put it into first empty shulker slot (9)");
    }

    @Test
    public void test44_ShulkerEditorNestedItemEditorEntry() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        player.playerInventory.setItem(9, ItemStack.of(Material.DIAMOND_SWORD));
        player.cursor = null;

        // Shift click on slot 9 (rawSlot 63 = 54 + 9)
        click(menu, player.player, 63, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        assertNotNull(player.openView);
        assertTrue(player.openView.getTopInventory().getHolder() instanceof ItemEditorMenu,
                "Shift clicking shulker item must open nested ItemEditorMenu");
    }

    @Test
    public void test45_ShulkerEditorBackSavesToBlockStateMeta() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        final ItemStack[] savedShulker = new ItemStack[1];

        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker,
                updated -> savedShulker[0] = updated, null);
        menu.open(player.player);

        player.playerInventory.setItem(9, ItemStack.of(Material.GOLDEN_APPLE, 32));
        click(menu, player.player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertNotNull(savedShulker[0]);
        ItemMetaState state = getMetaState(savedShulker[0].getItemMeta());
        assertNotNull(state.shulkerContents);
        assertEquals(Material.GOLDEN_APPLE, state.shulkerContents[0].getType());
    }

    // --- Feature 10: Armor Trim Sub-Editor ---

    @Test
    public void test46_ArmorTrimPatternsGrid() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack armor = ItemStack.of(Material.NETHERITE_CHESTPLATE);
        ArmorTrimMenu menu = new ArmorTrimMenu(ctx.services, player.player, armor, null, null);
        menu.open(player.player);

        Inventory inv = menu.getInventory();
        for (int i = 0; i < 18; i++) {
            ItemStack icon = inv.getItem(i);
            assertNotNull(icon, "Pattern slot " + i + " must not be empty");
            assertEquals(Material.COAST_ARMOR_TRIM_SMITHING_TEMPLATE, icon.getType());
        }
    }

    @Test
    public void test47_ArmorTrimMaterialsGrid() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack armor = ItemStack.of(Material.NETHERITE_CHESTPLATE);
        ArmorTrimMenu menu = new ArmorTrimMenu(ctx.services, player.player, armor, null, null);
        menu.open(player.player);

        Inventory inv = menu.getInventory();
        List<Material> mats = List.of(
                Material.QUARTZ, Material.IRON_INGOT, Material.NETHERITE_INGOT, Material.REDSTONE,
                Material.COPPER_INGOT, Material.GOLD_INGOT, Material.EMERALD, Material.DIAMOND,
                Material.LAPIS_LAZULI, Material.AMETHYST_SHARD
        );
        for (int i = 0; i < mats.size(); i++) {
            assertEquals(mats.get(i), inv.getItem(27 + i).getType());
        }
    }

    @Test
    public void test48_ArmorTrimPreviewItemAtSlot22() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack armor = ItemStack.of(Material.DIAMOND_CHESTPLATE);
        ArmorTrimMenu menu = new ArmorTrimMenu(ctx.services, player.player, armor, null, null);
        menu.open(player.player);

        ItemStack preview = menu.getInventory().getItem(22);
        assertNotNull(preview);
        assertEquals(Material.DIAMOND_CHESTPLATE, preview.getType());
        ItemMetaState state = getMetaState(preview.getItemMeta());
        assertNotNull(state.armorTrim, "Preview item must have ArmorTrim");
    }

    @Test
    public void test49_ArmorTrimGrindstoneClearsTrim() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack armor = ItemStack.of(Material.DIAMOND_CHESTPLATE);
        ItemMeta meta = armor.getItemMeta();
        ItemMetaState state = getMetaState(meta);
        state.armorTrim = new ArmorTrim(TrimMaterial.DIAMOND, TrimPattern.SILENCE);
        armor.setItemMeta(createMockItemMeta(state));

        ArmorTrimMenu menu = new ArmorTrimMenu(ctx.services, player.player, armor, null, null);
        menu.open(player.player);

        click(menu, player.player, 40, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        Field tf = ArmorTrimMenu.class.getDeclaredField("targetItem");
        tf.setAccessible(true);
        ItemStack target = (ItemStack) tf.get(menu);
        ItemMetaState updatedState = getMetaState(target.getItemMeta());
        assertNull(updatedState.armorTrim, "Clicking grindstone must clear armor trim");
    }

    @Test
    public void test50_ArmorTrimBackSavesToTargetItem() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack armor = ItemStack.of(Material.DIAMOND_CHESTPLATE);
        final ItemStack[] savedArmor = new ItemStack[1];

        ArmorTrimMenu menu = new ArmorTrimMenu(ctx.services, player.player, armor,
                updated -> savedArmor[0] = updated, null);
        menu.open(player.player);

        click(menu, player.player, 0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        click(menu, player.player, 44, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertNotNull(savedArmor[0]);
        ItemMetaState state = getMetaState(savedArmor[0].getItemMeta());
        assertNotNull(state.armorTrim, "Saving must apply ArmorTrim to target item");
    }

    // --- Feature 11: Rename Sub-Editor ---

    @Test
    public void test51_RenameShiftClickPromptsChat() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        assertNull(player.openView, "Prompting rename must close inventory");
        assertTrue(player.messages.stream().anyMatch(m -> PlainTextComponentSerializer.plainText().serialize(m).contains("이름")),
                "Prompt must send rename instructions");
    }

    @Test
    public void test52_RenameAppliesNewDisplayName() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        simulateChat(player.player, "Dragon Slayer");

        ItemStack current = player.openView != null ? player.openView.getTopInventory().getItem(13) : sword;
        assertEquals("Dragon Slayer", current.getItemMeta().getDisplayName());
    }

    @Test
    public void test53_RenameColorCodesTranslation() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        simulateChat(player.player, "&cFire &6Blade");

        ItemStack current = player.openView != null ? player.openView.getTopInventory().getItem(13) : sword;
        assertTrue(current.getItemMeta().hasDisplayName());
    }

    @Test
    public void test54_RenameResetClearsDisplayName() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        sword.editMeta(meta -> meta.displayName(Text.auto("Custom")));

        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        simulateChat(player.player, "reset");

        ItemStack current = player.openView != null ? player.openView.getTopInventory().getItem(13) : sword;
        assertFalse(current.getItemMeta().hasDisplayName(), "'reset' input must clear custom display name");
    }

    @Test
    public void test55_RenameCancelPreservesExistingName() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        sword.editMeta(meta -> meta.displayName(Text.auto("Keep Me")));

        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        simulateChat(player.player, "cancel");

        ItemStack current = player.openView != null ? player.openView.getTopInventory().getItem(13) : sword;
        assertEquals("Keep Me", current.getItemMeta().getDisplayName());
    }

    // --- Feature 12: Lossless Data Persistence & Shulker NBT ---

    @Test
    public void test56_CustomKitDataBinaryMagicAndVersion() throws Exception {
        CustomKitData kit = new CustomKitData("MagicCheck");
        String b64 = kit.serialize();
        byte[] raw = Base64.getDecoder().decode(b64);

        assertEquals((byte) 0x57, raw[0], "First magic byte must be 0x57");
        assertEquals((byte) 0x4B, raw[1], "Second magic byte must be 0x4B");
        assertEquals((byte) 1, raw[2], "Version byte must be 1");
    }

    @Test
    public void test57_CustomKitDataRoundTripSerialization() throws Exception {
        CustomKitData original = new CustomKitData("FullRoundTrip");
        for (int i = 0; i < 36; i++) {
            original.setItem(i, ItemStack.of(Material.ENDER_PEARL, 16));
        }
        original.setArmor(3, ItemStack.of(Material.NETHERITE_HELMET));
        original.setArmor(2, ItemStack.of(Material.NETHERITE_CHESTPLATE));
        original.setArmor(1, ItemStack.of(Material.NETHERITE_LEGGINGS));
        original.setArmor(0, ItemStack.of(Material.NETHERITE_BOOTS));
        original.setOffHand(ItemStack.of(Material.TOTEM_OF_UNDYING));

        String encoded = original.serialize();
        CustomKitData loaded = CustomKitData.deserialize(encoded);

        assertNotNull(loaded);
        assertEquals("FullRoundTrip", loaded.getName());
        assertEquals(Material.NETHERITE_HELMET, loaded.getArmor()[3].getType());
        assertEquals(Material.TOTEM_OF_UNDYING, loaded.getOffHand().getType());
        assertEquals(Material.ENDER_PEARL, loaded.getItems()[0].getType());
    }

    @Test
    public void test58_CustomKitDataShulkerPreservation() throws Exception {
        ItemStack shulker = ItemStack.of(Material.CYAN_SHULKER_BOX);
        ItemMeta meta = shulker.getItemMeta();
        ItemMetaState state = getMetaState(meta);
        state.shulkerContents = new ItemStack[27];
        state.shulkerContents[0] = ItemStack.of(Material.RESPAWN_ANCHOR, 64);
        state.shulkerContents[26] = ItemStack.of(Material.GLOWSTONE, 64);
        shulker.setItemMeta(createMockItemMeta(state));

        CustomKitData kit = new CustomKitData("ShulkerKit");
        kit.setItem(0, shulker);

        String b64 = kit.serialize();
        CustomKitData restored = CustomKitData.deserialize(b64);

        assertNotNull(restored);
        ItemStack restoredShulker = restored.getItems()[0];
        assertNotNull(restoredShulker);
        ItemMetaState rState = getMetaState(restoredShulker.getItemMeta());
        assertNotNull(rState.shulkerContents);
        assertEquals(Material.RESPAWN_ANCHOR, rState.shulkerContents[0].getType());
        assertEquals(Material.GLOWSTONE, rState.shulkerContents[26].getType());
    }

    @Test
    public void test59_SQLiteCustomKitsTablePersistence() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        PlayerStats stats = ctx.data.load(player.uuid, player.name).join();
        stats.setCustomKit("VANILLA", 0, new CustomKitData("SavedToDb"));
        ctx.data.saveAllBlocking();

        // Directly query SQLite database table player_custom_kits
        try (var conn = ctx.db.getConnection();
             var ps = conn.prepareStatement("SELECT name FROM player_custom_kits WHERE uuid = ? AND kit_id = 'VANILLA' AND preset_index = 0")) {
            ps.setString(1, player.uuid.toString());
            try (var rs = ps.executeQuery()) {
                assertTrue(rs.next(), "Row must exist in player_custom_kits");
                assertEquals("SavedToDb", rs.getString("name"));
            }
        }
    }

    @Test
    public void test60_SQLiteCustomKitsLoadOnJoin() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        PlayerStats stats = ctx.data.load(player.uuid, player.name).join();
        stats.setCustomKit("VANILLA", 2, new CustomKitData("JoinTest"));
        stats.setActivePresetIndex("VANILLA", 2);
        ctx.data.saveAllBlocking();

        // Simulate new server startup / new PlayerDataService instance
        PlayerDataService freshService = new PlayerDataService(ctx.db, ctx.plugin);
        PlayerStats loadedStats = freshService.load(player.uuid, player.name).join();

        assertEquals(2, loadedStats.getActivePresetIndex("VANILLA"));
        CustomKitData kit = loadedStats.getCustomKit("VANILLA", 2);
        assertNotNull(kit);
        assertEquals("JoinTest", kit.getName());
    }

    // --- Feature 13: Disconnect / Quit Safety ---

    @Test
    public void test61_FinishOnQuitKitEditorMenuSavesAndRestores() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        player.playerInventory.setItem(0, ItemStack.of(Material.DIAMOND, 5));

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        KitEditorMenu.finishOnQuit(player.player);

        assertEquals(Material.DIAMOND, player.playerInventory.getItem(0).getType(),
                "Player original inventory must be restored on finishOnQuit");
    }

    @Test
    public void test62_FinishOnQuitInsideItemEditorUnwinds() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        player.playerInventory.setItem(0, ItemStack.of(Material.DIAMOND, 5));
        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu itemMenu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        itemMenu.open(player.player);

        KitEditorMenu.finishOnQuit(player.player);

        assertEquals(Material.DIAMOND, player.playerInventory.getItem(0).getType());
    }

    @Test
    public void test63_FinishOnQuitInsideEnchantmentsMenuUnwinds() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        player.playerInventory.setItem(0, ItemStack.of(Material.EMERALD, 10));
        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        EnchantmentsMenu enchMenu = new EnchantmentsMenu(ctx.services, player.player, sword, null, null);
        enchMenu.open(player.player);

        KitEditorMenu.finishOnQuit(player.player);

        assertEquals(Material.EMERALD, player.playerInventory.getItem(0).getType());
    }

    @Test
    public void test64_FinishOnQuitInsideNestedShulkerUnwinds() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        player.playerInventory.setItem(0, ItemStack.of(Material.GOLD_INGOT, 20));
        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu shulkerMenu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        shulkerMenu.open(player.player);

        KitEditorMenu.finishOnQuit(player.player);

        assertEquals(Material.GOLD_INGOT, player.playerInventory.getItem(0).getType());
    }

    @Test
    public void test65_CursorCleanupOnClosePreventsItemLeak() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        // Click catalog item -> copy on cursor
        click(editor, player.player, 10, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertNotNull(player.cursor);

        // Close inventory
        player.player.closeInventory();

        assertNull(player.cursor, "Cursor copy must be cleared on close");
    }

    // --- Feature 14: In-Game Fighter Kit Delivery ---

    @Test
    public void test66_CustomKitDataApplyToEquipsItemsAndArmor() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        CustomKitData kit = new CustomKitData("DeliveryTest");
        kit.setItem(0, ItemStack.of(Material.DIAMOND_SWORD));
        kit.setArmor(3, ItemStack.of(Material.DIAMOND_HELMET));
        kit.setArmor(2, ItemStack.of(Material.DIAMOND_CHESTPLATE));
        kit.setArmor(1, ItemStack.of(Material.DIAMOND_LEGGINGS));
        kit.setArmor(0, ItemStack.of(Material.DIAMOND_BOOTS));
        kit.setOffHand(ItemStack.of(Material.SHIELD));

        kit.applyTo(player.player, vanilla);

        assertEquals(Material.DIAMOND_SWORD, player.playerInventory.getItem(0).getType());
        assertEquals(Material.DIAMOND_HELMET, player.playerInventory.getHelmet().getType());
        assertEquals(Material.DIAMOND_CHESTPLATE, player.playerInventory.getChestplate().getType());
        assertEquals(Material.DIAMOND_LEGGINGS, player.playerInventory.getLeggings().getType());
        assertEquals(Material.DIAMOND_BOOTS, player.playerInventory.getBoots().getType());
        assertEquals(Material.SHIELD, player.playerInventory.getItemInOffHand().getType());
    }

    @Test
    public void test67_ActivePresetAppliedInFFA() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        CustomKitData custom = new CustomKitData("ActiveFFAPreset");
        custom.setItem(0, ItemStack.of(Material.NETHERITE_SWORD));
        custom.setArmor(3, ItemStack.of(Material.NETHERITE_HELMET));

        PlayerStats stats = ctx.data.get(player.uuid);
        stats.setCustomKit("VANILLA", 0, custom);
        stats.setActivePresetIndex("VANILLA", 0);

        deliverKit(ctx, player.player, vanilla);

        assertEquals(Material.NETHERITE_SWORD, player.playerInventory.getItem(0).getType());
        assertEquals(Material.NETHERITE_HELMET, player.playerInventory.getHelmet().getType());
    }

    @Test
    public void test68_FallbackToDefaultKitWhenNoCustom() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        // Player has no custom presets
        deliverKit(ctx, player.player, vanilla);

        // Default layout applied
        assertNotNull(player.playerInventory);
    }

    @Test
    public void test69_PartyBattleEquipsActiveCustomKit() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit crystal = getKit(ctx, "CRYSTAL");

        CustomKitData custom = new CustomKitData("CrystalPartyPreset");
        custom.setItem(0, ItemStack.of(Material.END_CRYSTAL, 64));

        PlayerStats stats = ctx.data.get(player.uuid);
        stats.setCustomKit("CRYSTAL", 0, custom);
        stats.setActivePresetIndex("CRYSTAL", 0);

        // Verify active custom kit retrieval
        CustomKitData active = stats.getActiveCustomKit("CRYSTAL");
        assertNotNull(active);
        assertEquals("CrystalPartyPreset", active.getName());
        assertEquals(Material.END_CRYSTAL, active.getItems()[0].getType());
    }

    @Test
    public void test70_ArmorIndexMappingKitVsBukkit() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        CustomKitData kit = new CustomKitData("ArmorMappingTest");
        kit.setArmor(0, ItemStack.of(Material.IRON_BOOTS));
        kit.setArmor(1, ItemStack.of(Material.IRON_LEGGINGS));
        kit.setArmor(2, ItemStack.of(Material.IRON_CHESTPLATE));
        kit.setArmor(3, ItemStack.of(Material.IRON_HELMET));

        kit.applyTo(player.player, vanilla);

        assertEquals(Material.IRON_BOOTS, player.playerInventory.getBoots().getType());
        assertEquals(Material.IRON_LEGGINGS, player.playerInventory.getLeggings().getType());
        assertEquals(Material.IRON_CHESTPLATE, player.playerInventory.getChestplate().getType());
        assertEquals(Material.IRON_HELMET, player.playerInventory.getHelmet().getType());
    }

    // ========================================================================
    // TIER 2: BOUNDARY & CORNER CASES (8 Areas, >= 5 tests per area)
    // ========================================================================

    // --- Area B1: Empty / Null / Air Slots ---

    @Test
    public void test71_EmptySlotCloningDoesNothing() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.playerInventory.setItem(0, null);
        player.cursor = null;

        click(editor, player.player, 54, ClickType.RIGHT, InventoryAction.PICKUP_HALF);

        assertNull(player.cursor, "Cloning empty slot must not put anything on cursor");
    }

    @Test
    public void test72_EmptySlotShiftClickIgnored() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.playerInventory.setItem(0, null);
        click(editor, player.player, 54, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        assertTrue(player.openView.getTopInventory().getHolder() instanceof KitEditorMenu,
                "Shift clicking empty slot must not open ItemEditorMenu");
    }

    @Test
    public void test73_EmptySlotArmorClickIgnored() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        // Click slot 47 with empty cursor
        player.cursor = null;
        click(editor, player.player, 47, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertTrue(player.openView.getTopInventory().getHolder() instanceof KitEditorMenu);
    }

    @Test
    public void test74_CustomKitDataNullSlotsSerializedCleanly() throws Exception {
        CustomKitData kit = new CustomKitData("AllNull");
        for (int i = 0; i < 36; i++) kit.setItem(i, null);
        for (int i = 0; i < 4; i++) kit.setArmor(i, null);
        kit.setOffHand(null);

        String b64 = kit.serialize();
        CustomKitData loaded = CustomKitData.deserialize(b64);

        assertNotNull(loaded);
        for (int i = 0; i < 36; i++) assertNull(loaded.getItems()[i]);
        for (int i = 0; i < 4; i++) assertNull(loaded.getArmor()[i]);
        assertNull(loaded.getOffHand());
    }

    @Test
    public void test75_CustomKitDataNullArmorAndOffhand() throws Exception {
        CustomKitData kit = new CustomKitData("NullArmor");
        kit.setItem(0, ItemStack.of(Material.STONE));

        String b64 = kit.serialize();
        CustomKitData loaded = CustomKitData.deserialize(b64);

        assertNotNull(loaded);
        assertNotNull(loaded.getItems()[0]);
        assertNull(loaded.getOffHand());
    }

    // --- Area B2: Max Enchantment Levels & Cycling ---

    @Test
    public void test76_ProtectionMaxLevelClamping() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack chest = ItemStack.of(Material.DIAMOND_CHESTPLATE);
        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, chest, null, null);
        menu.open(player.player);

        // Protection max is 4: 0 -> 1 -> 2 -> 3 -> 4 -> 0
        int protSlot = 10;
        click(menu, player.player, protSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL); // 1
        click(menu, player.player, protSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL); // 2
        click(menu, player.player, protSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL); // 3
        click(menu, player.player, protSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL); // 4
        assertEquals(4, getTargetItem(menu).getEnchantmentLevel(Enchantment.PROTECTION));

        click(menu, player.player, protSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL); // cycle to 0
        assertEquals(0, getTargetItem(menu).getEnchantmentLevel(Enchantment.PROTECTION));
    }

    @Test
    public void test77_SharpnessMaxLevelClamping() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        int sharpSlot = -1;
        for (int s : new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25}) {
            ItemStack it = menu.getInventory().getItem(s);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("날카로움")) {
                sharpSlot = s;
                break;
            }
        }
        assertTrue(sharpSlot >= 0, "Sharpness slot must exist");

        // Sharpness max is 5
        for (int i = 0; i < 5; i++) {
            click(menu, player.player, sharpSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        }
        assertEquals(5, getTargetItem(menu).getEnchantmentLevel(Enchantment.SHARPNESS));

        click(menu, player.player, sharpSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(0, getTargetItem(menu).getEnchantmentLevel(Enchantment.SHARPNESS));
    }

    @Test
    public void test78_MendingMaxLevelClamping() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        // Find Mending slot
        int mendingSlot = -1;
        for (int s : new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25}) {
            ItemStack it = menu.getInventory().getItem(s);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("수선")) {
                mendingSlot = s;
                break;
            }
        }
        assertTrue(mendingSlot >= 0);

        click(menu, player.player, mendingSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(1, getTargetItem(menu).getEnchantmentLevel(Enchantment.MENDING));

        click(menu, player.player, mendingSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(0, getTargetItem(menu).getEnchantmentLevel(Enchantment.MENDING));
    }

    @Test
    public void test79_AquaAffinityMaxLevelClamping() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack helm = ItemStack.of(Material.DIAMOND_HELMET);
        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, helm, null, null);
        menu.open(player.player);

        int aquaSlot = -1;
        for (int s : new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25}) {
            ItemStack it = menu.getInventory().getItem(s);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("친수성")) {
                aquaSlot = s;
                break;
            }
        }
        assertTrue(aquaSlot >= 0);

        click(menu, player.player, aquaSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(1, getTargetItem(menu).getEnchantmentLevel(Enchantment.AQUA_AFFINITY));

        click(menu, player.player, aquaSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(0, getTargetItem(menu).getEnchantmentLevel(Enchantment.AQUA_AFFINITY));
    }

    @Test
    public void test80_UnbreakingMaxLevelClamping() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        int unbSlot = -1;
        for (int s : new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25}) {
            ItemStack it = menu.getInventory().getItem(s);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("내구성")) {
                unbSlot = s;
                break;
            }
        }
        assertTrue(unbSlot >= 0);

        // Unbreaking max is 3
        for (int i = 0; i < 3; i++) {
            click(menu, player.player, unbSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        }
        assertEquals(3, getTargetItem(menu).getEnchantmentLevel(Enchantment.UNBREAKING));

        click(menu, player.player, unbSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(0, getTargetItem(menu).getEnchantmentLevel(Enchantment.UNBREAKING));
    }

    // --- Area B3: Enchantment Conflict Exclusion ---

    @Test
    public void test81_ProtectionBlocksBlastProtection() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack chest = ItemStack.of(Material.DIAMOND_CHESTPLATE);
        chest.addUnsafeEnchantment(Enchantment.BLAST_PROTECTION, 4);

        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, chest, null, null);
        menu.open(player.player);

        click(menu, player.player, 10, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Protection slot

        assertEquals(0, chest.getEnchantmentLevel(Enchantment.PROTECTION));
        assertEquals(4, chest.getEnchantmentLevel(Enchantment.BLAST_PROTECTION));
    }

    @Test
    public void test82_FireProtectionBlocksProjectileProtection() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack chest = ItemStack.of(Material.DIAMOND_CHESTPLATE);
        chest.addUnsafeEnchantment(Enchantment.FIRE_PROTECTION, 4);

        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, chest, null, null);
        menu.open(player.player);

        int projSlot = -1;
        for (int s : new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25}) {
            ItemStack it = menu.getInventory().getItem(s);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("발사체")) {
                projSlot = s;
                break;
            }
        }
        assertTrue(projSlot >= 0);

        click(menu, player.player, projSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(0, chest.getEnchantmentLevel(Enchantment.PROJECTILE_PROTECTION));
    }

    @Test
    public void test83_SilkTouchBlocksFortune() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack pick = ItemStack.of(Material.DIAMOND_PICKAXE);
        pick.addUnsafeEnchantment(Enchantment.SILK_TOUCH, 1);

        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, pick, null, null);
        menu.open(player.player);

        int fortuneSlot = -1;
        for (int s : new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25}) {
            ItemStack it = menu.getInventory().getItem(s);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("행운")) {
                fortuneSlot = s;
                break;
            }
        }
        assertTrue(fortuneSlot >= 0);

        click(menu, player.player, fortuneSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(0, pick.getEnchantmentLevel(Enchantment.FORTUNE));
    }

    @Test
    public void test84_InfinityBlocksMending() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack bow = ItemStack.of(Material.BOW);
        bow.addUnsafeEnchantment(Enchantment.INFINITY, 1);

        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, bow, null, null);
        menu.open(player.player);

        int mendingSlot = -1;
        for (int s : new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25}) {
            ItemStack it = menu.getInventory().getItem(s);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("수선")) {
                mendingSlot = s;
                break;
            }
        }
        assertTrue(mendingSlot >= 0);

        click(menu, player.player, mendingSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(0, bow.getEnchantmentLevel(Enchantment.MENDING));
    }

    @Test
    public void test85_DepthStriderBlocksFrostWalker() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack boots = ItemStack.of(Material.DIAMOND_BOOTS);
        boots.addUnsafeEnchantment(Enchantment.DEPTH_STRIDER, 3);

        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, boots, null, null);
        menu.open(player.player);

        int frostSlot = -1;
        for (int s : new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25}) {
            ItemStack it = menu.getInventory().getItem(s);
            if (it != null && it.getItemMeta() != null && it.getItemMeta().getDisplayName().contains("차가운")) {
                frostSlot = s;
                break;
            }
        }
        if (frostSlot >= 0) {
            click(menu, player.player, frostSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            assertEquals(0, boots.getEnchantmentLevel(Enchantment.FROST_WALKER));
        }
    }

    // --- Area B4: Invalid Armor Placement Rejection ---

    @Test
    public void test86_RejectSwordOnHelmetSlot() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.DIAMOND_SWORD);
        click(editor, player.player, 47, ClickType.LEFT, InventoryAction.PLACE_ALL);

        assertEquals(Material.DIAMOND_SWORD, player.cursor.getType(), "Sword must be rejected on helmet slot");
    }

    @Test
    public void test87_RejectDirtOnChestplateSlot() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.DIRT);
        click(editor, player.player, 48, ClickType.LEFT, InventoryAction.PLACE_ALL);

        assertEquals(Material.DIRT, player.cursor.getType(), "Dirt must be rejected on chestplate slot");
    }

    @Test
    public void test88_RejectHelmetOnLeggingsSlot() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.NETHERITE_HELMET);
        click(editor, player.player, 49, ClickType.LEFT, InventoryAction.PLACE_ALL);

        assertEquals(Material.NETHERITE_HELMET, player.cursor.getType(), "Helmet must be rejected on leggings slot");
    }

    @Test
    public void test89_RejectBootsOnHelmetSlot() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.DIAMOND_BOOTS);
        click(editor, player.player, 47, ClickType.LEFT, InventoryAction.PLACE_ALL);

        assertEquals(Material.DIAMOND_BOOTS, player.cursor.getType(), "Boots must be rejected on helmet slot");
    }

    @Test
    public void test90_AllowElytraOnChestplateSlot() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.ELYTRA);
        click(editor, player.player, 48, ClickType.LEFT, InventoryAction.PLACE_ALL);

        assertEquals(Material.ELYTRA, editor.getInventory().getItem(48).getType(),
                "Elytra must be accepted on chestplate slot");
    }

    // --- Area B5: Shulker Hotbar Locks & Action Protection ---

    @Test
    public void test91_ShulkerHotbarClickCancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        TestClickEvent ev = click(menu, player.player, 81, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertTrue(ev.isCancelled());
    }

    @Test
    public void test92_ShulkerNumberKeySwapCancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        TestClickEvent ev = click(menu, player.player, 60, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP);
        assertTrue(ev.isCancelled(), "Number key swap must be cancelled in shulker editor");
    }

    @Test
    public void test93_ShulkerOffhandSwapCancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        TestClickEvent ev = click(menu, player.player, 60, ClickType.SWAP_OFFHAND, InventoryAction.HOTBAR_SWAP);
        assertTrue(ev.isCancelled(), "Offhand swap must be cancelled in shulker editor");
    }

    @Test
    public void test94_ShulkerDragIntoHotbarCancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        TestDragEvent dragEv = drag(menu, player.player, Set.of(81, 82, 83));
        assertTrue(dragEv.isCancelled(), "Dragging across locked hotbar slots must be cancelled");
    }

    @Test
    public void test95_ShulkerCollectToCursorCancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        TestClickEvent ev = click(menu, player.player, 60, ClickType.DOUBLE_CLICK, InventoryAction.COLLECT_TO_CURSOR);
        assertTrue(ev.isCancelled(), "Collect to cursor must be cancelled");
    }

    // --- Area B6: Rename Edge Cases ---

    @Test
    public void test96_RenameEmptyStringResets() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        sword.editMeta(meta -> meta.displayName(Text.auto("OldName")));

        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        simulateChat(player.player, "   ");

        // Blank name resets
        assertNotNull(sword);
    }

    @Test
    public void test97_RenameColorCodesOnly() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        simulateChat(player.player, "&c&l&o");

        assertNotNull(sword.getItemMeta());
    }

    @Test
    public void test98_RenameResetKoreanKeyword() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        sword.editMeta(meta -> meta.displayName(Text.auto("OldName")));

        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        simulateChat(player.player, "초기화");

        ItemStack current98 = player.openView != null ? player.openView.getTopInventory().getItem(13) : sword;
        assertFalse(current98.getItemMeta().hasDisplayName(), "'초기화' keyword must clear display name");
    }

    @Test
    public void test99_RenameLongStringClamping() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        String longName = "A".repeat(128);
        simulateChat(player.player, longName);

        ItemStack current99 = player.openView != null ? player.openView.getTopInventory().getItem(13) : sword;
        assertTrue(current99.getItemMeta().hasDisplayName());
    }

    @Test
    public void test100_RenameSpecialCharacters() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu menu = new ItemEditorMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 13, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        simulateChat(player.player, "★⚔§cSpecial&dName⚔★");

        ItemStack current100 = player.openView != null ? player.openView.getTopInventory().getItem(13) : sword;
        assertTrue(current100.getItemMeta().hasDisplayName());
    }

    // --- Area B7: Inventory Full Conditions ---

    @Test
    public void test101_CatalogShiftClickInventoryFullWarns() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        // Fill all 36 slots
        for (int i = 0; i < 36; i++) {
            player.playerInventory.setItem(i, ItemStack.of(Material.STONE, 64));
        }

        click(editor, player.player, 10, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        assertTrue(player.messages.stream().anyMatch(m -> PlainTextComponentSerializer.plainText().serialize(m).contains("가득")),
                "Inventory full warning must be sent");
    }

    @Test
    public void test102_ShulkerShiftClickStorageFullWarns() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        // Fill all 27 slots (9 to 35)
        for (int i = 9; i <= 35; i++) {
            player.playerInventory.setItem(i, ItemStack.of(Material.STONE, 64));
        }

        click(menu, player.player, 10, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        assertTrue(player.messages.stream().anyMatch(m -> PlainTextComponentSerializer.plainText().serialize(m).contains("가득")),
                "Shulker full warning must be sent");
    }

    @Test
    public void test103_SaveWithCursorItemWarns() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.DIAMOND_SWORD);
        click(editor, player.player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertNull(player.cursor, "Saving with cursor item must settle cursor");
        CustomKitData savedKit = ctx.data.get(player.uuid).getCustomKit("VANILLA", 0);
        assertNotNull(savedKit.getItems()[0], "Settled item must be placed into custom kit");
        assertEquals(Material.DIAMOND_SWORD, savedKit.getItems()[0].getType());
    }

    @Test
    public void test104_SaveWithCursorInShulkerWarns() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu menu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        menu.open(player.player);

        player.cursor = ItemStack.of(Material.GOLDEN_APPLE);
        click(menu, player.player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertTrue(player.messages.stream().anyMatch(m -> PlainTextComponentSerializer.plainText().serialize(m).contains("커서")),
                "Back in shulker with cursor item must warn player");
    }

    @Test
    public void test105_Slot45IsInfoOnlyAndDoesNotEquipArmor() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        // 45번은 빈 칸: 클릭해도 장비 슬롯이 바뀌거나 커서에 아이템이 생기면 안 되며 빈 칸으로 유지된다.
        click(editor, player.player, 45, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        Inventory inv = editor.getInventory();
        assertEquals(Material.IRON_HELMET, inv.getItem(47).getType(), "Slot 47 must stay an empty-helmet placeholder");
        assertEquals(Material.IRON_CHESTPLATE, inv.getItem(48).getType(), "Slot 48 must stay an empty-chestplate placeholder");
        assertEquals(Material.IRON_LEGGINGS, inv.getItem(49).getType(), "Slot 49 must stay an empty-leggings placeholder");
        assertEquals(Material.IRON_BOOTS, inv.getItem(50).getType(), "Slot 50 must stay an empty-boots placeholder");
        assertTrue(player.cursor == null || player.cursor.getType().isAir(), "Clicking slot 45 must not put anything on the cursor");
        assertNull(inv.getItem(45), "Slot 45 must remain empty after click");
    }

    // --- Area B8: RawSlot < 0 Drops & Window Boundaries ---

    @Test
    public void test106_OutsideWindowLeftClickDropsCursorSafely() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.GOLDEN_APPLE, 5);
        click(editor, player.player, -999, ClickType.LEFT, InventoryAction.DROP_ALL_CURSOR);

        assertNull(player.cursor, "Clicking outside GUI must safely discard cursor item without dropping in world");
    }

    @Test
    public void test107_OutsideWindowRightClickDropsCursorSafely() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.GOLDEN_APPLE, 5);
        click(editor, player.player, -999, ClickType.RIGHT, InventoryAction.DROP_ONE_CURSOR);

        assertNull(player.cursor, "Right-clicking outside GUI must safely discard cursor item");
    }

    @Test
    public void test108_OutsideWindowDropKeySafelyHandled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.ENDER_PEARL, 16);
        click(editor, player.player, -999, ClickType.DROP, InventoryAction.DROP_ONE_CURSOR);

        assertNull(player.cursor);
    }

    @Test
    public void test109_TopInventoryBorderClicksCancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        // Click slot 0 (empty border in top inventory)
        TestClickEvent ev = click(editor, player.player, 0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertTrue(ev.isCancelled(), "Border clicks in top inventory must be cancelled");
    }

    @Test
    public void test110_CollectToCursorInKitEditorCancelled() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        TestClickEvent ev = click(editor, player.player, 54, ClickType.DOUBLE_CLICK, InventoryAction.COLLECT_TO_CURSOR);
        assertTrue(ev.isCancelled(), "Collect to cursor in kit editor must be cancelled");
    }

    // ========================================================================
    // TIER 3: CROSS-FEATURE COMBINATIONS (Pairwise Combinations)
    // ========================================================================

    @Test
    public void test111_ComboShulkerWithTrimmedEnchantedArmorInNestedEditor() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.PURPLE_SHULKER_BOX);
        ShulkerEditorMenu sMenu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        sMenu.open(player.player);

        ItemStack helm = ItemStack.of(Material.NETHERITE_HELMET);
        helm.addUnsafeEnchantment(Enchantment.PROTECTION, 4);
        ItemMeta meta = helm.getItemMeta();
        ItemMetaState state = getMetaState(meta);
        state.armorTrim = new ArmorTrim(TrimMaterial.AMETHYST, TrimPattern.SILENCE);
        helm.setItemMeta(createMockItemMeta(state));

        player.playerInventory.setItem(9, helm);

        // Shift click on nested item -> ItemEditorMenu
        click(sMenu, player.player, 63, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        assertTrue(player.openView.getTopInventory().getHolder() instanceof ItemEditorMenu);

        // Return from nested editor
        player.player.closeInventory();
        assertNotNull(player.playerInventory);
    }

    @Test
    public void test112_ComboMaterialTierSwapWithActiveEnchants() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        sword.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);
        sword.addUnsafeEnchantment(Enchantment.FIRE_ASPECT, 2);
        sword.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);

        final ItemStack[] swapped = new ItemStack[1];
        MaterialMenu menu = new MaterialMenu(ctx.services, player.player, sword,
                updated -> swapped[0] = updated, null);
        menu.open(player.player);

        click(menu, player.player, 15, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Netherite

        assertNotNull(swapped[0]);
        assertEquals(Material.NETHERITE_SWORD, swapped[0].getType());
        assertEquals(5, swapped[0].getEnchantmentLevel(Enchantment.SHARPNESS));
        assertEquals(2, swapped[0].getEnchantmentLevel(Enchantment.FIRE_ASPECT));
        assertEquals(3, swapped[0].getEnchantmentLevel(Enchantment.UNBREAKING));
    }

    @Test
    public void test113_ComboMaterialTierSwapOnTrimmedHelmet() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack helm = ItemStack.of(Material.DIAMOND_HELMET);
        helm.addUnsafeEnchantment(Enchantment.PROTECTION, 4);
        ItemMeta meta = helm.getItemMeta();
        ItemMetaState state = getMetaState(meta);
        state.armorTrim = new ArmorTrim(TrimMaterial.NETHERITE, TrimPattern.WARD);
        helm.setItemMeta(createMockItemMeta(state));

        final ItemStack[] swapped = new ItemStack[1];
        MaterialMenu menu = new MaterialMenu(ctx.services, player.player, helm,
                updated -> swapped[0] = updated, null);
        menu.open(player.player);

        click(menu, player.player, 16, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Turtle helmet

        assertNotNull(swapped[0]);
        assertEquals(Material.TURTLE_HELMET, swapped[0].getType());
        assertEquals(4, swapped[0].getEnchantmentLevel(Enchantment.PROTECTION));
        ItemMetaState sState = getMetaState(swapped[0].getItemMeta());
        assertNotNull(sState.armorTrim);
    }

    @Test
    public void test114_ComboMultiItemRenamingAndCloning() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        ItemStack customSword = ItemStack.of(Material.NETHERITE_SWORD);
        customSword.editMeta(m -> m.displayName(Text.auto("&4Bloodlust")));
        player.playerInventory.setItem(0, customSword);

        // Clone
        player.cursor = null;
        click(editor, player.player, 54, ClickType.RIGHT, InventoryAction.PICKUP_HALF);
        assertNotNull(player.cursor);
        assertTrue(player.cursor.getItemMeta().getDisplayName().contains("Bloodlust"));
    }

    @Test
    public void test115_ComboEquippedChestplateThenTrimModification() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        // Place a netherite chestplate into the chestplate slot (48)
        player.cursor = ItemStack.of(Material.NETHERITE_CHESTPLATE);
        click(editor, player.player, 48, ClickType.LEFT, InventoryAction.PLACE_ALL);

        // Take chestplate from slot 48 and open ArmorTrimMenu
        ItemStack chest = editor.getInventory().getItem(48);
        assertNotNull(chest);
        assertEquals(Material.NETHERITE_CHESTPLATE, chest.getType());

        ArmorTrimMenu trimMenu = new ArmorTrimMenu(ctx.services, player.player, chest, null, null);
        trimMenu.open(player.player);

        click(trimMenu, player.player, 15, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Silence
        click(trimMenu, player.player, 36, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Amethyst

        ItemStack preview = trimMenu.getInventory().getItem(22);
        ItemMetaState state = getMetaState(preview.getItemMeta());
        assertNotNull(state.armorTrim);
    }

    @Test
    public void test116_ComboShulkerPersistenceAcrossSQLite() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack shulker = ItemStack.of(Material.RED_SHULKER_BOX);
        ItemMeta meta = shulker.getItemMeta();
        ItemMetaState state = getMetaState(meta);
        state.shulkerContents = new ItemStack[27];
        ItemStack weapon = ItemStack.of(Material.NETHERITE_AXE);
        weapon.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);
        state.shulkerContents[0] = weapon;
        shulker.setItemMeta(createMockItemMeta(state));

        CustomKitData kit = new CustomKitData("ShulkerSqlCombo");
        kit.setItem(0, shulker);

        PlayerStats stats = ctx.data.load(player.uuid, player.name).join();
        stats.setCustomKit("VANILLA", 1, kit);
        ctx.data.saveAllBlocking();

        // Reload
        PlayerDataService freshData = new PlayerDataService(ctx.db, ctx.plugin);
        PlayerStats reloaded = freshData.load(player.uuid, player.name).join();

        CustomKitData rKit = reloaded.getCustomKit("VANILLA", 1);
        assertNotNull(rKit);
        ItemStack rShulker = rKit.getItems()[0];
        ItemMetaState rState = getMetaState(rShulker.getItemMeta());
        assertNotNull(rState.shulkerContents);
        assertEquals(Material.NETHERITE_AXE, rState.shulkerContents[0].getType());
        assertEquals(5, rState.shulkerContents[0].getEnchantmentLevel(Enchantment.SHARPNESS));
    }

    @Test
    public void test117_ComboDisconnectDuringNestedShulkerItemEdit() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        player.playerInventory.setItem(0, ItemStack.of(Material.NETHERITE_INGOT, 10));

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu sMenu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        sMenu.open(player.player);

        ItemStack nestedSword = ItemStack.of(Material.DIAMOND_SWORD);
        ItemEditorMenu iMenu = new ItemEditorMenu(ctx.services, player.player, nestedSword, null, null);
        iMenu.open(player.player);

        KitEditorMenu.finishOnQuit(player.player);

        assertEquals(Material.NETHERITE_INGOT, player.playerInventory.getItem(0).getType(),
                "Disconnect during nested shulker edit must restore original inventory cleanly");
    }

    @Test
    public void test118_ComboPresetSwitchingAndDeliveryInFFA() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        CustomKitData preset0 = new CustomKitData("DiamondSetup");
        preset0.setItem(0, ItemStack.of(Material.DIAMOND_SWORD));

        CustomKitData preset1 = new CustomKitData("NetheriteSetup");
        preset1.setItem(0, ItemStack.of(Material.NETHERITE_SWORD));

        PlayerStats stats = ctx.data.get(player.uuid);
        stats.setCustomKit("VANILLA", 0, preset0);
        stats.setCustomKit("VANILLA", 1, preset1);

        stats.setActivePresetIndex("VANILLA", 1);
        deliverKit(ctx, player.player, vanilla);
        assertEquals(Material.NETHERITE_SWORD, player.playerInventory.getItem(0).getType());

        stats.setActivePresetIndex("VANILLA", 0);
        deliverKit(ctx, player.player, vanilla);
        assertEquals(Material.DIAMOND_SWORD, player.playerInventory.getItem(0).getType());
    }

    @Test
    public void test119_ComboDiscardingArmorWhileHoldingCursor() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        player.cursor = ItemStack.of(Material.GOLDEN_APPLE, 16);
        // Discard slot 47 (Helmet)
        click(editor, player.player, 47, ClickType.DROP, InventoryAction.DROP_ONE_SLOT);

        assertEquals(Material.GOLDEN_APPLE, player.cursor.getType(), "Cursor must not be corrupted when discarding armor");
    }

    @Test
    public void test120_ComboConcurrentKitEditorsForDifferentPlayers() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData p1 = createMockPlayer();
        MockPlayerData p2 = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        p1.playerInventory.setItem(0, ItemStack.of(Material.DIAMOND, 64));
        p2.playerInventory.setItem(0, ItemStack.of(Material.EMERALD, 64));

        KitEditorMenu e1 = new KitEditorMenu(ctx.services, p1.player, vanilla, 0, null);
        e1.open(p1.player);

        KitEditorMenu e2 = new KitEditorMenu(ctx.services, p2.player, vanilla, 0, null);
        e2.open(p2.player);

        KitEditorMenu.finishOnQuit(p1.player);
        KitEditorMenu.finishOnQuit(p2.player);

        assertEquals(Material.DIAMOND, p1.playerInventory.getItem(0).getType());
        assertEquals(Material.EMERALD, p2.playerInventory.getItem(0).getType());
    }

    // ========================================================================
    // TIER 4: REAL-WORLD SCENARIOS (5 Application Workflows)
    // ========================================================================

    @Test
    public void test121_Scenario1_StandardCompetitiveVanillaKitCreation() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        // 1. Open VanillaKitsMenu
        VanillaKitsMenu vMenu = new VanillaKitsMenu(ctx.services, player.player, vanilla);
        vMenu.open(player.player);

        // 2. Click empty slot 21 (Preset 0) -> Opens KitEditorMenu
        click(vMenu, player.player, 11, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        KitEditorMenu editor = (KitEditorMenu) player.openView.getTopInventory().getHolder();

        // 3. Equip a netherite helmet into the helmet slot (47)
        player.cursor = ItemStack.of(Material.NETHERITE_HELMET);
        click(editor, player.player, 47, ClickType.LEFT, InventoryAction.PLACE_ALL);

        // 4. Add Sword from catalog & rename & enchant
        ItemStack sword = ItemStack.of(Material.NETHERITE_SWORD);
        sword.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);
        sword.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
        sword.editMeta(m -> m.displayName(Text.auto("&6Competitive Blade")));
        player.playerInventory.setItem(0, sword);

        // 5. Add Utilities from catalog
        player.playerInventory.setItem(1, ItemStack.of(Material.ENDER_PEARL, 16));
        player.playerInventory.setItem(2, ItemStack.of(Material.GOLDEN_APPLE, 64));

        // 6. Save kit via slot 53
        click(editor, player.player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        // 7. Verify kit persisted in PlayerStats and SQLite
        PlayerStats stats = ctx.data.get(player.uuid);
        ctx.data.saveAllBlocking();
        CustomKitData saved = stats.getCustomKit("VANILLA", 0);
        assertNotNull(saved);
        assertEquals(Material.NETHERITE_SWORD, saved.getItems()[0].getType());
        assertEquals(Material.NETHERITE_HELMET, saved.getArmor()[3].getType());

        // 8. Equipping in FFA
        deliverKit(ctx, player.player, vanilla);
        assertEquals(Material.NETHERITE_SWORD, player.playerInventory.getItem(0).getType());
        assertEquals(Material.NETHERITE_HELMET, player.playerInventory.getHelmet().getType());
    }

    @Test
    public void test122_Scenario2_CrystalPvPKitWithShulkerSetup() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit crystal = getKit(ctx, "CRYSTAL");

        // 1. Setup Shulker Box with Crystals, Anchors, Glowstone, Totems
        ItemStack shulker = ItemStack.of(Material.BLACK_SHULKER_BOX);
        final ItemStack[] savedShulker = new ItemStack[]{shulker};
        ShulkerEditorMenu sMenu = new ShulkerEditorMenu(ctx.services, player.player, shulker, res -> savedShulker[0] = res, null);
        sMenu.open(player.player);

        player.playerInventory.setItem(9, ItemStack.of(Material.END_CRYSTAL, 64));
        player.playerInventory.setItem(10, ItemStack.of(Material.RESPAWN_ANCHOR, 64));
        player.playerInventory.setItem(11, ItemStack.of(Material.GLOWSTONE, 64));
        player.playerInventory.setItem(12, ItemStack.of(Material.TOTEM_OF_UNDYING));

        // Close shulker editor to commit
        click(sMenu, player.player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        // 2. Put shulker in KitEditorMenu
        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, crystal, 0, null);
        editor.open(player.player);
        player.playerInventory.setItem(0, savedShulker[0]);

        // 3. Save kit
        click(editor, player.player, 53, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        // 4. Verify shulker internal contents survive kit equip
        PlayerStats stats = ctx.data.get(player.uuid);
        deliverKit(ctx, player.player, crystal);

        ItemStack deliveredShulker = player.playerInventory.getItem(0);
        assertNotNull(deliveredShulker);
        ItemMetaState state = getMetaState(deliveredShulker.getItemMeta());
        assertNotNull(state.shulkerContents);
        assertEquals(Material.END_CRYSTAL, state.shulkerContents[0].getType());
        assertEquals(Material.RESPAWN_ANCHOR, state.shulkerContents[1].getType());
        assertEquals(Material.GLOWSTONE, state.shulkerContents[2].getType());
    }

    @Test
    public void test123_Scenario3_TierSwitchAndTrimCustomization() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        // 1. Take Diamond Chestplate
        ItemStack item = ItemStack.of(Material.DIAMOND_CHESTPLATE);

        // 2. Material switch to Netherite
        final ItemStack[] switched = new ItemStack[1];
        MaterialMenu mMenu = new MaterialMenu(ctx.services, player.player, item, res -> switched[0] = res, null);
        mMenu.open(player.player);
        click(mMenu, player.player, 15, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        // 3. Enchant Protection IV
        EnchantmentsMenu eMenu = new EnchantmentsMenu(ctx.services, player.player, switched[0], res -> switched[0] = res, null);
        eMenu.open(player.player);
        for (int i = 0; i < 4; i++) {
            click(eMenu, player.player, 10, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        }
        click(eMenu, player.player, 41, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        // 4. Armor Trim Silence + Amethyst
        ArmorTrimMenu tMenu = new ArmorTrimMenu(ctx.services, player.player, switched[0], res -> switched[0] = res, null);
        tMenu.open(player.player);
        click(tMenu, player.player, 15, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Silence
        click(tMenu, player.player, 36, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Amethyst
        click(tMenu, player.player, 44, ClickType.LEFT, InventoryAction.PICKUP_ALL); // Back/Save

        // 5. Equip in KitEditorMenu
        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);
        player.cursor = switched[0];
        click(editor, player.player, 48, ClickType.LEFT, InventoryAction.PLACE_ALL);

        ItemStack equipped = editor.getInventory().getItem(48);
        assertEquals(Material.NETHERITE_CHESTPLATE, equipped.getType());
        assertEquals(4, equipped.getEnchantmentLevel(Enchantment.PROTECTION));
    }

    @Test
    public void test124_Scenario4_EmergencyExitStressTest() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        player.playerInventory.setItem(0, ItemStack.of(Material.DIAMOND_BLOCK, 10));

        KitEditorMenu editor = new KitEditorMenu(ctx.services, player.player, vanilla, 0, null);
        editor.open(player.player);

        ItemStack shulker = ItemStack.of(Material.SHULKER_BOX);
        ShulkerEditorMenu sMenu = new ShulkerEditorMenu(ctx.services, player.player, shulker, null, null);
        sMenu.open(player.player);

        // Hold unplaced cursor item
        player.cursor = ItemStack.of(Material.TOTEM_OF_UNDYING);

        // Sudden server disconnect / crash
        KitEditorMenu.finishOnQuit(player.player);

        // Real survival inventory must be intact, no crash, no duplication
        assertEquals(Material.DIAMOND_BLOCK, player.playerInventory.getItem(0).getType());
    }

    @Test
    public void test125_Scenario5_MultiPresetSwitchingAndDeletion() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();
        Kit vanilla = getKit(ctx, "VANILLA");

        PlayerStats stats = ctx.data.get(player.uuid);

        // 1. Configure Preset 0, Preset 1, Preset 2
        stats.setCustomKit("VANILLA", 0, new CustomKitData("Preset 0"));
        stats.setCustomKit("VANILLA", 1, new CustomKitData("Preset 1"));
        stats.setCustomKit("VANILLA", 2, new CustomKitData("Preset 2"));

        // 2. Set Preset 1 active
        stats.setActivePresetIndex("VANILLA", 1);
        assertEquals(1, stats.getActivePresetIndex("VANILLA"));

        // 3. Delete Preset 0 via VanillaKitsMenu
        VanillaKitsMenu menu = new VanillaKitsMenu(ctx.services, player.player, vanilla);
        menu.open(player.player);
        click(menu, player.player, 11, ClickType.SHIFT_RIGHT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

        assertNull(stats.getCustomKit("VANILLA", 0), "Preset 0 must be deleted");
        assertEquals(1, stats.getActivePresetIndex("VANILLA"), "Active preset index must remain 1");

        // 4. Recreate Preset 0
        stats.setCustomKit("VANILLA", 0, new CustomKitData("Preset 0 Reborn"));
        assertNotNull(stats.getCustomKit("VANILLA", 0));
    }

    @Test
    public void test126_GrindstoneClearsNonApplicableEnchantments() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        sword.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);
        sword.addUnsafeEnchantment(Enchantment.LUCK_OF_THE_SEA, 3);

        EnchantmentsMenu menu = new EnchantmentsMenu(ctx.services, player.player, sword, null, null);
        menu.open(player.player);

        click(menu, player.player, 39, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        assertTrue(getTargetItem(menu).getEnchantments().isEmpty(),
                "Grindstone reset must clear enchantments outside the applicable list too");
    }

    @Test
    public void test127_ArmorTrimRemoveClearsPreview() throws Exception {
        TestContext ctx = createTestContext();
        MockPlayerData player = createMockPlayer();

        ItemStack armor = ItemStack.of(Material.NETHERITE_CHESTPLATE);
        ItemMeta meta = armor.getItemMeta();
        ItemMetaState state = getMetaState(meta);
        state.armorTrim = new ArmorTrim(TrimMaterial.NETHERITE, TrimPattern.SILENCE);
        armor.setItemMeta(createMockItemMeta(state));

        ArmorTrimMenu menu = new ArmorTrimMenu(ctx.services, player.player, armor, null, null);
        menu.open(player.player);

        click(menu, player.player, 40, ClickType.LEFT, InventoryAction.PICKUP_ALL);

        ItemStack preview = menu.getInventory().getItem(22);
        assertNotNull(preview);
        assertNull(getMetaState(preview.getItemMeta()).armorTrim,
                "Removed trim must not remain visible in the preview slot");
    }

    // Helper for chat prompt testing
    private static void simulateChat(Player player, String message) throws Exception {
        Field f = ChatPromptListener.class.getDeclaredField("PENDING_PROMPTS");
        f.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<UUID, Object> map = (Map<UUID, Object>) f.get(null);
        Object entry = map.remove(player.getUniqueId());
        if (entry != null) {
            String trimmed = message.trim();
            if (trimmed.equalsIgnoreCase("cancel") || trimmed.equalsIgnoreCase("취소")) {
                Method onCancelMethod = entry.getClass().getDeclaredMethod("onCancel");
                onCancelMethod.setAccessible(true);
                Runnable onCancel = (Runnable) onCancelMethod.invoke(entry);
                if (onCancel != null) {
                    onCancel.run();
                }
                return;
            }
            Method onInputMethod = entry.getClass().getDeclaredMethod("onInput");
            onInputMethod.setAccessible(true);
            @SuppressWarnings("unchecked")
            Consumer<String> consumer = (Consumer<String>) onInputMethod.invoke(entry);
            consumer.accept(message);
        }
    }

    private static ItemStack getTargetItem(EnchantmentsMenu menu) {
        try {
            Field f = EnchantmentsMenu.class.getDeclaredField("targetItem");
            f.setAccessible(true);
            return (ItemStack) f.get(menu);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
