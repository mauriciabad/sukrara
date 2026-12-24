// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Sukrara.App;

namespace Sukrara.Desktop;

/// <summary>The app's entry point: decide the launch plan, then start the tray app or refuse visibly (AppMain.swift).
/// </summary>
static class Program
{
    [STAThread]
    static int Main(string[] args)
    {
        LaunchPlan plan;
        try
        {
            plan = LaunchPlan.Parse(
                args, CurrentBuild, Environment.GetEnvironmentVariable,
                Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                path => Directory.Exists(path) || File.Exists(path));
        }
        catch (LaunchException e)
        {
            return Refuse(e.Error);
        }
        using var only = SingleInstance.Claim(plan.Data);
        if (only is null) return 0; // the running Sukrara opens its panel instead
        WinRT.ComWrappersSupport.InitializeComWrappers();
        Application.Start(started =>
        {
            SynchronizationContext.SetSynchronizationContext(
                new DispatcherQueueSynchronizationContext(DispatcherQueue.GetForCurrentThread()));
            _ = new DesktopApp(plan, only);
        });
        return 0;
    }

    static BuildInfo CurrentBuild => new(
#if DEBUG
        IsDebugBuild: true,
#else
        IsDebugBuild: false,
#endif
        AppContext.BaseDirectory);

    /// <summary>A refused launch never exits silently: stderr and, when nobody reads that (Explorer, the Start menu, a
    /// startup app), a message. A silent exit would look like a running CGM app.</summary>
    static int Refuse(LaunchError error)
    {
        Console.Error.WriteLine($"Sukrara: {error.Message}");
        if (!Message.HasConsole) Message.Show(L10n.T("Sukrara can't start"), error.Message);
        return error.ExitCode;
    }
}
