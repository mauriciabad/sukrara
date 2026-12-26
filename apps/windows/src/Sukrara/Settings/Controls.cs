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
using Windows.System;

namespace Sukrara.Desktop;

// The app's shared input controls (Controls.swift): every text field, number field, dialog's closing row, notice and
// question is one of these, so each kind of interaction looks and works the same everywhere (#181).

/// <summary>Enter held down: it did its work as it went down.</summary>
static class HeldEnter
{
    /// <summary>Nothing in <paramref name="root"/> is pressed by an Enter that is only held down. A save closes its window,
    /// and what has the focus then would be pressed by the same key: the next window, a question's answer.</summary>
    public static void IgnoreHeldEnter(this UIElement root) => root.PreviewKeyDown += (_, e) =>
    {
        if (e.Key == VirtualKey.Enter && e.KeyStatus.WasKeyDown) e.Handled = true;
    };
}

/// <summary>THE text field: no placeholder (a placeholder disappears as soon as someone types). Its name is the label
/// shown beside or above it, and what Narrator reads.</summary>
public sealed partial class TextInput : UserControl
{
    readonly TextBox plain = new();
    readonly PasswordBox? secret;
    /// <summary>The one of the two on screen.</summary>
    readonly Control input;
    readonly FieldText said = new();

    public TextInput(string label, bool secure = false)
    {
        if (secure)
        {
            secret = new PasswordBox();
            secret.PasswordChanging += (_, _) => Typed();
        }
        else
        {
            // at the keystroke: TextChanged comes later, when the next key or Enter may have been
            plain.TextChanging += (_, _) => Typed();
            plain.BeforeTextChanging += (_, e) => e.Cancel = Accepts?.Invoke(e.NewText) == false;
        }
        input = secret is null ? plain : secret;
        input.KeyDown += (_, e) =>
        {
            if (e.Key != VirtualKey.Enter || Submitted is not { } submitted) return;
            e.Handled = true;
            submitted();
        };
        AutomationProperties.SetName(input, label);
        IsTabStop = false;
        this.IgnoreHeldEnter();
        Content = input;
    }

    void Typed()
    {
        if (said.Typed(Text)) Edited?.Invoke();
    }

    /// <summary>What it holds now. Setting it is the form behind it saying what it has: what the person typed since is
    /// never overwritten (<see cref="FieldText"/>).</summary>
    public string Text
    {
        get => secret?.Password ?? plain.Text;
        set
        {
            if (said.Write(value, Text) is not { } text) return;
            if (secret != null)
            {
                secret.Password = text;
                return;
            }
            plain.Text = text;
            // WinUI puts the cursor at the start
            plain.Select(text.Length, 0);
        }
    }

    /// <summary>What it holds is on its way somewhere: nothing can be typed meanwhile.</summary>
    public bool Locked
    {
        set
        {
            if (secret != null) secret.IsEnabled = !value; // greyed-ok: for the moment a save takes
            else plain.IsReadOnly = value;
        }
    }

    /// <summary>Words, which Windows may mark as misspelt; false = a link, an address, a code.</summary>
    public bool Words { init => plain.IsSpellCheckEnabled = value; }

    /// <summary>Whether a text can be typed: one that can't (too long) is refused as it is typed, and the cursor stays.
    /// Null = any.</summary>
    public Func<string, bool>? Accepts { get; set; }

    /// <summary>Something was typed.</summary>
    public event Action? Edited;
    /// <summary>Enter was pressed (<see cref="DialogButtons.Enter"/>); without a handler nothing happens.</summary>
    public event Action? Submitted;

    /// <summary>Puts the cursor in it.</summary>
    public void Focus() => input.Focus(FocusState.Programmatic);
}

