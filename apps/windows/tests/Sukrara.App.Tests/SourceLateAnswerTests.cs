// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What was true when a question was asked may not be when it is answered: another source, another person, a sign-out. Such
/// an answer sends nothing, and what is so by then is asked.</summary>
public sealed class SourceLateAnswerTests
{
    static Task On(Func<Task> test) => MainThread.Run(test);

    static readonly ValueList<SourcePerson> three = [new("p1", "Ana"), new("p2", "Bea"), new("p3", "Carla")];

    /// <summary>LibreLinkUp is read and Nightscout connected, in a logic that keeps no history apart.</summary>
    static SourceWorld Two()
    {
        var w = new SourceWorld(SourceKind.LibreLinkUp) { Apart = false };
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", People = three, Reads = "p1", Held = "p1" });
        w.Say(SourceKind.Nightscout, a => a with { Name = "https://a.example", Reads = "https://a.example" });
        return w;
    }

    static void Follow(SourceWorld w, string who)
    {
        w.LinkNow = new LinkState.Following(who, CanWrite: false);
        new SourceSpec(SourceKind.Sukrara).Store(w.Settings);
        w.Model.Refresh();
    }

    /// <summary>The wearer allows this PC while <i>Is it the same person?</i> is open: the answer was about the old history, and
    /// leaving them has a question of its own.</summary>
    [Theory, InlineData("Same person"), InlineData("Someone else")]
    public Task SomebodyIsFollowedMeanwhile(string answer) => On(async () =>
    {
        var w = Two();
        var mayRead = new List<SourceKind>();
        w.All.MayRead = kind =>
        {
            mayRead.Add(kind);
            return !w.LinkNow.IsActive;
        };
        w.All.PickSource(SourceKind.Nightscout);
        Assert.Equal("Is it the same person?", w.Questions.Single().Title);
        Follow(w, "Ana");
        w.Answer(answer);
        await w.Rest();
        Assert.Empty(w.Asked);
        Assert.Equal([SourceKind.Nightscout, SourceKind.Nightscout], mayRead);
        Assert.Equal(SourceKind.Sukrara, w.SourceKind);
    });

    /// <summary>Another person's history is here by now: asked anew, and that answer counts.</summary>
    [Fact]
    public Task AnotherPersonsHistoryByNow() => On(async () =>
    {
        var w = Two();
        w.All.PickSource(SourceKind.Nightscout);
        w.Say(SourceKind.LibreLinkUp, a => a with { Reads = "p2", Held = "p2" });
        w.Answer("Same person");
        await w.Rest();
        Assert.Empty(w.Asked);
        w.Answer("Someone else");
        await w.WasAsked(1);
        Assert.Equal(["choose nightscout another"], w.Asked);
        // nothing changed: the first answer counts
        w = Two();
        w.All.PickSource(SourceKind.Nightscout);
        w.Say(SourceKind.LibreLinkUp, a => a with { Last = w.Clock });
        w.Answer("Same person");
        await w.WasAsked(1);
        Assert.Equal(["choose nightscout same"], w.Asked);
    });

    /// <summary>The source picked was signed out meanwhile: the one in use goes on, and the page to connect opens.</summary>
    [Fact]
    public Task TheSourcePickedIsGone() => On(async () =>
    {
        var w = Two();
        w.All.PickSource(SourceKind.Nightscout);
        w.Say(SourceKind.Nightscout, _ => new(SourceKind.Nightscout));
        w.Answer("Same person");
        await w.Rest();
        Assert.Empty(w.Asked);
        Assert.Equal(new SettingsPage.Connect(SourceKind.Nightscout), w.Model.Pages[^1]);
        Assert.Equal(SourceKind.LibreLinkUp, w.SourceKind);
    });

