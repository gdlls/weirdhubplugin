"""
METEUS server-list banner, drawn natively at 264x16 (33x2 player-head tiles).

    python tools/motd_banner.py                      # writes the plugin + resources 264x16.png
    python tools/motd_banner.py --preview out.png    # also writes a 4x preview as the client draws it
    python tools/generate_imagemotd.py               # then upload the tiles (only changed ones)

How a 1.21.9+ client draws the 33x2 head MOTD (checked against the 26.3 client):
  * every head is an 8x8 sprite with an 8px advance; the two lines are 9px apart
  * the forced white text shadow repaints each head 1px right/down, so source row 7 is
    repeated (shifted 1px right) in the gap between the lines, and row 15 / column 263 once more
    below / right of the banner
  -> no outline or box edge sits on source row 7; small text stays inside one head row; the
     title's middle bars are centred on row 7 so the repeated row only thickens them.
"""
import argparse
import os
import numpy as np
from PIL import Image

PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

W, H = 264, 16


def hexc(s):
    s = s.lstrip("#")
    return np.array([int(s[i:i + 2], 16) for i in (0, 2, 4)], np.float32)


def mix(a, b, t):
    return a * (1 - t) + b * t


# ----------------------------------------------------------------------------- noise / masks

def value_noise(w, h, sx, sy, seed):
    rng = np.random.default_rng(seed)
    gw, gh = int(w / sx) + 3, int(h / sy) + 3
    grid = rng.random((gh, gw))
    xs, ys = np.arange(w) / sx, np.arange(h) / sy
    x0, y0 = np.floor(xs).astype(int), np.floor(ys).astype(int)
    fx, fy = xs - x0, ys - y0
    fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy)
    a, b = grid[np.ix_(y0, x0)], grid[np.ix_(y0, x0 + 1)]
    c, d = grid[np.ix_(y0 + 1, x0)], grid[np.ix_(y0 + 1, x0 + 1)]
    top = a + (b - a) * fx[None, :]
    bot = c + (d - c) * fx[None, :]
    return top + (bot - top) * fy[:, None]


def fbm(w, h, sx, sy, seed, octaves=3):
    total, amp, norm = 0.0, 1.0, 0.0
    for o in range(octaves):
        total = total + amp * value_noise(w, h, sx / 2 ** o, sy / 2 ** o, seed + 101 * o)
        norm += amp
        amp *= 0.5
    return total / norm


def glyph_mask(rows):
    return np.array([[ch == "#" for ch in r] for r in rows], bool)


def shift(mask, dy=0, dx=0):
    """out[y, x] = mask[y - dy, x - dx] (False/0 outside)."""
    out = np.zeros_like(mask)
    h, w = mask.shape[:2]
    out[max(dy, 0):h + min(dy, 0), max(dx, 0):w + min(dx, 0)] = \
        mask[max(-dy, 0):h + min(-dy, 0), max(-dx, 0):w + min(-dx, 0)]
    return out


def dilate8(mask):
    out = mask.copy()
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            out |= shift(mask, dy, dx)
    return out


# ----------------------------------------------------------------------------- palettes

STONE = [hexc(c) for c in ("#0b0908", "#110e0c", "#171310", "#1d1814", "#241e19", "#2c251e")]
LAVA = [hexc(c) for c in ("#3c0d05", "#6e1806", "#a82a07", "#da480b", "#f86f0f",
                          "#ff981d", "#ffbf38", "#ffe476", "#fff7d2")]
LAVA_T = [0.12, 0.24, 0.35, 0.46, 0.57, 0.67, 0.77, 0.87, 0.95]
OUTLINE = hexc("#140702")


# ----------------------------------------------------------------------------- background

def stone_background(seed=7):
    rng = np.random.default_rng(seed)
    n = fbm(W, H, 5.0, 3.0, seed, 3) * 0.6 + rng.random((H, W)) * 0.4
    xs = np.arange(W)[None, :]
    calm = np.exp(-((xs - 132) / 80.0) ** 2) * 0.14  # quieter behind the logo block
    n = np.clip(n - calm, 0, 1)
    idx = np.digitize(n, [0.30, 0.42, 0.54, 0.66, 0.79])
    img = np.zeros((H, W, 3), np.float32)
    for i, c in enumerate(STONE):
        img[idx == i] = c
    return img


def edge_factor(reach_l=50.0, reach_r=48.0):
    xs = np.arange(W)[None, :].astype(np.float32)
    left = np.clip(1 - xs / reach_l, 0, 1)
    right = np.clip(1 - (W - 1 - xs) / reach_r, 0, 1)
    return np.repeat(np.maximum(left, right), H, axis=0)


