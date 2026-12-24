// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>The pump pages' pictures, drawn by the renderer itself: the active insulin shape alone on the page's ground
/// (its tiles, the <i>How to read it</i> grid) and the pump status line's statuses (<see cref="Tile"/>,
/// <see cref="Stretch"/>).</summary>
public static class PumpPreview
{
    /// <summary>What the shape says while the pump hasn't: the settings' example (<c>ExampleCard</c>), u, u/h and u.
    /// </summary>
    public const double ExampleIob = 6.2, ExampleRate = 0.57, ExamplePeak = 4.4;

    /// <summary><i>How to read it</i>'s columns, active insulin: none, a little, some, and the two that end at
    /// <paramref name="darkest"/>, the darkest colour's.</summary>
    public static ValueList<double> Columns(double darkest) => darkest < 4
        ? [0, darkest / 8, darkest / 4, darkest / 2, darkest]
        : [0, 0.5, 2, Num.Rounded(Math.Sqrt(2 * darkest)), darkest];

    /// <summary>A shape's input at <paramref name="now"/>: <paramref name="iob"/> active (null = no data),
    /// <paramref name="rate"/> going in (u/h), her <paramref name="usual"/>.</summary>
    public static PumpCard Card(
        long now, double? iob, double? rate, double usual, PumpFlow flow = PumpFlow.Flowing, OverrideKind? state = null,
        PumpCard.BolusNow? bolus = null) => new()
        {
            T = now - 60,
            Iob = iob,
            Rate = rate,
            Flow = flow,
            Usual = usual,
            Bolus = bolus,
            States = state is { } s ? [new PumpCard.State(s)] : [],
        };

    /// <summary><paramref name="card"/>'s shape in <paramref name="kind"/> as an image <paramref name="side"/> points
    /// square at <paramref name="scale"/>, on <paramref name="ground"/> (the page's colour behind it), with her scale
    /// (<paramref name="look"/>); null when the card has no shape.</summary>
    public static SKBitmap? Image(
        PumpCard card, PumpShapeKind kind, PumpScale look, long now, CardWords words, double side, double scale,
        Color ground, bool dark)
    {
        if (PumpFace.Of(card, kind, now, look.Tip(card.Usual), ValueSet<OverrideKind>.Empty, words) is not { } face)
            return null;
        return Picture(side, side, scale, ctx =>
        {
            var inks = PumpInks.Of(face, look.Peak(card.Peak), new PumpRgb(ground), GraphPalette.Of(dark));
            PumpShape.Draw(ctx, face, inks, new Point(side / 2, side / 2), side * 0.42, 1, words);
        });
    }

    /// <summary>The status tile's corners, dp: a piece cut from the graph, softened; less at the bottom, over the line.
    /// </summary>
    const double TileTopDp = 12, TileBottomDp = 4;
    /// <summary>The tile's icon, of the tile's side, and how far its hatching and dots stop from it (dp).</summary>
    const double TileIcon = 0.56, TileClearDp = 1.6;
    /// <summary>The tile's dots are this much larger than the graph's: a few of them, not a screen.</summary>
    const double TileDots = 1.4;
    /// <summary>The side a tile is laid out for (dp, Android's row): another size is the same picture to
    /// scale.</summary>
    const double TileDp = 40;

    /// <summary>A status's tile's ground (contracts/graph/pump/bands.json <c>tile</c>): its colour and opacity (0…255).
    /// The status's own colour where it has one, grey where it takes the graph's away or has none; never the range's
    /// green. </summary>
    internal static (PumpRgb Color, int Alpha) TileGround(FloorKind kind, GraphPalette pal)
    {
        var dark = pal.Dark;
        var soft = new PumpRgb(pal.InkSoft);
        return kind switch
        {
            FloorKind.Less => (PumpBands.Less(dark), dark ? 0x40 : 0x2A),
            FloorKind.More => (PumpBands.More(dark), dark ? 0x40 : 0x2A),
            FloorKind.Sleep => (PumpBands.Sleep(dark), dark ? 0x40 : 0x2A),
            FloorKind.Limited => (soft, 0x17),
            FloorKind.Manual => (soft, dark ? 0x18 : 0x34),
            _ => (soft, dark ? 0x4C : 0x3C),
        };
    }

