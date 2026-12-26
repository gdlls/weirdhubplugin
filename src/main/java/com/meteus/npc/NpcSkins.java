package com.meteus.npc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import com.destroystokyo.paper.profile.ProfileProperty;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 로비 NPC 스킨 해석기: <b>닉네임 → textures(base64) + 서명</b>.
 *
 * <p>예전에는 {@link NpcType} 안에 base64 가 하드코딩되어 있어서 스킨을 바꾸려면
 * 자바 코드를 고치고 다시 빌드해야 했다. 게다가 Citizens 연동과 스킨헤드 폴백이
 * 같은 데이터를 서로 다른 방식으로 쓰고 있어서, 한쪽이 실패하면 아무 로그 없이
 * NPC 가 기본 스티브 스킨으로 남았다.</p>
 *
 * <p>지금은 {@code config.yml} 의 {@code npc.skins.<타입>: "닉네임"} 만 고치면 된다.</p>
 * <ul>
 *   <li>설정된 닉네임이 내장 스킨과 같으면 <b>네트워크 조회 없이</b> 내장 데이터를 즉시 사용</li>
 *   <li>다른 닉네임이면 디스크 캐시({@code npc-skins.yml})를 먼저 쓰고, 만료됐으면
 *       Mojang API 를 <b>비동기</b>로 조회해서 도착하는 즉시 NPC 외형을 갱신</li>
 *   <li>조회에 실패해도 서버는 그대로 뜬다(내장 스킨 또는 기본 머리 사용)</li>
 * </ul>
 */
public final class NpcSkins {

    /** 스킨 1개. textures 는 "textures" 속성의 base64 값 그대로다. */
    public record Skin(String name, UUID profileId, String textures, String signature) {

        public boolean hasTexture() {
            return textures != null && !textures.isEmpty();
        }

        /** 스킨 소유자 닉네임(모르면 null). */
        public String ownerName() {
            return name == null || name.isBlank() ? null : name;
        }

        /** Citizens setSkinPersistent 는 서명이 null 이면 안 되므로 빈 문자열로 정규화. */
        public String signatureOrEmpty() {
            return signature == null ? "" : signature;
        }
    }

    /** 스킨이 어디서 왔는지 (진단용). */
    public enum Origin {
        BUILTIN("내장"),
        CACHE("캐시"),
        FETCHING("조회 중"),
        PER_VIEWER("본인 스킨"),
        MISSING("없음");

        private final String label;

        Origin(String label) { this.label = label; }

        public String label() { return label; }
    }

    private static final String USER_URL = "https://api.mojang.com/users/profiles/minecraft/";
    private static final String PROFILE_URL = "https://sessionserver.mojang.com/session/minecraft/profile/";
    private static final int CONNECT_TIMEOUT_SECONDS = 6;
    private static final int REQUEST_TIMEOUT_SECONDS = 10;
    private static final long DEFAULT_CACHE_HOURS = 168L;
    /** 조회 실패한 닉네임은 이 시간 동안 다시 조회하지 않는다 (오프라인 모드 닉네임 폭주 방지). */
    private static final long FAIL_RETRY_MS = 30L * 60L * 1000L;

    private static final Pattern JSON_NAME = Pattern.compile("\"profileName\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern JSON_ID = Pattern.compile("\"profileId\"\\s*:\\s*\"([^\"]+)\"");

    /** HttpClient 는 스레드 안전 + 재사용 가능. ImageMotdService 와 같은 방식으로 공유한다. */
    private static final HttpClient HTTP = createHttpClient();

    private static HttpClient createHttpClient() {
        try {
            return HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
        } catch (Throwable ignored) {
            // HTTP 를 못 쓰는 환경이어도 내장 스킨/캐시로 정상 동작해야 한다.
            return null;
        }
    }

    private final Plugin plugin;
    private final File cacheFile;
    private final Object lock = new Object();

