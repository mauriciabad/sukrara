// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The alert engine's state as the card's decision (<see cref="CardAlerts"/>): the badge under the value, each
/// treatment's quiet end (the chart's mute lines) and the last-treatment slot. Everything comes from the engine's state
/// and the rules it runs, so the card and the alerts can't disagree.</summary>
static class CardAlertsMapping
{
    static readonly string rapid = Treatment.Kind.Rapid.RawValue;
    static readonly string carbsKind = Treatment.Kind.Carbs.RawValue;

    /// <summary><paramref name="settings"/> = the rules the engine runs (null = no alert engine in this run: no mute
    /// lines, the slot shows the newest treatment without a mute). <paramref name="marks"/> = the live (not deleted)
    /// treatments.</summary>
    public static CardAlerts Of(
        AlertUIState ui, AlertSettings? settings, IReadOnlyList<GraphMark> marks, DateTimeOffset now,
        LastShown? shown = null)
    {
        var ends = MuteEnds(marks, settings, ui.Lifted);
        var status = Status(ui, marks, now);
        var level = ui.Active.GetValueOrDefault(AlertGroup.Level);
        // a treatment and a Mute together: the pill counts the treatment (SPEC §2 "The pill under the value"). This app's own
        // engine says so by itself; the logic in its own process names only the one that ends later (docs/67)
        if (settings != null && level is { Quiet: QuietReason.SideMuted or QuietReason.AllMuted })
            status = Covered(
                level.Kind, settings with { WearersOwn = false }, marks, m => End(ends, m), now) ?? status;
        return Card(status, marks, ends, now, shown) with
        {
            ByTrend = level != null && status == Trend(level, now),
        };
    }

    /// <summary>Taken: the newest logged treatment that quiets an alert of <paramref name="kind"/> now; null = none
    /// does.</summary>
    static AlertStatus.Taken? Covered(
        AlertKind kind, AlertSettings settings, IReadOnlyList<GraphMark> marks, Func<GraphMark, double?> muteEnd,
        DateTimeOffset now)
    {
        if (settings.QuietedBy(kind) is not { } by) return null;
        var (t, k) = (now.TimeIntervalSince1970, by == TreatmentKind.Carbs ? carbsKind : rapid);
        return marks.Where(m => m.K == k && m.T <= t && muteEnd(m) > t).MaxBy(m => m.T) is { } cover
            ? new(SideOf(kind), cover, muteEnd(cover)!.Value) : null;
    }

    static CardAlerts Card(
        AlertStatus status, IReadOnlyList<GraphMark> marks, ValueMap<string, double> ends, DateTimeOffset now,
        LastShown? shown) =>
        new(status, LastTreatment(marks, status, now.TimeIntervalSince1970, shown ?? new(), m => End(ends, m)), ends);

    static double? End(ValueMap<string, double> ends, GraphMark m) =>
        ends.TryGetValue(m.Id, out var end) ? end : null;

    static ValueMap<string, double> MuteEnds(
        IReadOnlyList<GraphMark> marks, AlertSettings? settings, ValueMap<AlertSide, DateTimeOffset>? lifted)
    {
        var ends = new Dictionary<string, double>();
        if (settings != null)
            foreach (var m in marks)
                if (MuteEnd(m, settings, lifted) is { } e) ends[m.Id] = e;
        return ends.ToValueMap();
    }

    /// <summary>The badge: what quiets the level alert (a treatment → Taken with its time left; Mute of the side / Mute all →
    /// paused; falling / rising back into range → paused for the minutes it needs), else Needed; Mute all in range →
    /// muted.</summary>
    public static AlertStatus Status(AlertUIState ui, IReadOnlyList<GraphMark> marks, DateTimeOffset now)
    {
        var all = ui.MuteAllUntil is { } muted ? Until(muted) : (double?)null;
        if (ui.Active.GetValueOrDefault(AlertGroup.Level) is not { } level)
            return all is { } u ? new AlertStatus.Muted(u) : AlertStatus.None;
        var side = SideOf(level.Kind);
        switch (level.Quiet)
        {
            case QuietReason.Treatment q:
                {
                    var k = q.Kind == TreatmentKind.Carbs ? carbsKind : rapid;
                    var at = q.At.TimeIntervalSince1970;
                    var until = q.Until.TimeIntervalSince1970;
                    // the entry the engine counted (logged at `at`); without it on the chart the pill still says how long
                    return marks.LastOrDefault(m => m.K == k && Math.Abs(m.T - at) < 1) is { } m
                        ? new AlertStatus.Taken(side, m, until) : new AlertStatus.Paused(side, until);
                }
            case QuietReason.SideMuted q: return new AlertStatus.Paused(side, q.Until.TimeIntervalSince1970);
            case QuietReason.AllMuted q: return new AlertStatus.Paused(side, Until(q.Until));
            default:
                // the rules name the trend before a Mute that runs too: the pill counts the Mute, as the line does. Without a
                // trend only a Mute of that very alert: a very low that rings beside a muted low is never taken for quiet
                var ends = ui.Quiets.Where(q => q.Side == level.Kind.Side && (level.Quiet != null || q.Kind == level.Kind))
                    .Select(q => (q.Quiet as QuietReason.SideMuted)?.Until.TimeIntervalSince1970).Append(all).Max();
                return ends is { } end ? new AlertStatus.Paused(side, end)
                    : Trend(level, now) ?? new AlertStatus.Needed(side);
        }
    }

