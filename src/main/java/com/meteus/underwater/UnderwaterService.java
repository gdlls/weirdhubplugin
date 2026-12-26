package com.meteus.underwater;

import com.meteus.MeteusPlugin;
import com.meteus.kit.Kit;
import com.meteus.util.Players;
import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.concurrent.ThreadLocalRandom;

/** NPC로 바로 입장하는 공용 수중전 아레나. 1v1 격리 셀과 월드를 공유하지 않는다. */
public final class UnderwaterService implements Listener {
    public static final String WORLD_NAME = "underwater";
    private final MeteusPlugin plugin;
    private World world;

    public UnderwaterService(MeteusPlugin plugin) {
        this.plugin = plugin;
    }

    public void init() {
        world = Bukkit.getWorld(WORLD_NAME);
        if (world == null) {
            world = new WorldCreator(WORLD_NAME).generator(new UnderwaterGenerator())
                    .generateStructures(false).createWorld();
        }
        if (world == null) throw new IllegalStateException("수중전 월드 생성 실패");
        world.setDifficulty(Difficulty.HARD);
        world.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        world.setGameRule(GameRules.KEEP_INVENTORY, true);
        Kit kit = plugin.kitRegistry().getKit("UNDERWATER");
        world.setGameRule(GameRules.NATURAL_HEALTH_REGENERATION, kit == null || kit.isNaturalRegen());
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setGameRule(GameRules.RANDOM_TICK_SPEED, 0);
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        // 위치 표시줄은 UHC/난투장과 POT 에서만 켠다.
        world.setGameRule(GameRules.LOCATOR_BAR, false);
        world.setTime(6000);
        world.setStorm(false);
        world.setThundering(false);
        world.setSpawnLocation(0, 35, 0);
        startBottleCleanup();
    }

    /**
     * 수중전에서 물약을 마시면 남는 빈 유리병은 인벤토리에 쌓이거나 물속에 떨어진 채로 남지 않도록
     * 주기적으로 정리한다. (물약은 계속 마시므로 사라지지 않으면 금세 인벤과 아레나를 채운다.)
     */
    private void startBottleCleanup() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (world == null) return;
            for (Player player : world.getPlayers()) {
                if (player.isOnline()) Players.removeEmptyBottles(player);
            }
            for (org.bukkit.entity.Item dropped : world.getEntitiesByClass(org.bukkit.entity.Item.class)) {
                if (dropped.getItemStack().getType() == org.bukkit.Material.GLASS_BOTTLE) dropped.remove();
            }
        }, 20L, 10L);
    }

    public World world() { return world; }

    public boolean isWorld(World candidate) {
        return world != null && world.equals(candidate);
    }

    public Location randomSpawn() {
        if (world == null) return null;
        double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
        return new Location(world, 0.5 + Math.cos(angle) * 16, 35,
                0.5 + Math.sin(angle) * 16, (float) Math.toDegrees(angle) + 90, 0);
    }

    public void join(Player player) {
        if (player == null || !player.isOnline()) return;
        if (world == null || plugin.kitRegistry().getKit("UNDERWATER") == null) {
            player.sendMessage(Text.mini("<red>수중전 아레나가 아직 준비되지 않았습니다.</red>"));
            return;
        }
        String blocked = plugin.ffaManager() != null
                ? plugin.ffaManager().actionRestriction(player, "수중전 아레나로 이동할", false)
                : null;
        if (blocked != null) {
            player.sendMessage(Text.mini("<red>" + blocked + "</red>"));
            return;
        }
        player.teleportAsync(randomSpawn()).whenComplete((ok, error) -> {
            Runnable apply = () -> {
                if (error != null || !Boolean.TRUE.equals(ok) || !player.isOnline() || !isWorld(player.getWorld())) return;
                if (plugin.rankedService() != null) plugin.rankedService().leaveQueue(player);
                Players.reset(player);
                player.setGameMode(GameMode.SURVIVAL);
                giveKit(player);
            };
            if (!plugin.isEnabled()) return;
            if (Bukkit.isPrimaryThread()) apply.run();
            else Bukkit.getScheduler().runTask(plugin, apply);
        });
    }

    public void giveKit(Player player) {
        Kit kit = plugin.kitRegistry().getKit("UNDERWATER");
        if (kit != null) {
            var stats = plugin.dataService() != null ? plugin.dataService().get(player.getUniqueId()) : null;
            kit.apply(player, stats != null ? stats.getLayout(kit) : null);
            Players.applyUnderwaterEffects(player, kit);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        if (!isWorld(event.getPlayer().getWorld())) return;
        event.setRespawnLocation(randomSpawn());
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player player = event.getPlayer();
            if (player.isOnline() && isWorld(player.getWorld())) {
                Players.reset(player);
                player.setGameMode(GameMode.SURVIVAL);
                giveKit(player);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResurrect(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player player) || !isWorld(player.getWorld())) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && isWorld(player.getWorld())) {
                Players.applyUnderwaterEffects(player, plugin.kitRegistry().getKit("UNDERWATER"));
            }
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedPosition() || !isWorld(event.getPlayer().getWorld())) return;
        Location to = event.getTo();
        // 맵(배리어 껍데기) 밖으로 실제 탈출했을 때만 롤백한다. 천장에 머리를 박는 것은
        // 정상적인 수영 동작이므로 다시 아래로 텔레포트시키면 안 된다.
        if (UnderwaterGenerator.isOutsideMap(to.getX(), to.getY(), to.getZ())) {
            event.setTo(randomSpawn());
        }
    }
}
