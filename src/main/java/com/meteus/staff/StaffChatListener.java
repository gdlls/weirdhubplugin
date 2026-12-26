package com.meteus.staff;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

/**
 * 채팅 금지 집행.
 *
 * <p>{@link EventPriority#LOWEST} 에서 가장 먼저 취소하므로, 뒤에 도는
 * 친구/파티 채널 라우팅({@link com.meteus.listener.SocialListener})과
 * 채팅 포맷터는 이 메시지를 처리하지 않는다(채널 채팅도 함께 차단된다).</p>
 */
public final class StaffChatListener implements Listener {

    private final Plugin plugin;
    private final MuteService mutes;

    public StaffChatListener(Plugin plugin, MuteService mutes) {
        this.plugin = plugin;
        this.mutes = mutes;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        if (player == null || mutes == null) return;
        if (!mutes.isMuted(player.getUniqueId())) return;
        event.setCancelled(true);
        // 이벤트는 비동기 스레드다 — 스케줄러/사운드 접근은 메인 스레드로 넘긴다.
        if (Bukkit.isPrimaryThread()) {
            if (player.isOnline()) mutes.notifyMuted(player);
            return;
        }
        if (plugin == null || !plugin.isEnabled()) return;
        try {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) mutes.notifyMuted(player);
            });
        } catch (org.bukkit.plugin.IllegalPluginAccessException | IllegalStateException ignored) {}
    }
}
