package com.meteus.rank;

import com.meteus.MeteusPlugin;
import com.meteus.data.Database;
import com.meteus.ui.DisplayService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachment;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 랭크 캐시 + 권한 반영 서비스.
 *
 * <ul>
 *   <li><b>저장</b>: {@code player_ranks} 테이블. 접속(pre-login) 시 한 번 읽고, 지급/회수 시 즉시 캐시 갱신 후 기록.</li>
 *   <li><b>권한</b>: 랭크별 {@link PermissionAttachment} 를 붙여 {@code meteus.rank.*} / {@code meteus.staff} /
 *       {@code meteus.admin} / {@code meteus.owner} 를 부여한다.</li>
 *   <li><b>바닐라 OP</b>: {@code ranks.grant-vanilla-op: true} 면 ADMIN/OWNER 에게 OP(권한 레벨 4)를 준다.
 *       이때 "우리가 준 OP" 만 회수하도록 {@code op_granted} 플래그를 DB 에 남긴다
 *       (서버에 직접 등록한 운영자 OP 를 건드리지 않기 위함).</li>
 *   <li><b>표시</b>: {@link DisplayService#refreshRank(Player)} 로 탭 정렬/네임태그/사이드바를 갱신한다.</li>
 * </ul>
 */
public final class RankService {

    private final MeteusPlugin plugin;
    private final Database database;
    private final java.util.logging.Logger log;
    private final RankRepository repository;
    private final RankConfig config;

    private volatile long cachedOpsMtime = -1L;
    private volatile Map<UUID, Integer> cachedOpsLevels = Map.of();

    private final Map<UUID, Rank> ranks = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    /** 우리가 OP 를 부여한 UUID — 이 집합에 있는 OP 만 회수한다. */
    private final Set<UUID> opGranted = ConcurrentHashMap.newKeySet();
    private final Map<UUID, PermissionAttachment> attachments = new ConcurrentHashMap<>();
    /** pre-login 로드가 쿼리 도중 바뀐 랭크를 덮어쓰지 못하게 하는 세대 번호. */
    private final java.util.concurrent.ConcurrentHashMap<UUID, Long> loadEpoch = new java.util.concurrent.ConcurrentHashMap<>();
    private final Object publishLock = new Object();
    /**
     * 캐시 반영 직전에 호출된다. 운영에서는 null.
     * 테스트가 로드와 setRank 순서를 고정할 때만 넣는다.
     */
    public static volatile Runnable beforeCachePublish;

    private volatile DisplayService displays;

    public RankService(MeteusPlugin plugin, Database database) {
        this.plugin = plugin;
        this.database = database;
        this.log = plugin.getLogger();
        this.repository = new RankRepository(database, this.log);
        this.config = new RankConfig(plugin.getConfig());
    }

    /** 서버 없이 랭크 캐시를 검증할 때 쓴다. */
    public RankService(Database database, java.util.logging.Logger log) {
        this.plugin = null;
        this.database = database;
        this.log = log != null ? log : java.util.logging.Logger.getLogger("Meteus-Rank");
        this.repository = new RankRepository(database, this.log);
        this.config = new RankConfig(new org.bukkit.configuration.file.YamlConfiguration());
    }

    public void init() {
        try {
            for (RankRepository.Entry entry : repository.loadAll().values()) {
                ranks.put(entry.uuid(), entry.rank());
                if (entry.name() != null && !entry.name().isBlank()) names.put(entry.uuid(), entry.name());
                if (entry.opGranted()) opGranted.add(entry.uuid());
            }
        } catch (SQLException e) {
            log.warning("[랭크] 초기 로드 실패: " + e.getMessage());
        }
        refreshAll();
    }

    public RankConfig config() {
        return config;
    }

    public void setDisplays(DisplayService displays) {
        this.displays = displays;
    }

    // ------------------------------------------------------------------ 조회

    public Rank rankOf(UUID uuid) {
        if (uuid == null) return Rank.DEFAULT;
        return ranks.getOrDefault(uuid, Rank.DEFAULT);
    }

    public Rank rankOf(Player player) {
        return player == null ? Rank.DEFAULT : rankOf(player.getUniqueId());
    }

    /** 명령 콘솔 등 플레이어가 아닌 발신자는 최고 랭크로 취급한다. */
    public Rank rankOf(CommandSender sender) {
        if (sender instanceof Player player) return rankOf(player);
        return Rank.OWNER;
    }

    public String nameOf(UUID uuid) {
        return uuid == null ? null : names.get(uuid);
    }

    public UUID findUuid(String name) {
        return repository.findUuidByName(name);
    }

    public String findName(UUID uuid) {
        String cached = nameOf(uuid);
        return cached != null ? cached : repository.findName(uuid);
    }

    /**
     * {@code /setrank} 사용 가능 여부.
     * 콘솔, 소유자 랭크, 랭크 시스템이 붙여 주지 않은 서버 OP 4단계만 통과한다.
     * 관리자 랭크가 {@code setOp} 로 받은 OP 는 여기 포함되지 않는다.
     */
    public boolean canManageRanks(CommandSender sender) {
        if (!(sender instanceof Player player)) return true;
        return mayManageRanks(false, rankOf(player), opGranted.contains(player.getUniqueId()), operatorLevel(player));
    }

    /**
     * 지급 권한의 순수 판정. 서버 없이 테스트할 수 있게 플레이어 객체를 받지 않는다.
     *
     * @param opGrantedByRank 이 플러그인이 ADMIN/OWNER 랭크로 붙여 준 OP 인가
     * @param operatorLevel   ops 목록의 권한 레벨 (0~4). 4가 바닐라 최고 OP
     */
    public static boolean mayManageRanks(boolean console, Rank rank, boolean opGrantedByRank, int operatorLevel) {
        if (console) return true;
        if (rank != null && rank.isOwner()) return true;
        return !opGrantedByRank && operatorLevel >= 4;
    }

    /**
     * 온라인 플레이어의 실제 OP 레벨. 조회에 실패하면 {@code ops.json} 을 읽는다.
     * 둘 다 실패하면 0 (권한 없음)으로 본다.
     */
    private int operatorLevel(Player player) {
        try {
            Object handle = player.getClass().getMethod("getHandle").invoke(player);
            Object permissions = handle.getClass().getMethod("permissions").invoke(handle);
            Object level = permissions.getClass().getMethod("level").invoke(permissions);
            Object id = level.getClass().getMethod("id").invoke(level);
            if (id instanceof Number number) return number.intValue();
        } catch (Throwable t) {
            if (plugin != null) {
                plugin.getLogger().fine("[랭크] OP 레벨 조회 실패, ops.json 으로 확인합니다: " + t.getMessage());
            }
        }
        return operatorLevelFromOpsFile(player.getUniqueId());
    }

    private int operatorLevelFromOpsFile(UUID uuid) {
        if (uuid == null) return 0;
        try {
            java.io.File file = new java.io.File(Bukkit.getWorldContainer(), "ops.json");
            if (!file.isFile()) return 0;
            long mtime = file.lastModified();
            Map<UUID, Integer> levels = cachedOpsLevels;
            if (mtime != cachedOpsMtime) {
                String json = java.nio.file.Files.readString(file.toPath());
                levels = parseOpsJson(json);
                cachedOpsLevels = levels;
                cachedOpsMtime = mtime;
            }
            return levels.getOrDefault(uuid, 0);
        } catch (Throwable ignored) {}
        return 0;
    }

    private static Map<UUID, Integer> parseOpsJson(String json) {
        Map<UUID, Integer> out = new java.util.HashMap<>();
        try {
            com.google.gson.JsonElement root = com.google.gson.JsonParser.parseString(json);
            if (!root.isJsonArray()) return out;
            for (com.google.gson.JsonElement elem : root.getAsJsonArray()) {
                if (!elem.isJsonObject()) continue;
                com.google.gson.JsonObject obj = elem.getAsJsonObject();
                if (!obj.has("uuid") || !obj.has("level")) continue;
                try {
                    out.put(UUID.fromString(obj.get("uuid").getAsString()), obj.get("level").getAsInt());
                } catch (IllegalArgumentException ignored) {}
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /** 운영진 명령(/staff ...) 사용 가능 여부 — MODERATOR 이상 또는 스태프/뮤트 권한. */
    public boolean canModerate(CommandSender sender) {
        if (!(sender instanceof Player player)) return true;
        return player.isOp()
                || player.hasPermission("meteus.admin")
                || player.hasPermission("meteus.staff")
                || player.hasPermission("meteus.staff.mute")
                || rankOf(player).isAtLeast(Rank.MODERATOR);
    }

    /** 계층 검사 면제(콘솔/OWNER 권한/랭크가 붙이지 않은 서버 4단계 OP). */
    public boolean bypassesHierarchy(CommandSender sender) {
        if (!(sender instanceof Player player)) return true;
        if (player.hasPermission("meteus.owner")) return true;
        Rank rank = rankOf(player);
        if (rank.isOwner()) return true;
        // 랭크가 부여한 자동 OP가 아닌 실제 서버 4단계 OP만 계층 검사를 면제한다.
        return !opGranted.contains(player.getUniqueId()) && operatorLevel(player) >= 4;
    }

    // ------------------------------------------------------------------ 로드/해제

    /**
     * 접속 시 랭크를 읽는다. {@code AsyncPlayerPreLoginEvent}(비동기 스레드) 또는
     * 플러그인 기동 시 온라인 목록에서 호출한다.
     */
    public void load(UUID uuid) {
        if (uuid == null) return;
        final long ticket;
        synchronized (publishLock) {
            ticket = loadEpoch.merge(uuid, 1L, Long::sum);
        }
        try {
            RankRepository.Entry entry = repository.load(uuid);
            Runnable hook = beforeCachePublish;
            if (hook != null) hook.run();
            synchronized (publishLock) {
                Long current = loadEpoch.get(uuid);
                if (current == null || current.longValue() != ticket) return;
                if (entry == null) {
                    ranks.remove(uuid);
                    opGranted.remove(uuid);
                    return;
                }
                ranks.put(uuid, entry.rank());
                if (entry.name() != null && !entry.name().isBlank()) names.put(uuid, entry.name());
                if (entry.opGranted()) opGranted.add(uuid);
                else opGranted.remove(uuid);
            }
            } catch (SQLException e) {
                log.warning("[랭크] 로드 실패(" + uuid + "): " + e.getMessage());
            }
        }

    public java.util.concurrent.CompletableFuture<Void> loadAsync(UUID uuid) {
        if (uuid == null || database == null) {
            load(uuid);
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }
        try {
            return java.util.concurrent.CompletableFuture.runAsync(() -> load(uuid), database.ioExecutor());
        } catch (java.util.concurrent.RejectedExecutionException e) {
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }
    }

    /**
     * 퇴장 시 권한 첨부만 떼어 낸다.
     * 랭크·이름·OP 플래그는 남긴다. 지우면 오프라인 대상의 계층 검사가 DEFAULT 로 통과하고,
     * 빠른 재접속의 로드보다 늦은 퇴장 정리가 방금 읽은 랭크를 지운다.
     */
    public void unload(UUID uuid) {
        if (uuid == null) return;
        PermissionAttachment attachment = attachments.remove(uuid);
        if (attachment == null) return;
        try {
            attachment.remove();
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ 지급

    /**
     * 랭크를 바꾸고 저장한다. 권한 검사는 호출자({@link RankCommand})가 끝낸 상태여야 한다.
     *
     * @return 변경 전 랭크
     */
    public Rank setRank(UUID target, String targetName, Rank rank, String actorName) {
        if (target == null) return Rank.DEFAULT;
        Rank newRank = rank == null ? Rank.DEFAULT : rank;
        Rank previous = rankOf(target);
        synchronized (publishLock) {
            // 이미 떠 있는 로드가 이 지급보다 먼저 읽은 행을 나중에 캐시에 못 쓰게 한다.
            loadEpoch.merge(target, 1L, Long::sum);
            String resolvedName = (targetName != null && !targetName.isBlank()) ? targetName : names.get(target);
            try {
                // 지급/회수 빈도가 낮아 동기 기록으로 충분하다. DB 저장 성공 후 캐시를 갱신해 불일치 방지.
                repository.save(new RankRepository.Entry(target, resolvedName, newRank,
                        opGranted.contains(target), System.currentTimeMillis(), actorName));
            } catch (SQLException e) {
                log.warning("[랭크] 저장 실패(" + target + "): " + e.getMessage());
                return previous;
            }
            if (resolvedName != null && !resolvedName.isBlank()) names.put(target, resolvedName);
            if (newRank == Rank.DEFAULT) {
                ranks.remove(target);
            } else {
                ranks.put(target, newRank);
            }
            // 저장 전에 시작된 로드가 옛 행을 읽었다면 그 결과도 버린다.
            loadEpoch.merge(target, 1L, Long::sum);
        }
        if (plugin != null) {
            Player online = Bukkit.getPlayer(target);
            if (online != null) {
                runOnMain(() -> refresh(online));
            }
        }
        return previous;
    }

    /** 닉네임 변경 등으로 캐시/DB의 마지막 유저명이 바뀐 경우 동기화한다. */
    public void syncKnownName(Player player) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        String currentName = player.getName();
        String prevName = names.put(id, currentName);
        if (database != null && ranks.containsKey(id) && !currentName.equals(prevName)) {
            database.runAsync(() -> {
                try {
                    repository.updateNameIfPresent(id, currentName);
                } catch (SQLException e) {
                    log.warning("[랭크] 이름 갱신 실패(" + id + "): " + e.getMessage());
                }
            });
        }
    }

    // ------------------------------------------------------------------ 반영

    public void refreshAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            runOnMain(() -> refresh(player));
        }
    }

    /** 랭크 권한·네임태그·탭·사이드바를 현재 랭크에 맞춘다(메인 스레드). */
    public void refresh(Player player) {
        if (player == null || !player.isOnline()) return;
        syncKnownName(player);
        Rank rank = rankOf(player);
        applyPermissions(player, rank);
        applyOp(player, rank);
        NamedTextColor nameColor = rank.isDefault() ? NamedTextColor.GRAY : NamedTextColor.WHITE;
        try {
            player.displayName(Component.text(player.getName(), nameColor));
        } catch (Throwable ignored) {}
        DisplayService d = displays;
        if (d != null) {
            try {
                d.refreshRank(player);
            } catch (Throwable ignored) {}
        }
    }

    /** 랭크 권한 노드 재구성. 이전 첨부는 반드시 제거해 권한이 누적되지 않게 한다. */
    private void applyPermissions(Player player, Rank rank) {
        if (plugin == null) return;
        UUID id = player.getUniqueId();
        PermissionAttachment previous = attachments.remove(id);
        if (previous != null) {
            try {
                player.removeAttachment(previous);
            } catch (Throwable ignored) {}
        }
        try {
            PermissionAttachment attachment = player.addAttachment(plugin);
            for (Rank r : Rank.values()) {
                if (!rank.isAtLeast(r)) continue;
                attachment.setPermission("meteus.rank." + r.name().toLowerCase(Locale.ROOT), true);
            }
            if (rank.isStaff()) {
                attachment.setPermission("meteus.staff", true);
                attachment.setPermission("meteus.staff.mute", true);
            }
            if (rank.isAtLeastAdmin()) attachment.setPermission("meteus.admin", true);
            if (rank.isOwner()) attachment.setPermission("meteus.owner", true);
            attachments.put(id, attachment);
        } catch (Throwable t) {
            log.warning("[랭크] 권한 적용 실패(" + player.getName() + "): " + t.getMessage());
        }
    }

    /**
     * ADMIN/OWNER 에게 OP(권한 레벨 4)를 부여하고, 그 아래로 내려가거나 설정이 꺼지면 "우리가 준 OP" 만 회수한다.
     */
    private void applyOp(Player player, Rank rank) {
        UUID id = player.getUniqueId();
        if (config.grantVanillaOp() && rank.isAtLeastAdmin()) {
            // 이미 OP 였다면(서버에 직접 등록한 운영자) 우리가 준 것이 아니므로 손대지 않는다.
            if (!player.isOp()) {
                try {
                    player.setOp(true);
                } catch (Throwable ignored) {
                    return;
                }
                if (opGranted.add(id)) {
                    persistOpFlag(id, player.getName(), true);
                }
            }
        } else if (opGranted.remove(id)) {
            try {
                if (player.isOp()) player.setOp(false);
            } catch (Throwable ignored) {}
            persistOpFlag(id, player.getName(), false);
        }
    }

    private void persistOpFlag(UUID uuid, String name, boolean granted) {
        if (database == null) return;
        final String actor = "system(rank)";
        final String targetName = name;
        database.runAsync(() -> {
            try {
                repository.saveOpGranted(uuid, targetName, granted, actor);
            } catch (SQLException e) {
                log.warning("[랭크] OP 플래그 저장 실패(" + uuid + "): " + e.getMessage());
            }
        });
    }

    private void runOnMain(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else if (plugin != null) {
            try {
                Bukkit.getScheduler().runTask(plugin, task);
            } catch (Throwable ignored) {
                // 스케줄러가 이미 종료된 경우(디스에이블 중)는 조용히 무시한다.
            }
        }
    }

    public void shutdown() {
        // 순회 중 remove 로 ConcurrentModificationException 이 나지 않도록 키 복사본을 쓴다.
        for (UUID id : new java.util.ArrayList<>(attachments.keySet())) {
            Player player = Bukkit.getPlayer(id);
            PermissionAttachment attachment = attachments.remove(id);
            if (player == null || attachment == null) continue;
            try {
                player.removeAttachment(attachment);
            } catch (Throwable ignored) {}
        }
        ranks.clear();
        names.clear();
    }
}
