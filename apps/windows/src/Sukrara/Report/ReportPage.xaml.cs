// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Shapes;
using Microsoft.Windows.Storage.Pickers;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.Desktop;

/// <summary>The Glucose report (ReportWindow.swift's <c>ReportView</c>): the period, the report
/// (<see cref="GlucoseReport"/>), <i>Export CSV…</i> with a period of its own.</summary>
sealed partial class ReportPage : Page, IShown
{
    static readonly Log log = new("report");

    readonly Desk desk;
    readonly ReportModel model;
    readonly ActButton export;
    /// <summary>What <see cref="Numbers"/> shows, so that it is laid out again only for another.</summary>
    (GlucoseReport? Report, bool Failed, bool Dark)? drawn;
    bool shown;
    bool exporting;

    internal ReportPage(Desk desk)
    {
        this.desk = desk;
        model = new ReportModel(desk.Model);
        InitializeComponent();
        foreach (var days in GlucoseReport.Periods)
            Periods.Items.Add(new SelectorBarItem { Text = ReportText.Period(days), Tag = days });
        Periods.SelectedItem = Periods.Items.First(i => (int)i.Tag == model.Days);
        ExportPlace.Content = export = new ActButton(Export);
        ActualThemeChanged += (_, _) => Update();
    }

    public void Shown(string? where)
    {
        if (!shown)
        {
            model.Changed += Update;
            desk.Model.Changed += Count;
        }
        shown = true;
        // the days before what is held may have come while it was away
        desk.Model.LoadHistory();
        Count();
    }

    public void Hidden()
    {
        if (shown)
        {
            model.Changed -= Update;
            desk.Model.Changed -= Count;
        }
        shown = false;
    }

    void Count()
    {
        model.Recount();
        Update();
    }

    void PeriodChosen(SelectorBar sender, SelectorBarSelectionChangedEventArgs e)
    {
        if (sender.SelectedItem?.Tag is int days) model.Days = days;
    }

    void Update() => Safely.Show("the report", Lay, () =>
    {
        drawn = null;
        Numbers.Children.Clear();
    });

    void Lay()
    {
        export.Act = Export;
        // the last numbers stay, faded, while another period is counted
        Numbers.Opacity = model.Stale ? 0.4 : 1;
        var dark = ActualTheme == ElementTheme.Dark;
        if (drawn == (model.Report, model.Failed, dark)) return;
        Numbers.Children.Clear();
        if (model.Failed) Numbers.Children.Add(Kit.Text("KitWrong", L10n.T("The report can't be shown now.")));
        else if (model.Report is { } report)
            foreach (var part in Parts(report, dark)) Numbers.Children.Add(part);
        drawn = (model.Report, model.Failed, dark);
    }

    // MARK: the numbers

    IEnumerable<UIElement> Parts(GlucoseReport report, bool dark)
    {
        var title = Kit.Text("KitStrong", L10n.T("Time in ranges"));
        AutomationProperties.SetHeadingLevel(title, AutomationHeadingLevel.Level2);
        var share = report.Coverage + " %";
        var active = Kit.Text("KitDetail", report.Empty ? "" : L10n.F($"Sensor active {share}"));
        yield return Columns([(title, null), (active, GridLength.Auto)]);
        if (report.Empty)
        {
            yield return Kit.Text("KitValue", L10n.T("No readings in this period yet."));
            yield break;
        }
        if (ReportText.Note(report.Note, report.Coverage) is { } note)
            yield return report.Note == CoverageNote.Quiet ? Kit.Text("KitDetail", note.Title) : new Notice(note);
        var rows = new StackPanel { Spacing = 4 };
        foreach (var row in report.Rows)
        {
            rows.Children.Add(Row(row));
            if (row.Kind is GlucoseReport.RowKind.Above or GlucoseReport.RowKind.Tight) rows.Children.Add(Line());
        }
        yield return Columns([(Bar(report, dark), new GridLength(10)), (rows, null)]);
        yield return Line();
        var metrics = new StackPanel { Spacing = 8 };
        foreach (var (name, metric) in new[]
        {
            (L10n.T("Average glucose"), report.Average), (L10n.T("GMI"), report.Gmi),
            (L10n.T("Variability (CV)"), report.Cv),
        })
            metrics.Children.Add(Spoken(
                [
                    (Kit.Text("KitStrong", name), new GridLength(152)), (Kit.Text("KitTitle", metric.Value), null),
                    (Goal(metric.Goal, metric.Met), GridLength.Auto),
                ], name, metric.Value, ReportText.Goal(metric.Goal, metric.Met)));
        yield return metrics;
        yield return Kit.Text("KitDetail", L10n.T("Goals for type 1 and type 2 diabetes (international consensus)."));
    }

