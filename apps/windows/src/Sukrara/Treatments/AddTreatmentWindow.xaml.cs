// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Dispatching;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;
using Sukrara.Core;
using Sukrara.Graph;
using Windows.Graphics;

namespace Sukrara.Desktop;

/// <summary>Add treatment (TreatmentsWindow.swift's <c>AddTreatmentView</c>): a small window beside the taskbar, the
/// cursor in the first field, Enter saves, Esc closes. It shows an <see cref="AddTreatmentForm"/> and decides nothing;
/// a window lives as long as its form.</summary>
public sealed partial class AddTreatmentWindow : Window
{
    static readonly Treatment.Kind[] kinds = [Treatment.Kind.Rapid, Treatment.Kind.Long, Treatment.Kind.Carbs];

    readonly AddTreatmentForm form;
    readonly Rect? beside;
    readonly Dictionary<Treatment.Kind, NumberField> amounts = [];
    readonly TextInput note = new(L10n.T("Note"));
    readonly TextBlock noteRoom = Kit.Text("KitDetail");
    readonly DialogButtons closing;
    readonly Button delete = new() { Content = L10n.T("Delete") };
    readonly QuickSwitch? sides;
    readonly SetChangeRow? setRow;
    readonly DispatcherQueueTimer minute;
    /// <summary>Where we put it last; anywhere else, the person moved it.</summary>
    PointInt32? placed;
    /// <summary>The person moved it: it stays there.</summary>
    bool moved;
    /// <summary>The time or the cards were open the last time it was drawn.</summary>
    bool timeOpen, choosing;

    /// <param name="beside">What it opens from, the tray icon or the glucose, in screen pixels.</param>
    internal AddTreatmentWindow(AddTreatmentForm form, Rect? beside)
    {
        (this.form, this.beside) = (form, beside);
        InitializeComponent();
        var frame = OverlappedPresenter.Create();
        (frame.IsResizable, frame.IsMaximizable, frame.IsMinimizable) = (false, false, false);
        AppWindow.SetPresenter(frame);
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(Bar);
        Captions.Follow(this, Root);
        Root.IgnoreHeldEnter();
        // three amounts with their units, in Windows' text size
        Root.Width = Kit.Wide(500, fix: 320);

        foreach (var kind in kinds) AddAmount(kind);
        form.Held = kind => kind == Treatment.Kind.Note ? note.Text : amounts.GetValueOrDefault(kind)?.Text;
        noteRoom.HorizontalAlignment = HorizontalAlignment.Right;
        note.Accepts = TreatmentsView.FitsNote;
        note.Edited += () => form.Type(Treatment.Kind.Note, note.Text);
        note.GotFocus += (_, _) => Entered(Treatment.Kind.Note);
        NotePart.Children.Add(new KindLabel(Treatment.Kind.Note));
        NotePart.Children.Add(note);
        NotePart.Children.Add(noteRoom);
        Limits.Text = TreatmentsView.Limits;
        Waiting.Text = TreatmentsView.Waiting;

        TimeButton.Pressed += form.ToggleTime;
        Time.Picked += picked => form.When = picked;
        Time.Done += form.Fold;
        if (form.Quick is { } quick)
        {
            sides = new QuickSwitch(side => quick.Side = side);
            setRow = new SetChangeRow(form.OpenSets, quick.Add);
            (Switch.Content, SetRow.Content) = (sides, setRow);
            Heading.Show(false);
        }
        closing = new DialogButtons(
            L10n.T("Save"), () => MainActor.Start(form.Commit), form.Cancel)
        { Escape = form.Escape, Leading = delete };
        foreach (var field in amounts.Values) field.Submitted += closing.Enter;
        note.Submitted += closing.Enter;
        delete.Click += (_, _) => MainActor.Start(form.DeleteChange);
        Closing.Content = closing;

        minute = DispatcherQueue.CreateTimer();
        minute.Interval = TimeSpan.FromSeconds(10);
        minute.Tick += (_, _) => form.Refresh();
        minute.Start();
        form.Changed += Update;
        form.CursorMoved += PutCursor;
        Closed += (_, _) =>
        {
            minute.Stop();
            form.WindowClosed();
            form.Changed -= Update;
            form.CursorMoved -= PutCursor;
        };
        Root.Loaded += (_, _) => PutCursor();
        Root.SizeChanged += (_, _) => Place();
        // its × and Alt+F4
        AppWindow.Closing += (_, e) => e.Cancel = !form.Leave();
        AppWindow.Changed += (_, e) =>
        {
            if (e.DidPositionChange && placed is { } p && AppWindow.Position != p) moved = true;
        };
        Update();
        Place();
    }

