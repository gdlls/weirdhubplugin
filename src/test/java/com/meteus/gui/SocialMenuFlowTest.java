package com.meteus.gui;

import com.meteus.battle.PartyBattleService;
import com.meteus.game.*;
import com.meteus.kit.*;
import com.meteus.social.*;
import com.meteus.test.VanillaKitEditorTest;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.*;
import org.bukkit.plugin.Plugin;
import java.lang.reflect.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** 재사용 슬롯 간 설정 보존, 멤버 관리 확인, 경기 시작의 최종 클릭을 검증한다. */
public final class SocialMenuFlowTest {
    private final Map<UUID,Player> online=new HashMap<>();
    private final List<Runnable> pending=new ArrayList<>();
    private final Plugin plugin;
    private final KitRegistry kits;
    private final FFAManager ffa;
    private final SocialConfig config=new SocialConfig(new YamlConfiguration());
    private final PartyService parties;
    private final PartyBattleService battle;
    private final SocialServices services;

    public static void main(String[] args)throws Exception{
        VanillaKitEditorTest.setupGlobalServer();
        SocialMenuFlowTest t=new SocialMenuFlowTest();
        t.duelPagesPreserveIndependentSettings();t.memberActionsNeedConfirmation();t.battleWaitsForFinalConfirmation();
        System.out.println("SocialMenuFlowTest: 3 tests PASSED");
    }
    private SocialMenuFlowTest()throws Exception{
        Server original=Bukkit.getServer();
        var scheduler=Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{org.bukkit.scheduler.BukkitScheduler.class},(p,m,a)->{
            if(m.getName().equals("runTask"))for(Object arg:a)if(arg instanceof Runnable r)pending.add(r);
            return null;
        });
        Server wrapper=(Server)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Server.class},(p,m,a)->{
            if(m.getName().equals("getPlayer")&&a[0] instanceof UUID)return online.get(a[0]);
            if(m.getName().equals("getOnlinePlayers"))return online.values();
            if(m.getName().equals("getScheduler"))return scheduler;
            try{return m.invoke(original,a);}catch(InvocationTargetException e){throw e.getCause();}
        });
        field(Bukkit.class,"server").set(null,wrapper);
        plugin=(Plugin)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Plugin.class},(p,m,a)->null);
        kits=new KitRegistry(plugin);
        Method put=KitRegistry.class.getDeclaredMethod("putKit",Kit.class);put.setAccessible(true);
        put.invoke(kits,new Kit("SWORD"));put.invoke(kits,new Kit("AXE"));
        ffa=new FFAManager(plugin,null,kits,null,null,null,null,null);
        parties=new PartyService(plugin,config);
        battle=new PartyBattleService(plugin,config,parties,kits,null,ffa,null,null);
        services=new SocialServices(plugin,null,parties,new SocialChatService(null,parties),battle,kits,config,null);
    }
    private Player player()throws Exception{
        Method create=VanillaKitEditorTest.class.getDeclaredMethod("createMockPlayer");create.setAccessible(true);
        Object data=create.invoke(null);Player base=(Player)field(data.getClass(),"player").get(data);
        String name="Player"+online.size();
        Player p=(Player)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Player.class},(self,m,a)->{
            if(m.getName().equals("getName"))return name;
            if(m.getName().equals("equals"))return self==a[0];
            try{return m.invoke(base,a);}catch(InvocationTargetException e){throw e.getCause();}
        });
        online.put(p.getUniqueId(),p);return p;
    }
    private void duelPagesPreserveIndependentSettings()throws Exception{
        Player me=player(),target=player();
        DuelSettingsMenu menu=new DuelSettingsMenu(new GuiServices(plugin,kits,ffa,null,null,null),me,target);menu.open(me);
        boolean initial=((DuelSettings)field(DuelSettingsMenu.class,"settings").get(menu)).showHp();
        click(menu,me,22);click(menu,me,20);click(menu,me,53);
        click(menu,me,24);click(menu,me,22);click(menu,me,53);
        click(menu,me,20);click(menu,me,11);click(menu,me,53);
        DuelSettings settings=(DuelSettings)field(DuelSettingsMenu.class,"settings").get(menu);
        assertEquals(!initial,settings.showHp());assertEquals(3,settings.targetWins());assertEquals("AXE",settings.kit().id());
        assertEquals(Material.LIME_CONCRETE,menu.getInventory().getItem(53).getType());
    }
    @SuppressWarnings("unchecked")private void join(Party party,Player member)throws Exception{
        Method add=Party.class.getDeclaredMethod("add",UUID.class,String.class);add.setAccessible(true);
        add.invoke(party,member.getUniqueId(),member.getName());
        ((Map<UUID,Party>)field(PartyService.class,"byMember").get(parties)).put(member.getUniqueId(),party);
    }
    private void memberActionsNeedConfirmation()throws Exception{
        Player leader=player(),member=player();parties.create(leader);Party party=parties.partyOf(leader);join(party,member);
        PartyMenu menu=new PartyMenu(services,leader);menu.open(leader);
        click(menu,leader,24);click(menu,leader,11);
        assertTrue(party.isLeader(leader.getUniqueId()));
        click(menu,leader,20);assertTrue(party.isLeader(leader.getUniqueId()));
        Menu confirmation=(Menu)leader.getOpenInventory().getTopInventory().getHolder();click(confirmation,leader,11);drain();
        assertTrue(party.isLeader(leader.getUniqueId()));
        click(menu,leader,20);confirmation=(Menu)leader.getOpenInventory().getTopInventory().getHolder();click(confirmation,leader,15);drain();
        assertTrue(party.isLeader(member.getUniqueId()));
    }
    private void battleWaitsForFinalConfirmation()throws Exception{
        Player leader=player(),member=player();parties.create(leader);join(parties.partyOf(leader),member);
        PartyBattleMenu menu=new PartyBattleMenu(services,leader);menu.open(leader);
        click(menu,leader,20);click(menu,leader,10);
        assertEquals(0,battle.activeSessions());assertEquals(Material.LIME_CONCRETE,menu.getInventory().getItem(40).getType());
        click(menu,leader,40);assertEquals(1,battle.activeSessions());assertTrue(battle.isInBattle(member));
        click(menu,leader,40);assertEquals(1,battle.activeSessions(),"duplicate click must not create another match");
    }
    private void drain(){List<Runnable> tasks=new ArrayList<>(pending);pending.clear();tasks.forEach(Runnable::run);}
    private static void click(Menu menu,Player player,int slot)throws Exception{
        Method click=VanillaKitEditorTest.class.getDeclaredMethod("click",Menu.class,Player.class,int.class,ClickType.class,InventoryAction.class);
        click.setAccessible(true);try{click.invoke(null,menu,player,slot,ClickType.LEFT,InventoryAction.PICKUP_ALL);}catch(InvocationTargetException e){throw new AssertionError("click "+slot,e.getCause());}
    }
    private static Field field(Class<?> c,String name)throws Exception{Field f=c.getDeclaredField(name);f.setAccessible(true);return f;}
}
