package com.meteus.test;

import com.meteus.battle.PartyBattleService;
import com.meteus.config.FFAConfig;
import com.meteus.data.CustomKitData;
import com.meteus.data.Database;
import com.meteus.data.PlayerDataService;
import com.meteus.data.PlayerStats;
import com.meteus.game.FFAManager;
import com.meteus.kit.FoodPolicy;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.ui.DisplayService;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.*;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Empirical Challenger 2 Test Suite for Milestone 2:
 * 1. Active Preset Lifecycle & Deletion
 * 2. SQLite Schema Migration Idempotency
 * 3. In-Game Combat Application & FoodPolicy Saturation
 */
public class ChallengerM2DatabaseCombatTest {

    private static final Logger LOG = Logger.getLogger("ChallengerM2Test");

    public static void main(String[] args) throws Exception {
        VanillaKitEditorTest.setupGlobalServer();
        System.out.println("==================================================================");
        System.out.println("Starting Milestone 2 Challenger 2 Adversarial Test Suite...");
        System.out.println("==================================================================");

        ChallengerM2DatabaseCombatTest suite = new ChallengerM2DatabaseCombatTest();
        Method[] methods = ChallengerM2DatabaseCombatTest.class.getDeclaredMethods();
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
        System.out.printf("Challenger M2 Suite Result: %d PASSED, %d FAILED (Total: %d)%n",
                passed, failed, tests.size());
        System.out.println("==================================================================");

        if (failed > 0) {
            System.err.println("Failure details:");
            for (String f : failures) System.err.println(" - " + f);
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------------
    // MOCK PLAYER INFRASTRUCTURE
    // ------------------------------------------------------------------------

    private static class MockPlayerHolder {
        final UUID uuid = UUID.randomUUID();
        final String name = "AdversarialFighter";
        final ItemStack[] mainInventory = new ItemStack[36];
        final ItemStack[] armor = new ItemStack[4]; // 0=boots, 1=leggings, 2=chestplate, 3=helmet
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
        double attackSpeed = 4.0;
        int maxNoDamageTicks = 20;
        int noDamageTicks = 0;

        PlayerInventory inventory;
        Player player;
    }

    private static MockPlayerHolder createMockPlayer() {
        MockPlayerHolder holder = new MockPlayerHolder();

        holder.inventory = (PlayerInventory) Proxy.newProxyInstance(
                PlayerInventory.class.getClassLoader(),
                new Class<?>[]{PlayerInventory.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    return switch (name) {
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
                        case "setBoots" -> { holder.armor[0] = args[0] != null ? ((ItemStack) args[0]).clone() : null; yield null; }
                        case "setLeggings" -> { holder.armor[1] = args[0] != null ? ((ItemStack) args[0]).clone() : null; yield null; }
                        case "setChestplate" -> { holder.armor[2] = args[0] != null ? ((ItemStack) args[0]).clone() : null; yield null; }
                        case "setHelmet" -> { holder.armor[3] = args[0] != null ? ((ItemStack) args[0]).clone() : null; yield null; }
                        case "setItemInOffHand" -> {
                            ItemStack it = (ItemStack) args[0];
                            holder.offhand = it != null ? it.clone() : null;
                            yield null;
                        }
                        case "getItemInOffHand" -> holder.offhand != null ? holder.offhand.clone() : ItemStack.of(Material.AIR);
                        default -> null;
                    };
                }
        );

        holder.player = (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    return switch (name) {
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
                        case "getAttribute" -> {
                            Attribute attr = (Attribute) args[0];
                            if (attr == Attribute.ATTACK_SPEED) {
                                yield (AttributeInstance) Proxy.newProxyInstance(
                                        AttributeInstance.class.getClassLoader(),
                                        new Class<?>[]{AttributeInstance.class},
                                        (ap, am, aargs) -> switch (am.getName()) {
                                            case "getBaseValue", "getValue" -> holder.attackSpeed;
                                            case "setBaseValue" -> { holder.attackSpeed = ((Number) aargs[0]).doubleValue(); yield null; }
                                            default -> null;
                                        });
                            }
                            yield createMockAttributeInstance(attr);
                        }
                        case "getLocation" -> new Location(null, 0, 100, 0);
                        case "teleport" -> true;
                        case "getActivePotionEffects" -> Collections.emptyList();
                        case "getMaximumAir" -> 300;
                        case "removePotionEffect" -> null;
                        case "sendMessage", "sendActionBar", "playSound", "showTitle" -> null;
                        case "setMaximumNoDamageTicks" -> { holder.maxNoDamageTicks = (Integer) args[0]; yield null; }
                        case "setNoDamageTicks" -> { holder.noDamageTicks = (Integer) args[0]; yield null; }
                        case "setFallDistance", "setFireTicks",
                                "setFreezeTicks", "setArrowsInBody", "setAbsorptionAmount", "setExp", "setLevel", "setVelocity",
                                "setRemainingAir", "setLastDamage", "setGliding", "setCooldown" -> null;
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

        return holder;
    }

    private static AttributeInstance createMockAttributeInstance(Attribute attr) {
        return (AttributeInstance) Proxy.newProxyInstance(
                AttributeInstance.class.getClassLoader(),
                new Class<?>[]{AttributeInstance.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getBaseValue", "getValue" -> (attr == Attribute.MAX_HEALTH) ? 20.0 : 4.0;
                    case "setBaseValue" -> null;
                    default -> null;
                }
        );
    }

    private static Plugin createMockPlugin(File dataFolder) {
        return (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getLogger" -> LOG;
                    case "isEnabled" -> true;
                    case "getName", "namespace" -> "meteus";
                    case "getDataFolder" -> dataFolder;
                    default -> null;
                }
        );
    }

    private static void saveSync(PlayerDataService service, PlayerStats stats) throws Exception {
        Method m = PlayerDataService.class.getDeclaredMethod("saveInternal", PlayerStats.class);
        m.setAccessible(true);
        m.invoke(service, stats);
    }

    private static PlayerStats loadSync(PlayerDataService service, UUID uuid, String name) throws Exception {
        Method m = PlayerDataService.class.getDeclaredMethod("loadFromDb", UUID.class);
        m.setAccessible(true);
        PlayerStats stats = (PlayerStats) m.invoke(service, uuid);
        stats.setName(name);
        return stats;
    }

    @SuppressWarnings("unchecked")
    private static Object2IntOpenHashMap<String> getActivePresetsMap(PlayerStats stats) throws Exception {
        Field f = PlayerStats.class.getDeclaredField("activePresets");
        f.setAccessible(true);
        return (Object2IntOpenHashMap<String>) f.get(stats);
    }

    // ------------------------------------------------------------------------
    // FOCUS 1: ACTIVE PRESET LIFECYCLE & DELETION
    // ------------------------------------------------------------------------

    /**
     * Requirement: Verify creating presets 0..5, marking preset 0 as active, deleting preset 0,
     * and asserting that getActivePresetIndex is cleared and getActiveCustomKit returns fallback safely.
     */
    @Test
    public void adversarial_Focus1_CreatePresets0To5_Mark0Active_Delete0_ClearedAndFallbackSafe() throws Exception {
        UUID uuid = UUID.randomUUID();
        PlayerStats stats = new PlayerStats(uuid);

        // 1. Create presets 0..5
        for (int i = 0; i < 6; i++) {
            CustomKitData kit = new CustomKitData("Preset #" + (i + 1));
            kit.setItem(0, ItemStack.of(Material.DIAMOND_SWORD, 1));
            kit.setItem(1, ItemStack.of(Material.GOLDEN_APPLE, i + 1));
            stats.setCustomKit("VANILLA", i, kit);
        }

        // Verify all 6 presets exist
        for (int i = 0; i < 6; i++) {
            assertNotNull(stats.getCustomKit("VANILLA", i), "Preset " + i + " must exist");
            assertEquals("Preset #" + (i + 1), stats.getCustomKit("VANILLA", i).getName());
        }

        // 2. Mark preset 0 as active
        stats.setActivePresetIndex("VANILLA", 0);
        assertEquals(0, stats.getActivePresetIndex("VANILLA"));
        CustomKitData activeBefore = stats.getActiveCustomKit("VANILLA");
        assertNotNull(activeBefore, "Active custom kit must not be null when preset 0 is active");
        assertEquals("Preset #1", activeBefore.getName());

        // Verify internal activePresets map has "VANILLA" -> 0
        Object2IntOpenHashMap<String> mapBefore = getActivePresetsMap(stats);
        assertNotNull(mapBefore);
        assertTrue(mapBefore.containsKey("VANILLA"), "activePresets map must contain key VANILLA");
        assertEquals(0, mapBefore.getInt("VANILLA"));

        // 3. Delete preset 0
        stats.deleteCustomKit("VANILLA", 0);

        // 4. Assert that preset 0 is deleted
        assertNull(stats.getCustomKit("VANILLA", 0), "Preset 0 must be deleted");

        // Assert that remaining presets 1..5 remain intact
        for (int i = 1; i < 6; i++) {
            assertNotNull(stats.getCustomKit("VANILLA", i), "Preset " + i + " must still exist");
        }

        // Assert that activePresets entry was cleared from map
        Object2IntOpenHashMap<String> mapAfter = getActivePresetsMap(stats);
        if (mapAfter != null) {
            assertFalse(mapAfter.containsKey("VANILLA"),
                    "Active preset key VANILLA must be removed from activePresets map upon deletion");
        }

        // Assert getActivePresetIndex returns fallback 0
        assertEquals(0, stats.getActivePresetIndex("VANILLA"));

        // Assert getActiveCustomKit returns null (safe fallback to default server kit)
        CustomKitData activeAfter = stats.getActiveCustomKit("VANILLA");
        assertNull(activeAfter,
                "getActiveCustomKit must return null so battle services fall back to default kit safely");
    }

    /**
     * Requirement: Verify deleting an inactive preset does NOT affect the currently active preset.
     */
    @Test
    public void adversarial_Focus1_DeleteInactivePreset_PreservesActivePreset() throws Exception {
        UUID uuid = UUID.randomUUID();
        PlayerStats stats = new PlayerStats(uuid);

        stats.setCustomKit("VANILLA", 0, new CustomKitData("Kit0"));
        stats.setCustomKit("VANILLA", 1, new CustomKitData("Kit1"));
        stats.setCustomKit("VANILLA", 2, new CustomKitData("Kit2"));

        // Mark preset 1 as active
        stats.setActivePresetIndex("VANILLA", 1);
        assertEquals(1, stats.getActivePresetIndex("VANILLA"));
        assertEquals("Kit1", stats.getActiveCustomKit("VANILLA").getName());

        // Delete inactive preset 0
        stats.deleteCustomKit("VANILLA", 0);

        // Active preset must STILL be preset 1
        assertEquals(1, stats.getActivePresetIndex("VANILLA"));
        assertNotNull(stats.getActiveCustomKit("VANILLA"));
        assertEquals("Kit1", stats.getActiveCustomKit("VANILLA").getName());

        // Delete inactive preset 2
        stats.deleteCustomKit("VANILLA", 2);
        assertEquals(1, stats.getActivePresetIndex("VANILLA"));
        assertEquals("Kit1", stats.getActiveCustomKit("VANILLA").getName());
    }

    /**
     * Requirement: Verify deleting active middle preset (e.g. preset 3) removes key from activePresets map.
     */
    @Test
    public void adversarial_Focus1_DeleteActiveMiddlePreset_ClearsActiveMap() throws Exception {
        UUID uuid = UUID.randomUUID();
        PlayerStats stats = new PlayerStats(uuid);

        for (int i = 0; i < 6; i++) {
            stats.setCustomKit("VANILLA", i, new CustomKitData("Preset #" + i));
        }

        stats.setActivePresetIndex("VANILLA", 3);
        assertEquals(3, stats.getActivePresetIndex("VANILLA"));
        assertEquals("Preset #3", stats.getActiveCustomKit("VANILLA").getName());

        // Delete active preset 3
        stats.deleteCustomKit("VANILLA", 3);

        assertNull(stats.getCustomKit("VANILLA", 3));
        Object2IntOpenHashMap<String> map = getActivePresetsMap(stats);
        if (map != null) {
            assertFalse(map.containsKey("VANILLA"), "activePresets must not contain VANILLA after preset 3 deleted");
        }
    }

    /**
     * Requirement: Verify SQLite database persistence of active preset lifecycle:
     * - Presets 0..5 saved with preset 0 active -> is_active = 1 for 0, 0 for others.
     * - Deleting preset 0 and saving -> preset 0 row removed, remaining rows have is_active = 0.
     * - Loading into fresh PlayerStats -> getActiveCustomKit returns null safely.
     */
    @Test
    public void adversarial_Focus1_SQLitePersistence_ActivePresetLifecycleRoundTrip() throws Exception {
        File tempDir = Files.createTempDirectory("challenger-m2-db").toFile();
        tempDir.deleteOnExit();
        File dbFile = new File(tempDir, "test_presets.db");

        Database db = new Database(LOG);
        db.init(dbFile.getAbsolutePath());
        Plugin mockPlugin = createMockPlugin(tempDir);
        PlayerDataService service = new PlayerDataService(db, mockPlugin);

        UUID uuid = UUID.randomUUID();
        PlayerStats stats = new PlayerStats(uuid);

        // 1. Create presets 0..5 and mark preset 0 as active
        for (int i = 0; i < 6; i++) {
            CustomKitData kit = new CustomKitData("PersistentPreset" + i);
            kit.setItem(0, ItemStack.of(Material.DIAMOND_SWORD, 1));
            kit.setItem(1, ItemStack.of(Material.ENDER_PEARL, 16));
            stats.setCustomKit("VANILLA", i, kit);
        }
        stats.setActivePresetIndex("VANILLA", 0);

        // Save to SQLite DB
        saveSync(service, stats);

        // Verify in SQLite directly: preset 0 is_active = 1, others is_active = 0
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT preset_index, is_active FROM player_custom_kits WHERE uuid = ? AND kit_id = 'VANILLA' ORDER BY preset_index ASC")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                int count = 0;
                while (rs.next()) {
                    int pIdx = rs.getInt("preset_index");
                    int active = rs.getInt("is_active");
                    assertEquals(count, pIdx);
                    if (pIdx == 0) {
                        assertEquals(1, active, "Preset 0 must be saved with is_active = 1");
                    } else {
                        assertEquals(0, active, "Preset " + pIdx + " must be saved with is_active = 0");
                    }
                    count++;
                }
                assertEquals(6, count, "All 6 presets must be in SQLite database");
            }
        }

        // 2. Delete preset 0 and save again
        stats.deleteCustomKit("VANILLA", 0);
        saveSync(service, stats);

        // Verify in SQLite directly: preset 0 row deleted, presets 1..5 all have is_active = 0
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT preset_index, is_active FROM player_custom_kits WHERE uuid = ? AND kit_id = 'VANILLA' ORDER BY preset_index ASC")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                int count = 0;
                while (rs.next()) {
                    int pIdx = rs.getInt("preset_index");
                    int active = rs.getInt("is_active");
                    assertTrue(pIdx >= 1 && pIdx <= 5, "Only presets 1..5 should remain in DB");
                    assertEquals(0, active, "Preset " + pIdx + " must have is_active = 0");
                    count++;
                }
                assertEquals(5, count, "Exactly 5 presets should remain in DB");
            }
        }

