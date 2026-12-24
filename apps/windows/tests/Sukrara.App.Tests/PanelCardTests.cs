// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The overview someone moves through time: the gestures (the Mac's PanelEventLoopTests), what glides, how its
/// pictures reach the screen, and its pill.</summary>
public class PanelCardTests
{
    const double Now = 1_800_000_000;

    static CardData Data(double now = Now, double? iob = null) => new()
    {
        Readings = Enumerable.Range(0, 3 * 288).Select(i => new GraphReading(now - 60 - i * 300, 100 + i % 40))
            .Reverse().ToValueList(),
        Now = now,
        Pump = iob is { } units ? new PumpCard { T = (long)now - 60, Iob = units } : null,
    };

    static FakeClock Clock() => new(steady: true);
    static Func<double> Seconds(FakeClock time) => () => time.Monotonic!.Value;

    static PanelCard Card(FakeClock time, bool still = false, double now = Now)
    {
        var card = new PanelCard(() => still, Seconds(time));
        card.Show(Data(now), new GraphConfig(), GlucoseUnit.Mgdl);
        return card;
    }

    static CardDrawing Drawing(PanelCard card) => card.Drawing(new Size(340, 196), 1, dark: false, contrast: false)!;

    // MARK: the gestures

    [Fact]
    public void AWheelMovesOrZoomsOnlyWhenItIsTheGraphs()
    {
        static ChartGestures.Wheel? Of(int delta, bool sideways = false, bool ctrl = false, bool shift = false) =>
            ChartGestures.Of(delta, sideways, ctrl, shift);
        // sideways: a turn to the right looks later, as in any list
        Assert.True(Of(120, sideways: true) is ChartGestures.Wheel.Scroll { Dx: < 0 });
        Assert.True(Of(-30, sideways: true) is ChartGestures.Wheel.Scroll { Dx: > 0 });
        // Shift+wheel: up looks earlier
        Assert.Equal(new ChartGestures.Wheel.Scroll(48), Of(120, shift: true));
        // Ctrl+wheel and a touchpad's pinch: up or apart zooms in, and back by as much zooms out
        var closer = Assert.IsType<ChartGestures.Wheel.Zoom>(Of(120, ctrl: true));
        var wider = Assert.IsType<ChartGestures.Wheel.Zoom>(Of(-120, ctrl: true));
        Assert.True(closer.Factor > 1);
        Assert.Equal(1, closer.Factor * wider.Factor, 1e-9);
        // a plain wheel is the page's
        Assert.Null(Of(120));
        Assert.Null(Of(0, sideways: true));
    }

    [Fact]
    public void TheContentFollowsTheFinger()
    {
        var card = Card(Clock());
        var hours = new GraphConfig().Hours * 3600.0;
        Assert.False(card.MoveBy(-50, 300)); // nothing is later than now
        Assert.True(card.MoveBy(30, 300)); // a tenth of the plot to the right = a tenth of its time earlier
        Assert.Equal(Now - hours / 10, card.Scroll.End!.Value, 1e-3);
        while (card.MoveBy(3000, 300)) { }
        var first = Now - 60 - (3 * 288 - 1) * 300;
        Assert.Equal(first + hours, card.Scroll.End!.Value, 1e-3); // the oldest reading is at the left edge
    }

    // MARK: what glides

    [Fact]
    public void ItGlidesAndArrives()
    {
        var time = Clock();
        var card = Card(time);
        var changes = 0;
        card.Changed += () => changes++;
        Assert.False(card.Gliding); // where it opens is taken as is
        Assert.Null(Drawing(card).View);
        card.Page(forward: false);
        Assert.Equal(1, changes);
        Assert.True(card.Gliding);
        time.Advance(1);
        Assert.False(card.Gliding);
        Assert.Equal(1, Drawing(card).View!.Now);
        card.GoBack();
        time.Advance(0.05);
        Assert.InRange(Drawing(card).View!.End, Now - 6 * 3600, Now - 1);
        time.Advance(1);
        Assert.Null(Drawing(card).View);
        Assert.Equal(new ChartScroll(), card.Scroll);
    }

