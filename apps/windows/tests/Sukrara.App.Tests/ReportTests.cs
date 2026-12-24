// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Diagnostics;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

public class ReportTests
{
    const double Now = 1_800_000_000;

    /// <summary>Every 5 minutes for <paramref name="days"/>, at <paramref name="mgdl"/> of its number back from now.
    /// </summary>
    static ValueList<GraphReading> Readings(int days, Func<int, double> mgdl) =>
        [.. Enumerable.Range(0, days * 288).Select(i => new GraphReading(Now - i * 300, mgdl(i))).Reverse()];

    static GlucoseReport Report(IReadOnlyList<GraphReading> readings, int days, GlucoseUnit unit = GlucoseUnit.Mgdl) =>
        GlucoseReport.Of(readings, days, Now, new GraphConfig(), unit);

    static (string Share, bool? Met) Row(GlucoseReport report, GlucoseReport.RowKind kind)
    {
        var row = report.Rows.First(r => r.Kind == kind);
        return (row.Share, row.Met);
    }

    /// <summary>A steady 154 mg/dL: all in range, the average just misses its goal (&lt; 154), GMI 6.99 % meets &lt; 7
    /// %, CV 0.</summary>
    [Fact]
    public void ReportNumbersForASteadyValue()
    {
        AppLanguage.Forced = AppLanguage.Es;
        var r = Report(Readings(14, _ => 154), 14);
        Assert.False(r.Empty || r.LowCoverage);
        Assert.Equal(("100", true), Row(r, GlucoseReport.RowKind.Target));
        Assert.Equal("0", Row(r, GlucoseReport.RowKind.Below).Share);
        Assert.Equal(("154 mg/dL", false), (r.Average.Value, r.Average.Met));
        Assert.StartsWith("7,0 %", r.Gmi.Value);
        Assert.True(r.Gmi.Met);
        Assert.Equal(("0,0 %", true), (r.Cv.Value, r.Cv.Met));
        Assert.Single(r.Bar);
    }

    /// <summary>Half the time at 60 (low), half at 120: the shares and goals follow the time-in-range rules
    /// (ShareText). </summary>
    [Fact]
    public void ReportSharesAndGoals()
    {
        var readings = Readings(7, i => i % 2 == 0 ? 60 : 120);
        var r = Report(readings, 7, GlucoseUnit.Mmol);
        Assert.Equal(("50", false), Row(r, GlucoseReport.RowKind.Below));
        Assert.True(Row(r, GlucoseReport.RowKind.VeryLow).Met);
        Assert.EndsWith("mmol/L", r.Average.Value);
        // a week of data in a 30-day report: under the 70 % a report needs
        Assert.True(Report(readings, 30).LowCoverage);
        Assert.True(Report([], 1).Empty);
    }

    /// <summary>90 days of 1-minute readings (129,600): a debug build is slower than what people run, and the count is
    /// off the UI thread; this only stops it from ever taking seconds.</summary>
    [Fact]
    public void NinetyDaysOfMinuteReadingsAreCheap()
    {
        const int count = 90 * 1440;
        ValueList<GraphReading> minutes =
            [.. Enumerable.Range(0, count).Select(i => new GraphReading(Now - (count - 1 - i) * 60.0, 100 + i % 120))];
        var times = Enumerable.Range(0, 5).Select(_ =>
        {
            var start = Stopwatch.GetTimestamp();
            Assert.False(Report(minutes, 90).Empty);
            return Stopwatch.GetElapsedTime(start).TotalMilliseconds;
        }).Order().ToList();
        Assert.True(times[2] < 2000, $"{times[2]:F0} ms");
    }

    [Fact]
    public void TheNoteIsLouderTheLessDataThereIs()
    {
        AppLanguage.Forced = AppLanguage.En;
        Assert.Null(ReportText.Note(CoverageNote.None, "98"));
        Assert.Equal("Readings cover 60\u00A0% of this period", ReportText.Note(CoverageNote.Quiet, "60")!.Title);
        Assert.Equal("Only 34\u00A0% of this period has readings", ReportText.Note(CoverageNote.Clear, "34")!.Title);
        Assert.Equal(
            ("Too little data", "3\u00A0% has readings · goals not marked"),
            (ReportText.Note(CoverageNote.Strong, "3")!.Title, ReportText.Note(CoverageNote.Strong, "3")!.Text));
        Assert.Equal(
            ("Goal < 5%: met", "Goal < 5%: missed", "Goal < 5%"),
            (ReportText.Goal("< 5%", true), ReportText.Goal("< 5%", false), ReportText.Goal("< 5%", null)));
    }

#if DEBUG
    // MARK: the page's model, over the made-up person: two weeks, of which one day is still to come

