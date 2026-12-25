// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App.Tests;

/// <summary>The wearer's pump alarms on this PC (contracts/alerts/SPEC.md §8): only while following, through the
/// controller's notifier, kept across a relaunch; the rules themselves are the scenarios'
/// (<c>pump-followers.txt</c>).</summary>
public sealed class PumpAlertControllerTests : AlertControllerWorld
{
    PumpAlarmsNow Event(ValueList<PumpAlarm> open, long ageS = 0) => new(NowS - ageS, 300, open);
    PumpAlarm Alarm(AlarmKind kind, long ago = 0) => new(kind, T: NowS - ago);

    [Fact]
    public void RingsWhileFollowingAndClearsWhenThePumpClearsIt()
    {
        var c = Controller();
        var occlusion = Alarm(AlarmKind.Occlusion, ago: 60);
        c.PumpAlarms(Event([occlusion]));
        Assert.Empty(Notifier.PumpCalls); // not following: nothing runs
        c.SetPumpFollowing(true);
        c.PumpAlarms(Event([occlusion]));
        c.PumpAlarms(Event([occlusion]));
        Clock.Advance(120);
        c.PumpAlarms(Event([]));
        Assert.Equal(
            [("ring", PumpAlertKind.Blocked, AlarmKind.Occlusion), ("clear", PumpAlertKind.Blocked, null)],
            Notifier.PumpCalls);
    }

    [Fact]
    public void OldPumpDataNeverRings()
    {
        var c = Controller();
        c.SetPumpFollowing(true);
        c.PumpAlarms(Event([Alarm(AlarmKind.DeliveryStopped, ago: 900)], ageS: 600));
        Assert.Empty(Notifier.PumpCalls);
    }

    [Fact]
    public void ARelaunchShowsItAgainSilentlyUnlessDismissed()
    {
        var c = Controller();
        c.SetPumpFollowing(true);
        c.PumpAlarms(Event([Alarm(AlarmKind.InsulinEmpty)]));
        _ = Controller();
        Assert.Equal(
            [
                ("ring", PumpAlertKind.Empty, AlarmKind.InsulinEmpty),
                ("show", PumpAlertKind.Empty, AlarmKind.InsulinEmpty),
            ],
            Notifier.PumpCalls);
        c.Perform(new AlertAction.PumpSeen(PumpAlertKind.Empty));
        Assert.Contains(AlertNotificationIDs.PumpNotificationID(PumpAlertKind.Empty), Notifier.AnsweredIds);
        Notifier.PumpCalls.Clear();
        _ = Controller();
        Assert.Empty(Notifier.PumpCalls);
    }

    [Fact]
    public void StopFollowingTakesThemAwayAndTheKindsAreThisPCs()
    {
        var c = Controller(new() { Pump = [PumpAlertKind.BatteryLow] });
        c.SetPumpFollowing(true);
        c.PumpAlarms(Event([Alarm(AlarmKind.Occlusion), Alarm(AlarmKind.BatteryLow)]));
        Assert.Equal([("ring", PumpAlertKind.BatteryLow, AlarmKind.BatteryLow)], Notifier.PumpCalls);
        c.SetPumpFollowing(false);
        Assert.Equal(("clear", PumpAlertKind.BatteryLow, null), Notifier.PumpCalls[^1]);
    }

    [Fact]
    public void MuteAllHoldsTheRingUntilItEnds()
    {
        var c = Controller();
        c.SetPumpFollowing(true);
        c.Perform(new AlertAction.MuteAll(Clock.Now.AddSeconds(120)));
        c.PumpAlarms(Event([Alarm(AlarmKind.Occlusion)]));
        Assert.Empty(Notifier.PumpCalls);
        // the PC wakes at its end; the pump data is still fresh
        Clock.Advance(121);
        c.Tick();
        Assert.Equal([("ring", PumpAlertKind.Blocked, AlarmKind.Occlusion)], Notifier.PumpCalls);
        // Unmute all rings what it held at once
        c.Perform(new AlertAction.MuteAll(Mutes.MuteAllForever));
        c.PumpAlarms(Event([Alarm(AlarmKind.Occlusion, ago: 121), Alarm(AlarmKind.DeliveryStopped)]));
        c.Perform(new AlertAction.UnmuteAll());
        Assert.Equal(
            [
                ("ring", PumpAlertKind.Blocked, AlarmKind.Occlusion),
                ("ring", PumpAlertKind.Stopped, AlarmKind.DeliveryStopped),
            ],
            Notifier.PumpCalls);
    }
}
