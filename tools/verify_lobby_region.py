"""로비 스케매틱과 실제 생성된 월드(region 파일)를 청크 단위로 비교한다.

사용법: python tools/verify_lobby_region.py <lobby.schem> <world_dir> [radius_chunks]

- lobby.schem 의 (x, y, z) 인덱스 규칙: (y * length + z) * width + x  (BlockData varint)
- 배치 원점: originX = -(width // 2), originY = 64, originZ = -(length // 2)
- region 파일: anvil 포맷 (섹션 palette + packed data) 을 직접 읽는다.
"""

import os
import struct
import sys
import zlib
import gzip
import glob
import array

TAG_END, TAG_BYTE, TAG_SHORT, TAG_INT, TAG_LONG, TAG_FLOAT, TAG_DOUBLE = 0, 1, 2, 3, 4, 5, 6
TAG_BYTE_ARRAY, TAG_STRING, TAG_LIST, TAG_COMPOUND, TAG_INT_ARRAY, TAG_LONG_ARRAY = 7, 8, 9, 10, 11, 12


class Reader:
    __slots__ = ("b", "i")

    def __init__(self, buf):
        self.b = buf
        self.i = 0

    def u1(self):
        v = self.b[self.i]
        self.i += 1
        return v

    def i2(self):
        v = struct.unpack_from(">h", self.b, self.i)[0]
        self.i += 2
        return v

    def i4(self):
        v = struct.unpack_from(">i", self.b, self.i)[0]
        self.i += 4
        return v

    def i8(self):
        v = struct.unpack_from(">q", self.b, self.i)[0]
        self.i += 8
        return v

    def f4(self):
        v = struct.unpack_from(">f", self.b, self.i)[0]
        self.i += 4
        return v

    def f8(self):
        v = struct.unpack_from(">d", self.b, self.i)[0]
        self.i += 8
        return v

    def string(self):
        n = struct.unpack_from(">H", self.b, self.i)[0]
        self.i += 2
        s = self.b[self.i:self.i + n].decode("utf-8", "replace")
        self.i += n
        return s

    def payload(self, t):
        if t == TAG_BYTE:
            v = struct.unpack_from(">b", self.b, self.i)[0]
            self.i += 1
            return v
        if t == TAG_SHORT:
            return self.i2()
        if t == TAG_INT:
            return self.i4()
        if t == TAG_LONG:
            return self.i8()
        if t == TAG_FLOAT:
            return self.f4()
        if t == TAG_DOUBLE:
            return self.f8()
        if t == TAG_BYTE_ARRAY:
            n = self.i4()
            v = self.b[self.i:self.i + n]
            self.i += n
            return v
        if t == TAG_STRING:
            return self.string()
        if t == TAG_LIST:
            et = self.u1()
            n = self.i4()
            return [self.payload(et) for _ in range(n)]
        if t == TAG_COMPOUND:
            return self.compound()
        if t == TAG_INT_ARRAY:
            n = self.i4()
            return [self.i4() for _ in range(n)]
        if t == TAG_LONG_ARRAY:
            n = self.i4()
            return [self.i8() for _ in range(n)]
        raise ValueError("bad tag %d at %d" % (t, self.i))

    def compound(self):
        out = {}
        while True:
            t = self.u1()
            if t == TAG_END:
                return out
            name = self.string()
            out[name] = self.payload(t)


def read_named_root(raw):
    r = Reader(raw)
    t = r.u1()
    if t != TAG_COMPOUND:
        raise ValueError("root tag is not compound")
    r.string()
    return r.compound()


