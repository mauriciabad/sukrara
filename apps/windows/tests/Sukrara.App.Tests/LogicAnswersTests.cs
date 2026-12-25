// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What a person answers on a notification while the logic isn't ready (docs/67 "From the window"): with the click that
/// starts Sukrara, or while it is started again. Over the real pipe (<see cref="LogicRig"/>).</summary>
public sealed class LogicAnswersTests
{
    static Task With(string script, Func<LogicRig, Task> test) => LogicRig.Run(script, test);

    const string Greets = "on start\nsay {\"m\":\"hello\",\"v\":1,\"build\":\"test\"}\nbeat 0.02\nstates\n";

    /// <summary>It is ready once the network changes, and then hears this one after the other.</summary>
    static string Ready(string hears) => LogicRig.Marks + "on network\nsay {\"m\":\"ready\"}\n" + hears + LogicRig.Marks;

    static string Ring(string id, string kind = "very_low", string side = "low", bool sound = false) => $$"""
        say {"m":"ring","q":{{(sound ? "7" : "null")}},"id":"{{id}}","slot":"level","kind":"{{kind}}","side":"{{side}}","sound":{{(sound ? "true" : "false")}},"alarm":true,"escalated":false,"treated":0,"n":1,"at":1798135200,"threshold":55,"reading":null,"who":null,"relaxed":0,"canRelax":true,"because":null}

        """;

    /// <summary>What the logic says of the alerts: a very low that is up, so nothing of it is over.</summary>
    const string LowIsUp =
        """
        say {"m":"alerts","active":{"level":{"kind":"very_low","firedAt":1798135200,"n":1}},"quiets":[],"muteAllUntil":0,"lifted":{},"nightUntil":null,"mirroring":false,"rules":{"on":true}}

        """;

    /// <summary>What it says of a muted side.</summary>
    const string LowIsMuted =
        """
        say {"m":"alerts","active":{},"quiets":[{"kind":"low","on":true,"reason":{"what":"muted","kind":null,"at":null,"until":4000000000,"minutes":null},"relax":0,"canRelax":true}],"muteAllUntil":0,"lifted":{},"nightUntil":null,"mirroring":false,"rules":{"on":true}}
        say {"m":"muted","side":"low","until":4000000000}

        """;

    static readonly string Level = AlertNotificationIDs.NotificationID(AlertGroup.Level);
    static readonly string LowNote = AlertNotificationIDs.MutedNotificationID(AlertSide.Low);

    /// <summary>A click on a notification of a Sukrara before this one, which only Windows still knows.</summary>
    static void Click(LogicRig rig, string action, string? choice = null, string id = "v", AlertSide? side = null) =>
        rig.Answers.Respond(new(
            Level, action, new Dictionary<string, string>
            {
                [Notifier.SideKey] = (side ?? AlertSide.Low).RawValue,
                [Notifier.FiringKey] = id,
            }.ToValueMap(), choice));

    static int Shown(LogicRig rig, string id) => rig.Center.Added.Count(r => r.Id == id);

    /// <summary>The states before <c>ready</c> don't know of the mute yet.</summary>
    [Fact]
    public Task AMuteThatStartsSukraraIsToldFirstOnceItIsReady() => With(
        Greets + LowIsUp + Ring("v")
        + Ready("on mute {\"side\":\"low\",\"minutes\":29}\non searchNearby\nsay {\"m\":\"clear\",\"slot\":\"level\"}"), async rig =>
        {
            rig.Model.SearchNearby(true);
            Click(rig, AlertNotificationIDs.MuteAction, "30");
            await rig.Said();
            await rig.PassBeating(LogicGuard.SlowAfter + 45);
            await rig.Is(LogicStanding.Slow);
            Assert.False(rig.Model.AskFailed);
            rig.Model.NetworkChanged(online: true);
            await rig.Said();
            Assert.Equal(0, Shown(rig, Level));
            Assert.Empty(rig.Player.Rings);
            Assert.False(rig.Model.AskFailed);
        });

