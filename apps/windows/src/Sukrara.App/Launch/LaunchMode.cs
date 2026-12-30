// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Numerics;
using Sukrara.Core;

namespace Sukrara.App;

// The one gate between a launch and the person's real devices and data (CLAUDE.md: test and snapshot runs never touch
// the owner's devices). Pure: everything it decides on is passed in, so LaunchModeTests covers every case. The Mac's
// LaunchMode.swift tells what happened before it existed: a stale debug build followed the wearer with the real key, and
// a snapshot run joined the phone over Bluetooth.

/// <summary>What this process is for.</summary>
public abstract record LaunchMode
{
    LaunchMode() { }

    /// <summary>The tray app.</summary>
    public sealed record Normal : LaunchMode;

    /// <summary>An offline render of one surface (<c>Sukrara.Snap</c>, debug builds only).</summary>
    public sealed record Snapshot(SnapshotRequest Request) : LaunchMode;

    /// <summary>The tray app, offline, with a made-up wearer's readings (<c>SUKRARA_FIXTURE=1</c> on a dev run, debug
    /// builds only): for pictures and the smoke test. Nothing leaves the process.</summary>
    public sealed record Fixture : LaunchMode;

    /// <summary>The unit tests' process.</summary>
    public sealed record Test : LaunchMode;

    /// <summary>Whether this process may make a sound on the PC it runs on: only the app. A test or a render that beeps
    /// is taken for an alert by whoever listens for them there.</summary>
    public bool MakesSound => this is Normal;
}

public sealed record SnapshotRequest(string Surface, string OutputDirectory);

/// <summary>Something that reaches outside the process: the person's sensor or phone, relays, notifications, the
/// widget, the network (the updater), Windows' startup apps, the camera, and a process that outlives this one. In the
/// order they start.</summary>
[Flags]
public enum Service
{
    None = 0,
    /// <summary>Starting again after a crash, and the record of it. First: whatever fails after it is mended.</summary>
    Restart = 1 << 0,
    /// <summary>Next: the alerts need them when they start.</summary>
    Notifications = 1 << 1,
    Ble = 1 << 2,
    Relays = 1 << 3,
    Alerts = 1 << 4,
    WidgetFeed = 1 << 5,
    Updater = 1 << 6,
    LoginItem = 1 << 7,
    /// <summary>Juggluco's web server on the home network (made idle; it connects only while the person's switch is
    /// on).</summary>
    Lan = 1 << 8,
    /// <summary>The online sources, each made idle: it calls out only while it is the person's source.</summary>
    Nightscout = 1 << 9,
    LibreLinkUp = 1 << 10,
    DexcomShare = 1 << 11,
    CareLink = 1 << 12,
    EasyView = 1 << 13,
    /// <summary>The PC's camera for the follow step's QR scanner (it runs only while the scanner is on screen).
    /// </summary>
    Camera = 1 << 14,
    /// <summary>Windows opens <c>sukrara:</c> links with this copy, and offers its pages on the taskbar button.</summary>
    Links = 1 << 15,
}

/// <summary>The services a launch MAY start: an upper limit. The app ANDs it with the person's settings
/// (<see cref="LimitedBy"/>) and starts services only through <see cref="Start"/>.</summary>
public readonly record struct ServicesPlan(Service Allowed)
{
    public static readonly ServicesPlan None = new(Service.None);

    public static readonly ServicesPlan All = new(Enum.GetValues<Service>().Aggregate((a, b) => a | b));

    /// <summary>Everything the installed app of <paramref name="distribution"/> starts: all, except the widgets' feed in the
    /// website's version (Windows shows no widgets of it).</summary>
    public static ServicesPlan AllFor(Distribution distribution) =>
        new(All.Allowed & ~(distribution.HasWidgets() ? Service.None : Service.WidgetFeed));

    public bool Allows(Service service) => service != Service.None && (Allowed & service) == service;

    /// <summary>The services this plan allows, in a fixed order.</summary>
    public IEnumerable<Service> Enabled
    {
        get
        {
            var allowed = Allowed;
            return Enum.GetValues<Service>()
                .Where(s => BitOperations.IsPow2((int)s) && (allowed & s) != 0).OrderBy(s => (int)s);
        }
    }

    /// <summary>Only what both this plan and <paramref name="wanted"/> (e.g. the person's settings) allow.</summary>
    public ServicesPlan LimitedBy(ServicesPlan wanted) => new(Allowed & wanted.Allowed);

    /// <summary>Starts every allowed service and nothing else. The only place services are started from.</summary>
    public void Start(IServiceStarting starter)
    {
        foreach (var service in Enabled) starter.Start(service);
    }
}

