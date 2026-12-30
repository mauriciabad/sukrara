// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Sukrara.App;
using Sukrara.Core;
using Windows.ApplicationModel.DataTransfer;
using Windows.Storage;
using Windows.System;

namespace Sukrara.Desktop;

/// <summary>THE place a click asks Windows for something it may refuse: opening a page, putting a text on the clipboard. A
/// refusal is an error thrown in the click's handler, which would end the app and its alerts; here it is logged and said
/// where the click was.</summary>
static class ToWindows
{
    static readonly Log log = new("windows");

    /// <summary>Opens a page of Windows' Settings, one of the web in the person's browser, or a file of Sukrara's in the app
    /// they read such files with.</summary>
    /// <param name="over">Any element of the window it was asked for in.</param>
    /// <param name="opened">What follows once it is open; it doesn't when it isn't.</param>
    public static void Open(string link, UIElement over, Action? opened = null) => Try(
        // the address isn't logged whole: one of a source has its site's name
        $"opening a {link.Split(':')[0]} link", async () => new Uri(link) is { IsFile: true } file
            ? await Launcher.LaunchFileAsync(await StorageFile.GetFileFromPathAsync(file.LocalPath))
            : await Launcher.LaunchUriAsync(new Uri(link)), new Question(
            L10n.T("Windows didn't open it"), new Uri(link) switch
            {
                { IsFile: true } file => L10n.F($"You can open the file yourself: {file.LocalPath}"),
                { Scheme: "https" } => L10n.F($"You can type the address in your browser: {link}"),
                _ => L10n.T("Open Windows' Settings yourself and look for it there."),
            }, [])
            { Cancel = L10n.T("OK") }, over, opened);

    /// <summary>Opens an app's page for whoever says themselves what follows when Windows doesn't (false).</summary>
    public static Task<bool> Opens(string link) =>
        Asked($"opening a {link.Split(':')[0]} link", async () => await Launcher.LaunchUriAsync(new Uri(link)));

    /// <summary>Puts a text on the clipboard.</summary>
    /// <param name="over">Any element of the window it was asked for in.</param>
    public static void Copy(string text, UIElement over) => Try("copying", () =>
    {
        var data = new DataPackage();
        data.SetText(text);
        Clipboard.SetContent(data);
        return Task.FromResult(true);
    }, new Question(
        L10n.T("It wasn't copied"), L10n.T("Another app is using the clipboard. Try again."), [])
    { Cancel = L10n.T("OK") }, over);

    /// <summary>Asks, and says <paramref name="refused"/> when it doesn't happen.</summary>
    static void Try(string what, Func<Task<bool>> ask, Question refused, UIElement over, Action? done = null) =>
        MainActor.Start(async () =>
    {
        if (await Asked(what, ask)) done?.Invoke();
        else if (over.XamlRoot != null) await QuestionDialog.Ask(refused, over);
    });

    static async Task<bool> Asked(string what, Func<Task<bool>> ask)
    {
        try
        {
            if (await ask()) return true;
            log.Error($"{what}: Windows said no");
        }
        // whatever Windows throws, it only means that this didn't happen
        catch (Exception e) { log.Error($"{what} failed", e); }
        return false;
    }
}
