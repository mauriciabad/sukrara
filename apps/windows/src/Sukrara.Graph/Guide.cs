// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>The card guide (#303, contracts/guide/guide.json): every mark of the card and the chart, each drawn by the
/// renderer itself (surface <c>guide</c>) from a made-up example, in the person's unit, ranges, arrow style and pump
/// shape, so the picture is exactly what their card draws: a part of the card, or one symbol alone
/// (<c>Part.Symbol</c>). The sections and items are guide.json's (GuideContractTests); the words are the window's.
/// Android's <c>Guide</c> the same. </summary>
public static class Guide
{
    /// <summary>What a picture draws: a card part, or one symbol alone, which has a name and a row of its own: a metric
    /// beside the glucose, a pump status's tile (its icon, its shading and its line), a treatment's mark, a pump
    /// alarm's icon or a time left beside the graph.</summary>
    public enum Part { Value, Slots, Graph, Metric, Status, Mark, Alarm, Left }

    /// <summary>One picture and its words: <c>Id</c> is guide.json's, <c>Part</c> what it draws, <c>Slots</c> how many
    /// slots the picture holds (its width; 0 = the part's own), <c>Pump</c> = about a pump.</summary>
    public sealed record Item
    {
        public string Id { get; }
        public Part Part { get; }
        public int Slots { get; }
        public bool Pump { get; }

        internal Item(string id, Part part, int slots = 0, bool pump = false) =>
            (Id, Part, Slots, Pump) = (id, part, slots, pump);

        /// <summary>A symbol of several examples in a row, under its words (the rewards).</summary>
        public bool Row => Part.Symbol && Slots > 0;

        /// <summary>Which symbol: what its id says after its part ("status-paused": <i>paused</i>).</summary>
        internal string Key => Id.IndexOf('-') is >= 0 and var i ? Id[(i + 1)..] : "";
    }

    public sealed record Section(string Id, ValueList<Item> Items)
    {
        /// <summary>Every item is about a pump.</summary>
        public bool Pump => Items.All(i => i.Pump);
    }

    /// <summary>The shares of the rewards' rings: no reward yet, the laurel, the flowers, the crown (<c>TirMark</c>).
    /// </summary>
    public static readonly ValueList<int> RewardShares = [70, 90, 95, 100];

    /// <summary>The guide (Swift's <c>sections</c>), in reading order: the rules first, then what the person sees from
    /// the value down.</summary>
    public static readonly ValueList<Section> AllSections =
    [
        new("rules",
        [
            new("rule-pill", Part.Value),
            new("rule-colour", Part.Value),
            new("rule-ring", Part.Slots, slots: 3, pump: true),
            new("rule-fill", Part.Slots, slots: 1, pump: true),
            new("rule-octagon", Part.Slots, slots: 2, pump: true),
        ]),
        new("value",
        [
            new("value", Part.Value),
            new("arrow", Part.Value),
            new("late", Part.Value),
            new("old", Part.Value),
            new("no-readings", Part.Value),
        ]),
        new("slots",
        [
            new("metric-tir", Part.Metric),
            new("metric-rewards", Part.Metric, slots: RewardShares.Count),
            new("metric-gmi", Part.Metric),
            new("metric-average", Part.Metric),
            new("metric-cv", Part.Metric),
            new("metric-iob", Part.Metric, pump: true),
            new("metric-last", Part.Metric),
        ]),
        new("shape",
        [
            new("shape-rate", Part.Slots, slots: 1, pump: true),
            new("shape-holding", Part.Slots, slots: 1, pump: true),
            new("shape-stopped", Part.Value, pump: true),
            new("shape-old", Part.Slots, slots: 1, pump: true),
        ]),
        new("chart",
        [
            new("chart-readings", Part.Graph),
            new("chart-column", Part.Graph),
            new("chart-treatments", Part.Graph),
        ]),
        new("marks",
        [
            new("mark-rapid", Part.Mark),
            new("mark-long", Part.Mark),
            new("mark-carbs", Part.Mark),
            new("mark-note", Part.Mark),
        ]),
        new("pump-chart",
        [
            new("chart-insulin", Part.Graph, pump: true),
            new("chart-floor", Part.Graph, pump: true),
            new("chart-bands", Part.Graph, pump: true),
        ]),
        new("states",
        [
            new("status-stopped", Part.Status, pump: true),
            new("status-paused", Part.Status, pump: true),
            new("status-holding", Part.Status, pump: true),
            new("status-limited", Part.Status, pump: true),
            new("status-manual", Part.Status, pump: true),
            new("status-less", Part.Status, pump: true),
            new("status-more", Part.Status, pump: true),
            new("status-sleep", Part.Status, pump: true),
            new("metric-bolus", Part.Metric, pump: true),
            new("metric-extended", Part.Metric, pump: true),
        ]),
        new("pump-marks",
        [
            new("mark-unconfirmed", Part.Mark, pump: true),
            new("mark-meal-usual", Part.Mark, pump: true),
            new("alarm-stopped", Part.Alarm, pump: true),
            new("alarm-signal", Part.Alarm, pump: true),
            new("alarm-automation", Part.Alarm, pump: true),
        ]),
        new("left",
        [
            new("left-sensor", Part.Left),
            new("left-set", Part.Left, pump: true),
            new("left-reservoir", Part.Left, pump: true),
            new("left-battery", Part.Left, pump: true),
        ]),
    ];

