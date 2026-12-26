package com.meteus.social;

import com.meteus.battle.PartyBattleService;
import com.meteus.kit.KitRegistry;

/**
 * 친구/파티 GUI·명령어가 공유하는 서비스 묶음.
 * (생성자 인자 폭발을 막기 위해 한 객체로 묶어 넘긴다.)
 */
public record SocialServices(org.bukkit.plugin.Plugin plugin,
                             FriendService friends,
                             PartyService parties,
                             SocialChatService chat,
                             PartyBattleService battle,
                             KitRegistry kits,
                             SocialConfig config,
                             SocialVisibility visibility) {
}
