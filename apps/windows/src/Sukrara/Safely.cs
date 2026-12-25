// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>What a page or a picture shows is worked out and drawn in the window's event handlers, where an error would
/// end the app, and its alerts with it. No picture is worth that.</summary>
static class Safely
{
    static readonly Log log = new("windows");

    /// <summary>Runs <paramref name="show"/>. When it fails, that is logged and <paramref name="instead"/> runs: it
    /// takes away what was there before, which must not stay as if it were now's.</summary>
    /// <param name="what">What isn't shown, for the log ("the pump page").</param>
    public static void Show(string what, Action show, Action instead)
    {
        try { show(); }
        catch (Exception e)
        {
            log.Error($"{what} wasn't shown", e);
            instead();
        }
    }
}
