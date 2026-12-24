// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Data;
using Microsoft.UI.Xaml.Input;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;
using VirtualKey = Windows.System.VirtualKey;

namespace Sukrara.Desktop;

/// <summary>The treatments of the last 31 days (TreatmentsWindow.swift's <c>TreatmentsView</c>), by day, newest first.
/// For the entries this PC wrote: Enter or a click edits, the Delete key deletes, both also in the menu and on buttons
/// under the mouse, with <i>Undo</i> (Ctrl+Z) for 10 s.</summary>
sealed partial class TreatmentsPage : Page, IShown, TreatmentLineActions
{
    readonly Desk desk;
    readonly TreatmentsModel model;
    readonly TreatmentList list = new();
    readonly DispatcherQueueTimer clock;
    /// <summary>The minute the times were last written at.</summary>
    long written;
    /// <summary>The last delete or Undo this PC couldn't store, in words, and until when it is said.</summary>
    (string Words, DateTimeOffset Until)? refused;
    bool shown;

    internal TreatmentsPage(Desk desk)
    {
        (this.desk, model) = (desk, desk.Treatments);
        InitializeComponent();
        var days = (CollectionViewSource)Resources["Days"];
        days.Source = list.Days;
        Lines.ItemsSource = days.View;
        clock = DispatcherQueue.CreateTimer();
        clock.Interval = TimeSpan.FromSeconds(1);
        clock.Tick += (_, _) => Tick();
    }

    public GlucoseUnit Unit => model.Unit();
    public ArrowStyle Arrows => model.Arrows();

    public void Shown(string? where)
    {
        if (!shown) model.Changed += Update;
        shown = true;
        clock.Start();
        Update();
    }

    public void Hidden()
    {
        if (shown) model.Changed -= Update;
        shown = false;
        clock.Stop();
        // the offer ends with the bar that makes it
        model.DismissUndo();
    }

    static DateTimeOffset Now => DateTimeOffset.Now;

    /// <summary>What ends by itself: the offer to undo, a check, a line that said what failed; and the times go
    /// on.</summary>
    void Tick()
    {
        if (model.Undo != null && !model.UndoAvailable) model.DismissUndo();
        model.DropAcceptedShown();
        if (refused is { } r && r.Until <= Now)
        {
            refused = null;
            Refused.Say(null);
        }
        if (Now.ToUnixTimeSeconds() / 60 != written) Update();
    }

    void Update()
    {
        var now = Now;
        written = now.ToUnixTimeSeconds() / 60;
        list.Show(model, now);
        var empty = list.Days.Count == 0;
        Empty.Show(empty);
        Lines.Show(!empty);
        WhereTheyGo.Say(model.Note);
        WhyNot.Say(model.CanWrite ? null
            : model.IsFollowing ? L10n.T("They haven't allowed this PC to add treatments")
            : L10n.T("Follow someone to see and add their treatments"));
        AddPart.Why = Greyed.Unless(
            model.CanWrite,
            AddTreatmentAvailability.Of(desk.Model).Reason ?? L10n.T("They haven't allowed this PC to add treatments"));
        UndoBar.Show(model.UndoAvailable);
        if (model is { UndoAvailable: true, Undo: { } undo })
        {
            var entry = TreatmentsView.Title(undo.Shown, model.SetChoice().Sets);
            UndoWords.Text = undo.Kind == TreatmentsModel.UndoKind.Deleted
                ? L10n.F($"Deleted {entry}") : L10n.F($"Changed to {entry}");
        }
    }

    // MARK: the lines

    void LineComes(ListViewBase sender, ContainerContentChangingEventArgs e)
    {
        var (container, item) = ((ListViewItem)e.ItemContainer, e.Item as TreatmentLineItem);
        var line = (TreatmentLine)container.ContentTemplateRoot;
        if (e.InRecycleQueue)
        {
            line.Show(null, null, null);
            return;
        }
        if (e.Phase != 0 || item == null) return;
        line.Show(item, this, container);
        // once for each container: the list uses it again for other lines
        if (container.Tag != null) return;
        container.Tag = line;
        container.HorizontalContentAlignment = HorizontalAlignment.Stretch;
        container.GotFocus += (_, _) => line.Focused(true);
        container.LostFocus += (_, _) => line.Focused(false);
        container.ContextRequested += ShowMenu;
    }

