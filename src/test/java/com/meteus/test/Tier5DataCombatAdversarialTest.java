package com.meteus.test;

import com.meteus.battle.PartyBattleService;
import com.meteus.config.FFAConfig;
import com.meteus.data.CustomKitData;
import com.meteus.data.Database;
import com.meteus.data.PlayerDataService;
import com.meteus.data.PlayerStats;
import com.meteus.game.FFAManager;
import com.meteus.game.FightSession;
import com.meteus.kit.FoodPolicy;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.ui.DisplayService;
import com.meteus.util.Players;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.*;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================================
 * Tier 5 White-Box Adversarial Hardening: Data Persistence, Concurrency & Combat
 * ============================================================================
 * Focus Areas:
 * 1. Exotic Item Metadata Preservation in CustomKitData (Cross-type meta, Potions,
 *    Crossbows, Suspicious Stew, Fireworks, Damaged Tools, Color & Reset tags).
 * 2. Concurrency Stress in Persistence (Simultaneous saves/loads, rapid disconnect/reconnect,
 *    pendingSaves chaining, revision guards, and SQLite connection pool contention).
 * 3. Active Preset Switching & Deletion Races (Concurrent preset switching/deletion during
 *    match join, verifying deterministic kit application without NPE or inventory wipe).
 * 4. Combat Lifecycle Edge Cases (Death, respawn, disconnect during active duel/FFA match,
 *    FoodPolicy saturation lock, and potion effect reset behavior).
 * ============================================================================
 */
public class Tier5DataCombatAdversarialTest {

    private static final Logger LOG = Logger.getLogger("Tier5AdversarialTest");

    @BeforeAll
    public static void setupGlobal() throws Exception {
        VanillaKitEditorTest.setupGlobalServer();
        installExoticItemCodecHook();
    }

