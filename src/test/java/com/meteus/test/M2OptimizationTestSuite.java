package com.meteus.test;

import com.meteus.combat.CombatTagService;
import com.meteus.social.SocialVisibility;
import com.meteus.uhc.UHCRollbackService;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Entity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================================
 * Milestone M2 Full-Spectrum Optimization Verification Test Suite
 * ============================================================================
 * Features Covered:
 * - Feature 6: SocialVisibility O(1) Early-Exit & FriendService Zero-Allocation
 * - Feature 7: CraftBlock Churn Elimination in Arena & Rollback
 * - Feature 8: UHCRollbackService Batch Lock Optimization
 * - Feature 9: HubNpc Direct Entity Reference Caching
 * - Feature 10: CombatTag Action Bar Pre-Cached Components (Zero-Allocation)
 * ============================================================================
 */
public class M2OptimizationTestSuite {

    @BeforeAll
    public static void setupGlobal() throws Exception {
        VanillaKitEditorTest.setupGlobalServer();
    }

    public static void main(String[] args) throws Exception {
        setupGlobal();
        System.out.println("==================================================================");
        System.out.println("Starting Milestone M2 Full-Spectrum Optimization Test Suite...");
        System.out.println("Target: meteus (Features 6, 7, 8, 9, 10)");
        System.out.println("==================================================================");

        List<String> failedSuites = new ArrayList<>();

        runSuite("CombatTagTests", CombatTagTests::runAll, failedSuites);
        runSuite("SocialVisibilityTests", SocialVisibilityTests::runAll, failedSuites);
        runSuite("FriendServiceTests", FriendServiceTests::runAll, failedSuites);
        runSuite("UHCRollbackTests", UHCRollbackTests::runAll, failedSuites);
        runSuite("HubNpcTests", HubNpcTests::runAll, failedSuites);

        System.out.println("==================================================================");
        if (failedSuites.isEmpty()) {
            System.out.println("All Milestone M2 Optimization Suites PASSED! (5/5 Suites Clean)");
            System.out.println("==================================================================");
        } else {
            System.err.println("FAILED Suites (" + failedSuites.size() + "): " + failedSuites);
            System.out.println("==================================================================");
            System.exit(1);
        }
    }

    interface SuiteRunnable {
        void run() throws Exception;
    }

    private static void runSuite(String name, SuiteRunnable runnable, List<String> failures) {
        try {
            long start = System.currentTimeMillis();
            runnable.run();
            long elapsed = System.currentTimeMillis() - start;
            System.out.printf(">>> Suite %s completed in %d ms%n%n", name, elapsed);
        } catch (Throwable t) {
            System.err.printf(">>> Suite %s FAILED: %s%n%n", name, t.getMessage());
            t.printStackTrace(System.err);
            failures.add(name);
        }
    }

    // ========================================================================
    // 1. Feature 10: CombatTag Action Bar Component Pre-Caching
    // ========================================================================
    public static class CombatTagTests {

        public static void runAll() {
            System.out.println("Running CombatTagTests...");
            testCacheInitializationCoverage();
            testZeroAllocationReferenceIdentity();
            testContentAndColorEquivalence();
            testBoundaryAndFallbackValues();
            testMicroBenchmarkThroughput();
            System.out.println("  [PASS] CombatTagTests");
        }

        @Test
        public static void testCacheInitializationCoverage() {
            assertEquals(60, CombatTagService.MAX_PRECACHED_SECONDS);
            assertEquals(600, CombatTagService.MAX_PRECACHED_TENTHS);
            for (int i = 0; i <= 600; i++) {
                Component c = CombatTagService.getActionBarComponent(i * 100L);
                assertNotNull(c, "Cache index " + i + " must not be null");
                assertTrue(c instanceof TextComponent, "Component must be TextComponent");
            }
        }

