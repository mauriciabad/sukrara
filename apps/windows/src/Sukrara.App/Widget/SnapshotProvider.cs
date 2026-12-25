// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>One moment of a widget: the app's snapshot as it looks at <paramref name="Date"/> (null = nothing to show: "Open
/// Sukrara").</summary>
sealed record SnapshotEntry(DateTimeOffset Date, WidgetSnapshot? Snapshot)
{
    /// <summary>The card's data aged to this entry's date, so the renderer decides late / struck / hidden from the real age.
    /// </summary>
    public CardData? Data => Snapshot?.DataAt(Date);
}

/// <summary>What the widgets show now (SnapshotProvider.swift): the snapshot the running Sukrara tells, and nothing else: no
/// network, no file, no fallback. While no Sukrara runs, or it speaks another format, there is no snapshot, never a guessed or a
/// kept value. The Mac gives its system a timeline of cards ahead; Windows' board takes only the card of now, so
/// <see cref="Entry"/> is asked again and again while the board is open, and changes at every moment of
/// <see cref="WidgetTimeline"/>. Callable from any thread.</summary>
/// <param name="source">What Sukrara tells, from the moment it is read on; null = no Sukrara runs (<see cref="WidgetPipe"/>).
/// </param>
sealed class SnapshotProvider(Func<CancellationToken, IAsyncEnumerable<WidgetSnapshot?>> source, TimeSource clock)
{
    static readonly Log log = new("widget");

    readonly Lock guard = new();
    CancellationTokenSource? listening;
    /// <summary>What was heard last, and when its card changes next by itself (epoch s); null = nothing was yet.</summary>
    SnapshotEntry? entry;
    double? next;

    /// <summary>Something new was heard.</summary>
    public event Action? Changed;

    /// <summary>From now on Sukrara is listened to.</summary>
    public void Start()
    {
        lock (guard)
        {
            if (listening != null) return;
            listening = new CancellationTokenSource();
            var stop = listening.Token;
            _ = Task.Run(() => Listen(stop), CancellationToken.None);
        }
    }

    /// <summary>The board is closed: nothing is listened to, and what was heard is forgotten. An old snapshot is never where the
    /// next look begins.</summary>
    public void Stop()
    {
        lock (guard)
        {
            listening?.Cancel();
            (listening, entry, next) = (null, null, null);
        }
    }

    async Task Listen(CancellationToken stop)
    {
        try
        {
            await foreach (var heard in source(stop)) Hear(heard, stop);
        }
        catch (OperationCanceledException) { }
        catch (Exception e)
        {
            log.Error("Sukrara can't be listened to", e);
            Hear(null, stop);
        }
    }

    void Hear(WidgetSnapshot? heard, CancellationToken stop)
    {
        lock (guard)
        {
            // a late word of what was stopped; still no Sukrara: the same card
            if (stop.IsCancellationRequested || heard is null && entry is { Snapshot: null }) return;
            Take(heard);
        }
        Changed?.Invoke();
    }

    /// <summary>The card of now; null = Sukrara hasn't said anything yet. The same object as long as the card doesn't
    /// change.</summary>
    public SnapshotEntry? Entry
    {
        get
        {
            lock (guard)
            {
                var now = clock.Now;
                // its next change has come, or the clock was set back
                if (entry is { } e && (next <= now.TimeIntervalSince1970 || now < e.Date)) Take(e.Snapshot);
                return entry;
            }
        }
    }

    void Take(WidgetSnapshot? snapshot)
    {
        entry = new SnapshotEntry(clock.Now, snapshot);
        next = WidgetTimeline.Dates(snapshot, entry.Date) is [_, var then, ..] ? then.TimeIntervalSince1970 : null;
    }
}
