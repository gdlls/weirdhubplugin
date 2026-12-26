package com.meteus.gui;

import com.meteus.arena.ArenaService;
import com.meteus.config.FFAConfig;
import com.meteus.game.DuelSettings;
import com.meteus.game.FFAManager;
import com.meteus.game.FightSession;
import com.meteus.kit.Kit;
import com.meteus.test.VanillaKitEditorTest;
import com.meteus.ui.DisplayService;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;
import static org.junit.jupiter.api.Assertions.*;

/** Actual event handlers and round transitions, with a deterministic next-tick scheduler. */
public final class RequestAndPresentationTest {
    private final List<Runnable> pending = new ArrayList<>();
    private final List<User> users = new ArrayList<>();
    private final Plugin plugin = proxy(Plugin.class, (p,m,a) -> switch (m.getName()) {
        case "getName" -> "Meteus";
        case "namespace" -> "meteus";
        case "getLogger" -> java.util.logging.Logger.getLogger("request-test");
        default -> zero(m.getReturnType());
    });
    private final World world = proxy(World.class, (p,m,a) -> switch(m.getName()) {
        case "equals" -> p == a[0];
        default -> zero(m.getReturnType());
    });

    public static void main(String[] args) throws Exception {
        VanillaKitEditorTest.setupGlobalServer();
        RequestAndPresentationTest test = new RequestAndPresentationTest();
        test.installScheduler();
        test.preferencesArePerPlayer();
        test.headsFilterAndSubmitOnce();
        test.anvilValidatesAndSubmitsOnce();
        test.anvilCloseClearsSyntheticItems();
        test.anvilSwitchUsesSavedPreference();
        test.deferredInputDoesNotReplaceNewMenu();
        test.everyFightUsesGreenTitle();
        test.roundResultAllowsMovementAndBlocksDamage();
        test.scoreboardsRemainReadableAtTeamSizes();
        System.out.println("RequestAndPresentationTest: 9 tests PASSED");
    }

    private void installScheduler() throws Exception {
        Server original = Bukkit.getServer();
        Object scheduler = proxy(org.bukkit.scheduler.BukkitScheduler.class, (p,m,a) -> {
            if ((m.getName().equals("runTask") || m.getName().equals("runTaskLater")) && a != null)
                for (Object arg : a) if (arg instanceof Runnable task) pending.add(task);
            return zero(m.getReturnType());
        });
        Server server = proxy(Server.class, (p,m,a) -> {
            if (m.getName().equals("getScheduler")) return scheduler;
            if (m.getName().equals("getOnlinePlayers")) return users.stream().filter(u -> u.online).map(u -> u.player).toList();
            if (m.getName().equals("getPlayer")) return users.stream().filter(u -> u.id.equals(a[0]) || u.name.equals(a[0])).map(u -> u.player).findFirst().orElse(null);
            try { return m.invoke(original, a); } catch (InvocationTargetException e) { throw e.getCause(); }
        });
        field(Bukkit.class, "server").set(null, server);
    }

    private final class User {
        final UUID id = UUID.randomUUID();
        final String name;
        final Player player;
        final List<Title> titles = new ArrayList<>();
        final List<Component> bars = new ArrayList<>();
        final Map<NamespacedKey,Object> stored = new HashMap<>();
        InventoryView view;
        boolean online = true;
        boolean invulnerable;
        int repairCost = -1;
        User(String name) {
            this.name = name;
            PersistentDataContainer pdc = proxy(PersistentDataContainer.class, (p,m,a) -> switch(m.getName()) {
                case "getOrDefault" -> stored.getOrDefault(a[0], a[2]);
                case "set" -> { stored.put((NamespacedKey)a[0],a[2]); yield null; }
                default -> zero(m.getReturnType());
            });
            player = proxy(Player.class, (p,m,a) -> switch(m.getName()) {
                case "getUniqueId" -> id; case "getName" -> name; case "isOnline" -> online;
                case "getWorld" -> world; case "getLocation" -> new Location(world,0,64,0);
                case "getOpenInventory" -> view;
                case "getPersistentDataContainer" -> pdc;
                case "openInventory" -> { view = a[0] instanceof InventoryView v ? v : fakeView((Inventory)a[0], InventoryView.class, null); yield view; }
                case "closeInventory" -> { view = fakeView(Bukkit.createInventory(null,9), InventoryView.class, null); yield null; }
                case "showTitle" -> { titles.add((Title)a[0]); yield null; }
                case "sendActionBar" -> { bars.add((Component)a[0]); yield null; }
                case "setInvulnerable" -> { invulnerable = (boolean)a[0]; yield null; }
                case "equals" -> p == a[0]; case "hashCode" -> id.hashCode();
                default -> zero(m.getReturnType());
            });
            view = fakeView(Bukkit.createInventory(null,9), InventoryView.class, null);
            users.add(this);
        }
        <T extends InventoryView> T fakeView(Inventory top, Class<T> type, String[] rename) {
            return proxy(type,(p,m,a) -> switch(m.getName()) {
                case "getPlayer" -> player; case "getTopInventory" -> top;
                case "getBottomInventory" -> top; case "getType" -> rename == null ? InventoryType.CRAFTING : InventoryType.ANVIL;
                case "getInventory" -> (int)a[0] < top.getSize() ? top : null;
                case "getRenameText" -> rename[0]; case "convertSlot" -> a[0];
                case "setRepairCost" -> { repairCost = (int)a[0]; yield null; }
                default -> zero(m.getReturnType());
            });
        }
    }

