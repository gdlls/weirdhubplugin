package com.meteus.command;

import com.meteus.gui.RankedStatsMenu;
import com.meteus.ranked.KitRating;
import com.meteus.ranked.RankedConfig;
import com.meteus.ranked.RankedData;
import com.meteus.ranked.RankedNotifier;
import com.meteus.ranked.RankedService;
import com.meteus.ranked.Tier;
import com.meteus.ranked.TierPolicy;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * /랭크 — 큐, 전적, 랭킹, 티어표 + 관리자 명령(setrating/reset/보정/정보).
 */
public final class RankedCommand implements BasicCommand {

    private static final List<String> MAIN_KITS = List.of("SWORD", "AXE", "NPOT", "UHC", "POT");

    private final RankedService rankedService;

    public RankedCommand(RankedService rankedService) {
        this.rankedService = rankedService;
    }

    private static void msg(CommandSender to, String legacy) {
        to.sendMessage(RankedNotifier.legacyText(legacy));
    }

    private static void msg(CommandSender to, Component component) {
        to.sendMessage(component);
    }

    private static boolean isAdmin(CommandSender sender) {
        return sender.isOp() || sender.hasPermission("meteus.admin");
    }

    @Override
    public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
        CommandSender sender = source.getSender();
        if (args.length == 0) {
            if (sender instanceof Player p) openKitSelector(p);
            else usage(sender);
            return;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "queue", "큐", "매칭" -> queue(sender, args);
            case "stats", "전적", "내정보" -> stats(sender, args);
            case "top", "순위", "랭킹", "leaderboard" -> top(sender, args);
            case "tiers", "티어표", "분포" -> tiers(sender, args);
            case "setrating", "setelo", "레이팅설정" -> setRating(sender, args);
            case "reset", "초기화" -> reset(sender, args);
            case "calibrate", "보정" -> calibrate(sender);
            case "info", "정보" -> info(sender, args);
            default -> usage(sender);
        }
    }

    private void usage(CommandSender sender) {
        msg(sender, "§e/랭크 §7[큐 <종목>|전적 [플레이어]|랭킹 [종목|종합]|티어표 [종목|종합]]");
        if (isAdmin(sender)) {
            msg(sender, "§c관리자: §7/랭크 setrating <플레이어> <종목> <레이팅> [RD] §8| §7/랭크 reset <플레이어> [종목]");
            msg(sender, "§c관리자: §7/랭크 보정 §8| §7/랭크 정보 <플레이어> <종목>");
        }
    }

    private void openKitSelector(Player p) {
        var wp = com.meteus.MeteusPlugin.getInstance();
        if (wp != null && wp.kitRegistry() != null) {
            new com.meteus.gui.RankedKitSelectorMenu(rankedService, wp.kitRegistry(), p).open(p);
        } else {
            new RankedStatsMenu(rankedService, p, p.getName(), rankedService.getOrCreate(p)).open(p);
        }
    }

    private void queue(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            msg(sender, "§c플레이어만 사용 가능합니다.");
            return;
        }
        if (args.length > 1) rankedService.switchQueue(p, args[1]);
        else openKitSelector(p);
    }

    private void stats(CommandSender sender, String[] args) {
        if (args.length == 1) {
            if (sender instanceof Player p) new RankedStatsMenu(rankedService, p, p.getName(), rankedService.getOrCreate(p)).open(p);
            else msg(sender, "§c조회할 플레이어 이름을 입력하세요.");
            return;
        }
        resolveTarget(sender, args[1], (uuid, name) -> rankedService.loadOffline(uuid).whenComplete((data, err) -> sync(() -> {
            if (err != null || data == null) {
                msg(sender, RankedNotifier.join(RankedNotifier.legacyText("§c랭크 정보를 불러오지 못했습니다: "),
                        RankedNotifier.literalText(name, NamedTextColor.RED)));
                return;
            }
            if (sender instanceof Player viewer) {
                new RankedStatsMenu(rankedService, viewer, name, data).open(viewer);
            } else {
                printStats(sender, name, data);
            }
        })));
    }

    private void printStats(CommandSender sender, String name, RankedData data) {
        TierPolicy.TierView overall = rankedService.overallView(data);
        msg(sender, RankedNotifier.join(RankedNotifier.legacyText("§e====== [ "),
                RankedNotifier.literalText(name, NamedTextColor.YELLOW),
                RankedNotifier.legacyText(" 님의 랭크 정보 ] ======")));
        msg(sender, "§7종합: " + overall.uiLabelWithRating() + (overall.placed() ? " §8(" + overall.tier().tierTitle() + ")" : ""));
        for (String kit : MAIN_KITS) {
            TierPolicy.TierView v = rankedService.kitView(data, kit);
            KitRating k = data.kit(kit);
            int w = k != null ? k.wins() : 0, l = k != null ? k.losses() : 0;
            msg(sender, RankedNotifier.join(RankedNotifier.legacyText("§7"),
                    RankedNotifier.literalText(rankedService.kitDisplay(kit), NamedTextColor.GRAY),
                    RankedNotifier.legacyText(": " + v.uiLabelWithRating() + " §8(" + w + "승 " + l + "패)")));
        }
    }

    private void top(CommandSender sender, String[] args) {
        String scope = args.length > 1 ? args[1] : "종합";
        boolean overall = scope.equals("종합") || scope.equalsIgnoreCase("overall") || scope.equalsIgnoreCase(RankedService.SCOPE_OVERALL);
        String title = overall ? "서버 종합" : rankedService.kitDisplay(scope);
        msg(sender, RankedNotifier.join(RankedNotifier.legacyText("§6====== [ 🏆 "),
                RankedNotifier.literalText(title, NamedTextColor.GOLD),
                RankedNotifier.legacyText(" 랭킹 TOP 10 ] ======")));
        var future = overall ? rankedService.topOverallAsync(10) : rankedService.topKitAsync(scope, 10);
        future.whenComplete((rows, err) -> sync(() -> {
            if (err != null) {
                msg(sender, "§c랭킹 조회 중 오류가 발생했습니다.");
                return;
            }
            if (rows.isEmpty()) {
                msg(sender, "§7아직 배치를 마친 랭커가 없습니다.");
                return;
            }
            int rank = 1;
            for (RankedService.LeaderRow r : rows) {
                int place = rank++;
                msg(sender, RankedNotifier.join(
                        RankedNotifier.legacyText(String.format(Locale.ROOT, "§e#%d §f", place)),
                        RankedNotifier.literalText(r.name(), NamedTextColor.WHITE),
                        RankedNotifier.legacyText(String.format(Locale.ROOT, " §7— %s §b%d §7(§a%d승 §c%d패§7)",
                                r.view().uiLabel(), r.view().displayRating(), r.wins(), r.losses()))));
            }
        }));
    }

    private void tiers(CommandSender sender, String[] args) {
        String scope = args.length > 1 ? args[1] : "SWORD";
        boolean overall = scope.equals("종합") || scope.equalsIgnoreCase("overall") || scope.equalsIgnoreCase(RankedService.SCOPE_OVERALL);
        String key = overall ? RankedService.SCOPE_OVERALL : scope;
        RankedConfig cfg = rankedService.config();
        rankedService.distributionAsync(key).whenComplete((d, err) -> sync(() -> {
            if (err != null || d == null) {
                msg(sender, "§c티어표 조회 중 오류가 발생했습니다.");
                return;
            }
            String title = overall ? "서버 종합" : rankedService.kitDisplay(d.scope());
            msg(sender, RankedNotifier.join(RankedNotifier.legacyText("§6====== [ 📊 "),
                    RankedNotifier.literalText(title, NamedTextColor.GOLD),
                    RankedNotifier.legacyText(" 티어표 ] ======")));
            msg(sender, "§7최근 " + cfg.tiers().activeDays() + "일 활동 · 배치 완료 §f" + d.total() + "명 §7기준 (기준선은 매일 자동 보정)");
            double[] t = d.thresholds();
            double[] shares = cfg.tiers().targetTopShare();
            for (int idx = Tier.HT1.index(); idx >= Tier.LT5.index(); idx--) {
                Tier tier = Tier.fromIndex(idx);
                int count = d.counts().getOrDefault(tier, 0);
                double pct = d.total() > 0 ? 100.0 * count / d.total() : 0.0;
                String rule;
                if (tier.isSeat()) {
                    rule = tier == Tier.HT1 ? "LT2 자격자 1위 (딱 1명)" : (tier == Tier.LT1 ? "LT2 자격자 상위 좌석" : "LT1 다음 좌석");
                } else {
                    double upper = idx == 0 ? 1.0 : shares[idx - 1];
                    double lower = idx < shares.length ? shares[idx] : 0.0;
                    String range = idx == 0 ? "~" + Math.round(t[0] - 1) : Math.round(t[idx - 1]) + "+";
                    String target = String.format(Locale.ROOT, "목표 %.1f%%%s", 100.0 * (upper - lower),
                            tier == Tier.LT2 ? ", 좌석 포함" : "");
                    rule = range + " §8(" + target + ")";
                }
                msg(sender, String.format(Locale.ROOT, "%s §7%-14s §f%3d명 §8(%.1f%%) §7%s",
                        tier.uiPrefix(), tier.tierTitle(), count, pct, rule));
            }
            msg(sender, "§8HT3 이상은 해당 종목 " + cfg.placement().highTierMinMatches() + "판 이상 + 안정 레이팅 필요 · 강등은 기준선 −"
                    + Math.round(cfg.tiers().demotionBuffer()) + " 미만일 때");
        }));
    }

    private void setRating(CommandSender sender, String[] args) {
        if (!isAdmin(sender)) {
            msg(sender, "§c권한이 없습니다.");
            return;
        }
        if (args.length < 4) {
            msg(sender, "§c사용법: /랭크 setrating <플레이어> <종목> <레이팅> [RD]");
            return;
        }
        Player target = Bukkit.getPlayer(args[1]);
        if (target == null) {
            msg(sender, RankedNotifier.join(RankedNotifier.legacyText("§c온라인 플레이어만 설정할 수 있습니다: "),
                    RankedNotifier.literalText(args[1], NamedTextColor.RED)));
            return;
        }
        double rating;
        Double rd = null;
        try {
            rating = Double.parseDouble(args[3]);
            if (args.length >= 5) rd = Double.parseDouble(args[4]);
        } catch (NumberFormatException e) {
            msg(sender, "§c레이팅/RD는 숫자여야 합니다.");
            return;
        }
        if (!Double.isFinite(rating) || rating < 0 || rating > 4000) {
            msg(sender, "§c레이팅은 0~4000 범위여야 합니다.");
            return;
        }
        if (rd != null && (!Double.isFinite(rd) || rd < 30 || rd > 500)) {
            msg(sender, "§cRD는 30~500 범위여야 합니다.");
            return;
        }
        String kit = RankedData.normalizeKit(args[2]);
        KitRating k = rankedService.adminSetRating(target, kit, rating, rd);
        TierPolicy.TierView v = rankedService.kitView(rankedService.getOrCreate(target), kit);
        msg(sender, RankedNotifier.join(
                RankedNotifier.legacyText("§a"),
                RankedNotifier.literalText(target.getName(), NamedTextColor.GREEN),
                RankedNotifier.legacyText(" 님의 "),
                RankedNotifier.literalText(kit, NamedTextColor.GREEN),
                RankedNotifier.legacyText(String.format(Locale.ROOT, " 레이팅을 %.0f (RD %.0f)로 설정했습니다. 현재 %s",
                        k.rating(), k.rd(), v.uiLabel()))));
        if (!v.placed()) msg(sender, "§7(배치 " + v.placementPlayed() + "/" + v.placementTotal() + " — 배치를 마쳐야 티어가 표시됩니다)");
        msg(target, RankedNotifier.join(
                RankedNotifier.legacyText("§e관리자에 의해 "),
                RankedNotifier.literalText(kit, NamedTextColor.YELLOW),
                RankedNotifier.legacyText(" 레이팅이 " + Math.round(k.rating()) + "(으)로 변경되었습니다.")));
    }

    private void reset(CommandSender sender, String[] args) {
        if (!isAdmin(sender)) {
            msg(sender, "§c권한이 없습니다.");
            return;
        }
        if (args.length < 2) {
            msg(sender, "§c사용법: /랭크 reset <플레이어> [종목]");
            return;
        }
        String kit = args.length >= 3 ? RankedData.normalizeKit(args[2]) : null;
        resolveTarget(sender, args[1], (uuid, name) -> {
            rankedService.adminReset(uuid, kit);
            msg(sender, RankedNotifier.join(
                    RankedNotifier.legacyText("§a"),
                    RankedNotifier.literalText(name, NamedTextColor.GREEN),
                    RankedNotifier.legacyText(" 님의 "),
                    RankedNotifier.literalText(kit != null ? kit : "전 종목", NamedTextColor.GREEN),
                    RankedNotifier.legacyText(" 랭크 기록을 초기화했습니다.")));
        });
    }

    private void calibrate(CommandSender sender) {
        if (!isAdmin(sender)) {
            msg(sender, "§c권한이 없습니다.");
            return;
        }
        msg(sender, "§e[랭크] 티어 기준선 보정을 실행합니다...");
        rankedService.calibrateNowAsync().whenComplete((report, err) -> sync(() -> {
            if (err != null) {
                msg(sender, RankedNotifier.join(RankedNotifier.legacyText("§c보정 실패: "),
                        RankedNotifier.literalText(err.getMessage(), NamedTextColor.RED)));
                return;
            }
            for (String line : report.split("\\R")) {
                if (!line.isBlank()) msg(sender, line);
            }
        }));
    }

    private void info(CommandSender sender, String[] args) {
        if (!isAdmin(sender)) {
            msg(sender, "§c권한이 없습니다.");
            return;
        }
        if (args.length < 3) {
            msg(sender, "§c사용법: /랭크 정보 <플레이어> <종목>");
            return;
        }
        String kit = RankedData.normalizeKit(args[2]);
        resolveTarget(sender, args[1], (uuid, name) -> rankedService.loadOffline(uuid).whenComplete((data, err) -> sync(() -> {
            if (err != null || data == null) {
                msg(sender, RankedNotifier.join(RankedNotifier.legacyText("§c불러오기 실패: "),
                        RankedNotifier.literalText(name, NamedTextColor.RED)));
                return;
            }
            KitRating k = data.kit(kit);
            TierPolicy.TierView v = rankedService.kitView(data, kit);
            msg(sender, RankedNotifier.join(
                    RankedNotifier.legacyText("§e["),
                    RankedNotifier.literalText(name, NamedTextColor.YELLOW),
                    RankedNotifier.legacyText(" / "),
                    RankedNotifier.literalText(kit, NamedTextColor.YELLOW),
                    RankedNotifier.legacyText("] " + v.uiLabelWithRating() + " §7상태=" + v.status())));
            if (k == null) {
                msg(sender, "§7이 종목 기록 없음");
                return;
            }
            msg(sender, String.format(Locale.ROOT, "§7μ=%.1f RD=%.1f σ=%.4f 전적 %d승 %d패 연승 %d (최고 %d) 히스테리시스=%d",
                    k.rating(), k.rd(), k.volatility(), k.wins(), k.losses(), k.streak(), k.bestStreak(), k.tierState()));
            long ago = (System.currentTimeMillis() - k.lastPlayed()) / 60_000L;
            msg(sender, "§7최고 " + k.peakTier().uiPrefix() + " §7/ " + Math.round(k.peakRating()) + " · 마지막 경기 " + ago + "분 전 · "
                    + RankedNotifier.progressLine(v));
        })));
    }

    /** 온라인 → 캐시된 오프라인 순으로 대상 UUID를 찾는다. */
    private void resolveTarget(CommandSender sender, String name, java.util.function.BiConsumer<UUID, String> then) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            then.accept(online.getUniqueId(), online.getName());
            return;
        }
        OfflinePlayer off = Bukkit.getOfflinePlayerIfCached(name);
        if (off == null) {
            msg(sender, RankedNotifier.join(RankedNotifier.legacyText("§c플레이어를 찾을 수 없습니다: "),
                    RankedNotifier.literalText(name, NamedTextColor.RED)));
            return;
        }
        then.accept(off.getUniqueId(), off.getName() != null ? off.getName() : name);
    }

    private static void sync(Runnable r) {
        var plugin = com.meteus.MeteusPlugin.getInstance();
        if (plugin != null && !Bukkit.isPrimaryThread()) Bukkit.getScheduler().runTask(plugin, r);
        else r.run();
    }

    @Override
    public @NotNull Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
        CommandSender sender = source.getSender();
        List<String> out = new ArrayList<>();
        if (args.length <= 1) {
            out.addAll(List.of("큐", "전적", "랭킹", "티어표"));
            if (isAdmin(sender)) out.addAll(List.of("setrating", "reset", "보정", "정보"));
            return filter(out, args.length == 1 ? args[0] : "");
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String cur = args[args.length - 1];
        if (args.length == 2) {
            switch (sub) {
                case "queue", "큐", "매칭" -> out.addAll(MAIN_KITS);
                case "top", "순위", "랭킹", "leaderboard", "tiers", "티어표", "분포" -> {
                    out.add("종합");
                    out.addAll(MAIN_KITS);
                }
                case "stats", "전적", "내정보", "setrating", "setelo", "레이팅설정", "reset", "초기화", "info", "정보" ->
                        Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
                default -> { }
            }
        } else if (args.length == 3 && List.of("setrating", "setelo", "레이팅설정", "reset", "초기화", "info", "정보").contains(sub)) {
            out.addAll(MAIN_KITS);
        } else if (args.length == 4 && List.of("setrating", "setelo", "레이팅설정").contains(sub)) {
            out.addAll(List.of("1500", "1700", "1900", "2100"));
        }
        return filter(out, cur);
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).toList();
    }
}
