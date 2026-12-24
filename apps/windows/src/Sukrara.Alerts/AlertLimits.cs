// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>The alert settings' number formats, from the generated schema (<see cref="SettingsSpec"/>,
/// <c>contracts/settings/settings.json</c>).</summary>
public static class AlertLimits
{
    public static NumberSpec Threshold(AlertKind kind) => kind switch
    {
        AlertKind.VeryLow => SettingsSpec.ThresholdVeryLow,
        AlertKind.Low => SettingsSpec.ThresholdLow,
        AlertKind.High => SettingsSpec.ThresholdHigh,
        AlertKind.VeryHigh => SettingsSpec.ThresholdVeryHigh,
        AlertKind.ExtremelyHigh => SettingsSpec.ThresholdExtremelyHigh,
        AlertKind.FallingFast or AlertKind.RisingFast => SettingsSpec.ThresholdRate,
        _ => SettingsSpec.ThresholdNoData,
    };

    /// <summary>The longest Mute a notification accepts, in minutes.</summary>
    public static double LongestMuteMin => SettingsSpec.ActionMute.Max;
    /// <summary>The longest timed Mute all, in minutes.</summary>
    public static double LongestMuteAllMin => SettingsSpec.MuteAll.Max;
    public static ValueList<int> MutePresets => SettingsSpec.ActionMute.Presets.Select(p => (int)p).ToValueList();
    public static ValueList<int> RelaxPresets => SettingsSpec.ActionRelax.Presets.Select(p => (int)p).ToValueList();
    /// <summary>Mute all's presets in minutes; 0 = until turned off.</summary>
    public static ValueList<int> MuteAllPresets => SettingsSpec.MuteAll.Presets.Select(p => (int)p).ToValueList();
}
