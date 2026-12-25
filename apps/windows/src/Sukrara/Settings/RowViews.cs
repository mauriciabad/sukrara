// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.Desktop;

// One control per kind of row (Sukrara.App/Windows/Settings/SettingPages.cs). Each is given its row again whenever
// something changes and changes in place; what the person does goes to the row it was last given. The rows with a list or a
// table of their own are in RowViews.Lists.cs.

/// <summary>The control of a settings row.</summary>
abstract partial class RowView : UserControl
{
    protected RowView() => IsTabStop = false;

    /// <summary>A new control for <paramref name="row"/>, still to be given it.</summary>
    public static RowView Of(SettingsRow row) => row switch
    {
        PageRow => new PageRowView(),
        SwitchRow { Open: not null } => new SwitchDoorView(),
        SwitchRow => new SwitchRowView(),
        CheckRow => new CheckRowView(),
        TextRow => new TextRowView(),
        WornRow => new WornRowView(),
        FieldRow f => new FieldRowView(f),
        NumberRow n => new NumberRowView(n),
        PickerRow => new PickerRowView(),
        OptionsRow => new OptionsRowView(),
        TimeRow => new TimeRowView(),
        NoticeRow n => new NoticeRowView(n),
        PreviewRow => new PreviewRowView(),
        PictureRow => new PictureRowView(),
        MarksRow => new MarksRowView(),
        StatusRow => new StatusRowView(),
        PickRow => new PickRowView(),
        MapRow => new MapRowView(),
        SecretRow s => new SecretRowView(s),
        MomentRow => new MomentRowView(),
        OrderRow => new OrderRowView(),
        PersonRow => new PersonRowView(),
        LinkRow l => new LinkRowView(l),
        WaitRow w => new WaitRowView(w),
        ScannerRow s => new ScannerRowView(s),
        CardsRow => new CardsRowView(),
        _ => throw new InvalidOperationException($"{row.GetType().Name} has no control"),
    };

    public abstract void Show(SettingsRow row);

    /// <summary>Puts the cursor in the row's number if it isn't right; false = nothing is wrong in it.</summary>
    public virtual bool FocusWrong() => false;
}

/// <summary>Where a row has its picture: Windows' icons and the shared drawings as they are, everything else by the
/// renderer.</summary>
sealed partial class PicturePlace : UserControl
{
    RowPicture.Drawing? drawing;

    public PicturePlace()
    {
        IsTabStop = false;
        VerticalAlignment = VerticalAlignment.Center;
    }

    public void Show(RowPicture? shown)
    {
        this.Show(shown != null);
        switch (shown)
        {
            case null: break;
            case RowPicture.Glyph glyph when Content is FontIcon icon: icon.Glyph = glyph.Symbol; break;
            case RowPicture.Glyph glyph: Content = Kit.Glyph(glyph.Symbol, glyph.Size.Width); break;
            case RowPicture.Drawing now when Content is Image && now == drawing: break;
            case RowPicture.Drawing now:
                drawing = now;
                Content = PictureSource.Image(now.Of, now.Side);
                break;
            default:
                if (Content is not PictureView) Content = new PictureView();
                ((PictureView)Content).Show(shown);
                break;
        }
    }
}

/// <summary>A row's words, with a picture before them: its title with a mark, what it is, and why it can't be used, which is
/// never dimmed.</summary>
sealed partial class RowWords : UserControl
{
    readonly PicturePlace picture = new() { Margin = new Thickness(0, 0, 16, 0) };
    readonly TextBlock title = Kit.Text("KitTitle"), detail = Kit.Text("KitDetail"), reason = Kit.Text("KitDetail");
    readonly TextBlock markWord = Kit.Text("KitDetail");
    readonly Border mark;
    readonly StackPanel said;

