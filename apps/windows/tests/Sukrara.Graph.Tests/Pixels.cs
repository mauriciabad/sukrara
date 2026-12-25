// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;

namespace Sukrara.Graph.Tests;

/// <summary>A picture's pixels, as the tests read them.</summary>
static class Pixels
{
    /// <summary>A transparent canvas <paramref name="w"/> × <paramref name="h"/> points with <paramref name="draw"/> on
    /// it.</summary>
    public static SKBitmap Canvas(double w, double h, double scale, Action<Canvas> draw) =>
        GlucoseCard.Paint((int)(w * scale), (int)(h * scale), scale, draw);

    /// <summary>The alpha of the pixel at (<paramref name="x"/>, <paramref name="y"/>).</summary>
    public static byte Alpha(this SKBitmap img, int x, int y) => img.GetPixelSpan()[y * img.RowBytes + x * 4 + 3];

    public static int MaxAlpha(this SKBitmap img)
    {
        var px = img.GetPixelSpan();
        var max = 0;
        for (var i = 3; i < px.Length; i += 4) max = Math.Max(max, px[i]);
        return max;
    }

    /// <summary>The box (px, inclusive) of every pixel more opaque than <paramref name="over"/>; null = none.</summary>
    public static (int MinX, int MinY, int MaxX, int MaxY)? Ink(this SKBitmap img, int over)
    {
        var px = img.GetPixelSpan();
        (int MinX, int MinY, int MaxX, int MaxY)? box = null;
        for (var y = 0; y < img.Height; y++)
            for (var x = 0; x < img.Width; x++)
            {
                if (px[y * img.RowBytes + x * 4 + 3] <= over) continue;
                box = box is { } b
                    ? (Math.Min(b.MinX, x), Math.Min(b.MinY, y), Math.Max(b.MaxX, x), Math.Max(b.MaxY, y)) : (x, y, x, y);
            }
        return box;
    }
}
