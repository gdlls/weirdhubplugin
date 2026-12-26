package com.meteus.uhc;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * UHC 맵(월드보더 + 시야 여유분)을 한 번만 끝까지 생성해 두는 백그라운드 작업.
 *
 * <p>기존 uhc_world 는 FULL 청크가 맵의 1/4 정도뿐이고 나머지는 생성 중간 단계(ProtoChunk)였다.
 * 그래서 UHC 에서 플레이어가 움직일 때마다 실시간 지형 생성이 일어났고, 청크 하나를 만들 때마다
 * 구조물 시작점(반경 8청크) 같은 생성 의존성 때문에 주변 수백 청크를 통째로 메모리에 올렸다.
 * 한 번 끝까지 생성해 두면 이후에는 디스크에서 FULL 청크만 읽으므로 그 링 메모리와 생성 CPU 가 사라진다.</p>
 *
 * <p>순서: (1) 비동기 스레드에서 리전 파일을 직접 읽어 FULL 이 아닌 청크만 추린다(서버에 로드하지 않음).
 * (2) 메인 스레드 펌프가 {@code getChunkAtAsync(gen=true)} 를 제한된 개수만 동시에 요청한다.
 * 틱 시간이나 올드 힙 사용량이 높으면 그 틱은 새 요청을 넣지 않는다.
 * (3) 끝나면 월드 폴더에 마커를 남겨 다음 부팅부터는 스캔도 하지 않는다.</p>
 */
public final class UHCPregenService {

    private static final String MARKER_FILE = ".meper_pregen";
    private static final int MARKER_VERSION = 1;

    private final Plugin plugin;
    private final World world;
    private final String mapSignature;
    private final int minChunkX;
    private final int maxChunkX;
    private final int minChunkZ;
    private final int maxChunkZ;
    private final int concurrency;

    private long[] pending = new long[0];
    private int cursor;
    private int inFlight;
    private int completed;
    private int failed;
    private int lastLoggedPercent = -1;
    private long startedAt;
    private int memoryBackoffTick;
    private BukkitTask pump;
    private volatile boolean stopped;

    public UHCPregenService(Plugin plugin, World world, String mapSignature, int minBlockX, int maxBlockX,
                            int minBlockZ, int maxBlockZ, int marginChunks, int concurrency) {
        this.plugin = plugin;
        this.world = world;
        this.mapSignature = mapSignature;
        this.minChunkX = (minBlockX >> 4) - marginChunks;
        this.maxChunkX = (maxBlockX >> 4) + marginChunks;
        this.minChunkZ = (minBlockZ >> 4) - marginChunks;
        this.maxChunkZ = (maxBlockZ >> 4) + marginChunks;
        this.concurrency = Math.max(1, concurrency);
    }

    private String signature() {
        return MARKER_VERSION + ":" + mapSignature + ":" + minChunkX + "," + maxChunkX + "," + minChunkZ + "," + maxChunkZ;
    }

    private File markerFile() {
        return new File(world.getWorldFolder(), MARKER_FILE);
    }

    public boolean isRunning() {
        return pump != null && !stopped;
    }