    public RowWords()
    {
        IsTabStop = false;
        VerticalAlignment = VerticalAlignment.Center;
        mark = new Border { Style = Kit.Look("KitMark"), Child = markWord };
        // a mark that has no room beside the title goes under it
        said = new StackPanel { Spacing = 2, Children = { new WrapRow { Children = { title, mark } }, detail } };
        var words = new StackPanel { Spacing = 2, VerticalAlignment = VerticalAlignment.Center, Children = { said, reason } };
        // the gap is the picture's own: without one the words start at the edge
        Content = Kit.Columns(0, (picture, false), (words, true));
    }

    public void Show(SettingsRow row) => Show(row.Title, row.Detail, row.Reason, row.Greyed != null, row.Picture);

    /// <summary>What it names doesn't show.</summary>
    public void Unused() => picture.Dimmed(true);

    /// <summary>What it is says what stopped: in red.</summary>
    public void Broken(bool yes) => detail.Style = Kit.Look(yes ? "KitWrong" : "KitDetail");

    public void Show(
        string words, string? what, string? why, bool dimmed, RowPicture? shown = null, string? marked = null)
    {
        title.Say(words);
        detail.Say(what);
        reason.Say(why);
        markWord.Say(marked);
        mark.Show(marked != null);
        picture.Show(shown);
        said.Dimmed(dimmed);
        picture.Dimmed(dimmed);
    }
}

/// <summary>A row's card: its words, its control at the right, and what goes under both.</summary>
sealed partial class RowCard : UserControl
{
    readonly Greyable greyable;
    readonly StackPanel all;

    /// <param name="control">What the row is used with, at the right.</param>
    public RowCard(FrameworkElement control)
    {
        IsTabStop = false;
        control.VerticalAlignment = VerticalAlignment.Center;
        all = new StackPanel
        {
            Spacing = 8,
            VerticalAlignment = VerticalAlignment.Center,
            Children = { new SideOrUnder(16, Words, control) },
        };
        greyable = new Greyable(all);
        Content = new Border { Style = Kit.Look("KitRow"), Child = greyable };
    }

    public RowWords Words { get; } = new();

    /// <summary>Adds something under the words and the control, across the row.</summary>
    public void Under(params ReadOnlySpan<FrameworkElement> elements)
    {
        foreach (var e in elements) all.Children.Add(e);
    }

    public void Show(SettingsRow row)
    {
        Words.Show(row);
        greyable.Why = row.Greyed;
    }
}

/// <summary>A row that opens a page: pressed anywhere.</summary>
sealed partial class PageRowView : RowView
{
    readonly RowWords words = new();
    readonly TextBlock value = Kit.Text("KitValue");
    readonly Button button = new() { Style = Kit.Look("KitRowButton") };
    PageRow? row;

    public PageRowView()
    {
        value.VerticalAlignment = VerticalAlignment.Center;
        button.Content = Kit.Columns(12, (new SideOrUnder(12, words, value), true), (Kit.Glyph("\uE76C", 12), false));
        button.Click += (_, _) => row!.Open();
        Content = button;
    }

    public override void Show(SettingsRow now)
    {
        row = (PageRow)now;
        words.Show(row);
        words.Broken(row.Broken);
        if (row.Unused) words.Unused();
        value.Say(row.Value);
        value.Dimmed(row.Greyed != null);
        string?[] said = [row.Title, row.Spoken ?? row.Value, row.Detail];
        AutomationProperties.SetName(button, string.Join(", ", said.OfType<string>()));
        AutomationProperties.SetHelpText(button, row.Greyed?.Reason ?? "");
        button.Hint(row.Greyed?.Reason);
    }
}

/// <summary>A switch, with its state in words beside it as Windows' Settings has them; or, when this PC doesn't decide it, the
/// words alone.</summary>
sealed partial class Toggle : UserControl
{
    readonly TextBlock word = Kit.Text("KitTitle");
    readonly ToggleSwitch flip = new() { MinWidth = 0, OnContent = null, OffContent = null };
    readonly SettingControl<bool> setting;

