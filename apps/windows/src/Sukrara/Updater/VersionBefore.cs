// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>The name Windows knows while there is a version to go back to (tests fake it).</summary>
interface BackLink
{
    /// <summary><paramref name="command"/>: what opening it starts.</summary>
    void Set(string command);
    void Remove();
}

/// <summary>The version that ran before an update, kept on this PC until the new one watches: some 150 MB, for a button that
/// brings it back with no network and no Sukrara that opens (<see cref="UpdateNotice"/>). Velopack itself keeps none.
/// <para>What was stored stays as the newer version left it: Sukrara reads only its own formats, so the older one may set
/// some of it aside and start without it (<c>UpdaterGoingBackTests</c> says what).</para>
/// <para>It works also where the update broke in the middle: Velopack puts the old version aside, then the new one in its
/// place, and between the two there is none, nor the file it needs to know the app by (<c>sq.version</c>). A copy of that one
/// is kept here, and the way back puts it there first.</para></summary>
/// <param name="root">The folder Sukrara is installed in.</param>
sealed class VersionBefore(string root, BackLink link)
{
    /// <summary>Beside Velopack's own folder for packages, which it empties at each download.</summary>
    string Folder => Path.Combine(root, "before");

    string? Package => Directory.Exists(Folder)
        ? Directory.EnumerateFiles(Folder, "*.nupkg").Order(StringComparer.Ordinal).FirstOrDefault() : null;

    public bool IsThere => Package != null;

    /// <summary>Takes the package of the version that runs.</summary>
    /// <param name="running">Its version.</param>
    /// <param name="package">Where Velopack has it; null = not any more: unless it was taken before, there is no way back but
    /// the website's.</param>
    public void Take(Version running, string? package)
    {
        var to = Path.Combine(Folder, $"{running}.nupkg");
        if (File.Exists(to)) return;
        // one of another version would go back too far
        Forget();
        if (package == null) return;
        StoreFiles.Attempt("the version before isn't kept", () =>
        {
            Directory.CreateDirectory(Folder);
            File.Copy(package, to + ".tmp", overwrite: true);
            StoreFiles.Move(to + ".tmp", to);
        });
    }

    /// <summary>Makes the way back work, for the moment there is a newer version that may not.</summary>
    public void Offer()
    {
        if (Package is not { } package) return;
        StoreFiles.Attempt(
            "the way back needs the version that runs",
            () => File.Copy(Path.Combine(root, "current", KnownBy), Path.Combine(Folder, KnownBy), overwrite: true));
        StoreFiles.Attempt("no button to go back", () =>
        {
            File.WriteAllText(Path.Combine(Folder, Back), Script(Path.GetFileName(package)), Encoding.ASCII);
            link.Set(Command);
        });
    }

    /// <summary>What Velopack knows an installed app by, in the version's own folder.</summary>
    const string KnownBy = "sq.version";
    const string Back = "back.cmd";

    /// <summary>Whatever address opened it, nothing of it gets into the command.</summary>
    internal string Command =>
        $"\"{Path.Combine(Environment.SystemDirectory, "cmd.exe")}\" /d /c \"\"{Path.Combine(Folder, Back)}\"\"";

    /// <summary>Velopack's own program ends what runs, puts the package in place and opens it. It finds everything from where
    /// it is itself, so no person's name is written in it, in letters a script may not have.</summary>
    /// <param name="package">The package's name, here beside it.</param>
    internal static string Script(string package) => string.Join("\r\n",
        "@echo off",
        "title Sukrara",
        "for %%I in (\"%~dp0..\") do set \"HOME_OF=%%~fI\"",
        $"if not exist \"%HOME_OF%\\current\\{KnownBy}\" md \"%HOME_OF%\\current\" 2>nul",
        $"if not exist \"%HOME_OF%\\current\\{KnownBy}\" copy /y \"%~dp0{KnownBy}\" \"%HOME_OF%\\current\\{KnownBy}\" >nul",
        $"start \"\" \"%HOME_OF%\\Update.exe\" --silent apply --package \"%HOME_OF%\\before\\{package}\" --rootDir \"%HOME_OF%\" "
        + "--packageDir \"%HOME_OF%\\packages\"",
        "");

    public void Forget()
    {
        StoreFiles.Attempt("the button to go back stays", link.Remove);
        StoreFiles.Attempt("the version before stays", () => StoreFiles.Remove(Folder));
    }
}

/// <summary>The link in the person's own part of the registry.</summary>
sealed class RegistryBackLink : BackLink
{
    readonly UrlScheme scheme = new(UpdateNotice.BackScheme, "Sukrara, the version before");

    public void Set(string command) => scheme.Set(command);
    public void Remove() => scheme.Remove();
}
