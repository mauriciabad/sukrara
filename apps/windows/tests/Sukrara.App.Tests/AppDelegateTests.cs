// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The app's start, what Windows tells it, and its end.</summary>
public sealed class AppDelegateTests : IDisposable
{
    readonly string folder = Directory.CreateTempSubdirectory("sukrara-app-").FullName;

    LaunchPlan Plan => new(new LaunchMode.Normal(), ServicesPlan.None, DataScope.Isolated(folder));

    AppDelegate Started(SettingsStoring settings)
    {
        var services = new AppServices(Plan);
        return new AppDelegate(services.Model(settings, _ => null), services);
    }

    /// <summary>A model whose end is <paramref name="stop"/>.</summary>
    sealed class Ending(LaunchPlan plan, Func<Task> stop) : UnconnectedModel(plan, new InMemorySettingsStore())
    {
        public override Task Stop() => stop();
        public override void SessionEnds() => throw new InvalidOperationException("not now");
    }

    /// <summary>A wait that is over at once, and one that ends only when called off.</summary>
    static Task AtOnce(double seconds, CancellationToken stop) => Task.CompletedTask;
    static Task Never(double seconds, CancellationToken stop) => Task.Delay(Timeout.Infinite, stop);

    public void Dispose() => Directory.Delete(folder, recursive: true);

    [Fact]
    public Task AnOfflineRunMakesNoneOfWindowsParts() => MainThread.Run(() =>
    {
        var services = new AppServices(Plan);
        Plan.Services.Start(services);
        Assert.Null(services.Widgets);
        var model = Started(new InMemorySettingsStore()).Model;
        Assert.IsType<UnconnectedModel>(model);
        Assert.Null(model.Stops);
        Assert.Null(model.LoginItem);
        Assert.Null(model.Updates);
    });

    [Fact]
    public Task ASettingChangedAnywhereReachesTheModel() => MainThread.Run(async () =>
    {
        var store = new FileSettingsStore(Path.Combine(folder, "settings.json"));
        var model = Started(store).Model;
        store.Set(GlucoseUnit.Mmol.RawValue, WindowsSettings.Unit);
        await MainThread.Until(() => model.Unit == GlucoseUnit.Mmol);
        Assert.Equal(GlucoseUnit.Mmol, model.Unit);
        Assert.Same(store, model.SettingsFile);
    });

    [Fact]
    public Task AChangeOfTheClockForgetsTheOldZone() => MainThread.Run(async () =>
    {
        var app = Started(new InMemorySettingsStore());
        var (zone, told) = (TimeZoneInfo.Local, 0);
        app.Model.Changed += () => told++;
        app.SystemChanged();
        Assert.NotSame(zone, TimeZoneInfo.Local); // read from Windows again
        await Task.Yield();
        Assert.Equal(1, told);
    });

    /// <summary>Windows ends the app as soon as the handler returns: nothing may be left for a later turn, and nothing
    /// that fails keeps the rest from being done.</summary>
    [Fact]
    public Task WhenTheSessionEndsItIsAQuitBeforeTheHandlerReturns() => MainThread.Run(() =>
    {
        using var stops = new StopKeeper(folder, Path.Combine(folder, "Sukrara.exe"), StopText.GaveUp);
        var app = new AppDelegate(
            new Ending(Plan, () => Task.CompletedTask), new AppServices(Plan) { Stops = stops });
        Assert.False(stops.Quitting);
        app.SessionEnds();
        Assert.True(stops.Quitting);
    });

    // MARK: quitting

    [Fact]
    public Task QuittingWaitsForTheModelAndAskedTwiceIsOneQuit() => MainThread.Run(async () =>
    {
        var stopped = new TaskCompletionSource();
        var app = new AppDelegate(new Ending(Plan, () => stopped.Task), new AppServices(Plan), Never);
        var quit = app.Quit();
        Assert.Same(quit, app.Quit());
        await Task.Yield();
        Assert.False(quit.IsCompleted);
        stopped.SetResult();
        await quit;
    });

    [Fact]
    public Task WhatDoesntStopKeepsNoOneWaiting() => MainThread.Run(async () =>
    {
        double? waited = null;
        var app = new AppDelegate(
            new Ending(Plan, () => new TaskCompletionSource().Task), new AppServices(Plan),
            (seconds, stop) =>
            {
                waited = seconds;
                return AtOnce(seconds, stop);
            });
        await app.Quit();
        Assert.Equal(AppDelegate.QuitTimeout, waited);
    });

    /// <summary>An app that can't end would stay without a way out: its icon still there, nothing behind it.</summary>
    [Theory, InlineData(true), InlineData(false)]
    public Task AnErrorWhileStoppingStillEndsTheApp(bool atOnce) => MainThread.Run(async () =>
    {
        async Task Later()
        {
            await Task.Yield();
            throw new InvalidOperationException("no disk");
        }
        var stop = atOnce ? () => throw new InvalidOperationException("no disk") : (Func<Task>)Later;
        await new AppDelegate(new Ending(Plan, stop), new AppServices(Plan), Never).Quit();
    });
}
