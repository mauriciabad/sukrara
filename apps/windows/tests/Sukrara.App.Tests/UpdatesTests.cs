// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App.Tests;

public class UpdatesTests
{
    /// <summary>An updater that does nothing and counts what it is asked.</summary>
    sealed class StillUpdater : UpdaterEngine
    {
        public bool AutomaticallyChecks { get; set; } = true;
        public bool AutomaticallyDownloads { get; set; }
        public int Checks { get; private set; }
        public bool Started { get; private set; }
        public void Start(Updates updates) => Started = true;
        public void CheckForUpdates() => Checks++;
    }

    static LaunchPlan Plan(ServicesPlan services) => new(
        new LaunchMode.Normal(), services, DataScope.Isolated(Path.Combine(Path.GetTempPath(), "sukrara-updates")));

    [Fact]
    public void TheUpdaterStartsOnlyWhenThePlanAllowsItAndTheVersionHasOne()
    {
        var plan = Plan(new ServicesPlan(Service.Updater));
        var none = new AppServices(plan);
        plan.Services.Start(none);
        Assert.Null(none.Updates);

        var engine = new StillUpdater();
        var some = new AppServices(plan, () => engine);
        plan.Services.Start(some);
        Assert.NotNull(some.Updates);
        Assert.True(engine.Started);

        // an offline run never even makes it
        var offline = Plan(ServicesPlan.None);
        var dev = new AppServices(offline, () => throw new InvalidOperationException("made"));
        offline.Services.Start(dev);
        Assert.Null(dev.Updates);
    }

    [Fact]
    public void AScheduledUpdateIsRemindedUntilLaterOrLookedAt()
    {
        var engine = new StillUpdater();
        var updates = new Updates(engine);
        Assert.Null(updates.Reminder);
        updates.Found("0.14.0", ready: false);
        Assert.Equal(new Updates.Available("0.14.0", Ready: false), updates.Reminder);
        updates.Later();
        Assert.Null(updates.Reminder);
        updates.Found("0.14.0", ready: true);
        updates.CheckNow(); // the panel's Install…: the updater's window, with the update found
        Assert.Equal(1, engine.Checks);
        updates.Attended();
        Assert.Null(updates.Reminder);
    }

    [Fact]
    public void TheSwitchesAreTheUpdatersOwn()
    {
        var engine = new StillUpdater();
        var updates = new Updates(engine);
        Assert.Equal((true, false), (updates.AutomaticChecks, updates.AutomaticDownloads));
        updates.AutomaticDownloads = true;
        updates.AutomaticChecks = false;
        Assert.Equal((false, true), (engine.AutomaticallyChecks, engine.AutomaticallyDownloads));
        updates.Settings(automaticChecks: true, automaticDownloads: false); // changed in the updater's own window
        Assert.Equal((true, false), (updates.AutomaticChecks, updates.AutomaticDownloads));
        var told = 0;
        updates.Changed += () => told++;
        var when = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
        updates.State(canCheck: true, when);
        updates.State(canCheck: true, when);
        Assert.Equal((true, when, 1), (updates.CanCheck, updates.LastCheck, told));
    }
}
