// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Settings in the window (docs/65, 5): a start page with every page, the path as the way back, the search, the
/// resets, and what each change keeps.</summary>
public class SettingsWindowTests
{
    [Fact]
    public void EveryPageHasItsOwnNameHelpAndPicture()
    {
        var panes = SettingsPane.AllCases;
        Assert.Equal(panes.Count, panes.Select(p => p.Title).Distinct().Count());
        Assert.Equal(panes.Count, panes.Select(p => p.Help).Distinct().Count());
        Assert.Equal(panes.Count, panes.Select(p => p.Picture).Distinct().Count());
    }

    /// <summary>The Mac's order, with Windows' own page after General.</summary>
    [Fact]
    public void ThePagesComeInTheirOrder() => Assert.Equal(
        [
            SettingsPane.General, SettingsPane.Taskbar, SettingsPane.Source, SettingsPane.Alerts, SettingsPane.Readings,
            SettingsPane.Graph, SettingsPane.Metrics, SettingsPane.Pump, SettingsPane.InfusionSet,
        ], SettingsPane.AllCases);

    [Fact]
    public void TheStartPageListsEveryPageAndSaysWhichIsMissing()
    {
        var m = Scratch.Settings();
        var rows = SettingsForms.Shown(Scratch.Host(m)).Rows.OfType<PageRow>().ToList();
        Assert.Equal(SettingsPane.AllCases.Select(p => p.Title), rows.Select(r => r.Title));
        foreach (var (row, pane) in rows.Zip(SettingsPane.AllCases))
            Assert.Equal(pane.Exists ? null : "Not in this version yet", row.Reason);
        rows[3].Open();
        Assert.Equal(["Settings", "Alerts"], m.Path);
    }

    [Fact]
    public void ThePathGoesBack()
    {
        var m = Scratch.Settings();
        m.Go("alerts/very_low");
        Assert.Equal(["Settings", "Alerts", "Very low"], m.Path);
        Assert.True(m.Back());
        Assert.Equal(["Settings", "Alerts"], m.Path);
        m.Go("alerts/very_low");
        m.UpTo(0);
        Assert.Equal(["Settings"], m.Path);
        Assert.False(m.Back());
        // a place that no longer exists opens what is known of it
        m.Go("alerts/gone");
        Assert.Equal(["Settings", "Alerts"], m.Path);
        m.Go("ranges");
        Assert.Equal(["Settings"], m.Path);
    }

    /// <summary>What went wrong with the settings' file stands over the pages.</summary>
    [Fact]
    public void AFileThatWasntSavedIsSaidFirst()
    {
        var m = Scratch.Settings();
        m.StoreTrouble = () => new NoticeContent("Not saved");
        Assert.IsType<NoticeRow>(SettingsForms.Shown(Scratch.Host(m)).Rows.First());
    }

    // MARK: the search

    [Fact]
    public void TheSearchFindsARowWhereverItIsAndOpensItsPage()
    {
        var m = Scratch.Settings(own: true);
        var host = Scratch.Host(m);
        Assert.Empty(SettingsSearch.Find(host, "  "));
        Assert.Empty(SettingsSearch.Find(host, "zeppelin"));
        var found = SettingsSearch.Find(host, "COLOUR order");
        Assert.NotEmpty(found);
        found[0].Open();
        Assert.Equal("Settings", m.Path[0]);
        Assert.Contains("Metrics", m.Path);
        Assert.Contains(SettingsForms.Shown(host).Rows, r => r.Title == "Colour order");
    }

    /// <summary>Typed without its accents, it is the same word.</summary>
    [Fact]
    public void TheSearchDoesntMindAccents()
    {
        AppLanguage.Forced = AppLanguage.Es;
        try
        {
            var host = Scratch.Host(Scratch.Settings(own: true));
            var with = SettingsSearch.Find(host, "gráfica");
            Assert.NotEmpty(with);
            Assert.Equal(with.Select(f => f.Path), SettingsSearch.Find(host, "grafica").Select(f => f.Path));
        }
        finally { AppLanguage.Forced = null; }
    }

    // MARK: the trend