        // 3. Load from DB into a fresh PlayerStats instance
        PlayerStats loaded = loadSync(service, uuid, "Fighter");
        assertNotNull(loaded);
        assertNull(loaded.getCustomKit("VANILLA", 0), "Preset 0 must be null after DB reload");
        for (int i = 1; i <= 5; i++) {
            assertNotNull(loaded.getCustomKit("VANILLA", i), "Preset " + i + " must exist after DB reload");
            assertEquals("PersistentPreset" + i, loaded.getCustomKit("VANILLA", i).getName());
        }

        // Assert getActiveCustomKit returns null (safe fallback)
        assertNull(loaded.getActiveCustomKit("VANILLA"),
                "getActiveCustomKit must return null on freshly loaded stats with no active preset");

        db.close();
    }

    // ------------------------------------------------------------------------
    // FOCUS 2: SQLITE SCHEMA MIGRATION IDEMPOTENCY
    // ------------------------------------------------------------------------

    /**
     * Requirement: Verify executing 'ALTER TABLE player_custom_kits ADD COLUMN is_active INTEGER DEFAULT 0'
     * on an already-migrated database does not throw fatal exceptions.
     */
    @Test
    public void adversarial_Focus2_SchemaMigration_AlterTableDuplicateColumnDoesNotThrow() throws Exception {
        File tempDir = Files.createTempDirectory("challenger-m2-migration").toFile();
        tempDir.deleteOnExit();
        File dbFile = new File(tempDir, "migration_test.db");

        Database db = new Database(LOG);
        db.init(dbFile.getAbsolutePath());

        // 1. Raw SQLite verification: executing ADD COLUMN on existing column throws SQLException
        try (Connection conn = db.getConnection();
             Statement st = conn.createStatement()) {
            SQLException rawEx = assertThrows(SQLException.class, () -> {
                st.execute("ALTER TABLE player_custom_kits ADD COLUMN is_active INTEGER DEFAULT 0");
            }, "Raw SQLite should throw SQLException for duplicate column");
            assertTrue(rawEx.getMessage().toLowerCase().contains("duplicate column")
                            || rawEx.getMessage().toLowerCase().contains("is_active"),
                    "Expected duplicate column message, got: " + rawEx.getMessage());
        }

        // 2. Plugin Database.exec() verification: Database migration handler catches SQLException gracefully
        Method execMethod = Database.class.getDeclaredMethod("exec", Statement.class, String.class, boolean.class);
        execMethod.setAccessible(true);

        try (Connection conn = db.getConnection();
             Statement st = conn.createStatement()) {
            // required = false must catch duplicate column exception without throwing or crashing
            assertDoesNotThrow(() -> {
                execMethod.invoke(db, st, "ALTER TABLE player_custom_kits ADD COLUMN is_active INTEGER DEFAULT 0", false);
            }, "Database.exec(..., false) must swallow duplicate column exception idempotently");

            // Execute it 10 more times in a row to guarantee total idempotency
            for (int i = 0; i < 10; i++) {
                assertDoesNotThrow(() -> {
                    execMethod.invoke(db, st, "ALTER TABLE player_custom_kits ADD COLUMN is_active INTEGER DEFAULT 0", false);
                });
            }
        }

        db.close();
    }

    /**
     * Requirement: Verify repeated createTables() and database re-initialization on existing database is 100% idempotent.
     */
    @Test
    public void adversarial_Focus2_SchemaMigration_RepeatedDatabaseInitIdempotent() throws Exception {
        File tempDir = Files.createTempDirectory("challenger-m2-repeated").toFile();
        tempDir.deleteOnExit();
        File dbFile = new File(tempDir, "repeated_init.db");

        // Boot 1
        Database db1 = new Database(LOG);
        db1.init(dbFile.getAbsolutePath());

        // Insert a test record
        try (Connection conn = db1.getConnection();
             Statement st = conn.createStatement()) {
            st.executeUpdate("INSERT INTO player_custom_kits (uuid, kit_id, preset_index, name, data, is_active) " +
                    "VALUES ('00000000-0000-0000-0000-000000000001', 'VANILLA', 0, 'TestKit', 'data123', 1)");
        }
        db1.close();

        // Boot 2 (Re-opening existing database must migrate idempotently without errors)
        Database db2 = new Database(LOG);
        assertDoesNotThrow(() -> db2.init(dbFile.getAbsolutePath()), "Second database init must succeed");

        // Verify inserted data survived untouched
        try (Connection conn = db2.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT name, is_active FROM player_custom_kits WHERE uuid = '00000000-0000-0000-0000-000000000001'")) {
            assertTrue(rs.next(), "Record must exist after second boot");
            assertEquals("TestKit", rs.getString("name"));
            assertEquals(1, rs.getInt("is_active"));
        }

        // Reflectively call createTables() multiple times while running
        Method createTables = Database.class.getDeclaredMethod("createTables");
        createTables.setAccessible(true);
        for (int i = 0; i < 5; i++) {
            assertDoesNotThrow(() -> createTables.invoke(db2), "createTables must be safely callable repeatedly");
        }

        db2.close();
    }

    /**
     * Requirement: Verify legacy schema upgrade: database table created without 'is_active' column
     * is upgraded seamlessly and existing data is preserved.
     */
    @Test
    public void adversarial_Focus2_SchemaMigration_LegacySchemaUpgrade() throws Exception {
        File tempDir = Files.createTempDirectory("challenger-m2-legacy").toFile();
        tempDir.deleteOnExit();
        File dbFile = new File(tempDir, "legacy.db");

        // Step 1: Create a legacy database manually without 'is_active' column
        String jdbcUrl = "jdbc:sqlite:" + dbFile.getAbsolutePath();
        try (Connection rawConn = java.sql.DriverManager.getConnection(jdbcUrl);
             Statement st = rawConn.createStatement()) {
            st.execute("""
                CREATE TABLE player_custom_kits (
                    uuid TEXT,
                    kit_id TEXT,
                    preset_index INTEGER,
                    name TEXT,
                    data TEXT,
                    PRIMARY KEY (uuid, kit_id, preset_index)
                )
            """);
            st.execute("INSERT INTO player_custom_kits VALUES ('11111111-1111-1111-1111-111111111111', 'CRYSTAL', 0, 'LegacyCrystal', 'legacy-payload')");
        }

        // Step 2: Initialize plugin Database on this legacy file — triggers ALTER TABLE migration
        Database db = new Database(LOG);
        assertDoesNotThrow(() -> db.init(dbFile.getAbsolutePath()), "Database init on legacy DB must succeed");

        // Step 3: Verify 'is_active' column now exists and legacy row defaults to 0
        try (Connection conn = db.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT name, data, is_active FROM player_custom_kits WHERE uuid = '11111111-1111-1111-1111-111111111111'")) {
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "Legacy row must be present");
                assertEquals("LegacyCrystal", rs.getString("name"));
                assertEquals("legacy-payload", rs.getString("data"));
                assertEquals(0, rs.getInt("is_active"), "Legacy row must default to is_active = 0");
            }
        }

        db.close();
    }

    // ------------------------------------------------------------------------
    // FOCUS 3: IN-GAME COMBAT APPLICATION & FOOD POLICY SATURATION
    // ------------------------------------------------------------------------

    /**
     * Requirement: Verify CustomKitData.applyTo(player, kit) accurately sets armor in Bukkit slot order
     * ([0]=boots, [1]=leggings, [2]=chestplate, [3]=helmet), offhand, and 36 inventory slots.
     */
    @Test
    public void adversarial_Focus3_CombatApplication_ArmorBukkitOrderAnd36InventorySlots() {
        MockPlayerHolder holder = createMockPlayer();
        Kit vanilla = new Kit("VANILLA");

        // Construct CustomKitData with distinct items in every slot
        CustomKitData custom = new CustomKitData("FullCombatKit");

        // Armor in Bukkit slot order: 0=boots, 1=leggings, 2=chestplate, 3=helmet
        custom.setArmor(0, ItemStack.of(Material.NETHERITE_BOOTS, 1));
        custom.setArmor(1, ItemStack.of(Material.NETHERITE_LEGGINGS, 1));
        custom.setArmor(2, ItemStack.of(Material.NETHERITE_CHESTPLATE, 1));
        custom.setArmor(3, ItemStack.of(Material.NETHERITE_HELMET, 1));

        // Offhand
        custom.setOffHand(ItemStack.of(Material.TOTEM_OF_UNDYING, 1));

        // 36 Inventory slots
        List<Material> sampleMaterials = List.of(
                Material.NETHERITE_SWORD, Material.BOW, Material.GOLDEN_APPLE, Material.ENDER_PEARL,
                Material.COBBLESTONE, Material.WATER_BUCKET, Material.ARROW, Material.SHIELD,
                Material.COOKED_BEEF, Material.EXPERIENCE_BOTTLE, Material.OBSIDIAN, Material.ANVIL,
                Material.CROSSBOW, Material.FIREWORK_ROCKET, Material.POTION, Material.SPLASH_POTION
        );
        for (int i = 0; i < 36; i++) {
            Material m = sampleMaterials.get(i % sampleMaterials.size());
            custom.setItem(i, ItemStack.of(m, (i % 16) + 1));
        }

        // Apply to player
        custom.applyTo(holder.player, vanilla);

        // Verify armor slots match Bukkit convention exactly
        assertEquals(Material.NETHERITE_BOOTS, holder.inventory.getBoots().getType(), "Boots must be in slot 0");
        assertEquals(Material.NETHERITE_LEGGINGS, holder.inventory.getLeggings().getType(), "Leggings must be in slot 1");
        assertEquals(Material.NETHERITE_CHESTPLATE, holder.inventory.getChestplate().getType(), "Chestplate must be in slot 2");
        assertEquals(Material.NETHERITE_HELMET, holder.inventory.getHelmet().getType(), "Helmet must be in slot 3");

        // Verify raw armor array
        ItemStack[] rawArmor = holder.inventory.getArmorContents();
        assertEquals(4, rawArmor.length);
        assertEquals(Material.NETHERITE_BOOTS, rawArmor[0].getType());
        assertEquals(Material.NETHERITE_LEGGINGS, rawArmor[1].getType());
        assertEquals(Material.NETHERITE_CHESTPLATE, rawArmor[2].getType());
        assertEquals(Material.NETHERITE_HELMET, rawArmor[3].getType());

        // Verify offhand
        assertEquals(Material.TOTEM_OF_UNDYING, holder.inventory.getItemInOffHand().getType(), "Offhand must match");

        // Verify all 36 inventory slots
        for (int i = 0; i < 36; i++) {
            ItemStack applied = holder.inventory.getItem(i);
            assertNotNull(applied, "Slot " + i + " must not be null");
            assertEquals(custom.getItems()[i].getType(), applied.getType(), "Slot " + i + " material mismatch");
            assertEquals(custom.getItems()[i].getAmount(), applied.getAmount(), "Slot " + i + " amount mismatch");
        }

        // Verify slot isolation: modifying player inventory does not modify custom kit
        holder.inventory.setItem(0, ItemStack.of(Material.DIRT, 64));
        assertEquals(Material.NETHERITE_SWORD, custom.getItems()[0].getType(), "CustomKitData must remain unmodified");
    }

    /**
     * Requirement: Verify Hunger-Locked kit preserves 0f saturation via FoodPolicy rather than hardcoded 20f.
     */
    @Test
    public void adversarial_Focus3_FoodPolicy_HungerLockedKitSetsZeroSaturation() {
        MockPlayerHolder holder = createMockPlayer();
        holder.saturation = 20.0f; // Start with full saturation

        Kit hungerKit = new Kit("HUNGER_LOCKED_KIT");
        hungerKit.setHungerLocked(true);

        CustomKitData custom = new CustomKitData("TestKit");
        custom.applyTo(holder.player, hungerKit);

        assertEquals(20, holder.foodLevel, "Food level must be 20 (FULL)");
        assertEquals(0.0f, holder.saturation, 1e-4, "Saturation must be 0.0f for hunger-locked kit");
        assertEquals(0.0f, holder.exhaustion, 1e-4, "Exhaustion must be 0.0f for hunger-locked kit");
    }

    /**
     * Requirement: Verify Non-Hunger-Locked kit sets 20f saturation via FoodPolicy.
     */
    @Test
    public void adversarial_Focus3_FoodPolicy_NonHungerLockedKitSetsFullSaturation() {
        MockPlayerHolder holder = createMockPlayer();
        holder.saturation = 0.0f; // Start with 0 saturation

        Kit normalKit = new Kit("NORMAL_KIT");
        normalKit.setHungerLocked(false);

        CustomKitData custom = new CustomKitData("TestKit");
        custom.applyTo(holder.player, normalKit);

        assertEquals(20, holder.foodLevel, "Food level must be 20 (FULL)");
        assertEquals(20.0f, holder.saturation, 1e-4, "Saturation must be 20.0f for normal kit");
    }

    /**
     * Requirement: Verify PartyBattleService respects kit FoodPolicy saturation settings
     * rather than hardcoding 20f saturation.
     */
    @Test
    public void adversarial_Focus3_PartyBattleService_PreservesFoodPolicySaturation() throws Exception {
        File tempDir = Files.createTempDirectory("challenger-m2-party").toFile();
        tempDir.deleteOnExit();

        Database db = new Database(LOG);
        db.init(new File(tempDir, "party.db").getAbsolutePath());
        Plugin mockPlugin = createMockPlugin(tempDir);
        PlayerDataService service = new PlayerDataService(db, mockPlugin);

        PartyBattleService battleService = new PartyBattleService(
                mockPlugin, null, null, null, null, null, null, service
        );

        Method applyKitMethod = PartyBattleService.class.getDeclaredMethod("applyKit", Player.class, Kit.class);
        applyKitMethod.setAccessible(true);

        // Case 1: Hunger-locked kit with active custom kit
        MockPlayerHolder holder1 = createMockPlayer();
        holder1.saturation = 20.0f;
        Kit kit1 = new Kit("VANILLA");
        kit1.setHungerLocked(true);

        PlayerStats stats1 = service.get(holder1.uuid);
        CustomKitData custom1 = new CustomKitData("CustomHungerKit");
        stats1.setCustomKit("VANILLA", 0, custom1);
        stats1.setActivePresetIndex("VANILLA", 0);

        applyKitMethod.invoke(battleService, holder1.player, kit1);
        assertEquals(0.0f, holder1.saturation, 1e-4,
                "PartyBattleService must NOT hardcode 20f; hunger-locked kit with custom preset must have 0.0f saturation");

        // Case 2: Non-hunger-locked kit with active custom kit
        MockPlayerHolder holder2 = createMockPlayer();
        holder2.saturation = 0.0f;
        Kit kit2 = new Kit("CRYSTAL");
        kit2.setHungerLocked(false);

        PlayerStats stats2 = service.get(holder2.uuid);
        CustomKitData custom2 = new CustomKitData("CustomCrystalKit");
        stats2.setCustomKit("CRYSTAL", 0, custom2);
        stats2.setActivePresetIndex("CRYSTAL", 0);

        applyKitMethod.invoke(battleService, holder2.player, kit2);
        assertEquals(20.0f, holder2.saturation, 1e-4,
                "PartyBattleService must apply 20.0f saturation for non-hunger-locked kit with custom preset");

        // Case 3: Fallback (no custom kit) on hunger-locked kit
        MockPlayerHolder holder3 = createMockPlayer();
        holder3.saturation = 20.0f;
        Kit kit3 = new Kit("SWORD");
        kit3.setHungerLocked(true);

        applyKitMethod.invoke(battleService, holder3.player, kit3);
        assertEquals(0.0f, holder3.saturation, 1e-4,
                "PartyBattleService fallback on hunger-locked kit must have 0.0f saturation");

        db.close();
    }

    /**
     * Requirement: Verify FFAManager respects kit FoodPolicy saturation settings
     * rather than hardcoding 20f saturation.
     */
    @Test
    public void adversarial_Focus3_FFAManager_PreservesFoodPolicySaturation() throws Exception {
        File tempDir = Files.createTempDirectory("challenger-m2-ffa").toFile();
        tempDir.deleteOnExit();

        Database db = new Database(LOG);
        db.init(new File(tempDir, "ffa.db").getAbsolutePath());
        Plugin mockPlugin = createMockPlugin(tempDir);
        PlayerDataService service = new PlayerDataService(db, mockPlugin);
        KitRegistry kitRegistry = new KitRegistry(mockPlugin);

        FFAConfig config = new FFAConfig(new YamlConfiguration());
        DisplayService displays = new DisplayService(config);

        FFAManager ffa = new FFAManager(mockPlugin, config, kitRegistry, null, service, displays, null, null);

        Method prepareFighterMethod = FFAManager.class.getDeclaredMethod("prepareFighter",
                Player.class, Kit.class, com.meteus.game.DuelSettings.class);
        prepareFighterMethod.setAccessible(true);

        // Case 1: Hunger-locked kit with custom preset
        MockPlayerHolder holder1 = createMockPlayer();
        holder1.saturation = 20.0f;
        Kit kit1 = new Kit("VANILLA");
        kit1.setHungerLocked(true);

        PlayerStats stats1 = service.get(holder1.uuid);
        CustomKitData custom1 = new CustomKitData("FFAHungerKit");
        stats1.setCustomKit("VANILLA", 0, custom1);
        stats1.setActivePresetIndex("VANILLA", 0);

        prepareFighterMethod.invoke(ffa, holder1.player, kit1, com.meteus.game.DuelSettings.fromKit(kit1, 3));
        assertEquals(0.0f, holder1.saturation, 1e-4,
                "FFAManager must preserve 0.0f saturation for hunger-locked kit with custom preset");

        // Case 2: Non-hunger-locked kit with custom preset
        MockPlayerHolder holder2 = createMockPlayer();
        holder2.saturation = 0.0f;
        Kit kit2 = new Kit("CRYSTAL");
        kit2.setHungerLocked(false);

        PlayerStats stats2 = service.get(holder2.uuid);
        CustomKitData custom2 = new CustomKitData("FFACrystalKit");
        stats2.setCustomKit("CRYSTAL", 0, custom2);
        stats2.setActivePresetIndex("CRYSTAL", 0);

        prepareFighterMethod.invoke(ffa, holder2.player, kit2, com.meteus.game.DuelSettings.fromKit(kit2, 3));
        assertEquals(20.0f, holder2.saturation, 1e-4,
                "FFAManager must apply 20.0f saturation for non-hunger-locked kit with custom preset");

        // Case 3: Fallback on hunger-locked kit
        MockPlayerHolder holder3 = createMockPlayer();
        holder3.saturation = 20.0f;
        Kit kit3 = new Kit("AXE");
        kit3.setHungerLocked(true);

        prepareFighterMethod.invoke(ffa, holder3.player, kit3, com.meteus.game.DuelSettings.fromKit(kit3, 3));
        assertEquals(0.0f, holder3.saturation, 1e-4,
                "FFAManager fallback must preserve 0.0f saturation for hunger-locked kit");

        db.close();
    }

    @Test
    public void adversarial_Focus3_ComboAttributesApplied() {
        MockPlayerHolder holder = createMockPlayer();
        com.meteus.util.Players.applyComboAttributes(holder.player, new Kit("COMBO"));
        assertEquals(1024.0, holder.attackSpeed, 1e-6, "COMBO kit must set attack speed to 1024.0");
        assertEquals(0, holder.maxNoDamageTicks, "COMBO kit must zero maximumNoDamageTicks");
        assertEquals(0, holder.noDamageTicks, "COMBO kit must zero noDamageTicks");
    }
}
