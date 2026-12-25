// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Swift's <c>Task.sleep</c>, which counts the time the computer is asleep. .NET's timers stand still while the
/// PC sleeps: a source that waits with <c>Task.Delay</c> asks minutes late after a night.</summary>
public static class Sleep
{
    /// <summary>The longest single delay (s): a wait that ended while the PC slept is over at most this long after it
    /// wakes.</summary>
    public const double Step = 15;

    static readonly TimeSource clock = new SystemClock();

    /// <summary>Waits <paramref name="seconds"/>, the time asleep too.</summary>
    /// <exception cref="OperationCanceledException"><paramref name="stop"/> ended it.</exception>
    public static Task For(double seconds, CancellationToken stop) =>
        For(seconds, () => clock.Monotonic!.Value, Task.Delay, stop);

    /// <summary>The same over any clock that never jumps (<paramref name="now"/>, s) and any
    /// <paramref name="delay"/>.</summary>
    internal static async Task For(
        double seconds, Func<double> now, Func<TimeSpan, CancellationToken, Task> delay, CancellationToken stop)
    {
        stop.ThrowIfCancellationRequested();
        var end = now() + seconds;
        while (end - now() is > 0 and var left)
            await delay(TimeSpan.FromSeconds(Math.Min(left, Step)), stop).ConfigureAwait(false);
    }
}
