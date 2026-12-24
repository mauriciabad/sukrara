// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core.Tests;

public class ActorTests
{
    sealed class Counter : Actor
    {
        int inside, count;
        public int Most;
        public List<string> Order { get; } = [];

        public Task Add() => On(() =>
        {
            Most = Math.Max(Most, ++inside);
            var c = count;
            Thread.SpinWait(200);
            count = c + 1;
            inside--;
        });

        public Task<int> Count() => On(() => count);

        public Task Slow(Task until) => On(async () =>
        {
            Order.Add("slow starts");
            await until;
            // back on the actor, not on the thread that ended the wait
            Most = Math.Max(Most, ++inside);
            Order.Add("slow ends");
            inside--;
        });

        public Task Quick() => On(() => Order.Add("quick"));
    }

    [Fact]
    public async Task ItsCodeNeverRunsAtOnceWithItself()
    {
        var c = new Counter();
        await Task.WhenAll(Enumerable.Range(0, 400).Select(_ => Task.Run(c.Add)));
        Assert.Equal(400, await c.Count());
        Assert.Equal(1, c.Most);
    }

    [Fact]
    public async Task WhileItWaitsAnotherCallComesIn()
    {
        var c = new Counter();
        var gate = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var slow = c.Slow(gate.Task);
        await c.Quick();
        gate.SetResult();
        await slow;
        Assert.Equal(["slow starts", "quick", "slow ends"], c.Order);
        Assert.Equal(1, c.Most);
    }

    [Fact]
    public async Task AnErrorReachesTheCaller() =>
        await Assert.ThrowsAsync<InvalidOperationException>(() => new Failing().Go());

    sealed class Failing : Actor
    {
        public Task Go() => On(async () => { await Task.Yield(); throw new InvalidOperationException(); });
    }
}
