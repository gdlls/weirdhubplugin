package com.meteus.game;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Paper 전용 가시성 서비스.
 *
 * <p>숨김 사유를 <b>두 레이어</b>로 분리한다. 실제로는 "둘 중 하나라도 숨김이면 숨김"이므로
 * 격리(관전/1v1)가 끝났다고 해서 차단 숨김까지 풀리지 않고, 반대로 차단이 풀렸다고 해서
 * 격리 중인 상대가 보이지도 않는다.</p>
 *
 * <ul>
 *   <li><b>game</b>: {@link #isolate}/{@link #hide}/{@link #showAll} 등 경기 로직이 요청한 숨김.</li>
 *   <li><b>social</b>: 차단 관계로 인한 숨김(친구 서비스가 {@link #setSocialHidden} 으로 요청).</li>
 * </ul>
 *
 * <p>{@code hidePlayer/showPlayer}는 이미 목표 상태와 일치할 때도 스폰/디스폰 패킷 경로를 밟을 수
 * 있어 O(온라인) 뷰어마다 재적용되면 낭비다. 마지막으로 <b>실제 전송한</b> 상태를 {@code applied}
 * 에 캐시하고 동일 상태 재요청은 no-op으로 스킵한다.</p>
 */
public final class VisibilityService {

    private final Plugin plugin;
    /** 경기 로직(격리·관전)이 숨긴 엣지: viewerId → targetId. */
    private final Map<UUID, Set<UUID>> gameHidden = new ConcurrentHashMap<>();
    /** 차단(소셜)으로 숨긴 엣지: viewerId → targetId. */
    private final Map<UUID, Set<UUID>> socialHidden = new ConcurrentHashMap<>();
    /** 실제로 hidePlayer 를 호출해 둔 엣지(위 두 레이어의 합집합 결과). */
    private final Map<UUID, Set<UUID>> applied = new ConcurrentHashMap<>();
    /** 정적 무조건 거짓 조건자 (resetSocialHidden zero-allocation 위임용). */
    private static final java.util.function.BiPredicate<UUID, UUID> ALWAYS_FALSE = (v, t) -> false;

    public VisibilityService(Plugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------
    // 레이어 공통
    // ------------------------------------------------------------------

    private static boolean has(Map<UUID, Set<UUID>> map, UUID viewer, UUID target) {
        Set<UUID> s = map.get(viewer);
        return s != null && s.contains(target);
    }

    private static void put(Map<UUID, Set<UUID>> map, UUID viewer, UUID target) {
        map.computeIfAbsent(viewer, k -> ConcurrentHashMap.newKeySet()).add(target);
    }

    private static void drop(Map<UUID, Set<UUID>> map, UUID viewer, UUID target) {
        Set<UUID> s = map.get(viewer);
        if (s == null) return;
        s.remove(target);
        if (s.isEmpty()) map.remove(viewer, s);
    }

    private static void clear(Map<UUID, Set<UUID>> map, UUID uuid) {
        if (uuid == null) return;
        map.remove(uuid);
        for (Map.Entry<UUID, Set<UUID>> entry : map.entrySet()) {
            Set<UUID> targets = entry.getValue();
            if (targets != null && targets.remove(uuid) && targets.isEmpty()) {
                map.remove(entry.getKey(), targets);
            }
        }
    }

    /**
     * 두 레이어를 합쳐 실제 패킷 상태를 맞춘다.
     *
     * <p>뷰어가 오프라인이면 패킷을 보낼 수 없으므로 {@code applied} 를 건드리지 않고 넘긴다.
     * (다음 재조정/재접속 때 다시 계산된다.)</p>
     */
    private void sync(Player viewer, Player target) {
        if (viewer == null || target == null) return;
        UUID viewerId = viewer.getUniqueId();
        UUID targetId = target.getUniqueId();
        if (viewerId == null || targetId == null || viewerId.equals(targetId)) return;
        if (!viewer.isOnline()) return;

        boolean want = has(gameHidden, viewerId, targetId) || has(socialHidden, viewerId, targetId);
        if (want == has(applied, viewerId, targetId)) return;
        if (want) put(applied, viewerId, targetId);
        else drop(applied, viewerId, targetId);
        try {
            if (want) viewer.hidePlayer(plugin, target);
            else viewer.showPlayer(plugin, target);
        } catch (Throwable ignored) {
            // 패킷 실패 시 캐시를 되돌려 다음 재조정에서 다시 시도한다.
            if (want) drop(applied, viewerId, targetId);
            else put(applied, viewerId, targetId);
        }
    }

    // ------------------------------------------------------------------
    // game 레이어 (경기 로직)
    // ------------------------------------------------------------------

    public void hide(Player viewer, Player target) {
        if (viewer == null || target == null) return;
        if (!viewer.equals(target)) put(gameHidden, viewer.getUniqueId(), target.getUniqueId());
        sync(viewer, target);
    }

    public void show(Player viewer, Player target) {
        if (viewer == null || target == null) return;
        drop(gameHidden, viewer.getUniqueId(), target.getUniqueId());
        sync(viewer, target);
    }

    public void isolate(Player fighter, Player opponent) {
        if (fighter == null || !fighter.isOnline()) return;
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(fighter)) continue;
            if (other.equals(opponent)) show(fighter, other);
            else hide(fighter, other);
        }
    }

    public void showAll(Player viewer) {
        if (viewer == null || !viewer.isOnline()) return;
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.equals(viewer)) show(viewer, other);
        }
    }

    /** 특정 타겟을 모든 온라인 뷰어에게 다시 보이게 한다(관전 종료/전투 참가 시). */
    public void revealToAll(Player target) {
        if (target == null || !target.isOnline()) return;
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(target)) show(viewer, target);
        }
    }

    public boolean isGameHidden(UUID viewer, UUID target) {
        return has(gameHidden, viewer, target);
    }

    // ------------------------------------------------------------------
    // social 레이어 (차단)
    // ------------------------------------------------------------------

    /** 차단 관계 숨김을 켜고/끈다. 실제 패킷은 두 레이어를 합쳐서 결정된다. */
    public void setSocialHidden(Player viewer, Player target, boolean hidden) {
        if (viewer == null || target == null) return;
        UUID v = viewer.getUniqueId();
        UUID t = target.getUniqueId();
        if (v == null || t == null || v.equals(t)) return;
        if (hidden) put(socialHidden, v, t);
        else drop(socialHidden, v, t);
        sync(viewer, target);
    }

    /** 차단 숨김 엣지 전체를 지운다(퇴장/전체 재계산 전 초기화용). */
    public void clearSocial() {
        socialHidden.clear();
    }

    /** 차단(소셜) 레이어에 의해 현재 숨겨진 엣지가 1개라도 존재하는지 여부. */
    public boolean hasSocialHidden() {
        return !socialHidden.isEmpty();
    }

    /**
     * 활성 차단이 모두 해제되었을 때, 기존 socialHidden 에 등록된 모든 플레이어의 가시성을
     * gameHidden 레이어를 준수하여 다시 계산하고 맵을 비운다.
     */
    public void resetSocialHidden() {
        if (socialHidden.isEmpty()) return;
        cleanupStaleSocialHidden(ALWAYS_FALSE);
        socialHidden.clear();
    }

    /**
     * socialHidden 에 남아 있으나 더 이상 차단 관계가 아닌 잔여 엣지를 정리한다.
     * 잔여 엣지 제거 시 gameHidden(격리·관전) 상태를 반드시 확인하여, 경기 격리 중인 상대가
     * 차단 해제로 인해 노출되는 결함을 방지한다.
     */
    public void cleanupStaleSocialHidden(java.util.function.BiPredicate<UUID, UUID> stillBlocked) {
        if (socialHidden.isEmpty()) return;
        for (var it = socialHidden.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            UUID viewerId = entry.getKey();
            Player viewer = Bukkit.getPlayer(viewerId);
            Set<UUID> targets = entry.getValue();
            if (targets == null || targets.isEmpty()) {
                it.remove();
                continue;
            }
            for (var tit = targets.iterator(); tit.hasNext(); ) {
                UUID targetId = tit.next();
                if (!stillBlocked.test(viewerId, targetId)) {
                    tit.remove(); // socialHidden 에서 먼저 제거하여 sync 시점의 의도 상태 반영
                    if (viewer != null && viewer.isOnline()) {
                        Player target = Bukkit.getPlayer(targetId);
                        if (target != null && target.isOnline()) {
                            sync(viewer, target);
                        } else if (!has(gameHidden, viewerId, targetId)) {
                            drop(applied, viewerId, targetId);
                        }
                    } else if (!has(gameHidden, viewerId, targetId)) {
                        drop(applied, viewerId, targetId);
                    }
                }
            }
            if (targets.isEmpty()) it.remove();
        }
    }

    // ------------------------------------------------------------------
    // 퇴장 정리
    // ------------------------------------------------------------------

    /**
     * 퇴장한 플레이어 관련 엣지를 <b>모든 레이어에서 양방향으로</b> 정리한다.
     *
     * <p>{@link #releasePlayer} 는 "보는 쪽" 기록만 지우는데, 관전/격리로 hide() 된 플레이어가
     * 퇴장하면 다른 모든 온라인 뷰어의 집합에 그 UUID 가 영원히 남는다(재접속하지 않으면
     * 청소 계기가 없다). 장기 운영 시 이 맵이 계속 커지므로 퇴장 시점에 확실히 지운다.</p>
     *
     * <p>캐시만 지우고 Bukkit 쪽 숨김을 남기면 재접속한 플레이어가 아무에게도 안 보이게 되므로,
     * 아직 온라인인 뷰어에게는 showPlayer 까지 함께 호출해 두 상태를 일치시킨다.</p>
     */
    public void releasePlayer(Player leaving) {
        if (leaving == null) return;
        UUID id = leaving.getUniqueId();
        clear(gameHidden, id);
        clear(socialHidden, id);
        clear(applied, id);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.equals(leaving)) continue;
            try {
                viewer.showPlayer(plugin, leaving);
            } catch (Throwable ignored) {}
        }
    }

    /**
     * 이 UUID 가 <b>보는 쪽</b>으로 가진 엣지만 지운다(재접속한 Player 객체는 모두 보이는 상태로 시작).
     *
     * <p>다른 뷰어 → 이 UUID 방향의 숨김 기록은 지우면 안 된다. Bukkit은 그 숨김을 뷰어 쪽에
     * 계속 보관하므로(대상이 재접속해도 유지), 캐시만 지우면 재접속 후 show()가 "이미 보임"으로
     * 스킵되어 예: 관전 중 퇴장한 플레이어가 재접속 후 모두에게 영구히 안 보이는 문제가 생긴다.</p>
     */
    public void clearPlayer(UUID uuid) {
        if (uuid == null) return;
        gameHidden.remove(uuid);
        socialHidden.remove(uuid);
        applied.remove(uuid);
    }

    public void clearViewer(UUID viewer) {
        clearPlayer(viewer);
    }
}
