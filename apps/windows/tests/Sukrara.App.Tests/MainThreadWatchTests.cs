// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Concurrent;
using Sukrara.Core;

namespace Sukrara.App.Tests;

public class MainThreadWatchTests
{
    /// <summary>A UI thread that does its work only when told to.</summary>
    sealed class Queue : SynchronizationContext
    {
        readonly ConcurrentQueue<Action> waiting = [];
        public override void Post(SendOrPostCallback d, object? state) => waiting.Enqueue(() => d(state));
        public int Count => waiting.Count;
        public void Work() { while (waiting.TryDequeue(out var one)) one(); }
    }

    sealed class Rig : IDisposable
    {
        public readonly Queue Ui = new();
        public readonly ConcurrentQueue<Exception> Stopped = [];
        readonly SemaphoreSlim wakes = new(0), waits = new(0);
        readonly MainThreadWatch watch;

        public Rig() => watch = new(Ui, Stopped.Enqueue, async (seconds, stop) =>
        {
            Assert.Equal(MainThreadWatch.Look, seconds);
            waits.Release();
            await wakes.WaitAsync(stop);
        });

        /// <summary>One look more, once the one before is over.</summary>
        public async Task Look()
        {
            Assert.True(await waits.WaitAsync(TimeSpan.FromSeconds(20)));
            wakes.Release();
        }

        /// <summary>It waits for its next look.</summary>
        public async Task Waits()
        {
            Assert.True(await waits.WaitAsync(TimeSpan.FromSeconds(20)));
            waits.Release();
        }

        public void Dispose() => watch.Dispose();
    }

    [Fact]
    public async Task AThreadThatTakesNoWorkIsToldOnce()
    {
        using var rig = new Rig();
        for (var i = 0; i < MainThreadWatch.Most - 1; i++) await rig.Look();
        await rig.Waits();
        Assert.Empty(rig.Stopped);
        await rig.Look();
        for (var i = 0; i < 200 && rig.Stopped.IsEmpty; i++) await Task.Delay(20, TestContext.Current.CancellationToken);
        Assert.Contains("120 s", Assert.Single(rig.Stopped).Message);
        // one question at a time: a slow thread isn't buried in them
        Assert.Equal(1, rig.Ui.Count);
    }

    /// <summary>Also one that answers just in time, over and over.</summary>
    [Fact]
    public async Task ASlowThreadIsLeftAlone()
    {
        using var rig = new Rig();
        for (var round = 0; round < 4; round++)
        {
            for (var i = 0; i < MainThreadWatch.Most - 1; i++) await rig.Look();
            await rig.Waits();
            rig.Ui.Work();
            await rig.Look();
        }
        await rig.Waits();
        Assert.Empty(rig.Stopped);
    }

    /// <summary>One that stops again after every start is a loop like any crash: opened a few times, then given up with a word to the
    /// person, not opened again every two minutes for a whole night.</summary>
    [Fact]
    public void AHangAfterEachStartIsGivenUp()
    {
        const double runs = MainThreadWatch.Look * MainThreadWatch.Most;
        Assert.Equal(AppEnd.Fault, AppEnd.Of(unchecked((int)0x80131623), saidQuit: false, wroteCrash: true));
        var (step, before, opened) = (default(RestartRule.Step), 0, 0);
        while (step is not RestartRule.Step.GiveUp && opened < 20)
            ((step, before), opened) = (RestartRule.Next(AppEnd.Fault, before, runs), opened + 1);
        Assert.Equal(RestartRule.Waits.Count + 1, opened);
    }

    [Fact]
    public async Task ClosedItLooksNoMore()
    {
        var rig = new Rig();
        await rig.Waits();
        rig.Dispose();
        await Task.Delay(100, TestContext.Current.CancellationToken);
        Assert.Empty(rig.Stopped);
    }
}
