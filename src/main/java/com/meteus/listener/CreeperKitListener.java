package com.meteus.listener;

import com.meteus.arena.ArenaService;
import com.meteus.battle.PartyBattleService;
import com.meteus.game.FFAManager;
import com.meteus.game.FightSession;
import com.meteus.kit.Kit;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * 크리퍼 킷(CREEPER) 전용 TNT·크리퍼 알 즉시 점화 리스너.
 *
 * <p>기존 외부 {@code Creper} 플러그인의 기능을 {@code weirdhubplugin} 내부로 통합하되,
 * {@code cpvp_kit} 스코어보드 태그 폴링 없이 실제 전투 상태({@link FFAManager} 및
 * {@link PartyBattleService})를 직접 조회해 <b>크리퍼 킷을 실제로 플레이 중인 경우에만</b> 동작한다.</p>
 */
public final class CreeperKitListener implements Listener {

    public static final String KIT_ID = "CREEPER";
    private static final String LEGACY_KIT_TAG = "cpvp_kit";

    /** 설치 직후 점화된 TNT가 위로 뛰어오르는 초기 수직 속도. */
    private static final double TNT_JUMP_MOTION = 0.2;
    /** 기본 좌우 드리프트 범위: [-20, 20] * 0.001 = +/-0.02. */
    private static final int DEFAULT_TNT_DRIFT_RANGE = 20;
    private static final int DEFAULT_FUSE_TICKS = 20;
    private static final double DEFAULT_TNT_RISE = 0.5;
    private static final int DEFAULT_CREEPER_FUSE_OFFSET_TICKS = 4;

    private final Plugin plugin;
    private final FFAManager ffa;
    private final PartyBattleService battle;
    private final SplittableRandom random = new SplittableRandom();

    /** 같은 틱 안에서 크리퍼 알을 사용한 크리퍼 킷 플레이어 목록. */
    private int kitEggTick = -1;
    private final Map<UUID, Location> pendingKitEggUsers = new HashMap<>();

    private boolean tntAutoPrime;
    private int tntFuseTicks;
    private double tntRise;
    private boolean tntJump;
    private int tntDriftRange;
    private int creeperFuseTicks;
    private boolean creeperPaperFuseOffset;
    private int creeperFuseOffsetTicks;

    public CreeperKitListener(Plugin plugin, FFAManager ffa, PartyBattleService battle) {
        this.plugin = plugin;
        this.ffa = ffa;
        this.battle = battle;
        reloadSettings();
    }

    public void reloadSettings() {
        FileConfiguration cfg = null;
        try {
            cfg = plugin != null ? plugin.getConfig() : null;
        } catch (Throwable ignored) {}
        tntAutoPrime = cfg == null || cfg.getBoolean("creeper-kit.tnt.auto-prime", true);
        tntFuseTicks = Math.max(1, cfg != null ? cfg.getInt("creeper-kit.tnt.fuse-ticks", DEFAULT_FUSE_TICKS) : DEFAULT_FUSE_TICKS);
        tntRise = Math.max(0.0, cfg != null ? cfg.getDouble("creeper-kit.tnt.rise", DEFAULT_TNT_RISE) : DEFAULT_TNT_RISE);
        tntJump = cfg == null || cfg.getBoolean("creeper-kit.tnt.jump", true);
        tntDriftRange = Math.max(0, cfg != null ? cfg.getInt("creeper-kit.tnt.drift-range", DEFAULT_TNT_DRIFT_RANGE) : DEFAULT_TNT_DRIFT_RANGE);
        creeperFuseTicks = Math.max(1, cfg != null ? cfg.getInt("creeper-kit.creeper.fuse-ticks", DEFAULT_FUSE_TICKS) : DEFAULT_FUSE_TICKS);
        creeperPaperFuseOffset = cfg == null || cfg.getBoolean("creeper-kit.creeper.paper-fuse-offset", true);
        creeperFuseOffsetTicks = Math.max(0, cfg != null ? cfg.getInt("creeper-kit.creeper.fuse-offset-ticks", DEFAULT_CREEPER_FUSE_OFFSET_TICKS) : DEFAULT_CREEPER_FUSE_OFFSET_TICKS);
    }

    public void shutdown() {
        pendingKitEggUsers.clear();
        kitEggTick = -1;
    }

    /** 이 플레이어가 현재 아레나 월드에서 크리퍼 킷으로 실제 전투 중인지 판별한다. */
    public boolean isActiveCreeperKitPlayer(Player player) {
        if (player == null || !player.isOnline() || player.isDead()) return false;
        GameMode mode = player.getGameMode();
        if (mode == GameMode.SPECTATOR || mode == GameMode.CREATIVE) return false;
        if (ffa == null) return false;
        ArenaService arena = ffa.arena();
        if (arena == null || !arena.isArenaWorld(player.getWorld())) return false;
        if (ffa.isSpectating(player) || ffa.isFrozen(player)) return false;
        if (battle != null && battle.isInBattle(player)) {
            return battle.isFighting(player) && isCreeperKit(battle.kitOf(player));
        }
        FightSession session = ffa.getFight(player);
        return session != null && session.isFighting() && isCreeperKit(session.kit());
    }

    public static boolean isCreeperKit(Kit kit) {
        return kit != null && KIT_ID.equalsIgnoreCase(kit.id());
    }

    public static int computeCreeperMaxFuseTicks(int fuseTicks, boolean applyOffset, int offsetTicks) {
        int base = Math.max(1, fuseTicks);
        int offset = applyOffset ? Math.max(0, offsetTicks) : 0;
        return base + offset;
    }

    public static double computeDrift(int driftRange, int randomSampleInclusive) {
        if (driftRange <= 0) return 0.0;
        return randomSampleInclusive * 0.001;
    }

