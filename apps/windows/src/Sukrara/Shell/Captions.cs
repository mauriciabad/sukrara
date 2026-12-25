// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;

namespace Sukrara.Desktop;

/// <summary>Windows' own buttons on a window whose content reaches its top (minimize, maximize, close).</summary>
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
    }
}
