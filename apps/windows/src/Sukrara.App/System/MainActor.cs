// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.ExceptionServices;

namespace Sukrara.App;

/// <summary>Swift's main actor for what the app starts and doesn't wait for: everything of the model, the alerts and
/// the windows runs on the UI thread, one turn at a time.</summary>
static class MainActor
{
    /// <summary>Swift's <c>Task { … }</c>: <paramref name="body"/> begins in a later turn of the UI thread, never
    /// inside the change that asked for it, and its token says when it was called off. An exception in it isn't lost in
    /// a task nobody waits for (a dead feed would look like no readings): it is thrown on the UI thread, where the app
    /// records it, ends and is started again (<c>StopKeeper</c>).</summary>
    public static MainTask Start(Func<CancellationToken, Task> body) =>
        new(body, SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread"));

    /// <summary>The same for work that is never called off.</summary>
    public static MainTask Start(Func<Task> body) => Start(_ => body());
}

/// <summary>Work started with <see cref="MainActor.Start(Func{CancellationToken, Task})"/>.</summary>
sealed class MainTask
{
    readonly CancellationTokenSource cancel = new();

    internal MainTask(Func<CancellationToken, Task> body, SynchronizationContext ui) => Done = Run(body, ui);

    /// <summary>Completes once the work has ended: finished, called off or failed (Swift's <c>await task.value</c>). It
    /// never throws, so what waits its turn after it always gets it.</summary>
    public Task Done { get; }

    public bool IsCancelled => cancel.IsCancellationRequested;

    /// <summary>Calls it off: it ends at its next wait.</summary>
    public void Cancel() => cancel.Cancel();

    async Task Run(Func<CancellationToken, Task> body, SynchronizationContext ui)
    {
        await Task.Yield();
        try { await body(cancel.Token); }
        catch (OperationCanceledException) when (IsCancelled) { }
        catch (Exception e)
        {
            var failure = ExceptionDispatchInfo.Capture(e);
            ui.Post(_ => failure.Throw(), null);
        }
    }
}
