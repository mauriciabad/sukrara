// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>The shared graph fixtures (<c>contracts/graph</c>, the files Android's GraphFixtureTest / CardLayoutTest
/// and the Mac's GraphTests run too).</summary>
static class GraphFixtures
{
    /// <summary>"Now" of every fixture: times in the files are seconds relative to it.</summary>
    public const double Now = 1_800_000_000;

    /// <summary>A JSON file under <c>contracts/graph</c>.</summary>
    public static Json Object(string path) => Contracts.Object($"graph/{path}");

    /// <summary>The <c>cases</c> of every <c>*.json</c> in <paramref name="set"/> (or of one file), named "file: case".
    /// </summary>
    public static IEnumerable<Json> Cases(string set) => Contracts.Cases($"graph/{set}");

    /// <summary>Runs <paramref name="check"/> on every case and fails with the name of each that didn't pass; no case
    /// at all (a moved or emptied file) fails too.</summary>
    public static void Each(IEnumerable<Json> cases, Action<Json> check)
    {
        var failed = new List<string>();
        var n = 0;
        foreach (var c in cases)
        {
            n++;
            var e = Record.Exception(() => check(c));
            if (e != null) failed.Add($"{c.Name}: {e.Message}");
        }
        Assert.True(n > 0, "no cases");
        Assert.True(failed.Count == 0, $"{failed.Count} of {n} cases:\n{string.Join("\n", failed)}");
    }

    public static void Each(string set, Action<Json> check) => Each(Cases(set), check);

    /// <summary><paramref name="draw"/> on a canvas of <paramref name="width"/> × <paramref name="height"/> points at 2
    /// px per point, as the surfaces draw into.</summary>
    public static T OnCanvas<T>(double width, double height, Func<Canvas, T> draw)
    {
        using var bitmap = new SKBitmap(
            new SKImageInfo((int)(width * 2), (int)(height * 2), SKColorType.Rgba8888, SKAlphaType.Premul));
        using var sk = new SKCanvas(bitmap);
        sk.Clear(SKColors.Transparent);
        sk.Scale(2);
        return draw(new Canvas(sk));
    }

    /// <summary>What <paramref name="draw"/> laid out; its picture isn't kept.</summary>
    public static CardLayout Lay(Func<Canvas, CardLayout> draw) => OnCanvas(1, 1, draw);

    /// <summary>A case's <c>treatments</c> (<c>t</c> in seconds from <see cref="Now"/>).</summary>
    public static IEnumerable<GraphMark> Marks(Json c) => c.Array("treatments").Select(t => new GraphMark(
        Now + (t.Number("t") ?? 0), t.String("k") ?? "", t.Number("a") ?? 0, t.String("n") ?? "", t.String("id") ?? ""));

    /// <summary>A case's <c>marks</c>: absent = the defaults, "all", or each kind's parts (a kind left out: its
    /// default). </summary>
    public static MarkShow MarksShown(Json c)
    {
        if (c["marks"] is null) return MarkShow.Defaults;
        if (c.String("marks") == "all") return MarkShow.All;
        var o = c.Child("marks");
        return MarkShow.Parse(string.Join(
            ",", o.Keys.Select(k => $"{k}:{string.Join("+", o.Array(k).Select(p => p.Element.GetString()))}")));
    }

    /// <summary>What a card drawn at <paramref name="width"/> × <paramref name="height"/> laid out at <see
    /// cref="Now"/>. </summary>
    public static CardLayout Card(
        double width, double height, IReadOnlyList<GraphReading> readings, CardStyle style, bool dark = false,
        CardSurface surface = CardSurface.Test, CardPart part = CardPart.All, CardAlerts? alerts = null) =>
        OnCanvas(width, height, ctx => GlucoseCard.Draw(
            ctx, new Size(width, height), readings, [], Now, style, GraphPalette.Of(dark), surface, part, alerts: alerts));
}
