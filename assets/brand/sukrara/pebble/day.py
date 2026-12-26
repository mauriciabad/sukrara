# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""One made-up day of glucose and treatments: what the watches show in frames.py, and what the banners carry on past the watch."""
import math

# minute of the day: mg/dL, joined by half a cosine. It ends as it begins, so that the day goes round
KNOTS = [(0, 150), (75, 106), (170, 170), (290, 86), (420, 112), (460, 118), (525, 238), (570, 202), (628, 124), (715, 98), (790, 104),
         (862, 206), (905, 186), (990, 116), (1050, 104), (1112, 57), (1158, 112), (1230, 124), (1325, 262), (1395, 190), (1440, 150)]
TREATMENTS = [(450, "rapid", 4.5), (462, "carbs", 45), (780, "rapid", 6), (792, "carbs", 60), (1093, "carbs", 15), (1225, "rapid", 5),
              (1235, "carbs", 55), (1320, "rapid", 2.5)]
QUIET = (22 * 60 + 30, 7 * 60)  # Quiet Time, when the faces and the app are dark


def quiet(minute):
    return minute >= QUIET[0] or minute < QUIET[1]


def glucose(minute):
    m = minute % 1440
    for (m0, v0), (m1, v1) in zip(KNOTS, KNOTS[1:]):
        if m <= m1:
            v = v0 + (v1 - v0) * (1 - math.cos(math.pi * (m - m0) / (m1 - m0))) / 2
            return v + 1.6 * math.sin(m / 11.0) + 1.1 * math.sin(m / 4.3)
    raise AssertionError(minute)


def minutes():
    """The day's pictures on a face: every 5 minutes, at night every 10."""
    return [m for m in range(0, 1440, 5) if not quiet(m) or m % 10 == 0]
