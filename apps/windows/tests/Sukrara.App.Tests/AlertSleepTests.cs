// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Time that passes without Sukrara running: the PC sleeps, the clock is set. What was due meanwhile comes at
/// once, as often as it must, and never late by the time asleep. (.NET's own timers don't count it.)</summary>
public sealed class AlertSleepTests
{
    readonly FakeClock clock = new(steady: true);
    readonly AlertRig rig;
    static readonly string level = AlertNotificationIDs.NotificationID(AlertGroup.Level);

    public AlertSleepTests()
    {
        rig = new AlertRig(clock);
        rig.Alerts.SourceStarted("a");
    }

    void Reads(int mgdl) => rig.Alerts.Reading(new(clock.Now, mgdl));

    /// <summary>The PC sleeps and wakes; the app ticks the alerts on waking, before anything else.</summary>
    void Sleeps(double minutes)
    {
        rig.Alerts.WillSleep();
        clock.Sleep(minutes * 60);
        rig.Alerts.Tick();
    }

    int Rings(string id) => rig.Player.Rings.Count(r => r.Id == id);

    [Fact]
    public void ARepeatDueWhileAsleepRingsOnWaking()
    {
        Reads(66);
        Assert.Equal(1, Rings(level));
        clock.Advance(60);
        Sleeps(4.5); // the low repeats every 5 min
        Assert.Equal(2, Rings(level));
        // counted from there, not made up for
        clock.Advance(240);
        Reads(65);
        Assert.Equal(2, Rings(level));
        clock.Advance(60);
        Reads(64);
        Assert.Equal(3, Rings(level));
    }

    /// <summary>A Mute that ended meanwhile: what still holds rings at once.</summary>
    [Fact]
    public void AMuteThatEndedWhileAsleepIsOver()
    {
        Reads(66);
        rig.Alerts.Perform(new AlertAction.Mute(AlertSide.Low, 10));
        clock.Advance(60);
        Sleeps(10);
        Assert.Equal(2, Rings(level));
        Assert.Empty(rig.Alerts.UI.Quiets);
    }

    /// <summary>The low of last night is not this morning's: it goes, and nothing rings before the source was
    /// asked.</summary>
    [Fact]
    public void ANightAsleepLeavesNoOldAlert()
    {
        Reads(66);
        Sleeps(8 * 60);
        Assert.False(rig.Center.Up.ContainsKey(level));
        Assert.Single(rig.Player.Rings);
        // the source answers: judged at once
        clock.Advance(20);
        Reads(52);
        Assert.Equal(2, Rings(level));
        Assert.True(rig.Player.Going.ContainsKey(level));
    }

    /// <summary>Set forward an hour: the repeat is long due. Set back an hour: it stays as far away as it was.</summary>
    [Fact]
    public void TheClockSetForwardOrBackKeepsTheRepeats()
    {
        Reads(66);
        clock.Advance(120);
        clock.SetForward(-3600);
        rig.Alerts.Tick();
        Assert.Equal(1, Rings(level));
        clock.Advance(120);
        Reads(66);
        Assert.Equal(1, Rings(level));
        clock.Advance(60);
        Reads(66);
        Assert.Equal(2, Rings(level));
        clock.SetForward(600);
        rig.Alerts.Tick();
        Assert.Equal(3, Rings(level));
    }

    // MARK: the timer itself

    /// <summary>The app's own timer over a clock that jumps: it looks again every few seconds of waiting, so it fires when
    /// the clock says so, whatever the waits were for.</summary>
    [Fact]
    public Task TheTimerFollowsTheClockNotItsWaits() => MainThread.Run(async () =>
    {
        var fired = 0;
        var waited = new List<double>();
        var step = new TaskCompletionSource();
        var wake = new TaskWake(clock, async (seconds, stop) =>
        {
            waited.Add(seconds);
            step = new();
            await step.Task.WaitAsync(stop);
        });
        wake.Schedule(clock.Now.AddMinutes(20), () => fired++);
        await MainThread.Until(() => waited.Count == 1);
        Assert.InRange(waited[0], 1, 15);
        clock.Advance(waited[0]);
        step.SetResult();
        await MainThread.Until(() => waited.Count == 2);
        Assert.Equal(0, fired);
        // asleep for 20 minutes in the middle of a wait of seconds
        clock.Sleep(1200);
        step.SetResult();
        await MainThread.Until(() => fired == 1);
        Assert.Equal((1, 2), (fired, waited.Count));
        // a new time takes the old one's place, and none calls it off
        wake.Schedule(clock.Now.AddMinutes(1), () => fired += 10);
        wake.Schedule(clock.Now.AddSeconds(-1), () => fired += 100);
        await MainThread.Until(() => fired > 1);
        Assert.Equal(101, fired);
        wake.Schedule(clock.Now, () => fired++);
        wake.Schedule(null, () => { });
        for (var i = 0; i < 20; i++) await Task.Yield();
        Assert.Equal(101, fired);
    });
}
