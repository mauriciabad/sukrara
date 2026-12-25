// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>A place that can show the card with settings of its own, differing from the panel's (schema
/// <c>graph.hours.place</c>, <c>graph.sensorTime.place</c>, <c>graph.metricsCount.place</c> "places"): the widgets. The
/// panel uses the shared value.</summary>
enum GraphPlace { Widget }

static class GraphPlaces
{
    extension(GraphPlace place)
    {
        public WindowsSettings.Number Hours => WindowsSettings.WidgetHours;
        public SettingSpec<string> Metrics => WindowsSettings.WidgetMetricsCount;
    }
}

/// <summary>A part of the graph with a switch of its own, which the widgets follow unless they have theirs (docs/38;
/// Android <c>GraphPart</c>): what stands under the plot, and the time left beside it.</summary>
enum GraphPart
{
    /// <summary><i>Active insulin graph</i>: the blue area under the plot.</summary>
    Iob,
    /// <summary><i>Pump status line</i>, with its shading.</summary>
    Line,
    Sensor, Set, Reservoir, Battery,
}

static class GraphParts
{
    extension(GraphPart part)
    {
        /// <summary>Its switch among the card's settings.</summary>
        public bool In(GraphConfig g) => part switch
        {
            GraphPart.Iob => g.IobGraph,
            GraphPart.Line => g.PumpLine,
            GraphPart.Sensor => g.SensorTime,
            GraphPart.Set => g.SetTime,
            GraphPart.Reservoir => g.Reservoir,
            _ => g.Battery,
        };

        public GraphConfig Put(GraphConfig g, bool on) => part switch
        {
            GraphPart.Iob => g with { IobGraph = on },
            GraphPart.Line => g with { PumpLine = on },
            GraphPart.Sensor => g with { SensorTime = on },
            GraphPart.Set => g with { SetTime = on },
            GraphPart.Reservoir => g with { Reservoir = on },
            _ => g with { Battery = on },
        };

        /// <summary>The setting when it's this PC's own; null = mirrored, like the card's other looks.</summary>
        public SettingSpec<bool>? Own => part switch
        {
            GraphPart.Iob or GraphPart.Line => null,
            GraphPart.Sensor => WindowsSettings.SensorTime,
            GraphPart.Set => WindowsSettings.SetTime,
            GraphPart.Reservoir => WindowsSettings.Reservoir,
            _ => WindowsSettings.Battery,
        };

        /// <summary>The widgets' own (<see cref="PlaceOverride"/>).</summary>
        public SettingSpec<string> Widgets => part switch
        {
            GraphPart.Iob => WindowsSettings.WidgetIobGraph,
            GraphPart.Line => WindowsSettings.WidgetPumpLine,
            GraphPart.Sensor => WindowsSettings.WidgetSensorTime,
            GraphPart.Set => WindowsSettings.WidgetSetTime,
            GraphPart.Reservoir => WindowsSettings.WidgetReservoir,
            _ => WindowsSettings.WidgetBattery,
        };

        /// <summary>Its id in the schema; the widgets' own is <c>….place</c>.</summary>
        public string SchemaId => part switch
        {
            GraphPart.Iob => "graph.iob",
            GraphPart.Line => "pump.line",
            GraphPart.Sensor => "graph.sensorTime",
            GraphPart.Set => "graph.setTime",
            GraphPart.Reservoir => "graph.reservoir",
            _ => "graph.battery",
        };
    }
}

/// <summary>Where the mirrored card settings come from now (Settings from): this PC's own values (Custom), Sukrara's
/// defaults (Wearer before the wearer's settings arrive), or the wearer's values (a key they didn't send = its default,
/// PROTOCOL-v2 "Settings").</summary>
sealed class GraphSource(SettingsStoring store, WearerSettings? wearer)
{
    public SettingsStoring Store => store;
    readonly bool own = store.SettingsFrom == SettingsFrom.Custom;
    /// <summary>The wearer's settings while "Settings from: Wearer" and they arrived; null otherwise.</summary>
    readonly WearerSettings? wearer = store.SettingsFrom == SettingsFrom.Wearer ? wearer : null;

    public double Number(WindowsSettings.Number n) =>
        own ? store.Number(n) : wearer?.Number(n.Id) ?? n.Format.Default;

    public bool Bool(string id, SettingSpec<bool> spec) =>
        own ? store.Value(spec) : wearer?.Bool(id) ?? spec.DefaultValue;

    public string String(string id, SettingSpec<string> spec) =>
        own ? store.Value(spec) : wearer?.String(id) ?? spec.DefaultValue;
}

