// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;
using When = Sukrara.Core.TreatmentForm.When;

namespace Sukrara.App.Tests;

/// <summary>The set side of the Add treatment window (#315): what it records, what it corrects, and its
/// words.</summary>
public class QuickActionsTests
{
    /// <summary>Wednesday.</summary>
    static readonly DateTimeOffset now = new(2026, 12, 16, 11, 54, 0, TimeSpan.Zero);
    static readonly long nowS = now.ToUnixTimeSeconds();

    static QuickActions Quick(string[] types, string? next, int? days = 2) => new(() => new SetNow(
        new SetChoice([.. types.Select(t => new MySet(t, PumpSets.Set(t)!.Days))], next),
        days == null ? null : new PumpCard.Part(PartKind.Site, SiteLook.Set, Days: days), Zone: TimeZoneInfo.Utc));

    static When After(When when, When.Picked pick) => when with { Pick = pick };

    [Fact]
    public void ANewChangeRecordsTheSetUsedLast()
    {
        var q = Quick(["minimed-quick-set", "minimed-extended"], "minimed-extended");
        q.Start();
        Assert.True(q.CanSave && !q.Touched);
        Assert.True(q.Entry(now) is { K: Treatment.Kind.Site, A: 0, St: "minimed-extended", Sd: 7, N: "" } e && e.T == nowS);
        q.Type = "minimed-quick-set";
        q.Note = "  left arm ";
        q.When = After(q.When, new When.Picked.Ago(30));
        Assert.True(q.Touched);
        Assert.True(
            q.Entry(now) is { St: "minimed-quick-set", Sd: 3, N: "left arm" } other && other.T == nowS - 1800);
    }

    /// <summary>No set added: the change saves without one, and there's no badge to count from.</summary>
    [Fact]
    public void NoSetAdded()
    {
        var q = Quick([], null, days: null);
        q.Start();
        Assert.True(q.CanSave && q.Now().Part == null);
        Assert.True(q.Entry(now) is { St: null, Sd: null });
    }

    /// <summary>The change just logged keeps its id, its length and its time until each is changed.</summary>
    [Fact]
    public void TheChangeJustLoggedIsCorrected()
    {
        var logged = new Treatment(
            Treatment.Kind.Site, 0, nowS - 3605, 1, Treatment.Origin.Mac, "arm", Id: "s", St: "minimed-extended", Sd: 8);
        var q = Quick(["minimed-quick-set", "minimed-extended"], "minimed-extended");
        q.Start(logged, nowS - 100);
        Assert.True(!q.CanSave && q.Reservoir == null);
        q.Note = "belly";
        Assert.True(q.CanSave);
        Assert.Equal(logged with { N = "belly" }, q.Entry(now));
        // *Now* moves it off its own day
        Assert.Equal(logged.T, q.When.Own);
        q.When = After(q.When, new When.Picked.Now());
        Assert.Equal(nowS, q.Entry(now)?.T);
    }

    [Fact]
    public void ANewReservoirGivesItsTime()
    {
        var q = Quick(["minimed-extended"], "minimed-extended");
        q.Start(reservoir: nowS - 1320);
        Assert.False(q.Touched, "its time alone isn't something she typed");
        Assert.Equal(nowS - 1320, q.Entry(now)?.T);
        Assert.StartsWith("With the new reservoir · next ", SetChangeText.Line(q, q.Now(), now));
        q.When = After(q.When, new When.Picked.Now());
        Assert.StartsWith("Next change ", SetChangeText.Line(q, q.Now(), now));
    }

    /// <summary>A change logged late: any past day, and the next change follows it; later than now it can't be saved.
    /// </summary>
    [Fact]
    public void AChangeOfAnotherDay()
    {
        var q = Quick(["minimed-extended"], "minimed-extended");
        q.Start();
        var today = TreatmentForm.Day.Of(nowS);
        q.When = After(q.When, new When.Picked.At(today.Adding(-3), 12 * 60));
        Assert.True(q.Touched);
        Assert.Equal(today.Adding(-3), TreatmentForm.Day.Of(q.Entry(now)!.T));
        Assert.Equal($"Next change {SetChangeText.Day(20_807)}", SetChangeText.Line(q, q.Now(), now));
        q.When = After(q.When, new When.Picked.At(today.Adding(1), 0));
        Assert.Null(q.Entry(now));
    }

    [Fact]
    public void AnEpochDayByItsName() =>
        Assert.Equal(Clock.NamedDay(new DateOnly(2026, 12, 23)), SetChangeText.Day(20_810));

    [Fact]
    public void SpokenInFull()
    {
        Assert.Equal("Set change, due today", SetChangeText.Spoken(SetWord.Set, 0));
        Assert.Equal("Set change, 2 days left", SetChangeText.Spoken(SetWord.Set, 2));
        Assert.Equal("Pod change, 1 day late", SetChangeText.Spoken(SetWord.Pod, -1));
        Assert.Equal("Patch change", SetChangeText.Spoken(SetWord.Patch, null));
    }

    /// <summary><i>Add a set…</i> from the window: back from the list, the set that is new is the one that went in.
    /// </summary>
    [Fact]
    public void ASetAddedFromHereIsChosen()
    {
        ValueList<MySet> sets = [new("minimed-quick-set", 3)];
        var asked = 0;
        var q = new QuickActions(() => new SetNow(new SetChoice(sets, sets[0].Id), null)) { AddSet = () => asked++ };
        q.Start();
        sets = [.. sets, new("minimed-mio", 3)];
        q.SetsChanged(q.SetIds);
        Assert.True(q.Type == null, "added somewhere else: hers stays");
        q.Add();
        sets = [.. sets, new("own-1a2b3c4d", 4, "The blue one", "pod")];
        q.SetsChanged(q.SetIds);
        Assert.True(asked == 1 && q.Records == ("own-1a2b3c4d", 4));
        sets = [.. sets.Take(2)];
        q.SetsChanged(q.SetIds);
        Assert.Equal("minimed-quick-set", q.Records.Type);
    }

    /// <summary>The change's own set keeps a card with the days it was logged with, on her list or not.</summary>
    [Fact]
    public void TheLoggedSetKeepsItsCard()
    {
        var q = Quick(["minimed-quick-set", "minimed-extended"], "minimed-extended");
        static Treatment Logged(string st) =>
            new(Treatment.Kind.Site, 0, nowS - 60, 1, Treatment.Origin.Mac, Id: "s", St: st, Sd: 5);
        q.Start(Logged("minimed-sure-t"));
        Assert.Equal(["minimed-sure-t", "minimed-quick-set", "minimed-extended"], q.Options.Select(s => s.Id));
        Assert.Equal(5, q.Options[0].Days);
        q.Start(Logged("minimed-quick-set"));
        Assert.Equal([5, 7], q.Options.Select(s => s.Days));
    }
}
