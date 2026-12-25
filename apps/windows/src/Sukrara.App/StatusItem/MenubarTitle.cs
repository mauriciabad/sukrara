// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The inks of what stands on the taskbar (MenubarTitle.swift): a value out of range in its range's colour on
/// the card (#257), grey when stale or warming up, each with at least <see cref="MinContrast"/> (WCAG 4.5:1) on the bar
/// it's drawn on (#8). A card colour that reads at that on every bar of its kind is used as it is; one that doesn't is
/// taken towards black on a light bar (towards white on a dark one) just far enough: the same hue, a deeper or paler
/// shade.</summary>
static class MenubarInk
{
    public const double MinContrast = 4.5;
    /// <summary>The lightest and darkest a taskbar of each kind gets, plain or over a wallpaper (grey levels, 0–1), and
    /// what the floating glucose stands on.</summary>
    public static readonly ValueList<double> LightBars = [1.0, 0.96, 0.85], DarkBars = [0.0, 0.125, 0.22];

    static readonly Color white = new(1, 1, 1), black = new(0, 0, 0), nearBlack = Color.Hex(0x1B1B1B);

    /// <summary>The bar's own ink, what Windows writes its clock and icons in (the Mac's bar inks a template picture by
    /// itself).</summary>
    public static Color Plain(bool dark) => dark ? white : nearBlack;

    /// <summary>A stale value's, a time left's: not a value of now.</summary>
    public static Color Grey(bool dark) => dark ? Color.Hex(0xA8A8A8) : Color.Hex(0x5F5F5F);

    /// <summary>Black or white, whichever reads better on <paramref name="fill"/>.</summary>
    public static Color On(Color fill) => Contrast(fill, white) >= Contrast(fill, black) ? white : nearBlack;

    /// <summary>The ink of <paramref name="tint"/> on a light or dark bar; null = the bar's own ink (in
    /// range).</summary>
    public static Color? Rgb(MenubarTint tint, bool dark) => tint switch
    {
        MenubarTint.Range r => Readable(Card(r.State, dark), dark),
        MenubarTint.Grey => Grey(dark),
        _ => null,
    };

    /// <summary><paramref name="r"/>'s colour on the card of that appearance.</summary>
    public static Color Card(RangeState r, bool dark) => r.Color(dark);

    /// <summary><paramref name="c"/>, or the nearest shade of it towards black (light bars) / white (dark bars) in 1 %
    /// steps, that reads at <see cref="MinContrast"/> on every bar of that kind.</summary>
    public static Color Readable(Color c, bool dark)
    {
        var bars = dark ? DarkBars : LightBars;
        for (var step = 0; step <= 100; step++)
        {
            var t = step / 100.0;
            var m = dark
                ? new Color(c.R + (1 - c.R) * t, c.G + (1 - c.G) * t, c.B + (1 - c.B) * t)
                : new Color(c.R * (1 - t), c.G * (1 - t), c.B * (1 - t));
            if (bars.All(g => Contrast(m, new Color(g, g, g)) >= MinContrast)) return m;
        }
        return dark ? white : black;
    }

    /// <summary>WCAG relative luminance of an sRGB colour.</summary>
    public static double Luminance(Color c)
    {
        static double Lin(double v) => v <= 0.04045 ? v / 12.92 : Math.Pow((v + 0.055) / 1.055, 2.4);
        return 0.2126 * Lin(c.R) + 0.7152 * Lin(c.G) + 0.0722 * Lin(c.B);
    }

    /// <summary>WCAG contrast ratio of two sRGB colours (1…21).</summary>
    public static double Contrast(Color a, Color b)
    {
        double la = Luminance(a), lb = Luminance(b);
        return (Math.Max(la, lb) + 0.05) / (Math.Min(la, lb) + 0.05);
    }
}

/// <summary>How the value is written (the Mac's <c>MenubarStyle.Value</c>; schema <c>statusbar.macValue</c>).</summary>
enum MenubarValue
{
    /// <summary>Text, and a pill when very low or very high (#258: urgent low and very high; low and high stay text).
    /// </summary>
    Mixed,
    Text, Pill,
}

