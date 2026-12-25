// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using System.Text.Json.Serialization;
using Sukrara.Core;

namespace Sukrara.Graph;

// MARK: - Style (Style.swift)

/// <summary>Colours (same hex values as GraphPalette.kt).</summary>
internal sealed record GraphPalette(
    bool Dark, Color Bg, Color Ink, Color InkSoft, Color Grid, Color VeryLow, Color Low, Color Tight, Color Target,
    Color High, Color VeryHigh, Color ExtremelyHigh)
{
    /// <summary>How strong the chart's decoration is (grid, dashed 54/250 lines, the in-range band): 1 normally. A
    /// tinted widget shows the card as one ink whose strength is each pixel's brightness × opacity
    /// (<c>GlucoseCard.TintedMask</c>), so a faint grey line would come out as strong as the value;
    /// <see cref="Tinted"/> lowers it.</summary>
    public double Decor { get; init; } = 1;

    /// <summary>Tinted rendering: one ink, no hue, so dark text on a filled pill would come out as solid as the pill.
    /// With it the text and icons on filled shapes are cut out of them instead (transparent), and the
    /// "background-coloured" gaps are cut too.</summary>
    public bool Knockout { get; init; }

    /// <summary>For the tinted rendering modes, on the dark palette (light inks on clear:
    /// <c>GlucoseCard.TintedMask</c>). </summary>
    public GraphPalette Tinted() => this with { Decor = 0.25, Knockout = true };

    public Color Of(Band b) => b switch
    {
        Band.VeryLow => VeryLow,
        Band.Low => Low,
        Band.Tight => Tight,
        Band.Target => Target,
        Band.High => High,
        _ => VeryHigh,
    };

    /// <summary>The colour of a glucose value: its band's, or <c>ExtremelyHigh</c> from <c>Bands.ExtremelyHigh</c> up.
    /// </summary>
    public Color At(Bands b, double mgdl) => mgdl >= b.ExtremelyHigh ? ExtremelyHigh : Of(b.Of(mgdl));

    public static Color Hex(uint v) => Color.Hex(v);

    public static readonly GraphPalette DarkPalette = new(
        Dark: true, Bg: Hex(0x1C1C1E), Ink: Hex(0xF2F2F2), InkSoft: Hex(0xA3A3A8), Grid: Hex(0x3A3A3E),
        VeryLow: Hex(0xC2413B), Low: Hex(0xF0524F), Tight: Hex(0x3DD47A), Target: Hex(0x8CC63F), High: Hex(0xF5A524),
        VeryHigh: Hex(0xFF7A45), ExtremelyHigh: Hex(0xE35BD0));

    public static readonly GraphPalette LightPalette = new(
        Dark: false, Bg: Hex(0xFFFFFF), Ink: Hex(0x1C1C1E), InkSoft: Hex(0x6B6B70), Grid: Hex(0xDADADF),
        VeryLow: Hex(0xB3261E), Low: Hex(0xD92D2A), Tight: Hex(0x17A34A), Target: Hex(0x6E9E1E), High: Hex(0xD97706),
        VeryHigh: Hex(0xC2410C), ExtremelyHigh: Hex(0xA3238F));

    public static GraphPalette Of(bool dark) => dark ? DarkPalette : LightPalette;

    /// <summary>On the panel's recessed module (black 18 % / white 50 % over the menu material) the grid is one step
    /// stronger; with Increase Contrast the secondary ink and the grid are stronger again (the module gets an outline).
    /// </summary>
    public GraphPalette OnModule(bool contrast) => (Dark, contrast) switch
    {
        (true, false) => this with { Grid = Hex(0x4A4A4F) },
        (false, false) => this with { Grid = Hex(0xC8C8CE) },
        (true, true) => this with { Grid = Hex(0x7C7C82), InkSoft = Hex(0xD8D8DC) },
        (false, true) => this with { Grid = Hex(0x8A8A90), InkSoft = Hex(0x3C3C40) },
    };
}

/// <summary>Swift's <c>ClosedRange&lt;Double&gt;</c>: both ends belong to it.</summary>
public readonly record struct ClosedRange(double LowerBound, double UpperBound)
{
    public bool Contains(double x) => x >= LowerBound && x <= UpperBound;
}

