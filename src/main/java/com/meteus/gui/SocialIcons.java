package com.meteus.gui;

import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 친구/파티 GUI 공용 아이콘 유틸.
 *
 * <p>플레이어 머리는 온라인 플레이어의 실제 스킨 프로필을 그대로 복사해 쓰고,
 * 오프라인이면 서버 캐시 프로필로 폴백한다(스킨이 없어도 이름은 항상 보이게).</p>
 */
final class SocialIcons {

    private SocialIcons() {}

    /** 플레이어 머리 아이콘. lore 는 MiniMessage 문자열. */
    static ItemStack head(UUID uuid, String name, boolean online, List<String> lore) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        String color = online ? "<white>" : "<gray>";
        List<Component> lines = new ArrayList<>();
        if (lore != null) {
            for (String line : lore) lines.add(Text.item(line));
        }
        item.editMeta(SkullMeta.class, meta -> {
            meta.displayName(Text.item((online ? "<green>● " : "<dark_gray>● ")
                    + color + Text.escape(name) + (online ? "</white>" : "</gray>")));
            if (!lines.isEmpty()) meta.lore(lines);
            applySkin(meta, uuid);
            MenuStyle.applyHideFlags(meta);
        });
        return item;
    }

    private static void applySkin(SkullMeta meta, UUID uuid) {
        if (uuid == null) return;
        try {
            Player online = Bukkit.getPlayer(uuid);
            if (online != null) {
                var profile = online.getPlayerProfile();
                if (profile != null && profile.getProperties() != null && !profile.getProperties().isEmpty()) {
                    meta.setPlayerProfile(profile);
                    return;
                }
            }
        } catch (Throwable ignored) {}
        try {
            OfflinePlayer offline = Bukkit.getOfflinePlayer(uuid);
            if (offline != null) meta.setOwningPlayer(offline);
        } catch (Throwable ignored) {}
    }

    static ItemStack icon(Material material, String name, List<String> lore) {
        return MenuStyle.icon(material, name, lore == null ? new String[0] : lore.toArray(new String[0]));
    }

    static ItemStack icon(Material material, String name, String... lore) {
        return MenuStyle.icon(material, name, lore);
    }

    /** 선택된 탭을 살짝 빛나게(글린트) 표시한다. */
    static ItemStack tab(Material material, String name, boolean selected, List<String> lore) {
        ItemStack item = icon(material, name, lore);
        if (selected) {
            item.editMeta(meta -> {
                try {
                    meta.setEnchantmentGlintOverride(true);
                } catch (Throwable ignored) {}
                MenuStyle.applyHideFlags(meta);
            });
        }
        return item;
    }

    static String onlineTag(boolean online) {
        return online ? "<green>접속 중</green>" : "<dark_gray>오프라인</dark_gray>";
    }

    static String yesNo(boolean value) {
        return value ? "<green>켜짐</green>" : "<red>꺼짐</red>";
    }

    /** 남은 시간(ms) → "3분 전" 같은 상대 표기. */
    static String relative(long ms) {
        long seconds = Math.max(0, ms) / 1000L;
        if (seconds < 60L) return "방금 전";
        long minutes = seconds / 60L;
        if (minutes < 60L) return minutes + "분 전";
        long hours = minutes / 60L;
        if (hours < 24L) return hours + "시간 전";
        return (hours / 24L) + "일 전";
    }
}