    /// <summary>#315: <i>Same as your pump</i> is the parent of how the trend is calculated and how the arrow looks. On, both
    /// show the pump's; off, the person's own choices come back, also the ones made before a pump came.</summary>
    [Fact]
    public void SameAsYourPumpIsTheParentOfBothChoices()
    {
        var m = Scratch.Settings(own: true);
        Assert.True(!m.TrendSame && m.Trend == TrendSetting.Balanced && m.Arrows == ArrowStyle.Turning);
        m.Trend = TrendSetting.Quick;
        m.Arrows = ArrowStyle.Stepped;
        m.PumpArrows = () => true;
        // a pump that sends its arrow: on until the person chooses
        Assert.True(m.TrendSame);
        Assert.Equal(
            (TrendSetting.Pump, TrendSetting.Sensor, ArrowStyle.Stacked), (m.UsedTrend, m.Trend, m.Arrows));
        m.TrendSame = false;
        Assert.Equal("off", m.Store.Value(WindowsSettings.TrendSame));
        Assert.Equal((TrendSetting.Quick, TrendSetting.Quick, ArrowStyle.Stepped), (m.UsedTrend, m.Trend, m.Arrows));
        // by the pump alone, with the person's own arrow
        m.Trend = TrendSetting.Sensor;
        Assert.Equal((TrendSetting.Pump, ArrowStyle.Stepped), (m.UsedTrend, m.Arrows));
        // the pump goes: the same choice is the sensor's rate, and *Same as your sensor's app* its look
        m.PumpArrows = () => false;
        Assert.Equal(TrendSetting.Sensor, m.UsedTrend);
        m.Arrows = ArrowStyle.Turning;
        m.Trend = TrendSetting.Smooth;
        m.TrendSame = true;
        Assert.Equal((TrendSetting.Sensor, TrendSetting.Sensor, ArrowStyle.Stepped), (m.UsedTrend, m.Trend, m.Arrows));
        // no rate comes: what stands in shows as the one in use
        m.ArrowArrives = () => false;
        Assert.Equal(TrendSetting.Smooth, m.Trend);
        m.TrendSame = false;
        Assert.Equal((TrendSetting.Smooth, ArrowStyle.Turning), (m.Trend, m.Arrows));
    }

    // MARK: the resets

    /// <summary>Every setting the Graph page shows, changed from its default.</summary>
    static readonly (string Name, Action<SettingsModel> Make)[] graphPage =
    [
        ("time shown", m => m.SetNumber(6, WindowsSettings.GraphHours)),
        ("time shown on widgets", m => m.SetPlaceHours(3, GraphPlace.Widget)),
        ("distribution", m => m.UpdateGraph(g => g with { Side = false })),
        ("crown", m => m.UpdateGraph(g => g with { ColumnCrown = false })),
        ("vertical lines", m => m.SetNumber(3, WindowsSettings.GridHours)),
        ("treatments", m => m.UpdateGraph(g => g with { Marks = g.Marks.Setting("rapid", "amount", false) })),
        ("lines", m => m.AddLine(150)),
        ("sensor countdown", m => m.SetNumber(12, WindowsSettings.CountdownHours)),
        ("the line's statuses", m => m.UpdatePump(p => p with { Line = [FloorKind.Stopped] })),
        ("the shading", m => m.UpdatePump(p => p with { Bands = [FloorKind.Stopped] })),
        ("what the reservoir says", m => m.UpdatePump(p => p with { Reservoir = BadgeFormat.Time })),
        ("what the battery says", m => m.UpdatePump(p => p with { Battery = BadgeFormat.Units })),
        .. GraphPart.AllCases.SelectMany(part => new (string, Action<SettingsModel>)[]
        {
            ($"{part}", m => m.Show(part, false)), ($"{part} on widgets", m => m.SetWidgetsShow(part, false)),
        }),
    ];