    private final Map<NpcType, Skin> byType = new EnumMap<>(NpcType.class);
    private final Map<NpcType, Origin> originByType = new EnumMap<>(NpcType.class);
    private final Map<NpcType, String> requestedByType = new EnumMap<>(NpcType.class);
    private final Map<NpcType, Skin> builtinByType = new EnumMap<>(NpcType.class);
    /** lowercase nickname → 캐시된 스킨. */
    private final Map<String, Skin> cache = new ConcurrentHashMap<>();
    private final Map<String, Long> cacheFetchedAt = new ConcurrentHashMap<>();
    private final Set<String> fetching = ConcurrentHashMap.newKeySet();
    private final Set<String> failedOnce = ConcurrentHashMap.newKeySet();
    /** lowercase nickname → 마지막 조회 실패 시각. 같은 닉네임을 매 초 다시 조회하지 않게 한다. */
    private final Map<String, Long> failedAt = new ConcurrentHashMap<>();
    /** 보는 사람 스킨(전적 NPC) 때문에 조회를 건 닉네임. 도착하면 외형을 다시 그려야 한다. */
    private final Set<String> viewerRequests = ConcurrentHashMap.newKeySet();
    /** 플레이어 UUID → 확정된 스킨. 1초마다 base64 를 다시 디코드하지 않게 한다. */
    private final Map<UUID, Skin> playerSkins = new ConcurrentHashMap<>();

