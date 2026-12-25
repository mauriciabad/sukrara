// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The notice that Sukrara itself stopped (<see cref="LastWord"/>), against a Windows that shows what was
/// scheduled whether or not Sukrara still runs. That its moment is exactly the rules' own, with every setting, mute and
/// night, is held over all the timelines in <see cref="AlertRuntimeTests"/>.</summary>
public sealed class LastWordTests
{
    static readonly double noDataMin = new AlertSettings()[AlertKind.NoData].Threshold;
    static readonly double saysAfterMin = noDataMin + LastWord.Margin / 60;

    readonly FakeClock clock = new(steady: true);
    readonly AlertRig rig;

    public LastWordTests() => rig = new AlertRig(clock);

    DateTimeOffset? Waits => rig.Center.Scheduled.GetValueOrDefault(LastWord.Id)?.At;

    void Reads(int mgdl = 120) => rig.Alerts.Reading(new(clock.Now, mgdl));

    void Works()
    {
        rig.Alerts.SourceStarted("a");
        Reads();
    }

    /// <summary>Minutes with Sukrara running, its timer firing when it is due; how often Windows said that it
    /// stopped.</summary>
    int Lives(double minutes) => Passes(minutes, alive: true);

    /// <summary>Minutes with Sukrara gone without a word.</summary>
    int Dead(double minutes) => Passes(minutes, alive: false);

    int Passes(double minutes, bool alive)
    {
        var before = rig.Center.CameByItself.Count;
        for (var s = 0; s < minutes * 60; s += 15)
        {
            clock.Advance(15);
            if (alive && rig.Wake.At <= clock.Now) rig.Alerts.Tick();
            rig.Center.Pass();
        }
        return rig.Center.CameByItself.Count - before;
    }

    int NoDataRings => rig.Player.Rings.Count(r => r.Id == AlertNotificationIDs.NotificationID(AlertGroup.NoData));

    [Fact]
    public void SukraraDiesAndNothingComesItIsToldOnce()
    {
        Works();
        Assert.Equal(0, Dead(saysAfterMin - 1));
        Assert.Equal(1, Dead(1));
        Assert.Equal(0, Dead(24 * 60));
    }

    /// <summary>It says so plainly, stays on screen, sounds without Sukrara, and its button opens it.</summary>
    [Fact]
    public void WhatItSaysAndItsButton()
    {
        Works();
        Dead(saysAfterMin);
        var notice = Assert.Single(rig.Center.CameByItself);
        Assert.Equal("Sukrara may have stopped", notice.Content.Title);
        Assert.Equal("No glucose readings or alerts until you open it.", notice.Content.Body);
        var xml = FakeCenter.Xml(notice);
        Assert.Equal("alarm", xml.Attribute("scenario")?.Value);
        Assert.Equal("ms-winsoundevent:Notification.Looping.Alarm", xml.Element("audio")?.Attribute("src")?.Value);
        Assert.Equal("false", xml.Element("audio")?.Attribute("loop")?.Value); // No data rings once an hour here
        Assert.Equal("Open Sukrara", Assert.Single(xml.Descendants("action")).Attribute("content")?.Value);
        // Windows starts Sukrara with that answer
        rig.Open(new());
        Assert.Empty(rig.Center.Up); // it is open: the notice is over
    }

    /// <summary>Like an alarm where No data does: again and again until someone answers.</summary>
    [Fact]
    public void ItGoesOnWhereNoDataRingsLikeAnAlarm()
    {
        var s = new AlertSettings();
        var alarm = new AlertRig(clock, s.With(AlertKind.NoData, s[AlertKind.NoData] with { Alarm = true }));
        alarm.Alerts.Reading(new(clock.Now, 120));
        Assert.Equal(
            "true", FakeCenter.Xml(alarm.Center.Scheduled[LastWord.Id]).Element("audio")?.Attribute("loop")?.Value);
    }

    /// <summary>The source is down for a day: <i>No data</i> rings at its time and every hour, and never the
    /// notice.</summary>
    [Fact]
    public void WhileSukraraRunsItNeverComes()
    {
        Works();
        Assert.Equal(0, Lives(24 * 60));
        Assert.Equal(24, NoDataRings);
    }

