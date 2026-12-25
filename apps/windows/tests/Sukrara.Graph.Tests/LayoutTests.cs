// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Concurrent;
using System.Globalization;
using System.Text.Json;
using System.Text.RegularExpressions;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

// "One graph everywhere", tested (Android's twin: CardLayoutTest.kt; the Mac's: LayoutTests.swift): every registered
// Windows card surface (contracts/graph/surfaces/surfaces.json) is rendered through its style decision
// (`CardSurface.Style`) at each of its sizes with every scene and settings variant of layout/scenes.json. The card
// reports what it laid out (`CardLayout`); layout/rules.json says what each element may depend on (never the surface),
// and the shared rules' answers must match layout/expect.json, which Android generates from its own surfaces.
// Disagreements are never fixed by editing expect.json: they are a renderer bug on one side.

/// <summary>One surface × size × scene × settings render.</summary>
sealed record Render(
    CardSurface Surface, string Size, string Scene, string Settings, GlucoseUnit Unit,
    IReadOnlyList<CardLayout> Layouts, IReadOnlyList<GlucoseLook> Faces)
{
    public override string ToString() => $"{Surface.RawValue} {Size} ({Scene}/{Settings})";

    /// <summary>The chart's layout and box, when the render has one.</summary>
    public (CardLayout Layout, Rect Box)? Chart =>
        Layouts.Select(l => l.First("chart")?.Box is { } b ? (l, b) : ((CardLayout, Rect)?)null)
            .FirstOrDefault(c => c != null);
}

/// <summary>A scene of layout/scenes.json; <c>Pause</c>: LibreView's maintenance, <c>until</c> relative to now ({} = no
/// end known); <c>Pump</c>: a pump card's input (as pump/slots.json).</summary>
sealed record Scene(
    string Id, ValueList<GraphReading> Readings, ValueList<GraphMark> Marks, SensorInfo? Sensor, CardPause? Pause,
    PumpCard? Pump)
{
    const long Now = (long)GraphFixtures.Now;

    public static IReadOnlyList<Scene> All { get; } =
        [.. Contracts.Object("graph/layout/scenes.json").Array("scenes").Select(Of)];

    /// <summary>The scenes' readings: the same integer maths as CardLayoutTest.</summary>
    internal static Scene Of(Json o)
    {
        long N(string key) => (long)(o.Number(key) ?? 0);
        var rs = new List<GraphReading>();
        if (N("days") > 0)
        {
            long lo = N("lo"), hi = N("hi"), period = N("period"), half = period / 2;
            long first = Now - N("days") * 86400, last = Now - N("age");
            for (var t = first; t < last; t += 300)
            {
                var k = (t - first) % period;
                var tri = k <= half ? k : period - k;
                rs.Add(new GraphReading(t, lo + (hi - lo) * tri / half));
            }
            rs.Add(new GraphReading(last, o.Number("last")!.Value, o.Number("rate")));
        }
        return new Scene(
            o.String("id")!, [.. rs], [.. GraphFixtures.Marks(o)],
            o["sensor"] is null ? null : o.Child("sensor") is var s
                ? new SensorInfo(
                    Now + s.Number("start")!.Value, Now + s.Number("end")!.Value, Now + s.Number("warmupEnd")!.Value)
                : null,
            o["pause"] is null ? null : new CardPause(Now + o.Child("pause").Number("until")),
            o["pump"] is null ? null : PumpFixture.Card(o.Child("pump"), Now));
    }

    public CardAlerts Alerts => DefaultAlertRules.Alerts(Readings, Marks, Now);
}

/// <summary>A settings variant of layout/scenes.json (or widgets/poc.json).</summary>
sealed record Variant(string Id, GraphConfig Config, bool Hour24, GlucoseUnit Unit)
{
    public static IReadOnlyList<Variant> All { get; } =
    [
        .. Contracts.Object("graph/layout/scenes.json").Array("settings").Select(o => new Variant(
            o.String("id")!, ConfigOf(o), o.Bool("hour24") ?? true,
            GlucoseUnit.FromRawValue(o.String("unit")) ?? GlucoseUnit.Mgdl)),
    ];

    public static GraphConfig ConfigOf(Json o)
    {
        var c = new GraphConfig();
        return c with
        {
            SensorTime = o.Bool("sensorTime") ?? c.SensorTime,
            Side = o.Bool("side") ?? c.Side,
            Slots = o.String("slots") is { } slots ? GraphConfig.ParseSlots(slots) : c.Slots,
            MetricsShown = o.String("metrics") is { } n ? int.Parse(n) : c.MetricsShown,
            MetricsSmaller = o.String("metricsFit") == "smaller",
            MainLeft = o.String("metricsSide") == "left",
            TemporaryBefore = o.String("temporary") == "before",
            Lines = PumpFixture.Numbers(o["lines"]) is { } lines ? [.. lines.Select(v => (int)v)] : c.Lines,
            GridHours = (int?)o.Number("gridHours") ?? c.GridHours,
            Bands = c.Bands with { High = (int?)o.Number("high") ?? c.Bands.High },
            Arrows = o.String("arrows") is { } arrows ? ArrowStyle.FromStored(arrows) : c.Arrows,
            Marks = GraphFixtures.MarksShown(o),
        };
    }
}

