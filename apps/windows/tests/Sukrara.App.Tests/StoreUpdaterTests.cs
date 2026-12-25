// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Desktop;
using Sukrara.Testing;
using Windows.ApplicationModel;

namespace Sukrara.App.Tests;

/// <summary>The updates of the Microsoft Store's version, with a made-up Store: one that waits is said, and Sukrara closes for it
/// only when the person says so, with something left behind that tells if it doesn't come back.</summary>
public sealed class StoreUpdaterTests : IDisposable
{
    readonly string memory = Path.Combine(Path.GetTempPath(), $"sukrara-store-{Guid.NewGuid():N}.json");
    readonly FakeClock clock = new();

    public void Dispose() => File.Delete(memory);

    sealed class FakeStore : StoreShelf
    {
        public StoreUpdate? Has { get; set; }
        public bool Answers { get; set; } = true;
        public bool Opens { get; set; } = true;
        public int Asked { get; private set; }
        public int Opened { get; private set; }

        public Task<StoreUpdate?> Newest(CancellationToken stop)
        {
            Asked++;
            return Answers ? Task.FromResult(Has) : throw new UpdateException(UpdateFailure.NoStore);
        }

        public Task<bool> OpenPage()
        {
            Opened++;
            return Task.FromResult(Opens);
        }
    }

    /// <summary>A Sukrara 0.1.0 of the Store's, with what it did.</summary>
    sealed class Run
    {
        public required StoreUpdater Updater { get; init; }
        public required Updates Shown { get; init; }
        public required FakeStore Store { get; init; }
        public FakeCenter Center { get; } = new();
        public bool AlertIsUp { get; set; }
        /// <summary>Until it does, every wait that ends may be the one for this.</summary>
        public bool Watches { get; set; } = true;
        public bool CanAlert { get; set; } = true;
        /// <summary>What was left with Windows when it quit, once each.</summary>
        public List<bool> Quits { get; } = [];
        public bool NoticeWaits => Center.Scheduled.ContainsKey(UpdateNotice.Id);
        public SemaphoreSlim Wakes { get; } = new(0);

        public async Task<UpdateStep> Settled()
        {
            await MainThread.Until(() => !Updater.Step.IsBusy);
            return Updater.Step;
        }
    }

    Run Started(StoreUpdate? has = null, string version = "0.1.0")
    {
        Run run = null!;
        var store = new FakeStore { Has = has };
        var updater = new StoreUpdater(new StoreWorld
        {
            Shelf = store,
            Version = Version.Parse(version),
            Memory = memory,
            Clock = clock,
            AlertIsUp = () => run.AlertIsUp,
            Watches = () => run.Watches,
            Notice = () => run.CanAlert ? new UpdateNotice(run.Center, clock, new AlertText(AppLanguage.En)) : null,
            Quit = () => run.Quits.Add(run.NoticeWaits),
            Show = _ => { },
            Sleep = (_, stop) => run.Wakes.WaitAsync(stop),
        });
        run = new Run { Updater = updater, Shown = new Updates(updater), Store = store };
        run.Shown.Start();
        return run;
    }

    static readonly StoreUpdate newer = new(new Version(0, 2, 0), Matters: false);

    [Fact]
    public Task OneThatWaitsIsSaidOnceADayAndNothingElseHappens() => MainThread.Run(async () =>
    {
        var run = Started(newer);
        run.Wakes.Release(2);
        await MainThread.Until(() => run.Shown.Reminder != null);
        Assert.Equal(new Updates.Available("0.2.0", Ready: false), run.Shown.Reminder);
        Assert.Empty(run.Quits);
        // put off: not asked again within the day, and the next day it is still there to say
        run.Shown.Later();
        run.Wakes.Release();
        await MainThread.Until(() => run.Wakes.CurrentCount == 0);
        Assert.Equal((1, null), (run.Store.Asked, run.Shown.Reminder));
        clock.Advance(FeedUpdater.Interval);
        run.Wakes.Release();
        await MainThread.Until(() => run.Shown.Reminder != null);
        // taken back: there is nothing to say any more
        run.Store.Has = null;
        clock.Advance(FeedUpdater.Interval);
        run.Wakes.Release();
        await MainThread.Until(() => run.Shown.Reminder == null);
        run.Updater.Dispose();
    });

    [Fact]
    public Task ItClosesOnlyWithThePersonsYesAndLeavesTheNotice() => MainThread.Run(async () =>
    {
        var run = Started(newer);
        run.Updater.CheckForUpdates();
        Assert.Equal(new UpdateStep.InTheStore(newer.Version), await run.Settled());
        run.Updater.Restart();
        await MainThread.Until(() => run.Quits.Count > 0);
        Assert.Equal((1, true), (run.Store.Opened, Assert.Single(run.Quits)));
        var toast = FakeCenter.Xml(run.Center.Scheduled[UpdateNotice.Id]);
        Assert.Equal("alarm", toast.Attribute("scenario")?.Value);
        // Windows opens both: Sukrara isn't there
        Assert.Equal(
            [("protocol", "sukrara://open/"), ("protocol", "ms-windows-store://pdp/?ProductId=9PN0TSV57CZR")],
            toast.Descendants("action").Select(a => (a.Attribute("activationType")!.Value, a.Attribute("arguments")!.Value)));
        Assert.IsType<AppLink.Panel>(AppLink.Of("sukrara://open/"));
        run.Updater.Dispose();
    });

