// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Settings › General (GeneralPane.swift): Settings from (with what's in use and <i>Copy their settings</i>), the
/// read-aloud shortcut, startup (start with Windows), the version and its updates, the card guide, <i>About Sukrara</i> and
/// <i>Quit</i>. The unit and the trend arrow are in Readings, the taskbar has a page of its own.</summary>
static class GeneralPane
{
    public static SettingsForm Form(SettingsHost host)
    {
        var model = host.Model;
        var sections = new List<SettingsSection>();
        // only while the source is another Sukrara: every other source runs this PC's own settings
        if (model.LinkSource) sections.Add(SettingsFromPicker.Of(host));
        sections.Add(new SettingsSection(
        [
            new SwitchRow(
                L10n.F($"Read glucose aloud with {GlobalShortcut.Symbols}"),
                model.Store.Value(WindowsSettings.ReadAloudShortcut),
                on => model.Choose(on, WindowsSettings.ReadAloudShortcut))
            {
                Detail = L10n.T(
                    "From any app: the value, its trend and how old it is, in Windows' own voice. Turn it off if another app uses these keys."),
                Settings = ["general.readAloudShortcut"],
            },
        ])
        { Title = L10n.T("Read aloud") });
        sections.Add(StartWithWindowsRows.Of(host));
        sections.Add(new SettingsSection(
        [
            new TextRow(L10n.T("Language"))
            {
                Value = AppLanguage.Current == AppLanguage.Es ? "Español" : "English",
                Detail = L10n.T("Sukrara speaks Windows' language: Spanish, or English for any other"),
                Buttons = [new Act(L10n.T("Language settings…"), () => host.OpenLink("ms-settings:regionlanguage"))],
            },
        ])
        { Id = "language" });
        sections.Add(UpdateRows.Of(host));
        sections.Add(new SettingsSection(
        [
            new PageRow(L10n.T("Graph and metrics"), host.OpenGuide) { Detail = GuideText.Summary },
            SharedSections.Link(model, new SettingsPage.About(), L10n.T(
                "The version, the privacy policy, the website and Sukrara on other devices")),
            new TextRow(L10n.T("Quit Sukrara"))
            {
                Detail = L10n.T("No glucose and no alerts on this PC until you open it again"),
                Buttons = [new Act(L10n.T("Quit"), host.Quit)],
            },
        ])
        { Id = "about" });
        return new SettingsForm([.. sections]);
    }

    /// <summary>"0.13.0 · GitHub version" / "0.13.0 · Microsoft Store version" for a release; any other build says it is a
    /// development build and of what ("Development build · 0.14.5 + 23 commits · d744fd74 · 14 Nov"), so nobody takes it for
    /// the release.</summary>
    internal static string VersionText(
        string version, Distribution distribution, AppBuild build, CultureInfo? locale = null) =>
        build.DevelopmentText(version, locale) ?? (distribution == Distribution.Github
            ? L10n.F($"{version} · GitHub version") : L10n.F($"{version} · Microsoft Store version"));
}

/// <summary>The version, <i>Check for updates…</i> and the updater's switches (it keeps them: schema
/// <c>update.automaticChecks</c>, <c>update.automaticInstall</c>). Off: no check by itself, no reminder; <i>Check for
/// updates…</i> still works.</summary>
static class UpdateRows
{
    public static SettingsSection Of(SettingsHost host)
    {
        var model = host.Model;
        var version = new TextRow(L10n.T("Version"))
        {
            Value = GeneralPane.VersionText(model.Version, model.Distribution, model.Build),
        };
        SettingsRow[] other = host.Other is { IsInstalled: true } too
            ? [new NoticeRow(new NoticeContent(too.AlsoInstalled(too.Number))
            {
                Buttons = [new Act(L10n.T("Installed apps…"), () => host.OpenLink(InstalledApps))],
            })] : [];
        if (!model.Distribution.HasOwnUpdater())
            return new SettingsSection(
            [
                version with
                {
                    Detail = L10n.T("The Microsoft Store updates Sukrara, only while it's closed. Sukrara tells you when there is an update."),
                    Buttons = host.Updates is { } store ? [Check(store)] : [],
                },
                .. other,
            ])
            { Id = "version" };
        if (host.Updates is not { } updates)
            return new SettingsSection([
                version with
                {
                    Buttons = [new Act(L10n.T("Check for updates…"), () => { })
                        { Greyed = new Greyed(L10n.T("Not in this version yet")) }],
                },
                .. other,
            ])
            { Id = "version", Title = L10n.T("Updates") };
        return new SettingsSection(
        [
            version with
            {
                Detail = LastCheck(updates.LastCheck, DateTimeOffset.Now),
                Buttons = [Check(updates)],
            },
            new SwitchRow(
                L10n.T("Check for updates automatically"), updates.AutomaticChecks, on => updates.AutomaticChecks = on)
            {
                Detail = L10n.T(
                    "Once a day, from sukrara.mauri.app. Every update is signed and checked before it installs."),
                Settings = ["update.automaticChecks"],
            },
            new SwitchRow(
                L10n.T("Download updates automatically"), updates.AutomaticDownloads,
                on => updates.AutomaticDownloads = on)
            {
                Detail = L10n.T("Sukrara asks before it restarts to install them."),
                Greyed = Greyed.BySwitch(updates.AutomaticChecks), Settings = ["update.automaticInstall"],
            },
            .. other,
        ])
        { Id = "version", Title = L10n.T("Updates") };
    }

