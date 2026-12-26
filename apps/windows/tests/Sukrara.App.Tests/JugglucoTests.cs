// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Juggluco on this network (docs/67; the windows' half of the Mac's <c>JugglucoPeopleAppTests</c>): no phone is looked for
/// or read before the person says so, nothing outside the home network is ever asked, another person's phone is asked about, and
/// which of two sensors counts.</summary>
public sealed class JugglucoTests
{
    const string Secret = "S3CRET";
    static readonly AccountKind kind = SourceKind.LanJuggluco;

    static Task On(Func<Task> test) => MainThread.Run(test);
    static Task On(Action test) => MainThread.Run(test);

    /// <summary>On its page while it is the source; with <paramref name="running"/>, on its Connect.</summary>
    static SourceWorld At(SourceKind? running = null)
    {
        var w = new SourceWorld(running ?? SourceKind.LanJuggluco);
        w.Model.Go(running is null ? "source/lanJuggluco" : "source/connect_lanJuggluco");
        return w;
    }

    static SourceAccount Reading(SourceAccount a, SourceWorld w, string phone = "192.168.1.23") => a with
    {
        Name = phone,
        Reads = "3MH0A",
        Held = "network",
        State = SourceHealth.State.Live,
        Last = w.Clock.AddMinutes(-1),
    };

    /// <summary>Only the four numbers of a home network's address, with a port or not: a name could lead anywhere, and so could an
    /// address that Windows reads in another way.</summary>
    [Theory]
    [InlineData("192.168.1.23", "192.168.1.23")]
    [InlineData(" 10.0.0.2 ", "10.0.0.2")]
    [InlineData("172.16.0.1:17580", "172.16.0.1")]
    [InlineData("172.31.255.254:8080", "172.31.255.254:8080")]
    [InlineData("172.32.0.1", null)]
    [InlineData("172.15.0.1", null)]
    [InlineData("8.8.8.8", null)]
    [InlineData("169.254.1.1", null)]
    [InlineData("127.0.0.1", null)]
    [InlineData("0.0.0.0", null)]
    [InlineData("phone.local", null)]
    [InlineData("192.168.1.23.example.com", null)]
    [InlineData("192.168.1.23@example.com", null)]
    [InlineData("http://192.168.1.23", null)]
    [InlineData("192.168.1.23/x", null)]
    [InlineData("192.168.1", null)]
    [InlineData("192.168.1.256", null)]
    [InlineData("0300.0250.1.1", null)]
    [InlineData("192.168.1.023", null)]
    [InlineData("3232235799", null)]
    [InlineData("0xC0A80117", null)]
    [InlineData("192.168.1.23:", null)]
    [InlineData("192.168.1.23:0", null)]
    [InlineData("192.168.1.23:70000", null)]
    [InlineData("192.168.1.23:80:80", null)]
    [InlineData("::ffff:192.168.1.23", null)]
    [InlineData("١٩٢.168.1.23", null)]
    [InlineData("", null)]
    public void OnlyAHomeNetworksAddress(string typed, string? address) => Assert.Equal(address, HomeAddress.Of(typed));

    /// <summary>Opening the page asks nothing of the network, and a phone found is shown and not read. Chosen, it takes the place of
    /// the source in use once it answers.</summary>
    [Fact]
    public Task AFoundPhoneIsReadOnlyOnceItIsChosen() => On(async () =>
    {
        var w = At(running: SourceKind.Nightscout);
        await w.Rest();
        Assert.Empty(w.Asked);
        w.Gate = new();
        w.Press("Look for Juggluco");
        await w.WasAsked(1);
        Assert.True(w.Row<StatusRow>("looking").Busy);
        Assert.Equal("One moment…", w.Acts.Single(a => a.Title == "Look for Juggluco").Greyed?.Reason);
        w.Say(kind, a => a with { Found = [new("192.168.1.23", false), new("192.168.1.42", true)] });
        w.Gate.SetResult();
        w.Gate = null;
        await w.Rest();
        // the only one that asks for nothing isn't taken by itself either
        Assert.Equal(["look lanJuggluco"], w.Asked);
        Assert.Equal(SourceKind.Nightscout, w.SourceKind);
        Assert.Equal("Juggluco · asks for its API secret", w.Row<PickRow>("phone-192.168.1.42").Detail);
        w.Done = _ => w.Say(kind, a => Reading(a, w));
        w.Row<PickRow>("phone-192.168.1.23").Pick();
        await w.WasAsked(3);
        Assert.Equal(["look lanJuggluco", "phone 192.168.1.23 -", "choose lanJuggluco"], w.Asked);
        Assert.Equal(SourceKind.LanJuggluco, w.SourceKind);
    });

