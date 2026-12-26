package com.meteus.gui;

import com.meteus.kit.Kit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

/**
 * 메뉴에서 쓰는 킷 대표 아이콘.
 * - DPOT 는 요청대로 "치유의 포션" 아이콘으로 표시한다.
 * - 검/도끼 등에 붙는 공격력/공격 속도 같은 아이템 스탯 툴팁은 메뉴에서 숨긴다.
 */
public final class KitIcons {

    private KitIcons() {}

    public static ItemStack of(Kit kit) {
        Material material = kit != null && kit.icon() != null ? kit.icon() : Material.STONE;
        ItemStack item = ItemStack.of(material);
        if (kit != null && "DPOT".equalsIgnoreCase(kit.id())) {
            item.editMeta(PotionMeta.class, meta -> meta.setBasePotionType(PotionType.STRONG_HEALING));
        }
        item.editMeta(meta -> meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES));
        return item;
    }
}
