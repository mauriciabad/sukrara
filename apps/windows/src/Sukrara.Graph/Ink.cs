// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;

namespace Sukrara.Graph;

/// <summary>Text on the card (Ink.swift), y-down.</summary>
public static class Ink
{
    public static DrawFont Font(double size, FontWeight weight, bool rounded = false) =>
        rounded ? DrawFont.Rounded(size, weight) : DrawFont.System(size, weight);

    public static double Width(string s, DrawFont font) => new TextLine(s, font).Width;

    /// <summary>The box of <paramref name="s"/>'s ink, from its baseline (y up): a decimal comma reaches under 0.
    /// </summary>
    public static Rect Bounds(string s, DrawFont font) => new TextLine(s, font).InkBounds;

    /// <summary>The outline of <paramref name="s"/> (<paramref name="width"/> wide, round joins) in the canvas's blend
    /// mode: a label's halo (drawn with <see cref="BlendMode.DestinationOut"/> to erase what is under the label).
    /// </summary>
    public static void Halo(Canvas ctx, string s, double x, double y, DrawFont font, double width)
    {
        ctx.SaveGState();
        ctx.SetStrokeColor(Color.Hex(0));
        ctx.StrokeText(new TextLine(s, font), new Point(x, y), width);
        ctx.RestoreGState();
    }

    /// <summary>Draws with the baseline at <paramref name="y"/>; <paramref name="align"/> 0 = from x, 0.5 = centred,
    /// 1 = up to x.</summary>
    public static void Draw(
        Canvas ctx, string s, double x, double y, DrawFont font, Color color, double align = 0, bool strike = false)
    {
        var l = new TextLine(s, font);
        var w = l.Width;
        var x0 = x - w * align;
        ctx.SaveGState();
        ctx.SetFillColor(color);
        ctx.DrawText(l, new Point(x0, y));
        ctx.RestoreGState();
        if (!strike) return;
        var sy = y - font.XHeight * 0.55;
        ctx.SetStrokeColor(color);
        ctx.SetLineWidth(Math.Max(1.5, font.Size * 0.06));
        ctx.StrokeLineSegments(new Point(x0, sy), new Point(x0 + w, sy));
    }
}

/// <summary>A fixed text width model (TextModel.kt, Ink.swift), so layout decisions never depend on the font: the
/// treatment label layout and the sensor badge's room use it (the side columns measure their real labels); only the
/// drawing measures real text (centred in the modelled box). Widths in em.</summary>
static class TextModel
{
    public static double Em(string c) => c switch
    {
        [>= '0' and <= '9'] => 0.72,
        "." or "," or "·" or ":" => 0.38,
        " " => 0.3,
        "m" => 0.96,
        "w" => 0.88,
        "i" or "l" or "j" => 0.32,
        "r" or "f" or "t" => 0.46,
        "%" => 1.06,
        [>= 'a' and <= 'z'] => 0.68,
        [>= 'A' and <= 'Z'] => 0.78,
        _ => 0.75,
    };

    /// <summary>Width of <paramref name="s"/> at text size <paramref name="size"/> (same unit as it).</summary>
    public static double Width(string s, double size)
    {
        double em = 0;
        var e = StringInfo.GetTextElementEnumerator(s);
        while (e.MoveNext()) em += Em(e.GetTextElement());
        return size * em;
    }
}
