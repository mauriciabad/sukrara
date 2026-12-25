// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Graph;

namespace Sukrara.App.Tests;

public class PanelPlaceTests
{
    static readonly Rect Screen = new(0, 0, 1920, 1080);
    static readonly Size Panel = new(368, 240);
    const double Gap = 12;

    static Rect At(Rect? icon, Rect screen, Rect work) => new(PanelPlace.Of(icon, screen, work, Panel, Gap), Panel);

    [Fact]
    public void ItOpensOverTheIconClearOfATaskbarBelow()
    {
        var p = At(new Rect(1500, 1042, 24, 24), Screen, new Rect(0, 0, 1920, 1032));
        Assert.Equal(1512, p.MidX);
        Assert.Equal(1032 - Gap, p.MaxY);
    }

    [Fact]
    public void AnIconInTheCornerKeepsThePanelWholeOnTheScreen()
    {
        var p = At(new Rect(1890, 1042, 24, 24), Screen, new Rect(0, 0, 1920, 1032));
        Assert.Equal(1920 - Gap, p.MaxX);
    }

    [Fact]
    public void ATaskbarOnAnySideIsKeptClear()
    {
        var above = At(new Rect(1500, 12, 24, 24), Screen, new Rect(0, 48, 1920, 1032));
        Assert.Equal((1512, 48 + Gap), (above.MidX, above.MinY));
        var left = At(new Rect(20, 700, 24, 24), Screen, new Rect(62, 0, 1858, 1080));
        Assert.Equal((62 + Gap, 712), (left.MinX, left.MidY));
        var right = At(new Rect(1876, 700, 24, 24), Screen, new Rect(0, 0, 1858, 1080));
        Assert.Equal((1858 - Gap, 712), (right.MaxX, right.MidY));
    }

    [Fact]
    public void ATaskbarThatHidesItselfIsKeptClearWhereItSlidesIn()
    {
        var p = At(new Rect(1500, 1042, 24, 24), Screen, Screen);
        Assert.Equal(1512, p.MidX);
        Assert.Equal(1042 - Gap, p.MaxY);
    }

    [Fact]
    public void WithoutTheIconsPlaceItGoesWhereWindowsPutsItsOwn()
    {
        var p = At(null, Screen, new Rect(0, 0, 1920, 1032));
        Assert.Equal((1920 - Gap, 1032 - Gap), (p.MaxX, p.MaxY));
    }

    [Fact]
    public void ASecondScreenToTheLeftHasNegativePlaces()
    {
        var p = At(new Rect(-300, 1042, 24, 24), new Rect(-1920, 0, 1920, 1080), new Rect(-1920, 0, 1920, 1032));
        Assert.Equal(-288, p.MidX);
        Assert.Equal(1032 - Gap, p.MaxY);
    }
}
