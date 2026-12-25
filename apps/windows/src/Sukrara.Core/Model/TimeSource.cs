// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;

namespace Sukrara.Core;

/// <summary>The time source. Everything that compares against "now" (staleness, alert timers, snoozes) takes a
/// <see cref="TimeSource"/>, so tests drive time with a fake instead of sleeping.</summary>
public interface TimeSource
{
    DateTimeOffset Now { get; }
    /// <summary>A clock that never jumps, in seconds (null = none): how much time really passed, also when <c>Now</c>
    /// was set back.</summary>
    double? Monotonic => null;
    /// <summary>How long the PC has slept in all since it started, in seconds (null = not known).</summary>
    double? Asleep => null;
}

/// <summary>Wall-clock time.</summary>
public sealed class SystemClock : TimeSource
{
    public DateTimeOffset Now => DateTimeOffset.Now;

    /// <summary>The time since Windows started: counts on while the PC sleeps, never moved by a clock change.</summary>
    public double? Monotonic => Environment.TickCount64 / 1e3;

    /// <summary>The unbiased interrupt time doesn't count the time asleep, the time since the start does.</summary>
    public double? Asleep =>
        OperatingSystem.IsWindows() && QueryUnbiasedInterruptTime(out var awake)
            ? Math.Max(0, Environment.TickCount64 / 1e3 - awake / 1e7) : null;

    [DllImport("kernel32.dll")]
    static extern bool QueryUnbiasedInterruptTime(out ulong unbiasedTime);
}
