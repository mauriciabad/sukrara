// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>The mode bands against contracts/graph/pump/bands.json (every app runs the same file): their rank and
/// defaults, every state's spans from the hub's data, the bands drawn for the switches, their place on a plot, the
/// blends' colours; and one pixel case per blend: Skia's own blend mode gives the colour the renderer computes, within
/// <see cref="Tolerance"/>.</summary>
public class PumpBandsFixtureTests
{
    static readonly Json Root = Contracts.Object("graph/pump/bands.json");
    static readonly long Now = PumpFloorFixtureTests.Now;

    /// <summary>The most a channel may differ (of 255) between the platform's blend mode and the computed blend: 8-bit
    /// rounding and premultiplied alpha.</summary>
    const int Tolerance = 2;

    static FloorKind Kind(string? id) => FloorKinds.Of(id) ?? throw new ArgumentException(id);

    static ValueList<StateSpan> Spans(JsonElement? a) => a is not { ValueKind: JsonValueKind.Array } v ? [] :
    [
        .. v.EnumerateArray().Select(x =>
            new StateSpan(Kind(x[0].GetString()), Now + x[1].GetInt64(), Now + x[2].GetInt64())),
    ];

    static PumpRgb Rgb(string? s) => new(Convert.ToUInt32(s![1..], 16));

    [Fact]
    public void RankAndDefaults()
    {
        Assert.Equal(Root.Array("rank").Select(x => x.Element.GetString()), PumpBands.Rank.Select(k => k.Raw()));
        var defaults = Root.Child("defaults");
        Assert.Equal(
            defaults.Keys.Where(k => defaults.Bool(k) == true).Order(),
            PumpBands.Defaults.Select(k => k.Raw()).Order());
        Assert.True(new GraphStyle().PumpBands.SetEquals(PumpBands.Defaults));
        var grid = Root.Child("grid");
        foreach (var k in grid.Keys) Assert.Equal(grid.Number(k)!.Value, PumpBands.GridFactor(Kind(k)), 9);
    }

    /// <summary>The line's colours over the card's ground (3:1 there at least) and the settings' tiles.</summary>
    [Fact]
    public void LineMarksAndTiles()
    {
        static bool Near(PumpRgb a, PumpRgb b) =>
            Math.Abs(a.R - b.R) < 0.006 && Math.Abs(a.G - b.G) < 0.006 && Math.Abs(a.B - b.B) < 0.006;
        foreach (var theme in new[] { "light", "dark" })
        {
            var pal = GraphPalette.Of(theme == "dark");
            var ground = new PumpRgb(pal.Bg);
            var line = Root.Child("line").Child(theme);
            Assert.NotEmpty(line.Keys);
            foreach (var id in line.Keys)
            {
                var got = PumpArea.Colour(Kind(id), pal, ground);
                Assert.True(Near(Rgb(line.String(id)), got), $"{theme} {id}: {got.Hex}");
                Assert.True(PumpTone.Contrast(got, ground) >= 3, $"{theme} {id} keeps 3:1");
            }
            var tile = Root.Child("tile").Child(theme);
            Assert.Equal(
                FloorKind.AllCases.Where(k => k != FloorKind.Flowing).Select(k => k.Raw()).Order(), tile.Keys.Order());
            foreach (var id in tile.Keys)
            {
                var want = tile[id]!.Value;
                var (colour, alpha) = PumpPreview.TileGround(Kind(id), pal);
                Assert.True(
                    Near(Rgb(want[0].GetString()), colour) && alpha == want[1].GetInt32(),
                    $"{theme} {id}: {colour.Hex} {alpha}");
                Assert.False(Near(colour, new PumpRgb(pal.Tight)), "never the range's green");
            }
        }
        Assert.Equal(PumpArea.DotsDp, Root.Child("marks").Number("dots")!.Value, 6);
    }

    [Fact]
    public void States()
    {
        var cases = Root.Array("states").ToArray();
        Assert.True(cases.Length >= 10);
        Assert.Multiple([.. cases.Select(c => (Action)(() =>
        {
            var (status, slots, intervals, modes, iob) = PumpFloorFixtureTests.Hub(c);
            var got = PumpFloor.Decide(status, slots, intervals, modes, iob, Now).States;
            Assert.Equal((c.Name, Spans(c["expect"])), (c.Name, got));
        }))]);
    }

    [Fact]
    public void Resolve()
    {
        foreach (var c in Root.Array("resolve"))
        {
            var on = PumpBands.Defaults.ToHashSet();
            var switches = c.Child("switches");
            foreach (var k in switches.Keys)
                if (switches.Bool(k) == true) on.Add(Kind(k)); else on.Remove(Kind(k));
            Assert.Equal((c.Name, Spans(c["expect"])), (c.Name, PumpBands.Resolve(Spans(c["states"]), on)));
        }
    }