    /// <summary>The logic has a history this app didn't know of and refuses what wasn't asked: then it is asked.</summary>
    [Fact]
    public Task WhatTheLogicWantsAskedIsAsked() => On(async () =>
    {
        var w = Two();
        w.Say(SourceKind.LibreLinkUp, a => a with { Held = null });
        w.Answers = what => what.Contains("same", StringComparison.Ordinal) ? SourceAnswer.Ok : SourceRefusal.Whose;
        w.All.PickSource(SourceKind.Nightscout);
        await w.WasAsked(1);
        w.Answer("Same person");
        await w.WasAsked(2);
        Assert.Equal(["choose nightscout", "choose nightscout same"], w.Asked);
        Assert.Null(w.All.NotDone);

        // a phone with Juggluco, with its secret; Cancel sends nothing and keeps what was typed
        w = new SourceWorld(SourceKind.LanJuggluco);
        w.Model.Go("source/lanJuggluco");
        w.Answers = what => what.EndsWith("token", StringComparison.Ordinal) ? SourceRefusal.Whose : SourceAnswer.Ok;
        w.Type("address", "192.168.1.23");
        w.TypeSecret("secret", "S3CRET");
        w.Press("Connect");
        await w.WasAsked(1);
        w.Answer("Cancel");
        await w.Rest();
        Assert.DoesNotContain(w.Form.Rows, r => r.Id == "problem");
        Assert.Equal("192.168.1.23", w.Row<FieldRow>("address").Text);
        w.Press("Connect");
        await w.WasAsked(2);
        w.Answer("Someone else");
        await w.WasAsked(3);
        Assert.Equal(["phone 192.168.1.23 token", "phone 192.168.1.23 token", "phone 192.168.1.23 token another"], w.Asked);
        Assert.Equal(["S3CRET", "S3CRET", "S3CRET"], w.Secrets);
        Assert.True(w.All.Juggluco.Secret.IsEmpty);

        // a site
        w = new SourceWorld(SourceKind.Nightscout);
        w.Model.Go("source/nightscout");
        w.Answers = what => what.EndsWith("same", StringComparison.Ordinal) ? SourceAnswer.Ok : SourceRefusal.Whose;
        w.Type("address", "https://b.example");
        w.Press("Connect");
        await w.WasAsked(1);
        w.Answer("Same person");
        await w.WasAsked(2);
        Assert.Equal("site https://b.example - both same", w.Asked[^1]);
    });

