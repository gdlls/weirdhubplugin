package com.meteus.gui;

import com.meteus.social.FriendService;
import com.meteus.social.SocialServices;
import com.meteus.social.SocialText;
import com.meteus.util.Text;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

/** 친구 요청도 공통 모루/머리 선택 설정을 따른다. */
public final class FriendAddMenu {
    private final SocialServices services;
    private final Player player;

    public FriendAddMenu(SocialServices services, Player player) {
        this.services = services;
        this.player = player;
    }

    public void open(Player ignored) {
        PlayerRequestInput.open(services.plugin(), player, "친구 요청", target ->
                        !services.friends().areFriends(player.getUniqueId(), target.getUniqueId())
                        && !services.friends().isBlockedEither(player.getUniqueId(), target.getUniqueId()),
                input -> {
                    FriendService.Outcome outcome = services.friends().request(player, input);
                    player.sendMessage(SocialText.friend(describe(outcome)));
                    player.playSound(player, outcome.success() ? Sound.ENTITY_ITEM_PICKUP : Sound.ENTITY_VILLAGER_NO, 0.7f, 1.2f);
                    FriendMenu.open(services, player);
                }, () -> FriendMenu.open(services, player));
    }

    public static String describe(FriendService.Outcome outcome) {
        String name = Text.escape(outcome.target() == null ? "" : outcome.target());
        return switch (outcome.status()) {
            case OK -> "<white>" + name + "</white><gray>님에게 친구 요청을 보냈습니다.</gray>";
            case MUTUAL -> "<white>" + name + "</white><gray>님과 친구가 되었습니다!</gray>";
            case SELF -> "<red>자기 자신에게는 요청을 보낼 수 없습니다.</red>";
            case NOT_FOUND -> "<red>해당 닉네임의 플레이어를 찾을 수 없습니다.</red>";
            case ALREADY_FRIENDS -> "<gray>이미 친구인 플레이어입니다.</gray>";
            case BLOCKED -> "<red>차단 관계인 플레이어에게는 요청을 보낼 수 없습니다.</red>";
            case ALREADY_REQUESTED -> "<gray>이미 요청을 보낸 상태입니다.</gray>";
            case NO_REQUEST -> "<red>대기 중인 요청이 없습니다.</red>";
            case FRIEND_LIMIT -> "<red>친구 목록이 가득 찼습니다.</red>";
            case REQUEST_LIMIT -> "<red>보낸 요청이 너무 많습니다. 응답을 기다려 주세요.</red>";
            case NOT_BLOCKED -> "<gray>차단 상태가 아닙니다.</gray>";
        };
    }
}
