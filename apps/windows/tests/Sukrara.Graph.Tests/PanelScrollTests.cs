// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.RegularExpressions;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Graph.Tests;

/// <summary>The overview's graph scrolled and zoomed (contracts/graph/layout/scenes.json <c>scroll</c>; Android's twin:
/// PanelScrollTest.kt): each case is drawn with the view the panel gives once it has arrived at a window (its end and
/// length, the visible readings' y range: <c>ChartEase</c>, whose own tests are the app's), and the graph shows only
/// what is in its window. It equals the graph drawn with the visible data alone (every reading and treatment outside
/// the window removed, now = the window's end, the time shown = the window's length): the % column, the y range, the
/// range labels, the lines, the distribution and the plot; the Now pill shows only while scrolled or zoomed; treatment
/// labels only up to rules.json <c>treatmentLabels</c>; and the font-independent <c>expect</c> of each case, which
/// every app checks.</summary>
public partial class PanelScrollTests
{
    const double Now = GraphFixtures.Now;

    /// <summary>The panel's overview over <paramref name="readings"/> at <paramref name="now"/>.</summary>
    static CardLayout Card(
        IReadOnlyList<GraphReading> readings, IEnumerable<GraphMark> marks, double now, GraphConfig config,
        double? end = null, double? span = null)
    {
        var away = end != null || span != null;
        var y = GlucoseCard.YRange(CardSurface.MenubarCard, config, readings, end ?? now, span);
        var view = away ? new ChartView(end ?? now, y, Now: 1, Span: span) : null;
        var data = new CardData { Readings = readings.ToValueList(), Marks = [.. marks], Now = now };
        var size = new Size(340, 196);
        return GraphFixtures.OnCanvas(size.Width, size.Height, ctx => GlucoseCard.Draw(
            ctx, size, data.Readings, data.Marks, now,
            CardSurface.MenubarCard.Style(config, null, sensor: null, words: CardWords.En),
            GlucoseCard.Palette(CardSurface.MenubarCard, dark: false, contrast: false), CardSurface.MenubarCard,
            CardPart.All, metricsOf: data.Metrics, alerts: data.Alerts, view: view));
    }

    [GeneratedRegex(@"\s*\[[^]]*\]", RegexOptions.CultureInvariant)]
    private static partial Regex Bracketed();

    [Fact]
    public void ScrolledAndZoomedWindowsShowOnlyTheirData()
    {
        var root = Contracts.Object("graph/layout/scenes.json");
        var scroll = root.Child("scroll");
        IReadOnlyList<Scene> scenes = [.. scroll.Array("scenes").Select(Scene.Of), .. Scene.All];
        var most = Contracts.Object("graph/layout/rules.json").Child("treatmentLabels").Number("maxHours") * 3600;
        Assert.Equal(most, GlucoseGraph.LabelsMaxS);
        var config = new GraphConfig();
        var b = config.Bands;
        GraphFixtures.Each(scroll.Array("cases").Select(c => c.Named(
            $"{c.String("scene")} back {c.Number("back")} span {c.Number("span")}")), c =>
        {
            var scene = scenes.First(s => s.Id == c.String("scene"));
            var (back, span) = (c.Number("back")!.Value, c.Number("span"));
            var length = span ?? config.Hours * 3600.0;
            double end = Now - back, from = end - length;
            var visible = scene.Readings.Where(r => r.T >= from - 60 && r.T <= end).ToList();
            var marks = scene.Marks.Where(m => m.T >= from && m.T <= end).ToList();
            var scrolled = Card(scene.Readings, scene.Marks, Now, config, back > 0 ? end : null, span);
            var alone = Card(visible, marks, end, config with { Hours = (int)(length / 3600) });
            static string Info(CardLayout l, string n) => string.Join(",", l.All(n).Select(e => e.Info));
            static string Box(CardLayout l, string n) => l.First(n)?.Box is { } r
                ? string.Join(",", new[] { r.MinX, r.MinY, r.MaxX, r.MaxY }.Select(v => CardLayout.Dp(v, l.D))) : "-";
            List<string> same = ["chart.pct", "chart.y", "chart.values", "chart.markers", "chart.lines"];
            if (scrolled.First("chart.markers") == null) same.Add("time.text");
            foreach (var n in same) Assert.True(Info(scrolled, n) == Info(alone, n), $"{n}: the visible data alone");
            string[] places = ["chart.distribution", "chart.distribution.dots", "chart.distribution.cut", "chart.plot"];
            foreach (var n in places)
                Assert.True(Box(scrolled, n) == Box(alone, n), $"{n}: the visible data alone");
            // the y range is the visible readings'
            int lo = (int)visible.Min(r => r.V), hi = (int)visible.Max(r => r.V);
            Assert.Equal(
                $"{Math.Max(GlucoseStats.MinMg, Math.Min(Math.Min(b.Low - 22, b.VeryLow - 6), lo - 6))}-"
                + $"{Math.Min(GlucoseStats.MaxMg, Math.Max(Math.Max(b.High + 40, b.VeryHigh + 8), hi + 8))}",
                Info(scrolled, "chart.y"));
            Assert.Equal(
                back > 0 ? $"{(int)((from - Now) / 60)}m..{(int)((end - Now) / 60)}m" : "",
                Info(scrolled, "chart.window"));
            var labelled = scrolled.All("chart.label").Count > 0;
            var labels = marks.Any(m => m.K != "note" && config.Marks.Label(m.K));
            Assert.Equal(length <= most && labels, labelled);
            Assert.Equal(back > 0 || span != null, scrolled.First("chart.now") != null);
            // the shared, font-independent answer
            foreach (var n in c.Expect.Keys)
                Assert.Equal(
                    c.Expect.String(n), string.Join(",", scrolled.All(n).Select(e => Bracketed().Replace(e.Info, ""))));
        });
    }
}
