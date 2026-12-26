package com.meteus.pot;

import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import com.meteus.lobby.LobbyChunkGenerator;
import com.meteus.schematic.Schematic;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.io.File;

/**
 * POT 아레나 서비스.
 * - POT 전용 월드 로드 (POT.schem 스케매틱 기반 청크 생성)
 * - DPOT 킷 자동 지급
 * - 즉석 아레나 입장 & 전투
 */
public final class POTService implements Listener {

    public static final String WORLD_NAME = "POT";

    private final Plugin plugin;
    private final KitRegistry kitRegistry;
    private World potWorld;
    private Location potSpawn;
    private LobbyChunkGenerator generator;
    private Schematic schematic;

    public POTService(Plugin plugin, KitRegistry kitRegistry) {
        this.plugin = plugin;
        this.kitRegistry = kitRegistry;
    }

    public void init() {
        loadPotWorld();
    }

    public void shutdown() {
        if (generator != null) {
            generator.releaseSchematic();
            generator = null;
        }
        schematic = null;
    }

    private Schematic loadPotSchematic() {
        File file = findPotSchematic();
        if (file != null && file.exists()) {
            try {
                plugin.getLogger().info("[POT] 파일에서 POT.schem 로딩 시작: " + file.getAbsolutePath());
                return Schematic.load(file);
            } catch (Throwable t) {
                plugin.getLogger().warning("[POT] POT.schem 파일 로드 실패: " + t.getMessage());
            }
        }

        // JAR 내부 리소스에서 탐색
        try {
            java.io.InputStream res = plugin.getResource("POT.schem");
            if (res != null) {
                try (java.io.InputStream in = res) {
                    plugin.getLogger().info("[POT] JAR 리소스에서 POT.schem 로딩 중...");
                    Schematic s = Schematic.load(in);
                    try {
                        plugin.saveResource("POT.schem", false);
                    } catch (Throwable ignored) {}
                    return s;
                }
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("[POT] JAR 리소스 POT.schem 로드 실패: " + t.getMessage());
        }

        return null;
    }

    private File findPotSchematic() {
        // 1. plugin data folder
        File f1 = new File(plugin.getDataFolder(), "POT.schem");
        if (f1.exists()) return f1;
        // 2. server root folder
        File f2 = new File("POT.schem");
        if (f2.exists()) return f2;
        // 3. run folder
        File f3 = new File("run", "POT.schem");
        if (f3.exists()) return f3;
        return null;
    }

    private void loadPotWorld() {
        schematic = loadPotSchematic();
        if (schematic != null) {
            generator = new LobbyChunkGenerator(schematic, 64);
            plugin.getLogger().info("[POT] POT.schem 로드 성공 (" + schematic.width() + "x"
                    + schematic.height() + "x" + schematic.length() + ")");
        } else {
            plugin.getLogger().warning("[POT] POT.schem 파일을 찾을 수 없습니다.");
        }

        WorldCreator creator = new WorldCreator(WORLD_NAME);
        if (generator != null) {
            creator.generator(generator);
        }
        creator.environment(World.Environment.NORMAL);
        creator.generateStructures(false);

        // 플러그인 리로드 시에는 이미 로드된 월드를 먼저 찾는다.
        // Paper 는 월드를 소문자 키로 등록하므로 "POT" 이름 조회는 null 이 되고,
        // 그 상태로 createWorld 를 호출하면 "이미 존재하는 월드" IllegalArgumentException 으로
        // onEnable 전체가 실패한다.
        potWorld = Bukkit.getWorld(WORLD_NAME);
        if (potWorld == null) {
            potWorld = Bukkit.getWorld(WORLD_NAME.toLowerCase(java.util.Locale.ROOT));
        }
        if (potWorld == null) {
            try {
                potWorld = creator.createWorld();
            } catch (Throwable t) {
                plugin.getLogger().warning("[POT] POT 월드 생성 실패: " + t.getMessage());
                potWorld = Bukkit.getWorld(WORLD_NAME.toLowerCase(java.util.Locale.ROOT));
            }
        }

        if (potWorld != null) {
            applyWorldSettings(potWorld);
            if (generator != null) {
                potSpawn = generator.findSafeSpawn(potWorld);
            } else {
                potSpawn = potWorld.getSpawnLocation();
                if (potSpawn.getY() <= 0) {
                    potSpawn = new Location(potWorld, 0.5, 65, 0.5, 0f, 0f);
                }
            }
            potWorld.setSpawnLocation(potSpawn.getBlockX(), potSpawn.getBlockY(), potSpawn.getBlockZ());
            plugin.getLogger().info("[POT] POT 월드 로드 완료! 스폰 지점: " + potSpawn);
        } else {
            plugin.getLogger().severe("[POT] POT 월드를 로드할 수 없습니다!");
        }
    }

    private void applyWorldSettings(World w) {
        w.setDifficulty(Difficulty.HARD);
        w.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        w.setGameRule(GameRules.NATURAL_HEALTH_REGENERATION, true);
        w.setGameRule(GameRules.ADVANCE_TIME, false);
        w.setGameRule(GameRules.ADVANCE_WEATHER, false);
        w.setGameRule(GameRules.KEEP_INVENTORY, true);
        w.setGameRule(GameRules.SHOW_DEATH_MESSAGES, true);
        // 발전 과제 토스트/달성 채팅 알림 금지.
        w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        w.setGameRule(GameRules.SPAWN_MOBS, false);
        w.setGameRule(GameRules.RANDOM_TICK_SPEED, 0);
        // POT 은 넓은 맵에서 상대를 찾아야 하므로 위치 표시줄을 켠다.
        w.setGameRule(GameRules.LOCATOR_BAR, true);
        w.setTime(6000);
        w.setStorm(false);
        w.setThundering(false);
    }

    public World potWorld() {
        return potWorld;
    }

    public Location potSpawn() {
        return potSpawn != null ? potSpawn.clone() : null;
    }

    /** POT 아레나 고정 스폰 후보 (x, y, z). 입장·낙하 복귀 시 이 중 한 곳이 무작위로 선택된다. */
    private static final double[][] SPAWN_POINTS = {
            {19.5, 68, -6.5}, {36.5, 68, -3.5}, {46.5, 71, 15.5}, {-7.5, 68, -9.5},
            {-35.5, 72, 0}, {-26.5, 68, 9.5}, {-21.5, 69, -5.5}, {8.5, 74, -14.5},
            {-17.5, 74, -2.5}, {3.5, 74, 4.5}, {20.5, 69, 10.5}, {23.5, 68, 18.5},
            {34.5, 68, -13.5}, {9.5, 69, 15.5}, {9.5, 68, 5.5}
    };

    /** 고정 스폰 후보 중 하나를 무작위로 골라 반환한다. 월드가 없으면 null. */
    public Location randomSpawn() {
        if (potWorld == null) return null;
        double[] p = SPAWN_POINTS[java.util.concurrent.ThreadLocalRandom.current().nextInt(SPAWN_POINTS.length)];
        return new Location(potWorld, p[0], p[1], p[2], 0f, 0f);
    }

    public boolean isPotWorld(World world) {
        return world != null && potWorld != null && world.equals(potWorld);
    }

    /** 빨간 안내. 레거시 색 문자를 붙이지 않는다. */
    public static Component alert(String text) {
        return Component.text(text == null ? "" : text, NamedTextColor.RED);
    }

    public void joinPot(Player player) {
        if (player == null || !player.isOnline()) return;
        if (potWorld == null) {
            player.sendMessage(alert("현재 POT 월드가 준비되지 않았습니다."));
            return;
        }
        var wp = com.meteus.MeteusPlugin.getInstance();
        if (wp != null && wp.ffaManager() != null) {
            if (wp.ffaManager().isInFight(player)) {
                player.sendMessage(alert("전투 중에는 POT 아레나로 이동할 수 없습니다."));
                return;
            }
            if (wp.ffaManager().isSpectating(player)) {
                player.sendMessage(alert("관전 중에는 POT 아레나로 이동할 수 없습니다. (/spectate 종료 후 이용)"));
                return;
            }
        }
        if (wp != null && wp.partyBattleService() != null && wp.partyBattleService().isInBattle(player)) {
            player.sendMessage(alert("팀전 중에는 POT 아레나로 이동할 수 없습니다."));
            return;
        }
        if (wp != null && wp.combatTagService() != null && wp.combatTagService().isInCombat(player)) {
            player.sendMessage(alert("전투 태그 중에는 POT 아레나로 이동할 수 없습니다."));
            return;
        }
        Location spawn = randomSpawn();
        if (spawn == null) {
            player.sendMessage(alert("POT 아레나 스폰 지점을 찾지 못했습니다. 잠시 후 다시 시도해주세요."));
            return;
        }
        // 비동기 텔레포트 성공을 확인한 뒤에만 랭크 큐 제거 및 킷/상태 초기화를 적용한다.
        player.teleportAsync(spawn).whenComplete((ok, err) -> {
            Runnable apply = () -> {
                if (err != null || !Boolean.TRUE.equals(ok) || !player.isOnline() || !isPotWorld(player.getWorld())) {
                    if (player.isOnline()) {
                        player.sendMessage(alert("POT 아레나로 이동할 수 없습니다."));
                    }
                    return;
                }
                if (wp != null && wp.rankedService() != null) wp.rankedService().leaveQueue(player);
                com.meteus.util.Players.reset(player);
                player.setGameMode(GameMode.SURVIVAL);
                giveDpotKit(player);
            };
            if (Bukkit.isPrimaryThread() || plugin == null || !plugin.isEnabled()) {
                apply.run();
            } else {
                Bukkit.getScheduler().runTask(plugin, apply);
            }
        });
    }

    public void giveDpotKit(Player player) {
        Kit dpot = kitRegistry.getKit("DPOT");
        if (dpot != null) {
            dpot.apply(player);
        }
    }
}
