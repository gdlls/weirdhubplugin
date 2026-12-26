package com.meteus.gui;

import com.meteus.kit.Kit;
import com.meteus.listener.ChatPromptListener;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class KitAdminMenu extends Menu {

    private final GuiServices g;
    private final Player player;
    private final List<Kit> kits;
    private int page = 0;

    public KitAdminMenu(GuiServices g, Player player) {
        this.g = g;
        this.player = player;
        this.kits = new ArrayList<>(g.kitRegistry().getKits());
        this.inventory = Bukkit.createInventory(this, 54, Text.legacy("§8[ §c§l관리자 킷 설정 메뉴 §8]"));
        build();
    }

    private void build() {
        ItemStack filler = filler();
        for (int i = 0; i < inventory.getSize(); i++) inventory.setItem(i, filler);

        int pageSize = 45;
        int totalPages = Math.max(1, (kits.size() + pageSize - 1) / pageSize);
        if (page >= totalPages) page = totalPages - 1;
        if (page < 0) page = 0;

        int start = page * pageSize;
        for (int i = 0; i < pageSize; i++) {
            int idx = start + i;
            if (idx >= kits.size()) break;
            inventory.setItem(i, kitIcon(kits.get(idx)));
        }

        // Bottom Bar (Slots 45 ~ 53)
        // Create Kit Button (Slot 49)
        ItemStack createBtn = ItemStack.of(Material.EMERALD_BLOCK);
        createBtn.editMeta(meta -> {
            meta.displayName(Text.item("§a§l[ ➕ 새 킷 생성 ]"));
            meta.lore(Text.lore(
                    "§7새로운 킷을 등록합니다.",
                    "§7클릭 후 채팅창에 킷 ID를 입력하세요.",
                    "",
                    "§e▶ 클릭하여 생성"
            ));
        });
        inventory.setItem(49, createBtn);

        if (page > 0) {
            ItemStack prev = ItemStack.of(Material.ARROW);
            prev.editMeta(meta -> meta.displayName(Text.item("§e◀ 이전 페이지 (" + page + "/" + totalPages + ")")));
            inventory.setItem(46, prev);
        }
        if (page < totalPages - 1) {
            ItemStack next = ItemStack.of(Material.ARROW);
            next.editMeta(meta -> meta.displayName(Text.item("§e다음 페이지 ▶ (" + (page + 2) + "/" + totalPages + ")")));
            inventory.setItem(52, next);
        }

        // Info Button (Slot 45)
        ItemStack infoBtn = ItemStack.of(Material.BOOK);
        infoBtn.editMeta(meta -> {
            meta.displayName(Text.item("§e§l[ 💡 도움말 ]"));
            meta.lore(Text.lore(
                    "§7- 킷 클릭: 해당 킷 상세 설정 GUI 열기",
                    "§7- ➕ 버튼 클릭: 새 킷 등록"
            ));
        });
        inventory.setItem(45, infoBtn);
    }

    /**
     * 킷 아이콘 이름. 표시 이름의 {@code <} 와 {@code \} 는 색 코드로 해석하지 않는다.
     */
    public static Component kitIconName(NamedTextColor color, String displayName, String id) {
        Component name = Component.text(displayName == null ? "" : displayName)
                .decorate(TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false);
        if (color != null) name = name.color(color);
        Component idPart = Component.text(" (" + (id == null ? "" : id) + ")", NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false);
        return name.append(idPart);
    }

    private ItemStack kitIcon(Kit kit) {
        ItemStack item = ItemStack.of(kit.icon());
        item.editMeta(meta -> {
            meta.displayName(kitIconName(kit.color(), kit.displayName(), kit.id()));

            int itemCnt = 0;
            for (ItemStack it : kit.items()) if (it != null) itemCnt++;
            int armorCnt = 0;
            for (ItemStack armor : kit.armor()) if (armor != null) armorCnt++;

            meta.lore(Text.lore(
                    "§8§m                                 ",
                    "§7ID: §f" + kit.id(),
                    "§7색상: §f" + kit.color().toString(),
                    "§7등록된 아이템: §e" + itemCnt + "개§7, 방어구: §e" + armorCnt + "개",
                    "",
                    "§6[전투]",
                    "§7  불사(대미지 무효): " + (kit.isUndying() ? "§aON" : "§cOFF"),
                    "§7  맵 파괴: " + (kit.isMapDamaging() ? "§a예" : "§c아니오"),
                    "§7  HP 네임태그: " + (kit.isShowHp() ? "§aON" : "§cOFF"),
                    "§7  Y좌표 추락 탈락: " + (kit.isVoidEliminationEnabled() ? "§aON" : "§cOFF") + " §7(Y:§e" + kit.voidY() + "§7)",
                    "§6[격리 아레나]",
                    "§7  격리 필요: " + (kit.requiresIsolation() ? "§a예" : "§c아니오"),
                    "§7  모양: §e" + (kit.isCircle() ? "원형" : "사각형") + " §7/ 반경: §e" + kit.isolationRadius() + "m",
                    "§7  배리어: " + (kit.isBarrierEnabled() ? "§aON" : "§cOFF") + " §7/ 바닥Y: §e" + kit.floorY() + " §7/ 두께: §e" + kit.floorThickness() + "층",
                    "§7  수중 아레나: " + (kit.isUnderwater() ? "§bON" : "§cOFF"),
                    "",
                    "§a▶ 클릭하여 킷 편집 GUI 열기",
                    "§8§m                                 "
            ));
        });
        return item;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (!player.isOp() && !player.hasPermission("meteus.admin")) {
            player.closeInventory();
            return;
        }
        if (event.getClickedInventory() != inventory) return;

        int slot = event.getRawSlot();
        int totalPages = Math.max(1, (kits.size() + 44) / 45);
        if (slot == 46 && page > 0) {
            page--;
            build();
            return;
        }
        if (slot == 52 && page < totalPages - 1) {
            page++;
            build();
            return;
        }

        if (slot == 49) { // Create Kit Button
            player.closeInventory();
            ChatPromptListener.prompt(player, "새로 생성할 킷의 ID(영문/숫자, 예: SWORD, POT)를 입력하세요:", kitId -> {
                if (g.plugin() == null || !g.plugin().isEnabled()) return;
                org.bukkit.Bukkit.getScheduler().runTask(g.plugin(), () -> {
                    if (!player.isOnline() || (!player.isOp() && !player.hasPermission("meteus.admin"))) return;
                    String cleanId = kitId.toUpperCase().replaceAll("[^A-Z0-9_]", "");
                    if (cleanId.isEmpty()) {
                        player.sendMessage("§c올바른 킷 ID를 입력해주세요 (영문, 숫자, 언더바만 가능).");
                        new KitAdminMenu(g, player).open(player);
                        return;
                    }
                    if (g.kitRegistry().getKit(cleanId) != null) {
                        player.sendMessage("§c이미 존재하는 킷 ID입니다: " + cleanId);
                        new KitAdminMenu(g, player).open(player);
                        return;
                    }
                    Kit newKit = new Kit(cleanId);
                    g.kitRegistry().registerKit(newKit);
                    player.sendMessage("§a[!] 새 킷이 생성되었습니다: §e" + cleanId);
                    player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
                    new KitAdminEditMenu(g, player, newKit).open(player);
                });
            }, () -> {
                if (player.isOnline() && (player.isOp() || player.hasPermission("meteus.admin"))) {
                    new KitAdminMenu(g, player).open(player);
                }
            });
            return;
        }

        int idx = page * 45 + slot;
        if (slot >= 0 && slot < 45 && idx < kits.size()) {
            Kit kit = kits.get(idx);
            if (kit != null) {
                new KitAdminEditMenu(g, player, kit).open(player);
            }
        }
    }

    private ItemStack filler() {
        ItemStack item = ItemStack.of(Material.BLACK_STAINED_GLASS_PANE);
        item.editMeta(meta -> {
            meta.displayName(Text.item(" "));
            meta.setHideTooltip(true);
        });
        return item;
    }
}
