// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Microsoft.Windows.Widgets.Providers;
using Sukrara.App;
using Sukrara.Core;
using BoardSize = Microsoft.Windows.Widgets.WidgetSize;

namespace Sukrara.Widget;

/// <summary>Windows' Widgets board itself (<c>WidgetManager</c>): only a process with a package's identity reaches it.</summary>
sealed class WindowsWidgetBoard : WidgetBoard
{
    readonly WidgetManager manager = WidgetManager.GetDefault();

    public IReadOnlyList<PlacedWidget> Placed =>
        [.. (manager.GetWidgetInfos() ?? []).Select(i => Of(i.WidgetContext)).OfType<PlacedWidget>()];

    public void Show(string id, WidgetCard card) =>
        manager.UpdateWidget(new WidgetUpdateRequestOptions(id) { Template = card.Template, Data = card.Data });

    /// <summary>null = a widget this version doesn't have, left by another one.</summary>
    internal static PlacedWidget? Of(WidgetContext widget) =>
        WidgetKind.FromRawValue(widget.DefinitionId) is { } kind
            ? new(widget.Id, kind, widget.Size == BoardSize.Large ? WidgetSize.Large : WidgetSize.Medium, widget.IsActive)
            : null;
}

/// <summary>What Windows calls when something happens to one of the widgets, on threads of its own. What it hands over is only
/// good during the call.</summary>
sealed class WidgetProvider(WidgetsOnBoard widgets) : IWidgetProvider
{
    static readonly Log log = new("widget");

    public void CreateWidget(WidgetContext widget) => Take("CreateWidget", () => Placed(widget));

    public void DeleteWidget(string id, string customState) => Take("DeleteWidget", () => widgets.Removed(id));

    public void OnWidgetContextChanged(WidgetContextChangedArgs changed) =>
        Take("OnWidgetContextChanged", () => Placed(changed.WidgetContext));

    public void Activate(WidgetContext widget) => Take("Activate", () =>
    {
        // this program lives for days, and .NET keeps what it read: a time in the zone the PC travelled from is a wrong age
        CultureInfo.CurrentCulture.ClearCachedData();
        TimeZoneInfo.ClearCachedData();
        Placed(widget, active: true);
    });

    public void Deactivate(string id) => Take("Deactivate", () => widgets.Deactivated(id));

    public void OnActionInvoked(WidgetActionInvokedArgs action) =>
        Take("OnActionInvoked", () => widgets.Clicked(action.Verb));

    void Placed(WidgetContext context, bool active = false)
    {
        if (WindowsWidgetBoard.Of(context) is { } widget) widgets.Placed(widget with { Active = active || widget.Active });
    }

    /// <summary>An error of ours is logged, and never Windows' to handle.</summary>
    static void Take(string call, Action what)
    {
        log.Info(call);
        AppDelegate.Attempt($"{call} not taken up", what);
    }
}