static class GraphConfigs
{
    extension(GraphConfig)
    {
        /// <summary>The card's settings for <paramref name="place"/> (null = the panel's, which every place follows unless
        /// it has its own). The mirrored ones follow Settings from (<see cref="GraphSource"/>); a place's own time shown,
        /// metrics shown and parts are always this PC's. Every value goes through its schema format, so whatever is stored
        /// or received loads as a value the settings accept.</summary>
        public static GraphConfig Load(SettingsStoring store, WearerSettings? wearer, GraphPlace? place = null)
        {
            var src = new GraphSource(store, wearer);
            int N(WindowsSettings.Number s) => Num.Int(src.Number(s));
            var d = new GraphConfig();
            var lines = src.String("graph.lines", WindowsSettings.Lines);
            var c = new GraphConfig
            {
                Bands = new Bands(
                    VeryLow: N(WindowsSettings.BandVeryLow), Low: N(WindowsSettings.BandLow),
                    Tight: N(WindowsSettings.BandTight), High: N(WindowsSettings.BandHigh),
                    VeryHigh: N(WindowsSettings.BandVeryHigh), ExtremelyHigh: N(WindowsSettings.BandExtremelyHigh)),
                Hours = N(WindowsSettings.GraphHours),
                SensorTime = store.Value(WindowsSettings.SensorTime),
                IobGraph = src.Bool("graph.iob", WindowsSettings.IobGraph),
                PumpLine = src.Bool("pump.line", WindowsSettings.PumpLine),
                SetTime = store.Value(WindowsSettings.SetTime),
                Reservoir = store.Value(WindowsSettings.Reservoir),
                Battery = store.Value(WindowsSettings.Battery),
                MetricsShown = Whole(src.String("graph.metricsCount", WindowsSettings.MetricsCount)) ?? d.MetricsShown,
                Slots = GraphConfig.ParseSlots(src.String("graph.slots", WindowsSettings.Slots)),
                MetricsSmaller = store.Value(WindowsSettings.MetricsFit) == "smaller",
                MainLeft = src.String("graph.metricsSide", WindowsSettings.MetricsSide) == "left",
                TemporaryBefore = src.String("graph.temporaryPlace", WindowsSettings.TemporaryPlace) == "before",
                RingRange = TirRange.FromRawValue(src.String("graph.ringRange", WindowsSettings.RingRange))
                    ?? TirRange.InRange,
                RingOrder = GraphConfig.ParseRingOrder(src.String("graph.ringOrder", WindowsSettings.RingOrder))
                    ?? d.RingOrder,
                RingMarks = src.Bool("graph.ringMarks", WindowsSettings.RingMarks),
                Side = src.Bool("graph.side", WindowsSettings.Side),
                ColumnCrown = src.Bool("graph.columnCrown", WindowsSettings.ColumnCrown),
                Marks = MarkShow.ParseSettings(src.String("graph.marks", WindowsSettings.Marks)),
                Lines = string.IsNullOrWhiteSpace(lines) ? [] : GraphConfig.ParseLines(lines),
                GridHours = N(WindowsSettings.GridHours),
                LastOn = src.Bool("graph.last", WindowsSettings.LastTreatment),
                LastShown = new LastShown(
                    Rapid: src.Number(WindowsSettings.LastRapidHours) * 3600,
                    Carbs: src.Number(WindowsSettings.LastCarbsHours) * 3600),
                CountdownHours = N(WindowsSettings.CountdownHours),
                TrendSame = TrendSame.FromStored(src.String("glucose.trendSame", WindowsSettings.TrendSame)),
                Trend = TrendSetting.FromStored(src.String("glucose.trend", WindowsSettings.Trend)),
                Arrows = ArrowStyle.FromStored(src.String("graph.arrowStyle", WindowsSettings.ArrowStyle)),
                Pump = PumpLook.Load(src),
            };
            if (place is not { } p) return c;
            var hours = store.Number(p.Hours);
            c = c with
            {
                MetricsShown = Whole(store.Value(p.Metrics)) ?? c.MetricsShown,
                Hours = hours > 0 ? (int)hours : c.Hours,
            };
            return GraphPart.AllCases.Aggregate(c, (g, part) =>
                PlaceOverride.FromStored(store.Value(part.Widgets)).Own is { } on ? part.Put(g, on) : g);
        }
    }

    static int? Whole(string text) =>
        int.TryParse(text, System.Globalization.CultureInfo.InvariantCulture, out var n) ? n : null;
}

static class PumpLooks
{
    extension(PumpLook)
    {
        /// <summary>Settings › Insulin pump as stored (<c>pump.*</c>): the shape is this PC's own; the rest follows
        /// Settings from like the card's other mirrored rows.</summary>
        public static PumpLook Load(GraphSource src) => new()
        {
            Shape = PumpShapeKind.FromRawValue(src.Store.Value(WindowsSettings.PumpShape)) ?? PumpShapeKind.Drop,
            Corrections = src.Bool("pump.rateCorrections", WindowsSettings.PumpCorrections),
            WindowMin = Num.Int(src.Number(WindowsSettings.PumpWindow)),
            Scale = new PumpScale(
                Auto: src.Bool("pump.scaleAuto", WindowsSettings.PumpScaleAuto),
                ColourTimes: src.Number(WindowsSettings.ColourTimes), ColourDays: (int)src.Number(WindowsSettings.ColourDays),
                ColourExtra: src.Number(WindowsSettings.ColourExtra), TipTimes: src.Number(WindowsSettings.TipTimes),
                TipDays: (int)src.Number(WindowsSettings.TipDays), TipExtra: src.Number(WindowsSettings.TipExtra)),
            Reservoir = BadgeFormats.Stored(src.String("pump.reservoirFormat", WindowsSettings.ReservoirFormat)),
            Battery = BadgeFormats.Stored(src.String("pump.batteryFormat", WindowsSettings.BatteryFormat)),
            ModeNames = PumpLook.ModeNamesOf(src.String("pump.modeNames", WindowsSettings.PumpModeNames)),
            Line = PumpLook.Kinds(src.String("pump.lineKinds", WindowsSettings.PumpLineKinds)),
            Bands = PumpLook.Kinds(src.String("pump.bands", WindowsSettings.PumpBands)),
            Statuses = PumpLook.StatusesOf(src.String("pump.statusMetrics", WindowsSettings.PumpStatus)),
        };
    }
}
