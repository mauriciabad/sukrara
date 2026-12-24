// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The system-wide keyboard shortcut of <i>Read glucose aloud</i>: Ctrl+Alt+Shift+G from any app
/// (GlobalShortcut.swift). Settings › General turns it off (schema <c>general.readAloudShortcut</c>), e.g. when another
/// app uses the same keys.</summary>
sealed class GlobalShortcut(ShortcutKeys keys, Action action) : IDisposable
{
    static readonly Log log = new("app");

    /// <summary>How Settings writes it.</summary>
    public const string Symbols = "Ctrl+Alt+Shift+G";

    /// <summary>Whether the keys are Sukrara's now: false too while another app has them.</summary>
    public bool IsOn { get; private set; }

    /// <summary>Takes the keys (<paramref name="on"/>) or lets them go.</summary>
    public void Set(bool on)
    {
        if (on == IsOn) return;
        if (on)
        {
            IsOn = keys.Take(action);
            if (!IsOn) log.Info("read aloud shortcut not taken: another app has the keys");
            return;
        }
        keys.Release();
        IsOn = false;
    }

    public void Dispose() => Set(on: false);
}

/// <summary>Ctrl+Alt+Shift+G from any app (<see cref="HotKey"/>; tests fake it).</summary>
interface ShortcutKeys
{
    /// <summary>Asks Windows for the keys, <paramref name="pressed"/> called on the UI thread each time; false =
    /// another app has them.</summary>
    bool Take(Action pressed);
    void Release();
}
