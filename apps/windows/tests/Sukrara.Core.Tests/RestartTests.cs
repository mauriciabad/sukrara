// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;
using Step = Sukrara.Core.RestartRule.Step;

namespace Sukrara.Core.Tests;

/// <summary>What happens after Sukrara for Windows ends (#321): <see cref="RestartRule"/> and the files it leaves for
/// the next start.</summary>
public sealed class RestartTests : IDisposable
{
    const int AccessViolation = unchecked((int)0xc0000005), NetError = unchecked((int)0xe0434352);

    readonly StopFiles files = new(Path.Combine(Path.GetTempPath(), "sukrara-stops-" + Guid.NewGuid().ToString("N")));

    public RestartTests() => files.Prepare();

    public void Dispose() => Directory.Delete(files.Directory, recursive: true);

    // MARK: How it ended

    [Fact]
    public void AQuitIsAQuitWhateverHappensAfterIt()
    {
        Assert.Equal(AppEnd.Quit, AppEnd.Of(0, saidQuit: true));
        Assert.Equal(AppEnd.Quit, AppEnd.Of(0, saidQuit: false));
        // a crash or a forced end while it was already quitting (a sign-out that couldn't wait)
        Assert.Equal(AppEnd.Quit, AppEnd.Of(AccessViolation, saidQuit: true, wroteCrash: true));
        Assert.Equal(AppEnd.Quit, AppEnd.Of(1, saidQuit: true));
    }

    [Theory]
    [InlineData(1)]
    [InlineData(-1)]
    [InlineData(unchecked((int)0xc000013a))]
    [InlineData(0x40010004)]
    public void EndedFromOutsideStaysClosed(int code)
    {
        var end = AppEnd.Of(code, saidQuit: false);
        Assert.Equal(AppEnd.Closed, end);
        Assert.Equal((new Step.Stay(), 0), RestartRule.Next(end, 0, 5));
        Assert.Equal((new Step.Stay(), 0), RestartRule.Next(end, 3, 5));
        // it crashed first: its own record says so, whatever ended it then
        Assert.Equal(AppEnd.Fault, AppEnd.Of(code, saidQuit: false, wroteCrash: true));
    }

    [Theory]
    [InlineData(AccessViolation)]
    [InlineData(NetError)]
    [InlineData(unchecked((int)0xc00000fd))]
    [InlineData(unchecked((int)0xc000027b))]
    [InlineData(unchecked((int)0x80131623))]
    [InlineData(3)]
    public void AnEndNobodyAskedForIsAFault(int code) => Assert.Equal(AppEnd.Fault, AppEnd.Of(code, saidQuit: false));

    // MARK: What to do

    [Fact]
    public void ALoopIsTriedAFewTimesThenGivenUp()
    {
        var before = 0;
        var steps = new List<Step>();
        for (var i = 0; i < 5; i++)
        {
            (var step, before) = RestartRule.Next(AppEnd.Fault, before, 3);
            steps.Add(step);
        }
        Assert.Equal<Step>(
            [new Step.Restart(1), new Step.Restart(10), new Step.Restart(60), new Step.Restart(300), new Step.GiveUp()],
            steps);
        Assert.Equal(5, before);
    }

    [Fact]
    public void ARunThatWorkedStartsTheCountAgain()
    {
        Assert.Equal((new Step.Restart(1), 1), RestartRule.Next(AppEnd.Fault, 4, 600));
        Assert.Equal((new Step.GiveUp(), 5), RestartRule.Next(AppEnd.Fault, 4, 599));
        Assert.Equal((new Step.Restart(1), 1), RestartRule.Next(AppEnd.Fault, -1, 1));
    }

    [Fact]
    public void AQuitIsNeverRestarted() => Assert.Equal((new Step.Stay(), 0), RestartRule.Next(AppEnd.Quit, 2, 9999));

    [Fact]
    public void WhatWindowsSaid()
    {
        Assert.Equal("exit 0xc0000005 (access violation)", AppStop.ReasonOf(AccessViolation));
        Assert.Equal("exit 0x3", AppStop.ReasonOf(3));
        Assert.Equal("exit 0xffffffff", AppStop.ReasonOf(-1));
    }

    // MARK: What the panel says