/// <summary>Starts one service. The app's implementation is the only code that makes a Bluetooth watcher, a relay pool,
/// the alert engine, the widget feed or notifications.</summary>
public interface IServiceStarting
{
    void Start(Service service);
}

/// <summary>Where a launch keeps its data. Dev and snapshot runs never share the installed app's files or keys.
/// </summary>
/// <param name="Shared">The folder that says which Sukrara this is, where it isn't its data's: both versions of the installed app
/// are one, of which one runs at a time (<see cref="SingleInstance"/>).</param>
public sealed record DataScope(SukraraPaths Paths, string SecretsService, string? Shared = null)
{
    const string Dev = SukraraIDs.AppID + ".dev";

    public bool IsIsolated => SecretsService != SukraraIDs.SecretsService;

    /// <summary>What one Sukrara at a time is known by.</summary>
    public string Claim => Shared ?? Paths.Root;

    /// <summary>The installed app's data: each version has its own (<see cref="OtherVersion"/> brings it over).</summary>
    public static DataScope User(string localAppData, Distribution distribution = Distribution.Github)
    {
        var website = SukraraPaths.User(localAppData);
        return distribution == Distribution.Github ? new(website, SukraraIDs.SecretsService)
            : new(SukraraPaths.Package(localAppData), SukraraIDs.SecretsService, website.Root);
    }

    /// <summary>Data of its own in <paramref name="root"/>, and keys under another name.</summary>
    public static DataScope Isolated(string root) => new(new SukraraPaths(root), Dev);
}

/// <summary>Where this copy of Sukrara comes from: the same app, only who updates it, the widgets and what Windows wants of a
/// package differ.</summary>
public enum Distribution
{
    /// <summary>GitHub releases and winget: looks for updates itself.</summary>
    Github,
    /// <summary>The Microsoft Store: a package (<see cref="PackageIdentity"/>), which only the Store updates, and the only one whose
    /// widgets Windows' board shows.</summary>
    Store,
}

public static class Distributions
{
    /// <summary>Whether this version installs its updates itself.</summary>
    public static bool HasOwnUpdater(this Distribution d) => d == Distribution.Github;

    /// <summary>Whether this version has widgets.</summary>
    public static bool HasWidgets(this Distribution d) => d == Distribution.Store;
}

/// <summary>How this build was made and where it runs from. <paramref name="Folder"/> = the folder of its .exe.
/// </summary>
public sealed record BuildInfo(bool IsDebugBuild, string Folder, Distribution Distribution = Distribution.Github)
{
    /// <summary>A dev build: a debug build, or one that runs from inside a git checkout (<c>artifacts\bin</c>). A copy
    /// outside a repo (Program Files, a release unzipped in Downloads) is the person's app. The search stops below
    /// <paramref name="home"/>, so a dotfiles repo in the home folder doesn't turn the installed app into a dev build.
    /// </summary>
    public bool IsDevBuild(string home, Func<string, bool> exists)
    {
        if (IsDebugBuild) return true;
        var stop = Normal(home);
        for (var dir = Normal(Folder); dir != null && !Same(dir, stop); dir = Path.GetDirectoryName(dir))
            if (exists(Path.Combine(dir, ".git"))) return true;
        return false;
    }

    internal static string Normal(string path) => Path.TrimEndingDirectorySeparator(Path.GetFullPath(path));

