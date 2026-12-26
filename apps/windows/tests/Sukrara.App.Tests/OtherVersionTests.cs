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
        Assert.Equal(comes.ToDictionary(c => c, _ => "yours"), Files(to));
        Assert.Equal(before, Files(from));
        Assert.False(other.IsWaiting);
    }

    /// <summary>What the person is told is what happens: the first versions of the website go on starting with Windows, and a history
    /// that would take the place of a newer one is asked about apart.</summary>
    [Fact]
    public void TheQuestionPromisesNoMoreThanHappens()
    {
        string Asked(bool startsNoMore, bool hasItAll) =>
            new OtherVersion(Distribution.Store, local).TakesOver(new(startsNoMore, hasItAll)).Text;
        var (noMore, uninstall, comes) = (
            L10n.T("If you use this one, the other closes and no longer starts with Windows."),
            L10n.T("If you use this one, the other closes. Uninstall it afterwards, or it will open again with Windows."),
            L10n.T("Your history, your settings and your sign-ins come along."));
        Assert.EndsWith($"{noMore} {comes}", Asked(startsNoMore: true, hasItAll: true));
        Assert.EndsWith($"{uninstall} {comes}", Asked(startsNoMore: false, hasItAll: true));
        Assert.EndsWith(noMore, Asked(startsNoMore: true, hasItAll: false));
    }

    /// <summary>Windows starts a package's program minutes after the website's, or never: the website's, used before it, starts it
    /// itself. Where the website's was used last, or the other isn't there, nothing is started.</summary>
    [Fact]
    public void AtSignInTheOlderOneLetsTheNewerInAtOnce()
    {
        var started = new List<string>();
        var (mine, theirs) = (DateTimeOffset.UtcNow.AddDays(-2), DateTimeOffset.UtcNow.AddDays(-1));
        void SignIn(Distribution version, DateTimeOffset lastUsed) => new OtherVersion(version, local).LetIn(lastUsed, started.Add);
        SignIn(Distribution.Github, mine);
        Used(website, "website's");
        Used(store, "store's");
        File.SetLastWriteTimeUtc(Path.Combine(store.Logs, "sukrara.log"), theirs.UtcDateTime);
        SignIn(Distribution.Github, theirs.AddMinutes(1));
        // a package can't start it
        SignIn(Distribution.Store, mine);
        Assert.Empty(started);
        SignIn(Distribution.Github, mine);
        Assert.Equal(SukraraIDs.PackageAppID, Assert.Single(started));
        // uninstalled: Windows took its folder
        Directory.Delete(Path.Combine(local, "Packages"), recursive: true);
        SignIn(Distribution.Github, mine);
        Assert.Single(started);
    }

    /// <summary>Windows itself is asked, and says that there is no such app.</summary>
    [Fact]
    public void WhereWindowsKnowsNoSuchPackageNothingStarts() =>
        Assert.Throws<System.Runtime.InteropServices.COMException>(
            () => PackageIdentity.Start("Nobody.Sukrara_0000000000000!Sukrara", LaunchPlan.AtSignIn));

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
        Assert.Equal(comes.ToDictionary(c => c, _ => "new"), Files(website));
        Assert.Equal(["Packages", "Sukrara"], Directory.EnumerateFileSystemEntries(local).Select(Path.GetFileName).Order());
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
    }

    [Fact]
    public void ItSaysThatTheOtherIsInstalledToo()
    {
        var (toStore, toWebsite) = (new OtherVersion(Distribution.Store, local), new OtherVersion(Distribution.Github, local));
        Assert.False(toStore.IsInstalled || toWebsite.IsInstalled);
        Write(Path.Combine(local, "app.mauri.sukrara", "current", "Sukrara.exe"), "");
        Directory.CreateDirectory(Path.Combine(local, "Packages", SukraraIDs.PackageFamily));
        Assert.True(toStore.IsInstalled && toWebsite.IsInstalled);
        Assert.Contains(L10n.T("Sukrara from the website"), toStore.AlsoInstalled);
        Assert.Contains(L10n.T("Sukrara from the Microsoft Store"), toWebsite.TakesOver(new(StartsNoMore: true, HasItAll: true)).Text);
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
        public void Register() => Status = LoginItem.Status.On;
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
        // Windows starts it since after Sukrara asked: both would start
        var windows = new Startup(LoginItem.Status.Off);
        login = new LoginItem(windows);
        windows.Register();
        Assert.True(OtherVersion.StartsNoMore(login, settings));
        Assert.Equal((LoginItem.Status.Off, true), (windows.Status, Asks()));
    }
}