/// <summary>The alert decision the layout scenes are drawn with: the alert engine's default rules
/// (contracts/alerts/SPEC.md §3: very low at or below 55, low below 70, high 180, very high 250, extremely high 300;
/// carbs quiet lows 15 min, rapid insulin quiets every high 60 min), as Android does for these fixtures.</summary>
static class DefaultAlertRules
{
    static double? MuteEnd(GraphMark m) => m.K switch
    {
        "rapid" => m.T + 60 * 60,
        "carbs" => m.T + 15 * 60,
        _ => null,
    };

    public static CardAlerts Alerts(IReadOnlyList<GraphReading> readings, IReadOnlyList<GraphMark> marks, double now)
    {
        var status = Status(readings.MaxBy(r => r.T), marks, now);
        return new CardAlerts(
            status, Last(marks, status, now),
            marks.Where(m => MuteEnd(m) != null).ToValueMap(m => m.Id, m => MuteEnd(m)!.Value));
    }

    static AlertStatus Status(GraphReading? r, IReadOnlyList<GraphMark> marks, double now)
    {
        if (r is null || now - r.T > 15 * 60) return AlertStatus.None;
        AlertStatus.Side? side = r.V < 70 ? AlertStatus.Side.Low : r.V >= 180 ? AlertStatus.Side.High : null;
        if (side is not { } s) return AlertStatus.None;
        var by = s == AlertStatus.Side.Low ? "carbs" : "rapid";
        var cover = marks.Where(m => m.K == by && m.T <= now && MuteEnd(m) > now).MaxBy(m => m.T);
        return cover != null ? new AlertStatus.Taken(s, cover, MuteEnd(cover)!.Value) : new AlertStatus.Needed(s);
    }

    static bool Kept(GraphMark m, double now) => m.K switch
    {
        "rapid" => now - m.T < 4 * 3600,
        "carbs" => now - m.T < Math.Min(Math.Max(m.A * 180, 30 * 60), 3 * 3600),
        _ => false,
    };

    static LastTreatment.Info? Last(IReadOnlyList<GraphMark> marks, AlertStatus status, double now)
    {
        var live = marks.Where(m => m.T <= now).ToList();
        var tr = live.Where(m => m.K == "rapid" && MuteEnd(m) > now).MaxBy(m => m.T)
            ?? (status as AlertStatus.Taken)?.Treatment
            ?? live.Where(m => Kept(m, now)).MaxBy(m => (Math.Floor(m.T / 60), m.K == "rapid" ? 1 : 0));
        if (tr is null) return null;
        var until = MuteEnd(tr);
        var carbs = tr.K == "rapid" && until > now
            ? live.Where(m => m.K == "carbs" && Kept(m, now)).MaxBy(m => m.T) : null;
        return new LastTreatment.Info(
            tr, until, carbs is null ? null : new LastTreatment.Companion(carbs, MuteEnd(carbs)));
    }
}

/// <summary>Every registered surface × size × scene × settings variant, drawn once per language and shared by the tests
/// of its rules (the matrix is heavy: it is drawn on every core).</summary>
sealed partial class LayoutMatrix
{
    /// <summary>What surfaces.json registers for Windows.</summary>
    public static readonly IReadOnlyList<Json> Entries =
        [.. Contracts.Object("graph/surfaces/surfaces.json").Child("windows").Array("surfaces")];

    static readonly Lazy<LayoutMatrix> en = new(() => new LayoutMatrix(CardWords.En));
    static readonly Lazy<LayoutMatrix> es = new(() => new LayoutMatrix(CardWords.Es));

    public static LayoutMatrix Of(CardWords words) => (words.Language == "es" ? es : en).Value;

    public IReadOnlyList<Render> Renders { get; }

    /// <summary>The times drawn in the other clock than their variant's.</summary>
    public IReadOnlyCollection<string> WrongClock { get; }

    static Size[] Sizes(CardSurface s) =>
        Entries.Where(e => e.String("id") == s.RawValue).SelectMany(e => e.Array("sizes"))
            .Select(a => PumpFixture.Numbers(a.Element)!).Select(a => new Size(a[0], a[1])).ToArray();

    LayoutMatrix(CardWords words)
    {
        var wrong = new ConcurrentBag<string>();
        var cells = (from v in Variant.All from s in Scene.All select (v, s)).ToArray();
        var drawn = new List<Render>[cells.Length];
        Parallel.For(0, cells.Length, i =>
        {
            var (v, sc) = cells[i];
            // this variant's clock and the words' numbers for this task only: tests running beside it keep the PC's
            CultureInfo.CurrentCulture = CultureInfo.CurrentUICulture =
                CultureInfo.GetCultureInfo(words.Language == "es" ? "es-ES" : "en-US");
            Clock.WithHour24(v.Hour24, () => drawn[i] = Draw(v, sc, words, wrong));
        });
        Renders = [.. drawn.SelectMany(r => r)];
        WrongClock = wrong;
    }

