// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Diagnostics;
using System.Globalization;
using System.Text;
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
        ["Logs", "updates.json", NotUsedSince, CameOver, LeftThere, @"Data\crash", @"Data\taskbar-entries.txt", @"Data\alert-pictures", @"Data\notification-icon.png"];

    /// <summary>Written while this one runs though the person used the other one last, and nobody has answered yet: when they last used this
    /// one. Its own log would say "now", and at its next start it would watch with its old settings without a word.</summary>
    internal const string NotUsedSince = @"Data\not-used-since.txt";

    /// <summary>Written when all that the other one had came over to this one: the last line of the other one's log then. As long as that is
    /// still its last, nothing is there that isn't here. What the times of use say isn't enough: both may have been used after it, each
    /// without the other.</summary>
    internal const string CameOver = @"Data\came-over.txt";

    /// <summary>Written like <see cref="CameOver"/> when the person left it where it is. The website's version leaves its data when it is
    /// uninstalled, and then this one is the only way to it: they are asked once.</summary>
    internal const string LeftThere = @"Data\left-there.txt";

    /// <summary>The sign-in that only one may have (the logic's <c>SecretName.CARELINK_SOURCE</c>).</summary>
    internal const string CareLink = @"logic\files\secure\careLinkSource.bin";
    /// <summary>What it is sealed with.</summary>
    internal const string CareLinkKey = @"logic\keys\sukrara.careLinkSource.key";

    static readonly Log log = new("app");

    readonly SukraraPaths ours = DataScope.User(localAppData, version).Paths;
    readonly SukraraPaths theirs = DataScope.User(
        localAppData, version == Distribution.Store ? Distribution.Github : Distribution.Store).Paths;

    /// <summary>Nothing is set up in this one yet, and the other one was used.</summary>
    public bool IsWaiting => IsNew && File.Exists(theirs.Settings);

    /// <summary>Nobody has used this one. One without its settings file, which a disk can lose, may still have a history.</summary>
    bool IsNew => !WasUsed(ours);

    static bool WasUsed(SukraraPaths data) => File.Exists(data.Settings) || Directory.Exists(Path.Combine(data.Root, "logic"));

    /// <summary>Whether it is installed.</summary>
    public bool IsInstalled => version == Distribution.Store
        ? File.Exists(Program)
        : Directory.Exists(Path.Combine(localAppData, "Packages", SukraraIDs.PackageFamily));

    /// <summary>The website's, where its installer puts it.</summary>
    string Program => Path.Combine(localAppData, SukraraIDs.AppID, "current", "Sukrara.exe");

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

    /// <summary>How often (s) it is looked whether this one watches.</summary>
    const double Look = 5;

    /// <summary>When the Sukrara of <paramref name="data"/> was last used: the last line of its log, before this run writes its first;
    /// without a log, the last change of its settings. Not when it only stood in for the other one (<see cref="NotUsedSince"/>).</summary>
    public static DateTimeOffset LastUsed(SukraraPaths data)
    {
        return Moment(data, NotUsedSince) ?? LastOpen(data);
    }

    /// <summary>When it last ran, used or not.</summary>
    static DateTimeOffset LastOpen(SukraraPaths data)
    {
        var file = new FileInfo(new RotatingFileLog(data.Logs).Current);
        if (!file.Exists) file = new FileInfo(data.Settings);
        return file.Exists ? new DateTimeOffset(file.LastWriteTimeUtc) : default;
    }

    static DateTimeOffset? Moment(SukraraPaths data, string name) =>
        StoreFiles.ReadIfPossible(Path.Combine(data.Root, name)) is { } kept && DateTimeOffset.TryParse(
            Encoding.UTF8.GetString(kept), CultureInfo.InvariantCulture, DateTimeStyles.RoundtripKind, out var moment) ? moment : null;

    static void Keep(DateTimeOffset moment, string folder, string name) =>
        StoreFiles.Write(Encoding.UTF8.GetBytes(moment.ToString("O", CultureInfo.InvariantCulture)), Path.Combine(folder, name));

    /// <summary>Whether the other one has all that this one has: this one is new, or came over to it and hasn't run since. false = what this
    /// one has may be nowhere else, if only what was logged while it stood in for the other. Asked before this run writes its log.</summary>
    public bool HasAllOfThis => IsNew || Moment(theirs, CameOver) == LastOpen(ours);

    /// <summary>The same the other way round: nothing is there that isn't here.</summary>
    public bool HasAllOfTheOther => Moment(ours, CameOver) == LastOpen(theirs);

    /// <summary>A source is set up in this one that should bring readings. Only then is it the one that a sign-in leaves in charge: one that
    /// somebody only opened once would take the place of the one that alerts, and nobody would.</summary>
    public bool IsSetUp => SetUp(ours);

    static bool SetUp(SukraraPaths data) => LogicLast.Load(data) is { Awaits: true };

    /// <summary>Who opened this one: a person (then they may have meant this very version), or nobody, as at a sign-in. The Store's Windows starts
    /// by its startup task, and the website's as <see cref="LetIn"/> does. The website's is in the <c>Run</c> key without a word that says so
    /// (<see cref="RunKey"/>): by hand is what has a shortcut, a link or a clicked notification, and the first start after its
    /// installation.</summary>
    /// <param name="startupTask"><see cref="PackageIdentity.StartedAtSignIn"/>.</param>
    /// <param name="shortcut"><see cref="Native.StartedByShortcut"/>.</param>
    /// <param name="installed">Its installer started it.</param>
    /// <param name="helper"><see cref="ParentProcess.IsTheHelper"/>: a question would keep it from monitoring, at night for hours.</param>
    /// <param name="beside">The other version is installed too.</param>
    public static (bool ByHand, bool AtSignIn) WhoOpened(
        Distribution version, IReadOnlyList<string> args, bool startupTask, bool shortcut, bool installed, bool helper, bool beside)
    {
        var byHand = !helper && args is not [LaunchPlan.AtSignIn]
            && (version == Distribution.Store ? !startupTask : args.Count > 0 || shortcut || installed);
        // the website's, alone on the PC, opens its window for whoever starts it, however they do
        return (byHand, !byHand && (version == Distribution.Store || beside));
    }

    /// <summary>What this one does where no Sukrara ran when it was opened.</summary>
    public enum Alone
    {
        /// <summary>It goes on with what it has.</summary>
        GoesOn,
        /// <summary>Nothing is set up here: the person is asked whether the other one's comes along (<see cref="ComesAlong"/>).</summary>
        AsksToBring,
        /// <summary>The same, and nobody is there to ask: it comes along. It starts with Windows, so they had said yes, and the PC went off
        /// before the copy was done.</summary>
        Brings,
        /// <summary>They used the other one last, and opened this one: they are asked which history it goes on with
        /// (<see cref="TakesItsHistory"/>).</summary>
        AsksWhich,
        /// <summary>They used the other one last, and nobody chose this one: the other is started (<see cref="LetIn"/>).</summary>
        LetsIn,
        /// <summary>The same where it can't be started from here: this one watches, and says so (<see cref="WasUsedLast"/>).</summary>
        Tells,
    }

    /// <summary>Alone with what it has, the older one would show an older history and alert by older settings, muted ones too, and nobody
    /// would know.</summary>
    /// <param name="lastUsed">When this one last ran, before now.</param>
    /// <param name="byHand">A person opened it, and not Windows or another program.</param>
    public Alone WhenAlone(DateTimeOffset lastUsed, bool byHand)
    {
        if (IsWaiting) return byHand ? Alone.AsksToBring : Alone.Brings;
        if (!File.Exists(theirs.Settings) || !SetUp(theirs) || HasAllOfTheOther) return Alone.GoesOn;
        var older = LastUsed(theirs) > lastUsed;
        if (byHand && (older || !IsInstalled && Moment(ours, LeftThere) != LastOpen(theirs))) return Alone.AsksWhich;
        if (!older) return Alone.GoesOn;
        // what a package starts carries its identity, so the Store's version can't start the website's
        return version == Distribution.Github && IsInstalled ? Alone.LetsIn : Alone.Tells;
    }

    /// <summary>The place that this one has got (<see cref="SingleInstance"/>).</summary>
    public sealed record Place(bool? TookOver, Action IsUsedNow, Action HasItAll);

    /// <summary>What this one says to the person and to Windows in its first moments.</summary>
    /// <param name="Asks">A question, whether <i>No</i> is chosen, and the answer.</param>
    /// <param name="Tells">Something to know; it returns once the person has closed it.</param>
    /// <param name="Fails">Something that went wrong.</param>
    /// <param name="Login">Its start with Windows.</param>
    /// <param name="Starts">Starts the package's program of that name with that argument.</param>
    /// <param name="StartsItself">Whether Windows starts the website's version (<see cref="RunKey.StartsTheWebsites"/>).</param>
    /// <param name="Waits">So many seconds.</param>
    public sealed record Talk(
        Func<(string Title, string Text), bool, bool> Asks, Action<(string Title, string Text)> Tells, Action<(string Title, string Text)> Fails,
        Func<LoginItem> Login, Action<string, string> Starts, Func<bool> StartsItself, Func<double, Task> Waits);

    /// <summary>How long (s) the other one may take to come: right after a sign-in a PC is slow.</summary>
    const double Comes = 300;

    /// <summary>This one is the Sukrara that runs from now on; nothing of its data is read yet, and none of its log written.</summary>
    /// <param name="brings">The person has said that the other one's history comes along.</param>
    /// <param name="lastUsed">When they last used this one.</param>
    /// <param name="byHand">A person opened it (<see cref="WhoOpened"/>).</param>
    /// <returns>What goes on behind the app, which monitors meanwhile.</returns>
    /// <exception cref="LaunchException"><see cref="PutsBack"/>.</exception>
    public Task Begins(Place place, bool brings, DateTimeOffset lastUsed, bool byHand, Talk talk)
    {
        // before any question: the other one, which Windows may start while it stands there, doesn't take the place of the one they opened
        if (byHand) place.IsUsedNow();
        // before what takes long: a PC that goes off meanwhile must start one of the two
        var login = place.TookOver == true ? talk.Login() : null;
        login?.Set(true);
        if (PutsBack()) lastUsed = LastUsed(ours);
        var alone = place.TookOver != null ? Alone.GoesOn : WhenAlone(lastUsed, byHand);
        if (brings || alone == Alone.Brings || alone == Alone.AsksToBring && talk.Asks(ComesAlong, false)
            || alone == Alone.AsksWhich && talk.Asks(TakesItsHistory, true))
        {
            // whoever comes unasked was started by Windows, so that is set up already
            if (BringOver(asksToStart: place.TookOver != true && alone != Alone.Brings)) place.HasItAll();
            else talk.Fails(StaysThere);
        }
        else if (alone == Alone.AsksWhich)
            StoreFiles.Attempt("it is asked once more", () => Keep(LastOpen(theirs), ours.Root, LeftThere));
        var standsIn = alone is Alone.LetsIn or Alone.Tells;
        StandsIn(standsIn ? lastUsed : null);
        // also where the PC went off before it was done
        if (!standsIn) LeaveOneSignIn();
        return Task.Run(async () =>
        {
            if (login is { State: not LoginItem.Status.On }) talk.Tells(StartsWithNeither(login));
            if (!standsIn) return;
            // once the other is there, this one is gone
            if (alone == Alone.LetsIn ? LetIn(talk.Starts) : IsInstalled && talk.StartsItself()) await talk.Waits(Comes);
            if (!talk.Asks(WasUsedLast(lastUsed), true)) return;
            StandsIn(null);
            place.IsUsedNow();
        });
    }

    /// <summary>The PC went off in the middle of a copy (<see cref="BringOver"/>). Between its two moves what this one had is only beside its place:
    /// it comes back, also where something has made the folder anew meanwhile, such as the widgets' log. Else what is left there goes.</summary>
    /// <returns>Whether something came back.</returns>
    /// <exception cref="LaunchException">It can't now. Going on without it would begin anew, and the next start would take it for what is
    /// left.</exception>
    bool PutsBack()
    {
        if (!IsNew)
        {
            foreach (var beside in Beside(ours)) StoreFiles.Attempt("a part of a copy stays", () => StoreFiles.Remove(beside));
            return false;
        }
        if (!WasUsed(new SukraraPaths(Before))) return false;
        if (!StoreFiles.Attempt("what this version had stays beside its place", () =>
            {
                StoreFiles.Remove(Coming);
                if (Directory.Exists(ours.Root)) StoreFiles.Move(ours.Root, Coming);
                StoreFiles.Move(Before, ours.Root);
            })) throw new LaunchException(new LaunchError.SettingsUnreadable());
        StoreFiles.Attempt("a part of a copy stays", () => StoreFiles.Remove(Coming));
        return true;
    }

    /// <param name="since">When the person last used this one; null = they do now.</param>
    void StandsIn(DateTimeOffset? since)
    {
        StoreFiles.Attempt("the next start won't know which one was used last", () =>
        {
            if (since is { } then) Keep(then, ours.Root, NotUsedSince);
            else StoreFiles.Remove(Path.Combine(ours.Root, NotUsedSince));
        });
    }

    /// <summary>The other one, which was used last, is started as at a sign-in, and takes this one's place once it is there
    /// (<see cref="SingleInstance"/>). Until then this one watches. It would come by itself too late: Windows starts a package's program after
    /// all of the <c>Run</c> key's, one after the other, waiting up to 30 s for each (100 s after this one on the PC where it was looked at,
    /// 2026-12-26). Or never, where only this one starts with Windows.</summary>
    /// <param name="start">Starts the package's program of that name with that argument.</param>
    /// <returns>false = Windows doesn't start it.</returns>
    public bool LetIn(Action<string, string> start)
    {
        try
        {
            start(AppID, LaunchPlan.AtSignIn);
            return true;
        }
        // Windows' errors come as many kinds
        catch (Exception e)
        {
            log.Error("the version used last isn't started", e);
            return false;
        }
    }

    /// <summary>What the other one has takes the place of what this one has. Only while neither runs, before anything here is read.
    /// Whole or not at all: false = Windows didn't let it, and this one has what it had.</summary>
    /// <param name="asksToStart">The other one's setup may say that it starts with Windows. That one does, not this: setup asks
    /// again.</param>
    public bool BringOver(bool asksToStart = false)
    {
        if (!File.Exists(theirs.Settings)) return true;
        var (coming, before) = (Coming, Before);
        try
        {
            StoreFiles.Remove(coming);
            Copy(theirs.Root, coming);
            KeepTheSignIn(coming);
            Keep(LastOpen(theirs), coming, CameOver);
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
        LeaveOneSignIn();
        if (asksToStart)
            StoreFiles.Attempt("setup doesn't ask for the start with Windows", () =>
                SetupFlow.AskAgain(new FileSettingsStore(ours.Settings), SetupFlow.Step.OpenAtLogin));
        return true;
    }

    string Coming => Beside(ours)[0];
    string Before => Beside(ours)[1];

    /// <summary>Beside the data's folder while a copy is made: what comes, and what was there before.</summary>
    public static string[] Beside(SukraraPaths data) => [data.Root + ".coming", data.Root + ".before"];

    /// <summary>The other one's CareLink sign-in was emptied when it came over before: this one's own is the one that is good.</summary>
    void KeepTheSignIn(string coming)
    {
        if (new FileInfo(Path.Combine(coming, CareLink)) is not { Exists: true, Length: 0 }) return;
        if (new FileInfo(Path.Combine(ours.Root, CareLink)) is not { Exists: true, Length: > 0 }) return;
        foreach (var part in (string[])[CareLink, CareLinkKey])
            if (File.Exists(Path.Combine(ours.Root, part))) CopyFile(Path.Combine(ours.Root, part), Path.Combine(coming, part));
    }

    /// <summary>CareLink gives a new key for each one used: used by both, it ends the sign-in for both. So the version that is left has an empty
    /// file. Not none: it would take it that nobody is signed in and miss no readings, and one that still starts with Windows would be
    /// silent. As it is, it says that the sign-in is lost, and <i>No data</i> rings.</summary>
    void LeaveOneSignIn() => StoreFiles.Attempt("both versions may have the CareLink sign-in", () => StoreFiles.Patiently(() =>
    {
        var its = Path.Combine(theirs.Root, CareLink);
        if (StoreFiles.Read(its) is { Length: > 0 } key && StoreFiles.Read(Path.Combine(ours.Root, CareLink)) is { } mine && key.SequenceEqual(mine))
            File.WriteAllBytes(its, []);
    }));

    /// <summary>This one's CareLink sign-in went to the other.</summary>
    bool LostTheSignIn => new FileInfo(Path.Combine(ours.Root, CareLink)) is { Exists: true, Length: 0 };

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
            CopyFile(file, there);
        }
    }

    /// <summary>On the disk before what this version had goes: a PC that goes off then would leave empty files.</summary>
    static void CopyFile(string from, string to)
    {
        using var its = new FileStream(from, FileMode.Open, FileAccess.Read, FileShare.Read);
        using var written = new FileStream(to, FileMode.Create, FileAccess.Write, FileShare.None);
        its.CopyTo(written);
        written.Flush(flushToDisk: true);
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
    /// setup asks.</summary>
    public static void StartsInstead(LoginItem? login, SettingsStoring settings)
    {
        login?.Set(true);
        if (login?.State == LoginItem.Status.On) SetupFlow.NoNeedToAsk(settings, SetupFlow.Step.OpenAtLogin);
        else SetupFlow.AskAgain(settings, SetupFlow.Step.OpenAtLogin);
    }

    // MARK: in words

    string Its => version == Distribution.Store
        ? L10n.T("Sukrara from the website") : L10n.T("Sukrara from the Microsoft Store");

    /// <summary>Asked when this one is opened while the other runs.</summary>
    /// <param name="startsNoMore">The other one then starts with Windows no more; false = it is one that doesn't know how.</param>
    public (string Title, string Text) TakesOver(bool startsNoMore)
    {
        var closes = startsNoMore ? L10n.T("If you use this one, the other closes and no longer starts with Windows.")
            : L10n.T("If you use this one, the other closes. Uninstall it afterwards, or it will open again with Windows.");
        // else that is asked next
        var brings = !HasAllOfThis ? ""
            : " " + (IsNew ? L10n.T("Your history, your settings and your sign-ins come along.")
                : L10n.T("Your history, your settings and your sign-ins come along and take the place of this one's."));
        return (
            L10n.T("Use this Sukrara from now on?"),
            L10n.F($"{Its} is open, and only one can run on a PC: two would alert you twice.") + "\n\n" + closes + brings);
    }

    /// <summary>Asked after that where each may have something that the other hasn't (<see cref="HasAllOfThis"/>), and where this
    /// one is opened while neither runs and the other was used last: what this one has is lost with a yes.</summary>
    public (string Title, string Text) TakesItsHistory => (
        L10n.T("Replace this one's history?"),
        L10n.F($"{Its} was open without this one, so each has its own history, settings and sign-ins. This one was last open on {SourceDates.Moment(LastOpen(ours))}.")
        + "\n\n" + L10n.T("Yes: the other's take their place, and what is only in this one is lost. No: this one goes on with its own, and the other's stay where they are.")
        + SignInAgain);

    string SignInAgain => LostTheSignIn ? " " + L10n.T("In this one, MiniMed has to be signed in again.") : "";

    /// <summary>Asked when this one is opened for the first time and the other was used here.</summary>
    public (string Title, string Text) ComesAlong => (
        L10n.T("Bring your history along?"),
        L10n.F($"{Its} was used on this PC. Its history, settings and sign-ins can come to this one, so you don't have to set it up again. If you say no, this one starts empty."));

    /// <summary>Asked where this one monitors though the other was used last, and nobody was there.</summary>
    /// <param name="lastUsed">When this one was last used.</param>
    public (string Title, string Text) WasUsedLast(DateTimeOffset lastUsed)
    {
        var now = L10n.F($"{Its} was used after this one, and has its own history, settings and sign-ins. This one is open now, with its settings of {SourceDates.Moment(lastUsed)}.");
        if (LogicLast.Load(ours)?.MuteAllUntil > DateTimeOffset.UtcNow.ToUnixTimeSeconds()) now += " " + L10n.T("All its alerts are muted.");
        return (
            L10n.T("This isn't the Sukrara you used last"),
            now + SignInAgain + "\n\n" + (IsInstalled ? L10n.T("To go on with the other, open it.")
                : L10n.T("The other is no longer installed, but its history is still on this PC: to bring it along, choose Quit Sukrara in its icon's menu and open it again."))
            + "\n\n" + L10n.T("Go on with this one from now on? If you say no, it asks again the next time it starts."));
    }

    /// <summary>Said where the other one started with Windows, no longer does, and Windows doesn't let this one.</summary>
    static (string Title, string Text) StartsWithNeither(LoginItem login) => (
        L10n.T("Sukrara won't start with Windows"),
        login.State is LoginItem.Status.OffInWindows or LoginItem.Status.NeedsApproval
            ? L10n.T("It's switched off in Windows' startup apps. Switch it on, or Sukrara won't start after a restart and nothing alerts you.")
            : L10n.F($"Open Sukrara yourself after each restart, or nothing alerts you. The reason: {login.LastError}"));

    /// <summary>Said when it couldn't.</summary>
    public (string Title, string Text) StaysThere => (
        L10n.T("Your history didn't come along"),
        L10n.F($"The disk may be full, or another program may be using the files. {Its} still has them. This one goes on without: check its source and its alerts."));

    /// <summary>Said in Settings › General while both are installed. Both are called Sukrara in Windows' list, and with the Store's its
    /// history goes too: the number tells them apart.</summary>
    /// <param name="number">The other one's version; null = Windows doesn't say.</param>
    public string AlsoInstalled(string? number) => number is null
        ? L10n.F($"{Its} is installed too. Only one runs at a time, and it's this one: you can uninstall the other.")
        : L10n.F($"{Its} is installed too. Only one runs at a time, and it's this one: you can uninstall the other, version {number} in Windows' list.");

    /// <summary>The other one's version as Windows' list of apps has it; null = Windows doesn't say.</summary>
    public string? Number
    {
        get
        {
            try
            {
                if (version == Distribution.Github) return PackageIdentity.NumberOf(SukraraIDs.PackageFamily);
                var app = FileVersionInfo.GetVersionInfo(Program);
                return app.FileVersion is null ? null : $"{app.FileMajorPart}.{app.FileMinorPart}.{app.FileBuildPart}";
            }
            catch (Exception e)
            {
                log.Error("the other version doesn't say its number", e);
                return null;
            }
        }
    }
}