    /// <summary>THE picture of a status of the line in a settings row, <paramref name="side"/> points square on the
    /// row's
    /// <paramref name="ground"/>: a tile with the status's own colour and marks (the graph's own:
    /// <see cref="PumpBands"/>), kept clear of its icon, and its line under it. Without <paramref name="shade"/>
    /// (<i>Only the line</i>): the tile's outline alone. <paramref name="contrast"/>: Windows' contrast themes outline
    /// it.</summary>
    public static SKBitmap Tile(
        FloorKind kind, bool shade, double side, double scale, Color ground, bool dark, bool contrast = false) =>
        Picture(side, side, scale, ctx =>
        {
            var pal = GraphPalette.Of(dark);
            double s = side, d = side / TileDp;
            var lineY = s - PumpFloor.ThickDp * d / 2;
            var bottom = lineY - PumpFloor.ThickDp * d / 2 - 1.6 * d;
            DrawPath Shape(double inset) => TilePath(
                new Rect(inset, inset, s - 2 * inset, bottom - 2 * inset), TileTopDp * d - inset,
                TileBottomDp * d - inset);
            var half = s * TileIcon / 2;
            var at = new Rect(s / 2 - half, bottom / 2 - half, 2 * half, 2 * half);
            if (shade)
            {
                var (colour, alpha) = TileGround(kind, pal);
                PumpBands.Row[] rows = [new(0, s, colour.Cg, alpha / 255.0)];
                PumpBands.Drawn[] bands = [new(kind, 0, s)];
                ctx.SaveGState();
                ctx.AddPath(Shape(0));
                ctx.Clip();
                PumpBands.FillRows(ctx, rows, bands, 0, s, dark);
                ctx.BeginTransparencyLayer();
                PumpBands.DrawOver(ctx, bands, rows, 0, 0, s, pal, kind == FloorKind.Limited ? d * TileDots : d);
                if (kind is FloorKind.Stopped or FloorKind.Paused or FloorKind.Holding or FloorKind.Limited)
                {
                    // the marks stop short of the icon
                    ctx.SetBlendMode(BlendMode.DestinationOut);
                    ctx.BeginTransparencyLayer();
                    for (var i = 0; i < 16; i++)
                    {
                        double a = i * Math.PI / 8, by = TileClearDp * d;
                        PumpArea.FloorIcon(ctx, kind, at.Offset(by * Math.Cos(a), by * Math.Sin(a)), pal, d);
                    }
                    ctx.EndTransparencyLayer();
                }
                ctx.EndTransparencyLayer();
                ctx.RestoreGState();
            }
            if (!shade || contrast)
            {
                ctx.SetStrokeColor(contrast ? pal.Ink : pal.InkSoft.A(dark ? 0x80 : 0x66));
                ctx.SetLineWidth(d);
                ctx.Stroke(Shape(d / 2));
            }
            PumpArea.DrawSegments(ctx, [new PumpFloor.Drawn(kind, 0, s)], lineY, pal, new PumpRgb(ground), d);
            // nothing shows through the stop sign's mark
            if (kind == FloorKind.Stopped)
            {
                ctx.SetFillColor(ground);
                ctx.FillEllipse(at.Inset(half * 0.4, half * 0.4));
            }
            PumpArea.FloorIcon(ctx, kind, at, pal, d);
        });

