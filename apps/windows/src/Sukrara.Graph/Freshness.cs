// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>How old the latest reading is decides what a surface shows (Freshness.swift; see Freshness.kt for the
/// table). Its rules are <c>Freshness.Of</c>, <c>Freshness.Look</c>… (<see cref="FreshnessRules"/>).</summary>
public enum Freshness { Fresh, Late, Stale, Old, Gone }

/// <summary>What a card WITHOUT a value (graph-only) shows of its data's age, so it never looks current when it isn't
/// (contracts/graph/freshness <c>graph_only</c>; Freshness.kt AgeMark, Mac <c>Freshness.AgeMark</c>): the reading's
/// time at every age, fresh too (a widget that stops redrawing still says when its data is from), then the value's
/// strike and "no readings" steps. <c>None</c> = no label: only a card WITH a value.</summary>
enum AgeMark
{
    None, Time, Dimmed,
    [Raw("no_readings")] NoReadings,
    Face,
}

/// <summary><c>Freshness.TimeText</c>'s three forms ("14:05", "Tue 14:05", "12 Oct"), by their contract names
/// (contracts/graph/freshness <c>times</c>; Freshness.kt TimeKind, Mac <c>Freshness.TimeKind</c>).</summary>
enum TimeKind { Time, Day, Date }

/// <summary>What Swift keeps in <c>Freshness</c>.</summary>
public static class FreshnessRules
{
    const double lateS = 90, staleS = 5 * 60, oldS = 20 * 60, goneS = 3 * 3600;
    // from 12 h TimeText names the day too (a bare clock time could be today's or yesterday's); after 6 days the date
    const double dayS = 12 * 3600, dateS = 6 * 86400;
    const double everyMinS = 60, everyMaxS = 5 * 60;
    const int everyN = 6;

    extension(Freshness)
    {
        internal static double LateS => lateS;
        internal static double StaleS => staleS;
        internal static double OldS => oldS;
        internal static double GoneS => goneS;
        /// <summary>From 12 h <c>TimeText</c> names the day too; after 6 days the date.</summary>
        internal static double DayS => dayS;
        internal static double DateS => dateS;
        /// <summary>How long past its usual time the next reading may arrive before the value turns old (docs/49
        /// timings). </summary>
        internal static double StaleMarginS => 60;
        /// <summary>The cadences counted (<c>Every</c>): from a minute (also a reading with none before it) to 5 min,
        /// over the newest <c>EveryN</c> reading times (Android <c>ReadingCadence</c>).</summary>
        internal static double EveryMinS => everyMinS;
        internal static double EveryMaxS => everyMaxS;
        internal static int EveryN => everyN;

        /// <summary>The age from which a reading is old (contracts/graph/freshness <c>stale</c>, #216): once the next
        /// one is overdue — its source's cadence <paramref name="every"/> (null = not known: a minute) plus how late it
        /// reaches this PC <paramref name="delay"/> plus <c>StaleMarginS</c> — and never before 5 min. A 1-minute
        /// source stays at 5 min (Freshness.kt <c>staleAfterS</c>).</summary>
        public static double StaleAfter(double? every, double delay) =>
            Math.Min(oldS, Math.Max(staleS, (every ?? everyMinS) + delay + 60));

        /// <summary>How often a source's readings come at the newest of <paramref name="times"/> (s, any order), seen
        /// in the readings themselves: the lower middle of the gaps between the newest <c>EveryN</c> distinct times,
        /// within a minute and 5 min; while there are fewer than <c>EveryN</c> times, the source's declared
        /// <paramref name="start"/> when it has one (sources.json <c>start_every_s</c>).</summary>
        internal static double Every(IEnumerable<double> times, double? start = null)
        {
            var ts = times.Distinct().Order().ToList();
            return start is { } s && ts.Count < everyN ? s : EveryOfSorted(ts[Math.Max(0, ts.Count - everyN)..]);
        }