    /// <summary>It is taken away before Sukrara's own <i>No data</i> shows, and waits for its repeat after.</summary>
    [Fact]
    public void ItIsAwayWhenNoDataShows()
    {
        Works();
        DateTimeOffset? waiting = DateTimeOffset.MaxValue;
        rig.Center.Posted += r =>
        {
            if (r.Id == AlertNotificationIDs.NotificationID(AlertGroup.NoData)) waiting = Waits;
        };
        Lives(noDataMin);
        Assert.Equal(1, NoDataRings);
        Assert.Null(waiting);
        var repeat = new AlertSettings()[AlertKind.NoData].RepeatMin;
        Assert.Equal(clock.Now.AddMinutes(repeat).AddSeconds(LastWord.Margin), Waits);
        // it dies after it rang: told an hour later
        Assert.Equal(1, Dead(repeat + LastWord.Margin / 60));
    }

    [Fact]
    public void EveryReadingMovesItOn()
    {
        Works();
        for (var m = 0; m < 60; m += 5)
        {
            Assert.Equal(clock.Now.AddMinutes(saysAfterMin), Waits);
            Assert.Equal(0, Lives(5));
            Reads();
        }
    }

    // MARK: sleep

    [Fact]
    public void ItNeverComesWhileThePCSleepsAndIsBackOnceTheSourceWasAsked()
    {
        Works();
        rig.Alerts.WillSleep();
        Assert.Null(Waits);
        clock.Sleep(8 * 3600);
        rig.Center.Pass();
        Assert.Empty(rig.Center.CameByItself);
        rig.Alerts.Tick();
        // the source has two minutes to answer, then No data rings: the notice comes after that
        Assert.Equal(clock.Now.AddSeconds(AlertEngine.Asks + LastWord.Margin), Waits);
        Assert.Equal(0, NoDataRings);
        Assert.Equal(1, Dead((AlertEngine.Asks + LastWord.Margin) / 60));
    }

    /// <summary>What the coordinator of the source still says before the PC sleeps must not put it back.</summary>
    [Fact]
    public void NothingPutsItBackUntilThePCIsAwake()
    {
        Works();
        rig.Alerts.WillSleep();
        rig.Alerts.Perform(new AlertAction.Reshow(AlertSide.Low));
        Assert.Null(Waits);
    }

    /// <summary>Windows says that the PC goes to sleep, and a second or two later it does. A reading, an answer or the
    /// timer in between must not put the notice back: it would come on waking, or while the PC sleeps.</summary>
    [Fact]
    public void WhatStillComesBeforeTheSleepDoesntPutItBack()
    {
        Works();
        rig.Alerts.WillSleep();
        clock.Advance(1);
        Reads();
        Assert.Null(Waits);
        rig.Alerts.Tick();
        rig.Alerts.Perform(new AlertAction.Mute(AlertSide.Low, 30));
        Assert.Null(Waits);
        clock.Sleep(3600);
        rig.Alerts.Tick();
        Assert.NotNull(Waits);
    }

    [Fact]
    public void ToldThatThePCIsAwakeItIsBackAtOnce()
    {
        Works();
        rig.Alerts.WillSleep();
        rig.Alerts.DidWake();
        Assert.NotNull(Waits);
    }

    /// <summary>The PC doesn't sleep after all, and Windows doesn't say so: by its own timer it is back after 2 minutes, and
    /// no crash goes unnoticed for longer.</summary>
    [Fact]
    public void ASleepThatNeverComesPutsItBack()
    {
        Works();
        rig.Alerts.WillSleep();
        Assert.Equal(0, Lives(1.75));
        Assert.Null(Waits);
        Assert.Equal(0, Lives(0.5));
        Assert.NotNull(Waits);
        Assert.Equal(1, Dead(saysAfterMin));
    }

    // MARK: closing, crashing, the session's end

    [Fact]
    public void WhoQuitsSukraraKnowsIt()
    {
        Works();
        rig.Alerts.Stop();
        Assert.Null(Waits);
        Assert.Equal(0, Dead(24 * 60));
    }

    /// <summary>A shutdown, or Windows Update at night: whoever looks at the PC in the morning may think that Sukrara goes
    /// on. If it isn't open by then, it is told.</summary>
    [Fact]
    public void WindowsEndingTheSessionLeavesIt()
    {
        Works();
        rig.Alerts.SessionEnds();
        Assert.Equal(1, Dead(saysAfterMin));
    }

