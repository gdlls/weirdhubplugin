package com.meteus.game;

import com.meteus.arena.Cell;
import com.meteus.kit.Kit;
import org.bukkit.Location;

import java.util.UUID;

public final class FightSession {

    public enum State { COUNTDOWN, FIGHTING }

    private final UUID p1;
    private final UUID p2;
    private final Kit kit;
    private final Cell cell;
    private final DuelSettings settings;
    private volatile State state = State.COUNTDOWN;
    private volatile boolean ended;
    /** 연습장에서 서로 때려 시작된 전투. 카운트다운·동결·결과 타이틀 없이 바로 시작하고 끝난다. */
    private volatile boolean practice;
    /** 허브 둘레의 1대1 스폰 칸. 없으면 -1. 세션이 끝나면 칸을 돌려준다. */
    private volatile int spawnSlot = -1;
    private Location p1Loc;
    private Location p2Loc;
    private Location roundSpawn1;
    private Location roundSpawn2;

    // 사이드바 렌더는 비동기 워커에서 읽는다 → 반드시 volatile (stale/0점 표시 방지).
    private volatile int p1Wins = 0;
    private volatile int p2Wins = 0;
    private volatile int currentRound = 1;

    private final java.util.concurrent.atomic.AtomicInteger p1Hits = new java.util.concurrent.atomic.AtomicInteger(0);
    private final java.util.concurrent.atomic.AtomicInteger p2Hits = new java.util.concurrent.atomic.AtomicInteger(0);
    private final java.util.concurrent.atomic.AtomicInteger p1TotalHits = new java.util.concurrent.atomic.AtomicInteger(0);
    private final java.util.concurrent.atomic.AtomicInteger p2TotalHits = new java.util.concurrent.atomic.AtomicInteger(0);
    private final java.util.List<org.bukkit.scheduler.BukkitTask> scheduledTasks = new java.util.ArrayList<>(4);

    public synchronized void registerTask(org.bukkit.scheduler.BukkitTask task) {
        if (task == null) return;
        if (ended) {
            try { task.cancel(); } catch (Throwable ignored) {}
            return;
        }
        scheduledTasks.add(task);
    }

    public synchronized void cancelTasks() {
        for (org.bukkit.scheduler.BukkitTask t : scheduledTasks) {
            try {
                if (t != null && !t.isCancelled()) t.cancel();
            } catch (Throwable ignored) {}
        }
        scheduledTasks.clear();
    }

    public FightSession(UUID p1, UUID p2, Kit kit, Cell cell) {
        this(p1, p2, kit, cell, DuelSettings.fromKit(kit, 1));
    }

    public FightSession(UUID p1, UUID p2, Kit kit, Cell cell, DuelSettings settings) {
        this.p1 = java.util.Objects.requireNonNull(p1, "p1 cannot be null");
        this.p2 = java.util.Objects.requireNonNull(p2, "p2 cannot be null");
        if (p1.equals(p2)) {
            throw new IllegalArgumentException("p1 and p2 cannot be the same player");
        }
        this.kit = kit;
        this.cell = cell;
        this.settings = (settings != null) ? settings : DuelSettings.fromKit(kit, 1);
    }

    public UUID p1() { return p1; }
    public UUID p2() { return p2; }
    public Kit kit() { return kit; }
    public Cell cell() { return cell; }
    public DuelSettings settings() { return settings; }
    public synchronized State state() { return state; }
    public synchronized void setState(State state) { this.state = state; }
    public synchronized boolean isFighting() { return !ended && state == State.FIGHTING; }

    public boolean isPractice() { return practice; }
    public void setPractice(boolean practice) { this.practice = practice; }

    public int spawnSlot() { return spawnSlot; }
    public void setSpawnSlot(int spawnSlot) { this.spawnSlot = spawnSlot; }

    public synchronized boolean isEnded() { return ended; }
    public synchronized void markEnded() { this.ended = true; }

    /** 원자적 종료 선점. 성공한 호출자만 정리 로직을 수행한다. */
    public synchronized boolean tryEnd() {
        if (ended) return false;
        ended = true;
        return true;
    }

    public boolean has(UUID uuid) {
        if (uuid == null) return false;
        return p1.equals(uuid) || p2.equals(uuid);
    }

    public UUID opponentOf(UUID uuid) {
        if (uuid == null) return null;
        if (p1.equals(uuid)) return p2;
        if (p2.equals(uuid)) return p1;
        return null;
    }

    public void setLocations(Location loc1, Location loc2) {
        this.p1Loc = loc1 != null ? loc1.clone() : null;
        this.p2Loc = loc2 != null ? loc2.clone() : null;
    }

    public Location locOf(UUID uuid) {
        if (uuid == null) return null;
        if (p1.equals(uuid)) return p1Loc;
        if (p2.equals(uuid)) return p2Loc;
        return null;
    }

    public void setRoundSpawns(Location s1, Location s2) {
        this.roundSpawn1 = s1 != null ? s1.clone() : null;
        this.roundSpawn2 = s2 != null ? s2.clone() : null;
    }

    public Location roundSpawnOf(UUID uuid) {
        if (uuid == null) return null;
        if (p1.equals(uuid)) return roundSpawn1;
        if (p2.equals(uuid)) return roundSpawn2;
        return null;
    }

    public int targetWins() {
        return settings.targetWins();
    }

    public int p1Wins() { return p1Wins; }
    public int p2Wins() { return p2Wins; }
    public int currentRound() { return currentRound; }

    public int winsOf(UUID uuid) {
        if (p1.equals(uuid)) return p1Wins;
        if (p2.equals(uuid)) return p2Wins;
        return 0;
    }

    public synchronized int addWin(UUID winner) {
        if (p1.equals(winner)) {
            p1Wins++;
            return p1Wins;
        } else if (p2.equals(winner)) {
            p2Wins++;
            return p2Wins;
        }
        return 0;
    }

    public int hitsOf(UUID uuid) {
        if (p1.equals(uuid)) return p1Hits.get();
        if (p2.equals(uuid)) return p2Hits.get();
        return 0;
    }

    public int totalHitsOf(UUID uuid) {
        if (p1.equals(uuid)) return p1TotalHits.get();
        if (p2.equals(uuid)) return p2TotalHits.get();
        return 0;
    }

    public int addHit(UUID uuid) {
        if (p1.equals(uuid)) {
            p1TotalHits.incrementAndGet();
            return p1Hits.incrementAndGet();
        } else if (p2.equals(uuid)) {
            p2TotalHits.incrementAndGet();
            return p2Hits.incrementAndGet();
        }
        return 0;
    }

    public void resetHits() {
        p1Hits.set(0);
        p2Hits.set(0);
    }

    public synchronized void nextRound() {
        if (ended) return;
        this.currentRound++;
        resetHits();
    }

    public boolean hasWonMatch(UUID player) {
        if (!has(player)) return false;
        return winsOf(player) >= targetWins();
    }
}
