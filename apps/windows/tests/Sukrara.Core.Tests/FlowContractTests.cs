// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary><see cref="FlowMap"/> against every case of contracts/sources/flow.json and <see cref="FlowLayout"/>
/// against flow-layout.json (every app runs the same; Android's FlowContractTest also writes them).</summary>
public class FlowContractTests
{
    static string Name(FlowName n) => n.Word.RawValue + (n.Arg is { } arg ? $"({arg})" : "");

    [Fact]
    public void EveryStateGivesTheContractsMap()
    {
        var check = new Check();
        foreach (var c in FlowCases.Cases)
        {
            var p = c.Picture;
            var stops = p.Stops.Select(s =>
                $"{s.Place.RawValue}:{Name(s.Name)}" + (s.Grey ? " grey" : "")
                + (s.Note is { } note ? $" note={note.RawValue}" : "")
                + (s.Offer.Count > 0 ? " offer=" + string.Join(",", s.Offer.Select(o => o.RawValue)) : ""));
            check.Same(c.Json.Strings("stops"), stops, $"{c.Name}: stops");
            var ways = p.Ways.Select(w =>
                $"{w.From.RawValue} > {w.To.RawValue} {w.Via.RawValue} {w.Now.RawValue}"
                + (p.Faint(w) ? " faint" : ""));
            check.Same(c.Json.Strings("ways"), ways, $"{c.Name}: ways");
            var want = c.Json.Array("says").Select(s => string.Join(" ", s.Items.Select(i => i.GetString())));
            check.Same(
                want, p.Says.Select(s => string.Join(" ", s.Args.Select(Name).Prepend(s.Say.RawValue))),
                $"{c.Name}: says");
        }
        check.Done(3 * 80);
    }

    [Fact]
    public void TheWordsAreTheContracts()
    {
        Assert.Equal(FlowCases.Words.Keys.ToValueSet(), FlowWord.AllCases.Select(w => w.RawValue).ToValueSet());
        Assert.Equal(FlowCases.Sentences.Keys.ToValueSet(), FlowSay.AllCases.Select(s => s.RawValue).ToValueSet());
        foreach (var w in FlowWord.AllCases)
        {
            if (w.Brand is not { } brand) continue;
            var words = FlowCases.Words.Child(w.RawValue);
            Assert.Equal((brand, brand), (words.String("en"), words.String("es")));
        }
    }

    // MARK: the layout

    /// <summary>The contract's own letters: no real font has the same widths on two systems.</summary>
    sealed class Ink(double text) : FlowInk
    {
        public double LineHeight => 16 * text;
        public double Width(string t) =>
            t.Sum(c => "iljtfI1.,'() ".Contains(c) ? 3.6 : "mwMW".Contains(c) ? 10.2 : 6.8) * text;
    }

    [Fact]
    public void EverythingStandsWhereTheContractSays()
    {
        var check = new Check();
        foreach (var r in Contracts.Object("sources/flow-layout.json").Array("cases"))
        {
            var (name, lang) = (r.Text("case"), r.Text("lang"));
            double width = r.Number("width")!.Value, text = r.Number("text")!.Value;
            var plan = FlowLayout.Of(FlowCases.Picture(name), width, new Ink(text), n => FlowCases.Word(n, lang));
            var at = $"{name} {width} {text} {lang}";
            void Near(double[] want, double[] got, string what) => check.True(
                want.Length == got.Length && want.Zip(got).All(p => Math.Abs(p.First - p.Second) <= 0.15),
                $"{at} {what}: want {string.Join(", ", want)}, got {string.Join(", ", got)}");
            var e = r.Expect;
            check.Equal(e.Bool("turned"), plan.Turned, $"{at}: turned");
            Near([e.Number("height")!.Value], [plan.Height], "height");
            check.Near(e.Number("scale"), plan.TextScale, $"{at}: scale", by: 0.002);
            var stops = e.Child("stops");
            check.Equal(
                stops.Keys.ToValueSet(), plan.Spots.Select(s => s.Stop.Place.RawValue).ToValueSet(), $"{at}: stops");
            foreach (var s in plan.Spots)
                Near(Numbers(stops.Child(s.Stop.Place.RawValue)), [s.At.X, s.At.Y], s.Stop.Place.RawValue);
            var lines = e.Array("texts").Select(t => t.Items).ToList();
            check.Same(lines.Select(t => t[0].GetString()), plan.Texts.Select(t => t.Text), $"{at}: texts");
            foreach (var (want, got) in lines.Zip(plan.Texts))
                Near([want[1].GetDouble(), want[2].GetDouble()], [got.X, got.Y], got.Text);
            var ways = e.Array("ways").Select(Numbers).ToList();
            check.Equal(ways.Count, plan.Tracks.Count, $"{at}: ways");
            foreach (var (want, t) in ways.Zip(plan.Tracks))
                Near(want, [.. Summary(t)], $"{t.Way.From} > {t.Way.To}");
            Near(
                [.. e.Array("runs").SelectMany(Numbers)],
                [.. plan.Runs().SelectMany(run => new[] { run.Track, run.Start, run.End })], "drops");
        }
        check.Done(100 * 10);
    }

