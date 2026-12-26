package com.meteus.social;

import com.meteus.battle.PartyBattleService;
import com.meteus.game.VisibilityService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * 차단 관계에 따른 <b>게임 내 가시성</b>을 관리한다.
 *
 * <p>규칙: 한쪽이라도 차단한 사이면 <b>서로 보이지 않는다</b>(양방향). 차단당한 사람도 나를 볼 수 없고
 * 탭 목록에서도 빠지므로, 서로에게 "없는 사람"처럼 동작한다. 채팅·귓속말·요청/초대는 각각의 경로에서
 * 따로 처리하고, 여기서는 <b>보이는가</b>만 담당한다.</p>
 *
 * <p>예외(같은 게임 맥락)는 {@code forcedVisible} 로 주입한다. 같은 파티·같은 배틀 팀·같은 경기처럼
 * 서로를 봐야만 진행이 되는 상황에서는 숨기지 않는다. 어떤 이유로든 상태가 바뀌면
 * {@link #refreshAll()} 로 다시 계산하면 되고, 플러그인이 1초 주기로 재조정한다(자가 복구).</p>
 */
public final class SocialVisibility {

    private final Plugin plugin;
    private final FriendService friends;
    private final PartyService parties;
    private final PartyBattleService battle;
    private final VisibilityService visibility;

    /** 같은 파티·같은 팀 외에 "봐야만 하는" 맥락(경기/듀얼 등)을 플러그인이 덧붙인다. */
    private BiPredicate<Player, Player> extraExempt = (a, b) -> false;

    public SocialVisibility(Plugin plugin, FriendService friends, PartyService parties,
                            PartyBattleService battle, VisibilityService visibility) {
        this.plugin = plugin;
        this.friends = friends;
        this.parties = parties;
        this.battle = battle;
        this.visibility = visibility;
    }

    /** 같은 파티·같은 팀에 더해 "억지로 보여야 하는" 맥락을 주입한다(같은 경기 등). */
    public void setExtraExempt(BiPredicate<Player, Player> predicate) {
        this.extraExempt = predicate == null ? (a, b) -> false : predicate;
    }

    // ------------------------------------------------------------------
    // 판정
    // ------------------------------------------------------------------

    /** 서로를 봐야만 게임이 진행되는 관계인가(파티·팀·경기). */
    public boolean exempt(Player a, Player b) {
        if (a == null || b == null) return false;
        if (parties.areTogether(a.getUniqueId(), b.getUniqueId())) return true;
        if (battle != null && battle.areSameTeam(a, b)) return true;
        return extraExempt.test(a, b);
    }

    /**
     * viewer 화면에서 target 을 숨겨야 하는가.
     *
     * <p>차단은 양방향이므로 <b>어느 쪽이 차단했든</b> 숨긴다. 단 같은 게임 맥락이면 보여 준다.</p>
     */
    public boolean shouldHide(Player viewer, Player target) {
        if (viewer == null || target == null) return false;
        if (viewer.equals(target)) return false;
        UUID v = viewer.getUniqueId();
        UUID t = target.getUniqueId();
        return hideFor(friends.hasBlocked(v, t), friends.hasBlocked(t, v), exempt(viewer, target));
    }

    /**
     * 숨김 규칙(순수 함수).
     *
     * <p>{@code blockedByViewer} 는 "내가 상대를 차단", {@code blockedByTarget} 은 "상대가 나를 차단".
     * 둘 중 하나만 참이어도 숨긴다 — 차단당한 사람도 나를 못 보게 해서 "서로 없는 사람"이 되게 한다.</p>
     */
    public static boolean hideFor(boolean blockedByViewer, boolean blockedByTarget, boolean exempt) {
        return decide(blockedByViewer || blockedByTarget, exempt);
    }

    /** 테스트 가능한 순수 판정: 차단 관계이고 게임 예외가 없을 때만 숨긴다. */
    public static boolean decide(boolean blockedEither, boolean exempt) {
        return blockedEither && !exempt;
    }

    // ------------------------------------------------------------------
    // 적용
    // ------------------------------------------------------------------

    /** viewer↔target 양방향을 다시 계산한다. */
    public void refresh(Player a, Player b) {
        if (a == null || b == null || a.equals(b)) return;
        apply(a, b);
        apply(b, a);
    }

    /** p 와 모든 온라인 플레이어의 관계를 양방향으로 다시 계산한다(접속/차단/파티 변경 시). */
    public void refresh(Player p) {
        if (p == null || !p.isOnline()) return;
        // O(1) early exit: 서버에 차단 관계가 전무하고 소셜 숨김도 없으면 다른 플레이어를 검사할 필요가 없다.
        if (!friends.hasActiveBlocks() && !visibility.hasSocialHidden()) return;
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.equals(p)) refresh(p, other);
        }
    }

    /** 전체 재조정(주기 작업). 차단 표가 바뀌었을 수 있는 모든 경로를 복구한다. */
    public void refreshAll() {
        // 1. O(1) Early-Exit: 활성 차단이 없고 소셜 숨김 엣지도 없으면 즉시 반환 (0 CPU, 0 Allocation)
        if (!friends.hasActiveBlocks() && !visibility.hasSocialHidden()) {
            return;
        }

        // 2. 차단이 모두 풀렸는데 소셜 숨김 엣지만 남아 있는 경우: 일괄 복구 후 반환
        if (!friends.hasActiveBlocks()) {
            visibility.resetSocialHidden();
            return;
        }

        // 3. 희소 순회 (Sparse Traversal):
        //    어느 누구도 차단하지 않은 무관한 99%의 플레이어 쌍은 건너뛰고,
        //    실제 차단 목록을 가진 플레이어 및 그 대상만 양방향 갱신 (O(K) where K << N^2)
        Set<UUID> blockers = friends.activeBlockers();
        for (UUID blockerId : blockers) {
            Player blocker = Bukkit.getPlayer(blockerId);
            if (blocker == null || !blocker.isOnline()) continue;
            Set<UUID> blockedTargets = friends.blockedUuidsOf(blockerId);
            if (blockedTargets.isEmpty()) continue;
            for (UUID targetId : blockedTargets) {
                Player target = Bukkit.getPlayer(targetId);
                if (target == null || !target.isOnline()) continue;
                apply(blocker, target);
                apply(target, blocker);
            }
        }

        // 4. 차단이 해제되었거나 게임 예외(파티/팀/같은 경기)가 발생해 더 이상 숨김이 아닌 잔여 엣지 정리
        if (visibility.hasSocialHidden()) {
            visibility.cleanupStaleSocialHidden((vId, tId) -> {
                Player v = Bukkit.getPlayer(vId);
                Player t = Bukkit.getPlayer(tId);
                if (v == null || !v.isOnline() || t == null || !t.isOnline()) return false;
                if (exempt(v, t)) return false;
                return friends.hasBlocked(vId, tId) || friends.hasBlocked(tId, vId);
            });
        }
    }

    private void apply(Player viewer, Player target) {
        visibility.setSocialHidden(viewer, target, shouldHide(viewer, target));
    }

    /**
     * 접속 직후 호출. hidePlayer 는 입장 패킷이 끝난 뒤에 적용해야 확실하므로 다음 틱으로 미룬다.
     */
    public void onJoin(Player joined) {
        if (joined == null || plugin == null || !plugin.isEnabled()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (joined.isOnline()) refresh(joined);
        });
    }
}