    public Toggle()
    {
        IsTabStop = false;
        word.VerticalAlignment = VerticalAlignment.Center;
        setting = new SettingControl<bool>(on => flip.IsOn = on, Kit.Later(this));
        flip.Toggled += (_, _) => setting.Changed(flip.IsOn);
        Content = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12, Children = { word, flip } };
    }

    public void Show(SwitchRow now)
    {
        setting.Show(now.IsOn, now.Set);
        flip.Show(now.From is null);
        word.Text = NumberSettingRow.ReadOnly(NumberSettingRow.OnOff(now.IsOn), now.From);
        word.Dimmed(now.Greyed != null);
        AutomationProperties.SetName(flip, now.Title);
        AutomationProperties.SetHelpText(flip, now.Detail ?? "");
        // beside a switch, which says it itself, the word is only for the eyes
        AutomationProperties.SetAccessibilityView(
            word, now.From is null ? AccessibilityView.Raw : AccessibilityView.Content);
    }
}

sealed partial class SwitchRowView : RowView
{
    readonly Toggle toggle = new();
    readonly RowCard card;

    public SwitchRowView() => Content = card = new RowCard(toggle);

    public override void Show(SettingsRow now)
    {
        card.Show(now);
        toggle.Show((SwitchRow)now);
    }
}

/// <summary>A switch whose words open the page with its options.</summary>
sealed partial class SwitchDoorView : RowView
{
    readonly RowWords words = new();
    readonly Toggle toggle = new();
    readonly Greyable greyable;
    readonly Button door = new() { Style = Kit.Look("KitDoor") };
    SwitchRow? row;

    public SwitchDoorView()
    {
        door.Content = words;
        greyable = new Greyable(toggle) { VerticalAlignment = VerticalAlignment.Center };
        // the same door for the mouse, where a chevron says that there is one: not one more stop of the Tab key
        var chevron = new Button
        {
            Style = Kit.Look("SubtleButtonStyle"),
            Content = Kit.Glyph("\uE76C", 12),
            IsTabStop = false,
            VerticalAlignment = VerticalAlignment.Center,
            Margin = new Thickness(4, 0, 8, 0),
        };
        AutomationProperties.SetAccessibilityView(chevron, AccessibilityView.Raw);
        door.Click += (_, _) => row!.Open!();
        chevron.Click += (_, _) => row!.Open!();
        Content = new Border
        {
            Style = Kit.Look("KitRow"),
            Padding = new Thickness(0),
            Child = Kit.Columns(0, (door, true), (greyable, false), (chevron, false)),
        };
    }

    public override void Show(SettingsRow now)
    {
        row = (SwitchRow)now;
        words.Show(row);
        toggle.Show(row);
        greyable.Why = row.Greyed;
        AutomationProperties.SetName(door, L10n.F($"{row.Title} details"));
        AutomationProperties.SetHelpText(door, row.Detail ?? "");
    }
}

sealed partial class CheckRowView : RowView
{
    readonly RowWords words = new();
    readonly CheckBox box = new() { HorizontalAlignment = HorizontalAlignment.Stretch };
    readonly Greyable greyable;
    readonly SettingControl<bool> setting;

    public CheckRowView()
    {
        box.Content = words;
        setting = new SettingControl<bool>(on => box.IsChecked = on, Kit.Later(this));
        box.Checked += (_, _) => setting.Changed(true);
        box.Unchecked += (_, _) => setting.Changed(false);
        greyable = new Greyable(box);
        Content = new Border { Style = Kit.Look("KitRow"), Child = greyable };
    }

    public override void Show(SettingsRow now)
    {
        var row = (CheckRow)now;
        words.Show(row);
        setting.Show(row.IsOn, row.Set);
        greyable.Why = row.Greyed;
        AutomationProperties.SetName(box, row.Title);
        AutomationProperties.SetHelpText(box, row.Detail ?? "");
    }
}

sealed partial class TextRowView : RowView
{
    readonly TextBlock value = Kit.Text("KitTitle");
    readonly ActRow buttons = new();
    readonly RowCard card;

    public TextRowView()
    {
        value.VerticalAlignment = VerticalAlignment.Center;
        value.IsTextSelectionEnabled = true;
        value.MaxWidth = 320;
        // as wide as the row at most: the buttons go on under the value
        Content = card = new RowCard(new WrapRow { Children = { value, buttons } });
    }