    [Fact]
    public void Layout()
    {
        foreach (var c in Root.Array("layout"))
        {
            JsonElement w = c["window"]!.Value, p = c["plot"]!.Value;
            var px = c.Number("px")!.Value;
            var drawn = PumpBands.Layout(
                Spans(c["bands"]), Now + w[0].GetInt64(), Now + w[1].GetInt64(), p[0].GetDouble(), p[1].GetDouble(), 1,
                x => Num.Rounded(x * px) / px);
            var want = c.Array("expect").Select(e => e.Element).ToArray();
            Assert.Equal((c.Name, want.Length), (c.Name, drawn.Count));
            foreach (var (d, e) in drawn.Zip(want))
            {
                Assert.Equal((c.Name, e[0].GetString()), (c.Name, d.Kind.Raw()));
                Assert.True(Math.Abs(d.A - e[1].GetDouble()) < 0.001, $"{c.Name} a {d}");
                Assert.True(Math.Abs(d.B - e[2].GetDouble()) < 0.001, $"{c.Name} b {d}");
            }
        }
    }

    [Fact]
    public void Blends()
    {
        var cases = Root.Array("blend").ToArray();
        Assert.True(cases.Length >= 10);
        foreach (var c in cases)
        {
            PumpRgb b = Rgb(c.String("backdrop")), s = Rgb(c.String("source"));
            var a = c.Number("alpha")!.Value;
            var got = c.String("blend") == "hue" ? PumpBands.Hue(b, s, a) : PumpBands.Saturation(b, s, a);
            Assert.Equal((b.Hex, s.Hex, c.String("expect")), (b.Hex, s.Hex, got.Hex));
        }
    }

    [Fact]
    public void Looks()
    {
        var looks = Root.Child("looks");
        foreach (var theme in looks.Keys)
        {
            var pal = GraphPalette.Of(theme == "dark");
            foreach (var row in looks.Child(theme).Keys)
            {
                var c = new PumpRgb(row == "tight" ? pal.Tight : pal.Target);
                var kinds = looks.Child(theme).Child(row);
                foreach (var k in kinds.Keys)
                {
                    var got = PumpBands.Look(Kind(k), c, pal.Dark);
                    var want = kinds[k];
                    Assert.Equal(
                        ($"{theme} {row} {k}", want?[0].GetString(), want?[1].GetDouble()),
                        ($"{theme} {row} {k}", got?.Color.Hex, got?.Factor));
                }
            }
        }
    }

    /// <summary><paramref name="source"/> at <paramref name="alpha"/> with <paramref name="mode"/> over the opaque
    /// <paramref name="backdrop"/>, drawn by Skia in an sRGB bitmap.</summary>
    static int[] Platform(PumpRgb backdrop, PumpRgb source, double alpha, SKBlendMode mode)
    {
        using var bmp = new SKBitmap(new SKImageInfo(4, 4, SKColorType.Rgba8888, SKAlphaType.Premul));
        using var sk = new SKCanvas(bmp);
        sk.Clear(new SKColorF((float)backdrop.R, (float)backdrop.G, (float)backdrop.B));
        using var paint = new SKPaint { BlendMode = mode };
        paint.ColorF = new SKColorF((float)source.R, (float)source.G, (float)source.B, (float)alpha);
        sk.DrawRect(0, 0, 4, 4, paint);
        sk.Flush();
        var p = bmp.GetPixel(1, 1);
        return [p.Red, p.Green, p.Blue];
    }

    /// <summary>One pixel case per blend: Skia's hue and saturation against the renderer's colours (and so against the
    /// other apps' platforms, whose tests check the same cases).</summary>
    [Fact]
    public void PlatformBlendsMatch()
    {
        foreach (var c in Root.Array("blend"))
        {
            PumpRgb b = Rgb(c.String("backdrop")), s = Rgb(c.String("source")), e = Rgb(c.String("expect"));
            var got = Platform(
                b, s, c.Number("alpha")!.Value, c.String("blend") == "hue" ? SKBlendMode.Hue : SKBlendMode.Saturation);
            int[] want = [Num.Int(e.R * 255), Num.Int(e.G * 255), Num.Int(e.B * 255)];
            Assert.True(
                got.Zip(want).All(x => Math.Abs(x.First - x.Second) <= Tolerance),
                $"{c.String("blend")} {b.Hex} {s.Hex}: {string.Join(",", got)} vs {string.Join(",", want)}");
        }
    }
}
