// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>The floor line and the pump's band against contracts/graph/pump/floor.json (every app runs the same file):
/// the hub's data → segments, their layout on a plot, the band's room rule on every card surface, what a screen reader
/// says. </summary>
public class PumpFloorFixtureTests
{
    static readonly Json Root = Contracts.Object("graph/pump/floor.json");
    internal static readonly long Now = (long)Root.Number("now")!.Value;

    static long T(JsonElement a) => Now + a.GetInt64();
    static long? Tn(Json j, string key) => Now + (long?)j.Number(key);

    static IEnumerable<JsonElement> Rows(Json j, string key) => j.Array(key).Select(x => x.Element);

    static ValueList<FloorSegment> Segs(Json j, string key) =>
    [
        .. Rows(j, key).Select(x => new FloorSegment(
            FloorKinds.Of(x[0].GetString())!.Value, T(x[1]), T(x[2]), x[3].GetBoolean(),
            x.GetArrayLength() > 4 && x[4].ValueKind == JsonValueKind.Number ? x[4].GetInt32() : null)),
    ];

    static ValueList<ExtendedSpan> Spans(Json j, string key) =>
        [.. Rows(j, key).Select(x => new ExtendedSpan(T(x[0]), T(x[1]), x[2].GetBoolean()))];

    /// <summary>A case's hub data (bands.json "states" reads the same).</summary>
    internal static
        (PumpStatus, ValueList<AutoSlot>, ValueList<DeliveryInterval>, ValueList<PumpMode>, ValueList<IobPoint>)
        Hub(Json c)
    {
        var st = c.Child("status");
        var t = Now + (long)(st.Number("t") ?? 0);
        PumpAutomation? auto = st["automation"] is null ? null
            : new PumpAutomation(
                Automation.FromRawValue(st.Child("automation").String("state"))!.Value, t,
                Since: Tn(st.Child("automation"), "since"));
        PumpBolus? bolus = null;
        if (st["bolus"] != null)
        {
            var b = st.Child("bolus");
            bolus = new PumpBolus(
                BolusPhase.FromRawValue(b.String("phase"))!.Value, ExtMinutes: (int?)b.Number("extMinutes"),
                End: Tn(b, "end"), Ended: BolusEnd.FromRawValue(b.String("ended")),
                T: Now + (long)(b.Number("t") ?? 0));
        }
        var slots = new List<AutoSlot>();
        var iob = new List<IobPoint>();
        if (c["pattern"] != null)
        {
            var from = Now + (long)c.Child("pattern").Number("from")!.Value;
            foreach (var (i, ch) in c.Child("pattern").String("slots")!.Index())
            {
                var s = from + 300 * i;
                if (ch == 'x') slots.Add(new AutoSlot(s, Basal: 0.05, Count: 1));
                if (ch != ' ') iob.Add(new IobPoint(s, 1));
            }
        }
        return (
            new PumpStatus(t, Automation: auto, Bolus: bolus), [.. slots],
            [
                .. c.Array("intervals").Select(o => new DeliveryInterval(
                    DeliveryKind.FromRawValue(o.String("kind"))!.Value, Tn(o, "start")!.Value, Tn(o, "end"),
                    Tn(o, "expectedEnd"), o.Number("rate"), o.Number("percent"),
                    Why: SuspendWhy.FromRawValue(o.String("why")))),
            ],
            [
                .. c.Array("modes").Select((o, i) => new PumpMode(
                    $"m{i}", ModeKind.FromRawValue(o.String("kind"))!.Value, Percent: o.Number("percent"),
                    Start: Tn(o, "start")!.Value, ExpectedEnd: Tn(o, "expectedEnd"), End: Tn(o, "end"))),
            ],
            [.. iob]);
    }

    [Fact]
    public void Segments()
    {
        var cases = Root.Array("segments").ToArray();
        Assert.True(cases.Length >= 20);
        Assert.Multiple([.. cases.Select(c => (Action)(() =>
        {
            var (status, slots, intervals, modes, iob) = Hub(c);
            Assert.Equal(
                (c.Name, Segs(c.Expect, "segments"), Spans(c.Expect, "extended")),
                (c.Name, PumpFloor.Segments(status, slots, intervals, modes, iob, Now),
                    PumpFloor.Extended(status.Bolus, Now)));
        }))]);
    }

    [Fact]
    public void Layout()
    {
        foreach (var c in Root.Array("layout"))
        {
            JsonElement w = c["window"]!.Value, p = c["plot"]!.Value;
            long from = T(w[0]), end = T(w[1]);
            double left = p[0].GetDouble(), right = p[1].GetDouble();
            void Near(double got, JsonElement want, string what) =>
                Assert.True(Math.Abs(got - want.GetDouble()) < 0.01, $"{c.Name} {what}: {got}");
            var drawn = PumpFloor.Layout(Segs(c, "segments"), from, end, left, right, 1);
            var want = Rows(c.Expect, "drawn").ToArray();
            Assert.Equal((c.Name, want.Length), (c.Name, drawn.Count));
            foreach (var (d, e) in drawn.Zip(want))
            {
                Assert.Equal((c.Name, e[0].GetString()), (c.Name, d.Kind.Raw()));
                Near(d.A, e[1], "a");
                Near(d.B, e[2], "b");
                Assert.Equal((c.Name, e[3].ValueKind == JsonValueKind.Number), (c.Name, d.IconX != null));
                if (d.IconX is { } x) Near(x, e[3], "icon");
            }
            var stretches = PumpFloor.Stretches(Spans(c, "extended"), from, end, left, right, 1);
            var ws = Rows(c.Expect, "stretches").ToArray();
            Assert.Equal((c.Name, ws.Length), (c.Name, stretches.Count));
            foreach (var (s, e) in stretches.Zip(ws))
            {
                Near(s.A, e[0], "stretch a");
                Near(s.B, e[1], "stretch b");
                Assert.Equal((c.Name, e[2].GetBoolean()), (c.Name, s.Running));
            }
        }
    }

