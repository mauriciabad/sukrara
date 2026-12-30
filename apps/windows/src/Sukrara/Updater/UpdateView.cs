// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.App;

namespace Sukrara.Desktop;

/// <summary>What a button of the updater's window does.</summary>
enum UpdateAnswer
{
    /// <summary>Closes the window; what that means in each step: <see cref="FeedUpdater.Close"/>.</summary>
    Close,
    Install, Skip, Restart,
    /// <summary>Asks the feed again.</summary>
    Check,
    /// <summary>Opens the page the installer is on.</summary>
    Download,
}

sealed record UpdateButton(string Label, UpdateAnswer Answer);

/// <summary>What the updater's window says in a step, and the ways out of it. No step is without one, and what is at stake,
/// whether Sukrara goes on watching, is always said.</summary>
/// <param name="Progress">0 to 1; less = at work, without saying how much is left; null = nothing is going on.</param>
/// <param name="Notes">The update's own notes show under the text.</param>
/// <param name="Buttons">The first one is what Enter presses, unless something is going on.</param>
sealed record UpdateView(string Title, string Text, double? Progress, FeedItem? Notes, IReadOnlyList<UpdateButton> Buttons)
{
    /// <summary>At work, however long it takes.</summary>
    public const double Endless = -1;

    /// <summary>The page with the installer.</summary>
    public static readonly Uri DownloadPage = new("https://sukrara.mauri.app/windows/");

    static UpdateButton Closes(string label) => new(label, UpdateAnswer.Close);

    /// <summary>The window in <paramref name="step"/>; null = there is nothing to show.</summary>
    /// <param name="current">The version that runs.</param>
    public static UpdateView? Of(UpdateStep step, Version current) => step switch
    {
        UpdateStep.Checking => new(
            L10n.T("Checking for updates"), "", Endless, null, [Closes(L10n.T("Cancel"))]),
        UpdateStep.UpToDate => new(
            L10n.T("You're up to date"), L10n.F($"Sukrara {current} is the newest version."), null, null,
            [Closes(L10n.T("OK"))]),
        UpdateStep.Offered { Update: var update } => new(
            L10n.F($"Sukrara {update.Version} is available"),
            L10n.F($"You have {current}. Sukrara goes on alerting while the update downloads."), null, update,
            [
                new(L10n.T("Install update"), UpdateAnswer.Install), Closes(L10n.T("Later")),
                new(L10n.T("Skip this version"), UpdateAnswer.Skip),
            ]),
        UpdateStep.Downloading { Update: var update, Share: var share } => new(
            L10n.F($"Downloading Sukrara {update.Version}"), L10n.T("Sukrara goes on alerting meanwhile."), share, null,
            [Closes(L10n.T("Cancel"))]),
        UpdateStep.Preparing { Update: var update } => new(
            L10n.F($"Checking Sukrara {update.Version}"), L10n.T("Sukrara goes on alerting meanwhile."), Endless, null,
            [Closes(L10n.T("Cancel"))]),
        UpdateStep.Ready { Version: var version } => new(
            L10n.F($"Sukrara {version} is ready to install"),
            L10n.T("Restarting Sukrara takes a few seconds, without alerts. Do it while you're at this PC, to see that it comes back."),
            null, null, [new(L10n.T("Restart now"), UpdateAnswer.Restart), Closes(L10n.T("Later"))]),
        UpdateStep.Held { Version: var version } => new(
            L10n.F($"Sukrara {version} is ready to install"),
            L10n.T("There is an alert now. You can restart Sukrara once it's over: this window says when."), Endless, null,
            [Closes(L10n.T("Later"))]),
        UpdateStep.Restarting { Version: var version } => new(
            L10n.F($"Installing Sukrara {version}"), L10n.T("Sukrara comes back in a few seconds."), Endless, null, []),
        UpdateStep.InTheStore { Version: var version, Alerting: var alerting } => new(
            version is null ? L10n.T("A new version of Sukrara is available") : L10n.F($"Sukrara {version} is available"),
            alerting ? L10n.T("There is an alert now. You can close Sukrara once it's over: this window says when.")
                : L10n.T("The Microsoft Store can't update Sukrara while it's open. “Close and update” closes it and opens its page in the Store: press Update there, and then Open. Until then this PC gives no alerts."),
            alerting ? Endless : null, null,
            alerting ? [Closes(L10n.T("Later"))]
                : [new(L10n.T("Close and update"), UpdateAnswer.Restart), Closes(L10n.T("Later"))]),
        UpdateStep.Leaving => new(L10n.T("Opening the Microsoft Store"), "", Endless, null, []),
        UpdateStep.Failed { Why: var why } => Failed(why, current),
        UpdateStep.NotInPlace { Version: var version } => new(
            L10n.F($"Sukrara {version} isn't installed"),
            L10n.F($"You have {current}, and it goes on alerting. “Check for updates…” offers the new version again."), null,
            null, [Closes(L10n.T("OK"))]),
        _ => null,
    };

    static UpdateView Failed(UpdateFailure why, Version current)
    {
        var again = new UpdateButton(L10n.T("Try again"), UpdateAnswer.Check);
        var download = new UpdateButton(L10n.T("Open the download page"), UpdateAnswer.Download);
        var close = Closes(L10n.T("Close"));
        var (title, text, buttons) = why switch
        {
            UpdateFailure.NoAnswer => (
                L10n.T("Can't check for updates"),
                L10n.T("sukrara.mauri.app doesn't answer. Check the internet connection."), new[] { again, close }),
            UpdateFailure.BadFeed => (
                L10n.T("Can't check for updates"),
                L10n.T("What answered isn't Sukrara's update list. Some networks ask you to sign in first: open any web page."),
                [again, close]),
            UpdateFailure.BrokenDownload => (
                L10n.T("The update didn't download"), L10n.T("The connection was cut before it ended."), [again, close]),
            UpdateFailure.NotSigned => (
                L10n.T("The update isn't Sukrara's"),
                L10n.T("What was downloaded doesn't have Sukrara's signature, so it wasn't installed. Try again another day, and tell us if it goes on."),
                [close]),
            UpdateFailure.WrongPackage => (
                L10n.T("The update isn't the right one"),
                L10n.T("What was downloaded isn't the version it should be, so it wasn't installed. Try again another day, and tell us if it goes on."),
                [close]),
            UpdateFailure.Disk => (
                L10n.T("The update can't be saved"),
                L10n.T("The disk may be full, or another program may be using Sukrara's folder. An update needs 600 MB."),
                [again, close]),
            UpdateFailure.NotInstalled => (
                L10n.T("This copy can't update itself"),
                L10n.T("It isn't where Sukrara's installer puts it. Install the new version from the website: your readings and settings are kept."),
                [download, close]),
            UpdateFailure.NoStore => (
                L10n.T("Can't check for updates"),
                L10n.T("The Microsoft Store doesn't answer. Check the internet connection."), [again, close]),
            UpdateFailure.NoStorePage => (
                L10n.T("The Microsoft Store didn't open"),
                L10n.T("Open it from the Start menu. To update Sukrara there, close Sukrara first."), [again, close]),
            _ => (
                L10n.T("Sukrara can't restart by itself"),
                L10n.T("The update is ready, but Windows didn't open what puts it in place. Install it from the website instead."),
                [download, close]),
        };
        return new(title, $"{text}\n\n{L10n.F($"Sukrara {current} goes on alerting.")}", null, null, buttons);
    }
}
