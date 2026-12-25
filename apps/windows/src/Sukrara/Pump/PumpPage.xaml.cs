// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.Desktop;

/// <summary>The Pump page (S3, docs/50 "Badges and parts"; PumpPage.swift), opened from the overview's badges or its
/// active-insulin shape, and from the window's navigation. Where the data comes from and what the active insulin
/// counts, <i>Changed now</i> for the set (with <i>30 min ago</i>, <i>1 h ago</i>, <i>Pick a time…</i>; then
/// <i>Undo</i> and, with two or more sets, <i>Change</i>), each part with its time, and the ways to the pump's and the
/// set's settings.</summary>
sealed partial class PumpPage : Page, IShown
{
    readonly Desk desk;
    readonly PumpPageModel page;
    readonly DispatcherQueueTimer clock;
    bool shown;

    internal PumpPage(Desk desk)
    {
        this.desk = desk;
        page = new PumpPageModel(desk.Treatments, desk.Model);
        InitializeComponent();
        clock = DispatcherQueue.CreateTimer();
        clock.Interval = TimeSpan.FromSeconds(1);
        clock.Tick += (_, _) => Tick();
        ActualThemeChanged += (_, _) => Update();
    }

    public void Shown(string? where)
    {
        if (!shown)
        {
            page.Changed += Update;
            desk.Model.Changed += Update;
            desk.Treatments.Changed += LogChanged;
        }
        shown = true;
        clock.Start();
        Update();
    }

    public void Hidden()
    {
        if (shown)
        {
            page.Changed -= Update;
            desk.Model.Changed -= Update;
            desk.Treatments.Changed -= LogChanged;
        }
        shown = false;
        clock.Stop();
        // the offer ends with the line that makes it
        page.Dismiss();
        Refused.Say(null);
    }

    static DateTimeOffset Now => DateTimeOffset.Now;
    static long NowS => Now.ToUnixTimeSeconds();

    /// <summary>The offer to undo ends by itself; the ages go on with the model's own changes.</summary>
    void Tick()
    {
        if (page.Logged != null && !page.UndoAvailable) page.Dismiss();
    }

    void LogChanged()
    {
        if (page.Confirmed()) Refused.Say(null);
        Update();
    }

    void Update() => Safely.Show("the pump page", () =>
    {
        ShowStatus();
        ShowSet();
        ShowParts();
    }, () =>
    {
        Status.Children.Clear();
        Status.Children.Add(Kit.Text("KitWrong", L10n.T("Your pump can't be shown here now")));
        Worn.Content = null;
        PartsGroup.Show(false);
    });

    // MARK: the pump

    void ShowStatus()
    {
        var model = desk.Model;
        Status.Children.Clear();
        var line = PumpPageText.Line(model.Pump, Now);
        Status.Children.Add(Row(line ?? L10n.T("No pump linked"), null, null, line == null ? "\uE8CD" : "\uE704"));
        // as the overview has it: struck when old (the line above says how old), gone when lost
        if (GlucoseCard.PumpGlance(model.CardData.Pump, NowS) is not { Beside: { } insulin } glance) return;
        var amount = Kit.Text("KitTitle", insulin);
        if (glance.Struck) amount.TextDecorations = Windows.UI.Text.TextDecorations.Strikethrough;
        Status.Children.Add(Row(L10n.T("Active insulin"), null, amount, null, glance.Spoken));
    }

    // MARK: the infusion set

    void ShowSet()
    {
        var model = desk.Model;
        var (now, parameters) = (NowS, model.PumpParams);
        if (model.WornSet(now) is { LifeDays: { } life } worn)
        {
            var left = PumpDays.Left(worn.Start, life, now, parameters.DayStartMin, parameters.Zone);
            // as the overview's badge colours it: due today the warning, late the error
            var state = Levelled(
                PumpPageText.SetState(left, life),
                left < 0 ? CareLevel.Error : left == 0 ? CareLevel.Warning : CareLevel.Ok);
            Worn.Content = Row(
                SetTypeLook.Name(worn.Type, parameters.Sets.Sets), PumpPageText.Changed(worn.Start, Now), state);
        }
        else Worn.Content = Kit.Text("KitValue", L10n.T("No set change logged yet"));
        var logged = page.UndoAvailable ? page.Logged : null;
        var canWrite = desk.Treatments.CanWrite;
        Logged.Show(logged != null);
        // the button just pressed goes, and WinUI would give the keyboard to the next one: a second Enter would press that
        if (logged != null && XamlRoot is { } root && Holds(LogChange, FocusManager.GetFocusedElement(root)))
            Scroll.Focus(FocusState.Programmatic);
        LogChange.Show(logged == null && canWrite);
        WhyNot.Say(logged == null && !canWrite ? AddTreatmentAvailability.Of(model).Reason : null);
        if (logged is not { Treatment: var change }) return;
        var mine = model.SetChoice.Sets;
        LoggedWords.Text = PumpPageText.Logged(change, mine);
        var undo = new Act(L10n.T("Undo"), TakeBack) { Hint = "Ctrl+Z" };
        LoggedActs.Show(mine.Count < 2 ? [undo] :
        [
            new Act(L10n.T("Change"), () => { })
            {
                Menu = [.. mine.Select(set => new Act(
                    SetTypeLook.Name(set.Id, mine),
                    () => Write(async () => TreatmentsView.Problem(
                        await page.ChangeType(set.Id), L10n.T("The set wasn't changed. Try again.")))))],
            },
            undo,
        ]);
    }

