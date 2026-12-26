package com.meteus.battle;

import com.meteus.arena.ArenaService;
import com.meteus.arena.Cell;
import com.meteus.data.CustomKitData;
import com.meteus.data.PlayerDataService;
import com.meteus.data.PlayerStats;
import com.meteus.game.FFAManager;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.lobby.LobbyService;
import com.meteus.social.Party;
import com.meteus.social.PartyService;
import com.meteus.social.SocialConfig;
import com.meteus.social.SocialText;
import com.meteus.util.Players;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 팀전 오케스트레이터 (내전 / 파티 대항전 / 리그전).
 *
 * <p>설계 요점</p>
 * <ul>
 *   <li><b>전장은 기존 격리 셀 재사용</b>: {@link ArenaService} 의 셀 풀에서 {@code PARTY_BATTLE}
 *       전용 셀을 하나 빌려 쓴다. 지형 자동 빌드·블록 롤백·청크 관리가 그대로 따라온다.</li>
 *   <li><b>단판과 리그는 같은 상태 머신</b>: 단판도 "일정 1경기"로 표현해 코드 경로를 하나로 유지한다.</li>
 *   <li><b>세션은 서비스 티커가 진행</b>: 5틱(0.25초)마다 상태를 점검한다. 카운트다운·결과 대기처럼
 *       시간 기반 전이만 있어 틱 정확도가 필요 없다.</li>
 *   <li><b>대기 팀은 로비에서 관람</b>: 리그에서 자기 차례가 아닌 팀은 로비에 남아 안내 방송을 받고,
 *       자기 경기 차례에만 아레나로 소환된다.</li>
 * </ul>
 */
public final class PartyBattleService implements Listener {

    public enum StartResult {
        OK, DISABLED, NOT_IN_PARTY, NOT_LEADER, NOT_ENOUGH_MEMBERS, ALREADY_IN_BATTLE,
        BUSY, KIT_NOT_FOUND, NO_TARGET, TARGET_NOT_LEADER, TOO_MANY_TEAMS, SELF, NO_CHALLENGE, BLOCKED
    }

    private record Challenge(UUID challengerLeader, UUID challengerPartyId, String challengerName,
                             UUID targetLeader, UUID targetPartyId, String kitId, long expiresAt) {}

    private static final int MAX_TEAMS = 8;

    private static final int BOXING_HIT_LIMIT = 100;

    private final Plugin plugin;
    private final SocialConfig config;
    private final PartyService parties;
    private final KitRegistry kits;
    private final ArenaService arena;
    private final FFAManager ffa;
    private final LobbyService lobby;
    private final PlayerDataService data;
    private com.meteus.combat.CombatTagService combatTag;
    private com.meteus.social.SocialVisibility socialVisibility;

    private Kit cellKit;
    private final List<BattleSession> sessions = new ArrayList<>();
    private final Map<UUID, BattleSession> byPlayer = new LinkedHashMap<>();
    private final Map<UUID, Challenge> challenges = new LinkedHashMap<>();
    /** 경기 사이의 서비스 주도 복귀는 탈주로 처리하지 않는다. */
    private final Set<UUID> returningPlayers = new HashSet<>();
    private BukkitTask ticker;

    public PartyBattleService(Plugin plugin, SocialConfig config, PartyService parties, KitRegistry kits,
                              ArenaService arena, FFAManager ffa, LobbyService lobby, PlayerDataService data) {
        this.plugin = plugin;
        this.config = config;
        this.parties = parties;
        this.kits = kits;
        this.arena = arena;
        this.ffa = ffa;
        this.lobby = lobby;
        this.data = data;
    }

    public void setCombatTag(com.meteus.combat.CombatTagService combatTag) {
        this.combatTag = combatTag;
    }

    public void setSocialVisibility(com.meteus.social.SocialVisibility socialVisibility) {
        this.socialVisibility = socialVisibility;
    }

    private boolean isInCombat(Player p) {
        return combatTag != null && p != null && combatTag.isInCombat(p);
    }

    private void refreshSocial(Player p) {
        if (socialVisibility != null && p != null && p.isOnline()) socialVisibility.refresh(p);
    }

    public void init() {
        if (!config.battleEnabled()) return;
        this.cellKit = buildCellKit();
        try {
            if (arena != null && arena.world() != null) {
                // 부트 시 셀 1개를 미리 빌드해 첫 팀전이 대기 없이 시작되게 한다.
                arena.prebuildForKit(cellKit, 1);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("[PartyBattle] 팀전 셀 프리빌드 실패: " + t.getMessage());
        }
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 5L);
    }

