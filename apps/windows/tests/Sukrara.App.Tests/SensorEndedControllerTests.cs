// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary><i>Sensor ended</i> on this PC (contracts/alerts/SPEC.md §10), following someone or used alone: told by the
/// PC's own timer, and kept across a relaunch; the rules themselves are the scenarios' (<c>sensor-ended.txt</c>).</summary>
public sealed class SensorEndedControllerTests : AlertControllerWorld
{
    /// <summary>Past its end since a minute, long running unless <paramref name="sourceStart"/>.</summary>
    SensorEndNow PastEnd(long? sourceStart = null) =>
        new(End: NowS - 60, SourceStart: sourceStart, Start: NowS - 15 * 86400, Id: "a");

    void Read(AlertController c) => c.Reading(new(Clock.Now, 120));

    AlertController Reading(AlertSettings? s = null)
    {
        var c = Controller(s);
        c.SourceStarted("a");
        Read(c);
        return c;
    }

    void After(double seconds, AlertController c)
    {
        Clock.Advance(seconds);
        c.Tick();
    }

    void Told(params bool?[] calls) => Assert.Equal(calls, Notifier.EndedCalls);

    [Fact]
    public void ToldOnceByTheTimer15MinAfterTheLastReading()
    {
        var c = Reading();
        c.SensorEnd(PastEnd());
        Told();
        After(901, c);
        Told(true);
        After(6 * 3600, c);
        Told(true);
        Read(c);
        Told(true, null);
    }

    /// <summary>Sukrara 0.26.0 there says it at the planned end, the sensor still sending.</summary>
    [Fact]
    public void TheWearersPhoneSayingItWaitsForTheReadingsToStop()
    {
        var c = Reading();
        Clock.Advance(120);
        // it failed, days before its end
        c.SensorEnd(new(End: NowS + 5 * 86400, EndedAt: NowS, Start: NowS - 86400));
        Told();
        After(781, c);
        Told(true);
    }

    [Fact]
    public void ARelaunchWaitsForTheReadingsAndNeverTellsItTwice()
    {
        var c = Reading();
        var sensor = PastEnd();
        c.SensorEnd(sensor);
        Clock.Advance(2400);
        // it had slept: its source has just started
        var second = Controller();
        second.SourceStarted("a");
        second.SensorEnd(sensor with { SourceStart = NowS });
        second.Tick();
        Told();
        After(901, second);
        Told(true);
        var third = Controller();
        Told(true, false);
        third.Perform(new AlertAction.SensorEndedSeen());
        Assert.Equal([AlertNotificationIDs.SensorEndedID], Notifier.AnsweredIds);
        _ = Controller();
        Told(true, false);
    }

    /// <summary>The timer that was due while the PC slept fires on waking, before a source could answer.</summary>
    [Fact]
    public void APCThatSleptWaitsForTheReadingsFirst()
    {
        var c = Reading();
        c.SensorEnd(PastEnd());
        Clock.Sleep(3 * 3600);
        c.Tick();
        Told();
        After(901, c);
        Told(true);
    }

    /// <summary>Windows wakes for some seconds by itself, and the source answers then: the readings get their 15 min from
    /// there, although the app has seen no waking.</summary>
    [Fact]
    public void AShortWakingLeavesTheReadingsTheirTime()
    {
        var c = Reading();
        var sensor = PastEnd(sourceStart: NowS);
        c.SensorEnd(sensor);
        Clock.Sleep(2 * 3600);
        c.Tick();
        // the model's own start is from before the sleep
        c.SensorEnd(sensor with { SaidAt = NowS });
        Told();
        Clock.Advance(901);
        c.SensorEnd(sensor with { SaidAt = NowS });
        Told(true);
    }

    /// <summary>Poor signal in a sensor's last hours: a reading back for a moment brings it back without sound, and the
    /// next stop rings, also after a relaunch.</summary>
    [Fact]
    public void AMomentOfReadingsIsQuietAndTheNextStopRings()
    {
        var c = Reading();
        var sensor = PastEnd();
        c.SensorEnd(sensor);
        After(901, c);
        Clock.Advance(60);
        Read(c);
        After(901, c);
        Told(true, null, false);
        Read(c);
        var second = Reading();
        second.SensorEnd(sensor);
        After(901, second);
        Told(true, null, false, null, true);
        // the next one, which this PC never saw running
        second.SensorEnd(sensor with { Id = "b" });
        Told(true, null, false, null, true, true);
    }

