// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Diagnostics;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>A logic that starts slowly, hangs, ends, says half a line, doesn't listen or isn't there (docs/67 "When one of
/// them dies"): a real program each time (<see cref="LogicRig"/>), in a time that is told.</summary>
public sealed class LogicGuardTests
{
    static Task With(string script, Func<LogicRig, Task> test, string? program = null) =>
        LogicRig.Run(script, test, program);

    const string Greets = "on start\nsay {\"m\":\"hello\",\"v\":1,\"build\":\"test\"}\n";

    static NotificationRequest? Stopped(LogicRig rig) => rig.Center.Up.GetValueOrDefault(Notifier.MonitoringStoppedID);

    // MARK: a start

    [Fact]
    public Task BeforeItIsReadyNothingOfItIsShown() => With(Greets + "beat 0.02\nstates\nplan 20\nreadings 1" + LogicRig.Marks, async rig =>
    {
        await rig.Said();
        Assert.Equal(LogicStanding.Starting, rig.Model.Standing);
        Assert.Equal("Starting…", rig.Model.NotMonitoringReason);
        Assert.True(rig.Model.ReasonReplacesCard);
        Assert.Null(rig.Model.NewestReading);
        Assert.Empty(rig.Model.CardData.Readings);
        Assert.Null(rig.Model.Alerts);
        Assert.False(rig.Model.TreatmentLog.CanWrite && rig.Model.Awaits);
    });

    [Fact]
    public Task ReadyItIsShownAtOnce() => With(LogicRig.Works, async rig =>
    {
        await rig.IsReady();
        Assert.Null(rig.Model.NotMonitoringReason);
        Assert.NotNull(rig.Model.NewestReading);
        Assert.NotNull(rig.Model.Alerts);
        Assert.True(rig.Model.Awaits);
    });

    /// <summary>It beats, so it doesn't hang; it isn't ready, so nobody alerts, and that is said.</summary>
    [Fact]
    public Task ASlowStartIsSaidAndAfterTwoMinutesStartedAgain() => With(Greets + "beat 0.02", async rig =>
    {
        await rig.PassBeating(LogicGuard.SlowAfter - 5);
        Assert.Equal(LogicStanding.Starting, rig.Model.Standing);
        await rig.PassBeating(10);
        await rig.Is(LogicStanding.Slow);
        Assert.Equal("Sukrara is still starting", rig.Model.NotMonitoringReason);
        await rig.PassBeating(LogicGuard.ReadyWithin - LogicGuard.SlowAfter - 15);
        Assert.Equal(LogicStanding.Slow, rig.Model.Standing);
        // more than the rest: its time counts from when it was there
        Assert.InRange(await rig.PassUntil(LogicStanding.Stopped), 10, 60);
        rig.Time.Pass(2);
        await rig.WasStarted(2);
        Assert.False(LogicRig.Runs(rig.Started[0]));
    });

    /// <summary>Each state is said once, before <c>ready</c>: a start that takes longer than 20 s loses none of them.</summary>
    [Fact]
    public Task WhatWasSaidInASlowStartIsThereOnceItIsReady() => With(Greets + $$$"""
        beat 0.02
        states
        say {"m":"alerts","active":{"level":{"kind":"very_low","firedAt":1798135200,"n":1}},"quiets":[],"muteAllUntil":null,"lifted":{},"nightUntil":null,"mirroring":false,"rules":{"on":true}}
        say {"m":"ring","q":null,"id":"v","slot":"level","kind":"very_low","side":"low","sound":false,"alarm":true,"escalated":false,"treated":0,"n":1,"at":1798135200,"threshold":55,"reading":null,"who":null,"relaxed":0,"canRelax":true,"because":null}
        plan 20
        readings 1
        say {"m":"radio","on":true}
        """ + LogicRig.Marks + "on network\nsay {\"m\":\"ready\"}", async rig =>
    {
        await rig.Said();
        await rig.PassBeating(LogicGuard.SlowAfter + 5);
        await rig.Is(LogicStanding.Slow);
        Assert.Null(rig.Model.NewestReading);
        rig.Model.NetworkChanged(online: true);
        await rig.IsReady();
        Assert.NotNull(rig.Model.NewestReading);
        Assert.Equal(Mutes.MuteAllForever, rig.Model.Alerts?.Ui.MuteAllUntil);
        Assert.True(rig.Center.Up.ContainsKey(AlertNotificationIDs.NotificationID(AlertGroup.Level)));
        Assert.NotNull(rig.Bluetooth.Found);
    });

