// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>A stretch of time on one side of a group (SPEC §1 "Episodes"): it starts when a kind of the side matches
/// and ends once nothing of the side has matched for the hold time (the kind's repeat, at least 5 min).</summary>
public sealed record Episode
{
    [JsonPropertyName("side")] public required AlertSide Side { get; init; }
    [JsonPropertyName("start")] public required DateTimeOffset Start { get; init; }
    /// <summary>The kind matching now (or last).</summary>
    [JsonPropertyName("kind")] public required AlertKind Kind { get; init; }
    /// <summary>The condition held at the last evaluation, and when it last did.</summary>
    [JsonPropertyName("isOn")] public required bool IsOn { get; init; }
    [JsonPropertyName("lastIn")] public required DateTimeOffset LastIn { get; init; }
    /// <summary>The firing whose notification is up (gone when the condition goes, it's quieted, or the kind changes).
    /// </summary>
    [JsonPropertyName("shown")] public AlertFiring? Shown { get; init; }
    [JsonPropertyName("n")] public required int N { get; init; }
    [JsonPropertyName("firedAt")] public DateTimeOffset? FiredAt { get; init; }
    [JsonPropertyName("firedKind")] public required AlertKind FiredKind { get; init; }
    /// <summary>Why it is quiet now (null = not quiet).</summary>
    [JsonPropertyName("quiet")] public QuietReason? Quiet { get; init; }
    /// <summary>When the next alert is due (null = never), from the last evaluation.</summary>
    [JsonPropertyName("next")] public DateTimeOffset? Next { get; init; }
    /// <summary><i>Unmute</i> / <i>Alert me anyway</i> at this time: treatments logged up to then and the trend quiets
    /// don't quiet it.</summary>
    [JsonPropertyName("liftedAt")] public DateTimeOffset? LiftedAt { get; init; }
    /// <summary>Lifted since the last alert: the next match alerts at once.</summary>
    [JsonPropertyName("liftPending")] public required bool LiftPending { get; init; }
    /// <summary>Since when the side has been out of range in a row (by the margin, SPEC §1 #37; null = it is back): a
    /// waiting first alert counts from here.</summary>
    [JsonPropertyName("outSince")] public DateTimeOffset? OutSince { get; init; }

    /// <summary>The one that starts at <paramref name="t"/> with <paramref name="kind"/> (Swift's
    /// <c>init</c>).</summary>
    internal static Episode Of(AlertKind kind, DateTimeOffset t) => new()
    {
        Side = kind.Side,
        Start = t,
        Kind = kind,
        IsOn = true,
        LastIn = t,
        N = 0,
        FiredKind = kind,
        Next = t,
        LiftPending = false,
        OutSince = t,
    };

    /// <summary>Minimum hold time: an episode lasts at least this long after its side last matched.</summary>
    internal const int MinHoldMin = 5;

    internal double HoldTime(AlertSettings s) => Math.Max(s[Kind].RepeatMin, MinHoldMin) * 60.0;

    /// <summary>The clock was set back by <paramref name="d"/>: every time moves with it (what is due stays as far away
    /// as it was).</summary>
    internal Episode ShiftBack(double d) => this with
    {
        Start = Start.ShiftedBack(d),
        LastIn = LastIn.ShiftedBack(d),
        FiredAt = FiredAt?.ShiftedBack(d),
        Next = Next?.ShiftedBack(d),
        LiftedAt = LiftedAt?.ShiftedBack(d),
        OutSince = OutSince?.ShiftedBack(d),
        Quiet = Quiet switch
        {
            QuietReason.Treatment q => q with { Until = q.Until.ShiftedBack(d) },
            QuietReason.SideMuted q => q with { Until = q.Until.ShiftedBack(d) },
            QuietReason.AllMuted q => q with { Until = q.Until.ShiftedBack(d) },
            var q => q,
        },
    };
}

/// <summary>The source that was being read when Sukrara ended (<c>AlertEngine.TakeSource</c>).</summary>
/// <param name="Last">The last reading heard.</param>
public sealed record SourceBefore(DateTimeOffset Start, bool Delivered, GlucoseSample? Last);

