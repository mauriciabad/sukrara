// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The glucose's own look around <c>MenubarPicture</c>: nothing on the taskbar but a soft plate under the mouse,
/// as the taskbar's own buttons; a card of its own while it floats.</summary>
static class GlancePicture
{
    /// <summary>The drawing's height on a taskbar <paramref name="bar"/> points tall.</summary>
    public static double OnTaskbar(double bar) => Math.Min(22, Math.Max(12, bar * 0.46));

    public static double Height(FloatingSize size) =>
        size switch { FloatingSize.Small => 18, FloatingSize.Large => 44, _ => 28 };

    /// <summary>The room around the drawing, points.</summary>
    static (double X, double Y) Pad(double height, bool floating) => floating ? (height * 0.5, height * 0.32) : (8, 0);

    /// <summary>The whole size, pixels.</summary>
    public static Size SizeOf(MenubarTitle title, double height, double scale, MenubarRoom room, bool vertical, bool floating)
    {
        var s = MenubarPicture.SizeOf(title, height, room, vertical);
        var (x, y) = vertical ? (0, 8) : Pad(height, floating);
        return new Size(Math.Ceiling((s.Width + 2 * x) * scale), Math.Ceiling((s.Height + 2 * y) * scale));
    }

    /// <summary><paramref name="title"/> centred in a picture of <paramref name="size"/> pixels. The caller disposes it.
    /// </summary>
    public static SKBitmap Draw(
        MenubarTitle title, double height, Size size, double scale, bool dark, MenubarRoom room, bool vertical, bool floating,
        bool lit)
    {
        var picture = new SKBitmap(
            new SKImageInfo((int)size.Width, (int)size.Height, SKColorType.Rgba8888, SKAlphaType.Premul));
        using var sk = new SKCanvas(picture);
        // a pixel nobody sees still takes the click: a fully clear one would let it through to the taskbar
        sk.Clear(new SKColor(128, 128, 128, 1));
        var ctx = new Canvas(sk);
        ctx.ScaleBy(scale, scale);
        double w = size.Width / scale, h = size.Height / scale;
        if (floating)
        {
            sk.Clear(SKColors.Transparent);
            var box = new Rect(0.5, 0.5, w - 1, h - 1);
            var shape = DrawPath.RoundedRect(box, 8, 8);
            // Windows' flyout colours; an outline that shows on a desktop of the same colour
            ctx.SetFillColor(Color.Hex(dark ? (lit ? 0x383838u : 0x2C2C2Cu) : (lit ? 0xFFFFFFu : 0xF9F9F9u)));
            ctx.Fill(shape);
            ctx.SetStrokeColor((dark ? new Color(1, 1, 1) : new Color(0, 0, 0)).A(dark ? 0.16 : 0.14));
            ctx.SetLineWidth(1);
            ctx.Stroke(shape);
        }
        else if (lit)
        {
            ctx.SetFillColor((dark ? new Color(1, 1, 1) : new Color(1, 1, 1)).A(dark ? 0.08 : 0.6));
            ctx.Fill(DrawPath.RoundedRect(new Rect(2, 4, w - 4, h - 8), 4, 4));
        }
        using var content = MenubarPicture.Draw(title, height, scale, dark, room, vertical);
        // on whole pixels: the digits stay as sharp as they were drawn
        sk.ResetMatrix();
        sk.DrawBitmap(
            content, (float)Math.Round((size.Width - content.Width) / 2), (float)Math.Round((size.Height - content.Height) / 2),
            new SKSamplingOptions(SKFilterMode.Nearest));
        return picture;
    }
}
