# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The screenshots: nothing but the real screens, moving. Each is [(a screen's name, ms)], or one name for a picture that stands still.

A list or a search shows the first one of a listing, and a place that shows no movement its first screen: both are chosen for that."""
import day

HOLD = ["%03d" % t for t in range(4, 100, 8)]
RANGES = ("high", "veryhigh", "xh", "veryhigh", "high", "in", "low", "verylow", "low", "in")


def whole_day(opens):
    """the day on one page, from the minute it opens with round to it again"""
    minutes = ["day-%04d" % m for m in day.minutes()]
    at = minutes.index("day-%04d" % opens)
    return [(n, 60 if i else 1400) for i, n in enumerate(minutes[at:] + minutes[:at])]


def logged(name):
    """an amount, held until it is logged"""
    return ([(name + "-hold-" + t, 70) for t in HOLD] + [(name + "-sending-1", 250), (name + "-sending-2", 250)] +
            [("%s-logged-%d" % (name, i), 450) for i in range(4)])


APP = {
    "tour": [("look-now", 1700), ("look-graph-3", 700), ("look-graph-6", 700), ("look-graph-12", 900), ("look-graph-24", 1600), ("look-range-7", 1300),
             ("look-range-14", 700), ("look-range-30", 1100), ("look-avg-30", 1700)],
    "log": [("log-now", 1300), ("log-list", 800), ("log-amount-0", 600), ("log-amount-1", 900)] + logged("log") + [("log-after", 1900)],
    "alert": [("low-alert", 1600), ("low-amount", 1000)] + logged("low") + [("low-after", 1600), ("low-before", 1200)] + [("low-flash", 230), ("low-alert", 230)] * 3,
    "ranges": [("now" if n == "in" else "now-" + n, 1000) for n in RANGES],
    "night": [("night-now", 1600), ("night-graph-12", 1400), ("night-range", 1300), ("night-list", 1100), ("night-amount", 1100)],
}
ONE_PAGE = {  # the first Pebble's app
    "day": whole_day(16 * 60 + 25),
    "hours": [("hours-0940-3", 1700), ("hours-0940-2", 1200), ("hours-0940-1", 1700), ("hours-0940-2", 1200)],
    "ranges": [("range-" + n, 1000) for n in RANGES],
    "alert": [("low-alert", 1800), ("day-1110", 1000), ("day-1130", 1000), ("low-over", 1600), ("low-before", 1200)],
    "night": "night-now",
}
FACE = {
    "ranges": [(n, 1000) for n in RANGES],
    "alerts": [("lowring", 1500), ("treated", 1300), ("fall", 1500), ("pump", 1300), ("highring", 1500), ("allmuted", 1300)],
    "old": "old",
}
HILLS = dict(FACE, day=whole_day(10 * 60 + 15), night="day-0170")
TILT = dict(FACE, day=whole_day(8 * 60), night="high-night")


def of(app, watch):
    """{a screenshot's name: its screens}"""
    return ONE_PAGE if app == "app" and watch == "aplite" else {"app": APP, "hills": HILLS, "tilt": TILT}[app]
