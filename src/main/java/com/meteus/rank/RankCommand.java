package com.meteus.rank;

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
 * {@code /setrank <플레이어> <랭크>} — 랭크 지급/회수.
 *
 * <p>{@code /rank} 는 이미 랭크전({@code /랭크}) 별칭이라 쓸 수 없어 이 이름을 쓴다.</p>
 *
 * <ul>
 *   <li>사용 권한: 콘솔, 소유자 랭크, 랭크가 붙여 주지 않은 서버 OP 4단계.</li>
 *   <li>이 권한을 가진 사람은 자기 자신의 랭크도 바꿀 수 있다.</li>
 *   <li>오프라인 플레이어도 DB 기록으로 찾아 지급할 수 있다.</li>
 * </ul>
 */
public final class RankCommand implements BasicCommand {

    private final JavaPlugin plugin;
    private final RankService ranks;

    public RankCommand(JavaPlugin plugin, RankService ranks) {
        this.plugin = plugin;
        this.ranks = ranks;
    }

    public static void register(JavaPlugin plugin, RankService ranks) {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register("setrank", "플레이어 랭크 지급/회수",
                        List.of("rankadmin", "rankgive", "랭크지급", "랭크설정"),
                        new RankCommand(plugin, ranks)));
    }

    @Override
    public boolean canUse(@NotNull CommandSender sender) {
        return ranks.canManageRanks(sender);
    }

    @Override
    public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
        CommandSender sender = source.getSender();
        if (!ranks.canManageRanks(sender)) {
            sender.sendMessage(Text.mini("<red>랭크를 변경할 권한이 없습니다. (서버 OP 4단계 또는 소유자)</red>"));
            return;
        }
        if (args.length == 0 || (args.length == 1 && isListToken(args[0]))) {
            sendUsage(sender);
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(Text.mini("<red>사용법: /setrank \\<플레이어> \\<랭크></red>"));
            sendRankList(sender);
            return;
        }

        String targetToken = args[0];
        Rank newRank = Rank.parse(args[1]);
        if (newRank == null) {
            sender.sendMessage(Text.mini("<red>알 수 없는 랭크입니다: </red><white>"
                    + Text.escape(args[1]) + "</white>"));
            sendRankList(sender);
            return;
        }

        Player online = Bukkit.getPlayerExact(targetToken);
        if (online == null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().equalsIgnoreCase(targetToken)) {
                    online = p;
                    break;
                }
            }
        }
        UUID targetId = online != null ? online.getUniqueId() : ranks.findUuid(targetToken);
        if (targetId == null) {
            sender.sendMessage(Text.mini("<red>플레이어를 찾을 수 없습니다: </red><white>"
                    + Text.escape(targetToken) + "</white><gray> (한 번도 접속하지 않은 이름)</gray>"));
            return;
        }
        String targetName = online != null ? online.getName() : ranks.findName(targetId);
        if (targetName == null || targetName.isBlank()) targetName = targetToken;

        // 여기까지 온 사람은 콘솔, 소유자, 진또배기 4단계 OP 뿐이다.
        // 세 경우 모두 자기 자신을 포함해 어떤 대상이든 어떤 랭크든 지정할 수 있다.
        Rank current = ranks.rankOf(targetId);

        if (current == newRank) {
            if (online != null) ranks.syncKnownName(online);
            sender.sendMessage(Text.mini("<gray>" + Text.escape(targetName) + " 님은 이미 </gray>")
                    .append(label(newRank))
                    .append(Text.mini(" <gray>랭크입니다.</gray>")));
            return;
        }

        String actorName = sender instanceof Player p ? p.getName() : "CONSOLE";
        ranks.setRank(targetId, targetName, newRank, actorName);

        sender.sendMessage(Text.mini("<green>랭크 변경: </green><white>" + Text.escape(targetName)
                + "</white> <dark_gray>»</dark_gray> ").append(label(newRank)));
        plugin.getLogger().info("[랭크] " + actorName + " → " + targetName + " : "
                + current.name() + " → " + newRank.name());

        Player target = Bukkit.getPlayer(targetId);
        if (target != null && target.isOnline()) {
            target.sendMessage(Text.mini("<gray>내 랭크가 변경되었습니다: </gray>")
                    .append(label(current))
                    .append(Text.mini(" <dark_gray>»</dark_gray> "))
                    .append(label(newRank)));
            try {
                if (newRank.outranks(current)) {
                    target.playSound(target.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                } else {
                    target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.8f);
                }
            } catch (Throwable ignored) {}
        }
    }

    // ------------------------------------------------------------------ 표시

    private static Component label(Rank rank) {
        return rank.isDefault() ? Text.mini("<gray>일반</gray>") : rank.prefix();
    }

    private static boolean isListToken(String token) {
        if (token == null) return false;
        String t = token.toLowerCase(Locale.ROOT);
        return t.equals("list") || t.equals("목록") || t.equals("ranks") || t.equals("help") || t.equals("?");
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(Text.mini("<gold><bold>[ 랭크 관리 ]</bold></gold>"));
        sender.sendMessage(Text.mini("<white>/setrank \\<플레이어> \\<랭크></white> <dark_gray>—</dark_gray>"
                + " <gray>랭크 지급/회수 (오프라인 가능)</gray>"));
        sender.sendMessage(Text.mini("<white>/setrank list</white> <dark_gray>—</dark_gray> <gray>랭크 목록</gray>"));
        sendRankList(sender);
    }

    private void sendRankList(CommandSender sender) {
        sender.sendMessage(Text.mini("<gray>랭크 계층: <white>DEFAULT <dark_gray>&lt;</dark_gray>"
                + " <gradient:#FF1A1A:#FF7070>YOUTUBER</gradient> <dark_gray>&lt;</dark_gray> <#33FF55>MODERATOR</#33FF55>"
                + " <dark_gray>&lt;</dark_gray> <gradient:#3DB8FF:#D6F1FF>ADMIN</gradient> <dark_gray>&lt;</dark_gray>"
                + " <gradient:#FFEB84:#FFB908>OWNER</gradient></gray>"));
        for (Rank rank : Rank.values()) {
            sender.sendMessage(Text.mini(" <dark_gray>•</dark_gray> ")
                    .append(label(rank))
                    .append(Text.mini(" <dark_gray>-</dark_gray> <gray>" + rank.summary() + "</gray>"
                            + " <dark_gray>(" + rank.id().toLowerCase(Locale.ROOT) + ")</dark_gray>")));
        }
    }

    @Override
    public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
        if (!ranks.canManageRanks(source.getSender())) return List.of();
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            if ("list".startsWith(prefix)) out.add("list");
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(player.getName());
            }
            return out;
        }
        if (args.length == 2) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Rank rank : Rank.values()) {
                String id = rank.id().toLowerCase(Locale.ROOT);
                if (id.startsWith(prefix)) out.add(id);
                if (rank.korean().startsWith(prefix) && !out.contains(rank.korean())) out.add(rank.korean());
            }
            return out;
        }
        return List.of();
    }
}
