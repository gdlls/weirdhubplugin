package com.meteus.gui;

import com.meteus.MeteusPlugin;
import com.meteus.data.MatchHistoryService.MatchRecord;
import com.meteus.data.MatchHistoryService.Page;
import com.meteus.data.PlayerDataService;
import com.meteus.data.PlayerDataService.StatsSummary;
import com.meteus.data.PlayerStats;
import com.meteus.rank.Rank;
import com.meteus.rank.RankService;
import com.meteus.ranked.KitRating;
import com.meteus.ranked.RankedData;
import com.meteus.ranked.RankedService;
import com.meteus.ranked.TierPolicy;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 서버 전적 GUI (27슬롯).
 *
 * <ul>
 *   <li>인벤토리 크기: 27슬롯 (3줄)</li>
 *   <li>타이틀: {@code Stats: <닉네임>} (Stats: 흰색, 닉네임 연청색)</li>
 *   <li>배경: 전체 슬롯 회색 유리판 (GRAY_STAINED_GLASS_PANE)</li>
 *   <li>슬롯 11: 랭크전 전적 (종합 티어 · 레이팅 · 승패 · 공식 종목별 전적)</li>
 *   <li>슬롯 13: 사람 대가리 / 프로필 (닉네임 · 티어 · 플레이타임 · 최초 접속)</li>
 *   <li>슬롯 15: 전체 전적 (킬/데스/승률/연킬 통계)</li>
 * </ul>
 */
public final class StatsMenu extends Menu {

    private static final int INVENTORY_SIZE = 27;
    private static final int SLOT_RANKED = 11;
    private static final int SLOT_PROFILE = 13;
    private static final int SLOT_OVERALL = 15;

    private static final String ACCENT_COLOR = "#8AB4FF";
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy.MM.dd");
    private static final Set<UUID> OPENING_STATS = ConcurrentHashMap.newKeySet();

    private final GuiServices g;
    private final Player player;
    private final StatsSummary summary;

    public static void open(GuiServices g, Player player) {
        UUID uuid = player.getUniqueId();
        if (!OPENING_STATS.add(uuid)) return;
        g.data().statsSummaryAsync(uuid)
                .whenComplete((summary, err) -> Bukkit.getScheduler().runTask(g.plugin(), () -> {
                    OPENING_STATS.remove(uuid);
                    if (err != null) {
                        g.plugin().getLogger().warning("전적 조회 실패 (" + player.getName() + "): " + err.getMessage());
                        return;
                    }
                    if (player.isOnline()) {
                        new StatsMenu(g, player, summary).open(player);
                    }
                }));
    }

    private StatsMenu(GuiServices g, Player player, StatsSummary summary) {
        this.g = g;
        this.player = player;
        this.summary = summary != null ? summary : StatsSummary.EMPTY;

        this.inventory = Bukkit.createInventory(this, INVENTORY_SIZE, Text.mini(
                "<white>Stats: </white><color:" + ACCENT_COLOR + "><bold>" + Text.escape(player.getName()) + "</bold></color>"));

        // 배경 회색 유리판
        ItemStack filler = createFiller();
        for (int i = 0; i < INVENTORY_SIZE; i++) {
            this.inventory.setItem(i, filler);
        }

        MeteusPlugin wp = MeteusPlugin.getInstance();
        RankedService ranked = wp != null ? wp.rankedService() : null;
        RankedData rankedData = ranked != null ? ranked.get(player.getUniqueId()) : null;

        // 슬롯 11: 랭크전 전적
        this.inventory.setItem(SLOT_RANKED, buildRankedItem(ranked, rankedData));

        // 슬롯 13: 사람 대가리 (프로필)
        this.inventory.setItem(SLOT_PROFILE, buildProfileHead(player, wp, ranked, rankedData));

        // 슬롯 15: 전체 전적
        this.inventory.setItem(SLOT_OVERALL, buildOverallStatsItem(player));
    }

