// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Where the glucose is seen, as the person left it: read and written in one place by the glance, the menus and
/// Settings › Taskbar. Windows' own; the logic never needs it.</summary>
sealed class GlanceSettings(AppModel model)
{
    public GlucosePlace Place
    {
        get => GlucosePlace.FromRawValue(model.Settings.Value(WindowsSettings.GlucosePlace)) ?? GlucosePlace.Taskbar;
        set => Set(value.RawValue, WindowsSettings.GlucosePlace);
    }

    public FloatingSize Size
    {
        get => FloatingSize.FromRawValue(model.Settings.Value(WindowsSettings.FloatingSize)) ?? FloatingSize.Medium;
        set => Set(value.RawValue, WindowsSettings.FloatingSize);
    }

    /// <summary>The centre of the floating glucose where it was left, screen pixels; null = nowhere yet.</summary>
    public Point? At
    {
        get => model.Settings.Value(WindowsSettings.FloatingAt).Split(',') is [var x, var y]
            && int.TryParse(x, CultureInfo.InvariantCulture, out var px)
            && int.TryParse(y, CultureInfo.InvariantCulture, out var py) ? new Point(px, py) : null;
        set => Set(value is { } p ? string.Create(CultureInfo.InvariantCulture, $"{Num.Int(p.X)},{Num.Int(p.Y)}") : "",
            WindowsSettings.FloatingAt);
    }

    void Set(string value, SettingSpec<string> spec)
    {
        model.Settings.Set(value, spec);
        model.SettingsTouched();
    }
}
