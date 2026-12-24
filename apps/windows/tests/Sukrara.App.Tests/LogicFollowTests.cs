// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Following someone over the real pipe (docs/67 <c>invite</c>, <c>join</c>, <c>offers</c>…), up to what the windows
/// show; the windows' side of the Mac's AppModelFollowerTests.</summary>
public class LogicFollowTests
{
    const string Link = """{"m":"link","code":null,"pairing":null,"problem":null,"name":"Marta","me":null,"canWrite":false,"path":null,"site":null,"held":false,"heldSince":null,"keysUnreadable":false,"avatar":{"a":45,"c":6,"n":11,"s":"dots","v":1},"status":null,"untold":null,"state":""";

    /// <summary>A <c>link</c> state in the script's words.</summary>
    static string Said(string state, string more = "") => $"say {Link}\"{state}\"{more}}}";

    static Task With(string script, Func<LogicRig, FollowModel, Task> test) =>
        LogicRig.Run(LogicRig.Works + "\n" + script, async rig =>
        {
            await rig.IsReady();
            var windows = new WindowCoordinator(rig.Model, new Quiet(), pcName: "Test PC");
            await test(rig, windows.Following);
        });

    sealed class Quiet : WindowOpening
    {
        public void Go(PageId page, string? where = null) { }
        public void OpenPanel() { }
        public void Show(AddTreatmentForm form) { }
        public void CloseAddTreatment() { }
        public void OpenFollow() { }
    }

    /// <summary>With no source before it, from the link to the glucose: who invites, <i>Follow</i>, the wait with its code, and
    /// their answer, which comes by itself. The link is the source as soon as it is asked for.</summary>
    [Fact]
    public Task FromTheLinkToFollowing() => With($$$"""
        say {"m":"sources","chosen":null,"list":[],"pumps":[],"kept":[],"keepsApart":false}
        reply invite {"by":"Marta","scope":"write","expires":1798221600,"version":5,"avatar":{"a":45,"c":6,"n":11,"s":"dots","v":1}}
        on invite
        on join
        say {"m":"sources","chosen":{"person":"theirs","kind":"sukrara"},"list":[],"pumps":[],"kept":[],"keepsApart":false}
        {{{Said("requested", ",\"code\":\"4821\"")}}}
        on mute
        {{{Said("following", ",\"canWrite\":true,\"status\":{\"src\":\"sensor\",\"st\":\"live\",\"at\":1,\"sensor\":\"libre3\",\"until\":null,\"every\":300}")}}}
        """, async (rig, follow) =>
    {
        await MainThread.Until(() => rig.Model.SourceKind is null);
        // the windows have seen that nothing is read
        await Task.Delay(50);
        rig.Settings.Set(SettingsFrom.Custom.RawValue, WindowsSettings.SettingsFrom);
        await follow.Open(FakeFollow.Link32);
        Assert.Equal(new InviteFound("Marta", Avatar.V1(6, "dots", 45, 11), CanWrite: true), follow.Invite);
        Assert.IsType<LinkState.NotFollowing>(rig.Model.Link);
        await follow.ConfirmInvite(follow.Invite!, null);
        Assert.Null(follow.Failure);
        await MainThread.Until(() => rig.Model.Link is LinkState.Requested);
        Assert.Equal(new LinkState.Requested("4821", "Marta", null), rig.Model.Link);
        Assert.Equal(Avatar.V1(6, "dots", 45, 11), rig.Model.LinkAvatar);
        // a new link: whose settings these are starts as theirs
        await MainThread.Until(() => rig.Settings.StoredSettingsFrom == SettingsFrom.Wearer);
        Assert.Equal((SettingsFrom.Wearer, null), (rig.Settings.SettingsFrom, rig.Model.GoesOn));
        // one person, one link: nothing else can be chosen without a question
        Assert.Equal(LinkRules.State.Active, rig.Model.Linked);
        // the script waits for any message
        rig.Model.Ask(new AlertAction.Mute(AlertSide.Low, 30));
        await MainThread.Until(() => rig.Model.Link.IsFollowing);
        Assert.Equal(("sensor", "libre3"), (rig.Model.TheirStatus?.Src, rig.Model.TheirStatus?.Sensor));
    });

