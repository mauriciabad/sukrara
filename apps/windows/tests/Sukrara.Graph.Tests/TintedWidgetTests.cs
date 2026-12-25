// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.Graph.Tests;

/// <summary>The widgets' pictures (TintedWidgetTests.swift; what DimmedWidgetTests.swift tests of the renderer). In one
/// ink the card is one mask, the same in light and dark, with no colour of its own, and filled with the system's ink on
/// a light or a dark material the value reads strongly while the decoration stays faint; in full colour it stands on
/// its own opaque ground.</summary>
public class TintedWidgetTests
{
    const double Now = 1_800_000_000, Scale = 2, Room = 12;

    static readonly (CardSurface Surface, Size Size)[] places =
    [
        .. from s in new[] { CardSurface.WidgetValue, CardSurface.WidgetGraph, CardSurface.WidgetCombined }
           from size in new Size[] { new(138, 138), new(332, 138), new(332, 350), new(714, 350) }
           where s != CardSurface.WidgetValue || size.Height < 200
           select (s, size),
    ];

    /// <summary>A seeded day with a just-taken bolus (the last-treatment slot), a low (the range word, a red value) and
    /// a high.</summary>
    static readonly Lazy<(string Scene, CardData Data)[]> scenes = new(() =>
    {
        var day = RealisticSynthetic.Readings(Now - 60, 8);
        var bolus = new GraphMark(Now - 1500, "rapid", 4.5, Id: "i1");
        var live = new CardAlerts(
            last: new LastTreatment.Info(bolus, bolus.T + 3600),
            muteEnds: new Dictionary<string, double> { ["i1"] = bolus.T + 3600 }.ToValueMap());
        CardData Ending(double v, double rate) => new()
        {
            Readings = [.. day.Where(r => r.T <= Now - 400), new GraphReading(Now - 60, v, rate)],
            Now = Now,
        };
        return
        [
            ("live", Ending(118, 0.2) with { Marks = [bolus], Alerts = live }), ("low", Ending(61, -1.2)),
            ("high", Ending(236, 1.1)),
        ];
    });

    static void Each(Action<string, string, CardSurface, Size, CardData> check)
    {
        foreach (var (scene, data) in scenes.Value)
            foreach (var (surface, size) in places)
                check($"{surface.RawValue} {size.Width}x{size.Height} {scene}", scene, surface, size, data);
    }

    static SKBitmap Mask(CardSurface surface, Size size, CardData data, bool dark) => GlucoseCard.WidgetImage(
        surface, size, new GraphConfig(), data, GlucoseUnit.Mgdl, dark, tinted: true, Scale, Room, words: CardWords.En);

    static CardLayout Layout(CardSurface surface, Size size, CardData data) => GraphFixtures.Lay(ctx =>
        GlucoseCard.Draw(ctx, size, data.Readings, data.Marks, data.Now,
        surface.Style(new GraphConfig(), null, sensor: data.Sensor, words: CardWords.En), GraphPalette.Of(dark: true),
        surface, CardPart.All, metricsOf: data.Metrics, alerts: data.Alerts));

    /// <summary>What <paramref name="of"/> gives for every pixel of <paramref name="box"/> (card points), in
    /// order.</summary>
    static List<double> Sorted(SKBitmap img, Rect box, Func<SKColor, double> of)
    {
        var values = new List<double>();
        int x0 = (int)((box.MinX + Room) * Scale), x1 = (int)((box.MaxX + Room) * Scale);
        int y0 = (int)((box.MinY + Room) * Scale), y1 = (int)((box.MaxY + Room) * Scale);
        for (var y = Math.Max(0, y0); y < Math.Min(img.Height, y1); y++)
            for (var x = Math.Max(0, x0); x < Math.Min(img.Width, x1); x++)
                values.Add(of(img.GetPixel(x, y)));
        values.Sort();
        return values;
    }

    static double Lin(double c) => c <= 0.04045 ? c / 12.92 : Math.Pow((c + 0.055) / 1.055, 2.4);

