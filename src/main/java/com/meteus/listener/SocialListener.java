package com.meteus.listener;

import com.meteus.social.PartyService;
import com.meteus.social.SocialServices;
import com.meteus.util.Text;
import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.audience.Audience;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.projectiles.ProjectileSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 친구/파티 공용 리스너.
 *
 * <ol>
 *   <li><b>채팅 라우팅</b>: 친구/파티 채널이 선택된 상태면 해당 채널로만 전달하고
 *       전체 채팅은 바닐라에 그대로 맡긴다(다른 포맷터와 충돌하지 않음).</li>
 *   <li><b>차단 필터</b>: 나를 차단한 플레이어의 채팅은 나에게만 보이지 않게 시청자 목록에서 뺀다.</li>
 *   <li><b>아군 피해 차단</b>: 같은 파티(또는 배틀에서 같은 팀)인 상대에게는 피해가 들어가지 않는다.
 *       근접·투사체 모두 {@link EntityDamageByEntityEvent} 하나로 처리된다.</li>
 *   <li><b>접속/종료 정리</b>: 친구 데이터 캐시 로드·해제, 파티장 자동 승계.</li>
 * </ol>
 */
public final class SocialListener implements Listener {

    private final SocialServices services;

    public SocialListener(SocialServices services) {
        this.services = services;
    }

