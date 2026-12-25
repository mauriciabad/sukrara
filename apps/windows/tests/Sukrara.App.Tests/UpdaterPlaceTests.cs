// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Diagnostics;
using Sukrara.Core;
using Sukrara.Desktop;
using Velopack.Locators;

namespace Sukrara.App.Tests;

/// <summary>Sukrara in a folder as Velopack installs it, without installing anything: which files are where, and what would
/// be started.</summary>
public sealed class UpdaterPlaceTests : IDisposable
{
    readonly string root = Path.Combine(Path.GetTempPath(), "sukrara-place-" + Guid.NewGuid().ToString("N"));
    readonly FakeLink link = new();
    readonly Installed installed;
    readonly VelopackPlace place;

    string Packages => Path.Combine(root, "packages");
    string Running => Path.Combine(Packages, "app.mauri.sukrara-0.1.0-win-x64-full.nupkg");

    public UpdaterPlaceTests()
    {
        Directory.CreateDirectory(Packages);
        File.WriteAllBytes(Path.Combine(root, "Update.exe"), []);
        Directory.CreateDirectory(Path.Combine(root, "current"));
        File.WriteAllText(Path.Combine(root, "current", "sq.version"), "0.1.0");
        // the installer leaves the running version's package
        File.WriteAllBytes(Running, UpdateMaker.Package("0.1.0"));
        installed = new Installed(root, Packages);
        place = new VelopackPlace(installed, link);
    }

    public void Dispose() => Directory.Delete(root, recursive: true);

    static CancellationToken Test => TestContext.Current.CancellationToken;

    /// <summary>Velopack's own stand-in for an installed app, whose programs only say what they were started with.</summary>
    sealed class Installed(string root, string packages) : TestVelopackLocator(
        VelopackPlace.PackageID, "0.1.0", packages, Path.Combine(root, "current"), root, Path.Combine(root, "Update.exe")),
        IProcessImpl
    {
        public List<string> Started { get; } = [];
        public override IProcessImpl Process => this;
        string IProcessImpl.GetCurrentProcessPath() => Path.Combine(AppContentDir!, "Sukrara.exe");
        uint IProcessImpl.GetCurrentProcessId() => 4321;
        void IProcessImpl.StartProcess(string exePath, IEnumerable<string> args, string workDir, bool showWindow) =>
            Started.Add($"{Path.GetFileName(exePath)} {string.Join(' ', args)}");
        void IProcessImpl.Exit(int exitCode) => throw new InvalidOperationException("Sukrara quits by itself, in order");
    }

    sealed class FakeLink : BackLink
    {
        public string? Command { get; private set; }
        public void Set(string command) => Command = command;
        public void Remove() => Command = null;
    }

    /// <summary>Uninstalling deletes the folder it was installed in: never the one with the readings, one above it or one in
    /// it.</summary>
    [Fact]
    public void ItIsNeverInstalledWhereTheReadingsAre()
    {
        const string local = @"C:\Users\ana\AppData\Local";
        var app = Path.Combine(local, VelopackPlace.PackageID) + @"\";
        var data = SukraraPaths.User(local).Root + @"\";
        Assert.False(app.StartsWith(data, StringComparison.OrdinalIgnoreCase));
        Assert.False(data.StartsWith(app, StringComparison.OrdinalIgnoreCase));
    }

    [Fact]
    public async Task AnUpdateIsKeptBesideTheVersionThatRuns()
    {
        Assert.Null(place.Ready);
        await place.Keep(new Version(0, 2, 0), UpdateMaker.Package("0.2.0"), Test);
        Assert.Equal(new Version(0, 2, 0), place.Ready);
        // nothing was started, and nothing offers to go back from what isn't in place
        Assert.Empty(installed.Started);
        Assert.Null(link.Command);
        // Velopack keeps only the newest: the running version's was put aside first
        Assert.False(File.Exists(Running));
        Assert.True(place.CanGoBack);
        // a newer one takes its place
        await place.Keep(new Version(0, 3, 0), UpdateMaker.Package("0.3.0"), Test);
        Assert.Equal(new Version(0, 3, 0), place.Ready);
        place.Drop();
        Assert.Null(place.Ready);
        Assert.True(place.CanGoBack);
    }