    private void preferencesArePerPlayer() throws Exception {
        User a = new User("SettingsA"), b = new User("SettingsB");
        assertFalse(PlayerRequestInput.usesHeads(plugin,a.player));
        RequestSettingsMenu settings = new RequestSettingsMenu(plugin,a.player,() -> {});
        settings.open(a.player);
        settings.onClick(click(a,15));
        assertTrue(PlayerRequestInput.usesHeads(plugin,a.player));
        assertFalse(PlayerRequestInput.usesHeads(plugin,b.player));
        assertTrue(PlayerRequestInput.usesHeads(plugin,a.player), "a new GUI reads the persisted preference");
        settings.onClick(click(a,11));
        assertFalse(PlayerRequestInput.usesHeads(plugin,a.player));
    }

    private void headsFilterAndSubmitOnce() throws Exception {
        User a = new User("HeadSender"), b = new User("HeadTarget"), blocked = new User("Blocked");
        List<String> sent = new ArrayList<>();
        PlayerRequestInput.setUsesHeads(plugin,a.player,true);
        PlayerRequestInput.open(plugin,a.player,"초대", p -> p.equals(b.player),sent::add,() -> {});
        drain();
        Menu menu = (Menu)a.view.getTopInventory().getHolder();
        assertEquals(Material.PLAYER_HEAD,menu.getInventory().getItem(0).getType());
        assertNull(menu.getInventory().getItem(1),"self and ineligible players are absent");
        menu.onClick(click(a,0)); menu.onClick(click(a,0));
        assertTrue(sent.isEmpty(),"submission waits until after the inventory event");
        drain(); assertEquals(List.of(b.name),sent);
    }

    private Object nickname(User user, String[] rename, Consumer<String> submit, Runnable back) throws Exception {
        Constructor<PlayerRequestInput> c = PlayerRequestInput.class.getDeclaredConstructor(Plugin.class,Player.class,String.class,Predicate.class,Consumer.class,Runnable.class);
        c.setAccessible(true);
        PlayerRequestInput input = c.newInstance(plugin,user.player,"요청",(Predicate<Player>)p -> true,submit,back);
        Class<?> type = Class.forName(PlayerRequestInput.class.getName()+"$Nickname");
        Constructor<?> ctor = type.getDeclaredConstructor(PlayerRequestInput.class); ctor.setAccessible(true);
        Object nickname = ctor.newInstance(input);
        Inventory backing = Bukkit.createInventory(null,9);
        AnvilInventory top = proxy(AnvilInventory.class,(p,m,a) -> {
            try { return m.invoke(backing,a); } catch (IllegalArgumentException e) { return zero(m.getReturnType()); }
        });
        user.view = user.fakeView(top,AnvilView.class,rename);
        field(type,"view").set(nickname,user.view);
        top.setItem(0,MenuStyle.icon(Material.PLAYER_HEAD,"닉네임"));
        return nickname;
    }

