// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Sukrara.App;

namespace Sukrara.Desktop;

/// <summary>What every page and small window gets: the model, and the ways to somewhere else. Each page is a WinUI
/// <c>Page</c> with a constructor that takes this; <c>AppModel.Changed</c> comes on the UI thread, and a page reads the
/// model again then (only while it shows: <see cref="IShown"/>).</summary>
sealed record Desk(AppModel Model)
{
    /// <summary>The treatment log as rows, with their Undo: one for the whole app, so every place shows and takes back the
    /// same.</summary>
    public required TreatmentsModel Treatments { get; init; }
    /// <summary>Opens the window on a page; <c>Where</c> = the place in it (a settings page's path such as
    /// "alerts/very_low").</summary>
    public Action<PageId, string?> Go { get; init; } = (_, _) => { };
    /// <summary>THE way to the small <i>Add treatment</i> window beside the taskbar, from everywhere.</summary>
    public required TreatmentWindows AddTreatment { get; init; }
    /// <summary>The settings, with the page open in them.</summary>
    public required SettingsModel Settings { get; init; }
    /// <summary>Quits Sukrara, in order.</summary>
    public required Action Quit { get; init; }
    /// <summary>Her infusion sets.</summary>
    public required InfusionSetModel Sets { get; init; }
    public required FollowModel Follow { get; init; }
    public required LeaveLinkModel Leave { get; init; }
    /// <summary>The sources: what is typed, chosen and asked about them.</summary>
    public required SourceSettings Sources { get; init; }
    /// <summary>The first-run setup.</summary>
    public required SetupModel Setup { get; init; }
    /// <summary>Opens setup where it was left.</summary>
    public required Action OpenSetup { get; init; }
    /// <summary>Plays an alert's sound once, for Settings and setup; null = this run makes no sound.</summary>
    public required SoundPreview? Sounds { get; init; }

    /// <summary>What the settings' rows are made from, in a window.</summary>
    /// <param name="root">Any element of it: a question is asked over it.</param>
    public SettingsHost Host(FrameworkElement root) => new(Settings)
    {
        App = Model,
        Login = Model.LoginItem,
        Updates = Model.Updates,
        Other = OtherVersion.Of(Model.Plan),
        Sets = Sets,
        Follow = Follow,
        Leave = Leave,
        Sources = Sources,
        PickPicture = () => PicturePicker.Pick(root),
        EditProfile = () =>
        {
            if (Model.Me is { } me) MainActor.Start(() => IdentityDialog.Show(me, Model.LinkName, root, Model.SetProfile));
        },
        Play = Sounds is null ? null : Sounds.Play,
        OpenGuide = () => Go(PageId.Guides, null),
        OpenLink = link => ToWindows.Open(link, root),
        Quit = Quit,
        Ask = question => MainActor.Start(() => QuestionDialog.Ask(question, root)),
    };
}

/// <summary>A page that wants to know when it is on screen: it works only then.</summary>
interface IShown
{
    /// <summary>It comes on screen, at <paramref name="where"/> in it (null = where it was).</summary>
    void Shown(string? where);
    void Hidden();
}
