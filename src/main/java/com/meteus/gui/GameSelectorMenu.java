package com.meteus.gui;

import com.meteus.combat.CombatTagService;
import com.meteus.game.FFAManager;
import com.meteus.lobby.LobbyService;
import com.meteus.pot.POTService;
import com.meteus.ranked.RankedData;
import com.meteus.ranked.RankedService;
import com.meteus.uhc.UHCService;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

public final class GameSelectorMenu extends Menu {

    private final LobbyService lobbyService;
    private final UHCService uhcService;
    private final POTService potService;
    private final RankedService rankedService;
    private final FFAManager ffaManager;
    private final CombatTagService combatTagService;

    public GameSelectorMenu(LobbyService lobbyService, UHCService uhcService, POTService potService,
                            RankedService rankedService, FFAManager ffaManager, CombatTagService combatTagService,
                            Player player) {
        this.lobbyService = lobbyService;
        this.uhcService = uhcService;
        this.potService = potService;
        this.rankedService = rankedService;
        this.ffaManager = ffaManager;
        this.combatTagService = combatTagService;

        this.inventory = Bukkit.createInventory(this, 27, title());
        buildMenu(player);
    }

    private void buildMenu(Player player) {
        for (int i = 0; i < 27; i++) inventory.setItem(i, MenuStyle.pane());
        int seconds = uhcService.getSecondsUntilReset();
        int uhcCount = uhcService.uhcWorld() != null ? uhcService.uhcWorld().getPlayerCount() : 0;
        inventory.setItem(10, MenuStyle.icon(Material.GOLDEN_APPLE, "<aqua>난투장</aqua>",
                "<gray>자연 지형에서 자유롭게 전투합니다.</gray>",
                "<gray>접속 <white>" + uhcCount + "명</white> · 맵 복구 <white>" + String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60) + "</white></gray>"));
        int potCount = potService.potWorld() != null ? potService.potWorld().getPlayerCount() : 0;
        inventory.setItem(12, MenuStyle.icon(Material.SPLASH_POTION, "<aqua>POT</aqua>",
                "<gray>포션 킷으로 자유롭게 전투합니다.</gray>", "<gray>접속 <white>" + potCount + "명</white></gray>"));
        RankedData rData = rankedService.getOrCreate(player);
        var overall = rankedService.overallView(rData);
        String rankProgress = overall.placed() ? overall.uiLabelWithRating()
                : "§7배치 §f" + overall.placementPlayed() + " / " + overall.placementTotal();
        inventory.setItem(14, MenuStyle.icon(Material.NETHER_STAR, "<aqua>랭크전</aqua>",
                "<gray>종목을 선택하고 실력이 비슷한 상대와 겨룹니다.</gray>", rankProgress,
                rankedService.isInQueue(player) ? "<aqua>상대 탐색 중 · 클릭하여 취소</aqua>" : "<gray>클릭하여 종목 선택</gray>"));
        int practiceCount = ffaManager != null && ffaManager.arena() != null && ffaManager.arena().world() != null
                ? ffaManager.arena().world().getPlayerCount() : 0;
        inventory.setItem(16, MenuStyle.icon(Material.DIAMOND_SWORD, "<aqua>연습장</aqua>",
                "<gray>같은 킷을 선택하고 서로 타격하면 대결합니다.</gray>", "<gray>접속 <white>" + practiceCount + "명</white></gray>"));
        inventory.setItem(22, MenuStyle.icon(Material.ENDER_EYE, "<white>로비로 이동</white>"));
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;

        int slot = event.getRawSlot();
        if (slot < 0 || slot >= 27) return;

        // 전투 / 관전 / 파티 배틀 / 전투 태그 중 체크 — 상태에 맞는 안내를 보여 준다.
        String blocked = ffaManager != null
                ? ffaManager.actionRestriction(player, "메뉴를 통해 이동할", false)
                : null;
        if (blocked != null) {
            player.sendMessage(Text.legacy("§c" + blocked));
            player.closeInventory();
            return;
        }

        switch (slot) {
            case 10 -> { // UHC
                player.closeInventory();
                uhcService.joinUhc(player);
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
            }
            case 12 -> { // POT
                player.closeInventory();
                potService.joinPot(player);
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
            }
            case 14 -> { // RANKED
                var wp = com.meteus.MeteusPlugin.getInstance();
                if (wp != null && wp.kitRegistry() != null) {
                    new RankedKitSelectorMenu(rankedService, wp.kitRegistry(), player).open(player);
                } else if (rankedService.isInQueue(player)) {
                    rankedService.leaveQueue(player);
                } else {
                    rankedService.joinQueue(player);
                }
            }
            case 16 -> { // FFA Arena
                player.closeInventory();
                if (ffaManager != null) {
                    ffaManager.enterPractice(player);
                }
            }
            case 22 -> { // Lobby
                player.closeInventory();
                lobbyService.teleportToLobby(player);
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
            }
        }
    }

    /** 창 제목. 레거시 색 코드를 글자로 보여 주지 않는다. */
    public static Component title() {
        return Text.mini("<white>게임 모드 선택</white>");
    }

    /** 전투 중 이동 거부. 레거시 색 코드를 글자로 보여 주지 않는다. */
    public static Component fightMoveBlocked() {
        return Text.legacy("§c전투 중에는 메뉴를 통해 이동할 수 없습니다!");
    }

    /**
     * MiniMessage 제목 뒤에 레거시 색 꼬리를 붙인다.
     * 한 문자열에 섞으면 {@code §} 가 글자로 남는다.
     */
    public static Component modeTitle(String miniHead, String legacyTail) {
        return Text.mini(miniHead).append(Text.legacy(legacyTail));
    }

    private ItemStack createItem(Material mat, Component name, List<String> lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(name == null ? Component.empty() : name);
            if (lore != null) {
                meta.lore(lore.stream().map(com.meteus.util.Text::item).toList());
            }
            meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack createItem(Material mat, String name, List<String> lore) {
        return createItem(mat, Text.item(name), lore);
    }
}
