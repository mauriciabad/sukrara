// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Testing;

/// <summary>A clock tests set and advance. <paramref name="steady"/>: it also has the clock that never jumps
/// (<see cref="Monotonic"/>), as a PC does.</summary>
public sealed class FakeClock(DateTimeOffset? start = null, bool steady = false) : TimeSource
{
    readonly Lock gate = new();
    DateTimeOffset now = start ?? DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
    double? passed = steady ? 1000 : null;
    double slept;

    public DateTimeOffset Now { get { lock (gate) return now; } }
    public double? Monotonic { get { lock (gate) return passed; } }
    public double? Asleep { get { lock (gate) return slept; } }

    public void Advance(double seconds)
    {
        lock (gate)
        {
            now = now.AddingTimeInterval(seconds);
            passed += seconds;
        }
    }

    /// <summary>The person (or Windows) sets the clock forward by <paramref name="seconds"/>: no time passes.</summary>
    public void SetForward(double seconds)
    {
        lock (gate) now = now.AddingTimeInterval(seconds);
    }

    /// <summary>The PC sleeps for <paramref name="seconds"/>: the clock goes on, nothing runs.</summary>
    public void Sleep(double seconds)
    {
        lock (gate)
        {
            Advance(seconds);
            slept += seconds;
        }
    }
}
