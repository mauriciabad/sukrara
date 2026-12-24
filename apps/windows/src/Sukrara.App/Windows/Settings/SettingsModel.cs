// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The settings' pages of the first level, as the start page lists them: the Mac's in the Mac's order (schema
/// <c>settings.pane</c>), and <c>Taskbar</c>, which only Windows has.</summary>
enum SettingsPane { General, Taskbar, Source, Alerts, Readings, Graph, Metrics, Pump, InfusionSet }

/// <summary>The settings' state over the store (SettingsModel.swift): the page shown, "Settings from", the card settings,
/// the unit, the wearer's mirrored values. Every change applies at once; the app picks it up through the store's change.
/// Used on the UI thread.</summary>
sealed class SettingsModel
{
    /// <param name="wearer">The wearer's mirrored settings (null while not following or none arrived yet).</param>
    /// <param name="version">This version, as About writes it.</param>
    /// <param name="distribution">Which version this is (Settings › General says so).</param>
    public SettingsModel(
        SettingsStoring store, WearerSettings? wearer = null, string version = "",
        Distribution distribution = Distribution.Github, AppBuild? build = null)
    {
        Store = store;
        Wearer = wearer;
        Version = version;
        Distribution = distribution;
        Build = build ?? AppBuild.Release;
        Alerts = new AlertSettingsStore(store);
        Alerts.Changed += Change;
        Source = new SourceChoiceModel(store);
    }

    public SettingsStoring Store { get; }
    public AlertSettingsStore Alerts { get; }
    /// <summary>Where the glucose comes from (Settings › Source, setup's two steps).</summary>
    public SourceChoiceModel Source { get; }
    public string Version { get; }
    public Distribution Distribution { get; }
    /// <summary>A release or a development build (the version's text says which).</summary>
    public AppBuild Build { get; }

    /// <summary>Something a page shows changed.</summary>
    public event Action? Changed;

    public WearerSettings? Wearer
    {
        get;
        set
        {
            if (Equals(field, value)) return;
            field = value;
            Change();
        }
    }

    void Change() => Changed?.Invoke();

    /// <summary>What the app says of itself changed (a reading, a pump, what Windows lets through): the page shown reads it
    /// again.</summary>
    public void Refresh() => Change();

    void Set<T>(T value, SettingSpec<T> spec) where T : notnull
    {
        Store.Set(value, spec);
        Change();
    }

    // MARK: what the app tells the settings (WindowCoordinator connects them)

    /// <summary>Following someone now, its readings arriving or not.</summary>
    public Func<bool> Following { get => Source.Following; set => Source.Following = value; }
    /// <summary>This run can read glucose: false = there is nothing to choose a source for.</summary>
    public Func<bool> ReadsGlucose { get; set; } = () => true;

    /// <summary>Why <paramref name="pane"/> can't be opened; null = it can.</summary>
    public Greyed? Missing(SettingsPane pane) => Greyed.Unless(
        pane.Exists && (pane != SettingsPane.Source || ReadsGlucose()), L10n.T("Not in this version yet"));

    /// <summary>What the panel's card shows now, for the previews' <i>Your data</i>; null = nothing to show.</summary>
    public Func<CardData?> CardData { get; set; } = () => null;
    /// <summary>The newest reading the app shows, with its trend; null = none.</summary>
    public Func<Reading?> NewestReading { get; set; } = () => null;
    /// <summary>The readings come from a pump that sends its own arrow (#289): what <i>Same as your pump</i> and <i>By your
    /// pump</i> are about; without one, the sensor's.</summary>
    public Func<bool> PumpArrows { get; set; } = () => false;
    /// <summary>The readings come with a rate of their own (the sensor's or the pump's); false = there is no arrow to take.
    /// </summary>
    public Func<bool> ArrowArrives { get; set; } = () => true;
    /// <summary>The pump hub's state now: the source linked, her usual, the pump's maximum, her shape.</summary>
    public Func<PumpState> PumpState { get; set; } = () => Core.PumpState.None;
    /// <summary>The pump logic's settings in use (the day from the alert settings' night end), for her usual and her
    /// shape.</summary>
    public Func<PumpParams> PumpParams { get; set; } = () => new PumpParams();
    /// <summary>The glucose this PC shows is someone else's: Settings › Alerts doesn't show <i>Where should your alerts
    /// ring?</i> nor the unexplained-high checklist then (contracts/alerts/SPEC.md §2, §9).</summary>
    public Func<bool> FollowsSomeoneElse { get; set; } = () => false;
    /// <summary>Why a metric of that many seconds isn't on the card: the seconds its readings cover and need (null = it is,
    /// or not known).</summary>
    public Func<double, (double Have, double Need)?> Need { get; set; } = _ => null;
    /// <summary>The stored pump changed: one taken off leaves at once.</summary>
    public Action PumpChanged { get; set; } = () => { };
    /// <summary>The panel's <i>Where should your alerts ring?</i> shows again.</summary>
    public Action RingsForgotten { get; set; } = () => { };
    /// <summary>The settings file couldn't be written, or was damaged; null = all is well.</summary>
    public Func<NoticeContent?> StoreTrouble { get; set; } = () => null;

