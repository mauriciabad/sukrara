// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Graph.Tests;

/// <summary>WCAG 1.4.3: the words on the card's pills reach 4.5:1 in both themes (the Mac's PillContrastTests,
/// Android's PillContrastTest). The person reads "Eat carbs" during a low.</summary>
public class PillContrastTests
{
    [Theory, InlineData(false), InlineData(true)]
    public void PillWordsReachAA(bool dark)
    {
        var card = GraphPalette.Of(dark).Bg;
        foreach (var k in new[] { "rapid", "long", "carbs", "note" })
        {
            var c = TreatmentMarks.Color(k, dark);
            var filled = ContrastTests.Contrast(TreatmentMarks.OnColor(dark), c);
            Assert.True(filled >= 4.5, $"{k} filled pill: {filled}");
            var tint = ContrastTests.Over(c.A(dark ? 0x3D : 0x2E), card);
            var tonal = ContrastTests.Contrast(TreatmentMarks.TonalInk(k, dark), tint);
            Assert.True(tonal >= 4.5, $"{k} tonal pill: {tonal}");
        }
    }

    static bool Swapped(Color fill) => fill == PillContrast.Black || fill == PillContrast.White;

    /// <summary>Every pill on every ground it can sit on (<see cref="PillContrast"/>): the palette's surface (null),
    /// each range colour of a colourised card, its stale grey, white and black. A filled pill's fill reaches 3:1 there,
    /// its words 4.5:1 on what the fill shows; a tonal pill's and the range word's words 4.5:1 on their tint.</summary>
    [Theory, InlineData(false), InlineData(true)]
    public void EveryPillStaysLegibleOnItsGround(bool dark)
    {
        var light = GraphPalette.LightPalette;
        var pal = GraphPalette.Of(dark);
        Color?[] grounds =
        [
            null, Color.Hex(0x8E9099), Color.Hex(0xFFFFFF), Color.Hex(0x000000), light.VeryLow, light.Low, light.Tight,
            light.Target, light.High, light.VeryHigh, light.ExtremelyHigh,
        ];
        foreach (var ground in grounds)
        {
            var g = ground ?? pal.Bg;
            foreach (var kind in new[] { "carbs", "rapid", "muted", "sensor", "now" })
                foreach (var tonal in new[] { false, true })
                {
                    var (fill, fg) = StatusBadge.Colors(
                        new StatusBadge.Look(kind, "x", "x", tonal), dark, knockout: false, ground);
                    var shown = PillContrast.Over(fill, g);
                    if (!tonal || Swapped(fill))
                        Assert.True(PillContrast.Ratio(shown, g) >= 3, $"{kind} tonal={tonal} fill on {g.HexText}");
                    Assert.True(PillContrast.Ratio(fg, shown) >= 4.5, $"{kind} tonal={tonal} words on {g.HexText}");
                }
            foreach (var tint in new[] { pal.VeryLow, pal.Low, pal.High, pal.VeryHigh, pal.ExtremelyHigh })
            {
                var (fill, fg) = RangeTag.Colors(tint, pal, ground);
                Assert.True(PillContrast.Ratio(fg, PillContrast.Over(fill, g)) >= 4.5, $"range word on {g.HexText}");
            }
        }
    }

    [Fact]
    public void AMutedPillOnTheRedCardTurnsToInk()
    {
        var look = new StatusBadge.Look("muted", "Muted", "Muted", Tonal: true);
        var (fill, fg) = StatusBadge.Colors(look, dark: false, knockout: false, GraphPalette.LightPalette.Low);
        Assert.True(Swapped(fill));
        Assert.True(PillContrast.Ratio(fg, fill) >= 4.5);
    }
}
