// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>The active-insulin shape against contracts/graph/pump/shape.json (every app runs the same file): the log
/// fill, its L*, the text picked by APCA and its contrast, the border fade, the number's size by its length, and what
/// the shape shows in every state of docs/50.</summary>
public class PumpShapeFixtureTests
{
    static readonly Json Root = Contracts.Object("graph/pump/shape.json");
    const long Now = 1_800_000_000;

    static PumpRgb Rgb(string hex) => new(Convert.ToUInt32(hex[1..], 16));
    static PumpRgb Ground(string theme) => Rgb(Root.Child("grounds").String(theme)!);
    static double N(Json j, string key) => j.Number(key)!.Value;

    /// <summary>One check per case: every case that fails is reported, not only the first.</summary>
    static void Each(string key, int atLeast, Action<Json> check)
    {
        var cases = Root.Array(key).ToArray();
        Assert.True(cases.Length >= atLeast, $"{key}: {cases.Length} cases");
        Assert.Multiple([.. cases.Select(c => (Action)(() => check(c)))]);
    }

    [Fact]
    public void Tone() => Each("tone", 16, c =>
    {
        var theme = c.String("theme")!;
        double v = N(c, "v"), peak = N(c, "peak");
        var name = $"{theme} {v}u peak {peak}";
        var t = PumpTone.Tone(v, peak, Ground(theme));
        Assert.True(Math.Abs(t.Strength - N(c, "strength")) < 0.0001, $"{name} strength");
        Assert.True(Math.Abs(PumpTone.Lightness(t.Fill) - N(c, "lstar")) < 0.06, $"{name} L*");
        Assert.Equal((name, c.String("fill"), c.String("ink"), c.String("inkHex"), c.String("rate")),
            (name, t.Fill.Hex, t.White ? "white" : "navy", t.Ink.Hex, t.Rate.Hex));
        var ratio = c.Child("ratio");
        Assert.True(Math.Abs(PumpTone.Contrast(t.Ink, t.Fill) - N(ratio, "number")) < 0.006, $"{name} number ratio");
        Assert.True(Math.Abs(PumpTone.Contrast(t.Rate, t.Fill) - N(ratio, "rate")) < 0.006, $"{name} rate ratio");
    });

    /// <summary>The floors hold at every active insulin, both themes: number ≥ 3:1, the line under it ≥ 4.5:1 (or Lc
    /// 60). </summary>
    [Fact]
    public void ContrastFloors()
    {
        foreach (var theme in new[] { "light", "dark" })
            foreach (var peak in new[] { 2.0, 5, 12 })
                for (var i = 0; i <= 300; i++)
                {
                    var v = i * 0.05;
                    var t = PumpTone.Tone(v, peak, Ground(theme));
                    Assert.True(PumpTone.Contrast(t.Ink, t.Fill) >= 3 - 1e-9, $"{theme} {v} number");
                    Assert.True(
                        PumpTone.Contrast(t.Rate, t.Fill) >= 4.5 || Math.Abs(PumpTone.Apca(t.Rate, t.Fill)) >= 60,
                        $"{theme} {v} rate");
                }
    }

    [Fact]
    public void Border() => Each("border", 3, c =>
        Assert.True(Math.Abs(PumpTone.BorderWeight(N(c, "v")) - N(c, "weight")) < 0.0001, $"{N(c, "v")}"));

    [Fact]
    public void Fit() => Each("fit", 5, c =>
    {
        static PumpWords.Text Text(Json j) => new(N(j, "width"), N(j, "cap"), j.Number("descent") ?? 0);
        PumpWords.Line? under = c["under"] is null ? null
            : c.Child("under") is var u
                ? new PumpWords.Line(Text(u), N(u, "target"), N(u, "floor"), u.Bool("drop")!.Value) : null;
        var f = PumpWords.Fit(
            N(c, "radius"), N(c, "margin"), N(c, "gapMin"), Text(c.Child("number")), under, c.Bool("icon") ?? false);
        void Near(double got, string key, double? otherwise = null) => Assert.True(
            Math.Abs(got - (c.Expect.Number(key) ?? otherwise!.Value)) < 0.01, $"{c.Name} {key}: {f}");
        Near(f.Number, "number");
        Near(f.Baseline, "baseline");
        Near(f.Under, "under", 0);
        Near(f.UnderBaseline, "underBaseline", 0);
        if (c.Expect.Number("icon") != null) Near(f.Icon, "icon");
    });

    /// <summary>Whatever the face and the size: the number is the larger, a rate is never under 7 pt (it goes) and a
    /// state's word always shows.</summary>
    [Fact]
    public void TheWordsStayReadable()
    {
        foreach (var kind in PumpShapeKind.AllCases)
            foreach (var (name, state, shown) in PumpShapeStates.All)
                foreach (var rate in state.Rate is null ? [] : new[] { 0, 0.28, 0.57, 2.4 })
                {
                    var p = state with { Rate = rate };
                    if (PumpFace.Of(p, kind, Now, new PumpScale().Tip(0.57), shown, CardWords.En) is not { } face)
                        continue;
                    foreach (var r in new[] { 15.0, 23, 32, 42 })
                    {
                        var (_, _, tr) = PumpOutline.Of(face, Point.Zero, r);
                        var w = PumpShape.Words(face, tr, PumpShape.BandWidth(r, 1), 1).Fit;
                        var at = $"{kind} {name} {r}: {w}";
                        Assert.True(w.Number >= w.Under, at);
                        Assert.True(w.Under == 0 || face.UnderKind == FaceUnder.Word || w.Under >= 7, at);
                        Assert.True(
                            face.UnderKind != FaceUnder.Word || face.Border == FaceBorder.Ring || w.Under > 0, at);
                    }
                }
    }

