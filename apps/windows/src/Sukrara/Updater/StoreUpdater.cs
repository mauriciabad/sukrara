// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>A newer Sukrara in the Microsoft Store.</summary>
/// <param name="Version">null = the Store says that there is one, not which.</param>
sealed record StoreUpdate(Version? Version);

/// <summary>What this PC's Microsoft Store says of Sukrara (<see cref="MicrosoftStore"/>; tests have their own).</summary>
interface StoreShelf
{
    /// <summary>null = there is nothing newer.</summary>
    /// <exception cref="UpdateException">It doesn't answer.</exception>
    Task<StoreUpdate?> Newest(CancellationToken stop);

    /// <summary>Opens Sukrara's page in the Store; false = Windows doesn't.</summary>
    Task<bool> OpenPage();
}

/// <summary>What <see cref="StoreUpdater"/> works with, as <see cref="UpdaterWorld"/>.</summary>
sealed record StoreWorld
{
    public required StoreShelf Shelf { get; init; }
    /// <summary>The version that runs.</summary>
    public required Version Version { get; init; }
    /// <summary>The package's kind of processor, and the PC's Windows.</summary>
    public required string Arch { get; init; }
    public required Version Windows { get; init; }
    /// <summary>For the website's feed, and nothing else (<see cref="UpdateFeed.Cure"/>).</summary>
    public required UpdateDownloads Downloads { get; init; }
    public required string Memory { get; init; }
    public required Func<bool> AlertIsUp { get; init; }
    public required Func<bool> Watches { get; init; }
    public required Func<UpdateNotice?> Notice { get; init; }
    /// <summary>Quits Sukrara, with the widgets' program: while one of the package's runs, the Store can't update it.</summary>
    public required Action Quit { get; init; }
    public required Action<UpdateSession> Show { get; init; }
    public TimeSource Clock { get; init; } = new SystemClock();
    public Func<double, CancellationToken, Task> Sleep { get; init; } = Core.Sleep.For;
}

/// <summary>The updates of the Microsoft Store's version (docs/66, "An update by the Store"). Its manifest has the Store wait for as
/// long as Sukrara runs, which is always, so somebody has to say that one waits and close Sukrara for it: this asks the Store once a
/// day, the panel shows it, and <i>Close and update</i> leaves the notice with Windows, opens Sukrara's page in the Store and quits.
/// The Store downloads, checks and installs; nothing here does. Used on the UI thread.
/// <para>That one matters the Store can't say (<see cref="MicrosoftStore"/>), so once a day it reads the mark in the website's
/// feed.</para></summary>
sealed class StoreUpdater : UpdaterEngine, UpdateSession, IDisposable
{
    static readonly Log log = new("update");

    readonly StoreWorld world;
    UpdateMemory memory;
    /// <summary>What the Store said last in this run, once it <see cref="answered"/>; null = nothing newer.</summary>
    StoreUpdate? has;
    bool answered;
    Updates? updates;
    MainTask? work, schedule, settling;

    public StoreUpdater(StoreWorld world)
    {
        this.world = world;
        memory = StoreFiles.ReadIfPossible(world.Memory) is { } json
            ? StoreFiles.Decode<UpdateMemory>(json) ?? new UpdateMemory() : new UpdateMemory();
    }

    public UpdateStep Step { get; private set; } = new UpdateStep.Idle();
    public event Action? Changed;

    /// <summary>The switches are the Store's own, in its settings.</summary>
    public bool AutomaticallyChecks { get => true; set { } }
    public bool AutomaticallyDownloads { get => false; set { } }

    public void Start(Updates updates)
    {
        this.updates = updates;
        Report();
        settling = MainActor.Start(Settle);
        schedule = MainActor.Start(Schedule);
    }

    public void CheckForUpdates()
    {
        updates?.Attended();
        if (!Step.IsBusy) Work(new UpdateStep.Checking(), async stop =>
            Go(await Ask(stop) is { } update ? new UpdateStep.InTheStore(update.Version) : new UpdateStep.UpToDate()));
        world.Show(this);
    }

    /// <summary><i>Close and update</i>. Not while an alert is up: then it says so, and asks again once there is none.</summary>
    public void Restart()
    {
        if (Step is not UpdateStep.InTheStore { Alerting: false } update) return;
        if (world.AlertIsUp())
        {
            Work(update with { Alerting = true }, async stop =>
            {
                while (world.AlertIsUp()) await world.Sleep(FeedUpdater.Look, stop);
                Go(update);
            });
            return;
        }
        Work(new UpdateStep.Leaving(), async stop =>
        {
            // first: without it nothing would be gained by closing
            if (!await world.Shelf.OpenPage()) throw new UpdateException(UpdateFailure.NoStorePage);
            world.Notice()?.LeaveForTheStore();
            world.Quit();
        });
    }