partial class AlertEngine
{
    /// <summary>What <i>No data</i> counted from before a relaunch, taken out of the engine: a PC that was off must not
    /// ring at its first input, before the app knows what is set up and has asked it. Null: no source was
    /// read.</summary>
    public SourceBefore? TakeSource()
    {
        if (Context.SourceStart is not { } start) return null;
        var before = new SourceBefore(start, sourceDelivered, Recent.LastOrDefault());
        Context = Context with { SourceStart = null };
        sourceDelivered = false;
        return before;
    }

    /// <summary>Since when <i>No data</i> counts for a source set up in this run (SPEC §1 "The source's start").
    /// Sukrara started again: the count goes on from where it was, however long that was. If it ran out meanwhile the
    /// source is asked first (<see cref="AskingNow"/>), so it never rings at the start itself.</summary>
    public DateTimeOffset SourceStart(SourceBefore? after, DateTimeOffset t)
    {
        if (after is not { } before) return t;
        var since = before.Delivered ? before.Last?.At : Newest(before.Last?.At, before.Start);
        return since is { } s && s <= t ? s : t;
    }

    /// <summary>What survives a relaunch (SPEC: an update must not take an ongoing alert for a new one and ring again):
    /// the open episodes, the sides' Mute / Remind less, Mute all and the last few minutes of readings (the trend). Not
    /// the settings: they are stored on their own (schema key <c>alerts</c>, SPEC §3 JSON) and may come from the
    /// wearer. </summary>
    public sealed record Snapshot
    {
        public const int FormatVersion = 1;
        [JsonPropertyName("v"), JsonRequired] public int V { get; init; } = FormatVersion;
        [JsonPropertyName("episodes")]
        public required ValueList<Episode> Episodes { get; init; }
        [JsonPropertyName("snoozes")] public required SideSnoozes Snoozes { get; init; }
        [JsonPropertyName("muteAllUntil")] public DateTimeOffset? MuteAllUntil { get; init; }
        /// <summary>When the reading source started, and whether it has delivered a reading since (no data counts from
        /// the start until then).</summary>
        [JsonPropertyName("sourceStart")] public DateTimeOffset? SourceStart { get; init; }
        [JsonPropertyName("sourceDelivered")] public bool? SourceDelivered { get; init; }
        /// <summary>The newest time the engine saw: a later launch before it means the clock was set back meanwhile.
        /// </summary>
        [JsonPropertyName("lastNow")] public DateTimeOffset? LastNow { get; init; }
        /// <summary>The last few minutes of readings: the falling / rising quiet's trend after a relaunch (#193).
        /// </summary>
        [JsonPropertyName("recent")]
        public ValueList<GlucoseSample>? Recent { get; init; }
        /// <summary>The source was being asked (<see cref="AskingNow"/>): the time waited counts on.</summary>
        [JsonPropertyName("asking")] public Asking? Asking { get; init; }

        public byte[] Encoded() => AlertJson.Encode(this);

        /// <summary>Null when unreadable or of another format version: the caller starts fresh (alerts active, nothing
        /// muted).</summary>
        public static Snapshot? Decode(ReadOnlySpan<byte> data) =>
            AlertJson.Decode<Snapshot>(data) is { V: FormatVersion } s ? s : null;
    }

    /// <summary>Swift's <c>snapshot</c>.</summary>
    public Snapshot TakeSnapshot() => new()
    {
        Episodes = [.. AlertGroup.AllCases.Select(Open).OfType<Episode>()],
        Snoozes = Snoozes,
        MuteAllUntil = MuteAllUntil,
        SourceStart = Context.SourceStart,
        SourceDelivered = sourceDelivered,
        LastNow = clock.LastNow,
        Recent = Recent.Count == 0 ? null : Recent,
        Asking = AskingNow,
    };

