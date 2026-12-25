// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

// Greyed means explained (docs/SETTINGS.md §2, #315; Greyed.swift, Android's `Greyed`): nothing is dimmed without its
// reason, because the way to dim a control takes the reason (the windows' `Greyable`, a settings row's `Greyed`).

/// <summary>Why a control can't be used now; null = it can.</summary>
/// <param name="Reason">What it needs, short, no full stop ("Needs an insulin pump").</param>
/// <param name="Fix">The way there, when it is on another page.</param>
sealed record Greyed(string Reason, GreyedFix? Fix = null)
{
    /// <summary>What a click on the greyed control does where its reason stands in sight already: it goes to what is wrong.
    /// False = nothing to go to: the click says the reason.</summary>
    public Func<bool>? Press { get; init; }

    /// <summary>Greyed while not <paramref name="usable"/>. Two reasons: <c>Unless(a, …) ?? Unless(b, …)</c>, the outer
    /// one first.</summary>
    public static Greyed? Unless(bool usable, string reason, GreyedFix? fix = null) =>
        usable ? null : new Greyed(reason, fix);

    /// <summary>Greyed while something runs (its spinner or title says what).</summary>
    public static Greyed? During(bool working) => Unless(!working, L10n.T("One moment…"));

    /// <summary>Greyed by the switch above: what it turns off.</summary>
    public static Greyed? BySwitch(bool on) => Unless(on, L10n.T("Needs the switch above on"));

    /// <summary>Greyed with the wearer's value in use (<i>Settings from</i>).</summary>
    public static Greyed? Theirs(bool readOnly) => Unless(!readOnly, L10n.T("Comes from their phone"));
}

/// <summary>The button of a greyed thing's reason that goes where it is fixed.</summary>
/// <param name="Label">Starts with a verb ("Choose Pump…").</param>
/// <param name="Open">Goes there; it never changes a setting itself.</param>
sealed record GreyedFix(string Label, Action Open);

/// <summary>Where a greyed control's reason stands, besides its tooltip and what Narrator says.</summary>
enum GreyedReason
{
    /// <summary>Nowhere else: the switch above, the group or the field says it. A click on the control says it.</summary>
    OnClick,
    /// <summary>Under the control, at full contrast (one control greyed for a reason of its own). A click says it too.
    /// </summary>
    Under,
    /// <summary>The place writes it itself, and a flyout would be in the way (the panel).</summary>
    Written,
}