    /// <summary>It crashes and is open again in seconds, over and over, and the app hasn't even said yet what is set up:
    /// nobody is ever left without it, and it never comes while Sukrara runs.</summary>
    [Fact]
    public void ACrashRightAfterOpeningIsNotForgotten()
    {
        Works();
        var due = Waits;
        clock.Advance(5);
        rig.Open(new());
        Assert.Equal(due, Waits);
        clock.Advance(5);
        rig.Open(new());
        Assert.Equal(1, Dead(saysAfterMin));
    }

    /// <summary>The app opens and has nothing to read any more (signed out meanwhile): it can't stay for a source that
    /// nobody names.</summary>
    [Fact]
    public void NothingSetUpAnyMoreTakesItAway()
    {
        Works();
        clock.Advance(5);
        rig.Open(new());
        Assert.Equal(0, Lives(LastWord.Margin / 60));
        Assert.Null(Waits);
        Assert.Equal(0, Dead(60));
    }

    [Fact]
    public void ANewRunGoesOnWhereTheLastOneStopped()
    {
        Works();
        var due = Waits;
        clock.Advance(20);
        rig.Open(new());
        rig.Alerts.SourceStarted("a");
        Assert.Equal(due, Waits);
        Assert.Equal(0, Lives(noDataMin));
        Assert.Equal(1, NoDataRings);
    }

    // MARK: a new installation

    /// <summary>Windows drops, without a word, what an app schedules that has never shown anything: nothing is scheduled
    /// before a first one was shown, and nobody sees that one: silent, never on screen, gone after 2 s.</summary>
    [Fact]
    public void NothingIsScheduledBeforeAFirstOneWasShown()
    {
        var waits = new List<(double Seconds, Action Over)>();
        var fresh = new AlertRig(clock, later: (s, over) => waits.Add((s, over)));
        fresh.Alerts.SourceStarted("a");
        fresh.Alerts.Reading(new(clock.Now, 120));
        var first = fresh.Center.Added[0];
        Assert.Equal((LastWord.FirstId, null), (first.Id, first.At));
        Assert.Equal((InterruptionLevel.Passive, AlertSound.None), (first.Content.Level, first.Content.Sound));
        var due = fresh.Center.Scheduled[LastWord.Id].At;
        var (seconds, over) = Assert.Single(waits);
        Assert.Equal(LastWord.FirstStays, seconds);
        var before = fresh.Center.Added.Count;
        over();
        Assert.False(fresh.Center.Up.ContainsKey(LastWord.FirstId));
        // once more, after it: the order that was tried
        var again = Assert.Single(fresh.Center.Added.Skip(before));
        Assert.Equal((LastWord.Id, due), (again.Id, again.At));
        clock.Advance(saysAfterMin * 60);
        fresh.Center.Pass();
        Assert.Single(fresh.Center.CameByItself);
        Assert.Empty(fresh.Center.Dropped);
    }

    /// <summary>What these tests' Windows does with the notice alone, as the real one did.</summary>
    [Fact]
    public void WithoutAFirstOneItWouldBeDroppedWithoutAWord()
    {
        var center = new FakeCenter(clock);
        center.Add(LastWord.Request(new(AppLanguage.En), clock.Now.AddMinutes(1), alarm: false), Assert.Null);
        clock.Advance(60);
        center.Pass();
        Assert.Empty(center.CameByItself);
        Assert.Single(center.Dropped);
    }

    /// <summary>Windows refuses the first one: the next reading shows one before it schedules.</summary>
    [Fact]
    public void ARefusedFirstOneIsTriedAgainBeforeScheduling()
    {
        var center = new FakeCenter(clock) { Refuse = 1 };
        var word = new LastWord(center, clock, new(AppLanguage.En), (_, over) => over());
        word.Opened();
        Assert.Single(center.Added);
        var engine = new AlertEngine(new AlertContext());
        engine.Handle(new AlertInput.Reading(new(clock.Now, 120)), clock.Now);
        word.Follow(engine);
        Assert.Equal([LastWord.FirstId, LastWord.FirstId, LastWord.Id], center.Added.Select(r => r.Id));
        clock.Advance(saysAfterMin * 60);
        center.Pass();
        Assert.Single(center.CameByItself);
    }