    // ------------------------------------------------------------------
    // 채팅
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        String message = Text.plain(event.message());
        if (message == null || message.isBlank()) return;
        // 친구/파티 채널이면 여기서 소비되고, 전체 채널이면 false 를 돌려 바닐라가 처리한다.
        if (services.chat().send(player, message)) {
            event.setCancelled(true);
            return;
        }
        hideFromBlockingViewers(event, player);
    }

    /**
     * 전체 채널: 이 발신자를 차단한 시청자에게서만 메시지를 숨긴다.
     * 차단한 쪽에게만 안 보이고 발신자는 그대로 모두에게 보이므로, 차단 사실이 드러나지 않는다.
     */
    private void hideFromBlockingViewers(AsyncChatEvent event, Player sender) {
        Set<Audience> viewers = event.viewers();
        if (viewers.isEmpty()) return;
        UUID senderId = sender.getUniqueId();
        try {
            viewers.removeIf(audience -> audience instanceof Player viewer
                    && services.friends().hasBlocked(viewer.getUniqueId(), senderId));
        } catch (UnsupportedOperationException ignored) {
            // 다른 플러그인이 시청자 목록을 고정한 렌더러를 쓰면 여기서는 필터링할 수 없다.
        }
    }

    /**
     * 탭 완성에서 차단 상대의 이름을 지운다.
     *
     * <p>{@code /msg <탭>}, {@code /duel <탭>} 같은 제안은 바닐라가 만들기 때문에 명령어 쪽에서
     * 막을 수 없다. 완성 목록을 후처리해서, 지금 숨겨진 상대의 이름이 뜨지 않게 한다
     * (이름을 알려 주면 "없는 사람"이 아니게 된다).</p>
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onTabComplete(AsyncTabCompleteEvent event) {
        if (!event.isCommand()) return;
        if (!(event.getSender() instanceof Player viewer)) return;
        if (viewer.isOp() || viewer.hasPermission("meteus.admin")) return;
        List<String> provided = event.getCompletions();
        if (provided.isEmpty()) return;

        UUID me = viewer.getUniqueId();
        List<String> kept = new ArrayList<>(provided.size());
        boolean removed = false;
        for (String token : provided) {
            Player target = PartyService.onlineIgnoreCase(token);
            if (target == null || target.equals(viewer)) {
                kept.add(token);
                continue;
            }
            UUID t = target.getUniqueId();
            boolean hidden = services.friends().hasBlocked(me, t) || services.friends().hasBlocked(t, me);
            if (hidden) removed = true;
            else kept.add(token);
        }
        if (removed) event.setCompletions(kept);
    }

    // ------------------------------------------------------------------
    // 아군 피해 차단
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFriendlyFire(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        Player attacker = attackerOf(event);
        if (attacker == null || attacker.equals(victim)) return;

        // 배틀 중이라면 "같은 팀" 만 보호한다. 같은 파티라도 팀이 갈리면 정상적으로 때릴 수 있어야 한다.
        if (services.battle() != null && services.battle().isInBattle(victim)) {
            if (services.battle().areSameTeam(attacker, victim)) {
                event.setCancelled(true);
                attacker.sendActionBar(Text.mini("<red>같은 팀은 공격할 수 없습니다.</red>"));
            }
            return;
        }
        if (services.parties().areTogether(attacker.getUniqueId(), victim.getUniqueId())) {
            event.setCancelled(true);
            attacker.sendActionBar(Text.mini("<red>파티원은 공격할 수 없습니다.</red>"));
        }
    }

    private static Player attackerOf(EntityDamageEvent event) {
        return com.meteus.util.Players.attackerOf(event);
    }

    // ------------------------------------------------------------------
    // 접속 / 종료
    // ------------------------------------------------------------------

    /**
     * 친구/차단 관계는 비동기 pre-login 스레드에서 미리 읽는다.
     * 예전에는 {@link PlayerJoinEvent}(메인 스레드)에서 {@code load} 를 호출해 접속마다
     * DB 쿼리 4개를 메인 스레드에서 기다렸다 — DB 가 느리면 접속/틱이 그대로 멈췄다.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        try {
            services.friends().load(event.getUniqueId(), event.getName());
        } catch (Throwable t) {
            // 여기서 실패해도 로그인 자체는 막지 않는다. 입장 시 비동기로 한 번 더 시도한다.
            services.plugin().getLogger().log(java.util.logging.Level.WARNING,
                    "[Social] 친구 데이터 프리로드 실패: " + event.getName(), t);
        }
    }

    /**
     * pre-login 에서 읽은 친구 캐시는 실제 입장이 거부되면 정리한다.
     * 정리하지 않으면 접속 거부를 반복해 오프라인 UUID 캐시를 무한히 쌓을 수 있다.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onValidateLogin(io.papermc.paper.event.connection.PlayerConnectionValidateLoginEvent event) {
        if (event.isAllowed()) return;
        UUID id = ConnectionListener.profileId(event.getConnection());
        if (id == null) return;
        // 같은 UUID 의 기존 세션이 아직 온라인이면 그 캐시를 지우면 안 된다.
        Player online = Bukkit.getPlayer(id);
        if (online != null && online.isOnline()) return;
        services.friends().unload(id);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (services.friends().isLoaded(id)) {
            // 차단 관계면 입장 직후 서로 안 보이게 한다(파티/경기 예외는 서비스가 판단).
            services.visibility().onJoin(player);
            return;
        }
        // 플러그인 리로드처럼 pre-login 을 거치지 않은 입장 경로. 메인 스레드를 막지 않도록
        // 비동기로 읽고, 완료된 뒤에 차단 가시성을 적용한다.
        String name = player.getName();
        Bukkit.getScheduler().runTaskAsynchronously(services.plugin(), () -> {
            try {
                services.friends().load(id, name);
            } catch (Throwable t) {
                services.plugin().getLogger().log(java.util.logging.Level.WARNING,
                        "[Social] 친구 데이터 로드 실패: " + name, t);
            }
            Bukkit.getScheduler().runTask(services.plugin(), () -> {
                if (player.isOnline()) services.visibility().onJoin(player);
            });
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        // 파티장이 나가면 자동 승계되므로, 승계 방송이 끝난 뒤에 친구 캐시를 비운다.
        services.parties().onQuit(player);
        services.chat().clear(player.getUniqueId());
        services.friends().unload(player.getUniqueId());
    }
}
