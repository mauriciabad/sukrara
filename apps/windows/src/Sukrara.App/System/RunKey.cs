// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.Win32;

namespace Sukrara.App;

/// <summary><paramref name="program"/> (this .exe) among the apps Windows starts for this person: a value in the
/// registry's <c>Run</c> key. Windows keeps its own switch for each apart (<c>StartupApproved</c>), which is only read:
/// it is the person's.</summary>
sealed class RunKey(string program) : LoginService
{
    const string Name = "Sukrara";
    const string Run = @"Software\Microsoft\Windows\CurrentVersion\Run";
    const string Approved = @"Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run";

    string Command => $"\"{program}\" {LaunchPlan.AtSignIn}";

    public LoginItem.Status Status
    {
        get
        {
            using var run = Registry.CurrentUser.OpenSubKey(Run);
            using var approved = Registry.CurrentUser.OpenSubKey(Approved);
            return Of(run?.GetValue(Name) as string, approved?.GetValue(Name) as byte[]);
        }
    }

    /// <summary>What Windows does with <paramref name="command"/> (the <c>Run</c> value), <paramref name="approved"/>
    /// being its own switch: 12 bytes whose first is odd once the person switched it off; none = on. Another copy's
    /// path is not this one's: Windows would start that one.</summary>
    internal LoginItem.Status Of(string? command, byte[]? approved)
    {
        if (!string.Equals(command, Command, StringComparison.OrdinalIgnoreCase)) return LoginItem.Status.Off;
        return IsOff(approved) ? LoginItem.Status.NeedsApproval : LoginItem.Status.On;
    }

    static bool IsOff(byte[]? approved) => approved is [var first, ..] && (first & 1) == 1;

    /// <summary>Whether Windows starts the website's version, whichever copy of it. A package reads the person's own list too: only
    /// what it writes there stays its own.</summary>
    public static bool StartsTheWebsites
    {
        get
        {
            using var run = Registry.CurrentUser.OpenSubKey(Run);
            using var approved = Registry.CurrentUser.OpenSubKey(Approved);
            return run?.GetValue(Name) is string && !IsOff(approved?.GetValue(Name) as byte[]);
        }
    }

    public void Register()
    {
        using var run = Registry.CurrentUser.CreateSubKey(Run);
        run.SetValue(Name, Command);
    }

    public void Unregister()
    {
        using var run = Registry.CurrentUser.OpenSubKey(Run, writable: true);
        run?.DeleteValue(Name, throwOnMissingValue: false);
    }
}