    /// <summary>What must be the same before and after: what is read, from where, whose settings decide, and the alerts.
    /// </summary>
    static string Reads(LogicRig rig)
    {
        var m = rig.Model;
        return $"{m.SourceKind} {m.NewestReading} {m.HistoryLoads} {m.NoDataReason} {m.FollowsSomeoneElse} {m.Alerts?.Ui} "
            + $"{m.Alerts?.Mirroring} {m.Awaits} {m.TreatmentLog.CanWrite} {rig.Settings.StoredSettingsFrom} "
            + $"{new AlertSettingsStore(rig.Settings).Settings.Source} {m.Linked} {m.GoesOn}";
    }

    const string MadeUpInvite = """{"by":"Marta","scope":"write","expires":null,"version":5}""";

    /// <summary>Beside a source in use a request changes nothing, nor does any end without a yes, or <i>Cancel</i>: glucose and
    /// alerts go on.</summary>
    [Theory]
    [InlineData("declined")]
    [InlineData("inviteUsed")]
    [InlineData("inviteExpired")]
    [InlineData("notFollowing")]
    public Task ASourceInUseGoesOn(string end) => With(
        $"reply invite {MadeUpInvite}\non join {{\"same\":null}}\nfollow requested\n"
        + $"on {(end == "notFollowing" ? "cancelJoin" : "mute")}\nfollow {end}{LogicRig.Marks}", async (rig, follow) =>
    {
        rig.Settings.Set(SettingsFrom.Custom.RawValue, WindowsSettings.SettingsFrom);
        new AlertSettingsStore(rig.Settings).Update(s => s with { Source = AlertSource.Own });
        var before = Reads(rig);
        Assert.Equal("LibreLinkUp", rig.Model.GoesOn);
        Assert.NotNull(rig.Model.Alerts);
        await follow.Open(FakeFollow.Link32);
        await follow.ConfirmInvite(follow.Invite!, null);
        await MainThread.Until(() => rig.Model.Link is LinkState.Requested);
        await Task.Delay(50);
        Assert.Equal(before, Reads(rig));
        if (end == "notFollowing") await follow.Cancel();
        else rig.Model.Ask(new AlertAction.Mute(AlertSide.Low, 30));
        await rig.Said();
        Assert.IsNotType<LinkState.Requested>(rig.Model.Link);
        await Task.Delay(50);
        Assert.Equal(before, Reads(rig));
        Assert.Null(follow.Failure);
    });

    /// <summary>Their yes changes the source, once, with what was answered about the history; from then on it is theirs that
    /// decides, until the person says otherwise.</summary>
    [Fact]
    public Task TheirYesChangesTheSourceOnce() => With(
        $"reply invite {MadeUpInvite}\non join {{\"same\":false,\"history\":1}}\nfollow requested\non mute\nfollow following",
        async (rig, follow) =>
    {
        rig.Settings.Set(SettingsFrom.Custom.RawValue, WindowsSettings.SettingsFrom);
        var loads = rig.Model.HistoryLoads;
        List<SourceKind?> read = [rig.Model.SourceKind];
        rig.Model.Changed += () =>
        {
            if (rig.Model.SourceKind != read[^1]) read.Add(rig.Model.SourceKind);
        };
        await follow.Open(FakeFollow.Link32);
        await follow.ConfirmInvite(follow.Invite!, same: false);
        await MainThread.Until(() => rig.Model.Link is LinkState.Requested);
        await Task.Delay(50);
        Assert.Equal(SettingsFrom.Custom, rig.Settings.StoredSettingsFrom);
        rig.Model.Ask(new AlertAction.Mute(AlertSide.Low, 30));
        await MainThread.Until(() => rig.Model.Link.IsFollowing && rig.Settings.StoredSettingsFrom == SettingsFrom.Wearer);
        Assert.Equal([SourceKind.LibreLinkUp, SourceKind.Sukrara], read);
        Assert.Equal(
            (SettingsFrom.Wearer, true, 180, LinkRules.State.Active),
            (rig.Settings.SettingsFrom, rig.Model.FollowsSomeoneElse, rig.Model.NewestReading?.Mgdl, rig.Model.Linked));
        Assert.True(rig.Model.HistoryLoads > loads);
        rig.Settings.Set(SettingsFrom.Custom.RawValue, WindowsSettings.SettingsFrom);
        rig.Model.SettingsTouched();
        await Task.Delay(50);
        Assert.Equal(SettingsFrom.Custom, rig.Settings.StoredSettingsFrom);
    });

