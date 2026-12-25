// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary>What stands between a control and the setting it shows. The control moves as the person touches it; what counts
/// is the setting: a change that wasn't taken, or that a question holds back, leaves the control showing what is still
/// set. A switch that says <i>Off</i> while its alert rings, or <i>On</i> while it doesn't, is the one thing it must never
/// do.</summary>
/// <param name="show">Makes the control show a value.</param>
/// <param name="later">Runs something once what the change led to has happened.</param>
sealed class SettingControl<T>(Action<T> show, Action<Action> later)
{
    /// <summary>The setting as it was last told, and what a choice does; null = not told yet.</summary>
    (T Value, Action<T> Set)? row;
    /// <summary>The control is being written: that isn't the person.</summary>
    bool showing;

    /// <summary>The setting is <paramref name="value"/> now.</summary>
    /// <param name="set">What the person's choice does.</param>
    public void Show(T value, Action<T> set)
    {
        row = (value, set);
        Put();
    }

    /// <summary>The control changed to <paramref name="value"/>: by the person, unless it is being written.</summary>
    public void Changed(T value)
    {
        if (showing || row is not { } now) return;
        now.Set(value);
        later(Put);
    }

    void Put()
    {
        if (row is not { } now) return;
        showing = true;
        try { show(now.Value); }
        finally { showing = false; }
    }
}
