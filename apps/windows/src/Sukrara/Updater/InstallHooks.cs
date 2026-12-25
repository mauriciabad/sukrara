// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.App;
using Sukrara.Core;
using Windows.UI.Notifications;

namespace Sukrara.Desktop;

/// <summary>What Sukrara does when Velopack runs it for a moment (<see cref="LaunchPlan.FromInstaller"/>): nothing when it was
/// installed, updated or is about to be replaced; when it is removed, it takes away what would go on without it. The
/// readings, the settings and the keys stay: they are the person's.</summary>
static class InstallHooks
{
    static readonly Log log = new("update");

    public static int Run(IReadOnlyList<string> args)
    {
        if (args[0] == "--veloapp-uninstall")
            Removed(
                new RunKey(Environment.ProcessPath!), new RegistryBackLink(), SukraraLinks.Installed.Unregister, NoNotices,
                () => TaskbarList.Remove(TaskbarList.Told(SukraraPaths.User(
                    Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData)))));
        return 0;
    }

    /// <summary>A person who removes Sukrara hears nothing of it again. Each step on its own: none keeps the others from
    /// happening.</summary>
    /// <param name="links">No longer opens <c>sukrara:</c> links with this copy.</param>
    /// <param name="notices">Takes away what Sukrara left with Windows' notifications: its last word (<c>LastWord</c>), an
    /// update's notice, and what is in the list.</param>
    /// <param name="taskbar">Takes the entries of the taskbar button away.</param>
    internal static void Removed(LoginService login, BackLink link, Action links, Action notices, Action taskbar)
    {
        // another copy's start with Windows is another copy's
        Attempt("Sukrara still starts with Windows", () =>
        {
            if (login.Status != LoginItem.Status.Off) login.Unregister();
        });
        Attempt("the button to go back stays", link.Remove);
        Attempt("sukrara: links still ask for Sukrara", links);
        Attempt("a notice of Sukrara's stays", notices);
        Attempt("the taskbar button's entries stay", taskbar);
    }

    static void NoNotices()
    {
        var notifier = ToastNotificationManager.CreateToastNotifier(SukraraIDs.AppID);
        foreach (var waiting in notifier.GetScheduledToastNotifications()) notifier.RemoveFromSchedule(waiting);
        ToastNotificationManager.History.Clear(SukraraIDs.AppID);
    }

    static void Attempt(string failed, Action step)
    {
        try { step(); }
        // Windows' own errors come as many kinds, and the uninstaller waits for nobody
        catch (Exception e) { log.Error(failed, e); }
    }
}
