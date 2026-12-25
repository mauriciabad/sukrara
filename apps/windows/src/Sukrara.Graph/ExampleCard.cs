// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Concurrent;
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>The settings panes' example (#315, docs/SETTINGS.md "Previews are real"): a made-up day drawn by the
/// renderer itself (surface <c>settings-example</c>) with the person's own settings, so a pane shows what each of its
/// choices does whatever their card has now: every pump status once in the last 12 h, a sensor, a set, the reservoir
/// and the battery. The same day as Android's <c>ExampleCard</c>.</summary>
public static class ExampleCard
{
    /// <summary>How long a treatment of the example quiets the alerts (null = it doesn't): the person's own rules, so
    /// no picture says a length they didn't set.</summary>
    public sealed record Quiet(double? Rapid = null, double? Carbs = null)
    {
        internal double? End(GraphMark m) => m.K switch
        {
            "rapid" => m.T + Rapid,
            "carbs" => m.T + Carbs,
            _ => null,
        };
    }

    /// <summary>What the day ends with.</summary>
    public enum Moment
    {
        /// <summary>Nothing temporary.</summary>
        Calm,
        /// <summary>The pump's insulin suspended 20 min ago.</summary>
        Suspended,
        /// <summary>A treatment logged 38 min ago: insulin and carbs, or carbs alone for a pump user.</summary>
        Treated,
        /// <summary>Every kind of treatment along the day (<see cref="ExampleCard.Marks"/>).</summary>
        Marks,
    }

    /// <summary>One picture of the example. <c>Pump</c>: with a pump that sends its active insulin.</summary>
    public abstract record Picture
    {
        Picture() { }

        /// <summary>The whole card, as the tray's panel shows it.</summary>
        public sealed record Card(bool Pump, Moment Moment = Moment.Calm) : Picture;

        /// <summary>The glucose and what stands beside it; <c>All</c>: with room for every metric, else as on the
        /// panel's card.</summary>
        public sealed record Header(bool Pump, Moment Moment = Moment.Calm, bool All = true) : Picture;

        /// <summary>One metric alone; <c>Rank</c> (0 = the main one): drawn as dimmed as the card dims it
        /// there.</summary>
        public sealed record Metric(RingSpec Spec, int Rank = 0) : Picture;

        /// <summary>One of the pump's statuses alone; <c>Name</c> = the pump's word for it.</summary>
        public sealed record Status(OverrideKind Kind, string? Name = null) : Picture;

        /// <summary>The last treatment alone; <c>Pump</c>: carbs, else insulin and carbs.</summary>
        public sealed record LastLogged(bool Pump) : Picture;

        /// <summary>The picture's own size, pt: the pane draws it at the width it has, everything in
        /// proportion.</summary>
        public Size Size => this switch
        {
            Card => new Size(340, 196),
            Header { All: true } => new Size(500, 74),
            Header => new Size(340, 67),
            _ => new Size(64, 64),
        };

        /// <summary>The room around it for what the card draws past its edges.</summary>
        internal double Overflow => this is Card or Header ? GlucoseCard.OverflowRoom : 0;

        internal CardPart Part => this switch
        {
            Card => CardPart.All,
            Header => CardPart.Header,
            _ => CardPart.Slots,
        };
    }

    /// <summary><paramref name="p"/> drawn with <paramref name="config"/>'s settings at <paramref name="scale"/> px per
    /// point of its own size, <c>Overflow</c> (returned) around it on every side. <paramref name="own"/> = the person's
    /// data instead of the example's. <paramref name="ground"/> = the colour it stands on. <paramref name="contrast"/>:
    /// Windows' <i>Contrast themes</i> (the Mac's <i>Increase contrast</i>).</summary>
    public static (SKBitmap Image, double Overflow) Image(
        Picture p, CardSurface surface, GraphConfig config, GlucoseUnit unit, bool dark, double scale, Quiet quiet,
        CardData? own = null, bool contrast = false, Color? ground = null, CardWords? words = null)
    {
        double room = p.Overflow, w = p.Size.Width + 2 * room, h = p.Size.Height + 2 * room;
        var image = GlucoseCard.Paint(
            Math.Max(Num.Int(w * scale), 1), Math.Max(Num.Int(h * scale), 1), scale, ctx =>
            {
                ctx.TranslateBy(room, room);
                Draw(ctx, p, surface, config, quiet, own, unit, dark, contrast, ground, words ?? CardWords.Current);
            });
        return (image, room);
    }