    static readonly DateTimeOffset now = DateTimeOffset.FromUnixTimeSeconds(1_797_000_000);
    static DateTimeOffset Ago(double seconds) => now.AddingTimeInterval(-seconds);
    static AppStop Stop(double ago, double? first = null, int inARow = 1) =>
        new(Ago(ago), Ago(first ?? ago), inARow, "exit 0xc0000005", Restarts: true);

    [Fact]
    public void ACrashIsAlwaysSaid()
    {
        var news = StopNews.After(Stop(3), now, null);
        Assert.Equal(new StopNews(Ago(3), now), news);
        Assert.False(news!.IsGap);
        // a loop counts from its first stop
        var loop = StopNews.After(Stop(3, first: 400, inARow: 4), now, null);
        Assert.Equal(Ago(400), loop!.Stopped);
        Assert.True(loop.IsGap);
        Assert.Null(StopNews.After(null, now, null));
        // the clock set back since
        Assert.Null(StopNews.After(Stop(-50), now, null));
    }

    [Fact]
    public void ClosedFromOutsideIsSaidOnlyAfterAGapInOneSession()
    {
        Assert.Null(StopNews.After(Stop(5, inARow: 0), now, null));
        Assert.NotNull(StopNews.After(Stop(3600, inARow: 0), now, Ago(7200)));
        // ended by the PC shutting down
        Assert.Null(StopNews.After(Stop(3600, inARow: 0), now, Ago(600)));
    }

    [Fact]
    public void ItIsNewsForADay()
    {
        var news = new StopNews(Ago(90), now);
        Assert.True(news.IsNews(now) && news.IsNews(Ago(-86_399)));
        Assert.False(news.IsNews(Ago(-86_400)));
        Assert.False(news.IsNews(Ago(3600)));
    }

    // MARK: The files

    const string About = "app: 0.23.0\npc: X64, Microsoft Windows 10.0.26300\n";

    static string Raw(long at = 1_797_000_000, string offset = "1f0") =>
        $"at: {at}\nup: 42 s\n{About}thread: main\nerror: System.InvalidOperationException 0x80131509\n"
        + $"  at Sukrara.App.AppModel.Tick +0x{offset}\n";

    void Crash(string raw) => File.WriteAllText(files.Raw, raw);

    /// <summary>Written at the very moment somebody looks for it: it is found now or by the next look, never taken away unread.</summary>
    [Fact]
    public async Task AStopWrittenAsItIsLookedForIsNotLost()
    {
        for (var i = 1; i <= 500; i++)
        {
            var mine = Stop(i);
            var looks = Task.Run(() =>
            {
                AppStop? found;
                for (var until = Environment.TickCount64 + 2000; (found = files.TakeStop()) == null && Environment.TickCount64 < until;) { }
                return found;
            });
            Assert.True(files.Save(mine), $"round {i}: not written");
            Assert.True(await looks is { } it && it == mine, $"round {i}: taken away unread");
        }
    }

    [Fact]
    public void AStopIsReadOnce()
    {
        // to the last digit of a date: the helper opens Sukrara only while its own stop still waits
        var mine = new AppStop(DateTimeOffset.Now, DateTimeOffset.Now, 1, "exit 0x3", Restarts: true);
        files.Save(mine);
        Assert.True(files.Holds(mine));
        Assert.False(files.Holds(Stop(3)));
        Assert.Equal(mine, files.TakeStop());
        Assert.Null(files.TakeStop());
        Assert.False(files.Holds(mine));
        File.WriteAllText(Path.Combine(files.Directory, "stop.json"), "{");
        Assert.Null(files.TakeStop());
    }

    /// <summary>Only a file that is gone, or another run's stop, says that Sukrara was opened since.</summary>
    [Fact]
    public void AStopThatCantBeReadStillWaits()
    {
        var file = Path.Combine(files.Directory, "stop.json");
        Assert.True(files.Save(Stop(3)));
        using (new FileStream(file, FileMode.Open, FileAccess.Read, FileShare.None)) Assert.True(files.Holds(Stop(3)));
        File.WriteAllText(file, "{");
        Assert.True(files.Holds(Stop(3)));
        files.Save(Stop(1));
        Assert.False(files.Holds(Stop(3)));
        File.Delete(file);
        Assert.False(files.Holds(Stop(3)));
        Directory.CreateDirectory(file); // nothing can be written there
        Assert.False(files.Save(Stop(3)));
    }