    /// <summary>Every item, in order.</summary>
    public static IReadOnlyList<Item> Items => [.. AllSections.SelectMany(s => s.Items)];

    /// <summary>The sections a build shows: the pump's only where it offers the pump.</summary>
    public static IReadOnlyList<Section> Sections(bool pump) =>
    [
        .. AllSections.Select(s => s with { Items = [.. s.Items.Where(i => pump || !i.Pump)] })
            .Where(s => s.Items.Count > 0),
    ];

    public static readonly Size ValueSize = new(176, 64);
    public const double SlotsHeight = 64;
    public const double SlotWidth = 64;
    public const double SlotGap = 9;
    public const double LaurelRoom = 30;
    public static readonly Size GraphSize = new(328, 132);
    public const double SymbolSide = 40;

    /// <summary>A ring of the rewards with its laurel's room, and the arrow between two, points.</summary>
    const double RewardW = 60, RewardH = 50, RewardGap = 12;
    /// <summary>A mark's half-size, an alarm's icon and a time left's height in a symbol, points.</summary>
    const double MarkR = 8, AlarmSide = 18, LeftH = 14;

    /// <summary><paramref name="n"/> slots side by side: 64 pt each, 9 pt apart (the renderer's slot and gap at
    /// <see cref="SlotsHeight"/>).</summary>
    public static double SlotsWidth(int n) => SlotWidth * n + SlotGap * Math.Max(n - 1, 0);

    /// <summary>A picture's size in points (surfaces.json <c>guide</c>): the value, the slots (as wide as its slots),
    /// the chart; a symbol is a square, the rewards a row of rings.</summary>
    public static Size Size(Item item) => item.Part switch
    {
        Part.Value => ValueSize,
        Part.Slots => new Size(SlotsWidth(item.Slots), SlotsHeight),
        Part.Graph => GraphSize,
        _ when item.Row => new Size(RewardW * item.Slots + RewardGap * (item.Slots - 1), RewardH),
        _ => new Size(SymbolSide, SymbolSide),
    };

    /// <summary>The card's ground behind a picture (the palette's own surface), for the room around it.</summary>
    public static Color Ground(bool dark) => GraphPalette.Of(dark).Bg;

    /// <summary>The clock of every example: 2027-01-15 08:00 UTC.</summary>
    public const long Now = 1_800_000_000;

    /// <summary><paramref name="item"/>'s example as an image at <paramref name="scale"/> on the card's ground (the
    /// palette's own surface: the picture is opaque), with <paramref name="config"/>'s ranges, arrow style and pump
    /// shape in
    /// <paramref name="unit"/>, for <paramref name="surface"/> (the guide's; the surface names itself, as every
    /// registered surface does).</summary>
    public static SKBitmap Image(
        Item item, GraphConfig config, GlucoseUnit unit, bool dark, CardSurface surface, double scale = 2,
        CardWords? words = null)
    {
        var pal = GraphPalette.Of(dark);
        var size = Size(item);
        return GlucoseCard.Paint(
            Math.Max(1, (int)(size.Width * scale)), Math.Max(1, (int)(size.Height * scale)), scale, ctx =>
            {
                ctx.SetFillColor(pal.Bg);
                ctx.Fill(new Rect(Point.Zero, size));
                Draw(ctx, item, size, config, unit, words ?? CardWords.Current, pal, surface);
            });
    }