    [Fact]
    public void TintedCardIsOneMaskTheSameInLightAndDark() => Each((tag, _, surface, size, data) =>
    {
        using SKBitmap dark = Mask(surface, size, data, dark: true), light = Mask(surface, size, data, dark: false);
        var px = dark.GetPixelSpan();
        Assert.True(px.SequenceEqual(light.GetPixelSpan()), $"{tag}: the tinted card differs between light and dark");
        // no colour of its own: premultiplied white, so only the opacity reaches the system
        var coloured = 0;
        for (var i = 0; i < px.Length; i += 4)
            if (px[i] != px[i + 3] || px[i + 1] != px[i + 3] || px[i + 2] != px[i + 3]) coloured++;
        Assert.True(coloured == 0, $"{tag}: {coloured} pixels carry a colour");
        Assert.True(dark.MaxAlpha() > 0, $"{tag}: empty");
    });

    [Fact]
    public void ValueReadsAndDecorationStaysFaintOnEitherMaterial()
    {
        int values = 0, plots = 0;
        Each((tag, _, surface, size, data) =>
        {
            using var img = Mask(surface, size, data, dark: true);
            var lay = Layout(surface, size, data);
            if (lay.First("value.number")?.Box is { } value)
            {
                values++;
                var strongest = Sorted(img, value, p => p.Alpha / 255.0)[^1];
                // the material behind a tinted widget and the system's primary ink on it: light and dark
                foreach (var (material, ink) in new[] { (0.82, 0.0), (0.2, 1.0) })
                {
                    double a = Lin(material + (ink - material) * strongest) + 0.05, b = Lin(material) + 0.05;
                    var c = Math.Max(a, b) / Math.Min(a, b);
                    Assert.True(c >= 4.5, $"{tag} on {material}: the value at {c}:1");
                }
            }
            if (lay.First("chart.plot")?.Box is { } plot)
            {
                // the grid and the in-range band: the plot's typical pixel stays well below the ink
                plots++;
                var all = Sorted(img, plot, p => p.Alpha / 255.0);
                Assert.True(all[all.Count / 2] <= 0.2, $"{tag}: the plot's decoration at {all[all.Count / 2]}");
            }
        });
        Assert.True(values > 0 && plots > 0, $"no value ({values}) or plot ({plots}) laid out");
    }

    /// <summary>In full colour: opaque to its edges on the card's own ground, the value reading clearly on it (large
    /// text: 3:1, 4.5:1 in range) and the plot's typical pixel close to it.</summary>
    [Fact]
    public void FullColourStandsOnItsOwnGround() => Each((tag, scene, surface, size, data) =>
    {
        foreach (var dark in new[] { true, false })
        {
            using var img = GlucoseCard.WidgetImage(
                surface, size, new GraphConfig(), data, GlucoseUnit.Mgdl, dark, tinted: false, Scale, Room,
                words: CardWords.En);
            var ground = GlucoseCard.WidgetBackground(dark);
            Assert.Equal((tag, $"#ff{ground.HexText[1..].ToLowerInvariant()}"), (tag, img.GetPixel(0, 0).ToString()));
            var px = img.GetPixelSpan();
            var seeThrough = 0;
            for (var i = 3; i < px.Length; i += 4) if (px[i] != 255) seeThrough++;
            Assert.True(seeThrough == 0, $"{tag}: {seeThrough} pixels see through");
            double Contrast(SKColor p) =>
                PillContrast.Ratio(new Color(p.Red / 255.0, p.Green / 255.0, p.Blue / 255.0), ground);
            var lay = Layout(surface, size, data);
            if (lay.First("value.number")?.Box is { } value)
            {
                var all = Sorted(img, value, Contrast);
                var at = all[(int)((all.Count - 1) * 0.95)];
                Assert.True(at >= (scene == "live" && dark ? 4.5 : 3), $"{tag} dark {dark}: the value at {at}:1");
            }
            if (lay.First("chart.plot")?.Box is { } plot)
            {
                var all = Sorted(img, plot, Contrast);
                Assert.True(all[all.Count / 2] <= 1.5, $"{tag} dark {dark}: the plot at {all[all.Count / 2]}:1");
            }
        }
    });
}
#endif