        /// <summary><paramref name="readings"/> sorted by time, each with the age it turns old at
        /// (<c>GraphReading.Stale</c>): its cadence from the reading times at or before it (the first <c>EveryN -
        /// 1</c>: the source's declared <paramref name="start"/>, when it has one), and <paramref name="delay"/>, how
        /// late this PC's source brings them (sources.json <c>delay_s</c>, <c>start_every_s</c>).</summary>
        public static ValueList<GraphReading> WithStale(
            IEnumerable<GraphReading> readings, double delay, double? start = null)
        {
            // one pass in time order (a month of history on every new reading): the newest distinct times so far
            var sorted = readings.OrderBy(r => r.T).ToArray();
            var recent = new List<double>(everyN + 1);
            var seen = 0;
            for (var i = 0; i < sorted.Length; i++)
            {
                var r = sorted[i];
                if (recent.Count == 0 || recent[^1] != r.T)
                {
                    recent.Add(r.T);
                    seen++;
                    if (recent.Count > everyN) recent.RemoveAt(0);
                }
                var stale = Freshness.StaleAfter(seen < everyN && start is { } s ? s : EveryOfSorted(recent), delay);
                if (r.Stale != stale) sorted[i] = r with { Stale = stale };
            }
            return [.. sorted];
        }

        /// <summary>The step of a reading <paramref name="age"/> old that turns old at <paramref name="stale"/>
        /// (<c>GraphReading.Stale</c>).</summary>
        internal static Freshness Of(double? age, double stale = staleS) => age switch
        {
            null => Freshness.Gone,
            <= lateS => Freshness.Fresh,
            { } a when a <= stale => Freshness.Late,
            <= oldS => Freshness.Stale,
            <= goneS => Freshness.Old,
            _ => Freshness.Gone,
        };

        /// <summary>The step of the newest reading <paramref name="latest"/> at <paramref name="now"/> (null = none
        /// yet). </summary>
        internal static Freshness Of(GraphReading? latest, double now) =>
            Freshness.Of(age: now - latest?.T, stale: latest?.StaleAge ?? staleS);

        /// <summary>The next age at which <c>Of</c> or <c>TimeText</c> changes (for a one-shot timer / timeline entry):
        /// else a widget last drawn at 3 h still says "No reading since 7:14" the next morning.</summary>
        internal static double? NextChange(double age, double stale = staleS)
        {
            foreach (var step in (ReadOnlySpan<double>)[lateS, stale, oldS, goneS, dayS, dateS])
                if (step >= age) return step + 1;
            return null;
        }

        /// <summary>When what a reading taken at <paramref name="t"/>, old from <paramref name="stale"/>, looks like
        /// changes next, seen at <paramref name="now"/>; null = never again / no reading.</summary>
        public static double? NextChangeAt(double? t, double now, double? stale = null) =>
            t is { } at ? at + Freshness.NextChange(age: now - at, stale: stale ?? staleS) : null;

        /// <summary><c>NextChangeAt</c> for the newest reading <paramref name="latest"/>.</summary>
        public static double? NextChangeAt(GraphReading? latest, double now) =>
            Freshness.NextChangeAt(latest?.T, now, latest?.StaleAge ?? staleS);

        /// <summary>What every glucose surface shows for the latest reading (<paramref name="sgv"/> at
        /// <paramref name="t"/>, its trend's <paramref name="rate"/> mg/dL/min and <paramref name="band"/>) at
        /// <paramref name="now"/>: the one decision behind the card (the panel, widgets) and the tray icon. Android's
        /// <c>Freshness.look</c> (graph/Freshness.kt) is the same rule; both run contracts/graph/freshness.
        /// <paramref name="warmup"/> = a new sensor's warm-up time left: its own state, before any value.
        /// <paramref name="pastEnd"/> = the sensor is past its end and its readings still come (#343): the value as
        /// always, with the <c>GlucoseLook.PastEnd</c> flag, since whether a reading is valid is the sensor's own call
        /// and the alerts act on it (#3). <paramref name="ended"/> = it has ended: its last value while it is neither
        /// struck nor gone, with the <c>GlucoseLook.Ended</c> flag, then the ended state. Surfaces ask
        /// <c>GlucoseCard.Face</c>. <paramref name="format"/> writes a value in the user's unit (mg/dL by default); LO
        /// / HI outside 40–400 mg/dL. <paramref name="stale"/> = the age it turns old at
        /// (<c>GraphReading.Stale</c>).</summary>
        internal static GlucoseLook Look(
            int? sgv, double? t, double? rate, double now, int? band = null, bool ended = false, bool pastEnd = false,
            string? warmup = null, double stale = staleS, Func<int, string>? format = null)
        {
            var fr = Freshness.Of(age: now - t, stale: stale);
            if (warmup != null) return new GlucoseLook(LookState.WarmingUp, fr) { Warmup = warmup };
            if (ended && (sgv is null || t is null || !fr.ShowValue || fr.Strike))
                return new GlucoseLook(LookState.Ended, fr);
            if (sgv is not { } value || t is null) return new GlucoseLook(LookState.None, fr);
            if (!fr.ShowValue) return new GlucoseLook(LookState.NoReadings, fr);
            return new GlucoseLook(LookState.Value, fr)
            {
                Text = Freshness.ValueText(value, format ?? (v => v.ToString(CultureInfo.InvariantCulture))),
                Strike = fr.Strike,
                Trend = rate != null && !fr.Strike ? TrendMark.Arrow : TrendMark.NoTrend,
                Rate = rate,
                Band = rate is { } r ? band ?? TrendRate.PlainBand(r) : null,
                Ended = ended,
                PastEnd = pastEnd && !ended,
            };
        }

