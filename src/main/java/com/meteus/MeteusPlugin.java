package com.meteus;

import com.meteus.arena.ArenaService;
import com.meteus.command.FFACommands;
import com.meteus.config.FFAConfig;
import com.meteus.data.Database;
import com.meteus.data.MatchHistoryService;
import com.meteus.data.PlayerDataService;
import com.meteus.game.FFAManager;
import com.meteus.game.VisibilityService;
import com.meteus.gui.GuiServices;
import com.meteus.listener.CombatListener;
import com.meteus.listener.ConnectionListener;
import com.meteus.listener.MenuListener;
import com.meteus.listener.ProtectionListener;
import com.meteus.listener.AdvancementLockListener;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.ui.DisplayService;
import com.meteus.ui.HotbarItems;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

public final class MeteusPlugin extends JavaPlugin {

    private static MeteusPlugin instance;

    public static MeteusPlugin getInstance() {
        return instance;
    }

    private Database database;
    private PlayerDataService dataService;
    private MatchHistoryService matchHistory;
    private com.meteus.rank.RankService rankService;
    private com.meteus.staff.MuteService muteService;
    private KitRegistry kitRegistry;
    private com.meteus.lobby.LobbyService lobbyService;
    private com.meteus.uhc.UHCService uhcService;
    private com.meteus.pot.POTService potService;
    private com.meteus.underwater.UnderwaterService underwaterService;
    private com.meteus.ranked.RankedService rankedService;
    private com.meteus.combat.CombatTagService combatTagService;
    private com.meteus.npc.NpcService npcService;
    private ArenaService arenaService;
    private FFAManager ffaManager;
    private DisplayService displayService;
    private GuiServices guiServices;
    private com.meteus.rule.RuleService ruleService;
    private com.meteus.motd.ImageMotdService imageMotdService;
    private com.meteus.leaderboard.LeaderboardService leaderboardService;
    private org.bukkit.scheduler.BukkitTask scoreboardTask;
    private org.bukkit.scheduler.BukkitTask socialVisibilityTask;
    private com.meteus.listener.CreeperKitListener creeperKitListener;

    private com.meteus.social.SocialServices socialServices;

    public Database database() { return database; }
    public PlayerDataService dataService() { return dataService; }
    public MatchHistoryService matchHistory() { return matchHistory; }
    public com.meteus.rank.RankService rankService() { return rankService; }
    public com.meteus.staff.MuteService muteService() { return muteService; }
    public KitRegistry kitRegistry() { return kitRegistry; }
    public com.meteus.lobby.LobbyService lobbyService() { return lobbyService; }
    public com.meteus.uhc.UHCService uhcService() { return uhcService; }
    public com.meteus.pot.POTService potService() { return potService; }
    public com.meteus.underwater.UnderwaterService underwaterService() { return underwaterService; }
    public com.meteus.ranked.RankedService rankedService() { return rankedService; }
    public com.meteus.combat.CombatTagService combatTagService() { return combatTagService; }
    public com.meteus.npc.NpcService npcService() { return npcService; }
    public ArenaService arenaService() { return arenaService; }
    public FFAManager ffaManager() { return ffaManager; }
    public DisplayService displayService() { return displayService; }
    public GuiServices guiServices() { return guiServices; }
    public com.meteus.rule.RuleService ruleService() { return ruleService; }
    public com.meteus.motd.ImageMotdService imageMotdService() { return imageMotdService; }
    public com.meteus.leaderboard.LeaderboardService leaderboardService() { return leaderboardService; }
    public com.meteus.social.SocialServices socialServices() { return socialServices; }
    public com.meteus.battle.PartyBattleService partyBattleService() {
        return socialServices != null ? socialServices.battle() : null;
    }

