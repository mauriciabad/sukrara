// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;

namespace Sukrara.Graph.Tests;

/// <summary>The drawing layer keeps CoreGraphics' rules: the twins of the Mac's drawing code depend on each of them.
/// </summary>
public class DrawingTests
{
    static readonly Color Red = Color.Hex(0xFF0000), Blue = Color.Hex(0x0000FF);

    static SKBitmap Draw(Action<Canvas> body, int w = 100, int h = 100)
    {
        var bmp = new SKBitmap(new SKImageInfo(w, h, SKColorType.Rgba8888, SKAlphaType.Premul));
        using var sk = new SKCanvas(bmp);
        sk.Clear(SKColors.Transparent);
        body(new Canvas(sk));
        sk.Flush();
        return bmp;
    }

    [Fact]
    public void AnArcGoesTheWayTheMacsDoes()
    {
        // a ring's segment: from 12 o'clock with growing angles = clockwise on screen (y-down)
        using var quarter = Draw(c =>
        {
            c.SetStrokeColor(Red);
            c.SetLineWidth(10);
            c.AddArc(new Point(50, 50), 30, -Math.PI / 2, 0, clockwise: false);
            c.StrokePath();
        });
        Assert.Equal(255, quarter.GetPixel(71, 29).Alpha);
        Assert.Equal(0, quarter.GetPixel(29, 29).Alpha);
        using var other = Draw(c =>
        {
            c.SetStrokeColor(Red);
            c.SetLineWidth(10);
            c.AddArc(new Point(50, 50), 30, -Math.PI / 2, 0, clockwise: true);
            c.StrokePath();
        });
        Assert.Equal(0, other.GetPixel(71, 29).Alpha);
        Assert.Equal(255, other.GetPixel(29, 29).Alpha);
    }

    [Fact]
    public void AWholeTurnIsAWholeRing()
    {
        using var ring = Draw(c =>
        {
            c.SetStrokeColor(Red);
            c.SetLineWidth(10);
            c.AddArc(new Point(50, 50), 30, -Math.PI / 2, 1.5 * Math.PI, clockwise: false);
            c.StrokePath();
        });
        foreach (var (x, y) in new[] { (50, 20), (80, 50), (50, 80), (20, 50) })
            Assert.Equal(255, ring.GetPixel(x, y).Alpha);
    }

    [Fact]
    public void ALayerIsFadedAsOnePicture()
    {
        using var img = Draw(c =>
        {
            c.SaveGState();
            c.SetAlpha(0.5);
            c.BeginTransparencyLayer();
            c.SetFillColor(Red);
            c.Fill(new Rect(0, 0, 60, 60));
            c.Fill(new Rect(40, 40, 60, 60));
            c.EndTransparencyLayer();
            c.RestoreGState();
            // after the layer the alpha is whole again
            c.Fill(new Rect(0, 90, 10, 10));
        });
        Assert.Equal(img.GetPixel(10, 10).Alpha, img.GetPixel(50, 50).Alpha);
        Assert.InRange(img.GetPixel(50, 50).Alpha, 126, 129);
        Assert.Equal(255, img.GetPixel(5, 95).Alpha);
    }

    [Fact]
    public void ErasingWithALayerCutsWhatIsUnderIt()
    {
        using var img = Draw(c =>
        {
            c.SetFillColor(Blue);
            c.Fill(new Rect(0, 0, 100, 100));
            c.SaveGState();
            c.SetBlendMode(BlendMode.DestinationOut);
            c.FillEllipse(new Rect(25, 25, 50, 50));
            c.RestoreGState();
        });
        Assert.Equal(0, img.GetPixel(50, 50).Alpha);
        Assert.Equal(255, img.GetPixel(5, 5).Alpha);
    }

    [Fact]
    public void DrawingThePathTakesIt()
    {
        using var img = Draw(c =>
        {
            c.AddRect(new Rect(0, 0, 50, 50));
            c.SetFillColor(Red);
            c.FillPath();
            c.SetFillColor(Blue);
            c.FillPath();
        });
        Assert.Equal(SKColors.Red, img.GetPixel(25, 25));
    }

    [Fact]
    public void AddingAnEmptyPathKeepsThePoint()
    {
        var p = new DrawPath().Move(new Point(10, 20)).AddPath(new DrawPath()).AddLine(new Point(30, 20));
        Assert.Equal(new Rect(10, 20, 20, 0), p.BoundingBoxOfPath);
    }

    [Fact]
    public void TheStateComesBack()
    {
        using var img = Draw(c =>
        {
            c.SetFillColor(Red);
            c.SaveGState();
            c.SetFillColor(Blue);
            c.TranslateBy(50, 0);
            c.RestoreGState();
            c.Fill(new Rect(0, 0, 20, 20));
        });
        Assert.Equal(SKColors.Red, img.GetPixel(10, 10));
    }

    [Fact]
    public void AWidthGrowsWithTheSizeAndDigitsKeepTheirOwn()
    {
        var f = Ink.Font(100, FontWeight.Bold, rounded: true);
        Assert.Equal(Ink.Width("108", f), Ink.Width("108", Ink.Font(50, FontWeight.Bold, rounded: true)) * 2, 6);
        // equal digits stood too far apart on the big number (docs/16-graph.md, "Value and rings")
        Assert.True(Ink.Width("1", f) < Ink.Width("8", f) * 0.8);
        Assert.InRange(f.CapHeight, 60, 80);
    }

    [Fact]
    public void TheInksBoxIsYUpFromTheBaseline()
    {
        var f = Ink.Font(100, FontWeight.Bold, rounded: true);
        var eight = Ink.Bounds("8", f);
        Assert.InRange(eight.MinY, -4, 1);
        Assert.InRange(eight.MaxY, f.CapHeight - 4, f.CapHeight + 6);
        Assert.True(Ink.Bounds("4,5", f).MinY < -5, "a decimal comma reaches under the baseline");
    }

    [Fact]
    public void ACharacterTheFontLacksIsStillDrawn()
    {
        // the rounded face is cut down to numbers and a few marks: anything else comes from another one
        Assert.True(Ink.Width("♛", Ink.Font(20, FontWeight.Bold, rounded: true)) > 5);
        using var img = Draw(c => Ink.Draw(c, "あ", 10, 80, Ink.Font(60, FontWeight.Regular), Red));
        Assert.Contains(img.Pixels, p => p.Alpha > 200);
    }

    [Fact]
    public void TheWidthModelIsTheMacs()
    {
        Assert.Equal(10 * (0.72 * 2 + 0.96), TextModel.Width("45m", 10), 9);
        Assert.Equal(10 * (0.72 * 2 + 0.38 + 0.68), TextModel.Width("4.5u", 10), 9);
    }
}
