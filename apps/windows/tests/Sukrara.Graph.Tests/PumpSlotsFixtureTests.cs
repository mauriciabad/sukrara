// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>What a card shows beside the glucose against contracts/graph/pump/slots.json (every app runs the same
/// file), through the renderer's own decision (<c>GlucoseCard.Arranged</c>) and order on the card
/// (<c>Slots.Centers</c>): which metrics and temporary ones, left to right, each status a ring or a square with its
/// words, what is dimmed, and the shape's outside ring only where no slot shows the bolus.</summary>
public class PumpSlotsFixtureTests
{
    static readonly Json Root = Contracts.Object("graph/pump/slots.json");
    static readonly long Now = (long)Root.Number("now")!.Value;
    /// <summary>"Now" of status.json and the made-up cards.</summary>
    const long CardNow = 1_800_000_000;
    const double Day = 86_400;

    static Json[] Cases => [.. Root.Array("cases")];

    /// <summary>Every mix of where active insulin is, the statuses, a treatment, the sides and the places.</summary>
    static Json[] Grid => [.. Root.Array("grid")];

    static GraphMark Mark(Json t) => new(Now - t.Number("age")!.Value, t.String("k")!, t.Number("a")!.Value);

    static LastTreatment.Info? Last(Json c)
    {
        if (c["last"] is null) return null;
        var o = c.Child("last");
        var carbs = o.Child("carbs");
        return new LastTreatment.Info(
            Mark(o), Now + o.Number("until"),
            o["carbs"] is null ? null : new LastTreatment.Companion(Mark(carbs), Now + carbs.Number("until")));
    }

    static readonly (string Name, RingSpec Spec)[] Named =
    [
        ("iob", RingSpec.Insulin), ("7d", new RingSpec(7 * Day, Faded: false)), ("30d", new RingSpec(30 * Day)),
        ("1d", new RingSpec(Day)), ("gmi", new RingSpec(14 * Day, Kind: SlotKind.Gmi)),
    ];

    static RingSpec Spec(string? name) => Named.First(n => n.Name == name).Spec;
    static IEnumerable<string?> Strings(Json j, string key) => j.Array(key).Select(x => x.Element.GetString());

    static GlucoseMetrics Metrics(bool covered) => new(
        new TimeInRange(Tight: 0.5, Target: 0.3, High: 0.2, Coverage: covered ? 1 : 0.1), Mean: 140, Sd: 40,
        Readings: 100);

    /// <summary>The card's answer for <paramref name="c"/> where <paramref name="n"/> fit, left to right.</summary>
    static string[] Got(Json c, PumpCard? pump, LastTreatment.Info? last, int n, bool? pill, CardWords w)
    {
        var noData = Strings(c, "noData").Select(x => Spec(x).Window).ToHashSet();
        var look = new PumpLook { Scale = new PumpScale(Auto: false, TipTimes: 0, TipExtra: 1.2) };
        if (c["status"] != null)
            look = look with { Statuses = PumpLook.StatusesOf(string.Join(",", Strings(c, "status"))) };
        var config = new GraphConfig
        {
            Slots = c["metrics"] is null ? null : [.. Strings(c, "metrics").Select(Spec)],
            MainLeft = c.String("side") == "left",
            TemporaryBefore = c.String("temporary") == "before",
            Pump = look,
        };
        var names = c.Child("names");
        var st = config.CardStyle(null) with
        {
            PumpModeNames = names.Keys.ToValueMap(k => OverrideKind.FromRawValue(k)!.Value, k => names.String(k)!),
            MaxSlots = (int)(c.Number("count") ?? 3),
            Words = w,
            Unit = c.String("unit") == "mmol" ? GlucoseUnit.Mmol : GlucoseUnit.Mgdl,
            Pump = pump,
        };
        var items = GlucoseCard.Arranged(
            st, Now, last, Math.Min(n, st.MaxSlots), pill ?? StatusBadge.Pump(pump, Now, w) != null,
            GraphPalette.Of(false), (spec, _) => Metrics(!noData.Contains(spec.Window))).Items;
        var cx = Slots.Centers(items, right: 1000, size: 60, gap: 8, mainLeft: st.MainLeft);
        return
        [
            .. items.Zip(cx).OrderBy(x => x.Second).Select(x => x.First switch
            {
                SlotItem.Pump shape => shape.Face.Ring != null ? "shape ring" : "shape",
                SlotItem.State state => state.Slot.Describe,
                SlotItem.Last treatment => $"treatment {treatment.Info.Tr.K}",
                SlotItem.Metric m =>
                    Named.First(s => s.Spec.Window == m.Spec.Window).Name + (m.Emphasis < 1 ? " dimmed" : ""),
                _ => "?",
            }),
        ];
    }

