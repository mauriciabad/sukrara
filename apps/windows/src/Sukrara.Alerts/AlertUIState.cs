// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>What the UI shows about the alerts (SPEC §2 "States and exits"): the active alert per group, every quiet or
/// relaxed side with its way out, and Mute all. A value built from the engine; the UI words it with
/// <see cref="MuteCopy"/>.</summary>
/// <param name="Active">An alert per group whose condition holds now.</param>
/// <param name="MuteAllUntil">Mute all's end (null = off, <c>Mutes.MuteAllForever</c> = until turned off).</param>
public sealed record AlertUIState(
    ValueMap<AlertGroup, AlertUIState.ActiveAlert> Active, ValueList<AlertUIState.QuietSide> Quiets,
    DateTimeOffset? MuteAllUntil)
{
    /// <summary>An episode whose condition holds now (Swift's <c>Active</c>).</summary>
    public sealed record ActiveAlert(AlertKind Kind, QuietReason? Quiet, DateTimeOffset? FiredAt, int N)
    {
        /// <summary>The newest reading's time while a trend keeps it quiet: the trend's minutes count from there.</summary>
        public DateTimeOffset? TrendAt { get; init; }
    }

    /// <summary>A side the user can act on now (Swift's <c>Quiet</c>): quiet (<c>Quiet</c> why: Unmute / Alert me
    /// anyway) and / or relaxed (<c>RelaxMin</c> > 0: Remind as usual). <c>CanRelax</c>: Remind less would slow it. A
    /// side muted or relaxed after its episode ended has <c>IsOn</c> false and the side's main kind.</summary>
    public sealed record QuietSide(AlertKind Kind, bool IsOn, QuietReason? Quiet, int RelaxMin, bool CanRelax)
    {
        public AlertSide Side => Kind.Side;
    }

    /// <summary>Side → when <i>Unmute</i> / <i>Alert me anyway</i> lifted its open episode's quiet: the treatments
    /// logged up to then no longer quiet it, so the card's mute lines and last-treatment ring end there too.</summary>
    public ValueMap<AlertSide, DateTimeOffset> Lifted { get; init; } = ValueMap<AlertSide, DateTimeOffset>.Empty;

    /// <summary>The night alerts apply until then (SPEC §1 "Night alerts", #38); null = the day rules.</summary>
    public DateTimeOffset? NightUntil { get; init; }

    /// <summary>Nothing active, nothing quiet.</summary>
    public static readonly AlertUIState Idle = new(ValueMap<AlertGroup, ActiveAlert>.Empty, [], null);

    /// <summary>An alert is up now (it fired in its episode and nothing quiets it).</summary>
    public bool IsAlerting => Active.Values.Any(a => a.Quiet == null && a.FiredAt != null);
}

partial class AlertEngine
{
    /// <summary>The UI state at <paramref name="t"/>.</summary>
    public AlertUIState UIState(DateTimeOffset t)
    {
        var s = SettingsInForce(t);
        var active = ValueMap<AlertGroup, AlertUIState.ActiveAlert>.Empty;
        var lifted = ValueMap<AlertSide, DateTimeOffset>.Empty;
        var quiets = new List<AlertUIState.QuietSide>();
        var seen = new HashSet<AlertSide>();
        bool CanRelax(AlertKind k, int relax) => relax == 0 && s.CanRelax(k);
        foreach (var g in AlertGroup.AllCases)
        {
            if (Open(g) is not { } e) continue;
            if (e.IsOn)
                active = active.With(g, new(e.Kind, e.Quiet, e.FiredAt, e.N)
                {
                    TrendAt = e.Quiet is QuietReason.FallingBack or QuietReason.RisingBack && Recent.Count > 0
                        ? Recent[^1].At : null,
                });
            seen.Add(e.Side);
            if (e.LiftedAt is { } l) lifted = lifted.With(e.Side, l);
            var sideMute = Snoozes.MuteEnd(e.Side, t);
            var relax = Snoozes.RelaxMin(e.Side);
            QuietReason? why = null;
            // a Mute and a treatment together: the line names the one it counts down to (#181)
            if (s.QuietedBy(e.Kind) is { } by && Cover(e, e.Kind, t) is { } tc
                && tc.Adding(s.QuietDuration(by)) is var end && !(end < sideMute))
                why = new QuietReason.Treatment(by, tc, end);
            else if (sideMute is { } until)
                why = new QuietReason.SideMuted(until);
            else if (e.IsOn && e.Quiet is QuietReason.FallingBack or QuietReason.RisingBack)
                why = e.Quiet;
            if (why == null && relax <= 0) continue;
            quiets.Add(new(e.Kind, e.IsOn, why, relax, CanRelax(e.Kind, relax)));
        }
        foreach (var (side, sn) in Snoozes.All.InSideOrder(p => p.Key))
        {
            if (seen.Contains(side)) continue;
            DateTimeOffset? until = sn.Until > t ? sn.Until : null;
            if (until == null && sn.RelaxMin <= 0) continue;
            var k = side.MainKind;
            quiets.Add(new(
                k, false, until is { } u ? new QuietReason.SideMuted(u) : null, sn.RelaxMin, CanRelax(k, sn.RelaxMin)));
        }
        var night = Context.Settings.Night;
        return new(active, quiets.ToValueList(), MuteAllEnd(t))
        {
            Lifted = lifted,
            NightUntil = night.IsActive(t, Context.TimeZone) ? night.NextSwitch(t, Context.TimeZone) : null,
        };
    }
}
