// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Where the app keeps its files, under one folder (given, so tests never touch the real one): pure path maths,
/// nothing here creates or reads a file. The folder is local app data, which never roams to another PC: readings,
/// keys and settings belong to this one.</summary>
public sealed record SukraraPaths(string Root)
{
    /// <summary>The installed app's: <c>%LOCALAPPDATA%\Sukrara</c>.</summary>
    public static SukraraPaths User(string localAppData) => new(Path.Combine(localAppData, SukraraIDs.Folder));

    /// <summary>The Microsoft Store's version's: its package's own folder, named outright. In <see cref="User"/>'s Windows would show
    /// it the website's version's files and keep what is new elsewhere: half a database in each. Of a package's folders this is
    /// the one Windows never backs up to the cloud. Windows deletes it with the app.
    /// (<see href="https://learn.microsoft.com/windows/msix/desktop/desktop-to-uwp-behind-the-scenes">How packaged apps
    /// run</see>)</summary>
    public static SukraraPaths Package(string localAppData) =>
        new(Path.Combine(localAppData, "Packages", SukraraIDs.PackageFamily, "LocalCache", SukraraIDs.Folder));

    /// <summary>Readings, treatments, follower state.</summary>
    public string Data => Path.Combine(Root, "Data");

    /// <summary>The histories kept when this PC stopped reading someone (one person, one link: leaving a link with
    /// <i>Keep it</i>), one folder per identity, its readings and treatments as their source stored them.</summary>
    public string Kept => Path.Combine(Data, "kept");

    /// <summary>What stopped Sukrara the last times.</summary>
    public string Stops => Path.Combine(Data, "crash");

    /// <summary>The stored settings (keys: <c>SettingsSpec.Keys</c>).</summary>
    public string Settings => Path.Combine(Root, "settings.json");

    /// <summary>The bounded file log (<see cref="LogLimitBytes"/>, <see cref="LogFileCount"/>).</summary>
    public string Logs => Path.Combine(Root, "Logs");

    /// <summary>File log rotation: at most <see cref="LogFileCount"/> files of this many bytes each.</summary>
    public const int LogLimitBytes = 1_000_000;
    public const int LogFileCount = 2;
}
