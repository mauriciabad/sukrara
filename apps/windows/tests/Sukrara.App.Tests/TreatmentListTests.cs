// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The Treatments page's list changes only where something is different.</summary>
public class TreatmentListTests
{
    static readonly DateTimeOffset now = new(2026, 12, 16, 11, 54, 0, TimeSpan.Zero);
    readonly TreatmentsModel model = new([], canWrite: true, new RecordingSender(), new FakeClock(now));
    readonly TreatmentList list = new();

    static Treatment Carbs(string id, double hoursAgo, double grams = 30) =>
        new(Treatment.Kind.Carbs, grams, now.AddHours(-hoursAgo).ToUnixTimeSeconds(), 1, Treatment.Origin.Phone, Id: id);

    void Show(DateTimeOffset at, params Treatment[] entries)
    {
        model.Sync(entries, new Dictionary<string, TreatmentDeliveryState>(), canWrite: true);
        list.Show(model, at, TimeZoneInfo.Utc);
    }

    string[] Ids => [.. list.Days.Select(d => string.Join(" ", d.Select(l => l.Row.Id)))];

    [Fact]
    public void LinesComeAndGoWhereTheyBelong()
    {
        Show(now, Carbs("a", 1), Carbs("b", 3), Carbs("y", 20));
        Assert.Equal(["a b", "y"], Ids);
        Assert.Equal(["Today", "Yesterday"], list.Days.Select(d => d.Title));
        var (a, today) = (list.Days[0][0], list.Days[0]);
        var said = 0;
        a.Changed += () => said++;
        // one between two, one gone, another day: what stays is the same line
        Show(now, Carbs("a", 1), Carbs("m", 2), Carbs("y", 20), Carbs("z", 50));
        Assert.Equal(["a m", "y", "z"], Ids);
        Assert.True(today == list.Days[0] && a == list.Days[0][0] && said == 0);
        // changed: the line says so and stays
        Show(now, Carbs("a", 1, grams: 45), Carbs("m", 2));
        Assert.True(a == list.Days[0][0] && said == 1 && a.Row.Title == "45g carbs");
        // moved to another time: it moves
        Show(now, Carbs("a", 4, grams: 45), Carbs("m", 2));
        Assert.Equal(["m a"], Ids);
        Show(now);
        Assert.Empty(list.Days);
    }

    [Fact]
    public void TheTimeGoesOnInTheLines()
    {
        Show(now, Carbs("a", 1));
        Assert.EndsWith(" · 1h ago", list.Days[0][0].Row.When);
        Show(now.AddHours(13), Carbs("a", 1));
        Assert.EndsWith(" · 14h ago", list.Days[0][0].Row.When);
        Assert.Equal("Yesterday", list.Days[0].Title);
    }

    /// <summary>Deleted with <i>Undo</i> offered, then taken back: the same place in the list.</summary>
    [Fact]
    public async Task ADeletedLineComesBack()
    {
        var mine = Carbs("a", 1) with { O = Treatment.Origin.Mac };
        var sent = new Dictionary<string, TreatmentDeliveryState> { ["a"] = TreatmentDeliveryState.Sent };
        model.Sync([mine, Carbs("b", 3)], sent, canWrite: true);
        list.Show(model, now, TimeZoneInfo.Utc);
        Assert.Equal([true, false], list.Days[0].Select(l => l.Row.CanChange));
        await model.Delete(model.Rows[0]);
        list.Show(model, now, TimeZoneInfo.Utc);
        Assert.Equal(["b"], Ids);
        await model.UndoLast();
        list.Show(model, now, TimeZoneInfo.Utc);
        Assert.Equal(["a b"], Ids);
    }
}
