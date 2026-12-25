// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>What pressing the overview's pill does (PanelView.swift): Eat carbs / Take insulin → Add treatment (where
/// this PC may log); a side's mute → its ways out; Mute all's → Unmute / Change time.</summary>
abstract record PillAction
{
    PillAction() { }
    /// <summary>Opens Add treatment; the kind also names the pill for Narrator.</summary>
    public sealed record Treat(Treatment.Kind Kind) : PillAction;
    /// <summary>Opens <paramref name="Side"/>'s ways out.</summary>
    public sealed record Quiet(AlertSide Side) : PillAction;
    public sealed record MuteAll : PillAction;

    /// <summary>null = the pill does nothing: there is no button over it.</summary>
    /// <param name="canAdd">This PC may add treatments now.</param>
    /// <param name="muteAll">Mute all is on, so a paused side's way out is Mute all's (Unmute / Change time).</param>
    public static PillAction? Of(AlertStatus status, bool canAdd, bool muteAll = false) => status switch
    {
        AlertStatus.Paused when muteAll => new MuteAll(),
        AlertStatus.Needed(var side) => !canAdd ? null
            : new Treat(side == AlertStatus.Side.Low ? Treatment.Kind.Carbs : Treatment.Kind.Rapid),
        AlertStatus.Taken { Side: var side } => new Quiet(SideOf(side)),
        AlertStatus.Paused { Side: var side } => new Quiet(SideOf(side)),
        AlertStatus.Muted => new MuteAll(),
        _ => null,
    };

    static AlertSide SideOf(AlertStatus.Side side) => side == AlertStatus.Side.Low ? AlertSide.Low : AlertSide.High;
}
