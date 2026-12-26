package com.meteus.listener;

import com.destroystokyo.paper.event.player.PlayerAdvancementCriterionGrantEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;

/**
 * 서버 어디에서도 발전 과제 토스트/달성 알림이 뜨지 않게 한다.
 *
 * <p>Paper 의 {@link PlayerAdvancementCriterionGrantEvent} 는 실제 진행도가 저장되기 전에
 * 취소할 수 있다. 여기서는 <b>토스트가 뜨는 발전 과제</b>만 취소해서, 레시피 해금용
 * 숨김 발전 과제(토스트 없음)는 정상 동작하게 둔다. 추가로 모든 월드의
 * {@code showAdvancementMessages} 게임룰을 꺼서 채팅 달성 알림도 막는다.</p>
 */
public final class AdvancementLockListener implements Listener {

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCriterionGrant(PlayerAdvancementCriterionGrantEvent event) {
        // 레시피 해금용 숨김 발전 과제는 토스트가 없으므로 건드리지 않는다.
        // (만약 데이터팩이 토스트를 켜 두더라도 조합법이 잠기지 않게 방어)
        if (event.getAdvancement().getKey().getKey().startsWith("recipes/")) {
            return;
        }
        var display = event.getAdvancement().getDisplay();
        if (display != null && display.doesShowToast()) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        silence(event.getWorld());
    }

    /** 이미 로드된 모든 월드(기본 월드/네더/엔드 포함)에 적용. */
    public static void silenceAll() {
        for (World world : Bukkit.getWorlds()) {
            silence(world);
        }
    }

    public static void silence(World world) {
        if (world == null) return;
        try {
            world.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        } catch (Throwable ignored) {
            // 구버전/특이 월드에서 게임룰 이름이 없어도 토스트 차단은 위 이벤트가 담당한다.
        }
    }
}
