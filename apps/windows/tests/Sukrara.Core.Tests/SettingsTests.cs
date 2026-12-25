// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core.Tests;

public class SettingsTests
{
    /// <summary>What the wearer's phone mirrors, by schema id: only what the schema mirrors, coerced to its
    /// format.</summary>
    [Fact]
    public void TheWearersSettingsById()
    {
        var w = WearerSettings.Of(
            """
            {"graph":{"low":72,"tight":9999,"side":false,"slots":"GMI:604800:1","defaultHours":"6"},
             "alerts":{"alerts":{"low":{"on":false,"repeatMin":30},"no_data":{"on":false,"repeatMin":30}}}}
            """, "Ana");
        Assert.NotNull(w);
        Assert.Equal("Ana", w.Wearer);
        Assert.Equal(72, w.Number("graph.band.low"));
        Assert.Equal(SettingsSpec.BandTight.Max, w.Number("graph.band.tight"));
        Assert.False(w.Bool("graph.side"));
        Assert.Equal("GMI:604800:1", w.String("graph.slots"));
        // of another type, not sent, not mirrored, not in the schema
        Assert.Null(w.Number("graph.hours"));
        Assert.Null(w.Number("graph.band.high"));
        Assert.Null(w.Number("graph.hours.place"));
        Assert.Null(w.Number("nothing"));
        // a kind's row; no data is each device's own
        Assert.False(w.Bool("alerts.kind.on", "low"));
        Assert.Equal(30, w.Number("alerts.kind.repeat", "low"));
        Assert.Null(w.Bool("alerts.kind.on", "no_data"));
        Assert.Null(w.Number("alerts.kind.repeat", "no_data"));
        // a time of day is a minute of it, or not sent
        foreach (var (at, read) in new (string, double?)[] { ("0", 0), ("1439", 1439), ("1440", null), ("-1", null), ("1e300", null) })
            Assert.Equal(
                read, WearerSettings.Of("{\"alerts\":{\"night\":{\"from\":" + at + "}}}", null)?.Number("alerts.night.from"));
        Assert.Null(WearerSettings.Of("{not json", null));
        Assert.Null(WearerSettings.Of("[]", null));
        Assert.Equal(WearerSettings.Of("""{"graph":{"low":70}}""", "A"), WearerSettings.Of("""{"graph": {"low": 70}}""", "A"));
    }

    [Fact]
    public void AStoredWordNobodyKnowsIsTheDefault()
    {
        Assert.Equal(BarText.InsulinFirst, BarText.FromStored("first"));
        Assert.Equal(BarText.Glucose, BarText.FromStored("x"));
        Assert.Equal([false, true, true], BarText.AllCases.Select(b => b.Insulin));
        Assert.Equal(PlaceOverride.Off, PlaceOverride.FromStored("off"));
        Assert.Equal(PlaceOverride.Same, PlaceOverride.FromStored(""));
        Assert.All(PlaceOverride.AllCases, p => Assert.Equal(p, PlaceOverride.FromOwn(p.Own)));
    }

    [Fact]
    public void NumbersComeBackOnlyAsTheirFormatAccepts()
    {
        var store = new InMemorySettingsStore();
        Assert.Equal(WindowsSettings.GraphHours.Format.Default, store.Number(WindowsSettings.GraphHours));
        Assert.True(store.SetNumber(6, WindowsSettings.GraphHours));
        Assert.False(store.SetNumber(600, WindowsSettings.GraphHours));
        Assert.Equal(6, store.Number(WindowsSettings.GraphHours));
        store.Set(600, WindowsSettings.GraphHours.Spec);
        Assert.Equal(48, store.Number(WindowsSettings.GraphHours));
    }

    /// <summary><i>Settings from</i> counts only while linked to another Sukrara; the answer is kept.</summary>
    [Fact]
    public void SettingsFromTheWearerOnlyWhileFollowing()
    {
        var store = new InMemorySettingsStore();
        Assert.Equal(SettingsFrom.Wearer, store.SettingsFrom);
        new SourceSpec(SourceKind.Nightscout).Store(store);
        Assert.Equal(SettingsFrom.Custom, store.SettingsFrom);
        Assert.Equal(SettingsFrom.Wearer, store.StoredSettingsFrom);
    }

    [Fact]
    public void ThePumpsAnswersComeBack()
    {
        var store = new InMemorySettingsStore();
        Assert.Empty(store.PumpAnswers);
        var answers = ValueMap<string, WhosePump>.Empty.With("medtrum:0000000a", new WhosePump("p1", true));
        store.PumpAnswers = answers;
        Assert.Equal("""{"medtrum:0000000a":{"shown":"p1","same":true}}""", store.Value(WindowsSettings.PumpWhose));
        Assert.Equal(answers, store.PumpAnswers);
        store.Set("{not json", WindowsSettings.PumpWhose);
        Assert.Empty(store.PumpAnswers);
        store.PumpAnswers = ValueMap<string, WhosePump>.Empty;
        Assert.Equal("", store.Value(WindowsSettings.PumpWhose));
    }
}