    public override void Show(SettingsRow now)
    {
        var row = (TextRow)now;
        card.Show(row);
        value.Say(row.Value is { } v ? NumberSettingRow.ReadOnly(v, row.From) : null);
        value.Dimmed(row.Greyed != null);
        buttons.Show(row.Buttons);
    }
}

/// <summary>The top of a page about something worn.</summary>
sealed partial class WornRowView : RowView
{
    readonly PicturePlace picture = new() { Margin = new Thickness(0, 0, 16, 0) };
    readonly PicturePlace icon = new();
    readonly TextBlock title = new() { Style = Kit.Look("SubtitleTextBlockStyle"), TextWrapping = TextWrapping.Wrap };
    readonly TextBlock state = Kit.Text("KitTitle"), detail = Kit.Text("KitDetail"), reason = Kit.Text("KitDetail");
    readonly ActRow button = new() { VerticalAlignment = VerticalAlignment.Center };
    readonly StackPanel line;
    readonly Greyable greyable;
    WornRow? row;

    public WornRowView()
    {
        line = Kit.Line(icon, state);
        line.Spacing = 6;
        var words = new StackPanel
        {
            Spacing = 3,
            VerticalAlignment = VerticalAlignment.Center,
            Children = { title, line, detail, reason },
        };
        // read as one: the title says it all
        foreach (var part in new[] { state, detail, reason })
            AutomationProperties.SetAccessibilityView(part, AccessibilityView.Raw);
        AutomationProperties.SetHeadingLevel(title, AutomationHeadingLevel.Level2);
        greyable = new Greyable(Kit.Columns(0, (picture, false), (words, true), (button, false)));
        Content = new Border { Style = Kit.Look("KitRow"), Child = greyable };
        ActualThemeChanged += (_, _) => Paint();
    }

    public override void Show(SettingsRow now)
    {
        row = (WornRow)now;
        picture.Show(row.Picture);
        icon.Show(row.StateIcon);
        title.Text = row.Title;
        state.Say(row.State);
        line.Show(row.State != null);
        detail.Say(row.Detail);
        reason.Say(row.Reason);
        greyable.Why = row.Greyed;
        // all but the reason
        foreach (var part in new UIElement[] { picture, title, line, detail }) part.Dimmed(row.Greyed != null);
        button.Show(row.Button is { } b ? [b] : []);
        string?[] said = [row.Title, row.State, row.Detail, row.Reason];
        AutomationProperties.SetName(title, string.Join(", ", said.OfType<string>()));
        Paint();
    }

    /// <summary>The state in the card's colour when it needs her; else quiet, as the detail, unless its icon stands
    /// there.</summary>
    void Paint()
    {
        if (row is null) return;
        if (PumpPartLine.Color(row.Level, this.OnDark()) is { } colour) state.Foreground = colour.Brush();
        else
        {
            state.ClearValue(TextBlock.ForegroundProperty);
            state.Style = Kit.Look(row.StateIcon is null ? "KitValue" : "KitTitle");
        }
    }
}

/// <summary>A text typed in the row: what can't be saved stays in the field, with why under it.</summary>
sealed partial class FieldRowView : RowView
{
    readonly TextInput input;
    readonly TextBlock value = Kit.Text("KitTitle"), wrong = Kit.Text("KitWrong");
    readonly RowCard card;
    FieldRow? row;

    public FieldRowView(FieldRow first)
    {
        input = new TextInput(first.Title) { Width = 240 };
        input.Edited += () =>
        {
            Judge();
            if (row!.Wrong?.Invoke(input.Text) is null) row.Set(input.Text);
        };
        if (first.Submit != null) input.Submitted += () => row!.Submit?.Invoke();
        value.VerticalAlignment = VerticalAlignment.Center;
        wrong.HorizontalAlignment = HorizontalAlignment.Right;
        Content = card = new RowCard(Kit.Line(value, input));
        card.Under(wrong);
    }

