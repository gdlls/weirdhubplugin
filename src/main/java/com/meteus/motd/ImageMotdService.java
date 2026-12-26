package com.meteus.motd;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.java.JavaPlugin;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * ImageMOTD Service (Minecraft 1.21.9 - 26.3 client support).
 * Renders a 264x16 PNG banner in the Minecraft multiplayer server-list MOTD slot
 * using 66 (33x2) 8x8 PlayerHead object text components.
 */
public class ImageMotdService {

    private static final int COLUMNS = 33;
    private static final int ROWS = 2;
    private static final int TOTAL_HEADS = COLUMNS * ROWS; // 66
    private static final int TILE_SIZE = 8;
    private static final int SKIN_SIZE = 64;
    private static final String QUEUE_URL = "https://api.mineskin.org/v2/queue";
    private static final String USER_AGENT = "ImageMOTD-Meteus/1.0";

    /** 배너 생성마다 새 클라이언트(스레드/커넥션 풀)를 만들지 않도록 공유한다. */
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private final JavaPlugin plugin;
    private volatile boolean enabled;
    private String sourceFileName;
    private String generatedFileName;
    private volatile int minProtocol;
    private volatile int maxProtocol;
    private volatile String mineskinApiKey;
    private volatile String fallbackMotdRaw;

    private volatile Component cachedImageMotd;
    private volatile Component cachedFallbackMotd;
    private final List<String> loadedTextures = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** 생성 중 플래그. check-then-act 로 두면 동시에 들어온 요청 2개가 모두 통과해
     *  업로드가 2배(레이트리밋 위반)로 나가고 같은 JSON 을 두 스레드가 덮어쓴다. */
    private final java.util.concurrent.atomic.AtomicBoolean generating = new java.util.concurrent.atomic.AtomicBoolean();