/// <summary>A chart scrolled through time (the panel; the other surfaces can't scroll): the window ends at <c>End</c>
/// (at most now) instead of now. GlucoseGraph.kt <c>ChartView</c>.</summary>
/// <param name="End">Where the window ends, epoch seconds.</param>
/// <param name="Y">The y range to draw while the surface animates it towards the window's own
/// (<c>GlucoseCard.YRange</c>; null = the window's own).</param>
/// <param name="Now">The "Now" pill's visibility 0…1 (0 = none).</param>
/// <param name="PlotInset">The plot's bottom, pt above the chart's bottom, while the surface eases it (null = the
/// layout's, "chart.plot.natural").</param>
/// <param name="Span">The window's length while the surface is zoomed (<c>MinSpan</c>…<c>MaxSpan</c>; null = the
/// place's "time shown", <c>GraphStyle.Window</c>).</param>
public sealed record ChartView(
    double End, ClosedRange? Y = null, double Now = 0, double? PlotInset = null, double? Span = null)
{
    /// <summary>The narrowest and widest window a pinch zooms to (GlucoseGraph.kt <c>ChartView.MIN_SPAN_S</c> /
    /// <c>MAX_SPAN_S</c>).</summary>
    public const double MinSpan = 2 * 3600, MaxSpan = 31 * 86400;
}

internal sealed record GraphStyle
{
    public double Window { get; init; } = 12 * 3600;
    public Bands Bands { get; init; } = new();
    /// <summary>The time in range beside the graph: the distribution dots and the % labels.</summary>
    public bool Side { get; init; } = true;
    /// <summary>The crown over a perfect 100 in the % column (<c>GraphConfig.ColumnCrown</c>).</summary>
    public bool Crown { get; init; } = true;
    public bool AxisLabels { get; init; } = true;
    public bool Treatments { get; init; } = true;
    /// <summary>Extra dashed lines, mg/dL (<c>GraphConfig.Lines</c>).</summary>
    public ValueList<int> Lines { get; init; } = GraphConfig.DefaultLines;
    /// <summary>Hours between the vertical lines, at least (<c>GraphConfig.GridHours</c>); 0 = none (the time labels
    /// stay). </summary>
    public int GridHours { get; init; } = 1;
    /// <summary>Which parts of each treatment kind show: point, mute line, amount, time (<c>GraphConfig.Marks</c>).
    /// </summary>
    public MarkShow Marks { get; init; } = MarkShow.Defaults;
    /// <summary>The unit the range labels on the right are written in (the card's <c>CardStyle.Unit</c>; the lines stay
    /// at mg/dL).</summary>
    public GlucoseUnit Unit { get; init; } = GlucoseUnit.Mgdl;
    /// <summary>The language the chart's words are drawn in (the labels' times, the Now pill).</summary>
    public CardWords Words { get; init; } = CardWords.En;
    /// <summary>A pump card's active insulin graph under the plot (<c>graph.iob</c>).</summary>
    public bool PumpArea { get; init; } = true;
    /// <summary>The statuses on its pump status line (<c>pump.line</c>, <c>pump.lineKinds</c>); empty = no
    /// line.</summary>
    public IReadOnlySet<FloorKind> PumpLine { get; init; } = PumpLook.LineDefaults;
    /// <summary>Those that also shade the plot, while they are on the line (<c>pump.bands</c>). Android
    /// <c>GraphStyle.pumpBands</c>.</summary>
    public IReadOnlySet<FloorKind> PumpBands { get; init; } = Sukrara.Graph.PumpBands.Defaults;
    /// <summary>The parts whose time left stands beside the graph (<c>graph.setTime</c>, <c>graph.reservoir</c>,
    /// <c>graph.battery</c>).</summary>
    public IReadOnlySet<PartKind> PumpParts { get; init; } =
        (ValueSet<PartKind>)[PartKind.Site, PartKind.Insulin, PartKind.Battery, PartKind.Controller];
    /// <summary>What the reservoir's and the battery's say (<c>pump.reservoirFormat</c>, <c>pump.batteryFormat</c>).
    /// </summary>
    public BadgeFormat PumpReservoir { get; init; } = BadgeFormat.Both;
    public BadgeFormat PumpBattery { get; init; } = BadgeFormat.Both;
}

/// <summary>Which parts of each kind's marks the chart draws (Settings › Graph › Treatments on the graph; schema
/// <c>graph.marks</c>, mirrored): per kind (<c>Kinds</c>) the point (marker), the mute line, the amount label and the
/// time label (<c>AllParts</c>), only those the kind has (<c>Parts</c>: long-acting mutes nothing, a note has only its
/// marker). The defaults are the schema's <c>markDefault.*</c> (carbs: the point only, the user 2026-10-21). Android
/// <c>MarkShow</c> (TreatmentMarks.kt). Stored as its text (the widget snapshot too).</summary>
[JsonConverter(typeof(MarkShowJson))]
public sealed partial class MarkShow : IEquatable<MarkShow>
{
    internal const string Point = "point", Line = "line", Amount = "amount", Time = "time";
    internal static ValueList<string> Kinds => MarkSchema.Kinds;
    internal static ValueList<string> AllParts => MarkSchema.Parts;