    SpokenRow Row(GlucoseReport.Row row)
    {
        var name = ReportText.Label(row.Kind);
        var share = Kit.Text(row.Strong ? "KitStrong" : "KitTitle", row.Share + "%");
        share.TextAlignment = TextAlignment.Right;
        return Spoken(
            [
                (Kit.Text(row.Strong ? "KitStrong" : "KitValue", name), new GridLength(136)),
                (Kit.Text("KitDetail", row.Range), new GridLength(88)), (share, new GridLength(56)),
                (row.Goal is { } goal ? Goal(goal, row.Met) : new Border(), null),
            ], name, row.Range, row.Share + "%", row.Goal is { } said ? ReportText.Goal(said, row.Met) : "");
    }

    /// <summary>The stacked bar, very high on top, each range's share of its height. The rows beside it say
    /// it.</summary>
    static Grid Bar(GlucoseReport report, bool dark)
    {
        var bar = new Grid { RowSpacing = 2 };
        foreach (var piece in report.Bar)
        {
            var part = new Rectangle { MinHeight = 1, Fill = GlucoseReport.Color(piece.Band, dark).Brush() };
            AutomationProperties.SetAccessibilityView(part, AccessibilityView.Raw);
            Grid.SetRow(part, bar.RowDefinitions.Count);
            bar.RowDefinitions.Add(new RowDefinition { Height = new GridLength(piece.Share, GridUnitType.Star) });
            bar.Children.Add(part);
        }
        return bar;
    }

    /// <summary>A goal: with its check when met; in the secondary text's colour where there is no verdict.</summary>
    Border Goal(string goal, bool? met)
    {
        var (chip, text) = met switch
        {
            true => ("GoalChipMet", "GoalTextMet"),
            false => ("GoalChipMissed", "GoalTextMissed"),
            null => ("GoalChip", "GoalText"),
        };
        return new Border
        {
            Style = (Style)Resources[chip],
            Child = new TextBlock { Style = (Style)Resources[text], Text = (met == true ? "✓ " : "") + goal },
        };
    }

    Border Line() => new() { Style = (Style)Resources["Line"] };

    /// <summary>Parts side by side; a width of null takes the room that is left.</summary>
    static Grid Columns(IEnumerable<(FrameworkElement Part, GridLength? Width)> parts)
    {
        var line = new Grid { ColumnSpacing = 12 };
        foreach (var (part, width) in parts)
        {
            Grid.SetColumn(part, line.ColumnDefinitions.Count);
            line.ColumnDefinitions.Add(new ColumnDefinition { Width = width ?? new GridLength(1, GridUnitType.Star) });
            line.Children.Add(part);
        }
        return line;
    }

    static SpokenRow Spoken(IEnumerable<(FrameworkElement, GridLength?)> parts, params IEnumerable<string> says) =>
        new(Columns(parts), string.Join(", ", says.Where(s => s.Length > 0)));

    // MARK: Export CSV…

    /// <summary>The export's button: its periods, the report's own first.</summary>
    Act Export => new(L10n.T("Export CSV…"), () => { })
    {
        Greyed = Greyed.Unless(model.HasReadings, L10n.T("No readings to export yet.")) ?? Greyed.During(exporting),
        Menu =
        [
            Of(model.OwnPeriod), null, .. model.Periods.Where(p => p != model.OwnPeriod).Select(Of),
        ],
    };

    Act Of(GlucoseCsv.Period period) => new(ReportText.Title(period), () => MainActor.Start(() => Save(period)));

    async Task Save(GlucoseCsv.Period period)
    {
        Saved.Say(null);
        NotSaved.Say(null);
        exporting = true;
        Update();
        try
        {
            if (await model.Export(period, DateTimeOffset.Now) is not { } csv) return;
            var name = System.IO.Path.GetFileNameWithoutExtension(csv.FileName);
            var picker = new FileSavePicker(XamlRoot.ContentIslandEnvironment.AppWindowId)
            {
                SuggestedFileName = name,
                DefaultFileExtension = ".csv",
            };
            picker.FileTypeChoices.Add("CSV", [".csv"]);
            if (await picker.PickSaveFileAsync() is not { } file) return;
            await csv.Save(file.Path);
            Saved.Say(L10n.F($"Saved as {System.IO.Path.GetFileName(file.Path)}"));
        }
        catch (Exception e)
        {
            // the folder can't be written, the file is open in another program, the dialog didn't open: Windows says
            // which, and the app goes on
            log.Error("the CSV wasn't saved", e);
            NotSaved.Say(L10n.F($"The file couldn't be saved: {e.Message}"));
        }
        finally
        {
            exporting = false;
            Update();
        }
    }
}
