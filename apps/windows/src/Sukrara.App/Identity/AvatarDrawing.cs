// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Security.Cryptography;
using System.Text;
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>What a generated picture draws, in unit coordinates (y down), before any pixels: the background and white
/// marks with their alpha (PROTOCOL-v2 "Profiles"; the same numbers as Android's <c>AvatarDrawing</c>). Pure, so the
/// geometry is tested against <c>contracts/protocol/identity/avatar-v1.json</c>; <see cref="Image"/> paints it. Every
/// renderer version this app ever shipped stays here unchanged (<see cref="Of"/> dispatches on <c>v</c>); a version
/// this build doesn't know, or no picture, draws the fallback: grey with the name's initial.</summary>
sealed record AvatarDrawing(AvatarDrawing.Ground Background, ValueList<AvatarDrawing.Mark> Marks)
{
    /// <summary>Colours 0xAARRGGBB.</summary>
    public abstract record Ground
    {
        Ground() { }
        /// <summary>Linear, from colour <paramref name="A"/> to colour <paramref name="B"/>.</summary>
        public sealed record Gradient(uint A, uint B, Point From, Point To) : Ground;
        public sealed record Solid(uint Color) : Ground;
    }

    /// <summary>A white mark; <c>Alpha</c> 0–255.</summary>
    public abstract record Mark(int Alpha)
    {
        public sealed record Polygon(ValueList<Point> Points, int Alpha) : Mark(Alpha);
        public sealed record Circle(Point At, double R, int Alpha) : Mark(Alpha);
        /// <summary>A stroked circle, <paramref name="Width"/> in unit coordinates.</summary>
        public sealed record Ring(Point At, double R, double Width, int Alpha) : Mark(Alpha);
        /// <summary>Bold text at 0.5 of the size, its glyph box centred.</summary>
        public sealed record Letter(string Text, int Alpha) : Mark(Alpha);
    }

    public const uint FallbackColor = 0xFF78_909C;

    public static AvatarDrawing Of(Avatar? avatar, string name) =>
        avatar is { IsKnown: true, Version: 1 } ? V1.Draw(avatar, name)
        : new AvatarDrawing(new Ground.Solid(FallbackColor), [new Mark.Letter(Initial(name), V1.LetterAlpha)]);

    /// <summary>One of a picture's whole numbers; 0 for one it doesn't say.</summary>
    public static int NumberOf(Avatar avatar, string key) =>
        avatar.Object.Number(key) is { } n && Share.Text.Fits<int>(n) is { } whole ? whole : 0;

    /// <summary>The name's first letter, upper-cased ("?" for a blank name).</summary>
    public static string Initial(string name) =>
        StringInfo.GetNextTextElement(name.Trim()) is { Length: > 0 } first ? first.ToUpperInvariant() : "?";

    /// <summary>Version 1 (2026-10-17). Frozen: never change what it draws; a new look is a new version.</summary>
    public static class V1
    {
        public static readonly ValueList<(uint A, uint B)> Palettes =
        [
            (0xFF1B_B5C9, 0xFF0B_2E5E), (0xFFC6_F432, 0xFF2E_7D32), (0xFFFF_8A65, 0xFFBF_360C),
            (0xFFBA_68C8, 0xFF4A_148C), (0xFFFF_D54F, 0xFFE6_5100), (0xFF4F_C3F7, 0xFF01_579B),
            (0xFFF0_6292, 0xFF88_0E4F), (0xFF90_A4AE, 0xFF26_3238),
        ];
        public const int LetterAlpha = 240;
        const double M = 0.5;

        /// <summary>Five circles from sha256("sukrara/avatar/v1/dots:" + seed): bytes 4k…4k+3 → r, x, y,
        /// alpha.</summary>
        static ValueList<Mark> Dots(long seed)
        {
            var h = SHA256.HashData(Encoding.UTF8.GetBytes(
                string.Create(CultureInfo.InvariantCulture, $"sukrara/avatar/v1/dots:{seed}")));
            double U(int i) => h[i] / 255.0;
            return
            [
                .. Enumerable.Range(0, 5).Select(k => new Mark.Circle(
                    new Point(0.25 + 0.5 * U(4 * k + 1), 0.25 + 0.5 * U(4 * k + 2)), 0.08 + 0.12 * U(4 * k),
                    90 + (int)(110 * U(4 * k + 3)))),
            ];
        }

        public static AvatarDrawing Draw(Avatar avatar, string name)
        {
            var count = Palettes.Count;
            var (c1, c2) = Palettes[(NumberOf(avatar, "c") % count + count) % count];
            var angle = NumberOf(avatar, "a") * Math.PI / 180;
            double dx = Math.Cos(angle) / 2, dy = Math.Sin(angle) / 2;
            return new AvatarDrawing(
                new Ground.Gradient(c1, c2, new Point(M - dx, M - dy), new Point(M + dx, M + dy)),
                avatar.Object.String("s") switch
                {
                    "cube" => Cube(),
                    "drop" => Drop(),
                    "dots" => Dots(NumberOf(avatar, "n")),
                    "rings" =>
                    [
                        .. new[] { 4, 3, 2, 1 }.Select(i => new Mark.Ring(new Point(M, M), 0.09 * i, 0.03, 60 + 40 * i)),
                    ],
                    _ => [new Mark.Letter(Initial(name), LetterAlpha)],
                });
        }

