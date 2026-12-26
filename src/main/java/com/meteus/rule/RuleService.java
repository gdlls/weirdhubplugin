package com.meteus.rule;

import com.meteus.MeteusPlugin;
import com.meteus.data.Database;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public final class RuleService {

    private final MeteusPlugin plugin;
    private final Database database;
    private RuleConfig config;

    private final Set<UUID> acceptedPlayers = ConcurrentHashMap.newKeySet();
    /** 동의 여부를 DB에서 확인 완료한 UUID (중복 접속으로 기존 세션 정리가 결과를 지운 경우 재조회용). */
    private final Set<UUID> loadedPlayers = ConcurrentHashMap.newKeySet();
    /** accept/reset/unload 가 진행 중인 로드의 DB 결과보다 새 결정이면 그 결과를 적용하지 않는다. */
    private final Map<UUID, Long> decisionEpoch = new ConcurrentHashMap<>();
    /** 메모리 동의 뒤에 큐에 들어간 저장. reset 만 지우고, 퇴장은 지우지 않는다. */
    private final Set<UUID> pendingAcceptWrite = ConcurrentHashMap.newKeySet();
    /**
     * 락 밖 SELECT 가 돌아온 뒤, 그 결과를 적용하기 전에 실행된다. 운영 경로는 null.
     * 테스트가 그 사이에 INSERT 가 커밋되고 예약이 지워지는 창을 연다.
     */
    public static volatile Runnable beforeRulesApply;
    private final Map<UUID, Object> decisionLocks = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> activeLoadCounts = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastReminderTime = new ConcurrentHashMap<>();
    private final Set<UUID> reopeningGui = ConcurrentHashMap.newKeySet();
    private BukkitTask reminderTask;

    public RuleService(MeteusPlugin plugin, Database database) {
        this.plugin = plugin;
        this.database = database;
        this.config = new RuleConfig(plugin.getConfig());
    }

    /** 서버 없이 동의 상태 머신을 검증할 때 쓴다. */
    public RuleService(Database database, RuleConfig config) {
        this.plugin = null;
        this.database = database;
        this.config = config;
    }

    public void init() {
        startReminderTask();
        if (plugin == null || !plugin.isEnabled()) return;
        // 플러그인 로드/리로드 시 이미 접속 중인 플레이어들의 동의 여부 로드
        for (Player p : Bukkit.getOnlinePlayers()) {
            loadPlayer(p.getUniqueId()).thenAccept(accepted -> {
                if (!plugin.isEnabled()) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!p.isOnline() || isAccepted(p) || !config.isEnabled()) return;
                    applyRestrictions(p);
                    if (config.isAutoOpenGui()) {
                        openGui(p);
                    }
                });
            });
        }
    }

    public void reload() {
        boolean wasEnabled = this.config != null && this.config.isEnabled();
        if (plugin != null) {
            plugin.reloadConfig();
            this.config = new RuleConfig(plugin.getConfig());
        }
        startReminderTask();
        boolean nowEnabled = this.config.isEnabled();
        if (wasEnabled && !nowEnabled) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.removePotionEffect(PotionEffectType.BLINDNESS);
                p.removePotionEffect(PotionEffectType.SLOWNESS);
                if (p.getOpenInventory().getTopInventory().getHolder() instanceof RuleMenuHolder) {
                    p.closeInventory();
                }
            }
        } else if (!wasEnabled && nowEnabled && plugin != null && plugin.isEnabled()) {
            acceptedPlayers.clear();
            loadedPlayers.clear();
            for (Player p : Bukkit.getOnlinePlayers()) {
                loadPlayer(p.getUniqueId()).thenAccept(accepted -> {
                    if (!plugin.isEnabled()) return;
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (!p.isOnline() || isAccepted(p) || !config.isEnabled()) return;
                        applyRestrictions(p);
                        if (config.isAutoOpenGui()) openGui(p);
                    });
                });
            }
        }
    }

    public RuleConfig config() {
        return config;
    }

    public boolean isAccepted(UUID uuid) {
        if (!config.isEnabled()) return true;
        if (uuid == null) return true;
        return acceptedPlayers.contains(uuid);
    }

    public boolean isAccepted(Player player) {
        if (!config.isEnabled()) return true;
        if (player == null) return true;
        return isAccepted(player.getUniqueId());
    }

    public CompletableFuture<Boolean> loadPlayer(UUID uuid) {
        if (uuid == null) return CompletableFuture.completedFuture(true);
        if (!config.isEnabled()) {
            acceptedPlayers.add(uuid);
            loadedPlayers.add(uuid);
            return CompletableFuture.completedFuture(true);
        }
        final long seen;
        synchronized (decisionLock(uuid)) {
            activeLoadCounts.merge(uuid, 1, Integer::sum);
            seen = decisionEpoch.getOrDefault(uuid, 0L);
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                // 이 조회는 락을 잡기 전의 샘플이다. writeAccept 가 그 사이에 행을 넣고 예약을 지우면
                // 샘플은 거짓으로 남는다. 적용은 아래 락 안에서 다시 읽은 값만 쓴다.
                Boolean initial = database.checkAcceptedRules(uuid);
                if (initial == null) {
                    try { Thread.sleep(30L); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                }
                Runnable hook = beforeRulesApply;
                if (hook != null) hook.run();
                synchronized (decisionLock(uuid)) {
                    // 조회 중에 동의/초기화/퇴장이 있었으면 메모리 결정을 유지한다.
                    if (decisionEpoch.getOrDefault(uuid, 0L) != seen) {
                        return acceptedPlayers.contains(uuid);
                    }
                    // writeAccept 는 이 락을 잡은 채로 insert 하고, 행이 보일 때만 예약을 지운다.
                    Boolean accepted = database.checkAcceptedRules(uuid);
                    if (Boolean.TRUE.equals(accepted) || pendingAcceptWrite.contains(uuid)) {
                        acceptedPlayers.add(uuid);
                        loadedPlayers.add(uuid);
                    } else if (accepted != null) {
                        loadedPlayers.add(uuid);
                    } else if (plugin != null) {
                        plugin.getLogger().warning("[Rules] DB 조회 실패로 규칙 동의 로드를 보류합니다: " + uuid);
                    }
                    // DB 에 아직 행이 없어도, 퇴장 전에 올린 동의 예약은 다음 접속에 남긴다.
                    // accept 는 예약에 먼저 올리고 DB 기록은 그 다음이다. 퇴장은 예약을 지우지 않는다.
                    return acceptedPlayers.contains(uuid);
                }
            } finally {
                synchronized (decisionLock(uuid)) {
                    int remaining = activeLoadCounts.compute(uuid, (k, v) -> (v == null || v <= 1) ? null : v - 1) == null
                            ? 0 : activeLoadCounts.getOrDefault(uuid, 0);
                    if (remaining == 0 && !loadedPlayers.contains(uuid) && !pendingAcceptWrite.contains(uuid)) {
                        decisionEpoch.remove(uuid);
                        decisionLocks.remove(uuid);
                    }
                }
            }
        });
    }

    private Object decisionLock(UUID uuid) {
        return decisionLocks.computeIfAbsent(uuid, id -> new Object());
    }

    private long bumpDecision(UUID uuid) {
        return decisionEpoch.merge(uuid, 1L, Long::sum);
    }

    public boolean isLoaded(UUID uuid) {
        return uuid != null && loadedPlayers.contains(uuid);
    }

    public void unloadPlayer(UUID uuid) {
        if (uuid == null) return;
        synchronized (decisionLock(uuid)) {
            acceptedPlayers.remove(uuid);
            loadedPlayers.remove(uuid);
            bumpDecision(uuid);
            if (activeLoadCounts.getOrDefault(uuid, 0) == 0 && !pendingAcceptWrite.contains(uuid)) {
                decisionEpoch.remove(uuid);
                decisionLocks.remove(uuid);
            }
        }
        lastReminderTime.remove(uuid);
        reopeningGui.remove(uuid);
    }

    public void accept(Player player) {
        if (player == null || !player.isOnline()) return;
        UUID uuid = player.getUniqueId();

        synchronized (decisionLock(uuid)) {
            if (!acceptedPlayers.add(uuid)) {
                player.sendMessage(Text.auto(config.getAlreadyAccepted()));
                return;
            }
            bumpDecision(uuid);
            pendingAcceptWrite.add(uuid);
        }
        lastReminderTime.remove(uuid);
        reopeningGui.remove(uuid);

        // 비동기 DB 영구 저장. reset 이 예약을 지우면 이 쓰기는 행을 되살리지 않는다.
        // 퇴장은 예약을 지우지 않는다. 접속 중에 동의한 기록은 다음 접속에도 남아야 한다.
        long now = System.currentTimeMillis();
        String name = player.getName();
        database.runAsync(() -> writeAccept(uuid, name, now, 0));

        // 포션 효과 제거
        player.removePotionEffect(PotionEffectType.BLINDNESS);
        player.removePotionEffect(PotionEffectType.SLOWNESS);

        // 발전 과제 달성음(UI_TOAST_CHALLENGE_COMPLETE)은 규칙 동의와 무관한 소리라
        // 재생하지 않는다. 타이틀과 채팅으로 피드백한다.

        Title title = Title.title(
                Text.mini("<green><bold>동의 완료!</bold></green>"),
                Text.mini("<gray>METEUS 서버에 오신 것을 환영합니다.</gray>"),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2000), Duration.ofMillis(500))
        );
        player.showTitle(title);
        player.sendMessage(Text.auto(config.getAcceptedSuccess()));

        // GUI가 열려있다면 닫기
        if (player.getOpenInventory().getTopInventory().getHolder() instanceof RuleMenuHolder) {
            player.closeInventory();
        }

        // 로비 스폰 및 로비 상태 적용.
        // teleportToLobby 가 로비 상태(핫바/게임모드/사이드바)까지 처리하므로
        // 여기서 applyHubState 를 또 호출하면 로비에 연습장 핫바가 지급됐다.
        if (plugin != null && plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    if (plugin.lobbyService() != null && plugin.lobbyService().lobbySpawn() != null) {
                        plugin.lobbyService().teleportToLobby(player);
                    } else if (plugin.ffaManager() != null) {
                        plugin.ffaManager().returnToHub(player);
                    }
                }
            });
        }
    }

    /**
     * 동의 행이 실제로 생긴 뒤에만 예약을 지운다. 실패하면 예약을 남겨 다음 접속의 로드가
     * 동의를 기억하고, 같은 쓰기를 몇 번 더 시도한다. reset 이 예약을 이미 지웠으면 쓰지 않는다.
     */
    private void writeAccept(UUID uuid, String name, long acceptedAt, int attempt) {
        boolean retry = false;
        synchronized (decisionLock(uuid)) {
            if (!pendingAcceptWrite.contains(uuid)) return;
            database.setRulesAccepted(uuid, name, acceptedAt);
            if (Boolean.TRUE.equals(database.checkAcceptedRules(uuid))) {
                pendingAcceptWrite.remove(uuid);
                return;
            }
            retry = attempt < 4;
        }
        if (retry) {
            try { Thread.sleep(100L); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); return; }
            database.runAsync(() -> writeAccept(uuid, name, acceptedAt, attempt + 1));
        }
    }

    public void reset(UUID uuid) {
        if (uuid == null) return;
        synchronized (decisionLock(uuid)) {
            acceptedPlayers.remove(uuid);
            bumpDecision(uuid);
            pendingAcceptWrite.remove(uuid);
            // 동의 쓰기와 같은 락 안에서 지운다. 늦게 도착한 INSERT 가 이 삭제를 덮지 못한다.
            database.removeRulesAccepted(uuid);
        }
        lastReminderTime.remove(uuid);
        reopeningGui.remove(uuid);

        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline() && config.isEnabled()) {
            if (plugin != null) {
                if (plugin.ffaManager() != null) {
                    if (plugin.ffaManager().isInFight(player)) {
                        plugin.ffaManager().handleFightEscape(player);
                    }
                    if (plugin.ffaManager().isSpectating(player)) {
                        plugin.ffaManager().exitSpectateOnLeave(player);
                    }
                }
                if (plugin.partyBattleService() != null && plugin.partyBattleService().isInBattle(player)) {
                    plugin.partyBattleService().withdraw(player);
                }
                if (plugin.lobbyService() != null && !plugin.lobbyService().isLobbyWorld(player.getWorld())) {
                    plugin.lobbyService().teleportToLobby(player);
                }
            }
            applyRestrictions(player);
            sendPrompt(player);
            if (config.isAutoOpenGui()) {
                openGui(player);
            }
        }
    }

    public void applyRestrictions(Player player) {
        if (player == null || !player.isOnline()) return;
        if (config.isApplyEffects()) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 20 * 60, 0, false, false, false));
            player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20 * 60, 4, false, false, false));
        }
    }

    public void sendPrompt(Player player) {
        if (player == null || !player.isOnline()) return;

        player.sendMessage(Component.empty());
        player.sendMessage(Text.auto(config.getRulesHeader()));
        player.sendMessage(Component.empty());
        player.sendMessage(Text.auto(config.getNotAcceptedPrompt()));
        player.sendMessage(Component.empty());

        Component agreeBtn = Text.auto(config.getAgreeButton())
                .clickEvent(ClickEvent.runCommand("/동의"))
                .hoverEvent(HoverEvent.showText(Text.auto(config.getAgreeHover())));

        Component openGuiBtn = Text.mini("<gray>[ <yellow><underlined>규칙 확인 GUI 열기</underlined></yellow> ]</gray>")
                .clickEvent(ClickEvent.runCommand("/규칙"))
                .hoverEvent(HoverEvent.showText(Text.mini("<yellow>클릭하여 규칙 확인 GUI를 엽니다.</yellow>")));

        player.sendMessage(Component.text("  ").append(agreeBtn).append(Component.text("   ")).append(openGuiBtn));
        player.sendMessage(Component.empty());
        player.sendMessage(Text.auto(config.getRulesFooter()));
        player.sendMessage(Component.empty());

        Title title = Title.title(
                Text.mini("<red><bold>규칙 동의 필요</bold></red>"),
                Text.mini("<yellow>/동의 를 입력하거나 버튼을 클릭하세요.</yellow>"),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1500), Duration.ofMillis(300))
        );
        player.showTitle(title);
    }

    public void sendRules(Player player) {
        if (player == null || !player.isOnline()) return;

        player.sendMessage(Component.empty());
        player.sendMessage(Text.auto(config.getRulesHeader()));
        player.sendMessage(Component.empty());

        List<String> rules = config.getRulesList();
        for (int i = 0; i < rules.size(); i++) {
            String rule = rules.get(i);
            player.sendMessage(Text.mini("<yellow><bold>" + (i + 1) + ".</bold></yellow> <white>" + escape(rule) + "</white>"));
        }

        player.sendMessage(Component.empty());
        player.sendMessage(Text.auto(config.getRulesFooter()));
        player.sendMessage(Component.empty());

        if (!isAccepted(player)) {
            Component agreeBtn = Text.auto(config.getAgreeButton())
                    .clickEvent(ClickEvent.runCommand("/동의"))
                    .hoverEvent(HoverEvent.showText(Text.auto(config.getAgreeHover())));
            player.sendMessage(Component.text("  ").append(agreeBtn));
            player.sendMessage(Component.empty());
        }
    }

    public void sendDiscord(Player player) {
        if (player == null || !player.isOnline()) return;
        String rawMsg = config.getDiscordMessage();
        String replaced = rawMsg.replace("{url}", config.getDiscordUrl());
        player.sendMessage(Text.auto(replaced));
    }

    public void sendYoutube(Player player) {
        if (player == null || !player.isOnline()) return;
        String rawMsg = config.getYoutubeMessage();
        String replaced = rawMsg.replace("{url}", config.getYoutubeUrl());
        player.sendMessage(Text.auto(replaced));
    }

    public void openGui(Player player) {
        if (player == null || !player.isOnline()) return;

        RuleMenuHolder holder = new RuleMenuHolder();
        Inventory inv = Bukkit.createInventory(holder, 27, Text.auto(config.getGuiTitle()));
        holder.setInventory(inv);

        // 배경 회색 유리판
        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta fillerMeta = filler.getItemMeta();
        fillerMeta.displayName(Component.empty());
        filler.setItemMeta(fillerMeta);
        for (int i = 0; i < 27; i++) {
            inv.setItem(i, filler);
        }

        // 1. [동의] 버튼 (슬롯 11)
        ItemStack acceptBtn = new ItemStack(Material.LIME_CONCRETE);
        ItemMeta acceptMeta = acceptBtn.getItemMeta();
        acceptMeta.displayName(Text.mini("<green><bold>[ 규칙에 동의합니다 ]</bold></green>"));
        List<Component> acceptLore = new ArrayList<>();
        acceptLore.add(Text.mini("<gray>클릭하면 서버 이용 규칙에 동의하고</gray>"));
        acceptLore.add(Text.mini("<gray>서버 플레이를 즉시 시작합니다.</gray>"));
        acceptLore.add(Component.empty());
        acceptLore.add(Text.mini("<green><bold>▶ 클릭하여 동의 완료하기</bold></green>"));
        acceptMeta.lore(acceptLore);
        acceptBtn.setItemMeta(acceptMeta);
        inv.setItem(11, acceptBtn);

        // 2. [규칙 내용 책] (슬롯 13)
        ItemStack book = new ItemStack(Material.BOOK);
        ItemMeta bookMeta = book.getItemMeta();
        bookMeta.displayName(Text.mini("<gold><bold>📜 METEUS 서버 이용 규칙</bold></gold>"));
        List<Component> bookLore = new ArrayList<>();
        bookLore.add(Text.mini("<gray>아래 규칙을 반드시 읽고 준수해 주십시오.</gray>"));
        bookLore.add(Component.empty());
        List<String> rules = config.getRulesList();
        for (int i = 0; i < rules.size(); i++) {
            bookLore.add(Text.mini("<yellow><bold>" + (i + 1) + ". </bold></yellow><white>" + escape(rules.get(i)) + "</white>"));
        }
        bookLore.add(Component.empty());
        bookLore.add(Text.mini("<dark_gray>규칙을 준수하여 깨끗하고 즐거운 서버를 만들어주세요.</dark_gray>"));
        bookMeta.lore(bookLore);
        book.setItemMeta(bookMeta);
        inv.setItem(13, book);

        // 3. [동의 거절] 버튼 (슬롯 15)
        ItemStack declineBtn = new ItemStack(Material.RED_CONCRETE);
        ItemMeta declineMeta = declineBtn.getItemMeta();
        declineMeta.displayName(Text.mini("<red><bold>[ 동의하지 않음 ]</bold></red>"));
        List<Component> declineLore = new ArrayList<>();
        declineLore.add(Text.mini("<gray>서버 규칙에 동의하지 않는 경우</gray>"));
        declineLore.add(Text.mini("<gray>서버 플레이가 불가능하며 접속이 종료됩니다.</gray>"));
        declineLore.add(Component.empty());
        declineLore.add(Text.mini("<red><bold>▶ 클릭 시 접속 종료 (퇴장)</bold></red>"));
        declineMeta.lore(declineLore);
        declineBtn.setItemMeta(declineMeta);
        inv.setItem(15, declineBtn);

        player.openInventory(inv);
    }

    public void handleDecline(Player player) {
        if (player == null || !player.isOnline()) return;
        if (config.isKickOnDecline()) {
            player.kick(Text.auto(config.getKickMessage()));
        } else {
            player.closeInventory();
            sendPrompt(player);
        }
    }

    public void markReopening(UUID uuid) {
        if (uuid != null) reopeningGui.add(uuid);
    }

    public void clearReopening(UUID uuid) {
        if (uuid != null) reopeningGui.remove(uuid);
    }

    public boolean isReopening(UUID uuid) {
        return uuid != null && reopeningGui.contains(uuid);
    }

    private void startReminderTask() {
        if (reminderTask != null && !reminderTask.isCancelled()) {
            reminderTask.cancel();
        }
        int intervalSec = config.getRemindIntervalSeconds();
        if (intervalSec <= 0 || !config.isEnabled() || plugin == null || !plugin.isEnabled()) return;

        long intervalMs = intervalSec * 1000L;
        reminderTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long now = System.currentTimeMillis();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!p.isOnline()) continue;
                if (!isAccepted(p)) {
                    // 60초짜리 효과를 매 틱 재적용하면 패킷/효과 갱신이 불필요하게 반복된다.
                    if (config.isApplyEffects()) {
                        PotionEffect blindness = p.getPotionEffect(PotionEffectType.BLINDNESS);
                        if (blindness == null || blindness.getDuration() < 100) {
                            applyRestrictions(p);
                        }
                    }
                    Long last = lastReminderTime.get(p.getUniqueId());
                    if (last == null || (now - last) >= intervalMs) {
                        lastReminderTime.put(p.getUniqueId(), now);
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.2f);
                        p.sendActionBar(Text.mini("<yellow><bold>⚠ 서버 규칙에 동의해야 플레이할 수 있습니다. (/동의)</bold></yellow>"));
                    }
                }
            }
        }, 20L, 20L);
    }

    public void shutdown() {
        if (reminderTask != null && !reminderTask.isCancelled()) {
            reminderTask.cancel();
        }
        acceptedPlayers.clear();
        loadedPlayers.clear();
        decisionEpoch.clear();
        decisionLocks.clear();
        activeLoadCounts.clear();
        lastReminderTime.clear();
        reopeningGui.clear();
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("<", "\\<");
    }
}
