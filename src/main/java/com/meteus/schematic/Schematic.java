package com.meteus.schematic;

import org.bukkit.Bukkit;
import org.bukkit.block.data.BlockData;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Sponge Schematic (v1/v2/v3) 고속 파서 및 인메모리 스케매틱 컨테이너.
 *
 * <p>블록 배열은 <b>런 길이 인코딩(RLE)</b>으로 보관한다. 로비 스케매틱(522x170x534 = 4738만 칸)은
 * 85% 이상이 공기이고 나머지도 넓은 덩어리로 반복되므로, 원본 {@code short[]}(약 90MB)를 그대로
 * 들고 있으면 서버 힙의 상당 부분을 영구 점유한다. 같은 데이터를 (시작 인덱스 int + 팔레트 id short)
 * 런 배열로 접으면 약 10MB로 줄고, 로드 중에도 45MB 짜리 varint 버퍼와 90MB 배열을 동시에 만들지
 * 않는다(스트리밍 디코드). 블록 조회 결과/순서는 기존 구현과 100% 동일하다.</p>
 */
public final class Schematic {

    /** 팔레트 id 는 short[] 에 저장된다. 범위를 넘는 값은 잘려서 다른 블록이 되므로 거부한다. */
    private static final int MAX_PALETTE_ID = 0xFFFF;
    /** Width/Height/Length 보다 BlockData 가 먼저 오는 파일을 버퍼링할 때의 상한. */
    private static final int MAX_PENDING_PAYLOAD = 128 * 1024 * 1024;

    private final int width;
    private final int height;
    private final int length;
    private final int offsetX;
    private final int offsetY;
    private final int offsetZ;
    private final BlockData[] palette; // palette ID -> BlockData
    private final boolean[] isAir;     // palette ID -> isAir
    /** RLE 런 개수. */
    private final int runCount;
    /** 각 런이 시작하는 1D 블록 인덱스 (오름차순). */
    private final int[] runStart;
    /** 각 런의 팔레트 ID. */
    private final short[] runValue;
    /** (y * length + z) 행의 첫 블록을 포함하는 런 인덱스. 행 수 = height * length. */
    private final int[] rowFirstRun;

    /**
     * 테스트/외부 생성용 생성자. {@code blockData} 는 팔레트 ID의 1D 배열이며,
     * 생성 직후 RLE로 접어서 보관하므로 원본 배열에 대한 참조를 남기지 않는다.
     */
    public Schematic(int width, int height, int length, int offsetX, int offsetY, int offsetZ,
                     BlockData[] palette, boolean[] isAir, short[] blockData) {
        this(width, height, length, offsetX, offsetY, offsetZ, palette, isAir,
                encodeRuns(blockData));
    }

    private Schematic(int width, int height, int length, int offsetX, int offsetY, int offsetZ,
                      BlockData[] palette, boolean[] isAir, Runs runs) {
        this.width = width;
        this.height = height;
        this.length = length;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.offsetZ = offsetZ;
        this.palette = palette;
        this.isAir = isAir;
        this.runCount = runs.count;
        this.runStart = runs.start;
        this.runValue = runs.value;
        this.rowFirstRun = buildRowIndex(runs, width, height, length);
    }

    public int width() { return width; }
    public int height() { return height; }
    public int length() { return length; }
    public int offsetX() { return offsetX; }
    public int offsetY() { return offsetY; }
    public int offsetZ() { return offsetZ; }

    public int paletteId(int x, int y, int z) {
        if (x < 0 || x >= width || y < 0 || y >= height || z < 0 || z >= length) return 0;
        return valueAt((y * length + z) * width + x);
    }

    /**
     * 1D 인덱스로 직접 고속 블록 조회 (공기인 경우 null 반환).
     * RLE 런 위에서 이진 탐색하므로 블록 배열 전체를 메모리에 들고 있지 않다.
     */
    public BlockData getBlockDirect(int index) {
        if (index < 0 || index >= blockCount()) return null;
        int id = valueAt(index);
        if (id < isAir.length && isAir[id]) return null;
        return (id < palette.length) ? palette[id] : null;
    }

