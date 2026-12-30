// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>What the updater keeps between runs (<c>updates.json</c>), as Sparkle keeps its own on the Mac.</summary>
/// <param name="LastCheck">When the feed last answered.</param>
/// <param name="Skipped">A version the person doesn't want offered by itself again.</param>
/// <param name="Installing">The version Sukrara quit for, until a version watches again.</param>
/// <param name="Failed">A version that isn't in place although Sukrara quit for it: not offered by itself again
/// either.</param>
/// <param name="Told">The last version that matters (<see cref="FeedItem.Matters"/>) that Windows said: once each. In the Microsoft
/// Store's version, the one that ran when it was said.</param>
/// <param name="LastFeed">The Microsoft Store's version only, with the two below: when the feed last answered; there
/// <paramref name="LastCheck"/> is the Store's.</param>
/// <param name="Cure">What the feed said (<see cref="UpdateFeed.Cure"/>).</param>
/// <param name="Awaited">It was said while the Store wasn't known to have that version.</param>
sealed record UpdateMemory(
    bool AutomaticChecks = true, bool AutomaticInstall = false, DateTimeOffset? LastCheck = null, string? Skipped = null,
    string? Installing = null, string? Failed = null, string? Told = null, DateTimeOffset? LastFeed = null, string? Cure = null,
    bool Awaited = false);

/// <summary>What the updater works with. The app's window gives it the real ones, tests their own. It is made before the
/// model, so what it asks of the model it asks when it needs it.</summary>
sealed record UpdaterWorld
{
    public Uri Feed { get; init; } = UpdateFeed.Address;
    /// <summary>Sukrara's public key, 32 bytes.</summary>
    public required byte[] Key { get; init; }
    /// <summary>This Sukrara's version and kind of processor, and the PC's Windows.</summary>
    public required Version Version { get; init; }
    public required string Arch { get; init; }
    public required Version Windows { get; init; }
    public required UpdateDownloads Downloads { get; init; }
    /// <summary>Where an update goes; null = this copy wasn't installed, and only says that there is one.</summary>
    public required UpdatePlace? Place { get; init; }
    /// <summary>The file of <see cref="UpdateMemory"/>.</summary>
    public required string Memory { get; init; }
    /// <summary>Whether an alert is up or waits to ring again (<see cref="UpdateNotice.AlertIsUp"/>).</summary>
    public required Func<bool> AlertIsUp { get; init; }
    /// <summary>Whether this run watches the glucose (<see cref="UpdateNotice.Watches"/>).</summary>
    public required Func<bool> Watches { get; init; }
    /// <summary>What to leave with Windows for an update; null = this version can't alert, or may not notify, so there is
    /// nothing to leave it for (<see cref="UpdateNotice.IsWanted"/>).</summary>
    public required Func<UpdateNotice?> Notice { get; init; }
    /// <summary>Quits Sukrara, the normal way.</summary>
    public required Action Quit { get; init; }
    /// <summary>Opens the updater's window, or brings it to the front.</summary>
    public required Action<UpdateSession> Show { get; init; }
    public TimeSource Clock { get; init; } = new SystemClock();
    public Func<double, CancellationToken, Task> Sleep { get; init; } = Core.Sleep.For;
}

/// <summary>The GitHub version's updater (the Mac's <c>SparkleUpdater</c>): reads the feed once a day, checks every package
/// against Sukrara's key and keeps it beside the version that runs. It goes in place only when the person restarts Sukrara
/// for it: they are there if it goes wrong. Used on the UI thread.
/// <para>What a check by itself finds only shows as the panel's row (<see cref="Updates.Reminder"/>), never as a window over
/// what the person is doing.</para></summary>
sealed class FeedUpdater : UpdaterEngine, UpdateSession, IDisposable
{
    /// <summary>The first look after a start (s): the glucose and its alerts go first.</summary>
    public const double First = 120;
    /// <summary>How often it looks whether a check is due (s): one that got no answer is tried again then.</summary>
    public const double Tick = 3600;
    /// <summary>Between two checks (s).</summary>
    public const double Interval = 24 * 3600;
    /// <summary>How often it looks whether the alert is over, and whether the new version watches (s).</summary>
    public const double Look = 5;

    static readonly Log log = new("update");

    readonly UpdaterWorld world;
    UpdateMemory memory;
    Updates? updates;
    MainTask? work, schedule, settling;
    /// <summary>What the last check found.</summary>
    FeedItem? found;

    public FeedUpdater(UpdaterWorld world)
    {
        this.world = world;
        memory = StoreFiles.ReadIfPossible(world.Memory) is { } json
            ? StoreFiles.Decode<UpdateMemory>(json) ?? new UpdateMemory() : new UpdateMemory();
    }

    public UpdateStep Step { get; private set; } = new UpdateStep.Idle();

    /// <summary><see cref="Step"/> is another one.</summary>
    public event Action? Changed;

    // MARK: UpdaterEngine

