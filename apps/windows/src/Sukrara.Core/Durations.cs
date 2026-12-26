// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.RegularExpressions;

namespace Sukrara.Core;

/// <summary>THE duration formatter and parser: every user-visible duration goes through here (formats and cases:
/// <c>contracts/settings/durations.json</c>, the same file Android's and the Mac's <c>Durations</c> are tested
/// against). </summary>
public static partial class Durations
{
    /// <summary>In words and settings (notifications, menus, presets, history): "45 min", "1 h", "1 h 30 min", "12 h".
    /// </summary>
    public static string Text(int minutes)
    {
        var m = Math.Max(0, minutes);
        if (m < 60) return $"{m} min";
        return m % 60 == 0 ? $"{m / 60} h" : $"{m / 60} h {m % 60} min";
    }

    /// <summary><see cref="Text(int)"/> of a span in seconds, partial minutes rounded up (time left: "1 min" until it
    /// is over).</summary>
    public static string TextOfSeconds(double seconds) => Text(MinutesLeft(seconds));

    /// <summary>Whole minutes left of <paramref name="seconds"/>, a partial minute counting as one ("1 min" until it is
    /// over).</summary>
    public static int MinutesLeft(double seconds) => ((int)Math.Floor(Math.Max(0, seconds)) + 59) / 60;

    /// <summary>The card's compact convention: "12m", "1h 5m", "3h" (from 6 h whole hours only), "2d" from two days; in
    /// Spanish "12 min", "1 h 5 min", "2 d" (<see cref="DurationWords.Es"/>).</summary>
    public static string Compact(int minutes, DurationWords? words = null)
    {
        var w = words ?? DurationWords.En;
        var m = Math.Max(0, minutes);
        return m switch
        {
            < 60 => w.Minutes(m),
            < 6 * 60 => m % 60 == 0 ? w.Hours(m / 60) : w.HoursMinutes(m / 60, m % 60),
            < 48 * 60 => w.Hours(m / 60),
            _ => w.Days(m / 1440),
        };
    }

    /// <summary>A length in full words for Narrator ("15 minutes", "1 hour", "1 hour, 30 minutes"; Spanish "15
    /// minutos", "1 hora"), so a compact "15m" on screen is never read as metres (Android
    /// <c>spokenLength</c>).</summary>
    public static string Spoken(int minutes, AppLanguage? language = null)
    {
        var es = (language ?? AppLanguage.Current) == AppLanguage.Es;
        var m = Math.Max(0, minutes);
        int h = m / 60, rest = m % 60;
        var hours = es ? h == 1 ? "1 hora" : $"{h} horas" : h == 1 ? "1 hour" : $"{h} hours";
        var mins = es ? rest == 1 ? "1 minuto" : $"{rest} minutos" : rest == 1 ? "1 minute" : $"{rest} minutes";
        return h == 0 ? mins : rest == 0 ? hours : hours + (es ? " y " : ", ") + mins;
    }

    /// <summary>Whether <see cref="Compact"/> is a single unit of 1 ("1m", "1h", "1d"): Spanish says "queda 1 min" but
    /// "quedan 1 h 5 min" (Android <c>Durations.compactQuantity</c>).</summary>
    public static bool CompactIsOne(int minutes)
    {
        var m = Math.Max(0, minutes);
        return m switch
        {
            < 60 => m == 1,
            < 6 * 60 => m == 60,
            < 48 * 60 => m / 60 == 1,
            _ => m / 1440 == 1,
        };
    }

    /// <summary>One unit, rounded down: "45m", from 60 min "20h", from 24 h "13d" (Spanish "45 min", "20 h", "13 d").
    /// </summary>
    public static string Whole(int minutes, DurationWords? words = null)
    {
        var w = words ?? DurationWords.En;
        var m = Math.Max(0, minutes);
        if (m >= 1440) return w.Days(m / 1440);
        if (m >= 60) return w.Hours(m / 60);
        return w.Minutes(m);
    }

    [GeneratedRegex(@"\A([0-9]{1,3}):([0-9]{2})\z")]
    private static partial Regex HourMinute();

    [GeneratedRegex(@"\A(?:([0-9]{1,3}(?:[.,][0-9]+)?)\s*h)?\s*(?:([0-9]{1,4})\s*(?:min|m)?)?\z")]
    private static partial Regex HoursAndMinutes();

    /// <summary>Typed minutes: "45", "45 min", "1h", "1 h 30", "1h 30m", "1:30", "1,5 h" → minutes; null when it isn't
    /// a duration. The caller checks the range.</summary>
    public static int? Parse(string input)
    {
        var s = input.Trim().ToLowerInvariant();
        if (s.Length == 0) return null;
        static int Int(Group g) => int.Parse(g.ValueSpan, CultureInfo.InvariantCulture);
        if (HourMinute().Match(s) is { Success: true } hm)
            return Int(hm.Groups[2]) < 60 ? Int(hm.Groups[1]) * 60 + Int(hm.Groups[2]) : null;
        if (HoursAndMinutes().Match(s) is not { Success: true } m) return null;
        Group hours = m.Groups[1], mins = m.Groups[2];
        if (!hours.Success && !mins.Success) return null;
        var fromHours = hours.Success ? double.Parse(hours.Value.Replace(',', '.'), CultureInfo.InvariantCulture) * 60 : 0;
        return Num.Int(fromHours + (mins.Success ? Int(mins) : 0));
    }
}

/// <summary>The unit words of the card's short durations (<see cref="Durations.Compact"/> / <c>Whole</c>; Android
/// <c>DurationWords</c>): English without spaces ("45m", "1h 5m", "2d"), Spanish with them, SI style ("45 min", "1 h 5
/// min", "2 d"; contracts/settings/durations.json "es").</summary>
public sealed record DurationWords(
    Func<int, string> Minutes, Func<int, string> Hours, Func<int, int, string> HoursMinutes, Func<int, string> Days)
{
    public static readonly DurationWords En = new(m => $"{m}m", h => $"{h}h", (h, m) => $"{h}h {m}m", d => $"{d}d");
    public static readonly DurationWords Es =
        new(m => $"{m} min", h => $"{h} h", (h, m) => $"{h} h {m} min", d => $"{d} d");

    /// <summary>The words of the language the app speaks (<see cref="AppLanguage"/>).</summary>
    public static DurationWords Current => AppLanguage.Current == AppLanguage.Es ? Es : En;
}