/// <summary>The pill's corners (the Mac's <c>MenubarStyle.Corners</c>; #258); <c>Round</c> = a capsule: the ends are
/// half circles.</summary>
enum MenubarCorners { Square, Rounded, Round }

/// <summary>What goes beside the value, in the Settings order, the default first (the Mac's <c>MenubarStyle.Trend</c>).
/// The arrow is the value's companion, always right after it; the sparkline (Sukrara Aura's, #219) goes to the left or
/// the right of the value and its arrow. Every layout is a valid one: no builder to get wrong.</summary>
enum MenubarTrend
{
    /// <summary>Value, arrow, sparkline.</summary>
    ArrowSparkRight,
    /// <summary>Sparkline, value, arrow.</summary>
    ArrowSparkLeft,
    Arrow,
    /// <summary>Value, sparkline (with its ray: the trend's angle).</summary>
    SparkRight,
    /// <summary>Sparkline, value.</summary>
    SparkLeft,
}

/// <summary>The Mac's <c>MenubarStyle.Trend.Side</c>.</summary>
enum MenubarSide { Left, Right }

static class MenubarTrends
{
    extension(MenubarTrend t)
    {
        public bool HasArrow => t is MenubarTrend.ArrowSparkRight or MenubarTrend.ArrowSparkLeft or MenubarTrend.Arrow;

        /// <summary>The sparkline's side; null = none.</summary>
        public MenubarSide? Spark => t switch
        {
            MenubarTrend.ArrowSparkRight or MenubarTrend.SparkRight => MenubarSide.Right,
            MenubarTrend.ArrowSparkLeft or MenubarTrend.SparkLeft => MenubarSide.Left,
            _ => null,
        };
    }
}

/// <summary>How the glucose on the taskbar looks (schema <c>statusbar.macValue</c>, <c>statusbar.macPillCorners</c>,
/// <c>statusbar.macColor</c>, <c>statusbar.macTrend</c>): the value as text or a pill, coloured by range or not, the
/// trend as the arrow or a sparkline.</summary>
/// <param name="PumpIob">Active insulin after the value and its trend (<c>pump.iobBeside</c>, "124 2.4u").</param>
sealed record MenubarStyle(
    MenubarValue Value = MenubarValue.Mixed, MenubarCorners Corners = MenubarCorners.Round, bool Color = true,
    MenubarTrend Trend = MenubarTrend.ArrowSparkRight, bool PumpIob = false)
{
    /// <summary>The stored choices (unknown values read as the default).</summary>
    public MenubarStyle(SettingsStoring store) : this(
        MenubarValue.FromRawValue(store.Value(WindowsSettings.MenubarValue)) ?? MenubarValue.Mixed,
        MenubarCorners.FromRawValue(store.Value(WindowsSettings.MenubarPillCorners)) ?? MenubarCorners.Round,
        store.Value(WindowsSettings.MenubarColor),
        MenubarTrend.FromRawValue(store.Value(WindowsSettings.MenubarTrend)) ?? MenubarTrend.ArrowSparkRight,
        BarText.FromStored(store.Value(WindowsSettings.MenubarPumpIob)).Insulin)
    { }

    /// <summary>The ranges the mixed style shows as a pill: the urgent ones.</summary>
    public static readonly ValueSet<RangeState> PillRanges =
        [RangeState.VeryLow, RangeState.VeryHigh, RangeState.ExtremelyHigh];

    /// <summary>Whether a current value in <paramref name="range"/> (null = in range) is a pill.</summary>
    public bool Pill(RangeState? range) => Value switch
    {
        MenubarValue.Text => false,
        MenubarValue.Pill => true,
        _ => range is { } r && PillRanges.Contains(r),
    };
}

/// <summary>The picture beside (or instead of) the value (the Mac's <c>MenubarTitle.Mark</c>).</summary>
abstract record MenubarMark
{
    MenubarMark() { }

