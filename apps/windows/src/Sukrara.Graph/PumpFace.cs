// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>An opaque sRGB colour in 0…1 doubles: the shape's colours are worked out unrounded (the same arithmetic as
/// the other apps') and every one is opaque, pre-blended over the card (no double opacity).</summary>
readonly record struct PumpRgb(double R, double G, double B)
{
    public static readonly PumpRgb Black = new(0, 0, 0);
    public static readonly PumpRgb White = new(1, 1, 1);

    /// <summary>0xRRGGBB.</summary>
    public PumpRgb(uint hex) : this(Color.Hex(hex)) { }

    /// <summary><paramref name="c"/>'s colour (its alpha ignored; <see cref="PumpTone.Over"/> takes it).</summary>
    public PumpRgb(Color c) : this(c.R, c.G, c.B) { }

    public Color Cg => new(R, G, B);

    /// <summary>"#RRGGBB".</summary>
    public string Hex => Cg.HexText;
}

/// <summary>The shape's colour arithmetic (docs/50 "The active-insulin shape"; contracts/graph/pump/shape.json): the
/// log fill, the border fade, WCAG and APCA contrast, the text colour.</summary>
static class PumpTone
{
    /// <summary>The insulin blue the fill runs to: the light theme's saturated one on both themes (white keeps 5:1 on
    /// it).</summary>
    public static readonly PumpRgb Base = new(0x1A62D6);

    /// <summary><paramref name="c"/> at <paramref name="a"/> laid over the opaque <paramref name="g"/>.</summary>
    public static PumpRgb Over(PumpRgb c, double a, PumpRgb g) =>
        new(g.R + (c.R - g.R) * a, g.G + (c.G - g.G) * a, g.B + (c.B - g.B) * a);

    /// <summary><paramref name="a"/> → <paramref name="b"/> by <paramref name="t"/>.</summary>
    public static PumpRgb Mix(PumpRgb a, PumpRgb b, double t) => Over(b, t, a);

    public static double Lum(PumpRgb c)
    {
        static double Lin(double v) => v <= 0.04045 ? v / 12.92 : Math.Pow((v + 0.055) / 1.055, 2.4);
        return 0.2126 * Lin(c.R) + 0.7152 * Lin(c.G) + 0.0722 * Lin(c.B);
    }

    /// <summary>The WCAG contrast ratio.</summary>
    public static double Contrast(PumpRgb a, PumpRgb b)
    {
        double la = Lum(a), lb = Lum(b);
        return (Math.Max(la, lb) + 0.05) / (Math.Min(la, lb) + 0.05);
    }

    /// <summary>CIE L* (D65).</summary>
    public static double Lightness(PumpRgb c)
    {
        var y = Lum(c);
        return 116 * (y > 0.008856 ? Math.Pow(y, 1.0 / 3) : 7.787 * y + 16.0 / 116) - 16;
    }

    /// <summary>APCA 0.0.98G-4g lightness contrast Lc of <paramref name="txt"/> on <paramref name="bg"/> (positive:
    /// dark on light).</summary>
    public static double Apca(PumpRgb txt, PumpRgb bg)
    {
        static double Y(PumpRgb c)
        {
            var v = 0.2126729 * Math.Pow(c.R, 2.4) + 0.7151522 * Math.Pow(c.G, 2.4) + 0.0721750 * Math.Pow(c.B, 2.4);
            return v < 0.022 ? v + Math.Pow(0.022 - v, 1.414) : v;
        }
        double yt = Y(txt), yb = Y(bg);
        if (Math.Abs(yb - yt) < 0.0005) return 0;
        if (yb > yt)
        {
            var s = (Math.Pow(yb, 0.56) - Math.Pow(yt, 0.57)) * 1.14;
            return s < 0.1 ? 0 : (s - 0.027) * 100;
        }
        else
        {
            var s = (Math.Pow(yb, 0.65) - Math.Pow(yt, 0.62)) * 1.14;
            return s > -0.1 ? 0 : (s + 0.027) * 100;
        }
    }

    /// <summary>0…1 on the log curve: ln(1 + v/a) ÷ ln(1 + top/a), a = the peak ÷ 10, top = 2.5 × it
    /// (<c>PumpScale.Peak</c>).</summary>
    public static double Strength(double v, double peak)
    {
        double p = Math.Max(LeastPeak, peak), a = p / 10, top = p * 2.5;
        return Math.Min(1, Math.Max(0, Math.Log(1 + Math.Max(0, v) / a) / Math.Log(1 + top / a)));
    }

    /// <summary>The lowest scale's (<c>PumpScale.ColourLeast</c> ÷ 2.5).</summary>
    const double LeastPeak = 0.2;