    /// <summary>Paused for the minutes the trend that keeps <paramref name="level"/> quiet still needs, counted from its newest
    /// reading; null = no trend does.</summary>
    static AlertStatus? Trend(AlertUIState.ActiveAlert level, DateTimeOffset now) => level.Quiet switch
    {
        QuietReason.FallingBack q => Back(SideOf(level.Kind), q.InMinutes, level.TrendAt ?? now),
        QuietReason.RisingBack q => Back(SideOf(level.Kind), q.InMinutes, level.TrendAt ?? now),
        _ => null,
    };

    /// <summary>Without a time when nobody said how long: paused all the same, never <i>Take insulin</i>.</summary>
    static AlertStatus Back(AlertStatus.Side side, int? minutes, DateTimeOffset reading) => new AlertStatus.Paused(
        side, minutes is { } m ? reading.TimeIntervalSince1970 + m * 60.0 : AlertStatus.Never);

    /// <summary>Paused for the minutes a high that falls back into range still needs, by the readings alone
    /// (<see cref="MirroredStatus"/>).</summary>
    static AlertStatus? Fall(
        AlertKind kind, IReadOnlyList<GlucoseSample> recent, AlertSettings settings, DateTimeOffset now) =>
        AlertEngine.FallingBackMinutes(kind, recent, settings, now) is { } minutes
            ? Back(AlertStatus.Side.High, minutes, recent[^1].At) : null;

    /// <summary>A Mute all's end for the card: one until turned off is its <c>Never</c>.</summary>
    static double Until(DateTimeOffset end) => Math.Min(end.TimeIntervalSince1970, AlertStatus.Never);

    static AlertStatus.Side SideOf(AlertKind kind) =>
        kind.IsLowSide ? AlertStatus.Side.Low : AlertStatus.Side.High;

    /// <summary>The card's decision while this PC mirrors the wearer's alerts: <see cref="MirroredStatus"/>, the mute
    /// lines of the rules in use and the slot from that status. <paramref name="recent"/> = the readings of the last minutes,
    /// oldest first.</summary>
    public static CardAlerts Mirrored(
        IReadOnlyList<GlucoseSample> recent, AlertSettings settings, IReadOnlyList<GraphMark> marks,
        ValueMap<AlertSide, DateTimeOffset> sideMutes, DateTimeOffset? muteAll, DateTimeOffset now,
        LastShown? shown = null)
    {
        var status = MirroredStatus(recent, settings, marks, sideMutes, muteAll, now);
        return Card(status, marks, MuteEnds(marks, settings, lifted: null), now, shown) with
        {
            ByTrend = AlertEngine.Level(recent.LastOrDefault(), settings, now) is { } level
                && status == Fall(level, recent, settings, now),
        };
    }

