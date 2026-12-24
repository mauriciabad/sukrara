// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Graph.Tests;

/// <summary>The status pill's words against the pill, in both themes, at WCAG 1.4.3's 4.5:1 for normal-size text (UX
/// review F5: the light "Eat carbs" pill was 3.7:1 and its tonal "9m left" 3.0:1, read during a low).</summary>
public class ContrastTests
{
    [Theory, InlineData(false), InlineData(true)]
    public void PillWordsAreReadable(bool dark)
    {
        var card = GraphPalette.Of(dark).Bg;
        foreach (var kind in new[] { "rapid", "long", "carbs", "note", "muted" })
            foreach (var tonal in new[] { false, true })
            {
                var (bg, fg) = StatusBadge.Colors(new StatusBadge.Look(kind, "x", "x", tonal), dark, knockout: false);
                var ratio = Contrast(fg, Over(bg, card));
                Assert.True(ratio >= 4.5, $"{kind} tonal={tonal}: {ratio}");
            }
    }

    /// <summary>The range word (#26) on its tint of every out-of-range colour (PillContrastTest on Android).</summary>
    [Theory, InlineData(false), InlineData(true)]
    public void RangeWordsAreReadable(bool dark)
    {
        var pal = GraphPalette.Of(dark);
        foreach (var tint in new[] { pal.VeryLow, pal.Low, pal.High, pal.VeryHigh, pal.ExtremelyHigh })
        {
            var (bg, fg) = RangeTag.Colors(tint, pal);
            var ratio = Contrast(fg, Over(bg, pal.Bg));
            Assert.True(ratio >= 4.5, $"{tint.HexText}: {ratio}");
        }
    }

    /// <summary>The light carbs colour is the one Android uses (TreatmentMarks.palette(false)).</summary>
    [Fact]
    public void LightCarbsIsTheSharedValue() =>
        Assert.Equal(Color.Hex(0xA65A00), TreatmentMarks.Color("carbs", dark: false));

    [Fact]
    public void FormulaMatchesKnownPairs()
    {
        Assert.Equal(21, Contrast(Color.Hex(0x000000), Color.Hex(0xFFFFFF)), 0.01);
        // the review's measurement of the old colour
        Assert.Equal(3.69, Contrast(Color.Hex(0xFFFFFF), Color.Hex(0xC86E00)), 0.02);
    }

    /// <summary><paramref name="top"/> (with its alpha) composited over the opaque <paramref name="ground"/>.</summary>
    internal static Color Over(Color top, Color ground)
    {
        double Mix(double t, double g) => t * top.Alpha + g * (1 - top.Alpha);
        return new Color(Mix(top.R, ground.R), Mix(top.G, ground.G), Mix(top.B, ground.B));
    }

    /// <summary>WCAG 2.x contrast ratio of two opaque sRGB colours (its own formula, not <see cref="PillContrast"/>'s).
    /// </summary>
    internal static double Contrast(Color a, Color b)
    {
        static double Linear(double x) => x <= 0.04045 ? x / 12.92 : Math.Pow((x + 0.055) / 1.055, 2.4);
        static double Luminance(Color c) => 0.2126 * Linear(c.R) + 0.7152 * Linear(c.G) + 0.0722 * Linear(c.B);
        double la = Luminance(a), lb = Luminance(b);
        return (Math.Max(la, lb) + 0.05) / (Math.Min(la, lb) + 0.05);
    }
}
