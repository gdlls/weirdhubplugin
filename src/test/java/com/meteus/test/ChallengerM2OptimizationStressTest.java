package com.meteus.test;

import com.meteus.combat.CombatTagService;
import com.meteus.data.Database;
import com.meteus.game.VisibilityService;
import com.meteus.social.FriendService;
import com.meteus.social.PartyService;
import com.meteus.social.SocialConfig;
import com.meteus.social.SocialVisibility;
import com.meteus.uhc.UHCRollbackService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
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
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================================
 * Milestone M2 Empirical Challenger Adversarial Stress Test Suite
 * ============================================================================
 * Focus:
 * 1. Feature 10: CombatTag cache index, boundary handling (0ms, 60000ms, >60000ms),
 *    and zero-allocation guarantee (assertSame).
 * 2. Feature 6: SocialVisibility state transitions: 0 blocks -> blocks added -> blocks removed
 *    (verify hidden players are restored and early exit re-engages).
 * 3. Feature 8: UHCRollbackService batch lock extraction and concurrent recording
 *    under multi-threaded stress.
 * ============================================================================
 */
public class ChallengerM2OptimizationStressTest {

    private static final Logger LOG = Logger.getLogger("ChallengerM2Stress");

    public static void main(String[] args) throws Exception {
        VanillaKitEditorTest.setupGlobalServer();
        System.out.println("==================================================================");
        System.out.println("Starting Challenger M2 Optimization Adversarial Stress Test...");
        System.out.println("==================================================================");

        List<String> failedTests = new ArrayList<>();
        int passed = 0;

        Method[] methods = ChallengerM2OptimizationStressTest.class.getDeclaredMethods();
        List<Method> tests = new ArrayList<>();
        for (Method m : methods) {
            if (m.getName().startsWith("adversarial_")) {
                tests.add(m);
            }
        }
        tests.sort(Comparator.comparing(Method::getName));

        ChallengerM2OptimizationStressTest instance = new ChallengerM2OptimizationStressTest();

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
        System.out.printf("Challenger M2 Stress Results: %d PASSED, %d FAILED (Total: %d)%n",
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
    // FEATURE 10: CombatTag Cache & Boundary Adversarial Tests
    // ========================================================================

    public void adversarial_Feature10_ZeroAndNegativeBoundary() {
        Component cZero = CombatTagService.getActionBarComponent(0L);
        assertNotNull(cZero);
        assertEquals("⚔ 전투 중! 0.0초 남음 (이탈 시 사망)", ((TextComponent) cZero).content());
        assertEquals(NamedTextColor.RED, cZero.color());

        // Any negative value must return the exact same 0.0s component
        assertSame(cZero, CombatTagService.getActionBarComponent(-1L));
        assertSame(cZero, CombatTagService.getActionBarComponent(-100L));
        assertSame(cZero, CombatTagService.getActionBarComponent(-59999L));
        assertSame(cZero, CombatTagService.getActionBarComponent(Long.MIN_VALUE));

        // Sub-100ms positive values (1ms to 99ms) must return the 0.0s component
        for (long m = 0; m < 100; m += 11) {
            assertSame(cZero, CombatTagService.getActionBarComponent(m), "Millis " + m + " must return index 0");
        }
    }

    public void adversarial_Feature10_SixtySecondBoundaryAndZeroAllocation() {
        // 60,000ms is exactly 600 tenths -> index 600
        Component c600 = CombatTagService.getActionBarComponent(60_000L);
        assertNotNull(c600);
        assertEquals("⚔ 전투 중! 60.0초 남음 (이탈 시 사망)", ((TextComponent) c600).content());

        // 60,099ms is also index 600
        assertSame(c600, CombatTagService.getActionBarComponent(60_099L), "60099ms must be identical to 60000ms");

        // 60,100ms is index 601 -> beyond 600 tenths, falls back to dynamic Component.text()
        Component c601 = CombatTagService.getActionBarComponent(60_100L);
        assertNotNull(c601);
        assertNotSame(c600, c601, "60100ms is beyond cache and must be dynamically created");
        assertEquals("⚔ 전투 중! 60.1초 남음 (이탈 시 사망)", ((TextComponent) c601).content());
        assertEquals(NamedTextColor.RED, c601.color());

        // Calling 60100ms again returns a new instance (dynamic), not cached
        Component c601_b = CombatTagService.getActionBarComponent(60_100L);
        assertNotSame(c601, c601_b, "Dynamic fallback must instantiate new component");
        assertEquals(((TextComponent) c601).content(), ((TextComponent) c601_b).content());
    }

    public void adversarial_Feature10_ExhaustiveCacheSweepAndThroughput() {
        // Verify all 601 cache entries (0 to 600)
        for (int i = 0; i <= 600; i++) {
            long baseMillis = i * 100L;
            Component baseComp = CombatTagService.getActionBarComponent(baseMillis);
            assertNotNull(baseComp, "Null component at tenth index " + i);

            // Within the 100ms interval, every millisecond must return the identical reference
            for (long offset : new long[]{0, 25, 50, 75, 99}) {
                Component comp = CombatTagService.getActionBarComponent(baseMillis + offset);
                assertSame(baseComp, comp, "Zero-allocation violation at " + (baseMillis + offset));
            }

            int expectedSec = i / 10;
            int expectedTenth = i % 10;
            String expected = "⚔ 전투 중! " + expectedSec + "." + expectedTenth + "초 남음 (이탈 시 사망)";
            assertEquals(expected, ((TextComponent) baseComp).content());
        }
    }

    public void adversarial_Feature10_ExtremeDurationFallbackNoOverflow() {
        long[] extremeValues = {
                60_100L,
                120_500L,
                300_000L,
                3_600_000L,
                86_400_000L,
                Long.MAX_VALUE / 2,
                Long.MAX_VALUE
        };

        for (long val : extremeValues) {
            Component c = CombatTagService.getActionBarComponent(val);
            assertNotNull(c, "Extreme millis " + val + " must not return null");
            assertTrue(c instanceof TextComponent);
            assertEquals(NamedTextColor.RED, c.color());
            long sec = val / 1000;
            long tenth = (val % 1000) / 100;
            String expected = "⚔ 전투 중! " + sec + "." + tenth + "초 남음 (이탈 시 사망)";
            assertEquals(expected, ((TextComponent) c).content());
        }
    }

    public void adversarial_Feature10_ConcurrentStressZeroCorruption() throws Exception {
        int threads = 16;
        int queriesPerThread = 20_000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);
        AtomicInteger errorCount = new AtomicInteger(0);

        for (int t = 0; t < threads; t++) {
            final int seed = t;
            pool.submit(() -> {
                try {
                    for (int i = 0; i < queriesPerThread; i++) {
                        long millis = (long) ((seed * 1337 + i * 31) % 65_000);
                        Component c1 = CombatTagService.getActionBarComponent(millis);
                        Component c2 = CombatTagService.getActionBarComponent(millis);
                        if (c1 == null || c2 == null) {
                            errorCount.incrementAndGet();
                        }
                        if (millis <= 60_099L && c1 != c2) {
                            errorCount.incrementAndGet(); // Must be identical instance in cache
                        }
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(10, TimeUnit.SECONDS));
        pool.shutdown();
        assertEquals(0, errorCount.get(), "Concurrent access to CombatTag cache must have zero errors");
    }

    // ========================================================================
    // FEATURE 6: SocialVisibility State Transitions & O(1) Early-Exit Harness
    // ========================================================================

    private static class MockSocialPlayer {
        final UUID uuid;
        final String name;
        final Set<UUID> hiddenTargets = ConcurrentHashMap.newKeySet();
        final AtomicInteger hideCallCount = new AtomicInteger(0);
        final AtomicInteger showCallCount = new AtomicInteger(0);
        final Player player;

        MockSocialPlayer(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
            this.player = (Player) Proxy.newProxyInstance(
                    Player.class.getClassLoader(),
                    new Class<?>[]{Player.class},
                    (proxy, method, args) -> {
                        String mName = method.getName();
                        switch (mName) {
                            case "getUniqueId":
                                return uuid;
                            case "getName":
                                return name;
                            case "isOnline":
                                return true;
                            case "equals":
                                Object other = args[0];
                                if (other instanceof Player p) {
                                    return uuid.equals(p.getUniqueId());
                                }
                                return false;
                            case "hashCode":
                                return uuid.hashCode();
                            case "hidePlayer":
                                // (Plugin, Player)
                                Player targetHide = (Player) args[1];
                                hiddenTargets.add(targetHide.getUniqueId());
                                hideCallCount.incrementAndGet();
                                return null;
                            case "showPlayer":
                                // (Plugin, Player)
                                Player targetShow = (Player) args[1];
                                hiddenTargets.remove(targetShow.getUniqueId());
                                showCallCount.incrementAndGet();
                                return null;
                            default:
                                return null;
                        }
                    }
            );
        }
    }

    public void adversarial_Feature6_StateTransition_ZeroToBlocksToZero() throws Exception {
        File tempDir = Files.createTempDirectory("social_test_db").toFile();
        Database db = new Database(LOG);
        db.init(new File(tempDir, "stats.db").getAbsolutePath());

        SocialConfig config = new SocialConfig(new YamlConfiguration());
        FriendService friendService = new FriendService(db, config);

        // Mock Plugin
        Plugin mockPlugin = (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> "meteus";
                    case "getLogger" -> LOG;
                    default -> null;
                }
        );

        VisibilityService visibilityService = new VisibilityService(mockPlugin);
        PartyService partyService = new PartyService(mockPlugin, config);
        SocialVisibility socialVisibility = new SocialVisibility(
                mockPlugin, friendService, partyService, null, visibilityService
        );

        // Create 4 players
        MockSocialPlayer p1 = new MockSocialPlayer(UUID.randomUUID(), "Alice");
        MockSocialPlayer p2 = new MockSocialPlayer(UUID.randomUUID(), "Bob");
        MockSocialPlayer p3 = new MockSocialPlayer(UUID.randomUUID(), "Charlie");
        MockSocialPlayer p4 = new MockSocialPlayer(UUID.randomUUID(), "Dave");

        List<MockSocialPlayer> allPlayers = List.of(p1, p2, p3, p4);
        Map<UUID, Player> onlineMap = new HashMap<>();
        for (MockSocialPlayer p : allPlayers) {
            onlineMap.put(p.uuid, p.player);
            friendService.load(p.uuid, p.name);
        }

        // Mock Bukkit.getOnlinePlayers() via Server proxy
        ServerMockHelper.setOnlinePlayers(onlineMap);

        // --------------------------------------------------------------------
        // Step 1: Initial state (0 blocks on server)
        // --------------------------------------------------------------------
        assertFalse(friendService.hasActiveBlocks(), "Initially, hasActiveBlocks must be false");
        assertEquals(0, friendService.totalBlockedRelations());
        assertFalse(visibilityService.hasSocialHidden(), "Initially, hasSocialHidden must be false");

        // Run refreshAll() and refresh(p1) -> O(1) early exit must engage
        socialVisibility.refreshAll();
        socialVisibility.refresh(p1.player);

        assertEquals(0, p1.hideCallCount.get(), "O(1) early exit must not invoke hidePlayer");
        assertEquals(0, p2.hideCallCount.get(), "O(1) early exit must not invoke hidePlayer");
        assertEquals(0, p3.hideCallCount.get(), "O(1) early exit must not invoke hidePlayer");
        assertEquals(0, p4.hideCallCount.get(), "O(1) early exit must not invoke hidePlayer");

        // --------------------------------------------------------------------
        // Step 2: Add blocks dynamically (p1 blocks p2, p3 blocks p4)
        // --------------------------------------------------------------------
        friendService.block(p1.player, p2.name);
        assertTrue(friendService.hasActiveBlocks(), "After block, hasActiveBlocks must be true");
        assertEquals(1, friendService.totalBlockedRelations());

        friendService.block(p3.player, p4.name);
        assertEquals(2, friendService.totalBlockedRelations());

        // Perform refreshAll()
        socialVisibility.refreshAll();

        // Check hiding: p1 and p2 must be mutually hidden
        assertTrue(visibilityService.hasSocialHidden(), "hasSocialHidden must be true when blocks are applied");
        assertTrue(p1.hiddenTargets.contains(p2.uuid), "p1 must hide p2");
        assertTrue(p2.hiddenTargets.contains(p1.uuid), "p2 must hide p1 (bidirectional)");

        // p3 and p4 must be mutually hidden
        assertTrue(p3.hiddenTargets.contains(p4.uuid), "p3 must hide p4");
        assertTrue(p4.hiddenTargets.contains(p3.uuid), "p4 must hide p3 (bidirectional)");

        // Unrelated players must NOT be hidden
        assertFalse(p1.hiddenTargets.contains(p3.uuid), "p1 must NOT hide p3");
        assertFalse(p1.hiddenTargets.contains(p4.uuid), "p1 must NOT hide p4");
        assertFalse(p2.hiddenTargets.contains(p3.uuid), "p2 must NOT hide p3");

        // --------------------------------------------------------------------
        // Step 3: Partial unblock (p3 unblocks p4, p1 still blocks p2)
        // --------------------------------------------------------------------
        friendService.unblock(p3.player, p4.name);
        assertEquals(1, friendService.totalBlockedRelations());
        assertTrue(friendService.hasActiveBlocks());

        socialVisibility.refreshAll();

        // p3 and p4 must be restored (visible to each other)
        assertFalse(p3.hiddenTargets.contains(p4.uuid), "p3 must no longer hide p4 after unblock");
        assertFalse(p4.hiddenTargets.contains(p3.uuid), "p4 must no longer hide p3 after unblock");

        // p1 and p2 must STILL remain hidden
        assertTrue(p1.hiddenTargets.contains(p2.uuid), "p1 must still hide p2");
        assertTrue(p2.hiddenTargets.contains(p1.uuid), "p2 must still hide p1");
        assertTrue(visibilityService.hasSocialHidden(), "hasSocialHidden must still be true");

        // --------------------------------------------------------------------
        // Step 4: Complete unblock back to 0 blocks (p1 unblocks p2)
        // --------------------------------------------------------------------
        friendService.unblock(p1.player, p2.name);
        assertEquals(0, friendService.totalBlockedRelations());
        assertFalse(friendService.hasActiveBlocks(), "activeBlockCount must be exactly 0");

        // Execute refreshAll() to trigger cleanup and reset
        socialVisibility.refreshAll();

        // Both p1 and p2 must be restored!
        assertFalse(p1.hiddenTargets.contains(p2.uuid), "p1 must restore p2 on unblock");
        assertFalse(p2.hiddenTargets.contains(p1.uuid), "p2 must restore p1 on unblock");
        assertEquals(0, p1.hiddenTargets.size(), "p1 hiddenTargets must be completely empty");
        assertEquals(0, p2.hiddenTargets.size(), "p2 hiddenTargets must be completely empty");
        assertFalse(visibilityService.hasSocialHidden(), "hasSocialHidden must be false after full reset");

        // --------------------------------------------------------------------
        // Step 5: Verify O(1) early exit re-engages cleanly
        // --------------------------------------------------------------------
        int p1ShowBefore = p1.showCallCount.get();
        int p1HideBefore = p1.hideCallCount.get();

        // Subsequent refreshes must early-exit immediately (0 iterations, 0 show/hide calls)
        socialVisibility.refreshAll();
        socialVisibility.refresh(p1.player);
        socialVisibility.refresh(p2.player);
        socialVisibility.refresh(p3.player);
        socialVisibility.refresh(p4.player);

        assertEquals(p1ShowBefore, p1.showCallCount.get(), "Early exit must not invoke showPlayer");
        assertEquals(p1HideBefore, p1.hideCallCount.get(), "Early exit must not invoke hidePlayer");
    }

    public void adversarial_Feature6_ConcurrentBlockUnblockStress() throws Exception {
        File tempDir = Files.createTempDirectory("social_stress_db").toFile();
        Database db = new Database(LOG);
        db.init(new File(tempDir, "stats.db").getAbsolutePath());

        SocialConfig config = new SocialConfig(new YamlConfiguration());
        FriendService friendService = new FriendService(db, config);

        int playerCount = 20;
        List<MockSocialPlayer> players = new ArrayList<>();
        Map<UUID, Player> onlineMap = new HashMap<>();
        for (int i = 0; i < playerCount; i++) {
            MockSocialPlayer p = new MockSocialPlayer(UUID.randomUUID(), "Player_" + i);
            players.add(p);
            onlineMap.put(p.uuid, p.player);
            friendService.load(p.uuid, p.name);
        }
        ServerMockHelper.setOnlinePlayers(onlineMap);

        int threads = 8;
        int operationsPerThread = 2000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);

        for (int t = 0; t < threads; t++) {
            final int threadId = t;
            pool.submit(() -> {
                try {
                    Random rand = new Random(threadId * 1000L);
                    for (int i = 0; i < operationsPerThread; i++) {
                        int aIdx = rand.nextInt(playerCount);
                        int bIdx = rand.nextInt(playerCount);
                        if (aIdx == bIdx) continue;
                        MockSocialPlayer a = players.get(aIdx);
                        MockSocialPlayer b = players.get(bIdx);

                        if (rand.nextBoolean()) {
                            friendService.block(a.player, b.name);
                        } else {
                            friendService.unblock(a.player, b.name);
                        }
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(15, TimeUnit.SECONDS));
        pool.shutdown();

        // Verification of consistency
        int reportedCount = friendService.totalBlockedRelations();
        assertTrue(reportedCount >= 0, "Counter must never drop below 0 (Actual: " + reportedCount + ")");

        // Calculate actual blocks in memory
        int actualCount = 0;
        for (MockSocialPlayer p : players) {
            actualCount += friendService.blockedUuidsOf(p.uuid).size();
        }
        assertEquals(actualCount, reportedCount, "Reported active block count must strictly equal sum of block map entries");
        assertEquals(actualCount > 0, friendService.hasActiveBlocks());
    }

    public void adversarial_Feature6_DeterministicSingleUserContentionRace() throws Exception {
        File tempDir = Files.createTempDirectory("social_race_db").toFile();
        Database db = new Database(LOG);
        db.init(new File(tempDir, "stats.db").getAbsolutePath());

        SocialConfig config = new SocialConfig(new YamlConfiguration());
        FriendService friendService = new FriendService(db, config);

        MockSocialPlayer owner = new MockSocialPlayer(UUID.randomUUID(), "Owner");
        MockSocialPlayer target1 = new MockSocialPlayer(UUID.randomUUID(), "Target1");
        MockSocialPlayer target2 = new MockSocialPlayer(UUID.randomUUID(), "Target2");

        Map<UUID, Player> onlineMap = Map.of(
                owner.uuid, owner.player,
                target1.uuid, target1.player,
                target2.uuid, target2.player
        );
        ServerMockHelper.setOnlinePlayers(onlineMap);

        friendService.load(owner.uuid, owner.name);
        friendService.load(target1.uuid, target1.name);
        friendService.load(target2.uuid, target2.name);

        int threads = 4;
        int rounds = 3000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);

        for (int t = 0; t < threads; t++) {
            final int id = t;
            pool.submit(() -> {
                try {
                    for (int i = 0; i < rounds; i++) {
                        String tName = (id % 2 == 0) ? target1.name : target2.name;
                        friendService.block(owner.player, tName);
                        friendService.unblock(owner.player, tName);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(10, TimeUnit.SECONDS));
        pool.shutdown();

        int reported = friendService.totalBlockedRelations();
        int actual = friendService.blockedUuidsOf(owner.uuid).size();
        assertEquals(actual, reported, "Race condition detected: activeBlockCount drifted from actual inner map entries!");
    }

    public void adversarial_Feature6_DuelIsolationPreservedDuringSocialBlockClearing() throws Exception {
        File tempDir = Files.createTempDirectory("duel_social_db").toFile();
        Database db = new Database(LOG);
        db.init(new File(tempDir, "stats.db").getAbsolutePath());

        SocialConfig config = new SocialConfig(new YamlConfiguration());
        FriendService friendService = new FriendService(db, config);

        Plugin mockPlugin = (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> "meteus";
                    case "getLogger" -> LOG;
                    default -> null;
                }
        );

        VisibilityService visibilityService = new VisibilityService(mockPlugin);
        PartyService partyService = new PartyService(mockPlugin, config);
        SocialVisibility socialVisibility = new SocialVisibility(
                mockPlugin, friendService, partyService, null, visibilityService
        );

        MockSocialPlayer fighter = new MockSocialPlayer(UUID.randomUUID(), "Fighter");
        MockSocialPlayer opponent = new MockSocialPlayer(UUID.randomUUID(), "Opponent");
        MockSocialPlayer bystander1 = new MockSocialPlayer(UUID.randomUUID(), "Bystander1");
        MockSocialPlayer bystander2 = new MockSocialPlayer(UUID.randomUUID(), "Bystander2");

        Map<UUID, Player> onlineMap = Map.of(
                fighter.uuid, fighter.player,
                opponent.uuid, opponent.player,
                bystander1.uuid, bystander1.player,
                bystander2.uuid, bystander2.player
        );
        ServerMockHelper.setOnlinePlayers(onlineMap);

        friendService.load(fighter.uuid, fighter.name);
        friendService.load(opponent.uuid, opponent.name);
        friendService.load(bystander1.uuid, bystander1.name);
        friendService.load(bystander2.uuid, bystander2.name);

        // 1. Fighter enters isolated duel against Opponent
        visibilityService.isolate(fighter.player, opponent.player);

        // Opponent is visible
        assertFalse(fighter.hiddenTargets.contains(opponent.uuid), "Opponent must be visible to fighter in duel");
        // Bystanders are hidden via gameHidden layer
        assertTrue(fighter.hiddenTargets.contains(bystander1.uuid), "Bystander1 must be hidden from fighter during duel");
        assertTrue(fighter.hiddenTargets.contains(bystander2.uuid), "Bystander2 must be hidden from fighter during duel");
        assertTrue(visibilityService.isGameHidden(fighter.uuid, bystander1.uuid));
        assertTrue(visibilityService.isGameHidden(fighter.uuid, bystander2.uuid));

        // 2. Fighter also has a social block against Bystander1
        friendService.block(fighter.player, bystander1.name);
        socialVisibility.refreshAll();
        assertTrue(visibilityService.hasSocialHidden());
        assertTrue(fighter.hiddenTargets.contains(bystander1.uuid));

        int fighterShowCountBefore = fighter.showCallCount.get();

        // 3. Fighter UNBLOCKS Bystander1 while still in duel
        friendService.unblock(fighter.player, bystander1.name);
        assertFalse(friendService.hasActiveBlocks());

        // Refresh social visibility (triggers resetSocialHidden or cleanupStaleSocialHidden)
        socialVisibility.refreshAll();

        // CRITICAL CHECK: Duel isolation must PREVAIL over social block clearing!
        // Bystander1 must NOT have showPlayer invoked, and must STILL be hidden from Fighter!
        assertEquals(fighterShowCountBefore, fighter.showCallCount.get(),
                "Unblocking bystander during duel MUST NOT invoke showPlayer!");
        assertTrue(fighter.hiddenTargets.contains(bystander1.uuid),
                "Bystander1 MUST remain hidden from Fighter due to game duel isolation!");
        assertFalse(visibilityService.hasSocialHidden(),
                "SocialHidden layer should be cleared");
        assertTrue(visibilityService.isGameHidden(fighter.uuid, bystander1.uuid),
                "GameHidden layer must remain active for Bystander1");

        // 4. Test direct resetSocialHidden() with another social block
        friendService.block(fighter.player, bystander2.name);
        socialVisibility.refreshAll();
        assertTrue(visibilityService.hasSocialHidden());

        // Call resetSocialHidden directly
        visibilityService.resetSocialHidden();

        // Duel isolation must STILL prevail!
        assertEquals(fighterShowCountBefore, fighter.showCallCount.get(),
                "resetSocialHidden MUST NOT break game isolation or invoke showPlayer!");
        assertTrue(fighter.hiddenTargets.contains(bystander2.uuid),
                "Bystander2 MUST remain hidden from Fighter despite resetSocialHidden!");

        // 5. When duel officially ends, showAll must reveal all bystanders
        visibilityService.showAll(fighter.player);
        assertFalse(fighter.hiddenTargets.contains(bystander1.uuid),
                "Bystander1 must be revealed when duel ends");
        assertFalse(fighter.hiddenTargets.contains(bystander2.uuid),
                "Bystander2 must be revealed when duel ends");
        assertFalse(visibilityService.isGameHidden(fighter.uuid, bystander1.uuid));
        assertFalse(visibilityService.isGameHidden(fighter.uuid, bystander2.uuid));
    }

    // ========================================================================
    // FEATURE 8: UHCRollbackService Batch Lock & Concurrency Stress Harness
    // ========================================================================

    public void adversarial_Feature8_CoordinatePackingBoundariesAndInvariance() {
        int[] xCoords = {-33554432, -1000000, -16, -1, 0, 1, 15, 1000000, 33554431};
        int[] yCoords = {-2048, -64, -1, 0, 64, 319, 320, 2047};
        int[] zCoords = {-33554432, -1000000, -16, -1, 0, 1, 15, 1000000, 33554431};

        for (int x : xCoords) {
            for (int y : yCoords) {
                for (int z : zCoords) {
                    long packed = UHCRollbackService.pack(x, y, z);
                    assertEquals(x, UHCRollbackService.unpackX(packed), "X round-trip mismatch for (" + x + "," + y + "," + z + ")");
                    assertEquals(y, UHCRollbackService.unpackY(packed), "Y round-trip mismatch for (" + x + "," + y + "," + z + ")");
                    assertEquals(z, UHCRollbackService.unpackZ(packed), "Z round-trip mismatch for (" + x + "," + y + "," + z + ")");
                }
            }
        }

        // Random 100,000 coordinate round-trips
        Random rand = new Random(42);
        for (int i = 0; i < 100_000; i++) {
            int x = rand.nextInt(67_108_864) - 33_554_432;
            int y = rand.nextInt(4096) - 2048;
            int z = rand.nextInt(67_108_864) - 33_554_432;
            long packed = UHCRollbackService.pack(x, y, z);
            assertEquals(x, UHCRollbackService.unpackX(packed));
            assertEquals(y, UHCRollbackService.unpackY(packed));
            assertEquals(z, UHCRollbackService.unpackZ(packed));
        }
    }

    private static BlockData createMockBlockData(Material mat) {
        return (BlockData) Proxy.newProxyInstance(
                BlockData.class.getClassLoader(),
                new Class<?>[]{BlockData.class},
                (proxy, method, args) -> {
                    if ("getMaterial".equals(method.getName())) return mat;
                    if ("getAsString".equals(method.getName())) return mat.name().toLowerCase();
                    return null;
                }
        );
    }

    public void adversarial_Feature8_FirstRecordPreservationIdempotency() {
        UHCRollbackService service = new UHCRollbackService();
        BlockData stone = createMockBlockData(Material.STONE);
        BlockData dirt = createMockBlockData(Material.DIRT);
        BlockData diamond = createMockBlockData(Material.DIAMOND_BLOCK);

        service.record(10, 64, 20, stone);
        assertEquals(1, service.size());

        // Subsequent records on the same coordinate must NOT overwrite the original state
        service.record(10, 64, 20, dirt);
        service.record(10, 64, 20, diamond);
        assertEquals(1, service.size());

        // Verify with mock world restore
        AtomicInteger appliedCount = new AtomicInteger(0);
        List<Integer> capturedX = new ArrayList<>();
        List<Integer> capturedY = new ArrayList<>();
        List<Integer> capturedZ = new ArrayList<>();
        List<BlockData> capturedData = new ArrayList<>();

        World mockWorld = createMockWorld((x, y, z, data) -> {
            capturedX.add(x);
            capturedY.add(y);
            capturedZ.add(z);
            capturedData.add(data);
            appliedCount.incrementAndGet();
        });

        service.restoreAllSync(mockWorld);
        assertEquals(1, appliedCount.get(), "appliedCount must be 1. Captured count: " + capturedX.size());
        assertEquals(10, capturedX.get(0));
        assertEquals(64, capturedY.get(0));
        assertEquals(20, capturedZ.get(0));
        assertSame(stone, capturedData.get(0), "Must restore the FIRST recorded block data");
        assertTrue(service.isEmpty(), "Service must be empty after restoreAllSync");
    }

    public void adversarial_Feature8_ConcurrentMultiThreadedRecordAndRestoreStress() throws Exception {
        UHCRollbackService service = new UHCRollbackService();
        int recordingThreads = 8;
        int blocksPerThread = 5000;
        int totalExpectedUniqueCoords = 20_000;

        BlockData testData = createMockBlockData(Material.OAK_LOG);
        ExecutorService pool = Executors.newFixedThreadPool(recordingThreads + 2);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(recordingThreads);

        AtomicInteger restoreCalls = new AtomicInteger(0);
        World mockWorld = createMockWorld((x, y, z, data) -> restoreCalls.incrementAndGet());

        // Launch recording threads
        for (int t = 0; t < recordingThreads; t++) {
            final int threadId = t;
            pool.submit(() -> {
                try {
                    startLatch.await();
                    for (int i = 0; i < blocksPerThread; i++) {
                        int coord = (threadId * 1000 + i) % totalExpectedUniqueCoords;
                        service.record(coord, 64, coord, testData);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        // Launch concurrent restore thread running in parallel with recording
        AtomicBoolean runningRestore = new AtomicBoolean(true);
        pool.submit(() -> {
            try {
                startLatch.await();
                while (runningRestore.get()) {
                    service.restoreAllSync(mockWorld);
                    Thread.yield();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        long startNs = System.nanoTime();
        startLatch.countDown(); // Start race!

        assertTrue(doneLatch.await(15, TimeUnit.SECONDS), "Recording threads timed out (possible deadlock)");
        runningRestore.set(false);

        // Final restore to drain any remaining records
        service.restoreAllSync(mockWorld);

        pool.shutdown();
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000;
        System.out.printf("  Concurrent record & restore completed in %d ms (Total world sets: %d)%n",
                elapsedMs, restoreCalls.get());

        assertTrue(service.isEmpty(), "All recorded blocks must eventually be drained cleanly");
        assertTrue(restoreCalls.get() > 0, "World setBlockData must have been called");
    }

    // ========================================================================
    // TEST INFRASTRUCTURE / HELPERS
    // ========================================================================

    interface BlockDataConsumer {
        void accept(int x, int y, int z, BlockData data);
    }

    private static World createMockWorld(BlockDataConsumer onSet) {
        return (World) Proxy.newProxyInstance(
                World.class.getClassLoader(),
                new Class<?>[]{World.class},
                (proxy, method, args) -> {
                    String mName = method.getName();
                    if ("getBlockAt".equals(mName)) {
                        int x = (Integer) args[0];
                        int y = (Integer) args[1];
                        int z = (Integer) args[2];
                        return createMockBlock(x, y, z, onSet);
                    }
                    if ("getEntities".equals(mName)) {
                        return Collections.emptyList();
                    }
                    return null;
                }
        );
    }

    private static Block createMockBlock(int x, int y, int z, BlockDataConsumer onSet) {
        return (Block) Proxy.newProxyInstance(
                Block.class.getClassLoader(),
                new Class<?>[]{Block.class},
                (proxy, method, args) -> {
                    String mName = method.getName();
                    if ("setBlockData".equals(mName)) {
                        BlockData data = (BlockData) args[0];
                        onSet.accept(x, y, z, data);
                        return null;
                    }
                    if ("getX".equals(mName)) return x;
                    if ("getY".equals(mName)) return y;
                    if ("getZ".equals(mName)) return z;
                    return null;
                }
        );
    }

    private static class ServerMockHelper {
        static void setOnlinePlayers(Map<UUID, Player> onlinePlayers) throws Exception {
            org.bukkit.Server currentServer = Bukkit.getServer();
            InvocationHandler handler = Proxy.isProxyClass(currentServer.getClass())
                    ? Proxy.getInvocationHandler(currentServer)
                    : null;

            org.bukkit.Server newServer = (org.bukkit.Server) Proxy.newProxyInstance(
                    org.bukkit.Server.class.getClassLoader(),
                    new Class<?>[]{org.bukkit.Server.class},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if ("getOnlinePlayers".equals(name)) {
                            return onlinePlayers.values();
                        }
                        if ("getPlayer".equals(name) || "getPlayerExact".equals(name)) {
                            if (args[0] instanceof UUID u) {
                                return onlinePlayers.get(u);
                            }
                            if (args[0] instanceof String s) {
                                for (Player p : onlinePlayers.values()) {
                                    if (p.getName().equalsIgnoreCase(s)) return p;
                                }
                            }
                            return null;
                        }
                        if (handler != null) {
                            return handler.invoke(proxy, method, args);
                        }
                        return null;
                    }
            );

            Field serverField = Bukkit.class.getDeclaredField("server");
            serverField.setAccessible(true);
            serverField.set(null, newServer);
        }
    }
}
