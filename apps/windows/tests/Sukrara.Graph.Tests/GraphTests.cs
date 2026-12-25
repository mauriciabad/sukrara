// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Testing;
using static Sukrara.Graph.Tests.GraphFixtures;

namespace Sukrara.Graph.Tests;

// The shared graph fixtures (contracts/graph, README there): the same files Android's GraphFixtureTest and the Mac's
// GraphTests.swift run, so the renderers decide every case the same way. The drawn card's suites: GraphTests.Card.cs.

/// <summary>contracts/trend/bands.json: the one trend arrow (Android TrendFixtureTest): per band the text arrow, the
/// doubled arrow and the words; the face's <c>ArrowText</c> every text place writes (a stale value writes the ring, as
/// the card draws it); the drawn angle, continuous.</summary>
public class TrendFixtureTests
{
    static readonly Json root = Contracts.Object("trend/bands.json");

    [Fact]
    public void Arrows()
    {
        Assert.Equal(8, root.Array("arrows").Count());
        Each(root.Array("arrows"), c =>
        {
            var band = (int?)c.Number("band");
            Assert.Equal(c.String("text"), TrendAngle.Text(band));
            if (band is { } b) Assert.Equal(c.Bool("double"), TrendAngle.IsDouble(b));
            // the face of a reading with that trend (a rate whose own band is something else: the trend's band wins)
            var rate = band * 0.5;
            Assert.Equal(c.String("text"), Freshness.Look(100, Now - 30, rate, Now, band).ArrowText);
            Assert.Equal("○", Freshness.Look(100, Now - 6 * 60, rate, Now, band).ArrowText);
            // one word per arrow, in both languages (Narrator)
            Assert.Equal(c.Child("words").String("en"), CardWords.En.Trend(band));
            Assert.Equal(c.Child("words").String("es"), CardWords.Es.Trend(band));
        });
    }

    [Fact]
    public void Angles() => Each(
        root.Array("angles"), c => Assert.Equal(c.Number("deg")!.Value, TrendAngle.Deg(c.Number("rate")!.Value), 6));

    /// <summary>A reading's trend draws its own band: a rate of 3.4 not yet held 2 min is ↑, not ⇈, on every
    /// place.</summary>
    [Fact]
    public void TheTrendsBandIsWhatTheCardShows()
    {
        static GlucoseLook Face(GraphReading r) => GlucoseCard.Face(
            new CardData { Readings = [r], Now = Now }, GlucoseUnit.Mgdl, CardSurface.MenubarTitle);
        var held = Face(new GraphReading(Now - 30, 180, Rate: 3.4, Band: 2));
        Assert.Equal(("↑", 2), (held.ArrowText, held.Band));
        // without a band (a reading with nothing before it): the plain band
        Assert.Equal("⇈", Face(new GraphReading(Now - 30, 180, Rate: 3.4)).ArrowText);
    }
}

public class FreshnessFixtureTests
{
    static readonly Json root = GraphFixtures.Object("freshness/freshness.json");

    /// <summary>A <c>steps</c> table: from each age, the next change (null = never again).</summary>
    static void Steps(Json steps, Func<double, double?> next)
    {
        var from = steps.Array("from").Select(x => x.Element.GetDouble()).ToList();
        var want = steps.Array("next")
            .Select(x => x.Element.ValueKind == JsonValueKind.Null ? null : (double?)x.Element.GetDouble()).ToList();
        Assert.NotEmpty(from);
        Assert.Equal(want, from.Select(next));
    }

