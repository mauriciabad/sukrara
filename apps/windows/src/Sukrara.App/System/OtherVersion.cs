// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The other version of Sukrara for Windows on this PC: the website's to the Microsoft Store's, and the other way round.
/// One of them runs at a time (<see cref="SingleInstance"/>), and each has its own data, so whoever changes from one to the other
/// would begin anew: signed out, without what they logged, with default alerts. What the other one has comes over instead, whole:
/// history, settings and sign-ins (<see cref="BringOver"/>). A copy: the other one's stays until it is uninstalled.</summary>
/// <param name="version">Which one this is.</param>
/// <param name="localAppData">The person's local app data folder.</param>
sealed class OtherVersion(Distribution version, string localAppData)
{
    /// <summary>Seen from this launch; null = a dev run, which is nobody's version.</summary>
    public static OtherVersion? Of(LaunchPlan plan) => plan.Data.IsIsolated ? null
        : new(plan.Distribution, Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData));

    /// <summary>What says something of the other one alone: its log, its updates, how it ended, what it told Windows.</summary>
    static readonly string[] itsOwn =
        ["Logs", "updates.json", @"Data\crash", @"Data\taskbar-entries.txt", @"Data\alert-pictures", @"Data\notification-icon.png"];

    static readonly Log log = new("app");

    readonly SukraraPaths ours = DataScope.User(localAppData, version).Paths;
    readonly SukraraPaths theirs = DataScope.User(
        localAppData, version == Distribution.Store ? Distribution.Github : Distribution.Store).Paths;

    /// <summary>Nothing is set up in this one yet, and the other one was used.</summary>
    public bool IsWaiting => !File.Exists(ours.Settings) && File.Exists(theirs.Settings);

    /// <summary>Whether it is installed.</summary>
    public bool IsInstalled => version == Distribution.Store
        ? File.Exists(Path.Combine(localAppData, SukraraIDs.AppID, "current", "Sukrara.exe"))
        : Directory.Exists(Path.Combine(localAppData, "Packages", SukraraIDs.PackageFamily));

    /// <summary>What Windows knows it by in its notifications.</summary>
    string AppID => version == Distribution.Store ? SukraraIDs.AppID : SukraraIDs.PackageAppID;

    /// <summary>What the other one left with Windows goes once this one watches. Ended from outside, or closed for an update it never
    /// came back from, it left a notice that nobody is watching (<see cref="LastWord"/>, <see cref="UpdateNotice"/>). That is so
    /// until this one does, and false from then on; the other one, which no longer runs, can't take it back.</summary>
    /// <param name="watches">Whether this run does (<see cref="UpdateNotice.Watches"/>).</param>
    /// <param name="takeAllOf">Takes away what the app of that name left.</param>
    public async Task TakeNotices(
        Func<bool> watches, Action<string> takeAllOf, Func<double, CancellationToken, Task> sleep, CancellationToken stop)
    {
        // never used, it left nothing
        if (!File.Exists(theirs.Settings)) return;
        while (!watches()) await sleep(Look, stop);
        takeAllOf(AppID);
    }

    /// <summary>The start with Windows is written as it has to be once this version watches, and not before: one that doesn't is gone back
    /// from, to a version that may not understand it.</summary>
    /// <param name="renew"><see cref="RunKey.Renew"/>.</param>
    public static async Task StartAtSignIn(
        Func<bool> watches, Action renew, Func<double, CancellationToken, Task> sleep, CancellationToken stop)
    {
        while (!watches()) await sleep(Look, stop);
        renew();
    }

    /// <summary>How often (s) it is looked whether this one watches.</summary>
    const double Look = 5;

    /// <summary>When the Sukrara of <paramref name="data"/> last ran: the last line of its log, before this run writes its
    /// first.</summary>
    public static DateTimeOffset LastUsed(SukraraPaths data)
    {
        var file = new FileInfo(new RotatingFileLog(data.Logs).Current);
        return file.Exists ? new DateTimeOffset(file.LastWriteTimeUtc) : default;
    }

    /// <summary>Windows started this one, and the other was used after it. Until that one comes the person would see an older history,
    /// and be alerted by older settings. It may come late: Windows starts a package's program after all of the <c>Run</c> key's, one after
    /// the other, waiting up to 30 s for each (100 s after this one on the PC where it was looked at, 2026-12-26). Or never, where only this
    /// one starts with Windows. So it is started now, as at a sign-in, and takes this one's place once it is there
    /// (<see cref="SingleInstance"/>). Until then, and where it doesn't come, this one watches.</summary>
    /// <param name="lastUsed">When this one last ran, before now.</param>
    /// <param name="start">Starts the package's program of that name.</param>
    public void LetIn(DateTimeOffset lastUsed, Action<string> start)
    {
        // what a package starts carries its identity, so the Store's version can't start the website's; that one comes first anyway
        if (version == Distribution.Github && IsInstalled && LastUsed(theirs) > lastUsed) start(AppID);
    }

    /// <summary>What the other one has takes the place of what this one has. Only while neither runs, before anything here is read.
    /// Whole or not at all: false = Windows didn't let it, and this one has what it had.</summary>
    /// <param name="asksToStart">The other one's setup may say that it starts with Windows. That one does, not this: setup asks
    /// again.</param>
    public bool BringOver(bool asksToStart = false)
    {
        if (!File.Exists(theirs.Settings)) return true;
        var (coming, before) = (ours.Root + ".coming", ours.Root + ".before");
        try
        {
            StoreFiles.Remove(coming);
            Copy(theirs.Root, coming);
            StoreFiles.Remove(before);
            if (Directory.Exists(ours.Root)) StoreFiles.Move(ours.Root, before);
            try { StoreFiles.Move(coming, ours.Root); }
            catch when (Directory.Exists(before))
            {
                StoreFiles.Move(before, ours.Root);
                throw;
            }
        }
        catch (Exception e) when (StoreFiles.IsRefusal(e))
        {
            log.Error("the other version's data didn't come over", e);
            StoreFiles.Attempt("a part of it stays", () => StoreFiles.Remove(coming));
            return false;
        }
        StoreFiles.Attempt("what this version had before stays", () => StoreFiles.Remove(before));
        if (asksToStart)
            StoreFiles.Attempt("setup doesn't ask for the start with Windows", () =>
                SetupFlow.AskAgain(new FileSettingsStore(ours.Settings), SetupFlow.Step.OpenAtLogin));
        return true;
    }

    static void Copy(string from, string to)
    {
        Directory.CreateDirectory(to);
        foreach (var file in Directory.EnumerateFiles(from, "*", SearchOption.AllDirectories))
        {
            var name = Path.GetRelativePath(from, file);
            if (itsOwn.Any(own => name == own || name.StartsWith(own + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase)))
                continue;
            var there = Path.Combine(to, name);
            Directory.CreateDirectory(Path.GetDirectoryName(there)!);
            File.Copy(file, there);
        }
    }

    /// <summary>The other version takes this one's place: it starts with Windows no more, and its setup asks for that again should
    /// the person come back to it. Whether it did until now.</summary>
    public static bool StartsNoMore(LoginItem? login, SettingsStoring settings)
    {
        // it may have changed in Windows' own list since Sukrara last asked
        login?.Refresh();
        if (login is not { IsOn: true }) return false;
        login.Set(false);
        SetupFlow.AskAgain(settings, SetupFlow.Step.OpenAtLogin);
        return true;
    }

    /// <summary>This one takes the place of one that started with Windows: from now on it does. Where Windows doesn't let it, its
    /// setup goes on asking.</summary>
    public static void StartsInstead(LoginItem? login, SettingsStoring settings)
    {
        login?.Set(true);
        if (login?.State == LoginItem.Status.On) SetupFlow.NoNeedToAsk(settings, SetupFlow.Step.OpenAtLogin);
    }

    // MARK: in words

    string Its => version == Distribution.Store
        ? L10n.T("Sukrara from the website") : L10n.T("Sukrara from the Microsoft Store");

    /// <summary>Asked when this one is opened while the other runs.</summary>
    public (string Title, string Text) TakesOver(SingleInstance.Change change)
    {
        var closes = change.StartsNoMore ? L10n.T("If you use this one, the other closes and no longer starts with Windows.")
            : L10n.T("If you use this one, the other closes. Uninstall it afterwards, or it will open again with Windows.");
        // else that is asked next
        var brings = change.HasItAll ? " " + L10n.T("Your history, your settings and your sign-ins come along.") : "";
        return (
            L10n.T("Use this Sukrara from now on?"),
            L10n.F($"{Its} is open, and only one can run on a PC: two would alert you twice.") + "\n\n" + closes + brings);
    }

    /// <summary>Asked after that where each may have something that the other hasn't (<see cref="SingleInstance.Change"/>): what this
    /// one has is lost with a yes.</summary>
    /// <param name="lastUsed">When this one last ran.</param>
    public (string Title, string Text) TakesItsHistory(DateTimeOffset lastUsed) => (
        L10n.T("Replace this one's history?"),
        L10n.F($"{Its} was open without this one, so each has its own history, settings and sign-ins. This one's go up to {SourceDates.Moment(lastUsed)}.")
        + "\n\n" + L10n.T("Yes: the other's take their place, and what is only in this one is lost. No: this one goes on with its own, and the other's stay where they are."));

    /// <summary>Asked when this one is opened for the first time and the other was used here.</summary>
    public (string Title, string Text) ComesAlong => (
        L10n.T("Bring your history along?"),
        L10n.F($"{Its} was used on this PC. Its history, settings and sign-ins can come to this one, so you don't have to set it up again. If you say no, this one starts empty."));

    /// <summary>Said when it couldn't.</summary>
    public (string Title, string Text) StaysThere => (
        L10n.T("Your history didn't come along"),
        L10n.F($"The disk may be full, or another program may be using the files. {Its} still has them. This one goes on without: check its source and its alerts."));

    /// <summary>Said in Settings › General while both are installed.</summary>
    public string AlsoInstalled => L10n.F($"{Its} is installed too. Only one runs at a time, and it's this one: you can uninstall the other.");
}
