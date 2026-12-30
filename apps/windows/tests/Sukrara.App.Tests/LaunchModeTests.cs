// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App.Tests;

public class LaunchModeTests
{
    const string Home = @"C:\Users\u", Local = @"C:\Users\u\AppData\Local";

    /// <summary>A file system with one git checkout at C:\Users\u\repo.</summary>
    static readonly Func<string, bool> Exists = p => p == @"C:\Users\u\repo\.git";

    static readonly BuildInfo Installed = new(false, @"C:\Program Files\Sukrara");
    static readonly BuildInfo Downloaded = new(false, @"C:\Users\u\Downloads\Sukrara");
    static readonly BuildInfo RepoRelease = new(false, @"C:\Users\u\repo\apps\windows\artifacts\bin\Sukrara\release");
    static readonly BuildInfo DebugBuild = new(true, @"C:\Program Files\Sukrara");

    static LaunchPlan Plan(BuildInfo build, string[]? args = null, params (string, string)[] env) => LaunchPlan.Parse(
        args ?? [], build, k => env.FirstOrDefault(e => e.Item1 == k).Item2, Home, Local, Exists);

    static LaunchError Refused(Action launch) => Assert.Throws<LaunchException>(launch).Error;

    static readonly (string, string) Dev = ("SUKRARA_DEV", "1");

    [Fact]
    public void TheInstalledAppStartsEverythingWithThePersonsData()
    {
        foreach (var build in new[] { Installed, Downloaded })
        {
            var p = Plan(build);
            Assert.IsType<LaunchMode.Normal>(p.Mode);
            Assert.Equal(ServicesPlan.All.Enabled.Except([Service.WidgetFeed]), p.Services.Enabled);
            Assert.Equal(DataScope.User(Local), p.Data);
            Assert.Equal(@"C:\Users\u\AppData\Local\Sukrara", p.Data.Paths.Root);
            Assert.Equal("app.mauri.sukrara", p.Data.SecretsService);
            Assert.False(p.Data.IsIsolated);
            Assert.False(p.IsOffline);
        }
    }

    /// <summary>Windows shows no widgets of a program that isn't a package: the website's version makes nothing for them, whatever
    /// asks.</summary>
    [Fact]
    public void OnlyThePackageFeedsWidgets()
    {
        var website = Plan(Installed);
        Assert.False(website.Services.LimitedBy(ServicesPlan.All).Allows(Service.WidgetFeed));
        var made = new AppServices(website);
        new ServicesPlan(Service.WidgetFeed).LimitedBy(website.Services).Start(made);
        Assert.Null(made.Widgets);
        var store = Plan(Installed with { Distribution = Distribution.Store });
        // it asks the Store for its updates, and keeps its data in its package's own folder
        Assert.Equal(ServicesPlan.All.Enabled, store.Services.Enabled);
        Assert.Equal(DataScope.User(Local, Distribution.Store), store.Data);
        Assert.False(store.Data.IsIsolated);
        made = new AppServices(store);
        new ServicesPlan(Service.WidgetFeed).LimitedBy(store.Services).Start(made);
        using var widgets = made.Widgets;
        Assert.NotNull(widgets);
        // the tests' own process is no package
        Assert.Equal(Distribution.Github, PackageIdentity.Distribution);
    }

    /// <summary>The Store installs its version's updates; Sukrara only asks it whether there is one.</summary>
    [Fact]
    public void TheStoreVersionDoesntUpdateItself()
    {
        var p = Plan(Installed with { Distribution = Distribution.Store });
        Assert.Equal(Distribution.Store, p.Distribution);
        Assert.True(p.Services.Allows(Service.Updater));
        Assert.False(p.Distribution.HasOwnUpdater());
        // a dev copy of either version stays offline
        var dev = Plan(RepoRelease with { Distribution = Distribution.Store }, null, Dev);
        Assert.Equal(ServicesPlan.None, dev.Services);
        Assert.Equal(Distribution.Store, dev.Distribution);
    }

    [Theory]
    [InlineData("-bogus")]
    [InlineData("selftest")]
    [InlineData("-snapshot", "card", @"C:\out")]
    public void AnArgumentIsRefused(params string[] args)
    {
        foreach (var build in new[] { Installed, DebugBuild })
        {
            var error = Refused(() => Plan(build, args, Dev));
            Assert.Equal(new LaunchError.UnknownArgument(args[0]), error);
            Assert.Equal(2, error.ExitCode);
        }
    }

    /// <summary>A notification clicked while Sukrara wasn't running starts it as its own icon does; nothing else may ride
    /// along.</summary>
    [Fact]
    public void AClickedNotificationStartsTheApp()
    {
        const string clicked = "----AppNotificationActivated:";
        Assert.Equal(Plan(Installed), Plan(Installed, [clicked]));
        Assert.Equal(Plan(Installed), Plan(Installed, [clicked, "-Embedding"]));
        // and the person's sign-in
        Assert.Equal(Plan(Installed), Plan(Installed, [LaunchPlan.AtSignIn]));
        Assert.IsType<LaunchError.UnknownArgument>(Refused(() => Plan(Installed, [LaunchPlan.AtSignIn, "x"])));
        foreach (var args in new string[][] { [clicked, "x"], [clicked + "x"], ["-Embedding"], [clicked, "-Embedding", "x"] })
            Assert.IsType<LaunchError.UnknownArgument>(Refused(() => Plan(Installed, args)));
        // a dev build still needs its opt-in
        Assert.IsType<LaunchError.DevBuildNeedsOptIn>(Refused(() => Plan(RepoRelease, [clicked])));
    }

