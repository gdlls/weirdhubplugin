package com.meteus.util;

import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.util.Vector;

/** Paper 전용: 모든 메서드는 메인 스레드에서 호출한다. */
public final class Players {

    private Players() {}

    public static double maxHealth(Player player) {
        AttributeInstance attr = player.getAttribute(Attribute.MAX_HEALTH);
        return attr != null ? attr.getValue() : 20.0;
    }

    public static void heal(Player player) {
        player.setHealth(maxHealth(player));
    }

    /**
     * 불사 킷은 이벤트 데미지를 0으로 둔다. Paper {@code LivingEntity.hurt}는 핸들러가 끝난 뒤
     * 그 0을 {@code lastHurt}로 저장한다. 무적 시간 안의 다음 타격은 {@code amount <= lastHurt}가
     * 거짓이라 더 강한 타로 통과하고, 땅에 있으면 수직 넉백({@code min(0.4, y/2 + strength)})이
     * 매 타 다시 들어간다. COMBO가 무적 틱을 지우고 연타로 하늘로 띄우는 것과 같은 궤적이다.
     * <p>
     * {@code lastHurt} 대입은 이벤트 이후라서 다음 틱에 0으로 남아 있을 때만 원래 데미지를 되돌린다.
     * 그 사이에 실제 피해가 기록됐으면 덮어쓰지 않는다. 복싱은 타수를 계속 세야 하므로 호출하지 않는다.
     */
    public static void keepPaperHitIFrames(Plugin plugin, Player victim, double incomingDamage) {
        if (plugin == null || victim == null || !(incomingDamage > 0.0)) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!victim.isOnline()) return;
            if (victim.getLastDamage() > 0.0) return;
            victim.setLastDamage(incomingDamage);
        });
    }

    public static void reset(Player player) {
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
        player.setFireTicks(0);
        player.setFreezeTicks(0);
        player.setFallDistance(0f);
        player.setArrowsInBody(0);
        player.setVelocity(new Vector(0, 0, 0));
        heal(player);
        player.setAbsorptionAmount(0);
        player.setFoodLevel(20);
        player.setSaturation(0f);
        player.setExhaustion(0f);
        player.setExp(0f);
        player.setLevel(0);
        player.setMaximumNoDamageTicks(20);
        player.setNoDamageTicks(0);
        player.setInvulnerable(false);
        player.setLastDamage(0.0);
        player.setGliding(false);
        player.setRemainingAir(player.getMaximumAir());
        for (org.bukkit.Material cd : new org.bukkit.Material[] {
                org.bukkit.Material.ENDER_PEARL,
                org.bukkit.Material.PLAYER_HEAD,
                org.bukkit.Material.WIND_CHARGE,
                org.bukkit.Material.SHIELD,
                org.bukkit.Material.CHORUS_FRUIT
        }) {
            try { player.setCooldown(cd, 0); } catch (Throwable ignored) {}
        }
        try {
            AttributeInstance attackSpeed = player.getAttribute(Attribute.ATTACK_SPEED);
            if (attackSpeed != null) attackSpeed.setBaseValue(4.0);
        } catch (Throwable ignored) {}
        try { player.setItemOnCursor(null); } catch (Throwable ignored) {}
        player.getInventory().clear();
    }

    /** 손(주손/왼손)에 불사의 토템을 들고 있고, 토템으로 막을 수 있는 피해 원인인지 판정. */
    public static boolean hasTotem(Player player, org.bukkit.event.entity.EntityDamageEvent.DamageCause cause) {
        if (player == null || cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.VOID
                || cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.SUICIDE
                || cause == org.bukkit.event.entity.EntityDamageEvent.DamageCause.KILL) {
            return false;
        }
        var inv = player.getInventory();
        return inv.getItemInMainHand().getType() == org.bukkit.Material.TOTEM_OF_UNDYING
                || inv.getItemInOffHand().getType() == org.bukkit.Material.TOTEM_OF_UNDYING;
    }

    /** COMBO 킷의 공격 속도(1024) 및 무적 틱 0 설정을 적용한다. */
    public static void applyComboAttributes(Player player, com.meteus.kit.Kit kit) {
        if (player == null || kit == null || !kit.id().equalsIgnoreCase("COMBO")) return;
        try {
            AttributeInstance attr = player.getAttribute(Attribute.ATTACK_SPEED);
            if (attr != null) attr.setBaseValue(1024.0);
        } catch (Throwable ignored) {}
        player.setMaximumNoDamageTicks(0);
        player.setNoDamageTicks(0);
    }

    /** 인벤토리에 남은 빈 유리병을 모두 제거한다. (수중전에서 물약을 마신 뒤 남는 병 정리) */
    public static void removeEmptyBottles(Player player) {
        if (player == null) return;
        var inventory = player.getInventory();
        boolean changed = false;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item != null && item.getType() == org.bukkit.Material.GLASS_BOTTLE) {
                inventory.setItem(slot, null);
                changed = true;
            }
        }
        if (changed) player.updateInventory();
    }

    /** 수중전(underwater) 킷에 필요한 수중 호흡/시야 효과(전달체의 힘 + 야간 투시)를 부여한다. */
    public static void applyUnderwaterEffects(Player player, com.meteus.kit.Kit kit) {
        if (player == null || kit == null || !kit.isUnderwater()) return;
        try {
            player.addPotionEffect(new PotionEffect(
                    org.bukkit.potion.PotionEffectType.CONDUIT_POWER,
                    PotionEffect.INFINITE_DURATION, 0, true, false, true));
            player.addPotionEffect(new PotionEffect(
                    org.bukkit.potion.PotionEffectType.NIGHT_VISION,
                    PotionEffect.INFINITE_DURATION, 0, true, false, true));
            player.setRemainingAir(player.getMaximumAir());
        } catch (Throwable ignored) {}
    }

    /** 직접 타격/투사체/TNT/폭죽/화염구역/크리퍼 점화자를 거슬러 가해 플레이어를 찾는다. */
    public static Player attackerOf(org.bukkit.event.entity.EntityDamageEvent event) {
        if (!(event instanceof org.bukkit.event.entity.EntityDamageByEntityEvent byEntity)) return null;
        org.bukkit.entity.Entity damager = byEntity.getDamager();
        if (damager instanceof Player p) return p;
        if (damager instanceof org.bukkit.entity.Projectile proj && proj.getShooter() instanceof Player p) return p;
        if (damager instanceof org.bukkit.entity.TNTPrimed tnt && tnt.getSource() instanceof Player p) return p;
        if (damager instanceof org.bukkit.entity.AreaEffectCloud cloud && cloud.getSource() instanceof Player p) return p;
        if (damager instanceof org.bukkit.entity.Firework fw && fw.getShooter() instanceof Player p) return p;
        if (damager instanceof org.bukkit.entity.Creeper creeper && creeper.getIgniter() instanceof Player p) return p;
        return null;
    }

    public static final org.bukkit.NamespacedKey GOLDEN_HEAD_KEY = new org.bukkit.NamespacedKey("meteus", "golden_head");

    public static boolean isGoldenHead(org.bukkit.inventory.ItemStack item) {
        if (item == null || item.getType() != org.bukkit.Material.PLAYER_HEAD) return false;
        if (!item.hasItemMeta()) return false;
        var meta = item.getItemMeta();
        if (meta == null) return false;
        if (meta.getPersistentDataContainer().has(GOLDEN_HEAD_KEY)) return true;
        if (meta.hasDisplayName()) {
            String name = Text.plain(meta.displayName()).toLowerCase(java.util.Locale.ROOT);
            return name.contains("골든 헤드") || name.contains("golden head");
        }
        return false;
    }
}
