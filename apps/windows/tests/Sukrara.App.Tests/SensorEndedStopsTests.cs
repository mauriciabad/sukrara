// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Past a sensor's end, every stop of the readings is told by a sound (contracts/alerts/SPEC.md §1 "A disproved
/// end", §10): whole nights minute by minute, with what sounded and when. Minutes count from the sensor's end; Android's
/// are in <c>SensorEndedStopsTest</c>.</summary>
public sealed class SensorEndedStopsTests
{
    /// <summary>This PC, minute after minute, its source answering each time and still knowing no other sensor.</summary>
    sealed class Night
    {
        public FakeClock Clock { get; } = new(steady: true);
        readonly MemoryAlertStore store = new();
        public RecordingNotifier Notifier { get; } = new();
        readonly RecordingWake wake = new();
        public long End { get; }
        public AlertController C { get; private set; }
        /// <summary>What sounded: the minute, and "ended" or "no data".</summary>
        public List<string> Sounds { get; } = [];
        int minute;

        public Night(int from)
        {
            minute = from - 1;
            End = (long)Clock.Now.TimeIntervalSince1970 - minute * 60L;
            C = Opened();
        }

        AlertController Opened()
        {
            var c = new AlertController(new(), Clock, store, Notifier, wake);
            c.SourceStarted("a");
            return c;
        }

        /// <summary>The app is closed until <paramref name="to"/>, and opens again.</summary>
        public void Closed(int to)
        {
            C.Stop();
            Clock.Advance((to - 1 - minute) * 60);
            minute = to - 1;
            C = Opened();
        }

        /// <summary><paramref name="reads"/>(minute): a new reading comes, dated <paramref name="ahead"/> s after this PC's
        /// clock.</summary>
        public void Walk(int to, Func<int, bool> reads, double ahead = 0)
        {
            while (minute < to)
            {
                minute++;
                Clock.Advance(60);
                var (posts, ended) = (Notifier.Posts.Count, Notifier.EndedCalls.Count);
                var start = End - 15 * 86_400;
                C.Sensor(new(
                    DateTimeOffset.FromUnixTimeSeconds(start), DateTimeOffset.FromUnixTimeSeconds(End),
                    DateTimeOffset.FromUnixTimeSeconds(start + 3600), new SensorWindow.Word.Asked(Clock.Now)));
                if (reads(minute)) C.Reading(new(Clock.Now.AddSeconds(ahead), 120));
                C.SensorEnd(new(End, Start: start, Id: "a", SaidAt: (long)Clock.Now.TimeIntervalSince1970));
                if (wake.At <= Clock.Now) C.Tick();
                if (Notifier.EndedCalls.Skip(ended).Contains(true)) Sounds.Add($"{minute} ended");
                foreach (var _ in Notifier.Posts.Skip(posts).Where(p => p is { Kind: AlertKind.NoData, Sound: true }))
                    Sounds.Add($"{minute} no data");
            }
        }

        /// <summary>It rings at the end, once.</summary>
        public void Ended()
        {
            Walk(0, _ => true);
            Walk(30, _ => false);
            Assert.Equal(["16 ended"], Sounds);
        }

        /// <summary>What a reading of <paramref name="minute"/>, which this PC missed, brings.</summary>
        public void Reads(int minute, int mgdl) =>
            C.Reading(new(DateTimeOffset.FromUnixTimeSeconds(End + minute * 60L), mgdl));

        public void RangTwiceTheLastForItsEnd()
        {
            Assert.Equal(2, Sounds.Count);
            Assert.EndsWith("ended", Sounds[^1], StringComparison.Ordinal);
        }
    }

    /// <summary>The sensor was changed at 10 pm and nobody logged it; its readings are back an hour later and stop past
    /// midnight.</summary>
    [Fact]
    public void ReadingsBackFor50MinutesAndAStopInTheNightRingAgain()
    {
        var n = new Night(-30);
        n.Ended();
        n.Walk(130, m => m >= 80);
        n.Walk(600, _ => false);
        Assert.Equal(["16 ended", "146 ended"], n.Sounds);
    }

    /// <summary>A bad signal: the rings have an end, because an hour after the first reading back <i>No data</i>'s own rules
    /// count.</summary>
    [Fact]
    public void AReadingEvery18MinutesRingsThreeTimesAndTheLastStopWithin20()
    {
        var n = new Night(-30);
        n.Ended();
        n.Walk(751, m => (m - 31) % 18 == 0);
        Assert.Equal(["16 ended", "65 ended", "101 ended"], n.Sounds);
        n.Walk(800, _ => false);
        Assert.Equal(["771 no data"], n.Sounds.Skip(3));
    }

