// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Input;
using Sukrara.App;
using Sukrara.Core;
using DayChoice = Sukrara.Core.TreatmentForm.DayChoice;
using When = Sukrara.Core.TreatmentForm.When;

namespace Sukrara.Desktop;

/// <summary>When the entries happened, at the end of the title line (WhenPicker.swift): a click unfolds the time under
/// the line (<see cref="WhenPicker"/>), another folds it; its arrow says which. Folded on a time later than now it has
/// the error's symbol: the words stay in the text's colour.</summary>
public sealed partial class WhenButton : UserControl
{
    readonly Button button = new() { CornerRadius = new CornerRadius(16) };
    readonly FontIcon clock = Kit.Glyph("\uE823", 14);
    readonly FontIcon wrong = Kit.Glyph("\uEA39", 14);
    readonly TextBlock words = Kit.Text("KitTitle");
    readonly FontIcon arrow = Kit.Glyph("\uE70D", 10);

    public WhenButton()
    {
        IsTabStop = false;
        wrong.Style = Kit.Look("TreatmentWrongGlyph");
        button.Content = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            Children = { clock, wrong, words, arrow },
        };
        button.Click += (_, _) => Pressed?.Invoke();
        Content = button;
    }

    public event Action? Pressed;

    /// <summary>Puts the keyboard's focus on it.</summary>
    public void Focus() => button.Focus(FocusState.Programmatic);

    internal void Show(When when, DateTimeOffset now, bool open)
    {
        var label = App.WhenButton.Label(when, now);
        var later = !open && when.Later(now.ToUnixTimeSeconds());
        words.Text = label;
        clock.Show(!later);
        wrong.Show(later);
        arrow.Glyph = open ? "\uE70E" : "\uE70D";
        var why = later ? L10n.T("Can't be in the future") : L10n.T("When it happened");
        button.Hint(why);
        AutomationProperties.SetName(button, L10n.F($"When: {label}"));
        AutomationProperties.SetItemStatus(button, open ? L10n.T("expanded") : L10n.T("collapsed"));
        AutomationProperties.SetHelpText(button, later ? why : "");
    }
}

/// <summary>A few short choices side by side, at most one of them on: one stop of the Tab key, the arrows go from one
/// to the next, and only a press chooses.</summary>
public sealed partial class ChoiceRow : UserControl
{
    readonly List<ToggleButton> buttons = [];

    /// <param name="choices">What each says, and what Narrator says instead (null = the same).</param>
    /// <param name="pick">What pressing the one at that place does.</param>
    internal ChoiceRow(IEnumerable<(string Text, string? Spoken)> choices, Action<int> pick)
    {
        IsTabStop = false;
        var row = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 4,
            TabFocusNavigation = KeyboardNavigationMode.Once,
            XYFocusKeyboardNavigation = XYFocusKeyboardNavigationMode.Enabled,
        };
        foreach (var (text, spoken) in choices)
        {
            var at = buttons.Count;
            var button = new ToggleButton { Content = text };
            AutomationProperties.SetName(button, spoken ?? text);
            button.Click += (_, _) =>
            {
                // a press on the one that is on leaves it on
                Chosen = Chosen;
                pick(at);
            };
            buttons.Add(button);
            row.Children.Add(button);
        }
        Content = row;
    }

    /// <summary>The place of the one that is on; null = none.</summary>
    public int? Chosen
    {
        get;
        set
        {
            field = value;
            for (var i = 0; i < buttons.Count; i++) buttons[i].IsChecked = i == value;
        }
    }
}

/// <summary>The time unfolded in the window (#315; WhenPicker.swift): <i>Now · Today · Yesterday · Other day</i>, and
/// under it the minutes ago (<i>Now</i>), or the time of that day, with the day's own field for <i>Other day</i>.
/// Windows' own controls: what they show is what is saved. A time later than now says so beside its field.</summary>
public sealed partial class WhenPicker : UserControl
{
    static readonly DayChoice[] days = [DayChoice.Now, DayChoice.Today, DayChoice.Yesterday, DayChoice.Other];

    readonly ChoiceRow dayRow;
    readonly ChoiceRow minuteRow;
    readonly StackPanel ago;
    readonly CalendarDatePicker day = new() { MinWidth = 136 };
    readonly TimePicker time = new() { MinuteIncrement = 1 };
    readonly StackPanel later;
    When when = new();
    DateTimeOffset now;
    /// <summary><i>Other day</i> stays chosen while its field passes over today or yesterday.</summary>
    bool other;
    /// <summary>The fields are being set to what is picked already: nobody picked it now.</summary>
    bool showing;