    /// <summary>A model whose card settings all differ from the defaults, on every page that has any.</summary>
    static SettingsModel EverythingChanged()
    {
        var m = Scratch.Settings(own: true);
        m.PumpShape = PumpShapeKind.Cookie;
        m.UpdateGraph(g => g with
        {
            // Readings
            Bands = new Bands { VeryLow = 50, Low = 75, Tight = 120, High = 160, VeryHigh = 220, ExtremelyHigh = 350 },
            TrendSame = TrendSame.Off,
            Trend = TrendSetting.Smooth,
            Arrows = ArrowStyle.Stepped,
            // Metrics
            Slots = [RingSpec.Insulin, new RingSpec(86_400), new RingSpec(14 * 86_400, Kind: SlotKind.Gmi)],
            MetricsShown = 2,
            MetricsSmaller = true,
            MainLeft = true,
            TemporaryBefore = true,
            RingRange = TirRange.Tight,
            RingOrder = [.. g.RingOrder.Reverse()],
            RingMarks = false,
            LastOn = false,
            LastShown = new LastShown(3600, 3600),
            // Insulin pump
            Pump = g.Pump with { Statuses = [], Corrections = false, WindowMin = 60 },
        });
        foreach (var (_, make) in graphPage) make(m);
        return m;
    }

    /// <summary>#315: resetting the graph resets the Graph page's rows only: the ranges, the trend arrow, the metrics and the
    /// pump's look are other pages'.</summary>
    [Fact]
    public void ResettingTheGraphKeepsTheOtherPagesSettings()
    {
        var m = EverythingChanged();
        var (was, d) = (m.Graph, new GraphConfig());
        Assert.True(m.GraphChanged);
        m.ResetGraph();
        Assert.Equal(was with
        {
            Hours = d.Hours,
            Side = true,
            ColumnCrown = true,
            GridHours = d.GridHours,
            Marks = d.Marks,
            Lines = d.Lines,
            CountdownHours = d.CountdownHours,
            SensorTime = true,
            IobGraph = true,
            PumpLine = true,
            SetTime = true,
            Reservoir = true,
            Battery = true,
            Pump = was.Pump with
            {
                Line = d.Pump.Line,
                Bands = d.Pump.Bands,
                Reservoir = d.Pump.Reservoir,
                Battery = d.Pump.Battery,
            },
        }, m.Graph);
        Assert.Equal(0, m.PlaceHours(GraphPlace.Widget));
        Assert.All(GraphPart.AllCases, p => Assert.Null(m.WidgetsShow(p)));
        Assert.True(m.RangesChanged && m.MetricsChanged);
        Assert.False(m.GraphChanged);
    }

    /// <summary>The button waits until something the page shows differs, and one reset puts each back.</summary>
    [Fact]
    public void EachGraphSettingAloneCanBeReset()
    {
        foreach (var (name, make) in graphPage)
        {
            var m = Scratch.Settings(own: true);
            Assert.False(m.GraphChanged, name);
            make(m);
            Assert.True(m.GraphChanged, name);
            m.ResetGraph();
            Assert.False(m.GraphChanged, name);
            Assert.Equal(new GraphConfig(), m.Graph);
        }
    }

    /// <summary>A pump user's treatments start without their mute lines: resetting keeps them so.</summary>
    [Fact]
    public void ResettingKeepsAPumpUsersMuteLinesOff()
    {
        var m = Scratch.Settings(own: true);
        m.UsePump(PumpSystem.MiniMed);
        Assert.True(!m.MuteLines && !m.MarksChanged && !m.GraphChanged);
        m.UpdateGraph(g => g with { Marks = g.Marks.Setting("rapid", "amount", false) });
        Assert.True(m.MarksChanged);
        m.ResetMarks();
        Assert.True(!m.MuteLines && !m.MarksChanged);
        m.AddLine(150);
        m.ResetGraph();
        Assert.True(!m.MuteLines && !m.GraphChanged);
    }

