// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

// The rows of Settings › Source: how a source goes, a source or a pump to pick, the map, a password, a moment.

/// <summary>How something goes: its symbol or a ring that turns, its words and what helps. Narrator says it when it
/// changes.</summary>
sealed partial class StatusRowView : RowView
{
    readonly PicturePlace picture = new();
    readonly ProgressRing ring = new() { Width = 20, Height = 20 };
    /// <summary>Its gap is its own: without either the words start at the edge.</summary>
    readonly Grid lead;
    readonly TextBlock title = Kit.Text("KitTitle"), detail = Kit.Text("KitDetail");
    readonly ActRow buttons = new() { VerticalAlignment = VerticalAlignment.Center };

    public StatusRowView()
    {
        AutomationProperties.SetLiveSetting(title, AutomationLiveSetting.Polite);
        var words = new StackPanel { Spacing = 2, VerticalAlignment = VerticalAlignment.Center, Children = { title, detail } };
        lead = new Grid { MinWidth = 20, Margin = new Thickness(0, 0, 16, 0), Children = { picture, ring } };
        buttons.Margin = new Thickness(16, 0, 0, 0);
        Content = new Border { Style = Kit.Look("KitRow"), Child = Kit.Columns(0, (lead, false), (words, true), (buttons, false)) };
    }

    public override void Show(SettingsRow now)
    {
        var row = (StatusRow)now;
        lead.Show(row.Busy || row.Picture != null);
        picture.Show(row.Busy ? null : row.Picture);
        ring.Show(row.Busy);
        ring.IsActive = row.Busy;
        var another = title.Text.Length > 0 && title.Text != row.Title;
        title.Say(row.Title);
        detail.Say(row.Detail);
        buttons.Show(row.Buttons);
        if (another) FrameworkElementAutomationPeer.FromElement(title)?.RaiseAutomationEvent(AutomationEvents.LiveRegionChanged);
    }
}

/// <summary>One thing to pick, pressed anywhere; the one in use has a check and says so.</summary>
sealed partial class PickRowView : RowView
{
    readonly RowWords words = new() { Style = Kit.Look("KitOwnInk") };
    readonly StackPanel inUse;
    readonly Button button = new() { Style = Kit.Look("KitRowButton") };
    readonly Greyable greyable;
    PickRow? row;

    public PickRowView()
    {
        inUse = Kit.Line(Kit.Glyph("\uE73E", 14), Kit.Text("KitTitle", L10n.T("In use")));
        inUse.Spacing = 6;
        inUse.VerticalAlignment = VerticalAlignment.Center;
        button.Content = Kit.Columns(12, (words, true), (inUse, false));
        button.Click += (_, _) => row!.Pick();
        Content = greyable = new Greyable(button);
    }

    public override void Show(SettingsRow now)
    {
        row = (PickRow)now;
        words.Show(row.Title, row.Detail, row.Reason, row.Greyed != null, row.Picture, row.Tag);
        inUse.Show(row.InUse);
        string?[] said = [row.Title, row.InUse ? L10n.T("In use") : null, row.Tag, row.Detail];
        AutomationProperties.SetName(button, string.Join(", ", said.OfType<string>()));
        greyable.Why = row.Greyed;
    }
}

/// <summary>The map of how the glucose and the pump arrive, on the row's own ground.</summary>
sealed partial class MapRowView : RowView
{
    readonly FlowLine map = new() { HorizontalAlignment = HorizontalAlignment.Stretch };

    public MapRowView() => Content = new Border { Style = Kit.Look("KitRow"), Child = map };

    public override void Show(SettingsRow now)
    {
        var row = (MapRow)now;
        map.Picture = row.Map;
        map.Dimmed(row.Dimmed);
    }
}

/// <summary>A password or a key: what is typed goes to its <see cref="SecretText"/>, and back only when that was
/// emptied.</summary>
sealed partial class SecretRowView : RowView
{
    readonly TextInput input;
    readonly RowCard card;
    SecretRow? row;
    int asked;

    public SecretRowView(SecretRow first)
    {
        input = new TextInput(first.Title, secure: true) { Width = 240 };
        input.Edited += () =>
        {
            row!.Typed.Type(input.Text);
            row.Edited();
        };
        input.Submitted += () => row!.Submit?.Invoke();
        asked = first.Asked;
        Content = card = new RowCard(input);
    }

    public override void Show(SettingsRow now)
    {
        row = (SecretRow)now;
        card.Show(row);
        input.Text = row.Typed.Text;
        input.Locked = row.Locked;
        if (asked == row.Asked) return;
        asked = row.Asked;
        // once the page is as it says now
        Kit.Later(this)(input.Focus);
    }
}

/// <summary>A moment by its day and its time, with what it leads to under it.</summary>
sealed partial class MomentRowView : RowView
{
    readonly CalendarDatePicker day = new();
    readonly TimePicker time = new();
    readonly TextBlock note = Kit.Text("KitDetail"), wrong = Kit.Text("KitWrong");
    readonly RowCard card;
    readonly SettingControl<DateTimeOffset> setting;

    public MomentRowView()
    {
        setting = new SettingControl<DateTimeOffset>(t =>
        {
            var here = TimeZoneInfo.ConvertTime(t, TimeZoneInfo.Local);
            (day.Date, time.SelectedTime) = (here, here.TimeOfDay);
        }, Kit.Later(this));
        day.DateChanged += (_, _) => Changed();
        time.SelectedTimeChanged += (_, _) => Changed();
        AutomationProperties.SetName(day, L10n.T("Day"));
        AutomationProperties.SetName(time, L10n.T("Time"));
        foreach (var line in new[] { note, wrong })
        {
            line.HorizontalAlignment = HorizontalAlignment.Right;
            AutomationProperties.SetLiveSetting(line, AutomationLiveSetting.Polite);
        }
        var picked = new WrapRow { Children = { day, time } };
        Content = card = new RowCard(picked);
        card.Under(note, wrong);
    }

    void Changed()
    {
        if (day.Date is not { } d || time.SelectedTime is not { } t) return;
        var at = d.Date.Add(new TimeSpan(t.Hours, t.Minutes, 0));
        // an hour the clock skipped is the one after it
        while (TimeZoneInfo.Local.IsInvalidTime(at)) at = at.AddHours(1);
        setting.Changed(new DateTimeOffset(at));
    }

    public override void Show(SettingsRow now)
    {
        var row = (MomentRow)now;
        card.Show(row);
        time.ClockIdentifier = Clock.Hour24 ? "24HourClock" : "12HourClock";
        if (row.Earliest is { } from) day.MinDate = from.AddDays(-1);
        if (row.Latest is { } to) day.MaxDate = to.AddDays(1);
        setting.Show(row.Moment, row.Set);
        note.Say(row.Wrong ? null : row.Note);
        wrong.Say(row.Wrong ? row.Note : null);
    }
}
