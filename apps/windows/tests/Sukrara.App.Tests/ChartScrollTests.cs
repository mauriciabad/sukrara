// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App.Tests;

/// <summary>The overview's graph scrolled and zoomed: the same rules as Android's home graph (ChartScrollTest.kt).
/// </summary>
public class ChartScrollTests
{
    const double Now = 1_800_000_000, Day = 86_400, Def = 6 * 3600, First = Now - 31 * Day;

    static ChartScroll Zoomed(ChartScroll s, double factor, double anchor = 1, double first = First) =>
        s.Zoom(factor, anchor, Def, first, Now);

    [Fact]
    public void ScrollsBackAndStopsAtTheEdges()
    {
        var s = new ChartScroll();
        Assert.False(s.Away);
        s = s.By(-3600, First + Def, Now);
        Assert.Equal(new ChartScroll(Now - 3600), s);
        Assert.True(s.Away);
        // forward past now: it follows now again
        Assert.Equal(new ChartScroll(), s.By(7200, First + Def, Now));
        Assert.Equal(First + Def, s.By(-40 * Day, First + Def, Now).End);
    }

    [Fact]
    public void ZoomsWithinTwoHoursAndTheHistory()
    {
        var s = Zoomed(new(), 100);
        Assert.Equal(ChartView.MinSpan, s.Span);
        Assert.Equal(31 * Day, Zoomed(s, 0.0001).Span);
        Assert.Equal(3 * Day, Zoomed(new(), 0.0001, first: Now - 3 * Day).Span);
        Assert.Null(Zoomed(new(), 0.0001, first: Now - 3600).Span);
        // a broken gesture changes nothing
        foreach (var factor in new[] { 0, -1, double.NaN, double.PositiveInfinity })
            Assert.Equal(new ChartScroll(), Zoomed(new(), factor));
    }

    [Fact]
    public void ZoomKeepsTheMomentUnderThePointer()
    {
        const double anchor = 0.25;
        var s = Zoomed(new(Now - Day), 2, anchor);
        var span = s.SpanOr(Def);
        Assert.Equal(Def / 2, span);
        Assert.Equal(Now - Day - Def * (1 - anchor), s.End!.Value - span * (1 - anchor), 1.0);
    }

    /// <summary>A pinch as a touchpad sends it (its start and end change nothing), then a two-finger swipe: the pinch
    /// leaves the length it reached, the swipe pans at that length and never changes it.</summary>
    [Fact]
    public void APinchThenASwipeDontFight()
    {
        var s = Zoomed(new(), 1, 0.5);
        Assert.False(s.Away);
        for (var i = 0; i < 5; i++) s = Zoomed(s, 1.1, 0.5);
        s = Zoomed(s, 1, 0.5);
        double span = s.SpanOr(Def), end = s.End!.Value;
        Assert.Equal(Def / Math.Pow(1.1, 5), span, 1.0);
        s = s.By(-600, First + span, Now);
        Assert.Equal(span, s.SpanOr(Def));
        Assert.Equal(end - 600, s.End!.Value, 1e-6);
    }

    [Fact]
    public void TheKeysStepDoubleHalveAndPage()
    {
        var s = new ChartScroll().Step(zoomOut: true, Def, First, Now);
        Assert.Equal(2 * Def, s.Span);
        s = s.Step(zoomOut: false, Def, First, Now);
        Assert.False(s.Away);
        s = s.Page(forward: false, Def, First, Now);
        Assert.Equal(Now - Def / 2, s.End);
        Assert.False(s.Page(forward: true, Def, First, Now).Away);
    }

    [Fact]
    public void TheViewOnlyWhileAway()
    {
        Assert.Null(new ChartScroll().View(Now, pill: 0, y: null));
        var y = new ClosedRange(60, 200);
        Assert.Equal(
            new ChartView(Now - Day, y, 1, Span: 7 * Day), new ChartScroll(Now - Day, 7 * Day).View(Now, pill: 1, y));
    }

    /// <summary>The renderer puts the "Now" pill only on a scrolled graph, inside the plot (the button goes there).
    /// </summary>
    [Fact]
    public void NowPillIsInsideThePlotOnlyWhenScrolled()
    {
        var data = new CardData
        {
            Readings = Enumerable.Range(0, 576).Select(i => Now - 2 * Day + i * 300)
                .Select(t => new GraphReading(t, 120 + 30 * Math.Sin(t / 3600), 0)).ToValueList(),
            Now = Now,
        };
        GlucoseCard.Picture Draw(ChartView? view) => GlucoseCard.PictureOf(
            CardSurface.MenubarCard, new Size(340, 196), new GraphConfig(), data, GlucoseUnit.Mgdl, dark: false,
            view: view);
        using var still = Draw(null);
        Assert.NotNull(still.Plot);
        Assert.Null(still.Now);
        using var scrolled = Draw(new ChartView(Now - Day, Now: 1));
        Assert.True(scrolled.Plot!.Value.Contains(scrolled.Now!.Value));
        Assert.Equal(
            new GraphConfig().Hours * 3600, GlucoseCard.ChartSpan(CardSurface.MenubarCard, new GraphConfig()));
    }

