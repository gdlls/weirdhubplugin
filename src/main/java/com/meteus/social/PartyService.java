package com.meteus.social;

import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 파티 시스템(세션 메모리).
 *
 * <p>동작 규칙</p>
 * <ul>
 *   <li>초대는 {@code invite-expire-seconds}(기본 60초) 후 자동 취소되고 양쪽에 안내가 간다.</li>
 *   <li>파티장이 접속을 끊어도 파티는 유지되고, <b>남은 온라인 멤버</b>에게 파티장이 자동 승계된다.
 *       승계 대상이 아무도 없을 때만 해산.</li>
 *   <li>공개 파티는 초대 없이 {@code /party join <파티장>} 으로 입장할 수 있다.</li>
 * </ul>
 */
public final class PartyService {

    public enum Status {
        OK, ALREADY_IN_PARTY, NOT_IN_PARTY, PARTY_FULL, NOT_LEADER, NOT_FOUND,
        TARGET_IN_PARTY, NO_INVITE, NOT_OPEN, SELF, ALREADY_INVITED,
        LEADER_LEFT_DISBAND, TARGET_NOT_MEMBER, NO_CHANGE, INVITE_EXPIRED, BLOCKED;

        public boolean success() { return this == OK; }
    }

    public record Outcome(Status status, String target) {
        public boolean success() { return status.success(); }
    }

    private record Invite(UUID partyId, UUID inviterId, String inviterName,
                          UUID inviteeId, String inviteeName, long expiresAt) {}

    private final Plugin plugin;
    private final SocialConfig config;
    /** 차단 관계면 초대/공개 참가를 막는다(친구 요청과 동일한 정책). */
    private final FriendService friends;

    private final Map<UUID, Party> parties = new java.util.concurrent.ConcurrentHashMap<>(); // 채팅 스레드가 읽는다
    private final Map<UUID, Party> byMember = new java.util.concurrent.ConcurrentHashMap<>();
    /** 초대받은 사람 1명당 1건. 여러 파티가 동시에 초대하면 가장 최근 초대가 유효하다. */
    private final Map<UUID, Invite> invites = new java.util.concurrent.ConcurrentHashMap<>();
    private BukkitTask inviteTask;
    private Runnable visibilityRefreshHook;

    public PartyService(Plugin plugin, SocialConfig config) {
        this(plugin, config, null);
    }

    public PartyService(Plugin plugin, SocialConfig config, FriendService friends) {
        this.plugin = plugin;
        this.config = config;
        this.friends = friends;
    }

    public void setVisibilityRefreshHook(Runnable hook) {
        this.visibilityRefreshHook = hook;
    }

    private void notifyMembershipChanged() {
        Runnable hook = this.visibilityRefreshHook;
        if (hook != null) hook.run();
    }

