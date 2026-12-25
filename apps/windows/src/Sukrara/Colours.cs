// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Media;
using Sukrara.App;
using Color = Sukrara.Graph.Color;

namespace Sukrara.Desktop;

/// <summary>The renderer's colours as WinUI's brushes and back. Only for what has a colour of its own (a range, a pump
/// part's level): everything else takes the theme's.</summary>
static class Colours
{
    /// <summary>Whether <paramref name="element"/> stands on a dark ground: its theme's, or the contrast theme's.</summary>
    public static bool OnDark(this FrameworkElement element) => Contrast.IsDark ?? element.ActualTheme == ElementTheme.Dark;

    public static SolidColorBrush Brush(this Color c)
    {
        static byte Byte(double part) => (byte)Math.Round(Math.Clamp(part, 0, 1) * 255);
        return new SolidColorBrush(Windows.UI.Color.FromArgb(Byte(c.Alpha), Byte(c.R), Byte(c.G), Byte(c.B)));
    }

    /// <summary>The colour of a theme's plain brush now, for a drawing of ours.</summary>
    public static Color Of(Brush brush)
    {
        var c = ((SolidColorBrush)brush).Color;
        return new Color(c.R / 255.0, c.G / 255.0, c.B / 255.0, c.A / 255.0 * brush.Opacity);
    }
}