        /// <summary>A value as the card writes it: the number in the user's unit ("112", "6.2"), or LO / HI outside the
        /// sensor's 40–400 mg/dL (graph/Freshness.kt <c>valueText</c>). For a past reading a place shows as it was (the
        /// Treatments window's glucose then); the newest reading's value always comes from <c>GlucoseCard.Face</c>.
        /// </summary>
        public static string ValueText(int sgv, GlucoseUnit unit) => Freshness.ValueText(sgv, v => unit.CardText(v));

        internal static string ValueText(int sgv, Func<int, string> format) =>
            GlucoseRange.IsLo(sgv) ? "LO" : GlucoseRange.IsHi(sgv) ? "HI" : format(sgv);

        /// <summary>"14:05" today and under 12 h old, "Tue 14:05" from 12 h or on another day, "12 Oct" from 6 days
        /// (<c>TimeKindOf</c>); the time in the PC's 12/24-hour setting (<c>Clock</c>). A clock time doesn't
        /// tick.</summary>
        public static string TimeText(double t, double now)
        {
            var d = DateTimeOffset.FromTimeIntervalSince1970(t);
            var culture = CultureInfo.CurrentCulture;
            var local = d.ToLocalTime();
            return Freshness.TimeKindOf(t, now) switch
            {
                TimeKind.Time => Clock.Time(d),
                TimeKind.Day => local.ToString("ddd", culture) + " " + Clock.Time(d),
                _ => local.ToString(MonthFirst(culture) ? "MMM d" : "d MMM", culture),
            };
        }

        /// <summary>Which form <c>TimeText</c> writes for <paramref name="t"/> seen at <paramref name="now"/> (the
        /// Mac's <c>timeKind</c>): the clock time alone while it is today's and at most 12 h old, the day with it from
        /// then or on another day, the date after 6 days. A future time (a sensor's <i>Ready at</i>) is a clock time
        /// unless it falls on another day.</summary>
        internal static TimeKind TimeKindOf(double t, double now, TimeZoneInfo? zone = null)
        {
            DateTime Day(double s) => TimeZoneInfo.ConvertTime(
                DateTimeOffset.FromTimeIntervalSince1970(s), zone ?? TimeZoneInfo.Local).Date;
            var age = now - t;
            if (Day(t) == Day(now) && age <= dayS) return TimeKind.Time;
            return age <= dateS ? TimeKind.Day : TimeKind.Date;
        }
    }

    extension(Freshness fr)
    {
        internal bool ShowValue => fr is Freshness.Fresh or Freshness.Late or Freshness.Stale;
        internal bool ShowTime => fr != Freshness.Fresh;
        internal bool Strike => fr == Freshness.Stale;
        internal bool ShowGraph => fr != Freshness.Gone;

        internal AgeMark AgeMark => fr switch
        {
            Freshness.Fresh or Freshness.Late => AgeMark.Time,
            Freshness.Stale => AgeMark.Dimmed,
            Freshness.Old => AgeMark.NoReadings,
            _ => AgeMark.Face,
        };
    }

    extension(AgeMark mark)
    {
        /// <summary>The chart's opacity while dimmed.</summary>
        internal static double DimAlpha => 0.4;
        internal bool Dims => mark is AgeMark.Dimmed or AgeMark.NoReadings;
    }

    static double EveryOfSorted(List<double> ts)
    {
        if (ts.Count <= 1) return everyMinS;
        Span<double> gaps = stackalloc double[ts.Count - 1];
        for (var i = 0; i < gaps.Length; i++) gaps[i] = ts[i + 1] - ts[i];
        gaps.Sort();
        return Math.Min(everyMaxS, Math.Max(everyMinS, gaps[(gaps.Length - 1) / 2]));
    }

