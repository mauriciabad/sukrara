// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>What stands in the value's place in the tray icon.</summary>
enum TrayMark { None, NoReadings, Ended }

/// <summary>What the tray icon shows (docs/65-windows-look.md, A1), from the one renderer's decision
/// (<c>GlucoseCard.Face</c>): the value, its range, its trend as one to three marks up or down, or the mark that stands for a
/// missing value; and the tooltip, which says it all in words. It adds no freshness or value logic of its own.</summary>
/// <param name="Value">"112", "10.4", or a warming-up sensor's time left ("42m").</param>
/// <param name="Range">The range it is in; null = in range, or not a value of now.</param>
/// <param name="Trend">-3 … 3: how many marks, up or down; 0 = steady or no trend (the tooltip tells them apart).</param>
/// <param name="Grey">Not a value of now: an old one, or a time left.</param>
/// <param name="Strike">An old value (5 to 20 min).</param>
/// <param name="Muted">All alerts or a side's are muted.</param>
sealed record TrayTitle(
    string Value, RangeState? Range, int Trend, bool Grey, bool Strike, bool Muted, TrayMark Mark, string Tooltip)
{
    /// <summary>In the place of one that couldn't be drawn: an old number must not stay as if it were now's.</summary>
    public static TrayTitle Lost =>
        new(GlucoseCard.NoValueText, null, 0, true, false, false, TrayMark.None, L10n.T("Sukrara can't show your glucose here now"));

    /// <param name="spoken">The value's sentence, as Narrator says it on every surface.</param>
    /// <param name="reason">Why there is no value to show; null = none needed.</param>
    public static TrayTitle Of(
        GlucoseLook look, CardData data, GraphConfig config, string spoken, bool muted, string? reason)
    {
        var tooltip = reason ?? spoken;
        TrayTitle Plain(string value, bool grey = false, TrayMark mark = TrayMark.None) =>
            new(value, null, 0, grey, false, muted, mark, tooltip);
        return look.State switch
        {
            LookState.Value => new(
                look.Text ?? GlucoseCard.NoValueText, look.Strike ? null : GlucoseCard.Range(data, config),
                look.Trend == TrendMark.Arrow ? look.Band ?? 0 : 0, look.Strike, look.Strike, muted, TrayMark.None, tooltip),
            // "Almost ready" has no room: the hourglass of the taskbar's glucose and the tooltip say it
            LookState.WarmingUp => Plain(
                look.Warmup is { Length: <= 4 } left ? left : GlucoseCard.NoValueText, grey: true),
            LookState.Ended => Plain("", mark: TrayMark.Ended),
            LookState.NoReadings => Plain("", mark: TrayMark.NoReadings),
            _ => Plain(GlucoseCard.NoValueText, grey: true),
        };
    }
}
