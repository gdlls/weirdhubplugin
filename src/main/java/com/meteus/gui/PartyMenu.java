package com.meteus.gui;

import com.meteus.social.*;
import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import java.util.*;

/** 파티 홈 · 멤버 · 관리 · 공개 목록을 나눠 한 번에 한 작업만 보여준다. */
public final class PartyMenu extends Menu {
    private enum Page { HOME, MEMBERS, SETTINGS, PUBLIC, PERSON }
    private static final int[] ENTRIES = {
        10,11,12,13,14,15,16,19,20,21,22,23,24,25,
        28,29,30,31,32,33,34,37,38,39,40,41,42,43
    };
    private final SocialServices services;
    private final Player player;
    private final Map<Integer, UUID> targets = new HashMap<>();
    private Page page = Page.HOME;
    private UUID shownParty;
    private UUID selectedMember;
    private int listPage;

    public PartyMenu(SocialServices services, Player player) {
        this.services = services;
        this.player = player;
        inventory = Bukkit.createInventory(this, 54, Text.mini("<white>파티</white>"));
        render();
    }

    private void render() {
        inventory.clear();
        targets.clear();
        for (int i = 0; i < 54; i++) {
            if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) inventory.setItem(i, MenuStyle.pane());
        }
        Party party = services.parties().partyOf(player);
        shownParty = party == null ? null : party.id();
        if (party == null && page != Page.PUBLIC) page = Page.HOME;
        inventory.setItem(45, MenuStyle.icon(Material.ARROW, page == Page.HOME ? "<white>친구 메뉴</white>" : "<white>파티 홈으로</white>"));
        inventory.setItem(49, MenuStyle.icon(Material.COMPASS, "<gray>새로고침</gray>"));
        inventory.setItem(53, MenuStyle.icon(Material.BARRIER, "<gray>닫기</gray>"));
        switch (page) {
            case HOME -> renderHome(party);
            case MEMBERS -> renderMembers(party);
            case SETTINGS -> renderSettings(party);
            case PUBLIC -> renderPublic();
            case PERSON -> renderPerson(party);
        }
    }

    private void header(String title, String... lore) {
        inventory.setItem(4, MenuStyle.icon(Material.PAPER, "<white>" + title + "</white>", lore));
    }

    private void renderHome(Party party) {
        if (party == null) {
            header("함께 플레이하기", "<gray>파티를 만들거나 초대에 참가하세요.</gray>");
            inventory.setItem(20, MenuStyle.icon(Material.EMERALD, "<aqua>파티 만들기</aqua>"));
            inventory.setItem(22, MenuStyle.icon(Material.COMPASS, "<white>공개 파티 찾기</white>"));
            boolean invited = services.parties().peekInvite(player.getUniqueId()) != null;
            inventory.setItem(24, MenuStyle.icon(invited ? Material.WRITABLE_BOOK : Material.BOOK,
                    invited ? "<aqua>받은 초대 수락</aqua>" : "<gray>받은 초대 없음</gray>",
                    "<gray>초대는 " + services.config().partyInviteExpireSeconds() + "초 동안 유효합니다.</gray>"));
            if (invited) inventory.setItem(33, MenuStyle.icon(Material.GRAY_DYE, "<gray>초대 거절</gray>"));
            return;
        }
        header(party.leaderName() + "님의 파티",
                "<gray>접속 <white>" + party.onlineCount() + " / " + party.size() + "명</white></gray>",
                "<gray>공개 여부 <white>" + (party.isOpen() ? "공개" : "비공개") + "</white></gray>");
        inventory.setItem(20, MenuStyle.icon(Material.PLAYER_HEAD, "<aqua>파티원 초대</aqua>", "<gray>닉네임으로 초대를 보냅니다. 파티장 전용.</gray>"));
        int ready = services.battle() == null ? 0 : services.battle().eligibleCount(party);
        inventory.setItem(22, MenuStyle.icon(Material.IRON_SWORD, "<aqua>팀전</aqua>",
                "<gray>내전 · 대항전 · 리그전</gray>", "<gray>출전 가능 <white>" + ready + "명</white></gray>"));
        inventory.setItem(24, MenuStyle.icon(Material.PLAYER_HEAD, "<white>파티원 보기</white>", "<gray>목록에서 멤버를 골라 관리합니다.</gray>"));
        inventory.setItem(47, MenuStyle.icon(Material.PAPER, "<white>파티 채팅</white>",
                "<gray>현재 " + (services.chat().channelOf(player) == SocialChatService.Channel.PARTY ? "<aqua>켜짐</aqua>" : "꺼짐") + "</gray>", "<gray>클릭하여 전환</gray>"));
        inventory.setItem(51, MenuStyle.icon(Material.COMPARATOR, "<white>파티 관리</white>", "<gray>공개 설정 · 나가기 · 해산</gray>"));
    }

    private void renderMembers(Party party) {
        header("파티원", "<gray>멤버를 클릭하면 관리 화면이 열립니다.</gray>");
        List<UUID> members = new ArrayList<>(party.memberNames().keySet());
        members.sort(Comparator.comparing((UUID id) -> !isOnline(id)));
        int max = Math.max(0, (members.size() - 1) / ENTRIES.length);
        listPage = Math.min(listPage, max);
        for (int i = 0; i < ENTRIES.length && listPage * ENTRIES.length + i < members.size(); i++) {
            UUID id = members.get(listPage * ENTRIES.length + i);
            targets.put(ENTRIES[i], id);
            inventory.setItem(ENTRIES[i], SocialIcons.head(id, party.nameOf(id), isOnline(id), List.of(
                    "<gray>역할 <white>" + (party.isLeader(id) ? "파티장" : "파티원") + "</white></gray>",
                    "<gray>클릭하여 보기</gray>")));
        }
        pagination(max);
    }

    private void renderPublic() {
        List<Party> parties = services.parties().openParties(player.getUniqueId());
        header("공개 파티", "<gray>파티장을 클릭하면 참가합니다.</gray>");
        int max = Math.max(0, (parties.size() - 1) / ENTRIES.length);
        listPage = Math.min(listPage, max);
        if (parties.isEmpty()) inventory.setItem(22, MenuStyle.icon(Material.PAPER, "<gray>참가할 공개 파티가 없습니다.</gray>"));
        for (int i = 0; i < ENTRIES.length && listPage * ENTRIES.length + i < parties.size(); i++) {
            Party party = parties.get(listPage * ENTRIES.length + i);
            targets.put(ENTRIES[i], party.leaderId());
            inventory.setItem(ENTRIES[i], SocialIcons.head(party.leaderId(), party.leaderName(), true,
                    List.of("<gray>접속 <white>" + party.onlineCount() + "명</white> · 전체 " + party.size() + "명</gray>", "<aqua>클릭하여 참가</aqua>")));
        }
        pagination(max);
    }

    private void pagination(int max) {
        if (listPage > 0) inventory.setItem(47, MenuStyle.icon(Material.ARROW, "<white>이전 페이지</white>"));
        if (listPage < max) inventory.setItem(51, MenuStyle.icon(Material.ARROW, "<white>다음 페이지</white>"));
    }

    private void renderSettings(Party party) {
        header("파티 관리");
        boolean leader = party.isLeader(player.getUniqueId());
        inventory.setItem(20, MenuStyle.icon(party.isOpen() ? Material.LIME_DYE : Material.GRAY_DYE,
                "<white>" + (party.isOpen() ? "공개 파티" : "비공개 파티") + "</white>",
                leader ? "<gray>클릭하여 공개 여부 변경</gray>" : "<gray>파티장만 변경할 수 있습니다.</gray>"));
        inventory.setItem(24, MenuStyle.icon(Material.RED_BED, "<red>파티 나가기</red>",
                leader ? "<gray>파티장이 나가면 파티가 해산됩니다.</gray>" : "<gray>현재 파티에서 나갑니다.</gray>"));
        if (leader) inventory.setItem(33, MenuStyle.icon(Material.TNT, "<red>파티 해산</red>", "<gray>모든 파티원이 나갑니다. 클릭 후 확인.</gray>"));
    }

    private void renderPerson(Party party) {
        String name = party.nameOf(selectedMember);
        if (name == null) { page = Page.MEMBERS; render(); return; }
        header(name);
        inventory.setItem(22, SocialIcons.head(selectedMember, name, isOnline(selectedMember), List.of("<gray>파티원 정보</gray>")));
        if (party.isLeader(player.getUniqueId()) && !selectedMember.equals(player.getUniqueId())) {
            inventory.setItem(20, MenuStyle.icon(Material.GOLDEN_HELMET, "<yellow>파티장 위임</yellow>", "<gray>클릭 후 확인합니다.</gray>"));
            inventory.setItem(24, MenuStyle.icon(Material.RED_DYE, "<red>파티에서 추방</red>", "<gray>클릭 후 확인합니다.</gray>"));
        }
    }

    @Override public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;
        int slot = event.getRawSlot();
        if (slot == 53) { player.closeInventory(); return; }
        if (slot == 45) {
            if (page == Page.HOME) FriendMenu.open(services, player);
            else { page = page == Page.PERSON ? Page.MEMBERS : Page.HOME; listPage = 0; render(); }
            return;
        }
        Party party = services.parties().partyOf(player);
        if (!Objects.equals(shownParty, party == null ? null : party.id())) { page = Page.HOME; render(); return; }
        if (slot == 49) { render(); return; }
        if (page == Page.PUBLIC || page == Page.MEMBERS) {
            if (slot == 47 && listPage > 0) { listPage--; render(); return; }
            if (slot == 51 && inventory.getItem(51) != null && inventory.getItem(51).getType() == Material.ARROW) { listPage++; render(); return; }
            UUID id = targets.get(slot);
            if (id == null) return;
            if (page == Page.MEMBERS) { selectedMember = id; page = Page.PERSON; render(); }
            else {
                Party target = services.parties().partyOf(id);
                if (target != null) {
                    PartyService.Outcome out = services.parties().joinPublic(player, target.leaderName());
                    message(out.success() ? "<aqua>파티에 참가했습니다.</aqua>" : describe(out.status(), target.leaderName()));
                }
                page = Page.HOME; render();
            }
            return;
        }
        if (page == Page.HOME) {
            if (party == null) {
                if (slot == 20) { services.parties().create(player); render(); }
                if (slot == 22) { page = Page.PUBLIC; listPage = 0; render(); }
                if (slot == 24) {
                    PartyService.Outcome out = services.parties().accept(player);
                    message(out.success() ? "<aqua>파티에 참가했습니다.</aqua>" : describe(out.status(), "")); render();
                }
                if (slot == 33) { services.parties().deny(player); render(); }
            } else {
                if (slot == 20) invite(party);
                if (slot == 22) new PartyBattleMenu(services, player).open(player);
                if (slot == 24) { page = Page.MEMBERS; listPage = 0; render(); }
                if (slot == 47) { SocialChatService.announceChannel(player, services.chat().toggle(player, SocialChatService.Channel.PARTY)); render(); }
                if (slot == 51) { page = Page.SETTINGS; render(); }
            }
            return;
        }
        if (page == Page.SETTINGS) {
            if (slot == 20 && party.isLeader(player.getUniqueId())) { services.parties().toggleOpen(player); render(); }
            if (slot == 24) confirm("파티에서 나갈까요?", party, () -> { services.parties().leave(player); page = Page.HOME; });
            if (slot == 33 && party.isLeader(player.getUniqueId())) confirm("파티를 해산할까요?", party,
                    () -> { if (party.isLeader(player.getUniqueId())) services.parties().disband(party, SocialText.party("<gray>파티가 해산되었습니다.</gray>")); page = Page.HOME; });
            return;
        }
        if (page == Page.PERSON && party.isLeader(player.getUniqueId()) && !player.getUniqueId().equals(selectedMember)) {
            String name = party.nameOf(selectedMember);
            if (name == null) { page = Page.MEMBERS; render(); return; }
            if (slot == 20) confirm(name + "님에게 파티장을 넘길까요?", party, () -> {
                PartyService.Outcome out = services.parties().transfer(player, name);
                message(out.success() ? "<gray>파티장을 위임했습니다.</gray>" : describe(out.status(), name)); page = Page.MEMBERS;
            });
            if (slot == 24) confirm(name + "님을 추방할까요?", party, () -> {
                PartyService.Outcome out = services.parties().kick(player, name);
                message(out.success() ? "<gray>파티원을 추방했습니다.</gray>" : describe(out.status(), name)); page = Page.MEMBERS;
            });
        }
    }

    private void invite(Party party) {
        if (!party.isLeader(player.getUniqueId())) { message("<gray>파티장만 초대할 수 있습니다.</gray>"); return; }
        PlayerRequestInput.open(services.plugin(), player, "파티 초대", target ->
                services.parties().partyOf(target) == null
                        && !services.friends().isBlockedEither(player.getUniqueId(), target.getUniqueId()), input -> {
            if (!player.isOnline()) return;
            if (services.parties().partyOf(player) == party) {
                PartyService.Outcome out = services.parties().invite(player, input);
                message(describe(out.status(), input));
            }
            reopen();
        }, this::reopen);
    }

    private void confirm(String title, Party expected, Runnable action) {
        new ConfirmMenu(services.plugin(), title, () -> {
            if (!player.isOnline()) return;
            if (services.parties().partyOf(player) == expected) action.run();
            reopen();
        }, this::reopen).open(player);
    }

    private void reopen() {
        if (player.isOnline()) { render(); open(player); }
    }
    private void message(String text) { player.sendMessage(SocialText.party(text)); }
    private static boolean isOnline(UUID id) { Player p = Bukkit.getPlayer(id); return p != null && p.isOnline(); }

    public static String describe(PartyService.Status status, String target) {
        String name = Text.escape(target == null ? "" : target);
        return switch (status) {
            case OK -> "<white>" + name + "</white><gray>님에게 파티 초대를 보냈습니다.</gray>";
            case NOT_FOUND -> "<red>접속 중인 플레이어를 찾을 수 없습니다.</red>";
            case TARGET_IN_PARTY -> "<white>" + name + "</white><gray>님은 이미 파티에 속해 있습니다.</gray>";
            case PARTY_FULL -> "<red>파티 인원이 가득 찼습니다.</red>";
            case ALREADY_INVITED -> "<gray>이미 초대를 보낸 상태입니다.</gray>";
            case SELF -> "<red>자기 자신은 초대할 수 없습니다.</red>";
            case NOT_IN_PARTY -> "<red>파티에 속해 있지 않습니다.</red>";
            case NOT_LEADER -> "<red>파티장만 사용할 수 있습니다.</red>";
            case NO_INVITE -> "<gray>받은 파티 초대가 없습니다.</gray>";
            case INVITE_EXPIRED -> "<gray>초대가 만료되었습니다. 다시 초대해 달라고 요청하세요.</gray>";
            case NOT_OPEN -> "<gray>비공개 파티입니다. 파티장의 초대가 필요합니다.</gray>";
            case ALREADY_IN_PARTY -> "<gray>이미 파티에 참가 중입니다.</gray>";
            case TARGET_NOT_MEMBER -> "<gray>해당 플레이어는 현재 파티원이 아닙니다.</gray>";
            case NO_CHANGE -> "<gray>이미 적용된 설정입니다.</gray>";
            case LEADER_LEFT_DISBAND -> "<gray>파티장이 나가 파티가 해산되었습니다.</gray>";
            case BLOCKED -> "<red>차단 관계인 플레이어는 초대할 수 없습니다.</red>";
            default -> "<red>초대를 보내지 못했습니다.</red>";
        };
    }

}
