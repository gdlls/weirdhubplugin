package com.meteus.battle;

import com.meteus.arena.*;
import com.meteus.config.FFAConfig;
import com.meteus.game.FFAManager;
import com.meteus.kit.Kit;
import com.meteus.lobby.LobbyService;
import com.meteus.social.SocialConfig;
import com.meteus.test.VanillaKitEditorTest;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.*;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import java.lang.reflect.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** 서비스 티커·이동 이벤트·전투 판정을 연결한 회귀 테스트. */
public final class BattleFlowTest {
    private final Map<UUID,Fighter> players=new LinkedHashMap<>();
    private final World world;
    private final Plugin plugin;
    private final SocialConfig config=new SocialConfig(new YamlConfiguration());
    private final LobbyService lobby;
    private PartyBattleService battle;
    private final List<Runnable> pending = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        VanillaKitEditorTest.setupGlobalServer();
        BattleFlowTest t=new BattleFlowTest();
        t.leagueReturnKeepsRoster(); t.ffaTickerLeavesBattleAlone(); t.oldCleanupLeavesNewMatchAlone();
        t.damageIsLimitedToActiveOpponents(); t.resultRecordsOnce(); t.failedTeleportIsEliminated();
        t.explicitDepartureWithdraws(); t.finishedRespawnStaysReserved();
        t.eliminationProtectsImmediately(); t.oldSpectatorCallbackCannotAffectNewRound();
        t.potionsAndProjectilesRespectActiveRoster();
        System.out.println("BattleFlowTest: 11 tests PASSED");
    }
    private BattleFlowTest() throws Exception {
        world=proxy(World.class,(p,m,a)->switch(m.getName()) {
            case "getName"->"battle-test"; case "getUID"->new UUID(0,1);
            case "equals"->p==a[0]; case "hashCode"->1; default->zero(m.getReturnType());
        });
        plugin=proxy(Plugin.class,(p,m,a)->m.getName().equals("getLogger")?java.util.logging.Logger.getLogger("BattleFlowTest"):zero(m.getReturnType()));
        Server original=Bukkit.getServer();
        Object scheduler=proxy(org.bukkit.scheduler.BukkitScheduler.class,(p,m,a)->{
            if (m.getName().equals("runTask")) for(Object arg:a) if(arg instanceof Runnable r) pending.add(r);
            return zero(m.getReturnType());
        });
        Server server=proxy(Server.class,(p,m,a)->{
            if(m.getName().equals("getPlayer") && a[0] instanceof UUID id) { Fighter f=players.get(id); return f==null?null:f.player; }
            if(m.getName().equals("getOnlinePlayers")) return players.values().stream().map(f->f.player).toList();
            if(m.getName().equals("getScheduler")) return scheduler;
            try {return m.invoke(original,a);} catch(InvocationTargetException e){throw e.getCause();}
        });
        field(Bukkit.class,"server").set(null,server);
        lobby=new LobbyService(plugin);
        field(LobbyService.class,"lobbySpawn").set(lobby,new Location(world,0,64,0));
        reset();
    }
    private void reset(){players.clear();pending.clear();battle=new PartyBattleService(plugin,config,null,null,null,null,lobby,null);}
    private final class Fighter {
        final UUID id=UUID.randomUUID(); final Player player;
        Location loc=new Location(world,3000,65,3000); int teleports; boolean denyArena;
        boolean invulnerable;
        Fighter(String name){
            PlayerInventory inv=proxy(PlayerInventory.class,(p,m,a)->
                    m.getName().equals("getItemInMainHand") || m.getName().equals("getItemInOffHand")
                            ? org.bukkit.inventory.ItemStack.of(Material.AIR) : zero(m.getReturnType()));
            player=proxy(Player.class,(p,m,a)->switch(m.getName()) {
                case "getUniqueId"->id; case "getName"->name; case "isOnline"->true;
                case "getHealth"->20.0; case "getWorld"->world; case "getLocation"->loc.clone();
                case "canSee"->true;
                case "setInvulnerable"->{invulnerable=(boolean)a[0];yield null;}
                case "getActivePotionEffects"->List.of(); case "getInventory"->inv; case "getMaximumAir"->300;
                case "teleport"->{
                    Location dest=(Location)a[0]; if(denyArena && dest.getX()>100)yield false;
                    loc=dest.clone();teleports++;
                    // 로비 이동이 배틀 이탈 콜백을 동기적으로 부르는 상황을 재현한다.
                    if(dest.getX()==0)battle.onWorldChange((Player)p);
                    yield true;
                }
                case "equals"->p==a[0]; case "hashCode"->id.hashCode(); default->zero(m.getReturnType());
            });players.put(id,this);
        }
    }
    private BattleSession session(BattleMode mode,Fighter... roster)throws Exception{
        return session(mode,new Kit("BOXING"),roster);
    }
    private BattleSession session(BattleMode mode,Kit kit,Fighter... roster)throws Exception{
        List<BattleTeam> teams=new ArrayList<>();
        for(int i=0;i<roster.length;i++){BattleTeam t=new BattleTeam(i);t.add(roster[i].id,"player"+i);teams.add(t);}
        BattleSession s=new BattleSession(mode,kit,teams,LeagueSchedule.roundRobin(teams.size()));
        s.setCell(new Cell(0,world,3000,3000,60,64,-64,320,true));
        s.setCurrentMatch(new int[]{0,1});s.setMatchIndex(0);s.setPhase(BattleSession.Phase.FIGHTING);
        sessions().add(s);for(Fighter f:roster)members().put(f.id,s);return s;
    }
    private void leagueReturnKeepsRoster()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b"),c=new Fighter("c");BattleSession s=session(BattleMode.LEAGUE,a,b,c);
        s.setPhase(BattleSession.Phase.RESULT);s.setDeadline(0);
        call("tickResult",new Class<?>[]{BattleSession.class,long.class},s,System.currentTimeMillis());
        assertEquals(1,s.matchIndex());assertEquals(BattleSession.Phase.COUNTDOWN,s.phase());
        for(Fighter f:List.of(a,b,c)){assertSame(s,battle.sessionOf(f.player));assertFalse(s.isWithdrawn(f.id));}
        assertEquals(2,a.teleports);assertEquals(1,b.teleports);assertEquals(2,c.teleports);
        assertEquals(0.0,b.loc.getX());assertTrue(c.loc.getX()>100);
    }
    private void ffaTickerLeavesBattleAlone()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b");session(BattleMode.RANDOM,a,b);
        ArenaService arena=new ArenaService(plugin,new FFAConfig(new YamlConfiguration()),null);field(ArenaService.class,"world").set(arena,world);
        FFAManager ffa=new FFAManager(plugin,null,null,arena,null,null,null,null);ffa.setPartyBattle(battle);
        assertFalse(ffa.isWaitingInHub(a.player));Method tick=FFAManager.class.getDeclaredMethod("tickAllPlayers");tick.setAccessible(true);tick.invoke(ffa);
        assertEquals(0,a.teleports);assertEquals(0,b.teleports);
    }
    private void oldCleanupLeavesNewMatchAlone()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b");BattleSession old=session(BattleMode.RANDOM,a,b);old.setCell(null);
        BattleSession next=session(BattleMode.RANDOM,a,b);call("cleanup",new Class<?>[]{BattleSession.class},old);
        assertSame(next,battle.sessionOf(a.player));assertEquals(0,a.teleports);assertEquals(0,b.teleports);
    }
    private void damageIsLimitedToActiveOpponents()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b"),waiting=new Fighter("waiting");BattleSession s=session(BattleMode.LEAGUE,a,b,waiting);
        EntityDamageByEntityEvent e=hit(a.player,waiting.player);battle.handleDamage(e,waiting.player,a.player);assertTrue(e.isCancelled());
        e=hit(waiting.player,a.player);battle.handleDamage(e,a.player,waiting.player);assertTrue(e.isCancelled());
        s.eliminate(b.id);e=hit(b.player,a.player);battle.handleDamage(e,a.player,b.player);assertTrue(e.isCancelled());
        assertEquals(0,s.hitsOfTeam(0));assertEquals(0,s.hitsOfTeam(2));
    }
    private void resultRecordsOnce()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b");BattleSession s=session(BattleMode.RANDOM,a,b);
        Class<?>[] signature={BattleSession.class,int.class,long.class,String.class};
        call("resolveMatch",signature,s,0,System.currentTimeMillis(),null);call("resolveMatch",signature,s,0,System.currentTimeMillis(),null);
        assertEquals(1,s.teams().get(0).wins());assertEquals(1,s.teams().get(1).losses());
    }
    private void failedTeleportIsEliminated()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b");b.denyArena=true;BattleSession s=session(BattleMode.RANDOM,a,b);
        call("beginMatch",new Class<?>[]{BattleSession.class,int.class,long.class},s,0,System.currentTimeMillis());
        assertTrue(s.isEliminated(b.id));assertEquals(0,s.aliveCount(1));call("beginFighting",new Class<?>[]{BattleSession.class},s);
        assertEquals(BattleSession.Phase.RESULT,s.phase());assertEquals(1,s.teams().get(0).wins());
    }
    private void explicitDepartureWithdraws()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b");BattleSession s=session(BattleMode.RANDOM,a,b);
        battle.onWorldChange(a.player);assertTrue(s.isWithdrawn(a.id));assertNull(battle.sessionOf(a.player));
    }
    private void finishedRespawnStaysReserved()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b");BattleSession s=session(BattleMode.RANDOM,a,b);
        s.setPhase(BattleSession.Phase.FINISHED);assertTrue(battle.isInBattle(a.player));
        call("cleanup",new Class<?>[]{BattleSession.class},s);assertFalse(battle.isInBattle(a.player));
    }
    private void eliminationProtectsImmediately()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b");BattleSession s=session(BattleMode.RANDOM,new Kit("SWORD"),a,b);
        EntityDamageByEntityEvent lethal=hit(a.player,b.player);lethal.setDamage(50);
        battle.handleDamage(lethal,b.player,a.player);
        assertTrue(s.isEliminated(b.id));assertTrue(b.invulnerable,"protect before the next spectator tick");
        assertFalse(battle.isFighting(b.player));
        assertEquals(1,pending.size());
    }
    private void oldSpectatorCallbackCannotAffectNewRound()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b");BattleSession s=session(BattleMode.LEAGUE,a,b);
        call("eliminate",new Class<?>[]{BattleSession.class,UUID.class,String.class},s,b.id,"처치");
        Runnable old=pending.remove(0);
        s.setMatchIndex(s.matchIndex()+1);s.eliminated().clear();s.eliminate(b.id);
        old.run();assertEquals(0,b.teleports,"a previous match must not teleport a player in the next match");
    }
    private void potionsAndProjectilesRespectActiveRoster()throws Exception{
        reset();Fighter a=new Fighter("a"),b=new Fighter("b"),waiting=new Fighter("waiting");BattleSession s=session(BattleMode.LEAGUE,a,b,waiting);
        FFAConfig ffaConfig=new FFAConfig(new YamlConfiguration());
        ArenaService arena=new ArenaService(plugin,ffaConfig,null);
        field(ArenaService.class,"world").set(arena,world);field(ArenaService.class,"arenaReady").set(arena,true);
        FFAManager ffa=new FFAManager(plugin,ffaConfig,null,arena,null,null,null,null);
        var listener=new com.meteus.listener.CombatListener(plugin,ffa,arena);listener.setPartyBattle(battle);
        org.bukkit.entity.ThrownPotion potion=proxy(org.bukkit.entity.ThrownPotion.class,(p,m,args)->switch(m.getName()){
            case "getShooter"->a.player;case "getWorld"->world;case "getMetadata"->List.of();default->zero(m.getReturnType());
        });
        var effects=new HashMap<org.bukkit.entity.LivingEntity,Double>();
        effects.put(a.player,1d);effects.put(b.player,1d);effects.put(waiting.player,1d);
        PotionSplashEvent splash=new PotionSplashEvent(potion,null,null,null,effects);
        listener.onSplash(splash);assertEquals(1,splash.getIntensity(b.player));assertEquals(0,splash.getIntensity(waiting.player));
        s.eliminate(b.id);effects.put(b.player,1d);listener.onSplash(splash);assertEquals(0,splash.getIntensity(b.player));
        ProjectileHitEvent hit=new ProjectileHitEvent(potion,b.player,null,null);listener.onProjectileHit(hit);assertTrue(hit.isCancelled());
        s.setPhase(BattleSession.Phase.RESULT);effects.put(a.player,1d);effects.put(b.player,1d);effects.put(waiting.player,1d);
        assertDoesNotThrow(()->listener.onSplash(splash),"clearing a live affected-entity map must not cause concurrent modification");
        assertTrue(effects.isEmpty());
    }
    @SuppressWarnings("deprecation")private static EntityDamageByEntityEvent hit(Player attacker,Player victim){
        var mods=new EnumMap<EntityDamageEvent.DamageModifier,Double>(EntityDamageEvent.DamageModifier.class);mods.put(EntityDamageEvent.DamageModifier.BASE,1.0);
        var funcs=new EnumMap<EntityDamageEvent.DamageModifier,com.google.common.base.Function<? super Double,Double>>(EntityDamageEvent.DamageModifier.class);
        funcs.put(EntityDamageEvent.DamageModifier.BASE,com.google.common.base.Functions.constant(-0.0));
        org.bukkit.damage.DamageSource source=proxy(org.bukkit.damage.DamageSource.class,(p,m,a)->zero(m.getReturnType()));
        return new EntityDamageByEntityEvent(attacker,victim,EntityDamageEvent.DamageCause.ENTITY_ATTACK,source,mods,funcs);
    }
    @SuppressWarnings("unchecked")private Map<UUID,BattleSession> members()throws Exception{return(Map<UUID,BattleSession>)field(PartyBattleService.class,"byPlayer").get(battle);}
    @SuppressWarnings("unchecked")private List<BattleSession> sessions()throws Exception{return(List<BattleSession>)field(PartyBattleService.class,"sessions").get(battle);}
    private void call(String name,Class<?>[] types,Object...args)throws Exception{Method m=PartyBattleService.class.getDeclaredMethod(name,types);m.setAccessible(true);try{m.invoke(battle,args);}catch(InvocationTargetException e){throw new AssertionError(name,e.getCause());}}
    private static Field field(Class<?> c,String name)throws Exception{Field f=c.getDeclaredField(name);f.setAccessible(true);return f;}
    @SuppressWarnings("unchecked")private static<T>T proxy(Class<T> c,InvocationHandler h){return(T)Proxy.newProxyInstance(c.getClassLoader(),new Class<?>[]{c},h);}
    private static Object zero(Class<?> t){if(t==boolean.class)return false;if(t==int.class)return 0;if(t==long.class)return 0L;if(t==double.class)return 0.0;if(t==float.class)return 0f;return null;}
}