    public ImageMotdService(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public synchronized void reload() {
        try {
            plugin.reloadConfig();
        } catch (Throwable ignored) {}
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("image-motd");
        if (sec != null) {
            this.enabled = sec.getBoolean("enabled", true);
            this.sourceFileName = sec.getString("source-file", "264x16.png");
            this.generatedFileName = sec.getString("generated-file", "motd-textures.json");
            this.minProtocol = sec.getInt("min-protocol", 773);
            this.maxProtocol = sec.getInt("max-protocol", 777);
            this.mineskinApiKey = sec.getString("mineskin-api-key", "");
            this.fallbackMotdRaw = sec.getString("fallback-motd", plugin.getConfig().getString("server.motd", ""));
        } else {
            this.enabled = true;
            this.sourceFileName = "264x16.png";
            this.generatedFileName = "motd-textures.json";
            this.minProtocol = 773;
            this.maxProtocol = 777;
            this.mineskinApiKey = "";
            this.fallbackMotdRaw = plugin.getConfig().getString("server.motd", "");
        }

        // 서버 목록 MOTD 는 config.yml 에서 사용자가 직접 고치는 값이다. Text.mini 는 파싱 실패 시
        // 예외를 던지므로(= onEnable 중이면 플러그인이 통째로 비활성화) & 색 코드를 먼저 바꾸고
        // 레거시/MiniMessage 를 판별한다.
        this.cachedFallbackMotd = fallbackMotd(fallbackMotdRaw);

        loadTexturesAndBuildMotd();
    }

    private void loadTexturesAndBuildMotd() {
        loadedTextures.clear();
        cachedImageMotd = null;

        if (!enabled) {
            return;
        }

        File genFile = new File(plugin.getDataFolder(), generatedFileName);
        File txtFile = new File(plugin.getDataFolder(), "motd_tiles.txt");

        List<String> textures = new ArrayList<>();

        if (genFile.exists()) {
            try {
                String jsonStr = Files.readString(genFile.toPath(), StandardCharsets.UTF_8);
                JsonElement elem = JsonParser.parseString(jsonStr);
                if (elem.isJsonObject()) {
                    JsonObject obj = elem.getAsJsonObject();
                    if (obj.has("textures") && obj.get("textures").isJsonArray()) {
                        for (JsonElement t : obj.getAsJsonArray("textures")) {
                            if (t != null && t.isJsonPrimitive()) {
                                String s = t.getAsString().trim();
                                if (!s.isEmpty()) textures.add(s);
                            }
                        }
                    }
                } else if (elem.isJsonArray()) {
                    for (JsonElement t : elem.getAsJsonArray()) {
                        if (t != null && t.isJsonPrimitive()) {
                            String s = t.getAsString().trim();
                            if (!s.isEmpty()) textures.add(s);
                        }
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("[ImageMOTD] Failed to parse " + genFile.getName() + ": " + e.getMessage());
            }
        } else if (txtFile.exists()) {
            try {
                List<String> lines = Files.readAllLines(txtFile.toPath(), StandardCharsets.UTF_8);
                for (String line : lines) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                        textures.add(trimmed);
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("[ImageMOTD] Failed to read motd_tiles.txt: " + e.getMessage());
            }
        }

        if (textures.size() >= TOTAL_HEADS) {
            this.loadedTextures.addAll(textures);
            this.cachedImageMotd = buildHeadMotd(textures);
            plugin.getLogger().info("[ImageMOTD] Loaded full image banner with " + textures.size() + " tiles.");
        } else if (!textures.isEmpty()) {
            plugin.getLogger().warning("[ImageMOTD] Only " + textures.size() + "/" + TOTAL_HEADS + " tiles found. Fallback MOTD will be used until generation completes.");
        } else {
            plugin.getLogger().info("[ImageMOTD] No generated textures file found yet. Use /imagemotd generate or python tool to generate skin tiles.");
        }
    }

    private Component buildHeadMotd(List<String> textures) {
        Component motd = Component.empty();

        int headIndex = 0;
        for (int row = 0; row < ROWS; row++) {
            if (row > 0) {
                motd = motd.appendNewline();
            }
            for (int col = 0; col < COLUMNS; col++) {
                String raw = textures.get(headIndex);
                String base64Value = toUnsignedTextureValue(raw);

                Component head = Component.object(
                        ObjectContents.playerHead()
                                .profileProperty(PlayerHeadObjectContents.property("textures", base64Value))
                                .hat(true)
                                .build()
                );

                motd = motd.append(head);
                headIndex++;
            }
        }

        return motd.color(NamedTextColor.WHITE)
                .shadowColor(ShadowColor.shadowColor(0xFFFFFFFF));
    }

    private static String toUnsignedTextureValue(String textureSource) {
        if (textureSource.startsWith("http://") || textureSource.startsWith("https://")) {
            JsonObject skin = new JsonObject();
            skin.addProperty("url", textureSource);
            JsonObject textures = new JsonObject();
            textures.add("SKIN", skin);
            JsonObject root = new JsonObject();
            root.add("textures", textures);
            return Base64.getEncoder().encodeToString(root.toString().getBytes(StandardCharsets.UTF_8));
        }
        return textureSource;
    }

    /** 설정 MOTD. 비어 있으면 기본 문구이고, {@code &} 색 코드는 글자로 남지 않는다. */
    public static Component fallbackMotd(String raw) {
        if (raw == null || raw.isEmpty()) return Component.text("METEUS PVP NETWORK");
        return Text.colored(raw);
    }

    public Component getMotd(int clientProtocol) {
        if (!enabled || cachedImageMotd == null) {
            return cachedFallbackMotd;
        }

        // 773 (1.21.9/10) .. 777 (26.3). 0 이하이거나 범위 밖이면 글자 MOTD.
        if (!sendImageMotd(clientProtocol, minProtocol, maxProtocol)) {
            return cachedFallbackMotd;
        }

        return cachedImageMotd;
    }

    /** 양수이고 범위 안일 때만 머리 컴포넌트 MOTD 를 보낸다. */
    public static boolean sendImageMotd(int clientProtocol, int minProtocol, int maxProtocol) {
        return clientProtocol > 0 && clientProtocol >= minProtocol && clientProtocol <= maxProtocol;
    }

    /** Via 가 읽어 준 실제 클라 프로토콜이 있으면 그 값을 쓴다. */
    public static int protocolForMotd(int reported, Integer viaClientProtocol) {
        if (viaClientProtocol != null && viaClientProtocol > 0) return viaClientProtocol;
        return reported;
    }

    public boolean isImageMotdReady() {
        return cachedImageMotd != null;
    }

    public int getMinProtocol() {
        return minProtocol;
    }

    public int getMaxProtocol() {
        return maxProtocol;
    }

    public int getLoadedTileCount() {
        return loadedTextures.size();
    }

    public boolean isGenerating() {
        return generating.get();
    }

    /**
     * 진행 상황/결과 메시지를 안전하게 보낸다. MineSkin 업로드는 워커 스레드에서 도는데
     * CommandSender#sendMessage 는 메인 스레드 전용이므로 반드시 메인 스레드로 넘긴다.
     */
    private void sendFeedback(CommandSender target, String miniMessage) {
        if (target == null || miniMessage == null) return;
        Component msg;
        try {
            msg = Text.mini(miniMessage);
        } catch (Throwable t) {
            // 오류 메시지에는 외부 응답 본문이 섞일 수 있어 MiniMessage 파싱이 실패할 수 있다.
            // 그때 메시지 자체가 사라지면 원인 파악이 불가능하므로 원문을 그대로 보낸다.
            msg = Component.text(miniMessage);
        }
        final Component out = msg;
        if (Bukkit.isPrimaryThread()) {
            if (!(target instanceof org.bukkit.entity.Player p) || p.isOnline()) {
                target.sendMessage(out);
            }
            return;
        }
        try {
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!(target instanceof org.bukkit.entity.Player p) || p.isOnline()) {
                    target.sendMessage(out);
                }
            });
        } catch (Throwable ignored) {
            // 플러그인 비활성 등으로 스케줄할 수 없는 종료 시점 — 메시지는 조용히 버린다.
        }
    }

