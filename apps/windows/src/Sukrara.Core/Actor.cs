// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>A Swift <c>actor</c>: its code runs one piece at a time and never at once with itself, and at each
/// <c>await</c> another call may come in between, exactly as Swift's actors. Every public member that touches its state
/// goes through <see cref="On(Action)"/> / <see cref="On{T}(Func{Task{T}})"/>; inside, never
/// <c>ConfigureAwait(false)</c> (it would go on outside the actor).</summary>
public abstract class Actor
{
    readonly TaskFactory on = new(
        CancellationToken.None, TaskCreationOptions.DenyChildAttach, TaskContinuationOptions.None,
        new ConcurrentExclusiveSchedulerPair().ExclusiveScheduler);

    protected Task On(Action body) => on.StartNew(body);
    protected Task<T> On<T>(Func<T> body) => on.StartNew(body);
    protected Task On(Func<Task> body) => on.StartNew(body).Unwrap();
    protected Task<T> On<T>(Func<Task<T>> body) => on.StartNew(body).Unwrap();
}
