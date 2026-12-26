// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>The app's entry point: decide the launch plan, then start the tray app or refuse visibly (AppMain.swift).
///</summary>
static class Program
{
    [STAThread]
    static int Main(string[] args)
    {
        // installed, updated, removed: no launch, and nothing of one may begin
        if (LaunchPlan.FromInstaller(args)) return InstallHooks.Run(args, NotificationActivator.Forget);
        WinRT.ComWrappersSupport.InitializeComWrappers();
        LaunchPlan plan;
        SingleInstance? only;
        FileSettingsStore settings;
        try
        {
            plan = LaunchPlan.Parse(
                args, CurrentBuild, Environment.GetEnvironmentVariable,
                Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                path => Directory.Exists(path) || File.Exists(path));
            var other = OtherVersion.Of(plan);
            var helper = ParentProcess.IsTheHelper;
            var (byHand, atSignIn) = OtherVersion.WhoOpened(
                plan.Distribution, args, PackageIdentity.StartedAtSignIn, Native.StartedByShortcut,
                installed: Environment.GetEnvironmentVariable("VELOPACK_FIRSTRUN") != null, helper, beside: other?.IsInstalled == true);
            var lastUsed = OtherVersion.LastUsed(plan.Data.Paths);
            var brings = false;
            bool TakesOver(bool startsNoMore)
            {
                if (other is null || !Ask(other.TakesOver(startsNoMore))) return false;
                brings = other.HasAllOfThis || Ask(other.TakesItsHistory, no: true);
                return true;
            }
            only = SingleInstance.Claim(plan.Data, () => Message.Ask(
                L10n.T("Sukrara isn't responding"),
                L10n.T("It is open but doesn't answer, so it may not alert you. Close it and open it again?")),
                LaunchPlan.LinkIn(args), me: new(plan.Distribution, atSignIn, lastUsed, TakesOver)
                { IsSetUp = other?.IsSetUp != false, HasItAll = other?.HasAllOfTheOther == true, StartsWithWindows = () => RunKey.StartsTheWebsites });
            if (only is null)
            {
                // the running Sukrara opens its window, or the link, instead. The other version monitors: the helper has nothing left to open
                if (helper) new StopFiles(plan.Data.Paths.Stops).TakeStop();
                return 0;
            }
            // behind the app, which monitors meanwhile
            _ = other?.Begins(new(only.TookOver, only.IsUsedNow, only.HasItAll), brings, lastUsed, byHand, new(
                Ask, Message.Tell, failed => Message.Show(failed.Title, failed.Text), () => AppServices.StartWithWindows(plan.Distribution),
                PackageIdentity.Start, () => RunKey.StartsTheWebsites, seconds => Task.Delay(TimeSpan.FromSeconds(seconds))));
            settings = Settings(plan);
        }
        catch (LaunchException e)
        {
            return Refuse(e.Error);
        }
        using (only)
        {
            // the installed app writes its log; a dev run tells its terminal
            if (!plan.IsOffline)
            {
                RotatingFileLog.Installed(plan.Data.Paths);
                // before the first window: a dev run is never taken for the installed app, and a package has Windows' own
                if (plan.Distribution == Distribution.Github)
                    _ = Native.SetCurrentProcessExplicitAppUserModelID(SukraraIDs.AppID);
            }
            else Log.Sink = line => Console.Error.WriteLine($"{line.Category}: {line.Text}");
            Application.Start(started =>
            {
                SynchronizationContext.SetSynchronizationContext(
                    new DispatcherQueueSynchronizationContext(DispatcherQueue.GetForCurrentThread()));
                _ = new DesktopApp(plan, settings, only, LaunchPlan.LinkIn(args));
            });
            // Velopack takes the folder once this process has ended: until then no other Sukrara starts from it
            if (OwnPrograms.Awaited) OwnPrograms.WaitForTheOthers();
        }
        return 0;
    }

    static bool Ask((string Title, string Text) question, bool no = false) => Message.Ask(question.Title, question.Text, no);

    /// <summary>The person's settings. Read before anything shows: a file that can't be opened ends the launch with a
    /// message.</summary>
    static FileSettingsStore Settings(LaunchPlan plan)
    {
        try { return new FileSettingsStore(plan.Data.Paths.Settings); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            Console.Error.WriteLine(e);
            throw new LaunchException(new LaunchError.SettingsUnreadable());
        }
    }

    static BuildInfo CurrentBuild => new(
#if DEBUG
        IsDebugBuild: true,
#else
        IsDebugBuild: false,
#endif
        AppContext.BaseDirectory, PackageIdentity.Distribution);

    /// <summary>A refused launch never exits silently: stderr and, when nobody reads that (Explorer, the Start menu, a
    /// startup app), a message. A silent exit would look like a running CGM app.</summary>
    static int Refuse(LaunchError error)
    {
        Console.Error.WriteLine($"Sukrara: {error.Message}");
        if (!Message.HasConsole) Message.Show(L10n.T("Sukrara can't start"), error.Message);
        return error.ExitCode;
    }
}
