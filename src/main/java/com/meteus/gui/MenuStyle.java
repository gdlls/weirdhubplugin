package com.meteus.gui;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * 메뉴 아이콘 공통 스타일.
 *
 * <p>메뉴용 아이콘은 <b>실제 킷 아이템을 복제하지 않고</b> 재질/이름/설명만 가진
 * 깨끗한 ItemStack 으로 만든다. 실제 킷 아이템을 그대로 쓰면 인챈트, 공격력/공격 속도,
 * trim, 염색, custom_data 같은 데이터 컴포넌트가 툴팁에 전부 따라붙어
 * "구성 요소 N개" 같은 잡음이 생긴다.</p>
 *
 * <p>또한 표시용 아이콘에는 모든 vanilla 힌트 플래그를 붙여서
 * 가능한 한 툴팁에 플러그인 텍스트만 남도록 한다.</p>
 */
public final class MenuStyle {

    /** 문단 구분선 (어두운 회색, 배경과 대비가 과하지 않게). */
    public static final String SEP = "§8────────────────";
    public static final String SEP_SHORT = "§8──────────";

    /** 표시용 메뉴 아이콘에 공통으로 붙이는 힌트 숨김 플래그. */
    public static final ItemFlag[] HIDE_ALL = {
            ItemFlag.HIDE_ATTRIBUTES,
            ItemFlag.HIDE_ENCHANTS,
            ItemFlag.HIDE_UNBREAKABLE,
            ItemFlag.HIDE_DESTROYS,
            ItemFlag.HIDE_PLACED_ON,
            ItemFlag.HIDE_ADDITIONAL_TOOLTIP,
            ItemFlag.HIDE_DYE,
            ItemFlag.HIDE_ARMOR_TRIM,
            ItemFlag.HIDE_STORED_ENCHANTS
    };

    private MenuStyle() {}