    /// <summary>The Store installs, and offers no version to skip.</summary>
    public void Install() { }
    public void Skip() { }

    public void Close()
    {
        if (Step is UpdateStep.Leaving) return;
        work?.Cancel();
        Go(new UpdateStep.Idle());
    }

    void Work(UpdateStep step, Func<CancellationToken, Task> body)
    {
        var before = work;
        before?.Cancel();
        Go(step);
        work = MainActor.Start(async stop =>
        {
            if (before != null) await before.Done;
            stop.ThrowIfCancellationRequested();
            try { await body(stop); }
            catch (UpdateException e)
            {
                log.Info(e.Message);
                Go(new UpdateStep.Failed(e.Why));
            }
        });
    }

    async Task<StoreUpdate?> Ask(CancellationToken stop)
    {
        var update = await world.Shelf.Newest(stop);
        stop.ThrowIfCancellationRequested();
        (has, answered) = (update, true);
        Remember(memory with { LastCheck = world.Clock.Now });
        return update;
    }

    // MARK: by itself

    /// <summary>Whoever closed Sukrara for an update left a notice: it goes once this run watches.</summary>
    async Task Settle(CancellationToken stop)
    {
        do await world.Sleep(FeedUpdater.Look, stop);
        while (!world.Watches());
        world.Notice()?.Take();
        // the version Windows warned of has gone, however that happened; whether this one is cured is asked soon
        if (memory.Told is not { } told || told == world.Version.ToString()) return;
        world.Notice()?.Cured();
        Remember(memory with { Told = null, Awaited = false, LastCheck = null });
    }

    async Task Schedule(CancellationToken stop)
    {
        await world.Sleep(FeedUpdater.First, stop);
        while (true)
        {
            // a window with something in it comes first
            if (Step is UpdateStep.Idle
                && (FeedUpdater.IsDue(memory.LastCheck, world.Clock) || FeedUpdater.IsDue(memory.LastFeed, world.Clock)))
            {
                Work(Step, CheckQuietly);
                await work!.Done;
            }
            await world.Sleep(FeedUpdater.Tick, stop);
        }
    }

    /// <summary>Each answers in its own time: one that doesn't is asked again in an hour, and keeps nothing from the other.</summary>
    async Task CheckQuietly(CancellationToken stop)
    {
        if (!answered || FeedUpdater.IsDue(memory.LastCheck, world.Clock)) await Quietly(async () =>
        {
            if (await Ask(stop) is { } update) updates?.Found(update.Version?.ToString() ?? "", ready: false);
            else updates?.Attended();
        });
        if (FeedUpdater.IsDue(memory.LastFeed, world.Clock)) await Quietly(async () =>
        {
            var feed = await world.Downloads.Feed(UpdateFeed.Address, stop);
            stop.ThrowIfCancellationRequested();
            var cure = UpdateFeed.Cure(feed, world.Version, world.Arch, world.Windows);
            Remember(memory with { LastFeed = world.Clock.Now, Cure = cure?.ToString() });
        });
        Warn();
    }

    static async Task Quietly(Func<Task> ask)
    {
        try { await ask(); }
        catch (UpdateException e) { log.Info(e.Message); }
    }

    /// <summary>The version that runs may not alert, and the panel may stay closed for weeks: Windows says so, once for each version
    /// that runs. While the Store isn't known to have the one that cures it, what it says is what to do until then; once it has,
    /// that takes its place without a sound.</summary>
    void Warn()
    {
        if (!Version.TryParse(memory.Cure, out var cure) || cure <= world.Version) return;
        // one it doesn't name is taken for it: the version that comes with it asks for itself
        var there = has is { } update && (update.Version is not { } version || version >= cure);
        var current = world.Version.ToString();
        var told = memory.Told == current;
        if (told && !(there && memory.Awaited) || world.Notice() is not { } notice) return;
        if (there) notice.Matters(has!.Version?.ToString(), again: told);
        else notice.MattersLater();
        Remember(memory with { Told = current, Awaited = !there });
    }

    // MARK: told

    void Go(UpdateStep step)
    {
        if (Step == step) return;
        Step = step;
        Report();
        Changed?.Invoke();
    }

    void Remember(UpdateMemory memory)
    {
        this.memory = memory;
        StoreFiles.Attempt("when the Store was asked isn't saved", () => StoreFiles.Write(StoreFiles.Encode(memory), world.Memory));
        Report();
    }

    void Report() => updates?.State(canCheck: !Step.IsBusy, memory.LastCheck);

    public void Dispose()
    {
        work?.Cancel();
        schedule?.Cancel();
        settling?.Cancel();
    }
}
