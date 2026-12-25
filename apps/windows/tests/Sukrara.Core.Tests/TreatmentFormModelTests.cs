// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Testing;
using Picked = Sukrara.Core.TreatmentForm.When.Picked;

namespace Sukrara.Core.Tests;

/// <summary>contracts/treatments/treatment-form.json.</summary>
public class TreatmentFormModelTests
{
    static readonly Json root = Contracts.Object("treatments/treatment-form.json");

    static long Epoch(string s) => DateTimeOffset.Parse(s, CultureInfo.InvariantCulture).ToUnixTimeSeconds();

    [Fact]
    public void LimitsMatchTheContract()
    {
        var l = root.Child("limits");
        Assert.Equal(l.Number("units"), TreatmentForm.MaxUnits);
        Assert.Equal(l.Number("grams"), TreatmentForm.MaxGrams);
        Assert.Equal(l.Int("noteBytes"), Treatment.NoteBytes);
    }

    [Fact]
    public void Forms()
    {
        var check = new Check();
        foreach (var c in root.Array("forms"))
        {
            var f = new TreatmentForm.Fields(c.Text("rapid"), c.Text("long"), c.Text("carbs"), c.Text("note"));
            var want = c["entries"] == null ? null : c.Array("entries").Select(
                e => (RawValues.FromRawValue<Treatment.Kind>(e.Items[0].Str)!.Value, e.Items[1].GetDouble(), e.Items[2].Str!))
                .ToValueList();
            check.Equal(want, f.Entries, c.Name);
            check.Equal(want?.Count > 0, f.CanSave, c.Name);
        }
        check.Done(atLeast: 20);
    }

    [Fact]
    public void Filters()
    {
        var check = new Check();
        foreach (var c in root.Array("filters"))
            check.Equal(c.String("out"), TreatmentForm.FilterAmount(c.Text("in")), c.Text("in"));
        check.Done();
        Assert.Equal("a b", TreatmentForm.FilterNote("a\nb", "old"));
        Assert.Equal("old", TreatmentForm.FilterNote(new string('a', 101), "old"));
    }

    /// <summary>The picked day and time, of a new entry and of one that has a time.</summary>
    [Fact]
    public void PickedDays()
    {
        var check = new Check();
        foreach (var c in root.Array("days"))
        {
            var zone = TimeZoneInfo.FindSystemTimeZoneById(c.Text("zone"));
            var day = DateOnly.ParseExact(c.Text("day"), "yyyy-MM-dd", CultureInfo.InvariantCulture);
            var pick = c.Text("pick").Split(':').Select(p => int.Parse(p, CultureInfo.InvariantCulture)).ToArray();
            var now = Epoch(c.Text("now"));
            var when = new TreatmentForm.When(c.String("own") is { } own ? Epoch(own) : null, zone) with
            {
                Pick = new Picked.At(new(day.Year, day.Month, day.Day), pick[0] * 60 + pick[1]),
            };
            var want = c.String("at") is { } at ? Epoch(at) : (long?)null;
            check.Equal(want, when.Resolve(now, zone), c.Name);
            check.Equal(want == null, when.Later(now, zone), c.Name);
        }
        check.Done(atLeast: 40);
    }

    /// <summary><i>Now</i> and minutes ago count from the moment of saving; an entry nobody touches keeps its exact
    /// time. </summary>
    [Fact]
    public void NowAndMinutesAgoCountFromTheSaving()
    {
        Assert.Equal(1000, new TreatmentForm.When().Resolve(1000));
        Assert.Equal(99_100, new TreatmentForm.When(new Picked.Ago(15)).Resolve(100_000));
        Assert.Equal(99_400, new TreatmentForm.When(new Picked.Ago(15)).Resolve(100_300));
        Assert.Equal(12_345, new TreatmentForm.When(12_345).Resolve(99_999_999));
        // another device's clock is ahead
        Assert.Equal(12_345, new TreatmentForm.When(12_345).Resolve(100));
        Assert.Equal([5, 10, 15, 20, 30], TreatmentForm.AgoMinutes);
    }

    /// <summary>The day buttons keep the time of day: <i>now</i>'s is the present one, minutes ago what it was
    /// then.</summary>
    [Fact]
    public void ADayKeepsTheTimeOfDay()
    {
        var zone = TimeZoneInfo.FindSystemTimeZoneById("Europe/Madrid");
        var now = Epoch("2026-06-15T12:30:20Z");
        var today = new TreatmentForm.Day(2026, 6, 15);
        Assert.Equal(new TreatmentForm.Day(2026, 5, 31), today.Adding(-15));
        Picked Moved(Picked pick, TreatmentForm.Day day, long at) =>
            new TreatmentForm.When(pick).Moved(day, at, zone).Pick;
        var yesterday = today.Adding(-1);
        Assert.Equal(new Picked.At(today, 14 * 60 + 30), Moved(new Picked.Now(), today, now));
        Assert.Equal(new Picked.At(yesterday, 14 * 60 + 10), Moved(new Picked.Ago(20), yesterday, now));
        Assert.Equal(new Picked.At(today, 1214), Moved(new Picked.At(yesterday, 1214), today, now));
        // ten past midnight, 20 min ago was yesterday's 23:50: today starts at the present time
        var night = Epoch("2026-06-14T22:10:00Z");
        Assert.Equal(new Picked.At(today, 10), Moved(new Picked.Ago(20), today, night));
        Assert.Equal(new Picked.At(yesterday, 23 * 60 + 50), Moved(new Picked.Ago(20), yesterday, night));
        TreatmentForm.DayChoice? Choice(Picked pick) => new TreatmentForm.When(pick).Choice(now, zone);
        Assert.Equal(TreatmentForm.DayChoice.Now, Choice(new Picked.Now()));
        Assert.Null(Choice(new Picked.Ago(5)));
        Assert.Equal(TreatmentForm.DayChoice.Today, Choice(new Picked.At(today, 0)));
        Assert.Equal(TreatmentForm.DayChoice.Yesterday, Choice(new Picked.At(yesterday, 0)));
        Assert.Equal(TreatmentForm.DayChoice.Other, Choice(new Picked.At(today.Adding(-2), 0)));
    }

    /// <summary>A note that is too long is its beginning: not one letter from further on that would still fit.</summary>
    [Fact]
    public void ALongNoteIsCutWhereItNoLongerFits()
    {
        var beginning = new string('a', Treatment.NoteBytes - 1);
        Assert.Equal(beginning, Treatment.Truncated(beginning + "\u00e9bc"));
        Assert.Equal(beginning + "b", Treatment.Truncated(beginning + "bc"));
    }

    [Fact]
    public void SavedEntriesAreAComputers()
    {
        var ts = new TreatmentForm.Fields(Rapid: "4", Carbs: "30").Treatments(100, 100_000);
        Assert.Equal([Treatment.Kind.Rapid, Treatment.Kind.Carbs], ts.Select(t => t.K));
        Assert.All(ts, t => Assert.True(t is { O: Treatment.Origin.Mac, T: 100, Del: false }));
    }
}