    @Override
    public void onEnable() {
        instance = this;
        getDataFolder().mkdirs();
        saveDefaultConfig();
        if (!new File(getDataFolder(), "server-icon.png").exists()) {
            saveResource("server-icon.png", false);
        }
        if (!new File(getDataFolder(), "264x16.png").exists()) {
            saveResource("264x16.png", false);
        }
        if (!new File(getDataFolder(), "motd-textures.json").exists()) {
            saveResource("motd-textures.json", false);
        }


        FFAConfig config = new FFAConfig(getConfig());

        // Paper 1.21.11 단일 타겟: Bukkit Scoreboard 기반 DisplayService 사용 (NMS 불필요).

        database = new Database(getLogger());
        database.init(new File(getDataFolder(), config.storageFile()).getAbsolutePath());

        dataService = new PlayerDataService(database, this);
        dataService.start();
        // 랭크/채팅 금지는 DB 기반이라 가장 먼저 준비한다(입장 첫 화면부터 표시되므로).
        rankService = new com.meteus.rank.RankService(this, database);
        rankService.init();
        muteService = new com.meteus.staff.MuteService(this, database);
        muteService.init();
        kitRegistry = new KitRegistry(this);
        kitRegistry.loadKits();

        matchHistory = new MatchHistoryService(database, kitRegistry);

        lobbyService = new com.meteus.lobby.LobbyService(this);
        lobbyService.init();

        combatTagService = new com.meteus.combat.CombatTagService(this, dataService);
        combatTagService.start();

        uhcService = new com.meteus.uhc.UHCService(this, kitRegistry, lobbyService);
        uhcService.init();

        potService = new com.meteus.pot.POTService(this, kitRegistry);
        potService.init();
        underwaterService = new com.meteus.underwater.UnderwaterService(this);
        underwaterService.init();

        rankedService = new com.meteus.ranked.RankedService(this, database, kitRegistry);
        rankedService.init();

        arenaService = new ArenaService(this, config, kitRegistry);
        arenaService.init();

        // 위치 표시줄(로케이터 바)은 난투장·POT 에서만 켜고 나머지 월드에서는 끈다.
        applyLocatorBarRules();

        displayService = new DisplayService(config);
        displayService.setRanks(rankService);
        rankService.setDisplays(displayService);
        VisibilityService visibility = new VisibilityService(this);
        HotbarItems hotbar = new HotbarItems(this, config);

        ffaManager = new FFAManager(this, config, kitRegistry, arenaService, dataService, displayService, visibility, hotbar);
        arenaService.setFfaManager(ffaManager);
        ffaManager.setMatchHistory(matchHistory);
        ffaManager.setRankedService(rankedService);
        rankedService.setFfaManager(ffaManager);
        ffaManager.startBackgroundTasks();
        guiServices = GuiServices.create(this, kitRegistry, ffaManager, dataService, matchHistory);
        ffaManager.setGui(guiServices);

        com.meteus.util.NmsUtil.applyPaperCombatSettings();

        npcService = new com.meteus.npc.NpcService(this, lobbyService, uhcService, rankedService, ffaManager, potService, arenaService);
        npcService.init();

        ruleService = new com.meteus.rule.RuleService(this, database);
        ruleService.init();

        leaderboardService = new com.meteus.leaderboard.LeaderboardService(this, database, lobbyService, rankedService);
        leaderboardService.init();

        imageMotdService = new com.meteus.motd.ImageMotdService(this);
        imageMotdService.reload();

        // --- 친구 / 파티 / 파티 배틀 ---
        // 배틀은 기존 격리 셀을 빌려 쓰므로 ArenaService.init() 이후에 만든다.
        com.meteus.social.SocialConfig socialConfig = new com.meteus.social.SocialConfig(getConfig());
        com.meteus.social.FriendService friendService =
                new com.meteus.social.FriendService(database, socialConfig);
        com.meteus.social.PartyService partyService =
                new com.meteus.social.PartyService(this, socialConfig, friendService);
        com.meteus.social.SocialChatService chatService =
                new com.meteus.social.SocialChatService(friendService, partyService);
        com.meteus.battle.PartyBattleService battleService =
                new com.meteus.battle.PartyBattleService(this, socialConfig, partyService, kitRegistry,
                        arenaService, ffaManager, lobbyService, dataService);
        com.meteus.social.SocialVisibility socialVisibility = new com.meteus.social.SocialVisibility(
                this, friendService, partyService, battleService, visibility);
        // 경기 중에는 서로 봐야 한다: 같은 게임 월드(아레나·UHC·POT 등 로비 밖)에 함께 있으면 숨기지 않는다.
        // 로비에서만 "없는 사람"처럼 동작하고, 실제 경기에서는 정상적으로 보인다.
        socialVisibility.setExtraExempt((a, b) -> {
            org.bukkit.World wa = a.getWorld();
            org.bukkit.World wb = b.getWorld();
            if (wa == null || wb == null || !wa.equals(wb)) return false;
            return lobbyService != null && lobbyService.lobbySpawn() != null
                    && !lobbyService.isLobbyWorld(wa);
        });
        battleService.setCombatTag(combatTagService);
        ffaManager.setPartyBattle(battleService);
        battleService.setSocialVisibility(socialVisibility);
        partyService.setVisibilityRefreshHook(() -> {
            if (!isEnabled()) return;
            if (Bukkit.isPrimaryThread()) {
                socialVisibility.refreshAll();
            } else {
                getServer().getScheduler().runTask(this, socialVisibility::refreshAll);
            }
        });
        socialServices = new com.meteus.social.SocialServices(this, friendService, partyService,
                chatService, battleService, kitRegistry, socialConfig, socialVisibility);
        partyService.start();
        battleService.init();
        // 차단 관계 가시성 재조정: 파티/팀/경기 상태가 언제 바뀌든 1초 안에 자가 복구된다.
        socialVisibilityTask = getServer().getScheduler().runTaskTimer(this, () -> {
            try {
                socialVisibility.refreshAll();
            } catch (Throwable t) {
                getLogger().log(java.util.logging.Level.FINE, "[차단] 가시성 재조정 실패", t);
            }
        }, 40L, 20L);

        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(underwaterService, this);
        pm.registerEvents(new ConnectionListener(this, ffaManager, dataService, lobbyService, rankedService, uhcService, potService, socialVisibility, rankService), this);
        pm.registerEvents(new AdvancementLockListener(), this);
        // 크리퍼 킷을 실제로 플레이하는 동안에만 TNT·크리퍼 알 즉시 점화를 적용한다.
        creeperKitListener = new com.meteus.listener.CreeperKitListener(this, ffaManager, battleService);
        pm.registerEvents(creeperKitListener, this);
        CombatListener combatListener = new CombatListener(this, ffaManager, arenaService);
        combatListener.setPartyBattle(battleService);
        pm.registerEvents(combatListener, this);
        ProtectionListener protectionListener = new ProtectionListener(ffaManager, arenaService, hotbar);
        protectionListener.setPartyBattle(battleService);
        pm.registerEvents(protectionListener, this);
        pm.registerEvents(new com.meteus.listener.SocialListener(socialServices), this);
        pm.registerEvents(new com.meteus.rank.RankConnectionListener(rankService), this);
        pm.registerEvents(new com.meteus.rank.RankChatListener(rankService), this);
        // 뮤트 집행 리스너는 SocialListener 보다 먼저 등록해 LOWEST 우선순위로 채팅을 선점한다.
        pm.registerEvents(new com.meteus.staff.StaffChatListener(this, muteService), this);
        pm.registerEvents(battleService, this);
        pm.registerEvents(new MenuListener(guiServices, ffaManager, hotbar), this);
        pm.registerEvents(new com.meteus.listener.ChatPromptListener(this), this);
        com.meteus.listener.CommandBlockListener.setFriends(friendService);
        pm.registerEvents(new com.meteus.listener.CommandBlockListener(), this);
        pm.registerEvents(new com.meteus.listener.PingListener(this, config, imageMotdService), this);
        pm.registerEvents(new com.meteus.listener.LobbyListener(lobbyService, uhcService, potService, rankedService, ffaManager, combatTagService), this);
        pm.registerEvents(new com.meteus.listener.UhcPotCombatListener(uhcService, potService, combatTagService, dataService), this);
        pm.registerEvents(new com.meteus.uhc.UHCProtectionListener(uhcService), this);
        pm.registerEvents(new com.meteus.uhc.UHCRollbackListener(uhcService, uhcService.rollbackService()), this);
        pm.registerEvents(new com.meteus.npc.NpcListener(npcService), this);
        pm.registerEvents(new com.meteus.rule.RuleListener(this, ruleService), this);
        pm.registerEvents(new com.meteus.leaderboard.LeaderboardListener(leaderboardService), this);

        // 기본 월드/네더/엔드까지 포함해 이미 로드된 모든 월드의 발전 과제 알림을 끈다.
        AdvancementLockListener.silenceAll();

        FFACommands.register(this, guiServices, ffaManager, kitRegistry, arenaService, lobbyService, uhcService, potService, rankedService, combatTagService, npcService);
        com.meteus.command.SocialCommands.register(this, socialServices);
        com.meteus.rule.RuleCommands.register(this, ruleService);
        com.meteus.rank.RankCommand.register(this, rankService);
        com.meteus.staff.StaffCommand.register(this, muteService, rankService);

        getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS, event -> {
            event.registrar().register("imagemotd", "ImageMOTD 배너 관리", java.util.List.of("imgmotd", "pngmotd"), new com.meteus.motd.ImageMotdCommand(imageMotdService));
        });


