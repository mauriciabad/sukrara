// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The event log's lines for what changed the alerts' state (the Android app's <i>Lately</i> history), worded
/// like the app's own lines (the history's side names, <see cref="Durations"/>), so a person can see afterwards why
/// something did or didn't ring. Never a glucose value. The log stays in English.</summary>
static class AlertLog
{
    /// <summary>The side as the history names it ("Low alerts muted for 30 min", Android's <i>Lately</i>).</summary>
    static string Name(AlertSide side) => side switch
    {
        AlertSide.Low => "Low",
        AlertSide.High => "High",
        AlertSide.FallingFast => "Falling fast",
        AlertSide.RisingFast => "Rising fast",
        _ => "No data",
    };

    /// <summary>"Low alerts muted for 30 min".</summary>
    public static string Muted(AlertSide side, int minutes) =>
        $"{Name(side)} alerts muted for {Durations.Text(minutes)}";

    /// <summary>"Low alerts unmuted".</summary>
    public static string Unmuted(AlertSide side) => $"{Name(side)} alerts unmuted";

    /// <summary><i>Repeat less</i>: "Low reminders every 30 min".</summary>
    public static string RemindLess(AlertSide side, int intervalMin) =>
        $"{Name(side)} reminders every {Durations.Text(intervalMin)}";

    /// <summary>"Low reminders as usual".</summary>
    public static string RemindAsUsual(AlertSide side) => $"{Name(side)} reminders as usual";

    /// <summary>Mute all: "All alerts muted for 2 h" / "All alerts muted until you turn it off".</summary>
    public static string AllMuted(DateTimeOffset until, DateTimeOffset now) =>
        until >= Mutes.MuteAllForever
            ? "All alerts muted until you turn it off"
            : $"All alerts muted for {Durations.TextOfSeconds(until.TimeIntervalSince(now))}";

    /// <summary>Mute all turned off.</summary>
    public const string AllUnmuted = "Alerts unmuted";

    /// <summary>A timed Mute all that ran out by itself.</summary>
    public const string AllBack = "Alerts back on";

    /// <summary>A side's Mute / Repeat less ended by the back-in-range margin: "Low back in range: alerts as
    /// usual".</summary>
    public static string Back(AlertSide side) => $"{Name(side)} back in range: alerts as usual";

    /// <summary>#6: this PC watches someone else's readings now: its mutes and Mute all ended.</summary>
    public const string FreshState = "Watching other readings: mutes and Mute all ended";

    /// <summary>#323: the update found files of an earlier version that it couldn't read. No names: the log goes in
    /// reports.</summary>
    public static string SetAside(int files) =>
        $"Update: {files} saved {(files == 1 ? "file" : "files")} couldn't be read, kept beside the history";

    /// <summary>#39: the wearer's very low nobody answered there showed here: "Very low: no response on the wearer's
    /// phone".</summary>
    public static string Escalated(AlertKind kind) => $"{kind.Headline()}: no response on the wearer's phone";

    /// <summary>#39: it was answered there after all.</summary>
    public static string Answered(AlertKind kind) => $"{kind.Headline()}: answered on the wearer's phone";
}
