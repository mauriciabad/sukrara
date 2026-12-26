// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Swift's <c>Date</c> on <see cref="DateTimeOffset"/>: seconds as a double, exact to the microsecond (a
/// double can't tell apart less than that today).</summary>
public static class Dates
{
    extension(DateTimeOffset d)
    {
        /// <summary>Epoch seconds.</summary>
        public double TimeIntervalSince1970 => Seconds(d.UtcTicks - DateTimeOffset.UnixEpoch.UtcTicks);

        public double TimeIntervalSince(DateTimeOffset other) => Seconds(d.UtcTicks - other.UtcTicks);

        public DateTimeOffset AddingTimeInterval(double seconds) => d.AddTicks(Ticks(seconds));

        /// <summary>The moment <paramref name="seconds"/> after the epoch, in UTC.</summary>
        public static DateTimeOffset FromTimeIntervalSince1970(double seconds) =>
            DateTimeOffset.UnixEpoch.AddTicks(Ticks(seconds));
    }

    extension(TimeZoneInfo zone)
    {
        /// <summary>The zone's offset at a moment, in seconds.</summary>
        public int SecondsFromGMT(DateTimeOffset at) => (int)zone.GetUtcOffset(at).TotalSeconds;

        /// <summary>The clock time in the zone at epoch second <paramref name="t"/>.</summary>
        public DateTime LocalTime(long t) => TimeZoneInfo.ConvertTime(DateTimeOffset.FromUnixTimeSeconds(t), zone).DateTime;

        /// <summary>The moments the zone's clock shows <paramref name="local"/>, in order: two in the hour a clock
        /// change repeats, and the moment it changed for a time the clock skipped.</summary>
        public ValueList<DateTimeOffset> Moments(DateTime local)
        {
            local = DateTime.SpecifyKind(local, DateTimeKind.Unspecified);
            // the next whole minute, until the clock is past the ones it skipped
            while (zone.IsInvalidTime(local))
                local = local.AddTicks(TimeSpan.TicksPerMinute - local.Ticks % TimeSpan.TicksPerMinute);
            return zone.IsAmbiguousTime(local)
                ? [.. zone.GetAmbiguousTimeOffsets(local).OrderDescending().Select(o => new DateTimeOffset(local, o))]
                : [new DateTimeOffset(local, zone.GetUtcOffset(local))];
        }
    }

    static double Seconds(long ticks) =>
        ticks / TimeSpan.TicksPerSecond + ticks % TimeSpan.TicksPerSecond / (double)TimeSpan.TicksPerSecond;

    static long Ticks(double seconds)
    {
        var whole = Math.Floor(seconds);
        return (long)whole * TimeSpan.TicksPerSecond
            + Num.Long((seconds - whole) * 1e6) * TimeSpan.TicksPerMicrosecond;
    }
}
