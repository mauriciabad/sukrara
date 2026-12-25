// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Microsoft.UI.Text;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Documents;
using Microsoft.UI.Xaml.Input;
using Sukrara.App;
using Sukrara.Core;
using Windows.Graphics;
using Windows.System;

namespace Sukrara.Desktop;

/// <summary>The updater's window (Sparkle's own on the Mac): shows <see cref="UpdateView"/> of the updater's step and decides
/// nothing. There is one at most, and only while there is something to show.</summary>
public sealed partial class UpdateWindow : Window
{
    /// <summary>Its size at 100 %: with the notes, and without them.</summary>
    static readonly SizeInt32 withNotes = new(560, 520), without = new(480, 260);

    static UpdateWindow? open;

    readonly UpdateSession updater;
    readonly Version current = Version.Parse(AppBuild.Version);
    UpdateView? view;

    /// <summary>Makes the installed app's updater; null = this build has no key to check an update with, so it has
    /// none.</summary>
    /// <param name="plan">This launch: only one that may update itself makes it (<see cref="AppServices"/>).</param>
    /// <param name="model">The app's model; null = it isn't there yet.</param>
    /// <param name="notifications">Windows' notifications; null = this version shows none.</param>
    /// <param name="quit">Quits Sukrara, the normal way.</param>
    /// <param name="window">A window of Sukrara's, for the Microsoft Store; 0 = none yet.</param>
    internal static Func<UpdaterEngine>? Updater(
        LaunchPlan plan, Func<AppModel?> model, Func<NotificationPosting?> notifications, Action quit, Func<nint> window)
    {
        var began = DateTimeOffset.Now;
        var memory = Path.Combine(plan.Data.Paths.Root, "updates.json");
        var version = Version.Parse(AppBuild.Version);
        var arch = RuntimeInformation.ProcessArchitecture.ToString().ToLowerInvariant();
        bool AlertIsUp() => model() is { } m && UpdateNotice.AlertIsUp(m);
        bool Watches() => model() is { } m && UpdateNotice.Watches(m, began);
        UpdateNotice? Notice() => UpdateNotice.For(model(), notifications());
        if (plan.Distribution == Distribution.Store)
            return () => new StoreUpdater(new StoreWorld
            {
                Shelf = new MicrosoftStore(window, ToWindows.Opens),
                Version = version,
                Arch = arch,
                Windows = Environment.OSVersion.Version,
                Downloads = new WebDownloads(),
                Memory = memory,
                AlertIsUp = AlertIsUp,
                Watches = Watches,
                Notice = Notice,
                Quit = () =>
                {
                    WidgetsWindow.Close();
                    quit();
                },
                Show = Show,
            });
        if (UpdateKey.Public is not { } key) return null;
        return () => new FeedUpdater(new UpdaterWorld
        {
            Key = Convert.FromBase64String(key),
            Version = version,
            Arch = arch,
            Windows = Environment.OSVersion.Version,
            Downloads = new WebDownloads(),
            Place = VelopackPlace.Installed(),
            Memory = memory,
            AlertIsUp = AlertIsUp,
            Watches = Watches,
            Notice = Notice,
            Quit = () =>
            {
                // Velopack begins when this process ends
                OwnPrograms.Awaited = true;
                quit();
            },
            Show = Show,
        });
    }

    /// <summary>Opens the window, or brings it to the front.</summary>
    internal static void Show(UpdateSession updater)
    {
        open ??= new UpdateWindow(updater);
        open.AppWindow.Show(activateWindow: true);
        open.Activate();
        Native.SetForegroundWindow(WinRT.Interop.WindowNative.GetWindowHandle(open));
    }

    UpdateWindow(UpdateSession updater)
    {
        this.updater = updater;
        InitializeComponent();
        var frame = OverlappedPresenter.Create();
        (frame.IsMaximizable, frame.IsMinimizable) = (false, false);
        AppWindow.SetPresenter(frame);
        ExtendsContentIntoTitleBar = false;
        Captions.Icon(this);
        Root.KeyDown += (_, e) => { if (e.Key == VirtualKey.Escape) Close(); };
        updater.Changed += Update;
        Closed += (_, _) =>
        {
            open = null;
            updater.Changed -= Update;
            updater.Close();
        };
        Update();
        Centre();
    }