    /// <summary><paramref name="item"/>'s example on <paramref name="ctx"/>, <paramref name="size"/> big: the card's
    /// layout, null for a symbol the renderer draws without a card.</summary>
    static CardLayout? Draw(
        Canvas ctx, Item item, Size size, GraphConfig config, GlucoseUnit unit, CardWords words, GraphPalette pal,
        CardSurface surface)
    {
        if (item.Part.Card is not { } part)
        {
            Symbol(ctx, item, size, words, pal);
            return null;
        }
        if (item.Row) return Rewards(ctx, size, config, unit, words, pal, surface);
        var (data, st) = Prepared(ExampleOf(item.Id), config, unit, words);
        // a metric is the card's own slot, all of it in the symbol's square
        var box = item.Part.Symbol ? new Size(SlotWidth, SlotsHeight) : size;
        var k = item.Part.Symbol ? size.Width / SlotWidth : 1;
        ctx.SaveGState();
        ctx.TranslateBy(0, (size.Height - box.Height * k) / 2);
        ctx.ScaleBy(k, k);
        var laid = GlucoseCard.Draw(
            ctx, box, data.Readings, data.Marks, data.Now, st, pal, surface, part, metricsOf: data.Metrics,
            alerts: data.Alerts);
        ctx.RestoreGState();
        return laid;
    }

    /// <summary><see cref="RewardShares"/>, each a time in range ring as the card draws it, an arrow from one to the
    /// next; the last one's layout.</summary>
    static CardLayout? Rewards(
        Canvas ctx, Size size, GraphConfig config, GlucoseUnit unit, CardWords words, GraphPalette pal,
        CardSurface surface)
    {
        const double k = RewardW / (SlotWidth + LaurelRoom);
        CardLayout? laid = null;
        for (var i = 0; i < RewardShares.Count; i++)
        {
            var share = RewardShares[i];
            var example = new Example(Shared(share, config.Bands)) { Style = SlotsOnly(new RingSpec(86_400)) };
            var (data, st) = Prepared(example, config, unit, words);
            // a ring without a laurel needs no room for one: in the middle of its place
            var room = SlotWidth + (share >= 90 ? LaurelRoom : 0);
            // one with a laurel stands right of the middle of its room
            double shift = share >= 90 ? 7 : 0;
            var x = (RewardW + RewardGap) * i;
            ctx.SaveGState();
            ctx.TranslateBy(x + (RewardW - room * k) / 2 - shift * k, (size.Height - SlotsHeight * k) / 2);
            ctx.ScaleBy(k, k);
            laid = GlucoseCard.Draw(
                ctx, new Size(room, SlotsHeight), data.Readings, data.Marks, data.Now, st, pal, surface, CardPart.Slots,
                metricsOf: data.Metrics, alerts: data.Alerts);
            ctx.RestoreGState();
            if (i == 0) continue;
            double cx = x - RewardGap / 2, cy = size.Height / 2;
            ctx.SaveGState();
            ctx.SetStrokeColor(pal.InkSoft);
            ctx.SetLineWidth(1.5);
            ctx.SetLineCap(LineCap.Round);
            ctx.SetLineJoin(LineJoin.Round);
            ctx.AddLines([new Point(cx - 2, cy - 4), new Point(cx + 2, cy), new Point(cx - 2, cy + 4)]);
            ctx.StrokePath();
            ctx.RestoreGState();
        }
        return laid;
    }

    /// <summary>Readings every 5 min for 8 days, <paramref name="share"/> % of each day in <paramref name="bands"/>'
    /// range, the rest above it but for a few below.</summary>
    static ValueList<GraphReading> Shared(int share, Bands bands)
    {
        const int day = 288;
        var past = day * (100 - share) / 100;
        double mid = (bands.Low + bands.High) / 2.0, amp = (bands.High - bands.Low) * 0.4;
        return
        [
            .. Enumerable.Range(0, 8 * day + 1).Reverse().Select(back =>
            {
                var at = back % day - 40;
                var v = at >= 0 && at < past / 6 ? bands.Low - 4
                    : at >= past / 6 && at < past ? bands.High + 20
                    : mid + amp * Math.Sin(2 * Math.PI * back / 72);
                return new GraphReading(Ago(60 + back * 300L), Num.Rounded(v), Rate: back == 0 ? 0.2 : null);
            }),
        ];
    }

