// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph.Tests;

/// <summary>The widget's timeline: an entry at each moment its card changes without the app
/// (<see cref="WidgetTimeline"/>).</summary>
public class TimelineTests
{
    const long Now = (long)GraphFixtures.Now;
    static readonly DateTimeOffset nowDate = DateTimeOffset.FromUnixTimeSeconds(Now);

    static WidgetSnapshot Snapshot(double? readingAge, CardAlerts? alerts = null, SensorInfo? sensor = null) => new()
    {
        WrittenAt = Now,
        Config = new GraphConfig(),
        Unit = GlucoseUnit.Mgdl,
        Data = new CardData
        {
            Readings = readingAge is { } age ? [new GraphReading(Now - age, 112, -1)] : [],
            Sensor = sensor,
            Alerts = alerts ?? CardAlerts.None,
            Now = Now,
        },
    };

    static IReadOnlyList<DateTimeOffset> Dates(WidgetSnapshot? s) => WidgetTimeline.Dates(s, nowDate);

    static List<double> Offsets(WidgetSnapshot s) => [.. Dates(s).Select(d => d.TimeIntervalSince1970 - Now)];

    [Fact]
    public void FreshReadingGetsAnEntryAtEveryFreshnessStep()
    {
        var snap = Snapshot(30);
        // reading at now-30: late after 90 s, struck after 5 min, hidden after 20 min, no graph after 3 h, its time
        // with the day after 12 h (+1 s each); the date after 6 days is past the horizon
        Assert.Equal([0, 61, 271, 1171, 10771, 43171], Offsets(snap));
        Assert.Equal(nowDate.AddSeconds(43172), WidgetTimeline.ReloadAfter(Dates(snap)));
    }

    /// <summary>A pump card's own steps (docs/54 G7, <c>PumpCard.NextChangeAt</c>): the widget strikes old pump data
    /// and then says "no data" by its own age, and a pause's end turns it red, without the app.</summary>
    [Fact]
    public void APumpCardGetsAnEntryAtItsOwnSteps()
    {
        const long t = Now - 60;
        var snap = Snapshot(30);
        snap = snap with
        {
            Data = snap.Data with
            {
                Pump = new PumpCard
                {
                    T = t,
                    Iob = 2.4,
                    Rate = 0,
                    Flow = PumpFlow.Paused,
                    Stale = 420,
                    Lost = 3600,
                    States = [new PumpCard.State(OverrideKind.Paused, Since: t - 600, End: t + 240)],
                },
            },
        };
        // the pause's end (180 s from now), old (360), lost (3540), beside the glucose's own steps
        Assert.Subset(Offsets(snap).ToHashSet(), new HashSet<double> { 180, 360, 3540 });
        var faces = new[] { 180, 360, 3540 }.Select(at =>
        {
            var data = snap.DataAt(nowDate.AddSeconds(at));
            var shown = PumpSlots.Of(
                data.Pump!, now: (long)data.Now, unit: GlucoseUnit.Mgdl, words: CardWords.En).Select(s => s.Kind);
            return PumpFace.Of(
                data.Pump!, kind: PumpShapeKind.Drop, now: (long)data.Now, full: null, shown: shown.ToHashSet(),
                words: CardWords.En)!.Body;
        });
        Assert.Equal([FaceBody.Insulin, FaceBody.Old, FaceBody.Missing], faces);
    }

    /// <summary><i>6u 12m</i> beside a dose: with the app asleep it must go on, or an old dose looks like one just taken.</summary>
    [Fact]
    public void TheTimeSinceADoseGoesOnWithoutTheApp()
    {
        WidgetSnapshot With(double dose)
        {
            var snap = Snapshot(30);
            return snap with { Data = snap.Data with { Marks = [new GraphMark(T: Now - dose, K: "rapid", A: 6, Id: "a")] } };
        }
        var o = Offsets(With(720));
        // never more than 5 min behind in the first hour, 10 min until the graph goes
        Assert.All(o.Zip(o.Skip(1)), p => Assert.True(p.First >= 3600 || p.Second - p.First <= 300));
        Assert.All(o.Zip(o.Skip(1)), p => Assert.True(p.First >= 10771 || p.Second - p.First <= 600));
        Assert.Subset(o.ToHashSet(), new HashSet<double> { 61, 271, 1171, 10771 });
        Assert.True(o.Count <= WidgetTimeline.MaxEntries);
        // a dose from before the graph's hours isn't written
        Assert.Equal([0, 61, 271, 1171, 10771, 43171], Offsets(With(13 * 3600)));
    }

    [Fact]
    public void EachEntryAgesTheSameSnapshot()
    {
        var snap = Snapshot(30);
        var faces = Dates(snap)
            .Select(d => GlucoseCard.Face(snap.DataAt(d), GlucoseUnit.Mgdl, CardSurface.WidgetValue)).ToList();
        Assert.Equal(
            [LookState.Value, LookState.Value, LookState.Value, LookState.NoReadings, LookState.NoReadings,
                LookState.NoReadings], faces.Select(f => f.State));
        Assert.Equal([false, false, true, false, false, false], faces.Select(f => f.Strike));
        Assert.Equal("112", faces[0].Text);
        Assert.Null(faces[3].Text);  // never a number after 20 min
    }