    /// <summary>The low fill's border: 1 at 0u, gone from 0.45u, 1 − smoothstep between.</summary>
    public static double BorderWeight(double v)
    {
        var x = Math.Min(1, Math.Max(0, v / 0.45));
        return 1 - x * x * (3 - 2 * x);
    }

    /// <summary><paramref name="start"/> faded towards <paramref name="fill"/> as far as <paramref name="kMax"/> while
    /// it keeps <paramref name="keep"/>:1.</summary>
    public static PumpRgb Faded(PumpRgb start, PumpRgb fill, double kMax, double keep)
    {
        var k = kMax;
        var c = Mix(start, fill, k);
        while (k > 0 && Contrast(c, fill) < keep)
        {
            k -= 0.025;
            c = Mix(start, fill, Math.Max(0, k));
        }
        return c;
    }

    /// <summary><paramref name="start"/> faded towards <paramref name="fill"/> as far as <paramref name="kMax"/> while
    /// it keeps <paramref name="wcag"/>:1, or APCA |Lc| <paramref name="lc"/> where even <paramref name="start"/> can't
    /// reach <paramref name="wcag"/>.</summary>
    public static PumpRgb FloorFade(PumpRgb start, PumpRgb fill, double kMax, double wcag, double lc)
    {
        var useW = Contrast(start, fill) >= wcag;
        bool Ok(PumpRgb x) => useW ? Contrast(x, fill) >= wcag : Math.Abs(Apca(x, fill)) >= lc;
        var k = kMax;
        var c = Mix(start, fill, k);
        while (k > 0 && !Ok(c))
        {
            k -= 0.025;
            c = Mix(start, fill, Math.Max(0, k));
        }
        return k > 0 ? c : start;
    }

    /// <summary>The line under the number, its unit too (≥ 4.5:1, else Lc 60): a step quieter than
    /// <paramref name="ink"/> on <paramref name="fill"/>.</summary>
    public static PumpRgb RateInk(PumpRgb ink, PumpRgb fill) => FloorFade(ink, fill, 0.35, wcag: 4.5, lc: 60);

    /// <summary>The fill and its text for active insulin (the Mac's <c>PumpTone.Tone</c>).</summary>
    public readonly record struct Toned(double Strength, PumpRgb Fill, PumpRgb Ink, bool White, PumpRgb Rate);

    /// <summary>The fill and its text for active insulin <paramref name="v"/>: the insulin blue at the log strength
    /// over
    /// <paramref name="ground"/>; the text the near-black navy or white, whichever has the higher APCA |Lc|; where
    /// white wins but misses 3:1 the fill deepens.</summary>
    public static Toned Tone(double v, double peak, PumpRgb ground)
    {
        var t0 = Strength(v, peak);
        var t = t0;
        var fill = Over(Base, t, ground);
        var deep = Mix(Base, PumpRgb.Black, 0.94);
        var whiteWins = Math.Abs(Apca(PumpRgb.White, fill)) > Math.Abs(Apca(deep, fill));
        if (whiteWins)
        {
            while (t < 1 && Contrast(PumpRgb.White, fill) < 3)
            {
                t = Math.Min(1, t + 0.005);
                fill = Over(Base, t, ground);
            }
        }
        var ink = whiteWins ? PumpRgb.White : deep;
        return new Toned(t0, fill, ink, whiteWins, RateInk(ink, fill));
    }
}

// PumpFace's own enums (the Mac nests them: Outline, Body, Border, Under)

enum FaceOutline { Drop, Cookie, Octagon }

/// <summary>What fills the body: the insulin fill, the card's ground (0u, a minus), the paused grey or stopped red
/// octagon (alone), old data's grey, no data's grey.</summary>
enum FaceBody { Insulin, Ground, Paused, Stopped, Old, Missing }

/// <summary>The edge: none, the band in the insulin tone (0u, a minus), the low fill's fading band, the dashed ring (no
/// data), the outside ring of a bolus or an extended bolus.</summary>
enum FaceBorder { None, Band, Fade, Dashed, Ring }

enum FaceUnder { None, Rate, Word }

/// <summary>What the shape shows for a card's pump at a moment (docs/50 "States"; contracts/graph/pump/shape.json
/// <c>faces</c>): the outline, the body, the border, the words, the icon. No face = no shape (iLet).</summary>
sealed record PumpFace
{
    public required FaceOutline Outline { get; init; }
    /// <summary>The point / ruffle, 0 (round) … 1 (full).</summary>
    public required double Level { get; init; }
    public required FaceBody Body { get; init; }
    public required FaceBorder Border { get; init; }
    /// <summary>The outside ring's share (a bolus: delivered of programmed; an extended bolus: the time
    /// left).</summary>
    public double? Ring { get; init; }
    public required string Main { get; init; }
    public string? Under { get; init; }
    public FaceUnder UnderKind { get; init; }
    /// <summary>A state's icon on the shape alone.</summary>
    public OverrideKind? Icon { get; init; }
    public bool Strike { get; init; }
    /// <summary>The active insulin the fill is toned for (0 for every body but the insulin fill).</summary>
    public double V { get; init; }
    /// <summary>What the outside ring shows (<see cref="Ring"/>): a bolus going in or an extended bolus's slow part;
    /// null = no ring.</summary>
    public OverrideKind? RingKind { get; init; }

