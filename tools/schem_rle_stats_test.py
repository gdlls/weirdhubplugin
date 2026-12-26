"""schem_rle_stats.analyse must report a header-only schematic and real RLE runs accurately."""
import contextlib
import gzip
import io
import os
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import schem_rle_stats


def named(tag, name, payload):
    return bytes([tag]) + len(name).to_bytes(2, "big") + name.encode("utf-8") + payload


def short_tag(name, value):
    return named(2, name, int(value).to_bytes(2, "big", signed=True))


def int_tag(name, value):
    return named(3, name, int(value).to_bytes(4, "big", signed=True))


def main():
    # 1. Dimensions are missing-as-zero, even if BlockData contains a trailing varint byte.
    body = short_tag("Width", 0) + short_tag("Height", 0) + short_tag("Length", 0)
    body += named(7, "BlockData", (1).to_bytes(4, "big") + bytes([0]))
    raw = bytes([10, 0, 0]) + body + bytes([0])
    fd, path = tempfile.mkstemp(suffix=".schem")
    os.close(fd)
    try:
        with gzip.open(path, "wb") as f:
            f.write(raw)
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            schem_rle_stats.analyse(path)
        out = buf.getvalue()
        assert "0 x 0 x 0 = 0 blocks" in out, out
        assert "RLE runs        : 0" in out, out

        # 2. 2x1x2 = 4 blocks: [air, stone, stone, air] -> 3 runs, 50% air
        pal = int_tag("minecraft:air", 0) + int_tag("minecraft:stone", 1)
        body2 = (
            short_tag("Width", 2) + short_tag("Height", 1) + short_tag("Length", 2)
            + named(10, "Palette", pal + bytes([0]))
            + named(7, "BlockData", (5).to_bytes(4, "big") + bytes([0, 1, 1, 0, 0]))
        )
        with gzip.open(path, "wb") as f:
            f.write(bytes([10, 0, 0]) + body2 + bytes([0]))
        buf2 = io.StringIO()
        with contextlib.redirect_stdout(buf2):
            schem_rle_stats.analyse(path)
        out2 = buf2.getvalue()
        assert "2 x 1 x 2 = 4 blocks" in out2, out2
        assert "RLE runs        : 3" in out2, out2
        assert "air blocks      : 2 (50.0%)" in out2, out2
    finally:
        if os.path.exists(path):
            os.remove(path)
    print("schem_rle_stats_test PASSED")


if __name__ == "__main__":
    main()