    static bool MonthFirst(CultureInfo c) =>
        c.DateTimeFormat.MonthDayPattern.TrimStart().StartsWith('M');
}

/// <summary>The trend beside a value: the arrow, or <c>NoTrend</c> = no trend to show (no rate, or the value is struck
/// through): a hollow ring of the arrow's size (graph/Freshness.kt TrendMark: a circle has no direction, so it can't
/// read as steady, and unlike the old dot it doesn't look like a speck). Text places write it as
/// <c>TrendMark.Ring</c>.</summary>
public enum TrendMark
{
    Arrow,
    [Raw("none")] NoTrend,
}

static class TrendMarks
{
    extension(TrendMark)
    {
        public static string Ring => "○";
        public static double RingRadius(double size) => size * 0.24;
        public static double RingStroke(double size) => size * 0.11;
    }
}

/// <summary>The trend arrow's one decision (graph/CardModel.kt TrendAngle; contracts/trend <c>bands.json</c>): the
/// drawn arrow turns with the trend's rate, continuously (<c>TrendRate.Deg</c>: flat at 0, vertical from ±3 mg/dL/min),
/// and is doubled with the band (±3); THE text arrow every text place writes (the tray icon's tooltip, alert titles)
/// and the words are the trend's band (Nightscout's ±1 / 2 / 3 with hysteresis). No place maps a rate to an arrow
/// itself.</summary>
public static class TrendAngle
{
    /// <summary>The drawn arrow's rotation in degrees, y-down (negative = up): continuous, ±90 from ±3
    /// mg/dL/min.</summary>
    public static double Deg(double rate) => TrendRate.Deg(rate);

    /// <summary>The band's own angle (0, ±45, ±90; contracts/trend <c>bands.json</c> <c>step</c>), for
    /// <c>ArrowStyle.Stepped</c>.</summary>
    public static double BandDeg(int band) => 0 - Math.Max(-2, Math.Min(2, band)) * 45;

    /// <summary>The drawn arrow's angle in <paramref name="style"/>: <c>Stepped</c> its band's (<c>BandDeg</c>), else
    /// the rate's (<c>Deg</c>).</summary>
    public static double MarkDeg(double rate, int band, ArrowStyle style) =>
        style == ArrowStyle.Stepped ? BandDeg(band) : Deg(rate);

    /// <summary>The arrow is drawn doubled (⇈ / ⇊): band ±3.</summary>
    public static bool IsDouble(int band) => Math.Abs(band) == 3;

    /// <summary>The stacked arrows of a band (<c>ArrowStyle.Stacked</c>, contracts/trend <c>bands.json</c>
    /// <c>stack</c>): how many (0–3), signed up (+) or down (−).</summary>
    public static int Stack(int band) => Math.Max(-3, Math.Min(3, band));

    /// <summary>What the layout report writes for the drawn mark of <paramref name="band"/> in <paramref name="style"/>
    /// ("arrow single", "stacked 2 up", "stepped -45", "stepped 90 double").</summary>
    internal static string LayoutInfo(int band, ArrowStyle style)
    {
        switch (style)
        {
            case ArrowStyle.Turning: return IsDouble(band) ? "arrow double" : "arrow single";
            case ArrowStyle.Stepped:
                var deg = ((int)BandDeg(band)).ToString(CultureInfo.InvariantCulture);
                return $"stepped {deg}{(IsDouble(band) ? " double" : "")}";
            default:
                var n = Stack(band);
                return n == 0 ? "stacked 0" : $"stacked {Math.Abs(n)} {(n > 0 ? "up" : "down")}";
        }
    }

    /// <summary>The text arrow of a band.</summary>
    public static string Symbol(int band) => symbols[Stack(band) + 3];

    static readonly string[] symbols = ["⇊", "↓", "↘", "→", "↗", "↑", "⇈"];

    /// <summary><c>Symbol</c> for a band that may be missing: no trend = the "no trend" ring, as the card draws it.
    /// </summary>
    public static string Text(int? band) => band is { } b ? Symbol(b) : TrendMark.Ring;
}