    public CompletableFuture<Boolean> startGeneration(String apiKey, CommandSender feedback) {
        if (!generating.compareAndSet(false, true)) {
            sendFeedback(feedback, "<red>[ImageMOTD] 이미 배너 생성이 진행 중입니다!</red>");
            return CompletableFuture.completedFuture(false);
        }

        final String keyToUse = (apiKey != null && !apiKey.isBlank()) ? apiKey.trim() : this.mineskinApiKey;
        if (keyToUse == null || keyToUse.isBlank()) {
            generating.set(false);
            sendFeedback(feedback, "<red>[ImageMOTD] MineSkin API 키가 없습니다!</red> <gray>https://account.mineskin.org 에서 무료 가입 후 키를 입력해주세요: /imagemotd generate <key></gray>");
            return CompletableFuture.completedFuture(false);
        }

        sendFeedback(feedback, "<yellow>[ImageMOTD] 264x16 배너 타일 66개 생성을 시작합니다... (MineSkin API 연결)</yellow>");

        return CompletableFuture.supplyAsync(() -> {
            try {
                File sourceFile = new File(plugin.getDataFolder(), sourceFileName);
                if (!sourceFile.exists()) {
                    sourceFile = new File(plugin.getDataFolder(), "264x16.png");
                }
                if (!sourceFile.exists()) {
                    throw new IOException("배너 이미지 파일(" + sourceFileName + ")을 찾을 수 없습니다.");
                }

                BufferedImage banner = ImageIO.read(sourceFile);
                if (banner == null) {
                    throw new IOException("배너 이미지를 읽을 수 없습니다(손상되었거나 지원하지 않는 형식): " + sourceFile.getName());
                }
                if (banner.getWidth() != 264 || banner.getHeight() != 16) {
                    BufferedImage resized = new BufferedImage(264, 16, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g = resized.createGraphics();
                    g.drawImage(banner, 0, 0, 264, 16, null);
                    g.dispose();
                    banner = resized;
                }

                File skinsDir = new File(plugin.getDataFolder(), "skins");
                if (!skinsDir.isDirectory() && !skinsDir.mkdirs()) {
                    throw new IOException("스킨 타일 저장 폴더를 생성할 수 없습니다: " + skinsDir.getAbsolutePath());
                }

                List<File> skinFiles = new ArrayList<>();
                int tileId = 0;
                for (int row = 0; row < ROWS; row++) {
                    for (int col = 0; col < COLUMNS; col++) {
                        BufferedImage tile = banner.getSubimage(col * TILE_SIZE, row * TILE_SIZE, TILE_SIZE, TILE_SIZE);
                        BufferedImage skin = new BufferedImage(SKIN_SIZE, SKIN_SIZE, BufferedImage.TYPE_INT_ARGB);
                        Graphics2D sg = skin.createGraphics();
                        sg.drawImage(tile, 8, 8, null);
                        sg.dispose();

                        File sf = new File(skinsDir, String.format("skin_%02d.png", tileId));
                        ImageIO.write(skin, "PNG", sf);
                        skinFiles.add(sf);
                        tileId++;
                    }
                }

                HttpClient client = HTTP_CLIENT;

                List<String> textureUrls = new ArrayList<>();
                for (int i = 0; i < skinFiles.size(); i++) {
                    File sf = skinFiles.get(i);
                    if (feedback != null && (i == 0 || (i + 1) % 10 == 0 || i == skinFiles.size() - 1)) {
                        sendFeedback(feedback, "<gray>[ImageMOTD] 타일 업로드 중... (" + (i + 1) + "/66)</gray>");
                    }

                    String url = uploadTileToMineSkin(client, sf, keyToUse);
                    if (url == null) {
                        throw new RuntimeException("타일 #" + (i + 1) + " 업로드 실패");
                    }
                    textureUrls.add(url);
                    Thread.sleep(2500); // Rate limiter delay
                }

                // Save JSON
                JsonObject root = new JsonObject();
                root.addProperty("image", sourceFileName);
                root.addProperty("columns", COLUMNS);
                root.addProperty("rows", ROWS);
                JsonArray arr = new JsonArray();
                for (String u : textureUrls) {
                    arr.add(u);
                }
                root.add("textures", arr);

                File outFile = new File(plugin.getDataFolder(), generatedFileName);
                Files.writeString(outFile.toPath(), root.toString(), StandardCharsets.UTF_8);

                // Re-build (설정 접근/캐시 갱신은 메인 스레드에서)
                if (plugin.isEnabled()) {
                    Bukkit.getScheduler().runTask(plugin, this::reload);
                }

                if (feedback != null) {
                    sendFeedback(feedback, "<green>[ImageMOTD] ✔ 배너 생성이 성공적으로 완료되었습니다! (66개 타일 적용 완료)</green>");
                }
                return true;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                plugin.getLogger().log(Level.WARNING, "[ImageMOTD] Banner generation interrupted", ex);
                if (feedback != null) {
                    sendFeedback(feedback, "<red>[ImageMOTD] 배너 생성이 중단되었습니다.</red>");
                }
                return false;
            } catch (Exception ex) {
                plugin.getLogger().log(Level.SEVERE, "[ImageMOTD] Banner generation failed", ex);
                if (feedback != null) {
                    sendFeedback(feedback, "<red>[ImageMOTD] 생성 중 오류가 발생했습니다: " + ex.getMessage() + "</red>");
                }
                return false;
            } finally {
                generating.set(false);
            }
        });
    }

    private String uploadTileToMineSkin(HttpClient client, File file, String apiKey) throws Exception {
        byte[] fileBytes = Files.readAllBytes(file.toPath());
        String boundary = "----MeteusBoundary" + System.currentTimeMillis();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        baos.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        baos.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + file.getName() + "\"\r\n").getBytes(StandardCharsets.UTF_8));
        baos.write("Content-Type: image/png\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        baos.write(fileBytes);
        baos.write("\r\n".getBytes(StandardCharsets.UTF_8));
        baos.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        baos.write("Content-Disposition: form-data; name=\"visibility\"\r\n\r\npublic\r\n".getBytes(StandardCharsets.UTF_8));
        baos.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));


        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(QUEUE_URL))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", USER_AGENT)
                .header("MineSkin-User-Agent", USER_AGENT)
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(baos.toByteArray()))
                .build();

        HttpResponse<String> response = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 429) break;
            long waitMs = retryAfterMillis(response, 5000L);
            Thread.sleep(waitMs);
        }
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            throw new IOException("MineSkin API Error HTTP " + status + ": " + response.body());
        }

        JsonElement rootEl = JsonParser.parseString(response.body());
        if (!rootEl.isJsonObject()) {
            throw new IOException("MineSkin API returned non-JSON object: " + response.body());
        }
        JsonObject json = rootEl.getAsJsonObject();
        String url = extractSkinUrl(json);
        if (url != null) return url;

        if (json.has("job") && json.get("job").isJsonObject()) {
            JsonObject jobObj = json.getAsJsonObject("job");
            if (!jobObj.has("id") || !jobObj.get("id").isJsonPrimitive()) {
                throw new IOException("MineSkin job missing id: " + response.body());
            }
            String jobId = jobObj.get("id").getAsString();
            for (int i = 0; i < 40; i++) {
                Thread.sleep(2000);
                HttpRequest pollReq = HttpRequest.newBuilder()
                        .uri(URI.create(QUEUE_URL + "/" + jobId))
                        .timeout(Duration.ofSeconds(20))
                        .header("User-Agent", USER_AGENT)
                        .header("MineSkin-User-Agent", USER_AGENT)
                        .header("Authorization", "Bearer " + apiKey)
                        .GET()
                        .build();

                HttpResponse<String> pollResp = client.send(pollReq, HttpResponse.BodyHandlers.ofString());
                int pStatus = pollResp.statusCode();
                if (pStatus == 429) {
                    Thread.sleep(retryAfterMillis(pollResp, 3000L));
                    continue;
                }
                if (pStatus >= 200 && pStatus < 300) {
                    JsonElement pollEl = JsonParser.parseString(pollResp.body());
                    if (pollEl.isJsonObject()) {
                        JsonObject pollJson = pollEl.getAsJsonObject();
                        String polledUrl = extractSkinUrl(pollJson);
                        if (polledUrl != null) return polledUrl;
                        if (isJobFailed(pollJson)) {
                            throw new IOException("MineSkin job failed (" + jobId + "): " + pollResp.body());
                        }
                    }
                } else if (pStatus >= 400 && pStatus != 404) {
                    throw new IOException("MineSkin job poll HTTP " + pStatus + ": " + pollResp.body());
                }
            }
        }

        return null;
    }

    private static long retryAfterMillis(HttpResponse<?> response, long defaultMs) {
        try {
            String raw = response.headers().firstValue("Retry-After").orElse(null);
            if (raw != null && !raw.isBlank()) {
                double secs = Double.parseDouble(raw.trim());
                if (Double.isFinite(secs) && secs > 0) {
                    return Math.min(30_000L, (long) (secs * 1000L));
                }
            }
        } catch (Throwable ignored) {}
        return defaultMs;
    }

    private static boolean isJobFailed(JsonObject pollJson) {
        if (pollJson.has("job") && pollJson.get("job").isJsonObject()) {
            JsonObject job = pollJson.getAsJsonObject("job");
            if (job.has("status") && job.get("status").isJsonPrimitive()) {
                String st = job.get("status").getAsString().toLowerCase(java.util.Locale.ROOT);
                if (st.equals("failed") || st.equals("error")) return true;
            }
        }
        if (pollJson.has("errors") && pollJson.get("errors").isJsonArray()
                && !pollJson.getAsJsonArray("errors").isEmpty()) {
            return true;
        }
        return false;
    }

    private static String extractSkinUrl(JsonObject obj) {
        if (obj == null) return null;
        if (obj.has("skin") && obj.get("skin").isJsonObject()) {
            JsonObject s = obj.getAsJsonObject("skin");
            if (s.has("texture") && s.get("texture").isJsonObject()) {
                JsonObject t = s.getAsJsonObject("texture");
                if (t.has("url") && t.get("url").isJsonObject()) {
                    JsonObject u = t.getAsJsonObject("url");
                    if (u.has("skin")) return u.get("skin").getAsString();
                } else if (t.has("url") && t.get("url").isJsonPrimitive()) {
                    return t.get("url").getAsString();
                }
            }
        }
        return null;
    }
}
