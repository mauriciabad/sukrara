// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>A value's range in words, so no place says it by colour alone (#26, WCAG 1.4.1: low red and very high
/// orange look alike to protan / deutan eyes; RangeState.swift). The raw value is the contracts/graph/range fixtures'
/// key; the card draws it in its language (<c>CardWords.RangeWord</c>: "Low", "Baja"). Extremely high from its own
/// bound up, like the value's colour (RangeState.kt on Android is the same rule).</summary>
public enum RangeState
{
    [Raw("very_low")] VeryLow,
    Low, High,
    [Raw("very_high")] VeryHigh,
    [Raw("extremely_high")] ExtremelyHigh,
}

/// <summary>What Swift keeps in <c>RangeState</c>.</summary>
public static class RangeStates
{
    public static string Raw(this RangeState r) => r.RawValue;
    public static RangeState? Of(string? raw) => RangeState.FromRawValue(raw);

    extension(RangeState)
    {
        /// <summary>The range of <paramref name="sgv"/> in the person's <paramref name="bands"/>; null in range (very
        /// good included).</summary>
        public static RangeState? Of(int sgv, Bands bands)
        {
            if (sgv >= bands.ExtremelyHigh) return RangeState.ExtremelyHigh;
            return bands.Of(sgv) switch
            {
                Band.VeryLow => RangeState.VeryLow,
                Band.Low => RangeState.Low,
                Band.High => RangeState.High,
                Band.VeryHigh => RangeState.VeryHigh,
                _ => null,
            };
        }

        /// <summary>The range word the value's place draws for <paramref name="face"/> (the reading
        /// <paramref name="sgv"/>) with the status pill <paramref name="pill"/>: an out-of-range value says its range
        /// unless it is struck (grey: no range colour to back up), is LO / HI (the text already says it) or the pill
        /// already says the side in words ("Eat carbs" / "Take insulin"). A tonal pill ("45m left", "Muted") says what
        /// was done, not the range: the word shows beside it. contracts/graph/range.</summary>
        internal static RangeState? Shown(GlucoseLook face, int sgv, Bands bands, StatusBadge.Look? pill)
        {
            if (face.State != LookState.Value || face.Strike || sgv is < 40 or > 400) return null;
            if (pill is { Tonal: false, Kind: "carbs" or "rapid" }) return null;
            return RangeState.Of(sgv, bands.Sane());
        }
    }

    /// <summary>The colour of a value in this range on the card (<c>GraphPalette.At</c>): the tray icon's ink starts
    /// from it. </summary>
    public static Color Color(this RangeState range, bool dark)
    {
        var p = GraphPalette.Of(dark);
        return range switch
        {
            RangeState.VeryLow => p.VeryLow,
            RangeState.Low => p.Low,
            RangeState.High => p.High,
            RangeState.VeryHigh => p.VeryHigh,
            _ => p.ExtremelyHigh,
        };
    }
}

/// <summary>The range word under (or beside) an out-of-range value: the word in the card's primary ink on a pill tinted
/// with the value's colour, so it reads at 4.5:1 on any band's tint (ContrastTests) and belongs to the number. Tinted
/// widget rendering (no hue) keeps the word solid on a faint pill: there the word is all that says the range.</summary>
static class RangeTag
{
    static DrawFont Font(double h) => Ink.Font(h * 0.56, FontWeight.Semibold);

    public static double Width(string text, double h) => Ink.Width(text, Font(h)) + h * 0.9;

    /// <summary>The tint behind the word and the word's ink; on <paramref name="ground"/> (<c>CardStyle.Ground</c>;
    /// null = the palette's surface) the ground's ink when the word fails there (<see cref="PillContrast"/>).</summary>
    public static (Color Bg, Color Fg) Colors(Color tint, GraphPalette pal, Color? ground = null)
    {
        if (pal.Knockout) return (new Color(1, 1, 1, 0.22), new Color(1, 1, 1));
        var surface = pal.Bg.Alpha > 0 ? pal.Bg : GraphPalette.Of(pal.Dark).Bg;
        var r = PillContrast.Of(tint.A(pal.Dark ? 72 : 44), pal.Ink, ground ?? surface, boundary: false);
        return (r.Fill, r.Fg);
    }

    /// <summary>Draws the tag <paramref name="h"/> tall with its top-left at (<paramref name="x"/>,
    /// <paramref name="y"/>); returns its box.</summary>
    public static Rect Draw(
        Canvas ctx, double x, double y, double h, string text, Color tint, GraphPalette pal, Color? ground = null)
    {
        var box = new Rect(x, y, Width(text, h), h);
        var (bg, fg) = Colors(tint, pal, ground);
        ctx.SetFillColor(bg);
        ctx.AddPath(DrawPath.RoundedRect(box, h / 2, h / 2));
        ctx.FillPath();
        Ink.Draw(ctx, text, x + h * 0.45, y + h / 2 + h * 0.56 * 0.36, Font(h), fg);
        return box;
    }
}
