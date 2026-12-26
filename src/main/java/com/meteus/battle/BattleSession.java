package com.meteus.battle;

import com.meteus.arena.Cell;
import com.meteus.kit.Kit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 파티 배틀 1회전(또는 1개 리그)의 상태.
 *
 * <p>단판(랜덤/대항전)도 "일정 1경기"로 표현해 리그전과 같은 상태 머신을 탄다:
 * {@code PREPARING → COUNTDOWN → FIGHTING → RESULT → (다음 경기 | FINISHED)}.</p>
 */
public final class BattleSession {

    public enum Phase {
        /** 아레나 셀을 확보하는 중. */
        PREPARING,
        /** 3·2·1 카운트다운. 이동/피해가 막혀 있다. */
        COUNTDOWN,
        /** 실제 전투. */
        FIGHTING,
        /** 결과 발표. 이 시간이 끝나면 다음 경기 또는 종료. */
        RESULT,
        /** 우승 발표 후 정리 대기. */
        FINISHED
    }

    private final UUID id = UUID.randomUUID();
    private final BattleMode mode;
    private final Kit kit;
    private final List<BattleTeam> teams;
    private final List<int[]> schedule;
    private final Map<UUID, Integer> teamOf = new HashMap<>();
    private final Set<UUID> eliminated = new LinkedHashSet<>();
    /** 이번 경기의 관전자(탈락자). 결과 발표 후 로비로 돌려보낸다. */
    private final Set<UUID> spectators = new HashSet<>();
    /** 자발적으로 배틀에서 빠진 인원. 이후 경기에 다시 소환하지 않는다. */
    private final Set<UUID> withdrawn = new HashSet<>();

    private volatile Phase phase = Phase.PREPARING;
    private volatile boolean cleaningCell;
    private Cell cell;
    private long deadline;
    private int matchIndex = -1;
    private int[] currentMatch;
    private int lastCountdownSecond = Integer.MIN_VALUE;
    private int prepareTicks;
    private int lastWinner = -1;
    private long matchStartedAt;
    private final int[] teamHits = new int[8];
    private final Map<UUID, Integer> playerHits = new HashMap<>();

    BattleSession(BattleMode mode, Kit kit, List<BattleTeam> teams, List<int[]> schedule) {
        this.mode = mode;
        this.kit = kit;
        this.teams = new ArrayList<>(teams);
        this.schedule = new ArrayList<>(schedule);
        for (BattleTeam t : this.teams) {
            for (UUID member : t.members()) {
                teamOf.put(member, t.index());
            }
        }
    }

    public UUID id() { return id; }
    public BattleMode mode() { return mode; }
    public Kit kit() { return kit; }
    public List<BattleTeam> teams() { return teams; }
    public List<int[]> schedule() { return schedule; }
    public Phase phase() { return phase; }
    public void setPhase(Phase phase) { this.phase = phase; }
    public boolean isCleaningCell() { return cleaningCell; }
    public void setCleaningCell(boolean cleaningCell) { this.cleaningCell = cleaningCell; }
    public Cell cell() { return cell; }
    public void setCell(Cell cell) { this.cell = cell; }
    public long deadline() { return deadline; }
    public void setDeadline(long deadline) { this.deadline = deadline; }
    public int matchIndex() { return matchIndex; }
    public void setMatchIndex(int index) { this.matchIndex = index; }
    public int[] currentMatch() { return currentMatch; }
    public void setCurrentMatch(int[] match) { this.currentMatch = match; }
    public Set<UUID> eliminated() { return eliminated; }
    public Set<UUID> spectators() { return spectators; }
    public int prepareTicks() { return prepareTicks; }
    public void bumpPrepareTicks() { prepareTicks++; }
    public int lastWinner() { return lastWinner; }
    public void setLastWinner(int teamIndex) { this.lastWinner = teamIndex; }
    public long matchStartedAt() { return matchStartedAt; }
    public void markMatchStart() { this.matchStartedAt = System.currentTimeMillis(); }
    public int lastCountdownSecond() { return lastCountdownSecond; }
    public void setLastCountdownSecond(int second) { this.lastCountdownSecond = second; }

    public boolean isLeague() { return mode == BattleMode.LEAGUE; }
    public boolean hasMoreMatches() { return matchIndex + 1 < schedule.size(); }
    public int totalMatches() { return schedule.size(); }

    /** 참가자 전체(탈락/오프라인 포함) UUID. */
    public Set<UUID> allMembers() {
        Set<UUID> out = new LinkedHashSet<>();
        for (BattleTeam t : teams) out.addAll(t.members());
        return out;
    }