    [Fact]
    public async Task VelopackSwapsOnceSukraraEndedAndTheButtonPutsTheOldOneBack()
    {
        await place.Keep(new Version(0, 2, 0), UpdateMaker.Package("0.2.0"), Test);
        Assert.True(place.RestartsAfterThis());
        Assert.Equal(
            [
                $"Update.exe --silent apply --package {Path.Combine(Packages, "app.mauri.sukrara-0.2.0-full.nupkg")} "
                + $"--waitPid 4321 --rootDir {root} --packageDir {Packages}",
            ],
            installed.Started);
        var before = Path.Combine(root, "before", "0.1.0.nupkg");
        Assert.True(File.Exists(before));
        Assert.Equal(
            $"\"{Path.Combine(Environment.SystemDirectory, "cmd.exe")}\" /d /c \"\"{Path.Combine(root, "before", "back.cmd")}\"\"",
            link.Command);
        // the new version watches: neither is needed
        place.ForgetBefore();
        Assert.False(place.CanGoBack || Directory.Exists(Path.Combine(root, "before")));
        Assert.Null(link.Command);
    }

    /// <summary>Velopack broke between putting the old version aside and the new one in its place: there is no version, nor
    /// what Velopack knows the app by. The link's own command is run, with a program in Update.exe's place that writes down
    /// what it is asked.</summary>
    [Theory, InlineData("Sukrara"), InlineData("Ana & Ñoño (50 %) ^!")]
    public void TheWayBackWorksWithoutAnyVersionInPlace(string folder)
    {
        var home = Path.Combine(root, folder);
        var before = new VersionBefore(home, link);
        Directory.CreateDirectory(Path.Combine(home, "current"));
        File.WriteAllText(Path.Combine(home, "current", "sq.version"), "0.1.0");
        File.WriteAllBytes(Path.Combine(home, "running.nupkg"), UpdateMaker.Package("0.1.0"));
        before.Take(new Version(0, 1, 0), Path.Combine(home, "running.nupkg"));
        before.Offer();
        Directory.Delete(Path.Combine(home, "current"), recursive: true);
        var script = Path.Combine(home, "before", "back.cmd");
        var updater = @"""%HOME_OF%\Update.exe""";
        Assert.Contains($"start \"\" {updater}", File.ReadAllText(script), StringComparison.Ordinal);
        File.WriteAllText(script, File.ReadAllText(script).Replace(
            $"\"\" {updater}", $"\"\" /b \"{LogicRig.Program}\"", StringComparison.Ordinal));
        var said = Path.Combine(home, "said.txt");
        var end = link.Command!.IndexOf('"', 1);
        var start = new ProcessStartInfo(link.Command[1..end], link.Command[(end + 2)..]) { CreateNoWindow = true, UseShellExecute = false };
        start.Environment["SUKRARA_SAID_TO"] = said;
        using (var run = Process.Start(start)!)
            if (!run.WaitForExit(20_000)) { run.Kill(entireProcessTree: true); Assert.Fail("the way back never ended"); }
        Assert.True(SpinWait.SpinUntil(() => File.Exists(said), 20_000));
        Assert.Equal("0.1.0", File.ReadAllText(Path.Combine(home, "current", "sq.version")));
        Assert.Equal(
            ["--silent", "apply", "--package", Path.Combine(home, "before", "0.1.0.nupkg"), "--rootDir", home, "--packageDir",
                Path.Combine(home, "packages")],
            File.ReadAllLines(said));
    }

    /// <summary>Velopack's own errors are plain ones, which nobody catches: as they were, they ended Sukrara, and its alerts.
    /// </summary>
    [Fact]
    public async Task WhatVelopackThrowsIsAnUpdateThatFailed()
    {
        // it can't lock its folder: another Update.exe has it
        using (new FileStream(Path.Combine(Packages, ".velopack_lock"), FileMode.Create, FileAccess.ReadWrite, FileShare.None))
        {
            var e = await Assert.ThrowsAsync<UpdateException>(
                () => place.Keep(new Version(0, 2, 0), UpdateMaker.Package("0.2.0"), Test));
            Assert.Equal(UpdateFailure.Disk, e.Why);
        }
        // it can't write into it
        Directory.Delete(Packages, recursive: true);
        File.WriteAllText(Packages, "a file where the folder should be");
        Assert.Equal(UpdateFailure.Disk, (await Assert.ThrowsAsync<UpdateException>(
            () => place.Keep(new Version(0, 2, 0), UpdateMaker.Package("0.2.0"), Test))).Why);
        Assert.Null(place.Ready);
        Assert.False(place.RestartsAfterThis());
        File.Delete(Packages);
        Directory.CreateDirectory(Packages);
        // called off is no failure
        using var off = new CancellationTokenSource();
        await off.CancelAsync();
        await Assert.ThrowsAnyAsync<OperationCanceledException>(
            () => place.Keep(new Version(0, 2, 0), UpdateMaker.Package("0.2.0"), off.Token));
    }

