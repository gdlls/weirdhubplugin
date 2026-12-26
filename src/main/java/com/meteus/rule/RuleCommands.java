package com.meteus.rule;

import com.meteus.MeteusPlugin;
import com.meteus.util.Text;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class RuleCommands {

    private RuleCommands() {}

    public static void register(MeteusPlugin plugin, RuleService ruleService) {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            var registrar = event.registrar();

            // 1. /규칙 (/rules, /rule)
            registrar.register("rules", "서버 이용 규칙 확인", List.of("규칙", "rule"), new BasicCommand() {
                @Override
                public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
                    CommandSender sender = source.getSender();

                    if (args.length > 0) {
                        String sub = args[0].toLowerCase();
                        if (sub.equals("reload")) {
                            if (!sender.isOp() && !sender.hasPermission("meteus.admin")) {
                                sender.sendMessage(Text.mini("<red>권한이 없습니다.</red>"));
                                return;
                            }
                            ruleService.reload();
                            sender.sendMessage(Text.mini("<green>[규칙] config.yml 규칙 및 디스코드 설정을 성공적으로 리로드하였습니다.</green>"));
                            return;
                        }

                        if (sub.equals("reset")) {
                            if (!sender.isOp() && !sender.hasPermission("meteus.admin")) {
                                sender.sendMessage(Text.mini("<red>권한이 없습니다.</red>"));
                                return;
                            }
                            if (args.length < 2) {
                                sender.sendMessage(Text.mini("<red>사용법: /규칙 reset \\<플레이어></red>"));
                                return;
                            }
                            Player target = com.meteus.social.PartyService.onlineIgnoreCase(args[1]);
                            if (target == null) {
                                sender.sendMessage(Text.mini("<red>접속 중인 플레이어를 찾을 수 없습니다: " + Text.escape(args[1]) + "</red>"));
                                return;
                            }
                            ruleService.reset(target.getUniqueId());
                            sender.sendMessage(Text.mini("<yellow>[규칙] " + Text.escape(target.getName()) + " 님의 규칙 동의 상태를 초기화(재동의 요구)하였습니다.</yellow>"));
                            return;
                        }

                        if (sub.equals("gui")) {
                            if (sender instanceof Player p) {
                                if (!ruleService.config().isEnabled()) {
                                    p.sendMessage(Text.mini("<gray>현재 규칙 동의 기능이 비활성화되어 있습니다.</gray>"));
                                    return;
                                }
                                ruleService.openGui(p);
                            } else {
                                sender.sendMessage(Text.auto("§c플레이어만 GUI를 열 수 있습니다."));
                            }
                            return;
                        }
                    }

                    if (sender instanceof Player p) {
                        ruleService.sendRules(p);
                    } else {
                        sender.sendMessage(Text.auto(ruleService.config().getRulesHeader()));
                        for (int i = 0; i < ruleService.config().getRulesList().size(); i++) {
                            sender.sendMessage((i + 1) + ". " + ruleService.config().getRulesList().get(i));
                        }
                        sender.sendMessage(Text.auto(ruleService.config().getRulesFooter()));
                    }
                }

                @Override
                public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
                    CommandSender sender = source.getSender();
                    boolean isAdmin = sender.isOp() || sender.hasPermission("meteus.admin");
                    if (args.length <= 1) {
                        List<String> list = new ArrayList<>();
                        list.add("gui");
                        if (isAdmin) {
                            list.add("reload");
                            list.add("reset");
                        }
                        return list.stream()
                                .filter(s -> args.length == 0 || s.startsWith(args[0].toLowerCase()))
                                .toList();
                    } else if (args.length == 2 && args[0].equalsIgnoreCase("reset") && isAdmin) {
                        return Bukkit.getOnlinePlayers().stream()
                                .map(Player::getName)
                                .filter(name -> name.toLowerCase().startsWith(args[1].toLowerCase()))
                                .toList();
                    }
                    return List.of();
                }
            });

            // 2. /동의 (/agree, /accept, /규칙동의)
            registrar.register("agree", "서버 이용 규칙에 동의합니다", List.of("동의", "accept", "규칙동의"), new BasicCommand() {
                @Override
                public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
                    CommandSender sender = source.getSender();
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage(Text.auto("§c플레이어만 동의 명령어를 사용할 수 있습니다."));
                        return;
                    }
                    ruleService.accept(player);
                }
            });

            // 3. /디스코드 (/discord)
            registrar.register("discord", "공식 디스코드 서버 링크 확인", List.of("디스코드"), new BasicCommand() {
                @Override
                public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
                    CommandSender sender = source.getSender();
                    if (sender instanceof Player player) {
                        ruleService.sendDiscord(player);
                    } else {
                        sender.sendMessage("디스코드 링크: " + ruleService.config().getDiscordUrl());
                    }
                }
            });

            // 4. /유튜브 (/youtube, /yt)
            registrar.register("youtube", "공식 유튜브 채널 링크 확인", List.of("유튜브", "yt"), new BasicCommand() {
                @Override
                public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
                    CommandSender sender = source.getSender();
                    if (sender instanceof Player player) {
                        ruleService.sendYoutube(player);
                    } else {
                        sender.sendMessage("유튜브 링크: " + ruleService.config().getYoutubeUrl());
                    }
                }
            });
        });
    }
}
