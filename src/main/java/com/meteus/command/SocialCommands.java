package com.meteus.command;

import com.meteus.battle.PartyBattleService;
import com.meteus.gui.FriendAddMenu;
import com.meteus.gui.FriendMenu;
import com.meteus.gui.PartyBattleMenu;
import com.meteus.gui.PartyMenu;
import com.meteus.kit.Kit;
import com.meteus.social.FriendService;
import com.meteus.social.Party;
import com.meteus.social.PartyService;
import com.meteus.social.SocialChatService;
import com.meteus.social.SocialServices;
import com.meteus.social.SocialText;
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
import java.util.UUID;

/**
 * 친구·파티·팀전 명령어.
 *
 * <ul>
 *   <li>{@code /friend} ({@code /f}, {@code /친구}) — 친구 메뉴, 요청/수락/거절, 삭제, 차단, 친구 채팅</li>
 *   <li>{@code /party} ({@code /p}, {@code /파티}) — 파티 생성/초대/수락/나가기/추방/위임/공개/참가, 파티 채팅</li>
 *   <li>{@code /pb} ({@code /partybattle}, {@code /팀전}) — 팀전(랜덤 팀전 · 파티 대항전 · 리그전)</li>
 *   <li>{@code /ch} ({@code /채팅}) — 채팅 채널 전환(전체/친구/파티)</li>
 * </ul>
 *
 * <p>인자가 없으면 각각 GUI 가 열린다. 하위 명령어는 영어와 한국어를 모두 받으며
 * ({@code /파티 초대 스티브} = {@code /party invite Steve}), 별칭·탭 완성·도움말은
 * 전부 {@link SubCommands} 표 하나에서 만들어진다.</p>
 *
 * <p>또한 하위 명령어 자리에 <b>닉네임만</b> 써도 동작한다:
 * {@code /친구 스티브} = 친구 요청, {@code /파티 스티브} = (필요하면 파티를 만든 뒤) 초대.</p>
 */
public final class SocialCommands {

    /** 적은 킷 이름이 이긴다. 비어 있으면 고른 킷, 그것도 없으면 기본 킷이다. */
    public static String battleKitQuery(String argument, String selectedKitId, String defaultKitId) {
        if (argument != null && !argument.isBlank()) return argument.trim();
        if (selectedKitId != null && !selectedKitId.isBlank()) return selectedKitId;
        return (defaultKitId == null || defaultKitId.isBlank()) ? "SWORD" : defaultKitId;
    }

    private SocialCommands() {}