    [Fact]
    public async Task WithoutTheUpdaterOrAnUpdateNothingEnds()
    {
        Assert.False(place.RestartsAfterThis());
        await place.Keep(new Version(0, 2, 0), UpdateMaker.Package("0.2.0"), Test);
        File.Delete(Path.Combine(root, "Update.exe"));
        Assert.False(place.RestartsAfterThis());
        Assert.Empty(installed.Started);
    }

    [Fact]
    public async Task WithoutThePackageOfTheVersionThatRunsThereIsNoButton()
    {
        File.Delete(Running);
        await place.Keep(new Version(0, 2, 0), UpdateMaker.Package("0.2.0"), Test);
        Assert.True(place.RestartsAfterThis());
        Assert.False(place.CanGoBack);
        Assert.Null(link.Command);
    }

    // MARK: removed

    sealed class FakeLogin(LoginItem.Status status, bool fails = false) : LoginService
    {
        public LoginItem.Status Status { get; private set; } = status;
        public void Register() => throw new InvalidOperationException();
        public void Unregister()
        {
            if (fails) throw new UnauthorizedAccessException();
            Status = LoginItem.Status.Off;
        }
    }

    [Fact]
    public void RemovedNothingOfSukraraIsHeardAgain()
    {
        var login = new FakeLogin(LoginItem.Status.On);
        link.Set("back");
        var (links, notices, clicks, taskbar, again) = (0, 0, 0, 0, 0);
        InstallHooks.Removed(login, link, () => links++, () => notices++, () => clicks++, () => taskbar++, () => again++);
        Assert.Equal((LoginItem.Status.Off, null, 1, 1, 1, 1, 1), (login.Status, link.Command, links, notices, clicks, taskbar, again));
        // switched off in Windows' own list it is still there
        login = new FakeLogin(LoginItem.Status.NeedsApproval);
        InstallHooks.Removed(login, link, () => { }, () => { }, () => { }, () => { }, () => again++);
        Assert.Equal((LoginItem.Status.Off, 2), (login.Status, again));
        // it never started with Windows, or somebody turned it off: that was their answer
        InstallHooks.Removed(login, link, () => { }, () => { }, () => { }, () => { }, () => again++);
        Assert.Equal(2, again);
        // and what fails keeps nothing else from going
        InstallHooks.Removed(
            new FakeLogin(LoginItem.Status.On, fails: true), link, () => throw new UnauthorizedAccessException(),
            () => notices++, () => clicks++, () => taskbar++, () => again++);
        Assert.Equal((2, 2, 2, 2), (notices, clicks, taskbar, again));
    }

    /// <summary>Installed again over the settings that stayed, the setup asks for <i>Start with Windows</i>: its entry went with the
    /// installation before, and the settings said it was done.</summary>
    [Fact]
    public void InstalledAgainItAsksForTheStartWithWindows()
    {
        var root = Directory.CreateTempSubdirectory("sukrara-again-");
        try
        {
            var paths = new SukraraPaths(root.FullName);
            InstallHooks.AskAgain(paths);
            Assert.False(File.Exists(paths.Settings));
            var done = new SetupFlow(SetupPages.Steps.Aggregate(
                ValueMap<SetupFlow.Step, SetupFlow.StepState>.Empty, (all, s) => all.With(s, SetupFlow.StepState.Done)));
            Assert.True(done.IsComplete);
            done.Save(new FileSettingsStore(paths.Settings));
            InstallHooks.AskAgain(paths);
            var next = SetupFlow.Load(new FileSettingsStore(paths.Settings));
            Assert.True(next.NeedsFinishing);
            Assert.Equal([SetupFlow.Step.OpenAtLogin], next.Unfinished);
            Assert.Equal(SetupFlow.Step.OpenAtLogin, next.Current);
        }
        finally { root.Delete(recursive: true); }
    }

