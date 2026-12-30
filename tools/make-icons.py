#!/usr/bin/env python3
"""Generate TapeLens app icons as PNGs (pure stdlib, no image libraries).

Run: python3 tools/make-icons.py
Writes measure-camera/icons/icon-192.png, icon-512.png, icon-maskable-512.png
"""

import math
import os
import struct
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
OUT_DIR = os.path.join(HERE, "..", "measure-camera", "icons")
ANDROID_RES = os.path.join(HERE, "..", "android", "app", "src", "main", "res")

# Android launcher densities -> pixel size
DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

BG = (11, 18, 32)
CYAN = (76, 224, 255)
MINT = (124, 255, 178)
WHITE = (234, 246, 255)


def new_canvas(size):
    return [[(0, 0, 0, 0) for _ in range(size)] for _ in range(size)]


def inside_rounded_rect(x, y, x0, y0, x1, y1, r):
    if x < x0 or x > x1 or y < y0 or y > y1:
        return False
    cx = min(max(x, x0 + r), x1 - r)
    cy = min(max(y, y0 + r), y1 - r)
    return (x - cx) ** 2 + (y - cy) ** 2 <= r * r


def blend(px, color, alpha=1.0):
    r, g, b, a = px
    cr, cg, cb = color
    na = alpha + a / 255.0 * (1 - alpha)
    if na <= 0:
        return (0, 0, 0, 0)
    nr = (cr * alpha + r * (a / 255.0) * (1 - alpha)) / na
    ng = (cg * alpha + g * (a / 255.0) * (1 - alpha)) / na
    nb = (cb * alpha + b * (a / 255.0) * (1 - alpha)) / na
    return (int(round(nr)), int(round(ng)), int(round(nb)), int(round(na * 255)))


def fill_rounded(canvas, color, radius_ratio, inset_ratio=0.0):
    size = len(canvas)
    pad = size * inset_ratio
    r = size * radius_ratio
    for y in range(size):
        for x in range(size):
            # supersample 2x2 for smooth edges
            hits = 0
            for sx in (0.25, 0.75):
                for sy in (0.25, 0.75):
                    if inside_rounded_rect(x + sx, y + sy, pad, pad, size - pad, size - pad, r):
                        hits += 1
            if hits:
                canvas[y][x] = blend(canvas[y][x], color, hits / 4.0)


def draw_line(canvas, x0, y0, x1, y1, width, color, alpha=1.0):
    """Anti-aliased thick line by distance-to-segment."""
    size = len(canvas)
    half = width / 2.0
    minx, maxx = int(max(0, min(x0, x1) - half - 1)), int(min(size - 1, max(x0, x1) + half + 1))
    miny, maxy = int(max(0, min(y0, y1) - half - 1)), int(min(size - 1, max(y0, y1) + half + 1))
    dx, dy = x1 - x0, y1 - y0
    seg_len2 = dx * dx + dy * dy or 1e-9
    for y in range(miny, maxy + 1):
        for x in range(minx, maxx + 1):
            for sx in (0.25, 0.75):
                for sy in (0.25, 0.75):
                    px, py = x + sx, y + sy
                    t = ((px - x0) * dx + (py - y0) * dy) / seg_len2
                    t = min(1.0, max(0.0, t))
                    cx, cy = x0 + t * dx, y0 + t * dy
                    d = math.hypot(px - cx, py - cy)
                    if d <= half:
                        cov = min(1.0, half - d + 0.5)
                        canvas[y][x] = blend(canvas[y][x], color, alpha * cov / 4.0 * 4.0 * 0.25 * 4.0)


def draw_triangle(canvas, p0, p1, p2, color, alpha=1.0):
    size = len(canvas)
    minx = int(max(0, min(p[0] for p in (p0, p1, p2)) - 1))
    maxx = int(min(size - 1, max(p[0] for p in (p0, p1, p2)) + 1))
    miny = int(max(0, min(p[1] for p in (p0, p1, p2)) - 1))
    maxy = int(min(size - 1, max(p[1] for p in (p0, p1, p2)) + 1))

    def sign(a, b, c):
        return (a[0] - c[0]) * (b[1] - c[1]) - (b[0] - c[0]) * (a[1] - c[1])

    for y in range(miny, maxy + 1):
        for x in range(minx, maxx + 1):
            hits = 0
            for sx in (0.25, 0.75):
                for sy in (0.25, 0.75):
                    p = (x + sx, y + sy)
                    d1 = sign(p, p0, p1)
                    d2 = sign(p, p1, p2)
                    d3 = sign(p, p2, p0)
                    neg = (d1 < 0) or (d2 < 0) or (d3 < 0)
                    pos = (d1 > 0) or (d2 > 0) or (d3 > 0)
                    if not (neg and pos):
                        hits += 1
            if hits:
                canvas[y][x] = blend(canvas[y][x], color, alpha * hits / 4.0)


def write_png(path, canvas):
    size = len(canvas)
    raw = bytearray()
    for row in canvas:
        raw.append(0)
        for (r, g, b, a) in row:
            raw += bytes((r, g, b, a))

    def chunk(tag, data):
        return (struct.pack(">I", len(data)) + tag + data
                + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF))

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)
    print(f"wrote {path} ({len(png)} bytes)")


def build(size, rounded, glyph_scale, path):
    c = new_canvas(size)
    S = size
    fill_rounded(c, BG, 0.20 if rounded else 0.0, 0.0)

    # Glyph box, centred: a vertical measuring line with end caps plus ruler ticks.
    g = S * glyph_scale
    # ticks sit only on the left, so nudge the whole glyph right to look centred
    cx = S / 2 + g * 0.10
    top = S / 2 - g * 0.46
    bottom = S / 2 + g * 0.46
    lw = max(2.0, S * 0.028)

    # vertical line
    draw_line(c, cx, top, cx, bottom, lw, CYAN)

    # arrow heads (both ends) pointing outward
    a = g * 0.15
    draw_triangle(c, (cx, top - a * 0.55), (cx - a * 0.72, top + a * 0.5), (cx + a * 0.72, top + a * 0.5), CYAN)
    draw_triangle(c, (cx, bottom + a * 0.55), (cx - a * 0.72, bottom - a * 0.5), (cx + a * 0.72, bottom - a * 0.5), CYAN)

    # ruler ticks to the left of the line
    tick_x0 = cx - g * 0.44
    for i, frac in enumerate((0.0, 0.25, 0.5, 0.75, 1.0)):
        y = top + (bottom - top) * frac
        long_tick = i % 2 == 0
        tx1 = cx - g * (0.17 if long_tick else 0.27)
        draw_line(c, tick_x0, y, tx1, y, max(2.0, S * 0.019), MINT)

    write_png(path, c)


def main():
    os.makedirs(OUT_DIR, exist_ok=True)
    build(192, True, 0.92, os.path.join(OUT_DIR, "icon-192.png"))
    build(512, True, 0.92, os.path.join(OUT_DIR, "icon-512.png"))
    # maskable: full bleed, glyph inside the 80% safe zone
    build(512, False, 0.62, os.path.join(OUT_DIR, "icon-maskable-512.png"))

    # Android launcher icons (legacy mipmaps: no dependency on adaptive-icon XML)
    for density, size in DENSITIES.items():
        folder = os.path.join(ANDROID_RES, f"mipmap-{density}")
        os.makedirs(folder, exist_ok=True)
        build(size, False, 0.80, os.path.join(folder, "ic_launcher.png"))


if __name__ == "__main__":
    main()
