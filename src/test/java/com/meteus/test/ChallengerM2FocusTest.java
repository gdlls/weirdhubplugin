package com.meteus.test;

import com.meteus.arena.BlockRollback;
import com.meteus.data.Database;
import com.meteus.npc.HubNpc;
import com.meteus.npc.NpcSkins;
import com.meteus.npc.NpcType;
import com.meteus.social.FriendService;
import com.meteus.social.SocialConfig;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================================
 * Milestone M2 Challenger 2 Focused Adversarial Test Suite
 * ============================================================================
 * Empirically challenges:
 * 1. Feature 9: HubNpc direct entity caching fast-path, handle invalidation
 *    when entity is killed/removed or world is uninitialized.
 * 2. Feature 7: ArenaService chunk bitwise coordinate pre-filtering arithmetic,
 *    BlockRollback reverse LIFO restoration, and physics=false behavior.
 * 3. Feature 6: FriendService thread-safe concurrent block/unblock stress and
 *    zero-allocation lazy map reads.
 * ============================================================================
 */
public class ChallengerM2FocusTest {

    private static final Logger LOG = Logger.getLogger("ChallengerM2Focus");

    public static void main(String[] args) throws Exception {
        VanillaKitEditorTest.setupGlobalServer();
        System.out.println("==================================================================");
        System.out.println("Starting Milestone M2 Challenger 2 Focused Adversarial Suite...");
        System.out.println("Target: Features 9, 7, 6");
        System.out.println("==================================================================");

        List<String> failedTests = new ArrayList<>();
        int passed = 0;

        Method[] methods = ChallengerM2FocusTest.class.getDeclaredMethods();
        List<Method> tests = new ArrayList<>();
        for (Method m : methods) {
            if (m.getName().startsWith("adversarial_")) {
                tests.add(m);
            }
        }
        tests.sort(Comparator.comparing(Method::getName));

        ChallengerM2FocusTest instance = new ChallengerM2FocusTest();

        for (Method t : tests) {
            System.out.printf("Running %s...%n", t.getName());
            try {
                t.invoke(instance);
                passed++;
                System.out.printf("  [PASS] %s%n", t.getName());
            } catch (Throwable err) {
                Throwable cause = err.getCause() != null ? err.getCause() : err;
                System.err.printf("  [FAIL] %s: %s%n", t.getName(), cause.getMessage());
                cause.printStackTrace(System.err);
                failedTests.add(t.getName() + " -> " + cause.getMessage());
            }
        }

        System.out.println("==================================================================");
        System.out.printf("Challenger M2 Focus Results: %d PASSED, %d FAILED (Total: %d)%n",
                passed, failedTests.size(), tests.size());
        System.out.println("==================================================================");

        if (!failedTests.isEmpty()) {
            System.err.println("Failures:");
            for (String f : failedTests) {
                System.err.println(" - " + f);
            }
            System.exit(1);
        }
    }

    // ========================================================================
    // 1. FEATURE 9: HubNpc Direct Entity Caching & Invalidation
    // ========================================================================

    private static class MockEntityHolder {
        final UUID uuid = UUID.randomUUID();
        final AtomicBoolean valid = new AtomicBoolean(true);
        final Class<?> type;
        final Entity entity;

        MockEntityHolder(Class<?> type) {
            this.type = type;
            Set<Class<?>> ifaces = new LinkedHashSet<>();
            if (type != null) ifaces.add(type);
            ifaces.add(Entity.class);
            ifaces.add(TextDisplay.class);
            ifaces.add(Interaction.class);
            ifaces.add(ArmorStand.class);
            this.entity = (Entity) Proxy.newProxyInstance(
                    Entity.class.getClassLoader(),
                    ifaces.toArray(new Class<?>[0]),
                    (proxy, method, args) -> {
                        String name = method.getName();
                        switch (name) {
                            case "getUniqueId":
                                return uuid;
                            case "isValid":
                                return valid.get();
                            case "remove":
                                valid.set(false);
                                return null;
                            case "getPersistentDataContainer":
                                return createMockPDC();
                            case "text":
                            case "setTransformation":
                            case "setBackgroundColor":
                            case "setShadowed":
                            case "setBillboard":
                            case "setPersistent":
                            case "setInteractionWidth":
                            case "setInteractionHeight":
                            case "setResponsive":
                            case "setInvisible":
                            case "setBasePlate":
                            case "setArms":
                            case "setGravity":
                            case "setInvulnerable":
                            case "setSilent":
                            case "setCollidable":
                            case "setCanPickupItems":
                            case "setVisibleByDefault":
                            case "setProfile":
                            case "setAI":
                            case "setImmovable":
                            case "setDescription":
                            case "setCustomNameVisible":
                                return null;
                            case "getEquipment":
                                return null;
                            case "equals":
                                return proxy == args[0];
                            case "hashCode":
                                return uuid.hashCode();
                            default:
                                return null;
                        }
                    }
            );
        }
    }

