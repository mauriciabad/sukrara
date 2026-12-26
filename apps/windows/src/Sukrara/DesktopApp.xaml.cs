// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>The running app: the tray icon, the glucose and the panel over one model (<see cref="AppDelegate"/> starts
/// and stops what is behind them), and its windows (<see cref="DesktopWindows"/>). Closing one never ends it: only
/// <i>Quit Sukrara</i>, or Windows, does.</summary>
public sealed partial class DesktopApp : Application
{
    /// <summary>After Windows didn't take the tray's picture: Explorer is busy or starting.</summary>
    static readonly TimeSpan TrayAgain = TimeSpan.FromSeconds(3);

    static readonly Log log = new("app");
    readonly AppServices services;
    readonly AppDelegate app;
    readonly SingleInstance only;
    readonly DateTimeOffset began = DateTimeOffset.Now;
    /// <summary>The links to open, the one that started the app first.</summary>
    readonly LinkInbox links = new();
    TrayIcon tray = null!;
    Glance glance = null!;
    DesktopWindows windows = null!;
    DispatcherQueueTimer trayAgain = null!;
    /// <summary>Says the glucose; null = this run has no voice.</summary>
    Action? readAloud;
    /// <summary>What Windows tells, let go in this order when quitting.</summary>
    readonly List<IDisposable> watches = [];

    /// <param name="link">What the app was started to open; null = nothing in particular.</param>
    internal DesktopApp(LaunchPlan plan, SettingsStoring settings, SingleInstance only, string? link)
    {
        this.only = only;
#if DEBUG
        // to look at the other language without changing this PC's
        if (Environment.GetEnvironmentVariable("SUKRARA_LANGUAGE") is { Length: > 0 } language)
            CultureInfo.CurrentUICulture = CultureInfo.DefaultThreadCurrentUICulture = CultureInfo.GetCultureInfo(language);
#endif
        if (link != null) links.Receive(link);
        // first, so that whatever fails after it is recorded and mended
        services = new AppServices(
            plan, UpdateWindow.Updater(plan, () => app?.Model, () => services?.Notifications, Quit, () => tray?.Handle ?? 0),
            () =>
            {
                var activator = new NotificationActivator(plan.Data.Paths);
                watches.Add(activator);
                return activator;
            }, () => new SignInWindow());
        plan.Services.Start(services);
        if (only.TookOver == true) OtherVersion.StartsInstead(services.LoginItem, settings);
        app = new AppDelegate(services.Model(settings, Environment.GetEnvironmentVariable), services);
#if DEBUG
        // a dev run has no service, and its page is the made-up person's, or a made-up server's of this PC
        app.Model.SignInPages ??= new SignInWindow();
#endif
        // WinUI ends the app at an error and keeps the reason to itself
        UnhandledException += (_, e) =>
        {
            app.Crashed(e.Exception);
            Console.Error.WriteLine($"Sukrara stopped: {e.Exception}");
        };
#if DEBUG
        // a colour or style that doesn't exist is named here; the error alone doesn't say which
        DebugSettings.IsXamlResourceReferenceTracingEnabled = true;
        DebugSettings.XamlResourceReferenceFailed += (_, e) => Console.Error.WriteLine(e.Message);
#endif
        InitializeComponent();
#if DEBUG
        // to look at the other theme without changing this PC's
        if (Environment.GetEnvironmentVariable("SUKRARA_THEME") is { Length: > 0 } theme)
            RequestedTheme = theme == "dark" ? ApplicationTheme.Dark : ApplicationTheme.Light;
#endif
        DispatcherShutdownMode = DispatcherShutdownMode.OnExplicitShutdown;
    }

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
        var model = app.Model;
        var queue = DispatcherQueue.GetForCurrentThread();
        trayAgain = queue.CreateTimer();
        (trayAgain.Interval, trayAgain.IsRepeating) = (TrayAgain, false);
        trayAgain.Tick += (_, _) => DrawTray();