    /// <summary>What a run said that ended before it was ready isn't mixed with what the next one says.</summary>
    [Fact]
    public Task WhatARunSaidThatNeverGotReadyGoesWithIt() => With("first 1 die 3\n" + Greets + """
        beat 0.02
        first 2 states
        first 2 readings 1
        first 2 say {"m":"damaged","what":"readings"}
        first 2 on network
        first 2 die 3
        say {"m":"ready"}
        """, async rig =>
    {
        await rig.Is(LogicStanding.Stopped);
        rig.Time.Pass(1);
        await rig.Said();
        rig.Model.NetworkChanged(online: true);
        for (var i = 0; i < 100 && rig.Started.Length < 3; i++)
        {
            rig.Time.Pass(1);
            await Task.Delay(20);
        }
        await rig.IsReady();
        Assert.Equal(3, rig.Started.Length);
        Assert.Null(rig.Model.NewestReading);
        Assert.Null(rig.Model.Alerts);
    });

    // MARK: hanging

    [Theory]
    [InlineData(false, LogicGuard.HelloWithin)] // not even a hello
    [InlineData(true, LogicGuard.BeatWithin)]   // and then nothing more
    public Task SilenceInItsStartIsAHang(bool greets, double within) => With(
        greets ? Greets + LogicRig.Marks : "on start", async rig =>
        {
            await rig.WasStarted(1);
            await MainThread.Until(() => rig.Time.Pending.Contains(LogicGuard.Look));
            if (greets) await rig.Said();
            rig.Time.Pass(within - 2);
            Assert.Equal(LogicStanding.Starting, rig.Model.Standing);
            rig.Time.Pass(3);
            await rig.Is(LogicStanding.Stopped);
            rig.Time.Pass(2);
            await rig.WasStarted(2);
            Assert.False(LogicRig.Runs(rig.Started[0]));
        });

    [Fact]
    public Task WithoutABeatItIsEndedAndItsLastValueGoesWithIt() => With(
        LogicRig.Works + "\non opened\nstill", async rig =>
        {
            await rig.IsReady();
            var changes = 0;
            rig.Model.Changed += () => changes++;
            rig.Model.Opened();
            await rig.PassUntil(LogicStanding.Stopped);
            Assert.Equal("Sukrara stopped monitoring", rig.Model.NotMonitoringReason);
            Assert.Null(rig.Model.NewestReading);
            Assert.Empty(rig.Model.PanelData.Readings);
            Assert.Null(rig.Model.Alerts);
            await Task.Yield();
            Assert.NotEqual(0, changes);
            // and back by itself
            rig.Time.Pass(2);
            await rig.IsReady();
            Assert.NotNull(rig.Model.NewestReading);
        });

    /// <summary>It beats on, over rules that hang.</summary>
    [Fact]
    public Task RulesThatDontRunAreAHangToo() => With(LogicRig.Works + "\nbeat 0.02 stuck", async rig =>
    {
        await rig.IsReady();
        await rig.PassBeating(LogicGuard.RulesWithin - 10);
        Assert.Equal(LogicStanding.Ready, rig.Model.Standing);
        Assert.InRange(await rig.PassUntil(LogicStanding.Stopped), 5, 60);
    });