    /// <summary>Another site is read by now, and another person of the account.</summary>
    [Fact]
    public Task WhoIsReadChanged() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.Nightscout);
        w.Say(SourceKind.Nightscout, a => a with { Name = "https://a.example", Reads = "https://a.example", Held = "https://a.example" });
        w.Model.Go("source/nightscout");
        w.Type("address", "https://b.example");
        w.Press("Connect");
        Assert.Contains("This PC reads a.example now.", w.Questions.Single().Text);
        w.Say(SourceKind.Nightscout, a => a with { Name = "https://c.example", Reads = "https://c.example", Held = "https://c.example" });
        w.Answer("Same person");
        await w.Rest();
        Assert.Empty(w.Asked);
        Assert.Contains("This PC reads c.example now.", w.Questions.Single().Text);

        w = new SourceWorld(SourceKind.LibreLinkUp);
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "x", People = three, Reads = "p1", Held = "p1" });
        w.Model.Go("source/libreLinkUp");
        w.Row<PickerRow>("Person").Pick(2);
        w.Say(SourceKind.LibreLinkUp, a => a with { Reads = "p2", Held = "p2" });
        w.Answer("Read Carla's glucose");
        await w.Rest();
        Assert.Empty(w.Asked);
        Assert.Contains("instead of Bea's", w.Questions.Single().Text);
        // she is no longer shared: nobody to ask about
        w.Say(SourceKind.LibreLinkUp, a => a with { People = [three[1]] });
        w.Answer("Read Carla's glucose");
        await w.Rest();
        Assert.Empty(w.Asked);
        Assert.Empty(w.Questions);
    });

    /// <summary>Someone else waits by now: neither an answer nor <i>Cancel</i> is taken for them.</summary>
    [Theory, InlineData("dexcomShare"), InlineData("libreLinkUp"), InlineData("lanJuggluco")]
    public Task SomeoneElseWaits(string source) => On(async () =>
    {
        var kind = SourceKind.FromRawValue(source)!.Value;
        foreach (var cancels in new[] { true, false })
        {
            var w = new SourceWorld(kind);
            w.Say(kind, a => a with { Name = "x", Reads = "p1", Held = "p1", People = three, Waits = new("p2", "Bea", true, true) });
            w.Model.Go($"source/{source}");
            if (w.Questions.Count == 0) w.Press("Answer…");
            var asked = w.Questions.Single();
            w.Say(kind, a => a with { Waits = new("p3", "Carla", true, true) });
            w.Questions.Clear();
            if (cancels) asked.Cancelled();
            else asked.Answers[^1].Act();
            await w.Rest();
            Assert.Empty(w.Asked);
            if (cancels) continue;
            w.Questions.Single().Answers[^1].Act();
            await w.WasAsked(1);
            Assert.Equal([$"patient {source} p3 another"], w.Asked);
        }
    });

    /// <summary>What was to be signed out, forgotten or deleted isn't that any more.</summary>
    [Fact]
    public Task WhatWouldGoIsAnotherByNow() => On(async () =>
    {
        // the source in use: somebody is followed by now, or it is another account
        var w = Two();
        w.Model.Go("source/libreLinkUp");
        w.Press("Sign out of LibreLinkUp…");
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "bea@example.com" });
        w.Answer("Sign out");
        await w.Rest();
        Assert.Empty(w.Asked);
        Follow(w, "Ana");
        w.Answer("Sign out");
        await w.Rest();
        Assert.Empty(w.Asked);
        Assert.Empty(w.Questions);

        // one that was only kept is the source by now, and a history kept apart is read again
        w = Two();
        w.KeptNow = [new("k1", SourceKind.DexcomShare, "Bea", w.Clock)];
        w.Model.Go("source");
        w.Row<TextRow>("site-nightscout").Buttons.Single().Do();
        new SourceSpec(SourceKind.Nightscout).Store(w.Settings);
        w.Model.Refresh();
        w.Answer("Forget");
        w.Row<TextRow>("kept-k1").Buttons.Single().Do();
        w.KeptNow = [];
        w.Answer("Delete");
        await w.Rest();
        Assert.Empty(w.Asked);
        Assert.Empty(w.Questions);

        // Juggluco's phone
        w = new SourceWorld(SourceKind.LanJuggluco);
        w.Say(SourceKind.LanJuggluco, a => a with { Name = "192.168.1.23", Reads = "3MH0A" });
        w.Model.Go("source/lanJuggluco");
        w.Press("Forget this phone…");
        w.Say(SourceKind.LanJuggluco, a => a with { Name = "192.168.1.42" });
        w.Answer("Forget");
        await w.Rest();
        Assert.Empty(w.Asked);
        w.Answer("Forget");
        await w.WasAsked(1);
        Assert.Equal(["signOut lanJuggluco"], w.Asked);
    });

    /// <summary>The other sensor counts already, or has stopped; and the pump is asked about beside another person.</summary>
    [Fact]
    public Task TheOtherSensorAndThePump() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.LanJuggluco);
        w.Say(SourceKind.LanJuggluco, a => a with { Name = "x", Reads = "A", People = [new("A", "A"), new("B", "B")] });
        w.Model.Go("source/lanJuggluco");
        foreach (var now in new[] { ("B", ValueList<SourcePerson>.Empty), ("B", (ValueList<SourcePerson>)[new("A", "A"), new("B", "B")]), ("A", ValueList<SourcePerson>.Empty) })
        {
            w.Say(SourceKind.LanJuggluco, a => a with { Reads = "A", People = [new("A", "A"), new("B", "B")] });
            w.Press("Use the other now");
            w.Say(SourceKind.LanJuggluco, a => a with { Reads = now.Item1, People = now.Item2 });
            w.Answer("Use it now");
            await w.Rest();
            Assert.Empty(w.Questions);
        }
        Assert.Empty(w.Asked);

        w = new SourceWorld(SourceKind.LibreLinkUp, pump: "medtrum");
        w.World = w.World with { Account = new AccountPump("medtrum:1", "A.", "ana", "Ana") };
        w.Model.Go("source");
        Assert.Equal("Is this Ana's pump?", w.Questions.Single().Title);
        w.World = w.World with { Account = new AccountPump("medtrum:1", "A.", "bea", "Bea") };
        w.Answer("It's Ana's");
        await w.Rest();
        Assert.Empty(w.Asked);
        Assert.Equal("Is this Bea's pump?", w.Questions.Single().Title);
        w.Answer("Someone else's");
        await w.WasAsked(1);
        Assert.Equal(["pumpIs medtrum:1 bea False"], w.Asked);
    });
}