    public int paletteSize() { return palette.length; }

    /** 팔레트 ID의 블록 종류. 범위를 벗어나거나 공기 팔레트면 null. */
    public org.bukkit.Material paletteMaterial(int id) {
        if (id < 0 || id >= palette.length || palette[id] == null) return null;
        return palette[id].getMaterial();
    }

    // ---- RLE 접근 (청크 생성기용) ----

    public int blockCount() { return height * length * width; }

    public int runCount() { return runCount; }

    public int runStart(int run) { return runStart[run]; }

    /** 런의 끝(배타적) 인덱스. */
    public int runEnd(int run) { return run + 1 < runCount ? runStart[run + 1] : blockCount(); }

    public short runValue(int run) { return runValue[run]; }

    /** {@code (y * length + z)} 행의 첫 블록을 포함하는 런 인덱스. */
    public int firstRunOfRow(int row) {
        if (row <= 0) return 0;
        if (row >= rowFirstRun.length) return rowFirstRun.length == 0 ? 0 : rowFirstRun[rowFirstRun.length - 1];
        return rowFirstRun[row];
    }

    /** 런/팔레트 ID → BlockData. 공기거나 팔레트에 없으면 null. */
    public BlockData blockDataOf(int paletteId) {
        if (paletteId < 0 || paletteId >= palette.length) return null;
        if (paletteId < isAir.length && isAir[paletteId]) return null;
        return palette[paletteId];
    }