    /// <summary>Where <paramref name="path"/> really is: every link in it (a junction, a symbolic link) followed, and
    /// without Windows' long-path prefix. What doesn't exist yet stays as written.</summary>
    internal static string Real(string path)
    {
        var at = Normal(path.StartsWith(@"\\?\", StringComparison.Ordinal) && !path.StartsWith(@"\\?\UNC\", StringComparison.OrdinalIgnoreCase)
            ? path[4..] : path);
        var real = Path.GetPathRoot(at)!;
        foreach (var part in at[real.Length..].Split(Path.DirectorySeparatorChar, StringSplitOptions.RemoveEmptyEntries))
        {
            var next = Path.Combine(real, part);
            try { real = new DirectoryInfo(next).ResolveLinkTarget(returnFinalTarget: true)?.FullName ?? next; }
            catch (IOException) { real = next; } // not there, or a link in a circle
            catch (UnauthorizedAccessException) { real = next; }
        }
        return Normal(real);
    }

    /// <summary>Windows' paths don't tell upper from lower case.</summary>
    internal static bool Same(string a, string b) => string.Equals(a, b, StringComparison.OrdinalIgnoreCase);
}

public abstract record LaunchError(int ExitCode, string Message)
{
    /// <summary>An argument the app doesn't understand: never "start the app anyway".</summary>
    public sealed record UnknownArgument(string Argument) : LaunchError(2,
        $"Unexpected argument '{Argument}'. Sukrara takes no arguments; snapshots are rendered by Sukrara.Snap.");

    /// <summary>A dev build asked to start without <c>SUKRARA_DEV=1</c>.</summary>
    public sealed record DevBuildNeedsOptIn(string Folder) : LaunchError(3,
        $"This is a dev build ({Folder}), not the installed Sukrara. Set SUKRARA_DEV=1 to start it offline with "
        + "separate data (no sensor, relays or alerts).");

    /// <summary>A debug-only mode in a release build.</summary>
    public sealed record DebugOnly() : LaunchError(2,
        "Snapshots and synthetic data are only available in debug builds.");

    /// <summary><c>SUKRARA_DEV_HOME</c> points at the installed app's folder, or at one that holds it.</summary>
    public sealed record DevHomeIsUserHome() : LaunchError(2,
        "SUKRARA_DEV_HOME is where the installed Sukrara keeps its data: a dev run must use separate data. Choose "
        + "another folder.");

    /// <summary>The settings are there and can't be read (another program holds the file): starting without them would
    /// write over them, and ring or stay quiet by other rules than the person's.</summary>
    public sealed record SettingsUnreadable() : LaunchError(4, L10n.T(
        "Your settings can't be read: another program may be using the file. Restart the PC and open Sukrara again. Until then nothing alerts you here."));

