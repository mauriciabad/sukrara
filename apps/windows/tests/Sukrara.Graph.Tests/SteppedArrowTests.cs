// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary><i>Arrow style › Arrow in steps</i> (contracts/trend <c>bands.json</c> <c>step</c>; the Mac's and Android's
/// SteppedArrowTest(s)): each band's angle is the contract's, and the drawn mark is Sukrara's arrow at that angle
/// whatever the rate inside the band.</summary>
public class SteppedArrowTests
{
    [Fact]
    public void EachBandsAngleIsTheContracts()
    {
        var arrows = Contracts.Object("trend/bands.json").Array("arrows").Where(a => a.Number("band") != null);
        GraphFixtures.Each(arrows, a =>
        {
            var band = (int)a.Number("band")!.Value;
            Assert.Equal(a.Number("step"), TrendAngle.BandDeg(band));
            Assert.Equal(TrendAngle.BandDeg(band), TrendAngle.MarkDeg(band * 0.7, band, ArrowStyle.Stepped));
        });
        Assert.Equal("stepped -45", TrendAngle.LayoutInfo(1, ArrowStyle.Stepped));
        Assert.Equal("stepped 0", TrendAngle.LayoutInfo(0, ArrowStyle.Stepped));
        Assert.Equal("stepped 90 double", TrendAngle.LayoutInfo(-3, ArrowStyle.Stepped));
        Assert.Equal(TrendAngle.Deg(1.1), TrendAngle.MarkDeg(1.1, 1, ArrowStyle.Turning));
    }

    static byte[] Pixels(double rate, int band, ArrowStyle arrows, double size)
    {
        using var image = GlucoseCard.TrendImage(rate, band, arrows, size, Color.Hex(0));
        return image.GetPixelSpan().ToArray();
    }

    [Theory, InlineData(13), InlineData(15), InlineData(22)]
    public void TheDrawnArrowIsTheTurningOneAtTheBandsAngle(double size)
    {
        // the rate where the turning arrow sits at each band's step: 0, 1.5 (45°), 3 (90°)
        foreach (var (band, rate) in new[] { (-3, -3.0), (-2, -3), (-1, -1.5), (0, 0), (1, 1.5), (2, 3), (3, 3) })
            foreach (var inside in new[] { band * 0.7, band * 0.95 })
                Assert.True(
                    Pixels(inside, band, ArrowStyle.Stepped, size).AsSpan()
                        .SequenceEqual(Pixels(rate, band, ArrowStyle.Turning, size)), $"band {band} at {inside}");
        // the turning arrow between the steps is not the stepped one
        Assert.False(
            Pixels(1.1, 1, ArrowStyle.Turning, size).AsSpan().SequenceEqual(Pixels(1.1, 1, ArrowStyle.Stepped, size)));
    }
}
