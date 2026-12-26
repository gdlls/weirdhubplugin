package com.meteus.listener;

import com.meteus.data.PlayerDataService;
import com.meteus.game.FFAManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.Plugin;

public final class ConnectionListener implements Listener {

    private final Plugin plugin;
    private final FFAManager ffa;
    private final PlayerDataService data;
    private final com.meteus.lobby.LobbyService lobbyService;
    private final com.meteus.ranked.RankedService rankedService;
    private final com.meteus.uhc.UHCService uhcService;
    private final com.meteus.pot.POTService potService;
    /** 차단 관계면 접속/퇴장 알림도 서로에게 보내지 않는다(없는 사람처럼). null 이면 필터 없음. */
    private final com.meteus.social.SocialVisibility socialVisibility;
    private final com.meteus.rank.RankService rankService;

    public ConnectionListener(Plugin plugin, FFAManager ffa, PlayerDataService data,
                              com.meteus.lobby.LobbyService lobbyService,
                              com.meteus.ranked.RankedService rankedService,
                              com.meteus.uhc.UHCService uhcService,
                              com.meteus.pot.POTService potService,
                              com.meteus.social.SocialVisibility socialVisibility) {
        this(plugin, ffa, data, lobbyService, rankedService, uhcService, potService, socialVisibility, null);
    }

    public ConnectionListener(Plugin plugin, FFAManager ffa, PlayerDataService data,
                              com.meteus.lobby.LobbyService lobbyService,
                              com.meteus.ranked.RankedService rankedService,
                              com.meteus.uhc.UHCService uhcService,
                              com.meteus.pot.POTService potService,
                              com.meteus.social.SocialVisibility socialVisibility,
                              com.meteus.rank.RankService rankService) {
        this.plugin = plugin;
        this.ffa = ffa;
        this.data = data;
        this.lobbyService = lobbyService;
        this.rankedService = rankedService;
        this.uhcService = uhcService;
        this.potService = potService;
        this.socialVisibility = socialVisibility;
        this.rankService = rankService;
        // 리로드 시 이미 접속 중인 플레이어도 입장 상태로 취급한다.
        for (Player online : Bukkit.getOnlinePlayers()) joined.add(online.getUniqueId());
    }

    /** 실제로 월드에 입장한 UUID. 입장 전 연결 정리가 온라인 세션의 캐시를 지우지 않도록 하는 가드. */
    private final java.util.Set<java.util.UUID> joined = java.util.concurrent.ConcurrentHashMap.newKeySet();

