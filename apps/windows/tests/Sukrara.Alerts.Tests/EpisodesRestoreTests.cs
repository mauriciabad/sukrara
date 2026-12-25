// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using System.Text.Json;
using Sukrara.Core;

namespace Sukrara.Alerts.Tests;

/// <summary>A relaunch resumes open episodes without ringing again (an update or relaunch must not take an ongoing
/// alert for a new one), and an untrustworthy snapshot fails safe (alerts active, nothing muted).</summary>
public sealed class EpisodesRestoreTests
{
    static DateTimeOffset Minute(double m) => DateTimeOffset.FromUnixTimeSeconds(1_760_000_040).AddMinutes(m);

    static AlertInput Reading(double m, double mgdl) =>
        new AlertInput.Reading(new GlucoseSample(Minute(m), mgdl, Rate: 0));

    /// <summary>One 200 mg/dL reading per minute from <paramref name="start"/> for <paramref name="count"/> minutes;
    /// "minute headline" per firing.</summary>
    static List<string> Highs(AlertEngine e, int count, int start = 0)
    {
        var o = new List<string>();
        for (var m = start; m < start + count; m++)
        {
            foreach (var effect in e.Handle(Reading(m, 200), Minute(m)))
            {
                if (effect is AlertEffect.Fire fire) o.Add($"{m} {fire.Firing.Headline}");
                if (effect is AlertEffect.Clear clear) o.Add($"{m} clear {clear.Firing.Kind.RawValue}");
            }
        }
        return o;
    }

    static List<AlertFiring> Fired(IEnumerable<AlertEffect> effects) =>
        [.. effects.OfType<AlertEffect.Fire>().Select(e => e.Firing)];

    [Fact]
    public void RestartResumesWithoutRingingAgain()
    {
        var before = new AlertEngine(new AlertContext());
        string? firstId = null;
        for (var m = 0; m < 4; m++)
            if (Fired(before.Handle(Reading(m, 200), Minute(m))) is [var f, ..]) firstId = f.Id;
        var snapshot = AlertEngine.Snapshot.Decode(before.TakeSnapshot().Encoded());
        Assert.NotNull(snapshot);
        var (after, effects) = AlertEngine.Restore(snapshot, before.Context, Minute(4));
        var resumed = Assert.Single(effects.OfType<AlertEffect.Resume>()).Firing;
        Assert.Equal((AlertKind.High, firstId, 1), (resumed.Kind, resumed.Id, resumed.N));
        Assert.IsType<AlertEffect.Schedule>(effects[^1]);
        Assert.Equal(["15 High"], Highs(after, 16, start: 4));
        Assert.Equal(["4 High"], Highs(new AlertEngine(new AlertContext()), 1, start: 4));
    }

    /// <summary>Sukrara ends with a low up (a reading at minute 0) and opens <paramref name="closed"/> minutes later,
    /// with no reading of this run yet.</summary>
    static (AlertEngine, ValueList<AlertEffect>) LowReopened(int closed)
    {
        var before = new AlertEngine(new AlertContext());
        Assert.Equal(AlertKind.Low, Assert.Single(Fired(before.Handle(Reading(0, 62), Minute(0)))).Kind);
        return AlertEngine.Restore(before.TakeSnapshot(), new AlertContext(), Minute(closed));
    }

    /// <summary>What isn't the timer: firings, shows and clears.</summary>
    static List<AlertEffect> SeenOf(IEnumerable<AlertEffect> effects) =>
        [.. effects.Where(e => e is not AlertEffect.Schedule)];