    /// <summary>A symbol drawn as its row in Settings › Pump draws it, or as the graph does: centred in
    /// <paramref name="size"/>.</summary>
    static void Symbol(Canvas ctx, Item item, Size size, CardWords words, GraphPalette pal)
    {
        var box = new Rect(Point.Zero, size);
        switch (item.Part)
        {
            case Part.Status:
                if (FloorKinds.Of(item.Key) is not { } kind) return;
                using (var tile = PumpPreview.Tile(
                           kind, shade: true, side: size.Width, scale: 4, ground: pal.Bg, dark: pal.Dark))
                using (var picture = SKImage.FromBitmap(tile))
                    ctx.Draw(picture, box);
                break;
            case Part.Mark:
                TreatmentMarks.Marker(
                    ctx, item.Key, box.MidX, box.MidY, MarkR, TreatmentMarks.Color(item.Key, pal.Dark));
                break;
            // an icon cuts what is under it: in a layer of its own
            case Part.Alarm:
                if (AlarmIcons.Of(item.Key) is not { } icon) return;
                ctx.BeginTransparencyLayer();
                PumpMarks.Draw(ctx, [(box.MidX, icon)], box.MidY, pal, d: AlarmSide / PumpMarks.IconDp);
                ctx.EndTransparencyLayer();
                break;
            default:
                Left(ctx, item.Key, box, words, pal);
                break;
        }
    }

    /// <summary>A time left as the card's bottom left writes it, the amount alone for the reservoir and the battery;
    /// smaller when its words are longer than <paramref name="box"/>.</summary>
    static void Left(Canvas ctx, string key, Rect box, CardWords words, GraphPalette pal)
    {
        (double X, double Y, double H) Place(Func<double, double> width)
        {
            var h = Math.Min(LeftH, LeftH * box.Width / width(LeftH));
            return (box.MidX - width(h) / 2, box.MidY - h / 2, h);
        }
        if (key == "sensor")
        {
            var sensor = new SensorInfo(Ago(2 * 86_400), Now + 12 * 86_400 + 3600, Ago(2 * 86_400) + 3600);
            if (SensorBadge.LookOf(sensor, now: Now, latest: Now, words: words) is not { } look) return;
            var at = Place(h => SensorBadge.Width(look, h));
            SensorBadge.Draw(ctx, at.X, at.Y, at.H, look, pal);
            return;
        }
        PumpCard.Part? part = key switch
        {
            "set" => new(PartKind.Site, Look: SiteLook.Set, Days: 5),
            "reservoir" => new(PartKind.Insulin, Units: 112, LeftS: 176_400),
            "battery" => new(PartKind.Battery, Pct: 80, LeftS: 345_600),
            _ => null,
        };
        if (part is null) return;
        var item = PumpBadges.Items([part], words, reservoir: BadgeFormat.Units, battery: BadgeFormat.Units)[0];
        var p = Place(h => PumpBadges.Width(item, h));
        PumpBadges.Draw(ctx, item, p.X, p.Y, p.H, pal, ground: new PumpRgb(pal.Bg));
    }

    /// <summary>What <paramref name="item"/> lays out (tests): the elements of its picture; null for a symbol without a
    /// card.</summary>
    internal static CardLayout? Layout(Item item, Canvas ctx, GraphConfig? config = null) => Draw(
        ctx, item, Size(item), config ?? new GraphConfig(), GlucoseUnit.Mgdl, CardWords.En, GraphPalette.Of(false),
        CardSurface.Guide);

    /// <summary>The example's data and its style: the app panel's with the person's ranges, arrows, pump shape and
    /// unit. </summary>
    static (CardData Data, CardStyle Style) Prepared(Example ex, GraphConfig config, GlucoseUnit unit, CardWords words)
    {
        var plain = new GraphConfig { Bands = config.Bands, Arrows = config.DrawnArrows };
        var st = ex.Style(
            plain.CardStyle(plain.GraphStyle()) with
            {
                PumpShape = config.Pump.Shape,
                Arrows = config.DrawnArrows,
                Unit = unit,
                Sensor = ex.Sensor,
                Pump = ex.Pump,
            }, plain);
        st = st with { Graph = st.Graph is { } g ? g with { Unit = unit } : null };
        var data = new CardData
        {
            Readings = ex.Readings,
            Marks = ex.Marks,
            Sensor = ex.Sensor,
            Alerts = ex.Alerts,
            Now = Now,
            Pump = ex.Pump,
        };
        return (data, st.Speaking(words));
    }