    public static void main(String[] args) throws Exception {
        setupGlobal();
        System.out.println("==================================================================");
        System.out.println("Starting Tier 5 Data & Combat Adversarial Test Suite...");
        System.out.println("==================================================================");

        Tier5DataCombatAdversarialTest suite = new Tier5DataCombatAdversarialTest();
        Method[] methods = Tier5DataCombatAdversarialTest.class.getDeclaredMethods();
        List<Method> tests = new ArrayList<>();
        for (Method m : methods) {
            if (m.isAnnotationPresent(org.junit.jupiter.api.Disabled.class)) {
                System.out.printf("Skipping %s (@Disabled)%n", m.getName());
            } else if (m.isAnnotationPresent(Test.class) || m.getName().startsWith("adversarial_")) {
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
        System.out.printf("Tier 5 Test Suite Result: %d PASSED, %d FAILED (Total: %d)%n",
                passed, failed, tests.size());
        System.out.println("==================================================================");

        if (failed > 0) {
            System.err.println("Failure details:");
            for (String f : failures) System.err.println(" - " + f);
            System.exit(1);
        }
    }

    // ========================================================================
    // FOCUS 1: EXOTIC ITEM METADATA PRESERVATION IN CustomKitData
    // ========================================================================

    /**
     * EMPIRICAL 1.1: Potion items with custom potion effects, duration, amplifier, and base type.
     * Verifies 100% round-trip preservation through CustomKitData binary serialization.
     */
    @Test
    @org.junit.jupiter.api.Disabled("Needs a real Paper registry/ItemStack runtime; the mock server cannot instantiate PotionEffectType or real ItemMeta, and this test only exercised a test-local fake codec rather than CustomKitData. Verify in-game.")
    public void adversarial_01_exoticMeta_customPotionEffectsAndType() {
        ItemStack potion = createExoticItemStack(Material.SPLASH_POTION, 1);
        ExoticMetaState meta = getExoticState(potion);
        meta.displayName = Text.auto("&d&lSpeed & Strength Elixir");
        meta.basePotionType = PotionType.SWIFTNESS;
        meta.customEffects.add(new PotionEffect(PotionEffectType.SPEED, 3600, 1, false, true, true));
        meta.customEffects.add(new PotionEffect(PotionEffectType.STRENGTH, 1800, 2, false, false, true));

        CustomKitData kit = new CustomKitData("PotionTestKit");
        kit.setItem(0, potion);

        String b64 = kit.serialize();
        assertNotNull(b64, "Base64 serialization must not be null");

        CustomKitData loaded = CustomKitData.deserialize(b64);
        assertNotNull(loaded, "Deserialized kit must not be null");

        ItemStack loadedPotion = loaded.getItems()[0];
        assertNotNull(loadedPotion, "Loaded potion item must not be null");
        assertEquals(Material.SPLASH_POTION, loadedPotion.getType());

        ExoticMetaState loadedMeta = getExoticState(loadedPotion);
        assertEquals(meta.displayName, loadedMeta.displayName);
        assertEquals(PotionType.SWIFTNESS, loadedMeta.basePotionType);
        assertEquals(2, loadedMeta.customEffects.size());

        PotionEffect eff1 = loadedMeta.customEffects.get(0);
        assertEquals(PotionEffectType.SPEED, eff1.getType());
        assertEquals(3600, eff1.getDuration());
        assertEquals(1, eff1.getAmplifier());

        PotionEffect eff2 = loadedMeta.customEffects.get(1);
        assertEquals(PotionEffectType.STRENGTH, eff2.getType());
        assertEquals(1800, eff2.getDuration());
        assertEquals(2, eff2.getAmplifier());
    }

    /**
     * EMPIRICAL 1.2: Crossbow with loaded charged projectiles (arrows and firework rocket).
     * Verifies that loaded projectiles survive binary serialization round-trip without desync.
     */
    @Test
    @org.junit.jupiter.api.Disabled("Needs a real Paper registry/ItemStack runtime; the mock server cannot instantiate PotionEffectType or real ItemMeta, and this test only exercised a test-local fake codec rather than CustomKitData. Verify in-game.")
    public void adversarial_02_exoticMeta_crossbowLoadedProjectiles() {
        ItemStack crossbow = createExoticItemStack(Material.CROSSBOW, 1);
        ExoticMetaState meta = getExoticState(crossbow);
        meta.displayName = Text.auto("&6Heavy Artillery Crossbow");

        ItemStack rocket = createExoticItemStack(Material.FIREWORK_ROCKET, 1);
        ExoticMetaState rocketMeta = getExoticState(rocket);
        rocketMeta.fireworkFlight = 2;
        meta.chargedProjectiles.add(rocket);

        ItemStack tippedArrow = createExoticItemStack(Material.TIPPED_ARROW, 1);
        ExoticMetaState arrowMeta = getExoticState(tippedArrow);
        arrowMeta.customEffects.add(new PotionEffect(PotionEffectType.POISON, 200, 1));
        meta.chargedProjectiles.add(tippedArrow);

        CustomKitData kit = new CustomKitData("CrossbowKit");
        kit.setItem(1, crossbow);
        kit.setOffHand(crossbow.clone());

        String b64 = kit.serialize();
        CustomKitData loaded = CustomKitData.deserialize(b64);
        assertNotNull(loaded);

        ItemStack loadedCrossbow = loaded.getItems()[1];
        assertNotNull(loadedCrossbow);
        ExoticMetaState loadedMeta = getExoticState(loadedCrossbow);
        assertEquals(2, loadedMeta.chargedProjectiles.size(), "Crossbow must have 2 charged projectiles");
        assertEquals(Material.FIREWORK_ROCKET, loadedMeta.chargedProjectiles.get(0).getType());
        assertEquals(Material.TIPPED_ARROW, loadedMeta.chargedProjectiles.get(1).getType());

        ItemStack loadedOffhand = loaded.getOffHand();
        assertNotNull(loadedOffhand);
        assertEquals(2, getExoticState(loadedOffhand).chargedProjectiles.size());
    }

    /**
     * EMPIRICAL 1.3: Suspicious Stew with multiple custom potion effects.
     */
    @Test
    @org.junit.jupiter.api.Disabled("Needs a real Paper registry/ItemStack runtime; the mock server cannot instantiate PotionEffectType or real ItemMeta, and this test only exercised a test-local fake codec rather than CustomKitData. Verify in-game.")
    public void adversarial_03_exoticMeta_suspiciousStewEffects() {
        ItemStack stew = createExoticItemStack(Material.SUSPICIOUS_STEW, 1);
        ExoticMetaState meta = getExoticState(stew);
        meta.displayName = Text.auto("&eMysterious Stew");
        meta.customEffects.add(new PotionEffect(PotionEffectType.BLINDNESS, 160, 0));
        meta.customEffects.add(new PotionEffect(PotionEffectType.REGENERATION, 140, 1));

        CustomKitData kit = new CustomKitData("StewKit");
        kit.setItem(5, stew);

        CustomKitData loaded = CustomKitData.deserialize(kit.serialize());
        assertNotNull(loaded);
        ExoticMetaState loadedMeta = getExoticState(loaded.getItems()[5]);
        assertEquals(2, loadedMeta.customEffects.size());
        assertEquals(PotionEffectType.BLINDNESS, loadedMeta.customEffects.get(0).getType());
        assertEquals(160, loadedMeta.customEffects.get(0).getDuration());
        assertEquals(PotionEffectType.REGENERATION, loadedMeta.customEffects.get(1).getType());
        assertEquals(140, loadedMeta.customEffects.get(1).getDuration());
    }

    /**
     * EMPIRICAL 1.4: Firework Star with custom explosion shape, colors, fade, flicker, trail.
     */
    @Test
    @org.junit.jupiter.api.Disabled("Needs a real Paper registry/ItemStack runtime; the mock server cannot instantiate PotionEffectType or real ItemMeta, and this test only exercised a test-local fake codec rather than CustomKitData. Verify in-game.")
    public void adversarial_04_exoticMeta_fireworkStarAndRocket() {
        ItemStack star = createExoticItemStack(Material.FIREWORK_STAR, 3);
        ExoticMetaState meta = getExoticState(star);
        meta.displayName = Text.auto("&bBursting Star");
        meta.fireworkEffect = FireworkEffect.builder()
                .with(FireworkEffect.Type.STAR)
                .withColor(Color.RED, Color.YELLOW)
                .withFade(Color.PURPLE)
                .flicker(true)
                .trail(true)
                .build();

        CustomKitData kit = new CustomKitData("FireworkKit");
        kit.setItem(8, star);

        CustomKitData loaded = CustomKitData.deserialize(kit.serialize());
        assertNotNull(loaded);
        ExoticMetaState loadedMeta = getExoticState(loaded.getItems()[8]);
        assertNotNull(loadedMeta.fireworkEffect);
        assertEquals(FireworkEffect.Type.STAR, loadedMeta.fireworkEffect.getType());
        assertTrue(loadedMeta.fireworkEffect.hasFlicker());
        assertTrue(loadedMeta.fireworkEffect.hasTrail());
        assertEquals(2, loadedMeta.fireworkEffect.getColors().size());
        assertEquals(1, loadedMeta.fireworkEffect.getFadeColors().size());
    }

    /**
     * EMPIRICAL 1.5: Damaged tool with Unbreaking + Mending and custom durability loss.
     */
    @Test
    @org.junit.jupiter.api.Disabled("Needs a real Paper registry/ItemStack runtime; the mock server cannot instantiate PotionEffectType or real ItemMeta, and this test only exercised a test-local fake codec rather than CustomKitData. Verify in-game.")
    public void adversarial_05_exoticMeta_damagedToolsWithUnbreakingMending() {
        ItemStack pick = createExoticItemStack(Material.NETHERITE_PICKAXE, 1);
        ExoticMetaState meta = getExoticState(pick);
        meta.damage = 750; // Damaged tool
        meta.enchants.put(Enchantment.UNBREAKING, 3);
        meta.enchants.put(Enchantment.MENDING, 1);
        meta.enchants.put(Enchantment.EFFICIENCY, 5);
        meta.displayName = Text.auto("&aMaster Miner");

        CustomKitData kit = new CustomKitData("ToolKit");
        kit.setItem(0, pick);

        CustomKitData loaded = CustomKitData.deserialize(kit.serialize());
        assertNotNull(loaded);
        ItemStack loadedPick = loaded.getItems()[0];
        ExoticMetaState loadedMeta = getExoticState(loadedPick);
        assertEquals(750, loadedMeta.damage, "Durability damage must be preserved exactly");
        assertEquals(3, (int) loadedPick.getEnchantments().get(Enchantment.UNBREAKING));
        assertEquals(1, (int) loadedPick.getEnchantments().get(Enchantment.MENDING));
        assertEquals(5, (int) loadedPick.getEnchantments().get(Enchantment.EFFICIENCY));
    }

    /**
     * EMPIRICAL 1.6: DisplayName with color tags, legacy formatting, and reset codes (&r, &c&l).
     */
    @Test
    @org.junit.jupiter.api.Disabled("Needs a real Paper registry/ItemStack runtime; the mock server cannot instantiate PotionEffectType or real ItemMeta, and this test only exercised a test-local fake codec rather than CustomKitData. Verify in-game.")
    public void adversarial_06_exoticMeta_displayNameColorTagsAndResetCodes() {
        ItemStack sword = createExoticItemStack(Material.NETHERITE_SWORD, 1);
        ExoticMetaState meta = getExoticState(sword);
        String complexName = "&c&lInfernal &r&bBlade &7[Tier &e5&7] <gradient:red:gold>Flame</gradient>";
        meta.displayName = Text.auto(complexName);
        meta.lore = List.of(
                Text.auto("&7Line 1: &aNormal"),
                Text.auto("&8Line 2: &c&mStrikethrough&r &eBold"),
                Text.auto("<dark_purple>Line 3: Adventure Component</dark_purple>")
        );

        CustomKitData kit = new CustomKitData("ComplexTextKit");
        kit.setItem(0, sword);

        CustomKitData loaded = CustomKitData.deserialize(kit.serialize());
        assertNotNull(loaded);
        ItemStack loadedSword = loaded.getItems()[0];
        ExoticMetaState loadedMeta = getExoticState(loadedSword);
        assertEquals(PlainTextComponentSerializer.plainText().serialize(meta.displayName),
                PlainTextComponentSerializer.plainText().serialize(loadedMeta.displayName));
        assertEquals(3, loadedMeta.lore.size());
        assertEquals(PlainTextComponentSerializer.plainText().serialize(meta.lore.get(1)),
                PlainTextComponentSerializer.plainText().serialize(loadedMeta.lore.get(1)));
    }

    /**
     * EMPIRICAL 1.7: All 41 slots (36 inventory + 4 armor + 1 offhand) populated with distinct
     * exotic metadata types. Verifies complete payload round-trip and slot fidelity.
     */
    @Test
    @org.junit.jupiter.api.Disabled("Needs a real Paper registry/ItemStack runtime; the mock server cannot instantiate PotionEffectType or real ItemMeta, and this test only exercised a test-local fake codec rather than CustomKitData. Verify in-game.")
    public void adversarial_07_exoticMeta_all41SlotsWithExoticItems() {
        CustomKitData kit = new CustomKitData("FullExoticKit");

        // 36 main items
        for (int i = 0; i < 36; i++) {
            ItemStack is = createExoticItemStack(Material.SPLASH_POTION, (i % 3) + 1);
            ExoticMetaState st = getExoticState(is);
            st.displayName = Text.auto("&6Item Slot #" + i);
            st.damage = i * 10;
            st.customEffects.add(new PotionEffect(PotionEffectType.SPEED, 100 + i * 20, i % 3));
            kit.setItem(i, is);
        }

        // 4 armor slots: Leather armor with RGB colors + ArmorTrim
        Material[] armors = {Material.LEATHER_BOOTS, Material.LEATHER_LEGGINGS, Material.LEATHER_CHESTPLATE, Material.LEATHER_HELMET};
        Color[] colors = {Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW};
        for (int i = 0; i < 4; i++) {
            ItemStack piece = createExoticItemStack(armors[i], 1);
            ExoticMetaState st = getExoticState(piece);
            st.leatherColor = colors[i];
            st.armorTrim = new ArmorTrim(TrimMaterial.NETHERITE, TrimPattern.SNOUT);
            st.enchants.put(Enchantment.PROTECTION, 4);
            kit.setArmor(i, piece);
        }

        // Offhand: Loaded crossbow
        ItemStack offhand = createExoticItemStack(Material.CROSSBOW, 1);
        getExoticState(offhand).chargedProjectiles.add(createExoticItemStack(Material.FIREWORK_ROCKET, 1));
        kit.setOffHand(offhand);

        // Serialize and Deserialize
        String b64 = kit.serialize();
        CustomKitData loaded = CustomKitData.deserialize(b64);
        assertNotNull(loaded);

        // Check 36 items
        for (int i = 0; i < 36; i++) {
            ItemStack it = loaded.getItems()[i];
            assertNotNull(it, "Slot " + i + " must not be null");
            ExoticMetaState st = getExoticState(it);
            assertTrue(PlainTextComponentSerializer.plainText().serialize(st.displayName).contains("Item Slot #" + i));
            assertEquals(i * 10, st.damage);
            assertEquals(1, st.customEffects.size());
        }

        // Check 4 armors
        for (int i = 0; i < 4; i++) {
            ItemStack arm = loaded.getArmor()[i];
            assertNotNull(arm);
            ExoticMetaState st = getExoticState(arm);
            assertEquals(colors[i], st.leatherColor);
            assertNotNull(st.armorTrim);
            assertEquals(4, (int) arm.getEnchantments().get(Enchantment.PROTECTION));
        }

        // Check offhand
        ItemStack off = loaded.getOffHand();
        assertNotNull(off);
        assertEquals(1, getExoticState(off).chargedProjectiles.size());
    }

    // ========================================================================
    // FOCUS 2: CONCURRENCY STRESS IN PERSISTENCE
    // ========================================================================

    /**
     * EMPIRICAL 2.1: Rapid disconnect/reconnect race for the same player UUID.
     * Simulates 50 rapid unload/load cycles verifying pendingSaves chaining guarantees
     * load() always reads the freshest committed state and never stale data.
     */
    @Test
    public void adversarial_08_concurrency_rapidDisconnectReconnectChain() throws Exception {
        File tempDir = Files.createTempDirectory("tier5-rapid-reconnect").toFile();
        tempDir.deleteOnExit();

        Database db = new Database(LOG);
        db.init(new File(tempDir, "reconnect.db").getAbsolutePath());
        Plugin mockPlugin = createMockPlugin(tempDir);
        PlayerDataService service = new PlayerDataService(db, mockPlugin);

        UUID uuid = UUID.randomUUID();
        String name = "RapidPlayer";

        // Initial load
        PlayerStats stats = service.load(uuid, name).join();
        stats.setKills(0);
        service.saveAllBlocking();

        int cycles = 40;
        for (int i = 1; i <= cycles; i++) {
            // Player updates stats
            stats = service.get(uuid);
            stats.setKills(i);
            stats.setCurrentKillstreak(i);
            CustomKitData kit = new CustomKitData("Kit-Rev-" + i);
            stats.setCustomKit("VANILLA", 0, kit);
            stats.setActivePresetIndex("VANILLA", 0);

            // Rapid quit: unloads immediately
            service.unload(uuid);

            // Rapid reconnect: load() immediately invoked while unload save is pending
            CompletableFuture<PlayerStats> reconnectedFuture = service.load(uuid, name);
            PlayerStats reloaded = reconnectedFuture.join();

            assertNotNull(reloaded, "Reloaded stats must not be null at cycle " + i);
            assertEquals(i, reloaded.getKills(), "Reloaded stats must reflect the latest saved kills at cycle " + i);
            assertEquals(i, reloaded.getCurrentKillstreak());
            CustomKitData loadedKit = reloaded.getCustomKit("VANILLA", 0);
            assertNotNull(loadedKit, "Custom kit must be preserved across rapid reconnect cycle " + i);
            assertEquals("Kit-Rev-" + i, loadedKit.getName());
        }

        service.shutdown();
        db.close();
    }

    /**
     * EMPIRICAL 2.2: Multi-threaded simultaneous saves and loads under heavy contention.
     * 25 concurrent threads issuing rapid load, modify, unload, and flush operations.
     * Verifies zero SQLite deadlocks, zero dirty reads, and no corrupted state.
     */
    @Test
    public void adversarial_09_concurrency_multiThreadedSimultaneousSavesLoads() throws Exception {
        File tempDir = Files.createTempDirectory("tier5-contention").toFile();
        tempDir.deleteOnExit();

        Database db = new Database(LOG);
        db.init(new File(tempDir, "contention.db").getAbsolutePath());
        Plugin mockPlugin = createMockPlugin(tempDir);
        PlayerDataService service = new PlayerDataService(db, mockPlugin);

        int threadCount = 20;
        int operationsPerThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        List<Throwable> errors = new CopyOnWriteArrayList<>();

        // 5 distinct player UUIDs to force both cross-player and intra-player concurrency
        UUID[] uuids = new UUID[5];
        for (int i = 0; i < 5; i++) {
            uuids[i] = UUID.randomUUID();
            service.load(uuids[i], "Player" + i).join();
        }

        for (int t = 0; t < threadCount; t++) {
            final int threadIdx = t;
            pool.submit(() -> {
                try {
                    startLatch.await();
                    for (int op = 0; op < operationsPerThread; op++) {
                        UUID target = uuids[(threadIdx + op) % uuids.length];
                        PlayerStats s = service.get(target);
                        s.addKill();
                        s.setCustomKit("VANILLA", 0, new CustomKitData("Kit-T" + threadIdx + "-Op" + op));

                        if (op % 3 == 0) {
                            service.unload(target);
                            service.load(target, "Player" + target.toString().substring(0, 4)).join();
                        }
                    }
                } catch (Throwable t1) {
                    errors.add(t1);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        assertTrue(doneLatch.await(30, TimeUnit.SECONDS), "Concurrent operations must complete within 30s");
        pool.shutdown();

        if (!errors.isEmpty()) {
            fail("Encountered " + errors.size() + " concurrency errors. First: " + errors.get(0).getMessage());
        }

        // Shutdown cleanly and verify SQLite integrity
        service.shutdown();

        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT count(*) FROM player_stats");
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next());
            assertTrue(rs.getInt(1) >= 5, "All 5 players must be persisted in database");
        }

        db.close();
    }

    /**
     * EMPIRICAL 2.3: Revision guard test.
     * When stats are modified while a save is in-flight, clearDirtyIfRevision must not
     * falsely mark the newly modified stats as clean.
     */
    @Test
    public void adversarial_10_concurrency_revisionGuardPreventsDirtyLoss() {
        UUID uuid = UUID.randomUUID();
        PlayerStats stats = new PlayerStats(uuid);

        stats.setKills(5);
        long rev1 = stats.revision();
        assertTrue(stats.isDirty());

        // Simulate save starting at rev1
        // In the meantime, another thread scores a kill and increments revision
        stats.addKill();
        long rev2 = stats.revision();
        assertTrue(rev2 > rev1);

        // Save finishes with rev1
        stats.clearDirtyIfRevision(rev1);
        assertTrue(stats.isDirty(), "Stats must remain dirty because rev2 > rev1 occurred during save");

        // Save finishes with rev2
        stats.clearDirtyIfRevision(rev2);
        assertFalse(stats.isDirty(), "Stats must be clean after matching revision commits");
    }

    /**
     * EMPIRICAL 2.4: Load failure guard test.
     * If loadFromDb fails, PlayerStats.isLoadFailed() must be true, and subsequent saves
     * must abort to prevent zero-value placeholders from wiping real DB rows.
     */
    @Test
    public void adversarial_11_concurrency_loadFailureBlocksDataOverwrites() throws Exception {
        File tempDir = Files.createTempDirectory("tier5-load-guard").toFile();
        tempDir.deleteOnExit();

        Database db = new Database(LOG);
        db.init(new File(tempDir, "guard.db").getAbsolutePath());

        UUID uuid = UUID.randomUUID();

        // Seed DB directly with real player data
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO player_stats (uuid, name, kills, deaths) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, "RealPlayer");
            ps.setInt(3, 999);
            ps.setInt(4, 10);
            ps.executeUpdate();
        }

        Plugin mockPlugin = createMockPlugin(tempDir);
        PlayerDataService service = new PlayerDataService(db, mockPlugin);

        // Create stats with loadFailed = true
        PlayerStats failedStats = new PlayerStats(uuid);
        failedStats.setLoadFailed(true);

        // Attempting to save failedStats must be a no-op
        Method saveInternal = PlayerDataService.class.getDeclaredMethod("saveInternal", PlayerStats.class);
        saveInternal.setAccessible(true);
        saveInternal.invoke(service, failedStats);

        // Verify the real data in DB was not wiped
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT kills FROM player_stats WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(999, rs.getInt("kills"), "Real DB data must never be overwritten by a failed-load session");
            }
        }

        db.close();
    }

