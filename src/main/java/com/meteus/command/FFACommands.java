package com.meteus.command;

import com.meteus.game.FFAManager;
import com.meteus.gui.GuiServices;
import com.meteus.gui.KitSelectorMenu;
import com.meteus.gui.MainMenu;
import com.meteus.gui.StatsMenu;
import com.meteus.util.Text;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public final class FFACommands {

    private static final Map<UUID, Long> BOOST_COOLDOWNS = new ConcurrentHashMap<>();



    public static void clearCooldown(UUID uuid) {
        if (uuid != null) BOOST_COOLDOWNS.remove(uuid);
    }

    public static long getLastBoostTime(UUID uuid) {
        return uuid != null ? BOOST_COOLDOWNS.getOrDefault(uuid, 0L) : 0L;
    }

    public static void setLastBoostTime(UUID uuid, long time) {
        if (uuid != null) BOOST_COOLDOWNS.put(uuid, time);
    }

    private FFACommands() {}

    public static void register(JavaPlugin plugin, GuiServices gui, FFAManager ffa, com.meteus.kit.KitRegistry registry,
                                com.meteus.arena.ArenaService arena,
                                com.meteus.lobby.LobbyService lobbyService,
                                com.meteus.uhc.UHCService uhcService,
                                com.meteus.pot.POTService potService,
                                com.meteus.ranked.RankedService rankedService,
                                com.meteus.combat.CombatTagService combatTagService,
                                com.meteus.npc.NpcService npcService) {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            var registrar = event.registrar();
            // /kit · /킷 → 킷 커스터마이징 (개인별 배치 편집)
            registrar.register("킷", "킷 배치 커스터마이징 (개인별)", List.of("kit", "커스텀", "customize"),
                    player(p -> {
                        String blocked = ffa.customizeRestriction(p, "킷을 편집할");
                        if (blocked != null) {
                            p.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                            return;
                        }
                        new com.meteus.gui.KitCustomizeSelectMenu(gui, p).open(p);
                    }));
            // 기존 /kit 계열 이름은 킷 선택 메뉴로 이동.
            registrar.register("킷메뉴", "킷 선택 메뉴 열기", List.of("kitmenu", "kits", "킷목록"),
                    player(p -> {
                        String blocked = ffa.actionRestriction(p, "킷 메뉴를 열", false);
                        if (blocked != null) {
                            p.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                            return;
                        }
                        new KitSelectorMenu(gui, p).open(p);
                    }));
            registrar.register("menu", "메인 메뉴 열기", List.of("메뉴"),
                    player(p -> {
                        String blocked = ffa.actionRestriction(p, "메뉴를 열", false);
                        if (blocked != null) {
                            p.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                            return;
                        }
                        new MainMenu(gui, p).open(p);
                    }));
            registrar.register("m", "플레이어에게 귓속말 전송", List.of(), new WhisperCommand(plugin));
            registrar.register("hub", "로비 스폰으로 돌아가기", List.of("spawn", "leave", "lobby", "로비", "l"),
                    player(p -> {
                        String blocked = ffa.actionRestriction(p, "로비로 이동할", true);
                        if (blocked != null) {
                            p.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                            return;
                        }
                        if (ffa.isSpectating(p)) ffa.exitSpectateOnLeave(p);
                        if (lobbyService != null) lobbyService.teleportToLobby(p);
                        else if (!ffa.isInFight(p)) ffa.returnToHub(p);
                    }));
            registrar.register("games", "게임 모드 선택 메뉴", List.of("game", "모드"),
                    player(p -> {
                        String blocked = ffa.actionRestriction(p, "메뉴를 열", false);
                        if (blocked != null) {
                            p.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                            return;
                        }
                        new com.meteus.gui.GameSelectorMenu(lobbyService, uhcService, potService, rankedService, ffa, combatTagService, p).open(p);
                    }));
            registrar.register("ffa", "1v1 연습장 아레나 허브 입장", List.of("연습장", "연습"),
                    player(p -> {
                        String blocked = ffa.actionRestriction(p, "연습장으로 이동할", true);
                        if (blocked != null) {
                            p.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                            return;
                        }
                        if (ffa.isSpectating(p)) ffa.exitSpectateOnLeave(p);
                        ffa.enterPractice(p);
                    }));
            registrar.register("uhc", "오픈월드 UHC 난투장 입장 (/uhc reset: 관리자 맵 복구)",
                    List.of("난투장", "난투"), new BasicCommand() {
                        @Override
                        public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
                            if (!(source.getSender() instanceof Player p)) {
                                source.getSender().sendMessage(Text.auto("§c플레이어만 사용할 수 있습니다."));
                                return;
                            }
                            if (args.length > 0 && args[0].equalsIgnoreCase("reset")) {
                                if (!p.isOp() && !p.hasPermission("meteus.admin")) {
                                    p.sendMessage(Text.mini("<red>권한이 없습니다.</red>"));
                                    return;
                                }
                                if (uhcService == null) {
                                    p.sendMessage(Text.mini("<red>UHC 서비스가 준비되지 않았습니다.</red>"));
                                    return;
                                }
                                uhcService.resetUhcMap();
                                return;
                            }
                            String blocked = ffa.actionRestriction(p, "난투장으로 이동할", false);
                            if (blocked != null) {
                                p.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                                return;
                            }
                            if (uhcService != null) uhcService.joinUhc(p);
                        }
                    });
            registrar.register("kitadmin", "관리자 킷 설정 GUI",
                    List.of(), new KitAdminCommand(gui, arena));
            registrar.register("pot", "POT 아레나 입장 (DPOT)", List.of("포션"),
                    player(p -> {
                        String blocked = ffa.actionRestriction(p, "POT으로 이동할", false);
                        if (blocked != null) {
                            p.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                            return;
                        }
                        if (potService != null) potService.joinPot(p);
                    }));
            registrar.register("랭크", "mctiers 1v1 랭크전", List.of("ranked", "랭크전", "rank"),
                    new RankedCommand(rankedService));
            registrar.register("spectate", "관전 모드 토글", List.of("spec"),
                    player(p -> {
                        String blocked = ffa.actionRestriction(p, "관전 모드를 전환할", true);
                        if (blocked != null) {
                            p.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                            return;
                        }
                        ffa.toggleSpectate(p);
                    }));
            registrar.register("stats", "내 전적과 매치 기록 보기", List.of("전적", "history", "기록"),
                    player(p -> StatsMenu.open(gui, p)));
            registrar.register("duel", "1v1 듀얼 신청 및 관리", List.of("대결", "1v1"),
                    new DuelCommand(plugin, gui, ffa, registry));

            if (npcService != null) {
                registrar.register("hubnpc", "로비 NPC 및 홀로그램 관리", List.of("npc"),
                        new NpcCommand(npcService));
            }

            registrar.register("디스코드", "공식 디스코드 링크 확인", List.of("discord", "dc"),
                    (source, args) -> {
                        source.getSender().sendMessage(Text.mini("<gray>[<color:#5865F2>Discord</color>] 공식 디스코드: <click:open_url:'https://discord.gg/HgA3KrC4Z'><hover:show_text:'<gray>클릭하여 디스코드 링크 열기</gray>'><aqua><u>https://discord.gg/HgA3KrC4Z</u></aqua></click></gray>"));
                    });
            registrar.register("유튜브", "공식 유튜브 채널 링크 확인", List.of("youtube", "yt"),
                    (source, args) -> {
                        source.getSender().sendMessage(Text.mini("<gray>[<red>YouTube</red>] 공식 유튜브: <click:open_url:'https://www.youtube.com/@%EC%A7%84%EC%A7%9C%EC%A7%80%EC%9D%B8'><hover:show_text:'<gray>클릭하여 유튜브 링크 열기</gray>'><aqua><u>https://www.youtube.com/@%EC%A7%84%EC%A7%9C%EC%A7%80%EC%9D%B8</u></aqua></click></gray>"));
                    });

        });
    }

    private static BasicCommand player(Consumer<Player> action) {
        return new BasicCommand() {
            @Override
            public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
                CommandSender sender = source.getSender();
                if (!(sender instanceof Player p)) {
                    sender.sendMessage(Text.auto("§c플레이어만 사용할 수 있습니다."));
                    return;
                }
                action.accept(p);
            }
        };
    }

    public static Vector computeBoostVelocity(Vector dir, float yaw) {
        float safeYaw = (Float.isNaN(yaw) || Float.isInfinite(yaw)) ? 0f : yaw;
        if (dir == null || Double.isNaN(dir.getX()) || Double.isNaN(dir.getY()) || Double.isNaN(dir.getZ())
                || Double.isInfinite(dir.getX()) || Double.isInfinite(dir.getY()) || Double.isInfinite(dir.getZ())) {
            double yawRad = Math.toRadians(safeYaw);
            return new Vector(-Math.sin(yawRad) * 1.75, 0.5, Math.cos(yawRad) * 1.75);
        }
        double dx = dir.getX();
        double dz = dir.getZ();
        double lenSq = dx * dx + dz * dz;
        double vx, vz;
        if (lenSq > 1e-4) {
            double invLen = 1.75 / Math.sqrt(lenSq);
            vx = dx * invLen;
            vz = dz * invLen;
        } else {
            double yawRad = Math.toRadians(safeYaw);
            vx = -Math.sin(yawRad) * 0.2;
            vz = Math.cos(yawRad) * 0.2;
        }
        double vy = Math.max(dir.getY() * 0.8 + 0.5, 0.45);
        if (Double.isNaN(vy) || Double.isInfinite(vy)) {
            vy = 0.5;
        }
        return new Vector(vx, vy, vz);
    }

    /** /m. 사용법 문장은 등록 전에도 이 클래스의 execute 로 검증한다. */
    public static final class WhisperCommand implements BasicCommand {
        private final JavaPlugin plugin;

        public WhisperCommand(JavaPlugin plugin) {
            this.plugin = plugin;
        }

        @Override
        public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
            CommandSender sender = source.getSender();
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Text.auto("§c플레이어만 사용할 수 있습니다."));
                return;
            }
            if (args.length < 2 || args[1].trim().isEmpty()) {
                player.sendMessage(Text.mini("<red>사용법: /m \\<플레이어> \\<메시지></red>"));
                return;
            }
            Player target = Bukkit.getPlayer(args[0]);
            if (target == null) {
                player.sendMessage(Text.mini("<red>접속 중이지 않은 플레이어입니다.</red>"));
                return;
            }
            if (target.equals(player)) {
                player.sendMessage(Text.mini("<red>자기 자신에게 귓속말을 보낼 수 없습니다.</red>"));
                return;
            }
            // 채팅 금지 중에는 귓속말도 막는다(전체/친구/파티 채팅과 동일한 제한).
            com.meteus.staff.MuteService mutes = plugin instanceof com.meteus.MeteusPlugin wh
                    ? wh.muteService() : null;
            if (mutes != null && mutes.isMuted(player.getUniqueId())) {
                mutes.notifyMuted(player);
                return;
            }
            String msgContent = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
            com.meteus.listener.CommandBlockListener.sendPrivateMessage(player, target, msgContent);
        }

        @Override
        public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
            if (args.length <= 1) {
                String prefix = args.length == 1 ? args[0].toLowerCase() : "";
                CommandSender sender = source.getSender();
                return Bukkit.getOnlinePlayers().stream()
                        .filter(p -> !(sender instanceof Player me && p.equals(me)))
                        .map(Player::getName)
                        .filter(name -> name.toLowerCase().startsWith(prefix))
                        .toList();
            }
            return List.of();
        }
    }
}