    /// <summary>The pump's own freshness on a pump card (docs/54 G7; Android FreshnessFixtureTest.pump): its steps and
    /// the shape's face at each age.</summary>
    [Fact]
    public void Pump()
    {
        var pump = root.Child("pump");
        var stale = PumpFresh.StaleAfterS(everyS: (long)pump.Number("every_s")!.Value, delayS: (long)pump.Number("delay_s")!.Value);
        Assert.Equal(pump.Number("stale_s"), stale);
        Assert.Equal(pump.Number("lost_s"), PumpFresh.LostAfterS(stale));
        const long t0 = 1_800_000_000;
        var end = (long)pump.Number("state_end")!.Value;
        PumpCard Card(long t) => new()
        {
            T = t,
            Iob = 2.4,
            Rate = 0.8,
            Usual = 0.6,
            States = [new PumpCard.State(OverrideKind.Less, Since: t - 600, End: t + end)],
            Stale = stale,
            Lost = PumpFresh.LostAfterS(stale),
        };
        Steps(pump.Child("steps"), f => PumpCard.NextChangeAt(Card(t0), t0 + (long)f) - t0);
        Each(pump.Array("cases"), c =>
        {
            var p = Card(t0 - (long)c.Number("age")!.Value);
            var slots = PumpSlots.Of(p, t0, GlucoseUnit.Mgdl, CardWords.En);
            var face = PumpFace.Of(
                p, PumpShapeKind.Drop, t0, full: 1.2, shown: slots.Select(s => s.Kind).ToValueSet(), CardWords.En)!;
            Assert.Equal(c.Expect.String("body"), face.Body.RawValue);
            Assert.Equal(c.Expect.Bool("strike"), face.Strike);
            Assert.Equal(c.Expect.String("under"), face.UnderKind.RawValue);
            Assert.Equal(c.Expect.Bool("states"), slots.Count > 0);
        });
    }

    [Fact]
    public void RedrawTimes() => Steps(root.Child("steps"), f => Freshness.NextChangeAt(0.0, now: f));

    /// <summary>When a reading turns old (#216): its source's cadence, seen in the readings, and its delay; never
    /// before 5 min.</summary>
    [Fact]
    public void Stale()
    {
        var stale = root.Child("stale");
        Assert.Equal(stale.Number("floor_s"), Freshness.StaleS);
        Assert.Equal(stale.Number("margin_s"), Freshness.StaleMarginS);
        Assert.Equal(stale.Number("every_min_s"), Freshness.EveryMinS);
        Assert.Equal(stale.Number("every_max_s"), Freshness.EveryMaxS);
        Assert.Equal(stale.Number("every_n"), Freshness.EveryN);
        Each(stale.Array("every"), c =>
        {
            var times = c.Array("times").Select(x => x.Element.GetDouble()).ToArray();
            var start = c.Number("start");
            Assert.Equal(c.Number("expect"), Freshness.Every(times, start));
            // annotated readings, shuffled, give their newest the stale age of that cadence
            new Random(7).Shuffle(times);
            var readings = Freshness.WithStale(times.Select(t => new GraphReading(t, 120)), delay: 65, start: start);
            Assert.Equal(Freshness.StaleAfter(c.Number("expect"), delay: 65), readings[^1].Stale);
        });
        Each(stale.Array("after"), c =>
            Assert.Equal(c.Number("expect"), Freshness.StaleAfter(c.Number("every"), c.Number("delay")!.Value)));
        var steps = stale.Child("steps");
        var latest = new GraphReading(0, 120, Stale: steps.Number("stale_s"));
        Steps(steps, f => Freshness.NextChangeAt(latest, now: f));
    }

    /// <summary>The reading's time: the clock time, the day with it from 12 h (or another day), the date after 6 days.
    /// </summary>
    [Fact]
    public void TimeKinds()
    {
        var times = root.Child("times");
        Each(times.Array("cases"), c =>
        {
            var at = c.Number("now") ?? times.Number("now")!.Value;
            var kind = Freshness.TimeKindOf(at - c.Number("age")!.Value, at, TimeZoneInfo.Utc);
            Assert.Equal(c.String("expect"), kind.RawValue);
        });
    }

