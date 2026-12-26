// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>A follower that mirrors the wearer's alerts (SPEC §2, §4, source "wearer"): which of the wearer's
/// <c>alert</c> events show on this device, and this device's own notification actions on them. Strictly local: the
/// wearer never hears of them and keeps publishing what its rules decide.
/// <list type="bullet">
/// <item><i>Mute</i> drops the wearer's alerts of that side while it lasts, <i>Mute all</i> every alert;</item>
/// <item><i>Remind less</i> shows a repeat only once <c>relaxMin</c> has passed since the last one shown here (a more
/// severe kind of the side always shows);</item>
/// <item>both end at their time or back by the margin on the readings this device gets (<see cref="Reading"/>);</item>
/// <item><i>Unmute</i>, <i>Remind as usual</i> and <i>Unmute all</i> show the wearer's newest firing still up (dropped
/// or skipped here).</item>
/// </list> This device's Mute / Mute all survive a relaunch: the app stores <see cref="Saved"/> next to the engine
/// snapshot and calls <see cref="Sanitize"/> after reading it back.</summary>
public sealed class AlertMirror(AlertMirror.State? saved = null)
{
    /// <summary>When and which kind this device last showed.</summary>
    public sealed record Shown(
        [property: JsonPropertyName("at")] DateTimeOffset At, [property: JsonPropertyName("kind")] AlertKind Kind);

    /// <summary>One of the wearer's firings.</summary>
    public sealed record Newest(
        [property: JsonPropertyName("id")] string Id, [property: JsonPropertyName("kind")] AlertKind Kind);

    /// <summary>All it keeps, as a value (on the Mac the mirror itself is one).</summary>
    public sealed record State
    {
        [JsonPropertyName("snoozes"), JsonRequired] public SideSnoozes Snoozes { get; init; } = SideSnoozes.None;
        /// <summary><i>Mute all</i> on this device until then (null = off, <c>Mutes.MuteAllForever</c> = until turned
        /// off). </summary>
        [JsonPropertyName("muteAllUntil")] public DateTimeOffset? MuteAllUntil { get; init; }
        /// <summary>group → when and which kind this device last showed (Remind less spaces the wearer's repeats).
        /// </summary>
        [JsonPropertyName("lastShown"), JsonRequired]
        public ValueMap<AlertGroup, Shown> LastShown { get; init; } = ValueMap<AlertGroup, Shown>.Empty;
        /// <summary>group → the wearer's firing whose notification is up here (Swift's <c>shown</c>).</summary>
        [JsonPropertyName("shown"), JsonRequired]
        public ValueMap<AlertGroup, Newest> Up { get; init; } = ValueMap<AlertGroup, Newest>.Empty;
        /// <summary>group → the wearer's newest firing, shown here or not (Swift's <c>newest</c>).</summary>
        [JsonPropertyName("newest"), JsonRequired]
        public ValueMap<AlertGroup, Newest> Latest { get; init; } = ValueMap<AlertGroup, Newest>.Empty;
        /// <summary>The groups whose newest firing the wearer has cleared, a set.</summary>
        [JsonPropertyName("newestCleared"), JsonRequired]
        public ValueList<AlertGroup> LatestCleared { get; init => field = value.AsSet(); } = [];
        /// <summary>#39: the groups whose escalation already showed here (it breaks through this device's quiet states
        /// once), a set.</summary>
        [JsonPropertyName("escalated"), JsonRequired]
        public ValueList<AlertGroup> Escalated { get; init => field = value.AsSet(); } = [];
    }

    /// <summary>What to save.</summary>
    public State Saved { get; private set; } = saved ?? new();

    public SideSnoozes Snoozes => Saved.Snoozes;
    public DateTimeOffset? MuteAllUntil => Saved.MuteAllUntil;

    public DateTimeOffset? MuteAllEnd(DateTimeOffset t) => MuteAllUntil > t ? MuteAllUntil : null;
    public bool IsShowing(AlertGroup group) => Saved.Up.ContainsKey(group);
    /// <summary>#39: the wearer's very low of <paramref name="group"/> shows here escalated (nobody answered it on the
    /// wearer's phone).</summary>
    public bool IsEscalated(AlertGroup group) => Saved.Escalated.Contains(group);

