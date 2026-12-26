// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core.Tests;

public class SubscribersTests
{
    static async Task<List<int>> Take(IAsyncEnumerable<int> stream, int n)
    {
        var got = new List<int>();
        await foreach (var x in stream)
        {
            got.Add(x);
            if (got.Count == n) break;
        }
        return got;
    }

    [Fact]
    public async Task ASubscriberGetsTheLastValueThenEveryNextOne()
    {
        var s = new Subscribers<int>();
        s.Yield(1);
        s.Yield(2);
        var stream = s.Stream(TestContext.Current.CancellationToken);
        // said before the first read: not lost
        s.Yield(3);
        s.Yield(4);
        Assert.Equal([2, 3, 4], await Take(stream, 3));
    }

    [Fact]
    public async Task NewestOnlySkipsWhatASlowOneMissedNeverTheNewest()
    {
        var s = new Subscribers<int>(newestOnly: true);
        var stream = s.Stream(TestContext.Current.CancellationToken);
        for (var i = 1; i <= 50; i++) s.Yield(i);
        Assert.Equal([50], await Take(stream, 1));
    }

    [Fact]
    public async Task FinishEndsEveryStreamOnceItIsRead()
    {
        var s = new Subscribers<int>();
        var stream = s.Stream(TestContext.Current.CancellationToken);
        s.Yield(1);
        s.Finish();
        Assert.Equal([1], await Take(stream, 9));
        // a later one starts anew: nothing of before
        var later = s.Stream(TestContext.Current.CancellationToken);
        s.Yield(7);
        Assert.Equal([7], await Take(later, 1));
    }

    [Fact]
    public async Task AStoppedSubscriberLeavesQuietly()
    {
        var s = new Subscribers<int>();
        using var stop = new CancellationTokenSource();
        var stream = s.Stream(stop.Token);
        stop.Cancel();
        s.Yield(1);
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => Take(stream, 1));
    }
}