    /// <summary>A low up when Sukrara closed stays up, without a sound, whatever the app tells the rules as it opens
    /// and however due its repeat is; the first reading decides: still low rings when due, back in range takes it away.
    /// </summary>
    [Theory, InlineData(1, 64), InlineData(1, 110), InlineData(7, 64), InlineData(7, 110)]
    public void ALowThatWasUpStaysUntilAReadingDecides(int closed, double next)
    {
        var (e, effects) = LowReopened(closed);
        Assert.Equal(AlertKind.Low, Assert.Single(effects.OfType<AlertEffect.Resume>()).Firing.Kind);
        var kept = new GlucoseSample(Minute(0), 62, Rate: 0);
        foreach (var input in new AlertInput[]
        {
            new AlertInput.Sensor(null), new AlertInput.Treatments([]), new AlertInput.Settings(new()),
            new AlertInput.Source(Minute(0), Last: kept), new AlertInput.Kept(kept), new AlertInput.Tick(),
        }) Assert.Empty(SeenOf(e.Handle(input, Minute(closed))));
        Assert.Empty(SeenOf(e.Handle(new AlertInput.Tick(), Minute(12))));
        Assert.Equal(AlertKind.Low, e.Showing(AlertGroup.Level)?.Kind);
        Assert.True(e.UIState(Minute(12)).IsAlerting);
        var fx = SeenOf(e.Handle(Reading(12, next), Minute(12)));
        if (next < 70) Assert.Equal([2], Fired(fx).Select(f => f.N));
        else Assert.Equal(AlertKind.Low, Assert.IsType<AlertEffect.Clear>(Assert.Single(fx)).Firing.Kind);
    }

    /// <summary>It goes as it would with Sukrara running: the reading too old, muted, turned off. Never a
    /// ring.</summary>
    [Fact]
    public void ALowThatWasUpStillGoesWithoutAReading()
    {
        static bool Clears(IEnumerable<AlertEffect> effects) =>
            SeenOf(effects) is [AlertEffect.Clear { Firing.Kind: AlertKind.Low }];
        var (old, _) = LowReopened(2);
        var effects = old.Handle(new AlertInput.Tick(), Minute(2));
        Assert.Equal(new AlertEffect.Schedule(Minute(15).AddSeconds(1)), effects[^1]);
        Assert.True(Clears(old.Handle(new AlertInput.Tick(), Minute(16))));
        var (muted, _) = LowReopened(2);
        Assert.True(Clears(muted.Handle(new AlertInput.Mute(AlertSide.Low, 30), Minute(3))));
        var (off, _) = LowReopened(2);
        Assert.True(Clears(off.Handle(new AlertInput.Settings(new() { On = false }), Minute(3))));
        // too old as Sukrara opens: its notification goes then, as nothing after it would take it away (#406)
        var (late, over) = LowReopened(20);
        Assert.True(Clears(over));
        Assert.Empty(SeenOf(late.Handle(new AlertInput.Tick(), Minute(20))));
    }

    /// <summary>The readings of minutes 60 to 120 come only as Sukrara is back at 600: by then nothing has come for eight
    /// hours again, and a second failure must ring, also without repeats.</summary>
    [Theory, InlineData(0), InlineData(60)]
    public void ANoDataRingsAgainWhenReadingsHadComeAndStoppedMeanwhile(int repeatMin)
    {
        var s = new AlertSettings();
        s = s.With(AlertKind.NoData, s[AlertKind.NoData] with { RepeatMin = repeatMin });
        var before = new AlertEngine(new AlertContext { Settings = s });
        before.Handle(Reading(0, 110), Minute(0));
        Assert.Equal([AlertKind.NoData], Fired(before.Handle(new AlertInput.Tick(), Minute(20))).Select(f => f.Kind));
        var (e, back) = AlertEngine.Restore(before.TakeSnapshot(), new AlertContext { Settings = s }, Minute(600));
        Assert.Single(back.OfType<AlertEffect.Clear>());
        Assert.Null(e.Showing(AlertGroup.NoData));
        var late = Enumerable.Range(0, 13).SelectMany(i => e.Handle(Reading(60 + 5 * i, 111), Minute(600))).ToList();
        Assert.Equal([AlertKind.NoData], Fired(late).Select(f => f.Kind));
        Assert.Empty(Fired(e.Handle(Reading(601, 112), Minute(601))));
        Assert.Null(e.Showing(AlertGroup.NoData));
    }