    // MARK: - The examples (Android's Guide.example, the same made-up data)

    sealed record Example(ValueList<GraphReading> Readings)
    {
        public ValueList<GraphMark> Marks { get; init; } = [];
        public CardAlerts Alerts { get; init; } = CardAlerts.None;
        public SensorInfo? Sensor { get; init; }
        public PumpCard? Pump { get; init; }
        public Func<CardStyle, GraphConfig, CardStyle> Style { get; init; } = (st, _) => st;
    }

    static long Ago(long s) => Now - s;

    /// <summary>Rapid insulin quiets highs for 3 h (the default); the other kinds' mutes aren't shown.</summary>
    static GraphMark MarkOf(string id, string k, double a, long agoS) => new(Ago(agoS), k, a, Id: id);

    static CardAlerts Mutes(params GraphMark[] marks) =>
        new(muteEnds: marks.Where(m => m.K == "rapid").ToValueMap(m => m.Id, m => m.T + 3 * 3600));

    /// <summary>Readings every 5 min for <paramref name="days"/>, a wave between <paramref name="lo"/> and
    /// <paramref name="hi"/> over <paramref name="periodH"/> hours that meets <paramref name="last"/> at now −
    /// <paramref name="ageS"/> (rising when <paramref name="rate"/> &gt; 0), the newest one with <paramref
    /// name="rate"/> (mg/dL per min).</summary>
    static ValueList<GraphReading> Readings(
        int last, double rate = 0.2, long ageS = 60, int days = 8, int lo = 85, int hi = 175, double periodH = 6)
    {
        double mid = (lo + hi) / 2.0, amp = (hi - lo) / 2.0;
        var s = Math.Min(Math.Max((last - mid) / amp, -1), 1);
        var phase = rate >= 0 ? Math.Asin(s) : Math.PI - Math.Asin(s);
        var period = periodH * 3600;
        var end = Ago(ageS);
        var n = days * 288;
        return
        [
            .. Enumerable.Range(0, n + 1).Select(i =>
            {
                var t = end - (n - i) * 300L;
                return i == n ? new GraphReading(t, last, rate)
                    : new GraphReading(t, Num.Rounded(mid + amp * Math.Sin(phase + 2 * Math.PI * (t - end) / period)));
            }),
        ];
    }

    const double Usual = 0.6;

    /// <summary>A pump at <paramref name="iob"/> u giving <paramref name="rate"/> u/h against her usual 0.6 u/h, with
    /// <paramref name="states"/>.</summary>
    static PumpCard PumpOf(
        double iob = 2.4, double rate = 0.8, PumpFlow flow = PumpFlow.Flowing, ValueList<PumpCard.State>? states = null,
        long ageS = 60, PumpCard.BolusNow? bolus = null, PumpCard.ExtendedNow? extended = null, AlarmKind? alarm = null,
        PumpChart? chart = null) => new()
        {
            T = Ago(ageS),
            Iob = iob,
            Rate = rate,
            Flow = flow,
            Usual = Usual,
            Bolus = bolus,
            Extended = extended,
            States = states ?? [],
            Alarm = alarm,
            Chart = chart,
            Automation = Automation.Automatic,
        };

    /// <summary>A pump's status without its active insulin: a symbol is one thing.</summary>
    static PumpCard Alone(PumpCard pump) => pump with { SendsIob = false };

    static PumpCard.State StateOf(OverrideKind kind, long? since = null, long? end = null, string? name = null) =>
        new(kind, Since: Now - since, End: Now + end, Name: name);

    /// <summary>The slots only: a pump's active insulin and statuses, no last treatment, no other metric unless
    /// <paramref name="rings"/>.</summary>
    static Func<CardStyle, GraphConfig, CardStyle> SlotsOnly(params RingSpec[] rings) =>
        (st, _) => st with { Rings = [.. rings], Last = false };

    /// <summary>A chart of <paramref name="hours"/> with the % column only when <paramref name="side"/>; a
    /// <paramref name="pump"/> user's treatments without their mute lines.</summary>
    static Func<CardStyle, GraphConfig, CardStyle> ChartOf(int hours, bool side = false, bool pump = false) =>
        (st, c) =>
        {
            // the guide shows what the graph can say, also what her settings leave out
            var g = (c with
            {
                IobGraph = true,
                PumpLine = true,
                SetTime = true,
                Reservoir = true,
                Battery = true,
                Pump = c.Pump with
                {
                    Line = [.. PumpLook.LineDefaults, FloorKind.Holding],
                    Bands = PumpBands.Defaults.ToValueSet(),
                },
            }).GraphStyle(hours);
            return st with { Graph = g with { Side = side, Marks = PumpLook.Marks(g.Marks, pump) } };
        };