    void AddAmount(Treatment.Kind kind)
    {
        var field = new NumberField(TreatmentKindLook.Name(kind), sign => form.Step(kind, sign), width: 64)
        {
            Unit = TreatmentKindLook.Unit(kind),
            Keep = TreatmentForm.FilterAmount,
        };
        field.Edited += () => form.Type(kind, field.Text);
        field.GotFocus += (_, _) => Entered(kind);
        amounts[kind] = field;
        var part = new StackPanel { Spacing = 4, Children = { new KindLabel(kind), field } };
        Grid.SetColumn(part, Amounts.Children.Count);
        Amounts.Children.Add(part);
    }

    /// <summary>The cursor went into a field: what is open closes. Not when it was already there.</summary>
    void Entered(Treatment.Kind kind)
    {
        if (form.Cursor != kind || form.TimeOpen) form.CursorIn(kind);
    }

    /// <summary>In front of the other windows, with the keyboard.</summary>
    internal void Front()
    {
        AppWindow.Show(activateWindow: true);
        Activate();
        Native.SetForegroundWindow(WinRT.Interop.WindowNative.GetWindowHandle(this));
    }

    void Place()
    {
        placed = null; // on its way: no move that comes now is the person's
        if (moved) BesideTaskbar.Fit(this, Root);
        else BesideTaskbar.Place(this, Root, beside);
        placed = AppWindow.Position;
    }

    /// <summary>Puts the cursor where the form has it. After what is typed, never with it selected: the next key would
    /// replace the dose.</summary>
    void PutCursor()
    {
        switch (form.Cursor)
        {
            case Treatment.Kind.Note: note.Focus(); break;
            case { } kind when amounts.TryGetValue(kind, out var field): field.Focus(select: false); break;
            default: TimeButton.Focus(); break;
        }
    }

    void Update()
    {
        if (form.Saved) return;
        var (now, set) = (form.Now, form.SetShown);
        var word = set?.Now().Word;
        Title = word is { } w ? SetChangeText.Title(w) : L10n.T("Add treatment");
        if (form.Quick is { } quick) sides!.Show(quick.Side, quick.Now());

        TimeButton.Show(form.When, now, form.TimeOpen);
        Time.Show(form.TimeOpen);
        Time.Show(form.When, now);
        if (form.TimeOpen && !timeOpen) Time.Open();
        timeOpen = form.TimeOpen;

        Amounts.Show(set == null);
        SetRow.Show(set is { Choosing: false });
        Cards.Show(set is { Choosing: true });
        if (set != null) ShowSet(set, now);
        choosing = set is { Choosing: true };
        foreach (var (kind, field) in amounts)
        {
            field.Text = form.TextOf(kind);
            field.Locked = form.Storing;
            field.Invalid = form.IsInvalid(kind);
        }
        note.Text = form.Note;
        note.Locked = form.Storing;
        var room = form.NoteRoom;
        noteRoom.Say(room?.Text);
        AutomationProperties.SetName(noteRoom, room?.Spoken ?? "");

        var quiet = form.QuietLine;
        QuietLine.Say(quiet);
        QuietPart.Show(quiet != null);
        Limits.Show(form.HasInvalidAmount);
        Problem.Say(form.Problem);
        LogPart.Show(form.Unconfirmed ? [new Act(L10n.T("Open log"), form.OpenLog)] : []);
        Waiting.Show(form.Leaving);
        delete.Show(set?.Stored != null);
        closing.Greyed = form.Greyed;
        if (form.Asking is { } question && asked != question) Ask(question);
    }

    void ShowSet(QuickActions set, DateTimeOffset now)
    {
        setRow!.Show(set, now);
        if (!set.Choosing || choosing) return;
        Cards.Show(set.Options, set.Records.Type, form.ChooseSet, set.Now().Adds ? set.Add : null);
        Cards.Focus(set.Records.Type);
    }

    /// <summary>The question on screen: asked once.</summary>
    Question? asked;

    void Ask(Question question)
    {
        asked = question;
        MainActor.Start(() => QuestionDialog.Ask(question, Root));
    }
}
