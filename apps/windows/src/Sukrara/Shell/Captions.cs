// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>What Windows itself shows of a window: its icon, and its buttons where the content reaches the top (minimize,
/// maximize, close).</summary>
static class Captions
{
    /// <summary>Keeps them in the theme of <paramref name="root"/>, the window's content: Windows' own default is light ones
    /// whatever the content is.</summary>
    public static void Follow(Window window, FrameworkElement root)
    {
        void Take() => window.AppWindow.TitleBar.PreferredTheme =
            root.ActualTheme == ElementTheme.Dark ? TitleBarTheme.Dark : TitleBarTheme.Light;
        root.ActualThemeChanged += (_, _) => Take();
        Take();
        Icon(window);
    }

    /// <summary>Sukrara's icon on the taskbar and in Alt+Tab: WinUI gives a window none, not even the program's.</summary>
    public static void Icon(Window window)
    {
        try { window.AppWindow.SetIcon(Path.Combine(AppContext.BaseDirectory, "Sukrara.ico")); }
        // a window without its picture is a window all the same
        catch (Exception e) { log.Error("a window has no icon", e); }
    }

    static readonly Log log = new("windows");
}