    /// <summary>A clock put right by some seconds while Sukrara was closed is no other day: the low goes on, without a second
    /// ring.</summary>
    [Fact]
    public void AClockPutRightByAFewSecondsRingsNothingAgain()
    {
        var before = new AlertEngine(new AlertContext());
        before.Handle(Reading(1, 62), Minute(1));
        var t = Minute(1).AddSeconds(-20);
        var (e, effects) = AlertEngine.Restore(before.TakeSnapshot(), new AlertContext(), t);
        Assert.Equal(AlertKind.Low, e.Showing(AlertGroup.Level)?.Kind);
        Assert.Empty(effects.OfType<AlertEffect.Clear>());
        Assert.Empty(SeenOf(e.Handle(new AlertInput.Reading(new GlucoseSample(t, 61, Rate: 0)), t)));
    }

    [Fact]
    public void EpisodesThatEndedWhileDownAreDropped()
    {
        var ended = new AlertEngine(new AlertContext());
        Highs(ended, 1);
        var (late, effects) = AlertEngine.Restore(ended.TakeSnapshot(), ended.Context, Minute(60));
        Assert.Empty(late.UIState(Minute(60)).Active);
        Assert.Equal(AlertKind.High, Assert.IsType<AlertEffect.Clear>(Assert.Single(SeenOf(effects))).Firing.Kind);
    }

    [Fact]
    public void CorruptOrForeignSnapshotStartsFresh()
    {
        Assert.Null(AlertEngine.Snapshot.Decode("garbage"u8));
        Assert.Null(AlertEngine.Snapshot.Decode("""{"v":2,"episodes":[],"snoozes":{"sides":{}}}"""u8));
        Assert.NotNull(AlertEngine.Snapshot.Decode("""{"v":1,"episodes":[],"snoozes":{"sides":{}}}"""u8));
        var (e, _) = AlertEngine.Restore(null, new AlertContext(), Minute(0));
        Assert.Equal(["0 High"], Highs(e, 1));
    }

    /// <summary>A snapshot with anything missing, unknown or of another kind is unreadable as a whole, as the Mac's
    /// decoder has it; times no calendar holds never stop the alerts.</summary>
    [Theory]
    [InlineData("""{"v":1,"snoozes":{"sides":{}}}""")]
    [InlineData("""{"episodes":[],"snoozes":{"sides":{}}}""")]
    [InlineData("""{"v":1,"episodes":[],"snoozes":{}}""")]
    [InlineData("""{"v":1,"episodes":[null],"snoozes":{"sides":{}}}""")]
    [InlineData("""{"v":1,"episodes":[{"side":"low"}],"snoozes":{"sides":{}}}""")]
    [InlineData("""{"v":1,"episodes":[],"snoozes":{"sides":{"low":{"until":5}}}}""")]
    [InlineData("""{"v":1,"episodes":[],"snoozes":{"sides":{}},"muteAllUntil":"soon"}""")]
    [InlineData("""[]""")]
    [InlineData("")]
    public void ASnapshotIsReadWholeOrNotAtAll(string json) =>
        Assert.Null(AlertEngine.Snapshot.Decode(Encoding.UTF8.GetBytes(json)));

    [Fact]
    public void ADamagedTimeNeverStopsTheAlerts()
    {
        var snap = AlertEngine.Snapshot.Decode(
            """
            {"v":1,"episodes":[],"snoozes":{"sides":{"low":{"until":1e300,"relaxMin":0},"later":{"relaxMin":5}}},
            "muteAllUntil":-1e300,"lastNow":1e200,"sourceStart":-1e100,"recent":[{"at":1e99,"mgdl":60}]}
            """u8);
        Assert.NotNull(snap);
        var (e, _) = AlertEngine.Restore(snap, new AlertContext(), Minute(0));
        Assert.Null(e.MuteAllEnd(Minute(0)));
        Assert.Equal(["0 High"], Highs(e, 1));
    }

