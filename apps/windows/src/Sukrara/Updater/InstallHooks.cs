// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>What Sukrara does when Velopack runs it for a moment (<see cref="LaunchPlan.FromInstaller"/>): nothing when it was
/// installed or updated; when it is about to be replaced, its start with Windows is written as every version understands it; when it is removed, it takes away what would go on without it, and asks
/// whether the readings, the settings and the keys go too. They are the person's: without an answer they stay.</summary>
static class InstallHooks
{
    static readonly Log log = new("update");

    /// <summary>The uninstaller ends this process after 60 s and goes on: the question is over before that.</summary>
    static readonly TimeSpan answers = TimeSpan.FromSeconds(45);

    /// <param name="clicks">Takes away what a click on a notification would start (<c>NotificationActivator.Forget</c>).</param>
    public static int Run(IReadOnlyList<string> args, Action clicks)
    {
        // the one that comes may be an older one, which refuses to start with an argument
        if (args[0] == "--veloapp-obsolete") Attempt("the version that comes may not start with Windows", new RunKey(Environment.ProcessPath!).Renew);
        if (args[0] != "--veloapp-uninstall") return 0;
        var paths = SukraraPaths.User(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData));
        Removed(
            new RunKey(Environment.ProcessPath!), new RegistryBackLink(), SukraraLinks.Installed.Unregister,
            () => SystemNotificationCenter.TakeAllOf(SukraraIDs.AppID), clicks,
            () => TaskbarList.Remove(TaskbarList.Told(paths)), () => AskAgain(paths));
        TheData(paths, DeletesToo, StaysThere);
        return 0;
    }

    /// <summary>What Sukrara kept on this PC goes with it when the person says so (<paramref name="asked"/>), and only then: the
    /// app may be installed again.</summary>
    /// <param name="failed">Told the folder that couldn't be deleted whole.</param>
    internal static void TheData(SukraraPaths paths, Func<bool> asked, Action<string> failed)
    {
        if (!Directory.Exists(paths.Root) || !asked()) return;
        // the logic was ended a moment ago: its files are let go of soon after
        for (var tries = 0; ; tries++)
        {
            try { Directory.Delete(paths.Root, recursive: true); return; }
            catch (DirectoryNotFoundException) { return; }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                if (tries == 10)
                {
                    log.Error("the data stays", e);
                    failed(paths.Root);
                    return;
                }
                Thread.Sleep(300);
            }
        }
    }

    static bool DeletesToo() => !Silently && Message.Ask(
        L10n.T("Delete your data too?"),
        L10n.T("Your readings, treatments, settings and passwords are still on this PC. Keep them if you may install Sukrara again."),
        answers);

    static void StaysThere(string folder) => Message.Show(
        L10n.T("Some of your data is still there"), L10n.F($"Delete this folder yourself: {folder}"));

    /// <summary>Whoever uninstalls by a script asked for no windows: <c>Update.exe --uninstall --silent</c>, as Windows' own
    /// entry of the app has it (QuietUninstallString).</summary>
    static bool Silently
    {
        get
        {
            try { return ParentProcess.Arguments().Any(a => a is "--silent" or "-s"); }
            // Windows didn't say: the person is asked, and nothing goes without an answer
            catch (Exception e) when (e is Win32Exception or InvalidOperationException) { return false; }
        }
    }

    /// <summary>A person who removes Sukrara hears nothing of it again. Each step on its own: none keeps the others from
    /// happening.</summary>
    /// <param name="links">No longer opens <c>sukrara:</c> links with this copy.</param>
    /// <param name="notices">Takes away what Sukrara left with Windows' notifications: its last word (<c>LastWord</c>), an
    /// update's notice, and what is in the list.</param>
    /// <param name="clicks">Takes away what a click on one would start.</param>
    /// <param name="taskbar">Takes the entries of the taskbar button away.</param>
    /// <param name="again">It started with Windows until now: the setup asks for it again, should it be installed once more
    /// (<see cref="AskAgain"/>).</param>
    internal static void Removed(LoginService login, BackLink link, Action links, Action notices, Action clicks, Action taskbar, Action again)
    {
        // another copy's start with Windows is another copy's
        Attempt("Sukrara still starts with Windows", () =>
        {
            if (login.Status == LoginItem.Status.Off) return;
            login.Unregister();
            Attempt("the setup won't ask for the start with Windows again", again);
        });
        Attempt("the button to go back stays", link.Remove);
        Attempt("sukrara: links still ask for Sukrara", links);
        Attempt("a notice of Sukrara's stays", notices);
        // after the notices: Windows knows them by the name that goes here
        Attempt("Windows would still start Sukrara for a click on a notification", clicks);
        Attempt("the taskbar button's entries stay", taskbar);
    }

    /// <summary>The settings may stay for the next installation, and they say that <i>Start with Windows</i> was set up. It no
    /// longer is, and a PC that restarted would give no alerts, with nobody told.</summary>
    internal static void AskAgain(SukraraPaths paths)
    {
        if (File.Exists(paths.Settings))
            SetupFlow.AskAgain(new FileSettingsStore(paths.Settings), SetupFlow.Step.OpenAtLogin);
    }

    static void Attempt(string failed, Action step)
    {
        try { step(); }
        // Windows' own errors come as many kinds, and the uninstaller waits for nobody
        catch (Exception e) { log.Error(failed, e); }
    }
}