    public bool AutomaticallyChecks
    {
        get => memory.AutomaticChecks;
        set => Remember(memory with { AutomaticChecks = value });
    }

    public bool AutomaticallyDownloads
    {
        get => memory.AutomaticInstall;
        set => Remember(memory with { AutomaticInstall = value });
    }

    public void Start(Updates updates)
    {
        this.updates = updates;
        updates.Settings(memory.AutomaticChecks, memory.AutomaticInstall);
        if (memory.Installing is { } wanted)
        {
            if (wanted != world.Version.ToString())
            {
                // this one runs instead: what is left of the other isn't tried again by itself
                world.Place?.Drop();
                Remember(memory with { Failed = wanted });
                Go(new UpdateStep.NotInPlace(wanted));
            }
            settling = MainActor.Start(Settle);
        }
        if (Step is UpdateStep.Idle) Rest();
        Report();
        schedule = MainActor.Start(Schedule);
    }

    public void CheckForUpdates()
    {
        updates?.Attended();
        // an update that is ready is still there after something else failed
        if (Step is UpdateStep.UpToDate or UpdateStep.Failed) Rest();
        if (found is { } update && Step is UpdateStep.Idle or UpdateStep.Ready) Go(new UpdateStep.Offered(update));
        else if (Step is UpdateStep.Idle) Work(new UpdateStep.Checking(), Check);
        world.Show(this);
    }

    // MARK: What the person answers

    /// <summary><i>Install update</i>: downloads the offered one and keeps it beside this version.</summary>
    public void Install()
    {
        if (Step is UpdateStep.Offered { Update: var update })
            Work(new UpdateStep.Downloading(update, 0), stop => Fetch(update, stop));
    }

    /// <summary><i>Skip this version</i>: only a check the person asks for offers it again.</summary>
    public void Skip()
    {
        if (Step is not UpdateStep.Offered { Update: var update }) return;
        Remember(memory with { Skipped = update.Version.ToString() });
        Close();
    }

    /// <summary><i>Restart now</i>: Sukrara leaves its notice with Windows and quits, and the update goes in place. Not while
    /// an alert is up: then it says so, and asks again once there is none.</summary>
    public void Restart()
    {
        if (Step is not UpdateStep.Ready { Version: var version }) return;
        if (world.AlertIsUp())
        {
            Work(new UpdateStep.Held(version), stop => WaitForTheAlert(version, stop));
            return;
        }
        Go(new UpdateStep.Restarting(version));
        Remember(memory with { Installing = version.ToString(), Failed = null });
        if (!world.Place!.RestartsAfterThis())
        {
            Remember(memory with { Installing = null });
            Fail(UpdateFailure.CannotRestart, "the updater didn't open");
            return;
        }
        world.Notice()?.Leave(world.Place.CanGoBack);
        world.Quit();
    }

    /// <summary>The window's × and every way out that changes nothing: a download ends, an offer comes back with the next
    /// check, an update that is ready stays ready.</summary>
    public void Close()
    {
        if (Step is UpdateStep.Restarting) return;
        work?.Cancel();
        found = null;
        Rest();
    }

    /// <summary>Back to what is there when nobody is looking.</summary>
    void Rest() =>
        Go(world.Place?.Ready is { } version && version > world.Version
            ? new UpdateStep.Ready(version) : new UpdateStep.Idle());

    // MARK: Work

