// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;
using Windows.Foundation;
using Windows.UI.ViewManagement;

namespace Sukrara.Desktop;

/// <summary>The looks of Kit.xaml and the few elements every shared control is made of, for the controls written in code.
/// </summary>
static class Kit
{
    /// <summary>How strong what can't be used is drawn: its words, its picture, its value. Never its reason.</summary>
    const double Dim = 0.45;

    static readonly UISettings windows = new();

    /// <summary>A width that holds words, in Windows' text size (Settings › Accessibility › Text size, 100 to 225 %):
    /// <paramref name="fix"/> of it is what doesn't grow with them.</summary>
    public static double Wide(double width, double fix) => fix + (width - fix) * windows.TextScaleFactor;

    public static Style Look(string name) => (Style)Application.Current.Resources[name];

    /// <summary>A text in a look of Kit.xaml ("KitDetail").</summary>
    public static TextBlock Text(string look, string? text = null) => new() { Style = Look(look), Text = text ?? "" };

    /// <summary>Runs something once everything the element's own click led to has happened (<see cref="SettingControl{T}"/>).
    /// </summary>
    public static Action<Action> Later(FrameworkElement element) =>
        action => element.DispatcherQueue.TryEnqueue(DispatcherQueuePriority.Low, () => action());

    /// <summary>A picture of Windows' icon font; Narrator skips it: what stands beside it says it.</summary>
    public static FontIcon Glyph(string glyph, double size = 16)
    {
        var icon = new FontIcon { Style = Look("KitGlyph"), Glyph = glyph, FontSize = size };
        AutomationProperties.SetAccessibilityView(icon, AccessibilityView.Raw);
        return icon;
    }

    /// <summary>Elements side by side, <paramref name="gap"/> apart: one that <c>Fills</c> takes the room the others leave.
    /// </summary>
    public static Grid Columns(double gap, params ReadOnlySpan<(FrameworkElement Element, bool Fills)> columns)
    {
        var grid = new Grid { ColumnSpacing = gap };
        for (var i = 0; i < columns.Length; i++)
        {
            var (element, fills) = columns[i];
            grid.ColumnDefinitions.Add(new ColumnDefinition
            {
                Width = fills ? new GridLength(1, GridUnitType.Star) : GridLength.Auto,
            });
            Grid.SetColumn(element, i);
            grid.Children.Add(element);
        }
        return grid;
    }

    /// <summary>Elements one after the other.</summary>
    public static StackPanel Line(params ReadOnlySpan<UIElement> elements)
    {
        var line = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12 };
        foreach (var e in elements) line.Children.Add(e);
        return line;
    }

    /// <summary>Writes <paramref name="text"/>; without one the line takes no room.</summary>
    public static void Say(this TextBlock line, string? text)
    {
        if (line.Text != (text ?? "")) line.Text = text ?? "";
        line.Show(!string.IsNullOrEmpty(text));
    }

    public static void Show(this UIElement element, bool yes) =>
        element.Visibility = yes ? Visibility.Visible : Visibility.Collapsed;

    public static void Dimmed(this UIElement element, bool yes) => element.Opacity = yes ? Dim : 1;

    /// <summary>What a mouse resting on <paramref name="element"/> reads; none for an empty text.</summary>
    public static void Hint(this DependencyObject element, string? text) =>
        ToolTipService.SetToolTip(element, string.IsNullOrEmpty(text) ? null : text);
}

/// <summary>Its children one after the other, going on under them where a line is full: buttons in a narrow panel or a
/// longer language.</summary>
public sealed partial class WrapRow : Panel
{
    const double Gap = 8;
    /// <summary>Sizes are rounded to the screen's pixels between measuring and arranging: a row that just fitted still
    /// does.</summary>
    const double Rounding = 1;

    protected override Size MeasureOverride(Size room)
    {
        foreach (var child in Children) child.Measure(new Size(room.Width, double.PositiveInfinity));
        return Lay(room.Width, null);
    }

    protected override Size ArrangeOverride(Size room)
    {
        Lay(room.Width, (child, at) => child.Arrange(at));
        return room;
    }

    Size Lay(double width, Action<UIElement, Rect>? put)
    {
        double x = 0, y = 0, line = 0, widest = 0;
        List<(UIElement Child, double X)> along = [];
        // each in the middle of its line: a text beside its buttons
        void End()
        {
            foreach (var (child, at) in along)
                put?.Invoke(child, new Rect(at, y + (line - child.DesiredSize.Height) / 2, child.DesiredSize.Width, child.DesiredSize.Height));
            along.Clear();
        }
        foreach (var child in Children)
        {
            if (child.Visibility == Visibility.Collapsed) continue;
            var size = child.DesiredSize;
            if (x > 0 && x + size.Width > width + Rounding)
            {
                End();
                (x, y, line) = (0, y + line + Gap, 0);
            }
            along.Add((child, x));
            (widest, x, line) = (Math.Max(widest, x + size.Width), x + size.Width + Gap, Math.Max(line, size.Height));
        }
        End();
        return new Size(widest, y + line);
    }
}