    /// <summary>The PC slept for a night, or Windows held its programs still: no silence of the logic's.</summary>
    [Fact]
    public Task TheTimeAsleepIsNoSilence() => With(LogicRig.Works, async rig =>
    {
        await rig.IsReady();
        rig.Clock.Sleep(8 * 3600);
        rig.Time.Pass(2);
        rig.Clock.Advance(3600);
        rig.Time.Pass(2);
        rig.Model.DidWake();
        await rig.PassBeating(60);
        Assert.Equal(LogicStanding.Ready, rig.Model.Standing);
        Assert.Single(rig.Started);
    });

    /// <summary>It lives and talks, and takes nothing it is told: a mute would never happen.</summary>
    [Fact]
    public Task OneThatDoesntReadHoldsUpNobodyAndIsEnded() => With(
        LogicRig.Works + "\non opened\ndeaf" + LogicRig.Marks, async rig =>
        {
            await rig.IsReady();
            rig.Model.Opened();
            await rig.Said();
            var began = Stopwatch.StartNew();
            // far more than a pipe holds
            for (var i = 0; i < 500; i++) rig.Model.NetworkChanged(online: i % 2 == 0);
            Assert.True(began.Elapsed < TimeSpan.FromSeconds(1), $"the UI thread waited {began.Elapsed}");
            Assert.InRange(await rig.PassUntil(LogicStanding.Stopped), LogicGuard.BeatWithin - 1, 60);
        });

    // MARK: ending

    [Fact]
    public Task ItIsStartedAgainAtOnceThenLaterAndLater() => With("die 3", async rig =>
    {
        await rig.Is(LogicStanding.Stopped);
        var starts = 1;
        foreach (var wait in new[] { 1.0, 10, 60, 300, 300 })
        {
            await MainThread.Until(() => rig.Time.Pending.Contains(wait));
            rig.Time.Pass(wait - 1);
            await Task.Delay(20);
            Assert.Equal(starts, rig.Started.Length);
            rig.Time.Pass(1);
            await rig.WasStarted(++starts);
        }
    });

    /// <summary>Fails until Sukrara may ring for it: three times in ten minutes.</summary>
    static async Task FailsThreeTimes(LogicRig rig)
    {
        await rig.WasStarted(1);
        await rig.Is(LogicStanding.Stopped);
        foreach (var (wait, starts) in new[] { (1.0, 2), (10, 3) })
        {
            await MainThread.Until(() => rig.Time.Pending.Contains(wait));
            Assert.Null(Stopped(rig));
            rig.Time.Pass(wait);
            await rig.WasStarted(starts);
        }
        // it goes on trying, and has decided whether it rings
        await MainThread.Until(() => rig.Time.Pending.Contains(60));
        Assert.Contains(60.0, rig.Time.Pending);
    }

    [Fact]
    public Task ThreeTimesInTenMinutesSukraraRingsItselfOnceAndGoesOnTrying() => With(
        "first 4 die 3\n" + LogicRig.Works + "\non opened\ndie 3", async rig =>
        {
            await FailsThreeTimes(rig);
            var notice = Stopped(rig)!.Content;
            Assert.Equal("Sukrara stopped monitoring", notice.Title);
            Assert.Equal("It is starting again by itself. Until then nothing alerts you on this PC.", notice.Body);
            // as No data does: once, and not like an alarm unless the person has it so
            Assert.Equal(InterruptionLevel.Active, notice.Level);
            var ring = Assert.Single(rig.Player.Rings);
            Assert.Equal((Notifier.MonitoringStoppedID, false), (ring.Id, ring.UntilAnswered));
            Assert.Contains("no_data", ring.Sound);
            // not again at the next try
            rig.Time.Pass(60);
            await rig.WasStarted(4);
            await MainThread.Until(() => rig.Time.Pending.Contains(300));
            Assert.Single(rig.Player.Rings);
            // and it goes when the logic monitors again
            rig.Time.Pass(300);
            await rig.IsReady();
            Assert.Null(Stopped(rig));
            // which stops once more right after: it is the same series, told already
            rig.Model.Opened();
            await rig.Is(LogicStanding.Stopped);
            Assert.Single(rig.Player.Rings);
            Assert.Equal("Sukrara stopped monitoring", rig.Model.NotMonitoringReason);
        });

