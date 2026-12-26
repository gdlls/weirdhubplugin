package com.meteus.listener;

import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class ChatPromptListener implements Listener {

    private record PromptEntry(Consumer<String> onInput, Runnable onCancel) {}

    private static final Map<UUID, PromptEntry> PENDING_PROMPTS = new ConcurrentHashMap<>();
    private final Plugin plugin;

    public ChatPromptListener(Plugin plugin) {
        this.plugin = plugin;
    }

    public static void prompt(Player player, String promptMessage, Consumer<String> onInput) {
        prompt(player, promptMessage, onInput, null);
    }

    public static void prompt(Player player, String promptMessage, Consumer<String> onInput, Runnable onCancel) {
        if (player == null || !player.isOnline()) return;
        PENDING_PROMPTS.put(player.getUniqueId(), new PromptEntry(onInput, onCancel));
        // 호출부는 레거시 § 코드를 넘기는 경우가 많다. MiniMessage로 강제 파싱하면
        // "§e"가 그대로 노출되므로 auto(레거시/MiniMessage 자동 판별)를 사용한다.
        player.sendMessage(Text.auto(promptMessage));
        player.sendMessage(Text.mini("<gray>(채팅창에 내용을 입력하거나 'cancel' 입력 시 취소됩니다.)</gray>"));
    }

    public static void cancelPrompt(Player player) {
        if (player != null) PENDING_PROMPTS.remove(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        PromptEntry entry = PENDING_PROMPTS.remove(player.getUniqueId());
        if (entry == null) return;

        event.setCancelled(true);
        String message = Text.plain(event.message()).trim();

        if (message.equalsIgnoreCase("cancel") || message.equalsIgnoreCase("취소")) {
            Runnable onCancel = entry.onCancel();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                player.sendMessage(Text.mini("<red>입력이 취소되었습니다.</red>"));
                if (onCancel != null) onCancel.run();
            });
            return;
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            entry.onInput().accept(message);
        });
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        if (PENDING_PROMPTS.remove(event.getPlayer().getUniqueId()) != null && event.getPlayer().isOnline()) {
            event.getPlayer().sendMessage(Text.mini("<gray>월드 이동으로 채팅 입력이 취소되었습니다.</gray>"));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PENDING_PROMPTS.remove(event.getPlayer().getUniqueId());
    }
}
