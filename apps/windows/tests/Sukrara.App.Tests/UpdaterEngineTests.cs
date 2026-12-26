// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Core;
using Sukrara.Desktop;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The updater against a feed on this PC's loopback, never the real one: an update that is Sukrara's gets ready, and
/// whatever isn't, or doesn't come, is said and leaves nothing behind.</summary>
public sealed class UpdaterEngineTests : IDisposable
{
    readonly string root = Path.Combine(Path.GetTempPath(), "sukrara-updater-" + Guid.NewGuid().ToString("N"));
    readonly UpdateMaker maker = new();
    readonly FakeClock clock = new();

    public UpdaterEngineTests() => Directory.CreateDirectory(root);

    public void Dispose()
    {
        maker.Dispose();
        Directory.Delete(root, recursive: true);
    }

    /// <summary>The installed Sukrara, without what puts an update in place: files in a folder.</summary>
    sealed class FakePlace(string root) : UpdatePlace
    {
        string Next => Path.Combine(root, "next");

        public Version? Ready => File.Exists(Next) ? Version.Parse(File.ReadAllText(Next)) : null;
        public bool Restarts { get; init; } = true;
        public int Restarted { get; private set; }
        public bool CanGoBack { get; set; } = true;

        public async Task Keep(Version version, byte[] package, CancellationToken stop) =>
            await File.WriteAllTextAsync(Next, version.ToString(), stop);

        public void Drop() => File.Delete(Next);

        public bool RestartsAfterThis()
        {
            Restarted++;
            return Restarts;
        }

        public void ForgetBefore() => CanGoBack = false;
    }

    /// <summary>A web server with a feed and a package.</summary>
    sealed class FakeSite : IAsyncDisposable
    {
        readonly LoopbackServer server;

        public byte[] Feed { get; set; } = [];
        public byte[] Package { get; set; } = [];
        /// <summary>How much of the package is sent before the connection is cut; null = all.</summary>
        public int? CutAt { get; set; }
        public List<string> Asked { get; } = [];

        public FakeSite() => server = new LoopbackServer(async (request, o, stop) =>
        {
            var path = request.Split(' ')[1];
            lock (Asked) Asked.Add(path);
            // GitHub answers a release's file with another address
            if (path == "/release/a.nupkg")
            {
                await o.WriteAsync("HTTP/1.1 302 Found\r\nConnection: close\r\nLocation: /assets/a.nupkg\r\n\r\n"u8.ToArray(), stop);
                return;
            }
            var body = path == "/appcast.xml" ? Feed : path == "/assets/a.nupkg" ? Package : null;
            var head = body == null ? "404 Not Found" : "200 OK";
            await o.WriteAsync(
                Encoding.ASCII.GetBytes($"HTTP/1.1 {head}\r\nConnection: close\r\nContent-Length: {body?.Length ?? 0}\r\n\r\n"), stop);
            if (body != null) await o.WriteAsync(path == "/assets/a.nupkg" && CutAt is { } cut ? body.AsMemory(0, cut) : body, stop);
        });

        public Uri Url(string path) => server.Url(path);
        public ValueTask DisposeAsync() => server.DisposeAsync();

        /// <summary>Offers <paramref name="package"/> as <paramref name="version"/>.</summary>
        public void Offer(byte[] package, byte[] signature, string version = "0.2.0", long? length = null)
        {
            Package = package;
            Feed = UpdaterFeedTests.Feed(UpdaterFeedTests.Item(
                version, Url("/release/a.nupkg").ToString(), length ?? package.Length, Convert.ToBase64String(signature)));
        }
    }

    /// <summary>An updater of 0.1.0 over the site, with what it did.</summary>
    sealed class Run
    {
        public required FeedUpdater Updater { get; init; }
        public required Updates Shown { get; init; }
        public required FakePlace? Place { get; init; }
        public List<UpdateStep> Steps { get; } = [];
        public int Windows { get; set; }
        public int Quits { get; set; }
        public bool AlertIsUp { get; set; }
        public bool Watches { get; set; }
        /// <summary>This version alerts, so an update leaves a notice.</summary>
        public bool CanAlert { get; set; } = true;
        public FakeCenter Center { get; } = new();
        public bool NoticeWaits => Center.Scheduled.ContainsKey(UpdateNotice.Id);
        /// <summary>Lets the next wait of the updater end.</summary>
        public SemaphoreSlim Wakes { get; } = new(0);
        public int Waits { get; set; }