    [Fact]
    public Task WithoutTheStoresPageItStaysOpen() => MainThread.Run(async () =>
    {
        var run = Started(newer);
        run.Store.Opens = false;
        run.Updater.CheckForUpdates();
        await run.Settled();
        run.Updater.Restart();
        Assert.Equal(new UpdateStep.Failed(UpdateFailure.NoStorePage), await run.Settled());
        Assert.Empty(run.Quits);
        Assert.False(run.NoticeWaits);
        run.Updater.Dispose();
    });

    [Fact]
    public Task NotWhileAnAlertIsUp() => MainThread.Run(async () =>
    {
        var run = Started(newer);
        run.Updater.CheckForUpdates();
        await run.Settled();
        run.AlertIsUp = true;
        run.Updater.Restart();
        Assert.Equal(new UpdateStep.InTheStore(newer.Version, Alerting: true), run.Updater.Step);
        run.AlertIsUp = false;
        run.Wakes.Release(3);
        // it asks again, and doesn't close by itself
        Assert.Equal(new UpdateStep.InTheStore(newer.Version), await run.Settled());
        Assert.Empty(run.Quits);
        Assert.Equal(0, run.Store.Opened);
        run.Updater.Dispose();
    });

    [Fact]
    public Task AStoreThatDoesntAnswerIsSaidOnlyToWhoAsked() => MainThread.Run(async () =>
    {
        var run = Started(newer);
        run.Store.Answers = false;
        run.Wakes.Release(2);
        await MainThread.Until(() => run.Store.Asked == 1);
        Assert.IsType<UpdateStep.Idle>(run.Updater.Step);
        run.Updater.CheckForUpdates();
        Assert.Equal(new UpdateStep.Failed(UpdateFailure.NoStore), await run.Settled());
        run.Updater.Dispose();
    });

    /// <summary>The notice goes once this run watches, whoever left it: the person's <i>Close and update</i>, or Windows, which
    /// closed Sukrara all the same.</summary>
    [Fact]
    public Task TheNoticeGoesOnceItWatchesAgain() => MainThread.Run(async () =>
    {
        var run = Started();
        run.Watches = false;
        new UpdateNotice(run.Center, clock).LeaveForTheStore();
        run.Wakes.Release(2);
        await MainThread.Until(() => run.Wakes.CurrentCount == 0);
        Assert.True(run.NoticeWaits);
        run.Watches = true;
        run.Wakes.Release(2);
        await MainThread.Until(() => !run.NoticeWaits);
        run.Updater.Dispose();
    });

    /// <summary>One that cures an alert that doesn't come is said by Windows too, once for the version that runs, and no more once
    /// another one runs.</summary>
    [Fact]
    public Task OneThatMattersIsSaidByWindowsOnce() => MainThread.Run(async () =>
    {
        var run = Started(newer with { Version = null, Matters = true });
        run.Wakes.Release(2);
        await MainThread.Until(() => run.Center.Up.ContainsKey(UpdateNotice.MattersId));
        // the Store didn't say which one it is
        Assert.Equal("", run.Shown.Reminder!.Version);
        run.Center.RemoveDelivered(UpdateNotice.MattersId);
        clock.Advance(FeedUpdater.Interval);
        run.Wakes.Release();
        await MainThread.Until(() => run.Store.Asked == 2);
        Assert.False(run.Center.Up.ContainsKey(UpdateNotice.MattersId));
        run.Updater.Dispose();

        var next = Started(version: "0.2.0");
        new UpdateNotice(next.Center, clock).Matters("0.2.0");
        next.Wakes.Release(2);
        await MainThread.Until(() => !next.Center.Up.ContainsKey(UpdateNotice.MattersId));
        next.Updater.Dispose();
    });

    /// <summary>Every step of it says what is at stake, in both languages, and has a way out.</summary>
    [Fact]
    public void ItsWindowAlwaysHasAWayOut()
    {
        var current = new Version(0, 1, 0);
        UpdateStep[] steps =
        [
            new UpdateStep.InTheStore(newer.Version), new UpdateStep.InTheStore(null), new UpdateStep.InTheStore(null, Alerting: true),
            new UpdateStep.Failed(UpdateFailure.NoStore), new UpdateStep.Failed(UpdateFailure.NoStorePage),
        ];
        Assert.All(steps, s => Assert.Contains(UpdateView.Of(s, current)!.Buttons, b => b.Answer == UpdateAnswer.Close));
        Assert.Contains("0.2.0", UpdateView.Of(steps[0], current)!.Title);
        Assert.DoesNotContain("  ", UpdateView.Of(steps[1], current)!.Title);
    }

    /// <summary>The Store takes no version that begins with 0: the package's is one ahead, and this takes it back.</summary>
    [Theory]
    [InlineData(1, 1, 0, "0.1.0")]
    [InlineData(2, 0, 3, "1.0.3")]
    public void APackagesVersionIsSukrarasOwnAgain(ushort major, ushort minor, ushort build, string ours) =>
        Assert.Equal(ours, MicrosoftStore.Ours(new PackageVersion { Major = major, Minor = minor, Build = build }).ToString());
}
