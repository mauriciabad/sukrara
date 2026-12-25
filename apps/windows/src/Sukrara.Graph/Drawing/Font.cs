// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Concurrent;
using System.Runtime.InteropServices;
using HarfBuzzSharp;
using SkiaSharp;

namespace Sukrara.Graph;

public enum FontWeight { Regular = 400, Medium = 500, Semibold = 600, Bold = 700, Heavy = 800 }

/// <summary>A font at a size (CTFont). The card's numbers are Google Sans Flex with round ends, as on Android
/// (docs/16-graph.md: the closest free face to the Mac's SF Pro Rounded), its words Windows' own Segoe UI.</summary>
public sealed class DrawFont
{
    /// <summary>The words' typeface: Windows 11's, then Windows 10's.</summary>
    static readonly string[] WordFamilies = ["Segoe UI Variable Text", "Segoe UI Variable", "Segoe UI"];

    readonly Face face;

    public double Size { get; }
    internal Face Face => face;

    DrawFont(Face face, double size) => (this.face, Size) = (face, size);

    public static DrawFont System(double size, FontWeight weight) => new(Face.Words(weight, WordFamilies), size);

    /// <summary>The words' typeface with equally wide digits: a number that changes in place moves nothing beside it (the
    /// Mac's monospaced digits).</summary>
    public static DrawFont Digits(double size, FontWeight weight) =>
        new(Face.Words(weight, WordFamilies, equalDigits: true), size);

    /// <summary>The rounded face of the numbers; it has the weights 600, 700 and 800. Its digits keep their own widths:
    /// equal ones stand too far apart (docs/16-graph.md, "Value and rings").</summary>
    public static DrawFont Rounded(double size, FontWeight weight) => new(
        Face.Bundled(weight switch { >= FontWeight.Heavy => 800, >= FontWeight.Bold => 700, _ => 600 }), size);

    /// <summary>CTFontGetCapHeight.</summary>
    public double CapHeight => face.CapHeight * Size;
    /// <summary>CTFontGetXHeight.</summary>
    public double XHeight => face.XHeight * Size;
    /// <summary>CTFontGetAscent, over the baseline.</summary>
    public double Ascent => face.Ascent * Size;
    /// <summary>CTFontGetDescent, under it (positive).</summary>
    public double Descent => face.Descent * Size;
}

/// <summary>A typeface with what shaping needs. Every measure is per em, so a text's width is exactly proportional to
/// its size, as the card's fitting takes for granted.</summary>
sealed class Face
{
    static readonly ConcurrentDictionary<string, Face> all = new();

    internal SKTypeface Typeface { get; }
    readonly HarfBuzzSharp.Font shaper;
    readonly SKFont glyphs;
    readonly Feature[] features;
    /// <summary>The room of each digit, em; 0 = its own.</summary>
    readonly double cell;
    readonly int unitsPerEm;
    readonly Lock gate = new();
    readonly ConcurrentDictionary<string, Shaped> shaped = new();

    internal double CapHeight { get; }
    internal double XHeight { get; }
    internal double Ascent { get; }
    internal double Descent { get; }

    internal static Face Bundled(int weight) => all.GetOrAdd($"rounded-{weight}", _ =>
    {
        var name = $"fonts/GoogleSansFlexRounded-{weight}.ttf";
        using var stream = typeof(Face).Assembly.GetManifestResourceStream(name)
            ?? throw new InvalidOperationException($"{name} isn't in the app");
        return new Face(SKTypeface.FromStream(stream) ?? throw new InvalidOperationException($"{name} is no font"));
    });

    internal static Face Words(FontWeight weight, string[] families, bool equalDigits = false) =>
        all.GetOrAdd($"words-{(int)weight}-{equalDigits}", _ =>
    {
        var style = new SKFontStyle((int)weight, (int)SKFontStyleWidth.Normal, SKFontStyleSlant.Upright);
        foreach (var family in families)
            if (SKFontManager.Default.MatchFamily(family, style) is { } t) return new Face(t, equalDigits);
        return new Face(SKTypeface.FromFamilyName(null, style), equalDigits);
    });

    /// <summary>A face that has <paramref name="codepoint"/>, for a character this one lacks; null = none has it.
    /// </summary>
    static Face? Fallback(int codepoint, SKFontStyle style)
    {
        var t = SKFontManager.Default.MatchCharacter(null, style, null, codepoint);
        return t is null ? null : all.GetOrAdd($"fallback-{t.FamilyName}-{t.FontWeight}", _ => new Face(t));
    }

    Face(SKTypeface typeface, bool equalDigits = false)
    {
        Typeface = typeface;
        features = equalDigits ? [new Feature(Tag.Parse("tnum"), 1)] : [];
        unitsPerEm = typeface.UnitsPerEm;
        using var stream = typeface.OpenStream(out var index);
        var data = new byte[stream.Length];
        stream.Read(data, data.Length);
        var memory = GCHandle.Alloc(data, GCHandleType.Pinned);
        var blob = new Blob(memory.AddrOfPinnedObject(), data.Length, MemoryMode.ReadOnly, memory.Free);
        shaper = new HarfBuzzSharp.Font(new HarfBuzzSharp.Face(blob, index));
        shaper.SetScale(unitsPerEm, unitsPerEm);
        shaper.SetFunctionsOpenType();
        // a variable font (Segoe UI Variable) is one file for every weight: shape at this one's, or the widths are
        // the regular's
        var axes = typeface.VariationDesignPosition;
        if (axes.Length > 0) shaper.SetVariations([.. axes.Select(a => new Variation { Tag = (uint)a.Axis, Value = a.Value })]);
        glyphs = Sized(1000);
        if (equalDigits) cell = Enumerable.Range(0, 10).Max(d => Shape($"{d}").Width);
        shaped.Clear();
        var m = glyphs.Metrics;
        (CapHeight, XHeight, Ascent, Descent) = (m.CapHeight / 1000, m.XHeight / 1000, -m.Ascent / 1000, m.Descent / 1000);
    }

