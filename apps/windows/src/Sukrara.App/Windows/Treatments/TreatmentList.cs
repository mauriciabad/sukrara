// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.ObjectModel;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>One line of the Treatments page, the same object as long as it is listed: only what it says changes, so the
/// line someone has the keyboard or the mouse on stays where it is.</summary>
sealed class TreatmentLineItem(TreatmentRow row)
{
    public event Action? Changed;

    public TreatmentRow Row
    {
        get;
        set
        {
            if (field == value) return;
            field = value;
            Changed?.Invoke();
        }
    } = row;

    /// <summary>Its doses are unfolded.</summary>
    public bool DosesOpen
    {
        get;
        set
        {
            field = value;
            Changed?.Invoke();
        }
    }
}

/// <summary>A day of the list, newest line first.</summary>
sealed class TreatmentDay(DateOnly day) : ObservableCollection<TreatmentLineItem>
{
    public event Action? TitleChanged;

    public DateOnly Day { get; } = day;

    /// <summary>"Today", which is <i>Yesterday</i> after midnight.</summary>
    public string Title
    {
        get;
        set
        {
            if (field == value) return;
            field = value;
            TitleChanged?.Invoke();
        }
    } = "";

    /// <summary>What Narrator says of the group.</summary>
    public override string ToString() => Title;
}

/// <summary>The Treatments page's list as the page's controls show it: <see cref="Show"/> changes only what is
/// different, so lines slide in and out instead of the list starting again. (SwiftUI does this by itself on the
/// Mac.)</summary>
sealed class TreatmentList
{
    public ObservableCollection<TreatmentDay> Days { get; } = [];

    public void Show(TreatmentsModel model, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        var pump = model.Pump();
        var ofPump = model.PumpEntries(pump);
        var readings = model.Readings();
        var days = TreatmentsModel.ByDay(model.Rows, now, pump, zone);
        Match(Days, days, d => d.Day, d => d.Day, d => new TreatmentDay(d.Day));
        for (var i = 0; i < days.Count; i++)
        {
            Days[i].Title = TreatmentsView.DayTitle(days[i].Day, now, zone);
            var rows = days[i].Rows.Select(item => TreatmentRow.Of(item, model, pump, ofPump, readings, now)).ToList();
            Match(Days[i], rows, line => line.Row.Id, row => row.Id, row => new TreatmentLineItem(row));
            for (var j = 0; j < rows.Count; j++) Days[i][j].Row = rows[j];
        }
    }

    /// <summary>Makes <paramref name="shown"/> hold one item for each of <paramref name="wanted"/>, in their order,
    /// keeping the ones it has.</summary>
    static void Match<T, W, K>(
        ObservableCollection<T> shown, IReadOnlyList<W> wanted, Func<T, K> keyOf, Func<W, K> wantedKey, Func<W, T> make)
        where K : notnull
    {
        var keys = wanted.Select(wantedKey).ToHashSet();
        for (var i = shown.Count - 1; i >= 0; i--)
            if (!keys.Contains(keyOf(shown[i]))) shown.RemoveAt(i);
        for (var i = 0; i < wanted.Count; i++)
        {
            var key = wantedKey(wanted[i]);
            var at = i;
            while (at < shown.Count && !keyOf(shown[at]).Equals(key)) at++;
            if (at == shown.Count) shown.Insert(i, make(wanted[i]));
            else if (at != i) shown.Move(at, i);
        }
        while (shown.Count > wanted.Count) shown.RemoveAt(shown.Count - 1);
    }
}
