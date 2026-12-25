// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>The device's clock as last seen, to tell a clock set back (the person changed the time) from time passing:
/// what the engine keeps then moves back with it, so a repeat, a Mute or no data stays as far away as it was.</summary>
public sealed class ClockWatch(DateTimeOffset? lastNow = null)
{
    /// <summary>A backward jump smaller than this (NTP corrections) is ignored.</summary>
    public const double Tolerance = 60;

    /// <summary>The newest time seen (kept across launches: a clock set back while the app was closed is noticed too).
    /// </summary>
    public DateTimeOffset? LastNow { get; private set; } = lastNow;

    /// <summary><see cref="LastNow"/> on the monotonic clock; not kept (that clock starts again with the PC).</summary>
    double? lastMonotonic;

    /// <summary>Notes <paramref name="now"/> at <paramref name="monotonic"/> (s, null = unknown) and returns how far
    /// the clock was set back (0 = not): exactly when the monotonic clock says how much time passed since the last
    /// call, else as if none had (what was due then comes at most that long later).</summary>
    public double Observe(DateTimeOffset now, double? monotonic)
    {
        var passed = monotonic >= lastMonotonic ? monotonic - lastMonotonic : null;
        if (monotonic != null) lastMonotonic = monotonic;
        if (LastNow is not { } last)
        {
            LastNow = now;
            return 0;
        }
        var back = last.Adding(passed ?? 0).TimeIntervalSince(now);
        if (passed != null || back > Tolerance || now > last) LastNow = now;
        return back > Tolerance ? back : 0;
    }
}

static class KeptTimes
{
    /// <summary>This time <paramref name="seconds"/> later, exact to the tick: a clock set back must land every kept
    /// time where it was, not a microsecond past now. A time no calendar holds is the last one it does (a damaged file
    /// must never stop the alerts).</summary>
    public static DateTimeOffset Adding(this DateTimeOffset t, double seconds)
    {
        var by = (long)Num.Rounded(Math.Clamp(seconds * TimeSpan.TicksPerSecond, -4e18, 4e18));
        return new DateTimeOffset(
            Math.Clamp(t.UtcTicks + by, DateTime.MinValue.Ticks, DateTime.MaxValue.Ticks), TimeSpan.Zero);
    }

    /// <summary>This time moved back by <paramref name="delta"/> (a clock set back); <c>MuteAllForever</c>
    /// stays.</summary>
    public static DateTimeOffset ShiftedBack(this DateTimeOffset t, double delta) =>
        t >= Mutes.MuteAllForever ? t : t.Adding(-delta);
}
