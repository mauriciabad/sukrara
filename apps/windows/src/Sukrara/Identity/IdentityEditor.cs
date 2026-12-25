// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Sukrara.App;
using Sukrara.Share;

namespace Sukrara.Desktop;

/// <summary>Name and picture (IdentityEditor.swift): <i>Shuffle</i> draws a new random picture; <i>Customize</i> shows
/// the shape and the colours, and <i>Turn the colours</i>. The same options as Android. While the picture is the grey
/// initial no shape or colour is selected; picking one starts a picture from it.</summary>
public sealed partial class IdentityEditor : UserControl
{
    readonly IdentityDraft draft;
    readonly AvatarView picture = new(88);
    readonly TextInput name = new(L10n.T("Name"));
    readonly ChoiceRow shapes;
    readonly List<Button> colours = [];

    /// <param name="enter">Enter in the name.</param>
    internal IdentityEditor(IdentityDraft draft, Action enter)
    {
        this.draft = draft;
        name.Submitted += enter;
        IsTabStop = false;
        var shuffle = new Button { Content = L10n.T("Shuffle"), VerticalAlignment = VerticalAlignment.Center };
        shuffle.Click += (_, _) => draft.Shuffle();
        shapes = new ChoiceRow(IdentityDraft.Shapes.Select(s => (s.Name, (string?)null)),
            i => draft.SetShape(IdentityDraft.Shapes[i].Shape));
        AutomationProperties.SetName(shapes, L10n.T("Shape"));
        var palette = new WrapRow();
        for (var i = 0; i < AvatarDrawing.V1.Palettes.Count; i++)
        {
            colours.Add(Swatch(i));
            palette.Children.Add(colours[i]);
        }
        var turn = new Button { Content = L10n.T("Turn the colours") };
        turn.Click += (_, _) => draft.Turn();
        name.Text = draft.Name;
        name.Edited += () => { if (name.Text != draft.Name) draft.Type(name.Text); };
        Content = new StackPanel
        {
            Spacing = 14,
            Children =
            {
                new StackPanel { Orientation = Orientation.Horizontal, Spacing = 16, Children = { picture, shuffle } },
                new Expander
                {
                    Header = L10n.T("Customize"), HorizontalAlignment = HorizontalAlignment.Stretch,
                    HorizontalContentAlignment = HorizontalAlignment.Left,
                    Content = new StackPanel { Spacing = 10, Children = { shapes, palette, turn } },
                },
                new StackPanel { Spacing = 4, Children = { Kit.Text("KitDetail", L10n.T("Name")), name } },
                Kit.Text("KitDetail", L10n.T(
                    "Only the people you share with see your name and picture. They travel end-to-end encrypted and are never posted publicly.")),
            },
        };
        // for good: a draft lives as long as its editor
        draft.Changed += Update;
        Update();
    }

    /// <summary>One of the colours: a ring around the one in use, and Narrator says which it is.</summary>
    Button Swatch(int i)
    {
        var c = AvatarDrawing.ColorOf(AvatarDrawing.V1.Palettes[i].A);
        static byte Byte(double x) => (byte)Core.Num.Int(x * 255);
        var button = new Button
        {
            Style = Kit.Look("Swatch"),
            Content = new Ellipse
            {
                Width = 22,
                Height = 22,
                Fill = new SolidColorBrush(Windows.UI.Color.FromArgb(255, Byte(c.R), Byte(c.G), Byte(c.B))),
            },
        };
        button.Click += (_, _) => draft.SetColors(i);
        AutomationProperties.SetName(button, L10n.F($"Colour {i + 1}"));
        return button;
    }

    void Update()
    {
        picture.Show(draft.Avatar, draft.Name);
        name.Text = draft.Name;
        shapes.Chosen = IdentityDraft.Shapes.ToList().FindIndex(s => s.Shape == draft.Shape) is >= 0 and var at ? at : null;
        for (var i = 0; i < colours.Count; i++)
        {
            var on = draft.Colors == i;
            colours[i].Style = Kit.Look(on ? "SwatchChosen" : "Swatch");
            AutomationProperties.SetItemStatus(colours[i], on ? L10n.T("Selected") : "");
        }
    }
}

/// <summary>The editor as a dialog: how this PC appears to whom it follows, when they see it, <i>Save</i> (greyed while
/// the name is blank) and <i>Cancel</i>.</summary>
static class IdentityDialog
{
    /// <summary>Done when it is closed.</summary>
    /// <param name="wearer">Whom this PC follows, by name; null = not known.</param>
    /// <param name="over">Any element of the window it opens over.</param>
    /// <param name="save">Stores the name and picture; false = it couldn't: the dialog stays, with what was
    /// typed.</param>
    public static async Task Show(Profile me, string? wearer, UIElement over, Func<Profile, Task<bool>> save)
    {
        var draft = new IdentityDraft(me.Name, me.Avatar);
        ContentDialog dialog = null!;
        var problem = Kit.Text("KitWrong", L10n.T("Not saved. Try again."));
        AutomationProperties.SetLiveSetting(problem, Microsoft.UI.Xaml.Automation.Peers.AutomationLiveSetting.Assertive);
        problem.Show(false);
        DialogButtons closing = null!;
        var saving = false;
        void Write() => closing.Greyed = Greyed.During(saving) ?? draft.Greyed;
        async Task Save()
        {
            (saving, problem.Visibility) = (true, Visibility.Collapsed);
            Write();
            var saved = await save(new Profile(Profile.NormalisedName(draft.Name, me.Name), draft.Avatar));
            saving = false;
            Write();
            if (saved) dialog.Hide();
            else problem.Show(true);
        }
        closing = new DialogButtons(L10n.T("Save"), () => MainActor.Start(Save), () => dialog.Hide());
        draft.Changed += Write;
        Write();
        dialog = new ContentDialog
        {
            XamlRoot = over.XamlRoot,
            Title = wearer == null ? L10n.T("How you appear") : L10n.F($"How you appear to {wearer}"),
            Content = new StackPanel
            {
                Spacing = 16,
                Width = 400,
                Children =
                {
                    new IdentityEditor(draft, closing.Enter),
                    Kit.Text("KitDetail", L10n.T("The person you follow sees the change as soon as it reaches them.")),
                    problem, closing,
                },
            },
        };
        await dialog.ShowAlone();
    }
}
