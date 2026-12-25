// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;

namespace Sukrara.Core;

/// <summary>This app's typed settings (the Mac's <c>MacSettings</c>): one <see cref="SettingSpec{T}"/> per schema entry
/// the windows edit (keys from the generated <see cref="SettingsSpec.Keys"/>, number defaults from the generated
/// <see cref="NumberSpec"/>s). Number values are always read through their format (<c>NumberSpec.Coerce</c>), so only
/// values the settings accept get in.</summary>
public static class WindowsSettings
{
    public static readonly Number BandVeryLow =
        new("graph.band.veryLow", SettingsSpec.Keys.BandVeryLow, SettingsSpec.BandVeryLow);
    public static readonly Number BandLow = new("graph.band.low", SettingsSpec.Keys.BandLow, SettingsSpec.BandLow);
    public static readonly Number BandTight = new("graph.band.tight", SettingsSpec.Keys.BandTight, SettingsSpec.BandTight);
    public static readonly Number BandHigh = new("graph.band.high", SettingsSpec.Keys.BandHigh, SettingsSpec.BandHigh);
    public static readonly Number BandVeryHigh =
        new("graph.band.veryHigh", SettingsSpec.Keys.BandVeryHigh, SettingsSpec.BandVeryHigh);
    public static readonly Number BandExtremelyHigh =
        new("graph.band.extremelyHigh", SettingsSpec.Keys.BandExtremelyHigh, SettingsSpec.BandExtremelyHigh);
    public static readonly Number GraphHours = new("graph.hours", SettingsSpec.Keys.GraphHours, SettingsSpec.GraphHours);
    public static readonly Number GridHours = new("graph.gridHours", SettingsSpec.Keys.GridHours, SettingsSpec.GridHours);
    public static readonly Number CountdownHours =
        new("sensor.countdownHours", SettingsSpec.Keys.CountdownHours, SettingsSpec.CountdownHours);
    /// <summary>The widgets' own time shown (<c>placeHours</c>, 0 = same as the panel's <see cref="GraphHours"/>):
    /// always this PC's, never mirrored.</summary>
    public static readonly Number WidgetHours =
        new("graph.hours.place", SettingsSpec.Keys.WidgetHours, SettingsSpec.PlaceHours);

    // Windows' own (Settings › Taskbar)
    /// <summary>Where the person sees their glucose: <c>taskbar</c>, <c>floating</c> or <c>icon</c>.</summary>
    public static readonly SettingSpec<string> GlucosePlace = new(SettingsSpec.Keys.GlucosePlace, "taskbar");
    public static readonly SettingSpec<string> FloatingSize = new(SettingsSpec.Keys.FloatingSize, "medium");
    /// <summary>The floating glucose's centre, screen pixels ("x,y"); "" = nowhere yet.</summary>
    public static readonly SettingSpec<string> FloatingAt = new(SettingsSpec.Keys.FloatingAt, "");

