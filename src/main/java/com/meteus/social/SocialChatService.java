package com.meteus.social;

import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 채팅 채널 라우팅: 전체 / 친구 / 파티.
 *
 * <p>채널은 플레이어별 상태이며, 채널이 GLOBAL 이면 아무것도 하지 않고 바닐라 채팅 파이프라인에
 * 그대로 맡긴다(= 기존 서버 채팅 포맷 유지). FRIEND/PARTY 일 때만 이벤트를 가로채
 * 접속 중인 친구/파티원에게만 전달한다.</p>
 */
public final class SocialChatService {

    public enum Channel { GLOBAL, FRIEND, PARTY }

    private final Map<UUID, Channel> selected = new ConcurrentHashMap<>();
    private final FriendService friends;
    private final PartyService parties;

    public SocialChatService(FriendService friends, PartyService parties) {
        this.friends = friends;
        this.parties = parties;
    }

    public Channel channelOf(Player player) {
        if (player == null) return Channel.GLOBAL;
        return selected.getOrDefault(player.getUniqueId(), Channel.GLOBAL);
    }

    public Channel set(Player player, Channel channel) {
        if (player == null) return Channel.GLOBAL;
        if (channel == null || channel == Channel.GLOBAL) {
            selected.remove(player.getUniqueId());
            return Channel.GLOBAL;
        }
        selected.put(player.getUniqueId(), channel);
        return channel;
    }

    /** 같은 채널을 다시 요청하면 전체 채널로 되돌린다(토글). */
    public Channel toggle(Player player, Channel channel) {
        Channel current = channelOf(player);
        Channel next = current == channel ? Channel.GLOBAL : channel;
        return set(player, next);
    }

    public void clear(UUID uuid) {
        if (uuid != null) selected.remove(uuid);
    }

    /**
     * 채널 메시지를 실제로 전달한다. 반환값은 "처리됨" 여부.
     * 청크/엔티티 API 를 건드리지 않고 플레이어 목록 조회 + 메시지 전송만 하므로
     * 비동기 채팅 스레드에서 호출해도 안전하다.
     */
    public boolean send(Player sender, String message) {
        if (sender == null) return false;
        Channel channel = channelOf(sender);
        if (channel == Channel.GLOBAL) return false;

        String body = Text.sanitizeChat(message);
        if (body.isEmpty()) return true;

        boolean defaultRank = true;
        com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
        if (wp != null && wp.rankService() != null) {
            defaultRank = wp.rankService().rankOf(sender.getUniqueId()).isDefault();
        }

        if (channel == Channel.FRIEND) {
            var recipients = friends.onlineFriendsOf(sender.getUniqueId());
            if (recipients.isEmpty()) {
                sender.sendMessage(SocialText.friend("<gray>지금 접속 중인 친구가 없습니다.</gray>"));
                return true;
            }
            Component line = SocialText.friendChat(sender.getName(), body, defaultRank);
            sender.sendMessage(line);
            for (Player target : recipients) {
                // 나를 차단한 친구에게는 내 채팅이 보이지 않는다(차단한 쪽에게만 숨김).
                if (friends.hasBlocked(target.getUniqueId(), sender.getUniqueId())) continue;
                target.sendMessage(line);
                playPickupSound(target, wp);
            }
            return true;
        }

        Party party = parties.partyOf(sender);
        if (party == null) {
            sender.sendMessage(SocialText.party("<red>파티에 속해 있지 않습니다. 채팅 채널을 전체로 되돌립니다.</red>"));
            set(sender, Channel.GLOBAL);
            return true;
        }
        Component line = SocialText.partyChat(sender.getName(), body, defaultRank);
        sender.sendMessage(line);
        for (Player target : party.onlineMembers()) {
            if (target.equals(sender)) continue;
            // 같은 파티라도 차단 관계면 그 사람에게만 보이지 않게 한다.
            if (friends.hasBlocked(target.getUniqueId(), sender.getUniqueId())) continue;
            target.sendMessage(line);
            playPickupSound(target, wp);
        }
        return true;
    }

    private static void playPickupSound(Player target, com.meteus.MeteusPlugin wp) {
        if (Bukkit.isPrimaryThread()) {
            target.playSound(target, Sound.ENTITY_ITEM_PICKUP, 0.35f, 1.8f);
            return;
        }
        if (wp != null && wp.isEnabled()) {
            Bukkit.getScheduler().runTask(wp, () -> {
                if (target.isOnline()) target.playSound(target, Sound.ENTITY_ITEM_PICKUP, 0.35f, 1.8f);
            });
        }
    }

    /** 채널 전환 안내를 액션바로 짧게 보여준다. */
    public static void announceChannel(Player player, Channel channel) {
        if (player == null) return;
        switch (channel) {
            case FRIEND -> {
                player.sendActionBar(Text.mini("<aqua><bold>[친구 채팅]</bold></aqua> <gray>접속 중인 친구에게만 전달됩니다. </gray><dark_gray>(/f chat 로 해제)</dark_gray>"));
                player.playSound(player, Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.8f);
            }
            case PARTY -> {
                player.sendActionBar(Text.mini("<#55FFFF><bold>[파티 채팅]</bold></#55FFFF> <gray>같은 파티원에게만 전달됩니다. </gray><dark_gray>(/p chat 로 해제)</dark_gray>"));
                player.playSound(player, Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.6f);
            }
            default -> {
                player.sendActionBar(Text.mini("<gray>채팅 채널: </gray><white><bold>전체</bold></white>"));
                player.playSound(player, Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 1.2f);
            }
        }
    }
}
