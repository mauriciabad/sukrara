// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>THE one place where the logic's <c>alerts</c> become what the windows show of them.</summary>
static class LogicAlerts
{
    /// <param name="newest">When the newest reading was taken: a trend's minutes count from there (docs/67).</param>
    public static AlertUIState Ui(FromLogic.Alerts a, DateTimeOffset? newest = null)
    {
        DateTimeOffset? all = a.MuteAllUntil switch
        {
            0 => null,
            null => Mutes.MuteAllForever,
            { } until => Moment(until),
        };
        // of that very alert, never of its side: a very low rings beside a low that carbs keep quiet
        QuietReason? Quiet(AlertKind kind) =>
            a.Quiets.Where(q => q.Kind == kind).Select(q => Reason(q.Reason)).FirstOrDefault(r => r != null)
            ?? (all is { } until ? new QuietReason.AllMuted(until) : null);

        return new AlertUIState(
            a.Active.ToValueMap(
                p => p.Key,
                p => new AlertUIState.ActiveAlert(
                    p.Value.Kind, Quiet(p.Value.Kind), p.Value.FiredAt is { } t ? Moment(t) : null, p.Value.N)
                {
                    TrendAt = newest,
                }),
            [.. a.Quiets.Select(q => new AlertUIState.QuietSide(q.Kind, q.On, Reason(q.Reason), q.Relax, q.CanRelax))],
            all)
        {
            Lifted = a.Lifted.ToValueMap(p => p.Key, p => Moment(p.Value)),
            NightUntil = a.NightUntil is { } night ? Moment(night) : null,
        };
    }

    static DateTimeOffset Moment(long t) => DateTimeOffset.FromUnixTimeSeconds(t);

    /// <summary>null: it only repeats less, or for a reason this version doesn't know, and an alert is never called quiet on a
    /// guess.</summary>
    static QuietReason? Reason(LogicReason? r) => r switch
    {
        { What: "treatment", Kind: { } kind, At: { } at, Until: { } until } =>
            new QuietReason.Treatment(kind, Moment(at), Moment(until)),
        { What: "muted", Until: { } until } => new QuietReason.SideMuted(Moment(until)),
        { What: "falling_back" } => new QuietReason.FallingBack(r.Minutes),
        { What: "rising_back" } => new QuietReason.RisingBack(r.Minutes),
        _ => null,
    };
}