    static List<Render> Draw(Variant v, Scene sc, CardWords words, ConcurrentBag<string> wrong)
    {
        var made = new List<Render>();
        var alerts = sc.Alerts;
        var data = new CardData
        {
            Readings = sc.Readings,
            Marks = sc.Marks,
            Sensor = sc.Sensor,
            Alerts = alerts,
            Now = GraphFixtures.Now,
            Pause = sc.Pause,
        };
        foreach (var s in CardSurface.AllCases)
        {
            if (s == CardSurface.Test) continue;
            if (s.Glyph())
            {
                if (v.Id is not ("default" or "mmol") && !v.Id.StartsWith("clock", StringComparison.Ordinal)) continue;
                made.Add(new Render(
                    s, "-", sc.Id, v.Id, v.Unit, [],
                    sc.Readings.Count == 0 ? [] : [GlucoseCard.Face(data, v.Unit, s, words)]));
                continue;
            }
            foreach (var size in Sizes(s))
            {
                var st = s.Style(v.Config, null, sensor: sc.Sensor, pause: sc.Pause, pump: sc.Pump, words: words)
                    with
                { Unit = v.Unit };
                // a surface that puts its parts in boxes of its own (the card guide, Android's CardLayoutTest `guide`
                // shape): each part in its box, else the whole card at the size
                (CardPart, Size)[] parts = s != CardSurface.Guide ? [(CardPart.All, size)] :
                [
                    (CardPart.Value, Guide.ValueSize),
                    (CardPart.Slots, new Size(Guide.SlotsWidth(3), Guide.SlotsHeight)),
                    (CardPart.Graph, Guide.GraphSize),
                ];
                var lays = parts.Select(p => GraphFixtures.Lay(ctx => GlucoseCard.Draw(
                    ctx, p.Item2, sc.Readings, sc.Marks, GraphFixtures.Now, st, GraphPalette.Of(dark: false), s,
                    p.Item1, alerts: alerts))).ToList();
                var r = new Render(s, $"{(int)size.Width}x{(int)size.Height}", sc.Id, v.Id, v.Unit, lays, []);
                // one clock: every time drawn is in that variant's 24-hour setting
                foreach (var t in lays.SelectMany(l => l.All("time.text")))
                    if (Cycle(t.Info) is { } cycle && cycle != v.Hour24)
                        wrong.Add($"clock: {r} shows \"{t.Info}\", want {(v.Hour24 ? 24 : 12)}-hour time");
                made.Add(r);
            }
        }
        return made;
    }

    /// <summary>Is a drawn clock time 24-hour? null = no hour in it (a date).</summary>
    static bool? Cycle(string t) => DayPeriod().IsMatch(t) ? false : ClockTime().IsMatch(t) ? true : null;

    [GeneratedRegex(@"\b(am|pm|a\.\s?m\.|p\.\s?m\.)", RegexOptions.IgnoreCase)]
    private static partial Regex DayPeriod();

    [GeneratedRegex(@"\d{1,2}:\d{2}")]
    private static partial Regex ClockTime();
}

/// <summary>The rules over one language's matrix.</summary>
public abstract partial class LayoutRules
{
    /// <summary>The card's words, and whether Android's answers (expect.json, English) are compared.</summary>
    private protected abstract CardWords Words { get; }
    private protected virtual bool Android => false;

    static readonly Json rules = Contracts.Object("graph/layout/rules.json");
    IReadOnlyList<Render> Renders => LayoutMatrix.Of(Words).Renders;

    /// <summary>The first 40 failures.</summary>
    static void None(IReadOnlyCollection<string> failures) =>
        Assert.True(failures.Count == 0, $"{failures.Count} failure(s):\n{string.Join("\n", failures.Take(40))}");

    [Fact]
    public void EveryTimeIsInItsVariantsClock()
    {
        None([.. LayoutMatrix.Of(Words).WrongClock.Take(40)]);
        foreach (var v in new[] { "clock12", "clock24" })
            Assert.True(
                Renders.Any(r => r.Settings == v && r.Layouts.Any(l => l.First("time.text") != null)),
                $"clock: no render in {v} shows a time");
    }

    /// <summary>Each card surface draws exactly the parts it is registered with, its value among them (or says why
    /// not). </summary>
    [Fact]
    public void EverySurfaceDrawsTheRegisteredParts()
    {
        var failures = new List<string>();
        foreach (var s in CardSurface.AllCases)
        {
            if (s == CardSurface.Test || s.Glyph()) continue;
            var entry = LayoutMatrix.Entries.FirstOrDefault(e => e.String("id") == s.RawValue);
            var want = Strings(entry["parts"]).Order(StringComparer.Ordinal).ToList();
            var drawn = Renders.Where(r => r.Surface == s).SelectMany(r => r.Layouts).Select(l => l.Part.RawValue)
                .Distinct().Order(StringComparer.Ordinal).ToList();
            if (!drawn.SequenceEqual(want))
                failures.Add(
                    $"{s.RawValue}: draws the parts {string.Join(",", drawn)}, registered {string.Join(",", want)}");
            if (entry["no_value"] is null && !want.Any(p => p is "all" or "header" or "value"))
                failures.Add($"{s.RawValue}: doesn't draw its value: do, or set \"no_value\" with the reason");
        }
        None(failures);
    }