    // ------------------------------------------------------------------
    // TNT: 크리퍼 킷 전투 중 설치 시 즉시 점화
    // ------------------------------------------------------------------

    // ProtectionListener(NORMAL)가 셀 경계/맵 파괴 여부를 검사한 뒤, 허용된 설치만 점화한다.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTntPlace(BlockPlaceEvent event) {
        if (!tntAutoPrime || !event.canBuild()) return;
        Block block = event.getBlockPlaced();
        if (block.getType() != Material.TNT) return;

        Player player = event.getPlayer();
        if (!isActiveCreeperKitPlayer(player)) return;

        Location at = block.getLocation();
        BlockData replacedData = event.getBlockReplacedState().getBlockData();

        // 설치를 취소해 블록이 남지 않게 하고, 아이템을 직접 1개 차감한 뒤 점화 엔티티를 소환한다.
        event.setCancelled(true);
        consumeOneTnt(event);
        primeTnt(at, player);

        Block leftover = at.getBlock();
        if (leftover.getType() == Material.TNT) {
            leftover.setBlockData(replacedData, false);
        }
    }

    private void consumeOneTnt(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE) return;
        PlayerInventory inv = player.getInventory();
        EquipmentSlot slot = event.getHand() == EquipmentSlot.OFF_HAND
                ? EquipmentSlot.OFF_HAND
                : EquipmentSlot.HAND;
        ItemStack stack = inv.getItem(slot);
        if (stack == null || stack.getType() != Material.TNT) return;
        if (stack.getAmount() <= 1) {
            inv.setItem(slot, null);
        } else {
            ItemStack smaller = stack.clone();
            smaller.setAmount(stack.getAmount() - 1);
            inv.setItem(slot, smaller);
        }
    }

    private TNTPrimed primeTnt(Location center, Player source) {
        World world = center.getWorld();
        if (world == null) return null;
        Location spawnAt = center.clone().add(0.5, tntRise, 0.5);
        return world.spawn(spawnAt, TNTPrimed.class, entity -> {
            entity.setFuseTicks(tntFuseTicks);
            entity.setPersistent(false);
            if (source != null) {
                entity.setSource(source);
            }
            if (tntJump) {
                entity.setVelocity(new Vector(nextDrift(), TNT_JUMP_MOTION, nextDrift()));
            }
        });
    }

    private double nextDrift() {
        if (tntDriftRange == 0) return 0.0;
        int sample = random.nextInt(tntDriftRange * 2 + 1) - tntDriftRange;
        return computeDrift(tntDriftRange, sample);
    }

    // ------------------------------------------------------------------
    // Creeper: 크리퍼 킷 전투 중 생성 알로 소환 시 즉시 점화
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onKitEggUse(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_BLOCK && action != Action.RIGHT_CLICK_AIR) return;
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.CREEPER_SPAWN_EGG) return;

        Location hint = event.getClickedBlock() != null
                ? event.getClickedBlock().getLocation().add(0.5, 0.5, 0.5)
                : event.getPlayer().getLocation();
        recordKitEggUser(event.getPlayer(), hint);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onKitEggInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItem(event.getHand());
        if (item.getType() != Material.CREEPER_SPAWN_EGG) return;
        recordKitEggUser(player, event.getRightClicked().getLocation());
    }

    private void recordKitEggUser(Player player, Location targetHint) {
        if (!isActiveCreeperKitPlayer(player)) return;
        int currentTick = Bukkit.getCurrentTick();
        if (kitEggTick != currentTick) {
            kitEggTick = currentTick;
            pendingKitEggUsers.clear();
        }
        pendingKitEggUsers.put(player.getUniqueId(), targetHint);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCreeperSpawn(CreatureSpawnEvent event) {
        if (!(event.getEntity() instanceof Creeper creeper)) return;
        if (event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.SPAWNER_EGG) return;
        if (ffa == null || ffa.arena() == null || !ffa.arena().isArenaWorld(creeper.getWorld())) return;
        if (kitEggTick != Bukkit.getCurrentTick() || pendingKitEggUsers.isEmpty()) return;

        Location spawnLoc = creeper.getLocation();
        Player bestPlayer = null;
        double bestDistSq = 8.0 * 8.0;
        for (Map.Entry<UUID, Location> entry : pendingKitEggUsers.entrySet()) {
            Player user = Bukkit.getPlayer(entry.getKey());
            if (user == null || !isActiveCreeperKitPlayer(user) || user.getWorld() != creeper.getWorld()) {
                continue;
            }
            double distSq = user.getLocation().distanceSquared(spawnLoc);
            Location hint = entry.getValue();
            if (hint != null && hint.getWorld() == creeper.getWorld()) {
                distSq = Math.min(distSq, hint.distanceSquared(spawnLoc));
            }
            if (distSq <= bestDistSq) {
                bestDistSq = distSq;
                bestPlayer = user;
            }
        }
        if (bestPlayer == null) return;

        pendingKitEggUsers.remove(bestPlayer.getUniqueId());
        igniteCreeper(creeper, bestPlayer);
    }

    private void igniteCreeper(Creeper creeper, Player source) {
        creeper.setMaxFuseTicks(computeCreeperMaxFuseTicks(creeperFuseTicks, creeperPaperFuseOffset, creeperFuseOffsetTicks));
        creeper.setFuseTicks(0);
        creeper.setPersistent(false);
        if (source != null) {
            // 점화자(entityIgniter)를 함께 기록해 킬 크레딧이 정상 귀속되도록 한다.
            creeper.ignite(source);
        } else {
            creeper.setIgnited(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        // 구형 외부 Creper 플러그인 시절 NBT에 남았을 수 있는 레거시 태그 정리.
        event.getPlayer().removeScoreboardTag(LEGACY_KIT_TAG);
    }
}