    /// <summary>The parts kind <paramref name="k"/> has, in <c>AllParts</c> order.</summary>
    internal static ValueList<string> Parts(string k) => MarkSchema.PartsOf.GetValueOrDefault(k) ?? [];

    readonly Dictionary<string, HashSet<string>> on;

    MarkShow(Func<string, IEnumerable<string>?> parts) =>
        on = Kinds.ToDictionary(k => k, k => Parts(k).Intersect(parts(k) ?? []).ToHashSet());

    public static readonly MarkShow Defaults = new(k => MarkSchema.DefaultsOf.GetValueOrDefault(k));

    /// <summary>Every part of every kind (the look before the setting existed).</summary>
    public static readonly MarkShow All = new(Parts);

    internal bool Has(string k, string part) => on.TryGetValue(k, out var p) && p.Contains(part);

    /// <summary>Anything of <paramref name="k"/> shows.</summary>
    internal bool Any(string k) => on.TryGetValue(k, out var p) && p.Count > 0;

    /// <summary>A label part (amount or time) of <paramref name="k"/> shows.</summary>
    internal bool Label(string k) => Has(k, Amount) || Has(k, Time);

    /// <summary>The same without any label (a chart too long for them: <c>GlucoseGraph.LabelsMaxS</c>).</summary>
    internal MarkShow WithoutLabels() => new(k => on.GetValueOrDefault(k)?.Where(p => p is not (Amount or Time)));

    internal MarkShow With(string k, string part, bool v) => new(kind =>
    {
        var p = on.GetValueOrDefault(kind) ?? [];
        return kind != k ? p : v ? p.Append(part) : p.Where(x => x != part);
    });

    /// <summary>"rapid:point+line+amount+time,long:point+amount+time,carbs:point,note:point" (the stored and wire
    /// form). </summary>
    internal string Text =>
        string.Join(",", Kinds.Select(k => $"{k}:{string.Join("+", Parts(k).Where(p => Has(k, p)))}"));

    /// <summary><c>Text</c> back; a kind missing from it (or null) keeps its default, unknown parts are
    /// dropped.</summary>
    internal static MarkShow Parse(string? text)
    {
        if (string.IsNullOrWhiteSpace(text)) return Defaults;
        var got = new Dictionary<string, List<string>>();
        foreach (var e in text.Split(','))
        {
            var kv = e.Split(':', 2);
            if (kv.Length == 2) got[kv[0].Trim()] = [.. kv[1].Split('+').Select(p => p.Trim())];
        }
        return new MarkShow(k => got.TryGetValue(k, out var p) ? p : MarkSchema.DefaultsOf.GetValueOrDefault(k));
    }

    public bool Equals(MarkShow? other) => other is not null && Text == other.Text;
    public override bool Equals(object? obj) => Equals(obj as MarkShow);
    public override int GetHashCode() => Text.GetHashCode(StringComparison.Ordinal);
    public static bool operator ==(MarkShow? a, MarkShow? b) => a?.Equals(b) ?? b is null;
    public static bool operator !=(MarkShow? a, MarkShow? b) => !(a == b);
    public override string ToString() => Text;

    internal sealed class MarkShowJson : JsonConverter<MarkShow>
    {
        public override MarkShow Read(ref Utf8JsonReader reader, Type type, JsonSerializerOptions options) =>
            Parse(reader.GetString());

        public override void Write(Utf8JsonWriter writer, MarkShow value, JsonSerializerOptions options) =>
            writer.WriteStringValue(value.Text);
    }
}

/// <summary>What a metric beside the glucose shows (investigation 18): a pump's active insulin (<c>Iob</c>: always now,
/// its window 0), a time-in-range ring or one of the report's numbers.</summary>
public enum SlotKind
{
    [Raw("IOB")] Iob,
    [Raw("TIR")] Tir,
    [Raw("GMI")] Gmi,
    [Raw("AVERAGE")] Average,
    [Raw("CV")] Cv,
}

public static class SlotKinds
{
    public static string Raw(this SlotKind k) => k.RawValue;
    public static SlotKind? Of(string? raw) => SlotKind.FromRawValue(raw);
}