    static IEnumerable<string> Strings(JsonElement? a) =>
        a is { ValueKind: JsonValueKind.Array } v ? v.EnumerateArray().Select(x => x.GetString()!) : [];

    // MARK: rules (layout/rules.json) and Android's answers (expect.json)

    [GeneratedRegex(@"\s*\[[^]]*]|\s*\(no room\)")]
    private static partial Regex Notes();

    static string Strip(string s) => Notes().Replace(s, "").Trim();

    static IEnumerable<(string Name, string Info)> FaceElements(GlucoseLook f) => f.State switch
    {
        LookState.Value =>
        [
            ("value.number", f.Text + (f.Strike ? " struck" : "")),
            ("value.trend",
                f is { Trend: TrendMark.Arrow, Band: { } b } ? TrendAngle.LayoutInfo(b, ArrowStyle.Turning) : "ring"),
        ],
        LookState.WarmingUp => [("value.warmup", f.Warmup ?? "")],
        LookState.Ended => [("value.ended", "")],
        _ => [("value.none", f.State.LayoutName())],
    };

    static string RingsSignature(CardStyle st) =>
        string.Join(
            ",", st.Rings.Select(r => $"{r.Kind.RawValue}:{(int)r.Window}:{r.Range.RawValue}:{(r.Marks ? 1 : 0)}"))
        + $"|{(st.ByPump ? "by pump" : "own")}|{(st.Last ? "last" : "-")}";

    static Dictionary<string, string> Facts(Render r)
    {
        static string B(bool? x) => x is { } v ? v ? "true" : "false" : "-";
        static string Wh(Rect b, double d) => $"{Num.Int(b.Width / d)}x{Num.Int(b.Height / d)}";
        var st = r.Layouts.FirstOrDefault()?.Style;
        var chart = r.Chart;
        var slots = r.Layouts.FirstOrDefault(l => l.First("slots") != null);
        // a low, narrow card whose chart gave way to words (rules.json `lowCard`) is a card without one
        var graph = r.Layouts.Any(l => l.First("chart.gone") != null) ? null : st?.Graph;
        return new Dictionary<string, string>
        {
            ["scene"] = r.Scene,
            ["settings"] = r.Settings,
            ["unit"] = r.Unit.RawValue,
            ["face"] = B(st is null ? r.Faces.Count > 0
                : st.Value || st.Graph != null && chart is null && r.Layouts.Any(l => l.Part == CardPart.All)),
            // a glyph surface draws the face's mark in the person's style; the matrix renders them in the default
            ["arrows"] = (st?.Arrows ?? ArrowStyle.Turning).RawValue,
            ["value"] = st is null ? "glyph" : B(st.Value),
            ["graph"] = B(graph != null),
            ["labels"] = B(graph?.AxisLabels),
            ["side"] = B(graph?.Side),
            ["hours"] = graph is { } g ? $"{(int)(g.Window / 3600)}" : "-",
            ["sensorTime"] = B(st?.SensorTime),
            ["badge"] = B(st?.Badge),
            // what the pills sit on (a surface that paints the card itself) and whether its title says the range;
            // Android writes the ground as Integer.toHexString(argb)
            ["ground"] = st?.Ground is { } c ? "ff" + c.HexText[1..].ToLowerInvariant() : "-",
            ["rangeSaid"] = B(st?.RangeSaid),
            ["rings"] = st is null ? "-" : RingsSignature(st),
            ["chart"] = chart is { } a ? Wh(a.Box, a.Layout.D) : "-",
            ["pctWide"] = chart is { } w ? w.Box.Width / w.Layout.D >= GlucoseGraph.PctMinWidth ? "1" : "0" : "-",
            ["lane2"] = B(r.Layouts.Any(l => l.First("chart.lane2") != null)),
            ["sensorShown"] = B(SensorShown(r)),
            ["part"] = slots?.Part.RawValue ?? "-",
            ["box"] = slots?.First("slots.box")?.Box is { } box ? Wh(box, slots.D) : "-",
        };
    }

    static bool SensorShown(Render r) =>
        r.Layouts.Any(l => l.All("chart.sensor").Any(e => !e.Info.Contains("(no room)", StringComparison.Ordinal)));

    static List<string> Descriptor(Render r, Json rule)
    {
        var names = Strings(rule["elements"]).ToHashSet();
        var els = r.Layouts.SelectMany(l => l.Elements.Where(e => names.Contains(e.Name)).Select(e => (L: l, E: e)));
        if (rule.String("mode") == "subset")
            return [.. els.OrderBy(x => x.E.Box?.MinX ?? 0).Select(x => Strip(x.E.Info))];
        var chart = rule.Bool("box") == true ? r.Chart?.Box : null;
        var says = els.Select(x =>
        {
            var s = $"{x.E.Name} {Strip(x.E.Info)}".Trim();
            if (x.E.Box is not { } b || chart is not { } c) return s;
            string Dp(double v) => CardLayout.Dp(v, x.L.D);
            return s + $" @{Dp(b.MinX - c.MinX)},{Dp(c.MaxY - b.MinY)},{Dp(b.Width)}x{Dp(b.Height)}";
        }).Concat(r.Faces.SelectMany(FaceElements).Where(f => names.Contains(f.Name))
            .Select(f => $"{f.Name} {f.Info}".Trim()));
        return [.. says.Distinct().Order(StringComparer.Ordinal)];
    }