    /// <summary>LibreLinkUp's history and a site that is connected, one of them or a followed phone the source.</summary>
    static string Sources(string person, string kind) =>
        $$$"""say {"m":"sources","chosen":{"person":"{{{person}}}","kind":"{{{kind}}}"},"list":[{"kind":"libreLinkUp","account":"made-up","state":"live","people":[],"last":null,"reads":"p1","held":"p1"},{"kind":"nightscout","account":"https://made-up.example.com","state":"live","people":[],"last":null,"reads":"https://made-up.example.com"}],"pumps":[],"kept":[],"keepsApart":false}""";

    /// <summary>Nightscout is picked and <i>Is it the same person?</i> is open, and Marta allows this PC: the answer is about
    /// something else by then. Nothing is chosen, and <i>Keep following?</i> is asked, over the window it was picked in.
    /// </summary>
    [Theory]
    [InlineData(false)]
    [InlineData(true)]
    public Task AnAnswerAfterTheirYesChoosesNothing(bool inSetup) => LogicRig.Run(
        $"{LogicRig.Works}\n{Sources("yours", "libreLinkUp")}\nfollow requested\non mute\n{Sources("theirs", "sukrara")}\n"
        + $"{Said("following")}\non choose{LogicRig.Marks}", async rig =>
    {
        await rig.IsReady();
        var windows = new WindowCoordinator(rig.Model, new Quiet(), pcName: "Test PC");
        var asked = new List<Question>();
        var host = new SettingsHost(windows.Settings)
        {
            App = rig.Model,
            Follow = windows.Following,
            Leave = windows.Leave,
            Sources = windows.Sources,
            Ask = asked.Add,
        };
        windows.Sources.Shown = host;
        await MainThread.Until(() => rig.Model.Link is LinkState.Requested && rig.Model.Connected(SourceKind.Nightscout));
        if (inSetup) new SetupModel(windows.Settings, login: null).ChooseSource(host, SourceKind.Nightscout);
        else windows.Sources.PickSource(SourceKind.Nightscout);
        await MainThread.Until(() => asked.Count == 1);
        rig.Model.Ask(new AlertAction.Mute(AlertSide.Low, 30));
        await MainThread.Until(() => rig.Model.Link.IsFollowing);
        asked[0].Answers[0].Act();
        var origin = inSetup ? LeaveOrigin.Setup : LeaveOrigin.Settings;
        LeaveAsk? next = null;
        await MainThread.Until(() => (next ??= windows.Leave.Next(origin)) != null);
        Assert.Equal("Keep following Marta?", Assert.IsType<LeaveAsk.Keep>(next).Question.Title);
        await Task.Delay(100);
        Assert.Equal((null, SourceKind.Sukrara), (rig.Model.Damaged, rig.Model.SourceKind));
        Assert.Single(asked);
    });

    /// <summary>Every word for why has its sentence; one that this version doesn't know is said too, never taken for done.
    /// </summary>
    [Fact]
    public async Task EveryNoIsSaid()
    {
        foreach (var (word, why) in new[]
        {
            ("notAnInvite", FollowFailure.InvalidLink), ("notFound", FollowFailure.NotFound), ("expired", FollowFailure.Expired),
            ("used", FollowFailure.Used), ("mismatch", FollowFailure.FingerprintMismatch), ("offline", FollowFailure.Offline),
            ("following", FollowFailure.AlreadyFollowing), ("updateThis", FollowFailure.UpdateToJoin),
            ("updateWearer", FollowFailure.InviterUpdates), ("key", FollowFailure.Keychain),
            ("whose", FollowFailure.Whose), ("a new word", FollowFailure.Unanswered),
        })
        {
            await With($"refuse invite {word}", async (_, follow) =>
            {
                await follow.Open(FakeFollow.Link32);
                Assert.Equal((null, why), (follow.Invite, follow.Failure));
            });
        }
        foreach (var why in FollowFailure.AllCases)
            Assert.False(string.IsNullOrWhiteSpace(why.Notice(update: null).Title));
        Assert.Single(FollowFailure.UpdateToJoin.Notice(() => { }).Buttons);
    }