    /// <summary>The double tap: the place's window ↔ 3 h, anchored at the pointer.</summary>
    [Fact]
    public void SmartZoomTogglesThreeHours()
    {
        var s = new ChartScroll().SmartZoom(1, Def, First, Now);
        Assert.Equal(new ChartScroll(null, 3 * 3600), s); // anchored at now: keeps following now
        Assert.False(s.SmartZoom(1, Def, First, Now).Away);
        // the moment under the pointer (3 h ago) stays put: the 3 h window is centred on it
        Assert.Equal(Now - 1.5 * 3600, new ChartScroll().SmartZoom(0.5, Def, First, Now).End);
        // a place that already shows 3 h has nothing to switch to
        Assert.False(new ChartScroll().SmartZoom(1, 3 * 3600, First, Now).Away);
    }

    /// <summary>The spring glides without overshoot, keeps its speed when retargeted and settles.</summary>
    [Fact]
    public void GlideIsCriticallyDamped()
    {
        var g = new Glide(0).To(100, 10, instant: false);
        var last = 0.0;
        for (var k = 1; k <= 60; k++)
        {
            var v = g.Value(10 + k / 100.0);
            Assert.InRange(v, last, 100); // no bounce
            last = v;
        }
        Assert.Equal(100, g.Value(10.7));
        Assert.True(g.Settled(10.7));
        var speed = g.VelocityAt(10.05);
        g = g.To(200, 10.05, instant: false);
        Assert.Equal(speed, g.VelocityAt(10.05), 1e-9); // no jolt when the target moves
        g = g.To(5, 11, instant: true);
        Assert.Equal(5, g.Value(11));
        Assert.True(g.Settled(11));
    }

    static readonly ClosedRange wide = new(40, 300), narrow = new(60, 200);

    /// <summary>The y range and the Now pill ease; the first target (where the panel opens) is taken as is; with
    /// Windows' animation effects off they jump.</summary>
    [Fact]
    public void EaseGlidesTheYRangeAndThePill()
    {
        var e = new ChartEase();
        e.Retarget(wide, away: false, 0, instant: false);
        Assert.Null(e.View(new(), Def, Now, 0)); // opened at now: the renderer's own
        var away = new ChartScroll().By(-3600, First + Def, Now);
        e.Retarget(narrow, away: true, 1, instant: false);
        var mid = e.View(away, Def, Now, 1.05)!;
        Assert.InRange(mid.Now, 0.001, 0.999);
        Assert.InRange(mid.Y!.Value.LowerBound, 40.001, 59.999);
        Assert.Equal(new ChartView(Now - 3600, narrow, 1), e.View(away, Def, Now, 2));
        // back to now: the window glides there, the pill fades, then the renderer's own window again
        e.GoBack(Now - 3600, Def, 3, instant: false);
        e.Retarget(wide, away: false, 3, instant: false);
        var going = e.View(new(), Def, Now, 3.05)!;
        Assert.InRange(going.End, Now - 3599, Now - 1);
        Assert.True(going.Now > 0);
        Assert.Null(e.View(new(), Def, Now, 4));
        var still = new ChartEase();
        still.Retarget(wide, away: false, 0, instant: true);
        still.Retarget(narrow, away: true, 1, instant: true);
        Assert.Equal(new ChartView(Now - 3600, narrow, 1), still.View(away, Def, Now, 1));
        Assert.True(still.Settled(1));
    }

    /// <summary>The pump card's motion (docs/54 G7): it moves when what the card shows moved, not when it only aged; it
    /// springs from 0 to 1 and settles; with animation effects off it is drawn still.</summary>
    [Fact]
    public void ThePumpMovesOnlyWhenItsCardChanged()
    {
        const long t = (long)Now;
        var a = new PumpCard { T = t - 60, Iob = 1.2, Rate = 0.8 };
        var aged = a with { T = t };
        Assert.False(ChartEase.PumpMoves(a, aged));
        Assert.False(ChartEase.PumpMoves(null, null));
        Assert.True(ChartEase.PumpMoves(null, a) && ChartEase.PumpMoves(a, null));
        var more = a with { Iob = 2.4 };
        Assert.True(ChartEase.PumpMoves(a, more));
        PumpCard Paused(long? end) => a with { States = [new(OverrideKind.Paused, t - 60, end)] };
        Assert.True(ChartEase.PumpMoves(Paused(t + 600), Paused(null)));
        Assert.False(ChartEase.PumpMoves(Paused(t + 600), Paused(t + 900)));
        var e = new ChartEase();
        e.Pump(a, aged, 0, instant: false);
        Assert.Null(e.Motion(0));
        e.Pump(a, more, 1, instant: false);
        var mid = e.Motion(1.1)!;
        Assert.Equal(a, mid.From);
        Assert.InRange(mid.T, 0.001, 0.999);
        Assert.False(e.Settled(1.1));
        Assert.Null(e.Motion(2));
        Assert.True(e.Settled(2));
        var still = new ChartEase();
        still.Pump(a, more, 1, instant: true);
        Assert.Null(still.Motion(1));
    }
}