/// <summary>THE number field: a field that keeps only what a number can hold (<see cref="Keep"/>), two buttons that
/// step and the unit after it; the Up and Down keys step too. <see cref="Text"/> is what was typed: whoever uses it
/// checks it as it is typed.</summary>
public sealed partial class NumberField : UserControl
{
    readonly TextBox box = new() { TextAlignment = TextAlignment.Right };
    readonly TextBlock unit = Kit.Text("KitValue");
    readonly Border outline;
    readonly Action<int> step;
    readonly FieldText said = new();
    /// <summary>A character is being put together (an accent, an input method): what is there isn't typed
    /// yet.</summary>
    bool composing;

    /// <param name="label">Its name, as the text beside it says it.</param>
    /// <param name="step">What one step up (+1) or down (−1) does.</param>
    /// <param name="width">The field's own width, without its buttons and unit.</param>
    public NumberField(string label, Action<int> step, double width = 72)
    {
        this.step = step;
        // the digits grow with Windows' text size, the room beside them doesn't
        box.Width = Kit.Wide(width, fix: 24);
        AutomationProperties.SetName(box, label);
        // at the keystroke: TextChanged comes later, when the next key or Enter may have been
        box.TextChanging += (_, _) => { if (!composing) Typed(); };
        box.TextCompositionStarted += (_, _) => composing = true;
        box.TextCompositionEnded += (_, _) =>
        {
            composing = false;
            Typed();
        };
        box.PreviewKeyDown += (_, e) =>
        {
            if (e.Key == VirtualKey.Enter && Submitted is { } submitted) submitted();
            else if (e.Key == VirtualKey.Up) step(1);
            else if (e.Key == VirtualKey.Down) step(-1);
            else return;
            e.Handled = true;
        };
        box.LostFocus += (_, _) => Left?.Invoke();
        // in red, a wrong number is outlined; the text under it says what is right
        outline = new Border { BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(5), Child = box };
        IsTabStop = false;
        this.IgnoreHeldEnter();
        unit.VerticalAlignment = VerticalAlignment.Center;
        Content = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 4,
            Children =
            {
                outline, Step("\uE70E", L10n.F($"Increase {label}"), 1), Step("\uE70D", L10n.F($"Decrease {label}"), -1),
                unit,
            },
        };
    }

    void Typed()
    {
        var kept = Keep(box.Text);
        if (kept != box.Text)
        {
            // the cursor stays after what it was after
            var before = Keep(box.Text[..Math.Min(box.SelectionStart, box.Text.Length)]).Length;
            box.Text = kept;
            box.SelectionStart = Math.Min(before, kept.Length);
        }
        if (said.Typed(kept)) Edited?.Invoke();
    }

    /// <summary>What it holds now. Setting it is the form behind it saying what it has: what the person typed since is
    /// never overwritten (<see cref="FieldText"/>).</summary>
    public string Text
    {
        get => box.Text;
        set
        {
            if (said.Write(value, box.Text) is not { } text) return;
            box.Text = text;
            // WinUI puts the cursor at the start: Backspace would do nothing there, and an 8 make 80.5 of a stepped 0.5
            box.Select(text.Length, 0);
        }
    }

    /// <summary>What it holds is on its way somewhere: nothing can be typed meanwhile.</summary>
    public bool Locked { set => box.IsReadOnly = value; }

    public string Unit
    {
        get => unit.Text;
        set => unit.Say(value);
    }

    /// <summary>What of a typed text stays.</summary>
    public Func<string, string> Keep { get; set; } = text => text;

    public bool Invalid
    {
        get;
        set
        {
            field = value;
            // by its style, so it follows the theme
            outline.Style = value ? Kit.Look("KitWrongField") : null;
        }
    }

    public event Action? Edited;
    /// <summary>Enter was pressed (<see cref="DialogButtons.Enter"/>); without a handler nothing happens.</summary>
    public event Action? Submitted;
    /// <summary>The cursor left it.</summary>
    public event Action? Left;

    /// <summary>Puts the cursor in it.</summary>
    /// <param name="select">Everything selected, so typing starts another number; false = after what is there, so
    /// typing goes on with it (".5" after the "4" of a dose makes 4.5, never half a unit).</param>
    public void Focus(bool select = true)
    {
        box.Focus(FocusState.Programmatic);
        if (select) box.SelectAll();
        else box.Select(box.Text.Length, 0);
    }

    RepeatButton Step(string glyph, string name, int by)
    {
        var button = new RepeatButton
        {
            Content = Kit.Glyph(glyph, 12),
            Padding = new Thickness(8, 0, 8, 0),
            VerticalAlignment = VerticalAlignment.Stretch,
            // the Up and Down keys do it from the field: not two more stops of the Tab key
            IsTabStop = false,
        };
        AutomationProperties.SetName(button, name);
        button.Click += (_, _) => step(by);
        return button;
    }
}