    [Fact]
    public void TheRecordBecomesText()
    {
        Assert.False(files.HasCrash);
        Crash(Raw());
        Assert.True(files.HasCrash);
        files.Collect(Stop(3), "");
        Assert.Equal("crash\nat: 2026-12-11T14:40:00Z\nup: 42 s\napp: 0.23.0\npc: X64, Microsoft Windows 10.0.26300\n"
            + "thread: main\nerror: System.InvalidOperationException 0x80131509\n  at Sukrara.App.AppModel.Tick +0x1f0",
            Assert.Single(files.Crashes).Summary);
        Assert.False(File.Exists(files.Raw));
        files.Collect(null, "");
        Assert.Single(files.Crashes);
    }

    [Fact]
    public void TheSameCrashAgainOnlyCounts()
    {
        foreach (var (i, offset) in new[] { "1", "2", "2", "3", "4", "2" }.Index())
        {
            Crash(Raw(1_797_000_000 + i, offset));
            files.Collect(null, "");
        }
        Assert.Equal([3, 1, 1], files.Crashes.Select(c => c.Times));
        Assert.Equal((Ago(-1), Ago(-5)), (files.Crashes[0].First, files.Crashes[0].At));
    }

    [Theory]
    [InlineData("at: 17970")]
    [InlineData("at: 1797000000\nup: 42 s\napp: 0.2")]
    [InlineData("")]
    public void AFaultNobodyCouldWriteIsKeptToo(string cut)
    {
        Crash(cut);
        Assert.False(files.HasCrash);
        files.Collect(Stop(3), About);
        Assert.Equal([About + "error: exit 0xc0000005"], files.Crashes.Select(c => c.Text));
        // End task isn't a crash
        files.Collect(Stop(3, inARow: 0), About);
        Assert.Single(files.Crashes);
    }

    static Exception Thrown()
    {
        try
        {
            try { throw new FormatException("glucose 112 of Ana"); }
            catch (FormatException e) { throw new InvalidOperationException("112 mg/dL", e); }
        }
        catch (InvalidOperationException e) { return e; }
    }

    /// <summary>What the app writes as it ends is what the next start keeps: the kinds and the functions, never an
    /// error's own words.</summary>
    [Fact]
    public void WhatIsWrittenWhileEndingIsKept()
    {
        using (var record = new CrashRecord(files.Raw, About, new FakeClock(now)))
        {
            record.Write(Thrown(), onMainThread: true);
            record.Write(new TimeoutException(), onMainThread: false); // what follows is the first one's doing
        }
        files.Collect(null, "");
        var crash = Assert.Single(files.Crashes);
        Assert.Equal(now, crash.At);
        Assert.Contains($"{About}thread: main\nerror: System.InvalidOperationException 0x80131509\n  at ", crash.Text);
        Assert.Contains($"  at {typeof(RestartTests)}.{nameof(Thrown)} +0x", crash.Text);
        Assert.Contains("\ncaused by: System.FormatException 0x80131537\n", crash.Text);
        foreach (var never in new[] { "112", "Ana", "TimeoutException" }) Assert.DoesNotContain(never, crash.Text);
    }

    [Fact]
    public void AnErrorItWentOnAfterIsKeptApart()
    {
        for (var i = 0; i < 5; i++) files.Survive(Thrown(), Ago(-i), About);
        Assert.Empty(files.Crashes);
        Assert.Equal(5, Assert.Single(files.Survived).Times);
    }

    /// <summary>A disk that takes nothing: every call goes on as if there were nothing to keep.</summary>
    [Fact]
    public void AFullDiskNeverStopsAStart()
    {
        files.Save(Stop(3));
        DiskFull.Refuse(files.Directory);
        files.Prepare();
        Assert.Equal(Stop(3), files.TakeStop());
        files.Collect(Stop(3), About);
        files.Save(new StopNews(Ago(3), now));
        files.Save((StopNews?)null);
        Assert.Null(files.News);
        DiskFull.Allow(files.Directory);
    }
}