    /// <summary>What Windows does with Sukrara's notifications now; null = this run posts none.</summary>
    public Func<NotificationState?> Notifications { get; set; } = () => null;
    /// <summary>Whether this PC's sound can be heard.</summary>
    public Func<PcSoundState> Sound { get; set; } = () => PcSoundState.On;
    /// <summary>Asks Windows both again.</summary>
    public Action CheckNotifications { get; set; } = () => { };

    // MARK: the page shown

    /// <summary>The page of the first level shown; null = the start page.</summary>
    public SettingsPane? Pane { get; private set; }

    /// <summary>The pages open in it, the one shown last; empty = the page itself.</summary>
    public ValueList<SettingsPage> Pages { get; private set; } = [];

    /// <summary>Opens a page of the first level at its top; null = the start page.</summary>
    public void Go(SettingsPane? pane)
    {
        Pane = pane;
        Pages = [];
        Change();
    }

    /// <summary>Opens <paramref name="page"/> in the one shown.</summary>
    public void Open(SettingsPage page)
    {
        Tested = null;
        Pages = [.. Pages, page];
        Change();
    }

    /// <summary>Opens the page at <paramref name="place"/> ("alerts/very_low"); an unknown one opens what it knows of it.
    /// </summary>
    public void Go(string place)
    {
        var parts = place.Split('/');
        Pane = SettingsPane.FromRawValue(parts[0]);
        Pages = Pane is null ? [] : [.. parts.Skip(1).Select(SettingsPage.Of).TakeWhile(p => p != null).Select(p => p!)];
        Change();
    }

    /// <summary>To the page before: the one it was opened from, then the start page. False = it is the start page.
    /// </summary>
    public bool Back()
    {
        if (Pane is null) return false;
        UpTo(Pages.Count);
        return true;
    }

    /// <summary>The path above the page: the start page's name, then a name per page.</summary>
    public ValueList<string> Path =>
        [L10n.T("Settings"), .. Pane is { } p ? [p.Title] : Array.Empty<string>(), .. Pages.Select(p => p.Title)];

    /// <summary>To the <paramref name="i"/>th of <see cref="Path"/> (0 = the start page).</summary>
    public void UpTo(int i)
    {
        if (i <= 0) Pane = null;
        Pages = [.. Pages.Take(Math.Max(i - 1, 0))];
        Change();
    }

    /// <summary><i>Example</i> or <i>Your data</i> on every page's preview: one choice for all of them, never stored:
    /// Settings opens on the example (Android <c>PreviewChoice</c>).</summary>
    public bool PreviewsYours
    {
        get;
        set
        {
            field = value;
            Change();
        }
    }

    // MARK: Settings from

    /// <summary>The source is another Sukrara (an unanswered PC that follows someone included): <i>Settings from</i> and the
    /// escalation switch exist only then (one person, one link; Appendix G findings 9 and 13).</summary>
    public bool LinkSource => Source.Running?.Stream ?? false;

    /// <summary>The card settings are this PC's own and editable (Custom); otherwise the pages show what's in use,
    /// read-only.</summary>
    public bool Editable => SettingsFrom == SettingsFrom.Custom;