    static bool IsSubsequence(List<string> a, List<string> b)
    {
        var j = 0;
        foreach (var x in a)
        {
            j = b.IndexOf(x, j) + 1;
            if (j == 0) return false;
        }
        return true;
    }

    [Fact]
    public void EverySurfaceLaysOutLikeEveryOtherAndLikeAndroid()
    {
        Assert.True(Scene.All.Count > 0 && Variant.All.Count > 0 && LayoutMatrix.Entries.Count > 0, "no scenes");
        var expect = Android ? Contracts.Object("graph/layout/expect.json").Child("answers") : default;
        var facts = Renders.Where(r => r.Layouts.Count > 0 || r.Faces.Count > 0).Select(r => (R: r, F: Facts(r)))
            .ToList();
        var failures = new List<string>();
        var compared = 0;
        foreach (var rule in rules.Array("rules"))
        {
            var name = rule.String("name");
            var by = Strings(rule["by"]).ToList();
            var subset = rule.String("mode") == "subset";
            var shared = Android && rule.Bool("shared") == true;
            foreach (var group in facts.GroupBy(x => string.Join(";", by.Select(k => $"{k}={x.F[k]}"))))
            {
                var ds = group.Select(x => (x.R, D: Descriptor(x.R, rule))).ToList();
                var golden = expect.String($"{name}|{group.Key}");
                string Says(List<string> d) => string.Join(" | ", d);
                void Fail(string what) => failures.Add($"{name} [{group.Key}]{what}");
                if (subset)
                {
                    var longest = ds.MaxBy(x => x.D.Count).D;
                    failures.AddRange(ds.Where(x => !IsSubsequence(x.D, longest)).Select(x =>
                        $"{name} [{group.Key}]: {x.R} shows {Says(x.D)}, not a cut of {Says(longest)}"));
                    if (!shared) continue;
                    compared++;
                    List<string>? g = golden is null ? null : golden.Length == 0 ? [] : [.. golden.Split(" | ")];
                    if (g is null)
                        Fail($": not in expect.json (Android never renders it): {Says(longest)}");
                    else if (!IsSubsequence(longest, g) && !IsSubsequence(g, longest))
                        Fail($": Windows shows {Says(longest)}, Android (expect.json) {golden}");
                    continue;
                }
                var distinct = ds.GroupBy(x => Says(x.D)).ToList();
                if (distinct.Count > 1)
                    Fail(" differs between Windows surfaces: " + string.Join(
                        "; ", distinct.Select(x => $"{x.Key} ← {string.Join(", ", x.Take(4).Select(y => y.R))}")));
                if (!shared) continue;
                compared++;
                if (golden is null)
                    Fail($": not in expect.json (Android never renders it): {distinct[0].Key}");
                else if (golden != distinct[0].Key)
                    Fail($": Windows shows {distinct[0].Key}, Android (expect.json) {golden}");
            }
        }
        None(failures);
        Assert.Equal(Android, compared > 1000);
    }

    // MARK: gaps, the sensor badge, the distribution's outline

    /// <summary>A column is its widest drawn label plus one constant margin on each side.</summary>
    [Fact]
    public void AColumnIsItsWidestLabelPlusOneMargin()
    {
        var failures = new List<string>();
        foreach (var g in rules.Array("gaps"))
        {
            string column = g.String("column")!, labels = g.String("labels")!;
            var gap = g.Number("gap")!.Value;
            var toRight = g.String("align") == "right";
            var seen = 0;
            foreach (var r in Renders)
                foreach (var l in r.Layouts)
                {
                    if (l.First(column)?.Box is not { } col) continue;
                    var ls = l.All(labels).Select(e => e.Box).OfType<Rect>().ToList();
                    if (ls.Count == 0)
                    {
                        failures.Add($"{column}: {r} draws no {labels}");
                        continue;
                    }
                    seen++;
                    var widest = (toRight ? ls.Min(b => b.MinX) - col.MinX : col.MaxX - ls.Max(b => b.MaxX)) / l.D;
                    var sides = ls.Select(b => (toRight ? col.MaxX - b.MaxX : b.MinX - col.MinX) / l.D).ToList();
                    if (Math.Abs(widest - gap) > 0.05 || sides.Any(s => Math.Abs(s - gap) > 0.05))
                        failures.Add($"{column} gaps on {r}: widest label's free side {widest}, aligned sides "
                            + $"{string.Join(", ", sides)}; want {gap}");
                }
            if (seen == 0) failures.Add($"{column}: no render shows it (gaps rule untested)");
        }
        None(failures);
    }

