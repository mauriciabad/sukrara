// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Set days (contracts/pump/README.md "Set days"; cases/days.json).</summary>
public static class PumpDays
{
    /// <summary>The pump's day of <paramref name="t"/> (epoch day): a day starts <paramref name="dayStartMin"/> after
    /// local midnight (THE night window's end).</summary>
    public static long DayOf(long t, int dayStartMin, TimeZoneInfo zone)
    {
        var at = zone.LocalTime(t);
        var day = EpochDay(at.Year, at.Month, at.Day);
        return at.Hour * 60 + at.Minute < dayStartMin ? day - 1 : day;
    }

    /// <summary>Days left: the type's days − the days since it went in (day 0); 0 on the due day, below 0
    /// late.</summary>
    public static int Left(long start, int lifeDays, long now, int dayStartMin, TimeZoneInfo zone) =>
        lifeDays - (int)(DayOf(now, dayStartMin, zone) - DayOf(start, dayStartMin, zone));

    /// <summary>The day (epoch day) a set that went in at <paramref name="start"/> is due: day 0 +
    /// <paramref name="lifeDays"/>.</summary>
    public static long Due(long start, int lifeDays, int dayStartMin, TimeZoneInfo zone) =>
        DayOf(start, dayStartMin, zone) + lifeDays;

    public static CareLevel Level(int left) =>
        left < 0 ? CareLevel.Error : left == 0 ? CareLevel.Warning : CareLevel.Ok;

    /// <summary>"3d", "0d", "−1d".</summary>
    public static string Text(int left) => (left < 0 ? PumpAmount.Minus : "") + $"{Math.Abs(left)}d";

    /// <summary>The day (epoch day) the set and the sensor are both due (contracts/pump/README.md "Set days",
    /// cases/days.json <c>sameDay</c>): the set's due day (day 0 + <paramref name="lifeDays"/>) is the pump day the
    /// sensor ends, and that day is today or later; null = another day, or one of them unknown.</summary>
    public static long? SameDay(
        long? start, int? lifeDays, long? sensorEnd, long now, int dayStartMin, TimeZoneInfo zone)
    {
        if (start is not { } s || lifeDays is not { } days || sensorEnd is not { } end) return null;
        var due = Due(s, days, dayStartMin, zone);
        return due == DayOf(end, dayStartMin, zone) && due >= DayOf(now, dayStartMin, zone) ? due : null;
    }

    /// <summary>Days since 1970-01-01 of a civil date.</summary>
    internal static long EpochDay(int y, int m, int d) =>
        new DateOnly(y, m, d).DayNumber - DateOnly.FromDateTime(DateTime.UnixEpoch).DayNumber;
}

/// <summary>A part's time left (contracts/pump/README.md "Time left"; cases/timeleft.json). Its text is
/// <see cref="Durations.Whole"/> of the minutes, like the sensor badge ("2d", "5h", "30m").</summary>
public static class PumpTimeLeft
{
    public const long BatteryLookbackS = 72 * 3600;
    public const long BatteryMinSpanS = 6 * 3600;

    /// <summary>Seconds: the sooner of <paramref name="units"/> at <paramref name="dailyUnits"/> a day and the part's
    /// own end; null = neither known.</summary>
    public static long? Insulin(double? units, double? dailyUnits, long? ownEnd, long now)
    {
        var used = units is { } u && dailyUnits is > 0 and { } daily ? Num.Long(u * 86_400 / daily) : (long?)null;
        var ends = ownEnd - now;
        return used is { } a && ends is { } b ? Math.Max(0, Math.Min(a, b))
            : (used ?? ends) is { } left ? Math.Max(0, left) : null;
    }

    /// <summary>Seconds: from the recent drop (<paramref name="readings"/>: time, %), else <paramref name="typicalH"/>
    /// × the level; null while charging.</summary>
    public static long? Battery(IEnumerable<(long T, double Pct)> readings, long now, bool charging, double? typicalH)
    {
        if (charging) return null;
        var recent = readings.Where(r => r.T >= now - BatteryLookbackS && r.T <= now).OrderBy(r => r.T).ToList();
        if (recent.Count == 0) return null;
        var last = recent[^1];
        var rise = 0;
        for (var i = 1; i < recent.Count; i++)
            if (recent[i].Pct > recent[i - 1].Pct + 1) rise = i;
        var first = recent[rise];
        var span = last.T - first.T;
        double left;
        if (span >= BatteryMinSpanS && first.Pct > last.Pct) left = last.Pct * span / (first.Pct - last.Pct);
        else if (typicalH is { } h) left = h * 3600 * last.Pct / 100;
        else return null;
        return Math.Max(0, Num.Long(left) - (now - last.T));
    }
}
