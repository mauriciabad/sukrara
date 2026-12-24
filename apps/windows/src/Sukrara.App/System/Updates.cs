// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary>What installs new versions of the GitHub version (Updates.swift; the Mac's Sparkle). None is written for
/// Windows yet, so the app runs without <see cref="Updates"/> and <i>Check for updates…</i> stays greyed. Made only by
/// <see cref="AppServices"/> when the launch plan allows <see cref="Service.Updater"/> (never in a dev, test, fixture
/// or snapshot run).</summary>
interface UpdaterEngine
{
    /// <summary>Starts checking (at most once a day while automatic checks are on). The engine reports into
    /// <paramref name="updates"/>: whether a check can start, the last check, the reminder of a scheduled update it
    /// found.</summary>
    void Start(Updates updates);

    /// <summary>A check the person asked for. The updater's own windows show it through: checking, the update with its
    /// notes, the download, the installation, <i>You're up to date</i> or the error. With an update already found, it
    /// brings that update to the front.</summary>
    void CheckForUpdates();

    /// <summary>Look for updates by themselves (<c>update.automaticChecks</c>).</summary>
    bool AutomaticallyChecks { get; set; }

    /// <summary>Download and install found updates by themselves (<c>update.automaticInstall</c>).</summary>
    bool AutomaticallyDownloads { get; set; }
}

/// <summary>What the app shows of the updater: the panel's reminder of an update a scheduled check found, Settings ›
/// General › About (<i>Check for updates…</i>, the two switches, the last check) and the right-click menu's <i>Check
/// for updates…</i>. Used on the UI thread.</summary>
sealed class Updates(UpdaterEngine engine)
{
    /// <summary>An update a scheduled check found, which the panel offers until the person looks at it.</summary>
    /// <param name="Version">The version available.</param>
    /// <param name="Ready">Already downloaded: installing it is one click away.</param>
    public sealed record Available(string Version, bool Ready);

    /// <summary>null = nothing to remind of.</summary>
    public Available? Reminder { get; private set; }
    /// <summary>False while the updater is busy (a check or an install already running): <i>Check for updates…</i> is
    /// greyed.</summary>
    public bool CanCheck { get; private set; }
    public DateTimeOffset? LastCheck { get; private set; }

    /// <summary>Something it shows changed.</summary>
    public event Action? Changed;

    public bool AutomaticChecks
    {
        get;
        set
        {
            if (field == value) return;
            field = value;
            if (engine.AutomaticallyChecks != value) engine.AutomaticallyChecks = value;
            Changed?.Invoke();
        }
    } = engine.AutomaticallyChecks;

    public bool AutomaticDownloads
    {
        get;
        set
        {
            if (field == value) return;
            field = value;
            if (engine.AutomaticallyDownloads != value) engine.AutomaticallyDownloads = value;
            Changed?.Invoke();
        }
    } = engine.AutomaticallyDownloads;

    public void Start() => engine.Start(this);

    /// <summary><i>Check for updates…</i> (menu, About, the panel's <i>Install…</i>).</summary>
    public void CheckNow() => engine.CheckForUpdates();

    /// <summary>The panel's <i>Later</i>: the reminder goes; the next scheduled check reminds again.</summary>
    public void Later() => Remind(null);

    // Reported by the engine

    public void Found(string version, bool ready) => Remind(new Available(version, ready));

    /// <summary>The person looked at the update in the updater's window, or the update session ended.</summary>
    public void Attended() => Remind(null);

    void Remind(Available? update)
    {
        if (Reminder == update) return;
        Reminder = update;
        Changed?.Invoke();
    }

    public void State(bool canCheck, DateTimeOffset? lastCheck)
    {
        if (CanCheck == canCheck && LastCheck == lastCheck) return;
        (CanCheck, LastCheck) = (canCheck, lastCheck);
        Changed?.Invoke();
    }

    /// <summary>The switches as the updater stores them (they can change from its own windows).</summary>
    public void Settings(bool automaticChecks, bool automaticDownloads)
    {
        AutomaticChecks = automaticChecks;
        AutomaticDownloads = automaticDownloads;
    }
}