    // The structured graph settings, stored in their wire spellings (PROTOCOL-v2 "Settings"); the defaults are the
    // renderer's (GraphConfig).
    /// <summary>The main, second and third metric ("" = not chosen: by the pump, <c>GraphConfig.Metrics</c>).</summary>
    public static readonly SettingSpec<string> Slots = new(SettingsSpec.Keys.Slots, "");
    /// <summary><i>Metrics shown</i> in the panel (options <c>metricsCount</c>), and the widgets' own (<c>same</c> =
    /// follow it).</summary>
    public static readonly SettingSpec<string> MetricsCount = new(SettingsSpec.Keys.MetricsCount, "3");
    public static readonly SettingSpec<string> WidgetMetricsCount = Place(SettingsSpec.Keys.PlaceMetricsWidget);
    /// <summary><i>When they don't fit</i> (<c>fewer</c> / <c>smaller</c>, this PC's own), <i>Main metric</i>
    /// (<c>right</c> / <c>left</c>) and <i>Temporary metrics</i> (<c>after</c> / <c>before</c>).</summary>
    public static readonly SettingSpec<string> MetricsFit = new(SettingsSpec.Keys.MetricsFit, "fewer");
    public static readonly SettingSpec<string> MetricsSide = new(SettingsSpec.Keys.MetricsSide, "right");
    public static readonly SettingSpec<string> TemporaryPlace = new(SettingsSpec.Keys.TemporaryPlace, "after");
    /// <summary>The pump's statuses beside the glucose (options <c>pumpMetric</c>, comma-separated); insulin stopped
    /// always shows.</summary>
    public static readonly SettingSpec<string> PumpStatus =
        new(SettingsSpec.Keys.PumpStatus, "paused,limited,manual,less,bolus,extended,more,sleep");
    public static readonly SettingSpec<string> RingRange = new(SettingsSpec.Keys.RingRange, "IN_RANGE");
    public static readonly SettingSpec<string> RingOrder =
        new(SettingsSpec.Keys.RingOrder, "TIGHT,TARGET,LOW,VERY_LOW,HIGH,VERY_HIGH");
    public static readonly SettingSpec<string> Lines = new(SettingsSpec.Keys.Lines, "100");
    /// <summary>The last treatment beside the glucose, and how long each kind shows (hours).</summary>
    public static readonly SettingSpec<bool> LastTreatment = new(SettingsSpec.Keys.LastTreatment, true);
    public static readonly Number LastRapidHours =
        new("graph.lastRapidHours", SettingsSpec.Keys.LastRapidHours, SettingsSpec.RapidHours);
    public static readonly Number LastCarbsHours =
        new("graph.lastCarbsHours", SettingsSpec.Keys.LastCarbsHours, SettingsSpec.CarbsHours);
    public static readonly SettingSpec<string> Marks = new(
        SettingsSpec.Keys.Marks, "rapid:point+line+amount+time,long:point+amount+time,carbs:point,note:point");
    public static readonly SettingSpec<bool> RingMarks = new(SettingsSpec.Keys.RingMarks, true);
    public static readonly SettingSpec<bool> Side = new(SettingsSpec.Keys.Side, true);
    public static readonly SettingSpec<bool> ColumnCrown = new(SettingsSpec.Keys.ColumnCrown, true);
    /// <summary>The sensor's time left on the panel's card; the widgets follow it unless they have their own (this
    /// PC's, never mirrored).</summary>
    public static readonly SettingSpec<bool> SensorTime = new(SettingsSpec.Keys.SensorTime, true);
    /// <summary>The widgets' own sensor time left (<see cref="PlaceOverride"/>): always this PC's.</summary>
    public static readonly SettingSpec<string> WidgetSensorTime = Place(SettingsSpec.Keys.PlaceSensorTimeWidget);
    /// <summary>The time left beside the graph: the set's, the reservoir's, the battery's; and the widgets' own of each
    /// part of the graph, as the sensor's (this PC's, never mirrored).</summary>
    public static readonly SettingSpec<bool> SetTime = new(SettingsSpec.Keys.SetTime, true);
    public static readonly SettingSpec<bool> Reservoir = new(SettingsSpec.Keys.Reservoir, true);
    public static readonly SettingSpec<bool> Battery = new(SettingsSpec.Keys.Battery, true);
    public static readonly SettingSpec<string> WidgetSetTime = Place(SettingsSpec.Keys.PlaceSetTimeWidget);
    public static readonly SettingSpec<string> WidgetReservoir = Place(SettingsSpec.Keys.PlaceReservoirWidget);
    public static readonly SettingSpec<string> WidgetBattery = Place(SettingsSpec.Keys.PlaceBatteryWidget);
    public static readonly SettingSpec<string> WidgetIobGraph = Place(SettingsSpec.Keys.PlaceIobWidget);
    public static readonly SettingSpec<string> WidgetPumpLine = Place(SettingsSpec.Keys.PlacePumpLineWidget);
    static SettingSpec<string> Place(string key) => new(key, PlaceOverride.Same.RawValue);
    /// <summary>The Settings window's last pane (a view state).</summary>
    public static readonly SettingSpec<string> SettingsPane = new(SettingsSpec.Keys.SettingsPane, "general");
    /// <summary>The Glucose Report window's period in days (1, 7, 14, 30), remembered between openings.</summary>
    public static readonly SettingSpec<int> ReportDays = new(SettingsSpec.Keys.ReportDays, 14);
    public static readonly SettingSpec<string> SettingsFrom = new(SettingsSpec.Keys.SettingsFrom, "wearer");
    public static readonly SettingSpec<string> Unit = new(SettingsSpec.Keys.Unit, GlucoseUnit.Mgdl.RawValue);
    /// <summary><i>Same as your pump</i> / <i>Same as your sensor's app</i> (schema <c>glucose.trendSame</c>,
    /// mirrored): auto / on / off.</summary>
    public static readonly SettingSpec<string> TrendSame =
        new(SettingsSpec.Keys.TrendSame, Core.TrendSame.Auto.RawValue);
    /// <summary><i>How the trend is calculated</i> (schema <c>glucose.trend</c>, mirrored as <c>graph.trend</c>): quick
    /// / balanced / smooth / sensor.</summary>
    public static readonly SettingSpec<string> Trend = new(SettingsSpec.Keys.Trend, TrendSetting.OwnStandard.RawValue);
    /// <summary><i>How the arrow looks</i> (schema <c>graph.arrowStyle</c>, mirrored): turning / stepped / stacked
    /// (#295). </summary>
    public static readonly SettingSpec<string> ArrowStyle = new(SettingsSpec.Keys.ArrowStyle, "turning");