    private final ExecutorService io = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "meteus-npc-skins");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Runnable changeListener;
    private long cacheHours = DEFAULT_CACHE_HOURS;

    public NpcSkins(Plugin plugin) {
        this.plugin = plugin;
        this.cacheFile = new File(plugin.getDataFolder(), "npc-skins.yml");
    }

    /**
     * 설정/캐시를 읽고 필요한 스킨 조회를 백그라운드로 던진다.
     * 조회 결과가 도착하면 {@code onChange} 가 <b>메인 스레드</b>에서 한 번 호출된다.
     */
    public void init(Runnable onChange) {
        this.changeListener = onChange;
        reload();
    }

    /** config.yml 을 다시 읽어 스킨 매핑을 재계산한다(명령어/리로드에서 사용). */
    public void reload() {
        try {
            plugin.reloadConfig();
        } catch (Throwable ignored) {}
        cacheHours = Math.max(0L, plugin.getConfig().getLong("npc.skin-cache-hours", DEFAULT_CACHE_HOURS));
        loadCacheFile();
        playerSkins.clear();
        failedAt.clear();
        failedOnce.clear();
        synchronized (lock) {
            requestedByType.clear();
            for (NpcType type : NpcType.values()) {
                requestedByType.put(type, configuredName(type));
            }
        }
        for (NpcType type : NpcType.values()) {
            resolveType(type);
        }
    }

    public void close() {
        io.shutdownNow();
    }

    /** 현재 이 타입에 쓸 스킨. 없으면 null (→ 기본 머리). */
    public Skin skinFor(NpcType type) {
        if (type == null) return null;
        synchronized (lock) {
            return byType.get(type);
        }
    }

    public Origin originFor(NpcType type) {
        synchronized (lock) {
            return originByType.getOrDefault(type, Origin.MISSING);
        }
    }

    /** config.yml 에 설정된(또는 내장) 닉네임. 비어 있으면 "". */
    public String requestedName(NpcType type) {
        if (type == null) return "";
        synchronized (lock) {
            String name = requestedByType.get(type);
            return name == null ? "" : name;
        }
    }

    // ---------- 해석 ----------

    private String configuredName(NpcType type) {
        String key = "npc.skins." + type.name();
        String fallback = type.skinProfileName();
        String value;
        try {
            value = plugin.getConfig().getString(key, fallback);
        } catch (Throwable ignored) {
            value = fallback;
        }
        if (value == null) value = fallback;
        return value == null ? "" : value.trim();
    }

    private void resolveType(NpcType type) {
        if (type.perViewerSkin()) {
            // 전적 NPC: 고정 닉네임 대신 "보는 사람 자기 스킨"을 쓴다 (HubNpc 가 인원별로 그림).
            put(type, null, Origin.PER_VIEWER);
            return;
        }
        String name = requestedName(type);
        Skin builtin = builtinSkin(type);

        if (name.isEmpty()) {
            put(type, null, builtin != null ? Origin.BUILTIN : Origin.MISSING);
            if (builtin == null) {
                warnOnce(type.name(),
                        "[NPC] " + type.name() + " NPC 스킨이 비어 있습니다. "
                                + "config.yml 의 npc.skins." + type.name() + " 에 마인크래프트 닉네임을 넣으면 그 스킨이 적용됩니다.");
            }
            return;
        }

        Skin cached = cachedSkin(name);
        if (cached != null) {
            put(type, cached, Origin.CACHE);
            return;
        }
        if (builtin != null && name.equalsIgnoreCase(builtin.ownerName())) {
            // 내장 데이터는 이미 검증된 실제 스킨이다 — 조회 없이 즉시 적용하고,
            // 캐시가 비어 있을 때만 백그라운드로 최신 스킨을 확인한다(실패해도 조용히 넘어감).
            put(type, builtin, Origin.BUILTIN);
            fetchAsync(name, true);
            return;
        }
        put(type, null, Origin.FETCHING);
        fetchAsync(name, false);
    }

    private void put(NpcType type, Skin skin, Origin origin) {
        synchronized (lock) {
            if (skin == null) {
                byType.remove(type);
            } else {
                byType.put(type, skin);
            }
            originByType.put(type, origin);
        }
    }

    private Skin builtinSkin(NpcType type) {
        synchronized (lock) {
            if (builtinByType.containsKey(type)) return builtinByType.get(type);
        }
        Skin parsed = parse(type.skinTextureBase64(), type.skinProfileName());
        synchronized (lock) {
            builtinByType.put(type, parsed);
            return parsed;
        }
    }

    /** 캐시가 신선하면 반환, 만료됐으면 null. */
    private Skin cachedSkin(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        Skin skin = cache.get(key);
        if (skin == null) return null;
        long fetchedAt = cacheFetchedAt.getOrDefault(key, 0L);
        if (cacheHours > 0 && System.currentTimeMillis() - fetchedAt > TimeUnit.HOURS.toMillis(cacheHours)) {
            return null;
        }
        return skin;
    }

    // ---------- 플레이어 스킨 (전적 NPC) ----------

    /**
     * 온라인 플레이어의 <b>현재 스킨</b>.
     *
     * <ol>
     *   <li>프로필에 textures 속성이 있으면(정품 모드) 그대로 사용 — 즉시, 네트워크 없음</li>
     *   <li>없으면(오프라인 모드 서버) 닉네임 캐시 → 없으면 비동기 조회 후 null</li>
     * </ol>
     *
     * <p>null 을 받은 호출자는 기본 머리로 일단 띄우고, 조회가 끝나면
     * {@code changeListener} 로 외형이 다시 그려진다.</p>
     */
    public Skin skinOfPlayer(Player player) {
        if (player == null) return null;
        Skin known = playerSkins.get(player.getUniqueId());
        if (known != null) return known;
        try {
            for (ProfileProperty property : player.getPlayerProfile().getProperties()) {
                if (property == null || !"textures".equals(property.getName())) continue;
                Skin parsed = parse(property.getValue(), player.getName());
                if (parsed == null || !parsed.hasTexture()) continue;
                String signature = property.getSignature();
                Skin resolved = (signature == null || signature.isEmpty())
                        ? parsed
                        : new Skin(parsed.ownerName(), parsed.profileId(), parsed.textures(), signature);
                playerSkins.put(player.getUniqueId(), resolved);
                return resolved;
            }
        } catch (Throwable ignored) {
            // 구버전 API/프로필 미완성 — 닉네임 조회로 폴백한다.
        }

        String name = player.getName();
        if (name == null || name.isBlank()) return null;
        Skin cached = cachedSkin(name);
        if (cached != null) {
            playerSkins.put(player.getUniqueId(), cached);
            return cached;
        }
        if (viewerRequests.size() > 2000) viewerRequests.clear();
        viewerRequests.add(name.toLowerCase(Locale.ROOT));
        fetchAsync(name, true);
        return null;
    }

    // ---------- Mojang 조회 ----------

    private void fetchAsync(String name, boolean quiet) {
        String key = name.toLowerCase(Locale.ROOT);
        // 전적 NPC 는 1초마다 "보는 사람 스킨"을 확인한다. 실패한 닉네임을 매번 다시 조회하면
        // 오프라인 모드 닉네임 수만큼 초당 요청이 나가므로 한동안 쉰다.
        Long failed = failedAt.get(key);
        if (failed != null && System.currentTimeMillis() - failed < FAIL_RETRY_MS) return;
        if (!fetching.add(key)) return;
        io.submit(() -> {
            try {
                Skin skin = fetch(name);
                if (skin == null || !skin.hasTexture()) {
                    failedAt.put(key, System.currentTimeMillis());
                    if (!quiet) {
                        warnOnce(key, "[NPC] 스킨 조회 실패: '" + name + "' — 내장 스킨/기본 머리로 표시합니다.");
                    }
                    return;
                }
                failedAt.remove(key);
                cache.put(key, skin);
                cacheFetchedAt.put(key, System.currentTimeMillis());
                saveCacheFile();
                applyFetched(key);
            } catch (Throwable t) {
                failedAt.put(key, System.currentTimeMillis());
                warnOnce(key, "[NPC] 스킨 조회 중 오류: '" + name + "' — " + t.getMessage());
            } finally {
                fetching.remove(key);
            }
        });
    }

    /** 조회가 끝난 닉네임을 쓰는 타입들을 갱신하고, 메인 스레드에서 외형 재적용을 알린다. */
    private void applyFetched(String lowerName) {
        boolean viewerChanged = viewerRequests.contains(lowerName);
        if (viewerChanged) playerSkins.clear();
        boolean typeChanged = false;
        synchronized (lock) {
            for (NpcType type : NpcType.values()) {
                String requested = requestedByType.get(type);
                if (requested == null || !requested.equalsIgnoreCase(lowerName)) continue;
                Skin fresh = cache.get(lowerName);
                if (fresh == null) continue;
                Skin current = byType.get(type);
                if (current != null && fresh.textures().equals(current.textures())) {
                    originByType.put(type, Origin.CACHE);
                    continue;
                }
                byType.put(type, fresh);
                originByType.put(type, Origin.CACHE);
                typeChanged = true;
            }
        }
        if (!typeChanged && !viewerChanged) return;
        Runnable listener = changeListener;
        if (listener == null || !plugin.isEnabled()) return;
        final boolean onlyViewers = !typeChanged;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (onlyViewers && viewerChangeListener != null) {
                viewerChangeListener.run();
            } else {
                listener.run();
            }
        });
    }

    private volatile Runnable viewerChangeListener;

    public void setViewerChangeListener(Runnable viewerChangeListener) {
        this.viewerChangeListener = viewerChangeListener;
    }

    private Skin fetch(String name) throws Exception {
        JsonObject user = getJson(USER_URL + URLEncoder.encode(name, StandardCharsets.UTF_8));
        if (user == null || !user.has("id")) return null;
        String id = user.get("id").getAsString();
        String displayName = user.has("name") ? user.get("name").getAsString() : name;

        JsonObject profile = getJson(PROFILE_URL + id + "?unsigned=false");
        if (profile == null || !profile.has("properties")) return null;
        JsonArray properties = profile.getAsJsonArray("properties");
        for (JsonElement element : properties) {
            if (!element.isJsonObject()) continue;
            JsonObject property = element.getAsJsonObject();
            if (!property.has("name") || !"textures".equals(property.get("name").getAsString())) continue;
            if (!property.has("value")) continue;
            String value = property.get("value").getAsString();
            if (!hasTexturesJson(value)) return null;
            String signature = property.has("signature") ? property.get("signature").getAsString() : "";
            return new Skin(displayName, parseUuid(id), value, signature);
        }
        return null;
    }

    private JsonObject getJson(String url) {
        if (HTTP == null) return null;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status == 204 || status == 404) return null;   // 없는 닉네임
            if (status != 200) {
                return null;
            }
            String body = response.body();
            if (body == null || body.isBlank()) return null;
            return JsonParser.parseString(body).getAsJsonObject();
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ---------- 디스크 캐시 ----------

    private void loadCacheFile() {
        if (!cacheFile.isFile()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(cacheFile);
        ConfigurationSection section = yaml.getConfigurationSection("skins");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(key);
            if (entry == null) continue;
            String textures = entry.getString("textures");
            if (textures == null || textures.isBlank()) continue;
            String lower = key.toLowerCase(Locale.ROOT);
            cache.put(lower, new Skin(entry.getString("name", key), parseUuid(entry.getString("id")),
                    textures, entry.getString("signature", "")));
            cacheFetchedAt.put(lower, entry.getLong("fetched", 0L));
        }
    }

    private void saveCacheFile() {
        YamlConfiguration yaml = new YamlConfiguration();
        ConfigurationSection section = yaml.createSection("skins");
        for (Map.Entry<String, Skin> entry : cache.entrySet()) {
            Skin skin = entry.getValue();
            if (skin == null || !skin.hasTexture()) continue;
            ConfigurationSection sec = section.createSection(entry.getKey());
            sec.set("name", skin.ownerName());
            sec.set("id", skin.profileId() != null ? undash(skin.profileId()) : null);
            sec.set("textures", skin.textures());
            sec.set("signature", skin.signatureOrEmpty());
            sec.set("fetched", cacheFetchedAt.getOrDefault(entry.getKey(), 0L));
        }
        try {
            File parent = cacheFile.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            yaml.save(cacheFile);
        } catch (IOException e) {
            plugin.getLogger().warning("[NPC] 스킨 캐시 저장 실패: " + e.getMessage());
        }
    }

    private void warnOnce(String key, String message) {
        if (failedOnce.add(key)) plugin.getLogger().warning(message);
    }

    // ---------- base64 파싱 유틸 (순수 함수) ----------

    /**
     * textures 속성 base64 → {@link Skin}.
     * 값이 비었거나 JSON 이 아니면 null. (스킨 데이터가 없는 NPC 는 "실패"가 아니라 "없음")
     */
    public static Skin parse(String base64, String fallbackName) {
        if (base64 == null || base64.isBlank()) return null;
        String trimmed = base64.trim();
        String json;
        try {
            json = new String(Base64.getDecoder().decode(trimmed), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (!json.contains("textures")) return null;
        String name = firstGroup(JSON_NAME, json);
        UUID id = parseUuid(firstGroup(JSON_ID, json));
        if (name == null || name.isBlank()) name = fallbackName;
        return new Skin(name, id, trimmed, "");
    }

    /** Citizens 에 넘기기 전에 "textures" 가 들어 있는 base64 인지 확인. */
    public static boolean hasTexturesJson(String base64) {
        Skin parsed = parse(base64, null);
        return parsed != null && parsed.hasTexture();
    }

    private static String firstGroup(Pattern pattern, String json) {
        Matcher matcher = pattern.matcher(json);
        return matcher.find() ? matcher.group(1) : null;
    }

    /** Mojang 은 UUID 를 대시 없이 준다. */
    static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim();
        if (value.length() == 32 && !value.contains("-")) {
            value = value.substring(0, 8) + "-" + value.substring(8, 12) + "-" + value.substring(12, 16)
                    + "-" + value.substring(16, 20) + "-" + value.substring(20);
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String undash(UUID uuid) {
        return uuid.toString().replace("-", "");
    }
}
