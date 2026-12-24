// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The app's <see cref="IServiceStarting"/> (AppServices.swift): the only code that starts what outlives a
/// crash, touches Windows' startup apps or starts an updater. <see cref="ServicesPlan.Start"/> calls it, so an offline
/// run (a dev build, a snapshot, a made-up person) makes none of it.</summary>
/// <param name="updater">Makes the updater; null = this version has none.</param>
sealed class AppServices(LaunchPlan plan, Func<UpdaterEngine>? updater = null) : IServiceStarting
{
    /// <summary>Brings Sukrara back after a crash.</summary>
    public StopKeeper? Stops { get; internal set; }
    public LoginItem? LoginItem { get; private set; }
    public Updates? Updates { get; private set; }

    public void Start(Service service)
    {
        switch (service)
        {
            case Service.Restart:
                Stops = StopKeeper.Installed(plan.Data.Paths, AppBuild.Current.Report(AppBuild.Version));
                break;
            case Service.LoginItem:
                LoginItem = new LoginItem(new RunKey(Environment.ProcessPath!));
                break;
            case Service.Links:
                // without it an invite is pasted by hand
                AppDelegate.Attempt("links don't open Sukrara", SukraraLinks.Installed.Register);
                break;
            case Service.Updater when updater != null:
                Updates = new Updates(updater());
                Updates.Start();
                break;
            // the sources, the alerts and what they need belong to the logic behind AppModel, which this version
            // doesn't have (UnconnectedModel)
            default: break;
        }
    }

    /// <summary>The app's model over what this run started: a made-up person's in a fixture run, else the one that says
    /// it can't read glucose yet.</summary>
    public AppModel Model(SettingsStoring settings, Func<string, string?> env)
    {
#if DEBUG
        if (plan.Mode is LaunchMode.Fixture) return FixtureModel.Of(plan, settings, env);
#endif
        return new UnconnectedModel(plan, settings)
        {
            Stops = Stops,
            LoginItem = LoginItem,
            Updates = Updates,
            FirstUse = GuideTip.FirstUse(plan.Data.Paths),
        };
    }
}