    /// <summary><paramref name="p"/> into <paramref name="ctx"/> (y-down, points), with what it laid out.</summary>
    internal static CardLayout Draw(
        Canvas ctx, Picture p, CardSurface surface, GraphConfig config, Quiet quiet, CardData? own = null,
        GlucoseUnit unit = GlucoseUnit.Mgdl, bool dark = false, bool contrast = false, Color? ground = null,
        CardWords? words = null)
    {
        var w = words ?? CardWords.En;
        var data = own ?? Data(p, quiet, w);
        var st = Style(p, surface, config, data, unit, w) with { Ground = ground };
        var dim = p is Picture.Metric m ? Slots.Emphasis(m.Rank, m.Spec) : 1;
        ctx.SaveGState();
        if (dim < 1)
        {
            ctx.SetAlpha(dim);
            ctx.BeginTransparencyLayer();
        }
        var layout = GlucoseCard.Draw(
            ctx, p.Size, own == null ? Shown(config) : data.Readings, data.Marks, data.Now, st, Palette(dark, contrast),
            surface, p.Part, metricsOf: own == null ? Metrics : data.Metrics, alerts: data.Alerts);
        if (dim < 1) ctx.EndTransparencyLayer();
        ctx.RestoreGState();
        return layout;
    }

    /// <summary>The readings the example's graph draws; the metrics count the rest (<see cref="Metrics"/>).</summary>
    static IReadOnlyList<GraphReading> Shown(GraphConfig config) => [.. readings.TakeLast((config.Hours + 1) * 12)];

    /// <summary>The example's numbers by window and ranges: a page draws the same few again and again.</summary>
    static GlucoseMetrics Metrics(RingSpec spec, Bands bands) => counted.GetOrAdd(
        (spec.Window, bands), key => GlucoseMetrics.Of(readings, Now - key.Window, Now, key.Bands));

    static readonly ConcurrentDictionary<(double Window, Bands Bands), GlucoseMetrics> counted = new();

    /// <summary>The card's own inks on white; on the window's dark grey the panel's, whose grid is stronger.</summary>
    static GraphPalette Palette(bool dark, bool contrast)
    {
        var p = GraphPalette.Of(dark);
        return dark || contrast ? p.OnModule(contrast) : p;
    }

    /// <summary>What a screen reader says of <paramref name="p"/>'s card.</summary>
    public static string Describe(
        Picture p, CardSurface surface, GraphConfig config, GlucoseUnit unit, Quiet quiet, CardData? own = null,
        CardWords? words = null)
    {
        var w = words ?? CardWords.Current;
        var data = own ?? Data(p, quiet, w);
        return A11y.Card(data, unit, surface, Style(p, surface, config, data, unit, w), w);
    }

    /// <summary>How many of the three metrics the panel's card has room for with <paramref name="config"/>, <i>Metrics
    /// shown</i> aside.</summary>
    public static int Fits(GraphConfig config, bool pump, CardSurface surface)
    {
        var fits = 0;
        // no treatment shows here
        using var _ = GlucoseCard.Paint(1, 1, 1, ctx => fits = Draw(
            ctx, new Picture.Header(pump, All: false), surface, config with { MetricsShown = Slots.MaxCount },
            new Quiet()).All("slot").Count);
        return fits;
    }

    static CardStyle Style(
        Picture p, CardSurface surface, GraphConfig config, CardData data, GlucoseUnit unit, CardWords words)
    {
        var st = surface.Style(
            config, null, sensor: data.Sensor, pause: data.Pause, pump: data.Pump, words: words) with
        { Unit = unit };
        var all = PumpLook.StatusOptions.ToValueSet();
        CardStyle One(ValueList<RingSpec> rings) => st with
        {
            Graph = null,
            Rings = rings,
            ByPump = false,
            Last = false,
            MaxSlots = 1,
            PumpStatuses = all,
        };
        switch (p)
        {
            case Picture.Header header:
                // in a picture about order and number the rewards only take room
                st = st with { Rings = [.. st.Rings.Select(r => r with { Marks = false })] };
                if (!header.All) return st;
                return st with
                {
                    PumpStatuses = all,
                    Last = true,
                    SlotShare = AllShare,
                    // a place more, for the temporary one
                    MaxSlots = header.Moment == Moment.Calm ? st.MaxSlots : st.MaxSlots + 1,
                };
            case Picture.Metric metric:
                return One([metric.Spec with { Range = config.RingRange, Order = config.RingOrder, Marks = false }]);
            case Picture.Status: return One([]);
            case Picture.LastLogged: return One([]) with { Last = true };
            default: return st;
        }
    }