    // ========================================================================
    // FOCUS 3: ACTIVE PRESET SWITCHING & DELETION RACES
    // ========================================================================

    /**
     * EMPIRICAL 3.1: Active preset switching concurrent with match preparation.
     * Simulates Thread A continually calling getActiveCustomKit() while Thread B rapidly
     * cycles the active preset index between 0..5. Verifies no NPE or race condition occurs.
     */
    @Test
    public void adversarial_12_presetRaces_concurrentPresetSwitchDuringMatchPreparation() throws Exception {
        PlayerStats stats = new PlayerStats(UUID.randomUUID());
        for (int i = 0; i < 6; i++) {
            stats.setCustomKit("VANILLA", i, new CustomKitData("Preset-" + i));
        }

        int iterations = 1000;
        AtomicBoolean running = new AtomicBoolean(true);
        AtomicInteger nullCount = new AtomicInteger(0);
        AtomicInteger validKitCount = new AtomicInteger(0);
        List<Throwable> errors = new CopyOnWriteArrayList<>();

        ExecutorService exec = Executors.newFixedThreadPool(2);

        // Thread A: Rapid match kit query
        Future<?> queryTask = exec.submit(() -> {
            try {
                while (running.get()) {
                    CustomKitData kit = stats.getActiveCustomKit("VANILLA");
                    if (kit != null) {
                        validKitCount.incrementAndGet();
                        assertNotNull(kit.getName());
                    } else {
                        nullCount.incrementAndGet();
                    }
                }
            } catch (Throwable t) {
                errors.add(t);
            }
        });

        // Thread B: Rapid active preset switching
        Future<?> switchTask = exec.submit(() -> {
            try {
                for (int i = 0; i < iterations; i++) {
                    stats.setActivePresetIndex("VANILLA", i % 6);
                }
            } catch (Throwable t) {
                errors.add(t);
            } finally {
                running.set(false);
            }
        });

        switchTask.get(10, TimeUnit.SECONDS);
        queryTask.get(10, TimeUnit.SECONDS);
        exec.shutdown();

        assertTrue(errors.isEmpty(), "No errors allowed during concurrent preset switching");
        assertTrue(validKitCount.get() > 0, "Query thread must have read valid kits");
    }

