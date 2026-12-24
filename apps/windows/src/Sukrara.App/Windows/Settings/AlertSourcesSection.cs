// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary><i>Where should your alerts ring?</i> (contracts/alerts/SPEC.md §2 "Alert sources", docs/50 "Alerts and
/// prompts"; AlertSourcesSection.swift): the pump, its app and Sukrara as check boxes, any mix, each saved at once; none =
/// not chosen (Sukrara as set). Beside a source she unticked, how to quiet it (Sukrara can't; it only says it); under it,
/// what Sukrara does.</summary>
static class AlertSourcesSection
{
    public static SettingsSection Of(SettingsModel model)
    {
        var rings = model.Alerts.Settings.Rings;
        CheckRow Row(AlertRinger r, string title, string? note) => new(title, rings.Contains(r), on =>
            model.Alerts.Update(a => a with { Rings = on ? [.. a.Rings, r] : [.. a.Rings.Where(x => x != r)] }))
        {
            Detail = rings.Count > 0 && !rings.Contains(r) ? note : null,
            Settings = ["alerts.rings"],
        };
        return new SettingsSection(
        [
            Row(AlertRinger.Pump, L10n.T("Your pump"), L10n.T(
                "It rings until you turn its alerts off in its own menu. Its urgent low alarm usually can't be turned off.")),
            Row(AlertRinger.App, L10n.T("Your pump's app"), L10n.T(
                "It rings on your phone until you turn its notifications down there.")),
            Row(AlertRinger.Sukrara, "Sukrara", null),
        ])
        { Title = L10n.T("Where should your alerts ring?"), Footer = Effect(rings) };
    }

    /// <summary>What Sukrara does for <paramref name="rings"/> (SPEC §2 "Alert sources").</summary>
    internal static string Effect(ValueList<AlertRinger> rings) => rings.Count == 0
        ? L10n.T("Until you choose, Sukrara rings every alert as you set it.")
        : RingPreset.Of(rings) switch
        {
            RingPreset.AsSet => L10n.T("Sukrara rings every alert as you set it."),
            RingPreset.Beside => L10n.T(
                "Sukrara rings beside them as a notification, never like an alarm. Very low, extremely high and no data still ring as you set them. If your pump's data stops, Sukrara rings every alert as you set it."),
            _ => L10n.T(
                "Sukrara shows lows, highs and fast changes without a sound. Very low, extremely high and no data still ring as you set them. Your followers still get every alert. If your pump's data stops, Sukrara rings every alert as you set it."),
        };
}