    // ------------------------------------------------------------------
    // 슬롯 11: 랭크전 전적
    // ------------------------------------------------------------------

    private ItemStack buildRankedItem(RankedService ranked, RankedData data) {
        ItemStack item = new ItemStack(Material.NETHER_STAR);
        item.editMeta(meta -> {
            meta.displayName(Text.mini("<color:" + ACCENT_COLOR + "><bold>랭크전 전적</bold></color>"));

            List<Component> lore = new ArrayList<>();

            if (ranked == null || data == null) {
                lore.add(statLine("종합 티어", "<gray>미배치</gray>"));
                lore.add(statLine("레이팅", "<gray>0 RR</gray>"));
            } else {
                TierPolicy.TierView view = ranked.overallView(data);
                lore.add(Text.item("§f종합 티어: " + tierLabelText(view)));
                String ratingStr = view.placed()
                        ? num((int) Math.round(view.displayRating())) + " RR"
                        : "배치 " + view.placementPlayed() + "/" + view.placementTotal();
                lore.add(statLine("레이팅", ratingStr));
            }

            int wins = data != null ? data.totalWins() : 0;
            int losses = data != null ? data.totalLosses() : 0;
            int played = wins + losses;
            double winrate = played > 0 ? (double) wins / played : 0.0;

            lore.add(Component.empty());
            lore.add(statLine("승리", num(wins)));
            lore.add(statLine("패배", num(losses)));
            lore.add(statLine("승률", MenuStyle.percent(winrate) + (played > 0 ? " (" + num(played) + "전)" : "")));

            lore.add(Component.empty());
            // 공식 종목별 레이팅 (SWORD, AXE, NPOT, UHC, POT)
            lore.add(kitLine(ranked, data, "SWORD", "소드"));
            lore.add(kitLine(ranked, data, "AXE", "도끼"));
            lore.add(kitLine(ranked, data, "NPOT", "네더폿"));
            lore.add(kitLine(ranked, data, "UHC", "UHC"));
            lore.add(kitLine(ranked, data, "POT", "POT"));

            lore.add(Component.empty());
            lore.add(Text.mini("<gray>▶ 클릭하여 최근 경기 기록 보기</gray>"));
            lore.add(Text.mini("<dark_gray>(우클릭: 랭크 상세 프로필)</dark_gray>"));

            meta.lore(lore);
            applyHideFlags(meta);
        });
        return item;
    }

    // ------------------------------------------------------------------
    // 슬롯 13: 사람 대가리 (프로필)
    // ------------------------------------------------------------------

