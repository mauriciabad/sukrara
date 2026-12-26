// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The things Windows' icon font has no picture of, as line icons of its weight (PaneIcon.swift; Android's
/// <c>ds_ic_dia_pump</c>, <c>ds_ic_dia_set</c> and <c>ds_ic_label</c>, on their grid of 960).</summary>
enum PaneIcon
{
    /// <summary>An insulin pump with its tube.</summary>
    Pump,
    /// <summary>An infusion set: the pad, its connector and the tube.</summary>
    Set,
    /// <summary>A label: names.</summary>
    Label,
}

static class PaneIcons
{
    extension(PaneIcon icon)
    {
        /// <summary>The icon in <paramref name="ink"/>, <paramref name="side"/> points square, <paramref name="scale"/>
        /// pixels a point.</summary>
        public SKBitmap Draw(double side, double scale, Color ink)
        {
            var px = Math.Max(1, (int)Math.Ceiling(side * scale));
            var picture = new SKBitmap(new SKImageInfo(px, px, SKColorType.Rgba8888, SKAlphaType.Premul));
            using var sk = new SKCanvas(picture);
            sk.Clear(SKColors.Transparent);
            var ctx = new Canvas(sk);
            var box = icon.Bounds;
            // its lines as thick as the icon font's
            var k = side / 760;
            var line = 1.2 * side / 16 / k;
            ctx.ScaleBy(scale, scale);
            ctx.TranslateBy(side / 2, side / 2);
            ctx.ScaleBy(k, k);
            ctx.TranslateBy(-box.MidX, -box.MidY);
            ctx.SetStrokeColor(ink);
            ctx.SetFillColor(ink);
            ctx.SetLineWidth(line);
            ctx.SetLineCap(LineCap.Round);
            ctx.SetLineJoin(LineJoin.Round);
            icon.Lines(ctx, line);
            sk.Flush();
            return picture;
        }

        /// <summary>What of the grid its lines' middles fill.</summary>
        Rect Bounds => icon switch
        {
            PaneIcon.Pump => new Rect(160, 160, 640, 640),
            PaneIcon.Set => new Rect(93, 190, 762, 608),
            _ => new Rect(178, 238, 644, 484),
        };

        void Lines(Canvas ctx, double line)
        {
            switch (icon)
            {
                case PaneIcon.Pump:
                    ctx.Stroke(DrawPath.RoundedRect(new Rect(160, 320, 560, 480), 90, 90));
                    ctx.Stroke(new DrawPath().Move(new Point(600, 320)).AddLine(new Point(600, 240))
                        .AddArc(new Point(680, 240), 80, Math.PI, 1.5 * Math.PI, clockwise: false)
                        .AddLine(new Point(800, 160)));
                    ctx.Fill(DrawPath.RoundedRect(new Rect(280, 440, 240, 150), 24, 24));
                    ctx.FillEllipse(new Rect(580, 620, 76, 76));
                    break;
                case PaneIcon.Set:
                    var middle = new Point(328, 563);
                    var tube = new DrawPath().Move(middle).AddCurve(
                        new Point(855, 190), control1: new Point(800, 563), control2: new Point(855, 440));
                    ctx.StrokeEllipse(new Rect(middle.X - 235, middle.Y - 235, 470, 470));
                    // the pad's line stops at both sides of the tube
                    ctx.SaveGState();
                    ctx.SetBlendMode(BlendMode.Clear);
                    ctx.SetLineWidth(3 * line);
                    ctx.SetLineCap(LineCap.Butt);
                    ctx.Stroke(tube);
                    ctx.RestoreGState();
                    ctx.Stroke(tube);
                    ctx.Fill(DrawPath.RoundedRect(new Rect(middle.X - 80, middle.Y - 80, 160, 160), 44, 44));
                    break;
                default:
                    ctx.Stroke(new DrawPath().AddLines(
                    [
                        new Point(178, 238), new Point(604, 238), new Point(822, 480), new Point(604, 722),
                        new Point(178, 722),
                    ]).CloseSubpath());
                    break;
            }
        }
    }
}