    /// <summary>Windows' list of what is installed, where an app is uninstalled.</summary>
    const string InstalledApps = "ms-settings:appsfeatures";

    static Act Check(Updates updates) => new(L10n.T("Check for updates…"), updates.CheckNow)
    {
        Greyed = Greyed.Unless(updates.CanCheck, L10n.T("Looking for an update now")),
    };

    /// <summary>"Last checked 23 Dec 2026, 14:32" / "Not checked yet".</summary>
    internal static string LastCheck(DateTimeOffset? at, DateTimeOffset now) => at switch
    {
        null => L10n.T("Not checked yet"),
        { } t when now - t < TimeSpan.FromHours(24) =>
            L10n.F($"Last checked {Durations.Text((int)(now - t).TotalMinutes)} ago"),
        { } t => L10n.F($"Last checked {Clock.DateTime(t)}"),
    };
}

/// <summary>Settings from: their settings or This PC's own, the sentence saying what's in use, and in Custom the copy of the
/// wearer's settings and the reset to Sukrara's defaults (each asked first).</summary>
static class SettingsFromPicker
{
    public static SettingsSection Of(SettingsHost host)
    {
        var model = host.Model;
        return new SettingsSection(
        [
            PickerRow.Of(
                L10n.T("Settings from"), SettingsFrom.AllCases, f => Name(f, model), model.SettingsFrom,
                f => model.SettingsFrom = f) with
            {
                Detail = model.InUse, Settings = ["follower.settingsFrom", "alerts.source"],
            },
        ])
        {
            Title = L10n.T("Settings"),
            Footer = L10n.T(
                "Their settings decide the ranges, the trend arrow, the time shown, the rings, the lines, the last treatment, the sensor countdown and when to alert; This PC's own lets you set them here. Sounds, the no-data alert, the notification's buttons and each place's own time shown and sensor time are always this PC's."),
            Buttons = model.Editable ? [Copy(host), Reset(host)] : [],
        };
    }

    static Act Copy(SettingsHost host) => new(L10n.T("Copy their settings…"), () => host.Ask(new Question(
        L10n.F($"Copy {host.Model.Who}'s settings?"),
        L10n.T(
            "This PC's ranges, time shown, rings, lines, last treatment, sensor countdown and alert rules become theirs, as a starting point to change. Sounds and the other settings of this PC stay."),
        [new Question.Answer(L10n.T("Copy settings"), host.Model.CopyWearer)])))
    {
        Greyed = Greyed.Unless(host.Model.Wearer != null, L10n.T("Their phone hasn't sent them yet")),
    };

    static Act Reset(SettingsHost host) => new(L10n.T("Reset to defaults…"), () => host.Ask(new Question(
        L10n.T("Reset to Sukrara's defaults?"),
        L10n.T(
            "This PC's ranges, trend arrow, graph, rings, lines, last treatment, sensor countdown, pump display, alert rules and automatic mute go back to Sukrara's defaults. Sounds, the no-data alert, Mute all and the notification's buttons stay."),
        [new Question.Answer(L10n.T("Reset to defaults"), host.Model.ResetToDefaults, Destructive: true)])));

    internal static string Name(SettingsFrom f, SettingsModel model) => f == SettingsFrom.Custom
        ? L10n.T("This PC's own")
        : model.Wearer?.Wearer is { } name ? L10n.F($"{name}'s settings") : L10n.T("Their settings");
}

/// <summary><i>Start with Windows</i> with every state of Windows' own list in words and its way out (the Mac's
/// <c>OpenAtLoginRows</c>); a run that may not touch it says so (the switch is greyed) instead of a switch that does
/// nothing.</summary>
static class StartWithWindowsRows
{
    public static SettingsSection Of(SettingsHost host)
    {
        var rows = new List<SettingsRow>
        {
            new SwitchRow(L10n.T("Start with Windows"), host.Login?.IsOn == true, on => host.Login?.Set(on))
            {
                Detail = L10n.T("Starts when you sign in. A PC that sleeps, is off or waits for you to sign in doesn't alert"),
                Greyed = Greyed.Unless(
                    host.Login != null, L10n.T("Not available in this run (development or test build).")),
                Settings = ["general.openAtLogin"],
            },
        };
        if (host.Login is { } login && Note(login.State, login.LastError) is { } note)
            rows.Add(new NoticeRow(new NoticeContent(note)
            {
                Buttons = login.OffersStartupApps
                    ? [new Act(L10n.T("Open startup apps"), () => host.OpenLink(LoginItem.StartupApps))] : [],
            }));
        return new SettingsSection([.. rows]) { Title = L10n.T("Startup") };
    }

    /// <summary>The line under the switch (a refused change first: it explains why the switch didn't move), null when the
    /// switch says it all (on / off).</summary>
    internal static string? Note(LoginItem.Status state, string? error) =>
        error is { } e ? L10n.F($"Couldn't change Start with Windows: {e}")
        : state is LoginItem.Status.NeedsApproval or LoginItem.Status.OffInWindows
            ? L10n.T("It's switched off in Windows' startup apps. Switch Sukrara on there.") : null;
}