    public BattleTeam teamOf(UUID uuid) {
        Integer idx = teamOf.get(uuid);
        return idx == null ? null : teams.get(idx);
    }

    public Integer teamIndexOf(UUID uuid) {
        return teamOf.get(uuid);
    }

    public boolean isParticipant(UUID uuid) {
        return teamOf.containsKey(uuid);
    }

    /** 이번 경기에 실제로 뛰는 팀인지(리그에서 대기 팀 제외). */
    public boolean isInCurrentMatch(UUID uuid) {
        if (currentMatch == null) return false;
        Integer idx = teamOf.get(uuid);
        if (idx == null) return false;
        return idx == currentMatch[0] || idx == currentMatch[1];
    }

    public boolean isEliminated(UUID uuid) {
        return eliminated.contains(uuid);
    }

    /** 배틀에서 자발적으로 이탈(이후 경기 소환 제외). */
    public boolean withdraw(UUID uuid) {
        return withdrawn.add(uuid);
    }

    public boolean isWithdrawn(UUID uuid) {
        return withdrawn.contains(uuid);
    }

    /** 이번 경기의 두 팀. [{@code currentMatch[0]}, {@code currentMatch[1]}]. */
    public List<BattleTeam> currentTeams() {
        if (currentMatch == null) return List.of();
        return List.of(teams.get(currentMatch[0]), teams.get(currentMatch[1]));
    }

    /** 이번 경기의 살아있는(온라인·미탈락·미이탈) 인원 수. */
    public int aliveCount(int teamIndex) {
        if (teamIndex < 0 || teamIndex >= teams.size()) return 0;
        int alive = 0;
        for (UUID member : teams.get(teamIndex).members()) {
            if (eliminated.contains(member) || withdrawn.contains(member)) continue;
            Player p = org.bukkit.Bukkit.getPlayer(member);
            if (p != null && p.isOnline()) alive++;
        }
        return alive;
    }

    public boolean eliminate(UUID uuid) {
        return eliminated.add(uuid);
    }

    public void resetMatchHits() {
        java.util.Arrays.fill(teamHits, 0);
        playerHits.clear();
    }

    public int recordHit(int teamIndex, UUID attackerId) {
        if (attackerId != null) playerHits.merge(attackerId, 1, Integer::sum);
        if (teamIndex >= 0 && teamIndex < teamHits.length) {
            return ++teamHits[teamIndex];
        }
        return 0;
    }

    public int hitsOfTeam(int teamIndex) {
        return teamIndex >= 0 && teamIndex < teamHits.length ? teamHits[teamIndex] : 0;
    }

    public int hitsOfPlayer(UUID uuid) {
        return playerHits.getOrDefault(uuid, 0);
    }

    /**
     * 리그 순위표 문자열. 승수 내림차순으로 정렬한다.
     * 경기가 하나도 없으면 빈 문자열.
     */
    public String standingsText() {
        int[] wins = new int[teams.size()];
        int[] losses = new int[teams.size()];
        for (int i = 0; i < teams.size(); i++) {
            wins[i] = teams.get(i).wins();
            losses[i] = teams.get(i).losses();
        }
        if (wins.length == 0) return "";
        int[] order = LeagueSchedule.ranking(wins, losses);
        StringBuilder sb = new StringBuilder();
        for (int rank = 0; rank < order.length; rank++) {
            BattleTeam t = teams.get(order[rank]);
            if (rank > 0) sb.append("<dark_gray> · </dark_gray>");
            sb.append(t.scoreLine());
        }
        return sb.toString();
    }

    /**
     * 1위 기록(최다 승 · 최소 패)을 가진 팀 전부.
     * 풀리그에서는 동률이 나올 수 있으므로 "공동 우승"을 표현할 수 있게 목록으로 돌려준다.
     */
    public List<BattleTeam> champions() {
        List<BattleTeam> out = new ArrayList<>();
        if (teams.isEmpty()) return out;
        int bestWins = Integer.MIN_VALUE;
        int bestLosses = Integer.MAX_VALUE;
        for (BattleTeam t : teams) {
            if (t.wins() > bestWins || (t.wins() == bestWins && t.losses() < bestLosses)) {
                bestWins = t.wins();
                bestLosses = t.losses();
            }
        }
        for (BattleTeam t : teams) {
            if (t.wins() == bestWins && t.losses() == bestLosses) out.add(t);
        }
        return out;
    }

    /** 우승 팀(동률이면 순위 규칙상 첫 번째). 공동 우승 표시는 {@link #champions()} 를 쓴다. */
    public BattleTeam champion() {
        List<BattleTeam> best = champions();
        return best.isEmpty() ? null : best.get(0);
    }
}