        /// <summary>Waits until the updater has nothing to do.</summary>
        public async Task<UpdateStep> Settled()
        {
            await MainThread.Until(() => !Updater.Step.IsBusy);
            return Updater.Step;
        }

        public async Task<UpdateStep> Check()
        {
            Updater.CheckForUpdates();
            return await Settled();
        }

        public async Task<UpdateStep> Install()
        {
            Updater.Install();
            return await Settled();
        }
    }

    Run Started(Uri feed, FakePlace? place, UpdateMemory? memory = null)
    {
        var file = Path.Combine(root, "updates.json");
        if (memory != null) StoreFiles.Write(StoreFiles.Encode(memory), file);
        Run run = null!;
        var updater = new FeedUpdater(new UpdaterWorld
        {
            Feed = feed,
            Key = maker.Public,
            Version = new Version(0, 1, 0),
            Arch = "x64",
            Windows = new Version(10, 0, 22631),
            Downloads = new WebDownloads(cleartext: true),
            Place = place,
            Memory = file,
            Clock = clock,
            AlertIsUp = () => run.AlertIsUp,
            Watches = () => run.Watches,
            Notice = () => run.CanAlert ? new UpdateNotice(run.Center, clock, new AlertText(AppLanguage.En)) : null,
            Quit = () => run.Quits++,
            Show = _ => run.Windows++,
            Sleep = async (_, stop) =>
            {
                run.Waits++;
                await run.Wakes.WaitAsync(stop);
            },
        });
        run = new Run { Updater = updater, Shown = new Updates(updater), Place = place };
        updater.Changed += () => run.Steps.Add(updater.Step);
        run.Shown.Start();
        return run;
    }

    Run Started(FakeSite site, UpdateMemory? memory = null) =>
        Started(site.Url("/appcast.xml"), new FakePlace(root), memory);

    /// <summary>Nothing of an update is on the disk, the reason is said with "goes on alerting", and there is a way
    /// out.</summary>
    void Refused(Run run, UpdateFailure why)
    {
        Assert.Equal(new UpdateStep.Failed(why), run.Updater.Step);
        Assert.Null(run.Place?.Ready);
        Assert.Equal((0, 0), (run.Quits, run.Place?.Restarted ?? 0));
        var view = UpdateView.Of(run.Updater.Step, new Version(0, 1, 0))!;
        Assert.Contains("Sukrara 0.1.0 goes on alerting.", view.Text);
        Assert.Contains(view.Buttons, b => b.Answer == UpdateAnswer.Close);
        // and another check can begin
        Assert.True(run.Shown.CanCheck);
    }

