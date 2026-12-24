// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>A source's history (HistoryRow.swift; #299, #302): what its read-back does and how far it has got, with its one
/// action. The words for doing nothing and for a source that didn't answer are the source's own.</summary>
static class HistoryRow
{
    /// <param name="bringBack">true = <i>Bring back your history</i>, false = <i>Stop</i>.</param>
    public static StatusRow Of(HistoryFill fill, string idle, string retrying, string help, Action<bool> bringBack, string? fills = null) =>
        new(L10n.T("History"))
        {
            Id = "history",
            Detail = Line(fill, idle, retrying, fills),
            Buttons =
            [
                fill.Status == FillStatus.Running ? new Act(L10n.T("Stop"), () => bringBack(false))
                    : new Act(L10n.T("Bring back your history"), () => bringBack(true)) { Hint = help },
            ],
        };

    public static string Line(HistoryFill fill, string idle, string retrying, string? fills = null)
    {
        var to = fill.To is { } day ? SourceDates.Day(day) : "";
        return fill.Status switch
        {
            FillStatus.Running => L10n.F($"Bringing back readings: back to {to}…"),
            FillStatus.Fills => fills ?? L10n.T("Missing days come back by themselves"),
            FillStatus.Stopped => L10n.T("Stopped: missing days wait for you"),
            FillStatus.Retrying => retrying,
            _ => idle,
        };
    }
}

static class SourceDates
{
    static DateOnly Date(DateTimeOffset d) => DateOnly.FromDateTime(TimeZoneInfo.ConvertTime(d, TimeZoneInfo.Local).DateTime);

    /// <summary>"Mon 16 Nov 2026".</summary>
    public static string Day(DateTimeOffset d) => Clock.NamedDay(Date(d), year: true);

    /// <summary>"Mon 16 Nov, 09:12".</summary>
    public static string Moment(DateTimeOffset d) => $"{Clock.NamedDay(Date(d))}, {Clock.Time(d)}";
}