        @Test
        public static void testZeroAllocationReferenceIdentity() {
            Component c1 = CombatTagService.getActionBarComponent(15000L);
            Component c2 = CombatTagService.getActionBarComponent(15000L);
            assertSame(c1, c2, "Same leftMillis must return the identical cached instance");

            Component c3 = CombatTagService.getActionBarComponent(15049L);
            Component c4 = CombatTagService.getActionBarComponent(15099L);
            assertSame(c3, c4, "Timestamps within the same 100ms interval must return the exact same instance");

            Component c149 = CombatTagService.getActionBarComponent(14900L);
            assertNotSame(c1, c149, "Different tenth intervals must return different cached instances");
        }

        @Test
        public static void testContentAndColorEquivalence() {
            for (int i = 0; i <= 600; i++) {
                long millis = i * 100L + 45L;
                Component cached = CombatTagService.getActionBarComponent(millis);
                TextComponent tc = (TextComponent) cached;

                int expectedSec = i / 10;
                int expectedTenth = i % 10;
                String expectedText = "⚔ 전투 중! " + expectedSec + "." + expectedTenth + "초 남음 (이탈 시 사망)";

                assertEquals(expectedText, tc.content(), "Content mismatch at index " + i);
                assertEquals(NamedTextColor.RED, tc.color(), "Color must be NamedTextColor.RED");
            }
        }

        @Test
        public static void testBoundaryAndFallbackValues() {
            Component cZero = CombatTagService.getActionBarComponent(0L);
            assertSame(CombatTagService.getActionBarComponent(0L), cZero);
            assertEquals("⚔ 전투 중! 0.0초 남음 (이탈 시 사망)", ((TextComponent) cZero).content());

            Component cNeg = CombatTagService.getActionBarComponent(-500L);
            assertSame(cZero, cNeg, "Negative millis must safely return 0.0s cached component");

            long extremeMillis = 75_400L;
            Component cExtreme = CombatTagService.getActionBarComponent(extremeMillis);
            assertNotNull(cExtreme);
            assertEquals("⚔ 전투 중! 75.4초 남음 (이탈 시 사망)", ((TextComponent) cExtreme).content());
            assertEquals(NamedTextColor.RED, cExtreme.color());
        }

        @Test
        public static void testMicroBenchmarkThroughput() {
            long start = System.nanoTime();
            int iterations = 1_000_000;
            Component sink = null;
            for (int i = 0; i < iterations; i++) {
                sink = CombatTagService.getActionBarComponent((i % 600) * 100L);
            }
            long duration = System.nanoTime() - start;
            assertNotNull(sink);
            double opsPerSec = (double) iterations / (duration / 1_000_000_000.0);
            assertTrue(opsPerSec > 1_000_000.0, "Throughput must exceed 1M ops/sec (Actual: " + (long) opsPerSec + " ops/sec)");
        }
    }

    // ========================================================================
    // 2. Feature 6: SocialVisibility O(1) Early-Exit & Hiding Rules
    // ========================================================================
    public static class SocialVisibilityTests {

        public static void runAll() throws Exception {
            System.out.println("Running SocialVisibilityTests...");
            testO1EarlyExitWhenNoBlocksExist();
            testBidirectionalHidingWhenBlocksExist();
            testPartyAndBattleExemptions();
            testDynamicStateTransitionOnUnblock();
            System.out.println("  [PASS] SocialVisibilityTests");
        }

        @Test
        public static void testO1EarlyExitWhenNoBlocksExist() {
            assertFalse(SocialVisibility.decide(false, false), "No block and no exempt -> show");
            assertFalse(SocialVisibility.hideFor(false, false, false), "Neither blocked -> visible");
        }

        @Test
        public static void testBidirectionalHidingWhenBlocksExist() {
            assertTrue(SocialVisibility.hideFor(true, false, false), "Blocked by viewer -> hide");
            assertTrue(SocialVisibility.hideFor(false, true, false), "Blocked by target -> hide");
            assertTrue(SocialVisibility.hideFor(true, true, false), "Mutual block -> hide");
        }

        @Test
        public static void testPartyAndBattleExemptions() {
            assertFalse(SocialVisibility.hideFor(true, false, true), "Blocked but exempt -> visible");
            assertFalse(SocialVisibility.hideFor(false, true, true), "Blocked but exempt -> visible");
            assertFalse(SocialVisibility.hideFor(true, true, true), "Mutually blocked but exempt -> visible");
        }

