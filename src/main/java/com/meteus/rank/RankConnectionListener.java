package com.meteus.rank;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * 랭크 로드/적용/해제 훅.
 *
 * <p>랭크는 입장 첫 화면(탭·네임태그·사이드바)에 바로 보여야 하므로 pre-login(비동기)에서 읽고,
 * 실제 권한/표시 반영은 입장 직후 메인 스레드에서 한 번 더 확정한다.
 * 퇴장 시에는 캐시만 비운다(기록은 DB 에 남아 다음 접속에서 그대로 복원).</p>
 */
public final class RankConnectionListener implements Listener {

    private final RankService ranks;

    public RankConnectionListener(RankService ranks) {
        this.ranks = ranks;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        com.meteus.util.PreLoginWait.await(ranks.loadAsync(event.getUniqueId()), null, "rank");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        ranks.refresh(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        ranks.unload(event.getPlayer().getUniqueId());
    }
}