    /// <summary>Windows takes the first one and refuses it a moment later, each time: it is tried once a reading, not every
    /// 2 s for ever.</summary>
    [Fact]
    public void AFirstOneRefusedLaterIsTriedOnceAReading()
    {
        var center = new FakeCenter(clock) { Later = [] };
        var waits = new Queue<Action>();
        var word = new LastWord(center, clock, new(AppLanguage.En), (_, over) => waits.Enqueue(over));
        var engine = new AlertEngine(new AlertContext());
        int Firsts() => center.Added.Count(r => r.Id == LastWord.FirstId);
        void AReading()
        {
            engine.Handle(new AlertInput.Reading(new(clock.Now, 120)), clock.Now);
            word.Follow(engine);
            for (var i = 0; i < 20; i++)
            {
                for (var k = 0; k < center.Added.Count; k++)
                    if (center.Added[k].Id == LastWord.FirstId) center.Later[k](FakeCenter.Refusal);
                if (waits.TryDequeue(out var over)) over();
            }
        }
        word.Opened();
        AReading();
        Assert.Equal(1, Firsts());
        clock.Advance(300);
        AReading();
        Assert.Equal(2, Firsts());
    }

    /// <summary>Quit within those 2 s leaves nothing behind, and the wait's end puts nothing back.</summary>
    [Fact]
    public void QuitInTheFirstSecondsLeavesNothing()
    {
        Action over = () => { };
        var fresh = new AlertRig(clock, later: (_, body) => over = body);
        fresh.Alerts.SourceStarted("a");
        fresh.Alerts.Reading(new(clock.Now, 120));
        fresh.Alerts.Stop();
        over();
        Assert.Empty(fresh.Center.Up);
        Assert.Empty(fresh.Center.Scheduled);
    }

    // MARK: when it doesn't wait

    [Fact]
    public void NobodyIsWatchedNothingWaits()
    {
        Assert.Null(Waits);
        Works();
        Assert.NotNull(Waits);
        rig.Alerts.ResetMonitoring();
        Assert.Null(Waits);
        rig.Alerts.SourceStarted("b");
        Assert.Equal(clock.Now.AddMinutes(saysAfterMin), Waits);
    }

    [Fact]
    public void NoDataOffOrAllAlertsOffNothingWaits()
    {
        Works();
        var s = new AlertSettings();
        rig.Alerts.SetSettings(s.With(AlertKind.NoData, s[AlertKind.NoData] with { On = false }));
        Assert.Null(Waits);
        rig.Alerts.SetSettings(s);
        Assert.NotNull(Waits);
        rig.Alerts.SetSettings(s with { On = false });
        Assert.Null(Waits);
    }

    /// <summary>Muted, it waits as No data does: until the Mute ends, or not at all.</summary>
    [Fact]
    public void AMutePutsItOffAsItDoesNoData()
    {
        Works();
        Lives(noDataMin);
        Assert.Equal(1, NoDataRings);
        rig.Alerts.Perform(new AlertAction.Mute(AlertSide.NoData, 120));
        Assert.Equal(clock.Now.AddMinutes(120).AddSeconds(LastWord.Margin), Waits);
        Reads();
        rig.Alerts.Perform(new AlertAction.MuteAll(Mutes.MuteAllForever));
        Assert.Null(Waits);
        rig.Alerts.Perform(new AlertAction.UnmuteAll());
        Assert.Equal(clock.Now.AddMinutes(saysAfterMin), Waits);
    }

    // MARK: the clock

    /// <summary>The clock set back an hour: it still comes after as long a wait. Set forward: at once <i>No data</i>'s own
    /// alert, and not this.</summary>
    [Fact]
    public void TheClockSetBackOrForwardMovesItAlong()
    {
        Works();
        Lives(5);
        clock.SetForward(-3600);
        rig.Alerts.Tick();
        Assert.Equal(clock.Now.AddMinutes(saysAfterMin - 5), Waits);
        clock.SetForward(3 * 3600);
        rig.Alerts.Tick();
        rig.Center.Pass();
        Assert.Equal(1, NoDataRings);
        Assert.Empty(rig.Center.CameByItself);
        Assert.Equal(0, Lives(30));
    }

    /// <summary>Windows refuses to move it: the old one doesn't stay to come while Sukrara runs, and the next reading tries
    /// again.</summary>
    [Fact]
    public void ARefusedOneIsTriedAgain()
    {
        Works();
        clock.Advance(300);
        rig.Center.Refuse = 1;
        Reads();
        Assert.Null(Waits);
        clock.Advance(300);
        Reads();
        Assert.Equal(clock.Now.AddMinutes(saysAfterMin), Waits);
    }
}