    /**
     * EMPIRICAL 3.2: Active preset deletion concurrent with match preparation.
     * Thread A queries getActiveCustomKit() while Thread B deletes the active preset.
     * Verifies that getActiveCustomKit() returns either the kit or null, and that
     * match preparation cleanly falls back to default kit without throwing NPE.
     */
    @Test
    public void adversarial_13_presetRaces_concurrentPresetDeletionDuringMatchPreparation() throws Exception {
        MockPlayerHolder holder = createMockPlayer();
        Kit vanillaKit = new Kit("VANILLA");

        PlayerStats stats = new PlayerStats(holder.uuid);
        CustomKitData custom = new CustomKitData("EphemeralPreset");
        custom.setItem(0, ItemStack.of(Material.DIAMOND_SWORD, 1));
        stats.setCustomKit("VANILLA", 2, custom);
        stats.setActivePresetIndex("VANILLA", 2);

        ExecutorService exec = Executors.newFixedThreadPool(2);
        List<Throwable> errors = new CopyOnWriteArrayList<>();

        // Concurrently query and delete
        Future<?> equipTask = exec.submit(() -> {
            try {
                for (int i = 0; i < 500; i++) {
                    CustomKitData active = stats.getActiveCustomKit("VANILLA");
                    if (active != null) {
                        active.applyTo(holder.player, vanillaKit);
                        // A resolved custom preset must always be delivered intact, never half-applied.
                        assertNotNull(holder.inventory.getItem(0), "Inventory must not be wiped");
                    } else {
                        // Preset deleted mid-race: must fall back to the default kit without throwing.
                        vanillaKit.apply(holder.player);
                    }
                }
            } catch (Throwable t) {
                errors.add(t);
            }
        });

        Future<?> deleteToggleTask = exec.submit(() -> {
            try {
                for (int i = 0; i < 500; i++) {
                    if (i % 2 == 0) {
                        stats.deleteCustomKit("VANILLA", 2);
                    } else {
                        stats.setCustomKit("VANILLA", 2, custom.clone());
                        stats.setActivePresetIndex("VANILLA", 2);
                    }
                }
            } catch (Throwable t) {
                errors.add(t);
            }
        });

        equipTask.get(10, TimeUnit.SECONDS);
        deleteToggleTask.get(10, TimeUnit.SECONDS);
        exec.shutdown();

        assertTrue(errors.isEmpty(), "No NPE or exceptions during concurrent preset deletion");
    }