    /// <summary>The kinds whose icon the shape wears alone.</summary>
    public static readonly OverrideKind[] IconKinds =
    [
        OverrideKind.Paused, OverrideKind.Limited, OverrideKind.Manual, OverrideKind.More, OverrideKind.Less,
        OverrideKind.Sleep,
    ];

    /// <summary><paramref name="shown"/> = the pump states a slot beside the shape shows (G2): a state shown there
    /// isn't repeated on the shape. <paramref name="full"/> = <i>Full at</i> (u/h): the point is full there; null = no
    /// scale (the neutral form).</summary>
    public static PumpFace? Of(
        PumpCard p, PumpShapeKind kind, long now, double? full, IReadOnlySet<OverrideKind> shown, CardWords words)
    {
        if (!p.SendsIob) return null;
        var w = words;
        // the number by its own time, what the pump is doing by the rest's
        var age = now - p.NumberT;
        var missing = p.Iob == null || age >= p.Lost;
        var stale = !missing && age >= p.Stale;
        var live = !stale && !missing && now - p.T < p.Stale;
        var iob = missing ? 0 : p.Iob ?? 0;
        var paused = live && p.Flow == PumpFlow.Paused;
        var stopped = live && p.Flow is (PumpFlow.Stopped or PumpFlow.PauseOver);
        var holding = live && p.Flow == PumpFlow.Holding;
        var still = p.Flow != PumpFlow.Flowing;
        // a fresh number over an older status: the neutral form, as a source that sends no rate
        var alongside = !missing && !stale && !live;
        var bolusHere = live && p.Bolus != null && !shown.Contains(OverrideKind.Bolus);
        var extHere = live && !bolusHere && p.Extended != null && !shown.Contains(OverrideKind.Extended);
        var ringed = bolusHere || extHere;
        // the state shows in its own slot; only when no slot beside shows a pump state is the shape alone
        var alone = shown.All(k => k == OverrideKind.Treatment);
        var stateFill = (paused || stopped) && alone;
        var hollow = live && !ringed && !stateFill && iob < 0.005;
        var level = missing || alongside ? 0.5
            : still ? 0
            : p.Rate is { } r && full is { } f ? Math.Min(1, Math.Max(0, r / Math.Max(f, 0.001)))
            : 0.5;
        var outline = live && (paused || stopped) ? FaceOutline.Octagon
            : kind == PumpShapeKind.Drop ? FaceOutline.Drop : FaceOutline.Cookie;
        var body = missing ? FaceBody.Missing
            : stale ? FaceBody.Old
            : stateFill ? stopped ? FaceBody.Stopped : FaceBody.Paused
            : hollow ? FaceBody.Ground : FaceBody.Insulin;
        var lowFade = body == FaceBody.Insulin && !ringed && PumpTone.BorderWeight(Math.Max(0, iob)) > 0.002;
        var border = missing ? FaceBorder.Dashed
            : ringed ? FaceBorder.Ring
            : hollow ? FaceBorder.Band
            : lowFade ? FaceBorder.Fade : FaceBorder.None;
        double? ring = bolusHere ? p.Bolus!.Share
            : extHere ? (double)Math.Max(0, p.Extended!.End - now) / Math.Max(p.Extended.Length, 60)
            : null;
        // only its share said (AAPS): the share, nothing under it
        var pctBolus = bolusHere ? p.Bolus!.Percent : null;
        var count = bolusHere ? OneDecimal(p.Bolus!.Delivered, w.Locale) : null;
        var main = missing ? "--"
            : pctBolus is { } pct ? w.Floor.Percent($"{Num.Int(pct)}")
            : count ?? PumpAmount.Of(iob, w.Locale);
        var word = pctBolus != null ? null
            : bolusHere ? w.Drawn.PumpOf(PumpAmount.Units(p.Bolus!.Programmed, w.Locale))
            : stale ? w.Drawn.PumpAgo(w.Duration(age))
            : missing ? w.Drawn.PumpNoData
            : stopped && alone ? w.Drawn.PumpStopped : null;
        var rate = word != null || !live || pctBolus != null ? null
            : holding || paused || stopped ? PumpAmount.Rate(0, w.Locale, true)
            : p.Rate is { } u ? PumpAmount.Rate(u, w.Locale, true) : null;
        // alone, the state slot 2 would show wears its icon, in the rate's place
        OverrideKind? top = live && alone && !stopped && p.States.Count > 0 ? p.States[0].Kind : null;
        var icon = top is { } k1 && IconKinds.Contains(k1) ? top : null;
        if (icon != null) rate = null;
        return new PumpFace
        {
            Outline = outline,
            Level = level,
            Body = body,
            Border = border,
            Ring = ring,
            Main = main,
            Under = word ?? rate,
            UnderKind = word != null ? FaceUnder.Word : rate != null ? FaceUnder.Rate : FaceUnder.None,
            Icon = icon,
            Strike = stale,
            V = body == FaceBody.Insulin ? Math.Max(0, iob) : 0,
            RingKind = bolusHere ? OverrideKind.Bolus : extHere ? OverrideKind.Extended : null,
        };
    }