    static AlertSettings NoDataIs(bool on, bool alarm = false) =>
        new AlertSettings().With(AlertKind.NoData, new(on, 20, 60, alarm));

    static Task WithRules(AlertSettings rules, Action<LogicRig> then) => With("die 3", async rig =>
    {
        rig.Settings.Set(rules.Encoded(), WindowsSettings.Alerts);
        // this PC's own, whoever it follows
        rig.Settings.Set(SettingsFrom.Custom.RawValue, WindowsSettings.SettingsFrom);
        await FailsThreeTimes(rig);
        then(rig);
    });

    [Fact]
    public Task WithNoDataLikeAnAlarmSoIsThis() => WithRules(NoDataIs(on: true, alarm: true), rig =>
    {
        Assert.Equal(InterruptionLevel.Alarm, Stopped(rig)?.Content.Level);
        Assert.True(Assert.Single(rig.Player.Rings).UntilAnswered);
    });

    static void SaysNothing(LogicRig rig)
    {
        Assert.Null(Stopped(rig));
        Assert.Empty(rig.Player.Rings);
        // but for the panel
        Assert.Equal("Sukrara stopped monitoring", rig.Model.NotMonitoringReason);
    }

    [Fact]
    public Task WithNoDataOffItSaysNothing() => WithRules(NoDataIs(on: false), SaysNothing);

    [Fact]
    public Task WithEveryAlertOffItSaysNothing() => WithRules(NoDataIs(on: true) with { On = false }, SaysNothing);

    /// <summary>Off by the night's rules alone, and it is night.</summary>
    [Fact]
    public Task WithNoDataOffAtThisHourItSaysNothing()
    {
        var night = new NightSettings { On = true, From = 0, To = 1439 }.With(AlertKind.NoData, new(On: false, 20, 60));
        return WithRules(NoDataIs(on: true) with { Night = night }, SaysNothing);
    }

    /// <summary>What the last logic that worked had said holds.</summary>
    [Theory]
    [InlineData("\"awaits\":false", "\"muteAllUntil\":0", false)]  // nothing is read here
    [InlineData("\"awaits\":true", "\"muteAllUntil\":null", true)] // every alert muted: it is only shown
    public Task WithNothingReadOrEveryAlertMutedItMakesNoSound(string awaits, string muted, bool shown) => With(
        LogicRig.Works + $$$"""

        say {"m":"glucose","reading":null,{{{awaits}}},"ownLog":true,"someoneElse":false,"pumpArrows":false}
        say {"m":"alerts","active":{},"quiets":[],{{{muted}}},"lifted":{},"nightUntil":null,"mirroring":false,"rules":{"on":true}}
        """ + LogicRig.Marks + "on opened\ndie 3", async rig =>
        {
            for (var i = 1; i <= LogicGuard.Often; i++)
            {
                await rig.WasStarted(i);
                await rig.Said();
                rig.Model.Opened();
                await rig.Is(LogicStanding.Stopped);
                await MainThread.Until(() => rig.Time.Pending.Contains(RestartRule.Waits[i - 1]));
                if (i < LogicGuard.Often) rig.Time.Pass(RestartRule.Waits[i - 1]);
            }
            Assert.Equal(shown ? InterruptionLevel.Passive : null, Stopped(rig)?.Content.Level);
            Assert.Empty(rig.Player.Rings);
        });

    static string SaysOfTheAlerts(string muteAllUntil, bool awaits = true) => $$$"""

        say {"m":"glucose","reading":null,"awaits":{{{(awaits ? "true" : "false")}}},"ownLog":true,"someoneElse":false,"pumpArrows":false}
        say {"m":"alerts","active":{},"quiets":[],"muteAllUntil":{{{muteAllUntil}}},"lifted":{},"nightUntil":null,"mirroring":false,"rules":{"on":true}}
        """;

