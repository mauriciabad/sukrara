#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Check Sukrara's full-area Android Auto layout in a real DHU capture (Python 3.9+, stdlib).

    python3 tools/check/car_display.py screen.png --pane 645 15 1155 954 --layout card

Use the entire main Sukrara pane, including blank space, from an 8-bit RGBA host screenshot. Exclude
Maps and the system rail. Use fresh green or red digits, synthetic history spanning the plot and
default glucose ranges. Compact mode, the narrow side pane and unusually wide side-by-side layouts
have other geometry. Review the reading itself and its legibility separately.

For a release that changes Full area, use a fresh directory outside the checkout.
    python3 tools/check/car_display.py --source-id > "$DIR/source-id.txt"
    # Capture the complete 1920 x 1080 DHU with Maps on the left, synthetic data only.
    # Save card-day.png, card-night.png, large-day.png and large-night.png in DIR.
    python3 tools/check/car_display.py --review "$DIR"
The owner reviews all four whole frames and writes approval.txt in DIR with this line
    I reviewed all four DHU screenshots and approve Full area <review ID>
The checker never writes approval. Set SUKRARA_CAR_REVIEW to DIR for release.py.
"""
import argparse
import hashlib
from pathlib import Path
import struct
import sys
import zlib

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "brand"))
from windows_icon import read_png  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
DHU_PANE = (645, 63, 1155, 954)
# One list for release detection and the reviewed source hash. Keep shared drawing code here,
# while previews, tests, music controls, Compact-only code and unrelated app releases stay independent.
GRAPH = "apps/android/core/graph/src/main/kotlin/app/mauri/sukrara/graph/"
EDITIONS = "contracts/apps/android/editions.json"
RENDER_PATHS = (
    EDITIONS, "apps/android/app/build.gradle.kts",
    "apps/android/auto/build.gradle.kts", "apps/android/auto/src/main", "apps/android/auto/src/full",
    "apps/android/car/src/main/kotlin/app/mauri/sukrara/car/CarModule.kt",
    "apps/android/core/data/src/main/kotlin/app/mauri/sukrara/core/data/settings/CarSettings.kt",
    "apps/android/core/model/src/main/kotlin/app/mauri/sukrara/core/model/CarChoices.kt",
    "apps/android/core/graph/src/main/assets/fonts",
) + tuple(GRAPH + name + ".kt" for name in (
    "AutoText", "CarPane", "CardModel", "CardStyle", "CardWords", "ClockText", "Freshness",
    "GlucoseCard", "GlucoseGraph", "GlucoseStateCard", "Glyphs", "GraphConfig", "GraphText",
    "MiniGraph", "RangeState", "Rings", "Slots", "TrendAngle", "ValueFace", "ValueGlyphs",
))


def source_id(root):
    digest = hashlib.sha256()
    for name in RENDER_PATHS:
        entry = root / name
        files = sorted(entry.rglob("*")) if entry.is_dir() else [entry]
        for path in files:
            if path.is_file():
                digest.update(path.relative_to(root).as_posix().encode() + b"\0")
                digest.update(hashlib.sha256(path.read_bytes()).digest())
    return digest.hexdigest()


def coloured(r, g, b):
    # Saturated glucose colours, including the yellow-green dots just above the tight range.
    return (g - r >= 35 and g - b >= 60) or (r - g >= 70 and r - b >= 65)


def digit_height(pane, w, h):
    """Find two adjacent, aligned glyphs. A single arrow, an outline ring or a heading can't qualify."""
    stride = w + 2  # leave a clear border for the four neighbours
    mask = bytearray(stride * (h * 3 // 5 + 2))
    for y, row in enumerate(pane[:h * 3 // 5], 1):
        for x, (r, g, b, a) in enumerate(struct.iter_unpack("4B", row), 1):
            if a >= 200 and coloured(r, g, b):
                mask[y * stride + x] = 1

    glyphs = []
    for start, pixel in enumerate(mask):
        if not pixel:
            continue
        left = right = start % stride
        top = bottom = start // stride
        ink = 0
        stack = [start]
        mask[start] = 0
        while stack:
            i = stack.pop()
            y, x = divmod(i, stride)
            left, right = min(left, x), max(right, x)
            top, bottom = min(top, y), max(bottom, y)
            ink += 1
            for j in (i - 1, i + 1, i - stride, i + stride):
                if mask[j]:
                    mask[j] = 0
                    stack.append(j)
        height, width = bottom - top + 1, right - left + 1
        if height >= min(w, h) * .06 and .25 * height <= width <= .90 * height and ink >= width * height * .25:
            glyphs.append((left, right, top, height))

    best = 0
    for _, right, top, height in glyphs:
        for x, _, y, other in glyphs:
            if 0 < x - right <= height * .45 and abs(y - top) <= height * .15 and abs(other - height) <= height * .15:
                best = max(best, min(height, other))
    return best


def graph_columns(pane, w, h, layout):
    """Count occupied columns instead of measuring the distance between isolated edge pixels."""
    band, light, dark, dots = ([0] * w for _ in range(4))
    day = night = 0
    for row in pane[h // 2:h * 87 // 100]:  # below the digits, above the time labels
        for x, (r, g, b, a) in enumerate(struct.iter_unpack("4B", row)):
            if a < 200:
                continue
            # The faint green target band has far less chroma than the reading or dots.
            if 10 <= g - r <= 55 and 6 <= g - b <= 55:
                band[x] += 1
                if g > 128:
                    day += 1
                else:
                    night += 1
            elif coloured(r, g, b):
                dots[x] += 1
            elif r < 60 and g < 60 and b < 60:
                dark[x] += 1
            elif r > 205 and g > 205 and b > 205:
                light[x] += 1

    # The card plots coloured samples. The large layout draws a continuous contrasting line.
    series = dots if layout == "card" else (dark if day > night else light)
    columns = [x for x in range(w) if band[x] >= h * .06]
    return len(columns), sum(series[x] >= 2 for x in columns), "day" if day > night else "night"


def check(rows, rect, layout, theme=None):
    left, top, w, h = rect
    if min(left, top) < 0 or min(w, h) <= 0 or left + w > len(rows[0]) // 4 or top + h > len(rows):
        raise ValueError("the pane must be a non-empty rectangle inside the capture")
    pane = [row[left * 4:(left + w) * 4] for row in rows[top:top + h]]
    digits = digit_height(pane, w, h)
    band, series, actual = graph_columns(pane, w, h, layout)
    if theme and band and theme != actual:
        raise ValueError(f"expected a {theme} graph but found {actual}")
    # In 1155 x 954 DHU captures the card and large digits occupy 17–18% and 32% of the short side.
    # Allow roughly a quarter for insets and text variation. The old thumbnail measured 11.5%.
    # The band spans 75–77% of the width. Allow more gaps for discrete dots than a continuous trace.
    return [
        ("digit height", digits, min(w, h), .13 if layout == "card" else .24),
        ("plot width", band, w, .55),
        ("plotted columns", series, w, .35 if layout == "card" else .50),
    ]


def report(metrics):
    passed = True
    for name, count, size, minimum in metrics:
        fraction = count / size
        ok = fraction >= minimum
        print(f"{'PASS' if ok else 'FAIL'} {name} {count}/{size} ({fraction:.1%}, minimum {minimum:.0%})")
        passed &= ok
    return passed


def has_host_context(rows):
    """Reject an app-only render padded to DHU size. The map and system rail must both have visible detail."""
    left, top, width, height = DHU_PANE
    for start, end in ((0, left), (left + width, len(rows[0]) // 4)):
        colours = {tuple(c // 32 for c in row[x:x + 3])
                   for row in rows[top:top + height:12] for x in range(start * 4, end * 4, 12 * 4)}
        if len(colours) < 8:
            return False
    return True


def review(root, folder, require_approval=False):
    """Recompute the evidence in place. The owner attests that these are whole, real host frames."""
    folder = folder.expanduser().resolve()
    if folder.is_relative_to(root.resolve()):
        raise ValueError("keep DHU review files outside the checkout")
    marker = folder / "source-id.txt"
    source = source_id(root)
    if marker.read_text().strip() != source:
        raise ValueError("Android Auto rendering sources changed since capture. Recapture all four frames")
    digest = hashlib.sha256(source.encode())
    for layout in ("card", "large"):
        for theme in ("day", "night"):
            path = folder / f"{layout}-{theme}.png"
            print(path.name)
            if path.stat().st_mtime_ns < marker.stat().st_mtime_ns:
                raise ValueError(f"{path.name} predates source-id.txt")
            data = path.read_bytes()
            if not data.startswith(b"\x89PNG\r\n\x1a\n") or data[16:24] != struct.pack(">II", 1920, 1080):
                raise ValueError(f"{path.name} must be a whole 1920 x 1080 DHU PNG")
            try:
                _, _, rows = read_png(path)
            except (SystemExit, IndexError, TypeError, struct.error, zlib.error) as error:
                raise ValueError(f"{path.name} is not a readable 8-bit RGBA PNG") from error
            if not has_host_context(rows):
                raise ValueError(f"{path.name} is missing the map or Android Auto system rail")
            if not report(check(rows, DHU_PANE, layout, theme)):
                raise ValueError(f"{path.name} fails the Full area size check")
            if path.read_bytes() != data:
                raise ValueError(f"{path.name} changed while being checked")
            digest.update(hashlib.sha256(data).digest())
    review_id = digest.hexdigest()
    if require_approval:
        approval = folder / "approval.txt"
        expected = "I reviewed all four DHU screenshots and approve Full area " + review_id
        if not approval.is_file() or approval.read_text().strip() != expected:
            raise ValueError(f"missing or stale owner approval.txt for review ID {review_id}")
    return review_id


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--source-id", action="store_true", help="fingerprint the current renderer before capturing")
    mode.add_argument("--review", type=Path, metavar="DIR", help="check the four full captures and print their review ID")
    mode.add_argument("capture", type=Path, nargs="?")
    parser.add_argument("--pane", type=int, nargs=4, metavar=("LEFT", "TOP", "WIDTH", "HEIGHT"))
    parser.add_argument("--layout", choices=("card", "large"))
    args = parser.parse_args(argv)
    if args.capture and not (args.pane and args.layout):
        parser.error("a single capture needs --pane and --layout")
    if not args.capture and (args.pane or args.layout):
        parser.error("the release uses a fixed pane and both layouts")
    try:
        if args.source_id:
            print(source_id(ROOT))
        elif args.review:
            print("Review ID", review(ROOT, args.review))
        else:
            _, _, rows = read_png(args.capture)
            return 0 if report(check(rows, args.pane, args.layout)) else 1
    except (OSError, ValueError, IndexError, TypeError, struct.error, zlib.error) as error:
        parser.error(str(error))
    return 0


if __name__ == "__main__":
    sys.exit(main())
