// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App.Tests;

/// <summary>The website's version and the Microsoft Store's on one PC, over a made-up local app data folder: whoever changes from
/// one to the other keeps what they had, and never less than one of the two has.</summary>
public sealed class OtherVersionTests : IDisposable
{
    readonly string local = Path.Combine(Path.GetTempPath(), $"sukrara-versions-{Guid.NewGuid():N}");
    readonly SukraraPaths website, store;

    public OtherVersionTests()
    {
        Directory.CreateDirectory(local);
        (website, store) = (Paths(Distribution.Github), Paths(Distribution.Store));
    }

    public void Dispose() => Directory.Delete(local, recursive: true);

    SukraraPaths Paths(Distribution version) => DataScope.User(local, version).Paths;

    static void Write(string path, string text)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        File.WriteAllText(path, text);
    }

    /// <summary>One that was used: settings, history, a sign-in, and what is its own alone.</summary>
    static void Used(SukraraPaths paths, string by)
    {
        Write(paths.Settings, by);
        Write(Path.Combine(paths.Root, "logic", "sukrara.db"), by);
        Write(Path.Combine(paths.Data, "kept", "ana", "readings.csv"), by);
        Write(Path.Combine(paths.Logs, "sukrara.log"), by);
        Write(Path.Combine(paths.Root, "updates.json"), by);
        Write(Path.Combine(paths.Stops, "stop.json"), by);
        Write(Path.Combine(paths.Data, "taskbar-entries.txt"), by);
    }

    /// <summary>Every file of a version's folder, with what is in it.</summary>
    static Dictionary<string, string> Files(SukraraPaths paths) => !Directory.Exists(paths.Root) ? []
        : Directory.EnumerateFiles(paths.Root, "*", SearchOption.AllDirectories)
            .ToDictionary(f => Path.GetRelativePath(paths.Root, f), File.ReadAllText);

    static readonly string[] comes = ["settings.json", @"logic\sukrara.db", @"Data\kept\ana\readings.csv"];

    [Fact]
    public void EachVersionHasItsOwnFolderAndBothAreOneSukrara()
    {
        Assert.Equal(Path.Combine(local, "Sukrara"), website.Root);
        // the package's own: the only one that Windows neither shows as another nor backs up
        Assert.Equal(Path.Combine(local, "Packages", SukraraIDs.PackageFamily, "LocalCache", "Sukrara"), store.Root);
        Assert.Equal(
            SingleInstance.NameOf(DataScope.User(local)), SingleInstance.NameOf(DataScope.User(local, Distribution.Store)));
        // the widgets' program finds the Sukrara of its package by the same name
        Assert.Equal(WidgetPipe.Name(DataScope.User(local)), WidgetPipe.Name(DataScope.User(local, Distribution.Store)));
        Assert.NotEqual(SingleInstance.NameOf(DataScope.User(local)), SingleInstance.NameOf(DataScope.User(local + "2")));
    }

    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public void WhatTheOtherHasComesOverAndStaysThereToo(bool toTheStore)
    {
        var (from, to) = toTheStore ? (website, store) : (store, website);
        var other = new OtherVersion(toTheStore ? Distribution.Store : Distribution.Github, local);
        Assert.False(other.IsWaiting);
        Used(from, "yours");
        var before = Files(from);
        Assert.True(other.IsWaiting);
        Assert.True(other.BringOver());
        Assert.Equal(comes.ToDictionary(c => c, _ => "yours"), Files(to).Where(f => f.Key != OtherVersion.CameOver).ToDictionary());
        Assert.Equal(before, Files(from));
        Assert.False(other.IsWaiting);
    }

    /// <summary>What the person is told is what happens: the first versions of the website go on starting with Windows, and a history
    /// that would take the place of a newer one is asked about apart.</summary>
    [Fact]
    public void TheQuestionPromisesNoMoreThanHappens()
    {
        string Asked(bool startsNoMore, bool hasItAll) =>
            new OtherVersion(Distribution.Store, local).TakesOver(startsNoMore, hasItAll).Text;
        var (noMore, uninstall, comes) = (
            L10n.T("If you use this one, the other closes and no longer starts with Windows."),
            L10n.T("If you use this one, the other closes. Uninstall it afterwards, or it will open again with Windows."),
            L10n.T("Your history, your settings and your sign-ins come along."));
        Assert.EndsWith($"{noMore} {comes}", Asked(startsNoMore: true, hasItAll: true));
        Assert.EndsWith($"{uninstall} {comes}", Asked(startsNoMore: false, hasItAll: true));
        Assert.EndsWith(noMore, Asked(startsNoMore: true, hasItAll: false));
        // what this one has from before goes, and that is said
        Used(store, "old");
        Assert.EndsWith(
            L10n.T("Your history, your settings and your sign-ins come along and take the place of this one's."), Asked(startsNoMore: true, hasItAll: true));
    }

    /// <summary>Settings, a log of that time, and whether a source is set up.</summary>
    static void LastUsed(SukraraPaths paths, DateTimeOffset at, bool setUp = true)
    {
        Used(paths, "it");
        new LogicLast(Awaits: setUp, MuteAllUntil: null).Save(paths);
        File.SetLastWriteTimeUtc(Path.Combine(paths.Logs, "sukrara.log"), at.UtcDateTime);
    }

    /// <summary>One is opened while neither runs. The older one never goes on without a word: it asks whoever opened it, lets the newer one
    /// in where it can, and else says so. Where there is nothing to choose, nobody is asked.</summary>
    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public void TheOlderOneIsNeverAloneWithoutAWord(bool theStores)
    {
        var (mine, theirs) = theStores ? (store, website) : (website, store);
        var other = new OtherVersion(theStores ? Distribution.Store : Distribution.Github, local);
        var (before, now) = (DateTimeOffset.UtcNow.AddDays(-2), DateTimeOffset.UtcNow.AddDays(-1));
        OtherVersion.Alone Opened(bool byHand) => other.WhenAlone(OtherVersion.LastUsed(mine), byHand);
        void Both(OtherVersion.Alone byHand, OtherVersion.Alone byWindows) => Assert.Equal((byHand, byWindows), (Opened(true), Opened(false)));

        // the only one
        Both(OtherVersion.Alone.GoesOn, OtherVersion.Alone.GoesOn);
        LastUsed(mine, before);
        Both(OtherVersion.Alone.GoesOn, OtherVersion.Alone.GoesOn);
        LastUsed(theirs, now);
        // a package can't start the website's
        Both(OtherVersion.Alone.AsksWhich, theStores ? OtherVersion.Alone.Tells : OtherVersion.Alone.LetsIn);
        // opened once and never set up, it has nothing to go on with
        LastUsed(theirs, now, setUp: false);
        Both(OtherVersion.Alone.GoesOn, OtherVersion.Alone.GoesOn);
        LastUsed(theirs, now);
        LastUsed(mine, now.AddMinutes(1));
        Both(OtherVersion.Alone.GoesOn, OtherVersion.Alone.GoesOn);
        // new here
        Directory.Delete(mine.Root, recursive: true);
        Both(OtherVersion.Alone.AsksToBring, OtherVersion.Alone.AsksToBring);
    }

    /// <summary>What a start says, starts and turns on, in its order.</summary>
    sealed class Start(OtherVersion mine, SukraraPaths data)
    {
        public readonly List<string> Did = [];
        public bool Yes, Closes = true, Startable = true;
        public LoginItem.Status Login = LoginItem.Status.Off;
        public bool WindowsRefuses;

        public async Task<string[]> Opened(bool byHand, bool? tookOver = null, bool brings = false)
        {
            Did.Clear();
            await mine.Begins(tookOver, () => Did.Add("is used now"), brings, OtherVersion.LastUsed(data), byHand, new(
                (question, no) =>
                {
                    Did.Add($"asks: {question.Title}{(no ? " (no)" : "")}");
                    return Yes;
                },
                news =>
                {
                    Did.Add($"tells: {news.Title}");
                    return Closes;
                },
                failure => Did.Add($"fails: {failure.Title}"),
                () =>
                {
                    Did.Add($"start with Windows, settings: {(File.Exists(data.Settings) ? File.ReadAllText(data.Settings) : "none")}");
                    return new LoginItem(new Startup(Login) { Refuses = WindowsRefuses });
                },
                (app, how) =>
                {
                    if (!Startable) throw new InvalidOperationException("Windows doesn't");
                    Did.Add($"starts: {app} {how}");
                },
                seconds =>
                {
                    Did.Add($"waits {seconds} s");
                    return Task.CompletedTask;
                }));
            // the run writes its log at once
            if (Directory.Exists(data.Logs)) File.SetLastWriteTimeUtc(Path.Combine(data.Logs, "sukrara.log"), DateTime.UtcNow);
            return [.. Did];
        }
    }

    static readonly string said = $"tells: {L10n.T("This isn't the Sukrara you used last")}", asksWhich = $"asks: {L10n.T("Replace this one's history?")} (no)";

    /// <summary>Its own run mustn't make the older one the one used last: until somebody has read that it isn't, each start does the same
    /// again, however often the PC restarts.</summary>
    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task TheOlderOneStandsInUntilSomebodyKnows(bool theStores)
    {
        var (mine, theirs) = theStores ? (store, website) : (website, store);
        var start = new Start(new OtherVersion(theStores ? Distribution.Store : Distribution.Github, local), mine) { Closes = false };
        LastUsed(mine, DateTimeOffset.UtcNow.AddDays(-2));
        LastUsed(theirs, DateTimeOffset.UtcNow.AddDays(-1));
        var used = OtherVersion.LastUsed(mine);
        string[] standsIn = theStores ? ["waits 300 s", said] : [$"starts: {SukraraIDs.PackageAppID} {LaunchPlan.AtSignIn}", "waits 300 s", said];
        for (var i = 0; i < 3; i++)
        {
            Assert.Equal(standsIn, await start.Opened(byHand: false));
            Assert.Equal(used, OtherVersion.LastUsed(mine));
        }
        // Windows doesn't start it: that is known at once
        start.Startable = false;
        Assert.Equal(theStores ? ["waits 300 s", said] : [said], await start.Opened(byHand: false));
        // read: it is the one they use now
        start.Closes = true;
        Assert.Equal([said, "is used now"], (await start.Opened(byHand: false))[^2..]);
        Assert.Empty(await start.Opened(byHand: false));
        Assert.True(OtherVersion.LastUsed(mine) > used);
    }

    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task WhoeverOpensTheOlderOneChoosesItsHistory(bool yes)
    {
        LastUsed(website, DateTimeOffset.UtcNow.AddDays(-2));
        LastUsed(store, DateTimeOffset.UtcNow.AddDays(-1));
        Write(store.Settings, """{"by": "newer"}""");
        var start = new Start(new OtherVersion(Distribution.Github, local), website) { Yes = yes };
        Assert.Equal([asksWhich, "is used now"], await start.Opened(byHand: true));
        Assert.Contains(yes ? "newer" : "it", File.ReadAllText(website.Settings));
        // answered: it is the one they use now, also where Windows starts it
        LastUsed(website, DateTimeOffset.UtcNow);
        Assert.Empty(await start.Opened(byHand: false));
    }

    /// <summary>What one has goes only where it is in the other one too, or somebody was asked. Which of them was used last doesn't say that: a
    /// person may have used each without the other, for weeks.</summary>
    [Fact]
    public async Task WhatIsOnlyInOneIsntReplacedWithoutAsking()
    {
        var (toStore, toWebsite) = (new OtherVersion(Distribution.Store, local), new OtherVersion(Distribution.Github, local));
        bool StoreGoes() => toStore.HasAllOfThis(OtherVersion.LastUsed(store));
        bool WebsiteGoes() => toWebsite.HasAllOfThis(OtherVersion.LastUsed(website));
        // new: it has nothing
        LastUsed(website, DateTimeOffset.UtcNow.AddDays(-9));
        Assert.True(StoreGoes());
        // all of the website's is in the Store's, which goes on without it
        Assert.True(toStore.BringOver());
        LastUsed(store, DateTimeOffset.UtcNow.AddDays(1));
        Assert.True(WebsiteGoes());
        Assert.False(StoreGoes());
        // used again without it
        LastUsed(website, DateTimeOffset.UtcNow.AddDays(2));
        Assert.False(WebsiteGoes());
        // the way to lose months: the older one stood in, somebody closed its box, and opens the newer as it said
        LastUsed(website, DateTimeOffset.UtcNow.AddDays(-9));
        await new Start(toWebsite, website).Opened(byHand: false);
        LastUsed(website, DateTimeOffset.UtcNow.AddDays(3));
        Assert.False(StoreGoes());
        // back: now the website's has it all, and what it had is gone
        Assert.True(toWebsite.BringOver());
        LastUsed(store, DateTimeOffset.UtcNow.AddMinutes(-1));
        Assert.True(StoreGoes());
        Assert.False(WebsiteGoes());
    }

    /// <summary>It starts with Windows from before the copy on, which can take long, and where Windows doesn't let it somebody has to
    /// know: the other one no longer does.</summary>
    [Fact]
    public async Task ItStartsWithWindowsBeforeAnythingElse()
    {
        LastUsed(website, DateTimeOffset.UtcNow);
        var start = new Start(new OtherVersion(Distribution.Store, local), store);
        Assert.Equal(["start with Windows, settings: none", "is used now"], await start.Opened(byHand: true, tookOver: true, brings: true));
        Assert.Equal("it", File.ReadAllText(store.Settings));
        start.WindowsRefuses = true;
        Assert.Equal(
            ["start with Windows, settings: it", $"tells: {L10n.T("Sukrara won't start with Windows")}"], await start.Opened(byHand: false, tookOver: true));
        // the other one didn't: nothing to turn on
        Assert.Empty(await start.Opened(byHand: false, tookOver: false));
        // held: it goes on with what it has, and says so
        using (new FileStream(website.Settings, FileMode.Open, FileAccess.Read, FileShare.None))
            Assert.Equal([$"fails: {L10n.T("Your history didn't come along")}", "is used now"], await start.Opened(byHand: true, tookOver: false, brings: true));
    }

    /// <summary>The website's version has no word from Windows in its start line. What a person opens has a shortcut, a link or a clicked
    /// notification; the installer's first start is theirs too.</summary>
    [Theory]
    [InlineData(Distribution.Github, null, false, false, false, false)]
    [InlineData(Distribution.Github, null, false, true, false, true)]
    [InlineData(Distribution.Github, null, false, false, true, true)]
    [InlineData(Distribution.Github, "sukrara:home", false, false, false, true)]
    [InlineData(Distribution.Github, "----AppNotificationActivated:", false, false, false, true)]
    [InlineData(Distribution.Github, LaunchPlan.AtSignIn, false, true, false, false)]
    [InlineData(Distribution.Store, null, false, false, false, true)]
    [InlineData(Distribution.Store, null, true, false, false, false)]
    [InlineData(Distribution.Store, LaunchPlan.AtSignIn, false, false, false, false)]
    public void WhoOpenedItIsKnown(Distribution version, string? arg, bool startupTask, bool shortcut, bool installed, bool byHand) =>
        Assert.Equal(byHand, OtherVersion.IsByHand(version, arg is null ? [] : [arg], startupTask, shortcut, installed));

    [Fact]
    public void OnlyOneWithASourceIsSetUp()
    {
        var mine = new OtherVersion(Distribution.Store, local);
        Assert.False(mine.IsSetUp);
        LastUsed(store, DateTimeOffset.UtcNow, setUp: false);
        Assert.False(mine.IsSetUp);
        LastUsed(store, DateTimeOffset.UtcNow);
        Assert.True(mine.IsSetUp);
    }

    /// <summary>It is started as at a sign-in, and where Windows doesn't start it this one knows.</summary>
    [Fact]
    public void TheOneUsedLastIsLetIn()
    {
        var mine = new OtherVersion(Distribution.Github, local);
        var started = new List<(string, string)>();
        Assert.True(mine.LetIn((app, how) => started.Add((app, how))));
        Assert.Equal((SukraraIDs.PackageAppID, LaunchPlan.AtSignIn), Assert.Single(started));
        Assert.False(mine.LetIn((_, how) => PackageIdentity.Start("Nobody.Sukrara_0000000000000!Sukrara", how)));
    }

    /// <summary>Back again after weeks: what was used last is what they expect, not what this one had then.</summary>
    [Fact]
    public void ItTakesThePlaceOfWhatThisOneHad()
    {
        Used(website, "old");
        Used(store, "new");
        var other = new OtherVersion(Distribution.Github, local);
        // both were used: nothing comes over unasked
        Assert.False(other.IsWaiting);
        Assert.True(other.BringOver());
        Assert.Equal(comes.ToDictionary(c => c, _ => "new"), Files(website).Where(f => f.Key != OtherVersion.CameOver).ToDictionary());
        Assert.Equal(["Packages", "Sukrara"], Directory.EnumerateFileSystemEntries(local).Select(Path.GetFileName).Order());
    }

    /// <summary>CareLink ends a sign-in whose key is used twice, so only one of the two has it: the one that is used from now on. In the other
    /// it is an empty file, which the logic takes for a lost sign-in, not for nobody's: <i>No data</i> goes on ringing there. Where the rest
    /// didn't come over, it stays where it was.</summary>
    [Fact]
    public void TheCareLinkSignInIsOnlyInOneOfThem()
    {
        Used(website, "yours");
        var (there, here) = (Path.Combine(website.Root, OtherVersion.CareLink), Path.Combine(store.Root, OtherVersion.CareLink));
        Write(there, "sealed");
        var mine = new OtherVersion(Distribution.Store, local);
        using (new FileStream(website.Settings, FileMode.Open, FileAccess.Read, FileShare.None)) Assert.False(mine.BringOver());
        Assert.Equal("sealed", File.ReadAllText(there));
        Assert.True(mine.BringOver());
        Assert.Equal(("sealed", ""), (File.ReadAllText(here), File.ReadAllText(there)));
        // and back
        Assert.True(new OtherVersion(Distribution.Github, local).BringOver());
        Assert.Equal(("sealed", ""), (File.ReadAllText(there), File.ReadAllText(here)));
    }

    [Fact]
    public void AFileThatIsHeldLeavesBothAsTheyWere()
    {
        Used(website, "yours");
        Used(store, "this one's");
        var before = Files(store);
        using (new FileStream(Path.Combine(website.Root, "logic", "sukrara.db"), FileMode.Open, FileAccess.Read, FileShare.None))
            Assert.False(new OtherVersion(Distribution.Store, local).BringOver());
        Assert.Equal(before, Files(store));
        Assert.False(Directory.Exists(store.Root + ".coming"));
        // the other one was never used: nothing to bring, and nothing goes
        Directory.Delete(website.Root, recursive: true);
        Assert.True(new OtherVersion(Distribution.Store, local).BringOver());
        Assert.Equal(before, Files(store));
    }

    /// <summary>The other one starts with Windows, not this: its setup asks, whatever the other's said.</summary>
    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public void ItsSetupAsksForTheStartWithWindowsAgain(bool asks)
    {
        var walked = new SetupFlow();
        walked.Complete(SetupFlow.Step.OpenAtLogin);
        walked.Save(new FileSettingsStore(website.Settings));
        Assert.True(new OtherVersion(Distribution.Store, local).BringOver(asksToStart: asks));
        Assert.Equal(asks, SetupFlow.Load(new FileSettingsStore(store.Settings)).Unfinished.Contains(SetupFlow.Step.OpenAtLogin));
        Assert.DoesNotContain(SetupFlow.Step.OpenAtLogin, SetupFlow.Load(new FileSettingsStore(website.Settings)).Unfinished);
    }

    [Fact]
    public void TheOneUsedLastIsKnownByItsLog()
    {
        Assert.Equal(default, OtherVersion.LastUsed(website));
        Used(website, "a");
        Used(store, "b");
        File.SetLastWriteTimeUtc(Path.Combine(website.Logs, "sukrara.log"), DateTime.UtcNow.AddDays(-1));
        Assert.True(OtherVersion.LastUsed(store) > OtherVersion.LastUsed(website));
        // without its log its settings say it
        var (at, settings) = (DateTime.UtcNow.AddDays(-3), website.Settings);
        Directory.Delete(website.Logs, recursive: true);
        File.SetLastWriteTimeUtc(settings, at);
        Assert.Equal(new DateTimeOffset(at), OtherVersion.LastUsed(website));
    }

    [Fact]
    public void ItSaysThatTheOtherIsInstalledToo()
    {
        var (toStore, toWebsite) = (new OtherVersion(Distribution.Store, local), new OtherVersion(Distribution.Github, local));
        Assert.False(toStore.IsInstalled || toWebsite.IsInstalled);
        Write(Path.Combine(local, "app.mauri.sukrara", "current", "Sukrara.exe"), "");
        Directory.CreateDirectory(Path.Combine(local, "Packages", SukraraIDs.PackageFamily));
        Assert.True(toStore.IsInstalled && toWebsite.IsInstalled);
        Assert.Contains(L10n.T("Sukrara from the website"), toStore.AlsoInstalled("0.1.2"));
        // in Windows' list both have one name, and with the wrong one the history would go
        Assert.Contains("0.1.2", toStore.AlsoInstalled("0.1.2"));
        // a file that isn't a program has none, and nobody is told a wrong one
        Assert.Null(toStore.Number);
        Assert.Contains(L10n.T("Sukrara from the website"), toStore.AlsoInstalled(null));
        File.Copy(typeof(OtherVersion).Assembly.Location, Path.Combine(local, "app.mauri.sukrara", "current", "Sukrara.exe"), overwrite: true);
        Assert.Matches(@"^\d+\.\d+\.\d+$", toStore.Number);
        Assert.Null(PackageIdentity.NumberOf("Nobody.Sukrara_0000000000000"));
        Assert.Contains(L10n.T("Sukrara from the Microsoft Store"), toWebsite.TakesOver(startsNoMore: true, hasItAll: true).Text);
    }

    /// <summary>The other one was ended from outside, and Windows holds its <i>Sukrara may have stopped</i>. That is so until this one
    /// watches: not when it opens, nor while it still waits for glucose.</summary>
    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task WhatTheOtherLeftWithWindowsGoesOnceThisOneWatches(bool theStores)
    {
        var (theirs, name) = theStores ? (website, SukraraIDs.AppID) : (store, SukraraIDs.PackageAppID);
        var other = new OtherVersion(theStores ? Distribution.Store : Distribution.Github, local);
        var (looks, taken) = (0, new List<string>());
        Task Opened() => other.TakeNotices(() => looks == 3, taken.Add, (_, _) =>
        {
            Assert.Empty(taken);
            looks++;
            return Task.CompletedTask;
        }, TestContext.Current.CancellationToken);
        // it was never used, and left nothing
        await Opened();
        Assert.Equal((0, 0), (looks, taken.Count));
        Used(theirs, "theirs");
        await Opened();
        Assert.Equal((3, name), (looks, Assert.Single(taken)));
    }

    sealed class Startup(LoginItem.Status status) : LoginService
    {
        public LoginItem.Status Status { get; private set; } = status;
        public bool Refuses { get; init; }
        public void Register() => Status = Refuses ? Status : LoginItem.Status.On;
        public void Unregister() => Status = LoginItem.Status.Off;
    }

    /// <summary>Exactly one starts with Windows afterwards, and the one that no longer does asks for it when it is used
    /// again.</summary>
    [Fact]
    public void StartWithWindowsGoesFromOneToTheOther()
    {
        var settings = new InMemorySettingsStore();
        var walked = new SetupFlow();
        walked.Complete(SetupFlow.Step.Welcome);
        walked.Complete(SetupFlow.Step.OpenAtLogin);
        walked.Save(settings);
        bool Asks() => SetupFlow.Load(settings).Unfinished.Contains(SetupFlow.Step.OpenAtLogin);
        var login = new LoginItem(new Startup(LoginItem.Status.On));
        Assert.False(Asks());
        Assert.True(OtherVersion.StartsNoMore(login, settings));
        Assert.Equal((LoginItem.Status.Off, true), (login.State, Asks()));
        OtherVersion.StartsInstead(login, settings);
        Assert.Equal((LoginItem.Status.On, false), (login.State, Asks()));
        // it didn't: nothing changes
        Assert.False(OtherVersion.StartsNoMore(new LoginItem(new Startup(LoginItem.Status.Off)), settings));
        Assert.False(Asks());
        // Windows doesn't let this one start: the other no longer does, so it has to be asked for
        var refused = new LoginItem(new Startup(LoginItem.Status.Off) { Refuses = true });
        OtherVersion.StartsInstead(refused, settings);
        Assert.Equal((LoginItem.Status.Off, true), (refused.State, Asks()));
        // Windows starts it since after Sukrara asked: both would start
        var windows = new Startup(LoginItem.Status.Off);
        login = new LoginItem(windows);
        windows.Register();
        Assert.True(OtherVersion.StartsNoMore(login, settings));
        Assert.Equal((LoginItem.Status.Off, true), (windows.Status, Asks()));
    }
}
