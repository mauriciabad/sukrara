// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The wearer's source in the follower's words, with this PC's clock (WearerQuietText.swift).</summary>
static class WearerQuietText
{
    /// <summary>The follower's reason for <paramref name="quiet"/> (#265, contracts/sources/status.json
    /// <c>reasons</c>): "last heard" as the card writes a time, LibreView maintenance's end as the clock writes it.
    ///</summary>
    public static (string Title, string Body) Reason(WearerQuiet quiet, double now, AppLanguage? language = null) =>
        new StatusWords(language).Reason(quiet, time: t => Freshness.TimeText(t, now), until: Time);

    /// <summary>An epoch-s time as the clock writes it (LibreView maintenance's end).</summary>
    public static string Time(int t) => Clock.Time(DateTimeOffset.FromUnixTimeSeconds(t));

    /// <summary>Settings' rows for the wearer's source (Following and Source): <i>Their source</i> with how it is
    /// doing, and <i>Sensor</i> when the wearer's phone reads it itself; null before the first status.</summary>
    public static (string Source, string? State, string? Sensor)? Rows(
        WearerStatus? status, AppLanguage? language = null)
    {
        if (status == null) return null;
        var words = new StatusWords(language);
        return (words.Name(status.Src) ?? status.Src, words.State(status, Time), StatusWords.Sensor(status.Sensor));
    }
}
