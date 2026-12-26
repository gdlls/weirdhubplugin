package com.meteus.staff;

import com.meteus.rank.Rank;
import com.meteus.rank.RankService;
import com.meteus.util.Text;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * {@code /staff} — 운영진 명령(현재는 채팅 뮤트).
 *
 * <pre>
 * /staff mute &lt;플레이어&gt; [기간] [사유...]   기간 예: 30m, 2h, 1d, 영구 (생략 시 설정 기본값)
 * /staff unmute &lt;플레이어&gt;
 * /staff muted                              적용 중인 뮤트 목록
 * /staff info &lt;플레이어&gt;                    뮤트/랭크 정보
 * </pre>
 *
 * <p>사용 권한: MODERATOR 이상 랭크, {@code meteus.staff.mute} 또는 {@code meteus.admin} 권한, 콘솔.</p>
 */
public final class StaffCommand implements BasicCommand {

    private static final List<String> SUBCOMMANDS =
            List.of("mute", "unmute", "muted", "info", "help");
    private static final List<String> ALL_SUBCOMMANDS =
            List.of("mute", "unmute", "muted", "info", "help", "뮤트", "언뮤트", "해제", "목록", "정보");

    private final JavaPlugin plugin;
    private final MuteService mutes;
    private final RankService ranks;

    public StaffCommand(JavaPlugin plugin, MuteService mutes, RankService ranks) {
        this.plugin = plugin;
        this.mutes = mutes;
        this.ranks = ranks;
    }