    static PumpCard Card(Json j)
    {
        var c = j.Child("card");
        return new PumpCard
        {
            T = Now - (long)(c.Number("age") ?? 0),
            Iob = c.Number("iob"),
            SendsIob = c.Bool("sendsIob") ?? true,
            Rate = c.Number("rate"),
            Flow = PumpFlow.FromRawValue(c.String("flow") ?? "flowing")!.Value,
            Usual = c.Number("usual"),
            Bolus = PumpFixture.Numbers(c["bolus"]) is [var delivered, var programmed]
                ? new PumpCard.BolusNow(delivered, programmed)
                : c.Number("bolusPercent") is { } pct ? new PumpCard.BolusNow(0, 0, pct) : null,
            Extended = PumpFixture.Numbers(c["extended"]) is [var end, var length]
                ? new PumpCard.ExtendedNow(Now + (long)end, (long)length) : null,
            States = [.. Kinds(c, "overrides").Select(k => new PumpCard.State(k))],
            IobT = Now - (long?)c.Number("iobAge"),
        };
    }

    static IEnumerable<OverrideKind> Kinds(Json j, string key) =>
        j.Array(key).Select(k => OverrideKind.FromRawValue(k.Element.GetString())!.Value);

    [Fact]
    public void Faces() => Each("faces", 20, j =>
    {
        var p = Card(j);
        var f = PumpFace.Of(
            p, PumpShapeKinds.Of(j.String("kind"))!.Value, Now, j.Number("tipFixed") ?? new PumpScale().Tip(p.Usual),
            Kinds(j, "shown").ToValueSet(), j.String("locale") == "es" ? CardWords.Es : CardWords.En);
        if (j["expect"] is null)
        {
            Assert.True(f is null, $"{j.Name}: {f}");
            return;
        }
        var x = j.Expect;
        Assert.True(f != null, $"{j.Name}: no shape");
        Assert.Equal(
            (j.Name, x.String("outline"), x.String("body"), x.String("border"), x.String("main"), x.String("under"),
                x.String("underKind")),
            (j.Name, f.Outline.RawValue, f.Body.RawValue, f.Border.RawValue, f.Main, f.Under, f.UnderKind.RawValue));
        Assert.Equal((j.Name, x.String("icon"), x.Bool("strike")), (j.Name, f.Icon?.RawValue, f.Strike));
        Assert.True(Math.Abs(f.Level - N(x, "level")) < 0.005, $"{j.Name}: level {f.Level}");
        Assert.True(
            x.Number("ring") is { } ring ? Math.Abs((f.Ring ?? -1) - ring) < 0.0001 : f.Ring == null,
            $"{j.Name}: ring {f.Ring}");
    });
}

/// <summary>Every state of the shape (the Mac's PumpShapeRenders.states; its pictures aren't drawn here).</summary>
static class PumpShapeStates
{
    const long Now = 1_800_000_000;

    static PumpCard Card(
        double? iob, double? rate = 0.57, PumpFlow flow = PumpFlow.Flowing, long age = 60,
        OverrideKind[]? overrides = null, PumpCard.BolusNow? bolus = null, PumpCard.ExtendedNow? ext = null) => new()
        {
            T = Now - age,
            Iob = iob,
            Rate = rate,
            Flow = flow,
            Usual = 0.57,
            Bolus = bolus,
            Extended = ext,
            States = [.. (overrides ?? []).Select(k => new PumpCard.State(k))],
        };

    public static readonly (string Name, PumpCard Card, ValueSet<OverrideKind> Shown)[] All =
    [
        ("Fresh", Card(1.8), []),
        ("Low rate", Card(1.8, 0.28), []),
        ("A lot", Card(1.8, 1.4), []),
        ("0u", Card(0), []),
        ("0.25u", Card(0.25), []),
        ("−0.3", Card(-0.3, 0.17), []),
        ("Holding", Card(0.4, 0, PumpFlow.Holding), []),
        ("Old", Card(1.8, age: 22 * 60), []),
        ("No data", Card(null), []),
        ("No rate", Card(2, null), []),
        ("Paused alone", Card(0.9, 0, PumpFlow.Paused, overrides: [OverrideKind.Paused]), []),
        ("Paused beside", Card(0.9, 0, PumpFlow.Paused, overrides: [OverrideKind.Paused]), [OverrideKind.Paused]),
        ("Stopped alone", Card(1.8, 0, PumpFlow.Stopped, overrides: [OverrideKind.Stopped]), []),
        ("Stopped beside", Card(1.8, 0, PumpFlow.Stopped, overrides: [OverrideKind.Stopped]), [OverrideKind.Stopped]),
        ("Sport alone", Card(0.3, 0.34, overrides: [OverrideKind.Less]), []),
        ("Boost alone", Card(2.2, 0.91, overrides: [OverrideKind.More]), []),
        ("Limited alone", Card(1.2, overrides: [OverrideKind.Limited]), []),
        ("Manual alone", Card(1.2, overrides: [OverrideKind.Manual]), []),
        ("Sleep alone", Card(1.2, overrides: [OverrideKind.Sleep]), []),
        ("Bolus", Card(3, overrides: [OverrideKind.Bolus], bolus: new(3, 6.5)), []),
        ("Extended", Card(2.7, overrides: [OverrideKind.Extended], ext: new(Now + 62 * 60, 7200)), []),
        ("12.6u", Card(12.6), []),
    ];
}