    /// <summary>The data goes only with the person's yes, whole, also when Windows still holds a file for a moment.</summary>
    [Fact]
    public async Task RemovedTheDataGoesOnlyWhenAsked()
    {
        var paths = new SukraraPaths(Path.Combine(root, "Sukrara"));
        InstallHooks.TheData(paths, () => throw new InvalidOperationException("nothing is there to ask about"), Failed);
        Directory.CreateDirectory(paths.Data);
        File.WriteAllText(paths.Settings, "{}");
        var held = Path.Combine(paths.Data, "sukrara.db");
        File.WriteAllText(held, "1");
        InstallHooks.TheData(paths, () => false, Failed);
        Assert.True(File.Exists(held));
        var file = new FileStream(held, FileMode.Open, FileAccess.Read, FileShare.None);
        var letsGo = Task.Delay(500, TestContext.Current.CancellationToken).ContinueWith(_ => file.Dispose(), TaskScheduler.Default);
        InstallHooks.TheData(paths, () => true, Failed);
        await letsGo;
        Assert.False(Directory.Exists(paths.Root));

        static void Failed(string folder) => Assert.Fail(folder);
    }

    [Fact]
    public void DataThatCantGoIsSaid()
    {
        var paths = new SukraraPaths(Path.Combine(root, "Held"));
        Directory.CreateDirectory(paths.Root);
        string? said = null;
        using (new FileStream(paths.Settings, FileMode.Create, FileAccess.Write, FileShare.None))
            InstallHooks.TheData(paths, () => true, folder => said = folder);
        Assert.Equal(paths.Root, said);
    }

    [Fact]
    public void WhatStartedThisProcessIsKnown()
    {
        Assert.Equal(["C:\\a b\\Update.exe", "--uninstall", "--silent"], ParentProcess.Split("\"C:\\a b\\Update.exe\" --uninstall --silent"));
        Assert.NotEmpty(ParentProcess.Arguments());
    }

    [Theory]
    [InlineData("--veloapp-install")]
    [InlineData("--veloapp-updated")]
    [InlineData("--veloapp-obsolete")]
    public void InstalledOrUpdatedItEndsAtOnce(string hook)
    {
        string[] args = [hook, "0.2.0"];
        Assert.True(LaunchPlan.FromInstaller(args));
        Assert.Equal(0, InstallHooks.Run(args, () => Assert.Fail("only a removal")));
    }

    // MARK: the programs that end first

    [Fact]
    public void AllOfSukrarasProgramsEndBeforeTheFolderIsReplaced()
    {
        var left = 3;
        var waited = 0.0;
        Assert.True(OwnPrograms.WaitForTheOthers(
            running: () => left-- > 0 ? ["Sukrara.Restart"] : [], wait: s => waited += s));
        Assert.InRange(waited, 0.2, 0.4);
        // one that doesn't end is Velopack's to end, and doesn't hold the update
        waited = 0;
        Assert.False(OwnPrograms.WaitForTheOthers(running: () => ["Sukrara.Restart"], wait: s => waited += s));
        Assert.InRange(waited, OwnPrograms.Patience - 0.2, OwnPrograms.Patience + 0.2);
        // Velopack waits a minute for the app itself
        Assert.True(OwnPrograms.Patience < 60);
    }

    /// <summary>Every program Sukrara's projects make for its folder is on the list. The widgets' is only in the Store's package,
    /// which no updater of ours touches.</summary>
    [Fact]
    public void TheListHasEveryProgramOfTheFolder()
    {
        var src = Path.GetFullPath(Path.Combine(Testing.Contracts.Root, "..", "apps", "windows", "src"));
        var package = File.ReadAllText(Path.Combine(src, "..", "package", "Package.targets"));
        var programs = Directory.EnumerateFiles(src, "*.csproj", SearchOption.AllDirectories)
            .Where(p => File.ReadAllText(p).Contains("<OutputType>WinExe</OutputType>", StringComparison.Ordinal)
                && !package.Contains($"/{Path.GetFileName(p)}\"", StringComparison.Ordinal))
            .Select(p => Path.GetFileNameWithoutExtension(p)!)
            // and the logic's, which another project makes (docs/67)
            .Append(Path.GetFileNameWithoutExtension(LogicCommand.Java));
        Assert.Equal(programs.Order(StringComparer.Ordinal), OwnPrograms.Names.Order(StringComparer.Ordinal));
    }
}
