package com.meteus;

import com.meteus.arena.ArenaService;
import com.meteus.config.FFAConfig;
import com.meteus.game.FFAManager;
import com.meteus.game.FightSession;
import com.meteus.listener.CombatListener;
import com.meteus.test.VanillaKitEditorTest;
import com.meteus.util.ChunkTickets;
import com.meteus.util.NmsUtil;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.LingeringPotionSplashEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** Regressions for a stock Paper runtime, without any MEPER bridge classes. */
public final class PaperCompatibilityTest {
    public static void main(String[] args) throws Exception {
        VanillaKitEditorTest.setupGlobalServer();
        int passed = 0;
        for (Method method : PaperCompatibilityTest.class.getDeclaredMethods()) {
            if (!method.getName().startsWith("test")) continue;
            method.invoke(new PaperCompatibilityTest());
            System.out.println("[PASS] " + method.getName());
            passed++;
        }
        System.out.println("Paper compatibility: " + passed + " PASSED");
    }

    public void testSharedPaperTicketsAreReleasedOnlyByTheLastOwner() {
        TicketWorld w = new TicketWorld();
        Plugin plugin = plugin("tickets");
        assertFalse(ChunkTickets.isSingleChunk());
        ChunkTickets.add(w.world, -5, 7, plugin, "cell", ChunkTickets.Kind.FORCE);
        ChunkTickets.add(w.world, -5, 7, plugin, "build", ChunkTickets.Kind.TICKET);
        ChunkTickets.add(w.world, -5, 7, plugin, "cell", ChunkTickets.Kind.FORCE);
        assertEquals(1, w.adds);
        ChunkTickets.remove(w.world, -5, 7, plugin, "unknown", ChunkTickets.Kind.FORCE);
        ChunkTickets.remove(w.world, -5, 7, plugin, "cell", ChunkTickets.Kind.FORCE);
        assertEquals(0, w.removes);
        ChunkTickets.remove(w.world, -5, 7, plugin, "build", ChunkTickets.Kind.TICKET);
        assertEquals(1, w.removes);
        ChunkTickets.remove(w.world, -5, 7, plugin, "build", ChunkTickets.Kind.TICKET);
        assertEquals(1, w.removes);
        assertEquals(0, w.forceWrites, "Paper leases must never persist global force-load flags");
    }

    public void testTicketCleanupIsScopedAndAllowsReacquisition() {
        TicketWorld w = new TicketWorld(), otherWorld = new TicketWorld();
        Plugin a = plugin("a"), b = plugin("b");
        ChunkTickets.add(w.world, 0, 0, a, "spawn", ChunkTickets.Kind.FORCE);
        ChunkTickets.add(w.world, 0, 0, b, "spawn", ChunkTickets.Kind.FORCE);
        ChunkTickets.add(otherWorld.world, 0, 0, a, "spawn", ChunkTickets.Kind.FORCE);
        ChunkTickets.removeAll(w.world, a);
        ChunkTickets.add(w.world, 0, 0, a, "spawn", ChunkTickets.Kind.FORCE);
        assertEquals(3, w.adds);
        ChunkTickets.remove(otherWorld.world, 0, 0, a, "spawn", ChunkTickets.Kind.FORCE);
        ChunkTickets.remove(w.world, 0, 0, b, "spawn", ChunkTickets.Kind.FORCE);
        assertEquals(1, w.removes);
        assertEquals(1, otherWorld.removes);
        ChunkTickets.removeAll(w.world, a);
    }

    public void testFailedTicketAddCanBeRetried() {
        TicketWorld w = new TicketWorld();
        Plugin plugin = plugin("retry");
        w.failAdd = true;
        assertThrows(IllegalStateException.class,
                () -> ChunkTickets.add(w.world, 1, 2, plugin, "owner", ChunkTickets.Kind.TICKET));
        w.failAdd = false;
        ChunkTickets.add(w.world, 1, 2, plugin, "owner", ChunkTickets.Kind.TICKET);
        assertEquals(2, w.adds);
        ChunkTickets.removeAll(w.world, plugin);
    }

