// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>The running app: the tray icon and the panel over one model. It has no main window, so closing one never
/// ends it: only <i>Quit Sukrara</i> does.</summary>
public sealed partial class DesktopApp : Application
{
    readonly AppModel model;
    readonly SingleInstance only;
    TrayIcon? tray;
    PanelWindow? panel;
    Glance? glance;
    DispatcherQueueTimer? clock;

    internal DesktopApp(LaunchPlan plan, SingleInstance only)
    {
        this.only = only;
        model = new AppModel(plan, new FileSettingsStore(plan.Data.Paths.Settings));
        // WinUI ends the app at an error and keeps the reason to itself: say it first
        UnhandledException += (_, e) => Console.Error.WriteLine($"Sukrara stopped: {e.Exception}");
#if DEBUG
        // a colour or style that doesn't exist is named here; the error alone doesn't say which
        DebugSettings.IsXamlResourceReferenceTracingEnabled = true;
        DebugSettings.XamlResourceReferenceFailed += (_, e) => Console.Error.WriteLine(e.Message);
#endif
        InitializeComponent();
        DispatcherShutdownMode = DispatcherShutdownMode.OnExplicitShutdown;
    }

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
        Tick();
        tray = new TrayIcon();
        glance = new Glance(model);
        panel = new PanelWindow(model, tray);
        tray.Selected += () => panel.Toggle(tray.Place);
        tray.MenuAsked += at => SystemMenu.Show(
            tray.Window, at, TrayMenu.Of(model, glance, () => panel.Open(tray.Place), Quit));
        glance.Clicked += () => panel.Toggle(glance.Place);
        glance.MenuAsked += at => SystemMenu.Show(glance.Handle, at, TrayMenu.OfGlance(model, glance));
        tray.PictureNeeded += DrawTray;
        model.Changed += DrawTray;
        DrawTray();
        var queue = DispatcherQueue.GetForCurrentThread();
        only.WhenAsked(() => queue.TryEnqueue(() => panel.Open(glance.Place ?? tray.Place)));
        clock = queue.CreateTimer();
        clock.Interval = TimeSpan.FromSeconds(30);
        clock.Tick += (_, _) => Tick();
        clock.Start();
    }

    void Tick()
    {
#if DEBUG
        // the made-up wearer's sensor goes on sending
        if (model.Plan.Mode is LaunchMode.Fixture)
        {
            model.Apply(FixtureWearer.Card(DateTimeOffset.Now));
            return;
        }
#endif
        model.Tick(DateTimeOffset.Now);
    }

    void DrawTray()
    {
        var title = model.TrayTitle;
        using var picture = TrayPicture.Draw(title, TrayIcon.PictureSize, TrayIcon.TaskbarIsDark);
        tray?.Show(picture, title.Tooltip);
    }

    void Quit()
    {
        clock?.Stop();
        glance?.Dispose();
        tray?.Dispose();
        panel?.Close();
        Exit();
    }
}
