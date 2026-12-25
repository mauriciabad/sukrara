// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Settings › Taskbar: where the glucose is on screen (Windows' own, docs/65), and the look it has there, the Mac's
/// Settings › General › Menu bar (#258, #219; MenubarSection.swift): the value as text or a pill, coloured by range or not,
/// the trend as the arrow or a sparkline. Every choice shows its preview, drawn by the taskbar's own code with made-up
/// readings in this PC's unit and ranges, and follows the other choices. Always this PC's own.</summary>
static class MenubarSection
{
    /// <summary>Windows' Settings › Personalization › Taskbar, where the icon is taken out of the ^.</summary>
    public const string TaskbarSettings = "ms-settings:taskbar";

    public static SettingsForm Form(SettingsHost host) => new([Where(host.Model), Icon(host), Look(host.Model)]);

    /// <summary>Only where it is, for setup's step.</summary>
    public static SettingsForm Places(SettingsHost host) => new([Where(host.Model) with { Title = null, Id = "where" }, Icon(host)]);

    /// <summary>One setting with three places: dragging the glucose off the taskbar or back changes it too.</summary>
    static SettingsSection Where(SettingsModel model)
    {
        var place = GlucosePlace.FromRawValue(model.Store.Value(WindowsSettings.GlucosePlace)) ?? GlucosePlace.Taskbar;
        var size = FloatingSize.FromRawValue(model.Store.Value(WindowsSettings.FloatingSize)) ?? FloatingSize.Medium;
        return new SettingsSection(
        [
            OptionsRow.Of(
                L10n.T("Where you see your glucose"), GlucosePlace.AllCases, p => p switch
                {
                    GlucosePlace.Taskbar => new RowOption(L10n.T("On the taskbar"))
                    {
                        Detail = L10n.T("Always in sight: beside the ^, or before Start if more of it fits there. Drag it off and it floats"),
                        Mark = L10n.T("Recommended"),
                    },
                    GlucosePlace.Floating => new RowOption(L10n.T("Floating"))
                    {
                        Detail = L10n.T("Over the other windows, on any screen. Drag it back to the taskbar"),
                    },
                    _ => new RowOption(L10n.T("Only the icon")) { Detail = L10n.T("The value on Sukrara's icon, no more") },
                }, place, p => model.Choose(p.RawValue, WindowsSettings.GlucosePlace)) with
            {
                Titled = false, Settings = ["taskbar.glucose"],
            },
            PickerRow.Of(
                L10n.T("Size"), FloatingSize.AllCases, s => s switch
                {
                    FloatingSize.Small => L10n.T("Small"),
                    FloatingSize.Medium => L10n.T("Medium"),
                    _ => L10n.T("Large"),
                }, size, s => model.Choose(s.RawValue, WindowsSettings.FloatingSize)) with
            {
                Detail = L10n.T("Of the floating glucose"), Settings = ["taskbar.floatingSize"],
                Greyed = Greyed.Unless(place == GlucosePlace.Floating, L10n.T("Needs Floating")),
            },
        ])
        {
            Title = L10n.T("Where you see your glucose"),
            Footer = L10n.T("Right-click it to hide it for 1 h or until tomorrow. It hides by itself over a full screen."),
        };
    }

    /// <summary>Windows puts every new icon behind the ^, and no app can take its own out.</summary>
    static SettingsSection Icon(SettingsHost host) => new(
    [
        new TextRow(L10n.T("Keep Sukrara's icon in sight"))
        {
            Detail = L10n.T(
                "Windows puts new icons behind the ^. Drag Sukrara's from there onto the taskbar, or turn it on in Windows' settings under “Other system tray icons”."),
            Picture = new RowPicture.Glyph("\uE70E"),
            Buttons = [new Act(L10n.T("Taskbar settings…"), () => host.OpenLink(TaskbarSettings))],
        },
    ])
    { Title = L10n.T("Taskbar icon") };