    /// <summary>An engine back in the <paramref name="snapshot"/> state at <paramref name="t"/> (no evaluation, so
    /// nothing rings). A clock set back meanwhile moves every kept time back with it; episodes over by
    /// <paramref name="t"/> are dropped, untrustworthy mutes sanitized. A level or rate alert that was up is there again as
    /// long as it would have stayed with Sukrara running (SPEC §1 "After a start of the app"). A Mute all that ended meanwhile
    /// keeps its end: what it held back is due. The effects are the firings whose notification was up (<c>Resume</c>: show again
    /// silently, same id and n, never republish), those of them that are over (<c>Clear</c>: nothing after this would take them
    /// away, #406) and the next timer (<c>Schedule</c>).</summary>
    public static (AlertEngine Engine, ValueList<AlertEffect> Effects) Restore(
        Snapshot? snapshot, AlertContext context, DateTimeOffset t)
    {
        var e = new AlertEngine(context);
        if (snapshot == null) return (e, [new AlertEffect.Schedule(e.NextCheck(t))]);
        if (snapshot.SourceStart is { } start)
        {
            e.Context = e.Context with { SourceStart = start };
            e.sourceDelivered = snapshot.SourceDelivered ?? false;
        }
        e.Snoozes = snapshot.Snoozes;
        e.MuteAllUntil = snapshot.MuteAllUntil;
        e.Recent = (snapshot.Recent ?? []).OrderBy(r => r.At).ToValueList();
        e.AskingNow = snapshot.Asking;
        foreach (var ep in snapshot.Episodes) e.episodes[ep.Kind.Group] = ep;
        e.clock = new ClockWatch(snapshot.LastNow);
        e.MovedBack = e.ObserveClock(t, monotonic: null);
        e.Snoozes = e.Snoozes.Sanitize(t);
        e.MuteAllUntil = CutMuteAll(e.MuteAllUntil, t);
        e.inForce = e.SettingsInForce(t);
        e.resumed = e.Recent.LastOrDefault();
        // a reading that would still be judged with Sukrara running: the alert up about it goes on, however short its
        // repeat. Not a no data: whether readings came and stopped again meanwhile nobody knows here, and a second failure
        // must ring
        var fresh = e.resumed is { } r && t.TimeIntervalSince(r.At) <= Freshness;
        List<AlertEffect> up = [], over = [];
        foreach (var g in AlertGroup.AllCases)
        {
            if (!e.episodes.TryGetValue(g, out var ep)) continue;
            var since = t.TimeIntervalSince(ep.LastIn);
            var lasts = ep.Shown != null && g != AlertGroup.NoData && fresh;
            // a clock put right by some seconds isn't set back (ClockWatch): then it was on a moment ahead of now
            if (since >= -ClockWatch.Tolerance && (lasts || since < ep.HoldTime(e.inForce)))
            {
                if (ep.Shown is { } f) up.Add(new AlertEffect.Resume(f));
                continue;
            }
            if (ep.Shown is { } gone) over.Add(new AlertEffect.Clear(gone with { At = t }));
            e.episodes.Remove(g);
        }
        return (e, [.. up, .. over, new AlertEffect.Schedule(e.NextCheck(t))]);
    }

    /// <summary>A follower's restored <i>Mute all</i> of the wearer's alerts at <paramref name="t"/>: null once over, else
    /// <see cref="CutMuteAll"/>.</summary>
    internal static DateTimeOffset? SanitizedMuteAll(DateTimeOffset? until, DateTimeOffset t) =>
        until > t ? CutMuteAll(until, t) : null;

    /// <summary>A restored <i>Mute all</i>: never longer from <paramref name="t"/> than the longest timed one, but for the one
    /// until turned off.</summary>
    static DateTimeOffset? CutMuteAll(DateTimeOffset? until, DateTimeOffset t)
    {
        if (until is not { } all) return null;
        if (all >= Mutes.MuteAllForever) return Mutes.MuteAllForever;
        var longest = t.Adding(SettingsSpec.MuteAll.Max * 60);
        return all < longest ? all : longest;
    }

    internal static DateTimeOffset? Newest(DateTimeOffset? a, DateTimeOffset? b) => a is { } x && x >= b ? a : b ?? a;
}