    /// <summary>The metrics' share of the row in a picture with room for every one.</summary>
    const double AllShare = 0.7;

    // MARK: the made-up day

    /// <summary>The example's clock: 2025-10-27 19:00 UTC.</summary>
    internal const long Now = 1_761_591_600;
    const long Min = 60, Hour = 3600, Day = 86_400;
    const long Midnight = Now - 19 * Hour;

    internal static CardData Data(Picture p, Quiet quiet, CardWords words)
    {
        var (moment, withPump) = p switch
        {
            Picture.Card c => (c.Moment, c.Pump),
            Picture.Header h => (h.Moment, h.Pump),
            Picture.LastLogged l => (Moment.Treated, l.Pump),
            _ => (Moment.Calm, false),
        };
        var pump = p switch
        {
            Picture.Metric m => m.Spec.Kind == SlotKind.Iob ? pumpCard : null,
            Picture.Status s => StatusCard(s.Kind, s.Name),
            Picture.LastLogged => null,
            _ => !withPump ? null : moment == Moment.Suspended ? suspendedCard : pumpCard,
        };
        var treated = moment == Moment.Treated;
        List<GraphMark> log =
            [Dose("a", "rapid", 6.5, 5 * Hour + 5 * Min), Dose("b", "carbs", 60, 5 * Hour + 5 * Min)];
        if (treated)
        {
            if (!withPump) log.Add(Dose("c", "rapid", 4, 38 * Min));
            log.Add(Dose("d", "carbs", 35, 38 * Min));
        }
        if (moment == Moment.Marks)
            log = [.. Marks.Select(m => Dose(m.Kind, m.Kind, m.Amount, m.AgoS, m.Kind == "note" ? Note(words) : ""))];
        LastTreatment.Info? last = null;
        if (treated)
        {
            GraphMark main = log.First(m => m.Id == (withPump ? "d" : "c")), carbs = log.First(m => m.Id == "d");
            last = new LastTreatment.Info(
                main, quiet.End(main), withPump ? null : new LastTreatment.Companion(carbs, quiet.End(carbs)));
        }
        return new CardData
        {
            Readings = readings,
            Marks = [.. log],
            Sensor = new SensorInfo(Now - 6 * Day, Now + 9 * Day, Now - 6 * Day + Hour),
            Alerts = new CardAlerts(
                last: last,
                muteEnds: log.Where(m => quiet.End(m) != null).ToValueMap(m => m.Id, m => quiet.End(m)!.Value)),
            Now = Now,
            Pump = pump,
        };
    }

    static GraphMark Dose(string id, string k, double a, long ago, string n = "") => new(Now - ago, k, a, n, id);

    /// <summary>A treatment of the example: its amount (0 for a note) and how long ago, s.</summary>
    public sealed record Mark(string Kind, double Amount, long AgoS);

    /// <summary><see cref="Moment.Marks"/>: one of each kind (<c>MarkShow.Kinds</c>).</summary>
    public static readonly ValueList<Mark> Marks =
    [
        new("rapid", 6.5, 5 * Hour + 5 * Min), new("long", 14, 10 * Hour + 10 * Min), new("carbs", 35, Hour + 20 * Min),
        new("note", 0, 2 * Hour + 15 * Min),
    ];

    /// <summary>What the example's note says.</summary>
    public static string Note(CardWords? words = null) =>
        (words ?? CardWords.Current).Language == "es" ? "Paseo" : "Walk";

    /// <summary>How long ago <paramref name="m"/> was, as the graph's label says it: "5h 5m".</summary>
    public static string Ago(Mark m, CardWords? words = null) => (words ?? CardWords.Current).Duration(m.AgoS);