    [Fact]
    public Task NoneFound() => On(async () =>
    {
        var w = At();
        w.Done = _ => w.Say(kind, a => a with { Found = [] });
        w.Press("Look for Juggluco");
        await w.WasAsked(1);
        Assert.Contains("No Juggluco found on this network", w.Words);
        w.Answers = _ => SourceRefusal.Offline;
        w.Press("Look again");
        await w.WasAsked(2);
        Assert.Contains("This PC isn't on any network.", w.Words);
    });

    /// <summary>A phone that asks for its secret isn't asked anything before it is typed; the secret goes into one message, and a
    /// refused one stays to be put right.</summary>
    [Fact]
    public Task TheSecretIsAskedForAndForgotten() => On(async () =>
    {
        var w = At();
        w.Say(kind, a => a with { Found = [new("192.168.1.42", true)] });
        w.Row<PickRow>("phone-192.168.1.42").Pick();
        await w.Rest();
        Assert.Empty(w.Asked);
        Assert.Equal("192.168.1.42", w.Row<FieldRow>("address").Text);
        Assert.Equal(1, w.Row<SecretRow>("secret").Asked);
        Assert.Contains("This phone asks for its API secret.", w.Words);
        w.TypeSecret("secret", Secret);
        w.Answers = _ => SourceRefusal.Refused;
        w.Press("Connect");
        await w.WasAsked(1);
        Assert.Contains("Juggluco refused the API secret.", w.Words);
        Assert.Equal(2, w.Row<SecretRow>("secret").Asked);
        w.Answers = null;
        w.Done = _ => w.Say(kind, a => Reading(a, w, "192.168.1.42") with { Token = true });
        w.Row<SecretRow>("secret").Submit!();
        await w.WasAsked(2);
        Assert.Equal(["phone 192.168.1.42 token", "phone 192.168.1.42 token"], w.Asked);
        Assert.Equal([Secret, Secret], w.Secrets);
        Assert.True(w.All.Juggluco.Secret.IsEmpty);
        Assert.DoesNotContain(Secret, w.Words);
        // the same phone, already read; its secret can go
        Assert.Equal("This is the phone Sukrara reads", w.Acts.Single(a => a.Title == "Connect").Greyed?.Reason);
        w.Press("Remove API secret");
        await w.WasAsked(3);
        Assert.Equal("phone 192.168.1.42 none", w.Asked[^1]);
    });

    /// <summary>A public address, or a name, is refused here: nobody is asked anything.</summary>
    [Fact]
    public Task AnAddressOutsideTheHomeNetworkIsNeverAsked() => On(async () =>
    {
        var w = At();
        foreach (var typed in new[] { "8.8.8.8", "phone.local", "https://192.168.1.23" })
        {
            w.Type("address", typed);
            w.TypeSecret("secret", Secret);
            w.Press("Connect");
            w.Row<FieldRow>("address").Submit!();
            await w.Rest();
            Assert.Contains($"{typed} isn't a home-network address", w.Words);
        }
        Assert.Empty(w.Asked);
        Assert.Empty(w.Secrets);
        w.Type("address", "192.168.1.23");
        Assert.DoesNotContain(w.Form.Rows, r => r.Id == "problem");
    });

    [Theory]
    [InlineData("unreachable", "No answer from 192.168.1.23.")]
    [InlineData("notJuggluco", "Something else answers at 192.168.1.23, not Juggluco.")]
    [InlineData("offline", "This PC isn't on any network.")]
    [InlineData("failed", "Sukrara couldn't sign in now")]
    public Task WhyThePhoneWasntTaken(string answer, string says) => On(async () =>
    {
        var w = At();
        var why = SourceRefusal.FromRawValue(answer)!.Value;
        w.Answers = _ => why;
        w.Type("address", "192.168.1.23");
        w.Press("Connect");
        await w.WasAsked(1);
        Assert.StartsWith(says, w.Row<NoticeRow>("problem").Content.Title);
        Assert.Equal("192.168.1.23", w.Row<FieldRow>("address").Text);
    });