    [Fact]
    public void WithoutAnimationEffectsItIsThereAtOnce()
    {
        var card = Card(Clock(), still: true);
        card.Page(forward: false);
        Assert.False(card.Gliding);
        Assert.Equal(1, Drawing(card).View!.Now);
        card.GoBack();
        Assert.False(card.Gliding);
        Assert.Null(Drawing(card).View);
        card.Show(Data(iob: 2), new GraphConfig(), GlucoseUnit.Mgdl);
        Assert.Null(Drawing(card).Motion);
    }

    [Fact]
    public void ThePumpsPartMovesAndOutOfSightEverythingStartsOver()
    {
        var time = Clock();
        var card = Card(time);
        card.Show(Data(iob: 2), new GraphConfig(), GlucoseUnit.Mgdl);
        time.Advance(0.1);
        Assert.NotNull(Drawing(card).Motion);
        card.Page(forward: false);
        card.Reset();
        Assert.False(card.Gliding || card.Scroll.Away);
        Assert.Null(Drawing(card).View);
    }

    [Fact]
    public void ALargerPlaceDrawsAllOfItLarger()
    {
        Assert.Equal(1, CardDrawing.Enlarged(new Size(340, 196)));
        Assert.Equal(2, CardDrawing.Enlarged(new Size(1120, 640)));
        Assert.Equal(1, CardDrawing.Enlarged(new Size(2000, 300))); // the narrower way decides
        var card = Card(Clock());
        using var small = Drawing(card).Draw();
        using var large = card.Drawing(new Size(1120, 640), 1.5, dark: true, contrast: false)!.Draw();
        Assert.Equal((364, 220), (small.Pixels.Width, small.Pixels.Height));
        Assert.Equal((1752, 1032), (large.Pixels.Width, large.Pixels.Height));
        Assert.Equal((12.0, 24.0), (small.Overflow, large.Overflow));
        // where things can be pressed is in the place's own points
        Assert.True(new Rect(0, 0, 1120, 640).Contains(large.Plot!.Value));
        Assert.True(large.Plot.Value.Width > 900);
    }

    // MARK: how its pictures reach the screen

    static CardPicture Blank(CardDrawing d) => new(new SKBitmap(1, 1), d.Data.Now, d.Scale);

    [Fact]
    public void AQuickPictureIsThereAtOnce()
    {
        var shown = new List<double>();
        var painter = new CardPainter(p => shown.Add(p.At), Seconds(Clock()), Blank);
        painter.Paint(Drawing(Card(Clock())));
        painter.Paint(Drawing(Card(Clock(), now: Now + 1)));
        Assert.Equal([Now, Now + 1], shown);
    }

    /// <summary>A slow drawing goes to another thread; of what is asked for meanwhile only the newest is drawn, and an
    /// older picture never comes after a newer one.</summary>
    [Fact]
    public Task ASlowPictureNeverComesAfterANewerOne() => MainThread.Run(async () =>
    {
        var time = Clock();
        var shown = new List<double>();
        var drawn = new List<double>();
        using var go = new SemaphoreSlim(0);
        var ui = Environment.CurrentManagedThreadId;
        var painter = new CardPainter(p => shown.Add(p.At), Seconds(time), d =>
        {
            lock (drawn) drawn.Add(d.Data.Now);
            if (Environment.CurrentManagedThreadId != ui) go.Wait();
            time.Advance(0.02);
            return Blank(d);
        });
        void Paint(double now) => painter.Paint(Drawing(Card(time, still: true, now)));
        int Drawn() { lock (drawn) return drawn.Count; }

        Paint(Now); // the first at once: nothing is on screen
        Assert.Equal([Now], shown);
        for (var i = 1; i <= 4; i++)
        {
            Paint(Now + i);
            await MainThread.Until(() => Drawn() >= 2);
        }
        Assert.Equal([Now], shown); // the window went on meanwhile
        // the PC slept: what is on screen is an hour old, so the picture of now doesn't wait for the slow one
        Paint(Now + 3600);
        Assert.Equal([Now, Now + 3600], shown);
        go.Release(8);
        Paint(Now + 3601);
        await MainThread.Until(() => shown.Count == 3);
        // the slow one came back in between, and never showed; those overtaken were never drawn
        Assert.Equal([Now, Now + 3600, Now + 3601], shown);
        Assert.Equal([Now, Now + 1, Now + 3600, Now + 3601], drawn);
    });