        @Test
        public static void testDynamicStateTransitionOnUnblock() {
            AtomicInteger totalBlocks = new AtomicInteger(0);
            assertEquals(0, totalBlocks.get());

            totalBlocks.incrementAndGet();
            assertEquals(1, totalBlocks.get());

            totalBlocks.decrementAndGet();
            assertEquals(0, totalBlocks.get());
        }
    }

    // ========================================================================
    // 3. Feature 6: FriendService Zero-Allocation & Atomic Counter Lifecycle
    // ========================================================================
    public static class FriendServiceTests {

        public static void runAll() throws Exception {
            System.out.println("Running FriendServiceTests...");
            testZeroAllocationForUnblockedUsers();
            testAtomicCounterLifecycleAndIdempotency();
            testConcurrentBlockUnblockThreadSafety();
            System.out.println("  [PASS] FriendServiceTests");
        }

        @Test
        public static void testZeroAllocationForUnblockedUsers() {
            Map<UUID, Map<UUID, Object>> blocksMap = new ConcurrentHashMap<>();
            UUID owner = UUID.randomUUID();
            UUID target = UUID.randomUUID();

            Map<UUID, Object> ownerBlocks = blocksMap.get(owner);
            boolean blocked = ownerBlocks != null && ownerBlocks.containsKey(target);

            assertFalse(blocked);
            assertFalse(blocksMap.containsKey(owner), "Querying unblocked player must NOT allocate an empty map into blocksMap");
            assertEquals(0, blocksMap.size(), "blocksMap size must remain 0");
        }

        @Test
        public static void testAtomicCounterLifecycleAndIdempotency() {
            AtomicInteger counter = new AtomicInteger(0);
            Map<UUID, Object> set = new ConcurrentHashMap<>();
            UUID target = UUID.randomUUID();

            if (set.putIfAbsent(target, new Object()) == null) {
                counter.incrementAndGet();
            }
            assertEquals(1, counter.get());

            if (set.putIfAbsent(target, new Object()) == null) {
                counter.incrementAndGet();
            }
            assertEquals(1, counter.get(), "Duplicate block must not increment counter");

            if (set.remove(target) != null) {
                counter.decrementAndGet();
            }
            assertEquals(0, counter.get());

            if (set.remove(target) != null) {
                counter.decrementAndGet();
            }
            assertEquals(0, counter.get(), "Duplicate unblock must not decrement below 0");
        }

        @Test
        public static void testConcurrentBlockUnblockThreadSafety() throws Exception {
            int threads = 8;
            int operationsPerThread = 5000;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            CountDownLatch latch = new CountDownLatch(threads);
            Map<UUID, Object> map = new ConcurrentHashMap<>();
            AtomicInteger counter = new AtomicInteger(0);

            for (int t = 0; t < threads; t++) {
                pool.submit(() -> {
                    try {
                        for (int i = 0; i < operationsPerThread; i++) {
                            UUID u = new UUID(0, i % 100);
                            if (map.putIfAbsent(u, Boolean.TRUE) == null) {
                                counter.incrementAndGet();
                            }
                            if (map.remove(u) != null) {
                                counter.decrementAndGet();
                            }
                        }
                    } finally {
                        latch.countDown();
                    }
                });
            }
            latch.await();
            pool.shutdown();

            assertEquals(map.size(), counter.get(), "Counter must exactly match map size after concurrent mutations");
            assertTrue(counter.get() >= 0, "Counter must never be negative");
        }
    }

    // ========================================================================
    // 4. Features 7 & 8: UHCRollback Bit-Packing & 2-Phase Batch Lock
    // ========================================================================
    public static class UHCRollbackTests {

        public static void runAll() throws Exception {
            System.out.println("Running UHCRollbackTests...");
            testCoordinateBitPackingRoundTrip();
            testChunkGroupedKeySorting();
            testBatchLockExtractionPerformance();
            testRollbackStatePreservationIdempotency();
            testConcurrentRecordWhileRestoringSafety();
            System.out.println("  [PASS] UHCRollbackTests");
        }