/// <summary>How long the last treatment shows after its time (<c>graph.lastRapidHours</c>,
/// <c>graph.lastCarbsHours</c>), seconds: rapid insulin, and carbs at most (a small amount shows for less). Slots.kt
/// <c>LastShown</c>.</summary>
public sealed record LastShown(double Rapid, double Carbs)
{
    public LastShown() : this(SettingsSpec.RapidHours.Default * 3600, SettingsSpec.CarbsHours.Default * 3600) { }
}

/// <summary>One metric beside the glucose (Settings › Metrics): its kind, window and, for a ring, which range its
/// centre counts. <c>Faded</c> = dimmed wherever it isn't the main one.</summary>
/// <param name="Window">Its period, seconds.</param>
/// <param name="Order">A ring's segment order (the app-wide <c>ringOrder</c>).</param>
/// <param name="Marks">Whether the ring wears its <c>TirMark</c> (<c>GraphConfig.RingMarks</c>).</param>
public sealed record RingSpec(
    double Window, TirRange Range = TirRange.InRange, SlotKind Kind = SlotKind.Tir, bool Faded = true,
    ValueList<Band>? Order = null, bool Marks = true)
{
    public ValueList<Band> Order { get; init; } = Order ?? RingOrder.Default;

    /// <summary>Active insulin as a metric: always now, never dimmed.</summary>
    public static readonly RingSpec Insulin = new(0, Kind: SlotKind.Iob, Faded: false);
}

/// <summary>The doctor's report numbers for one window (GlucoseMetrics.kt): time in the five ranges, time-weighted mean
/// and SD, CV, GMI.</summary>
internal sealed record GlucoseMetrics(TimeInRange Tir, double Mean, double Sd, int Readings)
{
    public double Cv => Mean > 0 ? Sd / Mean * 100 : 0;
    /// <summary>Glucose Management Indicator, % (Bergenstal 2018).</summary>
    public double Gmi => 3.31 + 0.02392 * Mean;
    public double GmiMmolMol => (Gmi - 2.152) * 10.929;
    public bool Empty => Readings == 0;

    public static GlucoseMetrics Of(IReadOnlyList<GraphReading> all, double from, double to, Bands bands)
    {
        var rs = GlucoseStats.Window(all, from, to);
        var w = GlucoseStats.Weights(rs, to);
        var tir = GlucoseStats.TimeInRange(rs, w, to - from, bands);
        double total = 0, sum = 0, variance = 0;
        foreach (var x in w) total += x;
        if (total <= 0) return new GlucoseMetrics(tir, 0, 0, 0);
        for (var i = 0; i < rs.Count; i++) sum += rs[i].Sgv * w[i];
        var mean = sum / total;
        for (var i = 0; i < rs.Count; i++)
        {
            var d = rs[i].Sgv - mean;
            variance += d * d * w[i];
        }
        return new GlucoseMetrics(tir, mean, Math.Sqrt(variance / total), rs.Count);
    }
}

/// <summary>The international consensus targets (Battelino 2019) LibreView prints as "Goals for type 1 and type 2
/// diabetes".</summary>
internal enum Goal { VeryHigh, Above, InRange, Below, VeryLow, Average, Gmi, Cv }

/// <summary>The goals' texts and verdicts (Swift keeps them in the enum).</summary>
internal static class Goals
{
    extension(Goal)
    {
        public static double MinCoverage => 0.70;
    }

    public static string Text(this Goal goal) => goal switch
    {
        Goal.VeryHigh => "< 5%",
        Goal.Above => "< 25%",
        Goal.InRange => "> 70%",
        Goal.Below => "< 4%",
        Goal.VeryLow => "< 1%",
        Goal.Average => "< 154 mg/dL",
        Goal.Gmi => "< 7%",
        _ => "≤ 36%",
    };

    public static bool Met(this Goal goal, GlucoseMetrics m) => goal switch
    {
        Goal.VeryHigh => m.Tir.VeryHigh < 0.05,
        Goal.Above => m.Tir.Above < 0.25,
        Goal.InRange => m.Tir.InRange > 0.70,
        Goal.Below => m.Tir.Below < 0.04,
        Goal.VeryLow => m.Tir.VeryLow < 0.01,
        Goal.Average => m.Mean < 154,
        Goal.Gmi => m.Gmi < 7.0,
        _ => m.Cv <= 36.0,
    };