    static double[] Numbers(Json list) => [.. list.Items.Select(n => n.GetDouble())];

    /// <summary>A way as the contract writes it: five of its points, its sign, and its disc when it stopped.</summary>
    static IEnumerable<double> Summary(FlowTrack t)
    {
        var n = t.Points.Count;
        var points = new[] { 0, n / 4, n / 2, n * 3 / 4, n - 1 }.Select(i => t.Points[i]);
        foreach (var p in t.Sign is { } sign ? points.Append(sign) : points)
        {
            yield return p.X;
            yield return p.Y;
        }
        if (t.Way.Now is not (FlowNow.Broken or FlowNow.Held)) yield break;
        yield return t.Points[t.Cut].X;
        yield return t.Points[t.Cut].Y;
        yield return t.Disc;
    }

    [Fact]
    public void TheDropsKeepTheContractsBeat()
    {
        Assert.Equal(["every", "rest"], FlowCases.Beat.Keys);
        Assert.Equal(
            (FlowBeat.Every, FlowBeat.Rest), (FlowCases.Beat.Number("every"), FlowCases.Beat.Number("rest")));
        var pace = FlowVia.AllCases.ToDictionary(v => v.RawValue, FlowBeat.Pace);
        pace["shortest"] = FlowBeat.Shortest;
        pace["longest"] = FlowBeat.Longest;
        Assert.Equal(FlowCases.Pace.Keys.ToValueMap(k => k, k => FlowCases.Pace.Number(k)!.Value), pace.ToValueMap());
        // a pt over the internet takes longer than one nearby, and that longer than one within a phone
        Assert.Equal(960, FlowBeat.Took(FlowVia.Internet, 60));
        Assert.Equal(480, FlowBeat.Took(FlowVia.Bluetooth, 60));
        Assert.Equal(240, FlowBeat.Took(FlowVia.Phone, 60));
        Assert.Equal(FlowBeat.Longest, FlowBeat.Took(FlowVia.Either, 300));
        // short runs leave together, whatever their length; a long one still rests
        Assert.Equal(FlowBeat.Every - 400, FlowBeat.RestAfter(400));
        Assert.Equal(FlowBeat.Every - 1700, FlowBeat.RestAfter(1700));
        Assert.Equal(FlowBeat.Rest, FlowBeat.RestAfter(6000));
    }

    [Fact]
    public void TheDropStopsAtABreak()
    {
        static IEnumerable<string> Runs(string title)
        {
            var plan = FlowLayout.Of(FlowCases.Picture(title), 312, new Ink(1), n => FlowCases.Word(n, "en"));
            return plan.Runs().Select(r =>
            {
                var t = plan.Tracks[r.Track];
                return $"{t.Way.From.RawValue} > {t.Way.To.RawValue}" + (r.Until < t.Points.Count - 1 ? " stops" : "");
            });
        }
        Assert.Equal(
            ["sensor > pump", "pump > miniMed stops"], Runs("MiniMed 780G: the pump is out of the phone's reach"));
        Assert.Empty(Runs("Nothing connected yet"));
    }
}