    public static void register(JavaPlugin plugin, MuteService mutes, RankService ranks) {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register("staff", "운영진 명령 (채팅 뮤트)",
                        List.of("a", "운영", "운영진"),
                        new StaffCommand(plugin, mutes, ranks)));
    }

    private record Target(UUID uuid, String name, Player online) {}

    @Override
    public boolean canUse(@NotNull CommandSender sender) {
        return ranks.canModerate(sender);
    }

    @Override
    public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
        CommandSender sender = source.getSender();
        if (!canUse(sender)) {
            sender.sendMessage(Text.mini("<red>운영진만 사용할 수 있는 명령입니다. (MODERATOR 이상)</red>"));
            return;
        }
        if (args.length == 0) {
            sendHelp(sender);
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "mute", "뮤트" -> mute(sender, args);
            case "unmute", "언뮤트", "해제" -> unmute(sender, args);
            case "muted", "mutelist", "목록", "리스트" -> list(sender);
            case "info", "정보" -> info(sender, args);
            default -> sendHelp(sender);
        }
    }

    // ------------------------------------------------------------------ mute

    private void mute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Text.mini("<red>사용법: /staff mute \\<플레이어> [기간] [사유]</red>"
                    + " <gray>예: /staff mute Steve 1h 욕설</gray>"));
            return;
        }
        resolveAndRun(sender, args[1], target -> {
            if (target == null) {
                sender.sendMessage(Text.mini("<red>플레이어를 찾을 수 없습니다: </red><white>"
                        + Text.escape(args[1]) + "</white>"));
                return;
            }

            // 랭크 계층: 자기와 같거나 높은 랭크는 대상으로 삼을 수 없다(콘솔/OWNER/랭크 없는 OP 는 면제).
            if (!checkHierarchy(sender, target, "채팅 금지할")) return;

            long durationMs = 0L;
            int reasonStart = 2;
            if (args.length > 2) {
                Long parsed = MuteService.parseDuration(args[2]);
                if (parsed != null) {
                    durationMs = parsed;
                    reasonStart = 3;
                }
            }
            String reason = join(args, reasonStart, 120);

            MuteEntry existing = mutes.get(target.uuid());
            if (existing != null) {
                sender.sendMessage(Text.mini("<red>이미 채팅 금지 상태입니다: </red><white>"
                        + Text.escape(target.name()) + "</white> <dark_gray>|</dark_gray> <gray>남은 시간: </gray><white>"
                        + MuteService.formatDuration(existing.remainingMs(System.currentTimeMillis())) + "</white>"));
                return;
            }

            String staffName = sender instanceof Player p ? p.getName() : "CONSOLE";
            MuteEntry applied = mutes.mute(target.uuid(), target.name(), durationMs, reason, staffName);
            if (applied == null) {
                sender.sendMessage(Text.mini("<red>뮤트 적용에 실패했습니다.</red>"));
                return;
            }
            sender.sendMessage(Text.mini("<green><bold>채팅 금지</bold></green> <dark_gray>|</dark_gray> <white>"
                    + Text.escape(target.name()) + "</white> <dark_gray>|</dark_gray> <gray>기간: </gray><white>"
                    + MuteService.formatDuration(applied.remainingMs(System.currentTimeMillis())) + "</white>"
                    + (reason.isEmpty() ? "" : " <dark_gray>|</dark_gray> <gray>사유: </gray><white>"
                    + Text.escape(reason) + "</white>")));
            if (plugin != null) {
                plugin.getLogger().info("[뮤트] " + staffName + " → " + target.name()
                        + " (" + MuteService.formatDuration(applied.remainingMs(System.currentTimeMillis()))
                        + (reason.isEmpty() ? "" : ", 사유: " + reason) + ")");
            }

            Player online = target.online();
            if (online != null) {
                online.sendMessage(Text.mini("<red><bold>채팅 금지</bold></red> <dark_gray>|</dark_gray> <gray>기간: </gray>"
                        + "<white>" + MuteService.formatDuration(applied.remainingMs(System.currentTimeMillis()))
                        + "</white>" + (reason.isEmpty() ? "" : " <dark_gray>|</dark_gray> <gray>사유: </gray><white>"
                        + Text.escape(reason) + "</white>")));
                online.sendMessage(Text.mini("<gray>채팅 금지 기간에는 전체 채팅·친구/파티 채팅·귓속말을 보낼 수 없습니다.</gray>"));
                try {
                    online.playSound(online.getLocation(), Sound.BLOCK_ANVIL_LAND, 1f, 0.8f);
                } catch (Throwable ignored) {}
            }
        });
    }

    /**
     * 계층 검사 — 자기 자신이거나 같거나 높은 랭크는 대상으로 삼을 수 없다.
     * 해제(unmute) 경로에도 반드시 적용해야 뮤트된 운영진이 스스로 해제할 수 없다.
     *
     * @return 통과하면 true, 아니면 안내 메시지를 보내고 false
     */
    private boolean checkHierarchy(CommandSender sender, Target target, String verb) {
        if (!(sender instanceof Player actor)) return true;
        if (actor.getUniqueId().equals(target.uuid())) {
            sender.sendMessage(Text.mini("<red>자기 자신은 " + verb + " 수 없습니다.</red>"));
            return false;
        }
        if (ranks.bypassesHierarchy(actor)) return true;
        Player onlineTarget = target.online() != null ? target.online() : Bukkit.getPlayer(target.uuid());
        if (onlineTarget != null && ranks.bypassesHierarchy(onlineTarget)) {
            sender.sendMessage(Text.mini("<red>자신과 같거나 높은 랭크는 " + verb + " 수 없습니다.</red>"
                    + " <gray>(" + Text.escape(target.name()) + " 님: 최고 관리자)</gray>"));
            return false;
        }
        Rank actorRank = effectiveStaffRank(actor, ranks.rankOf(actor));
        Rank targetRank = effectiveStaffRank(onlineTarget,
                onlineTarget != null ? ranks.rankOf(onlineTarget) : ranks.rankOf(target.uuid()));
        if (actorRank.outranks(targetRank)) return true;
        sender.sendMessage(Text.mini("<red>자신과 같거나 높은 랭크는 " + verb + " 수 없습니다.</red>"
                + " <gray>(" + Text.escape(target.name()) + " 님의 랭크: " + targetRank.name() + ")</gray>"));
        return false;
    }

    private static Rank effectiveStaffRank(Player player, Rank base) {
        Rank r = base != null ? base : Rank.DEFAULT;
        if (player == null) return r;
        if (player.hasPermission("meteus.admin") && Rank.ADMIN.outranks(r)) {
            return Rank.ADMIN;
        }
        if ((player.hasPermission("meteus.staff") || player.hasPermission("meteus.staff.mute"))
                && Rank.MODERATOR.outranks(r)) {
            return Rank.MODERATOR;
        }
        return r;
    }

    // ------------------------------------------------------------------ unmute

    private void unmute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Text.mini("<red>사용법: /staff unmute \\<플레이어></red>"));
            return;
        }
        resolveAndRun(sender, args[1], target -> {
            if (target == null) {
                sender.sendMessage(Text.mini("<red>플레이어를 찾을 수 없습니다: </red><white>"
                        + Text.escape(args[1]) + "</white>"));
                return;
            }
            // 해제도 계층 검사를 통과해야 한다(자기 해제/상위 랭크 해제 방지).
            if (!checkHierarchy(sender, target, "채팅 금지를 해제할")) return;
            if (!mutes.unmute(target.uuid())) {
                sender.sendMessage(Text.mini("<gray>" + Text.escape(target.name()) + " 님은 채팅 금지 상태가 아닙니다.</gray>"));
                return;
            }
            String staffName = sender instanceof Player p ? p.getName() : "CONSOLE";
            sender.sendMessage(Text.mini("<green>채팅 금지를 해제했습니다: </green><white>"
                    + Text.escape(target.name()) + "</white>"));
            if (plugin != null) {
                plugin.getLogger().info("[뮤트] " + staffName + " → " + target.name() + " 해제");
            }
            Player online = target.online();
            if (online != null) {
                online.sendMessage(Text.mini("<green>채팅 금지가 해제되었습니다. 다시 채팅할 수 있습니다.</green>"));
                try {
                    online.playSound(online.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);
                } catch (Throwable ignored) {}
            }
        });
    }

    // ------------------------------------------------------------------ 목록/정보

    private void list(CommandSender sender) {
        List<MuteEntry> active = mutes.activeMutes();
        if (active.isEmpty()) {
            sender.sendMessage(Text.mini("<gray>현재 채팅 금지 중인 플레이어가 없습니다.</gray>"));
            return;
        }
        long now = System.currentTimeMillis();
        sender.sendMessage(Text.mini("<gold><bold>[ 채팅 금지 목록 ]</bold></gold> <gray>총 "
                + active.size() + "명</gray>"));
        int shown = 0;
        for (MuteEntry entry : active) {
            if (shown++ >= 20) {
                sender.sendMessage(Text.mini("<dark_gray>… 외 " + (active.size() - 20) + "명</dark_gray>"));
                break;
            }
            sender.sendMessage(Text.mini(" <dark_gray>•</dark_gray> <white>"
                    + Text.escape(displayName(entry)) + "</white> <dark_gray>|</dark_gray> <gray>남은 시간: </gray>"
                    + "<white>" + MuteService.formatDuration(entry.remainingMs(now)) + "</white>"
                    + (entry.reason().isEmpty() ? "" : " <dark_gray>|</dark_gray> <gray>사유: </gray><white>"
                    + Text.escape(entry.reason()) + "</white>")
                    + (entry.staffName().isEmpty() ? "" : " <dark_gray>(" + Text.escape(entry.staffName())
                    + ")</dark_gray>")));
        }
    }

    private void info(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Text.mini("<red>사용법: /staff info \\<플레이어></red>"));
            return;
        }
        resolveAndRun(sender, args[1], target -> {
            if (target == null) {
                sender.sendMessage(Text.mini("<red>플레이어를 찾을 수 없습니다: </red><white>"
                        + Text.escape(args[1]) + "</white>"));
                return;
            }
            Rank rank = target.online() != null ? ranks.rankOf(target.online()) : ranks.rankOf(target.uuid());
            sender.sendMessage(Text.mini("<gold><bold>[ " + Text.escape(target.name()) + " ]</bold></gold>"));
            Component rankLine = Text.mini(" <gray>랭크: </gray>")
                    .append(rank.isDefault() ? Text.mini("<gray>일반</gray>") : rank.prefix());
            sender.sendMessage(rankLine);
            MuteEntry mute = mutes.get(target.uuid());
            if (mute == null) {
                sender.sendMessage(Text.mini(" <gray>채팅 금지: </gray><green>없음</green>"));
                return;
            }
            long now = System.currentTimeMillis();
            sender.sendMessage(Text.mini(" <gray>채팅 금지: </gray><red>적용 중</red> <dark_gray>|</dark_gray>"
                    + " <gray>남은 시간: </gray><white>" + MuteService.formatDuration(mute.remainingMs(now)) + "</white>"));
            if (!mute.reason().isEmpty()) {
                sender.sendMessage(Text.mini(" <gray>사유: </gray><white>" + Text.escape(mute.reason()) + "</white>"));
            }
            if (!mute.staffName().isEmpty()) {
                sender.sendMessage(Text.mini(" <gray>처리자: </gray><white>" + Text.escape(mute.staffName()) + "</white>"));
            }
        });
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(Text.mini("<gold><bold>[ 운영진 명령 ]</bold></gold>"));
        sender.sendMessage(Text.mini("<white>/staff mute \\<플레이어> [기간] [사유]</white> <dark_gray>—</dark_gray>"
                + " <gray>채팅 금지 (기간: 30m·2h·1d·영구, 생략 시 기본 "
                + MuteService.formatDuration(mutes.defaultDurationMs()) + ")</gray>"));
        sender.sendMessage(Text.mini("<white>/staff unmute \\<플레이어></white> <dark_gray>—</dark_gray>"
                + " <gray>채팅 금지 해제</gray>"));
        sender.sendMessage(Text.mini("<white>/staff muted</white> <dark_gray>—</dark_gray>"
                + " <gray>적용 중인 목록</gray>"));
        sender.sendMessage(Text.mini("<white>/staff info \\<플레이어></white> <dark_gray>—</dark_gray>"
                + " <gray>랭크/뮤트 정보</gray>"));
    }

    // ------------------------------------------------------------------ util

    private static Target findOnline(String token) {
        Player exact = Bukkit.getPlayerExact(token);
        if (exact != null) return new Target(exact.getUniqueId(), exact.getName(), exact);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().equalsIgnoreCase(token)) {
                return new Target(p.getUniqueId(), p.getName(), p);
            }
        }
        return null;
    }

    private Target resolveOffline(String token) {
        UUID uuid = ranks.findUuid(token);
        if (uuid == null) {
            MuteEntry muted = mutes.findActiveByName(token);
            if (muted == null) return null;
            return new Target(muted.uuid(), muted.name().isBlank() ? token : muted.name(), Bukkit.getPlayer(muted.uuid()));
        }
        String name = ranks.findName(uuid);
        return new Target(uuid, name == null || name.isBlank() ? token : name, Bukkit.getPlayer(uuid));
    }

    private void resolveAndRun(CommandSender sender, String token, java.util.function.Consumer<Target> action) {
        Target online = findOnline(token);
        if (online != null) {
            action.accept(online);
            return;
        }
        if (plugin != null && plugin.isEnabled() && Bukkit.isPrimaryThread()) {
            java.util.concurrent.CompletableFuture.supplyAsync(() -> resolveOffline(token))
                    .whenComplete((target, err) -> {
                        if (!plugin.isEnabled()) return;
                        try {
                            Bukkit.getScheduler().runTask(plugin, () -> {
                                if (sender instanceof Player p && !p.isOnline()) return;
                                action.accept(err != null ? null : target);
                            });
                        } catch (Throwable ignored) {}
                    });
            return;
        }
        action.accept(resolveOffline(token));
    }

    private static String displayName(MuteEntry entry) {
        if (entry.name() != null && !entry.name().isBlank()) return entry.name();
        return entry.uuid().toString();
    }

    private static String join(String[] args, int from, int maxLength) {
        if (from >= args.length) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < args.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(args[i]);
        }
        String out = sb.toString().trim();
        return out.length() > maxLength ? out.substring(0, maxLength) : out;
    }

    @Override
    public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
        if (!canUse(source.getSender())) return List.of();
        if (args.length <= 1) {
            String prefix = args.length == 1 ? args[0].toLowerCase(Locale.ROOT) : "";
            List<String> sourceList = prefix.isEmpty() ? SUBCOMMANDS : ALL_SUBCOMMANDS;
            return sourceList.stream().filter(s -> s.startsWith(prefix)).toList();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && (sub.equals("unmute") || sub.equals("언뮤트") || sub.equals("해제"))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (MuteEntry entry : mutes.activeMutes()) {
                String n = entry.name();
                if (n != null && !n.isBlank() && n.toLowerCase(Locale.ROOT).startsWith(prefix) && !out.contains(n)) {
                    out.add(n);
                }
            }
            return out;
        }
        if (args.length == 2 && (sub.equals("mute") || sub.equals("뮤트") || sub.equals("info") || sub.equals("정보"))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(player.getName());
            }
            return out;
        }
        if (args.length == 3 && (sub.equals("mute") || sub.equals("뮤트"))) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return List.of("10m", "30m", "1h", "6h", "1d", "7d", "영구").stream()
                    .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .toList();
        }
        return List.of();
    }
}