    // MONITOR: 다른 플러그인(밴/화이트리스트 등)이 이미 거부한 접속에는 DB 로드/캐시를 만들지 않는다.
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        // 상한 있는 대기: DB 가 느리거나 죽어 있어도 로그인(암호화 단계)이 멈추지 않게 한다.
        com.meteus.util.PreLoginWait.await(data.load(event.getUniqueId(), event.getName()),
                plugin.getLogger(), "stats");
        if (rankedService != null) {
            com.meteus.util.PreLoginWait.await(rankedService.load(event.getUniqueId()),
                    plugin.getLogger(), "ranked");
        }
    }

    /**
     * 로그인 검증(화이트리스트/서버 가득 참 등)에서 거부되면 pre-login 단계에서 캐시한 데이터를 정리한다.
     * (deprecated PlayerLoginEvent 대체 — Paper 1.21.7+ 연결 검증 이벤트)
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onValidateLogin(io.papermc.paper.event.connection.PlayerConnectionValidateLoginEvent event) {
        if (event.isAllowed()) return;
        java.util.UUID uuid = profileId(event.getConnection());
        if (uuid == null || joined.contains(uuid)) return;
        data.discard(uuid);
        if (rankedService != null) rankedService.discard(uuid);
        com.meteus.rank.RankService rs = this.rankService;
        if (rs == null && plugin instanceof com.meteus.MeteusPlugin wp) rs = wp.rankService();
        if (rs != null) rs.unload(uuid);
    }

    public static java.util.UUID profileId(io.papermc.paper.connection.PlayerConnection connection) {
        com.destroystokyo.paper.profile.PlayerProfile profile = null;
        if (connection instanceof io.papermc.paper.connection.PlayerLoginConnection login) {
            profile = login.getAuthenticatedProfile();
            if (profile == null) profile = login.getUnsafeProfile();
        } else if (connection instanceof io.papermc.paper.connection.PlayerConfigurationConnection config) {
            profile = config.getProfile();
        }
        return profile != null ? profile.getId() : null;
    }

    /**
     * 접속 시 배치될 좌표를 로비 스폰으로 고정한다.
     * 바닐라는 playerdata 의 마지막 좌표를 그대로 쓰기 때문에, 이 이벤트를 잡지 않으면
     * "나갔던 위치"에 그대로 스폰된다. (리스폰은 이 이벤트를 거치지 않는다.)
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAsyncSpawnLocation(io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent event) {
        if (lobbyService == null) return;
        Location spawn = lobbyService.lobbySpawn();
        if (spawn == null) return;
        try {
            event.setSpawnLocation(spawn);
        } catch (Throwable ignored) {}
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        joined.add(player.getUniqueId());
        // 같은 계정 중복 접속: 기존 세션 퇴장 처리가 새 세션의 pre-login 캐시를 지운 경우 다시 로드한다
        // (퇴장 저장이 끝난 뒤 읽으므로 최신 값). 로드 전까지는 저장이 막힌 임시 객체만 쓰여 데이터 손실이 없다.
        var loadedStats = data.peek(player.getUniqueId());
        // pre-login 로드가 DB 장애로 실패했으면(loadFailed) 입장 시 한 번 더 시도한다.
        if (loadedStats == null || loadedStats.isLoadFailed()) {
            data.load(player.getUniqueId(), player.getName())
                    .thenAccept(s -> Bukkit.getScheduler().runTask(plugin, () -> {
                        if (player.isOnline()) ffa.refreshDisplays(player);
                    }))
                    .exceptionally(ex -> {
                        plugin.getLogger().warning("[Join] stats 재로드 실패 (" + player.getName() + "): " + ex.getMessage());
                        return null;
                    });
        }
        if (rankedService != null) {
            var rankedData = rankedService.get(player.getUniqueId());
            // 로드 실패(loadFailed) 상태로 캐시에 남아 있으면 그 세션의 모든 경기 결과가
            // 저장 스킵으로 유실된다. 입장 시점에 한 번 더 재시도한다.
            if (rankedData == null || rankedData.isLoadFailed()) {
                rankedService.load(player.getUniqueId())
                        .thenAccept(r -> Bukkit.getScheduler().runTask(plugin, () -> {
                            if (player.isOnline()) ffa.refreshDisplays(player);
                        }))
                        .exceptionally(ex -> {
                            plugin.getLogger().warning("[Join] ranked 재로드 실패 (" + player.getName() + "): " + ex.getMessage());
                            return null;
                        });
            }
        }
        event.joinMessage(null);
        announce(player, net.kyori.adventure.text.Component
                .text("+ ", net.kyori.adventure.text.format.NamedTextColor.GREEN)
                .append(formatPlayerName(player)), true);
        boolean hasLobby = lobbyService != null && lobbyService.lobbySpawn() != null;
        if (hasLobby) {
            // 바닐라가 playerdata 의 마지막 좌표로 먼저 배치한 뒤 입장 이벤트가 오므로,
            // 상태/사이드바를 적용하기 전에 반드시 로비 스폰으로 옮긴다.
            // (나갔던 위치로 스폰되는 문제)
            lobbyService.teleportToLobby(player);
        }
        try {
            ffa.onJoin(player, !hasLobby);
        } catch (Throwable t) {
            // 입장 상태 적용이 실패해도 로비 스폰 이동은 반드시 일어나야 한다.
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "[Join] " + player.getName() + " 입장 상태 적용 실패", t);
        }
        if (hasLobby) {
            scheduleLobbySpawnCheck(player, 0);
        }
        if (plugin instanceof com.meteus.MeteusPlugin wp && wp.displayService() != null) {
            wp.displayService().refreshOnlineTabCount();
        }
    }

    /**
     * 입장 직후 실제로 로비 스폰에 도착했는지 확인한다.
     * (다른 플러그인의 위치 적용, 대상 청크 미로드 등으로 조용히 실패하는 경우 대비)
     */
    private void scheduleLobbySpawnCheck(Player player, int attempt) {
        if (attempt > 3 || lobbyService == null || lobbyService.lobbySpawn() == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            if (lobbyService.isTeleportingToLobby(player.getUniqueId())) {
                scheduleLobbySpawnCheck(player, attempt + 1);
                return;
            }
            Location spawn = lobbyService.lobbySpawn();
            if (spawn == null) return;
            boolean wrongWorld = !lobbyService.isLobbyWorld(player.getWorld());
            // 첫 확인에서만 좌표까지 본다 (관리자 텔레포트 등과 충돌 방지).
            boolean wrongSpot = attempt == 0 && !wrongWorld && spawn.getWorld() != null
                    && player.getWorld().equals(spawn.getWorld())
                    && player.getLocation().distanceSquared(spawn) > 4.0;
            if (!wrongWorld && !wrongSpot) return;
            lobbyService.teleportToLobby(player);
            if (!lobbyService.isLobbyWorld(player.getWorld())) {
                scheduleLobbySpawnCheck(player, attempt + 1);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        event.quitMessage(null);
        announce(player, net.kyori.adventure.text.Component
                .text("- ", net.kyori.adventure.text.format.NamedTextColor.RED)
                .append(formatPlayerName(player)), false);
        joined.remove(player.getUniqueId());
        com.meteus.command.FFACommands.clearCooldown(player.getUniqueId());
        com.meteus.gui.KitEditorMenu.finishOnQuit(player);
        // 중요: 전투 세션 정리(킬/레이팅 판정)가 랭크 데이터 캐시 제거보다 먼저 일어나야 한다.
        // 순서가 반대면 탈주자의 RankedData가 먼저 사라져 빈 기본값으로 덮어써질 수 있다.
        ffa.onQuit(player);
        if (rankedService != null) {
            java.util.UUID pendingOpp = rankedService.activeOpponent(player.getUniqueId());
            if (pendingOpp != null) {
                rankedService.recordDodge(player.getUniqueId(), pendingOpp);
            }
            rankedService.unload(player.getUniqueId());
        }
        if (plugin instanceof com.meteus.MeteusPlugin wp && wp.displayService() != null) {
            Bukkit.getScheduler().runTask(plugin, () -> wp.displayService().refreshOnlineTabCount());
        }
    }

    private net.kyori.adventure.text.Component formatPlayerName(Player player) {
        com.meteus.rank.RankService rs = this.rankService;
        if (rs == null) {
            com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
            if (wp != null) rs = wp.rankService();
        }
        com.meteus.rank.Rank rank = rs != null ? rs.rankOf(player.getUniqueId()) : com.meteus.rank.Rank.DEFAULT;
        net.kyori.adventure.text.format.NamedTextColor nameColor = rank.isDefault()
                ? net.kyori.adventure.text.format.NamedTextColor.GRAY
                : net.kyori.adventure.text.format.NamedTextColor.WHITE;
        return rank.tag().append(net.kyori.adventure.text.Component.text(player.getName(), nameColor));
    }

    /**
     * 접속/퇴장 알림을 <b>차단 관계가 아닌 사람에게만</b> 보낸다.
     *
     * <p>바닐라 브로드캐스트를 끄고 직접 뿌리므로, 차단한 상대에게는 "들어왔습니다/나갔습니다"가
     * 보이지 않는다(서로 없는 사람처럼 동작). {@code includeSelf} 는 입장 메시지를 본인에게도
     * 보여 줄지 여부다(바닐라와 동일하게 입장은 본인 포함, 퇴장은 제외).</p>
     */
    private void announce(Player subject, net.kyori.adventure.text.Component message, boolean includeSelf) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.equals(subject)) {
                if (includeSelf) viewer.sendMessage(message);
                continue;
            }
            if (socialVisibility != null && socialVisibility.shouldHide(viewer, subject)) continue;
            viewer.sendMessage(message);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFightTeleport(org.bukkit.event.player.PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (!ffa.isInFight(player)) return;
        org.bukkit.Location to = event.getTo();
        if (to == null || to.getWorld() == null) return;
        // 전투 중에는 아레나 월드 밖으로 나가는 텔레포트를 원천 차단한다.
        // (격리 셀/아레나 허브로의 정상 텔레포트는 허용)
        if (ffa.arena() == null || !ffa.arena().isArenaWorld(to.getWorld())) {
            event.setCancelled(true);
            player.sendMessage(com.meteus.util.Text.mini("<red>전투 중에는 이동할 수 없습니다!</red>"));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChangedWorld(org.bukkit.event.player.PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        // 텔레포트 이벤트를 우회한 외부 월드 이동은 탈주로 처리해 셀/세션 누수를 막는다.
        boolean leftArena = ffa.arena() == null || !ffa.arena().isArenaWorld(player.getWorld());
        if (ffa.isInFight(player) && leftArena) {
            ffa.handleFightEscape(player);
        }
        if (leftArena && ffa.isSpectating(player)) {
            ffa.exitSpectateOnLeave(player);
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (plugin instanceof com.meteus.MeteusPlugin wp && wp.underwaterService() != null
                && wp.underwaterService().isWorld(player.getWorld())) return;
        if (plugin instanceof com.meteus.MeteusPlugin wp
                && wp.socialServices() != null && wp.socialServices().battle() != null
                && wp.socialServices().battle().isInBattle(player)) {
            return;
        }
        // 기본은 로비다. 예외는 아직 안 끝난 경기(다음 라운드 스폰)와,
        // 파티 배틀이 따로 덮어쓰는 경기 중 관전뿐이다.
        // 선승이 남은 라운드에서 로비로 보내면 월드 이동이 탈주로 잡혀 경기가 몰수된다.
        Location dest = ffa.respawnLocation(player);
        boolean backToLobby = lobbyService != null && lobbyService.lobbySpawn() != null
                && dest != null && dest.getWorld() != null
                && lobbyService.isLobbyWorld(dest.getWorld());
        if (dest != null) event.setRespawnLocation(dest);
        if (backToLobby) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) lobbyService.teleportToLobby(player);
            });
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) ffa.applyHubState(player);
        });
    }
}