def magma_sites(seed):
    """Plate centres: small, crowded plates at the molten edges, big calm plates further in."""
    rng = np.random.default_rng(seed)
    sites = []
    for side in (0, 1):
        x = -3.0
        while x < 62:
            step = 3.2 + x * 0.16  # plates grow with distance from the edge
            for _ in range(max(1, int(round(16 / (step * 0.8))))):
                px = x + rng.uniform(0, step)
                py = rng.uniform(-2, H + 2)
                sites.append((px if side == 0 else W - 1 - px, py))
            x += step
    for _ in range(26):  # sparse plates through the calm middle
        sites.append((rng.uniform(55, W - 55), rng.uniform(-2, H + 2)))
    return np.array(sites, np.float32)


def magma_heat(seed=3):
    """Cracked lava rock: Voronoi plates whose seams glow, hotter and wider towards the edges."""
    sites = magma_sites(seed)
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    d = np.sqrt(((xx[..., None] - sites[:, 0]) * 0.85) ** 2 + (yy[..., None] - sites[:, 1]) ** 2)
    d.sort(axis=-1)
    seam = d[..., 1] - d[..., 0]
    e = edge_factor()
    n = fbm(W, H, 4.0, 3.0, seed + 5, 2)
    width = 0.30 + 2.1 * e ** 1.5
    crack = np.clip(1 - seam / width, 0, 1) ** 0.8 * (0.10 + 0.95 * e ** 1.15) * (0.82 + 0.36 * n)
    # warmth bleeding from the seams into the plates near the edge
    bleed = 0.34 * e ** 1.8 * np.exp(-seam / 1.6) * (0.7 + 0.6 * n)
    # the outermost columns are a molten pool with a few crust islands
    melt = np.clip((e - 0.82) / 0.18, 0, 1) * (0.50 + 0.42 * n) * np.clip(1.35 - seam / 2.2, 0.55, 1.35)
    return np.maximum(np.maximum(crack, bleed), melt)


# faint hairline cracks reaching into the calm middle (like the reference)
HAIRLINES = [
    [(62, 0), (63, 1), (63, 2), (64, 3)],
    [(205, 15), (204, 14), (204, 13), (203, 12)],
    [(120, 15), (121, 14), (121, 13)],
    [(150, 0), (149, 1), (149, 2)],
]
# (x, y, heat): drifting sparks, a hot pixel with a dimmer tail below it
EMBERS = [(31, 1, 0.93), (38, 10, 0.82), (43, 4, 0.74), (26, 6, 0.86), (35, 14, 0.78),
          (229, 2, 0.93), (224, 9, 0.80), (219, 5, 0.72), (234, 13, 0.84), (240, 7, 0.78)]


def paint_heat(img, heat):
    out = img.copy()
    for i, t in enumerate(LAVA_T):
        sel = heat >= t
        if i == 0:
            out[sel] = mix(out[sel], LAVA[0], 0.55)
        elif i == 1:
            out[sel] = mix(out[sel], LAVA[1], 0.85)
        else:
            out[sel] = LAVA[i]
    return out


# ----------------------------------------------------------------------------- title

# Chunky title glyphs: 13 source rows (1..13) -> 14 rendered rows; glyph row 6 (= source row 7)
# is drawn twice by the client, so it sits in the middle of every middle bar.
TITLE_FONT = {
    "M": [
        "#####.......#####",
        "######.....######",
        "#######...#######",
        "########.########",
        "####.#######.####",
        "####..#####..####",
        "####...###...####",
        "####....#....####",
        "####.........####",
        "####.........####",
        "####.........####",
        "####.........####",
        "####.........####",
    ],
    "E": [
        "#############",
        "#############",
        "#############",
        "#############",
        "#####........",
        "#####........",
        "###########..",
        "###########..",
        "#####........",
        "#####........",
        "#############",
        "#############",
        "#############",
    ],
    "T": [
        "#############",
        "#############",
        "#############",
        "#############",
        "....#####....",
        "....#####....",
        "....#####....",
        "....#####....",
        "....#####....",
        "....#####....",
        "....#####....",
        "....#####....",
        "....#####....",
    ],
    "U": [
        "#####....#####",
        "#####....#####",
        "#####....#####",
        "#####....#####",
        "#####....#####",
        "#####....#####",
        "#####....#####",
        "#####....#####",
        "#####....#####",
        "#####....#####",
        "##############",
        "##############",
        ".############.",
    ],
    "S": [
        ".############",
        "#############",
        "#############",
        "#############",
        "#####........",
        "#####........",
        "############.",
        ".############",
        "........#####",
        "........#####",
        "#############",
        "#############",
        "############.",
    ],
}
TITLE_TOP = 1
TITLE_ROWS = {  # source row -> face colour (row 7 is shown twice)
    1: "#fff6c4", 2: "#ffef92", 3: "#ffe46a", 4: "#ffd84e", 5: "#ffcb3c", 6: "#ffbd2e",
    7: "#ffae22", 8: "#ff9f1a", 9: "#ff9014", 10: "#fa8010", 11: "#f0700c", 12: "#e2620a",
    13: "#cc5408",
}
TITLE_GAP = 2