    /// <summary>The sensor badge never moves a label: with and without it, the same layout; and no label is drawn under
    /// it (#71).</summary>
    [Fact]
    public void TheSensorBadgeMovesNothing()
    {
        var badge = rules.Child("badge");
        string[] compare = [.. Strings(badge["compare"])];
        var names = Strings(badge["elements"]).ToHashSet();
        // an hour label the badge covers is left out but laid out as if drawn: compared as one; and so is a first-row
        // treatment label (#216): compared as a drawn one
        string covered = badge.String("covered")!, labelCovered = badge.String("labelCovered")!;
        var asDrawn = new Dictionary<string, string> { [covered] = "time.text", [labelCovered] = "chart.label" };
        List<string> Desc(Render r) =>
        [
            .. r.Layouts.SelectMany(l => l.Elements.Where(e => names.Contains(e.Name) || asDrawn.ContainsKey(e.Name))
                .Select(e =>
                {
                    string Dp(double v) => CardLayout.Dp(v, l.D);
                    return $"{asDrawn.GetValueOrDefault(e.Name, e.Name)} {e.Info}" + (e.Box is { } b
                        ? $" @{Dp(b.MinX)},{Dp(b.MinY)},{Dp(b.MaxX)},{Dp(b.MaxY)}" : "");
                })).Order(StringComparer.Ordinal),
        ];
        var failures = new List<string>();
        var others = Renders.Where(r => r.Settings == compare[1]).ToDictionary(r => (r.Surface, r.Size, r.Scene));
        var compared = 0;
        foreach (var r in Renders.Where(r => r.Settings == compare[0] && SensorShown(r)))
        {
            if (!others.TryGetValue((r.Surface, r.Size, r.Scene), out var o)) continue;
            compared++;
            List<string> a = Desc(r), b = Desc(o);
            if (!a.SequenceEqual(b))
                failures.Add($"badge on {r}: the layout changes: with {string.Join(" | ", a.Except(b))}, without "
                    + string.Join(" | ", b.Except(a)));
        }
        if (compared == 0) failures.Add("badge: no render shows the sensor badge (rule untested)");
        int coveredSeen = 0, labelCoveredSeen = 0;
        foreach (var r in Renders)
            foreach (var l in r.Layouts)
            {
                if (l.First("chart.sensor.drawn")?.Box is not { } s) continue;
                var erased = s.Inset(-GlucoseGraph.BadgeCut * l.D, -GlucoseGraph.BadgeCut * l.D);
                coveredSeen += l.All(covered).Count;
                labelCoveredSeen += l.All(labelCovered).Count;
                failures.AddRange(l.All("time.text").Where(t => t.Box?.MinX < erased.MaxX).Select(t =>
                    $"badge on {r}: the hour label \"{t.Info}\" is drawn under the sensor badge"));
                failures.AddRange(l.All("chart.label").Where(t =>
                        t.Info.EndsWith("lane0", StringComparison.Ordinal) && t.Box is { } b && b.MinX < erased.MaxX
                        && b.MaxY > s.MinY && b.MinY < s.MaxY)
                    .Select(t => $"badge on {r}: the treatment label \"{t.Info}\" is drawn under the sensor badge"));
            }
        if (coveredSeen == 0) failures.Add("badge: no render has an hour label under the badge (rule untested)");
        if (labelCoveredSeen == 0)
            failures.Add("badge: no render has a treatment label under the badge (rule untested)");
        None(failures);
    }

    /// <summary>A warming-up sensor's time left is labelled and never at a value's size (rules.json "warmup", #27), in
    /// the words of the render's language.</summary>
    [Fact]
    public void AWarmUpNeverPassesForAValue()
    {
        var warmup = rules.Child("warmup");
        var maxText = warmup.Number("maxText")!.Value;
        var words = Strings(warmup[Words.Language == "en" ? "words" : Words.Language]).ToList();
        var failures = new List<string>();
        var shown = 0;
        foreach (var r in Renders)
            foreach (var l in r.Layouts)
            {
                if (l.First("value.warmup") is not { } e) continue;
                shown++;
                var size = (e.Box?.Height ?? double.PositiveInfinity) / l.D;
                if (size > maxText + 0.05) failures.Add($"warmup on {r}: text {size} pt, want ≤ {maxText}");
                var text = l.First("value.warmup.text")?.Info ?? "";
                if (!words.Any(w => text.StartsWith(w, StringComparison.Ordinal)))
                    failures.Add($"warmup on {r}: \"{text}\" doesn't say {string.Join(" / ", words)} first");
            }
        if (shown == 0) failures.Add("warmup: no render shows a warming-up sensor (rule untested)");
        None(failures);
    }

