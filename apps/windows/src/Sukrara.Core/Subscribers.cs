// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.CompilerServices;
using System.Threading.Channels;

namespace Sukrara.Core;

/// <summary>Who listens to what a source says (the continuations of Swift's <c>AsyncStream</c>s): each gets the last
/// value at once, then every next one, or with <paramref name="newestOnly"/> only the newest it hasn't read yet. Safe
/// from any thread.</summary>
public sealed class Subscribers<T>(bool newestOnly = false)
{
    readonly Lock guard = new();
    readonly HashSet<Channel<T>> channels = [];
    (T Value, bool Said) last;

    /// <summary>One subscriber more, from this call on (also before it is first read), until its loop ends, is stopped by
    /// <paramref name="cancel"/> or <see cref="Finish"/>.</summary>
    public IAsyncEnumerable<T> Stream(CancellationToken cancel = default)
    {
        var channel = newestOnly
            ? Channel.CreateBounded<T>(new BoundedChannelOptions(1) { FullMode = BoundedChannelFullMode.DropOldest })
            : Channel.CreateUnbounded<T>();
        lock (guard)
        {
            channels.Add(channel);
            if (last.Said) channel.Writer.TryWrite(last.Value);
        }
        // a subscriber that never reads must not stay for ever
        cancel.Register(() => Leave(channel));
        return Read(channel, cancel);
    }

    async IAsyncEnumerable<T> Read(Channel<T> channel, [EnumeratorCancellation] CancellationToken cancel)
    {
        try
        {
            await foreach (var value in channel.Reader.ReadAllAsync(cancel)) yield return value;
        }
        finally { Leave(channel); }
    }

    void Leave(Channel<T> channel)
    {
        lock (guard) channels.Remove(channel);
    }

    public void Yield(T value)
    {
        lock (guard)
        {
            last = (value, true);
            foreach (var c in channels) c.Writer.TryWrite(value);
        }
    }

    /// <summary>One who comes from now on gets nothing until the next value.</summary>
    public void Forget()
    {
        lock (guard) last = default;
    }

    /// <summary>Ends every stream there is, once what was said is read. One who comes later starts anew.</summary>
    public void Finish()
    {
        lock (guard)
        {
            last = default;
            foreach (var c in channels) c.Writer.TryComplete();
            channels.Clear();
        }
    }
}
