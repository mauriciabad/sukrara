// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The right-click menus of the tray icon and of the glucose (ContextMenu.swift): what the app does, a line each, and
/// where the glucose is seen, which Settings › Taskbar holds too. A line that can't be used stays, with its reason.</summary>
static class TrayMenu
{
    static readonly MenuItem Line = new();

    /// <param name="add">The treatments' windows, for <i>Log set change</i>.</param>
    /// <param name="readAloud">Says the glucose; null = this run has no voice.</param>
    public static IReadOnlyList<MenuItem> Of(
        AppModel model, Glance glance, WindowOpening windows, TreatmentWindows add, Action? readAloud, Action quit)
    {
        MenuItem Page(string text, PageId page, string? where = null) => new(text, () => windows.Go(page, where));
        return
        [
            new(L10n.T("Open Sukrara"), windows.OpenPanel) { Default = true },
            new(L10n.T("Read glucose aloud"), readAloud)
            {
                Keys = model.Settings.Value(WindowsSettings.ReadAloudShortcut) ? GlobalShortcut.Symbols : null,
                Greyed = Greyed.Unless(readAloud != null, L10n.T("This is a trial run: it makes no sound")),
            },
            Line,
            .. model.LogsSetChanges
                ? [new MenuItem(L10n.T("Log set change"), () => MainActor.Start(add.LogSetChange))
                {
                    Greyed = AddTreatmentAvailability.Of(model).Reason is { } reason ? new Greyed(reason) : null,
                }]
                : Array.Empty<MenuItem>(),
            Page(L10n.T("Treatments"), PageId.Treatments),
            .. model.PumpLinked ? [Page(L10n.T("Pump"), PageId.Pump)] : Array.Empty<MenuItem>(),
            Page(L10n.T("Glucose report"), PageId.Report),
            Page(GuideText.Title, PageId.Guides),
            Line,
            new(L10n.T("Where you see your glucose"))
            {
                Children =
                [
                    Place(glance, GlucosePlace.Taskbar, L10n.T("On the taskbar")),
                    Place(glance, GlucosePlace.Floating, L10n.T("Floating")),
                    Place(glance, GlucosePlace.IconOnly, L10n.T("Only the icon")),
                ],
            },
            .. glance.Hidden ? [new MenuItem(L10n.T("Show glucose again"), glance.ShowAgain)] : Array.Empty<MenuItem>(),
            Line,
            Page(L10n.T("About Sukrara"), PageId.Settings, $"{SettingsPane.General.RawValue}/{new SettingsPage.About().Id}"),
            Page(L10n.T("Settings"), PageId.Settings, ""),
            .. model.Updates is { } updates
                ? [new MenuItem(L10n.T("Check for updates…"), updates.CheckNow)
                {
                    Greyed = Greyed.Unless(updates.CanCheck, L10n.T("Looking for an update now")),
                }]
                : Array.Empty<MenuItem>(),
            Line,
            new(L10n.T("Quit Sukrara"), quit),
        ];
    }

    /// <summary>The glucose's own: how to hide it for a while, where to put it, how large.</summary>
    public static IReadOnlyList<MenuItem> OfGlance(Glance glance) =>
    [
        new(L10n.T("Hide for 1 h"), () => glance.HideFor(TimeSpan.FromHours(1))),
        new(L10n.T("Hide until tomorrow"), glance.HideUntilTomorrow),
        Line,
        .. glance.Settings.Place == GlucosePlace.Floating
            ? new MenuItem[]
            {
                new(L10n.T("Size"))
                {
                    Children =
                    [
                        Size(glance, FloatingSize.Small, L10n.T("Small")), Size(glance, FloatingSize.Medium, L10n.T("Medium")),
                        Size(glance, FloatingSize.Large, L10n.T("Large")),
                    ],
                },
                new(L10n.T("Put back on the taskbar"), () => glance.Settings.Place = GlucosePlace.Taskbar),
            }
            : [new(L10n.T("Float"), () => glance.Settings.Place = GlucosePlace.Floating)],
        new(L10n.T("Only the icon"), () => glance.Settings.Place = GlucosePlace.IconOnly),
    ];

    static MenuItem Place(Glance glance, GlucosePlace place, string text) => new(text, () =>
    {
        glance.Settings.Place = place;
        glance.ShowAgain(); // choosing a place means seeing it there
    })
    { Choice = true, Checked = glance.Settings.Place == place };

    static MenuItem Size(Glance glance, FloatingSize size, string text) =>
        new(text, () => glance.Settings.Size = size) { Choice = true, Checked = glance.Settings.Size == size };
}
