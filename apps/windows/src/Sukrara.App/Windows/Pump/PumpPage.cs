// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The Pump page's own state: the set change it just logged, which its confirmation offers to take back
/// (<i>Undo</i>) or to give another type (<i>Change</i>) for <see cref="UndoSeconds"/>, the app's Undo time (the
/// Treatments page's). Logging goes through the Treatments page's model, so the entry travels, edits and deletes like
/// every other. Used on the UI thread.</summary>
sealed class PumpPageModel(TreatmentsModel treatments, AppModel app, TimeSource? clock = null)
{
    public const double UndoSeconds = TreatmentsModel.UndoSeconds;

    /// <param name="Until">How long it can be taken back.</param>
    public sealed record LoggedChange(Treatment Treatment, DateTimeOffset Until);

    readonly TimeSource clock = clock ?? new SystemClock();

    /// <summary>What was logged here, or can be taken back, changed.</summary>
    public event Action? Changed;

    public LoggedChange? Logged
    {
        get;
        private set
        {
            if (field == value) return;
            field = value;
            Changed?.Invoke();
        }
    }

    DateTimeOffset Now => clock.Now;

    /// <summary>A change the log gave no answer about; null = none.</summary>
    Treatment? unconfirmed;

    /// <summary><i>Changed now</i> (or a chip's earlier time), with the set used last. Two quick presses are one change
    /// (<see cref="TreatmentsModel.LogSetChange"/>). Not logged: nothing says it is.</summary>
    public async Task<LogAnswer> LogChange(long t)
    {
        var (change, answer) = await treatments.LogSetChange(TreatmentWindows.SetChange(app.SetChoice, t, Now));
        unconfirmed = answer == LogAnswer.Unconfirmed ? change : null;
        if (answer == LogAnswer.Logged && Logged?.Treatment.Id != change.Id) Logged = Offered(change);
        return answer;
    }

    /// <summary>The log changed: the change nobody confirmed may be in it now.</summary>
    /// <returns>Whether it is: what said that it isn't confirmed goes.</returns>
    public bool Confirmed()
    {
        if (unconfirmed is not { } change || !treatments.IsLogged(change.Id)) return false;
        unconfirmed = null;
        Logged = Offered(change);
        return true;
    }

    public bool UndoAvailable => Logged?.Until > Now;

    LoggedChange Offered(Treatment t) => new(t, Now.AddingTimeInterval(UndoSeconds));

    TreatmentsModel.Row? RowOf(LoggedChange l) => treatments.Rows.FirstOrDefault(r => r.Id == l.Treatment.Id);

    /// <summary>Takes the logged change back (deleted like any entry: the Treatments page can undo that too). False =
    /// it is still in the log, and still offered.</summary>
    public async Task<bool> Undo()
    {
        if (Logged is not { } l) return true;
        if (RowOf(l) is { } row && !await treatments.Delete(row)) return false;
        Logged = null;
        return true;
    }

    /// <summary><i>Change</i>: the logged change gets another of her sets. Not logged: it stays as it was.</summary>
    public async Task<LogAnswer> ChangeType(string type)
    {
        if (Logged is not { } l || RowOf(l) is not { } row) return LogAnswer.Refused;
        var days = app.SetChoice.Days(type);
        var answer = await treatments.Edit(row, 0, row.Treatment.N, row.Treatment.T, (type, days));
        if (answer == LogAnswer.Logged) Logged = Offered(l.Treatment with { St = type, Sd = days });
        return answer;
    }

    public void Dismiss() => Logged = null;
}

/// <summary>The words of the Pump page.</summary>
static class PumpPageText
{
    /// <summary>"Day 2 of 3", "Due today", "1 day late".</summary>
    public static string SetState(int left, int life) => left switch
    {
        > 0 => L10n.F($"Day {life - left} of {life}"),
        0 => L10n.T("Due today"),
        -1 => L10n.T("1 day late"),
        _ => L10n.F($"{-left} days late"),
    };

    /// <summary>"Changed Mon 23 Dec 20:14", "Changed today 20:14".</summary>
    public static string Changed(long t, DateTimeOffset now)
    {
        var zone = TimeZoneInfo.Local;
        var time = Clock.Time(DateTimeOffset.FromUnixTimeSeconds(t));
        var day = DateOnly.FromDateTime(zone.LocalTime(t));
        var today = DateOnly.FromDateTime(zone.LocalTime(now.ToUnixTimeSeconds()));
        if (day == today) return L10n.F($"Changed today {time}");
        if (day == today.AddDays(-1)) return L10n.F($"Changed yesterday {time}");
        return L10n.F($"Changed {Clock.NamedDay(day)} {time}");
    }

    /// <summary>The source's name, one per source and the same as Android's Pump page ("CareLink", "Nightscout",
    /// "Medtrum EasyView"…); an unknown source its id.</summary>
    public static string Source(string id) => id switch
    {
        "minimed" or "carelink" => "CareLink",
        "medtrum" => "Medtrum EasyView",
        "sukrara" => "Sukrara",
        "tidepool" => "Tidepool",
        "tandem-source" => "Tandem Source",
        "synthetic" => L10n.T("the test pump"),
        _ => id == "nightscout" || id.StartsWith("nightscout:", StringComparison.Ordinal) ? "Nightscout" : id,
    };

    /// <summary>What the pump's active insulin counts.</summary>
    public static string Counts(IobCounts c) => c switch
    {
        IobCounts.Bolus => L10n.T("boluses only"),
        IobCounts.Net => L10n.T("net of basal"),
        IobCounts.Delivered => L10n.T("all insulin"),
        _ => throw new ArgumentOutOfRangeException(nameof(c), c, "counts what?"),
    };

    /// <summary>"From MiniMed · boluses only · 2m ago"; null = no pump is linked.</summary>
    public static string? Line(PumpState state, DateTimeOffset now)
    {
        if (state.Source is not { } source) return null;
        List<string> parts = [L10n.F($"From {Source(source.Id)}")];
        if (state.Status?.Iob?.Counts is { } counts) parts.Add(Counts(counts));
        if (state.Status?.T is { } t)
        {
            var minutes = (int)(Math.Max(0, now.ToUnixTimeSeconds() - t) / 60);
            parts.Add(minutes < 1 ? L10n.T("just now") : L10n.F($"{Durations.Compact(minutes)} ago"));
        }
        return string.Join(" · ", parts);
    }

    /// <summary>"Set changed 20:14 · Extended, 7 days".</summary>
    public static string Logged(Treatment t, IReadOnlyList<MySet> mine)
    {
        var at = Clock.Time(DateTimeOffset.FromUnixTimeSeconds(t.T));
        return SetTypeLook.TypeAndLength(t.St, t.Sd, mine) is { } what
            ? L10n.F($"Set changed {at} · {what}") : L10n.F($"Set changed {at}");
    }
}
