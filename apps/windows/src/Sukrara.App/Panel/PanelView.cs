// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>One of the panel's tiles: a symbol over a word.</summary>
sealed record PanelTile(string Glyph, Act Act);

/// <summary>What the panel shows besides the overview and what needs attention (PanelView.swift's rows, laid out as Windows'
/// quick settings: docs/65, A3). The window only draws it.</summary>
sealed record PanelContent
{
    /// <summary>The readings are made up (a debug build's): said first.</summary>
    public bool MadeUp { get; private init; }
    /// <summary><i>Add treatment</i>: one that can't be used stays, with its reason under it.</summary>
    public required Act Add { get; init; }
    /// <summary><i>Log set change</i>, and the days of the set worn; null = the person shown uses no pump.</summary>
    public Act? SetChange { get; private init; }
    public PumpPartLine? SetDays { get; private init; }
    public ValueList<PanelTile> Tiles { get; private init; } = [];
    /// <summary>Whose glucose it is, or where it comes from; null = nobody and nothing yet.</summary>
    public string? Whose { get; private init; }
    /// <summary>How the readings come now; null = nothing says so.</summary>
    public PathBadge? Path { get; private init; }

    /// <param name="go">Opens a page of the window.</param>
    /// <param name="custom">Opens the field for a typed length of <i>Mute all</i>.</param>
    public static PanelContent Of(
        AppModel model, DateTimeOffset now, Action<PageId, string?> go, Action addTreatment, Action logSetChange,
        Action custom)
    {
        var cant = AddTreatmentAvailability.Of(model).Reason is { } reason ? new Greyed(reason) : null;
        var changes = model.LogsSetChanges;
        return new PanelContent
        {
            MadeUp = model.Plan.Mode is LaunchMode.Fixture,
            Add = new Act(L10n.T("Add treatment"), addTreatment) { Greyed = cant },
            SetChange = !changes ? null : new Act(L10n.T("Log set change"), logSetChange)
            {
                Hint = L10n.T("Logs a set change now and opens it, to correct or delete it"),
                Greyed = cant,
            },
            SetDays = changes ? model.SetBadge : null,
            Tiles = MakeTiles(model, now, go, custom),
            Whose = model.FollowsSource ? model.Link.IsFollowing ? model.LinkName ?? L10n.T("this person") : null
                : model.SourceKind is { } kind ? SourceChoiceModel.Title(kind) : null,
            Path = model.Path is { } path ? new PathBadge(path) : null,
        };
    }

    static ValueList<PanelTile> MakeTiles(
        AppModel model, DateTimeOffset now, Action<PageId, string?> go, Action custom)
    {
        var muted = model.Alerts?.Ui.MuteAllUntil != null;
        List<PanelTile> tiles =
        [
            new("\uE7ED", new Act(muted ? L10n.T("Muted") : L10n.T("Mute all"), () => { })
            {
                Spoken = L10n.T("Mute all alerts"), Menu = MuteMenu(model, now, custom),
                Greyed = Greyed.Unless(model.Alerts != null, L10n.T("This version can't alert yet")),
            }),
            new("\uE8FD", new Act(L10n.T("Treatments"), () => go(PageId.Treatments, null))),
            new("\uE9D2", new Act(L10n.T("Report"), () => go(PageId.Report, null))),
        ];
        if (model.PumpLinked) tiles.Add(new("\uEB42", new Act(L10n.T("Pump"), () => go(PageId.Pump, null))));
        return [.. tiles];
    }

    /// <summary>Mute all's lengths, <i>Unmute</i> first while it is on.</summary>
    static ValueList<Act?> MuteMenu(AppModel model, DateTimeOffset now, Action custom)
    {
        var lengths = MuteAllLengths.Of(now, model.Ask, custom);
        return model.Alerts?.Ui.MuteAllUntil is null ? lengths
            : [new Act(L10n.T("Unmute"), () => model.Ask(new AlertAction.UnmuteAll())), null, .. lengths];
    }
}

/// <summary>How the readings come now (the owner, 2026-11-15: "know if the connection is through nearby Bluetooth or
/// internet"): a symbol and a word per path, never colour alone.</summary>
sealed record PathBadge(PathNow Now)
{
    public string Glyph => Now.Path switch
    {
        LinkPath.Nearby => "\uE702",   // Bluetooth
        LinkPath.Internet => "\uE774", // a globe
        _ => "\uF384",                 // a crossed-out network
    };

    public string Word => Now.Path switch
    {
        LinkPath.Nearby => L10n.T("Nearby"),
        LinkPath.Internet => Now.Site ?? L10n.T("Internet"),
        _ => L10n.T("Offline"),
    };

    /// <summary>What it means, in the tooltip and for Narrator.</summary>
    public string Help => Now switch
    {
        { Path: LinkPath.Nearby } => L10n.T("Readings come over Bluetooth from their phone nearby"),
        { Path: LinkPath.Internet, Site: { } site } => L10n.F($"Readings come from {site} over the internet"),
        { Path: LinkPath.Internet } => L10n.T("Readings come over the internet"),
        _ => L10n.T("No connection: new readings can't arrive"),
    };
}