/// <summary>A button of an <see cref="Act"/>: what it says and does, a menu where it has choices, greyed with its
/// reason. Given another act it changes in place, so what has the keyboard's focus keeps it.</summary>
public sealed partial class ActButton : UserControl
{
    readonly Greyable greyable = new();
    readonly bool accent;
    Act? act;

    internal ActButton(Act act, bool accent = false)
    {
        this.accent = accent;
        IsTabStop = false;
        Content = greyable;
        Act = act;
    }

    internal Act Act
    {
        get => act!;
        set
        {
            if (act is null || act.Menu.Count > 0 != value.Menu.Count > 0) greyable.Child = Make(value);
            act = value;
            var button = (ContentControl)greyable.Child!;
            if (!Equals(button.Content, value.Title)) button.Content = value.Title;
            AutomationProperties.SetName(button, value.Spoken ?? value.Title);
            AutomationProperties.SetHelpText(button, value.Hint ?? "");
            button.Hint(value.Hint);
            greyable.Why = null; // so the explanation above is the control's own again
            greyable.Why = value.Greyed;
        }
    }

    /// <summary>Gives it the keyboard's focus, without a mark until the keyboard is used.</summary>
    internal void TakeFocus() => ((Control)greyable.Child!).Focus(FocusState.Programmatic);

    Control Make(Act now)
    {
        if (now.Menu.Count == 0)
        {
            var button = new Button();
            if (accent && !now.Destructive) button.Style = Kit.Look("AccentButtonStyle");
            button.Click += (_, _) => Act.Do();
            return button;
        }
        var flyout = new MenuFlyout();
        // its choices as they are when it opens
        flyout.Opening += (_, _) => Fill(flyout.Items, Act.Menu);
        // one item from the start: an empty menu doesn't open
        Fill(flyout.Items, now.Menu);
        return new DropDownButton { Flyout = flyout };
    }

    /// <summary>The items of a menu of acts; null = a line between them.</summary>
    internal static void Fill(IList<MenuFlyoutItemBase> items, IEnumerable<Act?> acts)
    {
        items.Clear();
        foreach (var a in acts)
        {
            if (a is null)
            {
                items.Add(new MenuFlyoutSeparator());
                continue;
            }
            if (a.Menu.Count > 0)
            {
                var more = new MenuFlyoutSubItem { Text = a.Title };
                Fill(more.Items, a.Menu);
                items.Add(more);
                continue;
            }
            var item = new MenuFlyoutItem { Text = a.Title };
            if (a.Greyed is { } why)
            {
                // the reason stands at the item's right edge, in grey, where a menu has its shortcuts
                item.IsEnabled = false;
                item.KeyboardAcceleratorTextOverride = why.Reason;
            }
            AutomationProperties.SetHelpText(item, a.Greyed?.Reason ?? a.Hint ?? "");
            item.Hint(a.Hint);
            item.Click += (_, _) => a.Do();
            items.Add(item);
        }
    }
}

/// <summary>A line of <see cref="ActButton"/>s, going on under it where it is full.</summary>
public sealed partial class ActRow : UserControl
{
    readonly WrapRow row = new();