    private int valueAt(int index) {
        if (runCount == 0) return 0;
        int lo = 0;
        int hi = runCount - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (runStart[mid] <= index) lo = mid;
            else hi = mid - 1;
        }
        return runValue[lo] & 0xFFFF;
    }

    /**
     * 팔레트 ID 필터에 해당하는 모든 블록 좌표를 (x, y, z) 순서의 평탄화된 int 배열로 반환한다.
     * 런 단위로 건너뛰므로 5천만 블록 규모의 로비 스케매틱도 수십 ms 안에 스캔한다.
     */
    public int[] findCoords(boolean[] paletteMatches) {
        if (paletteMatches == null || paletteMatches.length == 0 || runCount == 0) return new int[0];
        int[] out = new int[Math.min(1024, Math.max(3, runCount * 3))];
        int n = 0;
        for (int run = 0; run < runCount; run++) {
            int id = runValue[run] & 0xFFFF;
            if (id >= paletteMatches.length || !paletteMatches[id]) continue;
            int start = runStart[run];
            int end = runEnd(run);
            for (int index = start; index < end; index++) {
                int x = index % width;
                int rest = index / width;
                int z = rest % length;
                int y = rest / length;
                if (n + 3 > out.length) {
                    long grown = Math.max(6L, (long) out.length * 2L);
                    out = Arrays.copyOf(out, (int) Math.min(Integer.MAX_VALUE - 8L, grown));
                }
                out[n++] = x;
                out[n++] = y;
                out[n++] = z;
            }
        }
        return n == out.length ? out : Arrays.copyOf(out, n);
    }

    public BlockData getBlock(int x, int y, int z) {
        if (x < 0 || x >= width || y < 0 || y >= height || z < 0 || z >= length) return null;
        int id = paletteId(x, y, z);
        if (id < 0 || id >= palette.length) return null;
        return palette[id];
    }

    public boolean isAir(int x, int y, int z) {
        if (x < 0 || x >= width || y < 0 || y >= height || z < 0 || z >= length) return true;
        int id = paletteId(x, y, z);
        if (id < 0 || id >= isAir.length) return true;
        return isAir[id];
    }

    /**
     * 지정한 X, Z 컬럼에서 가장 높은 고체(비-공기) 블록의 Y 좌표를 반환합니다.
     * 없으면 -1을 반환합니다.
     */
    public int getHighestSolidY(int x, int z) {
        if (x < 0 || x >= width || z < 0 || z >= length) return -1;
        for (int y = height - 1; y >= 0; y--) {
            int id = paletteId(x, y, z);
            if (id >= 0 && id < isAir.length && !isAir[id]) {
                return y;
            }
        }
        return -1;
    }

    // ---- RLE 빌드 ----

    private record Runs(int count, int[] start, short[] value) {}

    /** 1D 팔레트 배열 → RLE. 테스트/외부 생성 경로에서만 쓰인다. */
    private static Runs encodeRuns(short[] blocks) {
        if (blocks == null || blocks.length == 0) {
            return new Runs(0, new int[0], new short[0]);
        }
        int[] start = new int[64];
        short[] value = new short[64];
        int runs = 0;
        int curStart = 0;
        short curValue = blocks[0];
        for (int i = 1; i < blocks.length; i++) {
            short v = blocks[i];
            if (v != curValue) {
                if (runs == start.length) {
                    int grown = runs + (runs >> 1) + 8;
                    start = Arrays.copyOf(start, grown);
                    value = Arrays.copyOf(value, grown);
                }
                start[runs] = curStart;
                value[runs] = curValue;
                runs++;
                curStart = i;
                curValue = v;
            }
        }
        start = Arrays.copyOf(start, runs + 1);
        value = Arrays.copyOf(value, runs + 1);
        start[runs] = curStart;
        value[runs] = curValue;
        runs++;
        return new Runs(runs, start, value);
    }

    private static int[] buildRowIndex(Runs runs, int width, int height, int length) {
        int rows = height * length;
        int[] rowRun = new int[rows];
        if (rows == 0 || runs.count == 0) return rowRun;
        int run = 0;
        for (int row = 0; row < rows; row++) {
            int rowBase = row * width;
            while (run + 1 < runs.count && runs.start[run + 1] <= rowBase) run++;
            rowRun[row] = run;
        }
        return rowRun;
    }

    /**
     * 파일에서 Sponge Schematic (.schem) 로드
     */
    public static Schematic load(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return load(in);
        }
    }

    public static Schematic load(InputStream rawIn) throws IOException {
        java.io.BufferedInputStream buf = (rawIn instanceof java.io.BufferedInputStream bis)
                ? bis
                : new java.io.BufferedInputStream(rawIn);
        buf.mark(2);
        int b1 = buf.read();
        int b2 = buf.read();
        buf.reset();
        InputStream actualIn = (b1 == 0x1F && b2 == 0x8B) ? new GZIPInputStream(buf) : buf;
        return loadClean(actualIn);
    }

    private static String readString(DataInputStream in) throws IOException {
        int len = in.readUnsignedShort();
        byte[] bytes = new byte[len];
        in.readFully(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void skipPayload(byte type, DataInputStream in) throws IOException {
        skipPayload(type, in, 0);
    }

    private static void skipPayload(byte type, DataInputStream in, int depth) throws IOException {
        if (depth > 512) throw new IOException("NBT nested too deeply");
        switch (type) {
            case 1 -> in.readByte();
            case 2 -> in.readShort();
            case 3 -> in.readInt();
            case 4 -> in.readLong();
            case 5 -> in.readFloat();
            case 6 -> in.readDouble();
            // DataInputStream#skipBytes 는 요청한 만큼 건너뛴다는 보장이 없다.
            // 실제로 건너뛴 양이 적으면 다음 태그를 payload 중간에서 읽어 파싱이 깨진다.
            case 7 -> skipFully(in, in.readInt());
            case 8 -> skipFully(in, in.readUnsignedShort());
            case 9 -> {
                byte subType = in.readByte();
                int len = in.readInt();
                if (len < 0) throw new IOException("Negative NBT list length: " + len);
                for (int i = 0; i < len; i++) skipPayload(subType, in, depth + 1);
            }
            case 10 -> {
                while (true) {
                    byte subType = in.readByte();
                    if (subType == 0) break;
                    readString(in);
                    skipPayload(subType, in, depth + 1);
                }
            }
            case 11 -> skipFully(in, (long) in.readInt() * 4L);
            case 12 -> skipFully(in, (long) in.readInt() * 8L);
            default -> throw new IOException("Unknown NBT tag type: " + type);
        }
    }

    /** 스트림에서 정확히 {@code len} 바이트를 소비한다. 부족하면 예외. */
    private static void skipFully(DataInputStream in, long len) throws IOException {
        if (len < 0) throw new IOException("Negative NBT payload length: " + len);
        long remaining = len;
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped > 0) {
                remaining -= skipped;
                continue;
            }
            if (in.read() < 0) throw new IOException("Truncated NBT payload");
            remaining--;
        }
    }

    public static Schematic loadClean(InputStream rawIn) throws IOException {
        DataInputStream in = (rawIn instanceof DataInputStream dis) ? dis : new DataInputStream(rawIn);
        byte root = in.readByte();
        if (root != 10) throw new IOException("Expected root Compound, got " + root);
        readString(in);

        int width = 0;
        int height = 0;
        int length = 0;
        int ox = 0, oy = 0, oz = 0;
        Map<String, Integer> paletteMap = new HashMap<>();
        Runs runs = null;
        // BlockData 태그가 Width/Height/Length 보다 먼저 나오는 파일을 위한 임시 버퍼.
        byte[] pendingPayload = null;
        long totalBlocksHint = 0;

        while (true) {
            byte type = in.readByte();
            if (type == 0) break;
            String name = readString(in);
            if (name.equalsIgnoreCase("Width") && type == 2) {
                width = in.readShort();
            } else if (name.equalsIgnoreCase("Height") && type == 2) {
                height = in.readShort();
            } else if (name.equalsIgnoreCase("Length") && type == 2) {
                length = in.readShort();
            } else if (name.equalsIgnoreCase("Offset") && type == 11) {
                int cnt = in.readInt();
                // Offset 은 원래 3개짜리다. 손상된 길이로 거대한 배열을 할당하지 않는다.
                if (cnt < 0 || cnt > 1024) throw new IOException("Invalid Offset array length: " + cnt);
                int[] arr = new int[cnt];
                for (int i = 0; i < cnt; i++) arr[i] = in.readInt();
                if (cnt >= 3) { ox = arr[0]; oy = arr[1]; oz = arr[2]; }
            } else if (name.equalsIgnoreCase("Palette") && type == 10) {
                readPaletteCompound(in, paletteMap);
            } else if (name.equalsIgnoreCase("BlockData") && type == 7) {
                int payloadLength = in.readInt();
                if (payloadLength < 0) throw new IOException("Negative BlockData length: " + payloadLength);
                if (width <= 0 || height <= 0 || length <= 0) {
                    totalBlocksHint = -1;
                } else {
                    long total = (long) width * height * length;
                    if (total <= 0 || total > Integer.MAX_VALUE) {
                        throw new IOException("Schematic too large: " + width + "x" + height + "x" + length);
                    }
                    if (payloadLength > total * 5L + 1024L) {
                        throw new IOException("BlockData payload too large: " + payloadLength
                                + " for " + total + " blocks");
                    }
                    totalBlocksHint = total;
                }
                if (totalBlocksHint <= 0) {
                    if (payloadLength > MAX_PENDING_PAYLOAD) {
                        throw new IOException("BlockData too large to buffer: " + payloadLength);
                    }
                    byte[] payload = new byte[payloadLength];
                    in.readFully(payload);
                    runs = null;
                    pendingPayload = payload;
                } else {
                    runs = decodeRunsStreaming(in, payloadLength, (int) totalBlocksHint);
                }
            } else if (name.equalsIgnoreCase("Blocks") && type == 10) {
                // Sponge Schematic v3: Blocks: { Palette: {...}, Data: [...] }
                while (true) {
                    byte bType = in.readByte();
                    if (bType == 0) break;
                    String bName = readString(in);
                    if (bName.equalsIgnoreCase("Palette") && bType == 10) {
                        readPaletteCompound(in, paletteMap);
                    } else if (bName.equalsIgnoreCase("Data") && bType == 7) {
                        int payloadLength = in.readInt();
                        if (payloadLength < 0) throw new IOException("Negative Blocks.Data length: " + payloadLength);
                        if (width <= 0 || height <= 0 || length <= 0) {
                            totalBlocksHint = -1;
                        } else {
                            long total = (long) width * height * length;
                            if (total <= 0 || total > Integer.MAX_VALUE) {
                                throw new IOException("Schematic too large: " + width + "x" + height + "x" + length);
                            }
                            if (payloadLength > total * 5L + 1024L) {
                                throw new IOException("Blocks.Data payload too large: " + payloadLength
                                        + " for " + total + " blocks");
                            }
                            totalBlocksHint = total;
                        }
                        if (totalBlocksHint <= 0) {
                            if (payloadLength > MAX_PENDING_PAYLOAD) {
                                throw new IOException("Blocks.Data too large to buffer: " + payloadLength);
                            }
                            byte[] payload = new byte[payloadLength];
                            in.readFully(payload);
                            runs = null;
                            pendingPayload = payload;
                        } else {
                            runs = decodeRunsStreaming(in, payloadLength, (int) totalBlocksHint);
                        }
                    } else {
                        skipPayload(bType, in);
                    }
                }
            } else {
                skipPayload(type, in);
            }
        }

        if (width <= 0 || height <= 0 || length <= 0) {
            throw new IOException("Invalid schematic header: w=" + width + ", h=" + height + ", l=" + length);
        }
        if (runs == null) {
            if (pendingPayload == null) {
                throw new IOException("Schematic has no BlockData: w=" + width + ", h=" + height + ", l=" + length);
            }
            long total = (long) width * height * length;
            if (total <= 0 || total > Integer.MAX_VALUE) {
                throw new IOException("Schematic too large: " + width + "x" + height + "x" + length);
            }
            runs = decodeRunsStreaming(new java.io.ByteArrayInputStream(pendingPayload), pendingPayload.length, (int) total);
            pendingPayload = null;
        }

        // Build Palette arrays
        int maxId = 0;
        for (int id : paletteMap.values()) {
            if (id > maxId) maxId = id;
        }
        BlockData[] paletteArray = new BlockData[maxId + 1];
        boolean[] isAirArray = new boolean[maxId + 1];

        for (Map.Entry<String, Integer> entry : paletteMap.entrySet()) {
            String blockStr = entry.getKey();
            int id = entry.getValue();
            if (id < 0 || id > maxId) continue;

            BlockData bd = null;
            try {
                if (Bukkit.getServer() != null) {
                    bd = Bukkit.createBlockData(blockStr);
                }
            } catch (Throwable t) {
                try {
                    int bracket = blockStr.indexOf('[');
                    String matName = bracket != -1 ? blockStr.substring(0, bracket) : blockStr;
                    if (Bukkit.getServer() != null) {
                        bd = Bukkit.createBlockData(matName);
                    }
                } catch (Throwable ignored) {}
            }
            if (bd == null) {
                int bracket = blockStr.indexOf('[');
                String rawName = bracket != -1 ? blockStr.substring(0, bracket) : blockStr;
                if (rawName.startsWith("minecraft:")) rawName = rawName.substring("minecraft:".length());
                org.bukkit.Material mat = null;
                try {
                    mat = org.bukkit.Material.matchMaterial(rawName);
                } catch (Throwable ignored) {}
                if (mat == null) {
                    try {
                        mat = org.bukkit.Material.valueOf(rawName.toUpperCase(java.util.Locale.ROOT));
                    } catch (Throwable ignored) {}
                }
                if (mat != null) {
                    if (Bukkit.getServer() != null && mat.isBlock()) {
                        try {
                            bd = Bukkit.createBlockData(mat);
                        } catch (Throwable ignored) {}
                    } else if (Bukkit.getServer() == null) {
                        final org.bukkit.Material finalMat = mat;
                        bd = (BlockData) java.lang.reflect.Proxy.newProxyInstance(
                                BlockData.class.getClassLoader(),
                                new Class<?>[]{BlockData.class},
                                (p, m, a) -> m.getName().equals("getMaterial") ? finalMat : null);
                    }
                }
            }
            paletteArray[id] = bd;
            // 주의: blockStr.contains("air")는 "stairs"에도 매칭되어 모든 계단을 공기로
            // 오인한다(로비/POT에서 계단이 통째로 사라지는 원인). 정확히 air 블록만 판별.
            int br = blockStr.indexOf('[');
            String baseBlock = br != -1 ? blockStr.substring(0, br) : blockStr;
            boolean air = (Bukkit.getServer() != null && bd != null)
                    ? bd.getMaterial().isAir()
                    : (baseBlock.equals("minecraft:air") || baseBlock.equals("minecraft:cave_air") || baseBlock.equals("minecraft:void_air"));
            isAirArray[id] = air;
        }

        return new Schematic(width, height, length, ox, oy, oz, paletteArray, isAirArray, runs);
    }

    private static void readPaletteCompound(DataInputStream in, Map<String, Integer> paletteMap) throws IOException {
        while (true) {
            byte pType = in.readByte();
            if (pType == 0) break;
            String pName = readString(in);
            if (pType == 3) {
                int paletteId = in.readInt();
                if (paletteId < 0 || paletteId > MAX_PALETTE_ID) {
                    throw new IOException("Palette id out of range: " + paletteId);
                }
                paletteMap.put(pName, paletteId);
            } else {
                skipPayload(pType, in);
            }
        }
    }

    /**
     * varint 스트림을 <b>청크 단위로 읽으면서</b> 바로 RLE 런으로 접는다.
     * 45MB 짜리 원본 버퍼와 90MB 짜리 short[] 를 동시에 만들지 않는다.
     */
    private static Runs decodeRunsStreaming(InputStream in, int payloadLength, int totalBlocks) throws IOException {
        int[] start = new int[1 << 16];
        short[] value = new short[1 << 16];
        int runs = 0;
        byte[] buf = new byte[1 << 16];

        long index = 0;
        int curValue = -1;
        int curStart = 0;
        int pending = 0;
        int shift = 0;
        int remaining = payloadLength;
        boolean done = false;

        while (remaining > 0) {
            int want = Math.min(buf.length, remaining);
            int read = in.read(buf, 0, want);
            if (read < 0) throw new IOException("Truncated BlockData payload");
            remaining -= read;
            for (int i = 0; i < read && !done; i++) {
                int b = buf[i] & 0xFF;
                pending |= (b & 0x7F) << shift;
                if ((b & 0x80) != 0) {
                    shift += 7;
                    if (shift > 28) throw new IOException("Varint too long");
                    continue;
                }
                int v = pending;
                pending = 0;
                shift = 0;
                // short[] 에 저장되므로 범위를 넘으면 조용히 잘리지 않게 거부한다.
                if (v < 0 || v > MAX_PALETTE_ID) {
                    throw new IOException("Palette id out of range: " + v);
                }
                if (index == 0) {
                    curValue = v;
                } else if (v != curValue) {
                    if (runs == start.length) {
                        int grown = runs + (runs >> 1) + 1024;
                        start = Arrays.copyOf(start, grown);
                        value = Arrays.copyOf(value, grown);
                    }
                    start[runs] = curStart;
                    value[runs] = (short) curValue;
                    runs++;
                    curStart = (int) index;
                    curValue = v;
                }
                index++;
                if (index >= totalBlocks) done = true;
            }
            if (done) {
                // 남은 패딩 바이트는 스트림 정렬을 위해 그대로 소비한다(기존 구현과 동일한 결과).
                int left = remaining;
                while (left > 0) {
                    long skipped = in.skip(left);
                    if (skipped <= 0) {
                        if (in.read() < 0) break;
                        skipped = 1;
                    }
                    left -= (int) skipped;
                }
                remaining = 0;
            }
        }
        if (index < totalBlocks) {
            throw new IOException("Truncated BlockData: " + index + "/" + totalBlocks + " blocks");
        }
        if (index == 0) {
            return new Runs(0, new int[0], new short[0]);
        }
        if (runs == start.length) {
            start = Arrays.copyOf(start, runs + 1);
            value = Arrays.copyOf(value, runs + 1);
        }
        start[runs] = curStart;
        value[runs] = (short) curValue;
        runs++;
        return new Runs(runs, Arrays.copyOf(start, runs), Arrays.copyOf(value, runs));
    }
}