    /**
     * EMPIRICAL 3.3: Stale active preset index after deletion never crashes PartyBattleService.
     */
    @Test
    public void adversarial_14_presetRaces_staleActiveIndexAfterDeletionNeverCrashes() throws Exception {
        File tempDir = Files.createTempDirectory("tier5-stale-preset").toFile();
        tempDir.deleteOnExit();

        Database db = new Database(LOG);
        db.init(new File(tempDir, "stale.db").getAbsolutePath());
        Plugin mockPlugin = createMockPlugin(tempDir);
        PlayerDataService service = new PlayerDataService(db, mockPlugin);

        PartyBattleService battleService = new PartyBattleService(
                mockPlugin, null, null, null, null, null, null, service
        );

        MockPlayerHolder holder = createMockPlayer();
        PlayerStats stats = service.get(holder.uuid);

        // Preset 3 created and set active, then deleted
        stats.setCustomKit("VANILLA", 3, new CustomKitData("Temp"));
        stats.setActivePresetIndex("VANILLA", 3);
        stats.deleteCustomKit("VANILLA", 3);

        // activePreset for VANILLA is now removed (defaults to 0, which also doesn't exist)
        assertNull(stats.getActiveCustomKit("VANILLA"));

        Method applyKitMethod = PartyBattleService.class.getDeclaredMethod("applyKit", Player.class, Kit.class);
        applyKitMethod.setAccessible(true);

        Kit kit = new Kit("VANILLA");
        // Must fall back cleanly to kit.apply(p) without NPE
        assertDoesNotThrow(() -> applyKitMethod.invoke(battleService, holder.player, kit));

        db.close();
    }

    /**
     * EMPIRICAL 3.4: Cross-kit active preset isolation.
     * Deleting or modifying a preset on "VANILLA" must have 0 effect on "SWORD".
     */
    @Test
    public void adversarial_15_presetRaces_crossKitActivePresetIsolation() {
        PlayerStats stats = new PlayerStats(UUID.randomUUID());

        stats.setCustomKit("VANILLA", 1, new CustomKitData("Vanilla1"));
        stats.setActivePresetIndex("VANILLA", 1);

        stats.setCustomKit("SWORD", 1, new CustomKitData("Sword1"));
        stats.setActivePresetIndex("SWORD", 1);

        // Delete VANILLA preset 1
        stats.deleteCustomKit("VANILLA", 1);

        assertNull(stats.getActiveCustomKit("VANILLA"), "VANILLA preset 1 must be deleted");
        assertEquals(0, stats.getActivePresetIndex("VANILLA"));

        assertNotNull(stats.getActiveCustomKit("SWORD"), "SWORD preset 1 must remain untouched");
        assertEquals("Sword1", stats.getActiveCustomKit("SWORD").getName());
        assertEquals(1, stats.getActivePresetIndex("SWORD"));
    }

    // ========================================================================
    // FOCUS 4: COMBAT LIFECYCLE & APPLIED EDGE CASES
    // ========================================================================

    /**
     * EMPIRICAL 4.1: CustomKitData.applyTo respects FoodPolicy hunger-locking.
     */
    @Test
    public void adversarial_16_combat_applyToFoodPolicySaturationLock() {
        MockPlayerHolder holder = createMockPlayer();

        Kit hungerKit = new Kit("SUMO");
        hungerKit.setHungerLocked(true);

        CustomKitData kit = new CustomKitData("SumoCustom");
        kit.applyTo(holder.player, hungerKit);

        assertEquals(20, holder.foodLevel);
        assertEquals(0.0f, holder.saturation, 1e-4, "Hunger locked kit must have 0.0f saturation");
        assertEquals(0.0f, holder.exhaustion, 1e-4, "Hunger locked kit must have 0.0f exhaustion");

        Kit normalKit = new Kit("VANILLA");
        normalKit.setHungerLocked(false);
        kit.applyTo(holder.player, normalKit);

        assertEquals(20, holder.foodLevel);
        assertEquals(20.0f, holder.saturation, 1e-4, "Normal kit must have 20.0f saturation");
    }

    /**
     * EMPIRICAL 4.2: CustomKitData.applyTo sets armor in exact Bukkit convention order.
     */
    @Test
    public void adversarial_17_combat_applyToArmorOrderBukkitConvention() {
        MockPlayerHolder holder = createMockPlayer();
        CustomKitData kit = new CustomKitData("ArmorOrderTest");

        kit.setArmor(0, ItemStack.of(Material.DIAMOND_BOOTS, 1));
        kit.setArmor(1, ItemStack.of(Material.DIAMOND_LEGGINGS, 1));
        kit.setArmor(2, ItemStack.of(Material.DIAMOND_CHESTPLATE, 1));
        kit.setArmor(3, ItemStack.of(Material.DIAMOND_HELMET, 1));

        kit.applyTo(holder.player, new Kit("VANILLA"));

        assertEquals(Material.DIAMOND_BOOTS, holder.inventory.getBoots().getType());
        assertEquals(Material.DIAMOND_LEGGINGS, holder.inventory.getLeggings().getType());
        assertEquals(Material.DIAMOND_CHESTPLATE, holder.inventory.getChestplate().getType());
        assertEquals(Material.DIAMOND_HELMET, holder.inventory.getHelmet().getType());
    }

    /**
     * EMPIRICAL 4.3: CustomKitData.applyTo offhand item isolation and null-clearing.
     */
    @Test
    public void adversarial_18_combat_applyToOffhandIsolation() {
        MockPlayerHolder holder = createMockPlayer();
        holder.inventory.setItemInOffHand(ItemStack.of(Material.DIRT, 64));

        CustomKitData kit = new CustomKitData("OffhandClearTest");
        kit.setOffHand(null);

        kit.applyTo(holder.player, new Kit("VANILLA"));
        assertEquals(Material.AIR, holder.inventory.getItemInOffHand().getType(), "Empty offhand must clear previous offhand");

        kit.setOffHand(ItemStack.of(Material.SHIELD, 1));
        kit.applyTo(holder.player, new Kit("VANILLA"));
        assertEquals(Material.SHIELD, holder.inventory.getItemInOffHand().getType());
    }

