// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The Glucose report page's state: the period (remembered in <c>report.days</c>), the report over the
/// wearer's readings (<see cref="GlucoseReport"/>, every number from the renderer's stats, counted off the UI thread)
/// and what <i>Export CSV…</i> writes. Used on the UI thread.</summary>
sealed partial class ReportModel
{
    static readonly Log log = new("report");

    readonly AppModel app;
    Count? counted;
    MainTask? counting;
    int days;

    public ReportModel(AppModel app)
    {
        this.app = app;
        var stored = app.Settings.Value(WindowsSettings.ReportDays);
        days = GlucoseReport.Periods.Contains(stored) ? stored : GlucoseReport.DefaultDays;
    }

    /// <summary>The page shows something else: a report was counted, or a period chosen.</summary>
    public event Action? Changed;

    public int Days
    {
        get => days;
        set
        {
            if (days == value) return;
            days = value;
            app.Settings.Set(value, WindowsSettings.ReportDays);
            Recount();
            Changed?.Invoke();
        }
    }

    /// <summary>The report last counted (null before the first count): for <see cref="Days"/>, or for the period chosen
    /// before while the new one is counted (the page fades it).</summary>
    public GlucoseReport? Report { get; private set; }

    /// <summary>The last count failed: there is no report, and the page says so.</summary>
    public bool Failed { get; private set; }

    /// <summary>What a count is over: the period, its end (the 5-minute step), the settings it is written in and the
    /// history loaded.</summary>
    sealed record Count(int Days, double End, GlucoseUnit Unit, GraphConfig Config, int Loads);

    Count Wanted => new(
        days, GlucoseReport.End(app.Now.TimeIntervalSince1970), app.Unit, app.Graph, app.HistoryLoads);

    /// <summary>Counts the report again when anything it is counted over changed: 90 days of 1-minute readings are
    /// about 130,000, so on another thread; a count already running for something older is dropped. The page calls it
    /// as it shows, and with every change of the model.</summary>
    public void Recount()
    {
        var wanted = Wanted;
        if (wanted == counted) return;
        counted = wanted;
        counting?.Cancel();
        var (readings, now) = (Held, app.Now.TimeIntervalSince1970);
        counting = MainActor.Start(async stop =>
        {
            GlucoseReport? report = null;
            try { report = await Task.Run(() => Of(readings, wanted, now), stop); }
            // the app goes on without its report, and its alerts with it
            catch (Exception e) when (e is not OperationCanceledException)
            {
                log.Error("the report wasn't counted", e);
            }
            if (stop.IsCancellationRequested) return;
            (Report, Failed) = (report, report is null);
            Changed?.Invoke();
        });
    }

    static GlucoseReport Of(ValueList<Reading> readings, Count count, double now) => GlucoseReport.Of(
        [.. readings.Select(r => new GraphReading(r))], count.Days, now, count.Config, count.Unit);

    /// <summary>Everything the app holds: 90 days, the longest period.</summary>
    ValueList<Reading> Held => app.Readings(DateTimeOffset.MinValue);

    /// <summary>The period being counted isn't the one shown yet.</summary>
    public bool Stale => Report is { } report && report.Days != days;

    public bool HasReadings => app.NewestReading != null;
}

/// <summary>The words of the report.</summary>
static partial class ReportText
{
    /// <summary>"1 day", "14 days".</summary>
    public static string Period(int days) => days == 1 ? L10n.T("1 day") : L10n.F($"{days} days");

    public static string Label(GlucoseReport.RowKind kind) => kind switch
    {
        GlucoseReport.RowKind.VeryHigh => L10n.T("Very high"),
        GlucoseReport.RowKind.High => L10n.T("High"),
        GlucoseReport.RowKind.Above => L10n.T("Above range"),
        GlucoseReport.RowKind.Target => L10n.T("Target"),
        GlucoseReport.RowKind.Tight => L10n.T("Very good"),
        GlucoseReport.RowKind.Low => L10n.T("Low"),
        GlucoseReport.RowKind.VeryLow => L10n.T("Very low"),
        GlucoseReport.RowKind.Below => L10n.T("Below range"),
        _ => throw new ArgumentOutOfRangeException(nameof(kind), kind, "has no name"),
    };

    /// <summary>What Narrator says of a goal: whether it is met, or the goal alone where too little data can't tell.
    /// </summary>
    public static string Goal(string goal, bool? met) => met switch
    {
        true => L10n.F($"Goal {goal}: met"),
        false => L10n.F($"Goal {goal}: missed"),
        null => L10n.F($"Goal {goal}"),
    };

    /// <summary>The coverage note, louder the less of the period has data (contracts/graph/report <c>notes</c>), one
    /// short line each: the owner found the warnings too long. null = enough data, nothing to say.</summary>
    public static NoticeContent? Note(CoverageNote note, string coverage)
    {
        var share = coverage + "\u00A0%";
        return note switch
        {
            CoverageNote.Quiet => new(L10n.F($"Readings cover {share} of this period"), Tone: NoticeTone.Note),
            CoverageNote.Clear => new(L10n.F($"Only {share} of this period has readings"), Tone: NoticeTone.Note),
            CoverageNote.Strong => new(
                L10n.T("Too little data"), L10n.F($"{share} has readings · goals not marked"), NoticeTone.Note),
            _ => null,
        };
    }
}