    /// <summary>The wearer fired <paramref name="kind"/> (firing <paramref name="id"/>) at <paramref name="at"/>: true
    /// = show it here. <paramref name="escalated"/> (#39: nobody answered the very low on the wearer's phone and this
    /// device takes escalations): its first escalation shows whatever this device's Mute, Remind less or Mute all say;
    /// the escalated repeats after it follow them again.</summary>
    public bool Fire(AlertKind kind, string id, DateTimeOffset at, bool escalated = false)
    {
        var side = kind.Side;
        var g = kind.Group;
        var breaks = escalated && !IsEscalated(g);
        // the same firing again (BLE and several relays)
        if (Saved.Latest.GetValueOrDefault(g)?.Id == id && !breaks) return false;
        Noted(g, new(id, kind));
        if (breaks)
        {
            Saved = Saved with { Escalated = [.. Saved.Escalated, g] };
            Rang(g, new(id, kind), at);
            return true;
        }
        var muted = Snoozes[side]?.IsMuted(at) == true || MuteAllEnd(at) != null;
        var relaxed = Snoozes[side] is { RelaxMin: > 0 and var relaxMin }
            && Saved.LastShown.GetValueOrDefault(g) is { } last && last.Kind.Side == side
            && kind.Severity <= last.Kind.Severity && at.TimeIntervalSince(last.At) < relaxMin * 60.0;
        if (muted || relaxed) return false;
        Rang(g, new(id, kind), at);
        return true;
    }

    /// <summary><paramref name="n"/> is the wearer's newest firing of <paramref name="g"/> now, still up
    /// there.</summary>
    void Noted(AlertGroup g, Newest n) =>
        Saved = Saved with
        {
            Latest = Saved.Latest.With(g, n),
            LatestCleared = [.. Saved.LatestCleared.Where(x => x != g)],
        };

    /// <summary><paramref name="n"/> shows here now, as a ring.</summary>
    void Rang(AlertGroup g, Newest n, DateTimeOffset at) =>
        Saved = Saved with { Up = Saved.Up.With(g, n), LastShown = Saved.LastShown.With(g, new(at, n.Kind)) };

    /// <summary>The wearer shows its firing <paramref name="id"/> of <paramref name="kind"/> again without sound
    /// (<c>show</c>, SPEC §4): true = show it here silently. Not when it is the same one again or this device's Mute /
    /// Mute all quiets the side; it isn't a ring, so Remind less doesn't space it.</summary>
    public bool Show(AlertKind kind, string id, DateTimeOffset at)
    {
        var g = kind.Group;
        if (Saved.Latest.GetValueOrDefault(g)?.Id == id) return false;
        Noted(g, new(id, kind));
        if (Snoozes[kind.Side]?.IsMuted(at) == true || MuteAllEnd(at) != null) return false;
        Saved = Saved with { Up = Saved.Up.With(g, new(id, kind)) };
        return true;
    }

    /// <summary>The wearer cleared its firing <paramref name="id"/> of <paramref name="kind"/>'s group: true = the
    /// notification shown here goes. That's the firing shown here, or the wearer's newest one (a repeat skipped here
    /// left the earlier one up). A late older clear changes nothing.</summary>
    public bool Clear(AlertKind kind, string id)
    {
        var g = kind.Group;
        var newest = Saved.Latest.GetValueOrDefault(g)?.Id == id;
        if (newest)
        {
            Saved = Saved with
            {
                LatestCleared = [.. Saved.LatestCleared, g],
                Escalated = [.. Saved.Escalated.Where(x => x != g)],
            };
        }
        if (Saved.Up.GetValueOrDefault(g) is not { } cur || cur.Id != id && !newest) return false;
        Saved = Saved with { Up = Saved.Up.Without(g) };
        return true;
    }

    /// <summary>#39: the wearer answered the escalated very low of <paramref name="kind"/>'s group: the id of the
    /// notification shown here, to show again plain and without sound (null: none escalated here, or it isn't showing).
    /// </summary>
    public string? Answered(AlertKind kind)
    {
        var g = kind.Group;
        if (!IsEscalated(g)) return null;
        Saved = Saved with { Escalated = [.. Saved.Escalated.Where(x => x != g)] };
        return Saved.Up.GetValueOrDefault(g)?.Id;
    }

    /// <summary>A reading this device got at <paramref name="t"/> (null = none recent): ends a side's Mute / Remind
    /// less back by the margin; those sides.</summary>
    public ValueList<AlertSide> Reading(GlucoseSample? reading, AlertSettings s, DateTimeOffset t)
    {
        var snoozes = Snoozes.Advance(
            t, s.NotificationActions.BackMin,
            side => reading is { } r && t.TimeIntervalSince(r.At) <= AlertEngine.Freshness
                ? Mutes.IsBackByMargin(side, r, s) : null,
            out var ended);
        Saved = Saved with { Snoozes = snoozes };
        return ended;
    }

    /// <summary>This device's <i>Mute</i> on <paramref name="side"/> until <paramref name="until"/>: true = an alert of
    /// it was showing (it goes).</summary>
    public bool Mute(AlertSide side, DateTimeOffset until)
    {
        Saved = Saved with { Snoozes = Snoozes.Mute(side, until) };
        var g = side.MainKind.Group;
        if (Saved.Up.GetValueOrDefault(g)?.Kind.Side != side) return false;
        Saved = Saved with { Up = Saved.Up.Without(g) };
        return true;
    }

