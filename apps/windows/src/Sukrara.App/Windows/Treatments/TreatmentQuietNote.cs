// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Add treatment's quiet line: "Highs quiet for 1 h · lows quiet for 15 min" for what the form would log
/// (Android's <c>Alerts.quietNote</c>). Rapid insulin quiets highs, carbs quiet lows, for the minutes in Settings ›
/// Alerts still left. null when alerts are off, while this PC mirrors the wearer's alerts (the wearer's phone decides),
/// or when nothing would be quiet.</summary>
static class TreatmentQuietNote
{
    /// <param name="at">When the entries happened, epoch s.</param>
    /// <param name="now">Epoch s.</param>
    public static string? Of(bool rapid, bool carbs, long at, long now, AlertSettings? settings, bool mirroring)
    {
        if (settings is not { On: true } s || mirroring) return null;
        int? Left(bool on, QuietRule rule) =>
            on && rule.On && (int)((at + (long)(rule.Min * 60) - now) / 60) is > 0 and var left ? left : null;
        return (Left(rapid, s.MuteAfterInsulin), Left(carbs, s.MuteAfterCarbs)) switch
        {
            ({ } h, { } l) => L10n.F($"Highs quiet for {Durations.Text(h)} · lows quiet for {Durations.Text(l)}"),
            ({ } h, null) => L10n.F($"Highs quiet for {Durations.Text(h)}"),
            (null, { } l) => L10n.F($"Lows quiet for {Durations.Text(l)}"),
            _ => null,
        };
    }
}