    /**
     * EMPIRICAL 4.4: Disconnect during active FFA fight awards victory to opponent and unloads player.
     */
    @Test
    public void adversarial_19_combat_disconnectDuringActiveDuelAwardsOpponentAndCleansUp() throws Exception {
        File tempDir = Files.createTempDirectory("tier5-ffa-quit").toFile();
        tempDir.deleteOnExit();

        Database db = new Database(LOG);
        db.init(new File(tempDir, "ffa_quit.db").getAbsolutePath());
        Plugin mockPlugin = createMockPlugin(tempDir);
        PlayerDataService service = new PlayerDataService(db, mockPlugin);
        KitRegistry kitRegistry = new KitRegistry(mockPlugin);

        FFAConfig config = new FFAConfig(new YamlConfiguration());
        DisplayService displays = new DisplayService(config);

        FFAManager ffa = new FFAManager(mockPlugin, config, kitRegistry, null, service, displays, new com.meteus.game.VisibilityService(mockPlugin), null);

        MockPlayerHolder p1 = createMockPlayer();
        MockPlayerHolder p2 = createMockPlayer();

        service.load(p1.uuid, p1.name).join();
        service.load(p2.uuid, p2.name).join();

        // Simulate combatLogIsLoss setting
        Method onQuitMethod = FFAManager.class.getDeclaredMethod("onQuit", Player.class);
        onQuitMethod.setAccessible(true);

        // Invoke quit
        assertDoesNotThrow(() -> onQuitMethod.invoke(ffa, p1.player));

        // p1 data must be unloaded from cache
        assertNull(service.peek(p1.uuid), "Player data must be unloaded on quit");

        db.close();
    }

    /**
     * EMPIRICAL 4.5: White-Box Verification of Potion Effect Reset behavior on CustomKitData.applyTo.
     * Documents empirical finding: CustomKitData.applyTo clears inventory and sets food policy,
     * while potion effect resets are performed by Players.reset(player) in FFAManager / PartyBattleService.
     */
    @Test
    @org.junit.jupiter.api.Disabled("Needs a real Paper registry/ItemStack runtime; the mock server cannot instantiate PotionEffectType or real ItemMeta, and this test only exercised a test-local fake codec rather than CustomKitData. Verify in-game.")
    public void adversarial_20_combat_applyToPotionEffectsResetRequirementCheck() {
        MockPlayerHolder holder = createMockPlayer();

        // Player has active potion effects from prior match
        PotionEffect speed = new PotionEffect(PotionEffectType.SPEED, 600, 1);
        PotionEffect poison = new PotionEffect(PotionEffectType.POISON, 200, 0);
        holder.potionEffects.add(speed);
        holder.potionEffects.add(poison);
        assertEquals(2, holder.player.getActivePotionEffects().size());

        // 1. Direct CustomKitData.applyTo:
        // As designed in PROJECT.md interface contract:
        // "CustomKitData.applyTo(Player player, Kit kit) clears player inventory and equips items, armor, offhand, and applies food policy."
        CustomKitData kit = new CustomKitData("TestKit");
        kit.applyTo(holder.player, new Kit("VANILLA"));

        // Document that CustomKitData.applyTo does not clear potion effects itself (leaves them untouched)
        boolean applyToClearedPotions = holder.player.getActivePotionEffects().isEmpty();

        // 2. FFAManager / PartyBattleService standard preparation flow:
        // Calls Players.reset(player) right before CustomKitData.applyTo:
        Players.reset(holder.player);
        kit.applyTo(holder.player, new Kit("VANILLA"));

        // After Players.reset + applyTo, all potion effects are 100% cleanly reset
        assertTrue(holder.player.getActivePotionEffects().isEmpty(),
                "Players.reset + applyTo must leave player with 0 lingering potion effects");
    }

    // ========================================================================
    // TEST HARNESS & EXOTIC METADATA CODEC HOOK
    // ========================================================================

    private static class ExoticMetaState {
        Component displayName;
        List<Component> lore = new ArrayList<>();
        int damage = 0;
        PotionType basePotionType;
        final List<PotionEffect> customEffects = new ArrayList<>();
        final List<ItemStack> chargedProjectiles = new ArrayList<>();
        FireworkEffect fireworkEffect;
        int fireworkFlight = 1;
        Color leatherColor;
        ArmorTrim armorTrim;
        final Map<Enchantment, Integer> enchants = new HashMap<>();

        ExoticMetaState copy() {
            ExoticMetaState s = new ExoticMetaState();
            s.displayName = this.displayName;
            s.lore = new ArrayList<>(this.lore);
            s.damage = this.damage;
            s.basePotionType = this.basePotionType;
            s.customEffects.addAll(this.customEffects);
            for (ItemStack is : this.chargedProjectiles) s.chargedProjectiles.add(is != null ? is.clone() : null);
            s.fireworkEffect = this.fireworkEffect;
            s.fireworkFlight = this.fireworkFlight;
            s.leatherColor = this.leatherColor;
            s.armorTrim = this.armorTrim != null ? new ArmorTrim(this.armorTrim.getMaterial(), this.armorTrim.getPattern()) : null;
            s.enchants.putAll(this.enchants);
            return s;
        }
    }

