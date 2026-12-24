// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.Win32;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>A kind of link (<c>sukrara:</c>) and what Windows starts for it: a key in the person's own part of the
/// registry.</summary>
/// <param name="scheme">Its name, without the colon.</param>
/// <param name="title">What Windows calls it.</param>
sealed class UrlScheme(string scheme, string title)
{
    readonly string key = $@"Software\Classes\{scheme}";

    /// <summary>What opening one starts now; null = nothing.</summary>
    public string? Command
    {
        get
        {
            using var open = Registry.CurrentUser.OpenSubKey($@"{key}\shell\open\command");
            return open?.GetValue("") as string;
        }
    }

    public void Set(string command)
    {
        if (Command == command) return;
        using var link = Registry.CurrentUser.CreateSubKey(key);
        link.SetValue("", $"URL:{title}");
        link.SetValue("URL Protocol", "");
        using var open = link.CreateSubKey(@"shell\open\command");
        open.SetValue("", command);
    }

    public void Remove() => Registry.CurrentUser.DeleteSubKeyTree(key, throwOnMissingSubKey: false);
}

/// <summary>Sukrara's own links open this copy of it: an invite from a web page or a message, and what the taskbar button's
/// list offers (<see cref="LaunchPlan.LinkIn"/>).</summary>
sealed class SukraraLinks(UrlScheme scheme, string program)
{
    /// <summary>The link comes as one argument, whatever is in it: a launch with more than that is refused.</summary>
    internal string Command => $"\"{program}\" \"%1\"";

    public static SukraraLinks Installed => new(new UrlScheme(SukraraIDs.UrlScheme, "Sukrara"), Environment.ProcessPath!);

    public void Register() => scheme.Set(Command);

    /// <summary>Another copy's links stay another copy's.</summary>
    public void Unregister()
    {
        if (scheme.Command == Command) scheme.Remove();
    }
}