def title_width(text="METEUS", gap=TITLE_GAP):
    return sum(len(TITLE_FONT[c][0]) for c in text) + gap * (len(text) - 1)


def draw_title(img, x0, text="METEUS", gap=TITLE_GAP):
    face = np.zeros((H, W), bool)
    x = x0
    for ch in text:
        g = glyph_mask(TITLE_FONT[ch])
        face[TITLE_TOP:TITLE_TOP + g.shape[0], x:x + g.shape[1]] |= g
        x += g.shape[1] + gap
    col = np.zeros((H, W, 3), np.float32)
    for r, c in TITLE_ROWS.items():
        col[r] = hexc(c)
    up, down = shift(face, 1, 0), shift(face, -1, 0)
    lft, rgt = shift(face, 0, 1), shift(face, 0, -1)
    top_edge, bottom_edge = face & ~up, face & ~down
    left_edge, right_edge = face & ~lft, face & ~rgt
    lit, dark = hexc("#fffbe8"), hexc("#7a2a04")
    col = np.where(top_edge[..., None], mix(col, lit, 0.60), col)
    col = np.where((left_edge & ~top_edge)[..., None], mix(col, lit, 0.22), col)
    col = np.where((right_edge & ~top_edge)[..., None], mix(col, dark, 0.22), col)
    col = np.where((bottom_edge & ~top_edge)[..., None], mix(col, dark, 0.35), col)
    # inner glint: second row under every top edge, a touch brighter
    glint = face & shift(top_edge, 1, 0) & ~bottom_edge
    col = np.where(glint[..., None], mix(col, lit, 0.18), col)
    # 1px extrusion (letter thickness) under the face, then the dark outline
    extr = shift(face, 1, 0) & ~face
    body = face | extr
    ring = dilate8(body) & ~body
    img[ring] = OUTLINE
    img[extr] = hexc("#842f05")
    img[face] = col[face]
    return face, ring


# ----------------------------------------------------------------------------- panel

SMALL_FONT = {
    "A": [".##.", "#..#", "####", "#..#", "#..#"],
    "C": [".###", "#...", "#...", "#...", ".###"],
    "D": ["###.", "#..#", "#..#", "#..#", "###."],
    "E": ["####", "#...", "###.", "#...", "####"],
    "F": ["####", "#...", "###.", "#...", "#..."],
    "H": ["#..#", "#..#", "####", "#..#", "#..#"],
    "K": ["#..#", "#.#.", "##..", "#.#.", "#..#"],
    "N": ["#..#", "##.#", "#.##", "#..#", "#..#"],
    "O": [".##.", "#..#", "#..#", "#..#", ".##."],
    "P": ["###.", "#..#", "###.", "#...", "#..."],
    "R": ["###.", "#..#", "###.", "#.#.", "#..#"],
    "T": ["###", ".#.", ".#.", ".#.", ".#."],
    "U": ["#..#", "#..#", "#..#", "#..#", ".##."],
    "V": ["#...#", "#...#", ".#.#.", ".#.#.", "..#.."],
    "+": ["...", ".#.", "###", ".#.", "..."],
}


def small_text(text, space=3, spacing=1):
    items, x = [], 0
    for ch in text:
        if ch == " ":
            x += space - spacing
            continue
        g = glyph_mask(SMALL_FONT[ch])
        items.append((x, g, ch))
        x += g.shape[1] + spacing
    return items, x - spacing


BOX_TEXT = "UHC + POT + FFA"
BOX_PAD = 3


def panel_width():
    _, w = small_text(BOX_TEXT, space=3)
    return w + 2 * BOX_PAD + 2


