// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Hands the card's data to the widgets (WidgetFeed.swift): the model gives it every change, and it decides
/// which ones are worth drawing the widgets again. Windows' Widgets board isn't served yet, so nothing implements it
/// and the app runs without one.</summary>
interface WidgetFeed
{
    /// <summary>The app's current card data and what the widget would show for it.</summary>
    void Update(WidgetSnapshot snapshot, WidgetShown shown);
}

/// <summary>What the widget shows (the Mac's <c>WidgetReloadPolicy.Shown</c>): a new <paramref name="State"/>
/// (following, not following, a pause…) is drawn at once, a new <paramref name="Value"/> can wait some minutes. How old
/// a value is isn't in it: the widget ages it by itself.</summary>
sealed record WidgetShown(string Value, string State)
{
    /// <summary>What a pump card adds (docs/54 G7): its active insulin to the value, and its flow, states and alarm to
    /// the state. No pump: nothing.</summary>
    public static (string Value, string State) Pump(PumpCard? p)
    {
        if (p == null) return ("", "");
        var iob = p.Iob is { } units ? PumpAmount.Of(units, AppLanguage.En.Locale) : "-";
        var states = string.Join(",", p.States.Select(s => s.Kind.RawValue));
        return (
            $" iob {iob}",
            $"pump {p.Flow.RawValue} [{states}] {p.Alarm?.RawValue ?? "-"} {p.Automation?.RawValue ?? "-"}");
    }
}