    /// <summary>A status's icon alone in its own colour, <paramref name="side"/> points square, where it says what the
    /// pump does now and not what the graph draws (there: <see cref="Tile"/>).</summary>
    public static SKBitmap Icon(FloorKind kind, double side, double scale, bool dark) =>
        Picture(side, side, scale, ctx => PumpArea.FloorIcon(
            ctx, kind, new Rect(0, 0, side, side), GraphPalette.Of(dark), side / PumpFloor.IconDp));

    /// <summary>A rectangle with its two top corners <paramref name="top"/> round and its two bottom ones
    /// <paramref name="low"/>.</summary>
    static DrawPath TilePath(Rect r, double top, double low)
    {
        const double quarter = Math.PI / 2;
        return new DrawPath().Move(new Point(r.MinX + top, r.MinY))
            .AddArc(new Point(r.MaxX - top, r.MinY + top), top, -quarter, 0, clockwise: false)
            .AddArc(new Point(r.MaxX - low, r.MaxY - low), low, 0, quarter, clockwise: false)
            .AddArc(new Point(r.MinX + low, r.MaxY - low), low, quarter, 2 * quarter, clockwise: false)
            .AddArc(new Point(r.MinX + top, r.MinY + top), top, 2 * quarter, 3 * quarter, clockwise: false)
            .CloseSubpath();
    }

    /// <summary>The size a <see cref="Stretch"/> is laid out for, dp.</summary>
    const double StretchW = 280, StretchH = 46;
    /// <summary>The stretch's ranges, dp tall; the status's icon and its line stand under them.</summary>
    const double StretchPlotDp = 30;

    /// <summary>A wide piece of the graph with <paramref name="kind"/> in its middle, <paramref name="width"/> points
    /// wide, as the choice between <i>Line and shading</i> (<paramref name="shade"/>) and <i>Only the line</i> shows
    /// it: the ranges and readings, the status's icon and its line.</summary>
    public static SKBitmap Stretch(
        FloorKind kind, bool shade, double width, double scale, Color ground, bool dark)
    {
        double w = width, d = w / StretchW, h = StretchH * d;
        return Picture(w, h, scale, ctx =>
        {
            var pal = GraphPalette.Of(dark);
            double lineY = h - PumpFloor.ThickDp * d / 2, plot = StretchPlotDp * d;
            double from = w * 0.28, to = w * 0.72;
            PumpBands.Row[] rows =
            [
                new(0, plot * 0.34, pal.Target, (dark ? 0x30 : 0x24) / 255.0),
                new(plot * 0.34, plot, pal.Tight, (dark ? 0x4C : 0x3C) / 255.0),
            ];
            PumpBands.Drawn[] bands = shade ? [new(kind, from, to)] : [];
            PumpBands.FillRows(ctx, rows, bands, 0, w, dark);
            PumpBands.DrawOver(ctx, bands, rows, 0, 0, plot, pal, d);
            ctx.SetFillColor(pal.Tight);
            var n = (int)(w / (4.6 * d));
            var r = 1.2 * d;
            for (var i = 0; i <= n; i++)
            {
                var x = w * i / n;
                var y = plot * (0.66 - 0.12 * Math.Sin(6.4 * i / n + 0.4));
                ctx.FillEllipse(new Rect(x - r, y - r, 2 * r, 2 * r));
            }
            PumpArea.DrawSegments(ctx, [new PumpFloor.Drawn(kind, from, to)], lineY, pal, new PumpRgb(ground), d);
            var gh = PumpFloor.IconDp * d;
            var top = lineY - PumpFloor.ThickDp * d / 2 - gh - 1 * d;
            PumpArea.FloorIcon(ctx, kind, new Rect(from, top, gh, gh), pal, d);
        });
    }

    /// <summary>What <paramref name="draw"/> puts on a clear picture <paramref name="w"/> × <paramref name="h"/> points
    /// at
    /// <paramref name="scale"/>.</summary>
    static SKBitmap Picture(double w, double h, double scale, Action<Canvas> draw) =>
        GlucoseCard.Paint(Num.Int(w * scale), Num.Int(h * scale), scale, draw);
}
