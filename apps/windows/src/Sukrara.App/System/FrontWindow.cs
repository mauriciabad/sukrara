// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;

namespace Sukrara.App;

/// <summary>Which window the person has in front.</summary>
static partial class FrontWindow
{
    const uint RootOwner = 3;

    /// <summary>It is <paramref name="window"/>, or one of its own (an open menu or list).</summary>
    public static bool Is(nint window) => Belongs(GetForegroundWindow(), window);

    /// <summary><paramref name="part"/> is <paramref name="window"/>, inside it, or one of its own.</summary>
    public static bool Belongs(nint part, nint window) => GetAncestor(part, RootOwner) == window;

    [LibraryImport("user32")] private static partial nint GetForegroundWindow();
    [LibraryImport("user32")] private static partial nint GetAncestor(nint window, uint which);
}
