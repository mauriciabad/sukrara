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

    /// <summary>Without an argument: 0.1.0 and 0.1.1 refuse to start with one, and whoever goes back to one of them would have nobody
    /// watching after the next sign-in.</summary>
    string Command => $"\"{program}\"";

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
        if (!IsOurs(command)) return LoginItem.Status.Off;
        return IsOff(approved) ? LoginItem.Status.NeedsApproval : LoginItem.Status.On;
    }

    static bool Is(string? command, string ours) => string.Equals(command, ours, StringComparison.OrdinalIgnoreCase);

    // 0.1.4 wrote one, where the Microsoft Store's version was installed too
    bool IsOurs(string? command) => Is(command, Command) || Is(command, $"{Command} {LaunchPlan.AtSignIn}");

    /// <summary>What takes the place of <paramref name="command"/>, this copy's from before; null = nothing has to.</summary>
    internal string? Renewed(string? command) => IsOurs(command) && !Is(command, Command) ? Command : null;

    /// <summary>As it has to be. The person's own switch stays as it is.</summary>
    public void Renew()
    {
        using var run = Registry.CurrentUser.OpenSubKey(Run, writable: true);
        if (Renewed(run?.GetValue(Name) as string) is { } command) run!.SetValue(Name, command);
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