    /// <summary>The other resets touch only what their button stands under.</summary>
    [Fact]
    public void EveryOtherResetKeepsTheRest()
    {
        var d = new GraphConfig();
        void Check(Action<SettingsModel> reset, Func<GraphConfig, GraphConfig> expect)
        {
            var m = EverythingChanged();
            var expected = expect(m.Graph);
            reset(m);
            Assert.Equal(expected, m.Graph);
            Assert.Equal((3, (bool?)false), (m.PlaceHours(GraphPlace.Widget), m.WidgetsShow(GraphPart.Sensor)));
        }
        Check(m => m.ResetRanges(), g => g with { Bands = d.Bands });
        Check(m => m.ResetMarks(), g => g with { Marks = d.Marks });
        Check(m => m.ResetRingOrder(), g => g with { RingOrder = d.RingOrder });
        Check(m => m.ResetMetrics(), g => g with
        {
            Slots = d.Slots,
            RingRange = d.RingRange,
            RingOrder = d.RingOrder,
            RingMarks = d.RingMarks,
            LastOn = d.LastOn,
            LastShown = d.LastShown,
            MetricsShown = d.MetricsShown,
            MetricsSmaller = d.MetricsSmaller,
            MainLeft = d.MainLeft,
            TemporaryBefore = d.TemporaryBefore,
            Pump = g.Pump with { Statuses = d.Pump.Statuses },
        });
    }

    /// <summary>With nothing changed there is nothing to reset, and each reset leaves nothing: its button waits.</summary>
    [Fact]
    public void WithNothingChangedThereIsNothingToReset()
    {
        void None(SettingsModel m)
        {
            Assert.False(m.RangesChanged);
            Assert.False(m.MarksChanged);
            Assert.False(m.RingOrderChanged);
            Assert.False(m.MetricsChanged);
            Assert.False(m.GraphChanged);
        }
        None(Scratch.Settings(own: true));
        var m = EverythingChanged();
        Assert.True(m.RangesChanged && m.MarksChanged && m.RingOrderChanged && m.MetricsChanged && m.GraphChanged);
        m.ResetRanges();
        m.ResetMetrics();
        m.ResetGraph();
        None(m);
    }

    /// <summary>A change to what a page holds isn't another page: its rows change in place, and the cursor stays.</summary>
    [Fact]
    public void AChangeOnAPageKeepsItsPath()
    {
        var m = Scratch.Settings(own: true);
        m.Go("graph");
        var at = m.Path;
        m.UpdateGraph(g => g with { Side = false });
        Assert.True(m.Path == at);
        m.Go("metrics");
        Assert.True(m.Path != at);
    }

    /// <summary>What comes from the wearer is never reset or written over from here.</summary>
    [Fact]
    public void MirroredSettingsCantBeReset()
    {
        var m = Scratch.Settings(WearerSettings.Of("""{"graph":{"low":65}}""", "Ana"));
        m.ResetRanges();
        m.ResetGraph();
        m.ResetMetrics();
        Assert.Equal(65, m.Graph.Bands.Low);
        Assert.False(m.Editable);
    }

    // MARK: About

    [Fact]
    public void AboutLinksToEveryOtherPublicPlatformOnce()
    {
        var pages = Contracts.Object("apps/pages.json");
        var devices = OtherDevice.All;
        Assert.Equal(pages.Keys.Count() - 1, devices.Count);
        foreach (var id in pages.Keys.Where(id => id != "windows"))
        {
            var device = Assert.Single(devices, d => d.Url == $"https://sukrara.mauri.app/{id}/");
            Assert.Equal(L10n.T($"Sukrara for {pages.String(id)}"), device.Name);
        }
    }

    [Fact]
    public void AboutWritesTheVersion()
    {
        Assert.Equal("https://sukrara.mauri.app/privacy", AboutView.Privacy);
        Assert.StartsWith("Version 0.14.5", AboutView.VersionLine("0.14.5"));
    }

    /// <summary>The licences of others' parts: a file of a release's, opened by its address whatever the person's name has in
    /// it; a development build has none.</summary>
    [Fact]
    public void TheLicencesOfAReleaseAreInAbout()
    {
        var app = Directory.CreateTempSubdirectory("sukrara ñ ").FullName;
        try
        {
            Assert.Null(AboutView.Notices(app));
            var file = Path.Combine(app, "THIRD-PARTY-NOTICES.txt");
            File.WriteAllText(file, "MIT");
            Assert.Equal(file, new Uri(AboutView.Notices(app)!).LocalPath);
        }
        finally { Directory.Delete(app, recursive: true); }
    }
}