    public SettingsFrom SettingsFrom
    {
        get => Store.SettingsFrom;
        set
        {
            Store.Set(value.RawValue, WindowsSettings.SettingsFrom);
            // `alerts.source` is derived from `follower.settingsFrom` (schema): wearer = mirror, else own rules
            var source = value == SettingsFrom.Wearer ? AlertSource.Wearer : AlertSource.Own;
            if (Alerts.Settings.Source != source) Alerts.Update(s => s with { Source = source });
            Change();
        }
    }

    /// <summary><i>Use my own settings</i>: this PC's values, editable.</summary>
    public void UseOwn() => SettingsFrom = SettingsFrom.Custom;

    /// <summary><i>Copy their settings</i> (after the question): this PC's own card settings and alert rules become the
    /// wearer's mirrored ones, as a starting point, and Custom applies them. Sounds and what isn't mirrored stay.
    /// </summary>
    public void CopyWearer()
    {
        if (Wearer is { } wearer) CopyWearer(wearer);
    }

    /// <summary>The same of the settings as they last were, for a link that is left already.</summary>
    public void CopyWearer(WearerSettings wearer)
    {
        WriteGraph(GraphConfig.Load(new WearerOnly(), wearer));
        Alerts.Update(s => s.WithMirroredDefaults().Mirroring(wearer));
        UseOwn();
    }

    /// <summary>Makes the settings in use this PC's own and applies them (Custom): the wearer's, as <i>Copy their
    /// settings</i> does, or Sukrara's defaults. Nothing on screen changes; from then on a change to a mirrored value made
    /// outside the settings (setup's alert step) applies. Already Custom: nothing to do.</summary>
    public void UseInUseAsOwn()
    {
        if (Editable) return;
        if (Wearer != null) CopyWearer();
        else UseDefaultsAsOwn();
    }

    /// <summary>Sukrara's defaults as this PC's own (leaving a link with <i>Sukrara's defaults</i>, or their settings were
    /// the defaults): the mirrored card settings and alert rules at their defaults, <i>This PC's own</i>.</summary>
    public void UseDefaultsAsOwn()
    {
        WriteGraph(new GraphConfig());
        Alerts.Update(s => s.WithMirroredDefaults());
        UseOwn();
    }

    /// <summary><i>Reset to defaults</i> (after the question, Custom only): this PC's own mirrored settings (ranges, graph,
    /// metrics, lines, last treatment, sensor countdown, alert rules and quiet rules) become Sukrara's defaults. Sounds, the
    /// no-data alert, Mute all, the notification actions and each place's own time stay.</summary>
    public void ResetToDefaults()
    {
        if (!Editable) return;
        // *When they don't fit* is this PC's own, not one of the mirrored ones
        WriteGraph(new GraphConfig { MetricsSmaller = Graph.MetricsSmaller });
        Alerts.Update(s => s.WithMirroredDefaults());
    }

    /// <summary>Who the mirrored settings come from, in words.</summary>
    public string Who => Wearer?.Wearer ?? L10n.T("this person");

    /// <summary>Where the mirrored settings come from now, in one sentence.</summary>
    public string InUse =>
        Editable ? L10n.T("This PC's own settings, in the Alerts, Readings, Graph and Metrics pages.")
        : Wearer != null ? L10n.F($"{Who}'s settings from their phone.")
        : Following() ? L10n.F($"Waiting for {Who}'s settings. Sukrara's defaults are used until they arrive.")
        : L10n.T("Not following anyone, so Sukrara's defaults are used.");

    /// <summary>Where a read-only (mirrored) value comes from, said after it: "from Marta" while the wearer's settings
    /// apply, "Sukrara's default" before their settings arrived. Empty in This PC's own (editable).</summary>
    public string MirrorSource =>
        Editable ? "" : Wearer != null ? L10n.F($"from {Who}") : L10n.T("Sukrara's default");

    // MARK: card settings

    /// <summary>The card settings in use (the panel's; each place may show its own time).</summary>
    public GraphConfig Graph => GraphConfig.Load(Store, Wearer);