    readonly FakeClock clock = new();
    readonly InMemorySettingsStore settings = new();

    ReportModel Page() => new(MadeUpPerson.Of(clock, settings));

    /// <summary>The period is remembered (90 days too); a stored value that is none of the periods falls back to 14
    /// days. </summary>
    [Fact]
    public Task ReportPeriodIsRemembered() => MainThread.Run(() =>
    {
        var page = Page();
        Assert.Equal(14, page.Days);
        page.Days = 7;
        Assert.Equal(7, settings.Value(WindowsSettings.ReportDays));
        page.Days = 90;
        Assert.Equal(90, Page().Days);
        settings.Set(5, WindowsSettings.ReportDays);
        Assert.Equal(14, Page().Days);
    });

    /// <summary>The report is counted off the UI thread; the one before stays, faded, until the new one is there; and
    /// nothing is counted twice.</summary>
    [Fact]
    public Task ItIsCountedOffTheUiThread() => MainThread.Run(async () =>
    {
        var page = Page();
        var changes = 0;
        page.Changed += () => changes++;
        page.Recount();
        Assert.Null(page.Report);
        Assert.False(page.Stale);
        await MainThread.Until(() => page.Report != null);
        Assert.Equal(14, page.Report!.Days);
        Assert.False(page.Report.LowCoverage);
        page.Recount();
        await Task.Delay(50, TestContext.Current.CancellationToken);
        Assert.Equal(1, changes);
        page.Days = 90;
        Assert.True(page.Stale);
        await MainThread.Until(() => !page.Stale);
        Assert.Equal((90, true, "16"), (page.Report.Days, page.Report.LowCoverage, page.Report.Coverage));
    });

    /// <summary>A period chosen while another is counted: the last one chosen shows, whatever ends first.</summary>
    [Fact]
    public Task TheLastPeriodChosenShows() => MainThread.Run(async () =>
    {
        var page = Page();
        var seen = new List<int>();
        page.Changed += () => { if (page.Report is { } r) seen.Add(r.Days); };
        page.Days = 90;
        page.Days = 30;
        page.Days = 1;
        await MainThread.Until(() => page.Report?.Days == 1);
        await Task.Delay(50, TestContext.Current.CancellationToken);
        Assert.Equal([1], seen);
    });

    /// <summary><i>Export CSV…</i>: each period writes its own range under its own name; the menu marks the report's
    /// own. </summary>
    [Fact]
    public Task CsvPeriods() => MainThread.Run(async () =>
    {
        var page = Page();
        foreach (var (days, period) in new[]
        {
            (1, GlucoseCsv.Period.D7), (7, GlucoseCsv.Period.D7), (14, GlucoseCsv.Period.D14),
            (30, GlucoseCsv.Period.D30), (90, GlucoseCsv.Period.All),
        })
        {
            page.Days = days;
            Assert.Equal(period, page.OwnPeriod);
        }
        Assert.Contains(GlucoseCsv.Period.Sensor, page.Periods); // the made-up person's sensor is known
        async Task<(string Name, int Rows)> Written(GlucoseCsv.Period period)
        {
            var export = (await page.Export(period, clock.Now))!;
            var lines = export.Text().Split("\r\n");
            return (export.FileName, lines.Count(l => l.StartsWith("Sukrara,", StringComparison.Ordinal)));
        }
        var (week, all) = (await Written(GlucoseCsv.Period.D7), await Written(GlucoseCsv.Period.All));
        Assert.StartsWith("sukrara-glucose-", week.Name);
        Assert.EndsWith(".csv", week.Name);
        Assert.InRange(week.Rows, 7 * 280, 7 * 300);
        Assert.InRange(all.Rows, 14 * 280, 14 * 300);
        Assert.NotEqual(week.Name, all.Name);
    });

    /// <summary>The file is whole, in UTF-8, and written over an older one.</summary>
    [Fact]
    public Task TheCsvIsSaved() => MainThread.Run(async () =>
    {
        var path = Path.Combine(Path.GetTempPath(), $"sukrara-report-{Guid.NewGuid()}.csv");
        await File.WriteAllTextAsync(path, "old", TestContext.Current.CancellationToken);
        try
        {
            var export = (await Page().Export(GlucoseCsv.Period.D7, clock.Now))!;
            await export.Save(path);
            Assert.Equal(export.Text(), await File.ReadAllTextAsync(path, TestContext.Current.CancellationToken));
        }
        finally { File.Delete(path); }
    });
#endif
}
