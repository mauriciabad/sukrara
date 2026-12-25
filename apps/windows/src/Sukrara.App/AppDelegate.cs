// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The app's shell without its windows (AppDelegate.swift): starts the services and the model, passes on what
/// Windows tells (sleep, the clock, the network, a changed setting), and quits in order. The exe makes the windows over
/// <see cref="Model"/> and calls these. Used on the UI thread.</summary>
sealed class AppDelegate
{
    static readonly Log log = new("app");

    /// <summary>How long quitting waits for the model to stop (s) before it ends the app anyway.</summary>
    public const double QuitTimeout = 2;

    readonly AppServices services;
    readonly Func<double, CancellationToken, Task> sleep;
    Task? quitting;

    /// <param name="sleep">The wait of <see cref="QuitTimeout"/> (tests don't wait).</param>
    public AppDelegate(AppModel model, AppServices services, Func<double, CancellationToken, Task>? sleep = null)
    {
        this.services = services;
        this.sleep = sleep ?? Sleep.For;
        Model = model;
        services.Widgets?.Follow(model);
        if (model.SettingsFile is not { } file) return;
        // whoever changed it: the panel, a settings page, the glucose dragged somewhere else
        file.Changed += _ => model.SettingsTouched();
        file.UnsavedChanged += model.SettingsTouched;
    }

    public AppModel Model { get; }

    /// <summary>The windows are there: the model starts to read and to alert.</summary>
    public void DidFinishLaunching()
    {
        Model.Run();
        log.Info($"launched ({AppBuild.Current.Report(AppBuild.Version)}, offline: {Model.Plan.IsOffline})");
    }

    /// <summary>The person comes back to a window of Sukrara: what they may have changed in Windows' settings is read
    /// again.</summary>
    public void DidBecomeActive()
    {
        services.LoginItem?.Refresh();
        Model.CheckNotifications();
    }

    /// <summary>The clock, the time zone or a regional setting changed. .NET keeps what it read of them: without
    /// forgetting it, every time would stay in the zone the PC travelled from.</summary>
    public void SystemChanged()
    {
        CultureInfo.CurrentCulture.ClearCachedData();
        TimeZoneInfo.ClearCachedData();
        Model.SystemTimeChanged();
    }

    /// <summary>An error is about to end the app: written down, so the helper that starts it again can say
    /// why.</summary>
    public void Crashed(Exception error) => services.Stops?.Crashed(error);

    /// <summary>The person signs out or the PC shuts down: Windows ends the app as soon as this returns, so all of it
    /// happens here and now, with nothing left for a later turn.</summary>
    public void SessionEnds()
    {
        Attempt("the end of the session taken for a crash", () => services.Stops?.Quit());
        Attempt("the model not told that the session ends", Model.SessionEnds);
        Attempt("the last settings not saved", () => Model.SettingsFile?.SaveAgain());
        log.Info("the session ends");
    }

    /// <summary>Sukrara is to end, asked by the person or an installer: from here on nothing starts it again, and the
    /// model stops what it started (its state saved, what would ring without the app taken away), for
    /// <see cref="QuitTimeout"/> at most. The exe takes its windows and its icon away when this completes, and exits.
    /// Whatever fails on the way is logged and the app still ends. Asked again meanwhile, it is the same
    /// quit.</summary>
    public Task Quit() => quitting ??= QuitOnce();

    async Task QuitOnce()
    {
        Attempt("the quit taken for a crash", () => services.Stops?.Quit());
        using var enough = new CancellationTokenSource();
        var stopped = StopModel();
        if (await Task.WhenAny(stopped, sleep(QuitTimeout, enough.Token)) == stopped) await enough.CancelAsync();
        else log.Error("quit without waiting any longer for what was running");
    }

    async Task StopModel()
    {
        try { await Model.Stop(); }
        catch (Exception e) { log.Error("what was running didn't stop well", e); }
    }

    /// <summary>One step of ending the app: whatever goes wrong in it is logged (<paramref name="failed"/> says what
    /// that means) and the next ones still happen. An app that can't end would stay without a way out.</summary>
    public static void Attempt(string failed, Action step)
    {
        try { step(); }
        catch (Exception e) { log.Error(failed, e); }
    }
}
