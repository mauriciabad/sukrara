// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>What the app knows and shows (AppModel.swift): the readings, the settings and why there's no value. Used on
/// the UI thread. Today it has no source: only a debug run's made-up readings fill it (<c>FixtureWearer</c>).</summary>
sealed class AppModel(LaunchPlan plan, SettingsStoring settings)
{
    public LaunchPlan Plan { get; } = plan;
    public SettingsStoring Settings { get; } = settings;
    public GraphConfig Graph { get; private set; } = new();
    public GlucoseUnit Unit { get; private set; } = GlucoseUnit.Mgdl;
    CardData data = new() { Readings = [], Now = Seconds(DateTimeOffset.Now) };

    /// <summary>What the card shows now: the surfaces draw from this and nothing else.</summary>
    public CardData CardData => data;

    /// <summary>Something a surface shows changed: new data, or the time (a reading gets old by itself).</summary>
    public event Action? Changed;

    public GlucoseLook Look => GlucoseCard.Face(data, Unit, CardSurface.MenubarTitle);

    /// <summary>The value's sentence, the same on every surface (the tooltip, Narrator, reading aloud).</summary>
    public string Spoken => GlucoseCard.AccessibilityLabel(data, Unit, CardSurface.MenubarTitle, Graph);

    public TrayTitle TrayTitle => Sukrara.App.TrayTitle.Of(Look, data, Graph, Spoken, muted: false, NoDataReason);

    /// <summary>What the glucose on the taskbar or floating shows, in the person's style (the Mac's menu bar title).
    /// </summary>
    public MenubarTitle MenubarTitle => Sukrara.App.MenubarTitle.Of(
        Look, data, Graph, new MenubarStyle(Settings), Spoken, AlertUIState.Idle, NoDataReason);

    public GlucosePlace GlucosePlace
    {
        get => GlucosePlace.FromRawValue(Settings.Value(WindowsSettings.GlucosePlace)) ?? GlucosePlace.Taskbar;
        set => Set(value.RawValue, WindowsSettings.GlucosePlace);
    }

    public FloatingSize FloatingSize
    {
        get => FloatingSize.FromRawValue(Settings.Value(WindowsSettings.FloatingSize)) ?? FloatingSize.Medium;
        set => Set(value.RawValue, WindowsSettings.FloatingSize);
    }

    /// <summary>The centre of the floating glucose where it was left, screen pixels; null = nowhere yet.</summary>
    public Point? FloatingAt
    {
        get => Settings.Value(WindowsSettings.FloatingAt).Split(',') is [var x, var y]
            && int.TryParse(x, CultureInfo.InvariantCulture, out var px)
            && int.TryParse(y, CultureInfo.InvariantCulture, out var py) ? new Point(px, py) : null;
        set => Set(value is { } p ? string.Create(CultureInfo.InvariantCulture, $"{Num.Int(p.X)},{Num.Int(p.Y)}") : "",
            WindowsSettings.FloatingAt);
    }

    void Set<T>(T value, SettingSpec<T> spec) where T : notnull
    {
        Settings.Set(value, spec);
        Changed?.Invoke();
    }

    /// <summary>Why there's no value to show, or null while there is one. A PC that can't alert says so, never "no
    /// readings" as if it were watching.</summary>
    public string? NoDataReason => Plan.Mode is LaunchMode.Fixture ? null
        : L10n.T("This version can't read glucose yet");

    public void Apply(CardData next)
    {
        data = next;
        Changed?.Invoke();
    }

    /// <summary>The time went on: the card's ages, its window and the value's freshness move with it.</summary>
    public void Tick(DateTimeOffset now) => Apply(data with { Now = Seconds(now) });

    static double Seconds(DateTimeOffset t) => t.ToUnixTimeMilliseconds() / 1000.0;
}
