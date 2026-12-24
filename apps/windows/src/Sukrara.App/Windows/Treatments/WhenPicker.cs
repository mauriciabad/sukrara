// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using When = Sukrara.Core.TreatmentForm.When;

namespace Sukrara.App;

/// <summary>The words of the time button at the end of the title line: <i>Now</i>, <i>20 min ago</i>, <i>Today
/// 14:05</i>, <i>Yesterday 23:10</i> or <i>Mon 26 Oct 14:05</i> (with the year when it is another).</summary>
static class WhenButton
{
    /// <summary>Minutes ago, and any time in the last hour, count from <paramref name="now"/>.</summary>
    public static string Label(When when, DateTimeOffset now)
    {
        if (when.Pick is When.Picked.Now) return L10n.T("Now");
        var nowS = now.ToUnixTimeSeconds();
        var at = when.Shown(nowS);
        if ((nowS - at) / 60 is > 0 and < 60 and var ago)
        {
            var words = L10n.F($"{Durations.Text((int)ago)} ago");
            return char.ToUpper(words[0], AppLanguage.Current.Locale) + words[1..]; // "hace 20 min" inside a sentence
        }
        var time = Clock.Time(DateTimeOffset.FromUnixTimeSeconds(at));
        switch (new When(at).Choice(nowS))
        {
            case TreatmentForm.DayChoice.Today: return L10n.F($"Today {time}");
            case TreatmentForm.DayChoice.Yesterday: return L10n.F($"Yesterday {time}");
            default:
                var day = TreatmentForm.Day.Of(at);
                var name = Clock.NamedDay(
                    new DateOnly(day.Year, day.Month, day.DayOfMonth), year: day.Year != TreatmentForm.Day.Of(nowS).Year);
                return $"{name} {time}";
        }
    }
}

/// <summary>What the time unfolded in the window decides (#315; Android's <c>MomentPicker</c>): <i>Now · Today ·
/// Yesterday · Other day</i>, and under it the minutes ago (<i>Now</i>), or the time of that day, with the day's own
/// field for <i>Other day</i>. The control has the same name in the windows.</summary>
static class WhenPicker
{
    /// <summary>The entry's time once <paramref name="choice"/> is pressed.</summary>
    public static When Picked(TreatmentForm.DayChoice choice, When when, long now)
    {
        var today = TreatmentForm.Day.Of(now);
        switch (choice)
        {
            case TreatmentForm.DayChoice.Now: return when with { Pick = new When.Picked.Now() };
            case TreatmentForm.DayChoice.Today: return when.Moved(today, now);
            case TreatmentForm.DayChoice.Yesterday: return when.Moved(today.Adding(-1), now);
            default:
                // the entry's own day; a new one starts at the first day without a button
                var own = new When(when.Own);
                return when.Moved(
                    own.Choice(now) == TreatmentForm.DayChoice.Other && own.Pick is When.Picked.At at
                        ? at.Day : today.Adding(-2),
                    now);
        }
    }

    /// <summary>The words around the minutes' buttons: "… min ago", "Hace … min".</summary>
    public static (string Before, string After) AgoWords()
    {
        const string minutes = "…";
        var words = L10n.F($"{minutes} min ago").Split(minutes); /* duration-ok: the words around the minutes' own buttons */
        return (words[0].Trim(), words[^1].Trim());
    }
}
