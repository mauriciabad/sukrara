// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The settings pages against THE schema (contracts/settings/settings.json; SettingsSchemaTests.swift, whose other
/// half is Sukrara.Core.Tests'): every setting this app has can be changed on a page, and a page changes only settings the
/// schema has.</summary>
public class SettingsSchemaTests
{
    /// <summary>The settings no page has a row for, each with where it is changed instead.</summary>
    static readonly Dictionary<string, string> elsewhere = new()
    {
        ["alerts.ringsPump"] = "kept with the answer to Where should your alerts ring?: which pump it was about",
        ["alerts.ringsTipClosed"] = "Not now on the panel's tip",
        ["alerts.v"] = "the version of the alerts' stored form",
        ["general.guideTipClosed"] = "Not now on the panel's tip",
        ["report.days"] = "the period chosen on the Report page",
        ["settings.pane"] = "the Mac's last page: here Settings opens on its start page",
        ["setup.steps"] = "the first-run setup",
        ["taskbar.floatingAt"] = "dragging the floating glucose",
    };

    /// <summary>The settings of a page that isn't written yet: they must be on it once it is.</summary>
    static readonly Dictionary<SettingsPane, string[]> waiting = new()
    {
        [SettingsPane.Source] =
        [
            "sensor.manualStart", "source.careLinkCountry", "source.careLinkPatient", "source.dexcomShareAccount",
            "source.dexcomWear", "source.jugglucoAddress", "source.jugglucoWear", "source.kind", "source.libreLinkUpPatient",
            "source.libreLinkUpWear", "source.miniMedWear", "source.nightscoutTreatments", "source.nightscoutUrl",
            "source.nightscoutWear", "source.pump", "source.pumpWhose",
        ],
    };

    sealed class StillUpdater : UpdaterEngine
    {
        public bool AutomaticallyChecks { get; set; } = true;
        public bool AutomaticallyDownloads { get; set; }
        public void Start(Updates updates) => updates.State(canCheck: true, lastCheck: null);
        public void CheckForUpdates() { }
    }

    /// <summary>A row may show only with someone's settings, with a pump, while following, or where something is off.</summary>
    static IEnumerable<SettingsHost> Hosts()
    {
        var follower = Scratch.Settings(WearerSettings.Of("""{"graph":{"low":70}}""", "Marta"));
        follower.Following = () => true;
        var updates = new Updates(new StillUpdater());
        updates.Start();
        yield return Scratch.Host(follower) with { Updates = updates };
        var pump = Scratch.Pump("minimed");
        var hers = Scratch.Settings(own: true);
        hers.PumpState = () => pump;
        hers.UsePump(PumpSystem.MiniMed);
        yield return Scratch.Host(hers);
        var quiet = Scratch.Settings(own: true);
        quiet.Notifications = () => new NotificationState(NotificationPermission.Of(false, false), TimeSensitive.On);
        quiet.Store.Set($"{NotificationPermission.Banners},{NotificationPermission.Sound}", WindowsSettings.QuietHidden);
        yield return Scratch.Host(quiet);
        // her infusion sets, one in her list
        var store = new InMemorySettingsStore();
        store.Set(new SetConfig([new MySet("minimed-extended", Days: 7)]).Json, WindowsSettings.PumpSets);
        var app = new UnconnectedModel(new LaunchPlan(
            new LaunchMode.Normal(), ServicesPlan.None,
            DataScope.Isolated(Path.Combine(Path.GetTempPath(), "sukrara-schema"))), store);
        yield return Scratch.Host(Scratch.Settings(own: true, store: store)) with
        {
            Sets = new InfusionSetModel(app, new TreatmentsModel([], canWrite: false, app), store),
        };
    }

    static HashSet<string> OnPages() =>
        [.. Hosts().SelectMany(Scratch.Forms).SelectMany(f => f.Form.Rows).SelectMany(r => r.Settings)];

    static IEnumerable<string> Windows =>
        SettingsSpec.Settings.Where(s => s.Windows.Length > 0 && s.Type != "secret").Select(s => s.Id);

    [Fact]
    public Task APageChangesOnlySettingsTheSchemaHas() =>
        MainThread.Run(() => Assert.Equal([], OnPages().Except(Windows).Order()));

    [Fact]
    public Task EverySettingIsOnAPageOrSaidWhereElse() => MainThread.Run(() =>
    {
        var later = waiting.Where(w => !w.Key.Exists).SelectMany(w => w.Value);
        var nowhere = Windows.Except(OnPages()).Except(elsewhere.Keys).Except(later).Order().ToList();
        Assert.True(nowhere.Count == 0, string.Join("\n", nowhere));
        // and the list doesn't outlive its reasons
        Assert.Empty(elsewhere.Keys.Where(k => !Windows.Contains(k) || OnPages().Contains(k)).Order());
        Assert.Empty(waiting.SelectMany(w => w.Value).Except(Windows));
    });

    /// <summary>The Mac's pages are the schema's, in its order; Windows' own is Taskbar.</summary>
    [Fact]
    public void ThePagesAreTheSchemas()
    {
        var pane = Contracts.Object("settings/settings.json").Array("settings").Single(s => s.String("id") == "settings.pane");
        Assert.Equal(
            pane.Element.GetProperty("values").EnumerateArray().Select(v => v.GetString()!),
            SettingsPane.AllCases.Where(p => p != SettingsPane.Taskbar).Select(p => p.RawValue));
    }
}
