package com.meteus.combat;

import com.meteus.data.PlayerDataService;
import com.meteus.data.PlayerStats;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * UHC 및 POT 모드 전용 전투시간(Combat Tag) 관리 서비스.
 * 전투 중 접속 종료나 도망 시 상대방에게 킬을 부여하고 탈주자를 패배 처리합니다.
 */
public final class CombatTagService {

    public static final long DEFAULT_COMBAT_DURATION_MILLIS = 15_000L; // 15초
    private static final Component COMBAT_ENDED_MSG = Component.text("⚔ 전투가 종료되었습니다.", NamedTextColor.GREEN);

    public static final int MAX_PRECACHED_SECONDS = 60;
    public static final int MAX_PRECACHED_TENTHS = MAX_PRECACHED_SECONDS * 10; // 600
    private static final Component[] ACTION_BAR_CACHE = new Component[MAX_PRECACHED_TENTHS + 1];

    static {
        for (int i = 0; i <= MAX_PRECACHED_TENTHS; i++) {
            int sec = i / 10;
            int tenth = i % 10;
            ACTION_BAR_CACHE[i] = Component.text(
                    "⚔ 전투 중! " + sec + "." + tenth + "초 남음 (이탈 시 사망)",
                    NamedTextColor.RED
            );
        }
    }

    private final Plugin plugin;
    private final PlayerDataService dataService;

    // UUID -> 전투 종료 시각 (System.currentTimeMillis)
    private final Map<UUID, Long> combatExpiry = new ConcurrentHashMap<>();
    // Victim UUID -> Attacker UUID
    private final Map<UUID, UUID> lastAttackers = new ConcurrentHashMap<>();
    private org.bukkit.scheduler.BukkitTask task;

