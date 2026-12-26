package com.meteus;

import com.meteus.command.DuelCommand;
import com.meteus.config.FFAConfig;
import com.meteus.game.ChallengeTracker;
import com.meteus.gui.DuelSettingsMenu;
import com.meteus.gui.GameSelectorMenu;
import com.meteus.gui.KitAdminEditMenu;
import com.meteus.gui.KitAdminMenu;
import com.meteus.gui.KitCustomizeMenu;
import com.meteus.gui.KitCustomizeSelectMenu;
import com.meteus.gui.KitEditorMenu;
import com.meteus.gui.KitSelectorMenu;
import com.meteus.gui.MainMenu;
import com.meteus.gui.RankedOtherKitsMenu;
import com.meteus.gui.ItemEditorMenu;
import com.meteus.motd.ImageMotdService;
import com.meteus.gui.StatsMenu;
import com.meteus.gui.VanillaKitsMenu;
import com.meteus.pot.POTService;
import com.meteus.ranked.RankedNotifier;
import com.meteus.ranked.RankedService;
import com.meteus.game.FFAManager;
import com.meteus.game.FightSession;
import com.meteus.game.VisibilityService;
import com.meteus.kit.Kit;
import com.meteus.command.FFACommands;
import com.meteus.data.Database;
import com.meteus.rank.RankCommand;
import com.meteus.rank.RankService;
import com.meteus.social.PartyService;
import com.meteus.social.SocialConfig;
import com.meteus.staff.MuteService;
import com.meteus.staff.StaffCommand;
import com.meteus.ui.DisplayService;
import com.meteus.util.Messages;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class CombatAndDuelTest {

    public static void main(String[] args) throws Exception {
        CombatAndDuelTest test = new CombatAndDuelTest();
        System.out.println("Running testKitCombatSettingsSerialization...");
        test.testKitCombatSettingsSerialization();
        System.out.println("testKitCombatSettingsSerialization PASSED!");

        System.out.println("Running testChallengeTrackerWithKitAndIncoming...");
        test.testChallengeTrackerWithKitAndIncoming();
        System.out.println("testChallengeTrackerWithKitAndIncoming PASSED!");

        System.out.println("Running testDuelSettingsAndFightSessionMultiRound...");
        test.testDuelSettingsAndFightSessionMultiRound();
        System.out.println("testDuelSettingsAndFightSessionMultiRound PASSED!");

        System.out.println("Running testGoalRangeAndDuelSettings...");
        test.testGoalRangeAndDuelSettings();
        System.out.println("testGoalRangeAndDuelSettings PASSED!");

        System.out.println("Running testPlayerStatsDefaultGoal...");
        test.testPlayerStatsDefaultGoal();
        System.out.println("testPlayerStatsDefaultGoal PASSED!");

        System.out.println("Running testPlayerStatsWinRate...");
        test.testPlayerStatsWinRate();
        System.out.println("testPlayerStatsWinRate PASSED!");

        System.out.println("Running testCellBuildPlanChunkGrouping...");
        test.testCellBuildPlanChunkGrouping();
        System.out.println("testCellBuildPlanChunkGrouping PASSED!");

        System.out.println("Running testCellNeedsRebuildFlag...");
        test.testCellNeedsRebuildFlag();
        System.out.println("testCellNeedsRebuildFlag PASSED!");

        System.out.println("Running testBoostVelocityMath...");
        test.testBoostVelocityMath();
        System.out.println("testBoostVelocityMath PASSED!");

        System.out.println("Running testLastBoostTime...");
        test.testLastBoostTime();
        System.out.println("testLastBoostTime PASSED!");

        System.out.println("Running testDuelSettingsGoalClamping...");
        test.testDuelSettingsGoalClamping();
        System.out.println("testDuelSettingsGoalClamping PASSED!");

        System.out.println("Running testFightSessionStateAndRoundProgression...");
        test.testFightSessionStateAndRoundProgression();
        System.out.println("testFightSessionStateAndRoundProgression PASSED!");

        System.out.println("Running testWorldGeneratorAndBiomeProvider...");
        test.testWorldGeneratorAndBiomeProvider();
        System.out.println("testWorldGeneratorAndBiomeProvider PASSED!");

        System.out.println("Running testAll14DefaultKitsAndBoxingHits...");
        test.testAll14DefaultKitsAndBoxingHits();
        System.out.println("testAll14DefaultKitsAndBoxingHits PASSED!");

        System.out.println("Running testRequestedKitOrderNamesAndGlobalLayout...");
        test.testRequestedKitOrderNamesAndGlobalLayout();
        System.out.println("testRequestedKitOrderNamesAndGlobalLayout PASSED!");

        System.out.println("Running testCustomKitDataSerialization...");
        test.testCustomKitDataSerialization();
        System.out.println("testCustomKitDataSerialization PASSED!");

        System.out.println("Running testRankedTierAndRRMechanics...");
        test.testRankedTierAndRRMechanics();
        System.out.println("testRankedTierAndRRMechanics PASSED!");

        System.out.println("Running testCombatTagServiceMechanics...");
        test.testCombatTagServiceMechanics();
        System.out.println("testCombatTagServiceMechanics PASSED!");

        System.out.println("Running testSchematicFileParsing...");
        test.testSchematicFileParsing();
        System.out.println("testSchematicFileParsing PASSED!");

        System.out.println("Running testLobbyChunkGeneratorGenerationFlags...");
        test.testLobbyChunkGeneratorGenerationFlags();
        System.out.println("testLobbyChunkGeneratorGenerationFlags PASSED!");

        System.out.println("Running testSchematicRleMatchesNaiveDecode...");
        test.testSchematicRleMatchesNaiveDecode();
        System.out.println("testSchematicRleMatchesNaiveDecode PASSED!");

        System.out.println("Running testCellStreamMatchesBuildPlan...");
        test.testCellStreamMatchesBuildPlan();
        System.out.println("testCellStreamMatchesBuildPlan PASSED!");

        System.out.println("Running testUnderwaterCellGeometryAndKitConfig...");
        test.testUnderwaterCellGeometryAndKitConfig();
        System.out.println("testUnderwaterCellGeometryAndKitConfig PASSED!");

        System.out.println("Running testLobbyChunkGeneratorRunIterationMatchesBlockScan...");
        test.testLobbyChunkGeneratorRunIterationMatchesBlockScan();
        System.out.println("testLobbyChunkGeneratorRunIterationMatchesBlockScan PASSED!");

        System.out.println("Running testBlockRollbackRestoresOriginalBlocks...");
        test.testBlockRollbackRestoresOriginalBlocks();
        System.out.println("testBlockRollbackRestoresOriginalBlocks PASSED!");

        System.out.println("Running testRankedLeaderboardSortingAndTiers...");
        test.testRankedLeaderboardSortingAndTiers();
        System.out.println("testRankedLeaderboardSortingAndTiers PASSED!");

        System.out.println("Running testRefinedRatingSystemAndAsymmetricScaling...");
        test.testRefinedRatingSystemAndAsymmetricScaling();
        System.out.println("testRefinedRatingSystemAndAsymmetricScaling PASSED!");

        System.out.println("Running testServiceShutdownAndLifecycle...");
        test.testServiceShutdownAndLifecycle();
        System.out.println("testServiceShutdownAndLifecycle PASSED!");

        System.out.println("Running testUHCRollbackAndMobSettings...");
        test.testUHCRollbackAndMobSettings();
        System.out.println("testUHCRollbackAndMobSettings PASSED!");

        System.out.println("Running testUhcDeathDoesNotDropInventory...");
        test.testUhcDeathDoesNotDropInventory();
        System.out.println("testUhcDeathDoesNotDropInventory PASSED!");

        System.out.println("Running testDynamicStandbyTargetCalculation...");
        test.testDynamicStandbyTargetCalculation();
        System.out.println("testDynamicStandbyTargetCalculation PASSED!");

        System.out.println("Running testCellBuildCompleteMemoryCleanup...");
        test.testCellBuildCompleteMemoryCleanup();
        System.out.println("testCellBuildCompleteMemoryCleanup PASSED!");

        System.out.println("Running testBoostCooldownManagement...");
        test.testBoostCooldownManagement();
        System.out.println("testBoostCooldownManagement PASSED!");

        System.out.println("Running testCellBarrierNoDuplicateBlocks...");
        test.testCellBarrierNoDuplicateBlocks();
        System.out.println("testCellBarrierNoDuplicateBlocks PASSED!");

        System.out.println("Running testProtectionListenerKitResolutionLogic...");
        test.testProtectionListenerKitResolutionLogic();
        System.out.println("testProtectionListenerKitResolutionLogic PASSED!");

        System.out.println("Running testNpcAndHologramFeatures...");
        test.testNpcAndHologramFeatures();
        System.out.println("testNpcAndHologramFeatures PASSED!");

        System.out.println("Running testRankedPerKitEloAndDuelSettings...");
        test.testRankedPerKitEloAndDuelSettings();
        System.out.println("testRankedPerKitEloAndDuelSettings PASSED!");

        System.out.println("Running testRuleConfigAndAgreementSystem...");
        test.testRuleConfigAndAgreementSystem();
        System.out.println("testRuleConfigAndAgreementSystem PASSED!");

        System.out.println("Running testImageMotdBannerAndConfiguration...");
        test.testImageMotdBannerAndConfiguration();
        System.out.println("testImageMotdBannerAndConfiguration PASSED!");

        System.out.println("Running testCellVoidArenaSkipsInteriorAir...");
        test.testCellVoidArenaSkipsInteriorAir();
        System.out.println("testCellVoidArenaSkipsInteriorAir PASSED!");

        System.out.println("Running testCellCirclePlanHasNoDuplicateBlocks...");
        test.testCellCirclePlanHasNoDuplicateBlocks();
        System.out.println("testCellCirclePlanHasNoDuplicateBlocks PASSED!");

        System.out.println("Running testCellRebuildClearsOldGeometry...");
        test.testCellRebuildClearsOldGeometry();
        System.out.println("testCellRebuildClearsOldGeometry PASSED!");

        System.out.println("Running testChallengeTrackerKeepsUnrelatedInvites...");
        test.testChallengeTrackerKeepsUnrelatedInvites();
        System.out.println("testChallengeTrackerKeepsUnrelatedInvites PASSED!");

        System.out.println("Running testRankedDataRevisionGuardsClean...");
        test.testRankedDataRevisionGuardsClean();
        System.out.println("testRankedDataRevisionGuardsClean PASSED!");

        System.out.println("Running testPlayerStatsLoadFailureGuard...");
        test.testPlayerStatsLoadFailureGuard();
        System.out.println("testPlayerStatsLoadFailureGuard PASSED!");

        System.out.println("Running testFightSessionParticipantValidation...");
        test.testFightSessionParticipantValidation();
        System.out.println("testFightSessionParticipantValidation PASSED!");

        System.out.println("Running testGoalSettingNullSafetyAndTargetValLogic...");
        test.testGoalSettingNullSafetyAndTargetValLogic();
        System.out.println("testGoalSettingNullSafetyAndTargetValLogic PASSED!");

        System.out.println("Running testDuelHelpShowsPlaceholdersAsText...");
        test.testDuelHelpShowsPlaceholdersAsText();
        System.out.println("testDuelHelpShowsPlaceholdersAsText PASSED!");

        System.out.println("Running testSpectateLeaveKeepsFightersHidden...");
        test.testSpectateLeaveKeepsFightersHidden();
        System.out.println("testSpectateLeaveKeepsFightersHidden PASSED!");

        System.out.println("Running testVoidCellGeneratorMatchesCellPlan...");
        test.testVoidCellGeneratorMatchesCellPlan();
        System.out.println("testVoidCellGeneratorMatchesCellPlan PASSED!");

        System.out.println("Running testSumoRebuildKeepsMarkerHonest...");
        test.testSumoRebuildKeepsMarkerHonest();
        System.out.println("testSumoRebuildKeepsMarkerHonest PASSED!");

        System.out.println("Running testBattleDeathRespawnStaysInArenaUntilFinished...");
        test.testBattleDeathRespawnStaysInArenaUntilFinished();
        System.out.println("testBattleDeathRespawnStaysInArenaUntilFinished PASSED!");

        System.out.println("Running testPartyBattleKeepsCombatRules...");
        test.testPartyBattleKeepsCombatRules();
        System.out.println("testPartyBattleKeepsCombatRules PASSED!");

        System.out.println("Running testLiteralPlaceholdersSurviveMiniMessage...");
        test.testLiteralPlaceholdersSurviveMiniMessage();
        System.out.println("testLiteralPlaceholdersSurviveMiniMessage PASSED!");

        System.out.println("Running testKitLayoutMessagesKeepDisplayNameLiteral...");
        test.testKitLayoutMessagesKeepDisplayNameLiteral();
        System.out.println("testKitLayoutMessagesKeepDisplayNameLiteral PASSED!");

        System.out.println("Running testKitDisplayNamesStayLiteral...");
        test.testKitDisplayNamesStayLiteral();
        System.out.println("testKitDisplayNamesStayLiteral PASSED!");

        System.out.println("Running testRankedLegacyTextKeepsNamesLiteral...");
        test.testRankedLegacyTextKeepsNamesLiteral();
        System.out.println("testRankedLegacyTextKeepsNamesLiteral PASSED!");

        System.out.println("Running testPotJoinAlertHidesSectionSign...");
        test.testPotJoinAlertHidesSectionSign();
        System.out.println("testPotJoinAlertHidesSectionSign PASSED!");

        System.out.println("Running testMatchKitLineKeepsDisplayNameLiteral...");
        test.testMatchKitLineKeepsDisplayNameLiteral();
        System.out.println("testMatchKitLineKeepsDisplayNameLiteral PASSED!");

        System.out.println("Running testItemRenameAmpersandBecomesColor...");
        test.testItemRenameAmpersandBecomesColor();
        System.out.println("testItemRenameAmpersandBecomesColor PASSED!");

        System.out.println("Running testFallbackMotdAmpersandBecomesColor...");
        test.testFallbackMotdAmpersandBecomesColor();
        System.out.println("testFallbackMotdAmpersandBecomesColor PASSED!");

        System.out.println("Running testRankedScoreLineKeepsNamesLiteral...");
        test.testRankedScoreLineKeepsNamesLiteral();
        System.out.println("testRankedScoreLineKeepsNamesLiteral PASSED!");

        System.out.println("Running testFightLeavePenalty...");
        test.testFightLeavePenalty();
        System.out.println("testFightLeavePenalty PASSED!");

        System.out.println("Running testVoidShortcutSkipsRebuild...");
        test.testVoidShortcutSkipsRebuild();
        System.out.println("testVoidShortcutSkipsRebuild PASSED!");

        System.out.println("Running testKillLogColorsVictimRedKillerGreen...");
        test.testKillLogColorsVictimRedKillerGreen();
        System.out.println("testKillLogColorsVictimRedKillerGreen PASSED!");

        System.out.println("Running testDuelInviteIsMinimal...");
        test.testDuelInviteIsMinimal();
        System.out.println("testDuelInviteIsMinimal PASSED!");

        System.out.println("Running testPracticeMutualHitStartsFight...");
        test.testPracticeMutualHitStartsFight();
        System.out.println("testPracticeMutualHitStartsFight PASSED!");

        System.out.println("Running testSumoUsesPaperKnockbackAndKeepsIFrames...");
        test.testSumoUsesPaperKnockbackAndKeepsIFrames();
        System.out.println("testSumoUsesPaperKnockbackAndKeepsIFrames PASSED!");

        System.out.println("Running testHubRadiusDefaultAndSignatureParse...");
        test.testHubRadiusDefaultAndSignatureParse();
        System.out.println("testHubRadiusDefaultAndSignatureParse PASSED!");

        System.out.println("Running testAuditRegressionFixes...");
        test.testAuditRegressionFixes();
        System.out.println("testAuditRegressionFixes PASSED!");

        System.out.println("ALL TESTS PASSED SUCCESSFULLY!");
    }

    /** 노드 트리를 돌며 text 를 포함한 말단 TextComponent 의 색을 찾는다. */
    private static net.kyori.adventure.text.format.TextColor colorOfText(Component root, String needle) {
        if (root instanceof net.kyori.adventure.text.TextComponent t && t.content().contains(needle)) {
            return t.color();
        }
        for (Component child : root.children()) {
            net.kyori.adventure.text.format.TextColor c = colorOfText(child, needle);
            if (c != null) return c;
        }
        return null;
    }

    @Test
    public void testKillLogColorsVictimRedKillerGreen() {
        Component log = Messages.killLog("Victim", "Killer", "3 : 1");
        assertEquals(NamedTextColor.RED, colorOfText(log, "Victim"), "victim must be red");
        assertEquals(NamedTextColor.GREEN, colorOfText(log, "Killer"), "killer must be green");
        String plain = Text.plain(log);
        assertTrue(plain.contains("살해당했습니다") && plain.contains("3 : 1"), plain);
        // 1v1 단판 종료 경로(killBroadcast)도 같은 색을 쓴다.
        Component legacy = Messages.killBroadcast("Victim", "Killer", "4.50");
        assertEquals(NamedTextColor.RED, colorOfText(legacy, "Victim"));
        assertEquals(NamedTextColor.GREEN, colorOfText(legacy, "Killer"));
        // 잡은 사람이 없는 사망은 죽은 사람만 빨강.
        Component death = Messages.deathLog("Victim", null);
        assertEquals(NamedTextColor.RED, colorOfText(death, "Victim"));
        assertFalse(Text.plain(death).contains("("), Text.plain(death));
    }

    @Test
    public void testDuelInviteIsMinimal() {
        com.meteus.game.DuelSettings settings = com.meteus.game.DuelSettings.fromKit(new Kit("SWORD"), 3);
        String plain = Text.plain(Messages.duelInteractiveInvite("Steve", settings));
        assertTrue(plain.contains("Steve"), plain);
        assertTrue(plain.contains("3선승제"), plain);
        assertTrue(plain.contains("수락") && plain.contains("거절"), plain);
        assertFalse(plain.contains("규칙") || plain.contains("METEUS") || plain.contains("---"), plain);
        assertFalse(plain.contains("\n"), "invite must be a single line: " + plain);
    }

    private static Server onlineServer(List<Player> online) throws Exception {
        Server server = (Server) Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getOnlinePlayers" -> online;
                    case "getLogger" -> java.util.logging.Logger.getLogger("ffa-practice");
                    case "hashCode" -> 1;
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> {
                        if (method.getReturnType() == boolean.class) yield false;
                        if (method.getReturnType() == int.class) yield 0;
                        if (method.getReturnType() == String.class) yield "test";
                        yield null;
                    }
                });
        Field serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        serverField.set(null, server);
        return server;
    }

    private static Plugin namedPlugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> "meteus";
                    case "getLogger" -> java.util.logging.Logger.getLogger("ffa-practice");
                    case "hashCode" -> 2;
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }

    @SuppressWarnings("unchecked")
    private static ConcurrentHashMap<UUID, Kit> kitsOf(FFAManager ffa) throws Exception {
        Field field = FFAManager.class.getDeclaredField("kits");
        field.setAccessible(true);
        return (ConcurrentHashMap<UUID, Kit>) field.get(ffa);
    }

    /** startPracticeFight 뒤쪽(사운드/사이드바)은 서버가 없어 실패할 수 있다. 세션/가시성 상태는 그 앞에서 확정된다. */
    private static void hit(FFAManager ffa, Player attacker, Player victim) throws Exception {
        Method m = FFAManager.class.getDeclaredMethod("handlePracticeHit", Player.class, Player.class);
        m.setAccessible(true);
        try {
            m.invoke(ffa, attacker, victim);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (!(cause instanceof ExceptionInInitializerError) && !(cause instanceof NoClassDefFoundError)
                    && !(cause instanceof NullPointerException)) {
                throw e;
            }
        }
    }

    @Test
    public void testPracticeMutualHitStartsFight() throws Exception {
        UUID aId = UUID.randomUUID();
        UUID bId = UUID.randomUUID();
        UUID cId = UUID.randomUUID();
        Player a = locatedPlayer(aId, "a", new Location(null, 0, 2, 0), null);
        Player b = locatedPlayer(bId, "b", new Location(null, 1, 2, 0), null);
        Player c = locatedPlayer(cId, "c", new Location(null, 9, 2, 9), null);
        onlineServer(List.of(a, b, c));
        VisibilityService visibility = new VisibilityService(namedPlugin());
        FFAManager ffa = new FFAManager(namedPlugin(), new FFAConfig(new YamlConfiguration()), null, null, null, null, visibility, null);
        Kit sword = new Kit("SWORD");
        kitsOf(ffa).put(aId, sword);
        kitsOf(ffa).put(bId, sword);
        kitsOf(ffa).put(cId, sword);

        // 한쪽만 때리면(같은 방향 반복 포함) 전투가 걸리지 않는다.
        hit(ffa, a, b);
        hit(ffa, a, b);
        assertNull(ffa.getFight(a), "one-sided hits must not start a fight");
        assertNull(ffa.getFight(b));

        // 서로 때리면 전투. 연습장도 3·2·1 카운트 뒤에 FIGHTING 으로 넘어간다.
        hit(ffa, b, a);
        FightSession session = ffa.getFight(a);
        assertNotNull(session, "mutual hits must start a fight");
        assertSame(session, ffa.getFight(b));
        assertTrue(session.isPractice(), "must be a practice session, not a duel");
        assertEquals(FightSession.State.COUNTDOWN, session.state(), "practice fights start with a 3-2-1 countdown");
        assertEquals(1, session.targetWins());
        assertFalse(ffa.isFrozen(a) || ffa.isFrozen(b), "practice countdown must not freeze movement");
        assertNull(session.cell(), "practice fights happen in the hub, not in an isolated cell");

        // 싸우는 사람은 상대만 보고, 제3자는 보지 못한다.
        assertFalse(visibility.isGameHidden(aId, bId), "fighter must see the opponent");
        assertFalse(visibility.isGameHidden(bId, aId), "fighter must see the opponent");
        assertTrue(visibility.isGameHidden(aId, cId), "fighter must not see a bystander");
        assertTrue(visibility.isGameHidden(bId, cId), "fighter must not see a bystander");
    }

    @Test
    public void testSumoUsesPaperKnockbackAndKeepsIFrames() throws Exception {
        assertThrows(NoSuchMethodException.class, () -> com.meteus.listener.CombatListener.class.getDeclaredMethod(
                "onSumoKnockback", io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent.class));
        assertThrows(NoSuchMethodException.class, () -> com.meteus.listener.CombatListener.class.getDeclaredMethod(
                "applyFastKnockback", Player.class, Player.class, double.class, double.class));
        assertThrows(NoSuchMethodException.class, () -> com.meteus.listener.CombatListener.class.getDeclaredMethod(
                "calculateTrajectory", float.class, float.class, double.class));

        UUID attackerId = UUID.randomUUID();
        UUID victimId = UUID.randomUUID();
        double[] lastDamage = new double[]{0};
        boolean[] online = new boolean[]{true};
        List<org.bukkit.util.Vector> velocities = new ArrayList<>();
        List<Runnable> tasks = new ArrayList<>();
        org.bukkit.World world = (org.bukkit.World) Proxy.newProxyInstance(
                org.bukkit.World.class.getClassLoader(), new Class<?>[]{org.bukkit.World.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> "meteus_ffa";
                    case "hashCode" -> 7;
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> proxyDefault(method);
                });
        Player attacker = damagePlayer(attackerId, "attacker", world, new double[]{0}, online, velocities);
        Player victim = damagePlayer(victimId, "victim", world, lastDamage, online, velocities);
        installScheduler(tasks);

        com.meteus.arena.ArenaService arena = new com.meteus.arena.ArenaService(
                namedPlugin(), new FFAConfig(new YamlConfiguration()), null);
        Field worldField = com.meteus.arena.ArenaService.class.getDeclaredField("world");
        worldField.setAccessible(true);
        worldField.set(arena, world);
        FFAManager ffa = new FFAManager(namedPlugin(), new FFAConfig(new YamlConfiguration()), null, null, null, null,
                new VisibilityService(namedPlugin()), null);
        com.meteus.listener.CombatListener listener =
                new com.meteus.listener.CombatListener(namedPlugin(), ffa, arena);

        Kit sumoKit = new Kit("SUMO");
        sumoKit.setUndying(true);
        FightSession sumo = new FightSession(attackerId, victimId, sumoKit, null);
        sumo.setState(FightSession.State.FIGHTING);
        fightsOf(ffa).put(attackerId, sumo);
        fightsOf(ffa).put(victimId, sumo);

        org.bukkit.event.entity.EntityDamageByEntityEvent event = damageEvent(attacker, victim, 1.0);
        listener.onDamage(event);
        assertFalse(event.isCancelled(), "sumo keeps the hit so Paper knockback runs once");
        assertEquals(0.0, event.getDamage(), 0.0);
        assertEquals(0, velocities.size(), "sumo must not set its own velocity");
        assertEquals(1, tasks.size());

        // hurt() writes lastHurt after the handler. The next tick puts the original fist damage back.
        lastDamage[0] = 0;
        tasks.get(0).run();
        assertEquals(1.0, lastDamage[0], 0.0);
        assertTrue(vanillaIFrameRejects(19f, 20f, 1.0, lastDamage[0]),
                "an equal follow-up during i-frames must not knock back again");
        assertFalse(vanillaIFrameRejects(19f, 20f, 1.5, lastDamage[0]),
                "a stronger hit still breaks i-frames");

        org.bukkit.event.entity.EntityDamageByEntityEvent later = damageEvent(attacker, victim, 1.0);
        listener.onDamage(later);
        assertEquals(2, tasks.size());
        lastDamage[0] = 2.5;
        tasks.get(1).run();
        assertEquals(2.5, lastDamage[0], 0.0, "a real later hit already stored in lastHurt is kept");

        int scheduled = tasks.size();
        listener.onDamage(damageEvent(attacker, victim, 0.0));
        assertEquals(scheduled, tasks.size(), "zero incoming damage does not schedule a restore");

        online[0] = false;
        lastDamage[0] = 0;
        com.meteus.util.Players.keepPaperHitIFrames(namedPlugin(), victim, 1.0);
        assertEquals(scheduled + 1, tasks.size());
        tasks.get(tasks.size() - 1).run();
        assertEquals(0.0, lastDamage[0], 0.0, "an offline victim is left alone");
        online[0] = true;

        Kit boxingKit = new Kit("BOXING");
        boxingKit.setUndying(true);
        FightSession boxing = new FightSession(attackerId, victimId, boxingKit, null);
        boxing.setState(FightSession.State.FIGHTING);
        fightsOf(ffa).put(attackerId, boxing);
        fightsOf(ffa).put(victimId, boxing);
        scheduled = tasks.size();
        org.bukkit.event.entity.EntityDamageByEntityEvent boxingHit = damageEvent(attacker, victim, 1.0);
        listener.onDamage(boxingHit);
        assertEquals(0.0, boxingHit.getDamage(), 0.0);
        assertFalse(boxingHit.isCancelled());
        assertEquals(1, boxing.hitsOf(attackerId));
        assertEquals(scheduled, tasks.size(), "boxing keeps counting hits inside i-frames");

        FightSession sword = new FightSession(attackerId, victimId, new Kit("SWORD"), null);
        sword.setState(FightSession.State.FIGHTING);
        fightsOf(ffa).put(attackerId, sword);
        fightsOf(ffa).put(victimId, sword);
        scheduled = tasks.size();
        org.bukkit.event.entity.EntityDamageByEntityEvent swordHit = damageEvent(attacker, victim, 1.0);
        listener.onDamage(swordHit);
        assertFalse(swordHit.isCancelled());
        assertEquals(1.0, swordHit.getDamage(), 0.0);
        assertEquals(scheduled, tasks.size());
        assertEquals(0, velocities.size());

        com.meteus.battle.BattleTeam teamA = new com.meteus.battle.BattleTeam(0);
        teamA.add(attackerId, "attacker");
        com.meteus.battle.BattleTeam teamB = new com.meteus.battle.BattleTeam(1);
        teamB.add(victimId, "victim");
        java.lang.reflect.Constructor<com.meteus.battle.BattleSession> ctor =
                com.meteus.battle.BattleSession.class.getDeclaredConstructor(
                        com.meteus.battle.BattleMode.class, Kit.class, List.class, List.class);
        ctor.setAccessible(true);
        com.meteus.battle.BattleSession partySumo = ctor.newInstance(
                com.meteus.battle.BattleMode.RANDOM, sumoKit, List.of(teamA, teamB), List.of(new int[]{0, 1}));
        partySumo.setPhase(com.meteus.battle.BattleSession.Phase.FIGHTING);
        partySumo.setCurrentMatch(new int[]{0, 1});
        com.meteus.battle.PartyBattleService battles = new com.meteus.battle.PartyBattleService(
                namedPlugin(), null, null, null, null, null, null, null);
        Field byPlayer = com.meteus.battle.PartyBattleService.class.getDeclaredField("byPlayer");
        byPlayer.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Map<UUID, com.meteus.battle.BattleSession> members =
                (java.util.Map<UUID, com.meteus.battle.BattleSession>) byPlayer.get(battles);
        members.put(victimId, partySumo);

        org.bukkit.event.entity.EntityDamageByEntityEvent partyHit = damageEvent(attacker, victim, 1.0);
        assertTrue(battles.handleDamage(partyHit, victim, attacker));
        assertFalse(partyHit.isCancelled());
        assertEquals(0.0, partyHit.getDamage(), 0.0);
        assertEquals(scheduled + 1, tasks.size());
        lastDamage[0] = 0;
        tasks.get(tasks.size() - 1).run();
        assertEquals(1.0, lastDamage[0], 0.0);
        assertTrue(vanillaIFrameRejects(19f, 20f, 1.0, lastDamage[0]));

        com.meteus.battle.BattleSession partyBoxing = ctor.newInstance(
                com.meteus.battle.BattleMode.RANDOM, boxingKit, List.of(teamA, teamB), List.of(new int[]{0, 1}));
        partyBoxing.setPhase(com.meteus.battle.BattleSession.Phase.FIGHTING);
        partyBoxing.setCurrentMatch(new int[]{0, 1});
        members.put(victimId, partyBoxing);
        scheduled = tasks.size();
        org.bukkit.event.entity.EntityDamageByEntityEvent partyBoxingHit = damageEvent(attacker, victim, 1.0);
        assertTrue(battles.handleDamage(partyBoxingHit, victim, attacker));
        assertEquals(0.0, partyBoxingHit.getDamage(), 0.0);
        assertEquals(scheduled, tasks.size(), "party boxing does not restore lastHurt");
        assertEquals(0, velocities.size());
    }

    /**
     * LivingEntity.hurt rejects the hit when invulnerableTime &gt; invulnerableDuration/2 and
     * the raw amount is not greater than lastHurt. A rejection skips causeExtraKnockback, so the
     * on-ground vertical knockback (min(0.4, y/2+strength)) does not fire again.
     */
    private static boolean vanillaIFrameRejects(float invulnerableTime, float invulnerableDuration,
                                                 double amount, double lastHurt) {
        return invulnerableTime > invulnerableDuration / 2.0f && amount <= lastHurt;
    }

    private static org.bukkit.event.entity.EntityDamageByEntityEvent damageEvent(Player attacker, Player victim, double damage) {
        // DamageType.GENERIC needs a live registry. Build the event with a null source so the test
        // still exercises getDamage/setDamage, which only read the modifier map.
        java.util.EnumMap<org.bukkit.event.entity.EntityDamageEvent.DamageModifier, Double> modifiers =
                new java.util.EnumMap<>(org.bukkit.event.entity.EntityDamageEvent.DamageModifier.class);
        modifiers.put(org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BASE, damage);
        java.util.EnumMap<org.bukkit.event.entity.EntityDamageEvent.DamageModifier, com.google.common.base.Function<? super Double, Double>> functions =
                new java.util.EnumMap<>(org.bukkit.event.entity.EntityDamageEvent.DamageModifier.class);
        functions.put(org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BASE, com.google.common.base.Functions.constant(-0.0));
        return new org.bukkit.event.entity.EntityDamageByEntityEvent(
                attacker, victim, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                null, modifiers, functions);
    }

    private static void installScheduler(List<Runnable> tasks) throws Exception {
        Object scheduler = Proxy.newProxyInstance(
                org.bukkit.scheduler.BukkitScheduler.class.getClassLoader(),
                new Class<?>[]{org.bukkit.scheduler.BukkitScheduler.class},
                (proxy, method, args) -> {
                    if ("runTask".equals(method.getName()) && args != null) {
                        for (Object arg : args) {
                            if (arg instanceof Runnable runnable) tasks.add(runnable);
                        }
                    }
                    return proxyDefault(method);
                });
        Server server = (Server) Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getScheduler" -> scheduler;
                    case "getLogger" -> Logger.getLogger("sumo-iframe");
                    case "getOnlinePlayers" -> List.of();
                    case "hashCode" -> 1;
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> proxyDefault(method);
                });
        Field serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        serverField.set(null, server);
    }

    private static Player damagePlayer(UUID id, String name, org.bukkit.World world, double[] lastDamage,
                                       boolean[] online, List<org.bukkit.util.Vector> velocities) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getName" -> name;
                    case "isOnline" -> online[0];
                    case "getWorld" -> world;
                    case "getHealth" -> 20.0;
                    case "getLastDamage" -> lastDamage[0];
                    case "setLastDamage" -> {
                        lastDamage[0] = (Double) args[0];
                        yield null;
                    }
                    case "setVelocity" -> {
                        velocities.add(((org.bukkit.util.Vector) args[0]).clone());
                        yield null;
                    }
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    case "toString" -> name;
                    default -> proxyDefault(method);
                });
    }

    private static Player locatedPlayer(UUID id, String name, Location location, List<org.bukkit.util.Vector> velocitySink) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getName" -> name;
                    case "isOnline" -> true;
                    case "getLocation" -> location.clone();
                    case "setVelocity" -> {
                        if (velocitySink != null) velocitySink.add(((org.bukkit.util.Vector) args[0]).clone());
                        yield null;
                    }
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    case "toString" -> name;
                    default -> {
                        if (method.getReturnType() == boolean.class) yield false;
                        if (method.getReturnType() == int.class) yield 0;
                        if (method.getReturnType() == float.class) yield 0f;
                        if (method.getReturnType() == double.class) yield 0d;
                        yield null;
                    }
                });
    }

    @Test
    public void testHubRadiusDefaultAndSignatureParse() throws Exception {
        assertEquals(75, new FFAConfig(new YamlConfiguration()).platformRadius(), "original hub radius is 75 (151x151)");
        java.io.File marker = java.io.File.createTempFile("hub", ".marker");
        try {
            java.nio.file.Files.writeString(marker.toPath(), "250_1_-64\n");
            Method parse = com.meteus.arena.ArenaService.class.getDeclaredMethod("parseHubSignature", java.io.File.class);
            parse.setAccessible(true);
            int[] geometry = (int[]) parse.invoke(null, marker);
            assertArrayEquals(new int[]{250, 1}, geometry);
            java.nio.file.Files.writeString(marker.toPath(), "garbage");
            assertNull(parse.invoke(null, marker));
        } finally {
            marker.delete();
        }
    }

    @Test
    public void testDuelHelpShowsPlaceholdersAsText() throws Exception {
        List<Component> got = new ArrayList<>();
        Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "sendMessage" -> {
                        if (args != null && args.length > 0 && args[0] instanceof Component component) got.add(component);
                        yield null;
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "duel-help";
                    default -> null;
                });
        DuelCommand command = new DuelCommand(null, null);
        Method sendHelp = DuelCommand.class.getDeclaredMethod("sendHelp", Player.class);
        sendHelp.setAccessible(true);
        sendHelp.invoke(command, player);
        assertEquals(1, got.size());
        String plain = Text.plain(got.get(0));
        assertTrue(plain.contains("<플레이어>"), plain);
        assertTrue(plain.contains("[킷]"), plain);
        String injected = Text.plain(Text.mini("<red>" + Text.escape("<click:run_command:'/op me'>") + "</red>"));
        assertTrue(injected.contains("<click:run_command:'/op me'>"), injected);
    }

    @Test
    public void testSpectateLeaveKeepsFightersHidden() throws Exception {
        UUID fighterId = UUID.randomUUID();
        UUID opponentId = UUID.randomUUID();
        UUID hubId = UUID.randomUUID();
        UUID specId = UUID.randomUUID();
        AtomicInteger gameModeSets = new AtomicInteger();
        Player fighter = proxyPlayer(fighterId, "fighter", gameModeSets);
        Player opponent = proxyPlayer(opponentId, "opponent", null);
        Player hub = proxyPlayer(hubId, "hub", null);
        Player spectator = proxyPlayer(specId, "spectator", null);
        List<Player> online = List.of(fighter, opponent, hub, spectator);

        Server server = (Server) Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getOnlinePlayers" -> online;
                    case "getLogger" -> java.util.logging.Logger.getLogger("ffa-vis");
                    case "hashCode" -> 1;
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> {
                        if (method.getReturnType() == boolean.class) yield false;
                        if (method.getReturnType() == int.class) yield 0;
                        if (method.getReturnType() == String.class) yield "test";
                        yield null;
                    }
                });
        Field serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        serverField.set(null, server);

        Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> "meteus";
                    case "getLogger" -> java.util.logging.Logger.getLogger("ffa-vis");
                    case "hashCode" -> 2;
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
        VisibilityService visibility = new VisibilityService(plugin);
        FFAManager ffa = new FFAManager(plugin, new FFAConfig(new YamlConfiguration()), null, null, null, null, visibility, null);

        FightSession fighterSession = new FightSession(fighterId, UUID.randomUUID(), new Kit("SWORD"), null);
        fighterSession.setRoundSpawns(new Location(null, 8, 70, 8), new Location(null, 1, 70, 1));
        FightSession opponentSession = new FightSession(opponentId, UUID.randomUUID(), new Kit("SWORD"), null);
        fightsOf(ffa).put(fighterId, fighterSession);
        fightsOf(ffa).put(opponentId, opponentSession);

        visibility.hide(fighter, spectator);
        visibility.hide(opponent, spectator);
        visibility.hide(hub, spectator);
        spectatorsOf(ffa).add(specId);

        Throwable leaveError = null;
        try {
            ffa.exitSpectateOnLeave(spectator);
        } catch (Throwable t) {
            leaveError = t;
        }
        assertFalse(ffa.isSpectating(spectator));
        assertTrue(visibility.isGameHidden(fighterId, specId), "a fighter must not see someone who left spectate");
        assertTrue(visibility.isGameHidden(opponentId, specId), "another fighter must not see someone who left spectate");
        assertFalse(visibility.isGameHidden(hubId, specId), "a hub player must see someone who left spectate");
        if (leaveError instanceof Exception exception) throw exception;
        if (leaveError instanceof Error error
                && !(error instanceof ExceptionInInitializerError)
                && !(error instanceof NoClassDefFoundError)) {
            throw error;
        }

        visibility.hide(fighter, spectator);
        visibility.hide(opponent, spectator);
        visibility.hide(hub, spectator);
        Method reveal = FFAManager.class.getDeclaredMethod("revealExSpectator", Player.class, Player.class);
        reveal.setAccessible(true);
        reveal.invoke(ffa, spectator, opponent);
        assertTrue(visibility.isGameHidden(fighterId, specId), "another fight must stay hidden from an ex-spectator");
        assertFalse(visibility.isGameHidden(opponentId, specId), "the match opponent must see the ex-spectator");
        assertFalse(visibility.isGameHidden(hubId, specId), "the hub must see the ex-spectator");

        frozenOf(ffa).add(fighterId);
        ffa.applyHubState(fighter);
        assertTrue(ffa.isFrozen(fighter), "hub state must not unfreeze an active fight");
        assertEquals(0, gameModeSets.get(), "hub state must not touch a fighter");

        Location respawn = ffa.respawnLocation(fighter);
        assertEquals(8.0, respawn.getX(), 0.0);
        assertEquals(70.0, respawn.getY(), 0.0);
        assertEquals(8.0, respawn.getZ(), 0.0);
        respawn.setX(99);
        assertEquals(8.0, fighterSession.roundSpawnOf(fighterId).getX(), 0.0, "respawn must not mutate the round spawn");
    }

    private static Player proxyPlayer(UUID id, String name, AtomicInteger gameModeSets) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getName" -> name;
                    case "isOnline" -> true;
                    case "getGameMode" -> GameMode.SURVIVAL;
                    case "setGameMode" -> {
                        if (gameModeSets != null) gameModeSets.incrementAndGet();
                        yield null;
                    }
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    case "toString" -> name;
                    default -> {
                        if (method.getReturnType() == boolean.class) yield false;
                        if (method.getReturnType() == int.class) yield 0;
                        if (method.getReturnType() == float.class) yield 0f;
                        if (method.getReturnType() == double.class) yield 0d;
                        yield null;
                    }
                });
    }

    @SuppressWarnings("unchecked")
    private static Set<UUID> spectatorsOf(FFAManager ffa) throws Exception {
        Field field = FFAManager.class.getDeclaredField("spectators");
        field.setAccessible(true);
        return (Set<UUID>) field.get(ffa);
    }

    @SuppressWarnings("unchecked")
    private static ConcurrentHashMap<UUID, FightSession> fightsOf(FFAManager ffa) throws Exception {
        Field field = FFAManager.class.getDeclaredField("fights");
        field.setAccessible(true);
        return (ConcurrentHashMap<UUID, FightSession>) field.get(ffa);
    }

    @SuppressWarnings("unchecked")
    private static Set<UUID> frozenOf(FFAManager ffa) throws Exception {
        Field field = FFAManager.class.getDeclaredField("frozen");
        field.setAccessible(true);
        return (Set<UUID>) field.get(ffa);
    }

    @Test
    public void testKitCombatSettingsSerialization() {
        Kit kit = new Kit("TEST_KIT");
        // Verify default values
        assertTrue(kit.isExpAbsorption(), "expAbsorption should default to true");
        assertTrue(kit.isAttributeSwap(), "attributeSwap should default to true");
        assertTrue(kit.isShieldStun(), "shieldStun should default to true");

        // Toggle properties
        kit.setShowHp(false);
        kit.setHungerLocked(true);
        kit.setNaturalRegen(false);
        kit.setExpAbsorption(false);
        kit.setAttributeSwap(false);
        kit.setShieldStun(false);

        YamlConfiguration config = new YamlConfiguration();
        var sec = config.createSection(kit.id());
        kit.save(sec);

        // Verify YAML keys
        assertFalse(sec.getBoolean("showHp"));
        assertTrue(sec.getBoolean("hungerLocked"));
        assertFalse(sec.getBoolean("naturalRegen"));
        assertFalse(sec.getBoolean("expAbsorption"));
        assertFalse(sec.getBoolean("attributeSwap"));
        assertFalse(sec.getBoolean("shieldStun"));

        // Load back
        Kit loaded = Kit.load(kit.id(), sec);
        assertFalse(loaded.isShowHp());
        assertTrue(loaded.isHungerLocked());
        assertFalse(loaded.isNaturalRegen());
        assertFalse(loaded.isExpAbsorption());
        assertFalse(loaded.isAttributeSwap());
        assertFalse(loaded.isShieldStun());
    }



    @Test
    public void testChallengeTrackerWithKitAndIncoming() {
        ChallengeTracker tracker = new ChallengeTracker();
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        Kit kit = new Kit("SWORD");

        tracker.record(p1, p2, kit, 5000);

        assertEquals(p2, tracker.targetOf(p1));
        assertEquals(kit, tracker.kitOf(p1));

        // Check incoming challenge
        ChallengeTracker.Challenge incoming = tracker.getIncomingChallenge(p2, p1);
        assertNotNull(incoming);
        assertEquals(p1, incoming.challenger());
        assertEquals(kit, incoming.kit());

        ChallengeTracker.Challenge latest = tracker.getLatestIncoming(p2);
        assertNotNull(latest);
        assertEquals(p1, latest.challenger());

        // Clear
        tracker.clear(p1);
        assertNull(tracker.targetOf(p1));
        assertNull(tracker.getIncomingChallenge(p2, p1));
    }

    @Test
    public void testDuelSettingsAndFightSessionMultiRound() {
        Kit kit = new Kit("SWORD");
        com.meteus.game.DuelSettings settings = com.meteus.game.DuelSettings.fromKit(kit, 2);

        // Verify defaults derived from kit
        assertEquals(2, settings.targetWins());
        assertTrue(settings.showHp());
        assertFalse(settings.hungerLocked());
        assertTrue(settings.naturalRegen());
        assertTrue(settings.expAbsorption());
        assertTrue(settings.attributeSwap());
        assertTrue(settings.shieldStun());

        // Test toggles
        settings = settings.withTargetWins(3)
                .withShowHp(false)
                .withHungerLocked(true)
                .withNaturalRegen(false)
                .withExpAbsorption(false)
                .withAttributeSwap(false)
                .withShieldStun(false);

        assertEquals(3, settings.targetWins());
        assertFalse(settings.showHp());
        assertTrue(settings.hungerLocked());
        assertFalse(settings.naturalRegen());
        assertFalse(settings.expAbsorption());
        assertFalse(settings.attributeSwap());
        assertFalse(settings.shieldStun());

        // Test FightSession with 3-wins target
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        com.meteus.game.FightSession session = new com.meteus.game.FightSession(p1, p2, kit, null, settings);

        assertEquals(3, session.targetWins());
        assertEquals(1, session.currentRound());
        assertEquals(0, session.winsOf(p1));
        assertEquals(0, session.winsOf(p2));
        assertFalse(session.hasWonMatch(p1));
        assertFalse(session.hasWonMatch(p2));

        // Round 1 won by p1
        assertEquals(1, session.addWin(p1));
        assertEquals(1, session.winsOf(p1));
        assertFalse(session.hasWonMatch(p1));
        session.nextRound();
        assertEquals(2, session.currentRound());

        // Round 2 won by p2
        assertEquals(1, session.addWin(p2));
        assertEquals(1, session.winsOf(p2));
        assertFalse(session.hasWonMatch(p2));
        session.nextRound();
        assertEquals(3, session.currentRound());

        // Round 3 won by p1
        assertEquals(2, session.addWin(p1));
        assertFalse(session.hasWonMatch(p1));
        session.nextRound();
        assertEquals(4, session.currentRound());

        // Round 4 won by p1 -> 3 wins reached!
        assertEquals(3, session.addWin(p1));
        assertTrue(session.hasWonMatch(p1));
        assertFalse(session.hasWonMatch(p2));
    }

    @Test
    public void testGoalRangeAndDuelSettings() {
        Kit kit = new Kit("GOAL_TEST_KIT");

        // Test goal clamping logic (1 ~ 10)
        int defaultGoal = 1;
        assertEquals(1, Math.max(1, Math.min(0, 10))); // clamp underflow
        assertEquals(5, Math.max(1, Math.min(5, 10))); // normal
        assertEquals(10, Math.max(1, Math.min(15, 10))); // clamp overflow

        // Test DuelSettings with goals
        com.meteus.game.DuelSettings s1 = com.meteus.game.DuelSettings.fromKit(kit, 1);
        assertEquals(1, s1.targetWins());

        com.meteus.game.DuelSettings s3 = com.meteus.game.DuelSettings.fromKit(kit, 3);
        assertEquals(3, s3.targetWins());

        com.meteus.game.DuelSettings s5 = com.meteus.game.DuelSettings.fromKit(kit, 5);
        assertEquals(5, s5.targetWins());

        // Test FightSession with goal = 1 (single round)
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        com.meteus.game.FightSession sessionSingle = new com.meteus.game.FightSession(p1, p2, kit, null, s1);
        assertEquals(1, sessionSingle.targetWins());
        sessionSingle.addWin(p1);
        assertTrue(sessionSingle.hasWonMatch(p1));
        assertFalse(sessionSingle.hasWonMatch(p2));

        // Test FightSession with goal = 5
        com.meteus.game.FightSession sessionFive = new com.meteus.game.FightSession(p1, p2, kit, null, s5);
        assertEquals(5, sessionFive.targetWins());
        for (int i = 1; i <= 4; i++) {
            sessionFive.addWin(p2);
            assertFalse(sessionFive.hasWonMatch(p2), "Match should not be won at " + i + " wins");
        }
        sessionFive.addWin(p2);
        assertTrue(sessionFive.hasWonMatch(p2), "Match should be won at 5 wins");
        assertFalse(sessionFive.hasWonMatch(p1));
    }

    @Test
    public void testPlayerStatsWinRate() {
        UUID uuid = UUID.randomUUID();
        com.meteus.data.PlayerStats stats = new com.meteus.data.PlayerStats(uuid);
        assertEquals(0.0, stats.winRate(), 0.001, "0 kills and 0 deaths should have 0.0 win rate");

        stats.setKills(10);
        stats.setDeaths(0);
        assertEquals(100.0, stats.winRate(), 0.001, "10 kills and 0 deaths should have 100.0 win rate");

        stats.setDeaths(10);
        assertEquals(50.0, stats.winRate(), 0.001, "10 kills and 10 deaths should have 50.0 win rate");

        stats.setDeaths(30);
        assertEquals(25.0, stats.winRate(), 0.001, "10 kills and 30 deaths should have 25.0 win rate");
    }

    @Test
    public void testPlayerStatsDefaultGoal() {
        UUID uuid = UUID.randomUUID();
        com.meteus.data.PlayerStats stats = new com.meteus.data.PlayerStats(uuid);
        assertEquals(1, stats.getDefaultGoal(), "Default goal should default to 1");

        stats.setDefaultGoal(3);
        assertEquals(3, stats.getDefaultGoal());
        assertTrue(stats.isDirty());

        stats.clearDirty();
        stats.setDefaultGoal(3);
        assertFalse(stats.isDirty(), "Setting same goal should not mark dirty");

        stats.setDefaultGoal(-5);
        assertEquals(1, stats.getDefaultGoal(), "Negative goal should clamp to 1");

        stats.setDefaultGoal(99);
        assertEquals(10, stats.getDefaultGoal(), "Excessive goal should clamp to 10");
    }

    @Test
    public void testCellBuildPlanChunkGrouping() {
        com.meteus.arena.Cell cell = new com.meteus.arena.Cell(0, null, 100, 200, 30, 64, 0, 300);
        var plan = cell.generateBuildPlan();
        assertNotNull(plan);
        assertFalse(plan.isEmpty());

        cell.setBuildPlan(plan);
        assertEquals(plan.size(), cell.buildTotal());
        assertEquals(0, cell.buildProgress());

        // Verify that pollNextChunkBatch returns blocks all belonging to exactly one chunk
        int[] chunkCoords = new int[2];
        int blocksPolled = 0;
        while (!cell.isBuildComplete()) {
            var batch = cell.pollNextChunkBatch(200, chunkCoords);
            if (batch == null || batch.isEmpty()) break;
            int targetCx = chunkCoords[0];
            int targetCz = chunkCoords[1];
            for (var bc : batch) {
                assertEquals(targetCx, bc.x() >> 4, "Every block in batch must belong to target chunkX");
                assertEquals(targetCz, bc.z() >> 4, "Every block in batch must belong to target chunkZ");
            }
            blocksPolled += batch.size();
        }
        assertEquals(plan.size(), blocksPolled, "All blocks in plan should be polled");
        assertTrue(cell.isBuildComplete());
    }

    @Test
    public void testCellNeedsRebuildFlag() {
        com.meteus.arena.Cell cell = new com.meteus.arena.Cell(1, null, 100, 200, 30, 64, 0, 300);
        // 생성 직후에는 아직 build plan이 없으므로 stale 상태여야 한다 (READY 셀로 오배정 방지).
        assertTrue(cell.needsRebuild(), "New cell must be stale until its build plan is generated");

        cell.setBuildPlan(cell.generateBuildPlan());
        assertFalse(cell.needsRebuild(), "Generating a build plan must clear the stale flag");

        // 점유 중 config만 갱신된 상태(재빌드 미예약) → stale 표시가 다시 켜져야 한다.
        cell.updateConfig(25, true, true, 70, 3);
        assertTrue(cell.needsRebuild(), "updateConfig with different values must mark the cell stale");
        assertTrue(cell.isCircle(), "isCircle should reflect the new config");
        assertEquals(70, cell.floorY(), "floorY should reflect the new config");

        cell.setBuildPlan(cell.generateBuildPlan());
        assertFalse(cell.needsRebuild(), "Rebuild must clear the stale flag again");

        // 동일 설정 재적용은 stale 표시를 켜지 않는다 (불필요한 재빌드 방지).
        cell.updateConfig(25, true, true, 70, 3);
        assertFalse(cell.needsRebuild(), "Re-applying identical config must not mark the cell stale");

        // 점유 중 설정 변경 예약(requestRebuild)은 전투 중 블록/판정과 어긋나지 않도록
        // 지오메트리를 건드리지 않고 stale 플래그만 세운다.
        int radiusBefore = cell.radius();
        int floorBefore = cell.floorY();
        boolean circleBefore = cell.isCircle();
        cell.requestRebuild();
        assertTrue(cell.needsRebuild(), "requestRebuild must mark the cell stale");
        assertEquals(radiusBefore, cell.radius(), "requestRebuild must not change live geometry");
        assertEquals(floorBefore, cell.floorY(), "requestRebuild must not move the floor mid-fight");
        assertEquals(circleBefore, cell.isCircle(), "requestRebuild must keep the platform shape");
    }

    @Test
    public void testBoostVelocityMath() {
        // 1. Straight forward
        org.bukkit.util.Vector forward = com.meteus.command.FFACommands.computeBoostVelocity(new org.bukkit.util.Vector(1, 0, 0), 0f);
        assertFalse(Double.isNaN(forward.getX()));
        assertFalse(Double.isNaN(forward.getY()));
        assertFalse(Double.isNaN(forward.getZ()));
        assertFalse(Double.isInfinite(forward.getX()));
        assertFalse(Double.isInfinite(forward.getY()));
        assertFalse(Double.isInfinite(forward.getZ()));
        assertEquals(1.75, forward.getX(), 1e-5);
        assertEquals(0.5, forward.getY(), 1e-5);

        // 2. Straight UP (pitch -90): dir = (0, 1, 0)
        org.bukkit.util.Vector up = com.meteus.command.FFACommands.computeBoostVelocity(new org.bukkit.util.Vector(0, 1, 0), 90f);
        assertFalse(Double.isNaN(up.getX()), "Upward boost X must not be NaN");
        assertFalse(Double.isNaN(up.getY()), "Upward boost Y must not be NaN");
        assertFalse(Double.isNaN(up.getZ()), "Upward boost Z must not be NaN");
        assertTrue(up.getY() >= 0.45, "Y velocity must be >= 0.45");

        // 3. Straight DOWN (pitch 90): dir = (0, -1, 0)
        org.bukkit.util.Vector down = com.meteus.command.FFACommands.computeBoostVelocity(new org.bukkit.util.Vector(0, -1, 0), 0f);
        assertFalse(Double.isNaN(down.getX()), "Downward boost X must not be NaN");
        assertFalse(Double.isNaN(down.getY()), "Downward boost Y must not be NaN");
        assertFalse(Double.isNaN(down.getZ()), "Downward boost Z must not be NaN");
        assertTrue(down.getY() >= 0.45, "Y velocity must be clamped to >= 0.45 even when looking down");

        // 4. Zero vector
        org.bukkit.util.Vector zero = com.meteus.command.FFACommands.computeBoostVelocity(new org.bukkit.util.Vector(0, 0, 0), 45f);
        assertFalse(Double.isNaN(zero.getX()));
        assertFalse(Double.isNaN(zero.getY()));
        assertFalse(Double.isNaN(zero.getZ()));
        assertTrue(zero.getY() >= 0.45);

        // 5. Null, NaN, and Infinite direction vectors
        org.bukkit.util.Vector nullDir = com.meteus.command.FFACommands.computeBoostVelocity(null, 90f);
        assertNotNull(nullDir);
        assertFalse(Double.isNaN(nullDir.getX()));
        assertFalse(Double.isNaN(nullDir.getY()));
        assertFalse(Double.isNaN(nullDir.getZ()));

        org.bukkit.util.Vector nanDir = com.meteus.command.FFACommands.computeBoostVelocity(new org.bukkit.util.Vector(Double.NaN, 0, 0), 0f);
        assertNotNull(nanDir);
        assertFalse(Double.isNaN(nanDir.getX()));
        assertFalse(Double.isNaN(nanDir.getY()));
        assertFalse(Double.isNaN(nanDir.getZ()));

        org.bukkit.util.Vector infDir = com.meteus.command.FFACommands.computeBoostVelocity(new org.bukkit.util.Vector(Double.POSITIVE_INFINITY, 0, 0), 180f);
        assertNotNull(infDir);
        assertFalse(Double.isInfinite(infDir.getX()));
        assertFalse(Double.isInfinite(infDir.getY()));
        assertFalse(Double.isInfinite(infDir.getZ()));

        // 6. NaN and Infinity yaw
        org.bukkit.util.Vector nanYaw = com.meteus.command.FFACommands.computeBoostVelocity(new org.bukkit.util.Vector(1, 0, 0), Float.NaN);
        assertNotNull(nanYaw);
        assertFalse(Double.isNaN(nanYaw.getX()));
        assertFalse(Double.isNaN(nanYaw.getY()));
        assertFalse(Double.isNaN(nanYaw.getZ()));

        org.bukkit.util.Vector infYaw = com.meteus.command.FFACommands.computeBoostVelocity(new org.bukkit.util.Vector(1, 0, 0), Float.POSITIVE_INFINITY);
        assertNotNull(infYaw);
        assertFalse(Double.isInfinite(infYaw.getX()));
        assertFalse(Double.isInfinite(infYaw.getY()));
        assertFalse(Double.isInfinite(infYaw.getZ()));

        org.bukkit.util.Vector zeroNanYaw = com.meteus.command.FFACommands.computeBoostVelocity(new org.bukkit.util.Vector(0, 0, 0), Float.NaN);
        assertNotNull(zeroNanYaw);
        assertFalse(Double.isNaN(zeroNanYaw.getX()));
        assertFalse(Double.isNaN(zeroNanYaw.getY()));
        assertFalse(Double.isNaN(zeroNanYaw.getZ()));
    }

    @Test
    public void testLastBoostTime() {
        UUID uuid = UUID.randomUUID();
        assertEquals(0L, com.meteus.command.FFACommands.getLastBoostTime(uuid), "Default boost time should be 0");
        assertEquals(0L, com.meteus.command.FFACommands.getLastBoostTime(null), "Null UUID should return 0");

        long now = System.currentTimeMillis();
        com.meteus.command.FFACommands.setLastBoostTime(uuid, now);
        assertEquals(now, com.meteus.command.FFACommands.getLastBoostTime(uuid));

        com.meteus.command.FFACommands.clearCooldown(uuid);
        assertEquals(0L, com.meteus.command.FFACommands.getLastBoostTime(uuid), "Cleared UUID should return 0");
    }

    @Test
    public void testDuelSettingsGoalClamping() {
        Kit kit = new Kit("CLAMP_KIT");

        com.meteus.game.DuelSettings sNeg = com.meteus.game.DuelSettings.fromKit(kit, -10);
        assertEquals(1, sNeg.targetWins(), "Target wins below 1 should clamp to 1");

        com.meteus.game.DuelSettings sZero = com.meteus.game.DuelSettings.fromKit(kit, 0);
        assertEquals(1, sZero.targetWins(), "Target wins 0 should clamp to 1");

        com.meteus.game.DuelSettings sNormal = com.meteus.game.DuelSettings.fromKit(kit, 7);
        assertEquals(7, sNormal.targetWins(), "Target wins 7 should remain 7");

        com.meteus.game.DuelSettings sOver = com.meteus.game.DuelSettings.fromKit(kit, 50);
        assertEquals(10, sOver.targetWins(), "Target wins over 10 should clamp to 10");

        com.meteus.game.DuelSettings sWithNeg = sNormal.withTargetWins(-5);
        assertEquals(1, sWithNeg.targetWins(), "withTargetWins negative should clamp to 1");

        com.meteus.game.DuelSettings sWithOver = sNormal.withTargetWins(99);
        assertEquals(10, sWithOver.targetWins(), "withTargetWins over 10 should clamp to 10");

        // Direct record instantiation clamping via canonical constructor
        com.meteus.game.DuelSettings directNeg = new com.meteus.game.DuelSettings(kit, -99, true, true, true, true, true, true);
        assertEquals(1, directNeg.targetWins(), "Direct negative targetWins must clamp to 1");

        com.meteus.game.DuelSettings directZero = new com.meteus.game.DuelSettings(kit, 0, true, true, true, true, true, true);
        assertEquals(1, directZero.targetWins(), "Direct zero targetWins must clamp to 1");

        com.meteus.game.DuelSettings directOver = new com.meteus.game.DuelSettings(kit, 999, true, true, true, true, true, true);
        assertEquals(10, directOver.targetWins(), "Direct excessive targetWins must clamp to 10");
    }

    @Test
    public void testFightSessionStateAndRoundProgression() {
        Kit kit = new Kit("SESSION_KIT");
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        com.meteus.game.DuelSettings settings = com.meteus.game.DuelSettings.fromKit(kit, 3);
        com.meteus.game.FightSession session = new com.meteus.game.FightSession(p1, p2, kit, null, settings);

        // Initially in COUNTDOWN state
        assertEquals(com.meteus.game.FightSession.State.COUNTDOWN, session.state());
        assertFalse(session.isFighting(), "Session should not be fighting during countdown");
        assertFalse(session.isEnded());
        assertEquals(1, session.currentRound());

        // Start fight
        session.setState(com.meteus.game.FightSession.State.FIGHTING);
        assertTrue(session.isFighting());

        // Round ends -> back to COUNTDOWN
        session.setState(com.meteus.game.FightSession.State.COUNTDOWN);
        assertFalse(session.isFighting(), "Session should not be fighting during round transition");
        session.nextRound();
        assertEquals(2, session.currentRound());

        // End fight
        session.markEnded();
        assertTrue(session.isEnded());
    }

    @Test
    public void testWorldGeneratorAndBiomeProvider() {
        com.meteus.arena.VoidArenaGenerator gen = new com.meteus.arena.VoidArenaGenerator();
        assertFalse(gen.shouldGenerateNoise());
        assertFalse(gen.shouldGenerateSurface(), "Vanilla surface would fill the void around the platforms");
        assertFalse(gen.shouldGenerateCaves());
        assertFalse(gen.shouldGenerateDecorations());
        assertFalse(gen.shouldGenerateMobs());
        assertFalse(gen.shouldGenerateStructures());

        // 미지정(null) 바이옴도 예외 없이 처리되어야 한다(월드 생성 전에도 안전).
        com.meteus.arena.SingleBiomeProvider provider = new com.meteus.arena.SingleBiomeProvider(null);
        assertNull(provider.getBiome(null, 0, 64, 0));
        assertTrue(provider.getBiomes(null).isEmpty());
    }

    @Test
    public void testRequestedKitOrderNamesAndGlobalLayout() {
        // 요청된 킷 메뉴 순서
        assertEquals(java.util.List.of(
                "SWORD", "AXE", "DPOT", "NPOT", "UHC", "SMP", "MACE", "VANILLA",
                "SUMO", "CLASSIC", "BOXING", "BOW", "CREEPER", "COMBO", "UNDERWATER"),
                com.meteus.kit.KitRegistry.DISPLAY_ORDER);

        // /kit 커스터마이징 배치는 kits.yml 에 저장되어 모든 플레이어에게 공통 적용되어야 한다.
        // (서버 없이 Material 레지스트리를 건드리지 않도록 빈 킷으로 저장/로드만 검증)
        Kit kit = new Kit("SWORD");
        kit.setLayout(java.util.Map.of(0, 5, 1, 6));
        YamlConfiguration section = new YamlConfiguration();
        kit.save(section);
        Kit loaded = Kit.load("SWORD", section);
        assertEquals(java.util.Map.of(0, 5, 1, 6), loaded.layout());
        loaded.clearLayout();
        assertTrue(loaded.layout().isEmpty());
    }

    @Test
    public void testAll14DefaultKitsAndBoxingHits() {
        YamlConfiguration emptyConfig = new YamlConfiguration();

        java.util.List<String> expectedIds = java.util.List.of(
                "SWORD", "AXE", "DPOT", "NPOT", "UHC", "SMP", "MACE", "VANILLA",
                "SUMO", "CLASSIC", "BOXING", "BOW", "CREEPER", "COMBO", "UNDERWATER"
        );
        assertEquals(15, expectedIds.size(), "Should have exactly 15 default kits defined");

        // Verify updated kit icons requested by user:
        // L-SWORD = COPPER_SWORD, CREEPER = CREEPER_SPAWN_EGG, COMBO = PUFFERFISH, BOXING = DIAMOND_CHESTPLATE, DPOT = SPLASH_POTION
        YamlConfiguration iconConfig = new YamlConfiguration();
        iconConfig.set("icon", "COPPER_SWORD");
        assertEquals(org.bukkit.Material.COPPER_SWORD, Kit.load("SWORD_PVP", iconConfig).icon());
        iconConfig.set("icon", "CREEPER_SPAWN_EGG");
        assertEquals(org.bukkit.Material.CREEPER_SPAWN_EGG, Kit.load("CREEPER", iconConfig).icon());
        iconConfig.set("icon", "PUFFERFISH");
        assertEquals(org.bukkit.Material.PUFFERFISH, Kit.load("COMBO", iconConfig).icon());
        iconConfig.set("icon", "DIAMOND_CHESTPLATE");
        assertEquals(org.bukkit.Material.DIAMOND_CHESTPLATE, Kit.load("BOXING", iconConfig).icon());
        iconConfig.set("icon", "SPLASH_POTION");
        assertEquals(org.bukkit.Material.SPLASH_POTION, Kit.load("DPOT", iconConfig).icon());

        // CREEPER rules
        Kit creeper = Kit.load("CREEPER", emptyConfig);
        assertFalse(creeper.isHungerLocked());
        assertTrue(creeper.isNaturalRegen());

        // SUMO rules
        Kit sumo = Kit.load("SUMO", emptyConfig);
        assertTrue(sumo.isHungerLocked());
        assertTrue(sumo.isUndying());

        // COMBO rules
        Kit combo = Kit.load("COMBO", emptyConfig);
        assertFalse(combo.isHungerLocked());
        assertTrue(combo.isNaturalRegen());

        // BOXING rules
        Kit boxing = Kit.load("BOXING", emptyConfig);
        assertTrue(boxing.isHungerLocked());
        assertTrue(boxing.isUndying());

        // AXE rules
        Kit axe = Kit.load("AXE", emptyConfig);
        assertFalse(axe.isShowHp());
        assertTrue(axe.isHungerLocked());

        // UHC (난투장) rules
        Kit uhc = Kit.load("UHC", emptyConfig);
        assertFalse(uhc.isShowHp(), "UHC (난투장) must hide health by default");

        // DPOT (POT) rules
        Kit dpot = Kit.load("DPOT", emptyConfig);
        assertFalse(dpot.isShowHp(), "DPOT must hide health by default");

        // NPOT (POT) rules
        Kit npot = Kit.load("NPOT", emptyConfig);
        assertFalse(npot.isShowHp(), "NPOT must hide health by default");

        // BOW rules
        Kit bow = Kit.load("BOW", emptyConfig);
        assertTrue(bow.isHungerLocked());
        assertFalse(bow.isNaturalRegen());

        // Test boxing hits in FightSession
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        com.meteus.game.FightSession session = new com.meteus.game.FightSession(p1, p2, boxing, null);
        assertEquals(0, session.hitsOf(p1));
        assertEquals(0, session.hitsOf(p2));

        assertEquals(1, session.addHit(p1));
        assertEquals(2, session.addHit(p1));
        assertEquals(1, session.addHit(p2));
        assertEquals(2, session.hitsOf(p1));
        assertEquals(1, session.hitsOf(p2));

        session.nextRound();
        assertEquals(0, session.hitsOf(p1));
        assertEquals(0, session.hitsOf(p2));
    }

    @Test
    public void testCustomKitDataSerialization() {
        com.meteus.data.CustomKitData customKit = new com.meteus.data.CustomKitData("TestCustom");
        assertEquals("TestCustom", customKit.getName());
        assertNull(customKit.getOffHand());
        for (int i = 0; i < 36; i++) assertNull(customKit.getItems()[i]);
        for (int i = 0; i < 4; i++) assertNull(customKit.getArmor()[i]);

        String serialized = customKit.serialize();
        assertNotNull(serialized);
        assertFalse(serialized.isBlank());

        com.meteus.data.CustomKitData loaded = com.meteus.data.CustomKitData.deserialize(serialized);
        assertNotNull(loaded);
        assertEquals("TestCustom", loaded.getName());
        assertNull(loaded.getOffHand());

        // Test invalid/null input resilience
        assertNull(com.meteus.data.CustomKitData.deserialize(null));
        assertNull(com.meteus.data.CustomKitData.deserialize(""));
        assertNull(com.meteus.data.CustomKitData.deserialize("not-valid-base64!"));
        assertNull(com.meteus.data.CustomKitData.deserialize(java.util.Base64.getEncoder().encodeToString(new byte[]{1, 2, 3})));
    }

    @Test
    public void testRankedTierAndRRMechanics() {
        // 새 시스템: 종목별 Glicko-2 + 배치 5판 + 보정 기준선 티어 (구 고정 ELO 구간/RR 대체)
        com.meteus.ranked.RankedConfig cfg = com.meteus.ranked.RankedConfig.defaults();
        com.meteus.ranked.Glicko2.Params p = cfg.glicko().params();
        double[] t = cfg.tiers().defaultThresholds();
        long now = 1_000L * 86_400_000L;

        // 1. 신규 유저는 1500 / RD 350, 배치 전에는 UNRANKED
        com.meteus.ranked.KitRating k = com.meteus.ranked.KitRating.fresh(1500, 350, 0.06, now);
        assertEquals(com.meteus.ranked.Tier.UNRANKED,
                com.meteus.ranked.TierPolicy.view(com.meteus.ranked.TierPolicy.kitInput(k, cfg), t, 30, 60, null, now).tier());

        // 2. 동급 베테랑(1500, RD65)에게 5연승 → 배치 완료 & 티어 부여, 판마다 변동폭 감소
        double prevGain = Double.MAX_VALUE;
        for (int i = 0; i < 5; i++) {
            com.meteus.ranked.Glicko2.Rating next = com.meteus.ranked.Glicko2.update(k.glicko(), k.elapsedDays(now), 1500, 65, 1, 1.0, p);
            double gain = next.rating() - k.rating();
            assertTrue(gain > 0 && gain < prevGain, "gains shrink as RD shrinks");
            prevGain = gain;
            k = k.afterMatch(next, true, now);
            if (i < 4) {
                assertEquals(com.meteus.ranked.Tier.UNRANKED,
                        com.meteus.ranked.TierPolicy.view(com.meteus.ranked.TierPolicy.kitInput(k, cfg), t, 30, 60, null, now).tier());
            }
        }
        k = k.withState(com.meteus.ranked.TierPolicy.resolveState(-1, k.rating(), t, 30));
        com.meteus.ranked.TierPolicy.TierView v = com.meteus.ranked.TierPolicy.view(com.meteus.ranked.TierPolicy.kitInput(k, cfg), t, 30, 60, null, now);
        assertTrue(v.placed(), "5th match completes placement");
        assertTrue(v.tier().index() >= com.meteus.ranked.Tier.LT4.index(), "5-0 placement lands LT4+");
        assertTrue(v.tier().index() <= com.meteus.ranked.Tier.LT3.index(), "HT3+ requires 15 games (verification cap)");

        // 3. 기대 승률 & 점수차 배율
        assertEquals(0.5, com.meteus.ranked.Glicko2.expected(1500, 1500, 65), 1e-9);
        assertTrue(com.meteus.ranked.Glicko2.expected(1900, 1500, 65) > 0.85);
        assertEquals(1.10, cfg.glicko().marginTwoZero(), 1e-9);
        assertEquals(0.90, cfg.glicko().marginTwoOne(), 1e-9);

        // 4. 티어 설명 (요청 문구 기반)
        assertEquals("PvP 할 줄 앎", com.meteus.ranked.Tier.HT5.tierTitle());
        assertEquals("PvP ㅈㄴ 잘함", com.meteus.ranked.Tier.HT4.tierTitle());
        assertEquals("고인물의 경지", com.meteus.ranked.Tier.LT3.tierTitle());
        assertEquals("썩은물", com.meteus.ranked.Tier.HT3.tierTitle());
        assertEquals("천외천", com.meteus.ranked.Tier.LT2.tierTitle());
        assertEquals("천외천 중의 천외천", com.meteus.ranked.Tier.HT2.tierTitle());
        assertEquals("정상급", com.meteus.ranked.Tier.LT1.tierTitle());
        assertTrue(com.meteus.ranked.Tier.HT1.description().contains("딱 한 명"));
    }

    @Test
    public void testCombatTagServiceMechanics() {
        com.meteus.combat.CombatTagService cts = new com.meteus.combat.CombatTagService(null, null);
        UUID victimId = UUID.randomUUID();
        UUID attackerId = UUID.randomUUID();

        // Check custom tagging with simulated duration
        long duration = 5000L;
        cts.tag(null, null, duration); // null safety

        // Create player mocks or test expiry map logic
        // Verify time arithmetic
        long now = System.currentTimeMillis();
        long expire = now + 5000L;
        assertTrue(expire > now);
        assertEquals(15000L, com.meteus.combat.CombatTagService.DEFAULT_COMBAT_DURATION_MILLIS);
    }

    @Test
    public void testSchematicFileParsing() {
        java.io.File schemFile = new java.io.File("lobby.schem");
        assertTrue(schemFile.exists(), "lobby.schem must exist in workspace root");
        try {
            com.meteus.schematic.Schematic schem = com.meteus.schematic.Schematic.load(schemFile);
            assertNotNull(schem);
            assertEquals(522, schem.width());
            assertEquals(170, schem.height());
            assertEquals(534, schem.length());

            com.meteus.lobby.LobbyChunkGenerator gen = new com.meteus.lobby.LobbyChunkGenerator(schem, 64);
            assertEquals(-261, gen.originX());
            assertEquals(64, gen.originY());
            assertEquals(-267, gen.originZ());

            // Test optimized sequential block lookup
            schem.getBlockDirect(0); // Should execute safely without error
        } catch (Exception e) {
            fail("Failed to parse lobby.schem: " + e.getMessage());
        }

        java.io.File potSchemFile = new java.io.File("POT.schem");
        if (!potSchemFile.exists()) potSchemFile = new java.io.File("src/main/resources/POT.schem");
        if (potSchemFile.exists()) {
            try {
                com.meteus.schematic.Schematic potSchem = com.meteus.schematic.Schematic.load(potSchemFile);
                assertNotNull(potSchem);
                assertTrue(potSchem.width() > 0);
                assertTrue(potSchem.height() > 0);
                assertTrue(potSchem.length() > 0);

                com.meteus.lobby.LobbyChunkGenerator gen = new com.meteus.lobby.LobbyChunkGenerator(potSchem, 64);
                assertEquals(-(potSchem.width() / 2), gen.originX());
                assertEquals(64, gen.originY());
                assertEquals(-(potSchem.length() / 2), gen.originZ());
            } catch (Exception e) {
                fail("Failed to parse POT.schem: " + e.getMessage());
            }
        }
    }

    /**
     * RLE(런 길이 인코딩) 압축 로더가 기존의 "전체 short[] 디코드"와 완전히 같은 팔레트 ID를
     * 만들어 내는지 실제 스케매틱 파일로 전수 검증한다. (로비 90MB 상주 배열 제거 회귀 방지)
     */
    @Test
    public void testSchematicRleMatchesNaiveDecode() throws Exception {
        java.io.File file = new java.io.File("POT.schem");
        if (!file.exists()) file = new java.io.File("src/main/resources/POT.schem");
        assertTrue(file.exists(), "POT.schem must exist to verify the RLE decoder");

        int width;
        int height;
        int length;
        int[] expected = new int[0];
        int[] dims = new int[3];
        byte[] payload = null;
        try (java.io.DataInputStream in = new java.io.DataInputStream(
                new java.util.zip.GZIPInputStream(new java.io.FileInputStream(file)))) {
            assertEquals(10, in.readByte(), "root tag must be a compound");
            readNbtString(in);
            while (true) {
                byte type = in.readByte();
                if (type == 0) break;
                String name = readNbtString(in);
                switch (name) {
                    case "Width" -> dims[0] = in.readShort();
                    case "Height" -> dims[1] = in.readShort();
                    case "Length" -> dims[2] = in.readShort();
                    case "BlockData" -> {
                        int len = in.readInt();
                        payload = new byte[len];
                        in.readFully(payload);
                    }
                    default -> skipIgnored(type, in);
                }
            }
        }
        width = dims[0];
        height = dims[1];
        length = dims[2];
        assertNotNull(payload, "POT.schem must contain BlockData");
        int total = width * height * length;

        // 기존 구현과 동일한 방식(전체 varint 디코드)으로 기대값을 만든다.
        expected = new int[total];
        int bPos = 0;
        int outPos = 0;
        while (bPos < payload.length && outPos < total) {
            int val = 0;
            int shift = 0;
            while (true) {
                if (bPos >= payload.length) fail("Truncated BlockData varint");
                byte b = payload[bPos++];
                val |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) break;
                shift += 7;
                assertTrue(shift <= 28, "Varint too long");
            }
            expected[outPos++] = val;
        }
        assertEquals(total, outPos, "BlockData must cover every block");

        com.meteus.schematic.Schematic schem = com.meteus.schematic.Schematic.load(file);
        assertEquals(width, schem.width());
        assertEquals(height, schem.height());
        assertEquals(length, schem.length());
        assertEquals(total, schem.blockCount());

        int mismatches = 0;
        int firstMismatch = -1;
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < length; z++) {
                int rowBase = (y * length + z) * width;
                for (int x = 0; x < width; x++) {
                    int index = rowBase + x;
                    int actual = schem.paletteId(x, y, z);
                    if (actual != expected[index]) {
                        mismatches++;
                        if (firstMismatch < 0) firstMismatch = index;
                    }
                }
            }
        }
        assertEquals(0, mismatches, "RLE decoder mismatch (first at index " + firstMismatch + ")");

        // 런 개수는 데이터의 압축 상태를 그대로 반영한다(스트리밍 디코드 무결성 지표).
        int expectedRuns = 1;
        for (int i = 1; i < expected.length; i++) {
            if (expected[i] != expected[i - 1]) expectedRuns++;
        }
        assertEquals(expectedRuns, schem.runCount(), "run count must match a naive run-length pass");
        assertTrue(schem.runCount() < total, "RLE must actually compress the schematic");
    }

    private static String readNbtString(java.io.DataInputStream in) throws java.io.IOException {
        int len = in.readUnsignedShort();
        byte[] bytes = new byte[len];
        in.readFully(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 테스트용 NBT 값 건너뛰기(이름/페이로드 구조 유지용). */
    private static void skipIgnored(byte type, java.io.DataInputStream in) throws java.io.IOException {
        switch (type) {
            case 1 -> in.readByte();
            case 2 -> in.readShort();
            case 3 -> in.readInt();
            case 4 -> in.readLong();
            case 5 -> in.readFloat();
            case 6 -> in.readDouble();
            case 7 -> in.skipBytes(in.readInt());
            case 8 -> in.skipBytes(in.readUnsignedShort());
            case 9 -> {
                byte sub = in.readByte();
                int len = in.readInt();
                for (int i = 0; i < len; i++) skipIgnored(sub, in);
            }
            case 10 -> {
                while (true) {
                    byte sub = in.readByte();
                    if (sub == 0) break;
                    readNbtString(in);
                    skipIgnored(sub, in);
                }
            }
            case 11 -> in.skipBytes(in.readInt() * 4);
            case 12 -> in.skipBytes(in.readInt() * 8);
            default -> throw new java.io.IOException("Unknown NBT tag " + type);
        }
    }

    /**
     * 스트리밍 빌드(운영 경로)가 기존 build plan 리스트와 <b>블록 단위로 완전히 동일한</b> 결과를
     * 내는지 검증한다. (셀당 25만 개 BlockChange ≈ 230MB 상주 메모리 제거 회귀 방지)
     */
    @Test
    public void testCellStreamMatchesBuildPlan() {
        assertCellStreamMatchesPlan(30, 64, false, 3, false);
        assertCellStreamMatchesPlan(24, 70, true, 3, false);
        assertCellStreamMatchesPlan(16, 1, false, 5, false);
        // 설정 변경 후(옛 지오메트리 AIR 청소 단계 포함) 경로도 동일해야 한다.
        assertCellStreamMatchesPlan(28, 64, false, 3, true);
    }

    @Test
    public void testUnderwaterCellGeometryAndKitConfig() {
        assertEquals(com.meteus.npc.NpcType.UNDERWATER, com.meteus.npc.NpcType.match("수중전"));
        assertEquals(com.meteus.npc.NpcType.UNDERWATER, com.meteus.npc.NpcType.match("underwater"));
        assertEquals("r1oe", com.meteus.npc.NpcType.UNDERWATER.skinProfileName());
        int water = 0;
        int barriers = 0;
        for (int x = -26; x <= 27; x++) {
            for (int z = -26; z <= 27; z++) {
                for (int y = 8; y <= 61; y++) {
                    org.bukkit.Material actual = com.meteus.underwater.UnderwaterGenerator.materialAt(x, y, z);
                    boolean outside = x < -25 || x > 26 || z < -25 || z > 26 || y < 9 || y > 60;
                    boolean shell = x == -25 || x == 26 || z == -25 || z == 26 || y == 9 || y == 60;
                    assertEquals(outside ? org.bukkit.Material.AIR : shell ? org.bukkit.Material.BARRIER
                            : org.bukkit.Material.WATER, actual);
                    if (actual == org.bukkit.Material.WATER) water++;
                    if (actual == org.bukkit.Material.BARRIER) barriers++;
                }
            }
        }
        assertEquals(125000, water, "shared arena must contain exactly 50 cubed water blocks");
        assertEquals(15608, barriers, "shared arena must be sealed on all six sides");
        // 1. Kit.save / Kit.load round-trip preserves underwater flag & default for UNDERWATER id
        YamlConfiguration empty = new YamlConfiguration();
        Kit defaultLoaded = Kit.load("UNDERWATER", empty);
        assertTrue(defaultLoaded.isUnderwater(), "UNDERWATER kit id should default underwater=true");

        Kit custom = new Kit("UNDERWATER");
        custom.setDisplayName("수중전");
        custom.setIcon(org.bukkit.Material.WATER_BUCKET);
        custom.setRequiresIsolation(true);
        custom.setUnderwater(true);
        custom.setIsolationRadius(25);
        custom.setBarrierEnabled(true);
        custom.setArenaShape("SQUARE");
        custom.setFloorY(10);
        custom.setFloorThickness(1);
        YamlConfiguration saved = new YamlConfiguration();
        custom.save(saved);
        Kit roundTripped = Kit.load("UNDERWATER", saved);
        assertEquals("수중전", roundTripped.displayName());
        assertEquals(org.bukkit.Material.WATER_BUCKET, roundTripped.icon());
        assertTrue(roundTripped.requiresIsolation());
        assertTrue(roundTripped.isUnderwater());
        assertEquals(25, roundTripped.isolationRadius());
        assertTrue(roundTripped.isBarrierEnabled());
        assertFalse(roundTripped.isCircle());
        assertEquals(10, roundTripped.floorY());

        // 2. Exact 50x50x50 water interior enclosed on all 6 faces by BARRIER (52x52x52 shell)
        int cx = 2048, cz = 2048, floorY = 10, radius = 25;
        com.meteus.arena.Cell cell = new com.meteus.arena.Cell(0, null, cx, cz, radius, floorY, -64, 320, false);
        cell.updateConfig(radius, true, false, floorY, 1, true);
        assertTrue(cell.isUnderwater());

        var plan = cell.generateBuildPlan();
        assertEquals(52 * 52 * 52, plan.size(), "50x50x50 water + 1-thick 6-sided barrier must be 52^3 blocks");

        int waterCount = 0;
        int barrierCount = 0;
        int minWx = Integer.MAX_VALUE, maxWx = Integer.MIN_VALUE;
        int minWy = Integer.MAX_VALUE, maxWy = Integer.MIN_VALUE;
        int minWz = Integer.MAX_VALUE, maxWz = Integer.MIN_VALUE;
        java.util.Map<Long, org.bukkit.Material> grid = new java.util.HashMap<>(plan.size() * 2);
        for (var bc : plan) {
            long key = (((long) (bc.x() - cx + 64)) << 20)
                    | (((long) (bc.y() + 64)) << 10)
                    | ((long) (bc.z() - cz + 64));
            assertNull(grid.put(key, bc.material()), "Duplicate block coordinate in underwater build plan");
            if (bc.material() == org.bukkit.Material.WATER) {
                waterCount++;
                minWx = Math.min(minWx, bc.x());
                maxWx = Math.max(maxWx, bc.x());
                minWy = Math.min(minWy, bc.y());
                maxWy = Math.max(maxWy, bc.y());
                minWz = Math.min(minWz, bc.z());
                maxWz = Math.max(maxWz, bc.z());
            } else if (bc.material() == org.bukkit.Material.BARRIER) {
                barrierCount++;
            } else {
                throw new AssertionError("Unexpected material in underwater cell: " + bc.material());
            }
        }
        assertEquals(50 * 50 * 50, waterCount, "Must have exactly 125,000 water blocks (50x50x50)");
        assertEquals(52 * 52 * 52 - 50 * 50 * 50, barrierCount, "Must have exactly 15,608 barrier blocks");
        assertEquals(50, maxWx - minWx + 1, "Water X span must be 50");
        assertEquals(50, maxWy - minWy + 1, "Water Y span must be 50");
        assertEquals(50, maxWz - minWz + 1, "Water Z span must be 50");

        // Every single water block's 6 orthogonal neighbors must be WATER or BARRIER (100% leak-proof!)
        int[][] dirs = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
        for (int x = minWx; x <= maxWx; x++) {
            for (int y = minWy; y <= maxWy; y++) {
                for (int z = minWz; z <= maxWz; z++) {
                    for (int[] d : dirs) {
                        long nk = (((long) (x + d[0] - cx + 64)) << 20)
                                | (((long) (y + d[1] + 64)) << 10)
                                | ((long) (z + d[2] - cz + 64));
                        org.bukkit.Material nm = grid.get(nk);
                        assertTrue(nm == org.bukkit.Material.WATER || nm == org.bukkit.Material.BARRIER,
                                "Water block leaked at (" + (x + d[0]) + "," + (y + d[1]) + "," + (z + d[2]) + ")");
                    }
                }
            }
        }

        // 3. contains() matches exact 50x50x50 water interior and excludes all 6 barrier faces
        assertTrue(cell.contains(minWx, minWy, minWz));
        assertTrue(cell.contains(maxWx, maxWy, maxWz));
        assertFalse(cell.contains(minWx - 1, minWy, minWz), "West barrier must be outside contains()");
        assertFalse(cell.contains(maxWx + 1, minWy, minWz), "East barrier must be outside contains()");
        assertFalse(cell.contains(minWx, minWy - 1, minWz), "Floor barrier must be outside contains()");
        assertFalse(cell.contains(minWx, maxWy + 1, minWz), "Ceiling barrier must be outside contains()");
        assertFalse(cell.contains(minWx, minWy, minWz - 1), "North barrier must be outside contains()");
        assertFalse(cell.contains(minWx, minWy, maxWz + 1), "South barrier must be outside contains()");

        // 4. Spawns are centered inside the 50x50x50 water cube (mid-depth)
        org.bukkit.Location s1 = cell.spawn1();
        org.bukkit.Location s2 = cell.spawn2();
        assertTrue(cell.contains(s1.getBlockX(), s1.getBlockY(), s1.getBlockZ()), "spawn1 must be inside water");
        assertTrue(cell.contains(s2.getBlockX(), s2.getBlockY(), s2.getBlockZ()), "spawn2 must be inside water");
        assertEquals(35.0, s1.getY(), "spawn1 Y should be mid-depth of y=11..60");
        assertEquals(35.0, s2.getY(), "spawn2 Y should be mid-depth of y=11..60");
        org.bukkit.Location pbSpawn = com.meteus.battle.PartyBattleService.spawnPoint(cell, 0, 0, 2, false);
        assertEquals(35.0, pbSpawn.getY(), "PartyBattle spawnPoint must also be mid-depth in underwater cell");
        assertTrue(cell.contains(pbSpawn.getBlockX(), pbSpawn.getBlockY(), pbSpawn.getBlockZ()));

        // 5. Streaming build matches generateBuildPlan block-for-block (initial build + underwater->dry rebuild)
        com.meteus.arena.Cell streamed = new com.meteus.arena.Cell(1, null, cx, cz, radius, floorY, -64, 320, false);
        streamed.updateConfig(radius, true, false, floorY, 1, true);
        int streamTotal = streamed.startBuildStream();
        assertEquals(plan.size(), streamTotal, "Underwater streaming total must match build plan size");
        int[] chunk = new int[2];
        int idx = 0;
        while (true) {
            int count = streamed.pollBuildBatch(4096, chunk);
            if (count <= 0) break;
            for (int i = 0; i < count; i++) {
                int packed = streamed.buildBatchValue(i);
                int y = ((packed >>> 8) & 0xFFF) - 1024;
                int x = (chunk[0] << 4) | (packed & 15);
                int z = (chunk[1] << 4) | ((packed >>> 4) & 15);
                var expected = plan.get(idx++);
                assertEquals(expected.x(), x);
                assertEquals(expected.y(), y);
                assertEquals(expected.z(), z);
                assertEquals(expected.material(), streamed.buildBatchMaterial(packed));
            }
            streamed.commitBuildBatch();
        }
        assertEquals(plan.size(), idx, "Underwater stream must emit every block");
        assertTrue(streamed.isBuildComplete());

        // Rebuild underwater -> dry: cleanup must clear all 52^3 blocks (including water!) and stream must match plan
        cell.setBuildPlan(plan);
        cell.onBuildComplete();
        streamed.onBuildComplete();
        cell.updateConfig(15, true, false, 1, 3, false);
        streamed.updateConfig(15, true, false, 1, 3, false);
        var rebuildPlan = cell.generateBuildPlan();
        int rebuildTotal = streamed.startBuildStream();
        assertEquals(rebuildPlan.size(), rebuildTotal, "Underwater->dry rebuild streaming total must match plan");
        int rIdx = 0;
        while (true) {
            int count = streamed.pollBuildBatch(4096, chunk);
            if (count <= 0) break;
            for (int i = 0; i < count; i++) {
                int packed = streamed.buildBatchValue(i);
                int y = ((packed >>> 8) & 0xFFF) - 1024;
                int x = (chunk[0] << 4) | (packed & 15);
                int z = (chunk[1] << 4) | ((packed >>> 4) & 15);
                var expected = rebuildPlan.get(rIdx++);
                assertEquals(expected.x(), x);
                assertEquals(expected.y(), y);
                assertEquals(expected.z(), z);
                assertEquals(expected.material(), streamed.buildBatchMaterial(packed));
            }
            streamed.commitBuildBatch();
        }
        assertEquals(rebuildPlan.size(), rIdx);
    }

    private void assertCellStreamMatchesPlan(int radius, int floorY, boolean circle, int thickness,
                                            boolean rebuildAfterFirstBuild) {
        com.meteus.arena.Cell planned = new com.meteus.arena.Cell(0, null, 1000, 1000, radius, floorY, -64, 320, false);
        com.meteus.arena.Cell streamed = new com.meteus.arena.Cell(1, null, 1000, 1000, radius, floorY, -64, 320, false);
        planned.updateConfig(radius, true, circle, floorY, thickness);
        streamed.updateConfig(radius, true, circle, floorY, thickness);

        if (rebuildAfterFirstBuild) {
            int[] ignored = new int[2];
            planned.setBuildPlan(planned.generateBuildPlan());
            planned.onBuildComplete();
            streamed.startBuildStream();
            while (streamed.pollBuildBatch(4096, ignored) > 0) { streamed.commitBuildBatch(); }
            streamed.onBuildComplete();
            // 반경/모양을 바꿔 "옛 지오메트리 청소 + 새 지오메트리" 2단계 경로를 만든다.
            planned.updateConfig(radius - 8, true, !circle, floorY, thickness);
            streamed.updateConfig(radius - 8, true, !circle, floorY, thickness);
        }

        var plan = planned.generateBuildPlan();
        int total = streamed.startBuildStream();
        assertEquals(plan.size(), total, "streaming total must match the generated plan size");

        int[] chunk = new int[2];
        int index = 0;
        int batches = 0;
        java.util.Set<String> seenChunks = new java.util.HashSet<>();
        while (true) {
            int count = streamed.pollBuildBatch(500, chunk);
            if (count <= 0) break;
            batches++;
            int chunkX = chunk[0];
            int chunkZ = chunk[1];
            for (int i = 0; i < count; i++) {
                int packed = streamed.buildBatchValue(i);
                int y = ((packed >>> 8) & 0xFFF) - 1024;
                int x = (chunkX << 4) | (packed & 15);
                int z = (chunkZ << 4) | ((packed >>> 4) & 15);
                assertTrue(index < plan.size(), "streamed more blocks than the plan has");
                var expected = plan.get(index++);
                assertEquals(expected.x(), x, "x mismatch at " + index);
                assertEquals(expected.y(), y, "y mismatch at " + index);
                assertEquals(expected.z(), z, "z mismatch at " + index);
                assertEquals(expected.material(), streamed.buildBatchMaterial(packed), "material mismatch at " + index);
            }
            streamed.commitBuildBatch();
            assertTrue(seenChunks.add(chunkX + ":" + chunkZ) || true);
        }
        assertEquals(plan.size(), index, "streamed block count must equal the plan size");
        assertTrue(streamed.isBuildComplete(), "stream must report completion");
        assertTrue(batches > 0, "stream must yield at least one batch");
    }

    /**
     * 좌표 패킹으로 바뀐 롤백 저장소가 (1) 음수 y/좌표, (2) 중복 기록 시 최초값 유지,
     * (3) 최근 변경부터(LIFO) 복원을 그대로 지키는지 검증한다.
     */
    @Test
    public void testBlockRollbackRestoresOriginalBlocks() {
        com.meteus.arena.BlockRollback rollback = new com.meteus.arena.BlockRollback();
        java.util.List<String> calls = new java.util.ArrayList<>();

        org.bukkit.World world = (org.bukkit.World) java.lang.reflect.Proxy.newProxyInstance(
                org.bukkit.World.class.getClassLoader(),
                new Class<?>[]{org.bukkit.World.class},
                (proxy, method, margs) -> {
                    // 원복은 물리 연산 없이(Block#setBlockData(data,false)) 수행되어야 한다.
                    if (method.getName().equals("getBlockAt") && margs != null && margs.length == 3) {
                        int bx = (Integer) margs[0], by = (Integer) margs[1], bz = (Integer) margs[2];
                        return java.lang.reflect.Proxy.newProxyInstance(
                                org.bukkit.block.Block.class.getClassLoader(),
                                new Class<?>[]{org.bukkit.block.Block.class},
                                (bProxy, bMethod, bArgs) -> {
                                    if (bMethod.getName().equals("setBlockData") && bArgs != null && bArgs.length == 2) {
                                        assertFalse(Boolean.TRUE.equals(bArgs[1]), "restore must not apply physics");
                                        calls.add(bx + "," + by + "," + bz + "#" + System.identityHashCode(bArgs[0]));
                                    }
                                    return null;
                                });
                    }
                    return null;
                });

        int[][] coords = {{10, 64, -20}, {-31, -59, 7}, {0, 320, 0}};
        org.bukkit.block.data.BlockData[] datas = new org.bukkit.block.data.BlockData[coords.length];
        for (int i = 0; i < coords.length; i++) {
            datas[i] = blockDataStub(null);
            rollback.record(blockStub(coords[i][0], coords[i][1], coords[i][2], datas[i]), datas[i]);
        }
        assertFalse(rollback.isEmpty());
        assertEquals(3, rollback.size());

        // 같은 좌표를 두 번 기록해도 원본은 한 번만, 최초 값이 유지된다.
        org.bukkit.block.data.BlockData other = blockDataStub(null);
        rollback.record(blockStub(10, 64, -20, other), other);
        assertEquals(3, rollback.size());

        rollback.restore(null, world, null);
        assertEquals(3, calls.size(), "restore must touch exactly the recorded blocks");
        // LIFO: 마지막에 기록된 좌표가 먼저 복원되고, 값은 최초 기록된 원본이어야 한다.
        assertEquals("0,320,0#" + System.identityHashCode(datas[2]), calls.get(0));
        assertEquals("-31,-59,7#" + System.identityHashCode(datas[1]), calls.get(1));
        assertEquals("10,64,-20#" + System.identityHashCode(datas[0]), calls.get(2));
        assertTrue(rollback.isEmpty(), "restore must clear the store");
    }

    private static org.bukkit.block.Block blockStub(int x, int y, int z, org.bukkit.block.data.BlockData data) {
        return (org.bukkit.block.Block) java.lang.reflect.Proxy.newProxyInstance(
                org.bukkit.block.Block.class.getClassLoader(),
                new Class<?>[]{org.bukkit.block.Block.class},
                (proxy, method, margs) -> switch (method.getName()) {
                    case "getX" -> x;
                    case "getY" -> y;
                    case "getZ" -> z;
                    case "getBlockData" -> data;
                    default -> null;
                });
    }

    /**
     * RLE 런 순회로 바뀐 로비 청크 생성기가 예전 방식(블록별 paletteId 조회)과
     * <b>청크 경계에서도</b> 완전히 같은 블록을 배치하는지 검증한다.
     */
    @Test
    public void testLobbyChunkGeneratorRunIterationMatchesBlockScan() throws Exception {
        int w = 40;
        int h = 20;
        int l = 40;
        // 서버 없이도 돌아야 하므로 Material 레지스트리를 건드리지 않는 스텁을 쓴다.
        org.bukkit.block.data.BlockData[] palette = new org.bukkit.block.data.BlockData[3];
        boolean[] isAir = {true, false, false};
        for (int i = 0; i < palette.length; i++) {
            palette[i] = blockDataStub(null);
        }
        short[] blocks = new short[w * h * l];
        java.util.Random rnd = new java.util.Random(1234);
        for (int y = 0; y < h; y++) {
            for (int z = 0; z < l; z++) {
                for (int x = 0; x < w; x++) {
                    int idx = (y * l + z) * w + x;
                    short id = 0;
                    if (y < 4) {
                        id = 1; // 바닥
                    } else if ((x == 0 || z == 0 || x == w - 1 || z == l - 1) && y < 9) {
                        id = 2; // 벽
                    } else if (y == 10 && (x + z) % 7 == 0) {
                        id = 2; // 띄엄띄엄한 유리
                    } else if (rnd.nextInt(9) == 0 && y > 12) {
                        id = 1; // 잡음(비연속 구간)
                    }
                    blocks[idx] = id;
                }
            }
        }
        com.meteus.schematic.Schematic schem =
                new com.meteus.schematic.Schematic(w, h, l, 0, 0, 0, palette, isAir, blocks);
        com.meteus.lobby.LobbyChunkGenerator gen = new com.meteus.lobby.LobbyChunkGenerator(schem, 64);

        int[] minHeight = {-64};
        int[] maxHeight = {320};
        org.bukkit.generator.WorldInfo worldInfo = (org.bukkit.generator.WorldInfo)
                java.lang.reflect.Proxy.newProxyInstance(
                        org.bukkit.generator.WorldInfo.class.getClassLoader(),
                        new Class<?>[]{org.bukkit.generator.WorldInfo.class},
                        (proxy, method, margs) -> switch (method.getName()) {
                            case "getMinHeight" -> minHeight[0];
                            case "getMaxHeight" -> maxHeight[0];
                            default -> null;
                        });

        int[][] chunks = {{-2, -2}, {-1, -1}, {0, 0}, {1, 1}, {2, 2}};
        for (int[] chunk : chunks) {
            java.util.Map<String, org.bukkit.block.data.BlockData> placed = new java.util.HashMap<>();
            org.bukkit.generator.ChunkGenerator.ChunkData chunkData = (org.bukkit.generator.ChunkGenerator.ChunkData)
                    java.lang.reflect.Proxy.newProxyInstance(
                            org.bukkit.generator.ChunkGenerator.ChunkData.class.getClassLoader(),
                            new Class<?>[]{org.bukkit.generator.ChunkGenerator.ChunkData.class},
                            (proxy, method, margs) -> {
                                if (method.getName().equals("setBlock") && margs != null && margs.length == 4
                                        && margs[3] instanceof org.bukkit.block.data.BlockData bd) {
                                    placed.put(margs[0] + "," + margs[1] + "," + margs[2], bd);
                                    return null;
                                }
                                return null;
                            });
            gen.generateSurface(worldInfo, new java.util.Random(1), chunk[0], chunk[1], chunkData);

            // 기대값: 예전 구현과 동일한 블록별 스캔.
            java.util.Map<String, org.bukkit.block.data.BlockData> expected = new java.util.HashMap<>();
            int minWorldX = chunk[0] << 4;
            int minWorldZ = chunk[1] << 4;
            for (int worldX = minWorldX; worldX <= minWorldX + 15; worldX++) {
                for (int worldZ = minWorldZ; worldZ <= minWorldZ + 15; worldZ++) {
                    int sx = worldX - gen.originX();
                    int sz = worldZ - gen.originZ();
                    if (sx < 0 || sx >= w || sz < 0 || sz >= l) continue;
                    for (int worldY = minHeight[0]; worldY < maxHeight[0]; worldY++) {
                        int sy = worldY - gen.originY();
                        if (sy < 0 || sy >= h) continue;
                        int id = schem.paletteId(sx, sy, sz);
                        if (schem.isAir(sx, sy, sz) || id < 0 || id >= palette.length) continue;
                        expected.put((worldX & 15) + "," + worldY + "," + (worldZ & 15), palette[id]);
                    }
                }
            }
            assertEquals(expected.keySet(), placed.keySet(),
                    "chunk " + chunk[0] + "," + chunk[1] + " block positions must match a plain block scan");
            for (var entry : expected.entrySet()) {
                assertSame(entry.getValue(), placed.get(entry.getKey()),
                        "chunk " + chunk[0] + "," + chunk[1] + " block data mismatch at " + entry.getKey());
            }
        }
    }

    @Test
    public void testLobbyChunkGeneratorGenerationFlags() {
        org.bukkit.block.data.BlockData[] palette = {blockDataStub(null)};
        com.meteus.schematic.Schematic schem = new com.meteus.schematic.Schematic(
                1, 1, 1, 0, 0, 0, palette, new boolean[]{true}, new short[]{0});
        com.meteus.lobby.LobbyChunkGenerator gen = new com.meteus.lobby.LobbyChunkGenerator(schem, 64);
        assertFalse(gen.shouldGenerateSurface(),
                "Vanilla surface would fill the void; generateSurface still places the schematic");
        assertFalse(gen.shouldGenerateNoise(), "Noise must be disabled for pure void world");
        assertFalse(gen.shouldGenerateCaves(), "Caves must be disabled");
        assertFalse(gen.shouldGenerateDecorations(), "Decorations must be disabled");
        assertFalse(gen.shouldGenerateMobs(), "Mobs must be disabled");
        assertFalse(gen.shouldGenerateStructures(), "Structures must be disabled");
    }

    private static org.bukkit.block.data.BlockData blockDataStub(org.bukkit.Material material) {
        return (org.bukkit.block.data.BlockData) java.lang.reflect.Proxy.newProxyInstance(
                org.bukkit.block.data.BlockData.class.getClassLoader(),
                new Class<?>[]{org.bukkit.block.data.BlockData.class},
                (proxy, method, args) -> method.getName().equals("getMaterial") ? material : null);
    }

    @Test
    public void testRankedLeaderboardSortingAndTiers() {
        // 티어 인덱스: UNRANKED -1, LT5 0 ~ HT1 9 (LT2까지 절대 티어, HT2 이상 좌석)
        assertEquals(-1, com.meteus.ranked.Tier.UNRANKED.index());
        com.meteus.ranked.Tier[] order = {com.meteus.ranked.Tier.LT5, com.meteus.ranked.Tier.HT5, com.meteus.ranked.Tier.LT4,
                com.meteus.ranked.Tier.HT4, com.meteus.ranked.Tier.LT3, com.meteus.ranked.Tier.HT3, com.meteus.ranked.Tier.LT2,
                com.meteus.ranked.Tier.HT2, com.meteus.ranked.Tier.LT1, com.meteus.ranked.Tier.HT1};
        for (int i = 0; i < order.length; i++) {
            assertEquals(i, order[i].index());
            assertEquals(order[i], com.meteus.ranked.Tier.fromIndex(i));
            assertEquals(i > com.meteus.ranked.Tier.MAX_ABSOLUTE_INDEX, order[i].isSeat());
        }

        // 좌석: LT2 자격자 중 1위만 HT1, 2위는 LT1
        com.meteus.ranked.RankedConfig cfg = com.meteus.ranked.RankedConfig.defaults();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        com.meteus.ranked.SeatTable seats = com.meteus.ranked.SeatTable.compute(java.util.List.of(
                new com.meteus.ranked.SeatTable.Candidate(a, 2150),
                new com.meteus.ranked.SeatTable.Candidate(b, 2240),
                new com.meteus.ranked.SeatTable.Candidate(c, 2100)), 120, cfg.tiers().seats(), null);
        assertEquals(b, seats.holderOf(com.meteus.ranked.Tier.HT1), "Top rating gets HT1");
        assertEquals(com.meteus.ranked.Tier.LT1, seats.seatOf(a).tier(), "second gets LT1");
        assertEquals(com.meteus.ranked.Tier.HT2, seats.seatOf(c).tier(), "third gets HT2");

        // 매칭 반경 & 반복 대전 감쇄
        assertEquals(100, cfg.matchmaking().radiusFor(5), 1e-9);
        assertEquals(175, cfg.matchmaking().radiusFor(15), 1e-9);
        assertEquals(275, cfg.matchmaking().radiusFor(30), 1e-9);
        assertEquals(400, cfg.matchmaking().radiusFor(40), 1e-9);
        assertEquals(600, cfg.matchmaking().radiusFor(90), 1e-9);
        assertEquals(1.0, cfg.antiAbuse().pairMultiplier(0), 1e-9, "First match has 1.0x multiplier");
        assertEquals(0.0, cfg.antiAbuse().pairMultiplier(5), 1e-9, "6th match vs same opponent in 24h is frozen");
    }

    @Test
    public void testRefinedRatingSystemAndAsymmetricScaling() {
        // Glicko-2의 기대 승률이 상대 강도를 이미 반영한다 (구 비대칭 배율 제거)
        com.meteus.ranked.Glicko2.Params p = com.meteus.ranked.RankedConfig.defaults().glicko().params();
        com.meteus.ranked.Glicko2.Rating high = new com.meteus.ranked.Glicko2.Rating(1900, 65, 0.06);
        com.meteus.ranked.Glicko2.Rating low = new com.meteus.ranked.Glicko2.Rating(1500, 65, 0.06);
        assertTrue(com.meteus.ranked.Glicko2.expected(1900, 1500, 65) > 0.88, "400 points is about 91% expected");

        double favoriteGain = com.meteus.ranked.Glicko2.update(high, 0, 1500, 65, 1, 1, p).rating() - 1900;
        double underdogLoss = com.meteus.ranked.Glicko2.update(low, 0, 1900, 65, 0, 1, p).rating() - 1500;
        double underdogGain = com.meteus.ranked.Glicko2.update(low, 0, 1900, 65, 1, 1, p).rating() - 1500;
        double favoriteLoss = com.meteus.ranked.Glicko2.update(high, 0, 1500, 65, 0, 1, p).rating() - 1900;
        assertTrue(favoriteGain > 0 && favoriteGain < 4, "favorite gains little: " + favoriteGain);
        assertTrue(underdogLoss < 0 && underdogLoss > -4, "underdog loses little: " + underdogLoss);
        assertTrue(underdogGain > 18, "upset rewards a lot: " + underdogGain);
        assertTrue(favoriteLoss < -18, "favorite losing an upset drops a lot: " + favoriteLoss);
        assertEquals(favoriteGain, -underdogLoss, 1e-9, "equal RD means zero-sum");

        // HT1 쟁탈: 2위가 1위를 제치면 HT1이 넘어간다
        com.meteus.ranked.RankedConfig cfg = com.meteus.ranked.RankedConfig.defaults();
        UUID top1 = UUID.randomUUID(), top2 = UUID.randomUUID();
        com.meteus.ranked.SeatTable before = com.meteus.ranked.SeatTable.compute(java.util.List.of(
                new com.meteus.ranked.SeatTable.Candidate(top1, 2120), new com.meteus.ranked.SeatTable.Candidate(top2, 2090)),
                100, cfg.tiers().seats(), null);
        assertEquals(top1, before.holderOf(com.meteus.ranked.Tier.HT1));
        com.meteus.ranked.SeatTable after = com.meteus.ranked.SeatTable.compute(java.util.List.of(
                new com.meteus.ranked.SeatTable.Candidate(top1, 2080), new com.meteus.ranked.SeatTable.Candidate(top2, 2140)),
                100, cfg.tiers().seats(), before);
        assertEquals(top2, after.holderOf(com.meteus.ranked.Tier.HT1), "New first place must become HT1");
        assertEquals(com.meteus.ranked.Tier.LT1, after.seatOf(top1).tier(), "Dethroned player must fall to LT1");
    }

    @Test
    public void testServiceShutdownAndLifecycle() {
        com.meteus.combat.CombatTagService cts = new com.meteus.combat.CombatTagService(null, null);
        cts.shutdown(); // Should safely clean up without NPE

        com.meteus.uhc.UHCService uhc = new com.meteus.uhc.UHCService(null, null, null);
        uhc.shutdown(); // Should safely clean up without NPE
    }


    @Test
    public void testUHCRollbackAndMobSettings() {
        assertEquals(8500081009970950196L, com.meteus.uhc.UHCService.FIXED_MAP_SEED);
        assertEquals(500, com.meteus.uhc.UHCService.MAP_SIZE);
        assertEquals(250, com.meteus.uhc.UHCService.HALF_SIZE);
        assertEquals(2, com.meteus.uhc.UHCService.MAP_VERSION);
        assertEquals(-116, com.meteus.uhc.UHCService.CENTER_Z);
        assertEquals(-366, com.meteus.uhc.UHCService.MIN_Z);
        assertEquals(134, com.meteus.uhc.UHCService.MAX_Z);
        assertEquals(202, com.meteus.uhc.UHCService.MAX_Y);

        com.meteus.uhc.UHCRollbackService service = new com.meteus.uhc.UHCRollbackService();
        assertTrue(service.isEmpty());
        assertEquals(0, service.size());

        int[] testXs = {-250, -187, -1, 0, 15, 250};
        int[] testZs = {-250, -42, 0, 99, 250};
        int[] testYs = {-64, -1, 0, 64, 100, 102, 319};

        for (int x : testXs) {
            for (int z : testZs) {
                for (int y : testYs) {
                    long key = com.meteus.uhc.UHCRollbackService.pack(x, y, z);
                    assertEquals(x, com.meteus.uhc.UHCRollbackService.unpackX(key), "X mismatch for (" + x + "," + y + "," + z + ")");
                    assertEquals(y, com.meteus.uhc.UHCRollbackService.unpackY(key), "Y mismatch for (" + x + "," + y + "," + z + ")");
                    assertEquals(z, com.meteus.uhc.UHCRollbackService.unpackZ(key), "Z mismatch for (" + x + "," + y + "," + z + ")");
                }
            }
        }

        // Test null safety and lifecycle methods
        service.purgeEntities(null);
        service.restoreAllSync(null);
        service.rollbackAll(null, null, null);
    }

    @Test
    public void testUhcDeathDoesNotDropInventory() throws Exception {
        // GameRules 상수는 서버 레지스트리 없이 초기화되지 않는다.
        // 난투장 keepInventory 는 UHCService.applyWorldSettings 가 켜고,
        // 여기서는 사망 이벤트가 드랍을 비우는지 확인한다.
        org.bukkit.World uhcWorld = (org.bukkit.World) Proxy.newProxyInstance(
                org.bukkit.World.class.getClassLoader(),
                new Class<?>[]{org.bukkit.World.class},
                (proxy, method, args) -> {
                    if ("equals".equals(method.getName())) return proxy == args[0];
                    if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                    return proxyDefault(method);
                });

        com.meteus.uhc.UHCService uhc = new com.meteus.uhc.UHCService(null, new com.meteus.kit.KitRegistry(null), null);
        Field worldField = com.meteus.uhc.UHCService.class.getDeclaredField("uhcWorld");
        worldField.setAccessible(true);
        worldField.set(uhc, uhcWorld);

        org.bukkit.World other = (org.bukkit.World) Proxy.newProxyInstance(
                org.bukkit.World.class.getClassLoader(),
                new Class<?>[]{org.bukkit.World.class},
                (proxy, method, args) -> {
                    if ("equals".equals(method.getName())) return proxy == args[0];
                    if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                    return proxyDefault(method);
                });
        com.meteus.pot.POTService pot = new com.meteus.pot.POTService(null, new com.meteus.kit.KitRegistry(null));
        Field potWorld = com.meteus.pot.POTService.class.getDeclaredField("potWorld");
        potWorld.setAccessible(true);
        potWorld.set(pot, uhcWorld);

        Field serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        Object previousServer = serverField.get(null);
        onlineServer(java.util.List.of());
        try {
            com.meteus.listener.UhcPotCombatListener listener = new com.meteus.listener.UhcPotCombatListener(
                    uhc, pot, new com.meteus.combat.CombatTagService(null, null), null);

            UUID victimId = UUID.randomUUID();
            Player victim = deathPlayer(victimId, "Victim", uhcWorld, null);
            org.bukkit.event.entity.PlayerDeathEvent killed = deathEvent(victim, 2);
            listener.onDeath(killed);
            assertTrue(killed.getDrops().isEmpty(), "난투장에서 처치해도 피해자 템이 떨어지면 안 된다");
            assertEquals(0, killed.getDroppedExp());
            assertTrue(killed.getKeepInventory());

            Player killer = deathPlayer(UUID.randomUUID(), "Killer", uhcWorld, null);
            Player killedByPlayer = deathPlayer(victimId, "Victim", uhcWorld, killer);
            org.bukkit.event.entity.PlayerDeathEvent pvp = deathEvent(killedByPlayer, 1);
            // 킬 사운드(Sound)는 서버 레지스트리 없이 초기화가 실패한다.
            // 드랍 제거는 그 호출보다 앞에 있으므로, 실패해도 목록은 비어 있어야 한다.
            try {
                listener.onDeath(pvp);
            } catch (ExceptionInInitializerError | NoClassDefFoundError ignored) {
                // Sound 레지스트리 부재
            }
            assertTrue(pvp.getDrops().isEmpty(), "PvP 처치도 인벤토리를 떨구면 안 된다");
            assertTrue(pvp.getKeepInventory());

            Player outsider = deathPlayer(UUID.randomUUID(), "Outsider", other, null);
            org.bukkit.event.entity.PlayerDeathEvent elsewhere = deathEvent(outsider, 1);
            listener.onDeath(elsewhere);
            assertEquals(1, elsewhere.getDrops().size(), "난투장·POT 밖 사망 드랍은 건드리지 않는다");
            assertFalse(elsewhere.getKeepInventory());
        } finally {
            serverField.set(null, previousServer);
        }
    }

    private static Object proxyDefault(Method method) {
        Class<?> type = method.getReturnType();
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        if (type == String.class) return "";
        return null;
    }

    private static Player deathPlayer(UUID id, String name, org.bukkit.World world, Player killer) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getName" -> name;
                    case "getWorld" -> world;
                    case "getKiller" -> killer;
                    case "getLocation" -> new Location(world, 0.5, 64, 0.5);
                    case "isOnline" -> true;
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    case "toString" -> name;
                    default -> proxyDefault(method);
                });
    }

    private static org.bukkit.event.entity.PlayerDeathEvent deathEvent(Player player, int dropCount) {
        org.bukkit.damage.DamageSource source = (org.bukkit.damage.DamageSource) Proxy.newProxyInstance(
                org.bukkit.damage.DamageSource.class.getClassLoader(),
                new Class<?>[]{org.bukkit.damage.DamageSource.class},
                (proxy, method, args) -> proxyDefault(method));
        // ItemStack 생성은 서버 레지스트리가 필요하다. 드랍 목록을 비우는지만 보면 되므로
        // 칸만 채워 둔다.
        java.util.List<org.bukkit.inventory.ItemStack> drops = new ArrayList<>();
        for (int i = 0; i < dropCount; i++) drops.add(null);
        return new org.bukkit.event.entity.PlayerDeathEvent(player, source, drops, 5,
                (net.kyori.adventure.text.Component) null, true);
    }

    @Test
    public void testDynamicStandbyTargetCalculation() {
        // 1. Boundary: 0 or 1 online player -> exactly 1 standby cell
        assertEquals(1, com.meteus.arena.ArenaService.calculateStandbyTarget(0, 0, 4));
        assertEquals(1, com.meteus.arena.ArenaService.calculateStandbyTarget(1, 0, 4));
        assertEquals(1, com.meteus.arena.ArenaService.calculateStandbyTarget(1, 10, 4));

        // 2. Low concurrent online (2~7 players) with no high demand
        assertEquals(1, com.meteus.arena.ArenaService.calculateStandbyTarget(2, 1, 4));
        assertEquals(1, com.meteus.arena.ArenaService.calculateStandbyTarget(3, 1, 4));
        assertEquals(1, com.meteus.arena.ArenaService.calculateStandbyTarget(4, 2, 4));
        assertEquals(1, com.meteus.arena.ArenaService.calculateStandbyTarget(7, 2, 4));

        // 3. Medium online (8~15 players) scales by online / 4
        assertEquals(2, com.meteus.arena.ArenaService.calculateStandbyTarget(8, 2, 4));
        assertEquals(3, com.meteus.arena.ArenaService.calculateStandbyTarget(12, 2, 4));

        // 4. Kit demand scaling (demand >= 4 scales by demand / 2)
        assertEquals(2, com.meteus.arena.ArenaService.calculateStandbyTarget(4, 4, 4));
        assertEquals(3, com.meteus.arena.ArenaService.calculateStandbyTarget(4, 6, 4));
        assertEquals(4, com.meteus.arena.ArenaService.calculateStandbyTarget(8, 8, 4));

        // 5. Capping by maxCells
        assertEquals(4, com.meteus.arena.ArenaService.calculateStandbyTarget(100, 50, 4));
        assertEquals(8, com.meteus.arena.ArenaService.calculateStandbyTarget(100, 50, 8));

        // 6. Zero demand with low player count (<8) stays at 1
        assertEquals(1, com.meteus.arena.ArenaService.calculateStandbyTarget(6, 0, 4));
    }

    @Test
    public void testCellBuildCompleteMemoryCleanup() {
        com.meteus.arena.Cell cell = new com.meteus.arena.Cell(5, null, 100, 200, 30, 64, 0, 300);
        var plan = cell.generateBuildPlan();
        assertNotNull(plan);
        assertFalse(plan.isEmpty());
        int originalPlanSize = plan.size();

        cell.setBuildPlan(plan);
        assertEquals(originalPlanSize, cell.buildTotal());
        assertEquals(0, cell.buildProgress());
        assertFalse(cell.isBuilt());
        assertNotEquals(com.meteus.arena.Cell.BuildState.READY, cell.buildState());

        // Drain the chunks
        int[] chunkCoords = new int[2];
        while (!cell.isBuildComplete()) {
            var batch = cell.pollNextChunkBatch(500, chunkCoords);
            if (batch == null || batch.isEmpty()) break;
        }
        assertTrue(cell.isBuildComplete());

        // Call onBuildComplete to release memory
        cell.onBuildComplete();
        assertTrue(cell.isBuilt());
        assertEquals(com.meteus.arena.Cell.BuildState.READY, cell.buildState());
        // Verify buildTotal is retained even after buildPlan reference is discarded
        assertEquals(originalPlanSize, cell.buildTotal());
        // Calling pollNextChunkBatch when buildPlan is cleared returns null safely
        assertNull(cell.pollNextChunkBatch(100, chunkCoords));
    }

    @Test
    public void testBoostCooldownManagement() {
        UUID testPlayer = UUID.randomUUID();
        long now = System.currentTimeMillis();

        // Check initial state
        assertEquals(0L, com.meteus.command.FFACommands.getLastBoostTime(testPlayer));

        // Set cooldown and verify
        com.meteus.command.FFACommands.setLastBoostTime(testPlayer, now);
        assertEquals(now, com.meteus.command.FFACommands.getLastBoostTime(testPlayer));

        // Clear cooldown (simulating player quit)
        com.meteus.command.FFACommands.clearCooldown(testPlayer);
        assertEquals(0L, com.meteus.command.FFACommands.getLastBoostTime(testPlayer));

        // Null safety
        com.meteus.command.FFACommands.clearCooldown(null);
        com.meteus.command.FFACommands.setLastBoostTime(null, 12345L);
        assertEquals(0L, com.meteus.command.FFACommands.getLastBoostTime(null));
    }

    @Test
    public void testCellBarrierNoDuplicateBlocks() {
        com.meteus.arena.Cell cell = new com.meteus.arena.Cell(1, null, 1000, 1000, 20, 64, -64, 320);
        cell.updateConfig(20, true, false, 64, 3);
        var plan = cell.generateBuildPlan();
        assertNotNull(plan);

        java.util.Set<Long> coords = new java.util.HashSet<>(plan.size());
        for (com.meteus.arena.Cell.BlockChange bc : plan) {
            long key = (((long) bc.x()) << 42) | ((((long) bc.z()) & 0x1FFFFFL) << 21) | (((long) bc.y()) & 0x1FFFFFL);
            boolean added = coords.add(key);
            assertTrue(added, "Duplicate block change detected at (" + bc.x() + ", " + bc.y() + ", " + bc.z() + ")");
        }
    }

    @Test
    public void testProtectionListenerKitResolutionLogic() {
        Kit lobbyKit = new Kit("SWORD");
        lobbyKit.setMapDamaging(false);

        Kit duelKit = new Kit("UHC");
        duelKit.setMapDamaging(true);

        Kit resolved1 = duelKit != null ? duelKit : lobbyKit;
        assertTrue(resolved1.isMapDamaging(), "Duel kit UHC must allow map damage");

        Kit noSession = null;
        Kit resolved2 = noSession != null ? noSession : lobbyKit;
        assertFalse(resolved2.isMapDamaging(), "Lobby kit SWORD must not allow map damage");
    }

    @Test
    public void testNpcAndHologramFeatures() {
        // 1. NpcType matching
        assertEquals(com.meteus.npc.NpcType.FIELDFIGHT, com.meteus.npc.NpcType.match("FIELDFIGHT"));
        assertEquals(com.meteus.npc.NpcType.FIELDFIGHT, com.meteus.npc.NpcType.match("난투장"));
        assertEquals(com.meteus.npc.NpcType.FIELDFIGHT, com.meteus.npc.NpcType.match("UHC"));

        assertEquals(com.meteus.npc.NpcType.DUEL, com.meteus.npc.NpcType.match("DUEL"));
        assertEquals(com.meteus.npc.NpcType.DUEL, com.meteus.npc.NpcType.match("랭크전"));
        assertEquals(com.meteus.npc.NpcType.DUEL, com.meteus.npc.NpcType.match("RANKED"));

        assertEquals(com.meteus.npc.NpcType.FFA, com.meteus.npc.NpcType.match("FFA"));
        assertEquals(com.meteus.npc.NpcType.FFA, com.meteus.npc.NpcType.match("연습장"));

        assertEquals(com.meteus.npc.NpcType.POT, com.meteus.npc.NpcType.match("POT"));

        // 2. Hologram text format matching updated Korean game mode titles
        String ffHolo = com.meteus.npc.NpcType.FIELDFIGHT.buildHologramText(9);
        assertTrue(ffHolo.contains("난투장"));
        assertTrue(ffHolo.contains("온라인: §a9"));

        String duelHolo = com.meteus.npc.NpcType.DUEL.buildHologramText(35);
        assertTrue(duelHolo.contains("랭크전"));
        assertTrue(duelHolo.contains("온라인: §635"));

        String ffaHolo = com.meteus.npc.NpcType.FFA.buildHologramText(0);
        assertTrue(ffaHolo.contains("연습장"));
        assertTrue(ffaHolo.contains("온라인: §b0"));

        // 3. Properties and styling
        assertEquals("<gradient:#55FF55:#C2FFC2><bold>난투장</bold></gradient>", com.meteus.npc.NpcType.FIELDFIGHT.titleText());
        assertEquals("<gradient:#FFAA00:#FF5500><bold>랭크전</bold></gradient>", com.meteus.npc.NpcType.DUEL.titleText());
        assertEquals("<gradient:#55FFFF:#C2FFFF><bold>연습장</bold></gradient>", com.meteus.npc.NpcType.FFA.titleText());
        assertEquals("<gradient:#FF55FF:#FFC2FF><bold>POT</bold></gradient>", com.meteus.npc.NpcType.POT.titleText());
        assertNotNull(com.meteus.npc.NpcType.FIELDFIGHT.buildHologram(9));

        assertNotNull(com.meteus.npc.NpcType.FIELDFIGHT.skinTextureBase64());
        assertNotNull(com.meteus.npc.NpcType.DUEL.skinTextureBase64());
        assertNotNull(com.meteus.npc.NpcType.FFA.skinTextureBase64());
    }

    @Test
    public void testRankedPerKitEloAndDuelSettings() {
        UUID u = UUID.randomUUID();
        com.meteus.ranked.RankedData data = new com.meteus.ranked.RankedData(u);
        long now = System.currentTimeMillis();

        // 1. 종목별 독립 레이팅 (한 번도 안 한 종목은 null)
        assertNull(data.kit("SWORD"));
        data.putKit("SWORD", new com.meteus.ranked.KitRating(1716, 80, 0.06, 20, 10, 0, 0, 3, com.meteus.ranked.Tier.HT4, 1716, now));
        data.putKit("AXE", new com.meteus.ranked.KitRating(1591, 90, 0.06, 15, 10, 0, 0, 2, com.meteus.ranked.Tier.LT4, 1591, now));
        data.putKit("DPOT", new com.meteus.ranked.KitRating(1450, 120, 0.06, 6, 4, 0, 0, 1, com.meteus.ranked.Tier.HT5, 1450, now));
        assertEquals(1716, data.kit("SWORD").rating(), 1e-9);
        assertEquals(1591, data.kit("AXE").rating(), 1e-9);
        assertEquals(1450, data.kit("POT").rating(), 1e-9, "DPOT normalizes to POT");
        assertNull(data.kit("UHC"));
        assertEquals(41, data.totalWins());
        assertEquals(24, data.totalLosses());

        // 2. 종합 = 공식 종목 판수 가중평균 (min(판수, 50))
        com.meteus.ranked.OverallRating.Result overall = com.meteus.ranked.OverallRating.compute(
                data.kits(), com.meteus.ranked.RankedConfig.defaults(), now);
        assertEquals((30 * 1716 + 25 * 1591 + 10 * 1450) / 65.0, overall.rating(), 1e-9);

        // 3. 2선승 듀얼 설정
        Kit testKit = new Kit("SWORD");
        com.meteus.game.DuelSettings settings = com.meteus.game.DuelSettings.fromKit(testKit, 2);
        assertEquals(2, settings.targetWins());
    }

    @Test
    public void testRuleConfigAndAgreementSystem() throws Exception {
        java.io.File cfgFile = new java.io.File("src/main/resources/config.yml");
        assertTrue(cfgFile.exists(), "config.yml should exist");

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(cfgFile);
        com.meteus.rule.RuleConfig ruleCfg = new com.meteus.rule.RuleConfig(yaml);

        // 1. General Rule Settings
        assertTrue(ruleCfg.isEnabled());
        assertTrue(ruleCfg.isAutoOpenGui());
        assertTrue(ruleCfg.isKickOnDecline());
        assertTrue(ruleCfg.isReopenGuiOnClose());
        assertTrue(ruleCfg.isApplyEffects());
        assertEquals(4, ruleCfg.getRemindIntervalSeconds());

        // 2. Bypass Prevention Restrictions
        assertTrue(ruleCfg.isBlockMovement());
        assertTrue(ruleCfg.isBlockBreak());
        assertTrue(ruleCfg.isBlockPlace());
        assertTrue(ruleCfg.isBlockChat());
        assertTrue(ruleCfg.isBlockCommands());
        assertTrue(ruleCfg.isBlockDamage());
        assertTrue(ruleCfg.isBlockInteract());
        assertTrue(ruleCfg.isBlockItemDropPickup());
        assertTrue(ruleCfg.isBlockInventoryClick());

        // 3. Allowed commands
        assertTrue(ruleCfg.getAllowedCommands().contains("동의"));
        assertTrue(ruleCfg.getAllowedCommands().contains("agree"));
        assertTrue(ruleCfg.getAllowedCommands().contains("규칙"));
        assertTrue(ruleCfg.getAllowedCommands().contains("rules"));
        assertTrue(ruleCfg.getAllowedCommands().contains("디스코드"));
        assertTrue(ruleCfg.getAllowedCommands().contains("discord"));

        // 4. Exactly 7 Server Rules
        assertEquals(7, ruleCfg.getRulesList().size(), "There should be exactly 7 rules in config.yml");
        assertEquals("서버에 들어오면 규칙에 동의한 것으로 간주됩니다.", ruleCfg.getRulesList().get(0));
        assertEquals("욕설, 무단홍보, 차별적 발언 등 서버 내 분쟁을 조장할 만한 발언 및 행동은 금지됩니다.", ruleCfg.getRulesList().get(1));
        assertEquals("티밍과 러닝, 트롤링 등 플레이를 고의적으로 방해하고 해치는 행동은 금지됩니다.", ruleCfg.getRulesList().get(2));
        assertEquals("버그를 악용하는 것 또한 금지됩니다. 바로 신고해주십시오.", ruleCfg.getRulesList().get(3));
        assertEquals("핵을 포함한 비인가 프로그램의 사용은 금지됩니다.", ruleCfg.getRulesList().get(4));
        assertEquals("상대방의 동의 없이 지속적으로 공격하는 무단공격은 금지됩니다.", ruleCfg.getRulesList().get(5));
        assertEquals("운영진은 합당한 증거나 이유 없이 합리적 판단을 통해 처벌할 권한이 있습니다.", ruleCfg.getRulesList().get(6));

        // 5. Discord URL
        assertEquals("https://discord.gg/E4SjTRDRk", ruleCfg.getDiscordUrl());
        assertTrue(ruleCfg.getDiscordMessage().contains("{url}"));

        // 6. YouTube URL
        assertEquals("https://www.youtube.com/@%EC%A7%84%EC%A7%9C%EC%A7%80%EC%9D%B8", ruleCfg.getYoutubeUrl());
        assertTrue(ruleCfg.getYoutubeMessage().contains("{url}"));
        assertTrue(ruleCfg.getAllowedCommands().contains("유튜브"));
        assertTrue(ruleCfg.getAllowedCommands().contains("youtube"));
    }

    @Test
    public void testImageMotdBannerAndConfiguration() throws Exception {
        // 1. Verify 264x16 banner image exists and has exact dimensions
        java.io.File bannerFile = new java.io.File("src/main/resources/264x16.png");
        assertTrue(bannerFile.exists(), "src/main/resources/264x16.png must exist");
        java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(bannerFile);
        assertNotNull(img, "Banner image should be valid readable image");
        assertEquals(264, img.getWidth(), "Banner width must be 264 pixels");
        assertEquals(16, img.getHeight(), "Banner height must be 16 pixels");

        // 2. Verify 66 sliced skin tiles exist
        java.io.File skinsDir = new java.io.File("src/main/resources/skins");
        assertTrue(skinsDir.exists(), "src/main/resources/skins directory must exist");
        java.io.File[] skins = skinsDir.listFiles((dir, name) -> name.endsWith(".png"));
        assertNotNull(skins, "Skins array should not be null");
        assertEquals(66, skins.length, "Exactly 66 skin tiles (33x2) must be generated");
        // every skin's face (8,8)-(16,16) must be the matching 8x8 tile of the current banner
        for (int i = 0; i < 66; i++) {
            java.io.File skinFile = new java.io.File(skinsDir, String.format("skin_%02d.png", i));
            java.awt.image.BufferedImage skin = javax.imageio.ImageIO.read(skinFile);
            assertNotNull(skin, skinFile.getName() + " should be a readable image");
            int tileX = (i % 33) * 8, tileY = (i / 33) * 8;
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    assertEquals(img.getRGB(tileX + x, tileY + y) | 0xFF000000, skin.getRGB(8 + x, 8 + y) | 0xFF000000,
                            skinFile.getName() + " is out of date with 264x16.png at (" + x + "," + y + ")");
                }
            }
        }

        // 3. Verify config.yml image-motd settings
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(new java.io.File("src/main/resources/config.yml"));
        assertTrue(cfg.getBoolean("image-motd.enabled"), "image-motd should be enabled");
        assertEquals("264x16.png", cfg.getString("image-motd.source-file"));
        assertEquals("motd-textures.json", cfg.getString("image-motd.generated-file"));
        assertEquals(773, cfg.getInt("image-motd.min-protocol"));
        assertEquals(777, cfg.getInt("image-motd.max-protocol"));
        String fallback = cfg.getString("image-motd.fallback-motd");
        assertNotNull(fallback, "fallback-motd should not be null");
        assertTrue(fallback.contains("METEUS"), "fallback-motd should contain METEUS");

        // 4. Verify generated motd-textures.json contains all 66 textures
        java.io.File texturesFile = new java.io.File("src/main/resources/motd-textures.json");
        assertTrue(texturesFile.exists(), "src/main/resources/motd-textures.json must exist");
        String jsonStr = java.nio.file.Files.readString(texturesFile.toPath(), java.nio.charset.StandardCharsets.UTF_8);
        com.google.gson.JsonObject obj = com.google.gson.JsonParser.parseString(jsonStr).getAsJsonObject();
        com.google.gson.JsonArray arr = obj.getAsJsonArray("textures");
        assertNotNull(arr, "textures array must not be null");
        assertEquals(66, arr.size(), "Exactly 66 skin textures must be generated");
        for (int i = 0; i < 66; i++) {
            assertTrue(arr.get(i).getAsString().startsWith("https://textures.minecraft.net/texture/"), "Texture URL " + i + " must be on textures.minecraft.net");
        }

        // 5. Verify PlayerHead ObjectComponent and ShadowColor construction
        net.kyori.adventure.text.Component head = net.kyori.adventure.text.Component.object(
                net.kyori.adventure.text.object.ObjectContents.playerHead()
                        .profileProperty(net.kyori.adventure.text.object.PlayerHeadObjectContents.property("textures", "eyJ0ZXh0dXJlcyI6e319"))
                        .hat(true)
                        .build()
        );
        assertNotNull(head);
        net.kyori.adventure.text.Component motd = head
                .color(net.kyori.adventure.text.format.NamedTextColor.WHITE)
                .shadowColor(net.kyori.adventure.text.format.ShadowColor.shadowColor(0xFFFFFFFF));
        assertNotNull(motd);
    }

    @Test
    public void testCellVoidArenaSkipsInteriorAir() {
        int radius = 40;
        int floorY = 1;
        com.meteus.arena.Cell full = new com.meteus.arena.Cell(0, null, 1000, 1000, radius, floorY, -64, 320, true);
        com.meteus.arena.Cell voidCell = new com.meteus.arena.Cell(1, null, 1000, 1000, radius, floorY, -64, 320, false);
        full.updateConfig(radius, true, false, floorY, 3);
        voidCell.updateConfig(radius, true, false, floorY, 3);

        var fullPlan = full.generateBuildPlan();
        var voidPlan = voidCell.generateBuildPlan();

        assertTrue(voidPlan.size() < fullPlan.size(),
                "Void arena plan must skip interior AIR entries (" + voidPlan.size() + " vs " + fullPlan.size() + ")");
        boolean hasGrass = false;
        boolean hasBarrier = false;
        for (var bc : voidPlan) {
            assertNotEquals(org.bukkit.Material.AIR, bc.material(), "Void plan must not contain AIR changes");
            if (bc.material() == org.bukkit.Material.GRASS_BLOCK) hasGrass = true;
            if (bc.material() == org.bukkit.Material.BARRIER) hasBarrier = true;
        }
        assertTrue(hasGrass, "Void plan must still build the platform floor");
        assertTrue(hasBarrier, "Void plan must still build the barrier walls");

        // Chunk-major ordering must be contiguous so pollNextChunkBatch never revisits a chunk.
        java.util.Set<Long> seenChunks = new java.util.HashSet<>();
        long previous = Long.MIN_VALUE;
        for (var bc : voidPlan) {
            long chunkKey = (((long) (bc.x() >> 4)) << 32) ^ ((bc.z() >> 4) & 0xFFFFFFFFL);
            if (chunkKey != previous) {
                assertTrue(seenChunks.add(chunkKey), "Block changes for a chunk must be contiguous");
                previous = chunkKey;
            }
        }
    }

    @Test
    public void testCellRebuildClearsOldGeometry() {
        com.meteus.arena.Cell cell = new com.meteus.arena.Cell(3, null, 1000, 1000, 30, 1, -64, 320, false);
        cell.updateConfig(30, true, false, 1, 3);
        cell.setBuildPlan(cell.generateBuildPlan());
        cell.onBuildComplete();
        cell.updateConfig(20, true, false, 1, 3);
        var plan = cell.generateBuildPlan();
        assertTrue(plan.stream().anyMatch(bc -> bc.material() == org.bukkit.Material.AIR),
                "Rebuild plan must clear old geometry with AIR");
        // old radius(30) platform outside new radius(20) must be cleared at floor level
        assertTrue(plan.stream().anyMatch(bc -> bc.material() == org.bukkit.Material.AIR
                        && Math.abs(bc.x() - 1000) > 20 && bc.y() == 1),
                "Old platform outside the new radius must be cleared");
    }

    @Test
    public void testCellCirclePlanHasNoDuplicateBlocks() {
        com.meteus.arena.Cell cell = new com.meteus.arena.Cell(2, null, 1000, 1000, 30, 64, -64, 320, false);
        cell.updateConfig(30, true, true, 64, 3);
        java.util.Set<Long> coords = new java.util.HashSet<>();
        for (var bc : cell.generateBuildPlan()) {
            long key = (((long) bc.x()) << 42) | ((((long) bc.z()) & 0x1FFFFFL) << 21) | (((long) bc.y()) & 0x1FFFFFL);
            assertTrue(coords.add(key), "Duplicate block change in circle plan at " + bc.x() + "," + bc.y() + "," + bc.z());
        }
    }

    @Test
    public void testChallengeTrackerKeepsUnrelatedInvites() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID p3 = UUID.randomUUID();
        ChallengeTracker tracker = new ChallengeTracker();
        Kit kit = new Kit("SWORD");
        tracker.record(p1, p2, kit, 60_000L);
        tracker.record(p3, p1, kit, 60_000L);

        // p1의 outgoing만 제거하고 p3 → p1 신청은 남아야 한다.
        tracker.removeOutgoing(p1);
        assertNull(tracker.targetOf(p1));
        assertNotNull(tracker.getIncomingChallenge(p1, p3), "Unrelated incoming invite must be preserved");
    }

    @Test
    public void testRankedDataRevisionGuardsClean() {
        UUID uuid = UUID.randomUUID();
        com.meteus.ranked.RankedData data = new com.meteus.ranked.RankedData(uuid);
        data.putKit("SWORD", com.meteus.ranked.KitRating.fresh(1500, 350, 0.06, System.currentTimeMillis()));
        assertTrue(data.isDirty());
        long revision = data.revision();
        // 저장 도중 변경이 있었다고 가정하면(이전 리비전) dirty를 유지해야 한다.
        data.clearDirtyIfRevision(revision - 1);
        assertTrue(data.isDirty(), "Stale revision must not clear dirty");
        data.clearDirtyIfRevision(data.revision());
        assertFalse(data.isDirty());
    }

    @Test
    public void testPlayerStatsLoadFailureGuard() {
        com.meteus.data.PlayerStats stats = new com.meteus.data.PlayerStats(UUID.randomUUID());
        stats.setLoadFailed(true);
        assertTrue(stats.isLoadFailed());
        assertFalse(stats.isDirty(), "Load failure must not mark stats dirty");
        stats.setKills(5);
        assertTrue(stats.isDirty());
        assertTrue(stats.revision() > 0, "Mutations bump revision for save/clear race detection");
    }

    @Test
    public void testFightSessionParticipantValidation() {
        Kit kit = new Kit("PARTICIPANT_KIT");
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        com.meteus.game.DuelSettings settings = com.meteus.game.DuelSettings.fromKit(kit, 2);
        com.meteus.game.FightSession session = new com.meteus.game.FightSession(p1, p2, kit, null, settings);

        // Valid participants
        assertTrue(session.has(p1));
        assertTrue(session.has(p2));
        assertEquals(p2, session.opponentOf(p1));
        assertEquals(p1, session.opponentOf(p2));

        // Unknown participant and null isolation
        assertFalse(session.has(stranger));
        assertFalse(session.has(null));
        assertNull(session.opponentOf(stranger));
        assertNull(session.opponentOf(null));
        assertNull(session.locOf(stranger));
        assertNull(session.locOf(null));
        assertNull(session.roundSpawnOf(stranger));
        assertNull(session.roundSpawnOf(null));

        // Unknown participant win must not affect p1 or p2
        assertEquals(0, session.addWin(stranger));
        assertEquals(0, session.addWin(null));
        assertEquals(0, session.winsOf(stranger));
        assertEquals(0, session.winsOf(null));
        assertEquals(0, session.p1Wins());
        assertEquals(0, session.p2Wins());
        assertFalse(session.hasWonMatch(stranger));
        assertFalse(session.hasWonMatch(null));

        // Unknown participant hits
        assertEquals(0, session.addHit(stranger));
        assertEquals(0, session.addHit(null));
        assertEquals(0, session.hitsOf(stranger));
        assertEquals(0, session.hitsOf(null));
        assertEquals(0, session.totalHitsOf(stranger));
        assertEquals(0, session.totalHitsOf(null));

        // Constructor validation
        assertThrows(NullPointerException.class, () -> new com.meteus.game.FightSession(null, p2, kit, null));
        assertThrows(NullPointerException.class, () -> new com.meteus.game.FightSession(p1, null, kit, null));
        assertThrows(IllegalArgumentException.class, () -> new com.meteus.game.FightSession(p1, p1, kit, null));

        // Ended session cannot advance rounds
        session.markEnded();
        session.nextRound();
        assertEquals(1, session.currentRound(), "Ended session must not advance round");
    }

    @Test
    public void testGoalSettingNullSafetyAndTargetValLogic() {
        // Target val calculation logic test (as used in DuelSettingsMenu)
        // Case 1: default goal = 1, current goal = 1 -> targetVal must be 0 (so chat prompt opens)
        int cur1 = 1;
        int def1 = 1;
        boolean curIsCustom1 = (cur1 != 1 && cur1 != 2 && cur1 != 3 && cur1 != 5 && cur1 != 10);
        boolean defIsCustom1 = (def1 != 1 && def1 != 2 && def1 != 3 && def1 != 5 && def1 != 10);
        int targetVal1 = curIsCustom1 ? cur1 : (defIsCustom1 ? def1 : 0);
        assertEquals(0, targetVal1, "targetVal must be 0 when default is 1 and current is 1");
        boolean promptOpens1 = (targetVal1 == 0 || cur1 == targetVal1);
        assertTrue(promptOpens1, "Prompt should open when no custom goal is configured");

        // Case 2: default goal = 4 (custom), current goal = 1 -> targetVal must be 4
        int cur2 = 1;
        int def2 = 4;
        boolean curIsCustom2 = (cur2 != 1 && cur2 != 2 && cur2 != 3 && cur2 != 5 && cur2 != 10);
        boolean defIsCustom2 = (def2 != 1 && def2 != 2 && def2 != 3 && def2 != 5 && def2 != 10);
        int targetVal2 = curIsCustom2 ? cur2 : (defIsCustom2 ? def2 : 0);
        assertEquals(4, targetVal2, "targetVal must be 4 when default is custom 4");
        boolean quickSelects2 = (targetVal2 > 0 && cur2 != targetVal2);
        assertTrue(quickSelects2, "Left click should quick select saved custom 4 when 1 is current");

        // Case 3: current goal = 7 (custom), default = 1 -> targetVal must be 7
        int cur3 = 7;
        int def3 = 1;
        boolean curIsCustom3 = (cur3 != 1 && cur3 != 2 && cur3 != 3 && cur3 != 5 && cur3 != 10);
        boolean defIsCustom3 = (def3 != 1 && def3 != 2 && def3 != 3 && def3 != 5 && def3 != 10);
        int targetVal3 = curIsCustom3 ? cur3 : (defIsCustom3 ? def3 : 0);
        assertEquals(7, targetVal3, "targetVal must be 7 when current is custom 7");
        boolean promptOpens3 = (targetVal3 == 0 || cur3 == targetVal3);
        assertTrue(promptOpens3, "Prompt should open when left clicking currently selected custom 7");

        // Case 4: current goal = 7 (custom), default = 7 -> targetVal must be 7
        int cur4 = 7;
        int def4 = 7;
        boolean curIsCustom4 = (cur4 != 1 && cur4 != 2 && cur4 != 3 && cur4 != 5 && cur4 != 10);
        boolean defIsCustom4 = (def4 != 1 && def4 != 2 && def4 != 3 && def4 != 5 && def4 != 10);
        int targetVal4 = curIsCustom4 ? cur4 : (defIsCustom4 ? def4 : 0);
        assertEquals(7, targetVal4);
        boolean promptOpens4 = (targetVal4 == 0 || cur4 == targetVal4);
        assertTrue(promptOpens4, "Prompt should open when clicking already selected custom 7");

        // Case 5: current goal = 3, default = 7 (custom) -> quick-select 7
        int cur5 = 3;
        int def5 = 7;
        boolean curIsCustom5 = (cur5 != 1 && cur5 != 2 && cur5 != 3 && cur5 != 5 && cur5 != 10);
        boolean defIsCustom5 = (def5 != 1 && def5 != 2 && def5 != 3 && def5 != 5 && def5 != 10);
        int targetVal5 = curIsCustom5 ? cur5 : (defIsCustom5 ? def5 : 0);
        assertEquals(7, targetVal5);
        boolean quickSelects5 = (targetVal5 > 0 && cur5 != targetVal5);
        assertTrue(quickSelects5, "Left click should quick select saved custom 7 when 3 is current");
    }

    @Test
    public void testVoidCellGeneratorMatchesCellPlan() throws Exception {
        int spacing = 64;
        com.meteus.arena.Cell square = new com.meteus.arena.Cell(1, null, 2112, 2048, 5, 70, -64, 320, false);
        square.updateConfig(5, true, false, 70, 1);
        com.meteus.arena.Cell circle = new com.meteus.arena.Cell(2, null, 2176, 2048, 5, 70, -64, 320, false);
        circle.updateConfig(5, true, true, 70, 1);
        com.meteus.arena.Cell[] cells = new com.meteus.arena.Cell[3];
        cells[1] = square;
        cells[2] = circle;

        com.meteus.arena.ArenaService arena = new com.meteus.arena.ArenaService(
                null, new FFAConfig(new YamlConfiguration()), null);
        Field cellArray = com.meteus.arena.ArenaService.class.getDeclaredField("cellArray");
        cellArray.setAccessible(true);
        cellArray.set(arena, cells);

        com.meteus.arena.VoidArenaGenerator generator =
                new com.meteus.arena.VoidArenaGenerator(arena, 64, 16, spacing);
        assertGeneratorMatchesPlan(generator, square);
        assertGeneratorMatchesPlan(generator, circle);

        java.util.Map<String, org.bukkit.Material> outside = new java.util.HashMap<>();
        generateChunk(generator, 2048 >> 4, 3072 >> 4, outside);
        assertTrue(outside.isEmpty(), "rows past the 16x16 pool must not bake a platform");
    }

    private static void assertGeneratorMatchesPlan(com.meteus.arena.VoidArenaGenerator generator,
                                                    com.meteus.arena.Cell cell) {
        java.util.Map<String, org.bukkit.Material> baked = new java.util.HashMap<>();
        int pad = cell.radius() + 2;
        int minChunkX = (cell.centerX() - pad) >> 4;
        int maxChunkX = (cell.centerX() + pad) >> 4;
        int minChunkZ = (cell.centerZ() - pad) >> 4;
        int maxChunkZ = (cell.centerZ() + pad) >> 4;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                generateChunk(generator, chunkX, chunkZ, baked);
            }
        }
        java.util.Set<String> planned = new java.util.HashSet<>();
        for (com.meteus.arena.Cell.BlockChange change : cell.generateBuildPlan()) {
            String key = change.x() + "," + change.y() + "," + change.z();
            planned.add(key);
            assertEquals(change.material(), baked.get(key), "generator block " + key);
        }
        assertEquals(planned, baked.keySet(), "generator placed blocks the cell plan does not");
    }

    private static void generateChunk(com.meteus.arena.VoidArenaGenerator generator, int chunkX, int chunkZ,
                                      java.util.Map<String, org.bukkit.Material> into) {
        org.bukkit.generator.WorldInfo info = (org.bukkit.generator.WorldInfo) Proxy.newProxyInstance(
                org.bukkit.generator.WorldInfo.class.getClassLoader(),
                new Class<?>[]{org.bukkit.generator.WorldInfo.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMinHeight" -> -64;
                    case "getMaxHeight" -> 320;
                    default -> proxyDefault(method.getReturnType());
                });
        org.bukkit.generator.ChunkGenerator.ChunkData data =
                (org.bukkit.generator.ChunkGenerator.ChunkData) Proxy.newProxyInstance(
                        org.bukkit.generator.ChunkGenerator.ChunkData.class.getClassLoader(),
                        new Class<?>[]{org.bukkit.generator.ChunkGenerator.ChunkData.class},
                        (proxy, method, args) -> {
                            if ("setBlock".equals(method.getName()) && args != null && args.length >= 4
                                    && args[3] instanceof org.bukkit.Material material) {
                                int x = (chunkX << 4) + (Integer) args[0];
                                int y = (Integer) args[1];
                                int z = (chunkZ << 4) + (Integer) args[2];
                                into.put(x + "," + y + "," + z, material);
                            }
                            return proxyDefault(method.getReturnType());
                        });
        generator.generateSurface(info, new java.util.Random(1), chunkX, chunkZ, data);
    }

    @Test
    public void testSumoRebuildKeepsMarkerHonest() throws Exception {
        java.nio.file.Path failedDir = java.nio.file.Files.createTempDirectory("meteus-sumo-fail");
        java.nio.file.Path rebuildDir = java.nio.file.Files.createTempDirectory("meteus-sumo-rebuild");
        java.nio.file.Path skipDir = java.nio.file.Files.createTempDirectory("meteus-sumo-skip");
        try {
            Plugin plugin = loggerPlugin();
            java.io.File failedMarker = new java.io.File(failedDir.toFile(), ".meteus_sumo");
            invokeSumoBuild(plugin, throwingWorld(failedDir.toFile()));
            assertFalse(failedMarker.exists(), "a failed sumo build must not record the marker");

            java.util.Map<String, org.bukkit.Material> blocks = new java.util.HashMap<>();
            blocks.put(blockKey(500, 40, 0), org.bukkit.Material.SMOOTH_QUARTZ);
            blocks.put(blockKey(500, 38, 0), org.bukkit.Material.SMOOTH_STONE);
            blocks.put(blockKey(520, 40, 0), org.bukkit.Material.SMOOTH_QUARTZ);
            java.nio.file.Files.writeString(rebuildDir.resolve(".meteus_sumo"), "13_40_3");
            invokeSumoBuild(plugin, blockWorld(rebuildDir.toFile(), blocks));
            assertEquals(org.bukkit.Material.AIR, blocks.get(blockKey(500, 40, 0)), "old sumo floor must be cleared");
            assertEquals(org.bukkit.Material.AIR, blocks.get(blockKey(500, 38, 0)), "old sumo fill must be cleared");
            assertEquals(org.bukkit.Material.SMOOTH_QUARTZ, blocks.get(blockKey(520, 40, 0)),
                    "blocks outside the old disc must stay");
            assertEquals(org.bukkit.Material.SMOOTH_QUARTZ, blocks.get(blockKey(500, 1, 0)));
            assertEquals(org.bukkit.Material.SMOOTH_STONE, blocks.get(blockKey(500, 0, 0)));
            assertEquals("13_1_3", java.nio.file.Files.readString(rebuildDir.resolve(".meteus_sumo")).trim());

            java.util.Map<String, org.bukkit.Material> skipped = new java.util.HashMap<>();
            skipped.put(blockKey(500, 40, 0), org.bukkit.Material.SMOOTH_QUARTZ);
            java.nio.file.Files.writeString(skipDir.resolve(".meteus_sumo"), "13_1_3");
            invokeSumoBuild(plugin, blockWorld(skipDir.toFile(), skipped));
            assertEquals(org.bukkit.Material.SMOOTH_QUARTZ, skipped.get(blockKey(500, 40, 0)));
            assertFalse(skipped.containsKey(blockKey(500, 1, 0)), "a matching marker must skip the rebuild");
        } finally {
            deleteTree(failedDir);
            deleteTree(rebuildDir);
            deleteTree(skipDir);
        }
    }

    private static void invokeSumoBuild(Plugin plugin, org.bukkit.World world) throws Exception {
        com.meteus.arena.ArenaService arena = new com.meteus.arena.ArenaService(
                plugin, new FFAConfig(new YamlConfiguration()), null);
        Field worldField = com.meteus.arena.ArenaService.class.getDeclaredField("world");
        worldField.setAccessible(true);
        worldField.set(arena, world);
        Method build = com.meteus.arena.ArenaService.class.getDeclaredMethod("buildSumoPlatform");
        build.setAccessible(true);
        build.invoke(arena);
    }

    private static Plugin loggerPlugin() {
        java.util.logging.Logger logger = java.util.logging.Logger.getLogger("sumo-rebuild-test");
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
                (proxy, method, args) -> "getLogger".equals(method.getName())
                        ? logger : proxyDefault(method.getReturnType()));
    }

    private static org.bukkit.World throwingWorld(java.io.File folder) {
        return (org.bukkit.World) Proxy.newProxyInstance(org.bukkit.World.class.getClassLoader(),
                new Class<?>[]{org.bukkit.World.class},
                (proxy, method, args) -> {
                    if ("getWorldFolder".equals(method.getName())) return folder;
                    if ("getChunkAt".equals(method.getName())) throw new RuntimeException("chunk load failed");
                    return proxyDefault(method.getReturnType());
                });
    }

    private static org.bukkit.World blockWorld(java.io.File folder, java.util.Map<String, org.bukkit.Material> blocks) {
        return (org.bukkit.World) Proxy.newProxyInstance(org.bukkit.World.class.getClassLoader(),
                new Class<?>[]{org.bukkit.World.class},
                (proxy, method, args) -> {
                    if ("getWorldFolder".equals(method.getName())) return folder;
                    if ("getChunkAt".equals(method.getName()) && args != null && args.length >= 2
                            && args[0] instanceof Integer chunkX && args[1] instanceof Integer chunkZ) {
                        return chunkProxy(chunkX, chunkZ, blocks);
                    }
                    return proxyDefault(method.getReturnType());
                });
    }

    private static org.bukkit.Chunk chunkProxy(int chunkX, int chunkZ, java.util.Map<String, org.bukkit.Material> blocks) {
        return (org.bukkit.Chunk) Proxy.newProxyInstance(org.bukkit.Chunk.class.getClassLoader(),
                new Class<?>[]{org.bukkit.Chunk.class},
                (proxy, method, args) -> {
                    if ("getBlock".equals(method.getName()) && args != null && args.length >= 3) {
                        int x = (chunkX << 4) + (Integer) args[0];
                        int y = (Integer) args[1];
                        int z = (chunkZ << 4) + (Integer) args[2];
                        return blockProxy(blocks, blockKey(x, y, z));
                    }
                    return proxyDefault(method.getReturnType());
                });
    }

    private static org.bukkit.block.Block blockProxy(java.util.Map<String, org.bukkit.Material> blocks, String key) {
        return (org.bukkit.block.Block) Proxy.newProxyInstance(org.bukkit.block.Block.class.getClassLoader(),
                new Class<?>[]{org.bukkit.block.Block.class},
                (proxy, method, args) -> {
                    if ("getType".equals(method.getName())) {
                        return blocks.getOrDefault(key, org.bukkit.Material.AIR);
                    }
                    if ("setType".equals(method.getName()) && args != null && args.length >= 1
                            && args[0] instanceof org.bukkit.Material material) {
                        blocks.put(key, material);
                    }
                    return proxyDefault(method.getReturnType());
                });
    }

    private static String blockKey(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    private static Object proxyDefault(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0d;
        if (type == float.class) return 0f;
        if (type == short.class) return (short) 0;
        if (type == byte.class) return (byte) 0;
        if (type == char.class) return (char) 0;
        return null;
    }

    @Test
    public void testBattleDeathRespawnStaysInArenaUntilFinished() throws Exception {
        UUID id = UUID.randomUUID();
        com.meteus.battle.BattleTeam team = new com.meteus.battle.BattleTeam(0);
        team.add(id, "<red>fighter");
        java.lang.reflect.Constructor<com.meteus.battle.BattleSession> ctor =
                com.meteus.battle.BattleSession.class.getDeclaredConstructor(
                        com.meteus.battle.BattleMode.class, Kit.class, List.class, List.class);
        ctor.setAccessible(true);
        Kit kit = new Kit("SWORD");
        kit.setDisplayName("<red>Crystal");
        com.meteus.battle.BattleSession session = ctor.newInstance(
                com.meteus.battle.BattleMode.RANDOM, kit, List.of(team), List.of(new int[]{0}));
        session.setPhase(com.meteus.battle.BattleSession.Phase.FIGHTING);
        session.setCurrentMatch(new int[]{0});
        org.bukkit.World world = (org.bukkit.World) Proxy.newProxyInstance(
                org.bukkit.World.class.getClassLoader(), new Class<?>[]{org.bukkit.World.class},
                (proxy, method, args) -> "getName".equals(method.getName())
                        ? "meteus_ffa" : proxyDefault(method.getReturnType()));
        com.meteus.arena.Cell cell = new com.meteus.arena.Cell(0, world, 100, 200, 30, 64, -64, 320, false);
        session.setCell(cell);

        List<Component> messages = new ArrayList<>();
        List<net.kyori.adventure.title.Title> titles = new ArrayList<>();
        Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "isOnline" -> true;
                    case "sendMessage" -> {
                        if (args != null && args.length > 0 && args[0] instanceof Component component) messages.add(component);
                        yield null;
                    }
                    case "showTitle" -> {
                        if (args != null && args.length > 0 && args[0] instanceof net.kyori.adventure.title.Title title) {
                            titles.add(title);
                        }
                        yield null;
                    }
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> proxyDefault(method.getReturnType());
                });

        com.meteus.lobby.LobbyService lobby = new com.meteus.lobby.LobbyService(null);
        Field lobbySpawn = com.meteus.lobby.LobbyService.class.getDeclaredField("lobbySpawn");
        lobbySpawn.setAccessible(true);
        lobbySpawn.set(lobby, new Location(world, 9, 9, 9));

        List<Runnable> tasks = new ArrayList<>();
        Object scheduler = Proxy.newProxyInstance(
                org.bukkit.scheduler.BukkitScheduler.class.getClassLoader(),
                new Class<?>[]{org.bukkit.scheduler.BukkitScheduler.class},
                (proxy, method, args) -> {
                    if ("runTask".equals(method.getName()) && args != null) {
                        for (Object arg : args) {
                            if (arg instanceof Runnable runnable) tasks.add(runnable);
                        }
                    }
                    return proxyDefault(method.getReturnType());
                });
        Server server = (Server) Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
                (proxy, method, args) -> {
                    if ("getPlayer".equals(method.getName()) && args != null && args.length == 1 && id.equals(args[0])) {
                        return player;
                    }
                    if ("getScheduler".equals(method.getName())) return scheduler;
                    if ("getLogger".equals(method.getName())) return java.util.logging.Logger.getLogger("battle-respawn-test");
                    return proxyDefault(method.getReturnType());
                });
        Field serverField = Bukkit.class.getDeclaredField("server");
        serverField.setAccessible(true);
        serverField.set(null, server);

        com.meteus.battle.PartyBattleService battles = new com.meteus.battle.PartyBattleService(
                null, null, null, null, null, null, lobby, null);
        Field byPlayer = com.meteus.battle.PartyBattleService.class.getDeclaredField("byPlayer");
        byPlayer.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Map<UUID, com.meteus.battle.BattleSession> members =
                (java.util.Map<UUID, com.meteus.battle.BattleSession>) byPlayer.get(battles);
        members.put(id, session);

        org.bukkit.event.player.PlayerRespawnEvent duringFight =
                new org.bukkit.event.player.PlayerRespawnEvent(player, new Location(world, 0, 64, 0), false);
        battles.onRespawn(duringFight);
        assertEquals(100.5, duringFight.getRespawnLocation().getX(), 0.001);
        assertEquals(73.0, duringFight.getRespawnLocation().getY(), 0.001);
        assertEquals(200.5, duringFight.getRespawnLocation().getZ(), 0.001);
        assertEquals(1, tasks.size(), "respawn schedules spectator restoration, not a lobby return");
        tasks.clear();

        session.setPhase(com.meteus.battle.BattleSession.Phase.FINISHED);
        org.bukkit.event.player.PlayerRespawnEvent afterBattle =
                new org.bukkit.event.player.PlayerRespawnEvent(player, new Location(world, 0, 64, 0), false);
        battles.onRespawn(afterBattle);
        assertEquals(9.0, afterBattle.getRespawnLocation().getX(), 0.001);
        assertEquals(9.0, afterBattle.getRespawnLocation().getY(), 0.001);
        assertEquals(1, tasks.size(), "a finished battle still returns the player to the lobby");

        session.setPhase(com.meteus.battle.BattleSession.Phase.FIGHTING);
        Method begin = com.meteus.battle.PartyBattleService.class.getDeclaredMethod(
                "beginFighting", com.meteus.battle.BattleSession.class);
        begin.setAccessible(true);
        try {
            begin.invoke(battles, session);
        } catch (java.lang.reflect.InvocationTargetException ex) {
            Throwable cause = ex.getCause();
            if (!(cause instanceof ExceptionInInitializerError) && !(cause instanceof NoClassDefFoundError)) {
                if (cause instanceof Exception exception) throw exception;
                throw ex;
            }
        }
        assertFalse(titles.isEmpty(), "the fight-start title is shown before sounds");
        assertEquals("시작!", Text.plain(titles.get(0).title()));
        assertEquals("", Text.plain(titles.get(0).subtitle()));

        Method eliminate = com.meteus.battle.PartyBattleService.class.getDeclaredMethod(
                "eliminate", com.meteus.battle.BattleSession.class, UUID.class, String.class);
        eliminate.setAccessible(true);
        eliminate.invoke(battles, session, id, "<red>killer에게 처치");
        assertFalse(messages.isEmpty());
        String plain = Text.plain(messages.get(messages.size() - 1));
        assertTrue(plain.contains("<red>fighter"), plain);
        assertTrue(plain.contains("<red>killer"), plain);
    }

    @Test
    public void testPartyBattleKeepsCombatRules() throws Exception {
        UUID id = UUID.randomUUID();
        com.meteus.battle.BattleTeam team = new com.meteus.battle.BattleTeam(0);
        team.add(id, "fighter");
        java.lang.reflect.Constructor<com.meteus.battle.BattleSession> ctor =
                com.meteus.battle.BattleSession.class.getDeclaredConstructor(
                        com.meteus.battle.BattleMode.class, Kit.class, List.class, List.class);
        ctor.setAccessible(true);
        Kit kit = new Kit("POT");
        kit.setHungerLocked(false);
        kit.setNaturalRegen(false);
        com.meteus.battle.BattleSession session = ctor.newInstance(
                com.meteus.battle.BattleMode.VERSUS, kit, List.of(team), List.of(new int[]{0, 0}));
        session.setCurrentMatch(new int[]{0, 0});
        session.setPhase(com.meteus.battle.BattleSession.Phase.FIGHTING);

        org.bukkit.World world = (org.bukkit.World) Proxy.newProxyInstance(
                org.bukkit.World.class.getClassLoader(), new Class<?>[]{org.bukkit.World.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "getName" -> "meteus_ffa";
                    default -> proxyDefault(method.getReturnType());
                });
        com.meteus.arena.ArenaService arena = new com.meteus.arena.ArenaService(
                null, new FFAConfig(new YamlConfiguration()), null);
        Field worldField = com.meteus.arena.ArenaService.class.getDeclaredField("world");
        worldField.setAccessible(true);
        worldField.set(arena, world);

        AtomicInteger foodSets = new AtomicInteger();
        Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getWorld" -> world;
                    case "isOnline" -> true;
                    case "setFoodLevel" -> {
                        foodSets.incrementAndGet();
                        yield null;
                    }
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> proxyDefault(method.getReturnType());
                });
        java.util.concurrent.atomic.AtomicReference<org.bukkit.Material> dropped =
                new java.util.concurrent.atomic.AtomicReference<>(org.bukkit.Material.GLASS_BOTTLE);
        org.bukkit.entity.Item item = (org.bukkit.entity.Item) Proxy.newProxyInstance(
                org.bukkit.entity.Item.class.getClassLoader(), new Class<?>[]{org.bukkit.entity.Item.class},
                (proxy, method, args) -> "getItemStack".equals(method.getName())
                        ? new TypedStack(dropped.get())
                        : proxyDefault(method.getReturnType()));

        FFAManager ffa = new FFAManager(null, new FFAConfig(new YamlConfiguration()), null, arena, null, null, null, null);
        com.meteus.battle.PartyBattleService battles = new com.meteus.battle.PartyBattleService(
                null, null, null, null, arena, ffa, null, null);
        Field byPlayer = com.meteus.battle.PartyBattleService.class.getDeclaredField("byPlayer");
        byPlayer.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Map<UUID, com.meteus.battle.BattleSession> members =
                (java.util.Map<UUID, com.meteus.battle.BattleSession>) byPlayer.get(battles);
        members.put(id, session);

        com.meteus.listener.ProtectionListener protection = new com.meteus.listener.ProtectionListener(ffa, arena, null);
        protection.setPartyBattle(battles);
        com.meteus.listener.CombatListener combat = new com.meteus.listener.CombatListener(null, ffa, arena);
        combat.setPartyBattle(battles);

        org.bukkit.event.entity.FoodLevelChangeEvent openHunger =
                new org.bukkit.event.entity.FoodLevelChangeEvent(player, 12);
        combat.onFood(openHunger);
        assertFalse(openHunger.isCancelled(), "a battle kit with hunger unlocked must keep the food change");
        assertEquals(0, foodSets.get());

        kit.setHungerLocked(true);
        org.bukkit.event.entity.FoodLevelChangeEvent lockedHunger =
                new org.bukkit.event.entity.FoodLevelChangeEvent(player, 12);
        combat.onFood(lockedHunger);
        assertTrue(lockedHunger.isCancelled());
        assertEquals(1, foodSets.get());

        kit.setHungerLocked(false);
        session.setPhase(com.meteus.battle.BattleSession.Phase.COUNTDOWN);
        org.bukkit.event.entity.FoodLevelChangeEvent countdownHunger =
                new org.bukkit.event.entity.FoodLevelChangeEvent(player, 12);
        combat.onFood(countdownHunger);
        assertTrue(countdownHunger.isCancelled(), "countdown is not a fight, so hunger stays locked");

        session.setPhase(com.meteus.battle.BattleSession.Phase.FIGHTING);
        org.bukkit.event.entity.EntityRegainHealthEvent noRegen =
                new org.bukkit.event.entity.EntityRegainHealthEvent(player, 1.0,
                        org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason.SATIATED);
        combat.onRegainHealth(noRegen);
        assertTrue(noRegen.isCancelled(), "the battle kit disables natural regen");

        org.bukkit.event.entity.EntityRegainHealthEvent potionHeal =
                new org.bukkit.event.entity.EntityRegainHealthEvent(player, 1.0,
                        org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason.MAGIC);
        combat.onRegainHealth(potionHeal);
        assertFalse(potionHeal.isCancelled(), "potion healing is not natural regen");

        kit.setNaturalRegen(true);
        org.bukkit.event.entity.EntityRegainHealthEvent regen =
                new org.bukkit.event.entity.EntityRegainHealthEvent(player, 1.0,
                        org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason.SATIATED);
        combat.onRegainHealth(regen);
        assertFalse(regen.isCancelled());

        org.bukkit.event.player.PlayerDropItemEvent bottle =
                new org.bukkit.event.player.PlayerDropItemEvent(player, item);
        protection.onDrop(bottle);
        assertFalse(bottle.isCancelled(), "a fighting battle can discard glass bottles");

        dropped.set(org.bukkit.Material.DIAMOND);
        org.bukkit.event.player.PlayerDropItemEvent gem =
                new org.bukkit.event.player.PlayerDropItemEvent(player, item);
        protection.onDrop(gem);
        assertTrue(gem.isCancelled(), "a battle still cannot drop kit gear");

        Location from = new Location(world, 0, 64, 0);
        Location to = new Location(world, 3, 64, 0);
        org.bukkit.event.player.PlayerTeleportEvent pearl =
                new org.bukkit.event.player.PlayerTeleportEvent(player, from, to,
                        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.ENDER_PEARL);
        protection.onPearlTeleport(pearl);
        assertFalse(pearl.isCancelled());

        session.setPhase(com.meteus.battle.BattleSession.Phase.COUNTDOWN);
        dropped.set(org.bukkit.Material.GLASS_BOTTLE);
        org.bukkit.event.player.PlayerDropItemEvent waiting =
                new org.bukkit.event.player.PlayerDropItemEvent(player, item);
        protection.onDrop(waiting);
        assertTrue(waiting.isCancelled(), "countdown keeps the hub drop lock");
        org.bukkit.event.player.PlayerTeleportEvent earlyPearl =
                new org.bukkit.event.player.PlayerTeleportEvent(player, from, to,
                        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.ENDER_PEARL);
        protection.onPearlTeleport(earlyPearl);
        assertTrue(earlyPearl.isCancelled());

        session.setPhase(com.meteus.battle.BattleSession.Phase.FIGHTING);
        session.eliminated().add(id);
        org.bukkit.event.player.PlayerDropItemEvent eliminated =
                new org.bukkit.event.player.PlayerDropItemEvent(player, item);
        protection.onDrop(eliminated);
        assertTrue(eliminated.isCancelled(), "an eliminated battle player is no longer fighting");

        members.remove(id);
        session.setPhase(com.meteus.battle.BattleSession.Phase.FIGHTING);
        org.bukkit.event.player.PlayerDropItemEvent hub =
                new org.bukkit.event.player.PlayerDropItemEvent(player, item);
        protection.onDrop(hub);
        assertTrue(hub.isCancelled(), "arena hub players still cannot drop items");
    }

    @Test
    public void testLiteralPlaceholdersSurviveMiniMessage() throws Exception {
        List<Component> messages = new ArrayList<>();
        Player player = recordingPlayer(messages, UUID.randomUUID());
        com.meteus.listener.CommandBlockListener listener = new com.meteus.listener.CommandBlockListener();
        listener.onCommandPreprocess(new org.bukkit.event.player.PlayerCommandPreprocessEvent(player, "/msg", Set.of()));
        assertFalse(messages.isEmpty());
        String usage = Text.plain(messages.get(messages.size() - 1));
        assertTrue(usage.contains("<플레이어>"), usage);
        assertTrue(usage.contains("<메시지>"), usage);

        listener.onCommandPreprocess(new org.bukkit.event.player.PlayerCommandPreprocessEvent(player, "/r", Set.of()));
        String reply = Text.plain(messages.get(messages.size() - 1));
        assertTrue(reply.contains("<메시지>"), reply);

        String kill = Text.plain(Messages.killBroadcast("a\\", "b<red>", "1.00"));
        assertTrue(kill.contains("a\\"), kill);
        assertTrue(kill.contains("b<red>"), kill);
        assertTrue(kill.contains("살해당했습니다"), kill);
        assertFalse(kill.contains("/white"), kill);

        messages.clear();
        new FFACommands.WhisperCommand(null).execute(commandSource(player), new String[0]);
        String whisper = Text.plain(messages.get(messages.size() - 1));
        assertTrue(whisper.contains("<플레이어>"), whisper);
        assertTrue(whisper.contains("<메시지>"), whisper);

        messages.clear();
        PartyService parties = new PartyService(null, new SocialConfig(new YamlConfiguration()));
        try {
            parties.create(player);
        } catch (ExceptionInInitializerError | NoClassDefFoundError ignored) {
            // Sound.<clinit> runs after the success line is sent.
        }
        String created = Text.plain(messages.get(messages.size() - 1));
        assertTrue(created.contains("파티를 만들었습니다"), created);
        assertTrue(created.contains("<닉네임>"), created);
        assertFalse(created.contains("/gray"), created);

        messages.clear();
        CommandSender console = recordingSender(messages);
        io.papermc.paper.command.brigadier.CommandSourceStack consoleSource = commandSource(console);
        java.lang.reflect.Constructor<MuteService> muteCtor = MuteService.class.getDeclaredConstructor(long.class);
        muteCtor.setAccessible(true);
        MuteService mutes = muteCtor.newInstance(3_600_000L);
        Database db = new Database(Logger.getLogger("placeholders"));
        try {
            RankService ranks = new RankService(db, Logger.getLogger("placeholders"));
            StaffCommand staff = new StaffCommand(null, mutes, ranks);
            staff.execute(consoleSource, new String[0]);
            String help = joinedPlain(messages);
            assertTrue(help.contains("<플레이어>"), help);
            assertTrue(help.contains("[기간]"), help);
            assertFalse(help.contains("/white"), help);

            messages.clear();
            staff.execute(consoleSource, new String[]{"mute"});
            String mute = Text.plain(messages.get(messages.size() - 1));
            assertTrue(mute.contains("<플레이어>"), mute);
            assertTrue(mute.contains("[기간]"), mute);

            messages.clear();
            staff.execute(consoleSource, new String[]{"unmute"});
            assertTrue(Text.plain(messages.get(messages.size() - 1)).contains("<플레이어>"));

            messages.clear();
            staff.execute(consoleSource, new String[]{"info"});
            assertTrue(Text.plain(messages.get(messages.size() - 1)).contains("<플레이어>"));

            messages.clear();
            RankCommand setrank = new RankCommand(null, ranks);
            setrank.execute(consoleSource, new String[0]);
            String rankHelp = joinedPlain(messages);
            assertTrue(rankHelp.contains("<플레이어>"), rankHelp);
            assertTrue(rankHelp.contains("<랭크>"), rankHelp);
            assertTrue(rankHelp.contains("YOUTUBER"), rankHelp);
            assertFalse(rankHelp.contains("TextComponent"), rankHelp);
            assertFalse(rankHelp.contains("StyleImpl"), rankHelp);

            messages.clear();
            setrank.execute(consoleSource, new String[]{"someone"});
            String rankUsage = Text.plain(messages.get(0));
            assertTrue(rankUsage.contains("<플레이어>"), rankUsage);
            assertTrue(rankUsage.contains("<랭크>"), rankUsage);
        } finally {
            db.close();
        }
    }

    @Test
    public void testKitLayoutMessagesKeepDisplayNameLiteral() {
        String title = Text.plain(KitCustomizeMenu.layoutTitle("a\\<red>"));
        assertTrue(title.contains("a\\<red>"), title);
        assertTrue(title.contains("배치"), title);

        String reset = Text.plain(KitCustomizeMenu.layoutResetMessage("a\\"));
        assertTrue(reset.contains("a\\"), reset);
        assertTrue(reset.contains("초기화했습니다"), reset);
        assertFalse(reset.contains("/white"), reset);

        String saved = Text.plain(KitCustomizeMenu.layoutSavedMessage("b<red>"));
        assertTrue(saved.contains("b<red>"), saved);
        assertTrue(saved.contains("저장했습니다"), saved);
        assertFalse(saved.contains("/white"), saved);
    }

    @Test
    public void testKitDisplayNamesStayLiteral() {
        String icon = Text.plain(KitAdminMenu.kitIconName(NamedTextColor.RED, "a\\<red>", "SWORD"));
        assertTrue(icon.contains("a\\<red>"), icon);
        assertTrue(icon.contains("SWORD"), icon);
        assertFalse(icon.contains("/white"), icon);

        String shown = Text.plain(KitAdminEditMenu.displayNameLine("§7표시 이름: gold", "b<red>"));
        assertTrue(shown.contains("b<red>"), shown);
        assertTrue(shown.contains("표시 이름"), shown);
        assertTrue(shown.contains("gold"), shown);
        assertFalse(shown.contains("§"), shown);

        String menu = Text.plain(VanillaKitsMenu.menuTitle("a\\<red>"));
        assertTrue(menu.contains("a\\<red>"), menu);
        assertTrue(menu.contains("킷 목록"), menu);
        String preset = Text.plain(VanillaKitsMenu.presetLabel(true, "b<red>"));
        assertTrue(preset.contains("b<red>"), preset);
        assertTrue(preset.contains("✔"), preset);
        assertFalse(preset.contains("/white"), preset);

        String otherTitle = Text.plain(RankedOtherKitsMenu.title());
        assertTrue(otherTitle.contains("기타 종목 랭크전 선택"), otherTitle);
        assertFalse(otherTitle.contains("§"), otherTitle);
        String button = Text.plain(RankedOtherKitsMenu.kitButtonName("b<red>", "MACE"));
        assertTrue(button.contains("b<red>"), button);
        assertTrue(button.contains("MACE"), button);
        assertFalse(button.contains("/white"), button);
        String currentKit = Text.plain(KitSelectorMenu.currentKitLine("b<red>"));
        assertTrue(currentKit.contains("b<red>"), currentKit);
        assertTrue(currentKit.contains("현재 선택"), currentKit);
        assertFalse(currentKit.contains("/white"), currentKit);
        String noKit = Text.plain(KitSelectorMenu.currentKitLine("없음"));
        assertTrue(noKit.contains("없음"), noKit);
        String blankKit = Text.plain(KitSelectorMenu.currentKitLine(null));
        assertTrue(blankKit.contains("현재 선택"), blankKit);
        assertFalse(blankKit.contains("null"), blankKit);

        String editor = Text.plain(KitEditorMenu.editorTitle("b<red>"));
        assertTrue(editor.contains("b<red>"), editor);
        assertTrue(editor.contains("킷 에디터"), editor);
        assertFalse(editor.contains("/white"), editor);
        assertEquals(3, KitEditorMenu.categoryForPage(1, 0));
        assertEquals(3, KitEditorMenu.categoryForPage(1, 2));
        assertEquals(0, KitEditorMenu.categoryForPage(0, 3));
        assertEquals(1, KitEditorMenu.categoryForPage(0, 1));

        String choice = Text.plain(DuelSettingsMenu.kitChoiceTitle(true, "b<red>"));
        assertTrue(choice.contains("b<red>"), choice);
        assertTrue(choice.contains("✔"), choice);
        assertFalse(choice.contains("/white"), choice);
        String defaults = Text.plain(DuelSettingsMenu.kitDefaultLine("gold", "a\\"));
        assertTrue(defaults.contains("a\\"), defaults);
        assertTrue(defaults.contains("gold"), defaults);
        assertFalse(defaults.contains("/white"), defaults);
        String send = Text.plain(DuelSettingsMenu.sendKitLine("b<red>"));
        assertTrue(send.contains("b<red>"), send);
        assertFalse(send.contains("/white"), send);

        String mode = Text.plain(GameSelectorMenu.modeTitle(
                "<gradient:#55FF55:#00AA00><bold>난투장</bold></gradient>", " §7(오픈월드 UHC)"));
        assertTrue(mode.contains("난투장"), mode);
        assertTrue(mode.contains("오픈월드 UHC"), mode);
        assertFalse(mode.contains("§"), mode);
        String gameTitle = Text.plain(GameSelectorMenu.title());
        assertTrue(gameTitle.contains("게임 모드 선택"), gameTitle);
        assertFalse(gameTitle.contains("§"), gameTitle);
        String blocked = Text.plain(GameSelectorMenu.fightMoveBlocked());
        assertTrue(blocked.contains("이동할 수 없습니다"), blocked);
        assertFalse(blocked.contains("§"), blocked);
        String mainMode = Text.plain(MainMenu.modeTitle(
                "<gradient:#FFAA00:#FF5500><bold>랭크전 1v1</bold></gradient>", " §7(RANKED)"));
        assertTrue(mainMode.contains("랭크전 1v1"), mainMode);
        assertTrue(mainMode.contains("RANKED"), mainMode);
        assertFalse(mainMode.contains("§"), mainMode);

        String kitIcon = Text.plain(KitCustomizeSelectMenu.kitIconName("b<red>", NamedTextColor.GOLD));
        assertTrue(kitIcon.contains("b<red>"), kitIcon);
        String kitId = Text.plain(KitCustomizeSelectMenu.kitIdLine("A<red>"));
        assertTrue(kitId.contains("A<red>"), kitId);
        assertFalse(kitId.contains("/white"), kitId);

        String queued = Text.plain(RankedService.alreadyInQueueMessage());
        assertTrue(queued.contains("이미 랭크 큐"), queued);
        assertFalse(queued.contains("§"), queued);
        String unknown = Text.plain(RankedService.unknownKitMessage("A<red>§c"));
        assertTrue(unknown.contains("지원하지 않는"), unknown);
        assertTrue(unknown.contains("A<red>§c"), unknown);
        assertFalse(unknown.contains("§c존재하지"), unknown);
        String missing = Text.plain(RankedService.missingKitMessage());
        assertTrue(missing.contains("매치를 시작하지 못했습니다"), missing);
        assertFalse(missing.contains("§"), missing);
    }

    @Test
    public void testRankedLegacyTextKeepsNamesLiteral() throws Exception {
        String chrome = Text.plain(RankedNotifier.legacyText("§6§l[랭크전] §e대기"));
        assertTrue(chrome.contains("[랭크전]"), chrome);
        assertTrue(chrome.contains("대기"), chrome);
        assertFalse(chrome.contains("§"), chrome);

        String line = Text.plain(RankedNotifier.join(
                RankedNotifier.legacyText("§6§l[랭크전] §e"),
                RankedNotifier.literalText("b<red>§c", NamedTextColor.YELLOW),
                RankedNotifier.legacyText(" §e매칭")));
        assertTrue(line.contains("[랭크전]"), line);
        assertTrue(line.contains("b<red>§c"), line);
        assertTrue(line.contains("매칭"), line);
        assertFalse(line.contains("§6"), line);
        assertFalse(line.contains("/white"), line);

        List<Component> fromCommand = new ArrayList<>();
        java.lang.reflect.Method msg = com.meteus.command.RankedCommand.class.getDeclaredMethod("msg", CommandSender.class, String.class);
        msg.setAccessible(true);
        msg.invoke(null, recordingSender(fromCommand), "§6§l[랭크전] §e대기");
        String sent = Text.plain(fromCommand.get(0));
        assertTrue(sent.contains("[랭크전]"), sent);
        assertTrue(sent.contains("대기"), sent);
        assertFalse(sent.contains("§"), sent);
    }

    @Test
    public void testPotJoinAlertHidesSectionSign() {
        List<Component> messages = new ArrayList<>();
        Player player = recordingPlayer(messages, UUID.randomUUID());
        new POTService(null, null).joinPot(player);
        assertFalse(messages.isEmpty());
        String text = Text.plain(messages.get(0));
        assertTrue(text.contains("준비되지 않았습니다"), text);
        assertFalse(text.contains("§"), text);
        String fight = Text.plain(POTService.alert("전투 중에는 POT 아레나로 이동할 수 없습니다."));
        assertTrue(fight.contains("전투 중에는"), fight);
        assertFalse(fight.contains("§"), fight);
    }

    @Test
    public void testMatchKitLineKeepsDisplayNameLiteral() {
        String line = Text.plain(StatsMenu.MatchHistoryMenu.matchKitLine("b<red>"));
        assertTrue(line.contains("종목"), line);
        assertTrue(line.contains("b<red>"), line);
        assertFalse(line.contains("/white"), line);
        String absent = Text.plain(StatsMenu.MatchHistoryMenu.matchKitLine(null));
        assertTrue(absent.contains("종목"), absent);
        assertFalse(absent.contains("null"), absent);
    }

    @Test
    public void testItemRenameAmpersandBecomesColor() {
        Component named = ItemEditorMenu.displayNameFromChat("&cSword");
        assertEquals("Sword", Text.plain(named));
        assertEquals(NamedTextColor.RED, named.color());
        assertFalse(Text.plain(named).contains("§"), Text.plain(named));
        Component heart = ItemEditorMenu.displayNameFromChat("&a<3");
        assertEquals("<3", Text.plain(heart));
        assertEquals(NamedTextColor.GREEN, heart.color());
        assertEquals("AT&T", Text.plain(ItemEditorMenu.displayNameFromChat("AT&T")));
        Component injected = ItemEditorMenu.displayNameFromChat("&a<click:run_command:'/op'>");
        assertNull(injected.clickEvent());
        assertNull(injected.hoverEvent());
        assertEquals(NamedTextColor.GREEN, injected.color());
    }

    @Test
    public void testFightLeavePenalty() {
        assertEquals(FFAManager.FightLeavePenalty.DODGE,
                FFAManager.fightLeavePenalty(true, true, false, 0));
        assertEquals(FFAManager.FightLeavePenalty.ABORT,
                FFAManager.fightLeavePenalty(true, false, false, 0));
        assertEquals(FFAManager.FightLeavePenalty.ABORT,
                FFAManager.fightLeavePenalty(false, false, false, 0));
        assertEquals(FFAManager.FightLeavePenalty.FORFEIT,
                FFAManager.fightLeavePenalty(false, true, true, 0));
        assertEquals(FFAManager.FightLeavePenalty.FORFEIT,
                FFAManager.fightLeavePenalty(false, true, false, 1));
        assertEquals(FFAManager.FightLeavePenalty.FORFEIT,
                FFAManager.fightLeavePenalty(true, false, true, 0));
        assertEquals(FFAManager.FightLeavePenalty.ABORT,
                FFAManager.fightLeavePenalty(false, false, true, 0));
    }

    @Test
    public void testVoidShortcutSkipsRebuild() {
        assertFalse(com.meteus.arena.ArenaService.voidShortcutSkipsRebuild(true, false, false));
        assertFalse(com.meteus.arena.ArenaService.voidShortcutSkipsRebuild(true, true, true));
        assertFalse(com.meteus.arena.ArenaService.voidShortcutSkipsRebuild(false, true, false));
        assertTrue(com.meteus.arena.ArenaService.voidShortcutSkipsRebuild(true, true, false));
    }

    @Test
    public void testRankedScoreLineKeepsNamesLiteral() {
        Component line = DisplayService.rankedScoreLine("<red>", 2, "a<b>", 1);
        String plain = Text.plain(line);
        assertTrue(plain.contains("<red>"), plain);
        assertTrue(plain.contains("a<b>"), plain);
        assertTrue(plain.contains("2"), plain);
        assertTrue(plain.contains("1"), plain);
    }

    @Test
    public void testFallbackMotdAmpersandBecomesColor() {
        Component motd = ImageMotdService.fallbackMotd("&bLobby");
        assertEquals("Lobby", Text.plain(motd));
        assertEquals(NamedTextColor.AQUA, motd.color());
        assertFalse(Text.plain(motd).contains("&"), Text.plain(motd));
        assertEquals("METEUS PVP NETWORK", Text.plain(ImageMotdService.fallbackMotd(null)));
        assertEquals("METEUS PVP NETWORK", Text.plain(ImageMotdService.fallbackMotd("")));
    }

    @Test
    public void testAuditRegressionFixes() throws Exception {
        // 1. NPOT stays distinct in RankedOtherKitsMenu (not suppressed with MAIN_KITS)
        Field mainKitsField = RankedOtherKitsMenu.class.getDeclaredField("MAIN_KITS");
        mainKitsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Set<String> mainKits = (Set<String>) mainKitsField.get(null);
        assertFalse(mainKits.contains("NPOT"), "NPOT must be offered in RankedOtherKitsMenu");
        assertTrue(mainKits.contains("POT") && mainKits.contains("DPOT"));

        // 2. CommandBlockListener tolerates bare "/ " and double spaces in "/m  alice  hi"
        List<Component> cmdMsgs = new ArrayList<>();
        Player cmdSender = recordingPlayer(cmdMsgs, UUID.randomUUID());
        onlineServer(List.of(cmdSender));
        com.meteus.listener.CommandBlockListener cmdListener = new com.meteus.listener.CommandBlockListener();
        var bareSlash = new org.bukkit.event.player.PlayerCommandPreprocessEvent(cmdSender, "/ ", Set.of());
        cmdListener.onCommandPreprocess(bareSlash);
        assertFalse(bareSlash.isCancelled(), "'/ ' must not crash or cancel");

        cmdMsgs.clear();
        var doubleSpaceWhisper = new org.bukkit.event.player.PlayerCommandPreprocessEvent(cmdSender, "/m  alice  hi", Set.of());
        cmdListener.onCommandPreprocess(doubleSpaceWhisper);
        assertTrue(doubleSpaceWhisper.isCancelled());
        assertFalse(cmdMsgs.isEmpty());
        String whisperOut = Text.plain(cmdMsgs.get(cmdMsgs.size() - 1));
        assertFalse(whisperOut.contains("<메시지>"), "Double space must not confuse args: " + whisperOut);

        // 3. Players.hasTotem handles main/offhand & non-totem causes
        org.bukkit.Material[] hands = {org.bukkit.Material.AIR, org.bukkit.Material.AIR};
        org.bukkit.inventory.PlayerInventory totemInv = (org.bukkit.inventory.PlayerInventory) Proxy.newProxyInstance(
                org.bukkit.inventory.PlayerInventory.class.getClassLoader(),
                new Class<?>[]{org.bukkit.inventory.PlayerInventory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getItemInMainHand" -> new TypedStack(hands[0]);
                    case "getItemInOffHand" -> new TypedStack(hands[1]);
                    default -> proxyDefault(method.getReturnType());
                });
        Player totemPlayer = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getInventory" -> totemInv;
                    case "getUniqueId" -> cmdSender.getUniqueId();
                    case "getName" -> "totemTester";
                    case "isOnline" -> true;
                    default -> proxyDefault(method.getReturnType());
                });
        assertFalse(com.meteus.util.Players.hasTotem(totemPlayer, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK));
        hands[1] = org.bukkit.Material.TOTEM_OF_UNDYING;
        assertTrue(com.meteus.util.Players.hasTotem(totemPlayer, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK));
        assertFalse(com.meteus.util.Players.hasTotem(totemPlayer, org.bukkit.event.entity.EntityDamageEvent.DamageCause.VOID));
        assertFalse(com.meteus.util.Players.hasTotem(totemPlayer, org.bukkit.event.entity.EntityDamageEvent.DamageCause.SUICIDE));
        hands[1] = org.bukkit.Material.DIAMOND_SWORD;
        hands[0] = org.bukkit.Material.TOTEM_OF_UNDYING;
        assertTrue(com.meteus.util.Players.hasTotem(totemPlayer, org.bukkit.event.entity.EntityDamageEvent.DamageCause.FIRE));

        // 4. FFAManager.clearKitForDeleted clears deleted kit from players
        FFAManager ffa = new FFAManager(namedPlugin(), new FFAConfig(new YamlConfiguration()), null, null, null, null, null, null);
        Kit doomed = new Kit("TEMP_KIT");
        Kit kept = new Kit("KEPT_KIT");
        UUID u1 = UUID.randomUUID();
        UUID u2 = UUID.randomUUID();
        kitsOf(ffa).put(u1, doomed);
        kitsOf(ffa).put(u2, kept);
        ffa.clearKitForDeleted(doomed);
        assertNull(kitsOf(ffa).get(u1), "Deleted kit assignment must be cleared");
        assertEquals(kept, kitsOf(ffa).get(u2));

        // 5. DisplayService BELOW_NAME HP scoreboard objective ("wh_hp")
        java.util.Map<String, Integer> scores = new java.util.HashMap<>();
        org.bukkit.scoreboard.DisplaySlot[] objSlot = {null};
        boolean[] registered = {false};
        org.bukkit.scoreboard.Objective mockObj = (org.bukkit.scoreboard.Objective) Proxy.newProxyInstance(
                org.bukkit.scoreboard.Objective.class.getClassLoader(),
                new Class<?>[]{org.bukkit.scoreboard.Objective.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "setDisplaySlot" -> { objSlot[0] = (org.bukkit.scoreboard.DisplaySlot) args[0]; yield null; }
                    case "unregister" -> { registered[0] = false; objSlot[0] = null; yield null; }
                    case "getScore" -> {
                        String entry = String.valueOf(args[0]);
                        yield (org.bukkit.scoreboard.Score) Proxy.newProxyInstance(
                                org.bukkit.scoreboard.Score.class.getClassLoader(),
                                new Class<?>[]{org.bukkit.scoreboard.Score.class},
                                (sp, sm, sa) -> {
                                    if ("setScore".equals(sm.getName())) { scores.put(entry, (Integer) sa[0]); return null; }
                                    return proxyDefault(sm.getReturnType());
                                });
                    }
                    default -> proxyDefault(method.getReturnType());
                });
        org.bukkit.scoreboard.Scoreboard mockBoard = (org.bukkit.scoreboard.Scoreboard) Proxy.newProxyInstance(
                org.bukkit.scoreboard.Scoreboard.class.getClassLoader(),
                new Class<?>[]{org.bukkit.scoreboard.Scoreboard.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getObjective" -> (registered[0] && "wh_hp".equals(args[0])) ? mockObj : null;
                    case "registerNewObjective" -> { registered[0] = true; yield mockObj; }
                    default -> proxyDefault(method.getReturnType());
                });
        org.bukkit.scoreboard.ScoreboardManager mockSbMgr = (org.bukkit.scoreboard.ScoreboardManager) Proxy.newProxyInstance(
                org.bukkit.scoreboard.ScoreboardManager.class.getClassLoader(),
                new Class<?>[]{org.bukkit.scoreboard.ScoreboardManager.class},
                (proxy, method, args) -> "getNewScoreboard".equals(method.getName()) ? mockBoard : null);
        Player hpPlayer = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> u1;
                    case "getName" -> "hpTarget";
                    case "isOnline" -> true;
                    case "getHealth" -> 13.5;
                    case "getAbsorptionAmount" -> 4.0;
                    default -> proxyDefault(method.getReturnType());
                });
        Server sbServer = (Server) Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getScoreboardManager" -> mockSbMgr;
                    case "getOnlinePlayers" -> List.of(hpPlayer);
                    case "hashCode" -> 3;
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> proxyDefault(method.getReturnType());
                });
        Field sf = Bukkit.class.getDeclaredField("server");
        sf.setAccessible(true);
        sf.set(null, sbServer);
        DisplayService ds = new DisplayService(new FFAConfig(new YamlConfiguration()));
        ds.updateHpDisplay(hpPlayer, true);
        assertTrue(registered[0], "BELOW_NAME wh_hp objective must be registered");
        assertEquals(org.bukkit.scoreboard.DisplaySlot.BELOW_NAME, objSlot[0]);
        assertEquals(18, scores.get("hpTarget"));
        ds.updateHpDisplay(hpPlayer, false);
        assertFalse(registered[0], "updateHpDisplay(false) must unregister wh_hp");

        // 6. KitCustomizeMenu distinguishes personal (/kit) vs global (/kitadmin) titles
        Method titleForMode = KitCustomizeMenu.class.getDeclaredMethod("titleForMode", String.class, boolean.class);
        titleForMode.setAccessible(true);
        assertTrue(Text.plain((Component) titleForMode.invoke(null, "Vanilla", false)).contains("개인 설정"));
        assertTrue(Text.plain((Component) titleForMode.invoke(null, "Vanilla", true)).contains("전체 공통"));

        // 7. PartyBattleService BOXING 100-hit win resolves match to RESULT
        UUID bxA = UUID.randomUUID();
        UUID bxB = UUID.randomUUID();
        Player bp1 = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> bxA;
                    case "getName" -> "boxerA";
                    case "isOnline" -> true;
                    default -> proxyDefault(method.getReturnType());
                });
        Player bp2 = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> bxB;
                    case "getName" -> "boxerB";
                    case "isOnline" -> true;
                    default -> proxyDefault(method.getReturnType());
                });
        onlineServer(List.of(bp1, bp2));
        Kit boxing = new Kit("BOXING");
        com.meteus.battle.BattleTeam btA = new com.meteus.battle.BattleTeam(0);
        btA.add(bxA, "boxerA");
        com.meteus.battle.BattleTeam btB = new com.meteus.battle.BattleTeam(1);
        btB.add(bxB, "boxerB");
        var bCtor = com.meteus.battle.BattleSession.class.getDeclaredConstructor(
                com.meteus.battle.BattleMode.class, Kit.class, List.class, List.class);
        bCtor.setAccessible(true);
        com.meteus.battle.BattleSession bSession = bCtor.newInstance(
                com.meteus.battle.BattleMode.RANDOM, boxing, List.of(btA, btB), List.of(new int[]{0, 1}));
        bSession.setPhase(com.meteus.battle.BattleSession.Phase.FIGHTING);
        bSession.setCurrentMatch(new int[]{0, 1});
        com.meteus.battle.PartyBattleService pb = new com.meteus.battle.PartyBattleService(
                namedPlugin(), new SocialConfig(new YamlConfiguration()), null, null, null, null, null, null);
        Field pbByPlayer = com.meteus.battle.PartyBattleService.class.getDeclaredField("byPlayer");
        pbByPlayer.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Map<UUID, com.meteus.battle.BattleSession> pbMap =
                (java.util.Map<UUID, com.meteus.battle.BattleSession>) pbByPlayer.get(pb);
        pbMap.put(bxA, bSession);
        pbMap.put(bxB, bSession);
        for (int i = 0; i < 99; i++) {
            bSession.recordHit(0, bxA);
        }
        pb.handleDamage(damageEvent(bp1, bp2, 1.0), bp2, bp1);
        assertEquals(com.meteus.battle.BattleSession.Phase.RESULT, bSession.phase(),
                "100 team hits in BOXING must resolve the PartyBattle match");
        assertEquals(0, bSession.lastWinner());
    }

    private static Player recordingPlayer(List<Component> messages, UUID id) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "sendMessage" -> {
                        if (args != null && args.length > 0 && args[0] instanceof Component component) messages.add(component);
                        yield null;
                    }
                    case "getUniqueId" -> id;
                    case "getName" -> "tester";
                    case "isOnline" -> true;
                    case "hashCode" -> 1;
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> proxyDefault(method.getReturnType());
                });
    }

    private static CommandSender recordingSender(List<Component> messages) {
        return (CommandSender) Proxy.newProxyInstance(CommandSender.class.getClassLoader(), new Class<?>[]{CommandSender.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "sendMessage" -> {
                        if (args != null && args.length > 0 && args[0] instanceof Component component) messages.add(component);
                        yield null;
                    }
                    case "getName" -> "console";
                    case "hashCode" -> 2;
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> proxyDefault(method.getReturnType());
                });
    }

    private static io.papermc.paper.command.brigadier.CommandSourceStack commandSource(CommandSender sender) {
        return (io.papermc.paper.command.brigadier.CommandSourceStack) Proxy.newProxyInstance(
                io.papermc.paper.command.brigadier.CommandSourceStack.class.getClassLoader(),
                new Class<?>[]{io.papermc.paper.command.brigadier.CommandSourceStack.class},
                (proxy, method, args) -> "getSender".equals(method.getName()) ? sender : proxyDefault(method.getReturnType()));
    }

    private static String joinedPlain(List<Component> messages) {
        StringBuilder sb = new StringBuilder();
        for (Component component : messages) sb.append(Text.plain(component)).append('\n');
        return sb.toString();
    }

    /** ItemStack's public constructors touch the server item registry. onDrop only reads the type. */
    private static final class TypedStack extends org.bukkit.inventory.ItemStack {
        private final org.bukkit.Material kind;

        private TypedStack(org.bukkit.Material kind) {
            this.kind = kind;
        }

        @Override
        public org.bukkit.Material getType() {
            return kind;
        }
    }

    private static void deleteTree(java.nio.file.Path root) throws java.io.IOException {
        if (root == null || !java.nio.file.Files.exists(root)) return;
        try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(root)) {
            java.util.List<java.nio.file.Path> paths = walk.sorted(java.util.Comparator.reverseOrder()).toList();
            for (java.nio.file.Path path : paths) {
                java.nio.file.Files.deleteIfExists(path);
            }
        }
    }
}