    [Fact]
    public void LessThan15MinutesOfReadingsStayWithoutSound()
    {
        var n = new Night(-30);
        n.Ended();
        n.Walk(54, m => m >= 40);
        n.Walk(300, _ => false);
        Assert.Equal(["16 ended"], n.Sounds);
        Assert.False(n.Notifier.EndedCalls[^1]);
    }

    /// <summary>Closed before the readings came back, it opens once they have stopped.</summary>
    [Fact]
    public void ReadingsThatThisPCMissedCount()
    {
        var n = new Night(-30);
        n.Ended();
        n.Closed(340);
        n.Reads(300, 118);
        n.Walk(400, _ => false);
        n.RangTwiceTheLastForItsEnd();
    }

    /// <summary>What was missed comes at once, the oldest hour first, and the sensor still sends.</summary>
    [Fact]
    public void MissedHoursThatArriveOldestFirstRingNothing()
    {
        var n = new Night(-30);
        n.Ended();
        n.Walk(299, _ => false);
        var was = n.Notifier.EndedCalls.Count;
        foreach (var m in new[] { 119, 179, 239, 299 })
        {
            n.Reads(m, 120);
            n.C.SensorEnd(new(
                n.End, Start: n.End - 15 * 86_400, Id: "a", SaidAt: (long)n.Clock.Now.TimeIntervalSince1970 + 1));
        }
        Assert.Equal([null], n.Notifier.EndedCalls.Skip(was));
    }

    [Fact]
    public void ReadingsBackADayPastTheEndRingNothing()
    {
        var n = new Night(-30);
        n.Walk(23 * 60, _ => true);
        n.Walk(25 * 60, _ => false);
        var was = n.Sounds.ToList();
        n.Walk(25 * 60 + 5, _ => true);
        Assert.Equal(was, n.Sounds);
    }

    /// <summary>It rang while the clock was 3 h ahead. Put right, the readings that this PC then misses still count from
    /// that ring.</summary>
    [Fact]
    public void AClockPutRightAfterTheRingHidesNoLaterStop()
    {
        var n = new Night(180);
        n.Walk(180, _ => true);
        n.Walk(196, _ => false);
        Assert.Equal(["196 ended"], n.Sounds);
        n.Clock.SetForward(-3 * 3600);
        n.Walk(197, _ => false);
        n.Closed(317);
        n.Reads(80, 118);
        n.Walk(340, _ => false);
        n.RangTwiceTheLastForItsEnd();
    }

    /// <summary>The same, put right while Sukrara was closed. It then missed readings, cut off, that stopped 40 min after it
    /// opened.</summary>
    [Fact]
    public void AClockPutRightWhileClosedHidesNoLaterStop()
    {
        var n = new Night(180);
        n.Walk(180, _ => true);
        n.Walk(196, _ => false);
        Assert.Equal(["196 ended"], n.Sounds);
        n.C.Stop();
        n.Clock.SetForward(-3 * 3600);
        n.Closed(200);
        n.Walk(260, _ => false);
        Assert.Equal(["196 ended"], n.Sounds);
        n.Reads(60, 118);
        n.Walk(300, _ => false);
        n.RangTwiceTheLastForItsEnd();
    }

    /// <summary>The clock goes back 3 h, and the readings keep the source's own time: they count as taken now, and age from
    /// there.</summary>
    [Fact]
    public void AClockSetBackPutsNothingOff()
    {
        var n = new Night(300);
        n.Walk(310, _ => true);
        n.Clock.SetForward(-3 * 3600);
        n.Walk(500, m => m <= 315, ahead: 3 * 3600);
        Assert.Equal(["331 ended"], n.Sounds);
    }