/// <summary>How the drawn trend arrow looks (schema <c>graph.arrowStyle</c>, #295; graph/CardModel.kt ArrowStyle): only
/// the look, on every surface that draws the arrow. The trend, its band, the words and the text arrows stay the same.
/// Surfaces draw <c>GraphConfig.DrawnArrows</c>: while <i>Same as your pump</i> / <i>Same as your sensor's app</i> is
/// on, theirs. </summary>
public enum ArrowStyle
{
    /// <summary><i>Precise angle</i>: one arrow turning with the rate (<c>TrendAngle.Deg</c>), doubled at ±3.</summary>
    Turning,
    /// <summary><i>45° steps</i> (FreeStyle Libre's look): the arrow at its band's angle (<c>TrendAngle.BandDeg</c>:
    /// flat, ±45°, ±90°), doubled at ±3 like the turning arrow (the Libre has no such level; it keeps "very fast" in
    /// the picture). </summary>
    Stepped,
    /// <summary><i>Number of arrows</i> (MiniMed's look): as many straight arrows as the band (<c>TrendAngle.Stack</c>:
    /// 0–3), up when rising, down when falling, nothing when steady.</summary>
    Stacked,
}

public static class ArrowStyles
{
    public static string Raw(this ArrowStyle a) => a.RawValue;
    public static ArrowStyle? Of(string? raw) => ArrowStyle.FromRawValue(raw);

    extension(ArrowStyle)
    {
        /// <summary>The default (<c>graph.arrowStyle</c>).</summary>
        public static ArrowStyle Standard => ArrowStyle.Turning;

        /// <summary>A stored value; anything else reads as the default (<c>ArrowStyle(stored:)</c>).</summary>
        public static ArrowStyle FromStored(string? raw) => Of(raw) ?? ArrowStyle.Turning;

        /// <summary>The look of the trend's own device: a pump's arrows (MiniMed's), else a sensor's app's (FreeStyle
        /// Libre's).</summary>
        public static ArrowStyle Same(bool pump) => pump ? ArrowStyle.Stacked : ArrowStyle.Stepped;
    }
}

/// <summary>What <see cref="GlucoseLook"/> shows (Mac <c>GlucoseLook.State</c>).</summary>
public enum LookState
{
    Value,
    [Raw("no_readings")] NoReadings,
    None, Ended,
    [Raw("warming_up")] WarmingUp,
}

static class LookStates
{
    /// <summary>The name the layout report uses (Android's enum names).</summary>
    public static string LayoutName(this LookState s) => s.RawValue.ToUpperInvariant();
}

/// <summary><c>Freshness.Look</c>'s answer (graph/Freshness.kt GlucoseLook): the state; for a value its text, whether
/// it's struck through and grey (5–20 min) and its trend (null without a value).</summary>
public sealed record GlucoseLook(LookState State, Freshness Fresh)
{
    public string? Text { get; init; }
    public bool Strike { get; init; }
    public TrendMark? Trend { get; init; }
    /// <summary>While warming up: the time left ("42m").</summary>
    public string? Warmup { get; init; }
    public double? Rate { get; init; }
    /// <summary>The trend's band (-3 … 3), null without a trend: the text arrow, the words and the doubled
    /// arrow.</summary>
    public int? Band { get; init; }
    /// <summary>A sensor's last value once it has ended (#3): the card adds the "Ended · Replace sensor" pill
    /// (<c>StatusBadge.Sensor</c>).</summary>
    public bool Ended { get; init; }
    /// <summary>A value of a sensor past its end that still sends (#343): the card adds the "Replace sensor"
    /// pill.</summary>
    public bool PastEnd { get; init; }
    /// <summary>Where a new sensor is started (<c>SensorInfo.Renew</c>): the ended sensor's pill names it.</summary>
    public SensorRenew Renew { get; init; } = SensorRenew.Here;

    public bool Grey => Strike;
    public bool Shown => State == LookState.Value;

    /// <summary>The trend as text for places that can only write text: the arrow of the band when the card draws one,
    /// the ring when it draws the "no trend" ring, null without a value (graph/Freshness.kt
    /// <c>arrowText</c>).</summary>
    public string? ArrowText => Trend switch
    {
        TrendMark.Arrow => TrendAngle.Text(Band),
        TrendMark.NoTrend => TrendMark.Ring,
        _ => null,
    };

    /// <summary>The symbol for "no readings for 20 min", by its name on the Mac (here Material Symbols sensors_off, as
    /// on Android: <c>SensorBadge.Symbol</c>): the tray icon and the card.</summary>
    internal const string NoReadingsSymbol = "antenna.radiowaves.left.and.right.slash";
}