    [Fact]
    public void Look() => Each("freshness/freshness.json", c =>
    {
        var e = c.Expect;
        var l = Freshness.Look(
            (int?)c.Number("sgv"), Now - c.Number("age"), c.Number("rate"), Now, ended: c.Bool("ended") ?? false,
            pastEnd: c.Bool("past_end") ?? false, stale: c.Number("stale_s") ?? Freshness.StaleS);
        Assert.Equal(e.String("state"), l.State.RawValue);
        Assert.Equal(e.String("text"), l.Text);
        Assert.Equal(e.Bool("strike") ?? false, l.Strike);
        Assert.Equal(e.String("trend"), l.Trend?.RawValue);
        Assert.Equal(e.Bool("time") ?? false, l.Fresh.ShowTime);
        Assert.Equal(e.Bool("graph") ?? false, l.Fresh.ShowGraph);
        Assert.Equal(e.Bool("ended") ?? false, l.Ended);
        Assert.Equal(e.Bool("past_end") ?? false, l.PastEnd);
    });
}

public class ClockFixtureTests
{
    /// <summary>U+00A0 and U+202F (the day period's spaces) compare as plain spaces.</summary>
    static string Plain(string s) => s.Replace('\u00A0', ' ').Replace('\u202F', ' ');

    [Fact]
    public void TimeAndHourLabel() => Each("clock", c =>
    {
        var locale = CultureInfo.GetCultureInfo(c.String("locale")!);
        var minute = (int)c.Number("minute")!.Value;
        var hour24 = c.Bool("hour24") ?? true;
        Assert.Equal(c.Expect.String("time"), Plain(Clock.MinuteOfDay(minute, hour24, locale)));
        Assert.Equal(c.Expect.String("axis"), Plain(Clock.HourLabel(minute / 60, hour24, locale)));
    });
}

public class SensorLifeFixtureTests
{
    [Fact]
    public void BadgeWarmupAndRing() => Each("sensor", c =>
    {
        var start = Now + (c.Number("start") ?? 0);
        var info = new SensorInfo(
            start, Now + (c.Number("end") ?? 0), Now + c.Number("warmup") ?? start + 3600,
            SensorRenews.Of(c.String("renew")), EndedAt: Now + c.Number("said"));
        var e = c.Expect;
        var latest = Now + c.Number("latest");
        var look = SensorBadge.LookOf(info, Now, latest, CardWords.En)!;
        Assert.Equal(e.String("label"), look.Label);
        Assert.Equal(e.Bool("ended"), look.Ended);
        Assert.Equal(e.Bool("pastEnd") ?? false, look.PastEnd);
        Assert.Equal(e.Number("life")!.Value, look.Life, 0.001);
        Assert.Equal(e.String("warmup"), look.Warmup);
        var ring = SensorBadge.Ring(look, info, Now, (int)(c.Number("countdownHours") ?? 8));
        if (e.Number("ring") is { } want) Assert.Equal(want, ring!.Value, 0.001); else Assert.Null(ring);
        // the sensor's pill as the value's place draws it, for a reading at `latest`
        var face = Freshness.Look(
            latest is null ? null : 120, latest, rate: 0, Now, ended: look.Ended, pastEnd: look.PastEnd,
            warmup: look.Warmup) with
        { Renew = look.Renew };
        var pill = StatusBadge.Sensor(face, CardWords.En);
        var wp = e.Child("pill");
        Assert.Equal((wp.String("kind"), wp.String("text"), wp.String("short")), (pill?.Kind, pill?.Text, pill?.Short));
    });
}

