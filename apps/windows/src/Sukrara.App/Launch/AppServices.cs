// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The app's <see cref="IServiceStarting"/> (AppServices.swift): the only code that starts what outlives a
/// crash, touches Windows' startup apps or starts an updater. <see cref="ServicesPlan.Start"/> calls it, so an offline
/// run (a dev build, a snapshot, a made-up person) makes none of it.</summary>
/// <param name="updater">Makes the updater; null = this version has none.</param>
/// <param name="activation">Makes what registers Sukrara with Windows as an app that notifies; null = this run shows no
/// notifications.</param>
/// <param name="pages">Makes what shows a service's own sign-in page (MiniMed's); null = this run opens none.</param>
sealed class AppServices(
    LaunchPlan plan, Func<UpdaterEngine>? updater = null, Func<NotificationActivation>? activation = null,
    Func<SignInBrowsing>? pages = null)
    : IServiceStarting
{
    /// <summary>Brings Sukrara back after a crash.</summary>
    public StopKeeper? Stops { get; internal set; }
    public LoginItem? LoginItem { get; private set; }
    public Updates? Updates { get; private set; }
    /// <summary>Hands the card to the widgets; null = this version has none.</summary>
    public WidgetFeed? Widgets { get; private set; }
    /// <summary>Writes the start with Windows as it has to be (<see cref="RunKey.Renew"/>); null = this version has none of its own.</summary>
    public Action? RenewStart { get; private set; }
    /// <summary>Shows a service's own sign-in page; null = this run opens none.</summary>
    public SignInBrowsing? SignInPages { get; private set; }
    /// <summary>Windows' notifications, once the model rings through them; null = this run shows none.</summary>
    public NotificationPosting? Notifications { get; private set; }
    /// <summary>What an answer to one does, for the windows to add theirs.</summary>
    public NotificationResponder? Answers { get; private set; }

    public void Start(Service service)
    {
        switch (service)
        {
            case Service.Restart:
                Stops = StopKeeper.Installed(plan.Data.Paths, AppBuild.Current.Report(AppBuild.Version));
                break;
            case Service.LoginItem:
                if (plan.Distribution == Distribution.Store)
                {
                    LoginItem = new LoginItem(new PackageStartup());
                    break;
                }
                var run = new RunKey(Environment.ProcessPath!, () => OtherVersion.Of(plan)?.IsInstalled == true);
                RenewStart = run.Renew;
                LoginItem = new LoginItem(run);
                break;
            // a package's links are in its manifest
            case Service.Links when plan.Distribution == Distribution.Github:
                // without it an invite is pasted by hand
                AppDelegate.Attempt("links don't open Sukrara", SukraraLinks.Installed.Register);
                break;
            case Service.Updater when updater != null:
                Updates = new Updates(updater());
                Updates.Start();
                break;
            case Service.WidgetFeed:
                Widgets = new WidgetFeed(WidgetPipe.Name(plan.Data));
                break;
            case Service.CareLink when pages != null:
                SignInPages = pages();
                break;
            // the sources and the alerts are the logic's, which the model starts (LogicModel)
            default: break;
        }
    }

    /// <summary>Makes the camera of the follow step's QR scanner; null = this run uses none.</summary>
    public Func<QRCamera>? ScannerCamera =>
        plan.Services.Allows(Service.Camera) ? () => new SystemCamera(plan.Services)
#if DEBUG
        : plan.Mode is LaunchMode.Fixture ? () => new SyntheticCamera()
#endif
        : null;

    /// <summary>The app's model over what this run started: a made-up person's in a fixture run, the logic's where one is
    /// installed, else the one that says it can't read glucose yet.</summary>
    public AppModel Model(SettingsStoring settings, Func<string, string?> env)
    {
#if DEBUG
        if (plan.Mode is LaunchMode.Fixture) return FixtureModel.Of(plan, settings, env);
#endif
        var firstUse = GuideTip.FirstUse(plan.Data.Paths);
        // a dev copy's icon says nothing of the person's
        var icon = plan.IsOffline ? null : new HiddenIcon(Environment.ProcessPath!);
        if (Logic(env) is not { } logic || activation is null)
            return new UnconnectedModel(plan, settings)
            {
                Stops = Stops,
                LoginItem = LoginItem,
                Updates = Updates,
                FirstUse = firstUse,
                Icon = icon,
            };
        Answers = new NotificationResponder();
        var delivery = Delivery(activation, Answers, env);
        var model = new LogicModel(plan, settings, logic, delivery)
        {
            Stops = Stops,
            LoginItem = LoginItem,
            Updates = Updates,
            FirstUse = firstUse,
            Icon = icon,
            SignInPages = SignInPages,
            Bluetooth = plan.Services.Allows(Service.Ble) ? () => new WindowsBluetooth(plan.Services) : null,
        };
        model.Hear(Answers);
        return model;
    }

    /// <summary>What an alert goes out through: this PC's speakers and Windows' notifications.</summary>
    AlertDelivery Delivery(
        Func<NotificationActivation> activation, NotificationResponder answers, Func<string, string?> env)
    {
#if DEBUG
        if (DevAlerts.Silent(plan, env))
        {
            Notifications = new DevAlerts.Notifications();
            return new(Notifications, new AlertPlayer(new DevAlerts.Sounds()), () => PcSoundState.On);
        }
#endif
        Notifications = new SystemNotificationCenter(activation(), plan.Data.Paths, answers.Respond);
        return new(Notifications, new AlertPlayer(new SystemSoundOutput(plan.Mode)), () => PcSound.State);
    }

    /// <summary>What starts the logic; null = there is none, or this run must not alert.</summary>
    internal LogicCommand? Logic(Func<string, string?> env)
    {
#if DEBUG
        // over this dev run's own data
        if (DevOnline.Logic(env) is { } told) return told;
#endif
        return plan.Services.Allows(Service.Notifications | Service.Alerts)
            ? LogicCommand.Installed(AppContext.BaseDirectory) : null;
    }
}
