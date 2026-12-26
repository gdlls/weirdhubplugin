package com.meteus.social;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 파티 1개. 파티는 세션 개념이라 DB 에 저장하지 않는다(서버 재시작 시 자동 해산).
 *
 * <p>멤버는 <b>가입 순서</b>를 유지한다(LinkedHashMap). 파티장이 나갔을 때 승계 대상자를
 * 고르는 기준이 이 순서이므로 순서를 보존하는 자료구조가 필요하다.</p>
 */
public final class Party {

    private final UUID id = UUID.randomUUID();
    private volatile UUID leader;
    private final Map<UUID, String> members = new LinkedHashMap<>();
    private volatile boolean open;
    private final long createdAt = System.currentTimeMillis();

    Party(UUID leaderId, String leaderName) {
        this.leader = leaderId;
        this.members.put(leaderId, leaderName);
    }

    public UUID id() { return id; }
    public UUID leaderId() { return leader; }
    public long createdAt() { return createdAt; }

    public synchronized String leaderName() {
        return members.getOrDefault(leader, "알 수 없음");
    }

    public boolean isLeader(UUID uuid) {
        return uuid != null && uuid.equals(leader);
    }

    synchronized void setLeader(UUID uuid) {
        if (members.containsKey(uuid)) this.leader = uuid;
    }

    public synchronized boolean contains(UUID uuid) {
        return uuid != null && members.containsKey(uuid);
    }

    public synchronized int size() {
        return members.size();
    }

    public synchronized List<UUID> memberIds() {
        return new ArrayList<>(members.keySet());
    }

    public synchronized Map<UUID, String> memberNames() {
        return new LinkedHashMap<>(members);
    }

    public synchronized String nameOf(UUID uuid) {
        return members.get(uuid);
    }

    synchronized boolean add(UUID uuid, String name) {
        if (uuid == null || members.containsKey(uuid)) return false;
        members.put(uuid, name);
        return true;
    }

    synchronized boolean remove(UUID uuid) {
        if (uuid == null) return false;
        return members.remove(uuid) != null;
    }

    public boolean isOpen() { return open; }
    public void setOpen(boolean open) { this.open = open; }

    /** 접속 중인 멤버만. 화면 표시·전투 참가 판정에 사용. */
    public synchronized List<Player> onlineMembers() {
        List<Player> out = new ArrayList<>(members.size());
        for (UUID id : members.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) out.add(p);
        }
        return out;
    }

    public synchronized int onlineCount() {
        return onlineMembers().size();
    }

    /**
     * 파티장 승계 후보: 나를 제외한 멤버 중 접속 중인 사람을 가입 순서대로 고른다.
     * 남은 온라인 멤버가 없으면 {@code null} 을 반환한다 (호출부가 파티를 해산).
     *
     * <p>접속 여부를 {@link java.util.function.Predicate} 로 주입받아 서버 없이도
     * 승계 규칙을 그대로 검증할 수 있게 했다.</p>
     */
    synchronized UUID nextLeaderCandidate(UUID exclude, java.util.function.Predicate<UUID> online) {
        if (online == null) return null;
        for (UUID id : members.keySet()) {
            if (id.equals(exclude)) continue;
            if (online.test(id)) return id;
        }
        return null;
    }

    synchronized UUID nextLeaderCandidate(UUID exclude) {
        return nextLeaderCandidate(exclude, id -> {
            if (id.equals(exclude)) return false;
            Player p = Bukkit.getPlayer(id);
            return p != null && p.isOnline();
        });
    }
}
