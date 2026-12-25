// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core.Tests;

/// <summary><see cref="Sleep"/>: the time the PC sleeps counts, whatever Windows' own timers do.</summary>
public class SleepTests
{
    static CancellationToken Stop => TestContext.Current.CancellationToken;

    [Fact]
    public async Task AWaitThatEndedWhileThePcSleptEndsWhenItWakes()
    {
        var now = 1000.0;
        var delays = new List<double>();
        await Sleep.For(3600, () => now, (d, _) =>
        {
            delays.Add(d.TotalSeconds);
            // the PC sleeps for the night during the second delay
            now += delays.Count == 2 ? 8 * 3600 : d.TotalSeconds;
            return Task.CompletedTask;
        }, Stop);
        Assert.Equal([Sleep.Step, Sleep.Step], delays);
    }

    [Fact]
    public async Task AwakeItWaitsAsLongAsAsked()
    {
        var now = 0.0;
        await Sleep.For(40, () => now, (d, _) =>
        {
            now += d.TotalSeconds;
            return Task.CompletedTask;
        }, Stop);
        Assert.Equal(40, now);
    }

    [Fact]
    public async Task AStoppedWaitSaysSo()
    {
        using var stop = CancellationTokenSource.CreateLinkedTokenSource(Stop);
        var wait = Sleep.For(3600, stop.Token);
        await stop.CancelAsync();
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => wait);
    }
}
