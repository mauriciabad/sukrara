// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The overview someone can move through time, without its view (PanelView.swift's <c>PanelCard</c>; the view
/// is <c>CardView</c>): what it shows, where its graph looks and what still glides. Used on the UI thread.</summary>
/// <param name="still">Windows' <i>Animation effects</i> are off: everything is where it goes at once.</param>
/// <param name="seconds">null = <see cref="Glide.Seconds"/>.</param>
sealed class PanelCard(Func<bool> still, Func<double>? seconds = null)
{
    static readonly Log log = new("panel");

    readonly Func<double> seconds = seconds ?? Glide.Seconds;
    ChartEase ease = new();
    CardData? data;
    GraphConfig graph = new();
    GlucoseUnit unit;

    /// <summary>What is on screen isn't what it should be any more: draw it again, every frame while
    /// <see cref="Gliding"/>.</summary>
    public event Action? Changed;

    public ChartScroll Scroll { get; private set; } = new();

    /// <summary>Something is still on its way.</summary>
    public bool Gliding => !ease.Settled(At);

    double At => seconds();

    double Now => data?.Now ?? 0;
    /// <summary>The place's own length, <i>Time shown</i>.</summary>
    double Own => GlucoseCard.ChartSpan(CardSurface.MenubarCard, graph) ?? 12 * 3600;
    /// <summary>The oldest reading: the graph goes back no further.</summary>
    double First => data?.Readings is [var first, ..] ? first.T : Now;

    /// <summary>Shows <paramref name="now"/> with the person's settings; the pump's part moves there from what it was
    /// (docs/54 G7).</summary>
    public void Show(CardData now, GraphConfig config, GlucoseUnit inUnit)
    {
        var before = data;
        (data, graph, unit) = (now, config, inUnit);
        if (before != null) ease.Pump(before.Pump, now.Pump, At, still());
        Aim();
    }

    /// <summary>The content follows the finger by <paramref name="dx"/> pt of a plot <paramref name="plotWidth"/> wide:
    /// to the right shows earlier readings. False = it is at its edge.</summary>
    public bool MoveBy(double dx, double plotWidth)
    {
        var span = Scroll.SpanOr(Own);
        return Look(Scroll.By(-dx * span / Math.Max(plotWidth, 1), First + span, Now));
    }

    /// <param name="anchor">The moment that stays in place, 0…1 of the plot.</param>
    public bool ZoomBy(double factor, double anchor) => Look(Scroll.Zoom(factor, anchor, Own, First, Now));

    /// <summary>Between the place's own window and 3 h.</summary>
    public bool SmartZoom(double anchor) => Look(Scroll.SmartZoom(anchor, Own, First, Now));

    /// <summary>One step in or out, for the keyboard and Narrator.</summary>
    public bool Step(bool zoomOut) => Look(Scroll.Step(zoomOut, Own, First, Now));

    /// <summary>Half a window earlier or later.</summary>
    public bool Page(bool forward) => Look(Scroll.Page(forward, Own, First, Now));

    /// <summary>Back to now and the place's own window, end and length gliding there together.</summary>
    public void GoBack()
    {
        if (!Scroll.Away) return;
        ease.GoBack(Scroll.End ?? Now, Scroll.SpanOr(Own), At, still());
        Look(new ChartScroll());
    }

    /// <summary>It went out of sight: it opens at now again, with nothing on its way.</summary>
    public void Reset()
    {
        (Scroll, ease) = (new ChartScroll(), new ChartEase());
        Aim();
    }

    bool Look(ChartScroll to)
    {
        if (to == Scroll) return false;
        Scroll = to;
        Aim();
        return true;
    }

    /// <summary>The y range and the Now pill go where the window in sight wants them.</summary>
    void Aim()
    {
        if (data is null) return;
        ease.Retarget(YRange(data), Scroll.Away, At, still());
        Changed?.Invoke();
    }

    /// <summary>The y range of the window in sight; null = the renderer's own. It is asked for in the middle of a
    /// gesture, where an error would end the app, and its alerts with it.</summary>
    ClosedRange? YRange(CardData shown)
    {
        try
        {
            return GlucoseCard.YRange(
                CardSurface.MenubarCard, graph, shown.Readings, Scroll.End ?? Now, Scroll.Span);
        }
        catch (Exception e)
        {
            log.Error("the graph's y range wasn't worked out", e);
            return null;
        }
    }

    /// <summary>The drawing for this moment in a place <paramref name="size"/> large; null = there is nothing to show
    /// yet. </summary>
    public CardDrawing? Drawing(Size size, double scale, bool dark, bool contrast) => data is null ? null
        : new CardDrawing(data, graph, unit, size, scale, dark, contrast)
        {
            View = ease.View(Scroll, Own, Now, At),
            Motion = ease.Motion(At),
        };
}