    /// <summary>One piece of work at a time: the next one begins when the one before has ended.</summary>
    /// <param name="step">Where the updater is from now on: work begins in a later turn, and the window opens in
    /// this one.</param>
    /// <param name="body">What it does; called off, it changes nothing any more.</param>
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
            catch (UpdateException e) { Fail(e.Why, e.Message); }
            catch (Exception e) when (StoreFiles.IsRefusal(e)) { Fail(UpdateFailure.Disk, e.GetType().Name); }
        });
    }

    void Fail(UpdateFailure why, string detail)
    {
        log.Info(detail);
        // the next try asks the feed again: what it said may have been what was wrong
        found = null;
        Go(new UpdateStep.Failed(why));
    }

    async Task Check(CancellationToken stop)
    {
        found = await Ask(stop);
        Go(found is { } update ? new UpdateStep.Offered(update) : new UpdateStep.UpToDate());
    }

    /// <summary>What the feed has for this PC.</summary>
    async Task<FeedItem?> Ask(CancellationToken stop)
    {
        var feed = await world.Downloads.Feed(world.Feed, stop);
        stop.ThrowIfCancellationRequested();
        var update = UpdateFeed.Newest(feed, world.Version, world.Arch, world.Windows);
        Remember(memory with { LastCheck = world.Clock.Now });
        return update;
    }

    async Task Fetch(FeedItem update, CancellationToken stop)
    {
        if (world.Place == null) throw new UpdateException(UpdateFailure.NotInstalled);
        await Bring(update, share => Go(new UpdateStep.Downloading(update, share)),
            () => Go(new UpdateStep.Preparing(update)), stop);
        Go(new UpdateStep.Ready(update.Version));
    }

    /// <summary>Downloads an update, checks it and keeps it beside this version.</summary>
    async Task Bring(FeedItem update, Action<double> came, Action downloaded, CancellationToken stop)
    {
        var place = world.Place!;
        var ui = SynchronizationContext.Current!;
        var said = 0;
        var package = await world.Downloads.Package(update.Package, update.Length, got =>
        {
            // a hundredth at a time: more would only keep the window busy
            var share = (int)(got * 100 / update.Length);
            if (share == Interlocked.Exchange(ref said, share)) return;
            ui.Post(_ => { if (!stop.IsCancellationRequested) came(share / 100.0); }, null);
        }, stop);
        downloaded();
        await Task.Run(async () =>
        {
            UpdatePackage.Check(package, update, world.Key, world.Version, world.Arch);
            await place.Keep(update.Version, package, stop);
            // cancelled at the last moment
            if (stop.IsCancellationRequested) place.Drop();
        }, stop);
        stop.ThrowIfCancellationRequested();
        found = null;
        log.Info($"{update.Version} is ready");
    }

    async Task WaitForTheAlert(Version version, CancellationToken stop)
    {
        while (world.AlertIsUp()) await world.Sleep(Look, stop);
        stop.ThrowIfCancellationRequested();
        // asked again and not done: they may have gone since
        Go(new UpdateStep.Ready(version));
    }

    // MARK: By itself

    /// <summary>After Sukrara quit for an update: once it watches again, whichever version it is, nobody has to be told and
    /// the version before isn't needed.</summary>
    async Task Settle(CancellationToken stop)
    {
        // the app has no windows yet
        await world.Sleep(Look, stop);
        // the person has just asked for that version: said without being asked
        if (Step is UpdateStep.NotInPlace) world.Show(this);
        while (!world.Watches()) await world.Sleep(Look, stop);
        world.Notice()?.Take();
        world.Place?.ForgetBefore();
        Remember(memory with { Installing = null });
        log.Info($"{world.Version} watches");
    }

    async Task Schedule(CancellationToken stop)
    {
        await world.Sleep(First, stop);
        while (true)
        {
            if (Version.TryParse(memory.Told, out var told) && told <= world.Version && world.Notice() is { } notice)
            {
                notice.Cured();
                Remember(memory with { Told = null });
            }
            // a window with something in it comes first
            if (memory.AutomaticChecks && IsDue(memory.LastCheck, world.Clock) && Step is UpdateStep.Idle or UpdateStep.Ready)
            {
                // as work of the person's would be: what they ask for next ends it first
                Work(Step, CheckQuietly);
                await work!.Done;
            }
            await world.Sleep(Tick, stop);
        }
    }

    /// <summary>A day has gone by; a last check in the future is a clock that was wrong.</summary>
    internal static bool IsDue(DateTimeOffset? last, TimeSource clock) =>
        last is not { } then || clock.Now.TimeIntervalSince(then) is < 0 or >= Interval;

    /// <summary>A check nobody waits for: what fails is written down and tried again.</summary>
    async Task CheckQuietly(CancellationToken stop)
    {
        try
        {
            var update = await Ask(stop);
            // the person may have opened the window meanwhile
            if (Step is not (UpdateStep.Idle or UpdateStep.Ready)) return;
            var version = update?.Version.ToString();
            var matters = update is { Matters: true };
            // the panel may stay closed for weeks, and the version that runs may not alert
            if (matters && version != memory.Told && world.Notice() is { } notice)
            {
                notice.Matters(version!);
                Remember(memory with { Told = version });
            }
            if (update == null || !matters && (version == memory.Skipped || version == memory.Failed)
                || Step is UpdateStep.Ready { Version: var ready } && ready >= update.Version)
            {
                // one that waits since yesterday is said again
                if (Step is UpdateStep.Ready { Version: var waits }) updates?.Found(waits.ToString(), ready: true);
                return;
            }
            found = update;
            if (!memory.AutomaticInstall || world.Place == null)
            {
                updates?.Found(version!, ready: false);
                return;
            }
            await Bring(update, _ => { }, () => { }, stop);
            if (Step is UpdateStep.Idle or UpdateStep.Ready) Rest();
        }
        catch (UpdateException e) { log.Info(e.Message); }
        catch (Exception e) when (StoreFiles.IsRefusal(e)) { log.Error("an update isn't on the disk", e); }
    }

    // MARK: Told

    void Go(UpdateStep step)
    {
        if (Step == step) return;
        Step = step;
        if (step is UpdateStep.Ready ready) updates?.Found(ready.Version.ToString(), ready: true);
        Report();
        Changed?.Invoke();
    }

    void Remember(UpdateMemory memory)
    {
        if (this.memory == memory) return;
        this.memory = memory;
        StoreFiles.Attempt(
            "the update settings aren't saved", () => StoreFiles.Write(StoreFiles.Encode(memory), world.Memory));
        updates?.Settings(memory.AutomaticChecks, memory.AutomaticInstall);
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
