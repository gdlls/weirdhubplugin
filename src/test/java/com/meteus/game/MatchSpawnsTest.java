package com.meteus.game;

import com.meteus.arena.Cell;
import com.meteus.battle.PartyBattleService;
import com.meteus.config.FFAConfig;
import com.meteus.kit.Kit;
import com.meteus.ui.DisplayService;
import com.meteus.util.Text;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 1대1·팀 스폰은 마주 보고, 개인전은 중앙에 모이며, 모드 보드는 서로 다른 제목을 쓴다. */
public class MatchSpawnsTest {

    /** Gradle test 태스크는 유니코드 경로에서 꺼져 있어서, verifyMatchSpawns 가 이 main 을 실행한다. */
    public static void main(String[] args) throws Exception {
        MatchSpawnsTest test = new MatchSpawnsTest();
        Method[] methods = MatchSpawnsTest.class.getDeclaredMethods();
        Arrays.sort(methods, Comparator.comparing(Method::getName));
        int passed = 0;
        for (Method method : methods) {
            if (method.getAnnotation(Test.class) == null || method.getParameterCount() != 0) continue;
            System.out.println("Running " + method.getName() + "...");
            try {
                method.invoke(test);
            } catch (java.lang.reflect.InvocationTargetException e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof Exception ex) throw ex;
                if (cause instanceof Error err) throw err;
                throw e;
            }
            passed++;
            System.out.println(method.getName() + " PASSED");
        }
        if (passed < 5) throw new IllegalStateException("spawn tests did not all run: " + passed);
        System.out.println("MatchSpawnsTest: " + passed + " tests PASSED");
    }

    @Test
    public void facingPairsLookAtEachOtherAndLeaveTheCenter() {
        Location[] first = MatchSpawns.facingPair(null, 0.5, 70, 0.5, 0, 1);
        assertTrue(distance(first[0], 0.5, 0.5) >= 6.0, "radius is at least 6 even when asked for less");
        assertTrue(MatchSpawns.looksToward(first[0], first[1]));
        assertTrue(MatchSpawns.looksToward(first[1], first[0]));
        assertTrue(distance(first[0], first[1]) > 10.0);

        java.util.Set<String> spots = new java.util.HashSet<>();
        for (int slot = 0; slot < MatchSpawns.PAIR_SLOTS; slot++) {
            Location[] pair = MatchSpawns.facingPair(null, 10, 70, -4, slot, 18);
            assertTrue(MatchSpawns.looksToward(pair[0], pair[1]), "slot " + slot);
            assertTrue(MatchSpawns.looksToward(pair[1], pair[0]), "slot " + slot);
            assertTrue(distance(pair[0], 10, -4) >= 18.0 - 0.01);
            assertTrue(distance(pair[0], pair[1]) > 30.0, "slot " + slot);
            for (Location spot : pair) {
                String key = Math.round(spot.getX() * 10) + ":" + Math.round(spot.getZ() * 10);
                assertTrue(spots.add(key), "slot " + slot + " reused " + key);
            }
        }
    }

    @Test
    public void ffaClusterStaysOnTheCenter() {
        Location center = new Location(null, 0.5, 66, -116.5, 90f, 10f);
        Location origin = MatchSpawns.ffaCluster(center, 0);
        assertEquals(0.5, origin.getX(), 1.0e-9);
        assertEquals(66.0, origin.getY(), 1.0e-9);
        assertEquals(-116.5, origin.getZ(), 1.0e-9);
        assertEquals(0f, origin.getYaw(), 0.01f);
        assertEquals(90f, center.getYaw(), 0.01f, "cluster must not rewrite the caller's location");

        for (int i = 1; i <= 24; i++) {
            Location spot = MatchSpawns.ffaCluster(center, i);
            double away = distance(spot, center.getX(), center.getZ());
            assertTrue(away > 0.2 && away <= MatchSpawns.FFA_CLUSTER_RADIUS + 1.0e-9, "index " + i + " at " + away);
            assertTrue(MatchSpawns.looksToward(spot, center), "index " + i);
        }
        assertNull(MatchSpawns.ffaCluster(null, 3));
    }

    @Test
    public void cellAndTeamSpawnsFaceEachOther() {
        Cell cell = new Cell(0, null, 100, 200, 20, 64, 0, 256);
        assertTrue(MatchSpawns.looksToward(cell.spawn1(), cell.spawn2()));
        assertTrue(MatchSpawns.looksToward(cell.spawn2(), cell.spawn1()));

        Location red = PartyBattleService.spawnPoint(cell, 0, 0, 1);
        Location blue = PartyBattleService.spawnPoint(cell, 1, 0, 1);
        assertTrue(MatchSpawns.looksToward(red, blue));
        assertTrue(MatchSpawns.looksToward(blue, red));
        assertTrue(red.getZ() < cell.centerZ() + 0.5);
        assertTrue(blue.getZ() > cell.centerZ() + 0.5);

        Location wing = PartyBattleService.spawnPoint(cell, 0, 3, 5);
        Location other = PartyBattleService.spawnPoint(cell, 1, 2, 5);
        assertTrue(MatchSpawns.looksToward(wing, other));
        assertTrue(MatchSpawns.looksToward(other, wing));
    }

    @Test
    public void endedFightWithoutLobbyDoesNotThrow() throws Exception {
        FFAManager ffa = new FFAManager(null, new FFAConfig(new YamlConfiguration()), null, null, null, null, null, null);
        UUID id = UUID.randomUUID();
        FightSession session = new FightSession(id, UUID.randomUUID(), new Kit("SWORD"), null);
        session.setRoundSpawns(new Location(null, 3, 70, 3), new Location(null, 8, 70, 8));
        java.lang.reflect.Field fights = FFAManager.class.getDeclaredField("fights");
        fights.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.concurrent.ConcurrentHashMap<UUID, FightSession> map =
                (java.util.concurrent.ConcurrentHashMap<UUID, FightSession>) fights.get(ffa);
        map.put(id, session);

        org.bukkit.entity.Player player = (org.bukkit.entity.Player) java.lang.reflect.Proxy.newProxyInstance(
                org.bukkit.entity.Player.class.getClassLoader(),
                new Class<?>[]{org.bukkit.entity.Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "isOnline" -> true;
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == (args == null ? null : args[0]);
                    default -> {
                        if (method.getReturnType() == boolean.class) yield false;
                        if (method.getReturnType() == int.class) yield 0;
                        yield null;
                    }
                });
        Location during = ffa.respawnLocation(player);
        assertEquals(3.0, during.getX(), 0.0);
        assertTrue(session.tryEnd());
        assertNull(ffa.respawnLocation(player), "끝난 경기는 로비가 없으면 null 이고, 아레나가 없어도 터지지 않는다");
    }

    @Test
    public void scoreboardsUseSeparateTitles() throws Exception {
        DisplayService displays = new DisplayService(new FFAConfig(new YamlConfiguration()));
        DisplayService.SidebarSnapshot rankedSnap = render(displays, 0);
        assertTrue(rankedSnap.isRankedActionBar(), "ranked uses action bar rather than sidebar");
        assertNull(rankedSnap.title());
        assertTrue(Text.plain(rankedSnap.actionBarMsg()).contains("/"));

        assertTrue(plain(render(displays, 4)).contains("연습장"));
        assertTrue(plain(render(displays, 5)).contains("듀얼"));
        assertTrue(plain(render(displays, 7)).contains("팀전"));
        assertNotEquals(plain(render(displays, 4)), plain(render(displays, 5)));
        assertNotEquals(plain(render(displays, 5)), plain(render(displays, 7)));
        String duelBody = body(render(displays, 5));
        String practiceBody = body(render(displays, 4));
        assertTrue(duelBody.contains("PlayerA") && duelBody.contains("PlayerB"), duelBody);
        assertTrue(duelBody.contains("승리 점수 : 2"), duelBody);
        assertTrue(duelBody.contains("레드팀") && duelBody.contains("블루팀"), "preserve the established duel team headers");
        assertTrue(!practiceBody.contains("PlayerA"), practiceBody);
        assertTrue(!practiceBody.contains("선승"), practiceBody);
    }

    private static String plain(DisplayService.SidebarSnapshot snap) {
        return Text.plain(snap.title());
    }

    private static String body(DisplayService.SidebarSnapshot snap) {
        StringBuilder out = new StringBuilder();
        for (var line : snap.lines()) out.append(Text.plain(line)).append('\n');
        return out.toString();
    }

    private static DisplayService.SidebarSnapshot render(DisplayService displays, int mode) throws Exception {
        Class<?> inputClass = null;
        for (Class<?> nested : DisplayService.class.getDeclaredClasses()) {
            if (nested.getSimpleName().equals("SidebarRenderInput")) inputClass = nested;
        }
        Constructor<?> ctor = inputClass.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        Class<?> participant = Class.forName(DisplayService.class.getName() + "$DuelParticipant");
        Constructor<?> participantCtor = participant.getDeclaredConstructors()[0];
        participantCtor.setAccessible(true);
        Object input = ctor.newInstance(
                UUID.randomUUID(), 1L, mode, "me", "20.0",
                3, 1, 2, 4, 75.0, 6,
                "Sword", 1, 0, 2, "방식",
                mode == 5 ? List.of(participantCtor.newInstance("PlayerA", 20, true)) : List.of(),
                mode == 5 ? List.of(participantCtor.newInstance("PlayerB", 30, true)) : List.of(), List.of(), null,
                "1팀", "2팀", "aqua", "red");
        Method render = DisplayService.class.getDeclaredMethod("renderSnapshot", inputClass);
        render.setAccessible(true);
        return (DisplayService.SidebarSnapshot) render.invoke(displays, input);
    }

    private static double distance(Location loc, double x, double z) {
        return Math.hypot(loc.getX() - x, loc.getZ() - z);
    }

    private static double distance(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }
}