    public WhenPicker()
    {
        IsTabStop = false;
        dayRow = new ChoiceRow(
        [
            (L10n.T("Now"), null), (L10n.T("Today"), null), (L10n.T("Yesterday"), null), (L10n.T("Other day"), null),
        ], i => PickDay(days[i]));
        minuteRow = new ChoiceRow(TreatmentForm.AgoMinutes.Select(m =>
        {
            var minutes = Durations.Spoken(m);
            return ($"{m}", (string?)L10n.F($"{minutes} ago"));
        }), i => Pick(when with { Pick = new When.Picked.Ago(TreatmentForm.AgoMinutes[i]) }, done: true));
        AutomationProperties.SetName(day, L10n.T("Day"));
        AutomationProperties.SetName(time, L10n.T("Time"));
        day.DateChanged += (_, e) => PickDate(e.NewDate);
        time.SelectedTimeChanged += (_, e) => PickTime(e.NewTime);
        ago = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        var (before, after) = App.WhenPicker.AgoWords();
        foreach (var part in new FrameworkElement[] { Word(before), minuteRow, Word(after) }) ago.Children.Add(part);
        var wrong = Kit.Glyph("\uEA39", 14);
        wrong.Style = Kit.Look("TreatmentWrongGlyph");
        var words = Kit.Text("KitDetail", L10n.T("Can't be in the future"));
        AutomationProperties.SetLiveSetting(words, AutomationLiveSetting.Assertive);
        later = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            MinHeight = 32,
            Children = { wrong, words },
        };
        foreach (var part in later.Children.Cast<FrameworkElement>()) part.VerticalAlignment = VerticalAlignment.Center;
        Content = new StackPanel
        {
            Spacing = 8,
            Children = { dayRow, new WrapRow { MinHeight = 32, Children = { ago, day, time, later } } },
        };
    }

    /// <summary>Another time was picked.</summary>
    internal event Action<When>? Picked;
    /// <summary>A choice with nothing more to set was picked (<i>Now</i>, <i>min ago</i>): the window folds
    /// it.</summary>
    internal event Action? Done;

    static TextBlock Word(string text)
    {
        var word = Kit.Text("KitValue");
        word.VerticalAlignment = VerticalAlignment.Center;
        word.Say(text);
        // the buttons say it whole
        AutomationProperties.SetAccessibilityView(word, AccessibilityView.Raw);
        return word;
    }

    /// <summary>It unfolds: on the entry's own time, the keyboard's focus in the field that says it.</summary>
    internal void Open()
    {
        other = when.Choice(now.ToUnixTimeSeconds()) == DayChoice.Other;
        Show(when, now);
        if (when.Pick is When.Picked.At) time.Focus(FocusState.Programmatic);
    }

    internal void Show(When picked, DateTimeOffset at)
    {
        (when, now) = (picked, at);
        var nowS = now.ToUnixTimeSeconds();
        var choice = other ? DayChoice.Other : when.Choice(nowS);
        dayRow.Chosen = choice is { } c ? Array.IndexOf(days, c) : null;
        minuteRow.Chosen = when.Pick is When.Picked.Ago a && TreatmentForm.AgoMinutes.ToList().IndexOf(a.Minutes) is >= 0 and var i
            ? i : null;
        ago.Show(choice is DayChoice.Now or null);
        day.Show(choice == DayChoice.Other);
        time.Show(choice is not (DayChoice.Now or null));
        later.Show(when.Later(nowS));
        if (when.Pick is not When.Picked.At { Day: var shown, Minute: var minute }) return;
        showing = true;
        time.ClockIdentifier = Clock.Hour24 ? "24HourClock" : "12HourClock";
        time.SelectedTime = TimeSpan.FromMinutes(minute);
        // any day up to today, and the one it is
        var (today, noon) = (TreatmentForm.Day.Of(nowS).Noon(), shown.Noon());
        day.MaxDate = noon > today ? noon : today;
        day.Date = noon;
        showing = false;
    }

    void PickDay(DayChoice choice)
    {
        other = choice == DayChoice.Other;
        Pick(App.WhenPicker.Picked(choice, when, now.ToUnixTimeSeconds()), done: choice == DayChoice.Now);
    }

    void PickDate(DateTimeOffset? date)
    {
        if (showing) return;
        if (date is { } d) Pick(when.Moved(new TreatmentForm.Day(d.Year, d.Month, d.Day), now.ToUnixTimeSeconds()));
        else Show(when, now); // a press on the chosen day empties the field: there is always a day
    }

    void PickTime(TimeSpan? of)
    {
        if (showing || of is not { } t || when.Pick is not When.Picked.At at) return;
        Pick(when with { Pick = at with { Minute = (int)t.TotalMinutes } });
    }

    void Pick(When picked, bool done = false)
    {
        when = picked;
        Picked?.Invoke(picked);
        if (done) Done?.Invoke();
        else Show(when, now);
    }
}