    /// <summary>The card's settings in use, with whether the readings are a pump's (<see cref="Graph"/> doesn't know it: it
    /// is the source's).</summary>
    GraphConfig ArrowGraph => Graph with { PumpArrows = PumpArrows() };

    /// <summary><i>Same as your pump</i> / <i>Same as your sensor's app</i> (Readings › Trend arrow; mirrored): on, the two
    /// below wait.</summary>
    public bool TrendSame
    {
        get => Graph.TrendSame.IsOn(pump: PumpArrows());
        set => UpdateGraph(g => g with { TrendSame = value ? Core.TrendSame.On : Core.TrendSame.Off });
    }

    /// <summary><i>How the trend is calculated</i>: the one in use. While <see cref="TrendSame"/> is on that is the rate
    /// that comes with each reading, or where none comes the calculation that stands in for it. A pick is the person's own
    /// choice, which turning <see cref="TrendSame"/> off brings back.</summary>
    public TrendSetting Trend
    {
        get => !TrendSame ? Graph.Trend
            : ArrowArrives() ? TrendSetting.Sensor : ArrowGraph.UsedTrend.Otherwise ?? TrendSetting.OwnStandard;
        set => UpdateGraph(g => g with { Trend = value });
    }

    /// <summary><i>How the arrow looks</i>, the same way.</summary>
    public ArrowStyle Arrows
    {
        get => ArrowGraph.DrawnArrows;
        set => UpdateGraph(g => g with { Arrows = value });
    }

    /// <summary>Where every arrow takes the trend from now.</summary>
    public TrendSetting UsedTrend => ArrowGraph.UsedTrend.Setting;

    /// <summary>A range or time setting in use.</summary>
    public double Number(WindowsSettings.Number n) => new GraphSource(Store, Wearer).Number(n);

    public void SetNumber(double v, WindowsSettings.Number n)
    {
        if (Editable && Store.SetNumber(v, n)) Change();
    }

    /// <summary>A place's own time shown (0 = Same as the panel): always this PC's (docs/38).</summary>
    public double PlaceHours(GraphPlace p) => Store.Number(p.Hours);

    public void SetPlaceHours(double v, GraphPlace p)
    {
        if (Store.SetNumber(v, p.Hours)) Change();
    }

    /// <summary>A part of the graph on the panel's card, which the widgets follow.</summary>
    public bool Shows(GraphPart part) => part.In(Graph);

    public void Show(GraphPart part, bool on)
    {
        if (part.Own is { } own) Set(on, own);
        else UpdateGraph(g => part.Put(g, on));
    }

    /// <summary>The widgets' own of a part (null = Same as the panel); always this PC's.</summary>
    public bool? WidgetsShow(GraphPart part) => PlaceOverride.FromStored(Store.Value(part.Widgets)).Own;

    public void SetWidgetsShow(GraphPart part, bool? own) => Set(PlaceOverride.FromOwn(own).RawValue, part.Widgets);

    /// <summary>The widgets' own <i>Metrics shown</i> (null = Same as the panel); always this PC's.</summary>
    public int? WidgetsMetrics
    {
        get => int.TryParse(Store.Value(WindowsSettings.WidgetMetricsCount), CultureInfo.InvariantCulture, out var n)
            ? n : null;
        set => Set(
            value?.ToString(CultureInfo.InvariantCulture) ?? PlaceOverride.Same.RawValue,
            WindowsSettings.WidgetMetricsCount);
    }

    /// <summary><i>When they don't fit</i>: this PC's own, also while the rest comes from the wearer.</summary>
    public bool MetricsSmaller
    {
        get => Graph.MetricsSmaller;
        set => Set(value ? "smaller" : "fewer", WindowsSettings.MetricsFit);
    }

    /// <summary>Changes this PC's card settings (Custom only): <paramref name="change"/> edits the current ones, the result
    /// is stored.</summary>
    public void UpdateGraph(Func<GraphConfig, GraphConfig> change)
    {
        if (Editable) WriteGraph(change(Graph));
    }

    /// <summary>Changes the pump's mirrored rows (Custom only), like the card's other settings.</summary>
    public void UpdatePump(Func<PumpLook, PumpLook> change) => UpdateGraph(g => g with { Pump = change(g.Pump) });