    private void anvilValidatesAndSubmitsOnce() throws Exception {
        User a = new User("AnvilSender"); List<String> sent = new ArrayList<>();
        String[] rename = {"<red>"}; Object input = nickname(a,rename,sent::add,() -> {});
        for (String invalid : List.of("", "a b", "abcdefghijklmnopq", "<red>", "닉네임")) {
            rename[0] = invalid; invoke(input,"click",InventoryClickEvent.class,click(a,2));
        }
        drain(); assertTrue(sent.isEmpty());
        rename[0] = "Valid_Name12";
        PrepareAnvilEvent prepare = new PrepareAnvilEvent((AnvilView)a.view,null);
        invoke(input,"prepare",PrepareAnvilEvent.class,prepare);
        assertEquals(Material.PLAYER_HEAD,prepare.getResult().getType());
        assertEquals(0,a.repairCost,"nickname input never consumes XP");
        InventoryDragEvent drag = new InventoryDragEvent(a.view,null,ItemStack.of(Material.STONE),false,Map.of(0,ItemStack.of(Material.STONE)));
        invoke(input,"drag",InventoryDragEvent.class,drag);
        assertTrue(drag.isCancelled(),"real inventory items must never enter the anvil");
        InventoryClickEvent bottom = click(a,12); invoke(input,"click",InventoryClickEvent.class,bottom);
        assertTrue(bottom.isCancelled());
        InventoryClickEvent output = click(a,2); invoke(input,"click",InventoryClickEvent.class,output);
        invoke(input,"click",InventoryClickEvent.class,click(a,2));
        assertTrue(output.isCancelled()); drain(); assertEquals(List.of("Valid_Name12"),sent);
    }

    private void anvilCloseClearsSyntheticItems() throws Exception {
        User a = new User("Closer"); int[] back = {0}; String[] rename = {"Someone"};
        Object input = nickname(a,rename,n -> fail("close must never submit"),() -> back[0]++);
        Inventory top = a.view.getTopInventory();
        invoke(input,"close",InventoryCloseEvent.class,new InventoryCloseEvent(a.view,InventoryCloseEvent.Reason.DISCONNECT));
        assertNull(top.getItem(0)); drain(); assertEquals(0,back[0]);
        input = nickname(a,rename,n -> fail("close must never submit"),() -> back[0]++);
        invoke(input,"close",InventoryCloseEvent.class,new InventoryCloseEvent(a.view,InventoryCloseEvent.Reason.PLAYER));
        a.player.closeInventory(); drain(); assertEquals(1,back[0]);
    }

    private void deferredInputDoesNotReplaceNewMenu() {
        User a = new User("Stale");
        PlayerRequestInput.setUsesHeads(plugin,a.player,true);
        PlayerRequestInput.open(plugin,a.player,"요청",p -> true,n -> fail("stale"),() -> {});
        Inventory newer = Bukkit.createInventory(null,27); a.player.openInventory(newer);
        drain(); assertSame(newer,a.view.getTopInventory());
    }

    private void anvilSwitchUsesSavedPreference() throws Exception {
        User a = new User("Switcher");
        Object input = nickname(a,new String[]{"nickname"},n -> fail("mode switch must not submit"),() -> fail("new view must not reopen parent"));
        InventoryView old = a.view;
        invoke(input,"click",InventoryClickEvent.class,click(a,0));
        drain();
        assertTrue(PlayerRequestInput.usesHeads(plugin,a.player));
        assertTrue(a.view.getTopInventory().getHolder() instanceof Menu);
        invoke(input,"close",InventoryCloseEvent.class,new InventoryCloseEvent(old,InventoryCloseEvent.Reason.OPEN_NEW));
        assertNull(old.getTopInventory().getItem(0));
        drain();
    }

    private void everyFightUsesGreenTitle() throws Exception {
        User a = new User("Fighter"), b = new User("Other");
        FFAManager ffa = new FFAManager(plugin,null,null,null,null,null,null,null);
        FightSession session = new FightSession(a.id,b.id,new Kit("SWORD"),null);
        Method announce = FFAManager.class.getDeclaredMethod("announceFightStart",Player.class,FightSession.class); announce.setAccessible(true);
        for (boolean practice : List.of(false,true)) {
            session.setPractice(practice); announce.invoke(ffa,a.player,session);
            Title title = a.titles.get(a.titles.size()-1);
            assertEquals("시작!",Text.plain(title.title()));
            assertTrue(hasColor(title.title(),NamedTextColor.GREEN));
            assertEquals("",Text.plain(title.subtitle()));
        }
        assertTrue(a.bars.isEmpty(),"fight start is never an action bar");
    }