    /// <summary>For the time-in-range goals: whether a share (0…1) meets it; null for the goals that aren't a share.
    /// </summary>
    public static bool? MetShare(this Goal goal, double x) => goal switch
    {
        Goal.VeryHigh => x < 0.05,
        Goal.Above => x < 0.25,
        Goal.InRange => x > 0.70,
        Goal.Below => x < 0.04,
        Goal.VeryLow => x < 0.01,
        _ => null,
    };
}

/// <summary>A time share as the number of a percentage, without the "%": "64", "5.2", "70.2" (ShareText in
/// GlucoseMetrics.kt, cases in contracts/graph/share). Whole percent from 10 %, one decimal under 10 %, and more
/// decimals (up to two) whenever rounding would put the number on the other side of its goal than the value or show
/// "100" for a share that isn't all (100 is the crown's number, TirMark); a non-zero share too small to show is
/// "&lt;0.1", one too close to all "&gt;99.9", none at all "0" (never "0.0": a figure with a decimal beside the value
/// can be read as a glucose value). Without a culture the separator is ".".</summary>
internal static class ShareText
{
    static string Format(double x, Func<double, bool>? met, CultureInfo? locale)
    {
        if (x <= 0) return "0";
        double Shown(int d)
        {
            var k = Math.Pow(10, d + 2);
            return Num.Rounded(x * k) / k;
        }
        var culture = locale ?? CultureInfo.InvariantCulture;
        var d = x < 0.095 ? 1 : 0;
        // more decimals while rounding crosses the goal, or turns a share that isn't all into "100" (the crown's
        // number)
        while (d < 2 && (met != null && met(Shown(d)) != met(x) || x < 1 && Shown(d) >= 1)) d++;
        if (Shown(d) == 0) return "<" + 0.1.ToString("F1", culture);
        if (x < 1 && Shown(d) >= 1) return ">" + 99.9.ToString("F1", culture);
        return (Shown(d) * 100).ToString(d == 0 ? "F0" : d == 1 ? "F1" : "F2", culture);
    }

    public static string Of(double x, Goal? goal = null, CultureInfo? locale = null) =>
        Format(x, goal is { } g ? y => g.MetShare(y) ?? true : null, locale);

    /// <summary>A time-in-range ring's number: whole percent only, never decimals (the owner, #297), with 100 only for
    /// all of it (the crown's number) and 0 only for none, so a share that rounds to either shows 99 or 1. The ring's
    /// mark rounds the same way (<see cref="TirMark"/>: 94.6 shows 95). contracts/graph/mark.</summary>
    public static string Whole(double x) =>
        x <= 0 ? "0" : x >= 1 ? "100"
        : Math.Min(99, Math.Max(1, Num.Int(x * 100))).ToString(CultureInfo.InvariantCulture);

    /// <summary>Coverage against the report's 70 % (the "only … % has data" note).</summary>
    public static string Coverage(double x, CultureInfo? locale = null) =>
        Format(x, y => y >= Goal.MinCoverage, locale);
}

/// <summary>The panel card's pump motion (docs/54 G7; Android <c>CardMotion</c>'s pump part), paint only: the card is
/// drawn as it is now, with what changed moving there from <c>From</c> (the pump card before the change) as <c>T</c>
/// goes 0 → 1 (the panel's spring, <c>Glide</c>): the active-insulin number counts and the fill and the point ease with
/// it; a state slot whose end appeared or went morphs between ring and square; a slot entering grows in, one leaving
/// shrinks away where it was, the slots that stay slide to their new place. The renderer decides the layout of both
/// ends exactly as it always does; <c>T</c> only blends them.</summary>
public sealed record CardMotion(PumpCard? From, double T)
{
    public double T { get; init; } = Math.Min(Math.Max(T, 0), 1);

    /// <summary><paramref name="a"/> → <paramref name="b"/> at <c>T</c> (either missing:
    /// <paramref name="b"/>).</summary>
    internal double? Mix(double? a, double? b) => a is { } x && b is { } y ? x + (y - x) * T : b;
}