        tray = new TrayIcon();
        glance = new Glance(model);
        windows = new DesktopWindows(model, tray, beside: () => glance.Place ?? tray.Place, Quit);
        windows.Active += app.DidBecomeActive;
        if (services.Answers is { } answers) windows.Coordinator.Follow(answers);
        windows.Coordinator.Following.MakeCamera = services.ScannerCamera;
        tray.Pressed += windows.Panel.Pressed;
        tray.Selected += () => windows.Panel.Toggle(tray.Place, icon: true);
        tray.MenuAsked += at => SystemMenu.Show(tray.Handle, at,
            [.. TrayMenu.Of(model, glance, windows, windows.Coordinator.AddTreatment, readAloud, Quit), .. Tries]);
        tray.PictureNeeded += DrawTray;
        tray.SystemChanged += app.SystemChanged;
        tray.CloseAsked += Quit;
        glance.CloseAsked += Quit;
        tray.SessionEnds += app.SessionEnds;
        tray.InstallerCloses += InstallerCloses;
        glance.Pressed += windows.Panel.Pressed;
        glance.Clicked += () => windows.Panel.Toggle(glance.Place, icon: false);
        glance.MenuAsked += at => SystemMenu.Show(glance.Handle, at, TrayMenu.OfGlance(glance));
        model.Changed += DrawTray;
        DrawTray();

        Watch(model);
        watches.Add(new MainThreadWatch(SynchronizationContext.Current!, e =>
        {
            Console.Error.WriteLine(e.Message);
            // only where somebody opens it again
            if (services.Stops is not { } stops) return;
            stops.Crashed(e);
            Environment.FailFast(e.Message);
        }));
        only.WhenAsked(
            answer => queue.TryEnqueue(() => answer()), Open,
            () => OtherVersion.StartsNoMore(services.LoginItem, app.Model.Settings), Quit);
        app.DidFinishLaunching();
        if (services.Notifications != null && OtherVersion.Of(model.Plan) is { } other)
            MainActor.Start(stop => other.TakeNotices(
                () => UpdateNotice.Watches(model, began), SystemNotificationCenter.TakeAllOf, Sleep.For, stop));
        if (services.RenewStart is { } renew)
            MainActor.Start(stop => OtherVersion.StartAtSignIn(
                () => UpdateNotice.Watches(model, began),
                () => AppDelegate.Attempt("the start with Windows stays as it was written", renew), Sleep.For, stop));
        windows.Welcome();
        foreach (var link in links.Launched()) windows.Coordinator.Open(link);
        if (model.Plan.Services.Allows(Service.Links)) SetTaskbarList(queue, tries: 3);
#if DEBUG
        if (Environment.GetEnvironmentVariable("SUKRARA_OPEN") is { Length: > 0 } open) windows.Try(open);
#endif
    }

    /// <summary>Another launch asked: its link, or the window.</summary>
    void Open(string? link)
    {
        if (link is null) windows.OpenMain();
        else foreach (var ours in links.Receive(link)) windows.Coordinator.Open(ours);
    }

    /// <summary>The taskbar button's own entries; once more a little later while Windows doesn't take them.</summary>
    void SetTaskbarList(DispatcherQueue queue, int tries)
    {
        if (TaskbarList.SetOnce(Environment.ProcessPath!, TaskbarList.Told(app.Model.Plan.Data.Paths)) || tries == 1) return;
        var again = queue.CreateTimer();
        (again.Interval, again.IsRepeating) = (TimeSpan.FromSeconds(20), false);
        again.Tick += (_, _) => SetTaskbarList(queue, tries - 1);
        again.Start();
    }

    /// <summary>What Windows tells the model: sleep, waking and the way out to the internet; then the keys and the voice. Each
    /// on its own: Sukrara starts and alerts without any of them.</summary>
    void Watch(AppModel model)
    {
        AppDelegate.Attempt("sleep and waking aren't heard", () =>
        {
            var power = new PowerWatch();
            power.WillSleep += model.WillSleep;
            power.DidWake += model.DidWake;
            watches.Add(power);
        });
        AppDelegate.Attempt("the network isn't watched", () => watches.Add(new NetworkWatch(model.NetworkChanged)));
        // only the installed app takes the system-wide keys: a dev run may have the person's own copy beside it
        if (!model.Plan.IsOffline) AppDelegate.Attempt("no shortcut, no voice", () => KeysAndVoice(model));
    }

    void KeysAndVoice(AppModel model)
    {
        var (keys, voice) = (new HotKey(), new WindowsVoice());
        var aloud = new ReadAloud(voice);
        readAloud = () => aloud.Toggle(model.MenubarTitle.AccessibilityLabel);
        var shortcut = new GlobalShortcut(keys, readAloud);
        void Follow() => shortcut.Set(model.Settings.Value(WindowsSettings.ReadAloudShortcut));
        model.Changed += Follow;
        Follow();
        watches.AddRange([shortcut, keys, voice]);
    }

    void DrawTray()
    {
        if (Put(() => app.Model.TrayTitle)) { trayAgain.Stop(); return; }
        Put(() => TrayTitle.Lost);
        trayAgain.Start();
    }

    /// <summary>False = it isn't the icon's picture now: it couldn't be drawn, or Windows didn't take it.</summary>
    bool Put(Func<TrayTitle> wanted)
    {
        try
        {
            var title = wanted();
            using var picture = TrayPicture.Draw(title, TrayIcon.PictureSize, TrayIcon.TaskbarIsDark);
            return tray.Show(picture, title.Tooltip);
        }
        catch (Exception e)
        {
            log.Error("the icon wasn't drawn", e);
            return false;
        }
    }

    /// <summary>Quits in order: the model stops and saves while the icon still shows, then what is on screen goes. Each
    /// step on its own: none keeps the app from ending.</summary>
    void Quit()
    {
        // at once, not in a later turn: a launch that asks in between must not be told that Sukrara is there
        AppDelegate.Attempt("another launch not told of the quit", () => only.Quits(opensAgain: OwnPrograms.Awaited));
        MainActor.Start(QuitInOrder);
    }

    async Task QuitInOrder()
    {
        foreach (var watch in watches) AppDelegate.Attempt($"{watch.GetType().Name} not let go", watch.Dispose);
        watches.Clear();
        await windows.Settle();
        await app.Quit();
        AppDelegate.Attempt("the tray's timer not stopped", trayAgain.Stop);
        AppDelegate.Attempt("the glucose not taken away", glance.Dispose);
        AppDelegate.Attempt("the tray icon not taken away", tray.Dispose);
        AppDelegate.Attempt("the windows not closed", windows.Quit);
        Exit();
    }

    /// <summary>An installer closes Sukrara, which has saved: it ends here and now. Not by <see cref="Quit"/>: that
    /// takes away the notice that nobody is watching, and WinUI breaks when its windows close while Windows still talks
    /// to each of them (0xE0464645 in Microsoft.UI.Windowing, 6 s of its error report before the process
    /// ends).</summary>
    void InstallerCloses()
    {
        // the Store updates it, although the manifest has it wait: Windows opens Sukrara again, or this says that it didn't
        if (app.Model.Plan.Distribution == Distribution.Store)
            AppDelegate.Attempt("nothing says that Sukrara was closed", () =>
                UpdateNotice.For(app.Model, services.Notifications)?.LeaveForTheStore());
        AppDelegate.Attempt("the tray icon not taken away", tray.Dispose);
        Environment.Exit(0);
    }

