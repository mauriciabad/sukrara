// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What Sukrara says about having stopped (#321), in Android's words (<i>Sukrara stopped at 3:12</i>).</summary>
static class StopText
{
    public static string Title(StopNews news) => SameDay(news)
        ? L10n.F($"Sukrara stopped at {Clock.Time(news.Stopped)}")
        : L10n.F($"Sukrara stopped on {Clock.DateTime(news.Stopped)}");

    /// <param name="news">The last stop.</param>
    /// <param name="missed">Alerts may have been missed (<c>AppModel.StopNews</c>).</param>
    public static string Text(StopNews news, bool missed)
    {
        // two sentences in English too: Spanish words a time and a date differently
        var back = SameDay(news)
            ? L10n.F($"It has worked again since {Clock.Time(news.Back)}.")
            : L10n.F($"It has been working again since {Clock.DateTime(news.Back)}.");
        return missed ? back + " " + L10n.T("Alerts may have been missed in between.") : back;
    }

    static bool SameDay(StopNews news) => news.Stopped.LocalDateTime.Date == news.Back.LocalDateTime.Date;

    /// <summary>The helper's, once it has stopped trying or Windows can't open Sukrara.</summary>
    public static RestartWords GaveUp => new(
        Title: L10n.T("Sukrara keeps stopping"),
        Text: L10n.T("It opened again by itself several times and stopped each time. Until it works, there is no glucose on the taskbar and no alert will ring on this PC."),
        CannotOpenTitle: L10n.T("Sukrara stopped"),
        CannotOpenText: L10n.T("Windows couldn't open it again. Until it is open, there is no glucose on the taskbar and no alert will ring on this PC."),
        Open: L10n.T("Open Sukrara"), Close: L10n.T("Close"));
}
