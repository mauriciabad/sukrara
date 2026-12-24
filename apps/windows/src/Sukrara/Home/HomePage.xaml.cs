// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>The window's first page (docs/65-windows-look.md, A5; the Mac has no such window): the overview, large, and
/// with it what the panel says and offers (<see cref="Attention"/>, <i>Add treatment</i>, <i>Mute all alerts</i>), and
/// today's treatments.</summary>
sealed partial class HomePage : Page, IShown
{
    /// <summary>From this width on, what can be done stands beside the overview.</summary>
    const double Wide = 820;

    readonly Desk desk;
    readonly TreatmentList list = new();
    readonly ActButton mute;
    readonly DispatcherQueueTimer clock;
    bool shown;

    internal HomePage(Desk desk)
    {
        this.desk = desk;
        InitializeComponent();
        MutePlace.Content = mute = new ActButton(Mute);
        // the ages and the countdowns go on without new readings
        clock = DispatcherQueue.CreateTimer();
        clock.Interval = TimeSpan.FromSeconds(30);
        clock.Tick += (_, _) => Update();
    }

    public void Shown(string? where)
    {
        if (!shown)
        {
            desk.Model.Changed += Update;
            desk.Treatments.Changed += Update;
        }
        shown = true;
        clock.Start();
        // the graph scrolls through what was stored meanwhile
        desk.Model.LoadHistory();
        Update();
    }

    public void Hidden()
    {
        if (shown)
        {
            desk.Model.Changed -= Update;
            desk.Treatments.Changed -= Update;
        }
        shown = false;
        clock.Stop();
        Attention.CloseCustomIfOpen();
    }

    static DateTimeOffset Now => DateTimeOffset.Now;

    void Update()
    {
        var model = desk.Model;
        Attention.Show(desk);
        // why there is no value is said in its place
        Card.Show(!model.ReasonReplacesCard);
        if (!model.ReasonReplacesCard) Card.Show(model, desk);
        Arrange();
        AddPart.Why = AddTreatmentAvailability.Of(model).Reason is { } reason ? new Greyed(reason) : null;
        mute.Act = Mute;
        // while it is on, its countdown and its ways out are above
        MutePlace.Show(model.Alerts is { Ui.MuteAllUntil: null });
        Safely.Show("today's treatments", ShowToday, Today.Children.Clear);
    }

    Act Mute => new(L10n.T("Mute all alerts"), () => { })
    {
        Menu = MuteAllLengths.Of(Now, desk.Model.Ask, Attention.OpenCustom),
    };

    // MARK: its two shapes

    void Resized(object sender, SizeChangedEventArgs e) => Arrange();

    void Arrange()
    {
        var card = !desk.Model.ReasonReplacesCard;
        var beside = card && Root.ActualWidth >= Wide;
        Grid.SetColumn(Side, beside ? 1 : 0);
        Grid.SetRow(Side, beside ? 0 : 1);
        SideColumn.Width = new GridLength(beside ? 320 : 0);
        CardRow.Height = card ? new GridLength(3, GridUnitType.Star) : new GridLength(0);
        // the overview keeps the panel's size at least; what is under it scrolls
        CardRow.MinHeight = card && !beside ? 220 : 0;
        SideRow.Height = beside ? new GridLength(0) : new GridLength(2, GridUnitType.Star);
        Root.ColumnSpacing = beside ? 24 : 0;
        Root.RowSpacing = card && !beside ? 16 : 0;
    }

    // MARK: today

    void AddPressed(object sender, RoutedEventArgs e) => desk.AddTreatment.OpenAddTreatment();

    void AllPressed(object sender, RoutedEventArgs e) => desk.Go(PageId.Treatments, null);

    /// <summary>Today's treatments, newest first; one of them opens the Treatments page, where it can be
    /// changed.</summary>
    void ShowToday()
    {
        var now = Now;
        list.Show(desk.Treatments, now);
        var today = list.Days.FirstOrDefault(d => d.Day == DateOnly.FromDateTime(now.LocalDateTime));
        NoneToday.Show(today is null);
        Reconcile.Fill(
            Today, today?.Select(i => i.Row).ToList() ?? [], r => r.Id,
            _ => new TodayLine(() => desk.Go(PageId.Treatments, null)),
            (line, row) => line.Show(row));
    }
}

/// <summary>One of today's treatments on Home: its badge, what it was and when, and <i>Not sent</i> while it
/// isn't.</summary>
public sealed partial class TodayLine : UserControl
{
    readonly Button button = new() { Style = Kit.Look("KitRowButton") };
    readonly ContentPresenter badge = new() { VerticalAlignment = VerticalAlignment.Center };
    readonly TextBlock title = Kit.Text("KitTitle"), when = Kit.Text("KitDetail"), notSent = Kit.Text("KitWrong");
    /// <summary>What <see cref="badge"/> shows, so that it is painted again only for another.</summary>
    string? badged;

    public TodayLine(Action open)
    {
        IsTabStop = false;
        var words = new StackPanel { Spacing = 2, Children = { title, when, notSent } };
        Grid.SetColumn(words, 1);
        button.Content = new Grid
        {
            ColumnSpacing = 12,
            ColumnDefinitions =
            {
                new() { Width = GridLength.Auto }, new() { Width = new GridLength(1, GridUnitType.Star) },
            },
            Children = { badge, words },
        };
        button.Click += (_, _) => open();
        HorizontalContentAlignment = HorizontalAlignment.Stretch;
        Content = button;
    }

    internal void Show(TreatmentRow row)
    {
        if (row.Badge != badged || badge.Content is null)
        {
            badged = row.Badge;
            badge.Content = KindBadge.For(row);
        }
        title.Text = row.Title;
        when.Text = row.When;
        notSent.Say(row.Delivery == TreatmentsModel.DeliveryShown.Failed ? L10n.T("Not sent") : null);
        AutomationProperties.SetName(
            button, notSent.Text.Length == 0 ? row.Spoken : $"{row.Spoken}, {notSent.Text}");
        AutomationProperties.SetHelpText(button, L10n.T("Opens Treatments"));
    }
}