    static string Joined(IEnumerable<string?> items) => string.Join(" | ", items);

    [Fact]
    public void EveryCaseIsHere()
    {
        Assert.True(Cases.Length >= 50);
        Assert.Equal(96, Grid.Length);
    }

    [Fact]
    public void Shown() => Assert.Multiple([.. Cases.Select(c => (Action)(() =>
    {
        var w = c.String("lang") == "es" ? CardWords.Es : CardWords.En;
        var pump = c["pump"] is null ? null : PumpFixture.Card(c.Child("pump"), Now);
        foreach (var n in c.Expect.Keys)
            Assert.Equal(
                $"{c.Name} [{n}] {Joined(Strings(c.Expect, n))}",
                $"{c.Name} [{n}] {Joined(Got(c, pump, Last(c), int.Parse(n), c.Bool("pill"), w))}");
    }))]);

    [Fact]
    public void EveryMix()
    {
        var states = Root.Array("gridStates").ToArray();
        var carbs = new LastTreatment.Info(new GraphMark(Now - 900, "carbs", 20), Now + 1800);
        Assert.Multiple([.. Grid.Select(c => (Action)(() =>
        {
            var shown = (int)c.Number("states")!.Value;
            using var doc = JsonDocument.Parse(
                $$"""{"states": [{{string.Join(",", states.Take(shown).Select(s => s.Element.GetRawText()))}}]}""");
            var pump = PumpFixture.Card(new Json(doc.RootElement), Now);
            foreach (var n in c.Expect.Keys)
            {
                var got = Got(c, pump, c.Bool("carbs") == true ? carbs : null, int.Parse(n), false, CardWords.En)
                    .Select(x => x.Contains(" square ") ? x[..x.IndexOf(' ')] : x);
                Assert.Equal(
                    $"{c.Element} [{n}] {Joined(Strings(c.Expect, n))}", $"{c.Element} [{n}] {Joined(got)}");
            }
        }))]);
    }

    /// <summary>status.json's pump cases: the card's one pill, the alert's or the pump's action pill
    /// (<c>StatusBadge.Card</c>; the alert status itself is the engine's).</summary>
    [Fact]
    public void Pills()
    {
        var cases = Contracts.Cases("graph/status.json").Where(c => c["pump"] != null).ToArray();
        Assert.True(cases.Length >= 10);
        Assert.Multiple([.. cases.Select(c => (Action)(() => Pill(c)))]);
    }

    static void Pill(Json c)
    {
        var e = c.Expect;
        var parts = (e.String("status") ?? "none").Split(':');
        var side = parts.Length > 1 && parts[1].Contains("low") ? AlertStatus.Side.Low : AlertStatus.Side.High;
        var until = CardNow + e.Number("until") ?? AlertStatus.Never;
        AlertStatus status = parts[0] switch
        {
            "needed" => new AlertStatus.Needed(side),
            "paused" => new AlertStatus.Paused(side, until),
            "taken" => new AlertStatus.Taken(
                side,
                c.Array("treatments").Where(t => t.String("id") == parts[2]).Select(t => new GraphMark(
                    CardNow + t.Number("t")!.Value, t.String("k")!, t.Number("a")!.Value, Id: parts[2])).First(),
                until),
            "muted" => new AlertStatus.Muted(until),
            _ => AlertStatus.None,
        };
        var p = PumpFixture.Card(c.Child("pump"), CardNow);
        var pill = e.Child("pill");
        var want = e["pill"] is null ? null
            : new StatusBadge.Look(
                pill.String("kind")!, pill.String("text")!, pill.String("short")!, pill.Bool("tonal")!.Value);
        Assert.Equal((c.Name, want), (c.Name, StatusBadge.Card(status, p, CardNow, CardWords.En)));
        // what the panel's button goes by: the alert's status only while its own pill is the drawn one
        var alerts = want is { } look && !look.Kind.StartsWith("pump-", StringComparison.Ordinal);
        using var picture = Panel(status, c.Child("reading").Number("sgv") ?? 120, p);
        Assert.True(picture.Pill != null == (want != null), $"{c.Name}: a pill drawn has its place");
        Assert.Equal((c.Name, alerts ? status : AlertStatus.None), (c.Name, picture.PillStatus));
    }