    @SuppressWarnings("unchecked") private void roundResultAllowsMovementAndBlocksDamage() throws Exception {
        User winner = new User("Winner"), loser = new User("Loser");
        FFAConfig config = new FFAConfig(new org.bukkit.configuration.file.YamlConfiguration());
        ArenaService arena = new ArenaService(plugin,config,null);
        FFAManager ffa = new FFAManager(plugin,config,null,arena,null,null,null,null);
        Kit kit = new Kit("SWORD");
        FightSession session = new FightSession(winner.id,loser.id,kit,null,DuelSettings.fromKit(kit,2));
        session.setState(FightSession.State.FIGHTING);
        Map<UUID,FightSession> fights = (Map<UUID,FightSession>)field(FFAManager.class,"fights").get(ffa);
        fights.put(winner.id,session); fights.put(loser.id,session);
        ffa.handleRoundDefeat(loser.player,winner.player);
        assertEquals(1,session.winsOf(winner.id)); assertFalse(session.isFighting());
        assertFalse(ffa.isFrozen(winner.player)); assertFalse(ffa.isFrozen(loser.player));
        assertTrue(winner.invulnerable); assertTrue(loser.invulnerable);
        pending.clear();
    }

    @SuppressWarnings("unchecked") private void scoreboardsRemainReadableAtTeamSizes() throws Exception {
        DisplayService display = new DisplayService(new FFAConfig(new org.bukkit.configuration.file.YamlConfiguration()));
        Class<?> participant = Class.forName(DisplayService.class.getName()+"$DuelParticipant");
        Constructor<?> ctor = participant.getDeclaredConstructors()[0]; ctor.setAccessible(true);
        List<Object> team = new ArrayList<>(); team.add(ctor.newInstance("A<red>",30,true)); team.add(ctor.newInstance("B",40,false));
        Method battle = DisplayService.class.getDeclaredMethod("battleLines",String.class,String.class,String.class,String.class,String.class,String.class,List.class,List.class,int.class,int.class,String.class); battle.setAccessible(true);
        for (int size : List.of(2,8)) {
            List<Object> roster = size == 2 ? team : Collections.nCopies(size,team.get(0));
            List<Component> lines = (List<Component>)battle.invoke(display,"내전","소드","1팀 (내 팀)","2팀","aqua","red",roster,roster,2,6,"전투 중");
            assertTrue(lines.size() + 1 <= 15,"include the shared rank line in the client limit");
            assertEquals(Text.mini("<white>킷 : </white><yellow>소드</yellow>"), lines.get(1));
            assertEquals(Text.mini("<white>방식 : </white><yellow>내전</yellow>"), lines.get(2));
            assertEquals(Text.mini("<white>상태 : </white><yellow>전투 중</yellow>"), lines.get(3));
            assertEquals(Component.text("   "), lines.get(lines.size()-1), "keep the established footer spacing");
            String plain = String.join("\n",lines.stream().map(Text::plain).toList());
            assertTrue(plain.contains("경기 : 2/6")); assertFalse(plain.contains("</"),"no broken closing color tag");
            if(size == 2) {
                assertTrue(plain.contains("A<red>"),"player names stay literal");
                assertTrue(plain.contains("A<red> : 30ms"), "team player rows follow the existing duel board");
                assertTrue(plain.contains("탈락"));
            }
        }
    }

    private static boolean hasColor(Component c, NamedTextColor color) { return color.equals(c.color()) || c.children().stream().anyMatch(child -> hasColor(child,color)); }
    private void drain() { List<Runnable> tasks = List.copyOf(pending); pending.clear(); tasks.forEach(Runnable::run); }
    private static InventoryClickEvent click(User u,int slot) { return new InventoryClickEvent(u.view,InventoryType.SlotType.CONTAINER,slot,ClickType.LEFT,InventoryAction.PICKUP_ALL); }
    private static void invoke(Object target,String name,Class<?> parameter,Object arg) throws Exception { Method m=target.getClass().getDeclaredMethod(name,parameter); m.setAccessible(true); m.invoke(target,arg); }
    private static Field field(Class<?> c,String name) throws Exception { Field f=c.getDeclaredField(name);f.setAccessible(true);return f; }
    private static <T>T proxy(Class<T> c,InvocationHandler h) { return c.cast(Proxy.newProxyInstance(c.getClassLoader(),new Class<?>[]{c},h)); }
    private static Object zero(Class<?> c) { if(!c.isPrimitive() || c==void.class)return null;if(c==boolean.class)return false;if(c==int.class)return 0;if(c==double.class)return 0d;if(c==float.class)return 0f;if(c==long.class)return 0L;if(c==byte.class)return (byte)0;if(c==short.class)return (short)0;return (char)0; }
}
