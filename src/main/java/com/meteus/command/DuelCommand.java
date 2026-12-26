package com.meteus.command;

import com.meteus.game.ChallengeTracker;
import com.meteus.game.FFAManager;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.util.Messages;
import com.meteus.util.Text;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

public final class DuelCommand implements BasicCommand {

    private final org.bukkit.plugin.Plugin plugin;
    private final com.meteus.gui.GuiServices gui;
    private final FFAManager ffa;
    private final KitRegistry registry;

    public DuelCommand(org.bukkit.plugin.Plugin plugin, com.meteus.gui.GuiServices gui, FFAManager ffa, KitRegistry registry) {
        this.plugin = plugin;
        this.gui = gui;
        this.ffa = ffa;
        this.registry = registry;
    }

    public DuelCommand(com.meteus.gui.GuiServices gui, FFAManager ffa, KitRegistry registry) {
        this(gui != null ? gui.plugin() : (ffa != null ? ffa.plugin() : null), gui, ffa, registry);
    }

    public DuelCommand(FFAManager ffa, KitRegistry registry) {
        this(null, null, ffa, registry);
    }

    @Override
    public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
        CommandSender sender = source.getSender();
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Text.auto("§c플레이어만 사용할 수 있습니다."));
            return;
        }

        executeForPlayer(player, args);
    }

    private void executeForPlayer(Player player, String[] args) {
        if (args.length == 0) {
            if (gui != null) openTargetInput(player);
            else sendHelp(player);
            return;
        }
        if (args[0].equalsIgnoreCase("help") || args[0].equals("도움말")) {
            sendHelp(player);
            return;
        }

        String sub = args[0].toLowerCase();

        if (sub.equals("accept") || sub.equals("수락")) {
            Player challenger = null;
            if (args.length > 1) {
                challenger = Bukkit.getPlayerExact(args[1]);
                if (challenger == null) {
                    challenger = Bukkit.getPlayer(args[1]);
                }
                if (challenger == null) {
                    player.sendMessage(Text.mini("<red>플레이어를 찾을 수 없습니다: " + Text.escape(args[1]) + "</red>"));
                    return;
                }
            } else {
                ChallengeTracker.Challenge latest = ffa.getChallenges().getLatestIncoming(player.getUniqueId());
                if (latest != null) {
                    challenger = Bukkit.getPlayer(latest.challenger());
                }
            }

            if (challenger == null) {
                player.sendMessage(Messages.noPendingDuel());
                return;
            }
            if (blockedWith(player, challenger)) {
                player.sendMessage(Text.mini("<red>차단 관계인 플레이어의 대결은 수락할 수 없습니다.</red>"));
                return;
            }

            ffa.acceptDuel(player, challenger);
            return;
        }

        if (sub.equals("deny") || sub.equals("거절") || sub.equals("decline")) {
            Player challenger = null;
            if (args.length > 1) {
                challenger = Bukkit.getPlayerExact(args[1]);
                if (challenger == null) {
                    challenger = Bukkit.getPlayer(args[1]);
                }
                if (challenger == null) {
                    player.sendMessage(Text.mini("<red>플레이어를 찾을 수 없습니다: " + Text.escape(args[1]) + "</red>"));
                    return;
                }
            }
            ffa.denyDuel(player, challenger);
            return;
        }

        // /duel <player> [kit]
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            target = Bukkit.getPlayer(args[0]);
        }
        if (target == null) {
            player.sendMessage(Text.mini("<red>플레이어를 찾을 수 없습니다: " + Text.escape(args[0]) + "</red>"));
            return;
        }
        if (target.equals(player)) {
            player.sendMessage(Messages.cannotDuelSelf());
            return;
        }
        if (ffa != null) {
            String blocked = ffa.actionRestriction(player, "대결을 신청할", false);
            if (blocked != null) {
                player.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                return;
            }
        }
        if (ffa != null && !ffa.isAvailableForDuel(player)) {
            player.sendMessage(Text.mini("<red>현재 모드나 전투 태그 상태에서는 대결을 신청할 수 없습니다.</red>"));
            return;
        }
        if (ffa != null && (ffa.isInFight(target) || ffa.isSpectating(target))) {
            player.sendMessage(Text.mini("<red>" + Text.escape(target.getName()) + "</red><gray>님은 지금 "
                    + (ffa.isInFight(target) ? "1v1 전투" : "관전") + " 중입니다. 잠시 후 다시 신청하세요.</gray>"));
            return;
        }
        if (ffa != null && !ffa.isAvailableForDuel(target)) {
            player.sendMessage(Messages.targetInOtherMode());
            return;
        }
        if (blockedWith(player, target)) {
            player.sendMessage(Text.mini("<red>차단 관계인 플레이어에게는 대결을 신청할 수 없습니다.</red>"));
            return;
        }

        Kit kit = null;
        if (args.length > 1) {
            String kitName = args[1];
            // 영어 id 뿐 아니라 한글 표시 이름("소드", "도끼" 등)으로도 킷을 지정할 수 있다.
            kit = registry.findKit(kitName);
            if (kit == null) {
                player.sendMessage(Text.mini("<red>존재하지 않는 킷입니다: " + Text.escape(kitName) + "</red>"));
                return;
            }
        }

        // GUI 오픈: 킷 선택, 전투 옵션 설정, 판수(승리 기준) 설정 가능
        if (gui != null) {
            new com.meteus.gui.DuelSettingsMenu(gui, player, target, kit).open(player);
            return;
        }

        if (kit == null) kit = ffa.getKit(player);
        if (kit == null) {
            player.sendMessage(Text.mini("<red>먼저 킷을 선택하거나 <yellow>/duel " + Text.escape(target.getName()) + " \\<킷></yellow> 형식으로 킷을 지정하세요.</red>"));
            return;
        }

        ffa.sendDuelRequest(player, target, kit);
    }

    /**
     * 차단 관계면 대결 신청/수락을 막는다.
     *
     * <p>"서로 없는 사람" 규칙상 차단 상대는 숨겨지지만, 이름을 직접 입력하면 신청이 가능했다.
     * 경기 중에는 서로 보이는 예외가 있어 그대로 두면 차단을 우회하는 통로가 된다.</p>
     */
    private static boolean blockedWith(Player a, Player b) {
        if (a == null || b == null) return false;
        var social = com.meteus.MeteusPlugin.getInstance();
        var services = social == null ? null : social.socialServices();
        // 경기 월드 예외와 무관하게 "차단 관계 자체"를 본다.
        return services != null
                && services.friends().isBlockedEither(a.getUniqueId(), b.getUniqueId());
    }

    public void openTargetInput(Player player) {
        com.meteus.gui.PlayerRequestInput.open(plugin, player, "듀얼 신청",
                target -> !blockedWith(player, target) && ffa.isAvailableForDuel(target),
                input -> executeForPlayer(player, new String[]{input}),
                () -> new com.meteus.gui.MainMenu(gui, player).open(player));
    }

    private void sendHelp(Player player) {
        player.sendMessage(Text.mini("<aqua>듀얼 명령어</aqua><newline>"
                + "<white>/duel</white> <gray>상대 선택</gray><newline>"
                + "<white>/duel " + Text.escape("<플레이어>") + " [킷]</white> <gray>듀얼 신청</gray><newline>"
                + "<white>/duel 수락 [플레이어]</white> <gray>신청 수락</gray><newline>"
                + "<white>/duel 거절 [플레이어]</white> <gray>신청 거절</gray>"));
    }

    @Override
    public Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
        if (args.length == 0 || args.length == 1) {
            String prefix = (args.length == 1) ? args[0].toLowerCase() : "";
            List<String> list = new ArrayList<>();
            if ("accept".startsWith(prefix)) list.add("accept");
            if ("수락".startsWith(prefix)) list.add("수락");
            if ("deny".startsWith(prefix)) list.add("deny");
            if ("거절".startsWith(prefix)) list.add("거절");
            if ("decline".startsWith(prefix)) list.add("decline");

            CommandSender sender = source.getSender();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (sender instanceof Player me) {
                    if (p.equals(me)) continue;
                    if (blockedWith(me, p)) continue;
                }
                if (p.getName().toLowerCase().startsWith(prefix)) {
                    list.add(p.getName());
                }
            }
            return list;
        }

        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            String prefix = args[1].toLowerCase();
            if (sub.equals("accept") || sub.equals("수락") || sub.equals("deny") || sub.equals("거절") || sub.equals("decline")) {
                List<String> challengers = new ArrayList<>();
                CommandSender sender = source.getSender();
                if (sender instanceof Player player) {
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if (blockedWith(player, p)) continue;
                        if (ffa.getChallenges().getIncomingChallenge(player.getUniqueId(), p.getUniqueId()) != null) {
                            if (p.getName().toLowerCase().startsWith(prefix)) {
                                challengers.add(p.getName());
                            }
                        }
                    }
                }
                return challengers;
            } else {
                // Kit name completions
                List<String> kits = new ArrayList<>();
                for (Kit k : registry.getKits()) {
                    if (k.id().toLowerCase().startsWith(prefix)) kits.add(k.id());
                    // 한글 표시 이름으로도 입력/완성할 수 있게 한다.
                    String name = k.displayName();
                    if (name != null && !name.equalsIgnoreCase(k.id())
                            && name.toLowerCase().startsWith(prefix) && !kits.contains(name)) {
                        kits.add(name);
                    }
                }
                return kits;
            }
        }

        return Collections.emptyList();
    }
}
