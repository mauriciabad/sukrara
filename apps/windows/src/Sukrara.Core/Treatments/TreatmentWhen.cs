// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

public static partial class TreatmentForm
{
    /// <summary>The minutes the <i>min ago</i> row offers.</summary>
    public static readonly ValueList<int> AgoMinutes = [5, 10, 15, 20, 30];

    /// <summary>A day of the calendar, whatever the clock or the time zone.</summary>
    public readonly record struct Day(int Year, int Month, int DayOfMonth)
    {
        /// <summary>The day <paramref name="at"/> (epoch s) falls on in <paramref name="zone"/>.</summary>
        public static Day Of(long at, TimeZoneInfo? zone = null) => Of(DateOnly.FromDateTime(Zone(zone).LocalTime(at)));

        static Day Of(DateOnly d) => new(d.Year, d.Month, d.Day);

        /// <summary>Noon of the day, which no clock change moves.</summary>
        public DateTimeOffset Noon(TimeZoneInfo? zone = null) => Zone(zone).Moments(At(12 * 60))[0];

        /// <summary><paramref name="days"/> later (negative: before).</summary>
        public Day Adding(int days) => Of(new DateOnly(Year, Month, DayOfMonth).AddDays(days));

        internal DateTime At(int minute) => new DateTime(Year, Month, DayOfMonth).AddMinutes(minute);
    }

    /// <summary>The window's day buttons.</summary>
    public enum DayChoice { Now, Today, Yesterday, Other }

    /// <summary>When the entries happened, as the form holds it (the time button; <c>days</c> in treatment-form.json,
    /// Android's <c>Moment</c>): <i>now</i>, which is its own value and no clock time (saved a minute later it is still
    /// now), some minutes before the moment of saving, or a day and a time of it.</summary>
    public sealed record When
    {
        /// <summary>The Mac's <c>When.Pick</c>.</summary>
        public abstract record Picked
        {
            Picked() { }
            public sealed record Now : Picked;
            /// <summary>Minutes before saving, 1 or more.</summary>
            public sealed record Ago(int Minutes) : Picked;
            /// <summary><paramref name="Minute"/> of the day, 0–1439.</summary>
            public sealed record At(Day Day, int Minute) : Picked;
        }

        public Picked Pick { get; init; }

        /// <summary>The time the entry came with (a stored one's, a new reservoir's), epoch s: exact, to the second,
        /// while that minute is the one picked.</summary>
        public long? Own { get; }

        /// <summary><i>Now</i>, or an entry's <paramref name="own"/> time.</summary>
        public When(long? own = null, TimeZoneInfo? zone = null)
        {
            Own = own;
            Pick = own is { } t ? MinuteOf(t, zone) : new Picked.Now();
        }

        public When(Picked pick) => Pick = pick;

        /// <summary>The day and minute <paramref name="t"/> (epoch s) shows as in <paramref name="zone"/>.</summary>
        internal static Picked.At MinuteOf(long t, TimeZoneInfo? zone) =>
            new(Day.Of(t, zone), (int)Zone(zone).LocalTime(t).TimeOfDay.TotalMinutes);

        /// <summary>The entries' time if saved at <paramref name="now"/> (epoch s; <paramref name="now"/> itself within
        /// the current minute); null = later than now, which can't be saved and is never moved to another
        /// day.</summary>
        public long? Resolve(long now, TimeZoneInfo? zone = null)
        {
            switch (Pick)
            {
                case Picked.Ago ago: return now - ago.Minutes * 60L;
                case Picked.At at:
                    if (Own is { } own && MinuteOf(own, zone) == at) return own;
                    var been = Times(at.Day, at.Minute, zone).Where(t => t <= now).ToList();
                    if (been.Count == 0) return null;
                    // in the hour a clock change repeats: the entry's side of it, else the last that has been
                    var side = Own is { } o ? Offset(o, zone) : (int?)null;
                    var same = been.Where(t => Offset(t, zone) == side).ToList();
                    var then = same.Count > 0 ? same[0] : been[^1];
                    return now - then < 60 ? now : then;
                default: return now;
            }
        }

        /// <summary>The picked time is later than <paramref name="now"/>: no save until it is another, or the clock
        /// gets there.</summary>
        public bool Later(long now, TimeZoneInfo? zone = null) => Resolve(now, zone) == null;

        /// <summary>What the window shows: <see cref="Resolve"/>, and a time later than now too.</summary>
        public long Shown(long now, TimeZoneInfo? zone = null) =>
            Resolve(now, zone) ?? (Pick is Picked.At at ? Times(at.Day, at.Minute, zone)[0] : now);

        /// <summary>The day button it is; null = minutes ago, which has its own.</summary>
        public DayChoice? Choice(long now, TimeZoneInfo? zone = null)
        {
            if (Pick is Picked.Now) return DayChoice.Now;
            if (Pick is not Picked.At at) return null;
            var today = Day.Of(now, zone);
            return at.Day == today ? DayChoice.Today
                : at.Day == today.Adding(-1) ? DayChoice.Yesterday : DayChoice.Other;
        }

        /// <summary>The same time on <paramref name="day"/>: its own time of day, <i>now</i>'s the present one, <i>20
        /// min ago</i>'s what it was then.</summary>
        public When Moved(Day day, long now, TimeZoneInfo? zone = null)
        {
            if (Pick is Picked.At at) return this with { Pick = at with { Day = day } };
            var present = MinuteOf(now, zone);
            var then = MinuteOf(Resolve(now, zone) ?? now, zone);
            // ten past midnight, 20 min ago is yesterday's 23:50: today starts at the present time instead
            return this with
            {
                Pick = new Picked.At(day, day == present.Day && then.Day != day ? present.Minute : then.Minute),
            };
        }

        /// <summary>The times <paramref name="minute"/> of <paramref name="day"/> is in <paramref name="zone"/>, in
        /// order: two in the hour a clock change repeats, and the moment it changed for a time the clock
        /// skipped.</summary>
        internal static ValueList<long> Times(Day day, int minute, TimeZoneInfo? zone) =>
            [.. Zone(zone).Moments(day.At(minute)).Select(t => t.ToUnixTimeSeconds())];

        static int Offset(long t, TimeZoneInfo? zone) => Zone(zone).SecondsFromGMT(DateTimeOffset.FromUnixTimeSeconds(t));
    }

    static TimeZoneInfo Zone(TimeZoneInfo? zone) => zone ?? TimeZoneInfo.Local;
}