    public void testFailedTicketRemoveCanBeRetried() {
        TicketWorld w = new TicketWorld();
        Plugin plugin = plugin("retry-remove");
        ChunkTickets.add(w.world, 1, 2, plugin, "owner", ChunkTickets.Kind.FORCE);
        w.failRemove = true;
        assertThrows(IllegalStateException.class,
                () -> ChunkTickets.remove(w.world, 1, 2, plugin, "owner", ChunkTickets.Kind.FORCE));
        w.failRemove = false;
        ChunkTickets.remove(w.world, 1, 2, plugin, "owner", ChunkTickets.Kind.FORCE);
        assertEquals(2, w.removes);
    }

    public void testSplashAndCloudExcludeSpectatorsAndOtherFights() throws Exception {
        CombatFixture f = new CombatFixture();
        var splash = f.splash();
        f.listener.onSplash(splash);
        assertEquals(1, splash.getIntensity(f.a.player));
        assertEquals(1, splash.getIntensity(f.b.player));
        assertEquals(0, splash.getIntensity(f.outsider.player));
        assertEquals(0, splash.getIntensity(f.mob));
        var cloud = f.cloudApply();
        f.listener.onCloudApply(cloud);
        assertEquals(List.of(f.a.player, f.b.player), cloud.getAffectedEntities());
        f.a.hidden = f.b.player;
        cloud = f.cloudApply();
        f.listener.onCloudApply(cloud);
        assertEquals(List.of(f.a.player), cloud.getAffectedEntities());
    }

    public void testCountdownAndEndedFightsCannotApplyPotions() throws Exception {
        CombatFixture f = new CombatFixture();
        f.session.setState(FightSession.State.COUNTDOWN);
        var splash = f.splash();
        f.listener.onSplash(splash);
        assertTrue(splash.getAffectedEntities().isEmpty());
        f.session.setState(FightSession.State.FIGHTING);
        f.session.markEnded();
        var cloud = f.cloudApply();
        f.listener.onCloudApply(cloud);
        assertTrue(cloud.getAffectedEntities().isEmpty());
        var lingering = new LingeringPotionSplashEvent(f.potion, f.cloud);
        f.listener.onLingeringSplash(lingering);
        assertTrue(lingering.isCancelled());
    }

    public void testOldPotionCannotAffectANewRound() throws Exception {
        CombatFixture f = new CombatFixture();
        var lingering = new LingeringPotionSplashEvent(f.potion, f.cloud);
        f.listener.onLingeringSplash(lingering);
        assertFalse(lingering.isCancelled());
        f.session.nextRound();
        f.session.setState(FightSession.State.FIGHTING);
        var cloud = f.cloudApply();
        f.listener.onCloudApply(cloud);
        assertTrue(cloud.getAffectedEntities().isEmpty());
    }

    public void testProjectileCannotHitAnUnrelatedVisiblePlayer() throws Exception {
        CombatFixture f = new CombatFixture();
        var hit = new ProjectileHitEvent(f.potion, f.outsider.player, null, null);
        f.listener.onProjectileHit(hit);
        assertTrue(hit.isCancelled());
        hit = new ProjectileHitEvent(f.potion, f.b.player, null, null);
        f.listener.onProjectileHit(hit);
        assertFalse(hit.isCancelled());
    }

    public void testOtherWorldProjectilesAreUnaffected() throws Exception {
        CombatFixture f = new CombatFixture();
        World otherWorld = new TicketWorld().world;
        ThrownPotion potion = proxy(ThrownPotion.class, (p, m, a) -> switch (m.getName()) {
            case "getWorld" -> otherWorld;
            case "getShooter" -> f.a.player;
            default -> zero(m.getReturnType());
        });
        f.a.hidden = f.outsider.player;
        var hit = new ProjectileHitEvent(potion, f.outsider.player, null, null);
        f.listener.onProjectileHit(hit);
        assertFalse(hit.isCancelled());
    }

    public void testCooldownFallbackUsesActualWeaponPeriod() {
        Player player = proxy(Player.class, (p, m, a) -> switch (m.getName()) {
            case "isOnline" -> true;
            case "getAttackCooldown" -> 0.44f;
            case "getCooldownPeriod" -> 12.5f;
            default -> zero(m.getReturnType());
        });
        assertEquals(5, NmsUtil.getAttackStrengthTicker(player));
    }