/// <summary>Everything one picture of the overview is made of: a value, so it can be drawn on any thread.</summary>
/// <param name="Size">The place's size (pt).</param>
/// <param name="Scale">The screen's pixels per pt.</param>
sealed record CardDrawing(
    CardData Data, GraphConfig Graph, GlucoseUnit Unit, Size Size, double Scale, bool Dark, bool Contrast)
{
    public ChartView? View { get; init; }
    public CardMotion? Motion { get; init; }

    /// <summary>A place this large draws the overview as the panel does; a larger one grows all of it, words too, so it
    /// reads from further away.</summary>
    static readonly Size full = new(560, 320);
    const double Largest = 2.5;

    /// <summary>How many times larger than in the panel everything is drawn at <paramref name="size"/>.</summary>
    public static double Enlarged(Size size) =>
        Math.Clamp(Math.Min(size.Width / full.Width, size.Height / full.Height), 1, Largest);

    public CardPicture Draw()
    {
        var by = Enlarged(Size);
        using var picture = GlucoseCard.PictureOf(
            CardSurface.MenubarCard, new Size(Size.Width / by, Size.Height / by), Graph, Data, Unit, Dark,
            scale: Scale * by, view: View, contrast: Contrast, motion: Motion);
        Rect? Place(Rect? r) => r is { } at ? new Rect(at.X * by, at.Y * by, at.Width * by, at.Height * by) : null;
        // the windows' own order of the colours
        return new CardPicture(picture.Image.Copy(SKColorType.Bgra8888), Data.Now, Scale)
        {
            Overflow = picture.Overflow * by,
            Plot = Place(picture.Plot),
            Now = Place(picture.Now),
            Pill = Place(picture.Pill),
            PillStatus = picture.PillStatus,
            PumpShape = Place(picture.PumpShape),
            PumpBadges = Place(picture.PumpBadges),
        };
    }
}

/// <summary>One picture of the overview and where in it things can be pressed (<c>GlucoseCard.Picture</c>), in pt of
/// the place it was drawn for.</summary>
/// <param name="At">The moment it shows (epoch s).</param>
sealed record CardPicture(SKBitmap Pixels, double At, double Scale) : IDisposable
{
    /// <summary>The room around the overview in the picture, on every side.</summary>
    public double Overflow { get; init; }
    public Rect? Plot { get; init; }
    public Rect? Now { get; init; }
    public Rect? Pill { get; init; }
    public AlertStatus PillStatus { get; init; } = AlertStatus.None;
    public Rect? PumpShape { get; init; }
    public Rect? PumpBadges { get; init; }

    public void Dispose() => Pixels.Dispose();
}

/// <summary>Brings the overview's drawings to the screen: at once while one takes no more than <see cref="Quick"/>,
/// else on another thread, one at a time and always the newest asked for, so moving the graph never holds up the
/// window. An older picture never comes after a newer one. Used on the UI thread.</summary>
/// <param name="show">Puts a picture on screen; it is disposed after.</param>
/// <param name="seconds">null = <see cref="Glide.Seconds"/>.</param>
/// <param name="draw">null = <c>CardDrawing.Draw</c>.</param>
/// <param name="lost">Takes the picture off the screen: the one of now can't be drawn.</param>
sealed class CardPainter(
    Action<CardPicture> show, Func<double>? seconds = null, Func<CardDrawing, CardPicture>? draw = null,
    Action? lost = null)
{
    static readonly Log log = new("panel");

    /// <summary>Half a frame at 60 a second (s).</summary>
    public const double Quick = 0.008;
    /// <summary>A picture this much older than what there is to show (s) must not stay even for a frame: the panel
    /// opens hours later, or the PC slept.</summary>
    const double TooOld = 60;

    readonly Func<double> seconds = seconds ?? Glide.Seconds;
    long asked, shown;
    (long Turn, CardDrawing Drawing)? waiting;
    bool busy;
    /// <summary>How long the last one took (s); null = none was drawn.</summary>
    double? took;
    /// <summary>The moment the picture on screen shows; null = there is none.</summary>
    double? showing;

    public void Paint(CardDrawing drawing)
    {
        var turn = ++asked;
        if (showing is not { } at || Math.Abs(drawing.Data.Now - at) > TooOld || took <= Quick)
        {
            waiting = null;
            try { Show(turn, Timed(drawing)); }
            catch (Exception e) { Lost(turn, e); }
            return;
        }
        waiting = (turn, drawing);
        if (busy) return;
        busy = true;
        MainActor.Start(PaintWaiting);
    }

    async Task PaintWaiting()
    {
        while (waiting is { } next)
        {
            waiting = null;
            try { Show(next.Turn, await Task.Run(() => Timed(next.Drawing))); }
            catch (Exception e) { Lost(next.Turn, e); }
        }
        busy = false;
    }

    /// <summary>A picture that can't be drawn doesn't end the app, and its alerts with it. The one before goes: an old
    /// glucose must not stay as if it were now's. A newer one that came meanwhile stays.</summary>
    void Lost(long turn, Exception e)
    {
        log.Error("the overview wasn't drawn", e);
        if (turn < shown) return;
        (showing, took) = (null, null);
        lost?.Invoke();
    }

    (CardPicture Picture, double Took) Timed(CardDrawing drawing)
    {
        var start = seconds();
        var picture = draw?.Invoke(drawing) ?? drawing.Draw();
        return (picture, seconds() - start);
    }

    void Show(long turn, (CardPicture Picture, double Took) drawn)
    {
        using var picture = drawn.Picture;
        took = drawn.Took;
        if (turn < shown) return;
        (shown, showing) = (turn, picture.At);
        show(picture);
    }
}