    static SettingsSection Look(SettingsModel model)
    {
        var style = model.MenubarStyle;
        // the value choices preview with the arrow: the value is what they differ in
        MenubarStyle Plain(MenubarValue v) => style with { Value = v, Trend = MenubarTrend.Arrow, PumpIob = false };
        RowPicture Sample((int Mgdl, double Rate) v, MenubarStyle s) => new RowPicture.Taskbar(
            MenubarTitle.Sample(v.Mgdl, v.Rate, model.Unit, s, model.Graph, now: at));
        return new SettingsSection(
        [
            OptionsRow.Of(L10n.T("Value"), MenubarValue.AllCases, v => new RowOption(Name(v))
            {
                Pictures = [.. Values(model.Graph.Bands).Select(x => Sample(x, Plain(v)))],
            }, style.Value, v => model.Choose(v.RawValue, WindowsSettings.MenubarValue)) with
            {
                Settings = ["statusbar.macValue"],
            },
            // only a pill has corners: greyed while the value is always text
            OptionsRow.Of(L10n.T("Pill corners"), MenubarCorners.AllCases, c => new RowOption(Name(c))
            {
                Pictures =
                    [.. Pills(model.Graph.Bands).Select(x => Sample(x, Plain(MenubarValue.Pill) with { Corners = c }))],
            }, style.Corners, c => model.Choose(c.RawValue, WindowsSettings.MenubarPillCorners)) with
            {
                Greyed = Greyed.Unless(style.Value != MenubarValue.Text, L10n.T("Only a pill has corners")),
                Settings = ["statusbar.macPillCorners"],
            },
            new SwitchRow(
                L10n.T("Colour by range"), style.Color, on => model.Choose(on, WindowsSettings.MenubarColor))
            {
                Detail = L10n.T("Off: the taskbar's colour, like its other icons."), Settings = ["statusbar.macColor"],
            },
            new SwitchRow(L10n.T("Active insulin"), model.MenubarPumpIob, on => model.MenubarPumpIob = on)
            {
                Detail = L10n.T("Beside the glucose: 124 2.4u"), Greyed = model.InsulinNeeds,
                Settings = ["pump.iobBeside"],
            },
            // five whole layouts, each previewed: every one valid, the result seen before it is picked
            OptionsRow.Of(L10n.T("Trend"), MenubarTrend.AllCases, t => new RowOption(Name(t))
            {
                Pictures = [Sample((112, -0.4), style with { Trend = t })],
            }, style.Trend, t => model.Choose(t.RawValue, WindowsSettings.MenubarTrend)) with
            {
                Settings = ["statusbar.macTrend"],
            },
        ])
        {
            Title = L10n.T("How it looks there"),
            Footer = L10n.T(
                "The mini graph shows the last 3 hours, the newest hour widest. With little room it goes first, then the arrow, never the number."),
        };
    }

    /// <summary>When the made-up readings are: always the same moment, so a preview redraws only when it changes.</summary>
    static readonly DateTimeOffset at = new(2026, 1, 1, 12, 0, 0, TimeSpan.Zero);

    /// <summary>The previews' readings in these ranges: very low, low, in range and very high, each with its trend.
    /// </summary>
    static ValueList<(int, double)> Values(Bands b) =>
    [
        (b.VeryLow - 4, -1.6), ((b.VeryLow + b.Low) / 2 + 1, -0.8), ((b.Low + b.High) / 2, 0.2), (b.VeryHigh + 26, 1.2),
    ];

    /// <summary>The corners' previews: a two-digit very low and a three-digit very high, as pills.</summary>
    static ValueList<(int, double)> Pills(Bands b) => [(b.VeryLow - 4, -1.6), (b.VeryHigh + 26, 1.2)];

    static string Name(MenubarCorners c) => c switch
    {
        MenubarCorners.Square => L10n.T("Square"),
        MenubarCorners.Rounded => L10n.T("Rounded"),
        _ => L10n.T("Round"),
    };

    static string Name(MenubarValue v) => v switch
    {
        MenubarValue.Mixed => L10n.T("Pill when very low or very high"),
        MenubarValue.Text => L10n.T("Text"),
        _ => L10n.T("Pill"),
    };

    static string Name(MenubarTrend t) => t switch
    {
        MenubarTrend.ArrowSparkRight => L10n.T("Arrow and mini graph to the right"),
        MenubarTrend.ArrowSparkLeft => L10n.T("Arrow, mini graph to the left"),
        MenubarTrend.Arrow => L10n.T("Arrow"),
        MenubarTrend.SparkRight => L10n.T("Mini graph to the right"),
        _ => L10n.T("Mini graph to the left"),
    };
}
