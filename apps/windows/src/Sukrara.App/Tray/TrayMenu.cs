// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary>The right-click menus of the tray icon and of the glucose (ContextMenu.swift). What a settings window will
/// hold is here meanwhile, so every choice can be changed and undone.</summary>
static class TrayMenu
{
    static readonly MenuItem Line = new();

    public static IReadOnlyList<MenuItem> Of(AppModel model, Glance glance, Action open, Action quit) =>
    [
        new(L10n.T("Open Sukrara"), open) { Default = true },
        Line,
        new(L10n.T("Where you see your glucose"))
        {
            Children =
            [
                Place(model, glance, GlucosePlace.Taskbar, L10n.T("On the taskbar")),
                Place(model, glance, GlucosePlace.Floating, L10n.T("Floating")),
                Place(model, glance, GlucosePlace.IconOnly, L10n.T("Only the icon")),
            ],
        },
        .. glance.Hidden ? new MenuItem[] { new(L10n.T("Show glucose again"), glance.ShowAgain) } : [],
        Line,
        new(L10n.T("Quit Sukrara"), quit),
    ];

    /// <summary>The glucose's own: how to hide it for a while, where to put it, how large.</summary>
    public static IReadOnlyList<MenuItem> OfGlance(AppModel model, Glance glance) =>
    [
        new(L10n.T("Hide for 1 h"), () => glance.HideFor(TimeSpan.FromHours(1))),
        new(L10n.T("Hide until tomorrow"), glance.HideUntilTomorrow),
        Line,
        .. model.GlucosePlace == GlucosePlace.Floating
            ? new MenuItem[]
            {
                new(L10n.T("Size"))
                {
                    Children =
                    [
                        Size(model, FloatingSize.Small, L10n.T("Small")), Size(model, FloatingSize.Medium, L10n.T("Medium")),
                        Size(model, FloatingSize.Large, L10n.T("Large")),
                    ],
                },
                new(L10n.T("Put back on the taskbar"), () => model.GlucosePlace = GlucosePlace.Taskbar),
            }
            : [new(L10n.T("Float"), () => model.GlucosePlace = GlucosePlace.Floating)],
        new(L10n.T("Only the icon"), () => model.GlucosePlace = GlucosePlace.IconOnly),
    ];

    static MenuItem Place(AppModel model, Glance glance, GlucosePlace place, string text) => new(text, () =>
    {
        model.GlucosePlace = place;
        glance.ShowAgain(); // choosing a place means seeing it there
    })
    { Choice = true, Checked = model.GlucosePlace == place };

    static MenuItem Size(AppModel model, FloatingSize size, string text) =>
        new(text, () => model.FloatingSize = size) { Choice = true, Checked = model.FloatingSize == size };
}
