package com.meteus.gui;

import com.meteus.MeteusPlugin;
import com.meteus.data.PlayerStats;
import com.meteus.ranked.RankedData;
import com.meteus.ranked.RankedService;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.List;

public final class MainMenu extends Menu {

    private static final int PROFILE = 4;
    private static final int UHC = 20;
    private static final int RANKED = 22;
    private static final int POT = 24;
    private static final int FFA = 29;
    private static final int KIT_MENU = 30;
    private static final int KIT_CUSTOM = 31;
    private static final int STATS = 33;
    private static final int LOBBY_SPAWN = 45;
    private static final int CLOSE = 49;
    private static final int REQUEST_SETTINGS = 51;
    private static final int DUEL = 28;

    private final GuiServices g;
    private final Player player;

    public MainMenu(GuiServices g, Player player) {
        this.g = g;
        this.player = player;
        this.inventory = Bukkit.createInventory(this, 54, Text.mini("<white>메뉴</white>"));
        build();
    }

    private void build() {
        for (int i = 0; i < 54; i++) {
            if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) inventory.setItem(i, MenuStyle.pane());
        }
        MeteusPlugin wp = MeteusPlugin.getInstance();
        inventory.setItem(PROFILE, profile(wp));
        int uhcSeconds = wp != null && wp.uhcService() != null ? wp.uhcService().getSecondsUntilReset() : 0;
        int uhcCount = wp != null && wp.uhcService() != null && wp.uhcService().uhcWorld() != null
                ? wp.uhcService().uhcWorld().getPlayerCount() : 0;
        inventory.setItem(UHC, MenuStyle.icon(Material.GOLDEN_APPLE, "<aqua>난투장</aqua>",
                "<gray>자연 지형에서 자유롭게 전투합니다.</gray>",
                "<gray>접속 <white>" + uhcCount + "명</white> · 맵 복구 <white>" + String.format(java.util.Locale.ROOT, "%02d:%02d", uhcSeconds / 60, uhcSeconds % 60) + "</white></gray>"));
        RankedService ranked = wp != null ? wp.rankedService() : null;
        RankedData rData = ranked != null ? ranked.get(player.getUniqueId()) : null;
        var overall = ranked != null ? ranked.overallView(rData) : null;
        String rankProgress = overall == null ? "§7기록 없음" : overall.placed() ? overall.uiLabelWithRating()
                : "§7배치 §f" + overall.placementPlayed() + " / " + overall.placementTotal();
        inventory.setItem(RANKED, MenuStyle.icon(Material.NETHER_STAR, "<aqua>랭크전</aqua>",
                "<gray>종목을 선택하고 실력이 비슷한 상대와 겨룹니다.</gray>", rankProgress,
                ranked != null && ranked.isInQueue(player) ? "<aqua>상대 탐색 중</aqua>" : "<gray>클릭하여 종목 선택</gray>"));
        int potCount = wp != null && wp.potService() != null && wp.potService().potWorld() != null
                ? wp.potService().potWorld().getPlayerCount() : 0;
        inventory.setItem(POT, MenuStyle.icon(Material.SPLASH_POTION, "<aqua>POT</aqua>",
                "<gray>포션 킷으로 자유롭게 전투합니다.</gray>", "<gray>접속 <white>" + potCount + "명</white></gray>"));
        int practiceCount = wp != null && wp.arenaService() != null && wp.arenaService().world() != null
                ? wp.arenaService().world().getPlayerCount() : 0;
        inventory.setItem(FFA, MenuStyle.icon(Material.DIAMOND_SWORD, "<aqua>연습장</aqua>",
                "<gray>같은 킷을 선택하고 서로 타격하면 대결합니다.</gray>", "<gray>접속 <white>" + practiceCount + "명</white></gray>"));
        inventory.setItem(KIT_MENU, MenuStyle.icon(Material.CHEST, "<white>킷 선택</white>", "<gray>연습장에서 사용할 킷을 고릅니다.</gray>"));
        inventory.setItem(KIT_CUSTOM, MenuStyle.icon(Material.CRAFTING_TABLE, "<white>킷 편집</white>", "<gray>내 킷의 장비와 아이템 배치를 편집합니다.</gray>"));
        inventory.setItem(STATS, MenuStyle.icon(Material.BOOK, "<white>내 전적</white>", "<gray>전적과 최근 경기 기록을 확인합니다.</gray>"));
        inventory.setItem(LOBBY_SPAWN, MenuStyle.icon(Material.ENDER_EYE, "<white>로비로 이동</white>"));
        inventory.setItem(DUEL, MenuStyle.icon(Material.PLAYER_HEAD, "<aqua>듀얼 신청</aqua>", "<gray>상대를 선택하고 킷과 규칙을 정합니다.</gray>"));
        inventory.setItem(32, MenuStyle.icon(Material.NAME_TAG, "<white>친구</white>", "<gray>친구 목록과 요청을 관리합니다.</gray>"));
        inventory.setItem(34, MenuStyle.icon(Material.IRON_SWORD, "<white>파티</white>", "<gray>파티를 관리하고 팀전을 시작합니다.</gray>"));
        inventory.setItem(REQUEST_SETTINGS, MenuStyle.icon(Material.COMPARATOR, "<white>요청 설정</white>", "<gray>모루 입력 · 머리 클릭 선택</gray>"));
        inventory.setItem(CLOSE, MenuStyle.icon(Material.BARRIER, "<gray>닫기</gray>"));
    }

    private ItemStack profile(MeteusPlugin wp) {
        PlayerStats s = g.data().get(player.getUniqueId());
        RankedService ranked = (wp != null) ? wp.rankedService() : null;
        RankedData rData = ranked != null ? ranked.get(player.getUniqueId()) : null;

        final int finalWins = (rData != null) ? rData.totalWins() : 0;
        final int finalLosses = (rData != null) ? rData.totalLosses() : 0;
        var overall = ranked != null ? ranked.overallView(rData) : null;
        final String finalTierStr = overall == null ? "§7-"
                : (!overall.placed()
                    ? "§e배치 " + overall.placementPlayed() + "/" + overall.placementTotal() + "판 진행 중"
                    : overall.uiLabelWithRating());
        int totalRanked = finalWins + finalLosses;
        final String winrate = totalRanked > 0 ? String.format("%.1f", (finalWins * 100.0) / totalRanked) : "0.0";

        ItemStack head = ItemStack.of(Material.PLAYER_HEAD);
        head.editMeta(SkullMeta.class, meta -> {
            // 본인 스킨 프로필을 직접 넣어 Steve/Alex 로 보이지 않게 한다.
            try {
                var profile = player.getPlayerProfile();
                if (profile != null && profile.getProperties() != null && !profile.getProperties().isEmpty()) {
                    meta.setPlayerProfile(profile);
                } else {
                    meta.setOwningPlayer(player);
                }
            } catch (Throwable ignored) {
                meta.setOwningPlayer(player);
            }
            meta.displayName(com.meteus.util.Text.item("<gold><bold>내 프로필</bold></gold> <gray>·</gray> <white>"
                    + Text.escape(player.getName()) + "</white>"));
            meta.lore(java.util.List.of(
                    com.meteus.util.Text.mini("<gray>종합 티어 </gray>")
                            .append(com.meteus.util.Text.legacy(finalTierStr)),
                    com.meteus.util.Text.item("<gray>랭크전 전적 <green>" + finalWins + "승</green> <red>"
                            + finalLosses + "패</red> <dark_gray>·</dark_gray> 승률 <white>" + winrate + "%</white>"),
                    com.meteus.util.Text.item(MenuStyle.SEP),
                    com.meteus.util.Text.item("<gray>전체 킬 <white>" + s.getKills() + "</white> <dark_gray>·</dark_gray> 데스 <white>"
                            + s.getDeaths() + "</white> <dark_gray>·</dark_gray> 승률 <green>"
                            + String.format(java.util.Locale.ROOT, "%.1f%%", s.winRate()) + "</green>"),
                    com.meteus.util.Text.item("<gray>현재 연킬 <yellow>" + s.getCurrentKillstreak()
                            + "</yellow> <dark_gray>·</dark_gray> 최고 연킬 <yellow>" + s.getBestKillstreak() + "</yellow>"),
                    com.meteus.util.Text.item("<dark_gray>클릭하여 상세 전적 보기</dark_gray>")
            ));
            MenuStyle.applyHideFlags(meta);
        });
        return head;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;
        int slot = event.getRawSlot();

        MeteusPlugin wp = MeteusPlugin.getInstance();
        // 전투/관전/파티배틀 중에는 어떤 메뉴 이동도 허용하지 않는다 (킷 에디터가 전투 인벤토리를 지우는 사고 방지).
        // 상태별로 다른 안내를 보여 준다.
        String blocked = wp != null && wp.ffaManager() != null
                ? wp.ffaManager().actionRestriction(player, "메뉴를 사용할", false)
                : null;
        if (blocked != null) {
            player.sendMessage(Text.mini("<red>" + blocked + "</red>"));
            player.closeInventory();
            return;
        }

        switch (slot) {
            case 32 -> { if (wp != null && wp.socialServices() != null) FriendMenu.open(wp.socialServices(), player); }
            case 34 -> { if (wp != null && wp.socialServices() != null) new PartyMenu(wp.socialServices(), player).open(player); }
            case DUEL -> new com.meteus.command.DuelCommand(g, g.ffa(), g.kitRegistry()).openTargetInput(player);
            case REQUEST_SETTINGS -> Bukkit.getScheduler().runTask(g.plugin(), () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory() == inventory)
                    new RequestSettingsMenu(g.plugin(), player, () -> new MainMenu(g, player).open(player)).open(player);
            });
            case PROFILE -> StatsMenu.open(g, player);
            case UHC -> {
                if (isCombatTagged(wp)) return;
                player.closeInventory();
                if (wp != null && wp.uhcService() != null) {
                    wp.uhcService().joinUhc(player);
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
                }
            }
            case RANKED -> {
                if (wp != null && wp.rankedService() != null && wp.kitRegistry() != null) {
                    new RankedKitSelectorMenu(wp.rankedService(), wp.kitRegistry(), player).open(player);
                } else {
                    player.closeInventory();
                }
            }
            case POT -> {
                if (isCombatTagged(wp)) return;
                player.closeInventory();
                if (wp != null && wp.potService() != null) {
                    wp.potService().joinPot(player);
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
                }
            }
            case FFA -> {
                if (isCombatTagged(wp)) return;
                player.closeInventory();
                if (wp != null && wp.ffaManager() != null) {
                    if (wp.ffaManager().isSpectating(player)) wp.ffaManager().toggleSpectate(player);
                    wp.ffaManager().enterPractice(player);
                    player.sendMessage(Text.mini("<green>1v1 연습장 아레나에 입장하였습니다!</green>"));
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
                }
            }
            case KIT_MENU -> {
                new KitSelectorMenu(g, player).open(player);
            }
            case KIT_CUSTOM -> {
                new KitCustomizeSelectMenu(g, player).open(player);
            }
            case STATS -> {
                StatsMenu.open(g, player);
            }
            case LOBBY_SPAWN -> {
                if (isCombatTagged(wp)) return;
                player.closeInventory();
                if (wp != null && wp.lobbyService() != null) {
                    wp.lobbyService().teleportToLobby(player);
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
                }
            }
            case CLOSE -> player.closeInventory();
            default -> {}
        }
    }

    private boolean isCombatTagged(MeteusPlugin wp) {
        if (wp != null && wp.combatTagService() != null && wp.combatTagService().isInCombat(player)) {
            player.sendMessage(Text.mini("<red>전투 중에는 이동할 수 없습니다!</red>"));
            player.closeInventory();
            return true;
        }
        return false;
    }

    /**
     * MiniMessage 제목 뒤에 레거시 색 꼬리를 붙인다.
     * 한 문자열에 섞으면 {@code §} 가 글자로 남는다.
     */
    public static Component modeTitle(String miniHead, String legacyTail) {
        return Text.mini(miniHead).append(Text.legacy(legacyTail));
    }

    private ItemStack createItem(Material mat, Component name, List<String> lore) {
        ItemStack item = ItemStack.of(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(name == null ? Component.empty() : name);
            if (lore != null) {
                meta.lore(lore.stream().map(Text::item).toList());
            }
            // 공격력/공격 속도/인챈트 같은 vanilla 툴팁이 메뉴에 붙지 않게 한다.
            MenuStyle.applyHideFlags(meta);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack createItem(Material mat, String name, List<String> lore) {
        return createItem(mat, Text.item(name), lore);
    }

    private ItemStack pane(Material mat) {
        return MenuStyle.pane(mat);
    }
}