    /// <summary>THE card arrow in the <i>Arrow style</i> (<c>GlucoseCard.TrendImage</c>): at the trend's angle, doubled
    /// with its band, or the band's stacked arrows (none when steady; the mark keeps its room so nothing shifts).
    /// </summary>
    public sealed record Arrow(double Rate, int Band, ArrowStyle Arrows = ArrowStyle.Turning) : MenubarMark;
    /// <summary>The "no trend" ring (a value without a rate).</summary>
    public sealed record Ring : MenubarMark;
    /// <summary>A symbol instead of a value (no readings for 20 min, the sensor ended), or beside the warm-up's time
    /// left; by its name on the Mac.</summary>
    public sealed record Symbol(string Name) : MenubarMark;
    public sealed record None : MenubarMark;
}

/// <summary>The value's ink, its colours on each bar: <see cref="MenubarInk"/> (the Mac's <c>MenubarTitle.Tint</c>).
/// </summary>
abstract record MenubarTint
{
    MenubarTint() { }

    /// <summary>The bar's own ink (in range).</summary>
    public sealed record Plain : MenubarTint;
    /// <summary>Out of range: that range's colour on the card.</summary>
    public sealed record Range(RangeState State) : MenubarTint;
    /// <summary>Secondary: a stale value, the warm-up's time left.</summary>
    public sealed record Grey : MenubarTint;
}

/// <summary>What the glucose on the taskbar shows: the value's decision from the one renderer (<c>GlucoseCard.Face</c>,
/// surface <c>MenubarTitle</c>: value, strike when stale, the trend, warm-up / ended / no readings), its range colour
/// (<c>GlucoseCard.Range</c>), the mute bell and the tooltip. It adds no freshness or value logic of its own.</summary>
sealed record MenubarTitle
{
    /// <summary>The whole title as text ("112 ↘", "Warming up 42m", "—"): tests and places that can only write text.
    /// </summary>
    public required string Text { get; init; }
    /// <summary>What is written beside the mark: "112", "42m", or "" when a symbol stands for it.</summary>
    public required string Value { get; init; }
    public MenubarMark Mark { get; init; } = new MenubarMark.None();
    public MenubarTint Tint { get; init; } = new MenubarTint.Plain();
    /// <summary>Struck through and dimmed: the reading is stale (5–20 min old).</summary>
    public bool Strike { get; init; }
    /// <summary>The value cut out of a filled pill (<see cref="MenubarStyle.Pill"/>): a current value only, never a
    /// struck one.</summary>
    public bool Pill { get; init; }
    public MenubarCorners Corners { get; init; } = MenubarCorners.Round;
    /// <summary>The sparkline of the last hours (<c>GlucoseCard.Sparkline</c>; without its ray beside the arrow, which
    /// says it).</summary>
    public MenubarSpark? Spark { get; init; }
    /// <summary>The sparkline goes before the value, else after the value and its arrow.</summary>
    public bool SparkLeft { get; init; }
    /// <summary>Active insulin after the value, its arrow and sparkline (<see cref="MenubarStyle.PumpIob"/>,
    /// <c>GlucoseCard.PumpGlance</c>): "2.4u" in the bar's own ink, struck while the pump data is old, null with none
    /// (off, no pump, lost data).</summary>
    public string? Iob { get; init; }
    /// <summary><see cref="Iob"/> is old: struck through.</summary>
    public bool IobStruck { get; init; }
    /// <summary>The bell with a slash: Mute all or a side's mute is on (the panel says which and until when).</summary>
    public bool Muted { get; init; }
    /// <summary>Narrator's sentence: the renderer's value sentence, then the mute.</summary>
    public required string AccessibilityLabel { get; init; }
    /// <summary>The hover text: when the reading is from (or since when none came), the warm-up's end, the sensor's
    /// end, the Mute all countdown, and how long the sensor is past its end.</summary>
    public required string Tooltip { get; init; }

    /// <summary>The range in the app's language ("Low", "Baja").</summary>
    public static string Word(RangeState r) => r switch
    {
        RangeState.VeryLow => L10n.T("Very low"),
        RangeState.Low => L10n.T("Low"),
        RangeState.High => L10n.T("High"),
        RangeState.VeryHigh => L10n.T("Very high"),
        _ => L10n.T("Extremely high"),
    };

    public const string EndedSymbol = "flag.checkered";
    /// <summary>Beside a warming-up sensor's time left, so "42m" never reads as a value (#27).</summary>
    public const string WarmupSymbol = "hourglass";

