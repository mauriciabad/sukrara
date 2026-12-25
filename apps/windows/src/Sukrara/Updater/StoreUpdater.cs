// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>A newer Sukrara in the Microsoft Store.</summary>
/// <param name="Version">null = the Store says that there is one, not which.</param>
/// <param name="Matters">Marked as mandatory in the submission: it cures something that keeps the ones before from alerting (the
/// feed's mark in the website's version, <see cref="FeedItem.Matters"/>).</param>
sealed record StoreUpdate(Version? Version, bool Matters);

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
/// The Store downloads, checks and installs; nothing here does. Used on the UI thread.</summary>
sealed class StoreUpdater : UpdaterEngine, UpdateSession, IDisposable
{
    static readonly Log log = new("update");

    readonly StoreWorld world;
    /// <summary><see cref="UpdateMemory.Told"/> is the version that ran when Windows said that an update matters.</summary>
    UpdateMemory memory;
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
        // the version Windows warned of has gone, however that happened
        if (memory.Told is not { } told || told == world.Version.ToString()) return;
        world.Notice()?.Cured();
        Remember(memory with { Told = null });
    }

    async Task Schedule(CancellationToken stop)
    {
        await world.Sleep(FeedUpdater.First, stop);
        while (true)
        {
            // a window with something in it comes first
            if (IsDue && Step is UpdateStep.Idle)
            {
                Work(Step, CheckQuietly);
                await work!.Done;
            }
            await world.Sleep(FeedUpdater.Tick, stop);
        }
    }

    bool IsDue => memory.LastCheck is not { } last
        || world.Clock.Now.TimeIntervalSince(last) is < 0 or >= FeedUpdater.Interval;

    async Task CheckQuietly(CancellationToken stop)
    {
        StoreUpdate? update;
        try { update = await Ask(stop); }
        catch (UpdateException e)
        {
            log.Info(e.Message);
            return;
        }
        if (update == null)
        {
            updates?.Attended();
            return;
        }
        updates?.Found(update.Version?.ToString() ?? "", ready: false);
        // the panel may stay closed for weeks, and the version that runs may not alert
        var current = world.Version.ToString();
        if (!update.Matters || memory.Told == current || world.Notice() is not { } notice) return;
        notice.Matters(update.Version?.ToString());
        Remember(memory with { Told = current });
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