    public ActRow()
    {
        IsTabStop = false;
        Content = row;
    }

    internal void Show(IReadOnlyList<Act> acts)
    {
        for (var i = 0; i < acts.Count; i++)
        {
            if (i < row.Children.Count) ((ActButton)row.Children[i]).Act = acts[i];
            else row.Children.Add(new ActButton(acts[i]));
        }
        while (row.Children.Count > acts.Count) row.Children.RemoveAt(row.Children.Count - 1);
        this.Show(acts.Count > 0);
    }
}

/// <summary>THE closing row of the small windows: anything of the window's own at the left (<see cref="Leading"/>),
/// then the action (Enter, in the accent colour) and <i>Cancel</i> (Esc), in Windows' order.</summary>
public sealed partial class DialogButtons : UserControl
{
    readonly Greyable greyable;
    readonly ContentPresenter leading = new() { VerticalAlignment = VerticalAlignment.Center };
    readonly Action? enter;

    /// <param name="action">What the first button says ("Save").</param>
    /// <param name="confirm">What it does.</param>
    /// <param name="cancel">What <i>Cancel</i> and Esc do; null = no such button.</param>
    /// <param name="enterConfirms">False: an action that a reflex Enter must not take stays a plain button.</param>
    /// <param name="destructive">It deletes or ends something: never the default button.</param>
    public DialogButtons(
        string action, Action confirm, Action? cancel, bool enterConfirms = true, bool destructive = false)
    {
        IsTabStop = false;
        var first = new Button { Content = action, MinWidth = 96 };
        first.Click += (_, _) => confirm();
        greyable = new Greyable(first);
        if (enterConfirms && !destructive)
        {
            enter = confirm;
            first.Style = Kit.Look("AccentButtonStyle");
            Key(VirtualKey.Enter, () =>
            {
                // Enter belongs to the button or list that has the focus (Cancel, Delete, the time): WinUI may bring it
                // here first, and then it would save what the person hadn't finished
                if (TakesEnter(FocusManager.GetFocusedElement(XamlRoot))) return false;
                Enter();
                return true;
            });
        }
        var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, Children = { greyable } };
        if (cancel != null)
        {
            var last = new Button { Content = L10n.T("Cancel"), MinWidth = 96 };
            last.Click += (_, _) => cancel();
            buttons.Children.Add(last);
            Key(VirtualKey.Escape, () =>
            {
                (Escape ?? cancel)();
                return true;
            });
        }
        Grid.SetColumn(buttons, 1);
        Content = new Grid
        {
            ColumnDefinitions = { new() { Width = new GridLength(1, GridUnitType.Star) }, new() { Width = GridLength.Auto } },
            ColumnSpacing = 8,
            Children = { leading, buttons },
        };
    }

    /// <summary>Enter was pressed in a field of the form. Each field has to say so (<c>field.Submitted +=
    /// buttons.Enter</c>): WinUI never brings here an Enter pressed in a text field, as it does Esc.</summary>
    public void Enter()
    {
        if (Greyed is null) enter?.Invoke();
    }

    /// <summary>Why the action can't be pressed yet.</summary>
    internal Greyed? Greyed
    {
        get => greyable.Why;
        set => greyable.Why = value;
    }

    /// <summary>What Esc does instead while something is open in the form: it closes that first, and <i>Cancel</i>
    /// still cancels. Null = nothing is open.</summary>
    public Action? Escape { get; set; }

    public object? Leading
    {
        get => leading.Content;
        set => leading.Content = value;
    }

    static bool TakesEnter(object? focused) =>
        focused is ButtonBase or ComboBox or TimePicker or CalendarDatePicker or SelectorBarItem;

    /// <param name="act">Returns whether the key was for it.</param>
    void Key(VirtualKey key, Func<bool> act)
    {
        var pressed = new KeyboardAccelerator { Key = key };
        pressed.Invoked += (_, e) => e.Handled = act();
        KeyboardAccelerators.Add(pressed);
        KeyboardAcceleratorPlacementMode = KeyboardAcceleratorPlacementMode.Hidden;
    }
}