    public static void register(JavaPlugin plugin, SocialServices services) {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            var registrar = event.registrar();
            registrar.register("friend", "친구 메뉴 및 친구 관리", List.of("f", "친구"),
                    new FriendCommand(services));
            registrar.register("party", "파티 메뉴 및 파티 관리", List.of("p", "파티"),
                    new PartyCommand(services));
            registrar.register("pb", "팀전(내전 · 대항전 · 리그전)",
                    List.of("partybattle", "팀전", "파티전", "파티배틀"),
                    new BattleCommand(services));
            registrar.register("ch", "채팅 채널 전환 (전체/친구/파티)", List.of("채팅", "챗"),
                    new ChannelCommand(services));
            registrar.register("ignore", "플레이어 차단 — 채팅 · 귓속말 · 친구 요청 · 파티 초대",
                    List.of("차단", "무시"),
                    new IgnoreCommand(services));
        });
    }

    // ==================================================================
    // 공통
    // ==================================================================

    private abstract static class PlayerOnlyCommand implements BasicCommand {
        @Override
        public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
            CommandSender sender = source.getSender();
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Text.auto("§c플레이어만 사용할 수 있습니다."));
                return;
            }
            run(player, args);
        }

        abstract void run(Player player, String[] args);

        @Override
        public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
            return List.of();
        }
    }

    private static Collection<String> onlineNames(String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(java.util.Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().toLowerCase(java.util.Locale.ROOT).startsWith(lower)) out.add(p.getName());
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private static String arg(String[] args, int index) {
        return args.length > index ? args[index] : null;
    }

    private static void usage(Player p, String... lines) {
        for (String line : lines) p.sendMessage(Text.mini(line));
    }

    /**
     * 모르는 하위 명령어 처리: 안내 → 오타 제안 → 도움말 전체.
     * 무엇이 틀렸는지 알려주고 바로 쓸 수 있는 목록까지 보여주는 쪽이 안내 한 줄보다 낫다.
     */
    private static void unknownCommand(Player p, String raw, SubCommands subs,
                                       java.util.function.Function<String, Component> prefix,
                                       Runnable help) {
        String token = raw == null || raw.isBlank() ? "(없음)" : Text.escape(raw);
        p.sendMessage(prefix.apply("<red>알 수 없는 명령어입니다: </red><white>" + token + "</white>"));
        String guess = subs.nearest(raw);
        if (guess != null) {
            p.sendMessage(prefix.apply("<gray>혹시 </gray><yellow>" + Text.escape(guess)
                    + "</yellow><gray> 를 찾으셨나요?</gray>"));
        }
        help.run();
    }

    /** 접속 중인 플레이어를 대소문자 구분 없이 찾는다(닉네임 타이핑 편의). */
    private static Player onlineIgnoreCase(String name) {
        if (name == null || name.isBlank()) return null;
        Player exact = Bukkit.getPlayerExact(name);
        if (exact != null) return exact;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().equalsIgnoreCase(name)) return p;
        }
        return null;
    }

    // ==================================================================
    // /friend
    // ==================================================================

    static final class FriendCommand extends PlayerOnlyCommand {

        /** 영어/한국어 별칭 표. 도움말·탭 완성·오타 제안이 모두 여기서 나온다. */
        static final SubCommands SUBS = SubCommands.of()
                .add("menu", "메뉴", "", "친구 메뉴 열기", "gui")
                .add("add", "추가", "[닉네임]", "친구 요청 보내기 (닉네임 생략 시 목록에서 고르기)", "request", "요청")
                .add("accept", "수락", "[닉네임]", "받은 요청 수락 (생략 시 가장 최근 요청)", "a", "승낙")
                .add("deny", "거절", "[닉네임]", "받은 요청 거절", "reject", "d")
                .add("cancel", "취소", "[닉네임]", "보낸 요청 취소")
                .add("remove", "삭제", "[닉네임]", "친구 삭제", "delete", "del")
                .add("list", "목록", "", "채팅창에 친구 목록 보기")
                .add("block", "차단", "[닉네임]", "차단 (요청 · 파티 초대 차단)")
                .add("unblock", "해제", "[닉네임]", "차단 해제")
                .add("chat", "채팅", "", "친구 전용 채팅 켜기/끄기")
                .add("help", "도움말", "", "명령어 목록 보기", "?", "명령어");

        private final SocialServices s;

        FriendCommand(SocialServices s) { this.s = s; }

        @Override
        void run(Player p, String[] args) {
            if (args.length == 0) {
                FriendMenu.open(s, p);
                return;
            }
            String raw = args[0];
            // "/친구 스티브" 처럼 닉네임만 써도 곧바로 친구 요청이 되게 한다.
            if (!SUBS.isKnown(raw)) {
                if (args.length == 1 && FriendService.resolveUuid(raw) != null) {
                    report(p, s.friends().request(p, raw));
                } else {
                    unknown(p, raw);
                }
                return;
            }
            String sub = SUBS.resolve(raw);
            String name = arg(args, 1);

            switch (sub) {
                case "menu" -> FriendMenu.open(s, p);
                case "add" -> {
                    if (name == null) {
                        new FriendAddMenu(s, p).open(p);
                        return;
                    }
                    report(p, s.friends().request(p, name));
                }
                case "accept" -> report(p, s.friends().accept(p, name));
                case "deny" -> report(p, s.friends().deny(p, name));
                case "cancel" -> {
                    if (name == null) {
                        usage(p, "<red>사용법: </red><white>/친구 취소 [닉네임]</white>");
                        return;
                    }
                    UUID id = FriendService.resolveUuid(name);
                    if (id == null) {
                        p.sendMessage(SocialText.friend("<red>해당 플레이어를 찾을 수 없습니다.</red>"));
                        return;
                    }
                    FriendService.Outcome out = s.friends().cancel(p, id);
                    p.sendMessage(SocialText.friend(out.success()
                            ? "<white>" + Text.escape(out.target()) + "</white><gray>님에게 보낸 요청을 취소했습니다.</gray>"
                            : "<red>대기 중인 요청이 없습니다.</red>"));
                }
                case "remove" -> {
                    if (name == null) {
                        usage(p, "<red>사용법: </red><white>/친구 삭제 [닉네임]</white>");
                        return;
                    }
                    UUID id = FriendService.resolveUuid(name);
                    if (id == null) {
                        p.sendMessage(SocialText.friend("<red>해당 플레이어를 찾을 수 없습니다.</red>"));
                        return;
                    }
                    FriendService.Outcome out = s.friends().remove(p, id);
                    p.sendMessage(SocialText.friend(out.success()
                            ? "<white>" + Text.escape(out.target()) + "</white><gray>님을 친구 목록에서 삭제했습니다.</gray>"
                            : "<red>친구 목록에 없는 플레이어입니다.</red>"));
                }
                case "block" -> {
                    if (name == null) {
                        usage(p, "<red>사용법: </red><white>/친구 차단 [닉네임]</white>");
                        return;
                    }
                    FriendService.Outcome out = s.friends().block(p, name);
                    p.sendMessage(SocialText.friend(out.success()
                            ? "<white>" + Text.escape(out.target())
                              + "</white><gray>님을 차단했습니다. 채팅 · 귓속말이 보이지 않고,"
                              + " 서로의 모습도 보이지 않습니다.</gray>"
                            : "<red>차단하지 못했습니다.</red>"));
                    if (out.success()) s.visibility().refreshAll();
                }
                case "unblock" -> {
                    if (name == null) {
                        usage(p, "<red>사용법: </red><white>/친구 해제 [닉네임]</white>");
                        return;
                    }
                    FriendService.Outcome out = s.friends().unblock(p, name);
                    p.sendMessage(SocialText.friend(out.success()
                            ? "<white>" + Text.escape(out.target()) + "</white><gray>님의 차단을 해제했습니다.</gray>"
                            : "<red>차단 목록에 없는 플레이어입니다.</red>"));
                    if (out.success()) s.visibility().refreshAll();
                }
                case "list" -> {
                    printList(p);
                }
                case "chat" -> {
                    SocialChatService.Channel next = s.chat().toggle(p, SocialChatService.Channel.FRIEND);
                    SocialChatService.announceChannel(p, next);
                }
                case "help" -> help(p);
                default -> unknown(p, sub);
            }
        }

        private void unknown(Player p, String raw) {
            unknownCommand(p, raw, SUBS, SocialText::friend, () -> help(p));
        }

        private void report(Player p, FriendService.Outcome outcome) {
            p.sendMessage(SocialText.friend(FriendAddMenu.describe(outcome)));
            p.playSound(p, outcome.success() ? Sound.ENTITY_ITEM_PICKUP : Sound.ENTITY_VILLAGER_NO, 0.7f, 1.2f);
        }

        private void printList(Player p) {
            List<FriendService.Friend> list = s.friends().friendsOf(p.getUniqueId());
            p.sendMessage(Text.mini(SocialText.FRIEND_PREFIX + "<white><bold>친구 " + list.size() + "명</bold></white>"));
            if (list.isEmpty()) {
                p.sendMessage(Text.mini("  <gray>아직 친구가 없습니다. </gray><white>/친구 추가 [닉네임]</white>"));
                return;
            }
            for (FriendService.Friend f : list) {
                p.sendMessage(Text.mini("  " + (FriendService.isOnline(f.uuid()) ? "<green>●</green>" : "<dark_gray>●</dark_gray>")
                        + " <white>" + Text.escape(f.name()) + "</white>"));
            }
            int incoming = s.friends().incomingOf(p.getUniqueId()).size();
            int outgoing = s.friends().outgoingOf(p.getUniqueId()).size();
            p.sendMessage(Text.mini("  <dark_gray>받은 요청 " + incoming + " · 보낸 요청 " + outgoing + "</dark_gray>"));
        }

        private void help(Player p) {
            p.sendMessage(Text.mini("<dark_gray>────────── <aqua><bold>친구 명령어</bold></aqua> ──────────</dark_gray>"));
            usage(p, SUBS.helpLines("친구").toArray(new String[0]));
            usage(p, "<dark_gray>닉네임만 써도 됩니다. </dark_gray><white>/친구 스티브</white>"
                    + "<dark_gray> = 친구 요청</dark_gray>");
        }

        @Override
        public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
            if (args.length <= 1) {
                return SUBS.completion(args.length == 1 ? args[0] : "");
            }
            if (args.length == 2) {
                String sub = SUBS.resolve(args[0]);
                if (sub.equals("accept") || sub.equals("deny")) {
                    Player me = source.getSender() instanceof Player p ? p : null;
                    if (me != null) {
                        List<String> out = new ArrayList<>();
                        String prefix = args[1].toLowerCase(java.util.Locale.ROOT);
                        for (FriendService.Request r : s.friends().incomingOf(me.getUniqueId())) {
                            if (r.name() != null && r.name().toLowerCase(java.util.Locale.ROOT).startsWith(prefix)) {
                                out.add(r.name());
                            }
                        }
                        if (!out.isEmpty()) return out;
                    }
                }
                return onlineNames(args[1]);
            }
            return List.of();
        }
    }

    // ==================================================================
    // /party
    // ==================================================================

    static final class PartyCommand extends PlayerOnlyCommand {

        /** 영어/한국어 별칭 표. 도움말·탭 완성·오타 제안이 모두 여기서 나온다. */
        static final SubCommands SUBS = SubCommands.of()
                .add("menu", "메뉴", "", "파티 메뉴 열기", "gui")
                .add("create", "생성", "", "파티 만들기", "new", "만들기")
                .add("invite", "초대", "[닉네임]", "파티원 초대 (파티장)", "inv")
                .add("join", "참가", "[파티장]", "공개 파티 참가", "입장")
                .add("accept", "수락", "", "받은 초대 수락", "승낙")
                .add("deny", "거절", "", "받은 초대 거절", "reject")
                .add("leave", "나가기", "", "파티 나가기 (파티장이 나가면 해산)", "탈퇴", "quit")
                .add("kick", "추방", "[닉네임]", "파티원 추방 (파티장)", "강퇴")
                .add("transfer", "위임", "[닉네임]", "파티장 넘겨주기 (파티장)", "leader")
                .add("public", "공개", "", "공개 파티로 전환 (누구나 참가)", "open")
                .add("private", "비공개", "", "비공개 파티로 전환", "close")
                .add("info", "정보", "", "파티 상태 보기", "상태")
                .add("disband", "해산", "", "파티 해산 (파티장)", "해체")
                .add("battle", "팀전", "[하위명령]", "팀전 메뉴 (/pb 와 동일)", "전투", "배틀")
                .add("chat", "채팅", "", "파티 전용 채팅 켜기/끄기")
                .add("help", "도움말", "", "명령어 목록 보기", "?", "명령어");

        private final SocialServices s;

        PartyCommand(SocialServices s) { this.s = s; }

        @Override
        void run(Player p, String[] args) {
            if (args.length == 0) {
                new PartyMenu(s, p).open(p);
                return;
            }
            String raw = args[0];
            // "/파티 스티브" 처럼 닉네임만 써도 초대가 되게(파티가 없으면 만들어 준다).
            if (!SUBS.isKnown(raw)) {
                Player target = args.length == 1 ? onlineIgnoreCase(raw) : null;
                if (target != null) {
                    inviteFlow(p, target.getName());
                } else {
                    unknown(p, raw);
                }
                return;
            }
            String sub = SUBS.resolve(raw);
            String name = arg(args, 1);

            switch (sub) {
                case "menu" -> new PartyMenu(s, p).open(p);
                case "create" -> {
                    PartyService.Outcome out = s.parties().create(p);
                    if (!out.success()) {
                        p.sendMessage(SocialText.party("<red>이미 파티에 속해 있습니다. </red><gray>/파티 정보</gray>"));
                    }
                }
                case "invite" -> {
                    if (name == null) {
                        usage(p, "<red>사용법: </red><white>/파티 초대 [닉네임]</white>");
                        return;
                    }
                    inviteFlow(p, name);
                }
                case "join" -> {
                    // /파티 참가 [파티장] = 공개 파티 참가 (초대 수락은 /파티 수락)
                    if (name == null) {
                        usage(p, "<red>사용법: </red><white>/파티 참가 [파티장]</white>",
                                "<gray>공개 파티 목록은 </gray><white>/파티</white> <gray>메뉴에서 볼 수 있습니다.</gray>");
                        return;
                    }
                    PartyService.Outcome out = s.parties().joinPublic(p, name);
                    p.sendMessage(SocialText.party(joinMessage(out.status(), name)));
                    p.playSound(p, out.success() ? Sound.ENTITY_PLAYER_LEVELUP : Sound.ENTITY_VILLAGER_NO,
                            0.8f, 1.2f);
                }
                case "accept" -> {
                    PartyService.Outcome out = s.parties().accept(p);
                    p.sendMessage(SocialText.party(acceptMessage(out.status())));
                    p.playSound(p, out.success() ? Sound.ENTITY_PLAYER_LEVELUP : Sound.ENTITY_VILLAGER_NO,
                            0.8f, 1.2f);
                }
                case "deny" -> {
                    PartyService.Outcome out = s.parties().deny(p);
                    p.sendMessage(SocialText.party(out.success()
                            ? "<gray>파티 초대를 거절했습니다.</gray>"
                            : "<red>대기 중인 초대가 없습니다.</red>"));
                }
                case "leave" -> {
                    // 나가기, 해산, 추방은 파티 명단만 바꾼다. 이미 시작된 팀전 로스터는 그 게임이 끝날 때까지 유지된다.
                    PartyService.Outcome out = s.parties().leave(p);
                    if (out.status() == PartyService.Status.LEADER_LEFT_DISBAND) {
                        p.sendMessage(SocialText.party("<gray>파티장으로 나가서 파티가 해산되었습니다.</gray>"));
                    } else if (out.success()) {
                        p.sendMessage(SocialText.party("<gray>파티에서 나왔습니다.</gray>"));
                    } else {
                        p.sendMessage(SocialText.party("<red>파티에 속해 있지 않습니다.</red>"));
                    }
                }
                case "kick" -> {
                    if (name == null) {
                        usage(p, "<red>사용법: </red><white>/파티 추방 [닉네임]</white>");
                        return;
                    }
                    PartyService.Outcome out = s.parties().kick(p, name);
                    p.sendMessage(SocialText.party(kickMessage(out.status(), name)));
                }
                case "transfer" -> {
                    if (name == null) {
                        usage(p, "<red>사용법: </red><white>/파티 위임 [닉네임]</white>");
                        return;
                    }
                    PartyService.Outcome out = s.parties().transfer(p, name);
                    p.sendMessage(SocialText.party(out.success()
                            ? "<white>" + Text.escape(name) + "</white><gray>님에게 파티장을 위임했습니다.</gray>"
                            : transferFail(out.status())));
                }
                case "public" -> {
                    Party party = s.parties().partyOf(p);
                    if (party == null) {
                        p.sendMessage(SocialText.party("<red>파티에 속해 있지 않습니다.</red>"));
                        return;
                    }
                    if (!party.isLeader(p.getUniqueId())) {
                        p.sendMessage(SocialText.party("<red>파티장만 공개 여부를 바꿀 수 있습니다.</red>"));
                        return;
                    }
                    party.setOpen(true);
                    p.sendMessage(SocialText.party("<green>공개 파티로 전환했습니다.</green> <gray>누구나 </gray><white>/파티 참가 "
                            + Text.escape(p.getName()) + "</white><gray> 으로 참가할 수 있습니다.</gray>"));
                }
                case "private" -> {
                    Party party = s.parties().partyOf(p);
                    if (party == null) {
                        p.sendMessage(SocialText.party("<red>파티에 속해 있지 않습니다.</red>"));
                        return;
                    }
                    if (!party.isLeader(p.getUniqueId())) {
                        p.sendMessage(SocialText.party("<red>파티장만 공개 여부를 바꿀 수 있습니다.</red>"));
                        return;
                    }
                    party.setOpen(false);
                    p.sendMessage(SocialText.party("<gray>비공개 파티로 전환했습니다.</gray>"));
                }
                case "info" -> printInfo(p);
                case "disband" -> {
                    Party party = s.parties().partyOf(p);
                    if (party == null) {
                        p.sendMessage(SocialText.party("<red>파티에 속해 있지 않습니다.</red>"));
                        return;
                    }
                    if (!party.isLeader(p.getUniqueId())) {
                        p.sendMessage(SocialText.party("<red>파티장만 해산할 수 있습니다.</red>"));
                        return;
                    }
                    s.parties().disband(party, SocialText.party("<red>파티가 해산되었습니다.</red>"));
                }
                case "battle" -> {
                    // /party battle ... 는 /pb ... 의 별칭 (파티 문맥에서 바로 팀전을 열 수 있게).
                    String[] rest = args.length > 1
                            ? java.util.Arrays.copyOfRange(args, 1, args.length)
                            : new String[0];
                    new BattleCommand(s).run(p, rest);
                }
                case "chat" -> {
                    SocialChatService.Channel next = s.chat().toggle(p, SocialChatService.Channel.PARTY);
                    SocialChatService.announceChannel(p, next);
                }
                case "help" -> help(p);
                default -> unknown(p, sub);
            }
        }

        private void unknown(Player p, String raw) {
            unknownCommand(p, raw, SUBS, SocialText::party, () -> help(p));
        }

        /**
         * 초대 실행. 파티가 없으면 먼저 만들어 준다.
         * 명령줄({@code /파티 초대 X})과 닉네임 단축 입력({@code /파티 X})이 함께 쓴다.
         */
        private void inviteFlow(Player p, String targetName) {
            if (s.parties().partyOf(p) == null) {
                PartyService.Outcome created = s.parties().create(p);
                if (!created.success()) {
                    p.sendMessage(SocialText.party("<red>파티를 만들지 못했습니다.</red>"));
                    return;
                }
                p.sendMessage(SocialText.party("<gray>파티를 만들었습니다. </gray><white>"
                        + Text.escape(targetName) + "</white><gray>님을 초대합니다.</gray>"));
            }
            PartyService.Outcome out = s.parties().invite(p, targetName);
            p.sendMessage(SocialText.party(PartyMenu.describe(out.status(), targetName)));
            p.playSound(p, out.success() ? Sound.ENTITY_ITEM_PICKUP : Sound.ENTITY_VILLAGER_NO, 0.7f, 1.2f);
        }

        private void printInfo(Player p) {
            Party party = s.parties().partyOf(p);
            if (party == null) {
                p.sendMessage(SocialText.party("<gray>파티에 속해 있지 않습니다. </gray><white>/파티 생성</white>"));
                int inv = s.parties().inviteSecondsLeft(p.getUniqueId());
                if (inv > 0) {
                    p.sendMessage(SocialText.party("<yellow>대기 중인 초대가 있습니다 (" + inv + "초 남음) </yellow>"
                            + "<white>/파티 수락</white>"));
                }
                return;
            }
            p.sendMessage(Text.mini(SocialText.PARTY_PREFIX + "<white><bold>파티 정보</bold></white>"));
            p.sendMessage(Text.mini("  <gray>파티장 </gray><white>" + Text.escape(party.leaderName()) + "</white>"));
            p.sendMessage(Text.mini("  <gray>인원 </gray><white>" + party.size() + "명</white>"
                    + " <dark_gray>(접속 " + party.onlineCount() + "명)</dark_gray>"));
            p.sendMessage(Text.mini("  <gray>공개 </gray>" + (party.isOpen()
                    ? "<green>공개</green> <dark_gray>(/파티 참가 " + Text.escape(party.leaderName()) + ")</dark_gray>"
                    : "<red>비공개</red>")));
            StringBuilder members = new StringBuilder();
            for (var e : party.memberNames().entrySet()) {
                if (!members.isEmpty()) members.append("<dark_gray>, </dark_gray>");
                boolean online = FriendService.isOnline(e.getKey());
                members.append(online ? "<green>" : "<gray>").append(Text.escape(e.getValue()));
                if (party.isLeader(e.getKey())) members.append("<gold>★</gold>");
            }
            p.sendMessage(Text.mini("  <gray>멤버 </gray>" + members));
            if (s.battle() != null) {
                String status = s.battle().statusLine(p);
                if (status != null) p.sendMessage(Text.mini("  <gray>팀전 </gray>" + status));
            }
        }

        private static String joinMessage(PartyService.Status status, String target) {
            String n = Text.escape(target == null ? "" : target);
            return switch (status) {
                case OK -> "<white>" + n + "</white><gray>님의 파티에 참가했습니다.</gray>";
                case ALREADY_IN_PARTY -> "<red>이미 파티에 속해 있습니다.</red>";
                case NOT_FOUND -> "<red>해당 파티장의 파티를 찾을 수 없습니다.</red>";
                case NOT_OPEN -> "<red>비공개 파티입니다.</red>";
                case PARTY_FULL -> "<red>파티 인원이 가득 찼습니다.</red>";
                case BLOCKED -> "<red>차단 관계인 파티에는 참가할 수 없습니다.</red>";
                default -> "<red>파티에 참가하지 못했습니다.</red>";
            };
        }

        private static String acceptMessage(PartyService.Status status) {
            return switch (status) {
                case OK -> "<green>파티에 참가했습니다.</green>";
                case NO_INVITE -> "<red>대기 중인 초대가 없습니다.</red>";
                case ALREADY_IN_PARTY -> "<red>이미 파티에 속해 있습니다.</red>";
                case PARTY_FULL -> "<red>파티 인원이 가득 찼습니다.</red>";
                case NOT_FOUND -> "<red>파티가 해산되었습니다.</red>";
                default -> "<red>파티에 참가하지 못했습니다.</red>";
            };
        }

        private static String kickMessage(PartyService.Status status, String target) {
            String n = Text.escape(target == null ? "" : target);
            return switch (status) {
                case OK -> "<white>" + n + "</white><gray>님을 파티에서 추방했습니다.</gray>";
                case NOT_IN_PARTY -> "<red>파티에 속해 있지 않습니다.</red>";
                case NOT_LEADER -> "<red>파티장만 추방할 수 있습니다.</red>";
                case TARGET_NOT_MEMBER -> "<red>해당 플레이어는 파티원이 아닙니다.</red>";
                case SELF -> "<red>자기 자신은 추방할 수 없습니다.</red>";
                default -> "<red>추방하지 못했습니다.</red>";
            };
        }

        private static String transferFail(PartyService.Status status) {
            return switch (status) {
                case NOT_IN_PARTY -> "<red>파티에 속해 있지 않습니다.</red>";
                case NOT_LEADER -> "<red>파티장만 위임할 수 있습니다.</red>";
                case TARGET_NOT_MEMBER -> "<red>해당 플레이어는 파티원이 아닙니다.</red>";
                case NO_CHANGE -> "<red>이미 파티장입니다.</red>";
                default -> "<red>위임하지 못했습니다.</red>";
            };
        }

        private void help(Player p) {
            p.sendMessage(Text.mini("<dark_gray>────────── <#55FFFF><bold>파티 명령어</bold></#55FFFF> ──────────</dark_gray>"));
            usage(p, SUBS.helpLines("파티").toArray(new String[0]));
            usage(p, "<dark_gray>닉네임만 써도 됩니다. </dark_gray><white>/파티 스티브</white>"
                    + "<dark_gray> = 파티 만들기 + 초대</dark_gray>");
        }

        @Override
        public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
            if (args.length <= 1) {
                return SUBS.completion(args.length == 1 ? args[0] : "");
            }
            if (args.length == 2) {
                String sub = SUBS.resolve(args[0]);
                if (sub.equals("join")) {
                    java.util.UUID me = source.getSender() instanceof Player p ? p.getUniqueId() : null;
                    List<String> out = new ArrayList<>();
                    String prefix = args[1].toLowerCase(java.util.Locale.ROOT);
                    for (Party party : s.parties().openParties(me)) {
                        String leader = party.leaderName();
                        if (leader != null && leader.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)) {
                            out.add(leader);
                        }
                    }
                    return out;
                }
                if (sub.equals("kick") || sub.equals("transfer")) {
                    Player me = source.getSender() instanceof Player p ? p : null;
                    Party party = me == null ? null : s.parties().partyOf(me);
                    if (party != null) {
                        String prefix = args[1].toLowerCase(java.util.Locale.ROOT);
                        List<String> out = new ArrayList<>();
                        for (String n : party.memberNames().values()) {
                            if (n != null && !n.equalsIgnoreCase(me.getName())
                                    && n.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)) {
                                out.add(n);
                            }
                        }
                        return out;
                    }
                }
                return onlineNames(args[1]);
            }
            return List.of();
        }
    }

    // ==================================================================
    // /pb
    // ==================================================================

    static final class BattleCommand extends PlayerOnlyCommand {

        /** 영어/한국어 별칭 표. 도움말·탭 완성·오타 제안이 모두 여기서 나온다. */
        static final SubCommands SUBS = SubCommands.of()
                .add("menu", "메뉴", "", "팀전 메뉴 열기", "gui")
                .add("random", "내전", "[킷]", "파티 내전 (무작위 팀 분할)", "랜덤", "r")
                .add("invite", "도전", "[상대 파티장] [킷]", "파티 대항전 도전장 보내기", "challenge", "vs", "도전장")
                .add("accept", "수락", "", "받은 도전장 수락", "승낙")
                .add("deny", "거절", "", "받은 도전장 거절", "reject")
                .add("league", "리그", "[팀당 인원] [킷]", "풀리그 진행 (예: /팀전 리그 2 uhc)", "리그전")
                .add("leave", "이탈", "", "진행 중인 팀전에서 나가기", "나가기", "quit")
                .add("status", "상태", "", "내 팀전 상태 보기", "info")
                .add("help", "도움말", "", "명령어 목록 보기", "?", "명령어");

        private final SocialServices s;

        BattleCommand(SocialServices s) { this.s = s; }

        private PartyBattleService battle() { return s.battle(); }

        @Override
        void run(Player p, String[] args) {
            PartyBattleService battle = battle();
            if (battle == null) {
                p.sendMessage(SocialText.battle("<red>팀전이 비활성화되어 있습니다.</red>"));
                return;
            }
            if (args.length == 0) {
                new PartyBattleMenu(s, p).open(p);
                return;
            }
            String raw = args[0];
            if (!SUBS.isKnown(raw)) {
                unknown(p, raw);
                return;
            }
            String sub = SUBS.resolve(raw);

            switch (sub) {
                case "menu" -> new PartyBattleMenu(s, p).open(p);
                case "random" -> {
                    Kit kit = resolveKit(p, arg(args, 1));
                    if (kit == null) return;
                    report(p, battle.startRandom(p, kit), null);
                }
                case "invite" -> {
                    String leader = arg(args, 1);
                    if (leader == null) {
                        usage(p, "<red>사용법: </red><white>/팀전 도전 [상대 파티장] [킷]</white>");
                        return;
                    }
                    Kit kit = resolveKit(p, arg(args, 2));
                    if (kit == null) return;
                    report(p, battle.challenge(p, leader, kit), leader);
                }
                case "accept" -> report(p, battle.acceptChallenge(p), null);
                case "deny" -> {
                    p.sendMessage(SocialText.battle(battle.denyChallenge(p)
                            ? "<gray>도전장을 거절했습니다.</gray>"
                            : "<red>대기 중인 도전장이 없습니다.</red>"));
                }
                case "league" -> {
                    String sizeArg = arg(args, 1);
                    int size = 2;
                    if (sizeArg != null) {
                        try {
                            size = Integer.parseInt(sizeArg);
                        } catch (NumberFormatException e) {
                            usage(p, "<red>사용법: </red><white>/팀전 리그 [팀당 인원] [킷]</white>");
                            return;
                        }
                    }
                    if (size < 1) {
                        usage(p, "<red>팀당 인원은 1명 이상이어야 합니다.</red>");
                        return;
                    }
                    Kit kit = resolveKit(p, arg(args, 2));
                    if (kit == null) return;
                    report(p, battle.startLeague(p, size, kit), null);
                }
                case "leave" -> {
                    p.sendMessage(SocialText.battle(battle.withdraw(p)
                            ? "<gray>팀전에서 나갔습니다.</gray>"
                            : "<red>참가 중인 팀전이 없습니다.</red>"));
                }
                case "status" -> {
                    String status = battle.statusLine(p);
                    p.sendMessage(SocialText.battle(status == null
                            ? "<gray>참가 중인 팀전이 없습니다.</gray>"
                            : "<gray>내 팀전: </gray>" + status));
                }
                case "help" -> help(p);
                default -> unknown(p, sub);
            }
        }

        private void unknown(Player p, String raw) {
            unknownCommand(p, raw, SUBS, SocialText::battle, () -> help(p));
        }

        private void report(Player p, PartyBattleService.StartResult result, String target) {
            p.sendMessage(SocialText.battle(PartyBattleMenu.describe(result, target)));
            p.playSound(p, result == PartyBattleService.StartResult.OK
                    ? Sound.BLOCK_ANVIL_USE : Sound.ENTITY_VILLAGER_NO, 0.7f, 1.2f);
        }

        /** 적은 킷이 우선이다. 인자가 없으면 플레이어가 고른 킷, 그것도 없으면 기본 킷. */
        private Kit resolveKit(Player p, String name) {
            PartyBattleService battle = battle();
            String selected = null;
            com.meteus.MeteusPlugin wp = com.meteus.MeteusPlugin.getInstance();
            if (wp != null && wp.ffaManager() != null) {
                Kit chosen = wp.ffaManager().getKit(p);
                if (chosen != null) selected = chosen.id();
            }
            String query = battleKitQuery(name, selected, s.config().battleDefaultKit());
            Kit kit = battle.findKit(query);
            if (kit == null) {
                p.sendMessage(SocialText.battle("<red>그런 킷이 없습니다. </red><gray>예: sword, uhc, vanilla, mace</gray>"));
                return null;
            }
            return kit;
        }

        private void help(Player p) {
            p.sendMessage(Text.mini("<dark_gray>────────── <gold><bold>팀전 명령어</bold></gold> ──────────</dark_gray>"));
            usage(p, SUBS.helpLines("팀전").toArray(new String[0]));
            usage(p, "<dark_gray>닉네임·킷 인자를 생략하면 기본 킷을 씁니다.</dark_gray>");
        }

        @Override
        public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
            if (args.length <= 1) {
                return SUBS.completion(args.length == 1 ? args[0] : "");
            }
            String sub = SUBS.resolve(args[0]);
            if (args.length == 2 && (sub.equals("random") || sub.equals("league"))) {
                return kitIds(args[1]);
            }
            if (args.length == 3 && sub.equals("league")) {
                return kitIds(args[2]);
            }
            if (args.length == 2 && sub.equals("invite")) {
                String prefix = args[1].toLowerCase(java.util.Locale.ROOT);
                List<String> out = new ArrayList<>();
                for (Player other : Bukkit.getOnlinePlayers()) {
                    Party party = s.parties().partyOf(other);
                    if (party == null || !party.isLeader(other.getUniqueId())) continue;
                    if (other.getName().toLowerCase(java.util.Locale.ROOT).startsWith(prefix)) out.add(other.getName());
                }
                return out;
            }
            if (args.length == 3 && sub.equals("invite")) {
                return kitIds(args[2]);
            }
            return List.of();
        }

        private Collection<String> kitIds(String prefix) {
            String lower = prefix == null ? "" : prefix.toLowerCase(java.util.Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Kit kit : s.kits().getKits()) {
                if (kit.id().toLowerCase(java.util.Locale.ROOT).startsWith(lower)) out.add(kit.id().toLowerCase(java.util.Locale.ROOT));
            }
            out.sort(String.CASE_INSENSITIVE_ORDER);
            return out;
        }
    }

    // ==================================================================
    // /ch
    // ==================================================================

    static final class ChannelCommand extends PlayerOnlyCommand {

        /** 영어/한국어 별칭 표. */
        static final SubCommands SUBS = SubCommands.of()
                .add("global", "전체", "", "전체 채팅으로 되돌리기", "g", "all")
                .add("friend", "친구", "", "접속 중인 친구에게만 보이기", "f")
                .add("party", "파티", "", "같은 파티원에게만 보이기", "p");

        private final SocialServices s;

        ChannelCommand(SocialServices s) { this.s = s; }

        @Override
        void run(Player p, String[] args) {
            if (args.length == 0) {
                guide(p);
                return;
            }
            String raw = args[0];
            if (!SUBS.isKnown(raw)) {
                unknownCommand(p, raw, SUBS, Text::mini, () -> guide(p));
                return;
            }
            SocialChatService.Channel target = switch (SUBS.resolve(raw)) {
                case "friend" -> SocialChatService.Channel.FRIEND;
                case "party" -> SocialChatService.Channel.PARTY;
                default -> SocialChatService.Channel.GLOBAL;
            };
            // 친구/파티는 같은 채널을 다시 고르면 해제(전체)된다. 전체 지정은 항상 전체.
            SocialChatService.Channel next = target == SocialChatService.Channel.GLOBAL
                    ? s.chat().set(p, target)
                    : s.chat().toggle(p, target);
            SocialChatService.announceChannel(p, next);
        }

        /** 인자 없이 실행하면 "지금 어느 채널인지 + 어떻게 바꾸는지"만 보여준다. */
        private void guide(Player p) {
            SocialChatService.Channel current = s.chat().channelOf(p);
            p.sendMessage(Text.mini("<gray>현재 채팅 채널  ").append(channelLabel(current)));
            usage(p, "<gray>사용법: </gray><white>/채팅 전체</white><gray> · </gray><white>/채팅 친구</white>"
                            + "<gray> · </gray><white>/채팅 파티</white>",
                    "<dark_gray>같은 채널을 다시 고르면 전체로 돌아갑니다. </dark_gray>"
                            + "<white>/ch f</white><dark_gray> · </dark_gray><white>/ch p</white>"
                            + "<dark_gray> · </dark_gray><white>/ch g</white>");
        }

        @Override
        public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
            if (args.length == 1) return SUBS.completion(args[0]);
            return List.of();
        }
    }

    // ==================================================================
    // /차단 (= /ignore, /무시)
    // ==================================================================

    /**
     * 차단 명령. 친구 시스템의 차단 상태를 그대로 쓰되, 채팅·귓속말까지 함께 가린다.
     *
     * <p>"channel 입장에서 한쪽만" 규칙: 내가 차단한 상대의 말이 <b>나에게만</b> 안 보이고,
     * 상대는 차단당한 사실을 모른 채 평소처럼 말할 수 있다.</p>
     */
    static final class IgnoreCommand extends PlayerOnlyCommand {

        static final SubCommands SUBS = SubCommands.of()
                .add("menu", "목록", "", "차단 목록 열기 (GUI에서 클릭하면 해제)", "list")
                .add("add", "추가", "[닉네임]", "차단 — 채팅 · 귓속말 · 친구 요청 · 파티 초대",
                        "block", "차단", "차단하기")
                .add("remove", "해제", "[닉네임]", "차단 해제",
                        "unblock", "delete", "삭제", "해제하기")
                .add("help", "도움말", "", "명령어 목록 보기", "?", "명령어");

        private final SocialServices s;

        IgnoreCommand(SocialServices s) { this.s = s; }

        @Override
        void run(Player p, String[] args) {
            if (args.length == 0) {
                openList(p);
                return;
            }
            String raw = args[0];
            // "/차단 스티브" 처럼 닉네임만 써도 차단되게 한다.
            if (!SUBS.isKnown(raw)) {
                if (args.length == 1 && FriendService.resolveUuid(raw) != null) {
                    block(p, raw);
                } else {
                    unknown(p, raw);
                }
                return;
            }
            String sub = SUBS.resolve(raw);
            String name = arg(args, 1);
            switch (sub) {
                case "menu" -> openList(p);
                case "add" -> {
                    if (name == null) {
                        openList(p);
                        return;
                    }
                    block(p, name);
                }
                case "remove" -> {
                    if (name == null) {
                        usage(p, "<red>사용법: </red><white>/차단 해제 [닉네임]</white>",
                                "<gray>차단 목록은 </gray><white>/차단</white> <gray>으로 볼 수 있습니다.</gray>");
                        return;
                    }
                    unblock(p, name);
                }
                case "help" -> help(p);
                default -> unknown(p, sub);
            }
        }

        private void block(Player p, String name) {
            FriendService.Outcome out = s.friends().block(p, name);
            p.sendMessage(SocialText.block(blockMessage(out)));
            p.playSound(p, out.success() ? Sound.BLOCK_ANVIL_LAND : Sound.ENTITY_VILLAGER_NO, 0.7f, 1.1f);
            if (out.success()) s.visibility().refreshAll();
        }

        private void unblock(Player p, String name) {
            FriendService.Outcome out = s.friends().unblock(p, name);
            p.sendMessage(SocialText.block(out.success()
                    ? "<white>" + Text.escape(out.target()) + "</white><gray>님의 차단을 해제했습니다.</gray>"
                    : "<red>차단 목록에 없는 플레이어입니다.</red>"));
            p.playSound(p, out.success() ? Sound.ENTITY_ITEM_PICKUP : Sound.ENTITY_VILLAGER_NO, 0.7f, 1.2f);
            if (out.success()) s.visibility().refreshAll();
        }

        private static String blockMessage(FriendService.Outcome out) {
            String name = Text.escape(out.target() == null ? "" : out.target());
            return switch (out.status()) {
                case OK -> "<white>" + name + "</white><gray>님을 차단했습니다. "
                        + "이제 이 플레이어는 </gray><white>보이지도, 들리지도 않습니다</white><gray>. "
                        + "</gray><white>친구 요청 · 파티 초대</white><gray>도 오지 않습니다.</gray>";
                case SELF -> "<red>자기 자신은 차단할 수 없습니다.</red>";
                case NOT_FOUND -> "<red>해당 플레이어를 찾을 수 없습니다.</red>";
                default -> "<red>차단하지 못했습니다.</red>";
            };
        }

        private void openList(Player p) {
            FriendMenu.open(s, p, FriendMenu.Tab.BLOCKS, 0);
        }

        private void unknown(Player p, String raw) {
            unknownCommand(p, raw, SUBS, SocialText::block, () -> help(p));
        }

        private void help(Player p) {
            p.sendMessage(Text.mini("<dark_gray>────────── <red><bold>차단 명령어</bold></red> ──────────</dark_gray>"));
            usage(p, SUBS.helpLines("차단").toArray(new String[0]));
            usage(p, "<dark_gray>영어로는 </dark_gray><white>/ignore</white><dark_gray>, </dark_gray>"
                            + "<white>/무시</white><dark_gray> 도 같습니다. </dark_gray>"
                            + "<white>/차단 스티브</white><dark_gray> 처럼 닉네임만 써도 차단됩니다.</dark_gray>");
        }

        @Override
        public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
            if (args.length <= 1) {
                return SUBS.completion(args.length == 1 ? args[0] : "");
            }
            if (args.length == 2) {
                String sub = SUBS.resolve(args[0]);
                Player me = source.getSender() instanceof Player p ? p : null;
                if (me != null && sub.equals("remove")) {
                    List<String> out = new ArrayList<>();
                    String prefix = args[1].toLowerCase(java.util.Locale.ROOT);
                    for (FriendService.Friend f : s.friends().blocksOf(me.getUniqueId())) {
                        if (f.name() != null && f.name().toLowerCase(java.util.Locale.ROOT).startsWith(prefix)) {
                            out.add(f.name());
                        }
                    }
                    if (!out.isEmpty()) return out;
                }
                return onlineNames(args[1]);
            }
            return List.of();
        }
    }

    /** 채널 이름 표기([전체]/[친구]/[파티]). */
    public static Component channelLabel(SocialChatService.Channel channel) {
        return switch (channel) {
            case FRIEND -> Text.mini("<aqua>[친구]</aqua>");
            case PARTY -> Text.mini("<#55FFFF>[파티]</#55FFFF>");
            default -> Text.mini("<gray>[전체]</gray>");
        };
    }
}