/// <summary>What a whole glucose card shows: value header and/or chart, the metrics beside the glucose (main first)
/// with the temporary ones (<see cref="MetricPlaces"/>) and the status badge under the value (<c>Badge</c>).</summary>
internal sealed record CardStyle
{
    public GraphStyle? Graph { get; init; } = new();
    /// <summary>The person's metrics by rank, at most three; with <c>ByPump</c> the ones for a card without active
    /// insulin. </summary>
    public ValueList<RingSpec> Rings { get; init; } = [new(86400), new(7 * 86400)];
    /// <summary>The person chose no metrics: with a pump that sends active insulin it goes first
    /// (<c>Metrics</c>).</summary>
    public bool ByPump { get; init; }
    public bool Value { get; init; } = true;
    /// <summary>The last treatment shows beside the glucose while it is recent (<c>graph.last</c>; how long:
    /// <c>CardAlerts.Last</c>).</summary>
    public bool Last { get; init; }
    /// <summary><i>Metrics shown</i>: at most this many beside the glucose, temporary ones included; room decides the
    /// rest. </summary>
    public int MaxSlots { get; init; } = Slots.MaxCount;
    /// <summary><i>Make them smaller</i> when they don't fit (<c>graph.metricsFit</c>, <see cref="MetricRoom"/>); false
    /// = fewer.</summary>
    public bool Smaller { get; init; }
    /// <summary><i>Main metric</i> on the left, beside the glucose, the others to its right (<c>graph.metricsSide</c>).
    /// </summary>
    public bool MainLeft { get; init; }
    /// <summary><i>Temporary metrics</i> before the main one (<c>graph.temporaryPlace</c>).</summary>
    public bool TemporaryBefore { get; init; }
    /// <summary>The pump's statuses that show beside the glucose (<c>pump.statusMetrics</c>); insulin stopped always
    /// does. </summary>
    public IReadOnlySet<OverrideKind> PumpStatuses { get; init; } = PumpLook.StatusOptions.ToValueSet();
    /// <summary>The metrics' share of the row beside the glucose (the settings' pictures give them more).</summary>
    public double SlotShare { get; init; } = MetricRoom.Share;
    public bool Badge { get; init; } = true;
    /// <summary>The sensor life badge beside the arrow and the countdown ring over the main ring (null = nothing
    /// known). </summary>
    public SensorInfo? Sensor { get; init; }
    /// <summary>LibreView's maintenance (<c>CardData.Pause</c>): the value's place and the age pill say it once no
    /// reading has come for 20 min.</summary>
    public CardPause? Pause { get; init; }
    /// <summary>The countdown window: the ring shows in the sensor's last N hours (<c>countdownHours</c>, 1–24, default
    /// 8). </summary>
    public int CountdownHours { get; init; } = SensorLife.DefaultCountdownHours;
    /// <summary>The sensor's time left on this card (<c>GraphConfig.SensorTime</c>); warm-up and ended show regardless.
    /// No default: every place passes its own setting.</summary>
    public required bool SensorTime { get; init; }
    /// <summary>The ranges the value's colour and the slots count in: the user's (<c>GraphConfig.CardStyle</c> sets
    /// them), also on a card without a chart (the value widget used the built-in 180 after the high bound moved,
    /// 2026-10-21). No default, like <c>SensorTime</c>: every place passes the user's (#83).</summary>
    public required Bands Bands { get; init; }
    /// <summary>The unit every number of the card is written in (the user's setting): the value, the chart's range
    /// labels, the spoken sentence (contracts/settings/units.json).</summary>
    public GlucoseUnit Unit { get; init; } = GlucoseUnit.Mgdl;
    /// <summary>The colour the card is drawn on when its surface paints it itself (Android's colourised glucose
    /// notification: its range colour); null = the palette's own surface. Every pill keeps its contrast there
    /// (<see cref="PillContrast"/>).</summary>
    public Color? Ground { get; init; }
    /// <summary>The place around the card already says the value's range in words (a title that names the level alert):
    /// no range word under the value (#26 is met there), the status pill stays.</summary>
    public bool RangeSaid { get; init; }
    /// <summary>How the trend arrow is drawn (<c>GraphConfig.Arrows</c>).</summary>
    public ArrowStyle Arrows { get; init; } = ArrowStyle.Turning;
    /// <summary>The language the card's words are drawn in (the pill, the slots' periods, the value's place); the
    /// chart's are <c>Graph.Words</c>, set together by <see cref="Speaking"/>.</summary>
    public CardWords Words { get; init; } = CardWords.En;
    /// <summary>A pump card's active insulin and state (<c>CardData.Pump</c>): the shape takes the main slot; null = no
    /// pump.</summary>
    public PumpCard? Pump { get; init; }
    /// <summary>The shape's body (<c>pump.shape</c>, Settings › Pump › Shape).</summary>
    public PumpShapeKind PumpShape { get; init; } = PumpShapeKind.Drop;
    /// <summary><i>Scale</i>: what the shape's darkest colour and longest tip mean (<c>pump.scaleAuto</c>).</summary>
    public PumpScale PumpScale { get; init; } = new();
    /// <summary>Her names for the modes (<c>pump.modeNames</c>): a slot shows hers instead of her system's
    /// word.</summary>
    public IReadOnlyDictionary<OverrideKind, string> PumpModeNames { get; init; } =
        ValueMap<OverrideKind, string>.Empty;
    /// <summary>The panel's pump motion while it runs (<see cref="CardMotion"/>, paint only); null = drawn still (every
    /// other surface, reduced motion).</summary>
    public CardMotion? Motion { get; init; }