        static ValueList<Mark> Cube()
        {
            const double w = 0.22;
            return
            [
                new Mark.Polygon(
                    [new(M, M - w * 1.1), new(M + w, M - w * 0.55), new(M, M), new(M - w, M - w * 0.55)], 235),
                new Mark.Polygon(
                    [new(M - w, M - w * 0.55), new(M, M), new(M, M + w * 1.15), new(M - w, M + w * 0.6)], 170),
                new Mark.Polygon(
                    [new(M + w, M - w * 0.55), new(M, M), new(M, M + w * 1.15), new(M + w, M + w * 0.6)], 110),
            ];
        }

        static ValueList<Mark> Drop()
        {
            const double r = 0.2;
            return
            [
                new Mark.Circle(new Point(M, M + r * 0.6), r, 220),
                new Mark.Polygon([new(M - r * 0.93, M + r * 0.3), new(M, M - r * 1.5), new(M + r * 0.93, M + r * 0.3)], 220),
            ];
        }
    }

    // MARK: painting

    /// <summary>The colour of a palette, 0xAARRGGBB.</summary>
    public static Color ColorOf(uint argb) => Color.Hex(argb & 0xFF_FFFF).A((int)(argb >> 24));

    /// <summary>A circular picture <paramref name="size"/> points wide, <paramref name="scale"/> pixels each; the
    /// caller disposes it.</summary>
    public SKBitmap Image(double size, double scale = 2)
    {
        var px = Math.Max(4, (int)Math.Ceiling(size * scale));
        var picture = new SKBitmap(new SKImageInfo(px, px, SKColorType.Rgba8888, SKAlphaType.Premul));
        using var sk = new SKCanvas(picture);
        sk.Clear(SKColors.Transparent);
        sk.Scale(px); // unit coordinates, y down (like Android)
        var c = new Canvas(sk);
        c.AddEllipse(new Rect(0, 0, 1, 1));
        c.Clip();
        Paint(c, sk);
        sk.Flush();
        return picture;
    }

    void Paint(Canvas c, SKCanvas sk)
    {
        switch (Background)
        {
            case Ground.Solid g:
                c.SetFillColor(ColorOf(g.Color));
                c.Fill(new Rect(0, 0, 1, 1));
                break;
            case Ground.Gradient g:
                c.DrawLinearGradient(new Gradient([(ColorOf(g.A), 0), (ColorOf(g.B), 1)]), g.From, g.To, before: true, after: true);
                break;
        }
        foreach (var mark in Marks)
        {
            var white = Color.Hex(0xFF_FFFF).A(mark.Alpha);
            c.SetFillColor(white);
            c.SetStrokeColor(white);
            switch (mark)
            {
                case Mark.Polygon m:
                    c.BeginPath();
                    c.AddLines(m.Points);
                    c.ClosePath();
                    c.FillPath();
                    break;
                case Mark.Circle m: c.FillEllipse(Around(m.At, m.R)); break;
                case Mark.Ring m:
                    c.SetLineWidth(m.Width);
                    c.StrokeEllipse(Around(m.At, m.R));
                    break;
                case Mark.Letter m: DrawLetter(sk, m); break;
            }
        }
    }

    static Rect Around(Point p, double r) => new(p.X - r, p.Y - r, 2 * r, 2 * r);

    /// <summary>White bold letter, its glyph box centred. Laid out at 100 and scaled down: a font's measures are
    /// unreliable at sizes under a pixel.</summary>
    static void DrawLetter(SKCanvas sk, Mark.Letter letter)
    {
        var first = char.ConvertToUtf32(letter.Text, 0);
        using var own = SKTypeface.FromFamilyName("Segoe UI", SKFontStyle.Bold);
        using var font = new SKFont(own, 100) { Subpixel = true, Hinting = SKFontHinting.None };
        // a letter or an emoji Segoe UI lacks
        using var other = font.ContainsGlyph(first)
            ? null : SKFontManager.Default.MatchCharacter(null, SKFontStyle.Bold, null, first);
        if (other != null) font.Typeface = other;
        using var paint = new SKPaint { Color = SKColors.White.WithAlpha((byte)letter.Alpha), IsAntialias = true };
        font.MeasureText(letter.Text, out var box);
        sk.Save();
        sk.Translate(0.5f, 0.5f);
        sk.Scale(0.005f); // 100 → 0.5 of the picture
        sk.DrawText(letter.Text, -box.MidX, -box.MidY, SKTextAlign.Left, font, paint);
        sk.Restore();
    }
}