    // Settings › Pump (schema section `pump`; read into PumpLook)
    /// <summary>The pump used (<see cref="PumpSystem"/>, schema <c>source.pump</c>; "" = not answered, <c>none</c> = no
    /// pump): each device's own.</summary>
    public static readonly SettingSpec<string> SourcePump = new(SettingsSpec.Keys.SourcePump, "");
    /// <summary>What was said of a pump that can't say whose it is (<see cref="WhosePump"/> by its id, JSON; schema
    /// <c>source.pumpWhose</c>).</summary>
    public static readonly SettingSpec<string> PumpWhose = new(SettingsSpec.Keys.PumpWhose, "");
    /// <summary>The active-insulin shape: <c>drop</c> or <c>cookie</c> (options <c>pumpShape</c>); not
    /// mirrored.</summary>
    public static readonly SettingSpec<string> PumpShape = new(SettingsSpec.Keys.PumpShape, "drop");
    /// <summary><i>Automatic corrections</i> counted in the rate.</summary>
    public static readonly SettingSpec<bool> PumpCorrections = new(SettingsSpec.Keys.PumpCorrections, true);
    /// <summary><i>Time averaged</i>, minutes.</summary>
    public static readonly Number PumpWindow =
        new("pump.rateWindow", SettingsSpec.Keys.PumpWindow, SettingsSpec.RateWindow);
    /// <summary>Her names for the modes, JSON <c>{"less":"Gym"}</c> ("" = the systems' words).</summary>
    public static readonly SettingSpec<string> PumpModeNames = new(SettingsSpec.Keys.PumpModeNames, "");
    /// <summary>The statuses that also shade the graph while they're on the line (options <c>pumpBand</c>,
    /// comma-separated). </summary>
    public static readonly SettingSpec<string> PumpBands =
        new(SettingsSpec.Keys.PumpBands, "less,more,paused,limited,manual,holding");
    // What shows under the graph: the active insulin graph, the pump status line and its statuses (options `pumpLine`).
    public static readonly SettingSpec<bool> IobGraph = new(SettingsSpec.Keys.Iob, true);
    public static readonly SettingSpec<bool> PumpLine = new(SettingsSpec.Keys.PumpLine, true);
    public static readonly SettingSpec<string> PumpLineKinds =
        new(SettingsSpec.Keys.PumpLineKinds, "paused,limited,manual,less,more,sleep");
    /// <summary>What the reservoir's and the battery's time left say (options <c>pumpBadges</c>).</summary>
    public static readonly SettingSpec<string> ReservoirFormat = new(SettingsSpec.Keys.ReservoirFormat, "both");
    public static readonly SettingSpec<string> BatteryFormat = new(SettingsSpec.Keys.BatteryFormat, "both");
    /// <summary>The shape's scale: Automatic, then its six values (<see cref="PumpScale"/>).</summary>
    public static readonly SettingSpec<bool> PumpScaleAuto = new(SettingsSpec.Keys.PumpScaleAuto, true);
    public static readonly Number ColourTimes =
        new("pump.colourTimes", SettingsSpec.Keys.ColourTimes, SettingsSpec.ColourTimes);
    public static readonly Number ColourDays = new("pump.colourDays", SettingsSpec.Keys.ColourDays, SettingsSpec.ScaleDays);
    public static readonly Number ColourExtra =
        new("pump.colourExtra", SettingsSpec.Keys.ColourExtra, SettingsSpec.ColourExtra);
    public static readonly Number TipTimes = new("pump.tipTimes", SettingsSpec.Keys.TipTimes, SettingsSpec.TipTimes);
    public static readonly Number TipDays = new("pump.tipDays", SettingsSpec.Keys.TipDays, SettingsSpec.ScaleDays);
    public static readonly Number TipExtra = new("pump.tipExtra", SettingsSpec.Keys.TipExtra, SettingsSpec.TipExtra);
    /// <summary><i>My infusion sets</i>: a JSON list in her order (<see cref="SetConfig.Json"/>), "" = none added;
    /// never mirrored.</summary>
    public static readonly SettingSpec<string> PumpSets = new(SettingsSpec.Keys.PumpSets, "");
    /// <summary>Active insulin beside the glucose in the tray ("124 2.4u"): this PC's own.</summary>
    public static readonly SettingSpec<string> MenubarPumpIob =
        new(SettingsSpec.Keys.MenubarPumpIob, BarText.Glucose.RawValue);
    /// <summary><i>Read Glucose Aloud</i> from any app with its shortcut (on by default; off when another app needs the
    /// keys).</summary>
    public static readonly SettingSpec<bool> ReadAloudShortcut = new(SettingsSpec.Keys.ReadAloudShortcut, true);
    /// <summary>Let Sukrara through Do not disturb: alarm-level alerts (off by default; #184).</summary>
    public static readonly SettingSpec<bool> ThroughFocus = new(SettingsSpec.Keys.ThroughFocus, false);
    /// <summary>The tray's value (the Mac's menu bar, schema <c>statusbar.macValue</c>): mixed (a pill when very low or
    /// very high), text or pill.</summary>
    public static readonly SettingSpec<string> MenubarValue = new(SettingsSpec.Keys.MenubarValue, "mixed");
    /// <summary>The corners of the value's pill (schema <c>statusbar.macPillCorners</c>): square, rounded or round (a
    /// capsule).</summary>
    public static readonly SettingSpec<string> MenubarPillCorners = new(SettingsSpec.Keys.MenubarPillCorners, "round");
    /// <summary>The value coloured by range (schema <c>statusbar.macColor</c>); off = the taskbar's own
    /// colour.</summary>
    public static readonly SettingSpec<bool> MenubarColor = new(SettingsSpec.Keys.MenubarColor, true);
    /// <summary>What goes beside the value (schema <c>statusbar.macTrend</c>): the arrow and the sparkline to its right
    /// (the default), the sparkline to the left, the arrow alone, or the sparkline alone on either side.</summary>
    public static readonly SettingSpec<string> MenubarTrend = new(SettingsSpec.Keys.MenubarTrend, "arrowSparkRight");
    /// <summary>The quiet-alerts warning hidden for what was off then (<see cref="QuietWarning"/>, comma-separated);
    /// empty = not hidden.</summary>
    public static readonly SettingSpec<string> QuietHidden = new(SettingsSpec.Keys.QuietHidden, "");
    /// <summary>The panel's one-time <i>Where should your alerts ring?</i> tip was closed (contracts/alerts/SPEC.md
    /// §2). </summary>
    public static readonly SettingSpec<bool> AlertRingsTipClosed = new(SettingsSpec.Keys.AlertRingsTipClosed, false);
    /// <summary>The card guide's tip in the panel was closed (schema <c>general.guideTipClosed</c>).</summary>
    public static readonly SettingSpec<bool> GuideTipClosed = new(SettingsSpec.Keys.GuideTipClosed, false);
    /// <summary>The panel's tip about the icon behind the ^ was closed for good.</summary>
    public static readonly SettingSpec<bool> IconTipClosed = new(SettingsSpec.Keys.IconTipClosed, false);
    /// <summary>Where it comes from (<see cref="Core.SourceKind"/>); empty = not answered yet.</summary>
    public static readonly SettingSpec<string> SourceKind = new(SettingsSpec.Keys.SourceKind, "");
    /// <summary>Juggluco's address ("192.168.1.23" or with ":port"); blank = find it on this PC's networks.</summary>
    public static readonly SettingSpec<string> JugglucoAddress = new(SettingsSpec.Keys.JugglucoAddress, "");
    /// <summary>Where Juggluco's API secret is kept (schema <c>source.jugglucoSecret</c>).</summary>
    public const string JugglucoSecretAccount = "jugglucoSecret";
    /// <summary>The Nightscout site read as the source (its root); empty = none yet.</summary>
    public static readonly SettingSpec<string> NightscoutURL = new(SettingsSpec.Keys.NightscoutURL, "");
    /// <summary>Treatments both ways with the Nightscout source.</summary>
    public static readonly SettingSpec<bool> NightscoutTreatments = new(SettingsSpec.Keys.NightscoutTreatments, true);
    /// <summary>Where the Nightscout source's token or API secret is kept (schema
    /// <c>source.nightscoutSecret</c>).</summary>
    public const string NightscoutSecretAccount = "nightscoutSourceSecret";
    /// <summary>Whom the LibreLinkUp source reads (schema <c>source.libreLinkUpPatient</c>: a patientId; "" = pick it
    /// at Connect).</summary>
    public static readonly SettingSpec<string> LibreLinkUpPatient = new(SettingsSpec.Keys.LibreLinkUpPatient, "");
    /// <summary>Where the LibreLinkUp source's email, password and token are kept (schema
    /// <c>source.libreLinkUpSecret</c>). </summary>
    public const string LibreLinkUpSecretAccount = "libreLinkUpSourceSecret";
    /// <summary>How long a sensor read through LibreLinkUp lasts (minutes: 14 or 15 days; it says the start, not the
    /// length).</summary>
    public static readonly Number LibreLinkUpWear =
        new("source.libreLinkUpWear", SettingsSpec.Keys.LibreLinkUpWear, SettingsSpec.WearLibre);
    /// <summary>The Dexcom account the Dexcom Share source reads (schema <c>source.dexcomShareAccount</c>:
    /// <c>&lt;region&gt;:&lt;account id&gt;</c>; "" = none used yet).</summary>
    public static readonly SettingSpec<string> DexcomShareAccount = new(SettingsSpec.Keys.DexcomShareAccount, "");
    /// <summary>Where the Dexcom Share source's region, name, password and session are kept (schema
    /// <c>source.dexcomShareSecret</c>).</summary>
    public const string DexcomShareSecretAccount = "dexcomShareSourceSecret";
    /// <summary>How long a sensor read through Dexcom Share lasts (minutes: 10 or 15 days; Share says nothing of the
    /// sensor).</summary>
    public static readonly Number DexcomWear =
        new("source.dexcomWear", SettingsSpec.Keys.DexcomWear, SettingsSpec.WearDexcom);
    /// <summary>The MiniMed source's CareLink country (schema <c>source.careLinkCountry</c>: an ISO code; "" = this
    /// PC's region).</summary>
    public static readonly SettingSpec<string> CareLinkCountry = new(SettingsSpec.Keys.CareLinkCountry, "");
    /// <summary>Whom a CareLink care partner account reads (schema <c>source.careLinkPatient</c>: a username; "" = its
    /// own, or pick).</summary>
    public static readonly SettingSpec<string> CareLinkPatient = new(SettingsSpec.Keys.CareLinkPatient, "");
    /// <summary>Where the MiniMed source's CareLink sign-in is kept (schema <c>source.careLinkSecret</c>).</summary>
    public const string CareLinkSecretAccount = "careLinkSourceSecret";
    /// <summary>Where the Medtrum EasyView pump source's follower account is kept (schema <c>pump.easyViewSecret</c>).
    /// </summary>
    public const string EasyViewSecretAccount = "easyViewPumpSecret";
    /// <summary>How long a sensor read through MiniMed lasts (minutes: CareLink says the time left, never the start).
    /// </summary>
    public static readonly Number MiniMedWear =
        new("source.miniMedWear", SettingsSpec.Keys.MiniMedWear, SettingsSpec.Wear);
    /// <summary>How long a sensor read through the Nightscout source lasts (minutes), also a manual start's
    /// length.</summary>
    public static readonly Number NightscoutWear =
        new("source.nightscoutWear", SettingsSpec.Keys.NightscoutWear, SettingsSpec.Wear);
    /// <summary>How long a sensor read through Juggluco on the network lasts (minutes).</summary>
    public static readonly Number JugglucoWear =
        new("source.jugglucoWear", SettingsSpec.Keys.JugglucoWear, SettingsSpec.Wear);
    /// <summary>When your sensor started, set in Settings › Source for a source that doesn't say it (epoch s, 0 = none;
    /// schema <c>sensor.manualStart</c>, state): a source or person change clears it (<see cref="SourceSpec.Store"/>).
    /// </summary>
    public static readonly SettingSpec<double> ManualStart = new(SettingsSpec.Keys.SensorManualStart, 0.0);
    /// <summary>The alert settings: ONE JSON value (contracts/alerts/SPEC.md §3), owned by the alert settings store.
    /// </summary>
    public static readonly SettingSpec<byte[]> Alerts = new(SettingsSpec.Keys.Alerts, []);
    /// <summary>The first-run walk's step states (JSON), owned by <c>SetupFlow</c>.</summary>
    public static readonly SettingSpec<byte[]> SetupSteps = new(SettingsSpec.Keys.SetupSteps, []);