    /// <summary>The card's metrics by rank for its pump: the person's, or the defaults by the pump (<c>ByPump</c>).
    /// </summary>
    public ValueList<RingSpec> Metrics =>
        (ByPump && Pump?.SendsIob == true ? Rings.Prepend(RingSpec.Insulin) : Rings).Take(Slots.MetricCount)
        .ToValueList();

    /// <summary>This style drawing its words (the card's and its chart's) in <paramref name="w"/>.</summary>
    public CardStyle Speaking(CardWords w) =>
        this with { Words = w, Graph = Graph is { } g ? g with { Words = w } : null };
}

/// <summary>Everything the graph settings decide (the settings' store; the widget gets it in its snapshot).</summary>
public sealed partial record GraphConfig
{
    public Bands Bands { get; init; } = new();
    public int Hours { get; init; } = 12;
    /// <summary>The main, second and third metric (<c>graph.slots</c>); null = not chosen: by the pump
    /// (<see cref="Metrics"/>).</summary>
    public ValueList<RingSpec>? Slots { get; init; }
    /// <summary><i>Metrics shown</i> on this place's cards, 0 to 3 (<c>metricsCount</c>; the widgets' own:
    /// <c>placeMetricsWidget</c>).</summary>
    public int MetricsShown { get; init; } = 3;
    /// <summary><i>Make them smaller</i> when the metrics don't fit (<c>graph.metricsFit</c>): this PC's own.</summary>
    public bool MetricsSmaller { get; init; }
    /// <summary>The main metric beside the glucose, the others to its right (<c>graph.metricsSide</c>).</summary>
    public bool MainLeft { get; init; }
    /// <summary>The temporary metrics before the main one (<c>graph.temporaryPlace</c>).</summary>
    public bool TemporaryBefore { get; init; }
    public TirRange RingRange { get; init; } = TirRange.InRange;
    public ValueList<Band> RingOrder { get; init; } = Sukrara.Graph.RingOrder.Default;
    public bool Side { get; init; } = true;
    /// <summary>The crown over the 100 % beside the chart; the rings' rewards (laurel, flowers, crown).</summary>
    public bool ColumnCrown { get; init; } = true;
    public bool RingMarks { get; init; } = true;
    /// <summary>Extra horizontal lines on the chart, mg/dL (100 by default; the user adds and removes them).</summary>
    public ValueList<int> Lines { get; init; } = DefaultLines;
    /// <summary>Hours between the vertical lines at least (<c>SettingsSpec.GridHours</c>; small charts space them
    /// further apart), 0 = none.</summary>
    public int GridHours { get; init; } = 1;
    /// <summary>The last treatment beside the glucose (on by default) and how long it shows.</summary>
    public bool LastOn { get; init; } = true;
    public LastShown LastShown { get; init; } = new();
    /// <summary>The sensor countdown ring's window, hours (<c>SettingsSpec.CountdownHours</c>; Android: the Sensor
    /// settings).</summary>
    public int CountdownHours { get; init; } = SensorLife.DefaultCountdownHours;
    /// <summary>The sensor's time left on this place's cards (<c>sensorTime</c>; the widgets' own:
    /// <c>widgetSensorTime</c>).</summary>
    public bool SensorTime { get; init; } = true;
    /// <summary>The graph's other parts on this place's cards, each with its switch (<c>graph.iob</c>,
    /// <c>pump.line</c>, <c>graph.setTime</c>, <c>graph.reservoir</c>, <c>graph.battery</c>).</summary>
    public bool IobGraph { get; init; } = true;
    public bool PumpLine { get; init; } = true;
    public bool SetTime { get; init; } = true;
    public bool Reservoir { get; init; } = true;
    public bool Battery { get; init; } = true;
    /// <summary>Per treatment kind: the point, the mute line, the amount and the time label on the chart (carbs: the
    /// point only).</summary>
    public MarkShow Marks { get; init; } = MarkShow.Defaults;
    /// <summary><i>Same as your pump</i> / <i>Same as your sensor's app</i> (<c>glucose.trendSame</c>, mirrored): while
    /// on, the two below wait.</summary>
    public TrendSame TrendSame { get; init; } = TrendSame.Auto;
    /// <summary><i>How the trend is calculated</i> (<c>glucose.trend</c>, mirrored), the person's choice; every arrow
    /// uses <see cref="UsedTrend"/>.</summary>
    public TrendSetting Trend { get; init; } = TrendSetting.OwnStandard;
    /// <summary><i>How the arrow looks</i> (<c>graph.arrowStyle</c>, mirrored, #295), the person's choice; every
    /// surface draws <see cref="DrawnArrows"/>.</summary>
    public ArrowStyle Arrows { get; init; } = ArrowStyle.Standard;
    /// <summary>The readings come from a pump that sends its own arrow (<c>PumpArrows</c>, #289): not a setting, the
    /// source's; set by the app's model.</summary>
    public bool PumpArrows { get; init; }
    /// <summary>The pump's settings (<c>pump.*</c>): the shape, the rate and its scale, the time left's formats, the
    /// mode names, the line.</summary>
    public PumpLook Pump { get; init; } = new();