    /// <summary>This PC was cut off while a new sensor went on: <i>No data</i> rings, and this says nothing that isn't
    /// known.</summary>
    [Fact]
    public void ASourceThatDoesntSaySoRingsNothingHere()
    {
        var c = Reading();
        // it answered a minute after the last reading, and never again
        var sensor = PastEnd() with { SaidAt = NowS + 60 };
        c.SensorEnd(sensor);
        After(1000, c);
        c.SensorEnd(sensor with { SaidAt = null });
        c.Tick();
        Told();
        // it answers, and still knows no other sensor
        c.SensorEnd(sensor with { SaidAt = NowS });
        Told(true);
        Assert.Equal([true], Notifier.EndedSure);
    }

    /// <summary>A Nightscout site's start is typed in: it may be an old sensor's.</summary>
    [Fact]
    public void AStartTypedInNeverSaysThatTheSensorEnded()
    {
        var c = Reading();
        c.SensorEnd(PastEnd() with { Dated = false });
        After(901, c);
        Told(true);
        Assert.Equal([false], Notifier.EndedSure);
    }

    /// <summary>Readings a day past the end are another sensor's: <i>No data</i> tells when they stop.</summary>
    [Fact]
    public void AReadingADayPastTheEndProvesAnotherSensor()
    {
        var c = Reading();
        c.SensorEnd(new(End: NowS - 25 * 3600, Start: NowS - 16 * 86400, Id: "a"));
        After(901, c);
        Told();
    }

    /// <summary>#362: only the night's rule has no data off. Shown without sound, it rings when the night ends, also after a
    /// relaunch.</summary>
    [Fact]
    public void NoDataOffOnlyAtNightRingsWhenTheNightEnds()
    {
        var local = TimeZoneInfo.ConvertTime(Clock.Now, TimeZoneInfo.Local);
        var minute = local.Hour * 60 + local.Minute;
        var s = new AlertSettings();
        var night = s.Night with { On = true, From = (minute + 1440 - 60) % 1440, To = (minute + 120) % 1440 };
        s = s with { Night = night.With(AlertKind.NoData, night[AlertKind.NoData] with { On = false }) };
        var c = Reading(s);
        var sensor = PastEnd();
        c.SensorEnd(sensor);
        After(901, c);
        Told(false);
        var second = Controller(s);
        second.SourceStarted("a");
        second.SensorEnd(sensor);
        Told(false, false);
        After(7200 - 901 - local.Second, second);
        Told(false, false, true);
        After(7200, second);
        Told(false, false, true);
    }

    [Fact]
    public void ItsSwitchMuteAllAndAnotherPerson()
    {
        var c = Reading(new() { SensorEnded = false });
        c.SensorEnd(PastEnd());
        After(901, c);
        Told();
        c.Perform(new AlertAction.MuteAll(Clock.Now.AddMinutes(10)));
        c.SetSettings(new());
        Told();
        After(601, c);
        Told(true);
        c.ResetMonitoring();
        Told(true, null);
    }
}

/// <summary>The clock an hour back (#355): the last reading isn't one of now until the clock has caught up, and a new one
/// is.</summary>
public sealed class SensorEndedClockTests : AlertControllerWorld
{
    public SensorEndedClockTests() => Clock = new FakeClock(steady: true);

    [Fact]
    public void ThisPCsClockSetBackChangesNothingOfIt()
    {
        var c = Controller();
        c.SourceStarted("a");
        c.Reading(new(Clock.Now, 120));
        // two hours past its end: also by the clock set back it has ended
        c.SensorEnd(new(End: NowS - 7200, Start: NowS - 15 * 86400, Id: "a"));
        Clock.Advance(901);
        c.Tick();
        Assert.Equal([true], Notifier.EndedCalls);
        Clock.SetForward(-3600);
        c.Tick();
        Clock.Advance(60);
        c.Tick();
        Assert.Equal([true], Notifier.EndedCalls);
        c.Reading(new(Clock.Now, 118));
        Assert.Equal([true, null], Notifier.EndedCalls);
        Clock.Advance(901);
        c.Tick();
        Assert.Equal([true, null, false], Notifier.EndedCalls);
    }
}