    /// <summary>The badge while this PC mirrors the wearer's alerts (its engine then runs only no data, so it has no level
    /// episode): the same rules over the readings and the rules in use (the wearer's): a covering treatment → Taken; this
    /// PC's Mute of the side or Mute all → paused; a high falling back into range → paused; else Needed; in range with Mute
    /// all → muted.</summary>
    public static AlertStatus MirroredStatus(
        IReadOnlyList<GlucoseSample> recent, AlertSettings settings, IReadOnlyList<GraphMark> marks,
        ValueMap<AlertSide, DateTimeOffset> sideMutes, DateTimeOffset? muteAll, DateTimeOffset now)
    {
        var t = now.TimeIntervalSince1970;
        var all = muteAll is { } end ? Until(end) : (double?)null;
        if (AlertEngine.Level(recent.LastOrDefault(), settings, now) is not { } kind)
            return all is { } u ? new AlertStatus.Muted(u) : AlertStatus.None;
        var side = SideOf(kind);
        if (Covered(kind, settings, marks, m => MuteEnd(m, settings), now) is { } taken) return taken;
        var sideMute = sideMutes.TryGetValue(kind.Side, out var s) ? s.TimeIntervalSince1970 : 0;
        var paused = Math.Max(sideMute, all ?? 0);
        if (paused > t) return new AlertStatus.Paused(side, paused);
        // never *Take insulin* while a high already falls back (#388): the wearer's alert is quiet then
        return Fall(kind, recent, settings, now) ?? new AlertStatus.Needed(side);
    }

    /// <summary>When <paramref name="m"/>'s quiet window ends, or null when its kind quiets nothing (the rule is off,
    /// long-acting, a note). <paramref name="lifted"/>: the engine's <i>Alert me anyway</i> per side
    /// (<c>AlertUIState.Lifted</c>): an entry logged up to then stops quieting at that moment, as in the engine (insulin
    /// answers the high side, carbs the low one).</summary>
    public static double? MuteEnd(GraphMark m, AlertSettings s, ValueMap<AlertSide, DateTimeOffset>? lifted = null)
    {
        double end;
        AlertSide side;
        if (m.K == rapid && s.MuteAfterInsulin.On)
            (end, side) = (m.T + s.QuietDuration(TreatmentKind.RapidInsulin), AlertSide.High);
        else if (m.K == carbsKind && s.MuteAfterCarbs.On)
            (end, side) = (m.T + s.QuietDuration(TreatmentKind.Carbs), AlertSide.Low);
        else return null;
        if (lifted == null || !lifted.TryGetValue(side, out var at)) return end;
        var l = at.TimeIntervalSince1970;
        return m.T <= l ? Math.Min(end, l) : end;
    }

    /// <summary>How long an entry stays in the last-treatment slot: rapid insulin the person's hours (4 h), carbs 3 min
    /// per gram, at least 30 min and at most theirs (3 h); long-acting and notes never.</summary>
    static double? Keep(GraphMark m, LastShown shown) =>
        m.K == rapid ? shown.Rapid
        : m.K == carbsKind ? Math.Min(Math.Max(m.A * 180, 30 * 60), Math.Max(30 * 60, shown.Carbs)) : null;

    /// <summary>The slot's entry: rapid insulin whose quiet still runs, for as long as the person shows it
    /// (<paramref name="shown"/>), else the treatment quieting the current alert, else the newest rapid / carbs entry still
    /// kept (insulin wins a tie in the same minute); null = nothing recent. Running insulin carries the newest kept carbs
    /// along.</summary>
    static LastTreatment.Info? LastTreatment(
        IReadOnlyList<GraphMark> marks, AlertStatus status, double now, LastShown shown, Func<GraphMark, double?> muteEnd)
    {
        bool Kept(GraphMark m) => now - m.T < Keep(m, shown);
        var live = marks.Where(m => m.T <= now).ToList();
        var tr = live.Where(m => m.K == rapid && muteEnd(m) > now && Kept(m)).MaxBy(m => m.T)
            ?? (status as AlertStatus.Taken)?.Treatment
            // the last of equals, as Swift's max(by:)
            ?? live.Where(Kept).OrderBy(m => Math.Floor(m.T / 60)).ThenBy(m => m.K == rapid).LastOrDefault();
        if (tr == null) return null;
        var until = muteEnd(tr);
        LastTreatment.Companion? carbs = null;
        if (tr.K == rapid && until > now && live.Where(m => m.K == carbsKind && Kept(m)).MaxBy(m => m.T) is { } c)
            carbs = new(c, muteEnd(c));
        return new(tr, until, carbs);
    }

    /// <summary>The live treatments as the chart's marks, oldest first (a <i>Set changed</i> is the site badge's, never a
    /// mark).</summary>
    public static ValueList<GraphMark> Marks(IEnumerable<Treatment> treatments) =>
    [
        .. treatments.Where(t => !t.Del && t.K != Treatment.Kind.Site)
            .Select(t => new GraphMark(t.T, t.K.RawValue, t.A, t.N, t.Id)).OrderBy(m => m.T),
    ];
}
