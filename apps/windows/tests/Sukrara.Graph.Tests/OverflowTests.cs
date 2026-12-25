// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph.Tests;

/// <summary>What the card draws past its edges (a ring's flowers, laurel and crown, the value's digits) stays inside
/// <see cref="GlucoseCard.OverflowRoom"/>, and the panel's picture carries that room: nothing of the card is cut (#181,
/// 2026-11-14: "the large glucose number and the ring, when it has flowers, are cropped on the sides").</summary>
public class OverflowTests
{
    const double Now = 1_800_000_000;

    /// <summary>Eight steady days, 97 % in range (both rings wear flowers), ending on <paramref
    /// name="last"/>.</summary>
    static CardData Flowered(double last)
    {
        var rs = new List<GraphReading>();
        for (var t = Now - 8 * 86_400; t < Now - 60; t += 300)
            rs.Add(new GraphReading(t, rs.Count % 100 < 3 ? 200 : 118, 0));
        return new CardData { Readings = [.. rs, new GraphReading(Now - 30, last, 2.5)], Now = Now };
    }

    static readonly (CardSurface Surface, Size Size)[] places =
    [
        (CardSurface.MenubarCard, new(340, 196)), (CardSurface.WidgetValue, new(138, 138)),
        (CardSurface.WidgetValue, new(332, 138)), (CardSurface.WidgetGraph, new(138, 138)),
        (CardSurface.WidgetGraph, new(332, 350)), (CardSurface.WidgetCombined, new(138, 138)),
        (CardSurface.WidgetCombined, new(332, 138)), (CardSurface.WidgetCombined, new(332, 350)),
        (CardSurface.WidgetCombined, new(714, 350)),
    ];

    [Theory, InlineData(58), InlineData(118), InlineData(188)]
    public void TheRendererDrawsWithinTheRoom(double last)
    {
        const double wide = 40;
        var data = Flowered(last);
        foreach (var (surface, size) in places)
        {
            using var img = GlucoseCard.Image(
                surface, size, new GraphConfig(), data, GlucoseUnit.Mgdl, dark: true, scale: 2, overflow: wide);
            var box = img.Ink(4)!.Value;
            // points past each edge of the card
            double[] past =
            [
                wide - box.MinX / 2.0, wide - box.MinY / 2.0, (box.MaxX + 1) / 2.0 - wide - size.Width,
                (box.MaxY + 1) / 2.0 - wide - size.Height,
            ];
            Assert.True(past.All(p => p < GlucoseCard.OverflowRoom), $"{surface} {size}: {string.Join(", ", past)}");
        }
    }

    /// <summary>The panel's picture: the card's flowers and digits reach past the card, and nothing touches the
    /// picture's edge.</summary>
    [Theory, InlineData(58), InlineData(188)]
    public void ThePanelsPictureCutsNothing(double last)
    {
        var size = new Size(340, 196);
        using var p = GlucoseCard.PictureOf(
            CardSurface.MenubarCard, size, new GraphConfig(), Flowered(last), GlucoseUnit.Mgdl, dark: true);
        Assert.Equal((size.Width + 2 * p.Overflow) * 2, p.Image.Width);
        var box = p.Image.Ink(4)!.Value;
        Assert.True(
            box is { MinX: > 0, MinY: > 0 } && box.MaxX < p.Image.Width - 1 && box.MaxY < p.Image.Height - 1, $"{box}");
        // the flowers do reach past the card (else this test checks nothing)
        Assert.True(box.MinY / 2.0 < p.Overflow);
    }
}