    static double Glucose(double s)
    {
        var t = s / 60;
        double B(double h, double m, double w, double a) => a * Math.Exp(-Math.Pow((t - (h * 60 + m)) / w, 2));
        return 112 + B(9, 5, 40, 82) + B(9, 50, 30, 20) - B(11, 30, 22, 46) + B(14, 55, 45, 92) + B(16, 0, 30, 18)
            - B(18, 10, 35, 14) + 3 * Math.Sin(t / 7) + 2 * Math.Sin(t / 13);
    }

    static readonly GraphReading[] today =
    [
        .. Enumerable.Range(0, 19 * 12 + 1).Select(i => new GraphReading(
            Midnight + i * 300, Num.Rounded(Glucose(i * 300)), Rate: i == 19 * 12 ? 0.4 : null)),
    ];

    /// <summary>91 made-up days (the longest period a metric counts): today's curve, each earlier day stretched a
    /// little differently.</summary>
    static readonly ValueList<GraphReading> readings = Days();

    static ValueList<GraphReading> Days()
    {
        var days = new List<GraphReading>(92 * 288);
        for (var k = 91; k >= 1; k--)
        {
            for (var i = 0; i < 288; i++)
            {
                double x = i;
                var level = i < today.Length ? today[i].V : Num.Rounded(112 + 10 * Math.Sin(x / 20));
                var stretch = 1 + 0.22 * Math.Sin(k * 1.7) + 0.08 * Math.Sin(x / 31 + k);
                var v = Num.Rounded(110 + (level - 110) * (1 + stretch) * 0.75);
                days.Add(new GraphReading(Midnight - k * Day + x * 300, Math.Min(Math.Max(v, 52), 290)));
            }
        }
        return [.. days, .. today];
    }

    /// <summary>What the example's shape says: active insulin, what goes in (her average too), u/h, and her typical
    /// daily peak.</summary>
    public const double Iob = PumpPreview.ExampleIob;
    public const double Rate = PumpPreview.ExampleRate;
    public const double Peak = PumpPreview.ExamplePeak;

    /// <summary>The share of a dose still working <paramref name="m"/> minutes after it (the exponential model: 150
    /// min, its peak at 45).</summary>
    static double Left(double m)
    {
        const double td = 150.0, tp = 45.0;
        if (m <= 0) return 1;
        if (m >= td) return 0;
        const double tau = tp * (1 - tp / td) / (1 - 2 * tp / td);
        const double a = 2 * tau / td;
        var s = 1 / (1 - a + (1 + a) * Math.Exp(-td / tau));
        return 1 - s * (1 - a) * ((m * m / (tau * td * (1 - a)) - m / tau - 1) * Math.Exp(-m / tau) + 1);
    }

    /// <summary>The day's active insulin, every 5 min from 3 h before midnight: three meals' boluses over the automatic
    /// insulin the glucose asks for (Android <c>PumpDayScene</c>).</summary>
    static readonly ValueList<IobPoint> insulin = Insulin();

    static ValueList<IobPoint> Insulin()
    {
        static double Round(double x, double step) => Num.Rounded(x / step) * step;
        (long At, double Units)[] meals =
            [(8 * Hour + 5 * Min, 5.2), (13 * Hour + 55 * Min, 6.5), (18 * Hour + 52 * Min, 6.0)];
        var times = new List<long>();
        for (var s = -3 * Hour; s <= 19 * Hour; s += 300) times.Add(s);
        var doses = meals.ToList();
        foreach (var s in times)
        {
            var ahead = Glucose(s + 25 * Min);
            var off = s >= 16 * Hour + 40 * Min && s < 17 * Hour + 15 * Min
                || s >= 12 * Hour + 26 * Min && s < 12 * Hour + 34 * Min;
            var target = s >= 16 * Hour && s < 17 * Hour + 45 * Min;
            var since = meals.Where(m => m.At <= s).Select(m => (s - m.At) / Min).DefaultIfEmpty(999).Min();
            var basal = off || ahead < 100
                ? 0 : Math.Min(Math.Max(0.45 + (ahead - 120) * 0.006, 0.3), 0.9) * (target ? 0.6 : 1);
            var more = since < 30 || off || target ? 0 : Math.Min(Math.Max((ahead - 150) * 0.0065, 0), 0.45);
            var bolus = Round(more, 0.025);
            doses.Add((s, Round(basal / 12, 0.025) + (bolus >= 0.05 ? bolus : 0)));
        }
        return
        [
            .. times.Select(t => new IobPoint(
                Midnight + t, Round(doses.Where(x => x.At <= t).Sum(x => x.Units * Left((t - x.At) / 60.0)), 0.01))),
        ];
    }

