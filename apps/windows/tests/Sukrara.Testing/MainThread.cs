// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Concurrent;
using System.Runtime.ExceptionServices;

namespace Sukrara.Testing;

/// <summary>The app's UI thread for a test (the Mac's <c>@MainActor @Test</c>): one thread whose
/// <see cref="SynchronizationContext"/> brings every <c>await</c> back to it, as the running app's does. For everything
/// used on the UI thread: <c>[Fact] public Task X() => MainThread.Run(async () => { … });</c></summary>
public sealed class MainThread : SynchronizationContext
{
    readonly BlockingCollection<(SendOrPostCallback Body, object? State)> turns = [];
    readonly Thread thread;

    MainThread(Action body) => thread = new Thread(() => body()) { IsBackground = true, Name = "MainThread" };

    /// <summary>Runs <paramref name="test"/> on a UI thread of its own. An exception in anything posted to that thread
    /// fails the test, as it ends the app.</summary>
    public static Task Run(Func<Task> test)
    {
        var done = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        MainThread main = null!;
        main = new MainThread(() =>
        {
            try
            {
                main.Loop(test);
                done.SetResult();
            }
            catch (Exception e) { done.SetException(e); }
        });
        main.thread.Start();
        return done.Task;
    }

    /// <summary>The same for a test that awaits nothing.</summary>
    public static Task Run(Action test) => Run(() =>
    {
        test();
        return Task.CompletedTask;
    });

    void Loop(Func<Task> test)
    {
        SetSynchronizationContext(this);
        var running = test();
        // the last turn: what is still posted after the test is nobody's
        running.ContinueWith(
            _ => turns.CompleteAdding(), CancellationToken.None, TaskContinuationOptions.None, TaskScheduler.Default);
        foreach (var (body, state) in turns.GetConsumingEnumerable())
        {
            body(state);
            if (running.IsCompleted) break;
        }
        if (running.Exception is { InnerException: { } e }) ExceptionDispatchInfo.Throw(e);
        running.GetAwaiter().GetResult();
    }

    public override void Post(SendOrPostCallback d, object? state)
    {
        try { turns.Add((d, state)); }
        catch (InvalidOperationException) { /* the test is over: nobody listens any more */ }
    }

    public override void Send(SendOrPostCallback d, object? state)
    {
        if (Thread.CurrentThread != thread) throw new NotSupportedException("post to the UI thread, never wait for it");
        d(state);
    }

    public override SynchronizationContext CreateCopy() => this;

    /// <summary>For at least 30 s: a computer with other work to do takes its time, and one that waits in vain fails either
    /// way.</summary>
    const int Looks = 3000;

    /// <summary>Lets the app run until <paramref name="condition"/> holds, 30 s at most. It doesn't fail by itself: the
    /// test asserts what it waited for, and says so in its own words.</summary>
    public static async Task Until(Func<bool> condition)
    {
        for (var i = 0; i < Looks && !condition(); i++) await Task.Delay(10);
    }

    /// <summary>The same for a condition an actor answers.</summary>
    public static async Task Until(Func<Task<bool>> condition)
    {
        for (var i = 0; i < Looks && !await condition(); i++) await Task.Delay(10);
    }
}