    /// <summary>Active insulin every 5 min over the last <paramref name="hours"/>: a bolus's rise and fall over a low
    /// automatic floor.</summary>
    static ValueList<IobPoint> IobOf(int hours) =>
    [
        .. Enumerable.Range(0, hours * 12 + 1).Select(i =>
        {
            var t = Ago((hours * 12 - i) * 300L);
            var given = Ago(150 * 60);
            var since = Math.Max(t - given, 0) / 3600.0;
            var bolus = t >= given ? 4 * since * Math.Exp(1 - since * 1.4) * 0.9 : 0;
            return new IobPoint(t, 0.6 + 0.3 * Math.Sin(i / 7.0) + bolus);
        }),
    ];

    static FloorSegment Floor(FloorKind kind, long from, long to) => new(kind, Ago(from), Ago(to), Icon: true);

    static Example ExampleOf(string id)
    {
        switch (id)
        {
            // the rules
            case "rule-pill":
                return new(Readings(64, -1.2))
                {
                    Alerts = new CardAlerts(status: new AlertStatus.Needed(AlertStatus.Side.Low)),
                };
            case "rule-colour": return new(Readings(212, 1.1));
            case "rule-ring":
                return new(Readings(124))
                {
                    Pump = PumpOf(states:
                    [
                        StateOf(OverrideKind.Less, since: 1800, end: 3600, name: "Exercise"),
                        StateOf(OverrideKind.Limited, since: 2100),
                    ]),
                    Style = SlotsOnly(),
                };
            case "rule-fill": return new(Readings(124)) { Pump = PumpOf(6.2, 1.1), Style = SlotsOnly() };
            case "rule-octagon":
                return new(Readings(124))
                {
                    Pump = PumpOf(
                        0.9, 0, PumpFlow.Paused, states: [StateOf(OverrideKind.Paused, since: 900, end: 2700)]),
                    Style = SlotsOnly(),
                };

            // the value and its arrow
            case "value": return new(Readings(118, 0.1));
            case "arrow": return new(Readings(168, 2.4));
            case "late": return new(Readings(142, -0.6, ageS: 180));
            case "old": return new(Readings(131, -0.4, ageS: 540));
            case "no-readings": return new(Readings(126, 0, ageS: 1800));

            // beside the value
            case "metric-tir":
                return new(Readings(132, lo: 60, hi: 215)) { Style = SlotsOnly(new RingSpec(86_400, Marks: false)) };
            case "metric-gmi":
                return new(Readings(132, days: 15, lo: 80, hi: 215))
                {
                    Style = SlotsOnly(new RingSpec(14 * 86_400, Kind: SlotKind.Gmi)),
                };
            case "metric-average":
                return new(Readings(132, lo: 80, hi: 215))
                {
                    Style = SlotsOnly(new RingSpec(86_400, Kind: SlotKind.Average)),
                };
            case "metric-cv":
                return new(Readings(132, lo: 80, hi: 215))
                {
                    Style = SlotsOnly(new RingSpec(86_400, Kind: SlotKind.Cv)),
                };
            case "metric-iob": return new(Readings(124)) { Pump = PumpOf(2.4, 0.6), Style = SlotsOnly() };
            case "metric-last":
                {
                    GraphMark rapid = MarkOf("i", "rapid", 4.5, 2400), carbs = MarkOf("c", "carbs", 45, 2400);
                    return new(Readings(146, -0.8))
                    {
                        Marks = [rapid, carbs],
                        Alerts = Mutes(rapid, carbs) with
                        {
                            Last = new LastTreatment.Info(
                                rapid, rapid.T + 3 * 3600, new LastTreatment.Companion(carbs, null)),
                        },
                        Style = (st, _) => st with { Rings = [], Last = true },
                    };
                }

            // the active-insulin shape
            case "shape-rate": return new(Readings(124)) { Pump = PumpOf(1.1, 1.6), Style = SlotsOnly() };
            case "shape-holding":
                return new(Readings(88, -0.6)) { Pump = PumpOf(0.7, 0, PumpFlow.Holding), Style = SlotsOnly() };
            case "metric-bolus":
                return new(Readings(150))
                {
                    Pump = Alone(PumpOf(states: [StateOf(OverrideKind.Bolus)], bolus: new PumpCard.BolusNow(3, 6.5))),
                    Style = SlotsOnly(),
                };
            case "shape-stopped":
                return new(Readings(158, 0.6))
                {
                    Pump = PumpOf(
                        1.8, 0, PumpFlow.Stopped, states: [StateOf(OverrideKind.Stopped, since: 900)],
                        alarm: AlarmKind.Occlusion),
                    Style = SlotsOnly(),
                };
            case "shape-old": return new(Readings(124)) { Pump = PumpOf(ageS: 1320), Style = SlotsOnly() };

            // what the pump is giving, alone beside the glucose
            case "metric-extended":
                return new(Readings(150))
                {
                    Pump = Alone(PumpOf(
                        states: [StateOf(OverrideKind.Extended, end: 3720)],
                        extended: new PumpCard.ExtendedNow(Now + 3720, 7200, 1.6))),
                    Style = SlotsOnly(),
                };

            // the chart
            case "chart-readings": return new(Readings(142, 0.3, lo: 62, hi: 205)) { Style = ChartOf(6) };
            case "chart-column": return new(Readings(142, 0.3, lo: 62, hi: 205)) { Style = ChartOf(6, side: true) };
            case "chart-treatments":
                {
                    GraphMark[] marks =
                        [MarkOf("i", "rapid", 4.5, 5400), MarkOf("c", "carbs", 45, 5100), MarkOf("l", "long", 14, 9000)];
                    return new(Readings(176, 0.4, lo: 95, hi: 190, periodH: 4))
                    {
                        Marks = [.. marks],
                        Alerts = Mutes(marks),
                        Style = ChartOf(3),
                    };
                }
            // the pump on the chart
            case "chart-insulin":
                {
                    var bolus = MarkOf("i", "rapid", 5, 9000);
                    return new(Readings(150, -0.6, lo: 100, hi: 190, periodH: 5))
                    {
                        Marks = [bolus],
                        Alerts = Mutes(bolus),
                        Pump = PumpOf(2.1, chart: new PumpChart { Iob = IobOf(4) }),
                        Style = ChartOf(4, pump: true),
                    };
                }
            case "chart-floor":
                return new(Readings(96, -0.4, lo: 70, hi: 150, periodH: 5))
                {
                    Pump = PumpOf(0.6, 0, PumpFlow.Holding, chart: new PumpChart
                    {
                        Iob = IobOf(4),
                        Floor =
                        [
                            Floor(FloorKind.Paused, 13_200, 11_400), Floor(FloorKind.Holding, 7_800, 6_000),
                            Floor(FloorKind.Less, 4_200, 1_500),
                        ],
                    }),
                    Style = ChartOf(4, pump: true),
                };
            case "chart-bands":
                return new(Readings(132, 0.2, lo: 80, hi: 170, periodH: 5))
                {
                    Pump = PumpOf(chart: new PumpChart
                    {
                        Iob = IobOf(4),
                        Floor = [Floor(FloorKind.Paused, 12_600, 10_200), Floor(FloorKind.Less, 6_000, 2_400)],
                        States =
                        [
                            new StateSpan(FloorKind.Paused, Ago(12_600), Ago(10_200)),
                            new StateSpan(FloorKind.Less, Ago(6_000), Ago(2_400)),
                        ],
                    }),
                    Style = ChartOf(4, pump: true),
                };
            default: throw new ArgumentException($"no guide example {id}", nameof(id));
        }
    }
}

/// <summary>What Swift keeps in <c>Guide.Part</c>.</summary>
public static class GuideParts
{
    public static string Raw(this Guide.Part p) => p.RawValue;

    extension(Guide.Part p)
    {
        /// <summary>One symbol alone, with a name and a row of its own.</summary>
        public bool Symbol => p is not (Guide.Part.Value or Guide.Part.Slots or Guide.Part.Graph);

        /// <summary>The card part it is drawn from; null = the renderer draws it without a card.</summary>
        internal CardPart? Card => p switch
        {
            Guide.Part.Value => CardPart.Value,
            Guide.Part.Slots or Guide.Part.Metric => CardPart.Slots,
            Guide.Part.Graph => CardPart.Graph,
            _ => null,
        };
    }
}