    private ItemStack buildProfileHead(Player p, MeteusPlugin wp, RankedService ranked, RankedData rankedData) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        head.editMeta(SkullMeta.class, meta -> {
            applyOwnSkin(meta, p);

            // Display Name: 닉네임: <닉네임>
            meta.displayName(Text.mini("<white>닉네임: </white><color:" + ACCENT_COLOR + "><bold>" + Text.escape(p.getName()) + "</bold></color>"));

            List<Component> lore = new ArrayList<>();
            lore.add(Component.empty());

            // 티어 (랭크 대신 티어 표시)
            if (ranked != null && rankedData != null) {
                TierPolicy.TierView view = ranked.overallView(rankedData);
                String tierDisplay = view.placed()
                        ? view.uiLabel() + " §7(" + Math.round(view.displayRating()) + " RR)"
                        : view.uiLabel();
                lore.add(Text.item("§f티어: " + tierDisplay));
            } else {
                lore.add(Text.item("§f티어: §7미배치"));
            }

            // 스태프 등 특별 칭호가 있는 경우만 보조 표시 (일반 유저는 미표시)
            RankService rs = wp != null ? wp.rankService() : null;
            Rank r = rs != null ? rs.rankOf(p) : Rank.DEFAULT;
            if (r != null && !r.isDefault()) {
                lore.add(Text.item("§f칭호: §e" + r.korean()));
            }

            lore.add(Component.empty());

            // 플레이타임
            int playTicks = 0;
            try {
                playTicks = p.getStatistic(Statistic.PLAY_ONE_MINUTE);
            } catch (Throwable ignored) {}
            int totalHours = playTicks / 72000;
            int totalMinutes = (playTicks % 72000) / 1200;

            String playTimeStr = totalHours > 0
                    ? (num(totalHours) + "시간 " + totalMinutes + "분")
                    : (totalMinutes + "분");
            lore.add(statLine("플레이타임", playTimeStr));

            lore.add(Component.empty());

            // 최초 접속일
            long firstPlayed = p.getFirstPlayed();
            if (firstPlayed > 0) {
                lore.add(statLine("최초 접속", DATE_FORMAT.format(
                        Instant.ofEpochMilli(firstPlayed).atZone(ZoneId.systemDefault()).toLocalDate())));
            }

            meta.lore(lore);
            applyHideFlags(meta);
        });
        return head;
    }

    // ------------------------------------------------------------------
    // 슬롯 15: 전체 전적 (간결화)
    // ------------------------------------------------------------------

    private ItemStack buildOverallStatsItem(Player p) {
        ItemStack item = new ItemStack(Material.DIAMOND_SWORD);
        item.editMeta(meta -> {
            meta.displayName(Text.mini("<color:" + ACCENT_COLOR + "><bold>전체 전적</bold></color>"));

            List<Component> lore = new ArrayList<>();

            // 킬 블록
            lore.add(statLineWithRank("하루 킬", num(summary.dailyKills()), summary.dailyKillsRank()));
            lore.add(statLineWithRank("한달 킬", num(summary.monthlyKills()), summary.monthlyKillsRank()));
            lore.add(statLineWithRank("전체 킬", num(summary.kills()), summary.killsRank()));

            lore.add(Component.empty());

            // 데스 블록
            lore.add(statLineWithRank("하루 데스", num(summary.dailyDeaths()), summary.dailyDeathsRank()));
            lore.add(statLineWithRank("한달 데스", num(summary.monthlyDeaths()), summary.monthlyDeathsRank()));
            lore.add(statLineWithRank("전체 데스", num(summary.deaths()), summary.deathsRank()));

            lore.add(Component.empty());

            // 승률 & 연킬 블록
            int kills = summary.kills();
            int deaths = summary.deaths();
            int total = kills + deaths;
            double winRate = total > 0 ? ((double) kills / total) * 100.0 : 0.0;
            lore.add(statLine("승률", String.format(Locale.ROOT, "%.1f%%", winRate)));
            lore.add(statLineWithRank("최대 연속 킬", num(summary.bestStreak()), summary.bestStreakRank()));

            if (summary.currentStreak() > 0) {
                lore.add(statLine("현재 연속 킬", num(summary.currentStreak())));
            }

            meta.lore(lore);
            applyHideFlags(meta);
        });
        return item;
    }

    // ------------------------------------------------------------------
    // 표시 서식 헬퍼 (밤티 스타일)
    // ------------------------------------------------------------------

    private static Component statLine(String label, String value) {
        return Text.mini("<white>" + label + ": </white><color:" + ACCENT_COLOR + ">" + value + "</color>");
    }

    private static Component statLineWithRank(String label, String value, int rank) {
        Component c = Text.mini("<white>" + label + ": </white><color:" + ACCENT_COLOR + ">" + value + "</color>");
        if (rank > 0) {
            c = c.append(Text.mini(" <gray>(" + num(rank) + "등)</gray>"));
        }
        return c;
    }

    private static Component kitLine(RankedService ranked, RankedData data, String kit, String label) {
        if (ranked == null) {
            return Text.mini("<white>" + label + ": </white><gray>-</gray>");
        }
        var view = ranked.kitView(data, kit);
        if (!view.placed()) {
            return Text.mini("<white>" + label + ": </white><yellow>배치 "
                    + view.placementPlayed() + "/" + view.placementTotal() + "판</yellow>");
        }
        return Text.mini("<white>" + label + ": </white><color:" + ACCENT_COLOR + ">"
                + num(view.displayRating()) + " RR</color>");
    }

    private static String tierLabelText(TierPolicy.TierView view) {
        if (view == null) return "-";
        return view.uiLabel();
    }

    private static ItemStack createFiller() {
        ItemStack item = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        item.editMeta(meta -> {
            meta.displayName(Component.text(" "));
            applyHideFlags(meta);
        });
        return item;
    }

    private static void applyHideFlags(org.bukkit.inventory.meta.ItemMeta meta) {
        try {
            meta.addItemFlags(ItemFlag.values());
        } catch (Throwable ignored) {}
    }

    private static String num(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    private static void applyOwnSkin(SkullMeta meta, Player player) {
        try {
            var profile = player.getPlayerProfile();
            if (profile != null && profile.getProperties() != null && !profile.getProperties().isEmpty()) {
                meta.setPlayerProfile(profile);
                return;
            }
        } catch (Throwable ignored) {}
        try {
            meta.setOwningPlayer(player);
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------
    // 클릭 이벤트
    // ------------------------------------------------------------------

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;
        int slot = event.getRawSlot();

        if (slot == SLOT_RANKED) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
            if (event.isRightClick()) {
                MeteusPlugin wp = MeteusPlugin.getInstance();
                RankedService ranked = wp != null ? wp.rankedService() : null;
                if (ranked != null) {
                    new RankedStatsMenu(ranked, player, player.getName(), ranked.getOrCreate(player),
                            () -> StatsMenu.open(g, player)).open(player);
                }
            } else {
                MatchHistoryMenu.open(g, player, 0);
            }
        }
    }

    // ------------------------------------------------------------------
    // 최근 경기 기록 서브 뷰 (기존 MatchRecord 연결)
    // ------------------------------------------------------------------

    public static final class MatchHistoryMenu extends Menu {
        private static final int PAGE_SIZE = 21;
        private static final int[] MATCH_SLOTS = {
                10, 11, 12, 13, 14, 15, 16,
                19, 20, 21, 22, 23, 24, 25,
                28, 29, 30, 31, 32, 33, 34
        };
        private static final int SLOT_BACK = 49;
        private static final int SLOT_PREV = 45;
        private static final int SLOT_NEXT = 53;

        private static final Set<UUID> OPENING_HISTORY = ConcurrentHashMap.newKeySet();

        private final GuiServices g;
        private final Player player;
        private final int offset;
        private final int total;

        public static void open(GuiServices g, Player player, int offset) {
            UUID uuid = player.getUniqueId();
            if (!OPENING_HISTORY.add(uuid)) return;
            final int safeOffset = Math.max(0, offset);
            g.matchHistory().page(uuid, PAGE_SIZE, safeOffset)
                    .whenComplete((page, err) -> Bukkit.getScheduler().runTask(g.plugin(), () -> {
                        OPENING_HISTORY.remove(uuid);
                        if (err != null) {
                            g.plugin().getLogger().warning("경기 기록 조회 실패 (" + player.getName() + "): " + err.getMessage());
                            return;
                        }
                        if (player.isOnline()) {
                            new MatchHistoryMenu(g, player, safeOffset, page).open(player);
                        }
                    }));
        }

        private MatchHistoryMenu(GuiServices g, Player player, int offset, Page page) {
            this.g = g;
            this.player = player;
            this.offset = offset;
            this.total = page != null ? page.total() : 0;

            this.inventory = Bukkit.createInventory(this, 54, Text.mini(
                    "<white>최근 경기: </white><color:" + ACCENT_COLOR + "><bold>" + Text.escape(player.getName()) + "</bold></color>"));

            ItemStack filler = createFiller();
            for (int i = 0; i < 54; i++) {
                this.inventory.setItem(i, filler);
            }

            List<MatchRecord> records = page != null ? page.records() : List.of();
            if (records.isEmpty()) {
                this.inventory.setItem(22, emptyItem());
            } else {
                for (int i = 0; i < records.size() && i < MATCH_SLOTS.length; i++) {
                    this.inventory.setItem(MATCH_SLOTS[i], matchItem(records.get(i)));
                }
            }

            // 하단 뒤로가기 및 페이징
            this.inventory.setItem(SLOT_BACK, backButton());
            if (offset > 0) this.inventory.setItem(SLOT_PREV, prevButton());
            if (offset + PAGE_SIZE < total) this.inventory.setItem(SLOT_NEXT, nextButton());
        }

        private ItemStack matchItem(MatchRecord record) {
            boolean won = record.won();
            Material material = won ? Material.LIME_CONCRETE : Material.RED_CONCRETE;
            String opponent = Text.escape(MenuStyle.plain(record.opponent()));
            String kitName = record.kit() != null ? record.kit().displayName() : "일반";

            List<Component> lore = new ArrayList<>();
            lore.add(matchKitLine(kitName));
            lore.add(statLine("상대", opponent));
            lore.add(statLine("시간", relative(System.currentTimeMillis() - record.timestamp())));

            Component name = won
                    ? Text.mini("<green><bold>승리</bold></green> <gray>|</gray> <white>" + opponent + "</white>")
                    : Text.mini("<red><bold>패배</bold></red> <gray>|</gray> <white>" + opponent + "</white>");
            return MenuStyle.icon(material, name, lore);
        }

        /** 경기 한 줄의 종목. 킷 표시 이름의 {@code <} 는 태그가 되지 않는다. */
        public static Component matchKitLine(String displayName) {
            return statLine("종목", Text.escape(displayName));
        }

        private ItemStack emptyItem() {
            List<Component> lore = List.of(
                    Text.mini("<gray>아직 완료된 경기 기록이 없습니다.</gray>"),
                    Text.mini("<gray>1v1 랭크전 또는 결투를 진행하면 기록됩니다.</gray>")
            );
            return MenuStyle.icon(Material.PAPER, Text.mini("<white><bold>기록 없음</bold></white>"), lore);
        }

        private ItemStack backButton() {
            return MenuStyle.icon(Material.DARK_OAK_DOOR, Text.mini("<white><bold>◀ 전적 메인으로</bold></white>"),
                    List.of(Text.mini("<gray>클릭하여 3줄 메인 전적으로 돌아갑니다.</gray>")));
        }

        private ItemStack prevButton() {
            return MenuStyle.icon(Material.ARROW, Text.mini("<white><bold>◀ 이전 페이지</bold></white>"), List.of());
        }

        private ItemStack nextButton() {
            return MenuStyle.icon(Material.ARROW, Text.mini("<white><bold>다음 페이지 ▶</bold></white>"), List.of());
        }

        private static String relative(long ms) {
            long seconds = Math.max(0, ms) / 1000L;
            if (seconds < 60L) return "방금 전";
            long minutes = seconds / 60L;
            if (minutes < 60L) return minutes + "분 전";
            long hours = minutes / 60L;
            if (hours < 24L) return hours + "시간 전";
            return (hours / 24L) + "일 전";
        }

        @Override
        public void onClick(InventoryClickEvent event) {
            event.setCancelled(true);
            if (event.getClickedInventory() != inventory) return;
            int slot = event.getRawSlot();

            if (slot == SLOT_BACK) {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                StatsMenu.open(g, player);
            } else if (slot == SLOT_PREV && offset > 0) {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                open(g, player, offset - PAGE_SIZE);
            } else if (slot == SLOT_NEXT && offset + PAGE_SIZE < total) {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                open(g, player, offset + PAGE_SIZE);
            }
        }
    }
}