    static GlucoseCard.Picture Panel(
        AlertStatus status, double sgv, PumpCard? pump = null, SensorInfo? sensor = null) =>
        GlucoseCard.PictureOf(
            CardSurface.MenubarCard, new Size(340, 196), new GraphConfig(),
            new CardData
            {
                Readings = [.. Enumerable.Range(0, 12).Select(i => new GraphReading(CardNow - 3600 + i * 300, sgv, 0))],
                Sensor = sensor,
                Alerts = new CardAlerts(status),
                Now = CardNow,
                Pump = pump,
            },
            GlucoseUnit.Mgdl, dark: false, scale: 1, words: CardWords.En);

    /// <summary>The panel's button sits on <i>Eat carbs</i> / <i>Take insulin</i> without a pump too, and never does
    /// the alert's action over the ended sensor's pill.</summary>
    [Fact]
    public void ThePanelsPillHasItsPlaceAndItsAlert()
    {
        foreach (var side in new[] { AlertStatus.Side.Low, AlertStatus.Side.High })
        {
            var needed = new AlertStatus.Needed(side);
            using var p = Panel(needed, side == AlertStatus.Side.Low ? 60 : 240);
            Assert.NotNull(p.Pill);
            Assert.Equal(needed, p.PillStatus);
        }
        var ended = new SensorInfo(CardNow - 15 * Day, CardNow - 600, CardNow - 15 * Day + 3600);
        var unsaid = new PumpCard { T = CardNow - 60, Iob = 1.2, Rate = 0.8 };
        using var replace = Panel(new AlertStatus.Needed(AlertStatus.Side.High), 240, unsaid, ended);
        Assert.NotNull(replace.Pill);
        Assert.Equal(AlertStatus.None, replace.PillStatus);
        using var calm = Panel(AlertStatus.None, 120);
        Assert.Null(calm.Pill);
        Assert.Equal(AlertStatus.None, calm.PillStatus);
    }

    /// <summary>Where the slots fit (docs/50 "Slots and their priority"): the 332×138 widget shows three (the shape,
    /// slot 2, slot 3), the panel's card two; a pill under the value takes slot 3's room.</summary>
    [Fact]
    public void SlotCounts()
    {
        var readings = Enumerable.Range(0, 8 * 288).Select(i => CardNow - 8 * Day + i * 300)
            .Select(t => new GraphReading(t, 120 + 25 * Math.Sin(t / 9000), 0.2)).ToValueList();
        string? Count(PumpCard p, CardSurface s, Size size)
        {
            using var bmp = new SKBitmap((int)size.Width, (int)size.Height);
            using var sk = new SKCanvas(bmp);
            return GlucoseCard.Draw(
                new Canvas(sk), size, readings, [], CardNow,
                s.Style(new GraphConfig(), null, null, pump: p, words: CardWords.En), GraphPalette.Of(false), s,
                CardPart.All).First("slots")?.Info;
        }
        var two = new PumpCard
        {
            T = CardNow - 60,
            Iob = 2.4,
            Rate = 0.8,
            Usual = 0.6,
            States =
            [
                new(OverrideKind.Less, CardNow - 5400, CardNow + 4500, "Activity", 150),
                new(OverrideKind.Limited, CardNow - 2100),
            ],
        };
        Size widget = new(332, 138), panel = new(340, 196);
        Assert.Equal("3", Count(two, CardSurface.WidgetCombined, widget));
        Assert.Equal("2", Count(two, CardSurface.MenubarCard, panel));
        var stopped = two with
        {
            Flow = PumpFlow.Stopped,
            States = [new(OverrideKind.Stopped, CardNow - 900), .. two.States],
        };
        Assert.Equal("2", Count(stopped, CardSurface.WidgetCombined, widget));
    }
}
