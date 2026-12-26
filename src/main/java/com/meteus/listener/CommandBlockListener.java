package com.meteus.listener;

import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class CommandBlockListener implements Listener {

    private final Set<String> blockedCommands = Set.of(
            "pl", "plugins", "ver", "version", "about", "?", "help", "me", "icanhasbukkit", "say", "teammsg", "tm"
    );
    private final Set<String> msgCommands = Set.of("msg", "w", "tell", "m");
    private static final Map<UUID, UUID> LAST_MESSAGED = new ConcurrentHashMap<>();
    /** 귓속말 차단 판정용. 플러그인 활성화 시 {@link #setFriends} 로 주입된다. */
    private static com.meteus.social.FriendService friends;

    public CommandBlockListener() {
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        LAST_MESSAGED.remove(uuid);
        LAST_MESSAGED.values().removeIf(target -> target.equals(uuid));
    }

    @EventHandler
    public void onCommandSend(PlayerCommandSendEvent event) {
        Player player = event.getPlayer();
        if (player.isOp() || player.hasPermission("meteus.admin")) return;

        event.getCommands().removeIf(command -> {
            String cmd = command.toLowerCase();
            return blockedCommands.contains(cmd) || cmd.contains(":");
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        String trimmed = event.getMessage().substring(1).trim();
        if (trimmed.isEmpty()) return;
        String[] args = trimmed.split("\\s+");
        String command = args[0].toLowerCase();

        if (msgCommands.contains(command)) {
            event.setCancelled(true);
            String[] splitArgs = trimmed.split("\\s+", 3);
            if (splitArgs.length < 3 || splitArgs[2].trim().isEmpty()) {
                player.sendMessage(Text.mini("<red>사용법: /" + command + " \\<플레이어> \\<메시지></red>"));
                return;
            }
            
            Player target = com.meteus.social.PartyService.onlineIgnoreCase(splitArgs[1]);
            if (target == null) {
                player.sendMessage(Text.mini("<red>접속 중이지 않은 플레이어입니다.</red>"));
                return;
            }
            if (target.equals(player)) {
                player.sendMessage(Text.mini("<red>자기 자신에게 귓속말을 보낼 수 없습니다.</red>"));
                return;
            }
            
            String msgContent = splitArgs[2].trim();
            sendPrivateMessage(player, target, msgContent);
            return;
        } else if (command.equals("r") || command.equals("reply")) {
            event.setCancelled(true);
            String[] splitArgs = trimmed.split("\\s+", 2);
            if (splitArgs.length < 2 || splitArgs[1].trim().isEmpty()) {
                player.sendMessage(Text.mini("<red>사용법: /" + command + " \\<메시지></red>"));
                return;
            }
            
            UUID targetId = LAST_MESSAGED.get(player.getUniqueId());
            if (targetId == null) {
                player.sendMessage(Text.mini("<red>최근에 귓속말을 나눈 대상이 없습니다.</red>"));
                return;
            }
            
            Player target = Bukkit.getPlayer(targetId);
            if (target == null) {
                player.sendMessage(Text.mini("<red>대상이 현재 접속 중이 아닙니다.</red>"));
                return;
            }
            if (target.equals(player)) {
                player.sendMessage(Text.mini("<red>자기 자신에게 귓속말을 보낼 수 없습니다.</red>"));
                return;
            }
            
            String msgContent = splitArgs[1].trim();
            sendPrivateMessage(player, target, msgContent);
            return;
        }

        if (player.isOp() || player.hasPermission("meteus.admin")) return;

        // Block bukkit: and minecraft: namespaces completely for non-admins
        if (command.contains(":")) {
            event.setCancelled(true);
            player.sendMessage(Text.mini("<red>알 수 없는 명령어입니다.</red>"));
            return;
        }

        if (blockedCommands.contains(command)) {
            event.setCancelled(true);
            player.sendMessage(Text.mini("<red>알 수 없는 명령어입니다.</red>"));
        }
    }

    public static void sendPrivateMessage(Player sender, Player target, String message) {
        // 채팅 금지: 전체/친구/파티 채팅과 동일하게 귓속말(/m · /msg · /r)도 막는다.
        com.meteus.staff.MuteService mutes = com.meteus.MeteusPlugin.getInstance() != null
                ? com.meteus.MeteusPlugin.getInstance().muteService() : null;
        if (mutes != null && mutes.isMuted(sender.getUniqueId())) {
            mutes.notifyMuted(sender);
            return;
        }
        // 차단 연동: 나를 차단한 상대에게는 전달하지 않고, 내가 차단한 상대에게도 보내지 않는다.
        if (friends != null) {
            if (friends.hasBlocked(target.getUniqueId(), sender.getUniqueId())) {
                // 차단당한 사실이 드러나지 않도록 이유를 밝히지 않는다.
                sender.sendMessage(Text.mini("<light_purple>[귓속말] <red>이 플레이어에게는 귓속말을 보낼 수 없습니다.</red>"));
                return;
            }
            if (friends.hasBlocked(sender.getUniqueId(), target.getUniqueId())) {
                sender.sendMessage(Text.mini("<light_purple>[귓속말] <red>차단한 플레이어에게는 귓속말을 보낼 수 없습니다.</red> "
                        + "<gray>/차단 해제 " + Text.escape(target.getName()) + "</gray>"));
                return;
            }
        }

        LAST_MESSAGED.put(sender.getUniqueId(), target.getUniqueId());
        LAST_MESSAGED.put(target.getUniqueId(), sender.getUniqueId());
        String senderName = sender.getName();
        String targetName = target.getName();
        String safe = Text.escape(message);

        sender.sendMessage(Text.mini("<light_purple>[나 -> " + Text.escape(targetName) + "] <white>" + safe + "</white></light_purple>"));
        if (target.isOnline()) {
            target.sendMessage(Text.mini("<light_purple>[" + Text.escape(senderName) + " -> 나] <white>" + safe + "</white></light_purple>"));
            target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        }
    }

    /** 귓속말 차단 판정에 쓸 친구 서비스(플러그인 활성화 시 주입). */
    public static void setFriends(com.meteus.social.FriendService friendService) {
        friends = friendService;
    }
}