    /// <summary>The day's statuses, hours of the day: each once, well apart (<i>Basal at 0</i> shows once it is on the
    /// line).</summary>
    static readonly (FloorKind Kind, double From, double To)[] statuses =
    [
        (FloorKind.Less, 9.3, 10.8), (FloorKind.Paused, 11.7, 12.4), (FloorKind.Stopped, 13.1, 13.6),
        (FloorKind.Holding, 13.85, 14.9), (FloorKind.Limited, 15.1, 16.3), (FloorKind.Manual, 17.0, 18.2),
    ];

    /// <summary>The example's set, reservoir and battery.</summary>
    internal static readonly ValueList<PumpCard.Part> Parts =
    [
        new(PartKind.Site, Look: SiteLook.Set, Days: 5),
        new(PartKind.Insulin, Units: 112, LeftS: 2 * Day + Hour),
        new(PartKind.Battery, Pct: 80, LeftS: 4 * Day),
    ];

    static long At(double h) => Midnight + (long)(h * 3600);

    static readonly PumpCard pumpCard = new()
    {
        T = Now,
        Iob = insulin[^1].Units,
        Rate = Rate,
        Usual = Rate,
        Chart = new PumpChart
        {
            Iob = insulin,
            Floor = [.. statuses.Select(s => new FloorSegment(s.Kind, At(s.From), At(s.To), Icon: true))],
            States = [.. statuses.Select(s => new StateSpan(s.Kind, At(s.From), At(s.To)))],
        },
        Parts = Parts,
    };

    /// <summary>A 780G suspends until a person resumes: no end, so a square with the time since.</summary>
    static readonly PumpCard.State suspended = new(OverrideKind.Paused, Since: Now - 20 * Min);

    // nothing goes in while it is suspended: the rate says 0 too
    static readonly PumpCard suspendedCard = pumpCard with { States = [suspended], Rate = 0, Flow = PumpFlow.Paused };

    static PumpCard StatusCard(OverrideKind kind, string? name) => pumpCard with
    {
        SendsIob = false,
        States =
        [
            kind switch
            {
                OverrideKind.Paused => suspended,
                OverrideKind.Stopped => new(kind, Since: Now - 15 * Min),
                OverrideKind.Limited => new(kind, Since: Now - 40 * Min, End: Now + 200 * Min),
                OverrideKind.Manual => new(kind, Since: Now - 130 * Min),
                OverrideKind.Less => new(kind, Since: Now - 90 * Min, End: Now + 75 * Min, Name: name, Target: 150),
                OverrideKind.More or OverrideKind.Sleep =>
                    new(kind, Since: Now - 30 * Min, End: Now + 90 * Min, Name: name),
                _ => new PumpCard.State(kind),
            },
        ],
        Bolus = kind == OverrideKind.Bolus ? new PumpCard.BolusNow(3, 6.5) : null,
        Extended = kind == OverrideKind.Extended ? new PumpCard.ExtendedNow(Now + 80 * Min, 2 * Hour, 2.4) : null,
    };

    // MARK: the time left's pictures

    /// <summary>The example's reservoir or battery (<paramref name="kind"/>) as the card writes it with
    /// <paramref name="format"/>, <paramref name="height"/> tall: the picture of that choice.</summary>
    public static SKBitmap? Badge(
        PartKind kind, BadgeFormat format, double height, double scale, bool dark, CardWords? words = null)
    {
        var items = PumpBadges.Items(
            Parts.Where(p => p.Kind == kind).ToList(), words ?? CardWords.Current, reservoir: format, battery: format);
        return items.Count == 0 ? null : new PumpPartLine(items[0]).Image(height, dark, scale);
    }
}