    /// <summary>The level of the line to add, as chosen in the row; null = none chosen yet.</summary>
    public double? NewLine
    {
        get;
        set
        {
            field = value;
            Change();
        }
    }

    /// <summary>It counts from the key that makes it right, so <i>Add</i> adds what stands in the field.</summary>
    public NumberDraft LineDraft => field ??= new NumberDraft(Change);

    public void AddLine(double mgdl)
    {
        NewLine = null;
        UpdateGraph(g => g with
        {
            Lines = GraphConfig.ParseLines(GraphConfig.LinesText([.. g.Lines, (int)mgdl])),
        });
    }

    public void RemoveLine(int mgdl) => UpdateGraph(g => g with { Lines = [.. g.Lines.Where(l => l != mgdl)] });

    public bool RangesChanged => Graph.Bands != new Bands();
    public void ResetRanges() => UpdateGraph(g => g with { Bands = new Bands() });

    /// <summary>The treatments' marks as Sukrara starts them: a pump user's without their mute lines
    /// (<c>PumpLook.Marks</c>).</summary>
    MarkShow StartMarks => PumpLook.Marks(MarkShow.Defaults, pump: HasPump);
    public bool MarksChanged => Graph.Marks != StartMarks;
    public void ResetMarks()
    {
        var marks = StartMarks;
        UpdateGraph(g => g with { Marks = marks });
    }

    public bool RingOrderChanged => Graph.RingOrder != new GraphConfig().RingOrder;
    public void ResetRingOrder() => UpdateGraph(g => g with { RingOrder = new GraphConfig().RingOrder });

    /// <summary><paramref name="g"/> with what the Metrics page shows at its defaults; the ranges stay.</summary>
    static GraphConfig MetricsReset(GraphConfig g)
    {
        var d = new GraphConfig();
        return g with
        {
            Slots = d.Slots,
            LastOn = d.LastOn,
            LastShown = d.LastShown,
            MetricsShown = d.MetricsShown,
            MetricsSmaller = d.MetricsSmaller,
            MainLeft = d.MainLeft,
            TemporaryBefore = d.TemporaryBefore,
            Pump = g.Pump with { Statuses = d.Pump.Statuses },
            RingRange = d.RingRange,
            RingMarks = d.RingMarks,
            RingOrder = d.RingOrder,
        };
    }

    /// <summary>Any setting of the Metrics page differs from the defaults.</summary>
    public bool MetricsChanged => Graph != MetricsReset(Graph) || WidgetsMetrics != null;

    /// <summary><i>Reset metrics</i> (after the question): the metrics, the last treatment and the rings' look back to their
    /// defaults; the ranges stay.</summary>
    public void ResetMetrics()
    {
        if (!Editable) return;
        UpdateGraph(MetricsReset);
        WidgetsMetrics = null;
    }

    /// <summary><paramref name="g"/> with what the Graph page shows at its defaults; what the other pages show (ranges and
    /// trend arrow, metrics and last treatment, pump) stays. Android <c>GraphSection.All</c>.</summary>
    GraphConfig GraphReset(GraphConfig g)
    {
        var d = new GraphConfig();
        return g with
        {
            Hours = d.Hours,
            Side = d.Side,
            ColumnCrown = d.ColumnCrown,
            GridHours = d.GridHours,
            Marks = StartMarks,
            Lines = d.Lines,
            CountdownHours = d.CountdownHours,
            IobGraph = d.IobGraph,
            PumpLine = d.PumpLine,
            Pump = g.Pump with
            {
                Line = d.Pump.Line,
                Bands = d.Pump.Bands,
                Reservoir = d.Pump.Reservoir,
                Battery = d.Pump.Battery,
            },
        };
    }

    /// <summary>Any setting of the Graph page differs from the defaults (the places' own ones included).</summary>
    public bool GraphChanged =>
        Graph != GraphReset(Graph) || GraphPart.AllCases.Any(p => !Shows(p) || WidgetsShow(p) != null)
        || GraphPlace.AllCases.Any(p => PlaceHours(p) != p.Hours.Format.Default);

