// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The value beside an alert's words, readable from across the room (docs/65-windows-look.md, A4): large on its
/// range's colour, struck through on grey once old, as the card says it (surface <c>alert-notification</c>). Windows shows
/// it 48 points wide.</summary>
/// <param name="Look">The card's look of the reading, in the person's unit.</param>
/// <param name="Mgdl">Its value, for the range.</param>
sealed record AlertPicture(GlucoseLook Look, int Mgdl, Bands Bands)
{
    public const int Points = 48;
    /// <summary>Drawn for the sharpest screens (200 %); Windows makes it smaller.</summary>
    public const int Pixels = Points * 2;

    static readonly Color grey = Color.Hex(0x5F5F5F), inRange = Color.Hex(0x1C1C1E);

    /// <summary>The square's colour: the range's; grey for a value that is no longer now's; black in range, where the alert
    /// is about how fast it moves and a colour would warn about the value.</summary>
    internal Color Fill => Look.Strike ? grey : RangeState.Of(Mgdl, Bands)?.Color(dark: false) ?? inRange;

    /// <summary>As PNG; null when the look has no value to show.</summary>
    public byte[]? Png()
    {
        if (Look.Text is not { Length: > 0 } text) return null;
        using var picture = new SKBitmap(new SKImageInfo(Pixels, Pixels, SKColorType.Rgba8888, SKAlphaType.Premul));
        using (var sk = new SKCanvas(picture))
        {
            sk.Clear(SKColors.Transparent);
            var ctx = new Canvas(sk);
            ctx.ScaleBy((double)Pixels / Points, (double)Pixels / Points);
            ctx.SetFillColor(Fill);
            ctx.Fill(DrawPath.RoundedRect(new Rect(0, 0, Points, Points), 8, 8));
            // "64" as large as the square lets it, "102" and "22,2" as wide
            const double room = Points - 8;
            var size = 30.0;
            size = Math.Min(size, size * room / Ink.Width(text, Ink.Font(size, FontWeight.Bold)));
            var font = Ink.Font(size, FontWeight.Bold);
            var ink = Ink.Bounds(text, font);
            Ink.Draw(
                ctx, text, Points / 2.0, Points / 2.0 + ink.Y + ink.Height / 2, font, MenubarInk.On(Fill), align: 0.5,
                strike: Look.Strike);
        }
        using var data = picture.Encode(SKEncodedImageFormat.Png, 100);
        return data.ToArray();
    }
}
