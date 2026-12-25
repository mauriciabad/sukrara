// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Alerts.Tests;

/// <summary>The alert engine's <see cref="SensorWindow"/> decides the warm-up with THE rule
/// (contracts/sensor/life.json), as the card does.</summary>
public sealed class AlertSensorTimingTests
{
    static readonly DateTimeOffset now = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
    static readonly Json life = Contracts.Object("sensor/life.json");

    /// <summary>The fixture's time under <paramref name="key"/>, relative to now.</summary>
    static DateTimeOffset? Time(Json c, string key) => c.Number(key) is { } s ? now.AddSeconds(s) : null;

    [Fact]
    public void WindowWarmsUpLikeTheCard()
    {
        Assert.Equal(life.Number("warmupGraceS"), SensorWindow.WarmupGrace);
        Assert.NotEmpty(life.Array("cases"));
        foreach (var c in life.Array("cases"))
        {
            var start = Time(c, "start")!.Value;
            var w = new SensorWindow(start, start.AddSeconds(SensorTiming.DefaultWear), Time(c, "warmupEnd")!.Value);
            Assert.True(c.Expect.Bool("warming") == w.IsWarmingUp(now, latestReading: Time(c, "latest")), c.Name);
        }
    }

    /// <summary>No data is quiet from the end on, whether readings still come (past its end) or not, and not before it.
    /// </summary>
    [Fact]
    public void WindowIsQuietFromTheEndOn()
    {
        var phases = life.Array("phases").Where(c => c.String("expect") is "past_end" or "active").ToList();
        Assert.NotEmpty(phases);
        foreach (var c in phases)
        {
            var w = new SensorWindow(Time(c, "start")!.Value, Time(c, "end")!.Value, Time(c, "warmupEnd")!.Value);
            Assert.True(
                (c.String("expect") == "past_end") == w.ExpectsNoReading(now, latestReading: Time(c, "latest")), c.Name);
        }
    }
}
