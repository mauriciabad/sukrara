// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Graph;

/// <summary>THE contrast rule of every pill the card draws (the status pill, the range word), on whatever it sits on
/// (<c>CardStyle.Ground</c>: a surface that paints the card itself; else the palette's own surface): a filled pill's
/// fill reaches <c>Boundary</c> against the ground (WCAG 1.4.11), and its words and icon reach <c>Text</c> against what
/// the fill shows over the ground (WCAG 1.4.3). A tonal pill and the range word are faint tints whose words carry them:
/// only the words count. A pill that fails is drawn in the ground's ink (black or white, whichever stands out more)
/// with the other ink for its words. PillContrast.swift, PillContrast.kt: the same rule and numbers.</summary>
static class PillContrast
{
    /// <summary>WCAG 1.4.11: a filled pill against the ground.</summary>
    public const double Boundary = 3;
    /// <summary>WCAG 1.4.3: the words against the pill.</summary>
    public const double Text = 4.5;

    public static readonly Color Black = new(0, 0, 0);
    public static readonly Color White = new(1, 1, 1);

    /// <summary>A pill's colours after the rule: <c>Fill</c> (may be translucent), <c>Fg</c> the words and icon;
    /// <c>Swapped</c> = in ink.</summary>
    public readonly record struct Colors(Color Fill, Color Fg, bool Swapped);

    static double Luminance(Color c)
    {
        static double Linear(double v) => v <= 0.03928 ? v / 12.92 : Math.Pow((v + 0.055) / 1.055, 2.4);
        return 0.2126 * Linear(c.R) + 0.7152 * Linear(c.G) + 0.0722 * Linear(c.B);
    }

    /// <summary>The contrast of two colours, both taken as opaque.</summary>
    public static double Ratio(Color a, Color b)
    {
        double x = Luminance(a) + 0.05, y = Luminance(b) + 0.05;
        return Math.Max(x, y) / Math.Min(x, y);
    }

    /// <summary><paramref name="top"/> (with its alpha) over the opaque <paramref name="ground"/>.</summary>
    public static Color Over(Color top, Color ground)
    {
        double Mix(double t, double g) => t * top.Alpha + g * (1 - top.Alpha);
        return new Color(Mix(top.R, ground.R), Mix(top.G, ground.G), Mix(top.B, ground.B));
    }

    /// <summary>Black or white, whichever reads better on <paramref name="ground"/>.</summary>
    public static Color Ink(Color ground) => Ratio(Black, ground) >= Ratio(White, ground) ? Black : White;

    /// <summary><paramref name="fill"/> (its alpha over <paramref name="ground"/>) with <paramref name="fg"/> on it,
    /// kept when the pill passes (<paramref name="boundary"/>: a filled pill, its fill counts too), else the ground's
    /// ink and the other ink.</summary>
    public static Colors Of(Color fill, Color fg, Color ground, bool boundary)
    {
        var shown = Over(fill, ground);
        if ((!boundary || Ratio(shown, ground) >= Boundary) && Ratio(fg, shown) >= Text) return new(fill, fg, false);
        var ink = Ink(ground);
        return new(ink, ink == Black ? White : Black, true);
    }
}
