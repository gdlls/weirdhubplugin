package com.meteus.leaderboard;

import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class LeaderboardHologram {

    public static final String TAG_KEY = "leaderboard_entity";

    /** 줄 간격 (블록). 텍스트 scale 과 맞물려 줄 사이가 붙어 보이도록 조정. */
    public static final double LINE_SPACING = 0.25;
    /** 홀로그램 하단 줄의 기준 위치 대비 높이 오프셋. */
    private static final double BASE_Y_OFFSET = 1.8;
    private static final float TEXT_SCALE = 0.9f;

    private final Plugin plugin;
    private final String id;
    private final LeaderboardType type;
    private final Location location;
    /** 메인 스레드(클릭)에서 바뀌고 IO 스레드에서 읽힌다. */
    private volatile int filterIndex = 0;

    /** 위에서 아래 순서의 줄별 TextDisplay UUID. */
    private final List<UUID> lineUuids = new ArrayList<>();
    private List<Component> lastLines = List.of();
    private UUID interactionUuid;

    public LeaderboardHologram(Plugin plugin, String id, LeaderboardType type, Location location) {
        this.plugin = plugin;
        this.id = id;
        this.type = type;
        this.location = location != null ? location.clone() : null;
    }

    public String id() { return id; }
    public LeaderboardType type() { return type; }
    public Location location() { return location != null ? location.clone() : null; }
    public int filterIndex() { return filterIndex; }
    public String currentFilter() { return type.filters()[filterIndex]; }

    /** 현재 이 홀로그램이 소유한 엔티티인지 (고아 엔티티 판별용). */
    public synchronized boolean owns(UUID entityId) {
        return entityId != null && (entityId.equals(interactionUuid) || lineUuids.contains(entityId));
    }

    public void nextFilter() {
        filterIndex = (filterIndex + 1) % type.filters().length;
    }

    public void prevFilter() {
        filterIndex = (filterIndex - 1 + type.filters().length) % type.filters().length;
    }

    public synchronized void spawn() {
        if (location == null || location.getWorld() == null) return;
        despawn();

        World world = location.getWorld();
        NamespacedKey key = new NamespacedKey(plugin, TAG_KEY);

        // 1. 줄마다 TextDisplay 하나씩 (위 -> 아래)
        int count = lastLines.isEmpty() ? LeaderboardService.LINE_COUNT : lastLines.size();
        for (int i = 0; i < count; i++) {
            Location lineLoc = lineLocation(i, count);
            Component text = i < lastLines.size() ? lastLines.get(i) : Component.empty();
            TextDisplay td = world.spawn(lineLoc, TextDisplay.class, display -> {
                display.setBillboard(Display.Billboard.CENTER);
                display.setShadowed(true);
                display.setDefaultBackground(false);
                display.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                display.setLineWidth(200);
                display.setTransformation(new Transformation(
                        new Vector3f(0f, 0f, 0f),
                        new AxisAngle4f(),
                        new Vector3f(TEXT_SCALE, TEXT_SCALE, TEXT_SCALE),
                        new AxisAngle4f()
                ));
                display.text(text);
                // 청크 저장에 포함하지 않는다: 저장되면 청크 재로드 시 재스폰과 겹쳐 홀로그램이 중복된다.
                display.setPersistent(false);
                display.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
            });
            lineUuids.add(td.getUniqueId());
        }

        // 2. Interaction (클릭 판정) - 전체 줄 높이를 덮는다
        Location interactLoc = location.clone().add(0, 0.5, 0);
        float height = (float) (BASE_Y_OFFSET - 0.5 + count * LINE_SPACING);
        Interaction inter = world.spawn(interactLoc, Interaction.class, i -> {
            i.setInteractionWidth(2.2f);
            i.setInteractionHeight(height);
            i.setResponsive(true);
            i.setPersistent(false);
            i.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        });
        interactionUuid = inter.getUniqueId();
    }

    /** index 0 = 맨 위 줄. 맨 아래 줄이 BASE_Y_OFFSET 에 오도록 위에서부터 내려온다. */
    private Location lineLocation(int index, int count) {
        double y = BASE_Y_OFFSET + (count - 1 - index) * LINE_SPACING;
        return location.clone().add(0, y, 0);
    }

    public synchronized void despawn() {
        if (location == null || location.getWorld() == null) return;
        World world = location.getWorld();

        for (UUID uuid : lineUuids) {
            Entity e = world.getEntity(uuid);
            if (e != null) e.remove();
        }
        lineUuids.clear();
        if (interactionUuid != null) {
            Entity e = world.getEntity(interactionUuid);
            if (e != null) e.remove();
            interactionUuid = null;
        }
    }

    public synchronized void ensureSpawned() {
        if (location == null || location.getWorld() == null) return;
        World world = location.getWorld();
        if (!world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) return;
        int expectedLines = lastLines.isEmpty() ? LeaderboardService.LINE_COUNT : lastLines.size();
        boolean intact = lineUuids.size() == expectedLines && interactionUuid != null
                && world.getEntity(interactionUuid) != null;
        if (intact) {
            for (UUID lineUuid : lineUuids) {
                if (!(world.getEntity(lineUuid) instanceof TextDisplay)) {
                    intact = false;
                    break;
                }
            }
        }
        if (!intact) {
            spawn();
        }
    }

    public synchronized void updateDisplay(List<Component> lines) {
        if (location == null || location.getWorld() == null) return;
        World world = location.getWorld();
        lastLines = List.copyOf(lines);

        boolean intact = lineUuids.size() == lastLines.size() && interactionUuid != null;
        if (intact) {
            for (int i = 0; i < lineUuids.size(); i++) {
                if (!(world.getEntity(lineUuids.get(i)) instanceof TextDisplay)) {
                    intact = false;
                    break;
                }
            }
        }
        if (!intact) {
            spawn();
            return;
        }
        for (int i = 0; i < lineUuids.size(); i++) {
            if (world.getEntity(lineUuids.get(i)) instanceof TextDisplay td) {
                Component next = lastLines.get(i);
                // 같은 내용이면 다시 쓰지 않는다(3초마다 15줄 × 4개 홀로그램의 불필요한 변환/메타데이터 갱신 방지).
                if (!next.equals(td.text())) td.text(next);
            }
        }
    }
}