    /// <summary>A phone with none of the sensors read here (#323): asked about once by itself, any time by <i>Answer…</i>, and
    /// nothing is read of it until then.</summary>
    [Fact]
    public Task AnotherJugglucoIsAskedAboutOnce() => On(async () =>
    {
        var w = At();
        w.Say(kind, a => Reading(a, w) with { Waits = new("192.168.1.77", "192.168.1.77", true, true) });
        var asked = Assert.Single(w.Questions);
        Assert.Equal("Is it the same person?", asked.Title);
        Assert.Contains("Another Juggluco answers at 192.168.1.77", asked.Text);
        Assert.EndsWith("the history stays apart.", asked.Text);
        Assert.Equal(["Same person", "Someone else"], asked.Answers.Select(a => a.Title));
        // the same news again doesn't ask again
        w.Say(kind, a => a with { Last = w.Clock });
        w.Answer("Cancel");
        await w.WasAsked(1);
        w.Say(kind, a => a with { Waits = a.Waits! with { Declined = true } });
        Assert.Empty(w.Questions);
        Assert.Contains("Nothing of it is read until you say if it's the same person's.", w.Words);
        w.Press("Answer…");
        w.Answer("Same person");
        await w.WasAsked(2);
        w.Press("Answer…");
        w.Answer("Someone else");
        await w.WasAsked(3);
        Assert.Equal(
            ["patient lanJuggluco none", "patient lanJuggluco 192.168.1.77 same", "patient lanJuggluco 192.168.1.77 another"], w.Asked);
    });

    /// <summary>One the person has said nothing about before is asked about on its page, not over another; and not a second time
    /// after a <i>Cancel</i>, also after a start.</summary>
    [Fact]
    public Task ItAsksOnlyWhereItIsChosen() => On(() =>
    {
        var w = new SourceWorld(SourceKind.LanJuggluco);
        w.Model.Go("alerts");
        w.Say(kind, a => Reading(a, w) with { Waits = new("192.168.1.77", "192.168.1.77", true, true) });
        Assert.Empty(w.Questions);
        w.Model.Go("source");
        Assert.Single(w.Questions);
        w = new SourceWorld(SourceKind.LanJuggluco);
        w.Model.Go("source/lanJuggluco");
        w.Say(kind, a => Reading(a, w) with { Waits = new("192.168.1.77", "192.168.1.77", true, true, Declined: true) });
        Assert.Empty(w.Questions);
        // a logic that keeps no history apart: the question says what goes
        w.Apart = false;
        w.Press("Answer…");
        Assert.Contains("the history is deleted first", w.Questions.Single().Text);
        Assert.Equal([false, true], w.Questions.Single().Answers.Select(a => a.Destructive));
    });

    /// <summary>Two sensors at once (#374): which counts and which comes next, and the change by hand, asked first.</summary>
    [Fact]
    public Task WhichOfTwoSensorsCounts() => On(async () =>
    {
        var w = At();
        w.Say(kind, a => Reading(a, w));
        Assert.DoesNotContain(w.Form.Rows, r => r.Id == "two");
        w.Say(kind, a => a with { People = [new("3MH0B", "3MH0B"), new("3MH0A", "3MH0A")] });
        Assert.Equal("Juggluco reads two sensors. Sukrara uses 3MH0A until it stops, then 3MH0B.", w.Row<StatusRow>("two").Title);
        w.Press("Use the other now");
        Assert.Equal("Use 3MH0B now?", w.Questions.Single().Title);
        w.Answer("Cancel");
        await w.Rest();
        Assert.Empty(w.Asked);
        w.Press("Use the other now");
        w.Answer("Use it now");
        await w.WasAsked(1);
        Assert.Equal(["patient lanJuggluco 3MH0B same"], w.Asked);
    });