    public void shutdown() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        for (BattleSession s : new ArrayList<>(sessions)) {
            cleanup(s);
        }
        sessions.clear();
        byPlayer.clear();
        challenges.clear();
    }

    private Kit buildCellKit() {
        Kit kit = new Kit("PARTY_BATTLE");
        kit.setDisplayName("팀전");
        kit.setRequiresIsolation(true);
        kit.setIsolationRadius(config.battleArenaRadius());
        kit.setBarrierEnabled(true);
        kit.setArenaShape("CIRCLE");
        int floor = arena != null ? arena.floorY() : 1;
        kit.setFloorY(floor);
        kit.setFloorThickness(3);
        // 팀전 킷 자체도 지형 파괴를 허용해야 바닐라(크리스탈)/물/블록 설치 킷이 정상 동작한다.
        // (허용 여부의 최종 판정은 실제 선택된 킷의 isMapDamaging() 으로 한다.)
        kit.setMapDamaging(true);
        return kit;
    }

    // ------------------------------------------------------------------
    // 조회
    // ------------------------------------------------------------------

    public boolean isInBattle(Player player) {
        return player != null && isInBattle(player.getUniqueId());
    }

    public boolean isInBattle(UUID uuid) {
        if (uuid == null) return false;
        BattleSession s = byPlayer.get(uuid);
        return s != null;
    }

    /** 실제 전투 중(피해/블록 보호 판정용). 현재 경기 소속 + 카운트다운·결과 대기 제외. */
    public boolean isFighting(Player player) {
        if (player == null) return false;
        UUID uuid = player.getUniqueId();
        BattleSession s = byPlayer.get(uuid);
        return s != null && s.phase() == BattleSession.Phase.FIGHTING
                && s.isInCurrentMatch(uuid)
                && !s.isWithdrawn(uuid) && !s.isEliminated(uuid)
                && player.isOnline() && !player.isDead();
    }

    /** 카운트다운 동안 이동 동결 대상인지 (현재 경기에 출전 중인 미탈락 인원). */
    public boolean isCountingDown(Player player) {
        if (player == null) return false;
        UUID uuid = player.getUniqueId();
        BattleSession s = byPlayer.get(uuid);
        return s != null && s.phase() == BattleSession.Phase.COUNTDOWN
                && s.isInCurrentMatch(uuid)
                && !s.isWithdrawn(uuid) && !s.isEliminated(uuid)
                && player.isOnline() && !player.isDead();
    }

    public BattleSession sessionOf(Player player) {
        return player == null ? null : byPlayer.get(player.getUniqueId());
    }

    public Kit kitOf(Player player) {
        BattleSession s = sessionOf(player);
        return s == null ? null : s.kit();
    }

    public Cell cellOf(Player player) {
        BattleSession s = sessionOf(player);
        return s == null ? null : s.cell();
    }

    public boolean areOpposingTeams(Player a, Player b) {
        if (a == null || b == null) return false;
        BattleSession s = byPlayer.get(a.getUniqueId());
        if (s == null) return false;
        Integer ta = s.teamIndexOf(a.getUniqueId());
        Integer tb = s.teamIndexOf(b.getUniqueId());
        return ta != null && tb != null && !ta.equals(tb);
    }

    public boolean areSameTeam(Player a, Player b) {
        if (a == null || b == null) return false;
        BattleSession s = byPlayer.get(a.getUniqueId());
        if (s == null) return false;
        Integer ta = s.teamIndexOf(a.getUniqueId());
        Integer tb = s.teamIndexOf(b.getUniqueId());
        return ta != null && ta.equals(tb);
    }

    /** 사이드바용 상태. 관전·대기 팀을 전투 중인 팀과 구분한다. */
    public String progressLine(Player player) {
        BattleSession s = sessionOf(player);
        if (s == null) return "";
        long seconds = Math.max(0, (s.deadline() - System.currentTimeMillis() + 999) / 1000);
        return switch (s.phase()) {
            case PREPARING -> "전장 준비 중";
            case COUNTDOWN -> s.isInCurrentMatch(player.getUniqueId()) ? seconds + "초 후 시작" : "다음 출전 대기";
            case FIGHTING -> !s.isInCurrentMatch(player.getUniqueId()) ? "다음 출전 대기"
                    : s.isEliminated(player.getUniqueId()) ? "관전 중" : "전투 중";
            case RESULT -> s.isCleaningCell() ? "전장 정리 중" : seconds + "초 후 " + (s.hasMoreMatches() ? "다음 경기" : "로비 복귀");
            case FINISHED -> "종료 · 로비 복귀";
        };
    }

    public int activeSessions() {
        return sessions.size();
    }

    /** 이 셀이 팀전 전장으로 쓰이고 있는가. */
    public boolean isBattleCell(Cell cell) {
        if (cell == null) return false;
        for (BattleSession s : sessions) {
            if (cell.equals(s.cell())) return true;
        }
        return false;
    }

    /** 이 팀전 전장에서 지형 파괴(블록 설치/파괴)를 허용하는가 — 선택한 킷이 기준. */
    public boolean isMapDamagingCell(Cell cell) {
        if (cell == null) return false;
        for (BattleSession s : sessions) {
            if (cell.equals(s.cell())) return s.kit() != null && s.kit().isMapDamaging();
        }
        return false;
    }

    /** GUI/명령어 상태 표시용 한 줄. 팀전 중이 아니면 null. */
    public String statusLine(Player player) {
        BattleSession s = sessionOf(player);
        if (s == null) return null;
        BattleTeam team = s.teamOf(player.getUniqueId());
        String teamName = team != null ? team.display() : "<gray>-</gray>";
        String phase = switch (s.phase()) {
            case PREPARING -> "아레나 준비 중";
            case COUNTDOWN -> "카운트다운";
            case FIGHTING -> "전투 중";
            case RESULT -> "결과 발표";
            case FINISHED -> "종료";
        };
        String progress = s.isLeague()
                ? " <dark_gray>(" + Math.min(s.matchIndex() + 1, s.totalMatches()) + "/" + s.totalMatches() + "경기)</dark_gray>"
                : "";
        return teamName + " <gray>·</gray> <white>" + phase + "</white>" + progress;
    }

    // ------------------------------------------------------------------
    // 시작
    // ------------------------------------------------------------------

    public StartResult startRandom(Player leader, Kit kit) {
        StartResult pre = validateLeader(leader, kit);
        if (pre != StartResult.OK) return pre;
        Party party = parties.partyOf(leader);

        List<Player> roster = eligibleMembers(party);
        if (roster.size() < 2) return StartResult.NOT_ENOUGH_MEMBERS;
        Collections.shuffle(roster);

        // 절반씩 나누되 인원이 홀수면 1팀이 한 명 더 가져간다.
        int half = (roster.size() + 1) / 2;
        BattleTeam t0 = new BattleTeam(0);
        BattleTeam t1 = new BattleTeam(1);
        for (int i = 0; i < roster.size(); i++) {
            Player p = roster.get(i);
            (i < half ? t0 : t1).add(p.getUniqueId(), p.getName());
        }
        List<BattleTeam> teams = List.of(t0, t1);
        return start(BattleMode.RANDOM, kit, teams, LeagueSchedule.roundRobin(2), leader);
    }

    public StartResult startLeague(Player leader, int teamSize, Kit kit) {
        StartResult pre = validateLeader(leader, kit);
        if (pre != StartResult.OK) return pre;
        Party party = parties.partyOf(leader);

        List<Player> roster = eligibleMembers(party);
        if (roster.size() < 2) return StartResult.NOT_ENOUGH_MEMBERS;

        int size = Math.max(1, Math.min(config.battleMaxTeamSize(), teamSize));
        Collections.shuffle(roster);
        int teamCount = LeagueSchedule.teamCount(roster.size(), size);
        if (teamCount < 2) return StartResult.NOT_ENOUGH_MEMBERS;
        if (teamCount > MAX_TEAMS) return StartResult.TOO_MANY_TEAMS;

        List<BattleTeam> teams = new ArrayList<>(teamCount);
        for (int i = 0; i < teamCount; i++) teams.add(new BattleTeam(i));
        for (int i = 0; i < roster.size(); i++) {
            Player p = roster.get(i);
            // 자투리 인원은 마지막 팀에 합류한다.
            int idx = Math.min(teamCount - 1, i / size);
            teams.get(idx).add(p.getUniqueId(), p.getName());
        }
        List<int[]> schedule = LeagueSchedule.roundRobin(teamCount);
        return start(BattleMode.LEAGUE, kit, teams, schedule, leader);
    }

    public StartResult challenge(Player leader, String targetLeaderName, Kit kit) {
        StartResult pre = validateLeader(leader, kit);
        if (pre != StartResult.OK) return pre;
        Player target = com.meteus.social.PartyService.onlineIgnoreCase(targetLeaderName);
        if (target == null) return StartResult.NO_TARGET;
        if (target.equals(leader)) return StartResult.SELF;
        if (parties.blockedBetween(leader.getUniqueId(), target.getUniqueId())) return StartResult.BLOCKED;
        Party targetParty = parties.partyOf(target);
        if (targetParty == null) return StartResult.NO_TARGET;
        if (!targetParty.isLeader(target.getUniqueId())) return StartResult.TARGET_NOT_LEADER;
        if (isInBattle(target)) return StartResult.ALREADY_IN_BATTLE;
        if (ffa != null && ffa.isInFight(target)) return StartResult.BUSY;

        long expiresAt = System.currentTimeMillis() + config.battleChallengeExpireSeconds() * 1000L;
        Party myParty = parties.partyOf(leader);
        challenges.put(target.getUniqueId(), new Challenge(
                leader.getUniqueId(), myParty.id(), leader.getName(),
                target.getUniqueId(), targetParty.id(), kit.id(), expiresAt));

        target.sendMessage(SocialText.battleChallenge(leader.getName(), kit.displayName(), myParty.onlineCount()));
        target.playSound(target, Sound.BLOCK_ANVIL_LAND, 0.7f, 1.2f);
        return StartResult.OK;
    }

    public StartResult acceptChallenge(Player targetLeader) {
        if (targetLeader == null) return StartResult.NO_CHALLENGE;
        Challenge ch = challenges.get(targetLeader.getUniqueId());
        if (ch == null || ch.expiresAt() < System.currentTimeMillis()) {
            if (ch != null) challenges.remove(targetLeader.getUniqueId(), ch);
            return StartResult.NO_CHALLENGE;
        }
        if (!config.battleEnabled()) return StartResult.DISABLED;
        if (isInBattle(targetLeader)) return StartResult.ALREADY_IN_BATTLE;
        if (ffa != null && ffa.isInFight(targetLeader)) return StartResult.BUSY;

        Player challenger = Bukkit.getPlayer(ch.challengerLeader());
        if (challenger == null || !challenger.isOnline()) return StartResult.NO_TARGET;
        if (isInBattle(challenger)) return StartResult.ALREADY_IN_BATTLE;
        if (ffa != null && (ffa.isInFight(challenger) || ffa.isSpectating(challenger))) return StartResult.BUSY;
        if (ffa != null && ffa.isSpectating(targetLeader)) return StartResult.BUSY;
        if (isInCombat(challenger) || isInCombat(targetLeader)) return StartResult.BUSY;

        Party challengerParty = parties.partyOf(challenger);
        Party targetParty = parties.partyOf(targetLeader);
        if (challengerParty == null || targetParty == null) return StartResult.NO_TARGET;
        if (parties.blockedBetween(challenger.getUniqueId(), targetLeader.getUniqueId())) return StartResult.BLOCKED;
        if (challengerParty.id().equals(targetParty.id())) return StartResult.SELF;
        if (!challengerParty.id().equals(ch.challengerPartyId())
                || !targetParty.id().equals(ch.targetPartyId())) {
            challenges.remove(targetLeader.getUniqueId(), ch);
            return StartResult.NO_CHALLENGE;
        }
        if (!challengerParty.isLeader(challenger.getUniqueId())
                || !targetParty.isLeader(targetLeader.getUniqueId())) {
            challenges.remove(targetLeader.getUniqueId(), ch);
            return StartResult.NOT_LEADER;
        }
        Kit kit = findKit(ch.kitId());
        if (kit == null) return StartResult.KIT_NOT_FOUND;

        List<Player> rosterA = eligibleMembers(challengerParty);
        List<Player> rosterB = eligibleMembers(targetParty);
        if (rosterA.isEmpty() || rosterB.isEmpty()) return StartResult.NOT_ENOUGH_MEMBERS;

        if (!challenges.remove(targetLeader.getUniqueId(), ch)) return StartResult.NO_CHALLENGE;

        BattleTeam t0 = new BattleTeam(0);
        BattleTeam t1 = new BattleTeam(1);
        for (Player p : rosterA) t0.add(p.getUniqueId(), p.getName());
        for (Player p : rosterB) t1.add(p.getUniqueId(), p.getName());

        List<BattleTeam> teams = List.of(t0, t1);
        StartResult started = start(BattleMode.VERSUS, kit, teams, LeagueSchedule.roundRobin(2), challenger, targetLeader);
        if (started != StartResult.OK) challenges.putIfAbsent(targetLeader.getUniqueId(), ch);
        return started;
    }

    public boolean denyChallenge(Player targetLeader) {
        return challenges.remove(targetLeader.getUniqueId()) != null;
    }

    public boolean hasChallenge(Player leader) {
        Challenge challenge = leader == null ? null : challenges.get(leader.getUniqueId());
        return challenge != null && challenge.expiresAt() > System.currentTimeMillis();
    }

    /** 화면의 예상 인원과 실제 시작 시의 출전 기준을 공유한다. */
    public int eligibleCount(Party party) {
        return eligibleMembers(party).size();
    }

    private StartResult start(BattleMode mode, Kit kit, List<BattleTeam> teams, List<int[]> schedule, Player... starters) {
        BattleSession session = new BattleSession(mode, kit, teams, schedule);
        sessions.add(session);
        for (UUID id : session.allMembers()) {
            byPlayer.put(id, session);
        }

        for (Player p : starters) {
            if (p != null && p.isOnline()) p.playSound(p, Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
        }
        broadcastAll(session, SocialText.battle("<white>" + mode.label() + "</white> <gray>·</gray> <yellow>"
                + Text.escape(kit.displayName()) + "</yellow> <gray>· " + teams.size() + "팀</gray>"));
        for (BattleTeam team : teams) {
            String roster = team.members().stream().map(id -> Text.escape(team.nameOf(id)))
                    .collect(java.util.stream.Collectors.joining("<newline>"));
            Component assignment = SocialText.battle("<gray>내 팀 </gray>" + team.display()
                    + " <gray>· " + team.size() + "명 <white>[명단 보기]</white></gray>")
                    .hoverEvent(Text.mini("<white>" + roster + "</white>"));
            for (UUID id : team.members()) {
                Player member = Bukkit.getPlayer(id);
                if (member != null && member.isOnline()) member.sendMessage(assignment);
            }
        }
        if (mode == BattleMode.LEAGUE) {
            broadcastAll(session, SocialText.battle("<gray>총 </gray><white>" + schedule.size()
                    + "</white><gray>경기 풀리그가 시작됩니다. 자기 경기 차례에 아레나로 소환됩니다.</gray>"));
        }
        return StartResult.OK;
    }

    // ------------------------------------------------------------------
    // 틱 상태 머신
    // ------------------------------------------------------------------

    private void tick() {
        if (sessions.isEmpty() && challenges.isEmpty()) return;
        long now = System.currentTimeMillis();
        expireChallenges(now);
        for (BattleSession s : new ArrayList<>(sessions)) {
            try {
                switch (s.phase()) {
                    case PREPARING -> tickPreparing(s, now);
                    case COUNTDOWN -> tickCountdown(s, now);
                    case FIGHTING -> tickFighting(s, now);
                    case RESULT -> tickResult(s, now);
                    case FINISHED -> tickFinished(s, now);
                }
            } catch (Throwable t) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "[PartyBattle] 세션 진행 실패 — 정리합니다.", t);
                broadcastAll(s, SocialText.battle("<red>팀전 진행 중 오류가 발생해 중단되었습니다.</red>"));
                cleanup(s);
            }
        }
    }

    private void tickPreparing(BattleSession s, long now) {
        if (s.cell() == null) {
            Kit targetCellKit = (s.kit() != null && s.kit().isUnderwater() && s.kit().requiresIsolation())
                    ? s.kit() : cellKit;
            Cell cell = arena != null ? arena.acquireCell(targetCellKit) : null;
            if (cell == null) {
                s.bumpPrepareTicks();
                if (s.prepareTicks() == 1) {
                    broadcastAll(s, SocialText.battle("<yellow>격리 아레나를 준비하는 중입니다...</yellow>"));
                }
                // 최대 20초 대기 후 취소.
                if (s.prepareTicks() > 80) {
                    broadcastAll(s, SocialText.battle("<red>아레나를 확보하지 못해 팀전을 취소했습니다.</red>"));
                    cleanup(s);
                }
                return;
            }
            s.setCell(cell);
        }
        beginMatch(s, 0, now);
    }

    private void beginMatch(BattleSession s, int matchIndex, long now) {
        s.setMatchIndex(matchIndex);
        int[] pair = s.schedule().get(matchIndex);
        s.setCurrentMatch(pair);
        s.eliminated().clear();
        s.spectators().clear();
        s.resetMatchHits();
        s.setLastCountdownSecond(Integer.MIN_VALUE);

        BattleTeam ta = s.teams().get(pair[0]);
        BattleTeam tb = s.teams().get(pair[1]);
        List<Player> rosterA = onlineMembersOf(s, ta);
        List<Player> rosterB = onlineMembersOf(s, tb);

        // 부전승: 한쪽에 출전 인원이 없으면 그대로 승패만 기록하고 다음 경기로.
        if (rosterA.isEmpty() || rosterB.isEmpty()) {
            if (rosterA.isEmpty() && rosterB.isEmpty()) {
                broadcastAll(s, SocialText.battle(ta.display() + " <gray>vs</gray> " + tb.display()
                        + " <red>양 팀 모두 출전 인원이 없어 무승부 처리합니다.</red>"));
                resolveMatch(s, -1, now, "무출전");
            } else {
                BattleTeam empty = rosterA.isEmpty() ? ta : tb;
                BattleTeam winner = rosterA.isEmpty() ? tb : ta;
                broadcastAll(s, SocialText.battle(empty.display() + "<gray> 출전 인원 없음 — </gray>"
                        + winner.display() + " <green>부전승</green>"));
                resolveMatch(s, winner.index(), now, "부전승");
            }
            return;
        }

        // 텔레포트 이벤트 중에도 준비 상태로 보호한다.
        s.setPhase(BattleSession.Phase.COUNTDOWN);
        teleportTeamIn(s, ta, rosterA, 0);
        teleportTeamIn(s, tb, rosterB, 1);

        broadcastAll(s, SocialText.battle("<white>" + (matchIndex + 1) + "경기</white> <dark_gray>·</dark_gray> "
                + ta.display() + " <dark_gray>vs</dark_gray> " + tb.display()
                + " <gray>— </gray><yellow>" + Text.escape(s.kit().displayName()) + "</yellow> <gray>킷</gray>"));

        s.setPhase(BattleSession.Phase.COUNTDOWN);
        s.setDeadline(now + config.battleCountdownSeconds() * 1000L);
        if (config.battleCountdownSeconds() <= 0) {
            beginFighting(s);
        }
    }

    private void teleportTeamIn(BattleSession s, BattleTeam team, List<Player> roster, int side) {
        Cell cell = s.cell();
        if (cell == null) return;
        boolean sumo = isSumoKit(s.kit());
        int size = roster.size();
        for (int i = 0; i < size; i++) {
            Player p = roster.get(i);
            if (!p.isOnline()) continue;
            if (ffa != null && ffa.isSpectating(p)) ffa.exitSpectateOnLeave(p);
            // 팀전 준비 중에 열린 1v1 세션을 남긴 채 인벤토리를 비우면 한 명이 두 경기에 속한다.
            if (ffa != null && ffa.isInFight(p)) ffa.handleFightEscape(p);
            if (!p.isOnline() || p.isDead() || (ffa != null && ffa.isInFight(p))) {
                s.eliminate(p.getUniqueId());
                continue;
            }

            Location spawn = spawnPoint(cell, side, i, size, sumo);
            try {
                // 셀은 READY(빌드 완료)지만 청크는 동면 상태일 수 있으므로 스폰 청크를 먼저 확보한다.
                spawn.getWorld().getChunkAt(spawn.getBlockX() >> 4, spawn.getBlockZ() >> 4);
            } catch (Throwable ignored) {}

            p.closeInventory();
            Players.reset(p);
            p.setGameMode(GameMode.SURVIVAL);
            p.setFallDistance(0f);
            p.setFireTicks(0);
            p.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
            if (!p.teleport(spawn)) {
                s.eliminate(p.getUniqueId());
                p.sendMessage(SocialText.battle("<red>전장으로 이동하지 못해 이번 경기에서 제외되었습니다.</red>"));
                continue;
            }
            // 이전 1v1 관전/격리로 숨겨진 상태가 남아 있으면 같은 팀끼리 안 보인다.
            if (ffa != null) ffa.restoreVisibility(p);
            refreshSocial(p);
            p.setHealth(Players.maxHealth(p));
            applyKit(p, s.kit());
            Players.applyComboAttributes(p, s.kit());
            Players.applyUnderwaterEffects(p, s.kit());
            p.setInvulnerable(true);
        }
    }

    private static boolean isSumoKit(Kit kit) {
        return kit != null && kit.id().equalsIgnoreCase("SUMO");
    }

    private static boolean isBoxingKit(Kit kit) {
        return kit != null && kit.id().equalsIgnoreCase("BOXING");
    }

    private static boolean isComboKit(Kit kit) {
        return kit != null && kit.id().equalsIgnoreCase("COMBO");
    }

    private void applyKit(Player p, Kit kit) {
        if (kit == null) return;
        CustomKitData custom = null;
        try {
            if (data != null) {
                PlayerStats stats = data.get(p.getUniqueId());
                if (stats != null) custom = stats.getActiveCustomKit(kit.id());
            }
        } catch (Throwable ignored) {}
        if (custom != null) {
            custom.applyTo(p, kit);
        } else {
            kit.apply(p);
        }
    }

    private void tickCountdown(BattleSession s, long now) {
        long remain = s.deadline() - now;
        int second = (int) Math.ceil(Math.max(0, remain) / 1000.0);
        if (second > 0 && second != s.lastCountdownSecond()) {
            s.setLastCountdownSecond(second);
            for (Player p : currentPlayers(s)) {
                p.showTitle(Title.title(
                        Text.mini("<yellow><bold>" + second + "</bold></yellow>"),
                        Text.mini("<gray>곧 시작합니다</gray>"),
                        Title.Times.times(Duration.ZERO, Duration.ofMillis(700), Duration.ofMillis(200))));
                p.playSound(p, Sound.BLOCK_NOTE_BLOCK_HAT, 1f, second >= 3 ? 1.2f : 1.6f);
            }
        }
        if (remain <= 0) beginFighting(s);
    }

    private void beginFighting(BattleSession s) {
        int[] pair = s.currentMatch();
        if (pair != null && pair.length >= 2) {
            int aliveA = s.aliveCount(pair[0]);
            int aliveB = s.aliveCount(pair[1]);
            if (aliveA == 0 || aliveB == 0) {
                int winner = (aliveA == 0 && aliveB == 0) ? -1 : (aliveA == 0 ? pair[1] : pair[0]);
                resolveMatch(s, winner, System.currentTimeMillis(), "접속 종료");
                return;
            }
        }
        s.setPhase(BattleSession.Phase.FIGHTING);
        s.markMatchStart();
        for (Player p : currentPlayers(s)) {
            if (s.isEliminated(p.getUniqueId()) || p.isDead()) continue;
            p.setInvulnerable(false);
            Players.applyComboAttributes(p, s.kit());
            Players.applyUnderwaterEffects(p, s.kit());
            p.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
            p.showTitle(Title.title(
                    com.meteus.util.Messages.fightTitle(),
                    Component.empty(),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(300))));
            p.playSound(p, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1f);
        }
    }

    private static double sumoLimit(BattleSession s, Cell cell) {
        int maxTeam = 1;
        int[] pair = s.currentMatch();
        if (pair != null) {
            for (int ti : pair) {
                if (ti >= 0 && ti < s.teams().size()) {
                    maxTeam = Math.max(maxTeam, s.teams().get(ti).size());
                }
            }
        }
        return Math.min(cell.radius() * 0.5, Math.max(10.0, 8.0 + maxTeam * 1.2));
    }

    private static void renderSumoRing(Cell cell, double cx, double cz, double radius) {
        try {
            org.bukkit.World w = cell.world();
            if (w == null) return;
            double y = cell.floorY() + 1.15;
            int points = 36;
            for (int i = 0; i < points; i++) {
                double angle = (2.0 * Math.PI * i) / points;
                w.spawnParticle(org.bukkit.Particle.END_ROD,
                        cx + Math.cos(angle) * radius, y, cz + Math.sin(angle) * radius,
                        1, 0, 0, 0, 0);
            }
        } catch (Throwable ignored) {}
    }

    private void tickFighting(BattleSession s, long now) {
        Cell cell = s.cell();
        if (cell == null) {
            resolveMatch(s, -1, now, "아레나 없음");
            return;
        }
        boolean sumo = isSumoKit(s.kit());
        double centerX = cell.isUnderwater() ? cell.centerX() : (cell.centerX() + 0.5);
        double centerZ = cell.isUnderwater() ? cell.centerZ() : (cell.centerZ() + 0.5);
        double limit = sumo ? sumoLimit(s, cell) : cell.radius() + 6.0;
        if (sumo) {
            renderSumoRing(cell, centerX, centerZ, limit);
        }

        for (int teamIndex : s.currentMatch()) {
            for (UUID id : s.teams().get(teamIndex).members()) {
                if (s.isEliminated(id) || s.isWithdrawn(id)) continue;
                Player p = Bukkit.getPlayer(id);
                if (p == null || !p.isOnline()) {
                    eliminate(s, id, "접속 종료");
                    continue;
                }
                Location loc = p.getLocation();
                if (loc.getWorld() == null || !loc.getWorld().equals(cell.world())) {
                    eliminate(s, id, "아레나 이탈");
                    continue;
                }
                double dx = loc.getX() - centerX;
                double dz = loc.getZ() - centerZ;
                boolean droppedBelow = sumo ? loc.getY() < cell.floorY() - 0.5 : loc.getY() < cell.floorY() - 12;
                boolean outsideXZ = (!sumo && !cell.isCircle())
                        ? (Math.abs(dx) > limit || Math.abs(dz) > limit)
                        : ((dx * dx + dz * dz) > limit * limit);
                if (droppedBelow || outsideXZ) {
                    eliminate(s, id, sumo ? "링아웃" : "아레나 이탈");
                }
            }
        }

        int a = s.currentMatch()[0];
        int b = s.currentMatch()[1];
        int aliveA = s.aliveCount(a);
        int aliveB = s.aliveCount(b);
        if (aliveA == 0 || aliveB == 0) {
            int winner = (aliveA == 0 && aliveB == 0) ? -1 : (aliveA == 0 ? b : a);
            resolveMatch(s, winner, now, aliveA == 0 && aliveB == 0 ? "전멸" : null);
            return;
        }
        // 교착 방지: 제한 시간을 넘기면 잔존 인원이 많은 팀 승리.
        if (s.matchStartedAt() > 0 && now - s.matchStartedAt() > config.battleMatchTimeoutSeconds() * 1000L) {
            int winner = Integer.compare(aliveA, aliveB) == 0 ? -1 : (aliveA > aliveB ? a : b);
            resolveMatch(s, winner, now, "시간 초과");
        }
    }

    private void resolveMatch(BattleSession s, int winnerIndex, long now, String reason) {
        if (s.phase() == BattleSession.Phase.RESULT || s.phase() == BattleSession.Phase.FINISHED) return;
        int[] pair = s.currentMatch();
        if (pair == null) {
            cleanup(s);
            return;
        }
        BattleTeam ta = s.teams().get(pair[0]);
        BattleTeam tb = s.teams().get(pair[1]);
        if (winnerIndex >= 0) {
            BattleTeam winner = s.teams().get(winnerIndex);
            BattleTeam loser = winner == ta ? tb : ta;
            winner.recordWin();
            loser.recordLoss();
        }
        s.setLastWinner(winnerIndex);
        s.setPhase(BattleSession.Phase.RESULT);
        long waitSeconds = s.isLeague() ? config.leagueMatchGapSeconds() : config.battleResultSeconds();
        s.setDeadline(now + waitSeconds * 1000L);

        String title;
        if (winnerIndex < 0) {
            title = "<gray><bold>무승부</bold></gray> " + ta.display() + " <dark_gray>대</dark_gray> " + tb.display();
        } else {
            BattleTeam winner = s.teams().get(winnerIndex);
            BattleTeam loser = winner == ta ? tb : ta;
            title = "<gold><bold>승리</bold></gold> " + winner.display() + " <dark_gray>›</dark_gray> " + loser.display();
        }
        if (reason != null) title += " <dark_gray>(" + reason + ")</dark_gray>";
        broadcastAll(s, SocialText.battle(title));

        broadcastAll(s, SocialText.battle(s.isLeague() && s.hasMoreMatches()
                ? "<gray>" + waitSeconds + "초 뒤 다음 경기 · 대기 팀은 로비에서 기다려 주세요.</gray>"
                : "<gray>" + waitSeconds + "초 뒤 로비로 돌아갑니다.</gray>"));

        for (Player p : currentPlayers(s)) {
            if (!p.isDead()) {
                p.setInvulnerable(true);
                p.setFireTicks(0);
                p.setFallDistance(0f);
            }
            boolean won = winnerIndex >= 0 && Integer.valueOf(winnerIndex).equals(s.teamIndexOf(p.getUniqueId()));
            boolean draw = winnerIndex < 0;
            p.showTitle(Title.title(
                    draw ? Text.mini("<gray><bold>무승부</bold></gray>")
                            : won ? Text.mini("<green><bold>승리!</bold></green>")
                            : Text.mini("<red><bold>패배</bold></red>"),
                    Text.mini("<gray>" + (s.isLeague() ? (s.matchIndex() + 1) + "경기 종료" : "팀전 종료") + "</gray>"),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(1200), Duration.ofMillis(400))));
            p.playSound(p, won ? Sound.ENTITY_PLAYER_LEVELUP : Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
        }
    }

    private void tickResult(BattleSession s, long now) {
        if (s.isCleaningCell()) return;
        if (now < s.deadline()) return;
        sendEveryoneToLobby(s);
        if (s.isLeague() && s.hasMoreMatches()) {
            Cell cell = s.cell();
            if (cell != null && arena != null) {
                s.setCleaningCell(true);
                arena.cleanCellBetweenRounds(cell, () -> {
                    s.setCleaningCell(false);
                    if (!sessions.contains(s)) return;
                    beginMatch(s, s.matchIndex() + 1, System.currentTimeMillis());
                });
            } else {
                beginMatch(s, s.matchIndex() + 1, now);
            }
            return;
        }
        announceFinal(s, now);
        s.setPhase(BattleSession.Phase.FINISHED);
        // 로비로 돌아간 생존자는 즉시 팀전 상태를 해제해 사이드바·명령어 잠금을 없앤다.
        for (UUID id : s.allMembers()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline() && !p.isDead() && byPlayer.get(id) == s) {
                byPlayer.remove(id, s);
            }
        }
        s.setDeadline(now + config.battleResultSeconds() * 1000L);
    }

    private void announceFinal(BattleSession s, long now) {
        if (!s.isLeague()) return;
        broadcastAll(s, SocialText.battle("<white>리그전 종료</white>"));
        int[] wins = s.teams().stream().mapToInt(BattleTeam::wins).toArray();
        int[] losses = s.teams().stream().mapToInt(BattleTeam::losses).toArray();
        for (int index : LeagueSchedule.ranking(wins, losses)) {
            BattleTeam team = s.teams().get(index);
            broadcastAll(s, SocialText.battle(team.scoreLine()));
        }
        List<BattleTeam> champions = s.champions();
        String winners = champions.stream().map(BattleTeam::display).collect(java.util.stream.Collectors.joining(" <gray>·</gray> "));
        broadcastAll(s, SocialText.battle("<aqua>" + (champions.size() > 1 ? "공동 우승 " : "우승 ") + "</aqua>" + winners));
    }

    private void tickFinished(BattleSession s, long now) {
        if (now < s.deadline()) return;
        cleanup(s);
    }

    // ------------------------------------------------------------------
    // 탈락 / 피해 처리
    // ------------------------------------------------------------------

    private void eliminate(BattleSession s, UUID victimId, String reason) {
        eliminate(s, victimId, reason, null);
    }

    /** 탈락도 킬로그 형식: 죽은 사람 빨강, 잡은 사람(있으면) 초록. */
    private void eliminate(BattleSession s, UUID victimId, String reason, String killerName) {
        if (victimId == null) return;
        if (!s.eliminate(victimId)) return;
        String name = nameOf(s, victimId);
        broadcastAll(s, killerName != null
                ? com.meteus.util.Messages.killLog(name, killerName)
                : com.meteus.util.Messages.deathLog(name, reason == null ? "전투 불능" : reason));
        Player p = Bukkit.getPlayer(victimId);
        if (p == null || !p.isOnline()) return;
        s.spectators().add(victimId);
        p.setInvulnerable(true);
        p.setFireTicks(0);
        p.setFallDistance(0f);
        int matchIndex = s.matchIndex();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (s.matchIndex() == matchIndex) toSpectator(p, s);
        });
    }

    private void toSpectator(Player p, BattleSession s) {
        if (!p.isOnline() || p.isDead()) return;
        if (sessionOf(p) != s) return;
        if (!s.isEliminated(p.getUniqueId()) || s.phase() == BattleSession.Phase.FINISHED) return;
        Cell cell = s.cell();
        p.setGameMode(GameMode.SPECTATOR);
        p.setInvulnerable(true);
        if (cell != null) {
            Location spec = new Location(cell.world(), cell.centerX() + 0.5, cell.floorY() + 9, cell.centerZ() + 0.5);
            try {
                spec.getWorld().getChunkAt(spec.getBlockX() >> 4, spec.getBlockZ() >> 4);
            } catch (Throwable ignored) {}
            p.teleport(spec);
        }
        if (ffa != null) ffa.restoreVisibility(p);
        p.sendMessage(SocialText.battle("<gray>관전 모드로 전환되었습니다. 경기가 끝나면 자동으로 로비로 돌아갑니다.</gray>"));
    }

    /**
     * 팀전 피해 처리. {@code CombatListener} 가 "1v1 세션이 아니면 모든 피해 취소" 로
     * 빠지기 전에 호출되어 팀전 전용 규칙으로 대신 판정한다.
     *
     * @return true = 이 이벤트를 팀전이 처리했다(추가 처리 금지)
     */
    public boolean handleDamage(EntityDamageEvent event, Player victim, Player attacker) {
        BattleSession s = byPlayer.get(victim.getUniqueId());
        if (s == null) return false;

        if (s.phase() != BattleSession.Phase.FIGHTING || !s.isInCurrentMatch(victim.getUniqueId())
                || s.isWithdrawn(victim.getUniqueId()) || s.isEliminated(victim.getUniqueId())) {
            event.setCancelled(true);
            event.setDamage(0);
            return true;
        }
        if (attacker != null && !attacker.equals(victim)) {
            Integer teamAttacker = s.teamIndexOf(attacker.getUniqueId());
            Integer teamVictim = s.teamIndexOf(victim.getUniqueId());
            if (teamAttacker == null || !s.isInCurrentMatch(attacker.getUniqueId())
                    || s.isEliminated(attacker.getUniqueId()) || s.isWithdrawn(attacker.getUniqueId())
                    || teamAttacker.equals(teamVictim)) {
                event.setCancelled(true);
                event.setDamage(0);
                attacker.sendActionBar(Text.mini("<gray>현재 경기의 상대 팀만 공격할 수 있습니다.</gray>"));
                return true;
            }
        }
        if (isComboKit(s.kit())) {
            victim.setNoDamageTicks(0);
            if (attacker != null) {
                com.meteus.util.NmsUtil.setAttackCooldownFull(attacker);
            }
        }
        if (isBoxingKit(s.kit())) {
            event.setDamage(0.0);
            if (attacker != null && !attacker.equals(victim)) {
                Integer teamAttacker = s.teamIndexOf(attacker.getUniqueId());
                Integer teamVictim = s.teamIndexOf(victim.getUniqueId());
                if (teamAttacker != null && teamVictim != null && !teamAttacker.equals(teamVictim)) {
                    int myHits = s.recordHit(teamAttacker, attacker.getUniqueId());
                    int oppHits = s.hitsOfTeam(teamVictim);
                    int diff = myHits - oppHits;
                    String diffStr = diff > 0 ? ("<green>+" + diff + "</green>") : (diff < 0 ? ("<red>" + diff + "</red>") : "<gray>0</gray>");
                    attacker.sendActionBar(Text.mini("<yellow><bold>우리팀:</bold> <green>" + myHits + "</green></yellow> <gray>|</gray> <gold><bold>상대:</bold> <red>" + oppHits + "</red></gold> <gray>(" + diffStr + ")</gray> <dark_gray>[<aqua>목표: " + BOXING_HIT_LIMIT + "</aqua>]</dark_gray>"));
                    int oppDiff = oppHits - myHits;
                    String oppDiffStr = oppDiff > 0 ? ("<green>+" + oppDiff + "</green>") : (oppDiff < 0 ? ("<red>" + oppDiff + "</red>") : "<gray>0</gray>");
                    victim.sendActionBar(Text.mini("<yellow><bold>우리팀:</bold> <green>" + oppHits + "</green></yellow> <gray>|</gray> <gold><bold>상대:</bold> <red>" + myHits + "</red></gold> <gray>(" + oppDiffStr + ")</gray> <dark_gray>[<aqua>목표: " + BOXING_HIT_LIMIT + "</aqua>]</dark_gray>"));
                    if (myHits >= BOXING_HIT_LIMIT && s.phase() == BattleSession.Phase.FIGHTING) {
                        resolveMatch(s, teamAttacker, System.currentTimeMillis(), BOXING_HIT_LIMIT + "타 달성");
                    }
                }
            }
            return true;
        }
        // 불사(SUMO 등) 킷: 체력은 줄지 않고 링아웃으로만 승부. 이벤트는 살려 Paper 넉백이 한 번 나간다.
        // 데미지 0이 lastHurt로 남으면 매 타 수직 넉백이 다시 들어가 COMBO처럼 하늘로 뜬다.
        if (s.kit() != null && s.kit().isUndying()) {
            double incoming = event.getDamage();
            event.setDamage(0);
            Players.keepPaperHitIFrames(plugin, victim, incoming);
            return true;
        }
        if (event.getFinalDamage() >= victim.getHealth() && !Players.hasTotem(victim, event.getCause())) {
            event.setCancelled(true);
            event.setDamage(0);
            Player killer = attacker != null && !attacker.equals(victim) ? attacker : null;
            eliminate(s, victim.getUniqueId(), "전투 불능", killer != null ? killer.getName() : null);
            return true;
        }
        return true;
    }

    /** 실제 사망(낙사·/kill 등)이 발생한 경우의 안전망. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getPlayer();
        BattleSession s = byPlayer.get(p.getUniqueId());
        if (s == null) return;
        event.getDrops().clear();
        event.setDroppedExp(0);
        event.deathMessage(null);
        eliminate(s, p.getUniqueId(), "사망");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        BattleSession s = byPlayer.get(p.getUniqueId());
        if (s == null) return;
        // 사망 안전망은 eliminate → 관전으로 이어진다. 경기가 끝나기 전에 로비로 보내면
        // 그 관전 텔레포트가 같은 틱의 로비 이동에 덮여 탈락자가 경기 중에 로비에 선다.
        if (s.phase() != BattleSession.Phase.FINISHED) {
            Cell cell = s.cell();
            if (cell != null) {
                event.setRespawnLocation(new Location(cell.world(),
                        cell.centerX() + 0.5, cell.floorY() + 9, cell.centerZ() + 0.5));
            }
            int matchIndex = s.matchIndex();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (s.matchIndex() == matchIndex) toSpectator(p, s);
            });
            return;
        }
        Location target = lobby != null ? lobby.lobbySpawn() : null;
        if (target != null) {
            event.setRespawnLocation(target);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline() && lobby != null && byPlayer.get(p.getUniqueId()) == s) {
                    byPlayer.remove(p.getUniqueId(), s);
                    lobby.teleportToLobby(p);
                }
            });
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        challenges.remove(p.getUniqueId());
        challenges.entrySet().removeIf(e -> e.getValue().challengerLeader().equals(p.getUniqueId()));
        BattleSession s = byPlayer.remove(p.getUniqueId());
        if (s == null) return;
        s.withdraw(p.getUniqueId());
        if ((s.phase() == BattleSession.Phase.FIGHTING || s.phase() == BattleSession.Phase.COUNTDOWN)
                && s.isInCurrentMatch(p.getUniqueId())
                && !s.isEliminated(p.getUniqueId())) {
            eliminate(s, p.getUniqueId(), "접속 종료");
        }
    }

    /** 자발적 이탈(명령어). 현재 경기는 탈락 처리되고 이후 경기에서 제외된다. */
    public boolean withdraw(Player p) {
        BattleSession s = byPlayer.get(p.getUniqueId());
        if (s == null) return false;
        // 이탈한 뒤에도 byPlayer 매핑이 남으면 로비에서 피해/채팅 처리가 경기로 흘러간다.
        byPlayer.remove(p.getUniqueId(), s);
        s.withdraw(p.getUniqueId());
        if (s.isInCurrentMatch(p.getUniqueId()) && !s.isEliminated(p.getUniqueId())) {
            eliminate(s, p.getUniqueId(), "자발적 이탈");
        }
        restorePlayer(p);
        return true;
    }

    /** 로비 복귀 등으로 아레나를 벗어난 경우: 재텔레포트 없이 팀전 상태만 정리한다. */
    public void onWorldChange(Player p) {
        if (p == null) return;
        if (returningPlayers.contains(p.getUniqueId())) return;
        BattleSession s = byPlayer.remove(p.getUniqueId());
        if (s == null) return;
        s.withdraw(p.getUniqueId());
        if ((s.phase() == BattleSession.Phase.FIGHTING || s.phase() == BattleSession.Phase.COUNTDOWN)
                && s.isInCurrentMatch(p.getUniqueId())
                && !s.isEliminated(p.getUniqueId())) {
            eliminate(s, p.getUniqueId(), "전장 이탈");
        }
    }

    // ------------------------------------------------------------------
    // 정리 / 복귀
    // ------------------------------------------------------------------

    private void sendEveryoneToLobby(BattleSession s) {
        for (UUID id : s.allMembers()) {
            if (!returnsToLobby(s, id)) continue;
            if (byPlayer.get(id) != s) continue;
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) restorePlayer(p);
        }
    }

    /** 자발적 이탈은 이후 경기와 종료 정리가 다시 로비로 끌어오지 않는다. */
    public static boolean returnsToLobby(BattleSession s, UUID id) {
        return s != null && id != null && !s.isWithdrawn(id);
    }

    private void restorePlayer(Player p) {
        if (!p.isOnline() || p.isDead()) return;
        returningPlayers.add(p.getUniqueId());
        try {
            try {
                p.setGameMode(GameMode.ADVENTURE);
                p.setInvulnerable(false);
                p.setCollidable(true);
                p.setAllowFlight(false);
                p.setFlying(false);
                p.removePotionEffect(org.bukkit.potion.PotionEffectType.INVISIBILITY);
                p.setFireTicks(0);
                p.setFallDistance(0f);
            } catch (Throwable ignored) {}
            Players.reset(p);
            if (lobby != null && lobby.lobbySpawn() != null) {
                lobby.teleportToLobby(p);
            } else if (ffa != null) {
                ffa.returnToHub(p);
            }
            refreshSocial(p);
        } finally {
            returningPlayers.remove(p.getUniqueId());
        }
    }

    private void cleanup(BattleSession s) {
        sessions.remove(s);
        s.setPhase(BattleSession.Phase.FINISHED);
        for (UUID id : s.allMembers()) {
            // 이미 복귀했거나 새 경기에 들어간 플레이어는 이전 세션이 건드리지 않는다.
            if (!byPlayer.remove(id, s)) continue;
            if (!returnsToLobby(s, id)) continue;
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) restorePlayer(p);
        }
        Cell cell = s.cell();
        if (cell != null) {
            s.setCell(null);
            try {
                if (arena != null) arena.releaseCell(cell);
            } catch (Throwable t) {
                plugin.getLogger().warning("[PartyBattle] 셀 반납 실패: " + t.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------
    // 보조
    // ------------------------------------------------------------------

    private StartResult validateLeader(Player leader, Kit kit) {
        if (!config.battleEnabled()) return StartResult.DISABLED;
        if (leader == null || !leader.isOnline()) return StartResult.NOT_IN_PARTY;
        if (kit == null) return StartResult.KIT_NOT_FOUND;
        Party party = parties.partyOf(leader);
        if (party == null) return StartResult.NOT_IN_PARTY;
        if (!party.isLeader(leader.getUniqueId())) return StartResult.NOT_LEADER;
        if (isInBattle(leader)) return StartResult.ALREADY_IN_BATTLE;
        if (ffa != null && (ffa.isInFight(leader) || ffa.isSpectating(leader))) return StartResult.BUSY;
        if (isInCombat(leader)) return StartResult.BUSY;
        return StartResult.OK;
    }

    /** 출전 가능 인원: 접속 중 + 1v1 전투/관전 중 아님 + 전투 태그 아님 + 이미 팀전 중 아님. */
    private List<Player> eligibleMembers(Party party) {
        List<Player> out = new ArrayList<>();
        if (party == null) return out;
        for (Player p : party.onlineMembers()) {
            if (p.isDead()) continue;
            if (isInBattle(p)) continue;
            if (ffa != null && (ffa.isInFight(p) || ffa.isSpectating(p))) continue;
            if (isInCombat(p)) continue;
            out.add(p);
        }
        return out;
    }

    private List<Player> onlineMembersOf(BattleSession s, BattleTeam team) {
        List<Player> out = new ArrayList<>();
        for (UUID id : team.members()) {
            if (s.isWithdrawn(id)) continue;
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) out.add(p);
        }
        return out;
    }

    private List<Player> currentPlayers(BattleSession s) {
        List<Player> out = new ArrayList<>();
        int[] pair = s.currentMatch();
        if (pair == null) return out;
        for (int teamIndex : pair) {
            for (UUID id : s.teams().get(teamIndex).members()) {
                if (!returnsToLobby(s, id)) continue;
                Player p = Bukkit.getPlayer(id);
                if (p != null && p.isOnline()) out.add(p);
            }
        }
        return out;
    }

    /** 모든 참가자(대기 팀 포함)에게 안내. 리그 대기 팀도 결과 방송을 받는다. */
    private void broadcastAll(BattleSession s, Component message) {
        for (UUID id : s.allMembers()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) p.sendMessage(message);
        }
    }

    private String nameOf(BattleSession s, UUID uuid) {
        BattleTeam t = s.teamOf(uuid);
        String name = t != null ? t.nameOf(uuid) : null;
        if (name != null) return name;
        Player p = Bukkit.getPlayer(uuid);
        return p != null ? p.getName() : "알 수 없음";
    }

    /**
     * 팀 스폰 좌표. 셀 중심에서 양쪽으로 마주 보게 배치하고, 10명을 넘으면 뒷줄로 밀어낸다.
     * (셀 반경이 작아도 좌표가 플랫폼을 벗어나지 않도록 오프셋을 반경의 50%로 제한)
     */
    public static Location spawnPoint(Cell cell, int side, int slot, int teamSize) {
        return spawnPoint(cell, side, slot, teamSize, false);
    }

    public static Location spawnPoint(Cell cell, int side, int slot, int teamSize, boolean sumo) {
        boolean underwater = cell.isUnderwater();
        double cx = underwater ? cell.centerX() : (cell.centerX() + 0.5);
        double cz = underwater ? cell.centerZ() : (cell.centerZ() + 0.5);
        double y = underwater ? cell.spawn1().getY() : (cell.floorY() + 1.0);
        double offset = sumo ? Math.min(4.0, Math.max(2.0, cell.radius() * 0.25)) : Math.min(cell.radius() * 0.5, 16.0);
        int perRow = sumo ? 5 : 10;
        int row = slot / perRow;
        int col = slot % perRow;
        int inThisRow = Math.min(perRow, teamSize - row * perRow);
        double colStep = sumo ? 1.5 : 1.8;
        double rowStep = sumo ? 1.5 : 2.5;
        double x = cx + (col - (inThisRow - 1) / 2.0) * colStep;
        double z = side == 0 ? cz - offset - row * rowStep : cz + offset + row * rowStep;
        double maxDist = Math.max(2.0, cell.radius() - 2.0);
        double dx = x - cx;
        double dz = z - cz;
        double dist = Math.hypot(dx, dz);
        if (dist > maxDist) {
            double scale = maxDist / dist;
            x = cx + dx * scale;
            z = cz + dz * scale;
        }
        float yaw = side == 0 ? 0f : 180f;
        return new Location(cell.world(), x, y, z, yaw, 0f);
    }

    public Kit findKit(String kitId) {
        if (kits == null || kitId == null || kitId.isBlank()) return null;
        Kit direct = null;
        try {
            direct = kits.getKit(kitId);
        } catch (Throwable ignored) {}
        if (direct != null) return direct;
        for (Kit kit : kits.getKits()) {
            if (kit.id().equalsIgnoreCase(kitId)) return kit;
        }
        return null;
    }

    private void expireChallenges(long now) {
        if (challenges.isEmpty()) return;
        List<UUID> expired = new ArrayList<>();
        for (Map.Entry<UUID, Challenge> e : challenges.entrySet()) {
            if (e.getValue().expiresAt() <= now) expired.add(e.getKey());
        }
        for (UUID id : expired) {
            Challenge ch = challenges.remove(id);
            if (ch == null) continue;
            Player challenger = Bukkit.getPlayer(ch.challengerLeader());
            if (challenger != null) {
                challenger.sendMessage(SocialText.battle("<gray>파티 대항전 도전장이 만료되었습니다.</gray>"));
            }
        }
    }

    /** 테스트용: 로그인 없이 스케줄 계산만 확인할 때 사용. */
    public Set<String> debugTeamLabels(Player player) {
        BattleSession s = sessionOf(player);
        if (s == null) return Set.of();
        Set<String> out = new HashSet<>();
        for (BattleTeam t : s.teams()) out.add(t.debugId());
        return out;
    }
}