    [Fact]
    public void Band()
    {
        foreach (var c in Root.Array("band"))
        {
            var under = new PumpArea.Strip(c.Bool("area") ?? true, c.Bool("line") ?? true);
            var t = GlucoseGraph.TextScale(c.Number("fontScale")!.Value);
            Assert.Equal((c.Name, c.Bool("fits")), (c.Name, PumpArea.Fits(c.Number("h")!.Value, 1, t, under)));
        }
    }

    [Fact]
    public void Spoken()
    {
        // basal at 0 is said once it is on her line
        ValueSet<FloorKind> every = [.. PumpLook.LineDefaults, FloorKind.Holding];
        foreach (var (lang, w) in new[] { ("en", CardWords.En), ("es", CardWords.Es) })
            foreach (var c in Root.Array("spoken"))
            {
                var card = new PumpCard
                {
                    T = Now - (long)(c.Number("age") ?? 0),
                    Iob = c.Number("iobNow"),
                    Stale = 360,
                    Chart = new PumpChart
                    {
                        Iob = [.. Rows(c, "iob").Select(x => new IobPoint(T(x[0]), x[1].GetDouble()))],
                        Floor = Segs(c, "floor"),
                        Extended = Spans(c, "extended"),
                    },
                };
                Assert.Equal((c.Name, c.Expect.String(lang)), (c.Name, PumpArea.Spoken(card, Now, w, line: every)));
            }
    }

    /// <summary>The band on every registered card surface size: drawn where the chart's area leaves the plot 56 dp
    /// beside it (<see cref="PumpArea.Fits"/>), else it gives way, and never a plot under 56 dp; the answers are
    /// floor.json <c>surfaces.mac</c>: the sizes are Windows' too.</summary>
    [Fact]
    public void BandFollowsTheRoomRuleOnEverySurface()
    {
        var entries = Contracts.Object("graph/surfaces/surfaces.json").Child("windows").Array("surfaces").ToArray();
        var readings = Enumerable.Range(0, 144)
            .Select(i => new GraphReading(Now - (143 - i) * 300.0, 120 + 40 * Math.Sin(i / 12.0), 0.4)).ToValueList();
        var pump = new PumpCard
        {
            T = Now,
            Iob = 2.4,
            Rate = 0.5,
            Chart = new PumpChart
            {
                Iob = [.. Enumerable.Range(0, 145).Select(i => new IobPoint(Now - i * 300L, 1 + i % 7))],
                Floor = [new FloorSegment(FloorKind.Holding, Now - 3600, Now, true)],
            },
        };
        var got = new SortedDictionary<string, bool>(StringComparer.Ordinal);
        foreach (var s in CardSurface.AllCases.Where(s => s != CardSurface.Test && !s.Glyph()))
        {
            foreach (var e in entries.Where(e => e.String("id") == s.Raw()))
            {
                foreach (var wh in e.Array("sizes").Select(x => x.Element))
                {
                    var size = new Size(wh[0].GetDouble(), wh[1].GetDouble());
                    // a surface that draws its chart in a box of its own (the card guide) draws the chart part there
                    var parts = e.Array("parts").Select(p => p.Element.GetString()).ToArray();
                    using var bmp = new SKBitmap((int)size.Width, (int)size.Height);
                    using var sk = new SKCanvas(bmp);
                    var lay = GlucoseCard.Draw(
                        new Canvas(sk), size, readings, [], Now, s.Style(new GraphConfig(), null, null, pump: pump),
                        GraphPalette.Of(false), s,
                        parts.Contains("all") || !parts.Contains("graph") ? CardPart.All : CardPart.Graph);
                    if (lay.First("chart")?.Box is not { } chart || lay.First("chart.pump.band") is not { } band)
                        continue;
                    var name = $"{s.Raw()} {(int)size.Width}x{(int)size.Height}";
                    var drawn = band.Box != null;
                    got[name] = drawn;
                    Assert.True(drawn == PumpArea.Fits(chart.Height, 1, 1), $"{name}: band {drawn} against the rule");
                    if (drawn && lay.First("chart.plot")?.Box is { } plot)
                        Assert.True(plot.Height >= PumpArea.MinPlotDp - 0.01, $"{name}: plot {plot.Height}");
                }
            }
        }
        var windows = Root.Child("surfaces").Child("windows");
        Assert.Equal(
            string.Join("\n", windows.Keys.Order(StringComparer.Ordinal).Select(k => $"{k}: {windows.Bool(k)}")),
            string.Join("\n", got.Select(x => $"{x.Key}: {x.Value}")));
    }
}