#if DEBUG
    /// <summary>Made once: each one registers with Windows, plays and alerts by itself.</summary>
    AlertTryout? tryout;

    /// <summary>A fixture run's menu also has every scene and reason to try.</summary>
    IEnumerable<MenuItem> Tries => app.Model is not FixtureModel person ? [] :
    [
        new(),
        (tryout ??= new AlertTryout(person.Plan.Data.Paths)).Menu,
        new("Glucose")
        {
            Children =
            [
                .. FixtureModel.Scene.AllCases.Select(s => new MenuItem(s.ToString(), () => person.Glucose = s)
                {
                    Choice = true, Checked = person.Glucose == s,
                }),
            ],
        },
        new("Reason for no value")
        {
            Children =
            [
                new MenuItem("None", () => person.Tried = null) { Choice = true, Checked = person.Tried == null },
                .. FixtureModel.Reasons.Select(g => new MenuItem(g.Of)
                {
                    Children =
                    [
                        .. g.Reasons.Select(r => new MenuItem(Title(r), () => person.Tried = r)
                        {
                            Choice = true, Checked = person.Tried == r,
                        }),
                    ],
                }),
            ],
        },
    ];

    static string Title(NoDataReason reason) =>
        NoDataText.Of(reason, DateTimeOffset.Now.TimeIntervalSince1970).Title;
#else
    static IEnumerable<MenuItem> Tries => [];
#endif
}
