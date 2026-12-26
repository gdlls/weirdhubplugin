package com.meteus.command;

import com.meteus.npc.HubNpc;
import com.meteus.npc.NpcService;
import com.meteus.npc.NpcSkins;
import com.meteus.npc.NpcType;
import com.meteus.util.Text;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

public final class NpcCommand implements BasicCommand {

    private final NpcService npcService;

    public NpcCommand(NpcService npcService) {
        this.npcService = npcService;
    }

    @Override
    public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
        CommandSender sender = source.getSender();
        if (!sender.isOp() && !sender.hasPermission("meteus.admin")) {
            sender.sendMessage(Text.mini("<red>권한이 없습니다.</red>"));
            return;
        }

        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender);
            return;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "spawn", "create" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Text.auto("§c플레이어만 NPC를 생성할 수 있습니다."));
                    return;
                }
                if (args.length < 2) {
                    player.sendMessage(Text.auto("§c사용법: /hubnpc spawn <POT|난투장|랭크전|연습장|수중전|전적> [id]"));
                    return;
                }
                NpcType type = NpcType.match(args[1]);
                if (type == null) {
                    player.sendMessage(Text.auto("§c알 수 없는 NPC 타입입니다. (POT, 난투장, 랭크전, 연습장, 수중전, 전적 중 선택)"));
                    return;
                }
                String defaultId = switch (type) {
                    case POT -> "pot";
                    case UNDERWATER -> "수중전";
                    case FIELDFIGHT -> "난투장";
                    case DUEL -> "랭크전";
                    case FFA -> "연습장";
                    case STATS -> "전적";
                };
                String id = (args.length >= 3) ? args[2].toLowerCase(Locale.ROOT) : defaultId;
                Location loc = player.getLocation();
                HubNpc npc = npcService.createNpc(id, type, loc);
                if (npc != null) {
                    player.sendMessage(Text.auto("§aNPC '" + id + "' (" + defaultId + ") 생성이 완료되었습니다!"));
                }
            }
            case "remove", "delete" -> {
                if (args.length < 2) {
                    sender.sendMessage(Text.auto("§c사용법: /hubnpc remove <id>"));
                    return;
                }
                String id = args[1].toLowerCase(Locale.ROOT);
                boolean ok = npcService.removeNpc(id);
                if (ok) {
                    sender.sendMessage(Text.auto("§aNPC '" + id + "' 제거가 완료되었습니다."));
                } else {
                    sender.sendMessage(Text.auto("§c해당 ID의 NPC를 찾을 수 없습니다: " + id));
                }
            }
            case "removeall" -> {
                npcService.removeAllNpcs();
                sender.sendMessage(Text.auto("§a모든 NPC를 제거하였습니다."));
            }
            case "list" -> {
                Collection<HubNpc> all = npcService.getAllNpcs();
                sender.sendMessage(Text.auto("§6=== 활성 NPC 목록 (" + all.size() + "개) ==="));
                for (HubNpc n : all) {
                    Location l = n.location();
                    String locStr = (l != null && l.getWorld() != null)
                            ? String.format("%s: %.1f, %.1f, %.1f (yaw: %.0f)", l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw())
                            : "위치 미정";
                    String typeLabel = switch (n.type()) {
                        case POT -> "POT";
                        case UNDERWATER -> "수중전";
                        case FIELDFIGHT -> "난투장";
                        case DUEL -> "랭크전";
                        case FFA -> "연습장";
                        case STATS -> "전적";
                    };
                    sender.sendMessage(Text.auto("§e- §f" + n.id() + " §7[" + typeLabel + "] §8(" + locStr + ")"));
                }
            }
            case "tphere" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Text.auto("§c플레이어만 사용할 수 있습니다."));
                    return;
                }
                if (args.length < 2) {
                    player.sendMessage(Text.auto("§c사용법: /hubnpc tphere <id>"));
                    return;
                }
                String id = args[1].toLowerCase(Locale.ROOT);
                HubNpc npc = npcService.getNpc(id);
                if (npc == null) {
                    player.sendMessage(Text.auto("§c해당 ID의 NPC를 찾을 수 없습니다: " + id));
                    return;
                }
                npc.setLocation(player.getLocation());
                npc.spawn();
                npc.updateHologram(npc.type().getOnlineCount(npcService));
                npcService.syncCitizens(npc);
                npcService.saveNpcs();
                player.sendMessage(Text.auto("§aNPC '" + id + "' 위치를 현재 위치로 이동하였습니다."));
            }
            case "respawn", "reload" -> {
                npcService.purgeOrphanEntities();
                npcService.respawnAll();
                npcService.reloadSkins();
                sender.sendMessage(Text.auto("§a모든 NPC와 홀로그램·스킨을 다시 적용했습니다."));
            }
            case "skin", "skins" -> {
                var skins = npcService.skins();
                sender.sendMessage(Text.auto("§6=== NPC 스킨 상태 ==="));
                for (HubNpc n : npcService.getAllNpcs()) {
                    NpcSkins.Origin origin = skins != null ? skins.originFor(n.type()) : NpcSkins.Origin.MISSING;
                    String requested = skins != null ? skins.requestedName(n.type()) : "";
                    String color = switch (origin) {
                        case BUILTIN, CACHE -> "§a";
                        case PER_VIEWER -> "§b";
                        case FETCHING -> "§e";
                        case MISSING -> "§c";
                    };
                    String nickname = origin == NpcSkins.Origin.PER_VIEWER
                            ? "§b보는 사람 자기 스킨"
                            : (requested.isEmpty() ? "§8(닉네임 없음)" : "§f" + requested);
                    sender.sendMessage(Text.auto("§e- §f" + n.id() + " §7[" + n.type().name() + "] "
                            + nickname + " §8· " + color + origin.label()));
                }
                sender.sendMessage(Text.auto(
                        "§7config.yml 의 §fnpc.skins.<타입>§7 에 닉네임을 넣고 §f/hubnpc reload §7로 적용합니다."));
            }
            default -> sendHelp(sender);
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(Text.auto("§6=== /hubnpc 관리 명령어 ==="));
        sender.sendMessage(Text.auto("§e/hubnpc spawn <POT|난투장|랭크전|연습장|수중전|전적> [id] §7- 현재 위치에 NPC 생성"));
        sender.sendMessage(Text.auto("§e/hubnpc remove <id> §7- 지정 ID의 NPC 삭제"));
        sender.sendMessage(Text.auto("§e/hubnpc removeall §7- 모든 NPC 일괄 삭제"));
        sender.sendMessage(Text.auto("§e/hubnpc list §7- 현재 등록된 NPC 목록 확인"));
        sender.sendMessage(Text.auto("§e/hubnpc tphere <id> §7- NPC를 내 현재 위치로 이동"));
        sender.sendMessage(Text.auto("§e/hubnpc respawn §7- NPC 및 홀로그램 새로고침"));
        sender.sendMessage(Text.auto("§e/hubnpc skins §7- NPC별 스킨(닉네임) 상태 확인"));
    }

    @Override
    public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return List.of("spawn", "remove", "removeall", "list", "tphere", "respawn", "reload", "skins").stream()
                    .filter(s -> s.startsWith(prefix))
                    .toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("spawn") || args[0].equalsIgnoreCase("create"))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return List.of("POT", "난투장", "랭크전", "연습장", "수중전", "전적").stream()
                    .filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("remove") || args[0].equalsIgnoreCase("tphere"))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> ids = new ArrayList<>();
            for (HubNpc n : npcService.getAllNpcs()) {
                if (n.id().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    ids.add(n.id());
                }
            }
            return ids;
        }
        return List.of();
    }
}