    /// <summary>The six range bands, low to high (their rows keep them in order).</summary>
    public static readonly ValueList<Number> Bands =
        [BandVeryLow, BandLow, BandTight, BandHigh, BandVeryHigh, BandExtremelyHigh];

    /// <summary>A number setting: its schema id, where it's stored and its format.</summary>
    public sealed record Number(string Id, SettingSpec<double> Spec, NumberSpec Format)
    {
        internal Number(string id, string key, NumberSpec format)
            : this(id, new SettingSpec<double>(key, format.Default), format) { }
    }
}

/// <summary>Where a follower's mirrored settings come from while it follows a Sukrara (schema option list
/// <c>settingsFrom</c>): <i>Their settings</i> or <i>This PC's own</i> (#213 decision 7: no Default).</summary>
public enum SettingsFrom { Wearer, Custom }

public static class SettingsStorings
{
    extension(SettingsStoring store)
    {
        /// <summary>A number setting, coerced to a value its format accepts.</summary>
        public double Number(WindowsSettings.Number n) => n.Format.Coerce(store.Value(n.Spec));

        /// <summary>Stores <paramref name="v"/> when the format accepts it; returns whether it did.</summary>
        public bool SetNumber(double v, WindowsSettings.Number n)
        {
            if (!n.Format.Valid(v)) return false;
            store.Set(v, n.Spec);
            return true;
        }