    /// <summary>Where every arrow takes the trend from (contracts/trend). Read by the one place that works the trend
    /// out (the app's model), not by the renderer.</summary>
    [JsonIgnore]
    public TrendUse UsedTrend => TrendSame.Use(Trend, pump: PumpArrows);

    /// <summary>The look every surface draws.</summary>
    [JsonIgnore]
    public ArrowStyle DrawnArrows => TrendSame.IsOn(pump: PumpArrows) ? ArrowStyle.Same(pump: PumpArrows) : Arrows;

    /// <summary>The three metrics by rank: the person's, else the defaults with or without a pump that sends active
    /// insulin.</summary>
    public ValueList<RingSpec> Metrics(bool sendsIob) => Slots ?? (sendsIob ? PumpSlots : DefaultSlots);

    /// <summary>The card style of a surface with a value: the metrics (the ring settings applied) and the pump's look.
    /// </summary>
    internal CardStyle CardStyle(GraphStyle? graph) => new()
    {
        Graph = graph,
        Rings = (Slots ?? DefaultSlots).Select(r => r with { Range = RingRange, Order = RingOrder, Marks = RingMarks })
            .ToValueList(),
        ByPump = Slots is null,
        Value = true,
        Last = LastOn,
        MaxSlots = Math.Min(Math.Max(MetricsShown, 0), Sukrara.Graph.Slots.MaxCount),
        Smaller = MetricsSmaller,
        MainLeft = MainLeft,
        TemporaryBefore = TemporaryBefore,
        PumpStatuses = Pump.Statuses,
        CountdownHours = CountdownHours,
        SensorTime = SensorTime,
        Bands = Bands,
        PumpShape = Pump.Shape,
        PumpScale = Pump.Scale,
        PumpModeNames = Pump.ModeNames,
    };

    internal static readonly ValueList<int> DefaultLines = [100];

    /// <summary>Without a pump that sends active insulin: the last week, month and day as time in range (#282, #315).
    /// </summary>
    public static readonly ValueList<RingSpec> DefaultSlots =
        [new(7 * 86400, Faded: false), new(30 * 86400), new(86400)];

    /// <summary>With one: active insulin, the last week and month (<c>CardStyle.Metrics</c> makes the same
    /// list).</summary>
    public static readonly ValueList<RingSpec> PumpSlots = [RingSpec.Insulin, DefaultSlots[0], DefaultSlots[1]];

    internal GraphStyle GraphStyle(int? hours = null)
    {
        // the controller phone shows only when low: with the battery it belongs to
        var parts = new List<PartKind>();
        if (SetTime) parts.Add(PartKind.Site);
        if (Reservoir) parts.Add(PartKind.Insulin);
        if (Battery) parts.AddRange([PartKind.Battery, PartKind.Controller]);
        return new GraphStyle
        {
            Window = (hours ?? Hours) * 3600.0,
            Bands = Bands,
            Side = Side,
            Crown = ColumnCrown,
            Lines = Lines,
            GridHours = GridHours,
            Marks = Marks,
            PumpArea = IobGraph,
            PumpLine = PumpLine ? Pump.Line : ValueSet<FloorKind>.Empty,
            PumpBands = Pump.Bands,
            PumpParts = parts.ToValueSet(),
            PumpReservoir = Pump.Reservoir,
            PumpBattery = Pump.Battery,
        };
    }
}
