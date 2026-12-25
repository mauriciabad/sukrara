// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary><i>Arrow style › Number of arrows</i> (#295, #315, contracts/trend <c>bands.json</c> <c>stack</c>; the
/// Mac's and Android's StackedArrowsTest(s)): the band's count and the geometry, that a count stays countable on the
/// smallest places that draw it (the tray icon's 15 pt mark, the treatment rows' 13 pt one): three arrows, three
/// shafts; and that their heads join in one shape.</summary>
public class StackedArrowsTests
{
    static readonly Json doc = Contracts.Object("trend/bands.json");

    [Fact]
    public void EachBandsStackedArrowsAreTheContracts()
    {
        GraphFixtures.Each(doc.Array("arrows").Where(a => a.Number("band") != null), a =>
            Assert.Equal((int)a.Number("stack")!.Value, TrendAngle.Stack((int)a.Number("band")!.Value)));
        Assert.Equal("stacked 0", TrendAngle.LayoutInfo(0, ArrowStyle.Stacked));
        Assert.Equal("stacked 3 down", TrendAngle.LayoutInfo(-3, ArrowStyle.Stacked));
        Assert.Equal("arrow double", TrendAngle.LayoutInfo(3, ArrowStyle.Turning));
    }

    [Fact]
    public void TheGeometryIsTheContracts()
    {
        var g = doc.Child("stack");
        Assert.Equal(g.Number("length"), ArrowStack.Length);
        Assert.Equal(g.Number("headWidth"), ArrowStack.HeadWidth);
        Assert.Equal(g.Number("headLength"), ArrowStack.HeadLength);
        Assert.Equal(g.Number("notch"), ArrowStack.Notch);
        Assert.Equal(g.Number("shaft"), ArrowStack.Shaft);
        Assert.Equal(g.Number("pitch"), ArrowStack.Pitch);
        Assert.Equal(g.Number("narrowLength"), ArrowStack.NarrowLength);
        Assert.Equal(g.Number("narrowShaft"), ArrowStack.NarrowShaft);
        GraphFixtures.Each(doc.Array("stackFits"), f =>
        {
            double V(string key) => f.Number(key)!.Value;
            var p = ArrowStack.PlanOf(V("n"), V("size"), V("room"));
            Assert.Equal(V("head"), p.Head, 1e-4);
            Assert.Equal(V("pitch"), p.Pitch, 1e-4);
            Assert.Equal(V("headLength"), p.HeadLength, 1e-4);
            Assert.Equal(V("shaft"), p.Shaft, 1e-4);
            Assert.Equal(V("width"), p.Width, 1e-4);
        });
    }

    /// <summary>The separate shapes along x in <paramref name="image"/> between the rows <paramref name="from"/> and
    /// <paramref name="to"/> (shares of its height from the top): runs of columns with ink.</summary>
    static int Shapes(SKBitmap image, double from = 0, double to = 1)
    {
        var runs = 0;
        var inRun = false;
        for (var x = 0; x < image.Width; x++)
        {
            var ink = false;
            for (var y = (int)(image.Height * from); y < (int)(image.Height * to); y++)
                ink |= image.GetPixel(x, y).Alpha > 96;
            if (ink && !inRun) runs++;
            inRun = ink;
        }
        return runs;
    }

    [Theory, InlineData(13), InlineData(15), InlineData(22)]
    public void TheMarksSquareDrawsNArrowsTogether(double size)
    {
        for (var band = -3; band <= 3; band++)
        {
            using var image = GlucoseCard.TrendImage(2, band, ArrowStyle.Stacked, size, Color.Hex(0));
            // the shafts, away from the tips: as many as arrows; the whole: one shape, the tips touching
            var (from, to) = band > 0 ? (0.6, 0.9) : (0.1, 0.4);
            Assert.Equal((band, Math.Abs(band)), (band, Shapes(image, from, to)));
            Assert.Equal((band, Math.Min(1, Math.Abs(band))), (band, Shapes(image)));
        }
    }

    [Fact]
    public void TheTurningStyleIsUnchanged()
    {
        using var image = GlucoseCard.TrendImage(1.5, 1, ArrowStyle.Turning, 15, Color.Hex(0));
        Assert.Equal(1, Shapes(image));
    }
}