    internal SKFont Sized(double size) => new(Typeface, (float)size)
    {
        Subpixel = true,
        LinearMetrics = true,
        Hinting = SKFontHinting.None,
        Edging = SKFontEdging.Antialias,
    };

    /// <summary>A run of glyphs of one face, placed per em from the text's start.</summary>
    internal readonly record struct Run(Face Face, ushort[] Glyphs, SKPoint[] At);

    internal sealed record Shaped(Run[] Runs, double Width);

    /// <summary><paramref name="text"/> laid out at size 1. The card draws the same few texts again and again.
    /// </summary>
    internal Shaped Shape(string text)
    {
        if (shaped.TryGetValue(text, out var known)) return known;
        if (shaped.Count > 2000) shaped.Clear();
        var runs = new List<Run>();
        double x = 0;
        foreach (var (face, part) in Split(text)) x += face.ShapeRun(part, x, runs);
        return shaped[text] = new Shaped([.. runs], x);
    }

    /// <summary>The text cut where a character needs another face.</summary>
    IEnumerable<(Face Face, string Text)> Split(string text)
    {
        var from = 0;
        Face? current = null;
        for (var i = 0; i < text.Length;)
        {
            var c = char.ConvertToUtf32(text, i);
            var face = glyphs.GetGlyph(c) != 0 ? this : Fallback(c, Typeface.FontStyle) ?? this;
            if (current != null && !ReferenceEquals(face, current))
            {
                yield return (current, text[from..i]);
                from = i;
            }
            current = face;
            i += char.IsSurrogatePair(text, i) ? 2 : 1;
        }
        if (current != null) yield return (current, text[from..]);
    }

    double ShapeRun(string text, double x, List<Run> into)
    {
        using var buffer = new HarfBuzzSharp.Buffer();
        buffer.AddUtf16(text);
        buffer.GuessSegmentProperties();
        lock (gate) shaper.Shape(buffer, features);
        var infos = buffer.GetGlyphInfoSpan();
        var places = buffer.GetGlyphPositionSpan();
        var glyphs = new ushort[infos.Length];
        var at = new SKPoint[infos.Length];
        double em = unitsPerEm, pen = x;
        for (var i = 0; i < infos.Length; i++)
        {
            glyphs[i] = (ushort)infos[i].Codepoint;
            var advance = places[i].XAdvance / em;
            // equal digits: each centred in the widest one's room (Segoe UI's own equal digits differ by 3 % when bold)
            var room = cell > 0 && char.IsAsciiDigit(text[(int)infos[i].Cluster]) ? cell : advance;
            at[i] = new SKPoint(
                (float)(pen + (room - advance) / 2 + places[i].XOffset / em), (float)(-places[i].YOffset / em));
            pen += room;
        }
        into.Add(new Run(this, glyphs, at));
        return pen - x;
    }
}

/// <summary>One line of text in a font (CTLine).</summary>
sealed class TextLine(string text, DrawFont font)
{
    readonly Face.Shaped shaped = font.Face.Shape(text);

    /// <summary>CTLineGetTypographicBounds: how far it moves the pen.</summary>
    public double Width => shaped.Width * font.Size;

    internal void Draw(SKCanvas canvas, Point at, SKPaint paint)
    {
        foreach (var run in shaped.Runs)
        {
            using var sized = run.Face.Sized(font.Size);
            using var builder = new SKTextBlobBuilder();
            builder.AddPositionedRun(run.Glyphs, sized, [.. run.At.Select(Scaled)]);
            using var blob = builder.Build();
            if (blob != null) canvas.DrawText(blob, (float)at.X, (float)at.Y, paint);
        }
    }

    SKPoint Scaled(SKPoint p) => new((float)(p.X * font.Size), (float)(p.Y * font.Size));

    /// <summary>The glyphs' shapes with the baseline's left end at <paramref name="at"/>.</summary>
    internal SKPath Outline(Point at)
    {
        using var all = new SKPathBuilder();
        foreach (var run in shaped.Runs)
        {
            using var sized = run.Face.Sized(font.Size);
            for (var i = 0; i < run.Glyphs.Length; i++)
            {
                using var glyph = sized.GetGlyphPath(run.Glyphs[i]);
                if (glyph is null) continue;
                var p = Scaled(run.At[i]);
                all.AddPath(glyph, (float)(at.X + p.X), (float)(at.Y + p.Y));
            }
        }
        return all.Detach();
    }

    /// <summary>The ink's box from the baseline's left end, y UP as CoreText gives it (a decimal comma reaches under
    /// 0).</summary>
    public Rect InkBounds
    {
        get
        {
            using var p = Outline(Point.Zero);
            if (p.IsEmpty) return new Rect(0, 0, 0, 0);
            var b = p.TightBounds;
            return new Rect(b.Left, -b.Bottom, b.Width, b.Height);
        }
    }
}
