// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Core;

/// <summary>Every clock time Sukrara shows on Windows ("21:08" / "9:08 PM"): the tray, the card, the widgets, the
/// treatments, the graph's hour labels. They follow Windows' time format (Settings › Time &amp; language › Language
/// &amp; region), not the language's default (Android: graph/Clock.kt; shared cases in contracts/graph/clock). THE one
/// place the 24-hour setting is read: nothing else keeps a flag of its own.</summary>
public static class Clock
{
    /// <summary>Where the 24-hour setting comes from in this flow: null = Windows' setting. Tests draw both cycles with
    /// <see cref="WithHour24"/>, which tests running in parallel never see.</summary>
    public static readonly AsyncLocal<Func<bool>?> Hour24Source = new();

    /// <summary>Runs <paramref name="body"/> with the 24-hour setting <paramref name="hour24"/>.</summary>
    public static void WithHour24(bool hour24, Action body)
    {
        var before = Hour24Source.Value;
        Hour24Source.Value = () => hour24;
        try { body(); }
        finally { Hour24Source.Value = before; }
    }

    /// <summary>The 24-hour setting in force.</summary>
    public static bool Hour24 => Hour24Source.Value?.Invoke() ?? Is24(CultureInfo.CurrentCulture);

    /// <summary>The time format a culture has, Windows' own for the current one. The app clears the culture's cached
    /// data when Windows says its formats or its time zone changed, redraws and publishes to the widget
    /// again.</summary>
    static bool Is24(CultureInfo c) => c.DateTimeFormat.ShortTimePattern.Contains('H');

    /// <summary>"21:08" / "9:08 PM" in the setting in force.</summary>
    public static string Time(DateTimeOffset d) => Time(d, Hour24, CultureInfo.CurrentCulture);

    /// <summary>"21:08" / "9:08 PM" in the given hour cycle and locale.</summary>
    public static string Time(DateTimeOffset d, bool hour24, CultureInfo locale, TimeZoneInfo? zone = null)
    {
        // the language's own pattern of that cycle, never the PC's (which may be the other one)
        var own = CultureInfo.GetCultureInfo(locale.Name).DateTimeFormat;
        var pattern = own.ShortTimePattern.Contains('H') == hour24 ? own.ShortTimePattern : hour24 ? "HH:mm" : "h:mm tt";
        return TimeZoneInfo.ConvertTime(d, zone ?? TimeZoneInfo.Local).ToString(pattern, own);
    }

    /// <summary>"12 Oct 2026, 21:08": the locale's medium date and the time.</summary>
    public static string DateTime(DateTimeOffset d)
    {
        var f = CultureInfo.CurrentCulture.DateTimeFormat;
        var pattern = f.ShortDatePattern.TrimStart()[0] switch
        {
            'M' => "MMM d, yyyy",
            'y' => "yyyy MMM d",
            _ => "d MMM yyyy",
        };
        return TimeZoneInfo.ConvertTime(d, TimeZoneInfo.Local).ToString(pattern, f) + ", " + Time(d);
    }

    /// <summary>A minute of the day (0–1439) as a clock time (the fixtures).</summary>
    public static string MinuteOfDay(int m, bool hour24, CultureInfo locale) =>
        Time(DateTimeOffset.FromUnixTimeSeconds(m * 60), hour24, locale, TimeZoneInfo.Utc);

    /// <summary>The graph's day label (a zoomed-out chart): "17 Oct".</summary>
    public static string DayLabel(DateTimeOffset d, CultureInfo? locale = null) =>
        TimeZoneInfo.ConvertTime(d, TimeZoneInfo.Local).ToString("d MMM", locale ?? CultureInfo.CurrentCulture);

    /// <summary>A day by its name, in the order its language puts them: "Wed 23 Dec" / "Wed, Dec 23"; with
    /// <paramref name="full"/> "Wednesday 23 Dec", with <paramref name="year"/> "Wed 23 Dec 2026" (the Mac's
    /// <c>.weekday().day().month()</c>). <paramref name="locale"/>: null = the language the app speaks.</summary>
    public static string NamedDay(DateOnly d, bool full = false, bool year = false, CultureInfo? locale = null)
    {
        var f = locale ?? AppLanguage.Current.Locale;
        var name = full ? "dddd" : "ddd";
        var monthFirst = f.DateTimeFormat.MonthDayPattern.TrimStart().StartsWith('M');
        return d.ToString(
            monthFirst ? year ? $"{name}, MMM d, yyyy" : $"{name}, MMM d" : year ? $"{name} d MMM yyyy" : $"{name} d MMM", f);
    }

    /// <summary>The graph's hour label: "21:00" / "9 PM" (the locale's day period).</summary>
    public static string HourLabel(int h, bool? hour24 = null, CultureInfo? locale = null)
    {
        if (hour24 ?? Hour24) return h.ToString("00", CultureInfo.InvariantCulture) + ":00";
        var f = (locale ?? CultureInfo.CurrentCulture).DateTimeFormat;
        return $"{(h % 12 == 0 ? 12 : h % 12)} {(h < 12 ? f.AMDesignator : f.PMDesignator)}";
    }
}