    [Fact]
    public void UntrustworthyMutesAreSanitized()
    {
        var e = new AlertEngine(new AlertContext());
        e.Handle(new AlertInput.Mute(AlertSide.Low, 30), Minute(0));
        e.Handle(new AlertInput.Mute(AlertSide.High, 720), Minute(0));
        e.Handle(new AlertInput.MuteAll(Minute(10_000)), Minute(0));
        var snap = e.TakeSnapshot();
        // a snapshot from a clock far ahead: the high Mute ends years from now
        snap = snap with { Snoozes = snap.Snoozes.Mute(AlertSide.High, Minute(10_000_000)) };
        var (restored, _) = AlertEngine.Restore(snap, new AlertContext(), Minute(40));
        // over by then: its end is kept, for what it held back, and quiets nothing
        Assert.Equal(Minute(30), restored.Snoozes[AlertSide.Low]?.Until);
        Assert.Null(restored.Snoozes.MuteEnd(AlertSide.Low, Minute(40)));
        Assert.Equal(Minute(40 + 720), restored.Snoozes[AlertSide.High]?.Until);
        Assert.Equal(Minute(40 + 1440), restored.MuteAllUntil);
        var (forever, _) = AlertEngine.Restore(
            new AlertEngine.Snapshot { Episodes = [], Snoozes = new(), MuteAllUntil = Mutes.MuteAllForever },
            new AlertContext(), Minute(0));
        Assert.Equal(Mutes.MuteAllForever, forever.MuteAllUntil);
    }

    [Fact]
    public void SnapshotJSONRoundTrip()
    {
        var e = new AlertEngine(new AlertContext());
        Highs(e, 3);
        e.Handle(new AlertInput.RemindLess(AlertSide.High), Minute(3));
        var snap = e.TakeSnapshot();
        Assert.Equal(snap, AlertEngine.Snapshot.Decode(snap.Encoded()));
        using var json = JsonDocument.Parse(snap.Encoded());
        Assert.Equal(1, json.RootElement.GetProperty("v").GetInt32());
    }

    /// <summary>The stored form is the Mac's: its keys and shapes (Swift's <c>Codable</c>), and what the Mac writes
    /// reads back.</summary>
    [Fact]
    public void SnapshotIsWrittenAsTheMacWritesIt()
    {
        var e = new AlertEngine(new AlertContext { SourceStart = Minute(0) });
        e.Handle(Reading(0, 62), Minute(0), rng: () => 0xAB);
        e.Handle(new AlertInput.Mute(AlertSide.Low, 30), Minute(1));
        const string t0 = "1760000040", t1 = "1760000100", end = "1760001900";
        Assert.Equal(
            "{\"episodes\":[{\"firedAt\":" + t0 + ",\"firedKind\":\"low\",\"isOn\":true,\"kind\":\"low\",\"lastIn\":" + t1
            + ",\"liftPending\":false,\"n\":1,\"next\":" + end + ",\"outSince\":" + t0
            + ",\"quiet\":{\"sideMuted\":{\"until\":" + end + "}},\"side\":\"low\",\"start\":" + t0 + "}],\"lastNow\":" + t1
            + ",\"recent\":[{\"at\":" + t0 + ",\"mgdl\":62,\"rate\":0}],\"snoozes\":{\"sides\":{\"low\":{\"relaxMin\":0,"
            + "\"until\":" + end + "}}},\"sourceDelivered\":true,\"sourceStart\":" + t0 + ",\"v\":1}",
            Encoding.UTF8.GetString(e.TakeSnapshot().Encoded()));
        foreach (var quiet in new QuietReason[]
        {
            new QuietReason.Treatment(TreatmentKind.RapidInsulin, Minute(0), Minute(60)), new QuietReason.FallingBack(8),
            new QuietReason.RisingBack(3), new QuietReason.SideMuted(Minute(2)), new QuietReason.AllMuted(Minute(2)),
        }) Assert.Equal(quiet, AlertJson.Decode<QuietReason>(AlertJson.Encode(quiet)));
        Assert.Equal(
            """{"treatment":{"_0":"rapid","at":1760000040,"until":1760000100}}""",
            Encoding.UTF8.GetString(AlertJson.Encode<QuietReason>(
                new QuietReason.Treatment(TreatmentKind.RapidInsulin, Minute(0), Minute(1)))));
    }
}