    /// <summary>Whatever happens to a PC that has read a sensor (its end passes, the source answers or not, another
    /// sensor's readings come and go, sleeps, new starts): 45 minutes awake without a reading, and one of the two has
    /// sounded since the last one, or <i>No data</i> in the last hour (its repeat). But for what SPEC §10 leaves silent: it
    /// rang, and readings came back for less than 15 min. Some come while the PC is off, and it gets the last one on
    /// opening. Android walks the same (<c>SensorEndedRuntimeTest</c>); on the Mac it is in
    /// <c>NoDataAlarmTests</c>.</summary>
    [Theory, MemberData(nameof(Seeds))]
    public void NoDataAndSensorEndedAreNeverBothQuiet(ulong seed)
    {
        var rng = new Steps(seed);
        var (clock, kept, notifier, wake) =
            (new FakeClock(steady: true), new MemoryAlertStore(), new RecordingNotifier(), new RecordingWake());
        long Now() => (long)clock.Now.TimeIntervalSince1970;
        static DateTimeOffset At(long s) => DateTimeOffset.FromUnixTimeSeconds(s);
        AlertController Open() => new(new(), clock, kept, notifier, wake);
        var end = Now() + rng.Pick(20) * 1800;
        var c = Open();
        var (started, told, quiet) = (Now(), false, 0);
        DateTimeOffset? said = null;
        // the last reading, when *Sensor ended* last rang, and the first reading back since (null = none)
        var last = Now();
        long? rang = null, back = null;
        var missed = false;
        var (ended, posts, noDataAt) = (0, 0, 0L);
        var log = new List<string>();
        void Says()
        {
            c.Sensor(new(
                At(end - 15 * 86_400), At(end), At(end - 14 * 86_400), new SensorWindow.Word.Asked(said)));
            c.SensorEnd(new(
                end, SourceStart: started, Start: end - 15 * 86_400, Id: "a", SaidAt: (long?)said?.TimeIntervalSince1970));
        }
        c.SourceStarted("a");
        c.Reading(new(clock.Now, 120));
        Says();
        for (var step = 0; step < 60; step++)
        {
            var (reads, answers) = (rng.Pick(4) == 0, rng.Pick(3) > 0);
            switch (rng.Pick(6))
            {
                case 0:
                    var slept = rng.Pick(20) * 3600 + 600;
                    log.Add($"sleep {slept / 60}");
                    clock.Sleep(slept);
                    c.Tick();
                    (started, quiet) = (Now(), 0);
                    break;
                case 1:
                    log.Add("new start");
                    c.Stop();
                    var (closed, from) = (rng.Pick(16) * 3600 + 5, Now());
                    clock.Advance(closed);
                    c = Open();
                    (started, said, quiet) = (Now(), null, 0);
                    Says();
                    c.SourceStarted("a");
                    if (rng.Pick(3) == 0)
                    {
                        // until it sees one come, how long they were back counts from the ring
                        var ago = rng.Pick(closed);
                        last = from + closed - ago;
                        log.Add($"missed until {(last - end) / 60}");
                        if (back == null || missed) (back, missed) = ago > 900 ? (rang, true) : (last, false);
                        told = false;
                        c.Reading(new(At(last), 120));
                    }
                    break;
            }
            var minutes = rng.Pick(70) + 1;
            log.Add($"{minutes} min{(reads ? ", reads" : "")}{(answers ? ", answers" : "")} ({(Now() - end) / 60})");
            for (var m = 0; m < minutes; m++)
            {
                clock.Advance(60);
                quiet++;
                if (answers || reads) said = clock.Now;
                if (reads)
                {
                    if (back == null || missed) (back, missed) = (Now(), false);
                    last = Now();
                    c.Reading(new(clock.Now, 120));
                    (quiet, told) = (0, false);
                }
                Says();
                if (wake.At <= clock.Now) c.Tick();
                // only what sounds has told
                if (notifier.EndedCalls.Skip(ended).Contains(true))
                    (rang, back, missed, told) = (Now(), null, false, true);
                ended = notifier.EndedCalls.Count;
                var all = notifier.Posts;
                if (all.Skip(posts).Any(p => p is { Kind: AlertKind.NoData, Sound: true })) noDataAt = Now();
                posts = all.Count;
                if (Now() - noDataAt < 3600) told = true;
                var brief = rang != null && last - back < 900 && last - end <= 86_400;
                Assert.True(
                    quiet < 45 || told || brief,
                    $"both quiet, seed {seed}: {string.Join("; ", log.TakeLast(8))}");
            }
        }
    }

    public static TheoryData<ulong> Seeds => [.. Enumerable.Range(1, 150).Select(i => (ulong)i)];

    /// <summary>SplitMix64: the same walks on every platform.</summary>
    sealed class Steps(ulong state)
    {
        /// <summary>0 to <paramref name="n"/> - 1.</summary>
        public int Pick(int n)
        {
            unchecked
            {
                state += 0x9E37_79B9_7F4A_7C15;
                var z = state;
                z = (z ^ (z >> 30)) * 0xBF58_476D_1CE4_E5B9;
                z = (z ^ (z >> 27)) * 0x94D0_49BB_1331_11EB;
                return (int)((z ^ (z >> 31)) % (ulong)n);
            }
        }
    }
}