/// <summary>THE notice: every warning or error in a form, a window or the panel, in WinUI's own bar, with its symbol,
/// its colour, the words at full contrast and its buttons.</summary>
public sealed partial class Notice : UserControl
{
    readonly InfoBar bar = new() { IsOpen = true, IsClosable = false };
    readonly ActRow buttons = new() { Margin = new Thickness(0, 0, 0, 12) };

    internal Notice(NoticeContent content)
    {
        IsTabStop = false;
        bar.Content = buttons;
        Content = bar;
        Show(content);
    }

    /// <summary>Says something else in the same place.</summary>
    internal void Show(NoticeContent now)
    {
        bar.Severity = now.Tone switch
        {
            NoticeTone.Error => InfoBarSeverity.Error,
            NoticeTone.Warning or NoticeTone.Update => InfoBarSeverity.Warning,
            _ => InfoBarSeverity.Informational,
        };
        bar.IconSource = now.Tone switch
        {
            NoticeTone.Update => new FontIconSource { Glyph = "\uE777" }, // the circling arrow of an update
            NoticeTone.Tip => new FontIconSource { Glyph = "\uE897" },    // a question mark
            _ => null,
        };
        (bar.Title, bar.Message) = (now.Title, now.Text ?? "");
        buttons.Show(now.Buttons);
    }
}

/// <summary>Asks a <see cref="Question"/>: Enter and Esc both cancel, and only a click on an answer (or Space on it)
/// gives it.</summary>
static class QuestionDialog
{
    /// <summary>Done when it is closed; the answer's action, or <c>Cancelled</c>, has run then. Over another dialog it waits
    /// until that one closes.</summary>
    /// <param name="root">Where the question is asked: any element of the window.</param>
    public static async Task Ask(Question question, UIElement root)
    {
        var answers = new WrapRow();
        var text = Kit.Text("KitTitle", question.Text);
        AutomationProperties.SetName(text, question.Spoken ?? question.Text);
        // longer than a small window (every dose of a loop's last hour): the text scrolls, and its answers stay in sight
        var words = new ScrollViewer
        {
            Content = text,
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            UseSystemFocusVisuals = true,
            FocusVisualMargin = new Thickness(-6),
        };
        words.SizeChanged += (_, _) => words.IsTabStop = words.ScrollableHeight > 0;
        Grid.SetRow(answers, 1);
        var dialog = new ContentDialog
        {
            XamlRoot = root.XamlRoot,
            Title = question.Title,
            Content = new Grid
            {
                RowSpacing = 16,
                RowDefinitions = { new() { Height = new GridLength(1, GridUnitType.Star) }, new() { Height = GridLength.Auto } },
                Children = { words, answers },
            },
            CloseButtonText = question.Cancel,
            DefaultButton = ContentDialogButton.Close,
        };
        dialog.IgnoreHeldEnter();
        // what it asks about is over, while it is open or waits for another dialog to close
        using var over = question.Until.Register(dialog.Hide);
        dialog.Opened += (_, _) =>
        {
            if (question.Until.IsCancellationRequested) dialog.Hide();
        };
        var act = question.Cancelled;
        foreach (var answer in question.Answers)
        {
            var button = new Button { Content = answer.Title };
            button.Click += (_, _) =>
            {
                act = answer.Act;
                dialog.Hide();
            };
            // the dialog puts the focus on its first button, and Enter presses the one that has it
            button.PreviewKeyDown += (_, e) =>
            {
                if (e.Key != VirtualKey.Enter) return;
                e.Handled = true;
                dialog.Hide();
            };
            answers.Children.Add(button);
        }
        // the one already asked answers for the same one asked again
        if (await dialog.ShowInTurn($"{question.Title}\n{question.Text}") && !question.Until.IsCancellationRequested) act();
    }
}