    public override void Show(SettingsRow now)
    {
        row = (FieldRow)now;
        card.Show(row);
        var mine = row.From is null;
        input.Show(mine);
        input.Accepts = row.Accepts;
        input.Locked = row.Locked;
        // what is being typed stays: the settings keep a name without its last space, and never one that is wrong yet
        if (row.Text != input.Text.Trim() && row.Wrong?.Invoke(input.Text) is null) input.Text = row.Text;
        value.Say(mine ? null : NumberSettingRow.ReadOnly(row.Text, row.From));
        Judge();
    }

    void Judge() => wrong.Say(row!.From is null ? row.Wrong?.Invoke(input.Text) : null);
}

sealed partial class TimeRowView : RowView
{
    readonly TimePicker time = new();
    readonly RowCard card;
    readonly SettingControl<int> setting;

    public TimeRowView()
    {
        setting = new SettingControl<int>(minute => time.SelectedTime = TimeSpan.FromMinutes(minute), Kit.Later(this));
        time.SelectedTimeChanged += (_, e) =>
        {
            if (e.NewTime is { } t) setting.Changed((int)t.TotalMinutes);
        };
        Content = card = new RowCard(time);
    }

    public override void Show(SettingsRow now)
    {
        var row = (TimeRow)now;
        card.Show(row);
        time.ClockIdentifier = Clock.Hour24 ? "24HourClock" : "12HourClock";
        setting.Show(row.Minute, row.Set);
        AutomationProperties.SetName(time, row.Title);
    }
}

sealed partial class NoticeRowView : RowView
{
    readonly Notice notice;

    public NoticeRowView(NoticeRow row) => Content = notice = new Notice(row.Content);

    public override void Show(SettingsRow now) => notice.Show(((NoticeRow)now).Content);
}

/// <summary>THE preview: the picture on its ground, <i>Example</i> or <i>Your data</i> under it, and one line about
/// it.</summary>
sealed partial class PreviewRowView : RowView
{
    readonly PictureView picture = new(onGround: true) { HorizontalAlignment = HorizontalAlignment.Center };
    readonly RadioButton example, yours;
    readonly Greyable yoursGreyable;
    readonly TextBlock note = Kit.Text("KitDetail");
    readonly SettingControl<bool> setting;

    public PreviewRowView()
    {
        var group = Guid.NewGuid().ToString();
        example = new RadioButton { Content = L10n.T("Example"), GroupName = group, MinWidth = 0 };
        yours = new RadioButton { Content = L10n.T("Your data"), GroupName = group, MinWidth = 0 };
        setting = new SettingControl<bool>(
            theirs => (example.IsChecked, yours.IsChecked) = (!theirs, theirs), Kit.Later(this));
        example.Checked += (_, _) => setting.Changed(false);
        yours.Checked += (_, _) => setting.Changed(true);
        yoursGreyable = new Greyable(yours);
        note.HorizontalAlignment = HorizontalAlignment.Center;
        note.TextAlignment = TextAlignment.Center;
        var choice = Kit.Line(example, yoursGreyable);
        choice.HorizontalAlignment = HorizontalAlignment.Center;
        AutomationProperties.SetName(choice, L10n.T("Preview"));
        Content = new StackPanel
        {
            Spacing = 4,
            Children = { new Border { Style = Kit.Look("KitGround"), Child = picture }, choice, note },
        };
    }

    public override void Show(SettingsRow now)
    {
        var row = (PreviewRow)now;
        picture.Show(row.Shown);
        picture.Say(row.Shown.Spoken);
        setting.Show(row.Yours, row.SetYours);
        yoursGreyable.Why = row.YoursGreyed;
        note.Say(row.Note);
    }
}

sealed partial class PictureRowView : RowView
{
    readonly PictureView picture = new(onGround: true) { HorizontalAlignment = HorizontalAlignment.Center };

    public PictureRowView() => Content = new Border { Style = Kit.Look("KitGround"), Child = picture };

    public override void Show(SettingsRow now)
    {
        var row = (PictureRow)now;
        picture.Show(row.Shown);
        picture.Say(row.Spoken);
    }
}
