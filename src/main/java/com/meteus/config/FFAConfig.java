package com.meteus.config;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class FFAConfig {

    public record HotbarEntry(int slot, Material type, String name, String action) {}

    private final String serverName;
    private final String serverAddress;
    private final String worldName;
    private final int surfaceY;
    private final int platformRadius;
    private final int cellSpacing;
    private final int cellPoolTarget;
    private final int cellsPerIsolationKit;
    private final int blocksPerTick;
    private final int bootPrebuildStaggerTicks;
    private final int countdownSeconds;
    private final int isolatedCountdownSeconds;
    private final int postCountdownGraceTicks;
    private final boolean combatLogIsLoss;
    private final int challengeTimeoutTicks;
    private final String defaultKitId;
    private final String scoreboardTitle;
    private final List<HotbarEntry> hotbar;
    private final String storageFile;
    private final String motd;
    private final String serverIconFile;

    public FFAConfig(FileConfiguration c) {
        String configuredName = c.getString("server.name", "METEUS");
        this.serverName = (configuredName == null || configuredName.isBlank()) ? "METEUS" : configuredName;
        String configuredAddr = c.getString("server.address", "meteus.ggm.kr");
        this.serverAddress = (configuredAddr == null || configuredAddr.isBlank()) ? "meteus.ggm.kr" : configuredAddr;
        String configuredWorld = c.getString("arena.world-name", "meteus_ffa");
        this.worldName = (configuredWorld == null || configuredWorld.isBlank()) ? "meteus_ffa" : configuredWorld.trim();
        this.surfaceY = Math.max(-60, Math.min(320, c.getInt("arena.surface-y", 1)));
        this.platformRadius = Math.max(16, c.getInt("arena.platform-radius", 75));
        this.cellSpacing = Math.max(64, c.getInt("arena.cell-spacing", 2000));
        // 부트 시 미리 빌드해 둘 격리 셀 개수. 동시 격리 매치 동시 진행 한도.
        this.cellPoolTarget = Math.max(1, c.getInt("arena.cell-pool-target", 4));
        // 격리(requiresIsolation=true) 킷 하나당 미리 빌드해 둘 셀 개수.
        // 부트 시 격리 킷 전부 × 이 값 만큼 풀을 채워둔다. 0이면 cell-pool-target을 그대로 사용.
        // 예비 셀 기본 5: 매치 1개 시작마다 1개씩 즉시 보충되어 항상 5개의 READY 예비 셀 유지.
        this.cellsPerIsolationKit = Math.max(0, c.getInt("arena.cells-per-isolation-kit", 5));
        // FAWE식 고속 빌드: 50ms당 전 셀 합산 24000 (셀당 최소 4000 보장, ArenaService.tickBuilder).
        this.blocksPerTick = Math.max(2000, c.getInt("arena.blocks-per-tick", 24000));
        // 부트 시 셀을 몇 틱 간격으로 띄워서 시작할지. 0 = 전부 동시에 시작(권장).
        this.bootPrebuildStaggerTicks = Math.max(0, c.getInt("arena.boot-prebuild-stagger-ticks", 0));
        this.countdownSeconds = Math.max(0, c.getInt("combat.countdown-seconds", 3));
        this.isolatedCountdownSeconds = Math.max(0, c.getInt("combat.isolated-countdown-seconds", 3));
        this.postCountdownGraceTicks = Math.max(0, c.getInt("combat.post-countdown-grace-ticks", 10));
        this.combatLogIsLoss = c.getBoolean("combat.combat-log-counts-as-loss", true);
        this.challengeTimeoutTicks = Math.max(20, c.getInt("combat.challenge-timeout-ticks", 200));
        String configuredDefaultKit = c.getString("kits.default", "SWORD");
        this.defaultKitId = (configuredDefaultKit == null || configuredDefaultKit.isBlank()
                ? "SWORD"
                : configuredDefaultKit.trim().toUpperCase(java.util.Locale.ROOT));
        String configuredTitle = c.getString("scoreboard.title", "<gradient:#FFEB84:#FFB908><bold>METEUS</bold></gradient>");
        this.scoreboardTitle = configuredTitle == null ? "<gradient:#FFEB84:#FFB908><bold>METEUS</bold></gradient>" : configuredTitle;
        this.hotbar = parseHotbar(c);
        String configuredStorage = c.getString("storage.file", "stats.db");
        this.storageFile = (configuredStorage == null || configuredStorage.isBlank()) ? "stats.db" : configuredStorage.trim();
        this.motd = c.getString("server.motd", "");
        this.serverIconFile = c.getString("server.icon", "server-icon.png");
    }

    private static List<HotbarEntry> parseHotbar(FileConfiguration c) {
        Map<Integer, HotbarEntry> bySlot = new LinkedHashMap<>();
        for (Map<?, ?> map : c.getMapList("hotbar")) {
            Object slotO = map.get("slot");
            Object typeO = map.get("type");
            Object actionO = map.get("action");
            if (slotO == null || typeO == null || actionO == null) continue;
            int slot;
            try {
                slot = (slotO instanceof Number n) ? n.intValue() : Integer.parseInt(String.valueOf(slotO).trim());
            } catch (NumberFormatException e) {
                continue;
            }
            Material type = Material.matchMaterial(String.valueOf(typeO));
            if (type == null || slot < 0 || slot > 8) continue;
            String name = map.get("name") == null ? "" : String.valueOf(map.get("name"));
            bySlot.put(slot, new HotbarEntry(slot, type, name, String.valueOf(actionO)));
        }
        return Collections.unmodifiableList(new ArrayList<>(bySlot.values()));
    }

    public String serverName() { return serverName; }
    public String serverAddress() { return serverAddress; }
    public String worldName() { return worldName; }
    public int surfaceY() { return surfaceY; }
    public int platformRadius() { return platformRadius; }
    public int cellSpacing() { return cellSpacing; }
    public int cellPoolTarget() { return cellPoolTarget; }
    public int cellsPerIsolationKit() {
        // 0이면 기존 호환을 위해 cell-pool-target 값을 그대로 사용 (킷당 = 공유 풀 크기).
        return cellsPerIsolationKit > 0 ? cellsPerIsolationKit : cellPoolTarget;
    }
    public int blocksPerTick() { return blocksPerTick; }
    public int bootPrebuildStaggerTicks() { return bootPrebuildStaggerTicks; }
    public int countdownSeconds() { return countdownSeconds; }
    public int isolatedCountdownSeconds() { return isolatedCountdownSeconds; }
    public int postCountdownGraceTicks() { return postCountdownGraceTicks; }
    public boolean combatLogIsLoss() { return combatLogIsLoss; }
    public int challengeTimeoutTicks() { return challengeTimeoutTicks; }
    public String defaultKitId() { return defaultKitId; }
    public String scoreboardTitle() { return scoreboardTitle; }
    public List<HotbarEntry> hotbar() { return hotbar; }
    public String storageFile() { return storageFile; }
    public String motd() { return motd; }
    public String serverIconFile() { return serverIconFile; }
}