    [Fact]
    public Task AMuteWhileItIsStartedAgainWaitsForTheNextTry() => With(
        "first 1 on start\nfirst 1 die 3\n" + Greets + LowIsUp + Ring("v")
        + "first 2 say {\"m\":\"damaged\",\"what\":\"readings\"}\nfirst 2 on network\nfirst 2 die 3\n"
        + Ready("on mute {\"side\":\"low\"}"), async rig =>
        {
            await rig.Is(LogicStanding.Stopped);
            Click(rig, AlertNotificationIDs.MuteAction, "30");
            await StartedAgain(rig, 2);
            await rig.Said();
            rig.Model.NetworkChanged(online: true);
            await StartedAgain(rig, 3);
            await rig.Said();
            rig.Model.NetworkChanged(online: true);
            await rig.Said();
            Assert.Equal(0, Shown(rig, Level));
            Assert.False(rig.Model.AskFailed);
        });

    /// <summary>The program that runs now ends, and the next one is there.</summary>
    static async Task StartedAgain(LogicRig rig, int times)
    {
        // slowly: a program that takes a second to start on a busy PC doesn't look hung after it
        for (var i = 0; i < 300 && rig.Started.Length < times; i++)
        {
            rig.Time.Pass(1);
            for (var real = 0; real < 100 && rig.Started.Length < times; real += 10) await Task.Delay(10);
        }
        Assert.Equal(times, rig.Started.Length);
    }

    /// <summary>The first try never gets ready: it is ended after two minutes, and the mute's minutes go on
    /// counting.</summary>
    [Theory]
    [InlineData("600", "on mute", false)]
    [InlineData("1", "", true)] // it is over by then: told, it would be refused here
    public Task AMutesMinutesCountFromTheClick(string minutes, string hears, bool over) => With(
        (over ? "refuse mute late\n" : "") + Greets + LowIsUp + Ring("v") + "first 1 on quit\n" + Ready(hears), async rig =>
        {
            Click(rig, AlertNotificationIDs.MuteAction, minutes);
            // more than the guard's two minutes: its time counts from when the program was there
            await rig.PassBeating(LogicGuard.ReadyWithin - 5);
            await rig.PassUntil(LogicStanding.Stopped);
            Assert.False(rig.Model.AskFailed);
            await StartedAgain(rig, 2);
            await rig.Said();
            rig.Model.NetworkChanged(online: true);
            await rig.Said();
            Assert.False(rig.Model.AskFailed);
            // the alert goes on, and nothing keeps it away any more
            if (over) await MainThread.Until(() => Shown(rig, Level) > 0);
            Assert.Equal(over, Shown(rig, Level) > 0);
            Assert.Empty(rig.Player.Rings);
        });

    [Fact]
    public Task SeveralAnswersAreToldInTheirOrder() => With(
        Greets + LowIsUp + Ring("v") + """
            say {"m":"ring","q":null,"id":"p","slot":"pump_stopped","kind":"delivery_stopped","side":null,"sound":false,"alarm":true,"escalated":false,"treated":0,"n":1,"at":1798135200,"threshold":null,"reading":null,"who":null,"relaxed":0,"canRelax":false,"because":null}

            """ + Ready("""
            on remindLess {"side":"low"}
            on mute {"side":"high","minutes":60}
            on seen {"slot":"pump_stopped","id":"p"}
            on unmute {"side":"high"}
            on muteAll
            on unmuteAll
            on searchNearby
            """), async rig =>
        {
            var pump = AlertNotificationIDs.PumpNotificationID(PumpAlertKind.Stopped);
            rig.Model.SearchNearby(true);
            Click(rig, AlertNotificationIDs.RemindLessAction);
            Click(rig, AlertNotificationIDs.MuteAction, "60", side: AlertSide.High);
            // a pump's says only which kind of alarm it was of
            rig.Answers.Respond(new(pump, NotificationResponse.Dismiss, new Dictionary<string, string>
            {
                [Notifier.PumpKey] = PumpAlertKind.Stopped.RawValue,
            }.ToValueMap()));
            Click(rig, AlertNotificationIDs.UnmuteAction, side: AlertSide.High);
            rig.Model.Ask(new AlertAction.MuteAll(rig.Clock.Now.AddHours(1)));
            rig.Model.Ask(new AlertAction.UnmuteAll());
            await rig.Said();
            Assert.Equal((0, 0), (Shown(rig, Level), Shown(rig, pump)));
            rig.Model.NetworkChanged(online: true);
            await rig.Said();
            Assert.False(rig.Model.AskFailed);
            // dismissed it stays away; Repeat less leaves the alert there, without a sound
            Assert.Equal(0, Shown(rig, pump));
            Assert.Equal(1, Shown(rig, Level));
            Assert.Empty(rig.Player.Rings);
        });