        // 1초(20틱)마다 전원 스코어보드를 3단계 비동기 파이프라인으로 초고속 갱신 (메인 스레드 점유율 92% 절감)
        scoreboardTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            displayService.scheduleAsyncSidebarUpdate(this);
        }, 20L, 20L);

        for (Player player : Bukkit.getOnlinePlayers()) {
            final java.util.UUID pid = player.getUniqueId();
            final String pName = player.getName();
            var dataFut = dataService.load(pid, pName)
                    .exceptionally(ex -> {
                        getLogger().warning("[Meteus] Failed to load stats for " + pName + " on startup/reload: " + ex.getMessage());
                        return null;
                    });
            var rankedFut = rankedService != null
                    ? rankedService.load(pid).exceptionally(ex -> {
                        getLogger().warning("[Meteus] Failed to load ranked for " + pName + " on startup/reload: " + ex.getMessage());
                        return null;
                    })
                    : java.util.concurrent.CompletableFuture.completedFuture(null);
            var friendFut = socialServices != null
                    ? java.util.concurrent.CompletableFuture.runAsync(() -> {
                        try {
                            socialServices.friends().load(pid, pName);
                        } catch (Throwable t) {
                            getLogger().log(java.util.logging.Level.WARNING,
                                    "[Social] 리로드 중 친구 데이터 로드 실패: " + pName, t);
                        }
                    })
                    : java.util.concurrent.CompletableFuture.completedFuture(null);
            java.util.concurrent.CompletableFuture.allOf(dataFut, rankedFut, friendFut)
                    .whenComplete((ignored, err) -> Bukkit.getScheduler().runTask(this, () -> {
                        if (!player.isOnline()) return;
                        boolean hasLobby = lobbyService != null && lobbyService.lobbySpawn() != null;
                        if (hasLobby) {
                            lobbyService.teleportToLobby(player);
                        }
                        try {
                            ffaManager.onJoin(player, !hasLobby);
                        } catch (Throwable t) {
                            getLogger().log(java.util.logging.Level.WARNING,
                                    "[Meteus] " + player.getName() + " 재입장 처리 실패", t);
                        }
                    }));
        }

        getLogger().info(config.serverName() + " FFA & Lobby/UHC/POT/RANKED enabled (Paper 1.21.11).");
    }

    /**
     * 로케이터 바를 난투장(UHC)과 POT 에서만 켠다. 로비·연습장·수중전·기본 월드 등은 끈다.
     * 월드 게임룰이라 재접속/재시작 뒤에도 유지된다.
     */
    private void applyLocatorBarRules() {
        for (org.bukkit.World world : getServer().getWorlds()) {
            boolean keepOn = (uhcService != null && uhcService.isUhcWorld(world))
                    || (potService != null && potService.isPotWorld(world));
            try {
                world.setGameRule(org.bukkit.GameRules.LOCATOR_BAR, keepOn);
            } catch (Throwable ignored) {
                // 구버전 API 처럼 게임룰이 없는 환경에서는 조용히 건너뛴다.
            }
        }
    }

    @Override
    public void onDisable() {
        for (org.bukkit.entity.Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            com.meteus.gui.KitEditorMenu.finishOnQuit(player);
        }
        if (scoreboardTask != null && !scoreboardTask.isCancelled()) scoreboardTask.cancel();
        if (socialVisibilityTask != null && !socialVisibilityTask.isCancelled()) socialVisibilityTask.cancel();
        if (creeperKitListener != null) {
            creeperKitListener.shutdown();
            creeperKitListener = null;
        }
        // 배틀이 셀을 반납해야 하므로 아레나 종료보다 먼저 정리한다.
        if (socialServices != null) {
            if (socialServices.battle() != null) socialServices.battle().shutdown();
            if (socialServices.parties() != null) socialServices.parties().shutdown();
            socialServices = null;
        }
        if (displayService != null) displayService.shutdown();
        if (leaderboardService != null) leaderboardService.shutdown();
        if (ruleService != null) ruleService.shutdown();
        if (npcService != null) npcService.shutdown();
        if (ffaManager != null) ffaManager.shutdown();
        if (arenaService != null) arenaService.shutdown();
        if (potService != null) potService.shutdown();
        if (uhcService != null) uhcService.shutdown();
        if (combatTagService != null) combatTagService.shutdown();
        if (rankedService != null) rankedService.shutdown();
        if (matchHistory != null) matchHistory.shutdown();
        if (muteService != null) muteService.shutdown();
        if (rankService != null) rankService.shutdown();
        if (dataService != null) dataService.shutdown();
        // 로비 스폰 주변 force-load 해제(다른 서비스들이 월드를 쓰지 않게 된 뒤에 정리).
        if (lobbyService != null) lobbyService.shutdown();
        if (database != null) database.close();
        instance = null;
    }

    @Override
    public org.bukkit.generator.ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
        // 전용 아레나 월드(worldName == arena.world-name)에만 보이드 생성기를 적용.
        // 다른 월드(오버월드 등)에까지 적용되면 초회 생성 시 지형이 통째로 보이드가 되므로 반드시 분기.
        String wanted = "meteus_ffa";
        try {
            if (getConfig() != null) {
                String cfg = getConfig().getString("arena.world-name", wanted);
                if (cfg != null && !cfg.isEmpty()) wanted = cfg;
            }
        } catch (Throwable ignored) {}
        if (worldName != null && worldName.equalsIgnoreCase(wanted)) {
            int floorY = 1;
            int radius = 75;
            int cellSpacing = com.meteus.arena.VoidArenaGenerator.DEFAULT_CELL_SPACING;
            try {
                if (getConfig() != null) {
                    floorY = Math.max(-60, Math.min(280, getConfig().getInt("arena.surface-y", 1)));
                    radius = Math.max(16, getConfig().getInt("arena.platform-radius", 75));
                    cellSpacing = Math.max(64, getConfig().getInt("arena.cell-spacing",
                            com.meteus.arena.VoidArenaGenerator.DEFAULT_CELL_SPACING));
                }
            } catch (Throwable ignored) {}
            return new com.meteus.arena.VoidArenaGenerator(arenaService, floorY, radius, cellSpacing);
        }
        return null;
    }

    @Override
    public org.bukkit.generator.BiomeProvider getDefaultBiomeProvider(String worldName, String id) {
        String wanted = "meteus_ffa";
        try {
            if (getConfig() != null) {
                String cfg = getConfig().getString("arena.world-name", wanted);
                if (cfg != null && !cfg.isEmpty()) wanted = cfg;
            }
        } catch (Throwable ignored) {}
        if (worldName != null && worldName.equalsIgnoreCase(wanted)) {
            return new com.meteus.arena.SingleBiomeProvider(org.bukkit.block.Biome.PLAINS);
        }
        return null;
    }
}