def draw_panel(img, x0):
    gold, gold_dk = hexc("#ffcb40"), hexc("#ea981d")
    plus_c, white, white_dk = hexc("#ff9a1c"), hexc("#f5f5f5"), hexc("#cacaca")
    items, tw = small_text(BOX_TEXT, space=3)
    bw = tw + 2 * BOX_PAD + 2
    bx0, bx1, by0, by1 = x0, x0 + bw - 1, 8, 15
    base = img.copy()
    img[by0:by1 + 1, bx0:bx1 + 1] = hexc("#0e0b0a")
    border, border_dk = hexc("#a69c91"), hexc("#4e4741")
    img[by0, bx0 + 1:bx1] = border
    img[by0 + 1:by1, bx0] = border
    img[by0 + 1:by1, bx1] = border_dk
    img[by1, bx0 + 1:bx1] = border_dk
    for cy, cx in ((by0, bx0), (by0, bx1), (by1, bx0), (by1, bx1)):
        img[cy, cx] = base[cy, cx]
    tx, ty = bx0 + 1 + BOX_PAD, 10
    for dx, g, ch in items:
        for yy, xx in zip(*np.nonzero(g)):
            img[ty + yy, tx + dx + xx] = plus_c if ch == "+" else (white if yy < 4 else white_dk)

    items, lw = small_text("RANKED PVP", space=3)
    dash, dgap = 4, 2
    total = lw + 2 * (dash + dgap)
    lx = x0 + (bw - total) // 2
    ly = 1
    tx = lx + dash + dgap
    for dx, g, ch in items:
        for yy, xx in zip(*np.nonzero(g)):
            p = (ly + yy + 1, tx + dx + xx + 1)
            img[p] = mix(img[p], hexc("#000000"), 0.65)
    for dx, g, ch in items:
        for yy, xx in zip(*np.nonzero(g)):
            img[ly + yy, tx + dx + xx] = gold if yy < 3 else gold_dk
    for d in range(dash):
        for px in (lx + d, tx + lw + dgap + d):
            img[ly + 3, px] = mix(img[ly + 3, px], hexc("#000000"), 0.65)
            img[ly + 2, px] = gold_dk
    return bw


# ----------------------------------------------------------------------------- compose

def layout():
    tw, pw = title_width(), panel_width()
    gap = 9
    total = (tw + 2) + gap + pw  # +2: title outline columns
    x0 = (W - total) // 2
    return dict(title_x=x0 + 1, panel_x=x0 + tw + 2 + gap, x0=x0, total=total)


def build():
    img = stone_background()
    heat = magma_heat()
    for line in HAIRLINES:
        for i, (x, y) in enumerate(line):
            heat[y, x] = max(heat[y, x], 0.30 - 0.04 * i)
    for x, y, v in EMBERS:
        heat[y, x] = max(heat[y, x], v)
        if y + 1 < H:
            heat[y + 1, x] = max(heat[y + 1, x], v - 0.30)
    img = paint_heat(img, heat)
    lo = layout()
    draw_title(img, lo["title_x"])
    draw_panel(img, lo["panel_x"])
    return np.clip(np.round(img), 0, 255).astype(np.uint8), lo


def simulate(src):
    """(16, 264, 3) banner -> (18, 265, 4) image as the client composites the 33x2 heads
    (shadow sprite at +1,+1 first, then the head itself, line by line; alpha 0 = not drawn)."""
    out = np.zeros((18, W + 1, 4), np.uint8)
    for line in range(2):
        top = line * 9
        for col in range(33):
            tile = src[line * 8:line * 8 + 8, col * 8:col * 8 + 8]
            for dy, dx in ((1, 1), (0, 0)):
                out[top + dy:top + dy + 8, col * 8 + dx:col * 8 + dx + 8, :3] = tile
                out[top + dy:top + dy + 8, col * 8 + dx:col * 8 + dx + 8, 3] = 255
    return out


def main():
    parser = argparse.ArgumentParser(description="Draw the METEUS 264x16 ImageMOTD banner")
    parser.add_argument("--out", action="append",
                        help="output PNG (repeatable; default: plugin data folder + src/main/resources)")
    parser.add_argument("--preview", help="also write a 4x preview of the in-client rendering")
    args = parser.parse_args()

    arr, _ = build()
    outs = args.out or ["run/plugins/meteus/264x16.png", "src/main/resources/264x16.png"]
    for out in outs:
        path = out if os.path.isabs(out) else os.path.join(PROJECT_ROOT, out)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        Image.fromarray(arr, "RGB").save(path)
        print(f"[+] Banner written: {path}")
    if args.preview:
        sim = simulate(arr)
        bg = np.zeros(sim.shape[:2] + (3,), np.float32) + (24, 26, 31)  # server list background
        a = sim[..., 3:4] / 255.0
        img = Image.fromarray((bg * (1 - a) + sim[..., :3] * a).astype(np.uint8))
        preview_dir = os.path.dirname(os.path.abspath(args.preview))
        if preview_dir:
            os.makedirs(preview_dir, exist_ok=True)
        img.resize((img.size[0] * 4, img.size[1] * 4), Image.NEAREST).save(args.preview)
        print(f"[+] Preview written: {args.preview}")


if __name__ == "__main__":
    main()
