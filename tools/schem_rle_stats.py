"""Quick analysis: how well does the lobby/POT schematic compress with RLE?

Reads the Sponge schematic NBT (gzip), extracts Width/Height/Length and the
BlockData varint stream, then reports the number of RLE runs and the air ratio.
"""
import gzip
import sys


class NBTReader:
    def __init__(self, data):
        self.d = data
        self.i = 0

    def u1(self):
        v = self.d[self.i]
        self.i += 1
        return v

    def i2(self):
        v = int.from_bytes(self.d[self.i:self.i + 2], "big", signed=True)
        self.i += 2
        return v

    def i4(self):
        v = int.from_bytes(self.d[self.i:self.i + 4], "big", signed=True)
        self.i += 4
        return v

    def string(self):
        n = int.from_bytes(self.d[self.i:self.i + 2], "big", signed=False)
        self.i += 2
        s = self.d[self.i:self.i + n].decode("utf-8", "replace")
        self.i += n
        return s

    def skip(self, t):
        if t == 1:
            self.i += 1
        elif t == 2:
            self.i += 2
        elif t == 3:
            self.i += 4
        elif t == 4:
            self.i += 8
        elif t == 5:
            self.i += 4
        elif t == 6:
            self.i += 8
        elif t == 7:
            n = self.i4()
            self.i += n
        elif t == 8:
            n = int.from_bytes(self.d[self.i:self.i + 2], "big", signed=False)
            self.i += 2 + n
        elif t == 9:
            sub = self.u1()
            n = self.i4()
            for _ in range(n):
                self.skip(sub)
        elif t == 10:
            while True:
                st = self.u1()
                if st == 0:
                    break
                self.string()
                self.skip(st)
        elif t == 11:
            n = self.i4()
            self.i += n * 4
        elif t == 12:
            n = self.i4()
            self.i += n * 8
        else:
            raise ValueError("bad tag %d at %d" % (t, self.i))


def varint_stream(block_bytes):
    i = 0
    n = len(block_bytes)
    while i < n:
        val = 0
        shift = 0
        while True:
            if i >= n:
                raise ValueError("truncated varint in BlockData")
            b = block_bytes[i]
            i += 1
            val |= (b & 0x7F) << shift
            if not (b & 0x80):
                break
            shift += 7
            if shift > 35:
                raise ValueError("overlong varint in BlockData")
        yield val


def read_palette(r, palette):
    while True:
        pt = r.u1()
        if pt == 0:
            break
        pname = r.string()
        if pt == 3:
            palette[pname] = r.i4()
        else:
            r.skip(pt)


def analyse(path):
    with gzip.open(path, "rb") as f:
        data = f.read()
    r = NBTReader(data)
    assert r.u1() == 10
    r.string()
    width = height = length = 0
    palette = {}
    block_bytes = b""
    while True:
        t = r.u1()
        if t == 0:
            break
        name = r.string()
        if name == "Width" and t == 2:
            width = r.i2()
        elif name == "Height" and t == 2:
            height = r.i2()
        elif name == "Length" and t == 2:
            length = r.i2()
        elif name == "Palette" and t == 10:
            read_palette(r, palette)
        elif name == "BlockData" and t == 7:
            ln = r.i4()
            if ln < 0 or r.i + ln > len(data):
                raise ValueError("invalid BlockData length: %d" % ln)
            block_bytes = data[r.i:r.i + ln]
            r.i += ln
        elif name == "Blocks" and t == 10:
            while True:
                bt = r.u1()
                if bt == 0:
                    break
                bname = r.string()
                if bname == "Palette" and bt == 10:
                    read_palette(r, palette)
                elif bname == "Data" and bt == 7:
                    ln = r.i4()
                    if ln < 0 or r.i + ln > len(data):
                        raise ValueError("invalid Blocks.Data length: %d" % ln)
                    block_bytes = data[r.i:r.i + ln]
                    r.i += ln
                else:
                    r.skip(bt)
        else:
            r.skip(t)

    if width < 0 or height < 0 or length < 0:
        raise ValueError("negative dimensions: %dx%dx%d" % (width, height, length))

    total = width * height * length
    runs = 0
    last = None
    air = 0
    counts = {}
    decoded = 0
    for v in varint_stream(block_bytes):
        if decoded >= total:
            break
        decoded += 1
        if v != last:
            runs += 1
            last = v
        counts[v] = counts.get(v, 0) + 1
    # air palette id(s)
    air_ids = {
        i for name, i in palette.items()
        if name.split("[", 1)[0] in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air")
    }
    for v in air_ids:
        air += counts.get(v, 0)

    by_id = {i: name for name, i in palette.items()}
    print("file            :", path)
    print("dimensions      : %d x %d x %d = %d blocks" % (width, height, length, total))
    print("palette entries : %d" % len(palette))
    print("raw short[]     : %.1f MB" % (total * 2 / 1048576.0))
    print("varint payload  : %.1f MB" % (len(block_bytes) / 1048576.0))
    print("RLE runs        : %d" % runs)
    print("RLE int[]+short[]: %.2f MB" % (runs * 6 / 1048576.0))
    print("row index (int[]): %.2f MB" % (height * length * 4 / 1048576.0))
    denom = total if total else 1
    print("air blocks      : %d (%.1f%%)" % (air, 100.0 * air / denom))
    top = sorted(counts.items(), key=lambda kv: -kv[1])[:8]
    for v, c in top:
        print("   %-40s %10d (%.1f%%)" % (by_id.get(v, str(v)), c, 100.0 * c / denom))


if __name__ == "__main__":
    for p in sys.argv[1:]:
        analyse(p)
        print()
