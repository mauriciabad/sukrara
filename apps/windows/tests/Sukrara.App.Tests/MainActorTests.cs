// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.App.Tests;

public class MainActorTests
{
    [Fact]
    public Task WorkBeginsInALaterTurnOfTheUIThread() => MainThread.Run(async () =>
    {
        var (began, thread) = (false, Environment.CurrentManagedThreadId);
        var work = MainActor.Start(async () =>
        {
            began = true;
            await Task.Delay(1);
            Assert.Equal(thread, Environment.CurrentManagedThreadId);
        });
        Assert.False(began); // never inside the change that asked for it
        await work.Done;
        Assert.True(began);
    });

    [Fact]
    public Task CalledOffItEndsWithoutAWord() => MainThread.Run(async () =>
    {
        var work = MainActor.Start(stop => Task.Delay(Timeout.Infinite, stop));
        await Task.Yield();
        work.Cancel();
        await work.Done;
        Assert.True(work.IsCancelled);
    });

    /// <summary>On the UI thread an exception ends the app, which records it and is started again; here it fails the
    /// test that runs it.</summary>
    [Fact]
    public async Task AnErrorIsNeverLost()
    {
        var error = await Assert.ThrowsAsync<InvalidOperationException>(() => MainThread.Run(async () =>
        {
            await MainActor.Start(() => throw new InvalidOperationException("lost?")).Done;
            await Task.Yield();
        }));
        Assert.Equal("lost?", error.Message);
    }

    [Fact]
    public void OnlyTheUIThreadStartsIt() =>
        Assert.Throws<InvalidOperationException>(() => MainActor.Start(() => Task.CompletedTask));
}