    public void start() {
        File marker = markerFile();
        if (marker.isFile()) {
            try {
                if (signature().equals(Files.readString(marker.toPath(), StandardCharsets.UTF_8).trim())) {
                    plugin.getLogger().info("[UHC] 맵 사전 생성 완료 상태 확인 (청크 범위 "
                            + (maxChunkX - minChunkX + 1) + "x" + (maxChunkZ - minChunkZ + 1) + ").");
                    return;
                }
            } catch (IOException ignored) {}
        }
        final File regionDir = new File(world.getWorldFolder(), "region");
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            final long[] todo;
            try {
                todo = scan(regionDir);
            } catch (Throwable t) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "[UHC] 사전 생성용 리전 스캔 실패 — 사전 생성을 건너뜁니다.", t);
                return;
            }
            if (stopped) return;
            Bukkit.getScheduler().runTask(plugin, () -> begin(todo));
        });
    }

    public void stop() {
        stopped = true;
        if (pump != null) {
            pump.cancel();
            pump = null;
        }
    }

    private void begin(long[] todo) {
        if (stopped || !plugin.isEnabled()) return;
        if (todo.length == 0) {
            finish();
            return;
        }
        this.pending = todo;
        this.startedAt = System.nanoTime();
        int total = (maxChunkX - minChunkX + 1) * (maxChunkZ - minChunkZ + 1);
        plugin.getLogger().info("[UHC] 맵 사전 생성 시작: 생성 필요 " + todo.length + " / 전체 " + total
                + " 청크 (동시 " + concurrency + "개, 틱/메모리 여유 있을 때만 진행).");
        pump = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    private void tick() {
        if (stopped) return;
        int budget = budgetThisTick();
        while (inFlight < budget && cursor < pending.length) {
            long key = pending[cursor++];
            int cx = (int) key;
            int cz = (int) (key >> 32);
            inFlight++;
            try {
                world.getChunkAtAsync(cx, cz, true).whenComplete((chunk, error) -> {
                    // Paper 는 이 콜백을 메인 스레드에서 완료시킨다.
                    inFlight--;
                    completed++;
                    if (error != null || chunk == null) failed++;
                });
            } catch (Throwable t) {
                inFlight--;
                completed++;
                failed++;
            }
        }
        logProgress();
        if (cursor >= pending.length && inFlight == 0) {
            finish();
        }
    }

    /** 틱이 밀리거나 생존 객체가 많으면 새 요청을 줄인다. 진행 중인 요청은 그대로 끝까지 간다. */
    private int budgetThisTick() {
        double mspt;
        try {
            mspt = Bukkit.getServer().getAverageTickTime();
        } catch (Throwable t) {
            mspt = 0.0;
        }
        if (mspt > 40.0) return 0;
        double oldRatio = oldGenAfterGcRatio();
        int limit = mspt > 25.0 ? Math.max(1, concurrency / 2) : concurrency;
        if (oldRatio > 0.85) {
            // 극심한 올드 힙 압박 시 20틱(1초)에 1청크만 진행해 힙 정리 기회를 주되 영구 정지는 피한다.
            if (++memoryBackoffTick < 20) return 0;
            memoryBackoffTick = 0;
            return 1;
        }
        memoryBackoffTick = 0;
        if (oldRatio > 0.60) return 1;
        return limit;
    }

    private static double oldGenAfterGcRatio() {
        long max = Runtime.getRuntime().maxMemory();
        if (max <= 0 || max == Long.MAX_VALUE) return 0.0;
        double worst = 0.0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() != MemoryType.HEAP || !isOldOrSingleHeapPool(pool.getName())) continue;
            MemoryUsage afterGc = pool.getCollectionUsage();
            if (afterGc != null && afterGc.getUsed() > 0) {
                double ratio = (double) afterGc.getUsed() / (double) max;
                if (ratio > worst) worst = ratio;
            }
        }
        return Math.min(1.0, worst);
    }

    private static boolean isOldOrSingleHeapPool(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("old")
                || lower.contains("tenured")
                || lower.contains("zheap")
                || lower.contains("shenandoah");
    }

    private void logProgress() {
        int total = pending.length;
        if (total == 0) return;
        int percent = (int) ((completed * 100L) / total);
        if (percent / 10 != lastLoggedPercent / 10) {
            lastLoggedPercent = percent;
            double seconds = (System.nanoTime() - startedAt) / 1.0e9;
            plugin.getLogger().info("[UHC] 맵 사전 생성 " + percent + "% (" + completed + "/" + total
                    + ", " + String.format(java.util.Locale.ROOT, "%.0f", completed / Math.max(1.0, seconds)) + " 청크/초)");
        }
    }

    private void finish() {
        if (pump != null) {
            pump.cancel();
            pump = null;
        }
        if (failed > 0) {
            // 실패한 청크가 있으면 마커를 남기지 않는다. 다음 부팅 때 남은 청크만 다시 시도한다.
            plugin.getLogger().warning("[UHC] 맵 사전 생성 종료: " + failed + "개 청크 실패 — 다음 부팅에 재시도합니다.");
        } else {
            try {
                Files.writeString(markerFile().toPath(), signature(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                plugin.getLogger().warning("[UHC] 사전 생성 마커 저장 실패: " + e.getMessage());
            }
            if (pending.length > 0) {
                plugin.getLogger().info("[UHC] 맵 사전 생성 완료: " + pending.length + "개 청크 생성. 이후 UHC 에서 실시간 지형 생성이 없습니다.");
            }
        }
        releaseGenerationTemplates();
    }

    /**
     * 지형 생성 중 읽힌 바닐라 구조물 템플릿(마을/고대 도시/시련의 방 조각 등)은 서버 캐시에 영구히 남는다.
     * 생성이 끝났으니 캐시에서만 내린다. 다시 필요해지면 서버가 jar 에서 다시 읽는다(파일 삭제 아님).
     */
    private void releaseGenerationTemplates() {
        try {
            var manager = Bukkit.getStructureManager();
            List<NamespacedKey> keys = new ArrayList<>();
            for (NamespacedKey key : manager.getStructures().keySet()) {
                if (NamespacedKey.MINECRAFT.equals(key.getNamespace())) {
                    keys.add(key);
                }
            }
            for (NamespacedKey key : keys) {
                manager.unregisterStructure(key);
            }
            if (!keys.isEmpty()) {
                plugin.getLogger().info("[UHC] 지형 생성용 구조물 템플릿 캐시 " + keys.size() + "개 해제.");
            }
        } catch (Throwable ignored) {
            // 캐시 해제는 메모리 최적화일 뿐이다. 실패해도 동작에는 영향이 없다.
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 리전 스캔: FULL 이 아닌(또는 아예 없는) 청크만 리전 단위 지그재그 순서로 모은다.
    // 같은 리전 안에서 인접 청크를 연달아 요청해야 생성 의존 청크(링)를 재사용하고 빨리 내릴 수 있다.
    // ---------------------------------------------------------------------------------------------

    private long[] scan(File regionDir) {
        final int minRegionX = minChunkX >> 5, maxRegionX = maxChunkX >> 5;
        final int minRegionZ = minChunkZ >> 5, maxRegionZ = maxChunkZ >> 5;
        final ChunkKeyList out = new ChunkKeyList();
        final byte[] header = new byte[4096];
        boolean reverseX = false;
        for (int rz = minRegionZ; rz <= maxRegionZ && !stopped; rz++) {
            for (int i = 0; i <= maxRegionX - minRegionX && !stopped; i++) {
                int rx = reverseX ? maxRegionX - i : minRegionX + i;
                scanRegion(new File(regionDir, "r." + rx + "." + rz + ".mca"), rx, rz, header, out);
            }
            reverseX = !reverseX;
        }
        return out.toArray();
    }

    private void scanRegion(File file, int rx, int rz, byte[] header, ChunkKeyList out) {
        final int baseX = rx << 5, baseZ = rz << 5;
        final int fromX = Math.max(minChunkX, baseX), toX = Math.min(maxChunkX, baseX + 31);
        final int fromZ = Math.max(minChunkZ, baseZ), toZ = Math.min(maxChunkZ, baseZ + 31);
        if (fromX > toX || fromZ > toZ) return;

        RandomAccessFile raf = null;
        try {
            if (file.isFile() && file.length() >= 8192) {
                raf = new RandomAccessFile(file, "r");
                raf.readFully(header);
            }
            boolean reverse = false;
            for (int cz = fromZ; cz <= toZ; cz++) {
                for (int i = 0; i <= toX - fromX; i++) {
                    int cx = reverse ? toX - i : fromX + i;
                    if (raf == null || !isFullOnDisk(raf, header, cx & 31, cz & 31)) {
                        out.add(((long) cz << 32) | (cx & 0xFFFFFFFFL));
                    }
                }
                reverse = !reverse;
            }
        } catch (IOException e) {
            // 읽지 못한 리전은 전부 서버에 맡긴다(이미 생성된 청크는 로드만 되고 끝난다).
            for (int cz = fromZ; cz <= toZ; cz++) {
                for (int cx = fromX; cx <= toX; cx++) {
                    out.add(((long) cz << 32) | (cx & 0xFFFFFFFFL));
                }
            }
        } finally {
            if (raf != null) {
                try { raf.close(); } catch (IOException ignored) {}
            }
        }
    }

    private static final byte[] STATUS_TAG = {0x08, 0x00, 0x06, 'S', 't', 'a', 't', 'u', 's'};
    private static final byte[] FULL_STATUS = "minecraft:full".getBytes(StandardCharsets.US_ASCII);

    /** 확실히 FULL 인 경우만 true. 모르는 압축 형식이나 외부(.mcc) 청크는 false → 서버가 확인한다. */
    private static boolean isFullOnDisk(RandomAccessFile raf, byte[] header, int localX, int localZ) throws IOException {
        int index = (localX + localZ * 32) * 4;
        int location = ((header[index] & 0xFF) << 24) | ((header[index + 1] & 0xFF) << 16)
                | ((header[index + 2] & 0xFF) << 8) | (header[index + 3] & 0xFF);
        if (location == 0) return false;
        long offset = (long) (location >>> 8) * 4096L;
        int sectors = location & 0xFF;
        if (sectors == 0 || offset + 5 > raf.length()) return false;
        raf.seek(offset);
        int length = raf.readInt();
        int compression = raf.readUnsignedByte();
        if (length <= 1 || length > sectors * 4096 || (compression & 0x80) != 0) return false;
        byte[] compressed = new byte[length - 1];
        raf.readFully(compressed);
        byte[] nbt;
        try {
            nbt = switch (compression) {
                case 1 -> readAll(new GZIPInputStream(new java.io.ByteArrayInputStream(compressed)));
                case 2 -> readAll(new InflaterInputStream(new java.io.ByteArrayInputStream(compressed)));
                case 3 -> compressed;
                default -> null;
            };
        } catch (IOException corrupt) {
            return false;
        }
        if (nbt == null) return false;
        int at = indexOf(nbt, STATUS_TAG);
        if (at < 0 || at + STATUS_TAG.length + 2 > nbt.length) return false;
        int p = at + STATUS_TAG.length;
        int len = ((nbt[p] & 0xFF) << 8) | (nbt[p + 1] & 0xFF);
        if (len != FULL_STATUS.length || p + 2 + len > nbt.length) return false;
        for (int i = 0; i < len; i++) {
            if (nbt[p + 2 + i] != FULL_STATUS[i]) return false;
        }
        return true;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (in) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
            in.transferTo(bytes);
            return bytes.toByteArray();
        }
    }

    private static int indexOf(byte[] data, byte[] pattern) {
        outer:
        for (int i = 0, end = data.length - pattern.length; i <= end; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (data[i + j] != pattern[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    /** long 박싱 없이 청크 키를 모으는 최소 배열 리스트. */
    private static final class ChunkKeyList {
        private long[] keys = new long[4096];
        private int size;

        void add(long key) {
            if (size == keys.length) keys = java.util.Arrays.copyOf(keys, size * 2);
            keys[size++] = key;
        }

        long[] toArray() {
            return java.util.Arrays.copyOf(keys, size);
        }
    }
}
