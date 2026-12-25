// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>THE sensor-life numbers on Windows: the card's badge and warm-up (Sukrara.Graph <c>SensorLife</c>) and the
/// alert engine's quiet <c>no_data</c> (Sukrara.Alerts <c>SensorWindow</c>) decide with these, so the badge and the
/// alerts never disagree about a warm-up. Every app's tests check them against contracts/sensor/life.json.</summary>
public static class SensorTiming
{
    /// <summary>The warm-up state lasts until the first reading, at most this long past the warm-up's end.</summary>
    public const double WarmupGrace = 15 * 60;

    /// <summary>The warm-up when the sensor doesn't say.</summary>
    public const double DefaultWarmup = 60 * 60;

    /// <summary>The wear length when the sensor doesn't say: 15 days.</summary>
    public const double DefaultWear = 15 * 86400;

    /// <summary>Warming up at <paramref name="now"/> (unix s): the sensor started (<paramref name="start"/>), no
    /// reading since its start (<paramref name="latest"/> = the newest reading's time, null = none) and not more than
    /// <see cref="WarmupGrace"/> past the warm-up's end.</summary>
    public static bool Warming(double start, double warmupEnd, double? latest, double now) =>
        now >= start && now < warmupEnd + WarmupGrace && (latest is not { } l || l < start);

    /// <summary>A sensor past its end has ended once its newest reading is older than this: the age from which it no
    /// longer alerts.</summary>
    public const double StoppedAfter = 15 * 60;

    /// <summary>The sensor's phase at <paramref name="now"/> (all unix s): it ends when its readings stop, not at its
    /// end.
    /// <paramref name="latest"/> = the newest reading's time (one from before <paramref name="start"/> is the sensor's
    /// before); <paramref name="endedAt"/> = when the source said it ended (null = it doesn't say), true until a newer
    /// reading comes. Without that, from <paramref name="end"/> on it is past its end while the newest reading is at
    /// most <see cref="StoppedAfter"/> old. <paramref name="sourceStart"/> = when the source started: no reading since
    /// is no news of the sensor, so its readings get the same time from there to come (null = it has long been
    /// running).</summary>
    public static SensorPhase Phase(
        double start, double warmupEnd, double end, double? latest, double now, double? endedAt = null,
        double? sourceStart = null)
    {
        var newest = latest >= start ? latest : null;
        if (endedAt is { } e && (newest is not { } n || n <= e)) return SensorPhase.Ended;
        if (now < end) return Warming(start, warmupEnd, latest, now) ? SensorPhase.Warming : SensorPhase.Active;
        var heard = newest is { } a && sourceStart is { } b ? Math.Max(a, b) : newest ?? sourceStart;
        return now - heard <= StoppedAfter ? SensorPhase.PastEnd : SensorPhase.Ended;
    }
}

/// <summary>What a sensor is doing (#343, contracts/sensor/life.json <c>phases</c>): <c>PastEnd</c> = past its end, its
/// readings still come.</summary>
public enum SensorPhase { Warming, Active, Ended, [Raw("past_end")] PastEnd }