    void Update()
    {
        var now = UpdateView.Of(updater.Step, current);
        if (now == null)
        {
            Close();
            return;
        }
        var before = view;
        view = now;
        Heading.Text = now.Title;
        Says.Text = now.Text;
        Says.Visibility = Shown(now.Text.Length > 0);
        Progress.Visibility = Shown(now.Progress != null);
        Progress.IsIndeterminate = now.Progress < 0;
        Progress.Value = now.Progress is >= 0 and var share ? share : 0;
        NotesPart.Visibility = Shown(now.Notes != null);
        if (now.Notes is { } update && before?.Notes != update) ShowNotes(update);
        // a download's progress must not take the keyboard from the button it is on
        if (before == null || !before.Buttons.SequenceEqual(now.Buttons)) ShowButtons(now);
        if (before?.Notes != now.Notes) Resize();
    }

    static Visibility Shown(bool shown) => shown ? Visibility.Visible : Visibility.Collapsed;

    void ShowButtons(UpdateView now)
    {
        Buttons.Children.Clear();
        foreach (var button in now.Buttons)
        {
            var shown = new Button { Content = button.Label, MinWidth = 96 };
            // at work there is only calling it off: an Enter meant for the button before must not
            if (now.Progress == null && Buttons.Children.Count == 0)
            {
                shown.Style = (Style)Application.Current.Resources["AccentButtonStyle"];
                shown.Loaded += (_, _) => shown.Focus(FocusState.Programmatic);
            }
            shown.Click += (_, _) => Answer(button.Answer);
            Buttons.Children.Add(shown);
        }
    }

    void Answer(UpdateAnswer answer)
    {
        switch (answer)
        {
            case UpdateAnswer.Install: updater.Install(); break;
            case UpdateAnswer.Skip: updater.Skip(); break;
            case UpdateAnswer.Restart: updater.Restart(); break;
            case UpdateAnswer.Check: updater.CheckForUpdates(); break;
            case UpdateAnswer.Download:
                ToWindows.Open(UpdateView.DownloadPage.AbsoluteUri, Root, opened: Close);
                break;
            default: Close(); break;
        }
    }

    void ShowNotes(FeedItem update)
    {
        Notes.Blocks.Clear();
        foreach (var part in UpdateNotes.Of(update.Notes))
        {
            var shown = new Paragraph { Margin = new Thickness(Math.Max(0, part.Depth - 1) * 16, 0, 0, 8) };
            if (part.Marked) shown.Inlines.Add(new Run { Text = "• " });
            foreach (var run in part.Runs) shown.Inlines.Add(Inline(run, part.Heading));
            Notes.Blocks.Add(shown);
        }
        Page.NavigateUri = update.Page is { } page && UpdateNotes.IsOurs(page) ? page : null;
        Page.Visibility = Shown(Page.NavigateUri != null);
    }

    static Inline Inline(NoteRun run, bool heading)
    {
        var text = new Run
        {
            Text = run.Text,
            FontWeight = run.Bold || heading ? FontWeights.SemiBold : FontWeights.Normal,
            FontStyle = run.Italic ? Windows.UI.Text.FontStyle.Italic : Windows.UI.Text.FontStyle.Normal,
        };
        return run.Link is { } to ? new Hyperlink { NavigateUri = to, Inlines = { text } } : text;
    }

    void Resize()
    {
        var scale = Native.GetDpiForWindow(WinRT.Interop.WindowNative.GetWindowHandle(this)) / 96.0;
        var size = view?.Notes != null ? withNotes : without;
        AppWindow.ResizeClient(new SizeInt32((int)(size.Width * scale), (int)(size.Height * scale)));
    }

    void Centre()
    {
        Resize();
        var work = DisplayArea.Primary.WorkArea;
        AppWindow.Move(new PointInt32(
            work.X + (work.Width - AppWindow.Size.Width) / 2, work.Y + (work.Height - AppWindow.Size.Height) / 2));
    }
}