def load_schematic(path):
    with open(path, "rb") as f:
        raw = f.read()
    if raw[:2] == b"\x1f\x8b":
        raw = gzip.decompress(raw)
    root = read_named_root(raw)
    width = root["Width"]
    height = root["Height"]
    length = root["Length"]
    if width < 0 or height < 0 or length < 0:
        raise ValueError("negative schematic dimensions: %dx%dx%d" % (width, height, length))
    blocks = root.get("Blocks") if isinstance(root.get("Blocks"), dict) else None
    palette = (blocks.get("Palette") if blocks else None) or root["Palette"]
    max_id = max((idx for idx in palette.values() if idx >= 0), default=-1)
    ids = [None] * (max_id + 1)
    for name, idx in palette.items():
        if idx >= 0:
            ids[idx] = canonical_block(name)
    raw = (blocks.get("Data") if blocks else None) or root["BlockData"]
    data = raw if isinstance(raw, (bytes, bytearray)) else bytes(b & 0xFF for b in raw)
    n = width * height * length
    arr = array.array('H', bytes(2 * n))  # 팔레트가 256개를 넘을 수 있다
    i = 0
    k = 0
    limit = len(data)
    while i < limit and k < n:
        v = 0
        shift = 0
        while True:
            if i >= limit:
                raise ValueError("truncated varint at value index %d" % k)
            b = data[i]
            i += 1
            v |= (b & 0x7F) << shift
            shift += 7
            if not (b & 0x80):
                break
            if shift > 35:
                raise ValueError("overlong varint at value index %d" % k)
        arr[k] = v
        k += 1
    if k != n:
        raise ValueError("decoded %d values, expected %d" % (k, n))
    return width, height, length, ids, arr


def iter_region_chunks(path):
    with open(path, "rb") as f:
        data = f.read()
    for i in range(1024):
        entry = data[i * 4:i * 4 + 4]
        if len(entry) < 4:
            break
        off = int.from_bytes(entry[0:3], "big")
        cnt = entry[3]
        if off == 0 or cnt == 0:
            continue
        start = off * 4096
        if start + 5 > len(data):
            continue
        length = int.from_bytes(data[start:start + 4], "big")
        if length < 1 or start + 4 + length > len(data):
            continue
        comp = data[start + 4]
        payload = data[start + 5:start + 4 + length]
        if comp == 1:
            payload = gzip.decompress(payload)
        elif comp == 2:
            payload = zlib.decompress(payload)
        elif comp != 3:
            continue
        yield read_named_root(payload)


def is_air_block(name):
    """Schematic 이 Material.isAir 로 빼는 블록. cave_air / void_air 도 공기이다."""
    if not name:
        return True
    base = name.split("[", 1)[0]
    return base in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air")


def canonical_block(block_id):
    """'name[k=v,...]' 의 속성 키를 정렬한다. 속성이 없으면 그대로 둔다."""
    if not block_id or "[" not in block_id:
        return block_id
    name, rest = block_id.split("[", 1)
    if not rest.endswith("]"):
        return block_id
    body = rest[:-1]
    if not body:
        return name
    props = {}
    for part in body.split(","):
        if "=" not in part:
            return block_id
        key, value = part.split("=", 1)
        props[key] = value
    parts = ",".join("%s=%s" % (key, props[key]) for key in sorted(props))
    return "%s[%s]" % (name, parts)


def block_string(entry):
    """palette 항목 → 'minecraft:x[k=v,...]' (스키매틱 쪽 표기와 동일하게 정렬)."""
    name = entry.get("Name")
    if not name:
        return None
    props = entry.get("Properties") or {}
    if not props:
        return canonical_block(name)
    parts = ",".join("%s=%s" % (k, props[k]) for k in sorted(props))
    return canonical_block("%s[%s]" % (name, parts))


def unpack_section(section):
    """(y, [(localIndex, name), ...]) 형태로 섹션의 비공기 블록을 돌려준다."""
    states = section.get("block_states")
    if not states:
        return section.get("Y", 0), []
    palette = states.get("palette") or []
    names = [block_string(p) for p in palette]
    data = states.get("data")
    out = []
    if not data:
        name = names[0] if names else None
        if name and not is_air_block(name):
            out = [(i, name) for i in range(4096)]
        return section.get("Y", 0), out
    bits = max(4, max(0, (len(palette) - 1)).bit_length())
    mask = (1 << bits) - 1
    longs = [v & 0xFFFFFFFFFFFFFFFF for v in data]
    per_long = 64 // bits
    for idx in range(4096):
        li = idx // per_long
        if li >= len(longs):
            break
        shift = (idx % per_long) * bits
        val = (longs[li] >> shift) & mask
        if val >= len(names):
            continue
        name = names[val]
        if name and not is_air_block(name):
            out.append((idx, name))
    return section.get("Y", 0), out