    public CombatTagService(Plugin plugin, PlayerDataService dataService) {
        this.plugin = plugin;
        this.dataService = dataService;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tickActionBar, 10L, 10L);
    }

    public void shutdown() {
        if (task != null && !task.isCancelled()) {
            task.cancel();
        }
        combatExpiry.clear();
        lastAttackers.clear();
    }

    public void tag(Player victim, Player attacker) {
        tag(victim, attacker, DEFAULT_COMBAT_DURATION_MILLIS);
    }

    public void tag(Player victim, Player attacker, long durationMillis) {
        long expireAt = System.currentTimeMillis() + durationMillis;

        if (victim != null && victim.isOnline()) {
            combatExpiry.put(victim.getUniqueId(), expireAt);
            if (attacker != null) {
                lastAttackers.put(victim.getUniqueId(), attacker.getUniqueId());
                // 쌍방향으로 마지막 상대를 기록한다. 그래야 "내가 먼저 때린 뒤 탈주"한
                // 경우에도 남아 있는 상대가 킬 크레딧을 받는다(기존엔 피격자만 기록돼 누락).
                if (!attacker.equals(victim)) {
                    lastAttackers.put(attacker.getUniqueId(), victim.getUniqueId());
                }
            }
        }

        if (attacker != null && attacker.isOnline() && !attacker.equals(victim)) {
            combatExpiry.put(attacker.getUniqueId(), expireAt);
        }
    }

    public boolean isInCombat(Player player) {
        if (player == null) return false;
        Long expireAt = combatExpiry.get(player.getUniqueId());
        if (expireAt == null) return false;
        if (System.currentTimeMillis() >= expireAt) {
            combatExpiry.remove(player.getUniqueId());
            lastAttackers.remove(player.getUniqueId());
            return false;
        }
        return true;
    }

    public double getRemainingSeconds(Player player) {
        if (player == null) return 0.0;
        Long expireAt = combatExpiry.get(player.getUniqueId());
        if (expireAt == null) return 0.0;
        long diff = expireAt - System.currentTimeMillis();
        if (diff <= 0) {
            combatExpiry.remove(player.getUniqueId());
            lastAttackers.remove(player.getUniqueId());
            return 0.0;
        }
        return diff / 1000.0;
    }

    public UUID getLastAttacker(Player player) {
        return player != null ? lastAttackers.get(player.getUniqueId()) : null;
    }

    public void clear(Player player) {
        if (player == null) return;
        combatExpiry.remove(player.getUniqueId());
        lastAttackers.remove(player.getUniqueId());
    }

    /**
     * 특정 상대와의 마지막 공격 기록만 지운다. 전투 태그 자체는 다른 상대와의 전투를 위해 남긴다.
     * 킬로 전투가 끝난 뒤 그 상대가 접속을 종료해도 킬이 중복 인정되지 않게 한다.
     */
    public void clearLastAttacker(Player player, UUID expected) {
        if (player == null) return;
        if (expected == null || expected.equals(lastAttackers.get(player.getUniqueId()))) {
            lastAttackers.remove(player.getUniqueId());
        }
    }

    /**
     * 전투 중 접속 종료 시 킬/데스 판정 및 공지
     */
    public void handleQuitInCombat(Player player) {
        if (player == null) return;
        UUID victimId = player.getUniqueId();
        if (!isInCombat(player)) {
            clear(player);
            return;
        }

        UUID attackerId = lastAttackers.get(victimId);
        Player attacker = attackerId != null ? Bukkit.getPlayer(attackerId) : null;
        // 상대의 전투 태그까지 살아 있어야 실제로 진행 중인 전투다. 태그가 만료된 뒤(이미 전투가
        // 끝난 뒤)의 접속 종료는 킬로 인정하지 않는다.
        boolean attackerStillFighting = attacker != null && attacker.isOnline()
                && !attacker.isDead() && isInCombat(attacker);

        // Victim 데스 증가
        if (dataService != null) {
            PlayerStats vStats = dataService.get(victimId);
            if (vStats != null) {
                vStats.addDeath();
            }
        }

        // Attacker 킬 인정 (진행 중인 전투일 때만)
        if (attacker != null && attacker.isOnline() && attackerStillFighting) {
            if (dataService != null) {
                PlayerStats aStats = dataService.get(attacker.getUniqueId());
                if (aStats != null) {
                    aStats.addKill();
                }
            }
            attacker.sendMessage(Component.text("⚔ " + player.getName() + "님이 전투 중 접속을 종료하여 킬이 인정되었습니다!", NamedTextColor.GREEN));
            attacker.playSound(attacker.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.5f);

            // 사망 메시지에 "(전투 중 탈주)" 같은 꼬리표를 붙이지 않는다.
            Bukkit.broadcast(com.meteus.util.Messages.killLog(player.getName(), attacker.getName()));
            // 승리한 쪽이 직전 피해자만 상대하고 있었으면 태그도 해제해 재접속 시 부당한 탈주 페널티를 막는다.
            UUID attackerOpp = lastAttackers.get(attacker.getUniqueId());
            if (attackerOpp == null || attackerOpp.equals(victimId)) {
                clear(attacker);
                attacker.sendActionBar(COMBAT_ENDED_MSG);
            }
        } else {
            Bukkit.broadcast(com.meteus.util.Messages.deathLog(player.getName(), null));
            if (attacker != null) clearLastAttacker(attacker, victimId);
        }

        clear(player);
    }

    /**
     * 전투 액션바 카운트다운 컴포넌트를 반환합니다.
     * 0.0초부터 60.0초까지의 0.1초 단위 구간은 사전 생성된 불변 Component 배열에서 O(1)로 조회하여
     * 틱당 문자열 및 컴포넌트 객체 할당(Zero-Allocation)을 완전히 제거합니다.
     * 60초 초과 특수 지속시간의 경우 동적 컴포넌트 생성을 폴백으로 지원합니다.
     */
    public static Component getActionBarComponent(long leftMillis) {
        if (leftMillis <= 0) {
            return ACTION_BAR_CACHE[0];
        }
        long tenthIndex = leftMillis / 100;
        if (tenthIndex <= MAX_PRECACHED_TENTHS) {
            return ACTION_BAR_CACHE[(int) tenthIndex];
        }
        long sec = leftMillis / 1000;
        long tenth = (leftMillis % 1000) / 100;
        return Component.text("⚔ 전투 중! " + sec + "." + tenth + "초 남음 (이탈 시 사망)", NamedTextColor.RED);
    }

    private void tickActionBar() {
        if (combatExpiry.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Long> entry : combatExpiry.entrySet()) {
            UUID uuid = entry.getKey();
            long expireAt = entry.getValue();
            if (now >= expireAt) {
                combatExpiry.remove(uuid);
                lastAttackers.remove(uuid);
                Player p = Bukkit.getPlayer(uuid);
                if (p != null && p.isOnline()) {
                    p.sendActionBar(COMBAT_ENDED_MSG);
                }
                continue;
            }

            Player p = Bukkit.getPlayer(uuid);
            if (p != null && p.isOnline()) {
                p.sendActionBar(getActionBarComponent(expireAt - now));
            }
        }
    }
}