    /// <summary>The PC was started again, and the logic can't start: what counted before still does.</summary>
    [Theory]
    [InlineData("null", true, true)]  // muted until turned off: shown, and silent
    [InlineData("0", false, false)]   // nothing was read here
    public Task WhatTheLogicLastSaidCountsAfterThePCStartedAgain(string muted, bool awaits, bool shown) => With(
        LogicRig.Works + SaysOfTheAlerts(muted, awaits) + LogicRig.Marks, async rig =>
        {
            await rig.IsReady();
            await rig.Said();
            await rig.ThePCStartsAgain(with: Path.Combine(Path.GetTempPath(), "no-such-folder", "java.exe"));
            foreach (var wait in new[] { 1.0, 10 })
            {
                await MainThread.Until(() => rig.Time.Pending.Contains(wait));
                rig.Time.Pass(wait);
            }
            await MainThread.Until(() => rig.Time.Pending.Contains(60));
            Assert.Equal(shown ? InterruptionLevel.Passive : null, Stopped(rig)?.Content.Level);
            Assert.Empty(rig.Player.Rings);
        });

    // MARK: one failure is told once

    /// <summary>It is ready, then ends, three times; the starts after that say all but <c>ready</c> until the network
    /// changes.</summary>
    static async Task StopsThreeTimes(LogicRig rig)
    {
        for (var i = 1; i <= LogicGuard.Often; i++)
        {
            await rig.WasStarted(i);
            await rig.Said();
            rig.Model.NetworkChanged(online: true);
            await rig.IsReady();
            rig.Model.Opened();
            await rig.Is(LogicStanding.Stopped);
            await MainThread.Until(() => rig.Time.Pending.Contains(RestartRule.Waits[i - 1]));
            if (i < LogicGuard.Often) rig.Time.Pass(RestartRule.Waits[i - 1]);
        }
    }

    static string Stops(string plan, string muteAllUntil) =>
        Greets + "beat 0.02\nstates" + SaysOfTheAlerts(muteAllUntil) + $"\nplan {plan}\nreadings 1" + LogicRig.Marks
        + "on network\nsay {\"m\":\"ready\"}\non opened\ndie 3";

    static bool LastWordWaits(LogicRig rig) => rig.Center.Scheduled.ContainsKey(LastWord.Id);

    /// <summary><i>Sukrara stopped monitoring</i> rang: the last word would be the same news again. It is back once the logic
    /// monitors, not before.</summary>
    [Fact]
    public Task OnceItRangTheLastWordIsTakenAwayUntilItMonitorsAgain() => With(Stops("20", "0"), async rig =>
    {
        await StopsThreeTimes(rig);
        Assert.Single(rig.Player.Rings);
        Assert.False(LastWordWaits(rig));
        rig.Time.Pass(60);
        await rig.WasStarted(4);
        await rig.Said();
        Assert.False(LastWordWaits(rig));
        rig.Model.NetworkChanged(online: true);
        await rig.IsReady();
        Assert.True(LastWordWaits(rig));
    });

    /// <summary>Every alert is muted for half an hour and the logic stops in it: that is only shown, so the last word stays.
    /// Its moment is after the mute, and the failure rings once.</summary>
    [Fact]
    public Task ShownWithoutASoundTheLastWordStays() => With(
        Stops("50", $"{DateTimeOffset.UtcNow.ToUnixTimeSeconds() + 1800}"), async rig =>
        {
            await StopsThreeTimes(rig);
            Assert.Equal(InterruptionLevel.Passive, Stopped(rig)?.Content.Level);
            Assert.Empty(rig.Player.Rings);
            Assert.True(LastWordWaits(rig));
        });

    /// <summary>It rang, and the PC is muted: that was no last word, so Windows' own stays for its moment.</summary>
    [Fact]
    public Task HeardByNobodyTheLastWordStays() => With(Stops("20", "0"), async rig =>
    {
        rig.Sound = PcSoundState.Off;
        await StopsThreeTimes(rig);
        Assert.Single(rig.Player.Rings);
        Assert.True(LastWordWaits(rig));
    });

