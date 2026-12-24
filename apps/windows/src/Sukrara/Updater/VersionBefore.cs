// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.Win32;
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

/// <summary>The version that ran before an update, kept on this PC until the new one watches: some 90 MB, for a button that
/// brings it back with no network and no Sukrara that opens (<see cref="UpdateNotice"/>). Velopack itself keeps none.
/// <para>What was stored stays as the newer version left it: Sukrara reads only its own formats, so the older one may set
/// some of it aside and start without it (<c>UpdaterGoingBackTests</c> says what).</para></summary>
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

    /// <summary>Makes the way back work, for the moment there is a newer version that may not. <paramref name="updater"/>:
    /// Velopack's program, which ends what runs, puts the package in place and opens it.</summary>
    public void Offer(string updater)
    {
        if (Package is not { } package) return;
        StoreFiles.Attempt("no button to go back", () => link.Set(Command(updater, package)));
    }

    /// <summary>Whatever address opened it, nothing of it gets into the command.</summary>
    internal string Command(string updater, string package) =>
        $"\"{updater}\" --silent apply --package \"{package}\" --rootDir \"{root}\" "
        + $"--packageDir \"{Path.Combine(root, "packages")}\"";

    public void Forget()
    {
        StoreFiles.Attempt("the button to go back stays", link.Remove);
        StoreFiles.Attempt("the version before stays", () => StoreFiles.Remove(Folder));
    }
}

/// <summary>The link in the person's own part of the registry.</summary>
sealed class RegistryBackLink : BackLink
{
    const string Key = @"Software\Classes\" + UpdateNotice.BackScheme;

    public void Set(string command)
    {
        using var scheme = Registry.CurrentUser.CreateSubKey(Key);
        scheme.SetValue("", "URL:Sukrara, the version before");
        scheme.SetValue("URL Protocol", "");
        using var open = scheme.CreateSubKey(@"shell\open\command");
        open.SetValue("", command);
    }

    public void Remove() => Registry.CurrentUser.DeleteSubKeyTree(Key, throwOnMissingSubKey: false);
}