    /// <summary>The last-treatment slot (rules.json "lastSlot", #206): the time since the treatment is the main number
    /// in the middle, the amount under it and smaller, both inside the ring's box, never a "%" (CardLayoutTest on
    /// Android). </summary>
    [Fact]
    public void TheLastTreatmentsTimeIsItsMainNumber()
    {
        var rule = rules.Child("lastSlot");
        string time = rule.String("time")!, amount = rule.String("amount")!;
        var failures = new List<string>();
        var shown = 0;
        foreach (var r in Renders)
            foreach (var l in r.Layouts)
            {
                var slots = l.All("slot").Where(e => e.Info.StartsWith("LAST ", StringComparison.Ordinal)).ToList();
                List<CardLayout.El> times = l.All(time), amounts = l.All(amount);
                if (slots.Count != times.Count || slots.Count != amounts.Count)
                {
                    failures.Add($"lastSlot on {r}: {slots.Count} last-treatment slots, {times.Count} {time}, "
                        + $"{amounts.Count} {amount}");
                    continue;
                }
                for (var i = 0; i < slots.Count; i++)
                {
                    shown++;
                    string t = times[i].Info, a = amounts[i].Info;
                    if (slots[i].Box is not { } ring || times[i].Box is not { } tb || amounts[i].Box is not { } ab)
                    {
                        failures.Add($"lastSlot on {r}: an element without its box");
                        continue;
                    }
                    if (t.Contains('%') || a.Contains('%'))
                        failures.Add($"lastSlot on {r}: a '%' in \"{t}\" / \"{a}\"");
                    if (string.IsNullOrWhiteSpace(t)) failures.Add($"lastSlot on {r}: no time drawn");
                    if (tb.MidY >= ab.MidY)
                        failures.Add($"lastSlot on {r}: the time \"{t}\" isn't above the amount \"{a}\"");
                    if (tb.Height <= ab.Height)
                        failures.Add(
                            $"lastSlot on {r}: the time \"{t}\" ({tb.Height / l.D} pt) isn't larger than the amount");
                    foreach (var (what, b) in new[] { (t, tb), (a, ab) })
                        if (!ring.Inset(-0.05, -0.05).Contains(b))
                            failures.Add($"lastSlot on {r}: \"{what}\" {b} runs out of its ring {ring}");
                }
            }
        if (shown == 0) failures.Add("lastSlot: no render shows the last-treatment slot (rule untested)");
        None(failures);
    }

    /// <summary>The distribution's erased outline: the dots plus one constant margin, everywhere.</summary>
    [Fact]
    public void TheDistributionsOutlineIsOneMargin()
    {
        var dist = rules.Child("distribution");
        var cut = dist.Number("cut")!.Value;
        Assert.Equal(
            (dist.Number("pitch"), dist.Number("dot"), cut),
            (GlucoseGraph.ProfilePitch, GlucoseGraph.ProfileR, GlucoseGraph.ProfileCut));
        var failures = new List<string>();
        var cuts = 0;
        foreach (var r in Renders)
            foreach (var l in r.Layouts)
            {
                if (l.First("chart.distribution.cut")?.Box is not { } c
                    || l.First("chart.distribution.dots")?.Box is not { } d) continue;
                cuts++;
                double right = (c.MaxX - d.MaxX) / l.D, top = (d.MinY - c.MinY) / l.D;
                if (Math.Abs(right - cut) > 0.05 || Math.Abs(top - cut) > 0.05)
                    failures.Add($"distribution cut on {r}: margin right {right} top {top}, want {cut}");
            }
        if (cuts == 0) failures.Add("distribution: no render erases its outline (rule untested)");
        None(failures);
    }
}

/// <summary>In English, against Android's answers.</summary>
public class LayoutTests : LayoutRules
{
    private protected override CardWords Words => CardWords.En;
    private protected override bool Android => true;

    [Fact]
    public void SurfacesMatchTheRegistry() => Assert.Equal(
        LayoutMatrix.Entries.Select(e => e.String("id")).Order(StringComparer.Ordinal),
        CardSurface.AllCases.Where(s => s != CardSurface.Test).Select(s => s.RawValue).Order(StringComparer.Ordinal));
}

/// <summary>The same matrix with the card's Spanish words (#77: longer pills, "45 min", "8 d", "Calentando · 40 min"):
/// every surface still lays out like every other with the same facts, the columns keep their margins, the sensor badge
/// moves nothing and the warm-up stays labelled. Android's answers (expect.json) are English, so they aren't compared
/// here. </summary>
public class SpanishLayoutTests : LayoutRules
{
    private protected override CardWords Words => CardWords.Es;
}

/// <summary>A card in little height (rules.json <c>lowCard</c>; the iPhone's rectangular Lock Screen widget is the lowest):
/// its line is there whatever was logged, instead of an empty strip, and words in the value's place never stand beside a
/// metric's number.</summary>
public class LowCardTests
{
    [Fact]
    public void ALowCardKeepsItsLine()
    {
        var rule = Contracts.Object("graph/layout/rules.json").Child("lowCard");
        Assert.Equal(GlucoseCard.BesideChart, rule.Number("beside"));
        Assert.Equal(GlucoseGraph.MinPlot, rule.Number("minPlot"));
        var problems = new List<string>();
        foreach (var c in rule.Array("cases"))
        {
            double w = c.Number("w")!.Value, h = c.Number("h")!.Value;
            var beside = c.Bool("beside")!.Value;
            var narrow = beside && w * 0.32 < GlucoseCard.BesideChart;
            int values = 0, words = 0;
            foreach (var sc in Scene.All)
            {
                var lay = GraphFixtures.Lay(ctx => GlucoseCard.Draw(
                    ctx, new Size(w, h), sc.Readings, sc.Marks, GraphFixtures.Now,
                    CardSurface.WidgetCombined.Style(
                        new GraphConfig(), null, sensor: sc.Sensor, pause: sc.Pause, pump: sc.Pump, words: CardWords.En),
                    GraphPalette.Of(dark: false), CardSurface.WidgetCombined, CardPart.All, alerts: sc.Alerts));
                var at = $"{c.String("name")} · {sc.Id}";
                var chart = lay.First("chart")?.Box;
                var slots = lay.All("slot").Count;
                if (chart is { } box)
                {
                    var plot = lay.First("chart.plot")?.Box?.Height ?? 0;
                    if (plot < GlucoseGraph.MinPlot) problems.Add($"{at}: a plot of {plot}");
                    if (beside ? box.MinX < GlucoseCard.BesideChart : box.MinX != 0)
                        problems.Add($"{at}: the chart begins at {box.MinX}");
                    if (beside && slots > 0) problems.Add($"{at}: metrics beside the value and the chart");
                }
                if (lay.First("value.number") != null)
                {
                    values++;
                    if (chart is null) problems.Add($"{at}: a value without its chart");
                }
                else if (narrow)
                {
                    words++;
                    if (chart != null || slots > 0) problems.Add($"{at}: words beside a chart or {slots} metrics");
                }
            }
            if (values <= 10 || narrow && words <= 2)
                problems.Add($"{c.String("name")}: {values} with a value, {words} with words");
        }
        Assert.True(problems.Count == 0, string.Join("\n", problems));
    }
}