    private static final class TicketWorld implements InvocationHandler {
        final World world = proxy(World.class, this);
        int adds, removes, forceWrites;
        boolean failAdd, failRemove;
        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                case "addPluginChunkTicket" -> {
                    adds++;
                    if (failAdd) throw new IllegalStateException("injected load failure");
                    yield true;
                }
                case "removePluginChunkTicket" -> {
                    removes++;
                    if (failRemove) throw new IllegalStateException("injected removal failure");
                    yield true;
                }
                case "setChunkForceLoaded" -> { forceWrites++; yield null; }
                default -> zero(method.getReturnType());
            };
        }
    }

    private static final class Actor implements InvocationHandler {
        final UUID id = UUID.randomUUID();
        final Player player = proxy(Player.class, this);
        final World world;
        Player hidden;
        Actor(World world) { this.world = world; }
        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "equals" -> proxy == args[0];
                case "hashCode" -> id.hashCode();
                case "getUniqueId" -> id;
                case "getWorld" -> world;
                case "isOnline" -> true;
                case "canSee" -> args[0] != hidden;
                default -> zero(method.getReturnType());
            };
        }
    }

    private static final class CombatFixture {
        final World world = new TicketWorld().world;
        final Plugin plugin = plugin("combat");
        final Actor a = new Actor(world), b = new Actor(world), outsider = new Actor(world);
        final FightSession session = new FightSession(a.id, b.id, null, null);
        final Map<String, List<MetadataValue>> cloudMetadata = new HashMap<>();
        final LivingEntity mob = proxy(LivingEntity.class, (p, m, args) -> switch (m.getName()) {
            case "equals" -> p == args[0];
            case "hashCode" -> System.identityHashCode(p);
            default -> zero(m.getReturnType());
        });
        final ThrownPotion potion = proxy(ThrownPotion.class, (p, m, args) -> switch (m.getName()) {
            case "getWorld" -> world;
            case "getShooter" -> a.player;
            case "getMetadata" -> List.of();
            default -> zero(m.getReturnType());
        });
        final AreaEffectCloud cloud = proxy(AreaEffectCloud.class, (p, m, args) -> switch (m.getName()) {
            case "getWorld" -> world;
            case "getSource" -> a.player;
            case "getMetadata" -> cloudMetadata.getOrDefault(args[0], List.of());
            case "setMetadata" -> { cloudMetadata.put((String) args[0], List.of((MetadataValue) args[1])); yield null; }
            default -> zero(m.getReturnType());
        });
        final CombatListener listener;
        @SuppressWarnings("unchecked") CombatFixture() throws Exception {
            FFAConfig config = new FFAConfig(new YamlConfiguration());
            ArenaService arena = new ArenaService(plugin, config, null);
            Field worldField = ArenaService.class.getDeclaredField("world");
            worldField.setAccessible(true);
            worldField.set(arena, world);
            FFAManager ffa = new FFAManager(plugin, config, null, arena, null, null, null, null);
            Field fightsField = FFAManager.class.getDeclaredField("fights");
            fightsField.setAccessible(true);
            Map<UUID, FightSession> fights = (Map<UUID, FightSession>) fightsField.get(ffa);
            fights.put(a.id, session);
            fights.put(b.id, session);
            session.setState(FightSession.State.FIGHTING);
            listener = new CombatListener(plugin, ffa, arena);
        }
        PotionSplashEvent splash() {
            Map<LivingEntity, Double> effects = new HashMap<>();
            for (LivingEntity entity : List.of(a.player, b.player, outsider.player, mob)) effects.put(entity, 1.0);
            return new PotionSplashEvent(potion, null, null, null, effects);
        }
        AreaEffectCloudApplyEvent cloudApply() {
            return new AreaEffectCloudApplyEvent(cloud, new ArrayList<>(List.of(a.player, b.player, outsider.player, mob)));
        }
    }

    private static Plugin plugin(String name) {
        return proxy(Plugin.class, (p, m, a) -> switch (m.getName()) {
            case "isEnabled" -> true;
            case "getName" -> name;
            case "getLogger" -> Logger.getLogger(name);
            case "equals" -> p == a[0];
            case "hashCode" -> System.identityHashCode(p);
            default -> zero(m.getReturnType());
        });
    }

    @SuppressWarnings("unchecked") private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }

    private static Object zero(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        return null;
    }
}