    /// <summary>A link starts the app with it, alone: a link's text can't bring an argument of its own.</summary>
    [Fact]
    public void ALinkOfOursStartsTheApp()
    {
        const string invite = "sukrara:join#AAAA";
        Assert.Equal(Plan(Installed), Plan(Installed, [invite]));
        Assert.Equal(invite, LaunchPlan.LinkIn([invite]));
        Assert.Null(LaunchPlan.LinkIn([]));
        foreach (var args in new string[][] { [invite, "x"], ["x", invite], ["https://example.com/join#AAAA"], ["sukrara"] })
        {
            Assert.Null(LaunchPlan.LinkIn(args));
            Assert.IsType<LaunchError.UnknownArgument>(Refused(() => Plan(Installed, args)));
        }
        Assert.Equal(
            """
            "C:\S\Sukrara.exe" "%1"
            """, new SukraraLinks(new UrlScheme("x", "x"), @"C:\S\Sukrara.exe").Command);
    }

    /// <summary>The installer runs the app in four ways, and in no other; as a launch each of them is refused.</summary>
    [Fact]
    public void OnlyTheInstallersOwnArgumentsAreTheInstallers()
    {
        foreach (var hook in new[] { "--veloapp-install", "--veloapp-updated", "--veloapp-obsolete", "--veloapp-uninstall" })
        {
            Assert.True(LaunchPlan.FromInstaller([hook, "1.2.3"]));
            Assert.False(LaunchPlan.FromInstaller([hook]));
            Assert.False(LaunchPlan.FromInstaller([hook, "1.2.3", "x"]));
            Assert.IsType<LaunchError.UnknownArgument>(Refused(() => Plan(Installed, [hook, "1.2.3"])));
        }
        foreach (var args in new string[][] { [], ["--veloapp-firstrun", "1.2.3"], ["--Veloapp-install", "1.2.3"], ["1.2.3", "--veloapp-install"] })
            Assert.False(LaunchPlan.FromInstaller(args));
    }

    [Fact]
    public void DevBuildsAreRecognised()
    {
        Assert.False(Installed.IsDevBuild(Home, Exists));
        Assert.False(Downloaded.IsDevBuild(Home, Exists));
        Assert.True(RepoRelease.IsDevBuild(Home, Exists));
        Assert.True(DebugBuild.IsDevBuild(Home, Exists));
        // Windows' paths don't tell upper from lower case
        Assert.False(new BuildInfo(false, @"c:\users\U\Downloads\Sukrara").IsDevBuild(Home, p => p == @"c:\users\U\.git"));
    }

    [Fact]
    public void ADotfilesRepoInTheHomeFolderDoesNotMakeTheInstalledAppADevBuild()
    {
        static bool Dotfiles(string p) => p is @"C:\Users\u\.git" or @"C:\Users\u\repo\.git";
        Assert.False(Downloaded.IsDevBuild(Home, Dotfiles));
        Assert.False(Installed.IsDevBuild(Home, Dotfiles));
        Assert.True(RepoRelease.IsDevBuild(Home, Dotfiles));
    }

