// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Settings › Source over its own wiring (SourcePaneTests.swift, SourceChoiceTests.swift): the pump, the source and the
/// questions between them.</summary>
public sealed class SourcePaneTests
{
    static Task On(Func<Task> test) => MainThread.Run(test);
    static Task On(Action test) => MainThread.Run(test);

    // MARK: choosing

    /// <summary>#267: an online source not set up yet waits for its Connect, and the one in use keeps running meanwhile; anything
    /// else applies at once.</summary>
    [Theory]
    [InlineData(SourceKind.LibreLinkUp, SourceKind.Nightscout, false, true)]
    [InlineData(SourceKind.Nightscout, SourceKind.Sukrara, false, true)]
    [InlineData(SourceKind.DexcomShare, SourceKind.Sukrara, false, true)]
    // set up already: picking it is connecting it
    [InlineData(SourceKind.LibreLinkUp, SourceKind.Nightscout, true, false)]
    [InlineData(SourceKind.Nightscout, SourceKind.Nightscout, false, false)]
    [InlineData(SourceKind.Nightscout, null, false, false)]
    // a phone is read only once it is chosen, so what is in use goes on until then (the Mac takes the one it finds)
    [InlineData(SourceKind.LanJuggluco, SourceKind.Nightscout, false, true)]
    [InlineData(SourceKind.Sukrara, SourceKind.LibreLinkUp, false, false)]
    public void WhatWaitsUntilItConnects(SourceKind picked, SourceKind? running, bool connected, bool waits) =>
        Assert.Equal(waits, SourceSettings.SwitchesWhenConnected(picked, running, connected));