    /** 이름/설명만 가진 깨끗한 메뉴 아이콘. */
    public static ItemStack icon(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material == null ? Material.STONE : material);
        item.editMeta(meta -> {
            meta.displayName(com.meteus.util.Text.item(name == null ? " " : name));
            if (lore != null && lore.length > 0) {
                List<Component> lines = new ArrayList<>(lore.length);
                for (String line : lore) lines.add(com.meteus.util.Text.item(line));
                meta.lore(lines);
            }
            applyHideFlags(meta);
        });
        return item;
    }

    public static ItemStack icon(Material material, String name, List<String> lore) {
        return icon(material, name, lore == null ? new String[0] : lore.toArray(new String[0]));
    }

    /**
     * 이름/설명을 컴포넌트로 받는 아이콘.
     * 레거시 {@code §} 색 라벨(티어 등)과 MiniMessage 줄을 한 툴팁에 섞어야 할 때 쓴다
     * (문자열로 이어붙이면 {@code auto()} 가 한쪽 문법만 해석해 색 코드가 그대로 노출된다).
     */
    public static ItemStack icon(Material material, Component name, List<Component> lore) {
        ItemStack item = new ItemStack(material == null ? Material.STONE : material);
        item.editMeta(meta -> {
            meta.displayName(name == null ? Component.empty() : name);
            if (lore != null && !lore.isEmpty()) {
                List<Component> lines = new ArrayList<>(lore.size());
                for (Component line : lore) lines.add(line == null ? Component.empty() : line);
                meta.lore(lines);
            }
            applyHideFlags(meta);
        });
        return item;
    }

    /** 버튼(이름+설명) 아이콘. */
    public static ItemStack button(Material material, String name, String... lore) {
        return icon(material, name, lore);
    }

    /**
     * 실제 아이템을 메뉴 표시용으로 정리한 복사본.
     * 인챈트·속성 수정자·플러그인 PDC 를 제거해 데이터 컴포넌트 수를 줄이고,
     * 포션/염색/배너 같은 "겉모습" 메타는 유지한다.
     * (단순 목록 아이콘에 사용하며, 킷·장비 편집 화면에서는 detailCopy 사용)
     */
    public static ItemStack cleanCopy(ItemStack source) {
        if (source == null || source.getType().isAir()) return null;
        ItemStack out = source.clone();
        out.editMeta(meta -> {
            try {
                if (!meta.hasDisplayName()) {
                    // 이름이 없는 원본 아이템은 클라이언트가 "minecraft:netherite_axe" 같은
                    // 날것 ID 를 보여줄 수 있으므로 읽기 좋은 이름을 붙인다.
                    meta.displayName(com.meteus.util.Text.item("<white>" + pretty(source.getType()) + "</white>"));
                }
            } catch (Throwable ignored) {}
            try {
                meta.removeEnchantments();
            } catch (Throwable ignored) {}
            try {
                meta.setAttributeModifiers(null);
            } catch (Throwable ignored) {}
            try {
                var pdc = meta.getPersistentDataContainer();
                for (org.bukkit.NamespacedKey key : new ArrayList<>(pdc.getKeys())) {
                    pdc.remove(key);
                }
            } catch (Throwable ignored) {}
            applyHideFlags(meta);
        });
        return out;
    }

    /** 장비 설정용 복사본: 원본 스펙을 보존하고 숨김 플래그만 해제한다. */
    public static ItemStack detailCopy(ItemStack source) {
        if (source == null || source.getType().isAir()) return null;
        ItemStack out = source.clone();
        out.editMeta(meta -> {
            meta.setHideTooltip(false);
            showItemStats(meta);
        });
        return out;
    }

    public static void showItemStats(ItemMeta meta) {
        if (meta != null) meta.removeItemFlags(HIDE_ALL);
    }

    /** 배경/테두리용 유리판: 이름/툴팁 완전 제거. */
    public static ItemStack pane() {
        return pane(Material.BLACK_STAINED_GLASS_PANE);
    }

    public static ItemStack pane(Material material) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.displayName(Component.empty());
            meta.setHideTooltip(true);
        });
        return item;
    }

    /** 메뉴 아이템에 모든 힌트 숨김 플래그를 적용한다. */
    public static void applyHideFlags(ItemMeta meta) {
        if (meta == null) return;
        try {
            meta.addItemFlags(HIDE_ALL);
        } catch (Throwable ignored) {
            // 구버전 API 폴백: 존재하는 플래그만 개별 적용.
            for (ItemFlag flag : HIDE_ALL) {
                try {
                    meta.addItemFlags(flag);
                } catch (Throwable ignored2) {}
            }
        }
    }

    /** NETHERITE_AXE -> "Netherite Axe" (툴팁에 날것 ID 가 보이지 않게). */
    public static String pretty(Material material) {
        if (material == null) return "Item";
        String[] parts = material.name().toLowerCase(java.util.Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder(material.name().length());
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    /** 0~1 진행률 막대. 예: §a■■■■■§8□□□□□ */
    public static String bar(double ratio, int length) {
        int n = Math.max(1, length);
        double clamped = Double.isNaN(ratio) ? 0.0 : Math.max(0.0, Math.min(1.0, ratio));
        int filled = (int) Math.round(clamped * n);
        StringBuilder sb = new StringBuilder(n * 2 + 6);
        sb.append("§a");
        for (int i = 0; i < filled; i++) sb.append('■');
        sb.append("§8");
        for (int i = filled; i < n; i++) sb.append('□');
        return sb.toString();
    }

    /** "75.0%" */
    public static String percent(double ratio) {
        double clamped = Double.isNaN(ratio) ? 0.0 : Math.max(0.0, Math.min(1.0, ratio));
        return String.format(java.util.Locale.ROOT, "%.1f%%", clamped * 100.0);
    }

    /** 색상 코드가 섞인 이름을 안전한 평문으로. */
    public static String plain(String s) {
        if (s == null) return "";
        try {
            return com.meteus.util.Text.plain(com.meteus.util.Text.auto(s));
        } catch (Throwable ignored) {
            return s;
        }
    }
}