    /// <summary>The logic says that the side is muted, for it doesn't know better yet.</summary>
    [Theory, InlineData(true), InlineData(false)]
    public Task TheNoteOfAnUnmuteStaysAwayUnlessItDoesntHappen(bool done) => With(
        (done ? "" : "refuse unmute broken\n") + Greets + LowIsMuted + Ready("on unmute {\"side\":\"low\"}"), async rig =>
        {
            Click(rig, AlertNotificationIDs.UnmuteAction);
            await rig.Said();
            Assert.Equal(0, Shown(rig, LowNote));
            rig.Model.NetworkChanged(online: true);
            await rig.Said();
            if (!done) await MainThread.Until(() => rig.Model.AskFailed);
            Assert.Equal(!done, rig.Model.AskFailed);
            Assert.Equal(done ? 0 : 1, Shown(rig, LowNote));
        });

    /// <summary>The logic rang before it heard of the mute: it sounds, for it may be more than what was answered, and is
    /// silent with the <c>ok</c>.</summary>
    [Fact]
    public Task ARingBeforeTheMuteIsToldIsSilentWithItsAnswer() => With(
        Greets + LowIsUp + Ring("v", sound: true) + Ready("on mute"), async rig =>
        {
            Click(rig, AlertNotificationIDs.MuteAction, "30");
            await rig.Said();
            Assert.Single(rig.Player.Going);
            rig.Model.NetworkChanged(online: true);
            await rig.Said();
            await MainThread.Until(() => rig.Player.Going.Count == 0);
            Assert.Empty(rig.Player.Going);
            Assert.Single(rig.Player.Rings);
        });

    /// <summary>One of the other side in the same place, or another than the one dismissed, was answered by nobody.</summary>
    [Theory]
    [InlineData(AlertNotificationIDs.MuteAction, "h", "high", "high")]
    [InlineData(NotificationResponse.Dismiss, "another", "very_low", "low")]
    public Task WhatNobodyAnsweredIsShown(string action, string id, string kind, string side) => With(
        Greets + LowIsUp + Ring(id, kind, side) + Ready(""), async rig =>
        {
            Click(rig, action, "30");
            await rig.Said();
            Assert.Equal(1, Shown(rig, Level));
        });

    /// <summary>Dismissed with the click that started Sukrara, or while the logic was gone: it stays away.</summary>
    [Fact]
    public Task WhatWasDismissedMeanwhileStaysAway() => With(
        Greets + LowIsUp + Ring("v") + Ready("on seen {\"slot\":\"level\",\"id\":\"v\"}"), async rig =>
        {
            Click(rig, NotificationResponse.Dismiss);
            await rig.Said();
            rig.Model.NetworkChanged(online: true);
            await rig.Said();
            Assert.Equal(0, Shown(rig, Level));
        });

    /// <summary><i>Treatment</i> opens the window at once, and the alert is there again as the logic says it.</summary>
    [Fact]
    public Task TreatmentWaitsForNothing() => With(Greets + LowIsUp + Ring("v") + Ready(""), async rig =>
    {
        AlertSide? opened = null;
        rig.Answers.AddTreatment = side => opened = side;
        Click(rig, AlertNotificationIDs.TreatmentAction);
        Assert.Equal(AlertSide.Low, opened);
        await rig.Said();
        Assert.Equal(1, Shown(rig, Level));
    });

    /// <summary>It is never tried again, so nothing waits any more: it didn't happen.</summary>
    [Fact]
    public Task WithAnotherVersionNothingWaits() => With(
        "first 1 on start\nfirst 1 die 3\non start\nsay {\"m\":\"hello\",\"v\":2,\"build\":\"new\"}\nbeat 0.02", async rig =>
        {
            await rig.Is(LogicStanding.Stopped);
            var before = rig.Model.Perform(new AlertAction.Mute(AlertSide.Low, 30));
            Assert.False(before.IsCompleted);
            await rig.PassUntil(LogicStanding.OtherVersion, real: 500);
            Assert.False(await before);
            Assert.False(await rig.Model.Perform(new AlertAction.Mute(AlertSide.Low, 30)));
        });
}
#endif