    /// <summary>The source in use goes on until the one picked connects, and going back leaves everything as it was.</summary>
    [Fact]
    public Task ASourceTakesOverOnceItConnects() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.Nightscout);
        w.Model.Go("source");
        w.Press("Choose source…");
        w.Row<PickRow>("libreLinkUp").Pick();
        Assert.Equal(["Settings", "Source", "LibreLinkUp"], w.Model.Path);
        Assert.Contains("Nothing changes until this connects: the glucose keeps coming from Nightscout.", w.Words);
        Assert.Equal((SourceKind.LibreLinkUp, SourceKind.Nightscout), (w.All.Pending!.Value, w.SourceKind!.Value));
        w.Model.Back();
        Assert.Null(w.All.Pending);
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", Reads = "p1", State = SourceHealth.State.Connecting });
        await w.Rest();
        Assert.Empty(w.Asked);

        w.Say(SourceKind.LibreLinkUp, a => new(a.Kind));
        w.All.PickSource(SourceKind.LibreLinkUp);
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", Reads = "p1", State = SourceHealth.State.Connecting });
        await MainThread.Until(() => w.SourceKind == SourceKind.LibreLinkUp);
        Assert.Equal(["choose libreLinkUp"], w.Asked);
        Assert.Equal(["Settings", "Source"], w.Model.Path);
        Assert.Empty(w.Questions);
    });

    /// <summary>Where another person's history would be deleted, nothing goes on without the question that says so.</summary>
    [Fact]
    public Task WithoutHistoriesApartItAsksFirst() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.Nightscout) { Apart = false };
        w.Say(SourceKind.Nightscout, a => a with { Name = "https://a.example", Reads = "https://a.example", Held = "https://a.example" });
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", Reads = "p1" });
        w.All.PickSource(SourceKind.LibreLinkUp);
        var asked = Assert.Single(w.Questions);
        Assert.Equal("Is it the same person?", asked.Title);
        Assert.Contains("the history is deleted first", asked.Text);
        Assert.Equal([false, true], asked.Answers.Select(a => a.Destructive));
        w.Answer("Cancel");
        await w.Rest();
        Assert.Empty(w.Asked);

        w.All.PickSource(SourceKind.LibreLinkUp);
        w.Answer("Same person");
        await w.WasAsked(1);
        Assert.Equal(["choose libreLinkUp same"], w.Asked);
        w = new SourceWorld(SourceKind.Nightscout) { Apart = false };
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", Reads = "p1", Held = "p1" });
        w.All.PickSource(SourceKind.LibreLinkUp);
        w.Answer("Someone else");
        await w.WasAsked(1);
        Assert.Equal(["choose libreLinkUp another"], w.Asked);
    });

    /// <summary>Another Sukrara takes over only once somebody allows this PC: until then the source in use goes on.</summary>
    [Fact]
    public Task FollowingSomeoneNeverStopsTheSourceInUse() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.LibreLinkUp);
        w.All.PickSource(SourceKind.Sukrara);
        await w.Rest();
        Assert.Equal([new SettingsPage.Follow()], w.Model.Pages);
        Assert.Empty(w.Asked);
        Assert.Equal(SourceKind.LibreLinkUp, w.SourceKind);
    });

    /// <summary>One person, one link: nothing is chosen while <i>Keep following?</i> is asked.</summary>
    [Fact]
    public Task WhileKeepFollowingIsAskedNothingIsChosen() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.Sukrara);
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", Reads = "p1" });
        var asked = new List<SourceKind>();
        w.All.MayRead = kind => { asked.Add(kind); return false; };
        w.All.PickPump(PumpSystem.Tandem);
        w.All.PickSource(SourceKind.LibreLinkUp);
        await w.Rest();
        Assert.Equal([SourceKind.LibreLinkUp], asked);
        Assert.Empty(w.Asked);
        // the answer to it goes on here
        w.All.Take(SourceKind.LibreLinkUp, same: true);
        await w.WasAsked(1);
        Assert.Equal(["choose libreLinkUp same"], w.Asked);
    });

    [Fact]
    public Task AChoiceThatWasntDoneIsSaidAndChangesNothing() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.Nightscout, pump: "tandem") { Answers = _ => SourceRefusal.Failed };
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", Reads = "p1" });
        w.Model.Go("source");
        w.All.PickSource(SourceKind.LibreLinkUp);
        await MainThread.Until(() => w.All.NotDone != null);
        Assert.Equal(SourceKind.Nightscout, w.SourceKind);
        Assert.StartsWith("That wasn't done: nothing has changed.", Assert.IsType<NoticeRow>(w.Form.Rows.First()).Title);
        w.Model.Go(SettingsPane.Source);
        w.Model.Open(new SettingsPage.ChooseSource());
        Assert.Null(w.All.NotDone);
    });

    /// <summary>What this version can't read, or only a phone can, stands in the lists with its reason, and nothing happens at a
    /// click.</summary>
    [Fact]
    public Task WhatCantBeChosenSaysWhy() => On(() =>
    {
        var w = new SourceWorld(known: [SourceKind.LibreLinkUp, SourceKind.Sukrara]);
        w.Model.Go("source/chooseSource");
        string? Why(string id) => w.Row<PickRow>(id).Greyed?.Reason;
        Assert.All(["libreLinkUp", "sukrara"], id => Assert.Null(Why(id)));
        Assert.All(["dexcomShare", "miniMed", "nightscout", "lanJuggluco"], id => Assert.Equal("Not in this version yet", Why(id)));
        Assert.Equal("Only on an Android phone", Why("FreeStyle Libre 3, 3 Plus"));
        // it doesn't point to a source that isn't there
        Assert.Equal("Only on an Android phone", Why("Dexcom G7, ONE+, Stelo, G6"));
        w.Model.Go("source/choosePump");
        Assert.All(["miniMed", "nightscout", "medtrum"], id => Assert.Equal("Not in this version yet", Why(id)));
        Assert.All(["omnipod5", "aaps"], id => Assert.Equal("Only on an Android phone", Why(id)));
        Assert.All(["none", "tandem", "tandemMobi", "other"], id => Assert.Null(Why(id)));
    });

    /// <summary>Without a logic there is nothing to choose a source for: the page stays shut, as before it was written.</summary>
    [Fact]
    public Task WithoutALogicThePageStaysShut() => On(() =>
    {
        var app = new UnconnectedModel(
            new(new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(Path.GetTempPath())), new InMemorySettingsStore());
        Assert.False(app.ReadsGlucose);
        var model = new SettingsModel(app.Settings) { ReadsGlucose = () => app.ReadsGlucose };
        Assert.Equal("Not in this version yet", model.Missing(SettingsPane.Source)?.Reason);
        Assert.Null(model.Missing(SettingsPane.Alerts));
        Assert.Null(model.PumpNeeds!.Fix);
        Assert.Empty(app.Sources);
        // come to by a link all the same, it says why; and the search doesn't lead there
        var host = new SettingsHost(model) { App = app, Sources = new SourceSettings(app, model) };
        Assert.Equal("This version can't read glucose yet", Assert.Single(SettingsForms.Of(SettingsPane.Source, host)!.Rows).Title);
        Assert.Empty(SettingsSearch.Find(host, "Nightscout"));
    });

    // MARK: the pump

    /// <summary>Taking off the pump that brings the glucose asks for the new source first; nothing changes until that connects,
    /// then both do, and leaving half-way changes nothing.</summary>
    [Fact]
    public Task APumpThatBringsTheGlucoseStaysUntilTheNextSource() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.MiniMed, pump: "miniMed");
        void Unchanged() => Assert.Equal(("miniMed", PumpSystem.MiniMed), (w.Settings.Value(WindowsSettings.SourceKind), w.Chosen()));
        w.Model.Go("source");
        w.Press("Choose pump…");
        w.Row<PickRow>("none").Pick();
        Assert.Equal("Choose source", w.Model.Path[^1]);
        Assert.Contains("The glucose came with your MiniMed 780G.", w.Words);
        Unchanged();
        w.Model.Back();
        w.Model.Back();
        Assert.Null(w.All.PendingPump);

        w.All.PickPump(PumpSystem.Other);
        w.Row<PickRow>("libreLinkUp").Pick();
        Assert.Equal(SourceKind.LibreLinkUp, w.All.Pending);
        Unchanged();
        w.Model.Back();
        Assert.True(w.All.Pending is null && w.All.PendingPump is null);
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", Reads = "p1" });
        await w.Rest();
        Unchanged();

        w.Say(SourceKind.LibreLinkUp, a => new(a.Kind));
        w.All.PickPump(PumpSystem.Other);
        w.All.PickSource(SourceKind.LibreLinkUp);
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", Reads = "p1" });
        await MainThread.Until(() => w.SourceKind == SourceKind.LibreLinkUp);
        Assert.Equal(PumpSystem.Other, w.Chosen());
    });

    /// <summary>A pump whose glucose comes on its own way never moves today's glucose.</summary>
    [Fact]
    public Task APumpApartLeavesTheGlucose() => On(() =>
    {
        var w = new SourceWorld(SourceKind.LibreLinkUp);
        w.All.PickPump(PumpSystem.TandemMobi);
        Assert.Equal((PumpSystem.TandemMobi, SourceKind.LibreLinkUp), (w.Chosen()!.Value, w.SourceKind!.Value));
        // the Medtrum is the pump once somebody signs in
        w.All.PickPump(PumpSystem.Medtrum);
        Assert.Equal("Medtrum Nano", w.Model.Path[^1]);
        Assert.Equal(PumpSystem.TandemMobi, w.Chosen());
        w.Model.Back();
        w.All.SignedInToEasyView();
        Assert.Equal(PumpSystem.TandemMobi, w.Chosen());
        w.All.PickPump(PumpSystem.Medtrum);
        w.All.SignedInToEasyView();
        Assert.Equal(PumpSystem.Medtrum, w.Chosen());
        // the source the glucose comes from opens its page
        w.All.PickSource(SourceKind.LibreLinkUp);
        Assert.Equal([new SettingsPage.Service(SourceKind.LibreLinkUp)], w.Model.Pages);
        Assert.Empty(w.Asked);
    });

    [Fact]
    public Task APumpTakenOffHasItsWayBack() => On(() =>
    {
        var w = new SourceWorld(SourceKind.LibreLinkUp, pump: "tandem");
        w.All.PickPump(null);
        Assert.Equal("none", w.Settings.Value(WindowsSettings.SourcePump));
        Assert.Contains("Tandem t:slim X2 stops showing", w.Words);
        w.Press("Undo");
        Assert.Equal(PumpSystem.Tandem, w.Chosen());
        Assert.DoesNotContain("stops showing", w.Words);
    });

    /// <summary>EasyView's pump shows only after the answer, and only beside that person: asked by name, once by itself, and again
    /// about the next person.</summary>
    [Fact]
    public Task WhosePumpItIsIsAskedByName() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.LibreLinkUp, pump: "medtrum");
        AccountPump ana = new("medtrum:1", "Lucía", "ana", "Ana"), leo = ana with { Shown = "leo", ShownName = "Leo" };
        w.World = w.World with { Account = ana };
        w.Model.Go("source");
        var asked = Assert.Single(w.Questions);
        Assert.Equal("Is this Ana's pump?", asked.Title);
        Assert.Contains("This EasyView account follows Lucía.", asked.Text);
        Assert.Contains("another person's active insulin would be dangerous", asked.Text);
        Assert.Equal("Not shown until you say whose pump it is", w.Row<PageRow>("pump").Detail);
        // closed without an answer: not asked again by itself, still there to ask
        w.Answer("Cancel");
        w.Model.Refresh();
        Assert.Empty(w.Questions);
        Assert.Empty(w.Asked);
        w.Model.Open(new SettingsPage.Medtrum());
        Assert.Contains("this pump doesn't show", w.Words);
        w.Press("Answer…");
        w.Answer("It's Ana's");
        await w.WasAsked(1);
        Assert.Equal(["pumpIs medtrum:1 ana True"], w.Asked);
        // another person's glucose: asked again
        w.World = w.World with { Account = leo };
        w.Model.Refresh();
        Assert.Equal("Is this Leo's pump?", Assert.Single(w.Questions).Title);
        w.Answer("Someone else's");
        await w.WasAsked(2);
        Assert.Equal("pumpIs medtrum:1 leo False", w.Asked[^1]);
    });

    /// <summary>Where nobody can tell whose glucose shows, nothing is asked and no answer is taken.</summary>
    [Fact]
    public Task WhereNobodyCanTellNothingIsAsked() => On(() =>
    {
        var w = new SourceWorld(SourceKind.LibreLinkUp, pump: "medtrum");
        w.World = w.World with { Account = new("medtrum:1", "Lucía") };
        w.Model.Go("source/medtrum");
        Assert.Empty(w.Questions);
        Assert.Equal("Sukrara can't tell whose glucose this PC shows", w.Acts.Single(a => a.Title == "Answer…").Greyed?.Reason);
        Assert.Contains("This PC shows nobody's glucose yet.", w.Words);
        var site = new PumpQuestion(new AccountPump("medtrum:1", Shown: "p", Site: "ana.example.org"));
        Assert.Equal(("Is it the same person?", "Same person"), (site.Title, site.Same));
        Assert.Contains("This EasyView account follows someone.", site.Text);
        Assert.Contains("ana.example.org", site.Text);
    });

    // MARK: the page

    /// <summary>The search leads to the lists and to the source in use, never into a sign-in nobody picked.</summary>
    [Fact]
    public Task TheSearchFindsTheListsAndTheSourceInUse() => On(() =>
    {
        var w = SourceWorld.WithEverySource(signedIn: false);
        var found = SettingsSearch.Find(w.Host, "Dexcom Share");
        Assert.All(found, f => Assert.Equal("Source › Choose source", f.Path));
        found[0].Open();
        Assert.Equal(["Settings", "Source", "Choose source"], w.Model.Path);
        Assert.Contains(SettingsSearch.Find(w.Host, "Site address"), f => f.Path == "Source › Nightscout");
        Assert.Equal(["Source › Medtrum Nano"], SettingsSearch.Find(w.Host, "Password").Select(f => f.Path));
    });

    [Fact]
    public Task ItSaysWhatComesAndWhatStopped() => On(() =>
    {
        var w = new SourceWorld(SourceKind.LibreLinkUp);
        w.Model.Go("source");
        Assert.Equal("Sign in to LibreLinkUp", w.Row<PageRow>("glucose").Detail);
        w.Say(SourceKind.LibreLinkUp, a => a with
        {
            Name = "ana@example.com",
            Reads = "p1",
            State = SourceHealth.State.Live,
            Last = w.Clock.AddMinutes(-2),
        });
        w.World = w.World with { Name = "Ana", Latest = w.Clock.AddMinutes(-2), Glucose = FlowNow.Works };
        Assert.Equal(("Glucose · 2 min ago", false), (w.Row<PageRow>("glucose").Detail, w.Row<PageRow>("glucose").Broken));
        Assert.Equal("Ana", w.Row<TextRow>("Whose glucose").Value);
        w.Say(SourceKind.LibreLinkUp, a => a with { State = SourceHealth.State.SignedOut });
        w.World = w.World with { Glucose = FlowNow.Broken };
        Assert.Equal(
            ("LibreLinkUp refused the password. Sign in again.", true),
            (w.Row<PageRow>("glucose").Detail, w.Row<PageRow>("glucose").Broken));
        w.Row<PageRow>("glucose").Open();
        Assert.Equal("LibreLinkUp", w.Model.Path[^1]);
        w.Model.Go("source");
        // a pump that doesn't show never looks in use
        w.Settings.Set("tandem", WindowsSettings.SourcePump);
        Assert.True(w.Row<PageRow>("pump").Unused);
        // the followed phone answers and its own source doesn't: what that phone says of it
        w = new SourceWorld(SourceKind.Sukrara) { Theirs = new("libreLinkUp", "signedOut", 0) };
        w.World = w.World with { OtherStopped = true, Glucose = FlowNow.Broken };
        w.Model.Go("source");
        Assert.Equal((new StatusWords().Why("signedOut"), true), (w.Row<PageRow>("glucose").Detail, w.Row<PageRow>("glucose").Broken));
        SourceSpec.Clear(w.Settings);
        Assert.Contains("No source: Sukrara reads nothing until you pick where the glucose comes from.", w.Words);
        Assert.Equal("Nobody's yet", w.Row<TextRow>("Whose glucose").Value);
    });

    /// <summary>What this PC keeps for sources it doesn't read is listed, and goes only after its own question.</summary>
    [Fact]
    public Task WhatElseIsSavedCanBeRemoved() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.LibreLinkUp, pump: "tandem");
        w.Model.Go("source");
        Assert.DoesNotContain(w.Form.Sections, s => s.Id == "also");
        foreach (var kind in new AccountKind[] { SourceKind.LibreLinkUp, SourceKind.DexcomShare, SourceKind.MiniMed, PumpSystem.Medtrum })
            w.Say(kind, a => a with { Name = "made-up" });
        w.Say(SourceKind.Nightscout, a => a with { Name = "https://made-up.example.com" });
        w.KeptNow = [new("k1", SourceKind.DexcomShare, "Bea", w.Clock), new("k2", SourceKind.Nightscout, null, w.Clock)];
        var also = w.Form.Sections.Single(s => s.Id == "also");
        // not the source in use
        Assert.Equal(
            ["account-dexcomShare", "account-miniMed", "site-nightscout", "account-medtrum", "kept-k1", "kept-k2"],
            also.Rows.Select(r => r.Id).Order(StringComparer.Ordinal).OrderBy(id => id.StartsWith("kept", StringComparison.Ordinal))
                .OrderBy(id => id.StartsWith("kept", StringComparison.Ordinal) ? 2 : id == "account-medtrum" ? 1 : 0));
        foreach (var (id, title, answer, asks) in new[]
        {
            ("account-dexcomShare", "Sign out of Dexcom Share?", "Sign out", "signOut dexcomShare"),
            ("account-miniMed", "Sign out of CareLink?", "Sign out", "signOut miniMed"),
            ("account-medtrum", "Sign out of EasyView?", "Sign out", "signOut medtrum"),
            ("site-nightscout", "Forget this Nightscout site?", "Forget", "signOut nightscout"),
            ("kept-k1", "Delete Bea's history?", "Delete", "deleteKept k1"),
            ("kept-k2", "Delete the history of Nightscout?", "Delete", "deleteKept k2"),
        })
        {
            w.Row<TextRow>(id).Buttons.Single().Do();
            Assert.Equal(title, w.Questions.Single().Title);
            var before = w.Asked.Count;
            Assert.DoesNotContain(asks, w.Asked);
            w.Answer(answer);
            await w.WasAsked(before + 1);
            Assert.Equal(asks, w.Asked[^1]);
        }
    });
}

static class SourceWorlds
{
    public static PumpSystem? Chosen(this SourceWorld w) => PumpSystem.FromRawValue(w.Settings.Value(WindowsSettings.SourcePump));
}