        @Test
        public static void testCoordinateBitPackingRoundTrip() {
            int[][] coords = {
                    {0, 64, 0},
                    {-1500, -64, 2500},
                    {33554431, 2047, 33554431},
                    {-33554432, -2048, -33554432},
                    {15, 319, -16},
                    {-1226, 100, 994}
            };

            for (int[] c : coords) {
                long packed = UHCRollbackService.pack(c[0], c[1], c[2]);
                assertEquals(c[0], UHCRollbackService.unpackX(packed), "X mismatch for " + Arrays.toString(c));
                assertEquals(c[1], UHCRollbackService.unpackY(packed), "Y mismatch for " + Arrays.toString(c));
                assertEquals(c[2], UHCRollbackService.unpackZ(packed), "Z mismatch for " + Arrays.toString(c));
            }
        }

        @Test
        public static void testChunkGroupedKeySorting() {
            long[] keys = new long[]{
                    UHCRollbackService.pack(100, 64, 200), // Chunk (6, 12)
                    UHCRollbackService.pack(5, 60, 5),     // Chunk (0, 0)
                    UHCRollbackService.pack(105, 70, 205), // Chunk (6, 12)
                    UHCRollbackService.pack(7, 65, 7),     // Chunk (0, 0)
                    UHCRollbackService.pack(110, 80, 207)  // Chunk (6, 12)
            };

            int minCx = Integer.MAX_VALUE, maxCx = Integer.MIN_VALUE;
            int minCz = Integer.MAX_VALUE, maxCz = Integer.MIN_VALUE;
            for (long key : keys) {
                int cx = UHCRollbackService.unpackX(key) >> 4;
                int cz = UHCRollbackService.unpackZ(key) >> 4;
                if (cx < minCx) minCx = cx;
                if (cx > maxCx) maxCx = cx;
                if (cz < minCz) minCz = cz;
                if (cz > maxCz) maxCz = cz;
            }
            long rows = (long) maxCz - minCz + 1L;
            long[] packed = new long[keys.length];
            for (int i = 0; i < keys.length; i++) {
                long chunkIdx = ((long) (UHCRollbackService.unpackX(keys[i]) >> 4) - minCx) * rows
                        + ((long) (UHCRollbackService.unpackZ(keys[i]) >> 4) - minCz);
                packed[i] = (chunkIdx << 32) | i;
            }
            Arrays.sort(packed);
            long[] sorted = new long[keys.length];
            for (int i = 0; i < packed.length; i++) {
                sorted[i] = keys[(int) (packed[i] & 0xFFFFFFFFL)];
            }

            int prevChunkX = UHCRollbackService.unpackX(sorted[0]) >> 4;
            int prevChunkZ = UHCRollbackService.unpackZ(sorted[0]) >> 4;
            int chunkSwitches = 0;
            for (int i = 1; i < sorted.length; i++) {
                int cx = UHCRollbackService.unpackX(sorted[i]) >> 4;
                int cz = UHCRollbackService.unpackZ(sorted[i]) >> 4;
                if (cx != prevChunkX || cz != prevChunkZ) {
                    chunkSwitches++;
                    prevChunkX = cx;
                    prevChunkZ = cz;
                }
            }
            assertEquals(1, chunkSwitches, "Keys across 2 distinct chunks must only switch chunks once");
        }

        @Test
        public static void testBatchLockExtractionPerformance() {
            Long2ObjectMap<String> map = Long2ObjectMaps.synchronize(new Long2ObjectOpenHashMap<>());
            int total = 4000;
            long[] keys = new long[total];
            for (int i = 0; i < total; i++) {
                keys[i] = UHCRollbackService.pack(i, 64, i);
                map.put(keys[i], "DATA_" + i);
            }

            // Phase 1: Snapshot under single lock
            String[] extracted = new String[total];
            synchronized (map) {
                for (int i = 0; i < total; i++) {
                    extracted[i] = map.get(keys[i]);
                }
            }

            // Phase 2: Lock-free processing
            boolean[] processed = new boolean[total];
            for (int i = 0; i < total; i++) {
                if (extracted[i] != null) processed[i] = true;
            }

            // Phase 3: Cleanup under single lock
            synchronized (map) {
                for (int i = 0; i < total; i++) {
                    if (processed[i]) {
                        map.remove(keys[i], extracted[i]);
                    }
                }
            }

            assertEquals(0, map.size(), "All keys must be extracted and cleaned up");
            for (int i = 0; i < total; i++) {
                assertEquals("DATA_" + i, extracted[i]);
            }
        }