    /// <summary>Muted until the person turns it off: nothing waits, and nothing ever rings.</summary>
    [Fact]
    public Task MutedUntilTurnedOffNothingEverRings() => With(Stops("never", "null"), async rig =>
    {
        await StopsThreeTimes(rig);
        Assert.Equal(InterruptionLevel.Passive, Stopped(rig)?.Content.Level);
        Assert.Empty(rig.Player.Rings);
        Assert.False(LastWordWaits(rig));
    });

    /// <summary>Like an alarm, as the person has <i>No data</i>: its × stops it, and so does <i>Mute all</i>, although there is
    /// no logic to ask.</summary>
    [Theory, InlineData(true), InlineData(false)]
    public Task ItsAlarmCanBeStopped(bool byItsCross) => With("die 3", async rig =>
    {
        rig.Settings.Set(NoDataIs(on: true, alarm: true).Encoded(), WindowsSettings.Alerts);
        rig.Settings.Set(SettingsFrom.Custom.RawValue, WindowsSettings.SettingsFrom);
        await FailsThreeTimes(rig);
        Assert.Single(rig.Player.Going);
        if (byItsCross)
        {
            var answer = rig.Center.Answer(Notifier.MonitoringStoppedID, NotificationResponse.Dismiss);
            Assert.NotNull(answer);
            rig.Answers.Respond(answer);
        }
        // told once there is a logic: the sound doesn't wait for that
        else _ = rig.Model.Perform(new AlertAction.MuteAll(rig.Clock.Now.AddHours(1)));
        Assert.Empty(rig.Player.Going);
    });

    /// <summary><i>Mute all</i> before it was to ring, although there is no logic to ask: it is only shown. Taken back, or over
    /// by then, it rings.</summary>
    [Theory]
    [InlineData(60, false, false)]
    [InlineData(60, true, true)]
    [InlineData(0.1, false, true)]
    public Task MuteAllCountsForItWithoutALogic(double minutes, bool takenBack, bool rings) => With("die 3", async rig =>
    {
        await rig.Is(LogicStanding.Stopped);
        _ = rig.Model.Perform(new AlertAction.MuteAll(rig.Clock.Now.AddMinutes(minutes)));
        if (takenBack) _ = rig.Model.Perform(new AlertAction.UnmuteAll());
        await FailsThreeTimes(rig);
        Assert.Equal(rings ? InterruptionLevel.Active : InterruptionLevel.Passive, Stopped(rig)?.Content.Level);
        Assert.Equal(rings ? 1 : 0, rig.Player.Rings.Count);
    });

    [Fact]
    public Task HalfALineAndGarbageHarmNobody() => With(
        LogicRig.Works + "\nsay \u0001\u0002 {{{\nsay {\"m\":\"dance\",\"q\":1}\nflood 10\non opened\nhalf {\"m\":\"glucose\",\"rea\ndie 0",
        async rig =>
        {
            await rig.IsReady();
            await Task.Delay(300);
            Assert.Equal(LogicStanding.Ready, rig.Model.Standing);
            rig.Model.Opened();
            await rig.Is(LogicStanding.Stopped);
            rig.Time.Pass(2);
            await rig.IsReady();
        });

    // MARK: a broken installation

    [Fact]
    public Task AnotherVersionIsSaidRungAndNotTriedAgain() => With(
        "on start\nsay {\"m\":\"hello\",\"v\":2,\"build\":\"new\"}\nbeat 0.02\nstates\nsay {\"m\":\"ready\"}", async rig =>
        {
            Assert.InRange(await rig.PassUntil(LogicStanding.OtherVersion, real: 500), 1, LogicGuard.HelloWithin);
            Assert.Equal("Sukrara isn't installed right", rig.Model.NotMonitoringReason);
            await MainThread.Until(() => Stopped(rig) != null);
            Assert.Single(rig.Player.Rings);
            rig.Time.Pass(1000);
            await Task.Delay(100);
            Assert.Single(rig.Started);
            Assert.Null(rig.Model.NewestReading);
        });