    [Fact]
    public void AStaleSnapshotOnlyKeepsTheStepsStillAhead()
    {
        Assert.Equal([0, 601, 10201, 42601], Offsets(Snapshot(600)));
        // 4 h old: only "No reading since 08:00" gaining its day at 12 h is ahead
        Assert.Equal([0, 28801], Offsets(Snapshot(4 * 3600)));
        // a week old: nothing changes any more
        Assert.Equal([0], Offsets(Snapshot(7 * 86400)));
        Assert.Null(WidgetTimeline.ReloadAfter(Dates(Snapshot(7 * 86400))));
    }

    [Fact]
    public void NoSnapshotIsOneEntryAndNoReload()
    {
        Assert.Equal([nowDate], Dates(null));
        Assert.Null(WidgetTimeline.ReloadAfter(Dates(null)));
    }

    [Fact]
    public void AMuteCountsDownAndEnds()
    {
        var o = Offsets(Snapshot(null, new CardAlerts(new AlertStatus.Paused(AlertStatus.Side.High, Now + 5400))));
        // each minute of the last 15, every 5 min of the hour before, nothing earlier
        Assert.Contains(5400, o);
        Assert.All(Enumerable.Range(1, 15), k => Assert.Contains(5400 - k * 60, o));
        Assert.Contains(5400 - 1200, o);
        Assert.Contains(5400 - 3600, o);
        Assert.DoesNotContain(5400 - 960, o);
        Assert.DoesNotContain(5400 - 3660, o);
        Assert.Equal(1 + 1 + 15 + 9, o.Count);
        // Mute all without an end never adds entries
        Assert.Equal([0], Offsets(Snapshot(null, new CardAlerts(new AlertStatus.Muted(AlertStatus.Never)))));
    }

    static IEnumerable<double> Every(int from, int through, int by)
    {
        for (var t = from; t <= through; t += by) yield return t;
    }

    [Fact]
    public void SensorEndAndWarmupEndAreEntries()
    {
        var sensor = new SensorInfo(Now - 600, Now + 7200, Now + 3000);
        // #226: no readings in a warm-up, so its figure counts down: each minute of its last 15, every 5 min before;
        // then the give-up 15 min after
        Assert.Equal(
            [0, .. Every(300, 1800, 300), .. Every(2100, 3000, 60), 3900, 7200],
            Offsets(Snapshot(null, sensor: sensor)));
        // a reading since the start ends the warm-up: only the sensor's own ends
        var read = Offsets(Snapshot(30, sensor: sensor));
        Assert.DoesNotContain(2940, read);
        Assert.Contains(3000, read);
        Assert.Contains(7200, read);
    }

    /// <summary>#343: past its end without a new reading: each minute of the badge, then <i>Sensor ended</i> 15 min
    /// after the last reading.</summary>
    [Fact]
    public void ASensorPastItsEndThenEndedAreEntries()
    {
        var sensor = new SensorInfo(Now - 15 * 86_400, Now - 120, Now - 14 * 86_400);
        var o = Offsets(Snapshot(30, sensor: sensor));
        Assert.All(new[] { 60.0, 120, 871 }, t => Assert.Contains(t, o));
        Assert.DoesNotContain(60, Offsets(Snapshot(1200, sensor: sensor)));
        // its source has just started: Sensor ended waits for the readings from there
        Assert.Contains(801, Offsets(Snapshot(1200, sensor: sensor with { SourceStart = Now - 100 })));
    }

    /// <summary>#277: an entry a minute through a warm-up made a timeline of 99 full pictures, which the Mac refused to
    /// archive: the widget stayed blank the whole warm-up, every size. The countdown fits the budget and is never low;
    /// the rest of the warm-up comes with the next timeline.</summary>
    [Fact]
    public void AWarmupFitsTheTimelineBudgetAndNeverCountsLow()
    {
        var sensor = new SensorInfo(Now - 60, Now + 14 * 86400, Now + 2 * 3600);
        var o = Offsets(Snapshot(null, sensor: sensor));
        Assert.Equal(30, o.Count);
        // the next timeline comes just after the last entry, which still counts down; until then, at every second
        // minute the entry on show says no fewer minutes than are left, at most 4 more
        Assert.InRange(o[^1], 3601, 2 * 3600 - 1);
        static double Left(double at) => Math.Ceiling((2 * 3600 - at) / 60);
        for (double t = 0; t < o[^1] + 60; t += 120) Assert.InRange(Left(o.Last(x => x <= t)) - Left(t), 0, 4);
    }

    [Fact]
    public void EntriesAreBoundedAndAscending()
    {
        var ends = Enumerable.Range(0, 20).ToValueMap(k => $"t{k}", k => Now + 600.0 + k * 17 * 60);
        var o = Offsets(Snapshot(30, new CardAlerts(muteEnds: ends)));
        Assert.Equal(30, o.Count);
        Assert.Equal(o.Order(), o);
        Assert.Equal(0, o[0]);
        Assert.True(o[^1] <= 24 * 3600);
    }
}
