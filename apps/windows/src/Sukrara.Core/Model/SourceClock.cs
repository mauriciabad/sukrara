// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>This PC's clock against its source's (#353; Android <c>GlucoseHubImpl.noteClock</c>, #50).</summary>
public static class SourceClock
{
    /// <summary>A reading stamped further ahead of this PC's clock than this is dropped: it would look fresh for too
    /// long. </summary>
    public const double Tolerance = 300;

    /// <summary>How far this PC's clock is behind, when that is why the newest reading is dropped. Both must say so:
    /// the reading is dated after now, and the service's own time (<paramref name="ahead"/>: its answer's <c>Date</c>
    /// header less this PC's time) is ahead too. One entry with a wrong date, or an uploader whose clock is fast, says
    /// nothing about this PC. Null: it isn't behind, or the service didn't say its time.</summary>
    public static double? Behind(double? ahead, DateTimeOffset? newest, DateTimeOffset now) =>
        ahead > Tolerance && newest is { } n && n.TimeIntervalSince(now) > Tolerance ? ahead : null;

    /// <summary>A clock found behind, and when: how far it still is after the person (or Windows) moved it, without
    /// asking anyone.</summary>
    /// <param name="Behind">Seconds.</param>
    /// <param name="Now">What the clock said then.</param>
    /// <param name="Monotonic">On the clock that never jumps (null = not known: it counts as not moved).</param>
    public sealed record Seen(double Behind, DateTimeOffset Now, double? Monotonic)
    {
        /// <summary>How far behind it is at <paramref name="now"/>; null = it is right again.</summary>
        public double? Left(DateTimeOffset now, double? monotonic)
        {
            var moved = Monotonic is { } was && monotonic is { } m ? now.TimeIntervalSince(Now) - (m - was) : 0;
            var left = Behind - moved;
            return left > Tolerance ? left : null;
        }
    }
}