    /// <summary>Every state in words, with a way on where there is one.</summary>
    [Theory]
    [InlineData("connecting", "Connecting to 192.168.1.23…", false)]
    [InlineData("live", "Reading Juggluco at 192.168.1.23 · last reading 1 min ago", false)]
    [InlineData("noNewReadings", "Nothing new from Juggluco: its last reading was 1 min ago. Check the phone.", true)]
    [InlineData("offline", "This PC isn't on any network.", false)]
    [InlineData("unreachable", "Can't reach Juggluco at 192.168.1.23. Retrying…", true)]
    [InlineData("signedOut", "Juggluco refused the API secret. Type the one set in Juggluco.", true)]
    [InlineData("stopped", "Something else answers at 192.168.1.23, not Juggluco.", true)]
    public Task HowItGoes(string state, string says, bool again) => On(async () =>
    {
        var w = At();
        w.Say(kind, a => Reading(a, w) with { State = SourceHealth.State.FromRawValue(state) });
        Assert.StartsWith(says, w.Row<StatusRow>("status").Title);
        Assert.Equal(again, w.Row<StatusRow>("status").Buttons.Count == 1);
        // the way out, and the note about the home network, are always there
        Assert.Contains("readings travel unencrypted between the phone and this PC", w.Words);
        if (again)
        {
            w.Press("Try again");
            await w.WasAsked(1);
            Assert.Equal(["retry lanJuggluco"], w.Asked);
        }
        w.Press("Forget this phone…");
        w.Answer("Forget");
        await w.WasAsked(again ? 2 : 1);
        Assert.Equal("signOut lanJuggluco", w.Asked[^1]);
    });

    [Fact]
    public Task ItsHistoryItsSensorAndItsPlaceBesideOthers() => On(async () =>
    {
        var w = At();
        w.Say(kind, a => Reading(a, w) with { Fill = new(FillStatus.Fills) });
        Assert.Equal("Juggluco's history comes back by itself", w.Form.Sections.Single(s => s.Id == "history").Rows.Single().Detail);
        Assert.Contains("source.jugglucoWear", w.Form.Rows.SelectMany(r => r.Settings));
        w.Press("Bring back your history");
        await w.WasAsked(1);
        Assert.Equal("bringBack lanJuggluco True", w.Asked[^1]);
        // kept beside another source in use
        w = new SourceWorld(SourceKind.Nightscout);
        w.Say(kind, a => Reading(a, w));
        w.Model.Go("source");
        w.Row<TextRow>("site-lanJuggluco").Buttons.Single().Do();
        Assert.Equal("Forget Juggluco on this network?", w.Questions.Single().Title);
        w.Answer("Forget");
        await w.WasAsked(1);
        Assert.Equal(["signOut lanJuggluco"], w.Asked);
    });

    [Fact]
    public void TheReasonSaysWhichPhone()
    {
        static NoDataReason? Why(string state, LogicSource? source, long? since = null) => LogicWhy.Of(
            new FromLogic.Why(state, null, since, null, null, null, null), SourceKind.LanJuggluco, source, new LinkState.NotFollowing(), heard: null);
        static NoDataReason.JugglucoWait? Wait(NoDataReason? why) => (why as NoDataReason.Juggluco)?.Wait;
        var none = new LogicSource(kind, null, null, null, null);
        var phone = none with { Account = "192.168.1.23" };
        Assert.IsType<NoDataReason.JugglucoWait.Unchosen>(Wait(Why("connecting", none)));
        Assert.IsType<NoDataReason.JugglucoWait.Looking>(Wait(Why("connecting", phone)));
        Assert.IsType<NoDataReason.JugglucoWait.RefusedSecret>(Wait(Why("signedOut", phone)));
        Assert.IsType<NoDataReason.JugglucoWait.FirstReading>(Wait(Why("noNewReadings", phone)));
        Assert.Equal(new NoDataReason.JugglucoWait.Unreachable("192.168.1.23"), Wait(Why("unreachable", phone)));
        Assert.IsType<NoDataReason.JugglucoWait.Another>(
            Wait(Why("unreachable", phone with { Waits = new("192.168.1.77", null) })));
        Assert.Null(Why("live", phone));
        Assert.Null(Why("noNewReadings", phone, since: 1));
    }
}