    /// <summary><i>Reset graph settings</i> (after the question): what the Graph page shows back to its defaults, the
    /// widgets' own included; the other pages' settings stay.</summary>
    public void ResetGraph()
    {
        if (!Editable) return;
        foreach (var p in GraphPlace.AllCases) Store.Set(p.Hours.Format.Default, p.Hours.Spec);
        foreach (var part in GraphPart.AllCases)
        {
            Store.Set(PlaceOverride.Same.RawValue, part.Widgets);
            if (part.Own is { } own) Store.Set(true, own);
        }
        UpdateGraph(GraphReset);
    }

    /// <summary>Stores every mirrored card setting of <paramref name="g"/> in its stored form.</summary>
    void WriteGraph(GraphConfig g)
    {
        void N(double v, WindowsSettings.Number n) => Store.SetNumber(v, n);
        void S<T>(T v, SettingSpec<T> spec) where T : notnull => Store.Set(v, spec);
        N(g.Bands.VeryLow, WindowsSettings.BandVeryLow);
        N(g.Bands.Low, WindowsSettings.BandLow);
        N(g.Bands.Tight, WindowsSettings.BandTight);
        N(g.Bands.High, WindowsSettings.BandHigh);
        N(g.Bands.VeryHigh, WindowsSettings.BandVeryHigh);
        N(g.Bands.ExtremelyHigh, WindowsSettings.BandExtremelyHigh);
        N(g.Hours, WindowsSettings.GraphHours);
        N(g.GridHours, WindowsSettings.GridHours);
        N(g.CountdownHours, WindowsSettings.CountdownHours);
        S(g.Slots is { } slots ? GraphConfig.SlotsText(slots) : "", WindowsSettings.Slots);
        S(g.MetricsShown.ToString(CultureInfo.InvariantCulture), WindowsSettings.MetricsCount);
        S(g.MetricsSmaller ? "smaller" : "fewer", WindowsSettings.MetricsFit);
        S(g.MainLeft ? "left" : "right", WindowsSettings.MetricsSide);
        S(g.TemporaryBefore ? "before" : "after", WindowsSettings.TemporaryPlace);
        S(g.RingRange.RawValue, WindowsSettings.RingRange);
        S(GraphConfig.RingOrderText(g.RingOrder), WindowsSettings.RingOrder);
        S(g.RingMarks, WindowsSettings.RingMarks);
        S(g.Side, WindowsSettings.Side);
        S(g.ColumnCrown, WindowsSettings.ColumnCrown);
        S(g.Marks.SettingsText, WindowsSettings.Marks);
        S(GraphConfig.LinesText(g.Lines), WindowsSettings.Lines);
        S(g.LastOn, WindowsSettings.LastTreatment);
        N(g.LastShown.Rapid / 3600, WindowsSettings.LastRapidHours);
        N(g.LastShown.Carbs / 3600, WindowsSettings.LastCarbsHours);
        S(g.TrendSame.RawValue, WindowsSettings.TrendSame);
        S(g.Trend.RawValue, WindowsSettings.Trend);
        S(g.Arrows.RawValue, WindowsSettings.ArrowStyle);
        // the pump's mirrored rows (the shape is this PC's own, never written from here)
        var p = g.Pump;
        S(p.Corrections, WindowsSettings.PumpCorrections);
        N(p.WindowMin, WindowsSettings.PumpWindow);
        S(p.Scale.Auto, WindowsSettings.PumpScaleAuto);
        N(p.Scale.ColourTimes, WindowsSettings.ColourTimes);
        N(p.Scale.ColourDays, WindowsSettings.ColourDays);
        N(p.Scale.ColourExtra, WindowsSettings.ColourExtra);
        N(p.Scale.TipTimes, WindowsSettings.TipTimes);
        N(p.Scale.TipDays, WindowsSettings.TipDays);
        N(p.Scale.TipExtra, WindowsSettings.TipExtra);
        S(p.Reservoir.RawValue, WindowsSettings.ReservoirFormat);
        S(p.Battery.RawValue, WindowsSettings.BatteryFormat);
        S(PumpLook.ModeNamesText(p.ModeNames), WindowsSettings.PumpModeNames);
        S(g.IobGraph, WindowsSettings.IobGraph);
        S(g.PumpLine, WindowsSettings.PumpLine);
        S(PumpLook.KindsText(p.Line), WindowsSettings.PumpLineKinds);
        S(PumpLook.BandsText(p.Bands), WindowsSettings.PumpBands);
        S(PumpLook.StatusesText(p.Statuses), WindowsSettings.PumpStatus);
        Change();
    }