public class MarkFixtureTests
{
    [Fact]
    public void RingMarkAndCrown() => Each("mark", c =>
    {
        var t = c.Child("tir");
        double Share(string key) => t.Number(key) ?? 0;
        var tir = new TimeInRange(
            Share("veryLow"), Share("low"), Share("tight"), Share("target"), Share("high"), Share("veryHigh"),
            Share("coverage"));
        var range = c.String("range") == "tight" ? TirRange.Tight : TirRange.InRange;
        var e = c.Expect;
        Assert.Equal(e.String("mark"), TirMark.Of(tir, range).Raw());
        Assert.Equal(e.String("text"), TirRing.Text(tir, new RingSpec(86_400, range)));
        var (below, inside, above) = GlucoseGraph.Pct3(tir.Below, tir.InRange, tir.Above);
        Assert.Equal(e.Array("column").Select(x => x.Element.GetInt32()), [below, inside, above]);
        Assert.Equal(e.Bool("crown") ?? false, TirMark.Column(tir));
        Assert.Equal(e.String("flower"), Bloom.Of(tir, range)?.RawValue ?? "none");
    });
}

public class ShareFixtureTests
{
    [Fact]
    public void Shares() => Each("share", c =>
    {
        var locale = CultureInfo.GetCultureInfo(c.String("locale") ?? "en-US");
        var x = c.Number("x")!.Value;
        var goal = c.String("goal");
        Assert.Equal(
            c.String("expect"),
            goal == "coverage" ? ShareText.Coverage(x, locale) : ShareText.Of(x, Goal.FromRawValue(goal), locale));
    });
}

/// <summary>contracts/graph/report/report.json: the report's periods, its 5-minute step and what a period counts
/// (Android <c>GraphFixtureTest.report</c>).</summary>
public class ReportFixtureTests
{
    /// <summary>Runs of <c>[from, to, every, mg/dL]</c>, seconds from now.</summary>
    internal static List<GraphReading> Runs(Json c)
    {
        var readings = new List<GraphReading>();
        foreach (var run in c.Array("readings"))
        {
            var r = run.Element.EnumerateArray().Select(x => x.GetDouble()).ToArray();
            for (var t = r[0]; t < r[1]; t += r[2]) readings.Add(new GraphReading(Now + t, r[3]));
        }
        return readings;
    }

    [Fact]
    public void PeriodsAndStep()
    {
        var file = GraphFixtures.Object("report/report.json");
        Assert.Equal(
            SettingsSpec.Options["reportPeriod"].Select(p => int.Parse(p, CultureInfo.InvariantCulture)),
            GlucoseReport.Periods);
        Assert.Equal(file.Number("opens"), GlucoseReport.DefaultDays);
        Assert.Equal(file.Number("stepS"), GlucoseReport.Step);
        Assert.Equal(file.Number("minCoverage"), Goal.MinCoverage);
        Assert.Equal(
            file.Array("notes").Select(n => (n.String("note"), n.Number("from"))),
            CoverageNote.AllCases.Select(n => ((string?)n.RawValue, (double?)n.From())));
    }

    [Fact]
    public void Period() => Each("report", c =>
    {
        var days = (int)c.Number("days")!.Value;
        Assert.Contains(days, GlucoseReport.Periods);
        var report = GlucoseReport.Of(Runs(c), days, Now + (c.Number("now") ?? 0), new GraphConfig(), GlucoseUnit.Mgdl);
        var e = c.Expect;
        Assert.Equal(e.Bool("empty"), report.Empty);
        if (report.Empty) return;
        var point = CardWords.Current.Locale.NumberFormat.NumberDecimalSeparator;
        Assert.Equal(e.String("coverage")?.Replace(".", point), report.Coverage);
        Assert.Equal(e.Bool("lowCoverage"), report.LowCoverage);
        Assert.Equal(e.String("note"), report.Note.RawValue);
        // under a quarter the goals get no verdict
        Assert.Equal(report.Note == CoverageNote.Strong, report.Rows.All(r => r.Met is null));
        Assert.Equal(
            e.String("inRange")?.Replace(".", point),
            report.Rows.First(r => r.Kind == GlucoseReport.RowKind.Target).Share);
        Assert.Equal($"{(int)e.Number("mean")!.Value} mg/dL", report.Average.Value);
    });
}
