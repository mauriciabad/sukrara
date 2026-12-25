// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.Graph;

public static partial class GlucoseCard
{
    /// <summary>The range of <paramref name="config"/> the newest reading of <paramref name="data"/> is in, null in
    /// range or without a reading: the tray icon colours its number with that range's colour on the card
    /// (<c>RangeState.Color</c>, #257), like the Mac's menu bar and Android's status bar (the Mac's
    /// <c>GlucoseCard.range</c>).</summary>
    public static RangeState? Range(CardData data, GraphConfig config) =>
        // the value as written (whole mg/dL): 179.6 reads 180, so it is high like the card's 180
        data.Latest is { } latest ? RangeState.Of(latest.Sgv, config.Bands.Sane()) : null;

    /// <summary>The symbol a text place shows instead of a value for no readings for 20 min.</summary>
    public const string NoReadingsSymbol = GlucoseLook.NoReadingsSymbol;

    /// <summary>The trend mark as a picture for text places that can show one (the tray icon, its flyout): THE card's
    /// arrow in <paramref name="arrows"/>' style (<c>DrawTrend</c>: turned to <c>TrendAngle.MarkDeg</c> of
    /// <paramref name="rate"/> / <paramref name="band"/> and doubled with <paramref name="band"/> ±3, or the band's
    /// stacked arrows, none when steady), or the "no trend" ring for <paramref name="rate"/> null.
    /// <paramref name="size"/> points square (stacked arrows wider than it narrow their heads:
    /// <see cref="ArrowStack"/>), <paramref name="scale"/> pixels per point, drawn in
    /// <paramref name="color"/>.</summary>
    public static SKBitmap TrendImage(
        double? rate, int? band, ArrowStyle arrows, double size, Color color, double scale = 2)
    {
        var px = Math.Max(4, (int)(size * scale));
        return Paint(px, px, scale, ctx =>
        {
            ctx.TranslateBy(size / 2, size / 2);
            if (rate is not { } r)
            {
                var radius = TrendMark.RingRadius(size);
                ctx.SetStrokeColor(color);
                ctx.SetLineWidth(TrendMark.RingStroke(size));
                ctx.StrokeEllipse(new Rect(-radius, -radius, 2 * radius, 2 * radius));
            }
            else if (arrows == ArrowStyle.Stacked)
            {
                ArrowStack.Draw(ctx, TrendAngle.Stack(band ?? TrendRate.PlainBand(r)), size, room: size, color);
            }
            else
            {
                ctx.Rotate(TrendAngle.MarkDeg(r, band ?? TrendRate.PlainBand(r), arrows) * Math.PI / 180);
                DrawArrow(ctx, size, color, twice: band is { } b && TrendAngle.IsDouble(b));
            }
        });
    }
}