    [Fact]
    public Task AnUpdateOfSukraraGetsReadyAndWaitsForThePerson() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        var run = Started(site);
        Assert.IsType<UpdateStep.Offered>(await run.Check());
        Assert.Equal(clock.Now, run.Shown.LastCheck);
        // nothing is downloaded before they say so
        Assert.Equal(["/appcast.xml"], site.Asked);
        Assert.Equal(new UpdateStep.Ready(new Version(0, 2, 0)), await run.Install());
        Assert.Equal(["/appcast.xml", "/release/a.nupkg", "/assets/a.nupkg"], site.Asked);
        Assert.Equal(
            [typeof(UpdateStep.Checking), typeof(UpdateStep.Offered), typeof(UpdateStep.Downloading), typeof(UpdateStep.Preparing), typeof(UpdateStep.Ready)],
            run.Steps.Select(s => s.GetType()).Distinct());
        // Sukrara hasn't stopped for it
        Assert.Equal((0, 0), (run.Quits, run.Place!.Restarted));
        run.Updater.Restart();
        await MainThread.Until(() => run.Quits > 0);
        Assert.Equal((1, 1), (run.Quits, run.Place.Restarted));
        // and Windows tells if no version watches in five minutes
        Assert.Equal(clock.Now.AddMinutes(5), run.Center.Scheduled[UpdateNotice.Id].At);
    });

    [Fact]
    public Task AWrongSignatureInstallsNothing() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        using var someone = new UpdateMaker();
        var package = UpdateMaker.Package();
        site.Offer(package, someone.Sign(package));
        var run = Started(site);
        await run.Check();
        await run.Install();
        Refused(run, UpdateFailure.NotSigned);
    });

    [Fact]
    public Task AChangedFileInstallsNothing() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        site.Package = package.ToArray();
        site.Package[package.Length / 2] ^= 1;
        var run = Started(site);
        await run.Check();
        await run.Install();
        Refused(run, UpdateFailure.NotSigned);
    });

    [Fact]
    public Task AnOlderVersionInstallsNothing() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        // offered as what it is
        var old = UpdateMaker.Package("0.0.9");
        site.Offer(old, maker.Sign(old), "0.0.9");
        var run = Started(site);
        Assert.IsType<UpdateStep.UpToDate>(await run.Check());
        // offered as a new one, with its own good signature
        site.Offer(old, maker.Sign(old), "0.2.0");
        Assert.IsType<UpdateStep.Offered>(await run.Check());
        await run.Install();
        Refused(run, UpdateFailure.WrongPackage);
    });

    [Fact]
    public Task ABrokenDownloadInstallsNothing() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        site.CutAt = package.Length / 2;
        var run = Started(site);
        await run.Check();
        await run.Install();
        Refused(run, UpdateFailure.BrokenDownload);
        // whole, but not as long as the feed says: shorter, longer
        foreach (var off in new[] { 1, -1 })
        {
            site.CutAt = null;
            site.Offer(package, maker.Sign(package), length: package.Length + off);
            await run.Check();
            await run.Install();
            Refused(run, UpdateFailure.BrokenDownload);
        }
        // and once it comes whole, it is taken
        site.Offer(package, maker.Sign(package));
        await run.Check();
        Assert.IsType<UpdateStep.Ready>(await run.Install());
    });

    [Fact]
    public Task AFeedThatDoesNotAnswerIsSaid() => MainThread.Run(async () =>
    {
        // nobody listens there any more
        Uri gone;
        await using (var closed = new FakeSite()) gone = closed.Url("/appcast.xml");
        var run = Started(gone, new FakePlace(root));
        await run.Check();
        Refused(run, UpdateFailure.NoAnswer);
        // no check happened: "Last checked" doesn't say one did
        Assert.Null(run.Shown.LastCheck);

        await using var site = new FakeSite();
        run = Started(site.Url("/another.xml"), new FakePlace(root));
        await run.Check();
        Refused(run, UpdateFailure.NoAnswer);
        // a hotel's page
        site.Feed = "<html/>"u8.ToArray();
        run = Started(site);
        await run.Check();
        Refused(run, UpdateFailure.BadFeed);
    });

    [Fact]
    public Task ADownloadCanBeCancelled() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        var run = Started(site);
        await run.Check();
        run.Updater.Install();
        await MainThread.Until(() => run.Updater.Step is UpdateStep.Downloading);
        run.Updater.Close();
        Assert.IsType<UpdateStep.Idle>(run.Updater.Step);
        await Task.Delay(200, TestContext.Current.CancellationToken);
        Assert.IsType<UpdateStep.Idle>(run.Updater.Step);
        Assert.Null(run.Place!.Ready);
    });

    /// <summary>One with an update ready.</summary>
    async Task<Run> WithAnUpdateReady(FakeSite site, bool restarts = true)
    {
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        var run = Started(site.Url("/appcast.xml"), new FakePlace(root) { Restarts = restarts });
        await run.Check();
        await run.Install();
        return run;
    }

    [Fact]
    public Task SukraraDoesNotRestartDuringAnAlertAndAsksAgainAfterIt() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var run = await WithAnUpdateReady(site);
        run.AlertIsUp = true;
        run.Updater.Restart();
        Assert.Equal(new UpdateStep.Held(new Version(0, 2, 0)), run.Updater.Step);
        Assert.Contains("There is an alert now", UpdateView.Of(run.Updater.Step, new Version(0, 1, 0))!.Text);
        run.Wakes.Release(3);
        await Task.Delay(100, TestContext.Current.CancellationToken);
        Assert.IsType<UpdateStep.Held>(run.Updater.Step);
        // over: it is offered, not done, for the person may have gone
        run.AlertIsUp = false;
        run.Wakes.Release(5);
        await MainThread.Until(() => run.Updater.Step is UpdateStep.Ready);
        Assert.IsType<UpdateStep.Ready>(run.Updater.Step);
        Assert.Equal((0, false), (run.Quits, run.NoticeWaits));
        run.Updater.Restart();
        Assert.Equal(1, run.Quits);
    });

    [Fact]
    public Task SukraraDoesNotQuitWhenNothingWouldOpenItAgain() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var run = await WithAnUpdateReady(site, restarts: false);
        run.Updater.Restart();
        Assert.Equal(new UpdateStep.Failed(UpdateFailure.CannotRestart), run.Updater.Step);
        Assert.Equal((0, false), (run.Quits, run.NoticeWaits));
        // the update is still there
        run.Updater.CheckForUpdates();
        Assert.IsType<UpdateStep.Ready>(run.Updater.Step);
        // and this Sukrara isn't taken for one that came back
        Assert.IsType<UpdateStep.Ready>(Started(site).Updater.Step);
    });

    [Fact]
    public Task AVersionThatCannotAlertLeavesNoNotice() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var run = await WithAnUpdateReady(site);
        run.CanAlert = false;
        run.Updater.Restart();
        Assert.Equal(1, run.Quits);
        Assert.Empty(run.Center.Added);
    });

    /// <summary>A window that opens is no Sukrara that watches: the notice stays until glucose comes, and shows if none
    /// does.</summary>
    [Fact]
    public Task TheNoticeGoesOnlyOnceTheNewVersionWatches() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        // as the version before left it
        var run = Started(site, new UpdateMemory(Installing: "0.1.0"));
        new UpdateNotice(run.Center, clock).Leave(canGoBack: true);
        run.Wakes.Release(20);
        await MainThread.Until(() => run.Waits > 20);
        Assert.True(run.NoticeWaits && run.Place!.CanGoBack);
        // nothing went wrong yet: no window over what they are doing
        Assert.Equal(0, run.Windows);
        run.Watches = true;
        run.Wakes.Release(2);
        await MainThread.Until(() => !run.NoticeWaits);
        Assert.False(run.NoticeWaits || run.Place!.CanGoBack);
        Assert.Contains(UpdateNotice.Id, run.Center.Removed);
        // told once: the next start has nothing to wait for
        Assert.DoesNotContain("installing", File.ReadAllText(Path.Combine(root, "updates.json")));
    });

    [Fact]
    public Task BackOnTheVersionBeforeItSaysSoAndDoesNotOfferTheOtherByItself() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        var place = new FakePlace(root);
        await place.Keep(new Version(0, 2, 0), [], TestContext.Current.CancellationToken);
        var run = Started(site.Url("/appcast.xml"), place, new UpdateMemory(Installing: "0.2.0"));
        Assert.Null(place.Ready);
        Assert.Equal(0, run.Windows); // the app has none yet
        run.Watches = true;
        run.Wakes.Release(2);
        await MainThread.Until(() => run.Windows > 0);
        var view = UpdateView.Of(run.Updater.Step, new Version(0, 1, 0))!;
        Assert.Equal("Sukrara 0.2.0 isn't installed", view.Title);
        Assert.Contains("You have 0.1.0, and it goes on alerting", view.Text);
        run.Updater.Close();
        run.Wakes.Release(2);
        await MainThread.Until(() => site.Asked.Count == 1 && run.Shown.LastCheck != null);
        Assert.Null(run.Shown.Reminder);
        // asked for, it is offered
        Assert.IsType<UpdateStep.Offered>(await run.Check());
    });

    [Fact]
    public Task ACopyThatWasNotInstalledOnlySaysThatThereIsAnUpdate() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        var run = Started(site.Url("/appcast.xml"), place: null);
        await run.Check();
        await run.Install();
        Refused(run, UpdateFailure.NotInstalled);
        // nothing was downloaded for nothing
        Assert.Equal(["/appcast.xml"], site.Asked);
    });

    [Fact]
    public Task ACheckByItselfOnlyLeavesARowInThePanel() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        var run = Started(site);
        // not at once: the glucose goes first
        await MainThread.Until(() => run.Waits == 1);
        Assert.Empty(site.Asked);
        run.Wakes.Release();
        await MainThread.Until(() => run.Shown.Reminder != null);
        Assert.Equal(new Updates.Available("0.2.0", Ready: false), run.Shown.Reminder);
        Assert.Equal(0, run.Windows);
        Assert.Equal(["/appcast.xml"], site.Asked);
        // the next hour is too early for another, the next day isn't
        await MainThread.Until(() => run.Waits == 2);
        run.Wakes.Release();
        await MainThread.Until(() => run.Waits == 3);
        Assert.Single(site.Asked);
        run.Shown.Later();
        clock.Advance(FeedUpdater.Interval);
        run.Wakes.Release();
        await MainThread.Until(() => run.Shown.Reminder != null);
        Assert.Equal(2, site.Asked.Count);
        // Install…: the update found, without asking again
        run.Shown.CheckNow();
        Assert.Equal((1, null), (run.Windows, run.Shown.Reminder));
        Assert.IsType<UpdateStep.Offered>(run.Updater.Step);
        Assert.Equal(2, site.Asked.Count);
    });

    /// <summary>Only for a version marked so, or one after it: Windows says it once, though it was skipped, and the panel has it
    /// again.</summary>
    [Fact]
    public Task AnUpdateThatMattersIsSaidByWindowsOnce() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package), "0.3.0");
        var plain = Encoding.UTF8.GetString(site.Feed);
        var run = Started(site, new UpdateMemory(Skipped: "0.3.0"));
        async Task Checks(int times)
        {
            await MainThread.Until(() => run.Waits == times);
            clock.Advance(FeedUpdater.Interval);
            run.Wakes.Release();
            await MainThread.Until(() => run.Waits == times + 1);
        }
        await Checks(1);
        Assert.Equal((null, 0), (run.Shown.Reminder, run.Center.Added.Count));
        // the mark stands on the one before, which this PC never had
        var item = plain[plain.IndexOf("<item>", StringComparison.Ordinal)..(plain.IndexOf("</item>", StringComparison.Ordinal) + 7)];
        var marked = item.Replace("0.3.0", "0.2.0", StringComparison.Ordinal).Replace("</item>", "<sparkle:criticalUpdate/></item>", StringComparison.Ordinal);
        site.Feed = Encoding.UTF8.GetBytes(plain.Replace(item, item + marked, StringComparison.Ordinal));
        await Checks(2);
        Assert.Equal(new Updates.Available("0.3.0", Ready: false), run.Shown.Reminder);
        var said = Assert.Single(run.Center.Added);
        Assert.Equal((UpdateNotice.MattersId, "This version of Sukrara may not alert you", InterruptionLevel.Active),
            (said.Id, said.Content.Title, said.Content.Level));
        await Checks(3);
        Assert.Single(run.Center.Added);
    });

    /// <summary>Also when the new version came with the installer from the website.</summary>
    [Fact]
    public Task WhatAnOlderVersionSaidOfItselfGoesWithTheNewOne() => MainThread.Run(async () =>
    {
        var run = Started(new Uri("http://127.0.0.1:1/"), new FakePlace(root), new UpdateMemory(AutomaticChecks: false, Told: "0.1.0"));
        await MainThread.Until(() => run.Waits == 1);
        Assert.Empty(run.Center.Removed);
        run.Wakes.Release();
        await MainThread.Until(() => run.Waits == 2);
        Assert.Equal([UpdateNotice.MattersId], run.Center.Removed);
    });

    [Fact]
    public Task ACheckByItselfThatFailsIsQuietAndTriedAgainInAnHour() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var run = Started(site);
        run.Wakes.Release();
        await MainThread.Until(() => run.Waits == 2);
        Assert.IsType<UpdateStep.Idle>(run.Updater.Step);
        Assert.Equal((0, null, null), (run.Windows, run.Shown.Reminder, run.Shown.LastCheck));
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        run.Wakes.Release();
        await MainThread.Until(() => run.Shown.Reminder != null);
        Assert.NotNull(run.Shown.Reminder);
    });

    [Fact]
    public Task WithAutomaticInstallItGetsReadyByItselfAndNeverRestartsByItself() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        var run = Started(site, new UpdateMemory(AutomaticInstall: true));
        run.Wakes.Release();
        await MainThread.Until(() => run.Shown.Reminder != null);
        Assert.Equal(new Updates.Available("0.2.0", Ready: true), run.Shown.Reminder);
        Assert.Equal(new Version(0, 2, 0), run.Place!.Ready);
        Assert.Equal((0, 0, 0), (run.Windows, run.Quits, run.Place.Restarted));
    });

    [Fact]
    public Task WithAutomaticChecksOffNothingIsAsked() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var run = Started(site, new UpdateMemory(AutomaticChecks: false));
        run.Wakes.Release(3);
        await MainThread.Until(() => run.Waits == 4);
        Assert.Empty(site.Asked);
        Assert.False(run.Shown.AutomaticChecks);
        // the switch is kept for the next run
        run.Shown.AutomaticChecks = true;
        Assert.True(Started(site).Shown.AutomaticChecks);
    });

    [Fact]
    public Task ASkippedVersionIsOfferedOnlyWhenAsked() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var package = UpdateMaker.Package();
        site.Offer(package, maker.Sign(package));
        var run = Started(site);
        await run.Check();
        run.Updater.Skip();
        clock.Advance(FeedUpdater.Interval);
        run.Wakes.Release();
        await MainThread.Until(() => site.Asked.Count == 2 && run.Waits == 2);
        Assert.Null(run.Shown.Reminder);
        Assert.IsType<UpdateStep.Offered>(await run.Check());
    });

    /// <summary>An update waits for the person, however long, and says so once a day. A newer one takes its place.</summary>
    [Fact]
    public Task AnUpdateThatIsReadyIsRemindedDailyAndGivesWayToANewerOne() => MainThread.Run(async () =>
    {
        await using var site = new FakeSite();
        var run = await WithAnUpdateReady(site);
        run.Updater.Close();
        run.Shown.Later();
        clock.Advance(FeedUpdater.Interval);
        run.Wakes.Release();
        await MainThread.Until(() => run.Shown.Reminder != null);
        Assert.Equal(new Updates.Available("0.2.0", Ready: true), run.Shown.Reminder);
        var next = UpdateMaker.Package("0.3.0");
        site.Offer(next, maker.Sign(next), "0.3.0");
        clock.Advance(FeedUpdater.Interval);
        run.Wakes.Release();
        await MainThread.Until(() => run.Shown.Reminder?.Version == "0.3.0");
        run.Shown.CheckNow();
        Assert.IsType<UpdateStep.Offered>(run.Updater.Step);
        Assert.Equal(new UpdateStep.Ready(new Version(0, 3, 0)), await run.Install());
        Assert.Equal(0, run.Quits);
    });

    /// <summary>Every step has its words in both languages and a way out, but the one of a second in which Sukrara
    /// ends.</summary>
    [Fact]
    public void EveryStepSaysWhatHappensAndHasAWayOut()
    {
        var update = maker.Item([1]);
        var version = new Version(0, 2, 0);
        UpdateStep[] steps =
        [
            new UpdateStep.Checking(), new UpdateStep.UpToDate(), new UpdateStep.Offered(update),
            new UpdateStep.Downloading(update, 0.5), new UpdateStep.Preparing(update), new UpdateStep.Ready(version),
            new UpdateStep.Held(version), new UpdateStep.Restarting(version), new UpdateStep.NotInPlace("0.2.0"),
            .. Enum.GetValues<UpdateFailure>().Select(w => new UpdateStep.Failed(w)),
        ];
        foreach (var language in new[] { AppLanguage.En, AppLanguage.Es })
        {
            AppLanguage.Forced = language;
            var seen = new HashSet<string>();
            foreach (var step in steps)
            {
                var view = UpdateView.Of(step, new Version(0, 1, 0))!;
                Assert.NotEqual("", view.Title);
                Assert.Equal(step is UpdateStep.Restarting, view.Buttons.Count == 0);
                seen.Add(view.Title);
            }
            Assert.True(seen.Count > 10, string.Join(", ", seen));
        }
        Assert.Null(UpdateView.Of(new UpdateStep.Idle(), version));
    }
}
