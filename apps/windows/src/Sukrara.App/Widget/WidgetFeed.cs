// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Threading.Channels;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Hands the card's data to the widgets (WidgetFeed.swift): every change of what they show, for as long as their
/// program listens (<see cref="WidgetPipe"/>), which it does only while Windows' board is open. Nobody listens: nothing is
/// made. The Mac's <c>WidgetReloadPolicy</c> has no twin: it spares WidgetKit's reloads, which are counted, and here nothing is
/// drawn while nobody looks. Only the packaged version makes one (<see cref="Service.WidgetFeed"/>).</summary>
/// <param name="pipe">Its name (<see cref="WidgetPipe.Name"/>).</param>
sealed class WidgetFeed(string pipe) : IDisposable
{
    static readonly Log log = new("widget");

    readonly CancellationTokenSource stop = new();
    /// <summary>Who listens, with what each was told last. Only on the UI thread.</summary>
    readonly Dictionary<Channel<WidgetSnapshot>, WidgetSnapshot?> listeners = [];

    /// <summary>From now on the widgets show what <paramref name="model"/> shows. Once, on the UI thread.</summary>
    public void Follow(AppModel model)
    {
        var ui = SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");
        model.Changed += () => Tell(model);
        void Listens(Channel<WidgetSnapshot> channel, CancellationToken gone)
        {
            ui.Post(_ => AppDelegate.Attempt("the widgets weren't told", () =>
            {
                if (gone.IsCancellationRequested) return;
                listeners[channel] = null;
                Tell(model);
            }), null);
            gone.Register(() => ui.Post(_ => listeners.Remove(channel), null));
        }
        _ = Serve(Listens);
    }

    async Task Serve(Action<Channel<WidgetSnapshot>, CancellationToken> listens)
    {
        try { await WidgetPipe.Serve(pipe, listens, stop.Token).ConfigureAwait(false); }
        catch (OperationCanceledException) { }
        // the alerts go on; the widgets say to open Sukrara
        catch (Exception e) { log.Error("no widgets until Sukrara is opened again", e); }
    }

    void Tell(AppModel model)
    {
        if (listeners.Count == 0) return;
        var snapshot = model.WidgetSnapshot;
        foreach (var (channel, told) in listeners.ToList())
        {
            if (told != null && Same(told, snapshot)) continue;
            listeners[channel] = snapshot;
            channel.Writer.TryWrite(snapshot);
        }
    }

    /// <summary>The same card but for the time it was taken at: the widgets age it by themselves.</summary>
    static bool Same(WidgetSnapshot a, WidgetSnapshot b) =>
        a with { WrittenAt = b.WrittenAt, Data = a.Data with { Now = b.Data.Now, Slots = b.Data.Slots } } == b;

    public void Dispose() => stop.Cancel();
}
