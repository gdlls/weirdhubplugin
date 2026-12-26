package com.meteus.rank;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * 전체 채팅 접두사 — {@code ADMIN 이름: 내용}.
 *
 * <p>MONITOR 에서 렌더러를 마지막으로 지정해 다른 채팅 포맷터(친구/파티 채널 라우팅,
 * 차단 필터)의 판단을 방해하지 않는다. 친구/파티 채널 채팅은
 * {@link com.meteus.social.SocialChatService} 가 자체 포맷으로 보내므로 여기서는
 * 전체 채널만 다룬다.</p>
 */
public final class RankChatListener implements Listener {

    private final RankService ranks;

    public RankChatListener(RankService ranks) {
        this.ranks = ranks;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (ranks == null || !ranks.config().chatPrefix()) return;
        Rank rank = ranks.rankOf(event.getPlayer().getUniqueId());
        NamedTextColor nameColor = rank.isDefault() ? NamedTextColor.GRAY : NamedTextColor.WHITE;
        Component tag = rank.tag();
        event.renderer((source, sourceDisplayName, message, viewer) ->
                tag.append(Component.text(source.getName(), nameColor))
                        .append(Component.text(": ", NamedTextColor.WHITE))
                        .append(message.colorIfAbsent(NamedTextColor.WHITE)));
    }
}