    private static PersistentDataContainer createMockPDC() {
        return (PersistentDataContainer) Proxy.newProxyInstance(
                PersistentDataContainer.class.getClassLoader(),
                new Class<?>[]{PersistentDataContainer.class},
                (proxy, method, args) -> null
        );
    }

    private static Plugin createMockPlugin() {
        File dataFolder = new File("build/tmp/test_plugin_data");
        dataFolder.mkdirs();
        return (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("getName".equals(name) || "namespace".equals(name)) return "meteus";
                    if ("getLogger".equals(name)) return LOG;
                    if ("isEnabled".equals(name)) return true;
                    if ("getDataFolder".equals(name)) return dataFolder;
                    if ("equals".equals(name)) return proxy == args[0];
                    if ("hashCode".equals(name)) return 1337;
                    return null;
                }
        );
    }

    private static class MockNpcWorld {
        final Map<UUID, MockEntityHolder> entities = new ConcurrentHashMap<>();
        final AtomicInteger getEntityCallCount = new AtomicInteger(0);
        final AtomicInteger spawnCallCount = new AtomicInteger(0);
        final World world;

        MockNpcWorld() {
            this.world = (World) Proxy.newProxyInstance(
                    World.class.getClassLoader(),
                    new Class<?>[]{World.class},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if ("getEntity".equals(name)) {
                            getEntityCallCount.incrementAndGet();
                            UUID uid = (UUID) args[0];
                            MockEntityHolder holder = entities.get(uid);
                            return holder != null ? holder.entity : null;
                        }
                        if ("spawn".equals(name)) {
                            spawnCallCount.incrementAndGet();
                            Class<?> clazz = (Class<?>) args[1];
                            MockEntityHolder holder = new MockEntityHolder(clazz);
                            entities.put(holder.uuid, holder);
                            if (args.length >= 3 && args[2] instanceof Consumer c) {
                                c.accept(holder.entity);
                            }
                            return holder.entity;
                        }
                        if ("isChunkLoaded".equals(name)) {
                            return true;
                        }
                        if ("getPlayers".equals(name)) {
                            return Collections.emptyList();
                        }
                        if ("equals".equals(name)) return proxy == args[0];
                        if ("hashCode".equals(name)) return 42;
                        return null;
                    }
            );
        }
    }

    public void adversarial_Feature9_HubNpcDirectCacheFastPathBypassesWorldGetEntity() {
        Plugin plugin = createMockPlugin();
        MockNpcWorld mockWorld = new MockNpcWorld();
        Location loc = new Location(mockWorld.world, 10, 64, 10);
        NpcSkins skins = new NpcSkins(plugin);

        HubNpc npc = new HubNpc(plugin, skins, "npc_fastpath", NpcType.DUEL, loc);
        assertFalse(npc.isSpawned(), "Npc should not be spawned initially");

        npc.spawn();
        assertTrue(npc.isSpawned(), "Npc should be spawned after spawn()");

        // Reset query counter after spawn
        mockWorld.getEntityCallCount.set(0);

        // Perform 10,000 queries to isSpawned()
        int iterations = 10_000;
        for (int i = 0; i < iterations; i++) {
            assertTrue(npc.isSpawned());
        }

        // Fast-path verification: MUST NOT poll world.getEntity() when handles are valid!
        assertEquals(0, mockWorld.getEntityCallCount.get(),
                "Direct entity caching fast-path must perform 0 world.getEntity() calls during steady state");
    }

    public void adversarial_Feature9_HubNpcEntityKilledOrRemovedInvalidation() {
        Plugin plugin = createMockPlugin();
        MockNpcWorld mockWorld = new MockNpcWorld();
        Location loc = new Location(mockWorld.world, 10, 64, 10);
        NpcSkins skins = new NpcSkins(plugin);

        HubNpc npc = new HubNpc(plugin, skins, "npc_invalidation", NpcType.DUEL, loc);
        npc.spawn();
        assertTrue(npc.isSpawned());

        UUID titleUuid = npc.titleDisplayUuid();
        UUID countUuid = npc.countDisplayUuid();
        UUID interUuid = npc.interactionUuid();

        assertNotNull(titleUuid);
        assertNotNull(countUuid);
        assertNotNull(interUuid);

        MockEntityHolder titleHolder = mockWorld.entities.get(titleUuid);
        MockEntityHolder countHolder = mockWorld.entities.get(countUuid);
        MockEntityHolder interHolder = mockWorld.entities.get(interUuid);

        assertNotNull(titleHolder);
        assertNotNull(countHolder);
        assertNotNull(interHolder);

        // Case 1: Kill Title Display -> isSpawned() must return false immediately
        titleHolder.valid.set(false);
        assertFalse(npc.isSpawned(), "Npc must detect dead TitleDisplay and report unspawned");

        // Restore title, kill count display -> must report unspawned
        titleHolder.valid.set(true);
        countHolder.valid.set(false);
        assertFalse(npc.isSpawned(), "Npc must detect dead CountDisplay and report unspawned");

        // Restore count, kill interaction -> must report unspawned
        countHolder.valid.set(true);
        interHolder.valid.set(false);
        assertFalse(npc.isSpawned(), "Npc must detect dead Interaction and report unspawned");

        // Case 2: updateHologram self-healing when count display is invalidated
        countHolder.valid.set(false);
        int spawnsBefore = mockWorld.spawnCallCount.get();

        // Calling updateHologram must detect null/invalid countDisplay and trigger spawn()
        npc.updateHologram(42);
        assertTrue(mockWorld.spawnCallCount.get() > spawnsBefore,
                "updateHologram must auto-respawn entities when count display handle is invalid");
        assertTrue(npc.isSpawned(), "Npc must be fully spawned after self-healing");
    }

    public void adversarial_Feature9_HubNpcUninitializedOrNullWorldNullSafety() {
        Plugin plugin = createMockPlugin();
        NpcSkins skins = new NpcSkins(plugin);

        // 1. null Location
        HubNpc nullLocNpc = new HubNpc(plugin, skins, "null_loc", NpcType.DUEL, null);
        assertFalse(nullLocNpc.isSpawned());
        nullLocNpc.spawn();
        assertFalse(nullLocNpc.isSpawned());
        nullLocNpc.updateHologram(10);
        nullLocNpc.despawn();
        nullLocNpc.setFallbackVisible(true);
        nullLocNpc.setFallbackVisible(false);
        nullLocNpc.handleClick(null, null);

        // 2. Location with null World
        Location nullWorldLoc = new Location(null, 10, 64, 10);
        HubNpc nullWorldNpc = new HubNpc(plugin, skins, "null_world", NpcType.DUEL, nullWorldLoc);
        assertFalse(nullWorldNpc.isSpawned());
        nullWorldNpc.spawn();
        assertFalse(nullWorldNpc.isSpawned());
        nullWorldNpc.updateHologram(5);
        nullWorldNpc.despawn();
        nullWorldNpc.setFallbackVisible(true);
        nullWorldNpc.setFallbackVisible(false);
        nullWorldNpc.handleClick(null, null);
    }

    // ========================================================================
    // 2. FEATURE 7: ArenaService & BlockRollback Invariants
    // ========================================================================

    public void adversarial_Feature7_ArenaServiceChunkBitwiseCoordinateInvariant() {
        // ArenaService lines 327-337:
        // int baseChunkX = chunkCoords[0] << 4;
        // int baseChunkZ = chunkCoords[1] << 4;
        // int wx = baseChunkX | lx;
        // int wz = baseChunkZ | lz;
        //
        // Must prove (baseChunkX | lx) == (baseChunkX + lx) for all integer chunk coordinates
        // and local coordinates 0 <= lx, lz <= 15 without sign or bit corruption.

        int[] sampleChunks = {
                Integer.MIN_VALUE >> 4,
                -2_000_000, -100_000, -16, -2, -1, 0, 1, 2, 16, 100_000, 2_000_000,
                Integer.MAX_VALUE >> 4
        };

        for (int chunk : sampleChunks) {
            int base = chunk << 4;
            // Verify lower 4 bits are strictly 0
            assertEquals(0, base & 0xF, "Chunk shift must leave lower 4 bits as 0");

            for (int l = 0; l < 16; l++) {
                int bitwise = base | l;
                int arithmetic = base + l;
                assertEquals(arithmetic, bitwise, "Bitwise OR must strictly match arithmetic addition for chunk " + chunk + " offset " + l);

                // Check inverse chunk coordinate recovery
                int recoveredChunk = bitwise >> 4;
                assertEquals(chunk, recoveredChunk, "Arithmetic right shift must recover identical chunk coordinate");
                int recoveredLocal = bitwise & 15;
                assertEquals(l, recoveredLocal, "Bitwise AND 15 must recover local coordinate");
            }
        }
    }

    public void adversarial_Feature7_BlockRollbackReverseLifoAndPhysicsFalse() {
        BlockRollback rollback = new BlockRollback();

        int blockCount = 10;
        int[][] coords = new int[blockCount][3];
        BlockData[] originalDatas = new BlockData[blockCount];

        for (int i = 0; i < blockCount; i++) {
            coords[i] = new int[]{i * 10 - 50, 64 + i, -i * 15};
            final int idx = i;
            originalDatas[i] = createMockBlockData(Material.values()[idx + 10]);
            rollback.record(coords[i][0], coords[i][1], coords[i][2], originalDatas[i]);
        }

        assertEquals(blockCount, rollback.size());

        // Duplicate record with DIFFERENT data to block #3: must preserve original data
        BlockData fakeData = createMockBlockData(Material.DIAMOND_BLOCK);
        rollback.record(coords[3][0], coords[3][1], coords[3][2], fakeData);
        assertEquals(blockCount, rollback.size(), "Duplicate record must not increase size");

        // Track restoration calls
        List<int[]> restoredPositions = new ArrayList<>();
        List<BlockData> restoredDatas = new ArrayList<>();
        List<Boolean> restoredPhysics = new ArrayList<>();

        World mockWorld = (World) Proxy.newProxyInstance(
                World.class.getClassLoader(),
                new Class<?>[]{World.class},
                (proxy, method, args) -> {
                    if ("getBlockAt".equals(method.getName())) {
                        int x = (Integer) args[0];
                        int y = (Integer) args[1];
                        int z = (Integer) args[2];
                        return (Block) Proxy.newProxyInstance(
                                Block.class.getClassLoader(),
                                new Class<?>[]{Block.class},
                                (bProxy, bMethod, bArgs) -> {
                                    if ("setBlockData".equals(bMethod.getName())) {
                                        restoredPositions.add(new int[]{x, y, z});
                                        restoredDatas.add((BlockData) bArgs[0]);
                                        restoredPhysics.add((Boolean) bArgs[1]);
                                        return null;
                                    }
                                    return null;
                                }
                        );
                    }
                    return null;
                }
        );

        AtomicBoolean completed = new AtomicBoolean(false);
        rollback.restore(null, mockWorld, () -> completed.set(true));

        assertTrue(completed.get(), "Rollback completion callback must be invoked");
        assertTrue(rollback.isEmpty(), "Rollback must be cleared after restore");
        assertEquals(blockCount, restoredPositions.size());

        // Verify:
        // 1. applyPhysics is strictly FALSE for every single restore call
        for (int i = 0; i < blockCount; i++) {
            assertFalse(restoredPhysics.get(i), "BlockRollback MUST use physics=false at index " + i);
        }

        // 2. Restoration order is reverse LIFO: block (blockCount - 1) first down to 0
        for (int i = 0; i < blockCount; i++) {
            int originalIdx = blockCount - 1 - i;
            int[] pos = restoredPositions.get(i);
            assertEquals(coords[originalIdx][0], pos[0], "X position mismatch at restore step " + i);
            assertEquals(coords[originalIdx][1], pos[1], "Y position mismatch at restore step " + i);
            assertEquals(coords[originalIdx][2], pos[2], "Z position mismatch at restore step " + i);
            assertSame(originalDatas[originalIdx], restoredDatas.get(i),
                    "Data identity mismatch at restore step " + i);
        }
    }

    public void adversarial_Feature7_BlockRollbackExtremeCoordinatePackingSweep() {
        int[][] extremeCoords = {
                {0, 0, 0},
                {1, 1, 1},
                {-1, -1, -1},
                {-33554432, -2048, -33554432},
                {33554431, 2047, 33554431},
                {-30000000, -64, 30000000},
                {30000000, 319, -30000000},
                {-16, 64, -16},
                {15, 64, 15}
        };

        for (int[] c : extremeCoords) {
            BlockRollback rb = new BlockRollback();
            BlockData data = createMockBlockData(Material.STONE);
            rb.record(c[0], c[1], c[2], data);

            AtomicBoolean matched = new AtomicBoolean(false);
            World mockWorld = (World) Proxy.newProxyInstance(
                    World.class.getClassLoader(),
                    new Class<?>[]{World.class},
                    (proxy, method, args) -> {
                        if ("getBlockAt".equals(method.getName())) {
                            int x = (Integer) args[0];
                            int y = (Integer) args[1];
                            int z = (Integer) args[2];
                            assertEquals(c[0], x, "X decoded mismatch for " + Arrays.toString(c));
                            assertEquals(c[1], y, "Y decoded mismatch for " + Arrays.toString(c));
                            assertEquals(c[2], z, "Z decoded mismatch for " + Arrays.toString(c));
                            matched.set(true);
                            return (Block) Proxy.newProxyInstance(
                                    Block.class.getClassLoader(),
                                    new Class<?>[]{Block.class},
                                    (bp, bm, ba) -> null
                            );
                        }
                        return null;
                    }
            );

            rb.restore(null, mockWorld, null);
            assertTrue(matched.get(), "Restore must touch the coordinates: " + Arrays.toString(c));
        }
    }

    // ========================================================================
    // 3. FEATURE 6: FriendService Zero-Allocation & Concurrency
    // ========================================================================

    @SuppressWarnings("unchecked")
    private static Map<UUID, Map<UUID, Object>> getInternalBlocksMap(FriendService service) throws Exception {
        Field f = FriendService.class.getDeclaredField("blocks");
        f.setAccessible(true);
        return (Map<UUID, Map<UUID, Object>>) f.get(service);
    }

    private static Player createMockPlayer(UUID uuid, String name) {
        return (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> {
                    String mName = method.getName();
                    if ("getUniqueId".equals(mName)) return uuid;
                    if ("getName".equals(mName)) return name;
                    if ("isOnline".equals(mName)) return true;
                    if ("equals".equals(mName)) {
                        return (args[0] instanceof Player p) && uuid.equals(p.getUniqueId());
                    }
                    if ("hashCode".equals(mName)) return uuid.hashCode();
                    return null;
                }
        );
    }

    public void adversarial_Feature6_FriendServiceZeroAllocationGuaranteedForCleanUsers() throws Exception {
        File tempDir = Files.createTempDirectory("friend_clean_db").toFile();
        Database db = new Database(LOG);
        db.init(new File(tempDir, "stats.db").getAbsolutePath());

        SocialConfig config = new SocialConfig(new YamlConfiguration());
        FriendService friendService = new FriendService(db, config);

        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        Player playerA = createMockPlayer(userA, "Alice");
        Player playerB = createMockPlayer(userB, "Bob");

        friendService.load(userA, "Alice");
        friendService.load(userB, "Bob");

        Map<UUID, Map<UUID, Object>> internalBlocks = getInternalBlocksMap(friendService);

        // Initial check: blocks map must NOT have entries for Alice or Bob
        assertFalse(internalBlocks.containsKey(userA), "User without blocks must NOT have entry in blocks map");
        assertFalse(internalBlocks.containsKey(userB), "User without blocks must NOT have entry in blocks map");
        assertEquals(0, internalBlocks.size());

        // Perform repeated queries: hasBlocked, isBlockedEither, blocksOf, blocksOfRaw
        for (int i = 0; i < 1000; i++) {
            assertFalse(friendService.hasBlocked(userA, userB));
            assertFalse(friendService.hasBlocked(userB, userA));
            assertFalse(friendService.isBlockedEither(userA, userB));
            assertNull(friendService.blocksOfRaw(userA));
            assertNull(friendService.blocksOfRaw(userB));
            assertEquals(0, friendService.blocksOf(userA).size());
            assertEquals(0, friendService.blocksOf(userB).size());
        }

        // Verification: ZERO maps allocated into internalBlocks
        assertEquals(0, internalBlocks.size(), "Reading blocks of unblocked users must maintain ZERO allocation in blocks map");
        assertFalse(friendService.hasActiveBlocks());
        assertEquals(0, friendService.totalBlockedRelations());
        assertEquals(0, friendService.activeBlockers().size());
    }

    public void adversarial_Feature6_FriendServiceSinglePlayerConcurrentBlockUnblockRace() throws Exception {
        File tempDir = Files.createTempDirectory("friend_race_db").toFile();
        Database db = new Database(LOG);
        db.init(new File(tempDir, "stats.db").getAbsolutePath());

        SocialConfig config = new SocialConfig(new YamlConfiguration());
        FriendService friendService = new FriendService(db, config);

        UUID ownerId = UUID.randomUUID();
        Player ownerPlayer = createMockPlayer(ownerId, "Owner");
        friendService.load(ownerId, "Owner");

        int targetCount = 10;
        List<Player> targets = new ArrayList<>();
        for (int i = 0; i < targetCount; i++) {
            UUID tid = UUID.randomUUID();
            targets.add(createMockPlayer(tid, "Target_" + i));
            friendService.load(tid, "Target_" + i);
        }

        int threads = 12;
        int operations = 2000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);
        AtomicInteger activeCounterViolations = new AtomicInteger(0);

        for (int t = 0; t < threads; t++) {
            final int seed = t;
            pool.submit(() -> {
                try {
                    Random rand = new Random(seed * 777L);
                    for (int i = 0; i < operations; i++) {
                        Player target = targets.get(rand.nextInt(targetCount));
                        if (rand.nextBoolean()) {
                            friendService.block(ownerPlayer, target.getName());
                        } else {
                            friendService.unblock(ownerPlayer, target.getName());
                        }
                        if (friendService.totalBlockedRelations() < 0) {
                            activeCounterViolations.incrementAndGet();
                        }
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(15, TimeUnit.SECONDS));
        pool.shutdown();

        assertEquals(0, activeCounterViolations.get(), "activeBlockCount must never be negative");

        // Unblock all targets deterministically
        for (Player target : targets) {
            friendService.unblock(ownerPlayer, target.getName());
        }

        assertEquals(0, friendService.totalBlockedRelations(), "After unblocking all, totalBlockedRelations must be 0");
        assertFalse(friendService.hasActiveBlocks(), "After unblocking all, hasActiveBlocks must be false");

        // Verify empty map was cleaned up
        Map<UUID, Map<UUID, Object>> internalBlocks = getInternalBlocksMap(friendService);
        assertFalse(internalBlocks.containsKey(ownerId),
                "Empty sub-map must be cleaned up from blocks map to prevent memory leak");
    }

    private static BlockData createMockBlockData(Material mat) {
        return (BlockData) Proxy.newProxyInstance(
                BlockData.class.getClassLoader(),
                new Class<?>[]{BlockData.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("getMaterial".equals(name)) return mat;
                    if ("getAsString".equals(name)) return mat.name().toLowerCase();
                    if ("equals".equals(name)) {
                        return (args[0] instanceof BlockData bd) && bd.getMaterial() == mat;
                    }
                    if ("hashCode".equals(name)) return mat.hashCode();
                    return null;
                }
        );
    }
}
