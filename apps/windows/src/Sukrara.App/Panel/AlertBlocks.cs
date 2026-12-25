// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>A side's ways out, as buttons (the panel, Settings) or a menu's items (the card's pill): <i>Unmute</i> /
/// <i>Alert me anyway</i>, <i>Repeat as usual</i> / <i>Repeat less</i>, and <i>Change time</i> / <i>Mute</i> with the
/// lengths (PanelView.swift).</summary>
static class QuietMenu
{
    public static ValueList<Act?> Of(AppModel model, AlertSide side, DateTimeOffset now) =>
        model.Alerts is { } alerts ? [.. Of(alerts.Ui, side, now, model.Ask)] : [];

    internal static ValueList<Act> Of(AlertUIState ui, AlertSide side, DateTimeOffset now, Action<AlertAction> ask)
    {
        var q = ui.Quiets.FirstOrDefault(x => x.Side == side);
        var muted = q?.Quiet is QuietReason.SideMuted;
        var acts = new List<Act>();
        if (q?.Quiet is { } quiet && MuteCopy.Line(quiet, side, now) != null)
        {
            if (muted) acts.Add(new Act(L10n.T("Unmute"), () => ask(new AlertAction.Unmute(side))));
            // a treatment or falling back keeps it quiet: the engine lifts that cover for this episode
            else if (quiet is not QuietReason.AllMuted)
                acts.Add(new Act(L10n.T("Alert me anyway"), () => ask(new AlertAction.Unmute(side))));
        }
        if (q?.RelaxMin > 0)
            acts.Add(new Act(L10n.T("Repeat as usual"), () => ask(new AlertAction.RemindAsUsual(side))));
        else if (q?.CanRelax == true)
            acts.Add(new Act(L10n.T("Repeat less"), () => ask(new AlertAction.RemindLess(side))));
        var name = MuteCopy.SideName(side);
        acts.Add(new Act(muted ? L10n.T("Change time") : L10n.T("Mute"), () => { })
        {
            Spoken = muted ? L10n.F($"{name}: Change time") : L10n.F($"{name}: Mute"),
            Menu = [.. AlertLimits.MutePresets.Select(
                m => new Act(MuteCopy.Choice(m), () => ask(new AlertAction.Mute(side, m))))],
        });
        return [.. acts];
    }
}

/// <summary>Mute all's lengths: <i>For 30 min</i> … <i>For 8 h</i> and <i>Until you turn it off</i>; with
/// <c>custom</c>, <i>Custom…</i> too (a typed length).</summary>
static class MuteAllLengths
{
    public static ValueList<Act?> Of(AppModel model, DateTimeOffset now) =>
        model.Alerts is null ? [] : Of(now, model.Ask);

    internal static ValueList<Act?> Of(DateTimeOffset now, Action<AlertAction> ask, Action? custom = null)
    {
        Act Until(string title, DateTimeOffset end) => new(title, () => ask(new AlertAction.MuteAll(end)));
        return
        [
            .. AlertLimits.MuteAllPresets.Where(m => m > 0).Select(m => Until(MuteCopy.Choice(m), now.AddMinutes(m))),
            Until(MuteCopy.ChoiceForever(), Mutes.MuteAllForever),
            .. custom is null ? [] : new Act?[] { null, new Act(L10n.T("Custom…"), custom) },
        ];
    }
}

/// <summary>The alerts' part of what needs attention: the night, Mute all and each side's quiet, each with its ways out.
/// Settings › Alerts shows the same as <i>Active now</i>.</summary>
static class AlertBlocks
{
    /// <summary>What the person asked of the alerts didn't happen (<c>AppModel.AskFailed</c>).</summary>
    public static NoticeContent AskFailed => new(
        L10n.T("That didn't work. The alerts are as they were."), L10n.T("Try again. What was to ring still rings."),
        NoticeTone.Error);

    /// <summary>Everything that applies at <paramref name="now"/>, with countdowns (<see cref="MuteCopy"/>).</summary>
    /// <param name="change">Opens Settings › Alerts, where the night's switch and hours are; null = this is it.</param>
    /// <param name="custom">Opens the field for a typed length; null = there is none here.</param>
    public static ValueList<AttentionBlock> Of(
        AlertUIState ui, DateTimeOffset now, Action<AlertAction> ask, Action? change = null, Action? custom = null)
    {
        var blocks = new List<AttentionBlock>();
        if (ui.NightUntil is { } night)
            blocks.Add(new AttentionBlock("night", "\uE708", MuteCopy.NightUntil(until: Clock.Time(night)))
            {
                Buttons = change is null ? []
                    : [new Act(L10n.T("Change…"), change) { Spoken = L10n.T("Night alerts: Change") }],
            });
        if (ui.MuteAllUntil is { } until && MuteCopy.AllLine(until, now) is { } all)
            blocks.Add(new AttentionBlock("mute-all", "\uE7ED", all)
            {
                // what it covers: nothing still sounds here, and no other device is muted
                Text = L10n.T("Very low and no data included, on this PC only"),
                Buttons =
                [
                    new Act(L10n.T("Unmute"), () => ask(new AlertAction.UnmuteAll())) { Spoken = L10n.T("Alerts: Unmute") },
                    new Act(L10n.T("Change time"), () => { })
                    {
                        Spoken = L10n.T("Alerts: Change time"), Menu = MuteAllLengths.Of(now, ask, custom),
                    },
                ],
            });
        foreach (var q in ui.Quiets)
        {
            var quiet = q.Quiet is { } reason ? MuteCopy.Line(reason, q.Side, now) : null;
            var less = q.RelaxMin > 0 ? MuteCopy.SideLess(q.Side, q.RelaxMin) : null;
            blocks.Add(new AttentionBlock(
                q.Side.RawValue, quiet is null ? "\uEA8F" : "\uE7ED", quiet ?? less ?? AlertsRangesPane.KindName(q.Kind))
            {
                Text = quiet is null ? null : less,
                Buttons = QuietMenu.Of(ui, q.Side, now, ask),
            });
        }
        return [.. blocks];
    }
}
