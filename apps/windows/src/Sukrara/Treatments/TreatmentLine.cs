// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Shapes;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;
using Canvas = Microsoft.UI.Xaml.Controls.Canvas;

namespace Sukrara.Desktop;

/// <summary>What the lines of the list ask of the page.</summary>
interface TreatmentLineActions
{
    void Edit(TreatmentsModel.Row row);
    void Delete(TreatmentsModel.Row row);
    void Retry(TreatmentsModel.Row row);
    GlucoseUnit Unit { get; }
    ArrowStyle Arrows { get; }
}

/// <summary>One line of the Treatments page (TreatmentRow.swift): the graph's marker for its kind, what it was and
/// when, a pen for entries read from the pen, the delivery only when it says something, and at the end the glucose then
/// with its trend. <i>Edit</i> and <i>Delete</i> show under the mouse and where the keyboard is; the menu and the
/// Delete key reach them without it. The list gives it another item as it scrolls.</summary>
public sealed partial class TreatmentLine : UserControl
{
    readonly ContentPresenter badge = new() { VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(0, 1, 0, 0) };
    readonly TextBlock title = Kit.Text("KitTitle");
    readonly Viewbox pen = new() { Width = 14, Height = 14, Child = PenGlyph() };
    readonly TextBlock note = Kit.Text("KitDetail");
    readonly TextBlock when = Kit.Text("KitDetail");
    readonly FontIcon elsewhereIcon = Kit.Glyph("\uE72E", 12);
    readonly TextBlock elsewhere = Kit.Text("KitDetail");
    readonly StackPanel elsewhereLine;
    readonly Button opensDoses = new() { Style = Kit.Look("TreatmentQuietButton") };
    readonly FontIcon dosesArrow = Kit.Glyph("\uE70D", 10);
    readonly StackPanel doses = new() { Spacing = 2 };
    readonly StackPanel delivery = new() { Orientation = Orientation.Horizontal, Spacing = 6 };
    readonly StackPanel buttons = new() { Orientation = Orientation.Horizontal, Spacing = 4 };
    readonly Button edit = Small("\uE70F"), delete = Small("\uE74D");
    readonly TextBlock glucose = Kit.Text("KitValue");
    readonly DrawnPicture arrow;
    readonly StackPanel glucoseThen;
    TreatmentLineItem? item;
    TreatmentLineActions? page;
    /// <summary>Its place in the list, which Narrator reads: the line's words as one, and who logged it.</summary>
    ListViewItem? place;
    /// <summary>What <see cref="badge"/> shows, so that it is painted again only for another.</summary>
    string? badged = "";
    ValueList<TreatmentRow.Dose>? listed;
    bool under, inside;

