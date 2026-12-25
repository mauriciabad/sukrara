// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The panel's news of a stop (#321), and what a start keeps of the last one. The helper itself is proved with a
/// build of its own (docs/QA.md Q37).</summary>
public sealed class StopKeeperTests : IDisposable
{
    static readonly DateTimeOffset now = DateTimeOffset.FromUnixTimeSeconds(1_797_000_000);

    readonly string directory = Path.Combine(Path.GetTempPath(), "sukrara-keeper-" + Guid.NewGuid().ToString("N"));
    readonly FakeClock clock = new(now);

    public StopKeeperTests() => Directory.CreateDirectory(directory);

    public void Dispose() => Directory.Delete(directory, recursive: true);

    StopFiles Files => new(directory);

    /// <summary>A keeper of an app with no helper beside it: it says so in the log and goes on.</summary>
    StopKeeper Started()
    {
        var keeper = new StopKeeper(directory, Path.Combine(directory, "Sukrara.exe"), StopText.GaveUp, clock);
        keeper.Start("app: 0.1.0\n");
        return keeper;
    }

    [Fact]
    public void TheTextSaysWhetherAlertsMayHaveBeenMissed() => InEnglish(() =>
    {
        var news = new StopNews(now.AddSeconds(-90), now);
        Assert.Equal($"Sukrara stopped at {Clock.Time(news.Stopped)}", StopText.Title(news));
        var back = $"It has worked again since {Clock.Time(now)}.";
        Assert.Equal(back, StopText.Text(news, missed: false));
        Assert.Equal(back + " Alerts may have been missed in between.", StopText.Text(news, missed: true));
        // over midnight both say their day
        var days = new StopNews(now.AddDays(-2), now);
        Assert.Equal($"Sukrara stopped on {Clock.DateTime(days.Stopped)}", StopText.Title(days));
        Assert.Contains(Clock.DateTime(now), StopText.Text(days, missed: false));
    });

    static void InEnglish(Action body)
    {
        var before = CultureInfo.CurrentUICulture;
        CultureInfo.CurrentUICulture = CultureInfo.GetCultureInfo("en-GB");
        try { Clock.WithHour24(true, body); }
        finally { CultureInfo.CurrentUICulture = before; }
    }

    [Fact]
    public void AStartAfterACrashKeepsItAndSaysSoUntilItIsRead()
    {
        Files.Save(new AppStop(now.AddSeconds(-90), now.AddSeconds(-90), 1, "exit 0xc0000005", Restarts: true));
        using (var keeper = Started()) Assert.Equal(new StopNews(now.AddSeconds(-90), now), keeper.News(now));
        Assert.Equal(["app: 0.1.0\nerror: exit 0xc0000005"], Files.Crashes.Select(c => c.Text));
        // opened again since: the stop was taken, its news stays
        clock.Advance(60);
        using var again = Started();
        Assert.Equal(new StopNews(now.AddSeconds(-90), now), again.News(clock.Now));
        Assert.Null(again.News(now.AddDays(1)));
        var changes = 0;
        again.Changed += () => changes++;
        again.CloseNews();
        Assert.Equal(1, changes);
        Assert.Null(again.News(clock.Now));
        Assert.Null(Files.News);
    }

    /// <summary>WinUI tells the app, .NET tells the process: either way the first error is what the next start
    /// keeps.</summary>
    [Fact]
    public void AnErrorThatEndsTheAppIsInTheNextStartsCrashes()
    {
        using (var keeper = Started()) keeper.Crashed(new InvalidOperationException("112 mg/dL"));
        Assert.True(Files.HasCrash);
        using (Started()) { }
        var crash = Assert.Single(Files.Crashes);
        Assert.Contains("app: 0.1.0\nthread: main\nerror: System.InvalidOperationException", crash.Text);
        Assert.DoesNotContain("112", crash.Text);
    }

    [Fact]
    public void AQuitWithoutAHelperIsAQuit()
    {
        using var keeper = Started();
        Assert.False(keeper.Quitting);
        keeper.Quit();
        keeper.Quit();
        Assert.True(keeper.Quitting);
    }

    [Fact]
    public void WindowsSaysWhenThePersonSignedIn() =>
        Assert.InRange(StopKeeper.SignedIn()!.Value, DateTimeOffset.Now.AddYears(-1), DateTimeOffset.Now);
}
