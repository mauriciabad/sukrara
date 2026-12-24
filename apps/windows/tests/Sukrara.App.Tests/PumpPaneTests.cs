// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG // over the made-up pump and person of the debug builds
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Settings › Insulin pump (#315; PumpPaneTests.swift): what its top says in every state, what is left of each part,
/// and her names for the modes.</summary>
public class PumpPaneTests
{
    const long Now = 1_790_000_000, Day = 86_400;

    static readonly PumpState silent = new() { Source = SyntheticPump.InfoOf(SyntheticPump.Kind.Pump) };

    /// <summary>What the synthetic pump says with <paramref name="states"/>, <paramref name="age"/> seconds after its last
    /// word.</summary>
    static PumpSays Says(ValueSet<string> states, long age = 0)
    {
        var info = SyntheticPump.InfoOf(SyntheticPump.Kind.Pump);
        var hub = new PumpHub().Attach(info)
            .Apply(SyntheticPump.Day(Now, SyntheticPump.Kind.Pump, states), info.Id, Now);
        var at = Now + age;
        var pump = hub.State(at, glucose: null, madeUp: ValueSet.Create([info.Id]));
        return PumpSays.Of(pump, PumpCard.Of(pump, at), user: true, new SourceNow(), at);
    }

    [Fact]
    public void ThePumpFirstThenWhatItDoesNow()
    {
        Assert.IsType<PumpSays.Auto>(Says([]));
        Assert.Equal(OverrideKind.Stopped, Assert.IsType<PumpSays.Doing>(Says(["stopped"])).State.Kind);
        // a bolus comes and goes: the card has it, the page doesn't
        Assert.IsType<PumpSays.Auto>(Says(["bolus"]));
        // three days without data: what it does isn't known
        Assert.Equal(new PumpSays.Old(3 * Day), Says([], age: 3 * Day));
        // a source that hasn't spoken
        Assert.IsType<PumpSays.Waiting>(PumpSays.Of(silent, card: null, user: true, new SourceNow(), Now));
        // no source: one chosen here that doesn't show, one Sukrara can't read, one nothing has come from, none
        static PumpSays None(bool user, PumpSystem? chosen) => PumpSays.Of(
            PumpState.None, card: null, user, new SourceNow { Kind = SourceKind.LibreLinkUp, Pump = chosen }, Now);
        Assert.IsType<PumpSays.Held>(None(true, PumpSystem.Medtrum));
        Assert.IsType<PumpSays.Unread>(None(true, PumpSystem.Tandem));
        Assert.IsType<PumpSays.NoSource>(None(true, null));
        Assert.IsType<PumpSays.None>(None(false, null));
    }

    [Fact]
    public void ThePumpsName()
    {
        Assert.Equal("MiniMed 780G", PumpPaneText.Name("minimed_780g", whose: null));
        Assert.Equal("Ana's MiniMed 780G", PumpPaneText.Name("minimed_780g", whose: "Ana"));
        Assert.Equal("Your pump", PumpPaneText.Name(null, whose: null));
        Assert.Equal("Their pump", PumpPaneText.Name(null, whose: ""));
        Assert.Equal("Ana's pump", PumpPaneText.Name(null, whose: "Ana"));
    }

    /// <summary>Her name for a mode, else the pump's own in full, else what it is called where it runs.</summary>
    [Fact]
    public void AModeIsCalledAsHerPumpDoes()
    {
        var target = new PumpCard.State(OverrideKind.Less, Name: "Temp Target");
        Assert.Equal("Temp Target", PumpPaneText.State(target, silent, "minimed_780g", new PumpLook()));
        var hers = new PumpLook { ModeNames = ValueMap<OverrideKind, string>.Empty.With(OverrideKind.Less, "Gym") };
        Assert.Equal("Gym", PumpPaneText.State(target, silent, "minimed_780g", hers));
        Assert.Equal(
            "Insulin stopped", PumpPaneText.State(new PumpCard.State(OverrideKind.Stopped), silent, null, hers));
    }

    [Fact]
    public void WhatIsLeft()
    {
        static string? Insulin(double? units = null, double? atLeast = null, long? leftS = null) =>
            PumpPaneText.Left(new PumpCard.Part(PartKind.Insulin, Units: units, AtLeast: atLeast, LeftS: leftS));
        static string? Battery(double pct, bool charging = false, long? leftS = null) =>
            PumpPaneText.Left(new PumpCard.Part(PartKind.Battery, Pct: pct, Charging: charging, LeftS: leftS));
        Assert.Equal("112u · about 2 days left", Insulin(112.7, leftS: 2 * Day + 3600));
        Assert.Equal(">50u", Insulin(atLeast: 50, leftS: Day));
        Assert.Equal("8u · about 1 hour left", Insulin(8, leftS: 3700));
        Assert.Equal("8u · about 23 hours left", Insulin(8, leftS: Day - 1));
        Assert.Equal("0u", Insulin(0, leftS: 0));
        Assert.Null(Insulin());
        Assert.Equal("80% · about 4 days left", Battery(80, leftS: 4 * Day));
        Assert.Equal("40% · charging", Battery(40, charging: true));
        Assert.Null(PumpPaneText.Left(null));
    }

    [Fact]
    public void ThePumpInUseIsNamedAndExplained()
    {
        Assert.Equal(PumpSystem.AllCases.Count, PumpSystem.AllCases.Select(p => p.Title).Distinct().Count());
        // one that is an app or a site for many pumps has no drawing
        Assert.All(PumpSystem.AllCases, p => Assert.True(p.Drawing?.Image != null || p.Drawing is null));
        static string? Why(SourceKind kind, PumpSystem pump, AccountPump? account = null) =>
            SourceWords.Reason(new SourceNow { Kind = kind, Pump = pump, Account = account });
        Assert.Equal(
            "Sukrara reads it only with its own sensor's glucose", Why(SourceKind.LibreLinkUp, PumpSystem.MiniMed));
        Assert.Equal("Sign in to EasyView", Why(SourceKind.LibreLinkUp, PumpSystem.Medtrum));
        Assert.Null(Why(SourceKind.LibreLinkUp, PumpSystem.Tandem));
    }

    // MARK: the pages

    /// <summary>The settings of a person whose pump is <paramref name="pump"/> (null = none).</summary>
    static SettingsHost Host(PumpState? pump = null, bool own = true)
    {
        var model = Scratch.Settings(own: own);
        model.PumpState = () => pump ?? PumpState.None;
        return Scratch.Host(model);
    }

    /// <summary>The row <i>Mode names</i> says the name in use, else what can be named.</summary>
    [Fact]
    public void ModeNamesRow()
    {
        Assert.Equal("Your own names for Exercise, Activity, Sleep", ModeNamesPage.Summary(Host()));
        var host = Host(silent);
        Assert.Equal("Your own name for Temp Target", ModeNamesPage.Summary(host));
        var field = Assert.IsType<FieldRow>(ModeNamesPage.Form(host).Sections[0].Rows.Single());
        Assert.Equal(("Temp Target", "The only mode of your MiniMed 780G"), (field.Title, field.Detail));
        field.Set("Gym ");
        Assert.Equal("Temp Target shows as Gym", ModeNamesPage.Summary(host));
        field.Set("");
        Assert.Equal("Your own name for Temp Target", ModeNamesPage.Summary(host));
    }

    /// <summary>A name with no letter reads as a glucose or a dose beside the value: it isn't taken and says why; a long one
    /// can't be typed.</summary>
    [Fact]
    public void ANameHasALetterAndIsShort()
    {
        var field = ModeNamesPage.Form(Host(silent)).Rows.OfType<FieldRow>().Single();
        Assert.Equal("Use at least one letter", field.Wrong!("5.5"));
        Assert.All(["", "  ", "Gym", "10 km"], name => Assert.Null(field.Wrong(name)));
        Assert.True(field.Accepts!(new string('é', 16)));
        Assert.False(field.Accepts(new string('a', 17)));
    }

    /// <summary>Her pump's modes have a field; the others' are there greyed, each saying which pump has it.</summary>
    [Fact]
    public void TheOtherPumpsModesAreThereGreyed()
    {
        var others = ModeNamesPage.Form(Host(silent)).Sections[1];
        Assert.Equal(("On other pumps", "Your MiniMed 780G doesn't have these"), (others.Title, others.Greyed?.Reason));
        Assert.Equal(["Activity", "Exercise", "Hypo", "Eating Soon", "Sleep"], others.Rows.Select(r => r.Title));
        Assert.All(others.Rows, r => Assert.True(r.Greyed != null && r.Detail != null && r.Picture != null));
        // without a pump, every one of them, under the way to one
        var none = ModeNamesPage.Form(Host()).Sections;
        Assert.Equal(["choose-pump", "others"], none.Select(s => s.Id));
        Assert.Equal(PumpNamedMode.AllCases.Count, none[1].Rows.Count);
        // a pump whose modes aren't known: a field for each kind, and nothing is said to be another pump's
        var loop = ModeNamesPage.Form(Host(new PumpState { Source = SyntheticPump.InfoOf(SyntheticPump.Kind.Loop) }));
        Assert.Equal(["Less insulin", "More insulin", "Sleep mode"], Assert.Single(loop.Sections).Rows.Select(r => r.Title));
    }

    /// <summary>The names come with the wearer's settings: read-only then, with where they come from.</summary>
    [Fact]
    public void MirroredNamesAreReadOnly()
    {
        var form = ModeNamesPage.Form(Host(silent, own: false));
        Assert.Equal("settings-from", form.Sections[0].Id);
        var field = form.Rows.OfType<FieldRow>().Single();
        Assert.Equal(("As on your pump", "Sukrara's default"), (field.Text, field.From));
    }

    /// <summary>Without a pump the page says so on top, and what is below waits for one; its page to choose one isn't in this
    /// version, which its button says.</summary>
    [Fact]
    public void WithoutAPumpThePageShowsWhatThereWouldBe()
    {
        var form = PumpPane.Form(Host());
        var top = Assert.IsType<WornRow>(form.Rows.First());
        Assert.Equal(("No insulin pump", "This page needs one", "Choose pump…"), (top.Title, top.Detail, top.Button?.Title));
        Assert.Equal(SettingsPane.Source.Missing, top.Button!.Greyed);
        Assert.Equal(["Infusion set", "Reservoir", "Pump battery", "Mode names"], form.Rows.Skip(1).Select(r => r.Title));
        Assert.All(form.Rows.Skip(1), r => Assert.Equal("Needs an insulin pump", r.Greyed?.Reason));
    }

    /// <summary>With her pump: what it does, what is left of each part, and a page behind every row.</summary>
    [Fact]
    public Task HerPumpNowAndWhatIsLeft() => MainThread.Run(() =>
    {
        var page = new PumpSettings("auto,less");
        var rows = PumpPane.Form(page.Host).Rows.ToList();
        var top = Assert.IsType<WornRow>(rows[0]);
        Assert.Equal("MiniMed 780G", top.Title);
        Assert.StartsWith("Temp Target until ", top.State);
        Assert.Equal(new RowPicture.StatusIcon(FloorKind.Less), top.StateIcon);
        Assert.Equal("Updated just now", top.Detail);
        Assert.Equal(page.Sets.Summary, rows[1].Detail);
        Assert.StartsWith("Extended · ", rows[1].Detail);
        Assert.Matches(@"^\d+u · about \d+ (hours|days) left$", rows[2].Detail);
        Assert.Matches(@"^\d+% · about \d+ days left$", rows[3].Detail);
        Assert.All(rows, r => Assert.Null(r.Greyed));
        ((PageRow)rows[2]).Open();
        Assert.Equal(["Settings", "Reservoir"], [page.Model.Path[0], page.Model.Path[^1]]);
        ((PageRow)rows[1]).Open();
        Assert.Equal(["Settings", "Infusion set"], page.Model.Path);
        ((PageRow)rows[4]).Open();
        Assert.Equal("Mode names", page.Model.Path[^1]);
    });

    /// <summary>Old numbers aren't what is left now; the set's days go on.</summary>
    [Fact]
    public Task OldDataSaysNothingOfTheParts() => MainThread.Run(() =>
    {
        var rows = PumpPane.Form(new PumpSettings("lost").Host).Rows.ToList();
        Assert.Equal(("No new data", "Check source…"), (((WornRow)rows[0]).State, ((WornRow)rows[0]).Button?.Title));
        Assert.Equal("Last data 2 h ago", rows[0].Detail);
        Assert.Contains("days left", rows[1].Detail);
        Assert.Equal(["How much insulin is left", "How much charge is left"], rows[2..4].Select(r => r.Detail));
    });

    /// <summary>What a pump never sends says so on its own row, and nothing else is greyed.</summary>
    [Fact]
    public void APumpThatDoesntSendItsParts()
    {
        var rows = PumpPane.Form(Host(Scratch.Pump("omnipod5", "omnipod_5"))).Rows.ToList();
        Assert.Equal([null, null, "Your pump doesn't send this", "Your pump doesn't send this", null], rows.Select(r => r.Reason));
    }
}

/// <summary>The settings of the made-up person, as the running app connects them.</summary>
sealed class PumpSettings
{
    /// <param name="pump">A state of contracts/pump/synthetic.json; null = no pump is linked.</param>
    /// <param name="settings">What the person had set.</param>
    public PumpSettings(string? pump = null, Action<SettingsStoring>? settings = null)
    {
        Person = new FixtureWorld(pump, settings);
        var app = Person.App;
        Model = new SettingsModel(Person.Store, version: "0")
        {
            CardData = () => app.CardData,
            PumpState = () => app.Pump,
            PumpParams = () => app.PumpParams,
            FollowsSomeoneElse = () => app.FollowsSomeoneElse,
        };
        Model.UseOwn();
        Sets = new InfusionSetModel(app, Person.Treatments, Person.Store, Person.Clock)
        {
            LogChange = () => Asked.Add("log"),
            EditChange = t => Asked.Add(t.Id),
        };
        Host = new SettingsHost(Model) { App = app, Sets = Sets };
    }

    public FixtureWorld Person { get; }
    public SettingsModel Model { get; }
    public InfusionSetModel Sets { get; }
    public SettingsHost Host { get; }
    /// <summary>What was asked of the treatment window.</summary>
    public List<string> Asked { get; } = [];
}
#endif
