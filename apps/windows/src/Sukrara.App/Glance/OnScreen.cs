// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What stands on the screen, so that nothing is drawn again for nothing, and <b>an old glucose never stays</b>: when the
/// new picture can't be drawn or Windows doesn't take it, the one before goes too, and it is tried again the next time. Used
/// on the UI thread.</summary>
/// <param name="show">Draws and shows it; false = Windows didn't take it.</param>
/// <param name="hide">Takes away what is there.</param>
sealed class OnScreen<T>(string name, Func<T, bool> show, Action hide) where T : struct, IEquatable<T>
{
    static readonly Log log = new("app");
    T? there;
    /// <summary>Said once, not twice a second.</summary>
    bool failing;

    /// <summary>Shows what <paramref name="wanted"/> gives; null = nothing. Asking for it may fail as drawing may.</summary>
    /// <returns>False = it isn't on the screen: ask again soon.</returns>
    public bool Show(Func<T?> wanted)
    {
        try
        {
            var now = wanted();
            if (now is not { } it) { Away(); failing = false; return true; }
            if (there is { } same && same.Equals(it)) return true;
            if (show(it)) { (there, failing) = (it, false); return true; }
            if (!failing) log.Error($"{name}: Windows didn't take the picture");
        }
        catch (Exception e)
        {
            if (!failing) log.Error($"{name} wasn't drawn", e);
        }
        failing = true;
        Away();
        return false;
    }

    void Away()
    {
        there = null;
        hide();
    }
}