    // MARK: the pump (schema section `pump`)

    /// <summary>A pump sends active insulin: the metrics not chosen start with it, and it can be chosen.</summary>
    public bool SendsIob => PumpState().Source?.Caps.SendsIob == true;

    /// <summary>They use a pump (each device's own; schema <c>source.pump</c>): one was chosen.</summary>
    public bool PumpUser => Store.UsesPump;

    /// <summary>They have a pump, whether or not its data comes.</summary>
    public bool HasPump => PumpUser || PumpState().Source != null;

    /// <summary>The pump used (null = no pump). The first one takes the treatments' mute lines off this PC's own
    /// <i>Treatments on the graph</i>, none puts them back (the pump defaults, <c>PumpLook.Marks</c>).</summary>
    public void UsePump(PumpSystem? pump)
    {
        var had = PumpUser;
        Store.Set(pump?.RawValue ?? PumpSystem.None, WindowsSettings.SourcePump);
        if (had != (pump != null))
            Store.Set(
                PumpLook.Marks(
                    MarkShow.ParseSettings(Store.Value(WindowsSettings.Marks)), pump: pump != null).SettingsText,
                WindowsSettings.Marks);
        PumpChanged();
        // another pump, or none: where her alarms ring was said of the one before (SPEC §2 "Alert sources")
        if (pump is null || Alerts.Settings.RingsPump != pump.Value.RawValue) ForgetRings();
        Change();
    }

    /// <summary>Where her alarms ring was answered about another pump: every alert rings as set and the panel asks again,
    /// also when its tip was closed for the pump before.</summary>
    public void ForgetRings()
    {
        if (Alerts.Settings.Rings.Count == 0) return;
        Alerts.Update(s => s with { Rings = [] });
        Store.Set(false, WindowsSettings.AlertRingsTipClosed);
        RingsForgotten();
    }

    /// <summary>The active-insulin shape: a person's own look, never mirrored.</summary>
    public PumpShapeKind PumpShape
    {
        get => PumpShapeKind.FromRawValue(Store.Value(WindowsSettings.PumpShape)) ?? PumpShapeKind.Drop;
        set => Set(value.RawValue, WindowsSettings.PumpShape);
    }

    /// <summary>The treatments' mute lines show (any kind's).</summary>
    public bool MuteLines => PumpLook.MuteLines(Graph.Marks);

    /// <summary>Why what needs a pump's data is greyed (docs/SETTINGS.md §2; Android <c>pumpNeeds</c>): no pump, with the
    /// way to choose one, or one whose data doesn't come; null = it comes.</summary>
    public Greyed? PumpNeeds =>
        PumpState().Source != null ? null
        : PumpUser ? new Greyed(L10n.T("Sukrara has no data from your pump"))
        : new Greyed(
            L10n.T("Needs an insulin pump"),
            Missing(SettingsPane.Source) is null ? new GreyedFix(L10n.T("Choose pump…"), () => Go("source/choosePump")) : null);

    /// <summary>Why active insulin can't be used: <see cref="PumpNeeds"/>, or a pump that doesn't send it.</summary>
    public Greyed? InsulinNeeds => PumpNeeds ?? Greyed.Unless(SendsIob, L10n.T("Your pump doesn't send this"));

    /// <summary>Why a mirrored setting can't be changed here: it comes from the wearer, or Sukrara's defaults are in use.
    /// </summary>
    public Greyed? Mirrored => Greyed.Theirs(!Editable);

    /// <summary>The connected pump's name ("MiniMed 780G"); null = none, or not known.</summary>
    public string? PumpName => PumpState().Source?.Model is { } model ? SetCatalog.Pumps.GetValueOrDefault(model) : null;