/// <summary>The widgets look like the PoC's (#181, contracts/graph/widgets/poc.json, the PoC's own widget cards): each
/// case drawn with the widget's style at the same card size, scene and settings shows the same value, time, trend,
/// slots (their numbers without "%"), chart window and % column. The boxes are Android's to match (its words' face is
/// another one); <c>differences</c> name what deliberately differs from the PoC.</summary>
public partial class PocWidgetTests
{
    [GeneratedRegex("[0-9]+")]
    private static partial Regex Digits();

    /// <summary>A fixture's or the layout's value as one comparable string: lists joined with " | ".</summary>
    static string Canonical(JsonElement? v) => v switch
    {
        null or { ValueKind: JsonValueKind.Null } => "null",
        { ValueKind: JsonValueKind.Array } a => List(a.EnumerateArray().Select(x => Canonical(x))),
        { ValueKind: JsonValueKind.String } s => s.GetString()!,
        { } other => other.GetRawText(),
    };

    static string List(IEnumerable<string> items) => $"[{string.Join(" | ", items)}]";

    [Fact]
    public void WidgetsLookLikeThePoc()
    {
        var file = Contracts.Object("graph/widgets/poc.json");
        // field → the scenes where the PoC's answer no longer holds, on purpose (with `numbers`: only its numbers)
        var differences = (from o in file.Array("differences")
                           from f in o["fields"]!.Value.EnumerateArray()
                           select (Field: f.GetString()!,
                               Scenes: o["scenes"]!.Value.EnumerateArray().Select(x => x.GetString()!).ToHashSet(),
                               Numbers: o.Bool("numbers") ?? false)).ToList();
        var variants = file.Child("settings");
        var configs = variants.Keys.ToDictionary(k => k, k => Variant.ConfigOf(variants.Child(k)));
        var scenes = Scene.All.ToDictionary(s => s.Id);
        var cases = file.Array("cases").ToList();
        Assert.NotEmpty(cases);
        var problems = new ConcurrentBag<string>();
        Parallel.ForEach(cases, c =>
        {
            var surface = CardSurface.FromRawValue(c.String("surface"))!.Value;
            var card = PumpFixture.Numbers(c["card"])!;
            var sc = scenes[c.String("scene")!];
            var lay = GraphFixtures.Lay(ctx => GlucoseCard.Draw(
                ctx, new Size(card[0], card[1]), sc.Readings, sc.Marks, GraphFixtures.Now,
                surface.Style(
                    configs[c.String("settings")!], null, sensor: sc.Sensor, pause: sc.Pause, pump: sc.Pump,
                    words: CardWords.En),
                GraphPalette.Of(dark: false), surface, CardPart.All, alerts: sc.Alerts));
            var late = lay.All("value.time").Any(e => !e.Info.Contains("(no room)", StringComparison.Ordinal));
            var got = new Dictionary<string, string>
            {
                ["value"] = lay.First("value.number")?.Info ?? "null",
                ["time"] = late ? "true" : "false",
                ["trend"] = lay.First("value.trend")?.Info ?? "null",
                ["slots"] = List(lay.All("slot").Select(e => e.Info)),
                ["chart"] = lay.First("chart")?.Info ?? "null",
                ["pct"] = List(lay.All("chart.pct.label").Select(e => e.Info)),
                ["rings"] = List(lay.All("slot.text").Select(e => e.Info)),
            };
            foreach (var (field, now) in got)
            {
                var differs = differences.Where(d => d.Field == field && d.Scenes.Contains(sc.Id)).ToList();
                if (differs.Any(d => !d.Numbers)) continue;
                string a = Canonical(c.Expect[field]), b = now;
                if (differs.Count > 0) (a, b) = (Digits().Replace(a, "#"), Digits().Replace(b, "#"));
                if (a != b)
                    problems.Add(
                        $"{surface.RawValue} {card[0]}x{card[1]} {sc.Id} {c.String("settings")}: {field} PoC {a}, now {b}");
            }
        });
        Assert.True(
            problems.IsEmpty,
            $"{problems.Count} differences in {cases.Count} PoC widget cases:\n{string.Join("\n", problems.Take(40))}");
    }
}
