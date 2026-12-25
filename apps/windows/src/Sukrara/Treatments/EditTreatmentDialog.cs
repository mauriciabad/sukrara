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

/// <summary>Edit treatment (EditTreatmentView.swift): a dialog over the Treatments page. It shows an
/// <see cref="EditTreatmentForm"/> and decides nothing. Enter saves, Esc folds the time, then cancels.</summary>
sealed partial class EditTreatmentDialog : UserControl
{
    readonly EditTreatmentForm form;
    readonly WhenButton timeButton = new();
    readonly WhenPicker time = new();
    readonly NumberField? amount;
    readonly TextInput? note;
    readonly ComboBox type = new() { HorizontalAlignment = HorizontalAlignment.Stretch };
    readonly TextBlock limits = Kit.Text("KitWrong", TreatmentsView.Limits);
    readonly TextBlock problem = Kit.Text("KitWrong");
    readonly TextBlock waiting = Kit.Text("KitDetail", TreatmentsView.Waiting);
    readonly DialogButtons closing;
    bool timeOpen;

    /// <summary>Done when it is closed.</summary>
    /// <param name="over">Any element of the window it opens over.</param>
    public static async Task Show(TreatmentsModel model, TreatmentsModel.Row row, UIElement over)
    {
        ContentDialog dialog = null!;
        // it closes only when the form says so: Esc folds the time first
        var done = false;
        var form = new EditTreatmentForm(row.Treatment, model.SetChoice())
        {
            Save = edited => model.Edit(row, edited.Amount, edited.Note, edited.At, edited.Set),
            IsLogged = () => model.IsLogged(row.Id),
            Close = () =>
            {
                done = true;
                dialog.Hide();
            },
        };
        var content = new EditTreatmentDialog(form);
        dialog = new ContentDialog { XamlRoot = over.XamlRoot, Content = content };
        // the dialog puts the focus on its first button; the cursor belongs in the field
        dialog.Opened += (_, _) => content.PutCursor();
        AutomationProperties.SetName(dialog, L10n.T("Edit treatment"));
        dialog.Closing += (_, e) =>
        {
            if (done) return;
            e.Cancel = true;
            form.Escape();
        };
        // "20 min ago" and a time later than now follow the clock while the dialog is open
        var minute = content.DispatcherQueue.CreateTimer();
        minute.Interval = TimeSpan.FromSeconds(10);
        minute.Tick += (_, _) => form.Refresh();
        minute.Start();
        model.Changed += form.Refresh;
        try { await dialog.ShowAlone(); }
        finally
        {
            model.Changed -= form.Refresh;
            minute.Stop();
        }
    }

    EditTreatmentDialog(EditTreatmentForm form)
    {
        this.form = form;
        IsTabStop = false;
        Width = 420;
        var kind = form.Treatment.K;
        var heading = Kit.Text("SubtitleTextBlockStyle", L10n.T("Edit treatment"));
        AutomationProperties.SetHeadingLevel(heading, AutomationHeadingLevel.Level1);
        heading.VerticalAlignment = timeButton.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(timeButton, 1);
        var line = new Grid
        {
            ColumnSpacing = 8,
            Children = { heading, timeButton },
            ColumnDefinitions = { new() { Width = new GridLength(1, GridUnitType.Star) }, new() { Width = GridLength.Auto } },
        };
        var field = new StackPanel { Spacing = 4, Children = { new KindLabel(kind) } };
        if (kind == Treatment.Kind.Site && form.SetIds.Count > 1) field.Children.Add(TypePicker());
        if (kind is Treatment.Kind.Note or Treatment.Kind.Site)
        {
            note = new TextInput(L10n.T("Note")) { Accepts = TreatmentsView.FitsNote, Text = form.Text };
            note.Edited += () => form.Type(note.Text);
            field.Children.Add(note);
        }
        else
        {
            amount = new NumberField(
                TreatmentKindLook.Name(kind), sign => form.Type(AmountField.Stepped(kind, form.Text, sign)), width: 96)
            {
                Unit = TreatmentKindLook.Unit(kind),
                Keep = TreatmentForm.FilterAmount,
                Text = form.Text,
            };
            amount.Edited += () => form.Type(amount.Text);
            field.Children.Add(amount);
        }
        form.Held = () => amount?.Text ?? note?.Text;
        // the cursor in the field folds the time, as in Add treatment
        field.GotFocus += (_, _) => (timeOpen, form.TimeOpen) = (false, false);
        timeButton.Pressed += () => form.TimeOpen = !form.TimeOpen;
        time.Picked += picked => form.When = picked;
        time.Done += () => form.TimeOpen = false;
        foreach (var said in new[] { limits, problem })
            AutomationProperties.SetLiveSetting(said, AutomationLiveSetting.Assertive);
        AutomationProperties.SetLiveSetting(waiting, AutomationLiveSetting.Polite);
        closing = new DialogButtons(L10n.T("Save"), () => MainActor.Start(form.Commit), form.Cancel) { Escape = form.Escape };
        if (amount != null) amount.Submitted += closing.Enter;
        if (note != null) note.Submitted += closing.Enter;
        Content = new StackPanel { Spacing = 14, Children = { line, time, field, limits, problem, waiting, closing } };
        // for good: the form lives as long as its dialog
        form.Changed += Update;
        Update();
    }

    ComboBox TypePicker()
    {
        foreach (var id in form.SetIds) type.Items.Add(new ComboBoxItem { Content = SetTypeLook.Name(id, form.Sets), Tag = id });
        type.SelectedIndex = form.SetIds.ToList().IndexOf(form.SetType ?? "");
        type.SelectionChanged += (_, _) => form.SetType = (type.SelectedItem as ComboBoxItem)?.Tag as string ?? form.SetType;
        AutomationProperties.SetName(type, L10n.T("Infusion set"));
        return type;
    }

    void PutCursor()
    {
        amount?.Focus(select: false);
        note?.Focus();
    }

    void Update()
    {
        var now = form.Now;
        timeButton.Show(form.When, now, form.TimeOpen);
        time.Show(form.TimeOpen);
        time.Show(form.When, now);
        var was = timeOpen;
        timeOpen = form.TimeOpen;
        if (timeOpen && !was) time.Open();
        // folded: the cursor is back in the field
        if (was && !timeOpen) PutCursor();
        if (amount != null) (amount.Text, amount.Invalid, amount.Locked) = (form.Text, form.Invalid, form.Storing);
        if (note != null) (note.Text, note.Locked) = (form.Text, form.Storing);
        limits.Show(form.Invalid);
        problem.Say(form.Problem);
        waiting.Show(form.Leaving);
        closing.Greyed = form.Greyed;
    }
}