def world_blocks(world_dir, chunks, min_y=-64):
    """chunks: {(cx, cz)} → {(x, y, z): name}"""
    wanted = set(chunks)
    wanted_regions = {(cx >> 5, cz >> 5) for (cx, cz) in wanted}
    world = {}
    for region_file in glob.glob(os.path.join(world_dir, "region", "*.mca")):
        base = os.path.basename(region_file)
        try:
            rx, rz = base.split(".")[1:3]
            rx = int(rx)
            rz = int(rz)
        except ValueError:
            continue
        if (rx, rz) not in wanted_regions:
            continue
        for chunk in iter_region_chunks(region_file):
            cx = chunk.get("xPos")
            cz = chunk.get("zPos")
            if cx is None or cz is None:
                continue
            if (cx, cz) not in wanted:
                continue
            for section in chunk.get("sections") or []:
                sy, blocks = unpack_section(section)
                if not blocks:
                    continue
                for idx, name in blocks:
                    lx = idx & 15
                    lz = (idx >> 4) & 15
                    ly = (idx >> 8) & 15
                    world[(cx * 16 + lx, sy * 16 + ly, cz * 16 + lz)] = name
    return world


def expected_blocks(width, height, length, ids, arr, chunks, origin_y=64):
    origin_x = -(width // 2)
    origin_z = -(length // 2)
    out = {}
    for (cx, cz) in chunks:
        for wx in range(cx * 16, cx * 16 + 16):
            sx = wx - origin_x
            if sx < 0 or sx >= width:
                continue
            for wz in range(cz * 16, cz * 16 + 16):
                sz = wz - origin_z
                if sz < 0 or sz >= length:
                    continue
                for sy in range(height):
                    idx = (sy * length + sz) * width + sx
                    bid = arr[idx]
                    name = ids[bid] if bid < len(ids) else None
                    if is_air_block(name):
                        continue
                    out[(wx, origin_y + sy, wz)] = name
    return out


def main():
    schem_path = sys.argv[1]
    world_dir = sys.argv[2]
    radius = int(sys.argv[3]) if len(sys.argv) > 3 else 1

    width, height, length, ids, arr = load_schematic(schem_path)
    print("schematic %dx%dx%d, palette=%d" % (width, height, length, len(ids)))

    spawn_chunk = (10 >> 4, -90 >> 4)
    chunks = set()
    for dx in range(-radius, radius + 1):
        for dz in range(-radius, radius + 1):
            chunks.add((spawn_chunk[0] + dx, spawn_chunk[1] + dz))
    print("comparing %d chunks around spawn chunk %s" % (len(chunks), spawn_chunk))

    got = world_blocks(world_dir, chunks)
    want = expected_blocks(width, height, length, ids, arr, chunks)
    print("world blocks: %d, expected blocks: %d" % (len(got), len(want)))

    missing = [k for k in want if k not in got]
    extra = [k for k in got if k not in want]
    wrong = [k for k in want if k in got and got[k] != want[k]]
    print("missing=%d extra=%d wrong_material=%d" % (len(missing), len(extra), len(wrong)))
    for label, items in (("missing", missing), ("extra", extra), ("wrong", wrong)):
        for key in items[:8]:
            print("  %s %s want=%s got=%s" % (label, key, want.get(key), got.get(key)))
    ok = not missing and not extra and not wrong
    print("RESULT: %s" % ("MATCH" if ok else "MISMATCH"))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