    [Theory]
    [InlineData(@"C:\Users\u\AppData\Local\Sukrara")]
    [InlineData(@"c:\users\u\appdata\local\sukrara\")]
    [InlineData(@"C:\Users\u\AppData\Local\Sukrara\..\Sukrara")]
    [InlineData(@"C:\Users\u\AppData\Local")]
    [InlineData(@"C:\Users\u")]
    public void ADevRunNeverUsesTheInstalledAppsFolder(string home)
    {
        var error = Refused(() => Plan(RepoRelease, null, Dev, ("SUKRARA_DEV_HOME", home)));
        Assert.Equal(new LaunchError.DevHomeIsUserHome(), error);
        Assert.Equal(2, error.ExitCode);
    }

    /// <summary>A path that only looks like another one: a dev run through it would write the person's real settings.
    /// (A junction, since a symbolic link needs rights a PC may not give.)</summary>
    [Fact]
    public void ALinkToTheUsersDataIsTheUsersData()
    {
        var there = Directory.CreateTempSubdirectory("sukrara-launch").FullName;
        try
        {
            var data = Directory.CreateDirectory(Path.Combine(there, "Local", "Sukrara")).FullName;
            var link = Path.Combine(there, "link");
            using (var made = System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(
                "cmd.exe", ["/c", "mklink", "/J", link, data])
            { CreateNoWindow = true, RedirectStandardOutput = true })!)
                made.WaitForExit();
            Assert.Equal(BuildInfo.Real(data), BuildInfo.Real(link), ignoreCase: true);
            Assert.Equal(BuildInfo.Real(data), BuildInfo.Real(@"\\?\" + data), ignoreCase: true);
            foreach (var dev in new[] { data, link, link + @"\", @"\\?\" + data })
                Assert.IsType<LaunchError.DevHomeIsUserHome>(Assert.Throws<LaunchException>(() => LaunchPlan.Parse(
                    [], DebugBuild, k => k == "SUKRARA_DEV" ? "1" : k == "SUKRARA_DEV_HOME" ? dev : null,
                    Path.Combine(there, "home"), Path.Combine(there, "Local"), _ => false)).Error);
            Directory.Delete(link); // the link alone: what it leads to stays until the end
        }
        finally { Directory.Delete(there, recursive: true); }
    }

    [Fact]
    public void ADevBuildWithoutOptInIsRefused()
    {
        foreach (var build in new[] { RepoRelease, DebugBuild })
        {
            var error = Refused(() => Plan(build));
            Assert.Equal(new LaunchError.DevBuildNeedsOptIn(build.Folder), error);
            Assert.Equal(3, error.ExitCode);
            Refused(() => Plan(build, null, ("SUKRARA_DEV", "yes")));
        }
    }

    [Fact]
    public void ADevBuildRunsOfflineWithItsOwnData()
    {
        var p = Plan(RepoRelease, null, Dev);
        Assert.IsType<LaunchMode.Normal>(p.Mode);
        Assert.Equal(ServicesPlan.None, p.Services);
        Assert.True(p.IsOffline);
        Assert.True(p.Data.IsIsolated);
        Assert.Equal("app.mauri.sukrara.dev", p.Data.SecretsService);
        Assert.Equal(@"C:\Users\u\AppData\Local\Sukrara.dev", p.Data.Paths.Root);
        Assert.Equal(@"D:\dev", Plan(RepoRelease, null, Dev, ("SUKRARA_DEV_HOME", @"D:\dev")).Data.Paths.Root);
    }

    [Fact]
    public void MadeUpDataIsForDebugBuildsOnly()
    {
        (string, string) fixture = ("SUKRARA_FIXTURE", "1");
        var p = Plan(DebugBuild, null, Dev, fixture);
        Assert.IsType<LaunchMode.Fixture>(p.Mode);
        Assert.True(p.IsOffline);
        Assert.Equal(new LaunchError.DebugOnly(), Refused(() => Plan(RepoRelease, null, Dev, fixture)));
        // the installed app doesn't look at it
        Assert.IsType<LaunchMode.Normal>(Plan(Installed, null, Dev, fixture).Mode);
    }

    [Fact]
    public void ASnapshotIsOfflineIsolatedAndDebugOnly()
    {
        var request = new SnapshotRequest("card", @"C:\out");
        var p = LaunchPlan.ForSnapshot(request, DebugBuild, @"C:\scratch");
        Assert.Equal(new LaunchMode.Snapshot(request), p.Mode);
        Assert.Equal(ServicesPlan.None, p.Services);
        Assert.Equal(DataScope.Isolated(@"C:\scratch"), p.Data);
        Assert.Equal(
            new LaunchError.DebugOnly(), Refused(() => LaunchPlan.ForSnapshot(request, Installed, @"C:\scratch")));
    }

    [Fact]
    public void OnlyTheAppMakesASound()
    {
        Assert.True(new LaunchMode.Normal().MakesSound);
        Assert.False(new LaunchMode.Fixture().MakesSound);
        Assert.False(new LaunchMode.Test().MakesSound);
        Assert.False(new LaunchMode.Snapshot(new SnapshotRequest("card", "x")).MakesSound);
    }

    [Fact]
    public void ThePlanIsAnUpperLimitOnThePersonsChoices()
    {
        var wanted = new ServicesPlan(Service.Relays | Service.Alerts | Service.Notifications);
        Assert.Equal(wanted, ServicesPlan.All.LimitedBy(wanted));
        Assert.Equal(ServicesPlan.None, ServicesPlan.None.LimitedBy(ServicesPlan.All));
        Assert.False(ServicesPlan.All.LimitedBy(wanted).Allows(Service.Lan));
        Assert.False(ServicesPlan.None.Allows(Service.None));
    }

    sealed class Recorder : IServiceStarting
    {
        public readonly List<Service> Started = [];
        public void Start(Service service) => Started.Add(service);
    }

    [Fact]
    public void ItStartsExactlyWhatThePlanAllowsInOrder()
    {
        var some = new Recorder();
        new ServicesPlan(Service.Ble | Service.Alerts | Service.Notifications).Start(some);
        Assert.Equal([Service.Notifications, Service.Ble, Service.Alerts], some.Started);
        var all = new Recorder();
        ServicesPlan.All.Start(all);
        Assert.Equal(Enum.GetValues<Service>().Where(s => s != Service.None), all.Started);
        Assert.Equal(Service.Restart, all.Started[0]);
        var none = new Recorder();
        Plan(DebugBuild, null, Dev).Services.Start(none);
        Assert.Empty(none.Started);
    }
}