    /// <summary>An invite whose answer can't be read is no invite; a <c>join</c> refused keeps the link, to try again.
    /// </summary>
    [Fact]
    public Task AnAnswerThatCantBeReadIsNoInvite() => With("""
        reply invite {"by":5}
        on invite
        reply invite {"by":null,"scope":"read","expires":null,"version":5}
        refuse join noInvite
        """, async (_, follow) =>
    {
        await follow.Open(FakeFollow.Link32);
        Assert.Equal((null, FollowFailure.Unanswered), (follow.Invite, follow.Failure));
        for (var i = 0; i < 100 && follow.Invite is null; i++) await follow.LookUp();
        Assert.Equal(new InviteFound(null, null, CanWrite: false), follow.Invite);
        await follow.ConfirmInvite(follow.Invite!, null);
        Assert.Equal((FollowFailure.Unanswered, FakeFollow.Link32), (follow.Failure, follow.LinkText));
    });

    /// <summary>A phone nearby: seen only while the page is on screen, asked for by its id, the codes, and the end when they
    /// differ. A logic that starts anew is told again that somebody looks.</summary>
    [Fact]
    public Task APhoneNearby() => With($$$"""
        on searchNearby
        say {"m":"offers","list":[{"id":"o1","name":"Marta","avatar":null,"update":null},{"id":"o2","name":"Joan","avatar":null,"update":"this"}]}
        on joinNearby
        {{{Said("requested", ",\"pairing\":{\"code\":\"482913\",\"confirmed\":false}")}}}
        on sameCode
        {{{Said("notFollowing")}}}
        on searchNearby
        first 1 die 3
        """, async (rig, follow) =>
    {
        Assert.Empty(rig.Model.Nearby);
        follow.OnScreen(true);
        await MainThread.Until(() => follow.Nearby != null);
        Assert.Equal(new NearbyOffer("o1", "Marta", null, null), follow.Nearby);
        Assert.Equal(NearbyUpdate.ThisApp, rig.Model.Nearby[1].Update);
        await follow.AskNearby(follow.Nearby!, null);
        await MainThread.Until(() => rig.Model.Link is LinkState.Requested { Pairing.Code: not null });
        await follow.ConfirmNearby("482913", same: false);
        Assert.Equal(FollowFailure.CodesDiffered, follow.Failure);
        await MainThread.Until(() => rig.Model.Link is LinkState.NotFollowing);
        // it looked no more while someone was asked, looks again now, and the logic dies of it: nobody is nearby any more
        await rig.PassUntil(LogicStanding.Stopped);
        Assert.Empty(rig.Model.Nearby);
        await rig.PassUntil(LogicStanding.Ready, real: 100);
        await MainThread.Until(() => rig.Model.Nearby.Count == 2);
    });

    /// <summary><i>Cancel</i> and <i>Reconnect now</i> are asked, and a no isn't taken for done. Who hasn't been told yet that
    /// this PC left is said.</summary>
    [Fact]
    public Task TakingBackAndReconnecting() => With($$$"""
        refuse cancelJoin not_stored
        {{{Said("requested", ",\"code\":\"4821\",\"untold\":\"Ana\"")}}}
        on cancelJoin
        reply cancelJoin {}
        on cancelJoin
        {{{Said("notFollowing", ",\"untold\":\"\"")}}}
        refuse retry offline
        """, async (rig, follow) =>
    {
        await MainThread.Until(() => rig.Model.Link is LinkState.Requested);
        Assert.Equal("Ana", rig.Model.UntoldLeave);
        await follow.Cancel();
        Assert.Equal(FollowFailure.NotCancelled, follow.Failure);
        for (var i = 0; i < 100 && follow.Failure != null; i++) await follow.Cancel();
        await MainThread.Until(() => rig.Model.Link is LinkState.NotFollowing);
        Assert.Equal("", rig.Model.UntoldLeave);
        await rig.Said2(() => follow.Reconnect(), () => follow.ReconnectFailed);
        Assert.False(follow.Reconnecting);
    });
}

static class LogicRigWaits
{
    /// <summary>Asks until it is so: the script gets to that line in its own time.</summary>
    public static async Task Said2(this LogicRig rig, Func<Task> ask, Func<bool> so)
    {
        for (var i = 0; i < 100 && !so(); i++) await ask();
        Assert.True(so());
    }
}
#endif
