// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>THE pattern for a setting the panel sets that the widgets can change (#209, docs/38-place-overrides.md;
/// PlaceSettings.swift): one row in the page opens the setting's own with the shared value, the panel's, and <i>Widgets</i>,
/// a list whose first choice is <i>Same as the panel (…)</i>.</summary>
static class PlaceSummary
{
    /// <summary>The line under the setting's row: the widgets' value where it differs from the panel's ("6 h on widgets",
    /// "Off on widgets"); null = nothing differs (they follow, or their own value is the panel's).</summary>
    public static string? Line<T>(T panel, T? widgets, Func<T, string> word) where T : struct =>
        widgets is { } own && !own.Equals(panel) ? L10n.F($"{word(own)} on widgets") : null;

    /// <summary>"Same as the panel (12 h)": the widgets' first choice.</summary>
    public static string SameAsPanel(string value) => L10n.F($"Same as the panel ({value})");

    /// <summary>What Narrator says of a list that follows: "12 hours, same as the panel".</summary>
    public static string SpokenFollowing(string value) => L10n.F($"{value}, same as the panel");
}

/// <summary>A setting's page's last group: the widgets' own value and how it works. Greyed in the version without
/// widgets.</summary>
static class WidgetsSection
{
    /// <summary>Why a widget's own value can't be chosen: this version has no widget to show it.</summary>
    public static Greyed? Missing(SettingsModel model) =>
        model.Distribution.HasWidgets() ? null : new(L10n.T("Widgets need Sukrara from the Microsoft Store, which isn't there yet"));

    public static SettingsSection Of(SettingsModel model, SettingsRow control)
    {
        var why = Missing(model);
        return new SettingsSection([why is null ? control : control with { Greyed = why, Says = false }])
        {
            Title = L10n.T("Widgets"),
            Greyed = why,
            Footer = L10n.T("Widgets follow the panel unless you choose their own."),
        };
    }

    /// <summary>The widgets' list of a choice: <i>Same as the panel (On)</i>, then the values. null = Same.</summary>
    public static SettingsSection Of<T>(
        SettingsModel model, IReadOnlyList<T> values, Func<T, string> word, T panel, T? own, Action<T?> set, string setting) where T : struct
    {
        var followed = word(panel);
        return Of(model, new PickerRow(
            L10n.T("Widgets"), [PlaceSummary.SameAsPanel(followed), .. values.Select(word)],
            own is { } o ? PickerRow.Place(values, o) + 1 : 0, i => set(i == 0 ? null : values[i - 1]))
        {
            Spoken = own is null ? PlaceSummary.SpokenFollowing(followed) : null,
            Settings = [setting],
        });
    }
}