    /// <summary>A picture that can't be drawn doesn't end the app, and the one before doesn't stay as if it were now's;
    /// the next good one is there at once. On this thread or, when drawing is slow, on another.</summary>
    [Theory]
    [InlineData(0.001)]
    [InlineData(0.02)]
    public Task APictureThatFailsGoesAndTheNextComes(double each) => MainThread.Run(async () =>
    {
        var time = Clock();
        var (shown, lost, broken) = (new List<double>(), 0, false);
        var painter = new CardPainter(
            p => shown.Add(p.At), Seconds(time), d =>
            {
                time.Advance(each);
                return Volatile.Read(ref broken) ? throw new InvalidOperationException("no") : Blank(d);
            }, () => lost++);
        void Paint(double now) => painter.Paint(Drawing(Card(time, still: true, now)));

        Paint(Now);
        Volatile.Write(ref broken, true);
        Paint(Now + 1);
        await MainThread.Until(() => lost == 1);
        Assert.Equal([Now], shown);
        Volatile.Write(ref broken, false);
        Paint(Now + 2);
        Assert.Equal([Now, Now + 2], shown);
    });

    /// <summary>A slow drawing that fails after a newer picture came takes nothing away.</summary>
    [Fact]
    public Task ALateFailureLeavesTheNewerPicture() => MainThread.Run(async () =>
    {
        var time = Clock();
        var (shown, lost, failed) = (new List<double>(), 0, 0);
        using var go = new SemaphoreSlim(0);
        var ui = Environment.CurrentManagedThreadId;
        var painter = new CardPainter(p => shown.Add(p.At), Seconds(time), d =>
        {
            time.Advance(0.02);
            if (Environment.CurrentManagedThreadId == ui) return Blank(d);
            go.Wait();
            Interlocked.Increment(ref failed);
            throw new InvalidOperationException("no");
        }, () => lost++);
        void Paint(double now) => painter.Paint(Drawing(Card(time, still: true, now)));

        Paint(Now);
        Paint(Now + 1);
        await Task.Yield();
        Paint(Now + 3600);
        go.Release();
        await MainThread.Until(() => Volatile.Read(ref failed) == 1);
        await Task.Delay(50, TestContext.Current.CancellationToken);
        Assert.Equal([Now, Now + 3600], shown);
        Assert.Equal(0, lost);
    });

    // MARK: the pill

    [Fact]
    public void EveryPillDoesWhatItSays()
    {
        const AlertStatus.Side low = AlertStatus.Side.Low, high = AlertStatus.Side.High;
        var dose = new GraphMark(Now, "rapid", 4);
        static PillAction? Of(AlertStatus status, bool canAdd = true, bool muteAll = false) =>
            PillAction.Of(status, canAdd, muteAll);
        Assert.Null(Of(AlertStatus.None));
        Assert.Equal(new PillAction.Treat(Treatment.Kind.Carbs), Of(new AlertStatus.Needed(low)));
        Assert.Equal(new PillAction.Treat(Treatment.Kind.Rapid), Of(new AlertStatus.Needed(high)));
        // a PC that can't log has no button there
        Assert.Null(Of(new AlertStatus.Needed(low), canAdd: false));
        Assert.Equal(new PillAction.Quiet(AlertSide.High), Of(new AlertStatus.Taken(high, dose, Now), canAdd: false));
        Assert.Equal(new PillAction.Quiet(AlertSide.Low), Of(new AlertStatus.Paused(low, Now)));
        // while Mute all is on, a paused side's way out is Mute all's
        Assert.Equal(new PillAction.MuteAll(), Of(new AlertStatus.Paused(low, Now), muteAll: true));
        Assert.Equal(new PillAction.MuteAll(), Of(new AlertStatus.Muted(Now)));
    }
}
