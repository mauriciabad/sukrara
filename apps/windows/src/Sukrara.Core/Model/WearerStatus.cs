// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The wearer's source status as a follower keeps it (#265, PROTOCOL-v2 "Source status",
/// contracts/sources/status.json). Unknown values are kept as sent and shown as unknown.</summary>
/// <param name="Src">Where the wearer's phone gets the glucose, a sources.json id.</param>
/// <param name="St">How that is going.</param>
/// <param name="At">When the phone said it, the event's <c>created_at</c>.</param>
/// <param name="Sensor">The sensor family when the phone reads it itself.</param>
/// <param name="Until">LibreView's maintenance end, epoch s.</param>
/// <param name="Every">The most seconds to the phone's next sign of life.</param>
public sealed record WearerStatus(
    string Src, string St, int At, string? Sensor = null, int? Until = null, int Every = WearerStatus.EveryDefault)
{
    public const int EveryDefault = 300;
    public const int EveryMin = 60;
    public const int EveryMax = 3600;
    /// <summary>How late past <c>2 × every</c> a phone still counts as heard (status.json <c>grace_s</c>).</summary>
    public const int Grace = 120;

    /// <summary>The states that bring readings (status.json <c>fine</c>).</summary>
    public static readonly ValueSet<string> Fine = ["live", "late", "connecting", "warmingUp"];

    /// <summary>Every <c>st</c> of status.json <c>states</c>.</summary>
    public static readonly ValueSet<string> States =
    [
        .. Fine, "noReadings", "bluetoothOff", "twoApps", "scanNeeded", "pairAgain", "needsThem", "ended", "noSensor",
        "monitoringStopped", "clockBehind", "appMissing", "appUnreachable", "appRefused", "noNewReadings", "offline",
        "unreachable", "signedOut", "rateLimited", "actionNeeded", "notShared", "stopped", "maintenance",
        "notificationAccess", "pumpOutOfRange", "pumpAppQuiet", "pumpAppChanged", "dexcomAccess", "dexcomMissing",
        "dexcomQuiet", "dexcomChanged",
    ];

    /// <summary>The sources a wearer shares from (status.json <c>sources</c>).</summary>
    public static readonly ValueList<string> Sources =
        ["sensor", "phoneApp", "nightscout", "libreLinkUp", "miniMed", "dexcomApp", "dexcomShare"];

    /// <summary>A known state that says why nothing comes.</summary>
    public bool Problem => States.Contains(St) && !Fine.Contains(St);

    /// <summary><paramref name="every"/> as a follower uses it: missing = 300, clamped to 60…3600.</summary>
    public static int EveryOf(int? every) => Math.Clamp(every ?? EveryDefault, EveryMin, EveryMax);

    /// <summary>The wearer's phone is connected (status.json <c>connected</c>): heard (<paramref name="heardAt"/>,
    /// epoch s; null = never) within <c>2 × every + 120</c> s of <paramref name="now"/>.</summary>
    public static bool Connected(int? heardAt, int? every, int now) => now - heardAt <= 2 * EveryOf(every) + Grace;

    /// <summary>When the wearer's phone was last heard: the newest of the newest reading's time and the status's, never
    /// later than now. null = never.</summary>
    public static int? Heard(int? reading, WearerStatus? status, int now) =>
        (reading, status?.At) switch
        {
            ({ } a, { } b) => Math.Min(Math.Max(a, b), now),
            var (a, b) => (a ?? b) is { } one ? Math.Min(one, now) : null,
        };
}

/// <summary>What a follower says when the wearer's readings don't come (status.json <c>reasons</c>).</summary>
public abstract record WearerQuiet
{
    WearerQuiet() { }

    /// <summary>The wearer's phone isn't heard: <paramref name="Since"/> = when it last was (epoch s), null = never.
    /// </summary>
    public sealed record Silent(double? Since) : WearerQuiet;

    /// <summary>The phone is connected (heard at <paramref name="HeardAt"/>) and its source says why nothing comes, or
    /// (a fine or unknown state) its readings simply haven't arrived here.</summary>
    public sealed record Source(WearerStatus Status, double HeardAt) : WearerQuiet;

    /// <summary>The reason for <paramref name="status"/> at <paramref name="now"/> with the phone last heard at
    /// <paramref name="heardAt"/> (epoch s).</summary>
    public static WearerQuiet Of(WearerStatus? status, int? heardAt, int now) =>
        status != null && heardAt is { } heard && WearerStatus.Connected(heard, status.Every, now)
            ? new Source(status, heard) : new Silent(heardAt);

    /// <summary>The no-data alert's headline context (status.json <c>alert</c>, copy.json <c>why</c>): <c>phone</c>
    /// when not heard, <c>maintenance</c> for LibreView's, the source's id for another problem, null for a fine or
    /// unknown state. </summary>
    public string? Alert => this switch
    {
        Source { Status.Problem: false } => null,
        Source { Status.St: "maintenance" } => "maintenance",
        Source { Status.Src: var src } when WearerStatus.Sources.Contains(src) => src,
        _ => "phone",
    };
}