    public void start() {
        if (inviteTask != null) return;
        // 1초마다 만료 초대 정리. 초대 건수는 많아야 수십 건이라 비용은 무시할 수 있다.
        inviteTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickInvites, 20L, 20L);
    }

    public void shutdown() {
        if (inviteTask != null) {
            inviteTask.cancel();
            inviteTask = null;
        }
        parties.clear();
        byMember.clear();
        invites.clear();
    }

    // ------------------------------------------------------------------
    // 조회
    // ------------------------------------------------------------------

    public Party partyOf(UUID uuid) {
        if (uuid == null) return null;
        return byMember.get(uuid);
    }

    public Party partyOf(Player player) {
        return player == null ? null : partyOf(player.getUniqueId());
    }

    /** 같은 파티인지(아군 보호 판정용). */
    public boolean areTogether(UUID a, UUID b) {
        if (a == null || b == null || a.equals(b)) return false;
        Party pa = byMember.get(a);
        return pa != null && pa.contains(b);
    }

    public List<Party> openParties() {
        return openParties(null);
    }

    /**
     * 공개 파티 목록. {@code viewer} 를 주면 차단 관계인 파티장의 파티는 빼 준다
     * (차단한 상대는 "존재하지 않는 사람"이어야 하므로 목록/탭 완성에도 이름이 뜨면 안 된다).
     * 같은 파티에 속한 멤버의 파티도 숨긴다 — 파티 맥락은 차단 예외이므로 존재가 드러나도 된다.
     */
    public List<Party> openParties(UUID viewer) {
        List<Party> out = new ArrayList<>();
        for (Party p : parties.values()) {
            if (!p.isOpen()) continue;
            if (viewer != null && !p.contains(viewer) && isBlocked(viewer, p.leaderId())) continue;
            out.add(p);
        }
        out.sort((a, b) -> Integer.compare(b.onlineCount(), a.onlineCount()));
        return out;
    }

    public int partyCount() {
        return parties.size();
    }

    public Invite peekInvite(UUID invitee) {
        return invites.get(invitee);
    }

    // ------------------------------------------------------------------
    // 생성 / 초대 / 수락
    // ------------------------------------------------------------------

    public Outcome create(Player player) {
        if (partyOf(player) != null) return new Outcome(Status.ALREADY_IN_PARTY, null);
        Party party = new Party(player.getUniqueId(), player.getName());
        parties.put(party.id(), party);
        byMember.put(player.getUniqueId(), party);
        player.sendMessage(SocialText.party("<green><bold>파티를 만들었습니다.</bold></green> "
                + "<gray>/파티 초대 \\<닉네임></gray> 으로 파티원을 모으세요."));
        player.playSound(player, Sound.BLOCK_ANVIL_USE, 0.6f, 1.4f);
        return new Outcome(Status.OK, player.getName());
    }

    public Outcome invite(Player inviter, String targetName) {
        Party party = partyOf(inviter);
        if (party == null) return new Outcome(Status.NOT_IN_PARTY, targetName);
        if (!party.isLeader(inviter.getUniqueId())) return new Outcome(Status.NOT_LEADER, targetName);

        if (targetName == null || targetName.isBlank()) return new Outcome(Status.NOT_FOUND, null);
        Player target = onlineIgnoreCase(targetName);
        if (target == null) return new Outcome(Status.NOT_FOUND, targetName);
        if (target.equals(inviter)) return new Outcome(Status.SELF, target.getName());
        if (isBlocked(inviter.getUniqueId(), target.getUniqueId())) {
            return new Outcome(Status.BLOCKED, target.getName());
        }
        if (party.contains(target.getUniqueId())) return new Outcome(Status.TARGET_IN_PARTY, target.getName());
        if (byMember.containsKey(target.getUniqueId())) return new Outcome(Status.TARGET_IN_PARTY, target.getName());

        Invite existing = invites.get(target.getUniqueId());
        if (existing != null && existing.partyId().equals(party.id())) {
            return new Outcome(Status.ALREADY_INVITED, target.getName());
        }

        long expiresAt = System.currentTimeMillis() + config.partyInviteExpireSeconds() * 1000L;
        invites.put(target.getUniqueId(),
                new Invite(party.id(), inviter.getUniqueId(), inviter.getName(),
                        target.getUniqueId(), target.getName(), expiresAt));

        target.sendMessage(SocialText.partyInvite(inviter.getName()));
        target.playSound(target, Sound.BLOCK_NOTE_BLOCK_PLING, 0.9f, 1.5f);
        return new Outcome(Status.OK, target.getName());
    }

    public Outcome accept(Player player) {
        Invite invite = invites.get(player.getUniqueId());
        if (invite == null) return new Outcome(Status.NO_INVITE, null);
        if (invite.expiresAt() <= System.currentTimeMillis()) {
            invites.remove(player.getUniqueId(), invite);
            return new Outcome(Status.INVITE_EXPIRED, invite.inviterName());
        }
        if (partyOf(player) != null) {
            invites.remove(player.getUniqueId());
            return new Outcome(Status.ALREADY_IN_PARTY, null);
        }
        Party party = parties.get(invite.partyId());
        if (party == null) {
            invites.remove(player.getUniqueId());
            return new Outcome(Status.NOT_FOUND, null);
        }
        if (isBlocked(party.leaderId(), player.getUniqueId())
                || isBlocked(invite.inviterId(), player.getUniqueId())) {
            invites.remove(player.getUniqueId(), invite);
            return new Outcome(Status.BLOCKED, party.leaderName());
        }
        invites.remove(player.getUniqueId());

        party.add(player.getUniqueId(), player.getName());
        byMember.put(player.getUniqueId(), party);
        notifyMembershipChanged();

        broadcast(party, SocialText.party("<white>" + Text.escape(player.getName())
                + "</white><gray>님이 파티에 참가했습니다.</gray>"));
        player.playSound(player, Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.7f);
        Player leader = Bukkit.getPlayer(party.leaderId());
        if (leader != null) leader.playSound(leader, Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.8f);
        return new Outcome(Status.OK, party.leaderName());
    }

    public Outcome deny(Player player) {
        Invite invite = invites.remove(player.getUniqueId());
        if (invite == null) return new Outcome(Status.NO_INVITE, null);
        Player inviter = Bukkit.getPlayer(invite.inviterId());
        if (inviter != null) {
            inviter.sendMessage(SocialText.party("<white>" + Text.escape(player.getName())
                    + "</white><gray>님이 파티 초대를 거절했습니다.</gray>"));
        }
        return new Outcome(Status.OK, invite.inviterName());
    }

    // ------------------------------------------------------------------
    // 탈퇴 / 추방 / 위임 / 해산
    // ------------------------------------------------------------------

    public Outcome leave(Player player) {
        Party party = partyOf(player);
        if (party == null) return new Outcome(Status.NOT_IN_PARTY, null);

        if (party.isLeader(player.getUniqueId())) {
            disband(party, SocialText.party("<white>" + Text.escape(player.getName())
                    + "</white><gray> 파티장이 파티를 떠나 파티가 해산되었습니다.</gray>"));
            return new Outcome(Status.LEADER_LEFT_DISBAND, party.leaderName());
        }

        party.remove(player.getUniqueId());
        byMember.remove(player.getUniqueId());
        notifyMembershipChanged();
        broadcast(party, SocialText.party("<white>" + Text.escape(player.getName())
                + "</white><gray>님이 파티에서 나갔습니다.</gray>"));
        return new Outcome(Status.OK, party.leaderName());
    }

    public Outcome kick(Player leader, String targetName) {
        Party party = partyOf(leader);
        if (party == null) return new Outcome(Status.NOT_IN_PARTY, targetName);
        if (!party.isLeader(leader.getUniqueId())) return new Outcome(Status.NOT_LEADER, targetName);

        UUID targetId = findMemberByName(party, targetName);
        if (targetId == null) return new Outcome(Status.TARGET_NOT_MEMBER, targetName);
        if (targetId.equals(leader.getUniqueId())) return new Outcome(Status.SELF, targetName);

        String name = party.nameOf(targetId);
        party.remove(targetId);
        byMember.remove(targetId);
        notifyMembershipChanged();
        broadcast(party, SocialText.party("<white>" + Text.escape(name)
                + "</white><gray>님이 파티에서 추방되었습니다.</gray>"));
        Player target = Bukkit.getPlayer(targetId);
        if (target != null) {
            target.sendMessage(SocialText.party("<red>파티에서 추방되었습니다.</red>"));
            target.playSound(target, Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
        }
        return new Outcome(Status.OK, name);
    }

    public Outcome transfer(Player leader, String targetName) {
        Party party = partyOf(leader);
        if (party == null) return new Outcome(Status.NOT_IN_PARTY, targetName);
        if (!party.isLeader(leader.getUniqueId())) return new Outcome(Status.NOT_LEADER, targetName);

        UUID targetId = findMemberByName(party, targetName);
        if (targetId == null) return new Outcome(Status.TARGET_NOT_MEMBER, targetName);
        if (targetId.equals(leader.getUniqueId())) return new Outcome(Status.NO_CHANGE, targetName);

        party.setLeader(targetId);
        broadcast(party, SocialText.party("<gold><bold>파티장 위임</bold></gold> <white>"
                + Text.escape(party.nameOf(targetId)) + "</white><gray>님이 새 파티장이 되었습니다.</gray>"));
        return new Outcome(Status.OK, party.nameOf(targetId));
    }

    public boolean toggleOpen(Player player) {
        Party party = partyOf(player);
        if (party == null || !party.isLeader(player.getUniqueId())) return false;
        party.setOpen(!party.isOpen());
        return party.isOpen();
    }

    public Outcome joinPublic(Player player, String leaderName) {
        if (partyOf(player) != null) return new Outcome(Status.ALREADY_IN_PARTY, leaderName);
        Party closedMatch = null;
        Party target = null;
        for (Party p : parties.values()) {
            String name = p.leaderName();
            if (name != null && name.equalsIgnoreCase(leaderName)) {
                if (p.isOpen()) {
                    target = p;
                    break;
                }
                if (closedMatch == null) closedMatch = p;
            }
        }
        if (target == null) {
            if (closedMatch == null) return new Outcome(Status.NOT_FOUND, leaderName);
            return new Outcome(Status.NOT_OPEN, closedMatch.leaderName());
        }
        for (UUID memberId : target.memberIds()) {
            if (isBlocked(player.getUniqueId(), memberId)) {
                return new Outcome(Status.BLOCKED, target.leaderName());
            }
        }


        target.add(player.getUniqueId(), player.getName());
        byMember.put(player.getUniqueId(), target);
        notifyMembershipChanged();
        broadcast(target, SocialText.party("<white>" + Text.escape(player.getName())
                + "</white><gray>님이 공개 파티에 참가했습니다.</gray>"));
        return new Outcome(Status.OK, target.leaderName());
    }

    /** 차단 관계(양방향)면 초대·공개 참가를 막는다. */
    private boolean isBlocked(UUID a, UUID b) {
        return friends != null && friends.isBlockedEither(a, b);
    }

    /** 차단 관계(양방향)인지 외부(도전장 등)에서도 확인할 수 있게 공개한다. */
    public boolean blockedBetween(UUID a, UUID b) {
        return isBlocked(a, b);
    }

    public void disband(Party party, Component notice) {
        if (party == null) return;
        parties.remove(party.id());
        for (UUID id : party.memberIds()) {
            // 다른 파티로 옮겨간 멤버의 매핑을 지우지 않도록 값까지 확인한다.
            byMember.remove(id, party);
        }
        invites.entrySet().removeIf(e -> e.getValue().partyId().equals(party.id()));
        if (notice != null) broadcast(party, notice);
        notifyMembershipChanged();
    }

    // ------------------------------------------------------------------
    // 접속 종료 처리: 파티장 자동 승계
    // ------------------------------------------------------------------

    public void onQuit(Player player) {
        UUID uuid = player.getUniqueId();
        // 이 플레이어가 보낸/받은 초대는 모두 무효.
        invites.remove(uuid);
        invites.entrySet().removeIf(e -> e.getValue().inviterId().equals(uuid));

        Party party = byMember.get(uuid);
        if (party == null) return;
        if (!party.isLeader(uuid)) return;

        // 멤버 자체는 유지한다(재접속 시 같은 파티). 파티장만 다음 온라인 멤버에게 넘긴다.
        UUID next = party.nextLeaderCandidate(uuid);
        if (next == null) {
            disband(party, SocialText.party("<gray>파티장이 나가고 남은 파티원이 없어 파티가 해산되었습니다.</gray>"));
            return;
        }
        party.setLeader(next);
        String name = party.nameOf(next);
        broadcast(party, SocialText.party("<gold><bold>파티장 자동 승계</bold></gold> <white>"
                + Text.escape(name == null ? "알 수 없음" : name)
                + "</white><gray>님이 새 파티장이 되었습니다. </gray><dark_gray>(이전 파티장 접속 종료)</dark_gray>"));
    }

    // ------------------------------------------------------------------
    // 내부
    // ------------------------------------------------------------------

    /** 접속 중인 플레이어를 대소문자 구분 없이 찾는다(명령어로 닉네임을 직접 칠 때 편하도록). */
    public static Player onlineIgnoreCase(String name) {
        if (name == null || name.isBlank()) return null;
        Player exact = Bukkit.getPlayerExact(name);
        if (exact != null) return exact;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().equalsIgnoreCase(name)) return p;
        }
        return null;
    }

    private UUID findMemberByName(Party party, String name) {
        if (name == null || name.isBlank()) return null;
        Player online = Bukkit.getPlayerExact(name);
        if (online != null && party.contains(online.getUniqueId())) return online.getUniqueId();
        for (Map.Entry<UUID, String> e : party.memberNames().entrySet()) {
            if (e.getValue() != null && e.getValue().equalsIgnoreCase(name)) return e.getKey();
        }
        return null;
    }

    private void tickInvites() {
        long now = System.currentTimeMillis();
        List<UUID> expired = new ArrayList<>();
        for (Map.Entry<UUID, Invite> e : invites.entrySet()) {
            if (e.getValue().expiresAt() <= now) expired.add(e.getKey());
        }
        for (UUID inviteeId : expired) {
            Invite invite = invites.remove(inviteeId);
            if (invite == null) continue;
            Player invitee = Bukkit.getPlayer(invite.inviteeId());
            if (invitee != null) {
                invitee.sendMessage(SocialText.party("<gray>파티 초대가 만료되었습니다.</gray>"));
            }
            Player inviter = Bukkit.getPlayer(invite.inviterId());
            if (inviter != null) {
                inviter.sendMessage(SocialText.party("<white>" + Text.escape(invite.inviteeName())
                        + "</white><gray>님의 초대가 시간 초과로 만료되었습니다.</gray>"));
            }
        }
    }

    /** 파티 전원에게(온라인만) 같은 메시지 전송. */
    public void broadcast(Party party, Component message) {
        if (party == null || message == null) return;
        for (Player p : party.onlineMembers()) {
            p.sendMessage(message);
        }
    }

    /** 초대 만료까지 남은 초(표시용). */
    public int inviteSecondsLeft(UUID invitee) {
        Invite invite = invites.get(invitee);
        if (invite == null) return 0;
        return (int) Math.max(0, (invite.expiresAt() - System.currentTimeMillis()) / 1000L);
    }
}