    public void RemindLess(AlertSide side, int relaxMin) =>
        Saved = Saved with { Snoozes = Snoozes.Relax(side, relaxMin) };

    /// <summary><i>Mute all</i> until <paramref name="until"/>: the groups whose alert was showing (they go).</summary>
    public ValueList<AlertGroup> MuteAll(DateTimeOffset until)
    {
        var gone = AlertGroup.AllCases.Where(IsShowing).ToValueList();
        Saved = Saved with { MuteAllUntil = until, Up = ValueMap<AlertGroup, Newest>.Empty };
        return gone;
    }

    /// <summary><i>Unmute</i> on <paramref name="side"/> at <paramref name="t"/>: the id of the wearer's newest firing
    /// to show at once, or null.</summary>
    public string? Unmute(AlertSide side, DateTimeOffset t)
    {
        Saved = Saved with { Snoozes = Snoozes.Unmute(side, t, out var was) };
        return was && MuteAllEnd(t) == null ? ShowAgain(side.MainKind.Group, side, t) : null;
    }

    /// <summary><i>Remind as usual</i> on <paramref name="side"/>: a skipped repeat still up shows at once.</summary>
    public string? RemindAsUsual(AlertSide side, DateTimeOffset t)
    {
        Saved = Saved with { Snoozes = Snoozes.Unrelax(side, out var was) };
        if (!was || Snoozes[side]?.IsMuted(t) == true || MuteAllEnd(t) != null) return null;
        return ShowAgain(side.MainKind.Group, side, t);
    }

    /// <summary><i>Unmute all</i> at <paramref name="t"/>: the ids of the wearer's newest firings still up to show at
    /// once (not muted otherwise).</summary>
    public ValueList<string> UnmuteAll(DateTimeOffset t)
    {
        if (MuteAllEnd(t) == null) return [];
        Saved = Saved with { MuteAllUntil = null };
        return ShowNewest(t);
    }

    /// <summary>Mute all's time is over at <paramref name="t"/> (the timer, or any input that comes first): like
    /// <see cref="UnmuteAll"/>, the ids of the wearer's newest firings still up to show at once; nothing while it lasts
    /// or when off.</summary>
    public ValueList<string> Expire(DateTimeOffset t)
    {
        if (!(MuteAllUntil <= t)) return [];
        Saved = Saved with { MuteAllUntil = null };
        return ShowNewest(t);
    }

    /// <summary>When a Mute or Mute all of this device ends next (the timer), or null.</summary>
    public DateTimeOffset? NextCheck(DateTimeOffset t) =>
        Snoozes.All.Values.Select(sn => sn.Until).Append(MuteAllUntil)
            .Where(x => x > t && x < Mutes.MuteAllForever).Min();

    /// <summary>The clock was set back by <paramref name="d"/>: this device's mutes keep their length.</summary>
    public void ShiftBack(double d) => Saved = Saved with
    {
        Snoozes = Snoozes.ShiftBack(d),
        MuteAllUntil = MuteAllUntil?.ShiftedBack(d),
        LastShown = Saved.LastShown.ToValueMap(p => p.Key, p => p.Value with { At = p.Value.At.Adding(-d) }),
    };

    ValueList<string> ShowNewest(DateTimeOffset t) =>
    [
        .. AlertGroup.AllCases.Select(g =>
                Saved.Latest.GetValueOrDefault(g) is { } n && Snoozes[n.Kind.Side]?.IsMuted(t) != true
                    ? ShowAgain(g, n.Kind.Side, t) : null)
            .OfType<string>(),
    ];

    /// <summary>After a restore at <paramref name="t"/>: cuts mutes that reach implausibly far (clock changes, a damaged file),
    /// as <c>AlertEngine.Restore</c> does for the engine's own. One that ended quiets nothing here.</summary>
    public void Sanitize(DateTimeOffset t) => Saved = Saved with
    {
        Snoozes = Snoozes.Sanitize(t),
        MuteAllUntil = AlertEngine.SanitizedMuteAll(MuteAllUntil, t),
    };

    /// <summary>Not mirroring any more (own rules, alerts off): nothing of the wearer's shows here.</summary>
    public void ForgetShown() => Saved = Saved with { Up = ValueMap<AlertGroup, Newest>.Empty };

    /// <summary>Shows the wearer's newest firing of <paramref name="g"/> again if it is of <paramref name="side"/>,
    /// still up on the wearer and not showing here.</summary>
    string? ShowAgain(AlertGroup g, AlertSide side, DateTimeOffset t)
    {
        if (Saved.Latest.GetValueOrDefault(g) is not { } n || n.Kind.Side != side || Saved.LatestCleared.Contains(g)
            || Saved.Up.GetValueOrDefault(g)?.Id == n.Id) return null;
        Rang(g, n, t);
        return n.Id;
    }
}