    // MARK: this PC's own

    public GlucoseUnit Unit
    {
        get => Store.Unit;
        set => Set(value.RawValue, WindowsSettings.Unit);
    }

    /// <summary>The look of the glucose on the taskbar and floating (Settings › Taskbar).</summary>
    public MenubarStyle MenubarStyle => new(Store);

    /// <summary>Active insulin beside the glucose on the taskbar ("124 2.4u"): this PC's own.</summary>
    public bool MenubarPumpIob
    {
        get => BarText.FromStored(Store.Value(WindowsSettings.MenubarPumpIob)).Insulin;
        set => Set((value ? BarText.WithInsulin : BarText.Glucose).RawValue, WindowsSettings.MenubarPumpIob);
    }

    /// <summary>One of this PC's own choices with nothing else to do when it changes.</summary>
    public void Choose<T>(T value, SettingSpec<T> spec) where T : notnull => Set(value, spec);

    /// <summary>What Windows turns down for Sukrara now (its banners, its sound).</summary>
    ValueSet<string> QuietDown => Notifications()?.Permission.Down ?? [];
    ValueSet<string> QuietHidden => QuietWarning.Decode(Store.Value(WindowsSettings.QuietHidden));

    /// <summary>Banners or sound are down and the person hid the panel's warning: Settings › Alerts says so, with <i>Show
    /// warning</i>.</summary>
    public bool QuietWarningHidden => QuietDown.Count > 0 && !QuietWarning.Shown(down: QuietDown, hidden: QuietHidden);

    /// <summary><i>Show warning</i>: the panel warns again (<c>AppModel.HideQuietWarning</c>).</summary>
    public Action ShowQuietWarning { get; set; } = () => { };

    /// <summary>Why a test alert of <paramref name="kind"/> sent now can't be seen or heard; null = nothing known.</summary>
    public TestAlertHold? TestAlertHold(AlertKind kind) => Notifications() is not { } n ? null
        : App.TestAlertHold.Of(
            n.Permission, n.DoNotDisturb && FocusStatus?.AlertsThrough != true, Alerts.Settings[kind].Alarm,
            Alerts.Settings.SoundPack(kind), Sound());

    /// <summary>The last test alert sent, and whether Windows showed it; null = none since its page was opened.</summary>
    public (AlertKind Kind, bool Shown)? Tested { get; private set; }

    /// <summary>How a test alert went.</summary>
    public void TestSent(AlertKind kind, bool shown)
    {
        Tested = (kind, shown);
        Change();
    }

    /// <summary>Where Sukrara stands with <i>Do not disturb</i> (#184); null = this run posts no notifications.</summary>
    public FocusStatus? FocusStatus =>
        Notifications() is { } n
            ? App.FocusStatus.Of(Store.Value(WindowsSettings.ThroughFocus), n.TimeSensitive) : null;

    // MARK: alert settings

    /// <summary>The alert rules in use as the Alerts page shows them: the wearer's mirrored values, the defaults or this
    /// PC's own; what isn't mirrored is always this PC's. Her <i>Alert sources</i> only on her own glucose (SPEC §2).
    /// </summary>
    public AlertSettings ShownAlerts
    {
        get
        {
            var s = Alerts.Settings.InUse(SettingsFrom, Wearer);
            return FollowsSomeoneElse() ? s with { Rings = [] } : s;
        }
    }

    /// <summary>The mirrored alert rows (levels, repeats, quiet times) are read-only outside Custom: they come from the
    /// wearer or the defaults.</summary>
    public bool AlertsMirrored => !Editable;
}

/// <summary>A store with nothing in it and "Settings from: Wearer": loads only what the wearer sent (else the defaults).
/// </summary>
sealed class WearerOnly : SettingsStoring
{
    public T Value<T>(SettingSpec<T> spec) where T : notnull =>
        spec.Key == WindowsSettings.SettingsFrom.Key && SettingsFrom.Wearer.RawValue is T wearer
            ? wearer : spec.DefaultValue;

    public void Set<T>(T value, SettingSpec<T> spec) where T : notnull =>
        throw new NotSupportedException("only what the wearer sent is read here");
}
