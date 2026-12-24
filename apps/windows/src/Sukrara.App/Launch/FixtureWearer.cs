// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The made-up wearer of a <c>Fixture</c> launch (debug builds only; FixtureFollower.swift): a seeded day of
/// readings, a sensor mid-life and two treatments. No socket and no file: the data is built in memory.</summary>
static class FixtureWearer
{
    public static CardData Card(DateTimeOffset at)
    {
        var now = (double)at.ToUnixTimeSeconds();
        var start = now - 6 * 86400;
        return new CardData
        {
            Readings = RealisticSynthetic.Readings(now - 60, days: 7),
            Marks =
            [
                new GraphMark(now - 1500, "rapid", 4.5, Id: "fixture-1"),
                new GraphMark(now - 1320, "carbs", 45, Id: "fixture-2"),
            ],
            Sensor = new SensorInfo(start, start + 14 * 86400, start + 3600),
            Now = now,
        };
    }
}
#endif
