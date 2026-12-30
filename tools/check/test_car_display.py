#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Synthetic host panes for the Android Auto size check. Run python3 tools/check/test_car_display.py."""
import contextlib
import io
import os
from pathlib import Path
import struct
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import car_display  # noqa: E402


PANE = (50, 10, 200, 160)


def screenshot(layout="card", night=False, height=28, width=150, trace=True):
    """A pair of 1s, a ring, a header and a plot. Everything is relative to the pane."""
    green, red = (69, 232, 125), (198, 28, 42)
    dark, light = (24, 28, 31), (238, 243, 237)
    background, ink = (dark, light) if night else (light, dark)
    rows = [bytearray(bytes((*background, 255)) * 280) for _ in range(180)]

    def paint(x, y, w, h, color):
        start = (PANE[0] + x) * 4
        for row in rows[PANE[1] + y:PANE[1] + y + h]:
            row[start:start + w * 4] = bytes((*color, 255)) * w

    # Other app + rail, neutral text and a green metric ring must never qualify as digits.
    paint(-50, 0, 50, 160, green)
    paint(200, 0, 30, 160, red)
    for i in range(8):
        paint(-50, i * 12, 12, 12, (32 * i, 0, 0))
        paint(200, i * 12, 12, 12, (0, 32 * i, 0))
    paint(10, 5, 96, 10, ink)
    paint(145, 22, 42, 42, green)
    paint(149, 26, 34, 34, background)
    for i in range(2):
        paint(10 + i * (height // 2 + 3), 24, height // 2, height, red if night else green)
    paint(20, 98, width, 30, (34, 61, 47) if night else (223, 246, 229))
    if trace:
        if layout == "card":
            for x in range(0, width - 2, 4):
                paint(20 + x, 111, 3, 3, green)
        else:
            paint(20, 111, width, 3, ink)
    return rows


class CarDisplayTest(unittest.TestCase):
    def failures(self, layout="card", **kwargs):
        metrics = car_display.check(screenshot(layout, **kwargs), PANE, layout)
        return [name for name, count, size, minimum in metrics if count / size < minimum]

    def test_both_layouts_by_day_and_night(self):
        for night in (False, True):
            self.assertEqual(self.failures(night=night), [])
            self.assertEqual(self.failures("large", night=night, height=50), [])

    def test_each_layout_has_its_own_minimum_digit_size(self):
        self.assertEqual(self.failures("large", height=28), ["digit height"])
        self.assertEqual(self.failures(height=18), ["digit height"])
        self.assertEqual(self.failures(height=0), ["digit height"])

    def test_tiny_graph_fails_even_with_big_digits(self):
        self.assertEqual(self.failures(width=65), ["plot width", "plotted columns"])

    def test_green_band_without_readings_fails(self):
        self.assertEqual(self.failures(trace=False), ["plotted columns"])
        self.assertEqual(self.failures("large", height=50, night=True, trace=False), ["plotted columns"])

    def test_wrong_crop_rejected(self):
        for rect in [(0, 0, 0, 140), (-1, 0, 200, 140), (50, 10, 240, 160), (50, 30, 200, 160)]:
            with self.assertRaises(ValueError):
                car_display.check(screenshot(), rect, "card")

    def test_padding_is_not_host_evidence(self):
        rows = screenshot()
        with patch.object(car_display, "DHU_PANE", PANE):
            self.assertTrue(car_display.has_host_context(rows))
            for row in rows:
                row[250 * 4:] = bytes(30 * 4)
            self.assertFalse(car_display.has_host_context(rows))

    def test_command_reports_each_failure_and_exits_nonzero(self):
        with patch.object(car_display, "read_png", return_value=(280, 180, screenshot(height=18, width=40))):
            with contextlib.redirect_stdout(io.StringIO()) as output:
                status = car_display.main(["host.png", "--layout", "card", "--pane", *map(str, PANE)])
        self.assertEqual(status, 1)
        self.assertIn("FAIL digit height 18/160", output.getvalue())
        self.assertIn("FAIL plot width 40/200", output.getvalue())


class ReviewTest(unittest.TestCase):
    """Only tiny synthetic frames in a disposable directory. No real source or review record is used."""

    def setUp(self):
        private = tempfile.TemporaryDirectory()
        self.addCleanup(private.cleanup)
        self.repo = Path(private.name) / "repo"
        self.folder = Path(private.name) / "review"
        self.folder.mkdir()
        self.source = self.repo / car_display.GRAPH / "CarPane.kt"
        self.source.parent.mkdir(parents=True)
        self.source.write_text("test renderer")
        self.marker = self.folder / "source-id.txt"
        self.marker.write_text(car_display.source_id(self.repo))
        for layout in ("card", "large"):
            for theme in ("day", "night"):
                name = f"{layout}-{theme}.png"
                (self.folder / name).write_bytes(b"\x89PNG\r\n\x1a\n" + bytes(8) + struct.pack(">II", 1920, 1080) + name.encode())
        self.frame = self.folder / "card-day.png"
        self.approval = self.folder / "approval.txt"

    def review(self, require=True, height=None, reverse=False):
        def decode(path):
            layout, theme = path.stem.split("-")
            return 1920, 1080, screenshot(layout, (theme == "night") != reverse, height or (50 if layout == "large" else 28))

        with patch.object(car_display, "read_png", decode), patch.object(car_display, "DHU_PANE", PANE), \
                contextlib.redirect_stdout(io.StringIO()):
            return car_display.review(self.repo, self.folder, require_approval=require)

    def test_owner_approval_is_bound_to_the_source_and_all_four_files(self):
        review_id = self.review(require=False)
        self.assertFalse(self.approval.exists())
        with self.assertRaisesRegex(ValueError, "approval"):
            self.review()
        self.approval.write_text("I reviewed all four DHU screenshots and approve Full area " + review_id)
        self.assertEqual(self.review(), review_id)
        last = self.folder / "large-night.png"
        last.write_bytes(last.read_bytes() + b"changed")
        with self.assertRaisesRegex(ValueError, "stale owner"):
            self.review()
        self.source.write_text("new renderer")
        with self.assertRaisesRegex(ValueError, "sources changed"):
            self.review(require=False)

    def test_missing_old_or_cropped_capture(self):
        os.utime(self.frame, (1, 1))
        with self.assertRaisesRegex(ValueError, "predates"):
            self.review(require=False)
        self.frame.write_bytes(b"\x89PNG\r\n\x1a\n" + bytes(8) + struct.pack(">II", 1155, 954))
        with self.assertRaisesRegex(ValueError, "1920 x 1080"):
            self.review(require=False)
        self.frame.unlink()
        with self.assertRaises(FileNotFoundError):
            self.review(require=False)

    def test_no_review_id_for_tiny_digits_or_wrong_theme(self):
        with self.assertRaisesRegex(ValueError, "size check"):
            self.review(require=False, height=18)
        with self.assertRaisesRegex(ValueError, "expected a day graph"):
            self.review(require=False, reverse=True)

    def test_reject_evidence_in_the_checkout(self):
        with self.assertRaisesRegex(ValueError, "outside"):
            car_display.review(self.repo, self.repo / "screenshots")


if __name__ == "__main__":
    unittest.main()
