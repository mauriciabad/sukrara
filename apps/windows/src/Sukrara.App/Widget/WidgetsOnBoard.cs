// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Sukrara's widgets on Windows' board: what each shows, and when. The Mac's system does this part itself, from a
/// timeline.
/// <para><b>A number is on the board only while the board is open and Sukrara answers.</b> The board keeps the last card it was
/// given, also when this process and Sukrara have ended or the PC has slept, and shows it first when it opens again. So a
/// widget that isn't looked at rests on a card without a number, and one that is ages with
/// <see cref="SnapshotProvider"/>.</para>
/// What the board calls only notes what is asked, on any thread; the one loop (<see cref="Run"/>) draws and shows, so no call
/// of Windows' waits for a drawing.</summary>
/// <param name="open">Opens a link of Sukrara's in the app.</param>
sealed class WidgetsOnBoard(WidgetBoard board, SnapshotProvider snapshots, Action<string> open)
{
    static readonly Log log = new("widget");

    /// <summary>How often (s) an open board's cards are looked at. Short: .NET's timers stand still while the PC sleeps, so this
    /// is also how long an old card can stay after it wakes.</summary>
    internal const double Step = 2;
    /// <summary>How long (s) until a resting card the board refused is tried again.</summary>
    internal const double Again = 10;

    sealed class OnBoard(PlacedWidget widget)
    {
        public PlacedWidget Widget { get; set; } = widget;
        /// <summary>What the board took last; null = nothing yet, or it isn't known.</summary>
        public (WidgetSize Size, SnapshotEntry? Entry)? Shown { get; set; }
    }

    readonly Lock guard = new();
    readonly Dictionary<string, OnBoard> widgets = new(StringComparer.Ordinal);
    readonly SemaphoreSlim something = new(0, 1);

    /// <summary>Takes up what is on the board from before this process: whatever one was showing, it rests, or shows what it is to
    /// show now.</summary>
    public void Start()
    {
        snapshots.Changed += Wake;
        foreach (var widget in board.Placed) Placed(widget);
    }

    /// <summary>No widget is on the board: this program has nothing to do.</summary>
    public bool Empty
    {
        get { lock (guard) return widgets.Count == 0; }
    }

    // MARK: what the board says

    /// <summary>A widget is there, new or as it is now: its size, and whether somebody looks at it.</summary>
    public void Placed(PlacedWidget widget) => Note(() =>
    {
        if (widgets.TryGetValue(widget.Id, out var known)) known.Widget = widget;
        else widgets[widget.Id] = new OnBoard(widget);
    });

    /// <summary>The board is closed.</summary>
    public void Deactivated(string id) => Note(() =>
    {
        if (widgets.TryGetValue(id, out var known)) known.Widget = known.Widget with { Active = false };
    });

    public void Removed(string id) => Note(() => widgets.Remove(id));

    public void Clicked(string verb)
    {
        if (verb == WidgetEntryView.Open) open(SukraraIDs.Link.Panel);
    }

    void Note(Action change)
    {
        lock (guard)
        {
            change();
            // listened to only while somebody looks
            if (widgets.Values.Any(w => w.Widget.Active)) snapshots.Start();
            else snapshots.Stop();
        }
        Wake();
    }

    void Wake()
    {
        try { something.Release(); }
        catch (SemaphoreFullException) { } // it is awake already
    }

    // MARK: what the board shows

    /// <summary>Shows each widget what it is to show now, until <paramref name="stop"/>; then all of them rest.</summary>
    public async Task Run(CancellationToken stop)
    {
        try
        {
            while (true)
            {
                var wait = Refresh();
                await something.WaitAsync(wait is { } s ? TimeSpan.FromSeconds(s) : Timeout.InfiniteTimeSpan, stop);
            }
        }
        catch (OperationCanceledException) { }
        finally { Rest(); }
    }

    /// <summary>This program ends: no number stays behind.</summary>
    public void Rest()
    {
        Note(() =>
        {
            foreach (var w in widgets.Values) w.Widget = w.Widget with { Active = false };
        });
        Refresh();
    }

    /// <summary>Shows what changed since the last time. Returns when to look again (s); null = once something is said.</summary>
    internal double? Refresh()
    {
        OnBoard[] all;
        lock (guard) all = [.. widgets.Values];
        var refused = false;
        foreach (var w in all)
        {
            PlacedWidget widget;
            lock (guard) widget = w.Widget;
            var entry = widget.Active ? snapshots.Entry : null;
            // the entry is the same object until its card changes
            if (w.Shown is { } shown && shown.Size == widget.Size && ReferenceEquals(shown.Entry, entry)) continue;
            try
            {
                board.Show(widget.Id, Drawn(widget, entry));
                w.Shown = (widget.Size, entry);
            }
            // one the board doesn't take costs neither the others nor this program
            catch (Exception e)
            {
                log.Error($"the board didn't take the {widget.Kind} widget", e);
                w.Shown = null;
                refused = true;
            }
        }
        lock (guard) return widgets.Values.Any(w => w.Widget.Active) ? Step : refused ? Again : null;
    }

    /// <summary>A card that can't be drawn mustn't leave the one before it there: it says to open Sukrara.</summary>
    static WidgetCard Drawn(PlacedWidget widget, SnapshotEntry? entry)
    {
        try { return WidgetEntryView.Card(widget.Kind, widget.Size, entry); }
        catch (Exception e)
        {
            log.Error($"the {widget.Kind} widget can't be drawn", e);
            return WidgetEntryView.Card(widget.Kind, widget.Size, new SnapshotEntry(default, null));
        }
    }
}