    /// <param name="spoken">The renderer's sentence (<c>GlucoseCard.AccessibilityLabel</c>).</param>
    /// <param name="reason">Why there's no value; null = nothing to say.</param>
    public static MenubarTitle Of(
        GlucoseLook look, CardData? data, GraphConfig config, MenubarStyle style, string spoken, AlertUIState alerts,
        string? reason)
    {
        var muted = alerts.MuteAllUntil != null || alerts.Quiets.Any(q => q.Quiet is QuietReason.SideMuted);
        var now = data is { } d ? DateTimeOffset.FromTimeIntervalSince1970(d.Now) : DateTimeOffset.Now;
        var readAt = data?.Latest is { } latest ? Clock.Time(DateTimeOffset.FromTimeIntervalSince1970(latest.T)) : null;
        var t = new MenubarTitle
        {
            Text = GlucoseCard.NoValueText,
            Value = "",
            Strike = look.Strike,
            Corners = style.Corners,
            Muted = muted,
            AccessibilityLabel = look.State == LookState.Value ? spoken : reason ?? spoken,
            Tooltip = "Sukrara",
        };
        switch (look.State)
        {
            case LookState.Value:
                t = OfValue(t, look, data, config, style, readAt, now);
                break;
            case LookState.WarmingUp:
                var waiting = data?.Sensor is { } s && data.Now >= s.WarmupEnd;
                var readyAt = data?.Sensor is { } n
                    ? Clock.Time(DateTimeOffset.FromTimeIntervalSince1970(n.WarmupEnd)) : null;
                t = t with
                {
                    Value = waiting ? L10n.T("Almost ready") : look.Warmup ?? "",
                    Text = L10n.T("Warming up") + (look.Warmup is { } left ? $" {left}" : ""),
                    Mark = new MenubarMark.Symbol(WarmupSymbol),
                    Tint = new MenubarTint.Grey(),
                };
                if (readyAt != null)
                    t = t with
                    {
                        Tooltip = waiting ? L10n.T("Sukrara · waiting for the first reading")
                            : L10n.F($"Sukrara · ready at {readyAt}"),
                    };
                break;
            case LookState.Ended:
                var ended = L10n.T("Sensor ended — replace sensor");
                t = t with
                {
                    Text = L10n.T("Sensor ended"),
                    Mark = new MenubarMark.Symbol(EndedSymbol),
                    Tooltip = ended,
                    AccessibilityLabel = ended,
                };
                break;
            case LookState.NoReadings:
                t = t with { Mark = new MenubarMark.Symbol(GlucoseCard.NoReadingsSymbol) };
                if (readAt == null) break;
                t = t with { Tooltip = L10n.F($"Sukrara · no reading since {readAt}") };
                if (reason == null) t = t with { AccessibilityLabel = L10n.F($"Glucose: no reading since {readAt}") };
                break;
            default:
                t = t with { Value = GlucoseCard.NoValueText, Tooltip = reason ?? t.Tooltip };
                break;
        }
        if (alerts.MuteAllUntil is { } until && MuteCopy.AllLine(until, now) is { } line)
            t = t with { Tooltip = $"{t.Tooltip} · {line}", AccessibilityLabel = $"{t.AccessibilityLabel}. {line}" };
        else if (muted)
            t = t with { AccessibilityLabel = $"{t.AccessibilityLabel}. {L10n.T("Alerts muted")}" };
        // past its end and still sending (#343): the value as any other, and a line of the tooltip of its own
        if (look.PastEnd && data?.Sensor?.PastEnd(latest: data.Latest?.T, now: data.Now) is { } since)
            t = t with
            {
                Tooltip = t.Tooltip + "\n" + L10n.F($"Sensor {since} past its end. Readings can stop at any moment."),
            };
        return t;
    }