    public TreatmentLine()
    {
        IsTabStop = false;
        arrow = new DrawnPicture(13, (dark, scale) => item?.Row.Glucose is { } r && page is { } p
            ? GlucoseCard.TrendImage(
                r.Trend?.Rate, r.Trend?.Band, p.Arrows, 13, Color.Hex(dark ? 0xFF_FFFFu : 0).A(dark ? 0xC5 : 0x9E), scale)
            : null);
        glucoseThen = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 4,
            MinWidth = 64,
            HorizontalAlignment = HorizontalAlignment.Right,
            Children = { glucose, arrow },
        };
        elsewhereLine = Beside(elsewhereIcon, elsewhere);
        opensDoses.Content = Beside(Kit.Text("KitDetail", L10n.T("Doses")), dosesArrow);
        AutomationProperties.SetName(opensDoses, L10n.T("Doses"));
        opensDoses.Click += (_, _) => { if (item is { } i) i.DosesOpen = !i.DosesOpen; };
        edit.Click += (_, _) => { if (item?.Row.Row is { } row) page?.Edit(row); };
        delete.Click += (_, _) => { if (item?.Row.Row is { } row) page?.Delete(row); };
        edit.Hint(L10n.T("Edit…"));
        delete.Hint(L10n.T("Delete"));
        buttons.Children.Add(edit);
        buttons.Children.Add(delete);
        // the line is read as one (its container's name), and what can be pressed in it by itself
        foreach (var part in new UIElement[] { title, pen, note, when, elsewhere })
            AutomationProperties.SetAccessibilityView(part, AccessibilityView.Raw);
        var words = new StackPanel
        {
            Spacing = 2,
            Children = { Beside(title, pen), note, when, elsewhereLine, opensDoses, doses },
        };
        var row = new Grid { ColumnSpacing = 12, Padding = new Thickness(0, 8, 0, 8), Background = Clear };
        foreach (var (part, width) in new (FrameworkElement, GridLength)[]
        {
            (badge, GridLength.Auto), (words, new GridLength(1, GridUnitType.Star)), (delivery, GridLength.Auto),
            (buttons, GridLength.Auto), (glucoseThen, GridLength.Auto),
        })
        {
            Grid.SetColumn(part, row.ColumnDefinitions.Count);
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = width });
            row.Children.Add(part);
        }
        foreach (var part in new FrameworkElement[] { delivery, buttons, glucoseThen })
            part.VerticalAlignment = VerticalAlignment.Center;
        PointerEntered += (_, _) => Reveal(under: true, inside);
        PointerExited += (_, _) => Reveal(under: false, inside);
        PointerCanceled += (_, _) => Reveal(under: false, inside);
        Content = row;
    }

    /// <summary>Takes the mouse between the words too.</summary>
    static Microsoft.UI.Xaml.Media.SolidColorBrush Clear => new(Microsoft.UI.Colors.Transparent);

    static StackPanel Beside(params FrameworkElement[] parts)
    {
        var line = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 5 };
        foreach (var part in parts)
        {
            part.VerticalAlignment = VerticalAlignment.Center;
            line.Children.Add(part);
        }
        return line;
    }

    static Button Small(string glyph) => new() { Content = Kit.Glyph(glyph, 14), Style = Kit.Look("TreatmentQuietButton") };

    /// <summary>An insulin pen (Android <c>ds_ic_dia_pen</c>: a capsule body with the dose window, the dose button and
    /// the needle, diagonal), on the Material Symbols grid.</summary>
    static Canvas PenGlyph()
    {
        var pen = new Canvas { Width = 960, Height = 960 };
        var body = new Rectangle
        {
            Width = 640.8,
            Height = 160,
            RadiusX = 80,
            RadiusY = 80,
            Style = Kit.Look("TreatmentPenStroke"),
            RenderTransformOrigin = new Windows.Foundation.Point(0.5, 0.5),
            RenderTransform = new Microsoft.UI.Xaml.Media.RotateTransform { Angle = -45 },
        };
        Canvas.SetLeft(body, 510 - 640.8 / 2);
        Canvas.SetTop(body, 370 - 80);
        pen.Children.Add(body);
        foreach (var (x1, y1, x2, y2) in new[] { (560, 300, 470, 390), (720, 160, 800, 80), (290, 590, 170, 710) })
            pen.Children.Add(new Line { X1 = x1, Y1 = y1, X2 = x2, Y2 = y2, Style = Kit.Look("TreatmentPenStroke") });
        return pen;
    }

    internal void Show(TreatmentLineItem? next, TreatmentLineActions? actions, ListViewItem? container)
    {
        if (item != null) item.Changed -= Update;
        (item, page, place) = (next, actions, container);
        if (item != null) item.Changed += Update;
        Reveal(under: false, inside: false);
        Update();
    }

    /// <summary>The keyboard came to its place in the list, or left.</summary>
    internal void Focused(bool yes) => Reveal(under, yes);

    void Reveal(bool under, bool inside)
    {
        (this.under, this.inside) = (under, inside);
        buttons.Show(item?.Row.CanChange == true && (under || inside));
    }

    void Update()
    {
        if (item is not { Row: var row } || page is not { } p || place is not { } container) return;
        AutomationProperties.SetName(container, row.Spoken);
        AutomationProperties.SetHelpText(container, row.LoggedBy ?? "");
        if (badged != row.Badge)
        {
            badged = row.Badge;
            badge.Content = KindBadge.For(row);
        }
        title.Text = row.Title;
        pen.Show(row.Pen != null);
        pen.Hint(row.Pen);
        note.Say(row.Note);
        when.Text = row.When;
        elsewhereLine.Show(row.Elsewhere != null);
        elsewhere.Text = row.Elsewhere ?? "";
        elsewhereIcon.Glyph = row.FromPump ? "\uE72E" : "\uE774"; // a lock, or the globe of a site
        this.Hint(row.LoggedBy);
        ShowDoses(row);
        ShowDelivery(row);
        AutomationProperties.SetName(edit, L10n.F($"Edit {row.Title}"));
        AutomationProperties.SetName(delete, L10n.F($"Delete {row.Title}"));
        Reveal(under, inside);
        glucoseThen.Show(row.Glucose != null);
        if (row.Glucose is not { } then) return;
        glucose.Text = Freshness.ValueText(then.Mgdl, p.Unit);
        AutomationProperties.SetName(glucose, TreatmentRow.GlucoseSpoken(then, p.Unit));
        arrow.Paint();
    }

    void ShowDoses(TreatmentRow row)
    {
        var open = row.Doses.Count > 0 && item!.DosesOpen;
        opensDoses.Show(row.Doses.Count > 0);
        dosesArrow.Glyph = open ? "\uE70E" : "\uE70D";
        AutomationProperties.SetItemStatus(opensDoses, open ? L10n.T("expanded") : L10n.T("collapsed"));
        doses.Show(open);
        if (!open || row.Doses.Equals(listed)) return;
        listed = row.Doses;
        doses.Children.Clear();
        foreach (var dose in row.Doses)
        {
            var text = Kit.Text(dose.Quiet ? "KitDetail" : "TreatmentDose", dose.Text);
            text.MinWidth = 96;
            AutomationProperties.SetName(text, dose.Spoken);
            var time = Kit.Text("KitDetail", dose.Time);
            AutomationProperties.SetAccessibilityView(time, AccessibilityView.Raw);
            doses.Children.Add(Beside(text, time));
        }
    }

    TreatmentsModel.DeliveryShown? delivered;

    void ShowDelivery(TreatmentRow row)
    {
        if (delivered == row.Delivery) return;
        delivered = row.Delivery;
        delivery.Children.Clear();
        delivery.Show(row.Delivery != null);
        if (row.Delivery is not { } state) return;
        var (glyph, look, words) = state switch
        {
            TreatmentsModel.DeliveryShown.Sending => ("\uE898", "KitGlyph", L10n.T("Sending")),
            TreatmentsModel.DeliveryShown.Accepted => ("\uE930", "TreatmentArrivedGlyph", L10n.T("On the phone")),
            _ => ("\uEA39", "TreatmentWrongGlyph", L10n.T("Not sent")),
        };
        var icon = Kit.Glyph(glyph, 14);
        icon.Style = Kit.Look(look);
        var said = Kit.Text("KitValue", words);
        AutomationProperties.SetLiveSetting(said, AutomationLiveSetting.Polite);
        foreach (var part in new FrameworkElement[] { icon, said })
        {
            part.VerticalAlignment = VerticalAlignment.Center;
            delivery.Children.Add(part);
        }
        if (state != TreatmentsModel.DeliveryShown.Failed) return;
        var retry = new Button { Content = L10n.T("Retry") };
        retry.Click += (_, _) => { if (item?.Row.Row is { } it) page?.Retry(it); };
        delivery.Children.Add(retry);
    }
}