    /// <summary>The Sukrara that runs doesn't answer, and Windows doesn't let this one end it.</summary>
    public sealed record CannotEndTheOther() : LaunchError(5, L10n.T(
        "Sukrara is open but isn't responding, and it couldn't be closed. Restart the PC and open Sukrara again. Until then nothing alerts you here."));
}

public sealed class LaunchException(LaunchError error) : Exception(error.Message)
{
    public LaunchError Error { get; } = error;
}

/// <summary>What a launch does: its mode, the services it may start and where its data lives.</summary>
public sealed record LaunchPlan(
    LaunchMode Mode, ServicesPlan Services, DataScope Data, Distribution Distribution = Distribution.Github)
{
    /// <summary>True when this run must not monitor (dev build or snapshot): the UI says so instead of looking like "no
    /// data".</summary>
    public bool IsOffline => Services == ServicesPlan.None;

    /// <summary>The plan for the tray app.</summary>
    /// <param name="args">The arguments without the program's path.</param>
    /// <param name="build">What runs.</param>
    /// <param name="env">Reads an environment variable.</param>
    /// <param name="home">The person's home folder.</param>
    /// <param name="localAppData">Their local app data folder.</param>
    /// <param name="exists">File check used to find a git checkout around the program.</param>
    /// <exception cref="LaunchException">The launch is refused.</exception>
    /// <remarks>What Windows itself passes is understood: a notification clicked while Sukrara wasn't running
    /// (<see cref="FromNotification"/>), and what the other version does (<see cref="AtSignIn"/>).</remarks>
    public static LaunchPlan Parse(
        IReadOnlyList<string> args, BuildInfo build, Func<string, string?> env, string home, string localAppData,
        Func<string, bool> exists)
    {
        if (args.Count > 0 && !FromNotification(args) && args is not [AtSignIn] && LinkIn(args) is null)
            throw new LaunchException(new LaunchError.UnknownArgument(args[0]));
        if (!build.IsDevBuild(home, exists))
            return new LaunchPlan(
                new LaunchMode.Normal(), ServicesPlan.AllFor(build.Distribution), DataScope.User(localAppData, build.Distribution),
                build.Distribution);
        if (env("SUKRARA_DEV") != "1") throw new LaunchException(new LaunchError.DevBuildNeedsOptIn(build.Folder));
        var user = BuildInfo.Normal(SukraraPaths.User(localAppData).Root);
        var package = SukraraPaths.Package(localAppData).Root;
        var devHome = BuildInfo.Normal(
            env("SUKRARA_DEV_HOME") is { Length: > 0 } chosen ? chosen : user + ".dev");
        // a link to the person's own data is the person's own data
        if (new[] { user, package, localAppData, home }.Any(own => BuildInfo.Same(BuildInfo.Real(devHome), BuildInfo.Real(own))))
            throw new LaunchException(new LaunchError.DevHomeIsUserHome());
        var fixture = env("SUKRARA_FIXTURE") == "1";
        if (fixture && !build.IsDebugBuild) throw new LaunchException(new LaunchError.DebugOnly());
        return new LaunchPlan(
            fixture ? new LaunchMode.Fixture() : new LaunchMode.Normal(), ServicesPlan.None,
            DataScope.Isolated(devHome), build.Distribution);
    }

    /// <summary>What the website's version starts the Microsoft Store's with (<see cref="OtherVersion.LetIn"/>): nobody asked for a window,
    /// or for this very version.</summary>
    public const string AtSignIn = "--at-sign-in";

    /// <summary>Whether Windows started the app for a clicked notification: the Windows App SDK's argument, to which COM may
    /// add its own.</summary>
    public static bool FromNotification(IReadOnlyList<string> args) =>
        args is ["----AppNotificationActivated:"] or ["----AppNotificationActivated:", "-Embedding"];

    /// <summary>The link this launch is to open (<see cref="UrlScheme"/>, the taskbar button's list); null = none. One
    /// argument and nothing beside it: whoever writes a link writes what is in it.</summary>
    public static string? LinkIn(IReadOnlyList<string> args) =>
        args is [var link] && AppLink.Of(link) != null ? link : null;

    /// <summary>Whether the installer or the updater (Velopack) runs this version for a moment: it was installed, it took
    /// another's place, another takes its place, it is removed. It does its part and ends; no window, no service. Exactly
    /// these four, each with the version; <c>Program</c> asks before <see cref="Parse"/>, which refuses any other.</summary>
    public static bool FromInstaller(IReadOnlyList<string> args) =>
        args is ["--veloapp-install" or "--veloapp-updated" or "--veloapp-obsolete" or "--veloapp-uninstall", _];

    /// <summary>The plan for an offline render: no services, data under <paramref name="scratch"/>. Debug builds only.
    /// </summary>
    public static LaunchPlan ForSnapshot(SnapshotRequest request, BuildInfo build, string scratch) =>
        build.IsDebugBuild
            ? new LaunchPlan(
                new LaunchMode.Snapshot(request), ServicesPlan.None, DataScope.Isolated(scratch), build.Distribution)
            : throw new LaunchException(new LaunchError.DebugOnly());
}
