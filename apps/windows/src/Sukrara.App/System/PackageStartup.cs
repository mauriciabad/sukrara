// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Windows.ApplicationModel;

namespace Sukrara.App;

/// <summary><i>Start with Windows</i> for the Microsoft Store's version: the startup task of its package. What a package writes into
/// the registry only it reads, so <see cref="RunKey"/> would start nothing. Windows has one switch for both, the person's: once
/// they turn it off in Windows' own list, no program turns it on again.
/// (<see href="https://learn.microsoft.com/uwp/api/windows.applicationmodel.startuptask">StartupTask</see>)</summary>
sealed class PackageStartup : LoginService
{
    /// <summary>As the package's manifest names it.</summary>
    internal const string TaskID = "SukraraStartup";

    public LoginItem.Status Status => Of(Ask(task => task.State));

    internal static LoginItem.Status Of(StartupTaskState state) => state switch
    {
        StartupTaskState.Enabled or StartupTaskState.EnabledByPolicy => LoginItem.Status.On,
        StartupTaskState.DisabledByUser => LoginItem.Status.OffInWindows,
        _ => LoginItem.Status.Off,
    };

    public void Register()
    {
        // of a package that isn't confined, Windows asks nothing
        if (Ask(task => task.RequestEnableAsync().AsTask().GetAwaiter().GetResult()) == StartupTaskState.DisabledByPolicy)
            throw new UnauthorizedAccessException(L10n.T("whoever manages this PC doesn't allow it"));
    }

    public void Unregister() => Ask(task =>
    {
        task.Disable();
        return task.State;
    });

    /// <summary>On another thread: Windows answers later, and the UI thread mustn't be what its answer waits for.</summary>
    static StartupTaskState Ask(Func<StartupTask, StartupTaskState> what)
    {
        try
        {
            return Task.Run(async () => what(await StartupTask.GetAsync(TaskID))).GetAwaiter().GetResult();
        }
        catch (Exception e) when (e is COMException or ArgumentException) { throw new IOException(e.Message, e); }
    }
}