    [Fact]
    public Task AProgramThatIsntThereIsSaidAndTriedAgain() => With("", async rig =>
    {
        await rig.Is(LogicStanding.Missing);
        Assert.Equal("A part of Sukrara doesn't start", rig.Model.NotMonitoringReason);
        foreach (var wait in new[] { 1, 10 })
        {
            await MainThread.Until(() => rig.Time.Pending.Contains(wait));
            rig.Time.Pass(wait);
        }
        await MainThread.Until(() => Stopped(rig) != null);
        Assert.NotNull(Stopped(rig));
    }, program: Path.Combine(Path.GetTempPath(), "no-such-folder", "java.exe"));

    // MARK: the ends

    [Fact]
    public Task ItEndsWithTheQuit() => With(LogicRig.Works, async rig =>
    {
        await rig.IsReady();
        await rig.Model.Stop();
        Assert.False(LogicRig.Runs(Assert.Single(rig.Started)));
        rig.Time.Pass(400);
        await Task.Delay(100);
        Assert.Single(rig.Started);
        // nothing waits in Windows any more: the person quit
        Assert.Empty(rig.Center.Scheduled);
    });

    [Fact]
    public Task AQuitItNeverAnswersTakesTwoSeconds() => With("answer never\n" + LogicRig.Works, async rig =>
    {
        await rig.IsReady();
        var quit = rig.Model.Stop();
        rig.Time.Pass(1);
        await Task.Delay(100);
        Assert.False(quit.IsCompleted);
        rig.Time.Pass(1);
        await quit;
        Assert.False(LogicRig.Runs(rig.Started[0]));
    });

    /// <summary>Windows gives a second or two, and nothing of the UI thread's may be needed for it.</summary>
    [Theory, InlineData("ok"), InlineData("never")]
    public Task TheEndOfTheSessionAndASleepWaitASecondAtMost(string answer) => With(
        $"answer {answer}\n" + LogicRig.Works, async rig =>
        {
            await rig.IsReady();
            await MainThread.Until(() => rig.Center.Scheduled.ContainsKey(LastWord.Id));
            var took = Stopwatch.StartNew();
            rig.Model.WillSleep();
            Assert.InRange(took.Elapsed.TotalSeconds, answer == "ok" ? 0 : 0.9, 1.9);
            // a PC that sleeps isn't a Sukrara that stopped
            Assert.Empty(rig.Center.Scheduled);
            rig.Model.DidWake();
            Assert.True(rig.Center.Scheduled.ContainsKey(LastWord.Id));

            took.Restart();
            rig.Model.SessionEnds();
            Assert.InRange(took.Elapsed.TotalSeconds, 0, 1.9);
            Assert.True(SpinWait.SpinUntil(() => !LogicRig.Runs(rig.Started[0]), 2000));
            // a PC that comes back without Sukrara must not look as if someone were monitoring
            Assert.True(rig.Center.Scheduled.ContainsKey(LastWord.Id));
            // and whoever closed it for an update can still leave the update's notice (DesktopApp.InstallerCloses)
            Assert.NotNull(UpdateNotice.For(rig.Model, rig.Center));
        });

    /// <summary>Whatever ends Sukrara, nothing of the logic goes on without it: Windows closes the job's handle with the
    /// process that held it.</summary>
    [Fact]
    public void ItEndsWithItsJob()
    {
        var job = new ProcessJob();
        using var process = Process.Start(new ProcessStartInfo(LogicRig.Program, "--test")
        {
            UseShellExecute = false,
            CreateNoWindow = true,
            RedirectStandardInput = true,
            RedirectStandardOutput = true,
        })!;
        try
        {
            Assert.True(job.Take(process.Handle));
            Assert.False(process.WaitForExit(200));
            job.Dispose();
            Assert.True(process.WaitForExit(5000));
        }
        finally { if (!process.HasExited) process.Kill(); }
    }
}
#endif