    static TreatmentRow? RowOf(object? container, ListView lines) =>
        container is ListViewItem line && lines.ItemFromContainer(line) is TreatmentLineItem item ? item.Row : null;

    void ShowMenu(UIElement sender, ContextRequestedEventArgs e)
    {
        if (RowOf(sender, Lines) is not { } row) return;
        ValueList<Act?> acts = row is { CanChange: true, Row: { } entry }
            ? [new Act(L10n.T("Edit…"), () => Edit(entry)), new Act(L10n.T("Delete"), () => Delete(entry))]
            // the pump's record: the menu says why there is no Edit or Delete
            : row.FromPump ? [new Act(L10n.T("From your pump: Sukrara can't change or delete it"), () => { })
            {
                Greyed = new Greyed(L10n.T("From your pump · read-only")),
            }]
            : [];
        if (acts.Count == 0) return;
        e.Handled = true;
        var menu = new MenuFlyout();
        ActButton.Fill(menu.Items, acts);
        if (e.TryGetPosition(sender, out var at)) menu.ShowAt(sender, at);
        else menu.ShowAt((FrameworkElement)sender);
    }

    void LinePressed(object sender, ItemClickEventArgs e)
    {
        if (e.ClickedItem is TreatmentLineItem { Row: { CanChange: true, Row: { } row } }) Edit(row);
    }

    void KeyPressed(object sender, KeyRoutedEventArgs e)
    {
        if (e.Key != VirtualKey.Delete || e.KeyStatus.WasKeyDown) return;
        if (RowOf(FocusManager.GetFocusedElement(XamlRoot), Lines) is not { CanChange: true, Row: { } row }) return;
        e.Handled = true;
        Delete(row);
    }

    // MARK: what can be done

    void AddPressed(object sender, RoutedEventArgs e) => desk.AddTreatment.OpenAddTreatment();

    public void Edit(TreatmentsModel.Row row) =>
        MainActor.Start(() => EditTreatmentDialog.Show(row.Treatment, model.SetChoice(), this, async edited =>
            await model.Edit(row, edited.Amount, edited.Note, edited.At, edited.Set)));

    public void Delete(TreatmentsModel.Row row) =>
        Change(() => model.Delete(row), L10n.T("Treatment not deleted. Try again."));

    public void Retry(TreatmentsModel.Row row) => MainActor.Start(() => model.Retry(row));

    void UndoClicked(object sender, RoutedEventArgs e) => TakeBack();

    void UndoPressed(KeyboardAccelerator sender, KeyboardAcceleratorInvokedEventArgs e)
    {
        if (!model.UndoAvailable) return;
        e.Handled = true;
        TakeBack();
    }

    void TakeBack() => Change(model.UndoLast, L10n.T("Not undone. Try again."));

    /// <summary>A delete or an Undo from the list; when this PC couldn't store it, the line under the list says
    /// so.</summary>
    void Change(Func<Task<bool>> write, string problem) => MainActor.Start(async () =>
    {
        refused = null;
        Refused.Say(null);
        if (await write()) return;
        refused = (problem, Now.AddSeconds(TreatmentsModel.UndoSeconds));
        Refused.Say(problem);
    });
}

/// <summary>A day's name over its lines.</summary>
public sealed partial class TreatmentDayHeading : UserControl
{
    readonly TextBlock title = Kit.Text("KitStrong");
    TreatmentDay? day;

    public TreatmentDayHeading()
    {
        IsTabStop = false;
        Content = title;
        AutomationProperties.SetHeadingLevel(title, AutomationHeadingLevel.Level2);
        DataContextChanged += (_, e) => { if (IsLoaded) ShowGroup(e.NewValue); };
        Loaded += (_, _) => ShowGroup(DataContext);
        // put somewhere else: that place's Loaded may come before this one's end
        Unloaded += (_, _) => { if (!IsLoaded) Show(null); };
    }

    void ShowGroup(object? context) =>
        Show((context as ICollectionViewGroup)?.Group as TreatmentDay ?? context as TreatmentDay);

    void Show(TreatmentDay? next)
    {
        if (day != null) day.TitleChanged -= Write;
        day = next;
        if (day != null) day.TitleChanged += Write;
        Write();
    }

    void Write() => title.Text = day?.Title ?? title.Text;
}