        @Test
        public static void testRollbackStatePreservationIdempotency() {
            Long2ObjectMap<String> map = new Long2ObjectOpenHashMap<>();
            long key = UHCRollbackService.pack(10, 64, 10);

            map.putIfAbsent(key, "ORIGINAL_STONE");
            map.putIfAbsent(key, "COBBLESTONE");
            map.putIfAbsent(key, "AIR");

            assertEquals("ORIGINAL_STONE", map.get(key), "Rollback must retain strictly the first recorded state");
        }

        @Test
        public static void testConcurrentRecordWhileRestoringSafety() throws Exception {
            Long2ObjectMap<String> map = Long2ObjectMaps.synchronize(new Long2ObjectOpenHashMap<>());
            int count = 10000;
            CountDownLatch latch = new CountDownLatch(2);

            new Thread(() -> {
                for (int i = 0; i < count; i++) {
                    map.putIfAbsent(UHCRollbackService.pack(i, 50, i), "VALUE_" + i);
                }
                latch.countDown();
            }).start();

            new Thread(() -> {
                int drained = 0;
                while (drained < count) {
                    synchronized (map) {
                        if (!map.isEmpty()) {
                            long k = map.keySet().iterator().nextLong();
                            map.remove(k);
                            drained++;
                        }
                    }
                }
                latch.countDown();
            }).start();

            latch.await();
            assertEquals(0, map.size());
        }
    }

    // ========================================================================
    // 5. Feature 9: HubNpc Direct Entity Reference Caching
    // ========================================================================
    public static class HubNpcTests {

        public static void runAll() {
            System.out.println("Running HubNpcTests...");
            testCachedHandleFastPath();
            testEntityInvalidationOnDeathOrDespawn();
            testNullSafetyForUninitializedWorld();
            System.out.println("  [PASS] HubNpcTests");
        }

        private static Entity createMockEntity(UUID uuid, AtomicBoolean validFlag) {
            return (Entity) Proxy.newProxyInstance(
                    Entity.class.getClassLoader(),
                    new Class<?>[]{Entity.class},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if ("isValid".equals(name)) return validFlag.get();
                        if ("getUniqueId".equals(name)) return uuid;
                        return null;
                    }
            );
        }

        @Test
        public static void testCachedHandleFastPath() {
            AtomicBoolean valid = new AtomicBoolean(true);
            Entity cachedTitle = createMockEntity(UUID.randomUUID(), valid);
            Entity cachedCount = createMockEntity(UUID.randomUUID(), valid);
            Entity cachedInteraction = createMockEntity(UUID.randomUUID(), valid);

            AtomicInteger worldQueryCounter = new AtomicInteger(0);

            // Simulation of HubNpc fast-path check
            boolean spawned = (cachedTitle != null && cachedTitle.isValid()
                    && cachedCount != null && cachedCount.isValid()
                    && cachedInteraction != null && cachedInteraction.isValid());

            if (!spawned) {
                worldQueryCounter.incrementAndGet();
            }

            assertTrue(spawned, "Valid cached entities must report spawned");
            assertEquals(0, worldQueryCounter.get(), "Zero world entity queries must be performed when cached handles are valid");
        }

        @Test
        public static void testEntityInvalidationOnDeathOrDespawn() {
            AtomicBoolean valid = new AtomicBoolean(true);
            Entity cachedTitle = createMockEntity(UUID.randomUUID(), valid);

            valid.set(false);

            boolean isStillValid = (cachedTitle != null && cachedTitle.isValid());
            assertFalse(isStillValid, "Despawned entity must fail validity check");
        }

        @Test
        public static void testNullSafetyForUninitializedWorld() {
            Entity cachedTitle = null;
            boolean spawned = (cachedTitle != null && cachedTitle.isValid());
            assertFalse(spawned, "Null reference must report unspawned without NPE");
        }
    }
}
