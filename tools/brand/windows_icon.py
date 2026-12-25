#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Sukrara's icon as Windows wants it, one file with every size (Python 3 alone, on any computer).

From the Mac's master (assets/brand/sukrara/macos/AppIcon-1024.png), without the margin that macOS wants around it: a Windows icon fills
its square, and 16 pixels have none to give away.

  python3 -I tools/brand/windows_icon.py      → assets/brand/sukrara/windows/Sukrara.ico
"""
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
BRAND = os.path.join(ROOT, "assets", "brand", "sukrara")
MASTER, OUT = os.path.join(BRAND, "macos", "AppIcon-1024.png"), os.path.join(BRAND, "windows", "Sukrara.ico")
# what the taskbar, the Start menu, the title bar and the Explorer ask for, at 100 to 200 %
SIZES = (16, 20, 24, 32, 40, 48, 64, 256)
# the tile in the master (Apple's grid: 824 of 1024), with a little of its shadow
CROP = (92, 92, 932, 932)


def read_png(path):
    """(width, height, rows of RGBA bytes) of an 8-bit RGBA picture."""
    data = open(path, "rb").read()
    at, packed, size = 8, b"", None
    while at < len(data):
        n, kind = struct.unpack(">I4s", data[at:at + 8])
        body = data[at + 8:at + 8 + n]
        if kind == b"IHDR":
            w, h, depth, colour, _, _, laced = struct.unpack(">IIBBBBB", body)
            if (depth, colour, laced) != (8, 6, 0):
                raise SystemExit("%s isn't 8-bit RGBA" % path)
            size = w, h
        elif kind == b"IDAT":
            packed += body
        at += 12 + n
    w, h = size
    raw, stride, rows, before = zlib.decompress(packed), w * 4, [], bytearray(w * 4)
    for y in range(h):
        how, row = raw[y * (stride + 1)], bytearray(raw[y * (stride + 1) + 1:(y + 1) * (stride + 1)])
        for i in range(stride):
            a, b = row[i - 4] if i >= 4 else 0, before[i]
            if how == 1:
                row[i] = row[i] + a & 255
            elif how == 2:
                row[i] = row[i] + b & 255
            elif how == 3:
                row[i] = row[i] + (a + b >> 1) & 255
            elif how == 4:
                c = before[i - 4] if i >= 4 else 0
                pa, pb, pc = abs(b - c), abs(a - c), abs(a + b - 2 * c)
                row[i] = row[i] + (a if pa <= pb and pa <= pc else b if pb <= pc else c) & 255
        rows.append(bytes(row))
        before = row
    return w, h, rows


def shrink(rows, crop, size):
    """The crop as `size` x `size` RGBA: each pixel is the mean of what it covers, by its share and its opacity."""
    left, top, right, bottom = crop
    step = (right - left) / size

    def cover(start, n):
        lo, hi = start + n * step, start + (n + 1) * step
        return [(i, min(hi, i + 1) - max(lo, i)) for i in range(int(lo), min(int(hi) + 1, start + int(size * step) + 1)) if min(hi, i + 1) > max(lo, i)]

    across, out = [cover(left, x) for x in range(size)], bytearray()
    for y in range(size):
        lines = [(rows[i], share) for i, share in cover(top, y)]
        for cells in across:
            r = g = b = a = whole = 0.0
            for row, down in lines:
                for i, share in cells:
                    weight, o = share * down, row[i * 4 + 3]
                    whole += weight
                    weight *= o
                    a += weight
                    r += row[i * 4] * weight
                    g += row[i * 4 + 1] * weight
                    b += row[i * 4 + 2] * weight
            out += bytes((round(r / a), round(g / a), round(b / a), round(a / whole)) if a else (0, 0, 0, 0))
    return bytes(out)


def png(pixels, size):
    def part(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))

    rows = b"".join(b"\0" + pixels[y * size * 4:(y + 1) * size * 4] for y in range(size))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)) + part(
        b"IDAT", zlib.compress(rows, 9)) + part(b"IEND", b"")


def bitmap(pixels, size):
    """The older form, which every part of Windows reads: rows from the bottom, blue first, and an empty mask behind."""
    rows = [pixels[y * size * 4:(y + 1) * size * 4] for y in reversed(range(size))]
    colours = b"".join(bytes((r[i + 2], r[i + 1], r[i], r[i + 3])) for r in rows for i in range(0, size * 4, 4))
    mask = bytes((size + 31) // 32 * 4 * size)
    return struct.pack("<IiiHHIIiiII", 40, size, size * 2, 1, 32, 0, len(colours) + len(mask), 0, 0, 0, 0) + colours + mask


def main():
    _, _, rows = read_png(MASTER)
    pictures = []
    for size in SIZES:
        pixels = shrink(rows, CROP, size)
        pictures.append(png(pixels, size) if size == 256 else bitmap(pixels, size))
    at, entries = 6 + 16 * len(SIZES), b""
    for size, picture in zip(SIZES, pictures):
        entries += struct.pack("<BBBBHHII", size % 256, size % 256, 0, 0, 1, 32, len(picture), at)
        at += len(picture)
    with open(OUT, "wb") as f:
        f.write(struct.pack("<HHH", 0, 1, len(SIZES)) + entries + b"".join(pictures))
    print("%s: %s px, %d kB" % (os.path.relpath(OUT, ROOT), ", ".join(map(str, SIZES)), at // 1000))


if __name__ == "__main__":
    main()
