#!/usr/bin/env python3
"""Generate legacy launcher PNG icons (API 24/25) for the MMT Portal Android app."""
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "res")

BG1 = (0x1F, 0x4A, 0x7A)
BG2 = (0x0B, 0x12, 0x1C)
ACCENT = (0x4E, 0xA1, 0xFF)
ACCENT_SOFT = (0xA9, 0xD4, 0xFF)
WHITE = (0xE6, 0xED, 0xF5)
MUTED = (0x93, 0xA4, 0xB8)
GREEN = (0x35, 0xC4, 0x8D)

MASTER = 576
SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def clamp(v, lo=0.0, hi=1.0):
    return lo if v < lo else (hi if v > hi else v)


def mix(a, b, t):
    return tuple(a[i] + (b[i] - a[i]) * t for i in range(3))


def blend(dst, src, a):
    return tuple(dst[i] * (1 - a) + src[i] * a for i in range(3))


def seg_dist(px, py, ax, ay, bx, by):
    vx, vy = bx - ax, by - ay
    wx, wy = px - ax, py - ay
    denom = vx * vx + vy * vy
    t = 0.0 if denom == 0 else clamp((wx * vx + wy * vy) / denom)
    dx, dy = px - (ax + t * vx), py - (ay + t * vy)
    return (dx * dx + dy * dy) ** 0.5


def circle_alpha(px, py, cx, cy, r, scale):
    d = ((px - cx) ** 2 + (py - cy) ** 2) ** 0.5 - r
    return clamp(0.5 - d * scale)


def seg_alpha(px, py, ax, ay, bx, by, half, scale):
    d = seg_dist(px, py, ax, ay, bx, by) - half
    return clamp(0.5 - d * scale)


def render_master():
    S = MASTER
    rows = []
    # glyph geometry (normalized to [-0.5, 0.5], y down)
    cx, cy = 0.0, 0.035
    nodes = [(0.0, -0.235, WHITE), (-0.235, 0.225, WHITE), (0.235, 0.225, GREEN)]
    for j in range(S):
        row = bytearray()
        py = (j + 0.5) / S - 0.5
        for i in range(S):
            px = (i + 0.5) / S - 0.5
            # rounded square SDF
            hw = hh = 0.5
            rad = 0.215
            qx = abs(px) - (hw - rad)
            qy = abs(py) - (hh - rad)
            ax, ay = max(qx, 0.0), max(qy, 0.0)
            d = (ax * ax + ay * ay) ** 0.5 + min(max(qx, qy), 0.0) - rad
            a = clamp(0.5 - d * S)
            if a <= 0:
                row += b"\x00\x00\x00\x00"
                continue
            t = clamp((px + py + 1.0) / 2.0)
            col = mix(BG1, BG2, t * t)
            # subtle top-left glow
            gd = ((px + 0.25) ** 2 + (py + 0.3) ** 2) ** 0.5
            ga = clamp(0.22 - gd * 0.45) * 0.35
            col = blend(col, (0x6F, 0xB2, 0xFF), ga)
            # lines
            for nx, ny, _ in nodes:
                la = seg_alpha(px, py, cx, cy, nx, ny, 0.026, S)
                if la > 0:
                    col = blend(col, MUTED, la * 0.9)
            # outer nodes
            for nx, ny, nc in nodes:
                na = circle_alpha(px, py, nx, ny, 0.074, S)
                if na > 0:
                    col = blend(col, nc, na)
            # center hub
            ca = circle_alpha(px, py, cx, cy, 0.112, S)
            if ca > 0:
                col = blend(col, ACCENT, ca)
            sa = circle_alpha(px, py, cx, cy, 0.042, S)
            if sa > 0:
                col = blend(col, ACCENT_SOFT, sa)
            row += bytes((int(clamp(col[0], 0, 255)), int(clamp(col[1], 0, 255)),
                          int(clamp(col[2], 0, 255)), int(round(a * 255))))
        rows.append(row)
    return rows


def downsample(rows, size):
    f = MASTER // size
    out = []
    for j in range(size):
        row = bytearray()
        for i in range(size):
            r = g = b = a = 0
            for dy in range(f):
                src = rows[j * f + dy]
                base = i * f * 4
                for dx in range(f):
                    p = base + dx * 4
                    r += src[p]
                    g += src[p + 1]
                    b += src[p + 2]
                    a += src[p + 3]
            n = f * f
            row += bytes((r // n, g // n, b // n, a // n))
        out.append(row)
    return out


def write_png(path, size, rows):
    raw = b"".join(b"\x00" + bytes(r) for r in rows)

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = (b"\x89PNG\r\n\x1a\n"
           + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress(raw, 9))
           + chunk(b"IEND", b""))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


def main():
    master = render_master()
    for dens, size in SIZES.items():
        path = os.path.join(RES, "mipmap-" + dens, "ic_launcher.png")
        write_png(path, size, downsample(master, size))
        print("wrote", path)


if __name__ == "__main__":
    main()
