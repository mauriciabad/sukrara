// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;

namespace Sukrara.Desktop;

/// <summary>The windows over one coordinator (WindowCoordinator.swift's opening half): the panel beside the taskbar, the one
/// window with its pages, and the small <i>Add treatment</i> window. Each is made the first time it is asked for.</summary>
sealed class DesktopWindows : WindowOpening
{
    static readonly Log log = new("windows");

    readonly Desk desk;
    readonly Func<Rect?> beside;
    readonly string placePath;
    MainWindow? main;
    AddTreatmentWindow? add;
    SetupWindow? setup;

    /// <param name="beside">The tray icon or the glucose, where the small windows open; null = not known.</param>
    /// <param name="quit">Quits Sukrara.</param>
    public DesktopWindows(AppModel model, TrayIcon tray, Func<Rect?> beside, Action quit)
    {
        this.beside = beside;
        placePath = Path.Combine(model.Plan.Data.Paths.Root, "window.json");
        Coordinator = new WindowCoordinator(model, this, sound: () => PcSound.State);
        desk = new Desk(model)
        {
            Treatments = Coordinator.Treatments,
            AddTreatment = Coordinator.AddTreatment,
            Settings = Coordinator.Settings,
            Sets = Coordinator.Sets,
            Follow = Coordinator.Following,
            Leave = Coordinator.Leave,
            Sources = Coordinator.Sources,
            Setup = new SetupModel(Coordinator.Settings, model.LoginItem) { Waits = () => model.Link is LinkState.Requested },
            OpenSetup = OpenSetup,
            // only the app itself makes a sound: a trial run beside it would be taken for an alert
            Sounds = model.Plan.Mode.MakesSound ? new SoundPreview(new SystemSoundOutput(model.Plan.Mode)) : null,
            Go = Go,
            Quit = quit,
        };
        Panel = new PanelWindow(desk, tray);
        Panel.Activated += (_, e) => Activated(e);
    }

    public WindowCoordinator Coordinator { get; }
    public PanelWindow Panel { get; }

    /// <summary>The person comes back to one of Sukrara's windows.</summary>
    public event Action? Active;

    void Activated(Microsoft.UI.Xaml.WindowActivatedEventArgs e)
    {
        if (e.WindowActivationState != Microsoft.UI.Xaml.WindowActivationState.Deactivated) Active?.Invoke();
    }

    /// <summary>Opens the window where it was: a second start of the app, the Start menu.</summary>
    public void OpenMain() => Go(main?.Last ?? PageId.Home);

    /// <summary>Opens a page: always for a person, who asked for it here, in the Start menu or on a notification.</summary>
    public void Go(PageId page, string? where = null)
    {
        desk.Model.Opened();
        if (main is null)
        {
            main = new MainWindow(desk, placePath);
            main.Activated += (_, e) => Activated(e);
        }
        main.Go(page, where);
    }

    /// <summary>The first start of the app itself: setup opens.</summary>
    public void Welcome()
    {
        if (desk.Model.ReadsGlucose && desk.Setup.Flow.IsFirstRun && !desk.Model.Plan.IsOffline) OpenSetup();
    }

    public void OpenFollow()
    {
        if (desk.Setup.TakeInvite(open: setup != null)) OpenSetup();
        else Go(PageId.Settings, $"{SettingsPane.Source.RawValue}/{new SettingsPage.Follow().Id}");
    }

    void OpenSetup()
    {
        desk.Setup.Flow.Reopen();
        if (setup is null)
        {
            setup = new SetupWindow(desk.Setup, desk);
            setup.Activated += (_, e) => Activated(e);
            setup.Closed += (_, _) => setup = null;
        }
        setup.Front();
    }

    public void OpenPanel() => Panel.Open(beside());

    public void Show(AddTreatmentForm form)
    {
        if (add is null)
        {
            add = new AddTreatmentWindow(form, beside());
            add.Closed += (_, _) =>
            {
                add = null;
                Coordinator.AddTreatment.Closed();
            };
        }
        add.Front();
    }

    public void CloseAddTreatment() => add?.Close();

    /// <summary>Sukrara is to end: a dose on its way to the log is waited for, and one that nobody confirmed is said, since
    /// its window goes too. Whatever goes wrong here, the app still ends.</summary>
    public Task Settle() => settling ??= SettleOnce();
    Task? settling;

    async Task SettleOnce()
    {
        try
        {
            if (await Coordinator.AddTreatment.LastWord() is { } lost) Message.Show("Sukrara", lost);
        }
        catch (Exception e) { log.Error("what was on its way to the log wasn't waited for", e); }
    }

    /// <summary>Everything closes, the window's place kept.</summary>
    public void Quit()
    {
        add?.Close();
        setup?.Close();
        main?.Quit();
        Panel.Quit();
    }

#if DEBUG
    /// <summary>Opens what a run to look at asks for (<c>SUKRARA_OPEN</c>): <c>panel</c>, <c>add</c>, <c>setup</c>
    /// (<c>setup/alerts</c>), or a page and a place in it (<c>home</c>, <c>settings/alerts/very_low</c>).</summary>
    public void Try(string open)
    {
        var parts = open.Split('/', 2);
        if (open == "panel") OpenPanel();
        else if (parts[0] == "setup")
        {
            if (SetupFlow.Step.FromRawValue(parts.ElementAtOrDefault(1)) is { } step) desk.Setup.Flow.Open(step);
            OpenSetup();
        }
        else if (open == "add") Coordinator.AddTreatment.OpenAddTreatment();
        else if (Enum.TryParse<PageId>(parts[0], ignoreCase: true, out var page)) Go(page, parts.ElementAtOrDefault(1));
        else log.Error($"SUKRARA_OPEN has nothing called {open}");
    }
#endif
}