    /// <summary>Whether <paramref name="element"/> is somewhere in <paramref name="panel"/>.</summary>
    static bool Holds(UIElement panel, object? element)
    {
        for (var at = element as DependencyObject; at != null; at = VisualTreeHelper.GetParent(at))
            if (ReferenceEquals(at, panel)) return true;
        return false;
    }

    void Log(long at) => Write(async () =>
        TreatmentsView.Problem(await page.LogChange(at), L10n.T("The set change wasn't logged. Try again.")));

    void TakeBack() => Write(async () => await page.Undo() ? null : L10n.T("Not undone. Try again."));

    /// <summary>Writes in the log; when it isn't known to be there, the line under the buttons says so.</summary>
    /// <param name="write">Returns what to say; null = it is in the log.</param>
    void Write(Func<Task<string?>> write) => MainActor.Start(async () =>
    {
        Refused.Say(null);
        Refused.Say(await write());
    });

    void ChangedNowPressed(object sender, RoutedEventArgs e) => Log(NowS);
    void HalfAnHourPressed(object sender, RoutedEventArgs e) => Log(NowS - 30 * 60);
    void AnHourPressed(object sender, RoutedEventArgs e) => Log(NowS - 60 * 60);

    void UndoPressed(KeyboardAccelerator sender, KeyboardAcceleratorInvokedEventArgs e)
    {
        if (!page.UndoAvailable) return;
        e.Handled = true;
        TakeBack();
    }

    /// <summary><i>Pick a time…</i>: when the set went in, with the treatment window's time, from today at the present
    /// time. </summary>
    void PickATimePressed(object sender, RoutedEventArgs e)
    {
        var when = new TreatmentForm.When().Moved(TreatmentForm.Day.Of(NowS), NowS);
        var flyout = new Flyout();
        var picker = new WhenPicker();
        void Confirm()
        {
            if (when.Resolve(NowS) is not { } at) return;
            flyout.Hide();
            Log(at);
        }
        var buttons = new DialogButtons(L10n.T("OK"), Confirm, flyout.Hide);
        void Check() => buttons.Greyed = Greyed.Unless(when.Resolve(NowS) != null, L10n.T("Can't be in the future"));
        picker.Picked += picked =>
        {
            when = picked;
            Check();
        };
        picker.Show(when, Now);
        Check();
        flyout.Content = new StackPanel
        {
            Width = 360,
            Spacing = 12,
            Children = { Kit.Text("KitStrong", L10n.T("When?")), picker, buttons },
        };
        flyout.Opened += (_, _) => picker.Open();
        flyout.ShowAt(PickATime);
    }

    // MARK: the other parts

    void ShowParts()
    {
        var model = desk.Model;
        // each part as the overview's badge says it: the same text, level and words
        var list = PumpPartLine.Of(model.CardData.Pump?.Parts ?? []).Where(p => p.Kind != PartKind.Site).ToList();
        PartsGroup.Show(list.Count > 0);
        Parts.Children.Clear();
        foreach (var part in list)
        {
            var name = part.Kind switch
            {
                PartKind.Insulin => L10n.T("Insulin"),
                PartKind.Battery => L10n.T("Pump battery"),
                PartKind.Controller => L10n.T("Phone battery"),
                _ => L10n.T("Infusion set"),
            };
            var changed = part.Kind == PartKind.Controller ? null
                : model.Pump.Parts.Where(p => p.Kind == part.Kind).MaxBy(p => p.Start)?.Start;
            Parts.Children.Add(Row(
                name, changed is { } at ? PumpPageText.Changed(at, Now) : null, Levelled(part.Text, part.Level), null,
                part.Spoken));
        }
    }

    // MARK: a row

    /// <summary>A line of the page: what it is, a second line under it, and its value at the end.</summary>
    /// <param name="says">What Narrator reads for the value; null = as it is written.</param>
    static SpokenRow Row(string name, string? detail, TextBlock? value, string? glyph = null, string? says = null)
    {
        var words = new StackPanel { Spacing = 2, VerticalAlignment = VerticalAlignment.Center };
        words.Children.Add(Kit.Text("KitTitle", name));
        if (detail != null) words.Children.Add(Kit.Text("KitDetail", detail));
        var line = new Grid
        {
            ColumnSpacing = 12,
            ColumnDefinitions =
            {
                new() { Width = GridLength.Auto }, new() { Width = new GridLength(1, GridUnitType.Star) },
                new() { Width = GridLength.Auto },
            },
        };
        if (glyph != null) line.Children.Add(Kit.Glyph(glyph));
        Grid.SetColumn(words, 1);
        line.Children.Add(words);
        if (value != null)
        {
            value.VerticalAlignment = VerticalAlignment.Center;
            Grid.SetColumn(value, 2);
            line.Children.Add(value);
        }
        return new SpokenRow(
            new Border { Style = Kit.Look("KitRow"), Child = line },
            string.Join(", ", new[] { name, says ?? value?.Text, detail }.Where(s => !string.IsNullOrEmpty(s))));
    }

    /// <summary>A text in the colour its level has on the overview's badge; all well: the secondary text's.</summary>
    TextBlock Levelled(string text, CareLevel level)
    {
        var words = Kit.Text("KitValue", text);
        if (PumpPartLine.Color(level, ActualTheme == ElementTheme.Dark) is { } colour)
            words.Foreground = colour.Brush();
        return words;
    }

    void SetSettingsPressed(object sender, RoutedEventArgs e) =>
        desk.Go(PageId.Settings, SettingsPane.InfusionSet.RawValue);
    void PumpSettingsPressed(object sender, RoutedEventArgs e) => desk.Go(PageId.Settings, SettingsPane.Pump.RawValue);
}