    static MenubarTitle OfValue(
        MenubarTitle t, GlucoseLook look, CardData? data, GraphConfig config, MenubarStyle style, string? readAt,
        DateTimeOffset now)
    {
        var value = look.Text ?? GlucoseCard.NoValueText;
        MenubarMark mark = look.Trend switch
        {
            TrendMark.Arrow when look.Rate is { } rate && look.Band is { } band =>
                new MenubarMark.Arrow(rate, band, config.DrawnArrows),
            null => new MenubarMark.None(),
            _ => new MenubarMark.Ring(),
        };
        // the range in words in the tooltip (#26: never by colour alone; Narrator's sentence says it too)
        var range = look.Strike || data is null ? null : GlucoseCard.Range(data, config);
        t = t with
        {
            Value = value,
            Text = look.ArrowText is { } arrow ? $"{value} {arrow}" : value,
            Mark = style.Trend.HasArrow ? mark : new MenubarMark.None(),
            Tint = look.Strike ? new MenubarTint.Grey()
                : range is { } r && style.Color ? new MenubarTint.Range(r) : new MenubarTint.Plain(),
            Pill = !look.Strike && style.Pill(range),
        };
        if (style.Trend.Spark is { } side && data != null && look.Trend is { } trend)
            t = t with
            {
                Spark = MenubarSpark.Of(data, config, trend == TrendMark.Arrow ? look.Rate : null) with
                {
                    Ray = !style.Trend.HasArrow,
                },
                SparkLeft = side == MenubarSide.Left,
            };
        if (readAt != null)
            t = t with
            {
                Tooltip = range is { } named ? L10n.F($"Sukrara · {Word(named)} · reading at {readAt}")
                    : L10n.F($"Sukrara · reading at {readAt}"),
            };
        // its last value once the sensor has ended (#3): the tooltip says so, as the card's pill
        if (look.Ended) t = t with { Tooltip = L10n.T("Sensor ended — replace sensor") };
        // active insulin beside it when chosen: as the card's pump has it, struck when old, gone when lost
        if (style.PumpIob
            && GlucoseCard.PumpGlance(data?.Pump, (long)now.TimeIntervalSince1970) is { Beside: { } iob } g)
            t = t with
            {
                Iob = iob,
                IobStruck = g.Struck,
                Text = $"{t.Text} {iob}",
                AccessibilityLabel = $"{t.AccessibilityLabel}. {g.Spoken}",
            };
        return t;
    }

    /// <summary>A made-up reading of <paramref name="mgdl"/> a minute ago with the last 3 hours leading to it (Sukrara
    /// Aura's made-up hours, SPEC §3), as the taskbar would show it in <paramref name="style"/>: the Settings page's
    /// previews.</summary>
    public static MenubarTitle Sample(
        int mgdl, double rate, GlucoseUnit unit, MenubarStyle style, GraphConfig? config = null,
        DateTimeOffset? now = null)
    {
        var at = (now ?? DateTimeOffset.Now).TimeIntervalSince1970;
        var band = TrendRate.PlainBand(rate);
        var readings = new List<GraphReading>();
        for (var k = 180; k >= 0; k -= 5)
        {
            var v = mgdl - 40 * rate * (1 - Math.Exp(-k / 40.0))
                + 24 * Math.Pow(1 - Math.Exp(-k / 45.0), 2) * Math.Sin(k / 28.0 + 0.6);
            readings.Add(
                new GraphReading(at - 60 - k * 60, k == 0 ? mgdl : Math.Min(400, Math.Max(40, v)), rate, band));
        }
        var data = new CardData { Readings = [.. readings], Now = at };
        return Of(
            GlucoseCard.Face(data, unit, CardSurface.MenubarTitle), data, config ?? new GraphConfig(), style,
            spoken: "", AlertUIState.Idle, reason: null);
    }
}

/// <summary>What the taskbar's sparkline draws: the last 3 hours of readings (and 5 min more), the moment it's drawn
/// for, the range's limits and the trend's rate (null = no trend: no ray, a hollow dot). Only what the line shows, so
/// the title changes only when the line does.</summary>
/// <param name="Ray">The short ray at the trend's angle (off beside the arrow).</param>
sealed record MenubarSpark(ValueList<GraphReading> Readings, double Now, Bands Bands, double? Rate, bool Ray = true)
{
    public static MenubarSpark Of(CardData data, GraphConfig config, double? rate)
    {
        var newest = data.Latest?.T ?? data.Now;
        return new([.. data.Readings.Where(r => newest - r.T <= 185 * 60)], data.Now, config.Bands, rate);
    }
}