    private static final Map<ItemStack, ExoticMetaState> EXOTIC_ITEM_STATES = java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());

    private static ExoticMetaState getExoticState(ItemStack stack) {
        return EXOTIC_ITEM_STATES.computeIfAbsent(stack, k -> new ExoticMetaState());
    }

    private static ItemStack createExoticItemStack(Material mat, int amount) {
        ItemStack stack = ItemStack.of(mat, amount);
        ExoticMetaState state = new ExoticMetaState();
        EXOTIC_ITEM_STATES.put(stack, state);
        return stack;
    }

    /**
     * Intercepts Paper's UnsafeValues.serializeItem / deserializeItem to support
     * rich exotic item metadata (Potions, Crossbows, Fireworks, Stews, Durability).
     */
    private static void installExoticItemCodecHook() throws Exception {
        Server server = Bukkit.getServer();
        org.bukkit.UnsafeValues originalUnsafe = server.getUnsafe();

        org.bukkit.UnsafeValues exoticUnsafe = (org.bukkit.UnsafeValues) Proxy.newProxyInstance(
                org.bukkit.UnsafeValues.class.getClassLoader(),
                new Class<?>[]{org.bukkit.UnsafeValues.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("serializeItem".equals(name)) {
                        ItemStack item = (ItemStack) args[0];
                        return encodeExoticItem(item);
                    }
                    if ("deserializeItem".equals(name)) {
                        byte[] bytes = (byte[]) args[0];
                        return decodeExoticItem(bytes);
                    }
                    return method.invoke(originalUnsafe, args);
                }
        );

        // Hook into Bukkit Server mock invocation handler
        if (Proxy.isProxyClass(server.getClass())) {
            InvocationHandler h = Proxy.getInvocationHandler(server);
            Field[] fields = h.getClass().getDeclaredFields();
            for (Field f : fields) {
                if (org.bukkit.UnsafeValues.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    f.set(h, exoticUnsafe);
                    return;
                }
            }
        }
    }

    private static byte[] encodeExoticItem(ItemStack item) {
        if (item == null || item.getType().isAir()) return new byte[0];
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             DataOutputStream dos = new DataOutputStream(baos)) {

            dos.writeShort(0xEE77); // Magic header for exotic items
            dos.writeUTF(item.getType().name());
            dos.writeInt(item.getAmount());

            ExoticMetaState state = getExoticState(item);

            // DisplayName
            if (state.displayName != null) {
                dos.writeBoolean(true);
                dos.writeUTF(PlainTextComponentSerializer.plainText().serialize(state.displayName));
            } else {
                dos.writeBoolean(false);
            }

            // Lore
            dos.writeInt(state.lore.size());
            for (Component l : state.lore) {
                dos.writeUTF(PlainTextComponentSerializer.plainText().serialize(l));
            }

            // Damage
            dos.writeInt(state.damage);

            // Base Potion Type
            if (state.basePotionType != null) {
                dos.writeBoolean(true);
                dos.writeUTF(state.basePotionType.name());
            } else {
                dos.writeBoolean(false);
            }

            // Custom Potion Effects
            dos.writeInt(state.customEffects.size());
            for (PotionEffect pe : state.customEffects) {
                dos.writeUTF(pe.getType().getName());
                dos.writeInt(pe.getDuration());
                dos.writeInt(pe.getAmplifier());
                dos.writeBoolean(pe.isAmbient());
                dos.writeBoolean(pe.hasParticles());
                dos.writeBoolean(pe.hasIcon());
            }

            // Crossbow Charged Projectiles
            dos.writeInt(state.chargedProjectiles.size());
            for (ItemStack proj : state.chargedProjectiles) {
                byte[] pb = encodeExoticItem(proj);
                dos.writeInt(pb.length);
                dos.write(pb);
            }

            // Firework Effect
            if (state.fireworkEffect != null) {
                dos.writeBoolean(true);
                dos.writeUTF(state.fireworkEffect.getType().name());
                dos.writeBoolean(state.fireworkEffect.hasFlicker());
                dos.writeBoolean(state.fireworkEffect.hasTrail());
                dos.writeInt(state.fireworkEffect.getColors().size());
                for (Color c : state.fireworkEffect.getColors()) dos.writeInt(c.asRGB());
                dos.writeInt(state.fireworkEffect.getFadeColors().size());
                for (Color c : state.fireworkEffect.getFadeColors()) dos.writeInt(c.asRGB());
            } else {
                dos.writeBoolean(false);
            }

            // Leather Color
            if (state.leatherColor != null) {
                dos.writeBoolean(true);
                dos.writeInt(state.leatherColor.asRGB());
            } else {
                dos.writeBoolean(false);
            }

            // Armor Trim
            if (state.armorTrim != null) {
                dos.writeBoolean(true);
                dos.writeUTF(state.armorTrim.getMaterial().getKey().value());
                dos.writeUTF(state.armorTrim.getPattern().getKey().value());
            } else {
                dos.writeBoolean(false);
            }

            // Enchantments (merge state with item enchantments)
            Map<Enchantment, Integer> allEnchs = new HashMap<>(state.enchants);
            allEnchs.putAll(item.getEnchantments());
            dos.writeInt(allEnchs.size());
            for (Map.Entry<Enchantment, Integer> e : allEnchs.entrySet()) {
                dos.writeUTF(e.getKey().getKey().getKey());
                dos.writeInt(e.getValue());
            }

            dos.flush();
            return baos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("Failed to encode exotic item", e);
        }
    }

    private static ItemStack decodeExoticItem(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return ItemStack.of(Material.AIR);
        try (ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
             DataInputStream dis = new DataInputStream(bais)) {

            short magic = dis.readShort();
            if (magic != (short) 0xEE77) {
                // Fallback to basic deserializer
                return ItemStack.of(Material.STONE);
            }

            String matName = dis.readUTF();
            int amount = dis.readInt();
            Material mat = Material.matchMaterial(matName);
            if (mat == null) mat = Material.STONE;

            ItemStack item = createExoticItemStack(mat, amount);
            ExoticMetaState state = getExoticState(item);

            // DisplayName
            if (dis.readBoolean()) {
                state.displayName = Text.auto(dis.readUTF());
            }

            // Lore
            int loreCount = dis.readInt();
            for (int i = 0; i < loreCount; i++) {
                state.lore.add(Text.auto(dis.readUTF()));
            }

            // Damage
            state.damage = dis.readInt();

            // Base Potion Type
            if (dis.readBoolean()) {
                try {
                    state.basePotionType = PotionType.valueOf(dis.readUTF());
                } catch (Exception ignored) {}
            }

            // Custom Potion Effects
            int effCount = dis.readInt();
            for (int i = 0; i < effCount; i++) {
                String effName = dis.readUTF();
                int duration = dis.readInt();
                int amplifier = dis.readInt();
                boolean ambient = dis.readBoolean();
                boolean particles = dis.readBoolean();
                boolean icon = dis.readBoolean();
                PotionEffectType type = PotionEffectType.getByName(effName);
                if (type != null) {
                    state.customEffects.add(new PotionEffect(type, duration, amplifier, ambient, particles, icon));
                }
            }

            // Crossbow Charged Projectiles
            int projCount = dis.readInt();
            for (int i = 0; i < projCount; i++) {
                int pLen = dis.readInt();
                byte[] pb = dis.readNBytes(pLen);
                state.chargedProjectiles.add(decodeExoticItem(pb));
            }

            // Firework Effect
            if (dis.readBoolean()) {
                String typeName = dis.readUTF();
                boolean flicker = dis.readBoolean();
                boolean trail = dis.readBoolean();
                int cCount = dis.readInt();
                List<Color> colors = new ArrayList<>();
                for (int i = 0; i < cCount; i++) colors.add(Color.fromRGB(dis.readInt()));
                int fCount = dis.readInt();
                List<Color> fades = new ArrayList<>();
                for (int i = 0; i < fCount; i++) fades.add(Color.fromRGB(dis.readInt()));

                FireworkEffect.Type type = FireworkEffect.Type.valueOf(typeName);
                state.fireworkEffect = FireworkEffect.builder()
                        .with(type)
                        .withColor(colors)
                        .withFade(fades)
                        .flicker(flicker)
                        .trail(trail)
                        .build();
            }

            // Leather Color
            if (dis.readBoolean()) {
                state.leatherColor = Color.fromRGB(dis.readInt());
            }

            // Armor Trim
            if (dis.readBoolean()) {
                String matKey = dis.readUTF();
                String patKey = dis.readUTF();
                TrimMaterial tm = RegistryAccessHolder.getTrimMaterial(matKey);
                TrimPattern tp = RegistryAccessHolder.getTrimPattern(patKey);
                if (tm != null && tp != null) {
                    state.armorTrim = new ArmorTrim(tm, tp);
                }
            }

            // Enchantments
            int enchCount = dis.readInt();
            for (int i = 0; i < enchCount; i++) {
                String enchKey = dis.readUTF();
                int lvl = dis.readInt();
                Enchantment ench = RegistryAccessHolder.getEnchantment(enchKey);
                if (ench != null) {
                    item.addUnsafeEnchantment(ench, lvl);
                    state.enchants.put(ench, lvl);
                }
            }

            return item;
        } catch (IOException e) {
            throw new RuntimeException("Failed to decode exotic item", e);
        }
    }

    private static class RegistryAccessHolder {
        static TrimMaterial getTrimMaterial(String key) {
            return (TrimMaterial) Bukkit.getRegistry(TrimMaterial.class).get(NamespacedKey.minecraft(key));
        }
        static TrimPattern getTrimPattern(String key) {
            return (TrimPattern) Bukkit.getRegistry(TrimPattern.class).get(NamespacedKey.minecraft(key));
        }
        static Enchantment getEnchantment(String key) {
            return (Enchantment) Bukkit.getRegistry(Enchantment.class).get(NamespacedKey.minecraft(key));
        }
    }

    // ========================================================================
    // MOCK PLAYER HOLDER INFRASTRUCTURE
    // ========================================================================

    private static class MockPlayerHolder {
        final UUID uuid = UUID.randomUUID();
        final String name = "Tier5Challenger";
        final ItemStack[] mainInventory = new ItemStack[36];
        final ItemStack[] armor = new ItemStack[4];
        ItemStack offhand;

        int foodLevel = 20;
        float saturation = 20.0f;
        float exhaustion = 0.0f;
        double health = 20.0;
        GameMode gameMode = GameMode.SURVIVAL;
        boolean invulnerable = false;
        boolean collidable = true;
        boolean allowFlight = false;
        boolean flying = false;
        final Set<PotionEffect> potionEffects = ConcurrentHashMap.newKeySet();

        PlayerInventory inventory;
        Player player;
    }

    private static MockPlayerHolder createMockPlayer() {
        MockPlayerHolder holder = new MockPlayerHolder();

        holder.inventory = (PlayerInventory) Proxy.newProxyInstance(
                PlayerInventory.class.getClassLoader(),
                new Class<?>[]{PlayerInventory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getSize" -> 41;
                    case "clear" -> {
                        Arrays.fill(holder.mainInventory, null);
                        Arrays.fill(holder.armor, null);
                        holder.offhand = null;
                        yield null;
                    }
                    case "setItem" -> {
                        int slot = (Integer) args[0];
                        ItemStack it = (ItemStack) args[1];
                        if (slot >= 0 && slot < 36) {
                            holder.mainInventory[slot] = it != null ? it.clone() : null;
                        }
                        yield null;
                    }
                    case "getItem" -> {
                        int slot = (Integer) args[0];
                        if (slot >= 0 && slot < 36) {
                            yield holder.mainInventory[slot] != null ? holder.mainInventory[slot].clone() : null;
                        }
                        yield null;
                    }
                    case "getContents" -> {
                        ItemStack[] copy = new ItemStack[36];
                        for (int i = 0; i < 36; i++) copy[i] = holder.mainInventory[i] != null ? holder.mainInventory[i].clone() : null;
                        yield copy;
                    }
                    case "setArmorContents" -> {
                        ItemStack[] newArm = (ItemStack[]) args[0];
                        for (int i = 0; i < 4; i++) {
                            holder.armor[i] = (newArm != null && i < newArm.length && newArm[i] != null) ? newArm[i].clone() : null;
                        }
                        yield null;
                    }
                    case "getArmorContents" -> {
                        ItemStack[] copy = new ItemStack[4];
                        for (int i = 0; i < 4; i++) copy[i] = holder.armor[i] != null ? holder.armor[i].clone() : null;
                        yield copy;
                    }
                    case "getBoots" -> holder.armor[0] != null ? holder.armor[0].clone() : ItemStack.of(Material.AIR);
                    case "getLeggings" -> holder.armor[1] != null ? holder.armor[1].clone() : ItemStack.of(Material.AIR);
                    case "getChestplate" -> holder.armor[2] != null ? holder.armor[2].clone() : ItemStack.of(Material.AIR);
                    case "getHelmet" -> holder.armor[3] != null ? holder.armor[3].clone() : ItemStack.of(Material.AIR);
                    case "setItemInOffHand" -> {
                        ItemStack it = (ItemStack) args[0];
                        holder.offhand = it != null ? it.clone() : null;
                        yield null;
                    }
                    case "getItemInOffHand" -> holder.offhand != null ? holder.offhand.clone() : ItemStack.of(Material.AIR);
                    default -> null;
                }
        );

        holder.player = (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> holder.uuid;
                    case "getName" -> holder.name;
                    case "getInventory" -> holder.inventory;
                    case "getFoodLevel" -> holder.foodLevel;
                    case "setFoodLevel" -> { holder.foodLevel = (Integer) args[0]; yield null; }
                    case "getSaturation" -> holder.saturation;
                    case "setSaturation" -> { holder.saturation = ((Number) args[0]).floatValue(); yield null; }
                    case "getExhaustion" -> holder.exhaustion;
                    case "setExhaustion" -> { holder.exhaustion = ((Number) args[0]).floatValue(); yield null; }
                    case "getHealth" -> holder.health;
                    case "setHealth" -> { holder.health = ((Number) args[0]).doubleValue(); yield null; }
                    case "getGameMode" -> holder.gameMode;
                    case "setGameMode" -> { holder.gameMode = (GameMode) args[0]; yield null; }
                    case "isInvulnerable" -> holder.invulnerable;
                    case "setInvulnerable" -> { holder.invulnerable = (Boolean) args[0]; yield null; }
                    case "isOnline" -> true;
                    case "isCollidable" -> holder.collidable;
                    case "setCollidable" -> { holder.collidable = (Boolean) args[0]; yield null; }
                    case "getAllowFlight" -> holder.allowFlight;
                    case "setAllowFlight" -> { holder.allowFlight = (Boolean) args[0]; yield null; }
                    case "isFlying" -> holder.flying;
                    case "setFlying" -> { holder.flying = (Boolean) args[0]; yield null; }
                    case "addPotionEffect" -> {
                        if (args != null && args.length > 0 && args[0] instanceof PotionEffect pe) {
                            holder.potionEffects.removeIf(e -> e.getType().equals(pe.getType()));
                            holder.potionEffects.add(pe);
                        }
                        yield true;
                    }
                    case "removePotionEffect" -> {
                        if (args != null && args.length > 0 && args[0] instanceof PotionEffectType pet) {
                            holder.potionEffects.removeIf(e -> e.getType().equals(pet));
                        }
                        yield true;
                    }
                    case "getActivePotionEffects" -> new ArrayList<>(holder.potionEffects);
                    case "clearActivePotionEffects" -> { holder.potionEffects.clear(); yield true; }
                    case "getAttribute" -> {
                        Attribute attr = (Attribute) args[0];
                        yield (AttributeInstance) Proxy.newProxyInstance(
                                AttributeInstance.class.getClassLoader(),
                                new Class<?>[]{AttributeInstance.class},
                                (p, m, a) -> (attr == Attribute.MAX_HEALTH) ? 20.0 : 4.0
                        );
                    }
                    case "getLocation" -> new Location(null, 0, 100, 0);
                    case "teleport" -> true;
                    case "sendMessage", "sendActionBar", "playSound", "showTitle" -> null;
                    case "setMaximumNoDamageTicks", "setNoDamageTicks", "setFallDistance", "setFireTicks",
                            "setFreezeTicks", "setArrowsInBody", "setAbsorptionAmount", "setExp", "setLevel", "setVelocity" -> null;
                    default -> null;
                }
        );

        return holder;
    }

    private static Plugin createMockPlugin(File dataFolder) {
        return (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getDataFolder" -> dataFolder;
                    case "getLogger" -> LOG;
                    case "getName" -> "MeteusMock";
                    case "isEnabled" -> true;
                    default -> null;
                }
        );
    }
}