        public GlucoseUnit Unit => GlucoseUnit.FromRawValue(store.Value(WindowsSettings.Unit)) ?? GlucoseUnit.Mgdl;

        /// <summary><i>Settings from</i> in use: the answer while the source is another Sukrara (or not answered yet:
        /// what the PC follows), else this PC's own. One person, one link (Appendix G finding 13): Settings from exists
        /// only while linked; a PC reading Juggluco, Nightscout or LibreLinkUp edits and runs its own
        /// settings.</summary>
        public SettingsFrom SettingsFrom =>
            SourceKind.FromRawValue(store.Value(WindowsSettings.SourceKind)) is null or SourceKind.Sukrara
                ? store.StoredSettingsFrom : Core.SettingsFrom.Custom;

        /// <summary>The <i>Settings from</i> answer as stored (kept for a link while another source runs this PC's
        /// own). </summary>
        public SettingsFrom StoredSettingsFrom =>
            Core.SettingsFrom.FromRawValue(store.Value(WindowsSettings.SettingsFrom)) ?? Core.SettingsFrom.Wearer;

        /// <summary><c>pumpWhose</c> as values; what can't be read is no answer (the pump stays hidden and is asked
        /// about). </summary>
        public ValueMap<string, WhosePump> PumpAnswers
        {
            get => Coding.Decode<ValueMap<string, WhosePump>>(store.Value(WindowsSettings.PumpWhose))
                ?? ValueMap<string, WhosePump>.Empty;
            set => store.Set(value.Count == 0 ? "" : Coding.Encode(value), WindowsSettings.PumpWhose);
        }

        /// <summary>The pump used (<c>source.pump</c>); null = not answered, or no pump (<c>UsesPump</c> tells them
        /// apart from a pump).</summary>
        public PumpSystem? PumpSystem => Core.PumpSystem.FromRawValue(store.Value(WindowsSettings.SourcePump));
        public bool UsesPump => store.PumpSystem != null;

        /// <summary><i>My infusion sets</i> as stored (<c>pump.sets</c>).</summary>
        public SetConfig SetConfig => Core.SetConfig.FromJson(store.Value(WindowsSettings.PumpSets));
    }
}