    /// <summary>"3.0" / "3,0": a bolus's count-up (C's <c>%.1f</c>, which rounds the stored number itself).</summary>
    internal static string OneDecimal(double v, CultureInfo locale) =>
        v.ToString("F1", CultureInfo.InvariantCulture).Replace(".", locale.NumberFormat.NumberDecimalSeparator);

    /// <summary>Whether the body is drawn smaller than the outline (a band inside it, or the outside ring).</summary>
    public bool Banded => Border != FaceBorder.None;

    /// <summary>The layout report's words: outline, body, border, the number, the line under it, the icon.</summary>
    public string Describe => string.Join(" ", new[]
    {
        Outline.RawValue, Body.RawValue, Border.RawValue, Main, Under, Icon?.RawValue, Strike ? "struck" : null,
    }.Where(s => s != null));
}

/// <summary>The shape's colours for a face, all opaque over the ground.</summary>
/// <param name="Under">The line under the number, a step quieter than it.</param>
/// <param name="Band">The band (0u, a minus, the low fill's border), the dashes, the ring's track.</param>
/// <param name="Gap">The dashes' gaps.</param>
/// <param name="Progress">The ring's progress.</param>
/// <param name="Icon">The icon on the shape alone.</param>
readonly record struct PumpInks(
    PumpRgb Fill, PumpRgb Ink, PumpRgb Under, PumpRgb Band, PumpRgb Gap, PumpRgb Progress, PumpRgb Icon)
{
    public static PumpInks Of(PumpFace f, double peak, PumpRgb ground, GraphPalette pal)
    {
        var dark = pal.Dark;
        var g = ground;
        PumpRgb ink = new(pal.Ink), soft = new(pal.InkSoft), low = new(pal.Low);
        var accent = new PumpRgb(TreatmentMarks.TonalInk("rapid", dark));
        var t = PumpTone.Tone(f.V, peak, g);
        PumpRgb fill = t.Fill, text = t.Ink, rate = t.Rate, iconCol = t.Ink;
        PumpRgb? word = null;
        switch (f.Body)
        {
            case FaceBody.Ground:
                fill = g;
                text = ink;
                break;
            case FaceBody.Paused:
                fill = PumpTone.Over(soft, dark ? 0.24 : 0.16, g);
                text = ink;
                rate = PumpTone.RateInk(text, fill);
                iconCol = PumpTone.Over(ink, 0.8, g);
                break;
            case FaceBody.Stopped:
                fill = PumpTone.Over(low, dark ? 0.26 : 0.14, g);
                text = ink;
                rate = PumpTone.RateInk(text, fill);
                word = low;
                break;
            case FaceBody.Old or FaceBody.Missing:
                fill = PumpTone.Over(soft, dark ? 0.16 : 0.10, g);
                text = soft;
                rate = PumpTone.RateInk(text, fill);
                word = soft;
                break;
        }
        // the rate on the card's own ground, in the insulin tone
        if (f.Body == FaceBody.Ground) rate = PumpTone.Faded(accent, g, 0.35, keep: 4.5);
        // a word ("22m ago", "no data", "stopped") in its state's ink; a bolus's "of 6.5u" and the rate in the rate's
        var under = f.UnderKind == FaceUnder.Word && f.Border != FaceBorder.Ring ? word ?? rate : rate;
        var band = f.Border switch
        {
            FaceBorder.Band => PumpTone.Over(accent, 0.5, g),
            FaceBorder.Fade => PumpTone.Mix(fill, PumpTone.Over(accent, 0.5, g), PumpTone.BorderWeight(f.V)),
            FaceBorder.Dashed => PumpTone.Over(soft, 0.6, g),
            FaceBorder.Ring => new PumpRgb(pal.Grid),
            _ => fill,
        };
        return new PumpInks(
            fill, text, under, band, PumpTone.Over(soft, dark ? 0.22 : 0.155, g),
            new PumpRgb(TreatmentMarks.Color("rapid", dark)), iconCol);
    }
}
