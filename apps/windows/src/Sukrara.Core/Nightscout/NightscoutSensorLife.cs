// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;

namespace Sukrara.Core;

/// <summary>The sensor's life from a Nightscout source (contracts/sources/nightscout/sensor-life.json; docs/44 "Person ×
/// Source": Nightscout's sensor life = its <i>Sensor Start</i>): the newest Sensor Start or Sensor Change on the site
/// (not deleted, not after now; at the same time the Sensor Start's) starts the sensor. The site doesn't say how long it
/// lasts, so <see cref="SensorTiming"/>'s defaults apply, and its warm-up rule. Android
/// <c>NsSensorLife</c>.</summary>
public static class NightscoutSensorLife
{
    /// <summary>One sensor as the site says it (epoch s). A new <paramref name="Id"/> = a new sensor.</summary>
    public sealed record Life(string Id, int Start, int WarmupEnd, int End)
    {
        /// <summary>As the card and the alert rules take a sensor.</summary>
        public WearerSensor Sensor => new(Start, End, WarmupEnd);
    }

    const string SensorStart = "Sensor Start";

    /// <summary>What starts a sensor on a site.</summary>
    public static readonly ValueList<string> Events = [SensorStart, "Sensor Change"];

    /// <summary>The sensor <paramref name="site"/>'s documents start at <paramref name="now"/>, null when none does
    /// (life unknown). The Mac's <c>life(site:now:)</c>.</summary>
    public static Life? LifeOf(IEnumerable<JsonElement> site, double now)
    {
        (long T, bool IsStart, string Id)? best = null;
        foreach (var doc in site)
        {
            if (doc.Bool("isValid") == false || doc.String("eventType") is not { } name || !Events.Contains(name)) continue;
            if ((doc.String("identifier") ?? doc.String("_id")) is not { } id) continue;
            if (NightscoutTreatments.Time(doc) is not { } t || t > now || t < 0) continue;
            var isStart = name == SensorStart;
            if (best is { } b && (b.T, b.IsStart).CompareTo((t, isStart)) >= 0) continue;
            best = (t, isStart, id);
        }
        if (best is not { } newest) return null;
        var start = (int)newest.T;
        return new Life(
            newest.Id, start, start + (int)SensorTiming.DefaultWarmup, start + (int)SensorTiming.DefaultWear);
    }

    /// <summary>The state at <paramref name="now"/>, the newest reading at <paramref name="latest"/>
    /// (<see cref="SensorTiming.Phase"/>).</summary>
    public static SensorPhase State(Life life, double? latest, double now) =>
        SensorTiming.Phase(life.Start, life.WarmupEnd, life.End, latest, now);
}
