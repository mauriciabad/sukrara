// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Settings › Insulin pump (#315; PumpPane.swift; Android's the same): which pump she wears
/// (<see cref="PumpHeader"/>), what she looks after (the infusion set, the reservoir, the battery, each opening its own page)
/// and her names for its modes. Without a pump, or while its data doesn't come, the top says so with the way on, and the rest
/// is greyed below it. How the pump looks on the card is in Metrics and Graph, its active insulin on the taskbar in Taskbar.
/// </summary>
static class PumpPane
{
    public static SettingsForm Form(SettingsHost host)
    {
        var model = host.Model;
        var needs = model.PumpNeeds;
        // old numbers aren't what is left now
        var parts = model.PumpState().Link(host.NowS) == PumpLink.Fresh ? host.CardPump?.Parts : null;
        string? Left(PartKind kind) => PumpPaneText.Left(parts?.FirstOrDefault(p => p.Kind == kind));
        var names = new SettingsPage.ModeNames();
        return new SettingsForm(
        [
            .. SharedSections.SettingsFrom(model),
            new SettingsSection(
            [
                PumpHeader.Row(host),
                // the set also counts while the pump's data doesn't come
                new PageRow(SettingsPane.InfusionSet.Title, () => model.Go(SettingsPane.InfusionSet))
                {
                    Detail = (model.HasPump ? host.Sets?.Summary : null) ?? L10n.T("Its days and your sets"),
                    Picture = new RowPicture.TimeLeft(PartKind.Site), Greyed = model.HasPump ? null : needs, Says = false,
                },
                Part(model, PartKind.Insulin, GraphPart.Reservoir, Left(PartKind.Insulin) ?? L10n.T("How much insulin is left")),
                Part(model, PartKind.Battery, GraphPart.Battery, Left(PartKind.Battery) ?? L10n.T("How much charge is left")),
            ]) { Id = "pump" },
            new SettingsSection(
            [
                new PageRow(names.Title, () => model.Open(names))
                {
                    Detail = ModeNamesPage.Summary(host), Picture = new RowPicture.Pane(PaneIcon.Label), Greyed = needs,
                    Says = false,
                },
            ]) { Id = "modes" },
        ]);
    }

    /// <summary>The reservoir or the battery, with what is left, else what the row is.</summary>
    static PageRow Part(SettingsModel model, PartKind kind, GraphPart part, string detail)
    {
        var needs = model.PumpNeeds;
        // a pump that never sends it; one that does and didn't now keeps what the row is
        var sent = model.PumpState().Source is not { } source || PumpNamedMode.Parts(source.Id).Contains(kind);
        return new PageRow(part.RowTitle, () => model.Open(new SettingsPage.Part(part)))
        {
            Detail = detail,
            Picture = new RowPicture.TimeLeft(kind),
            Greyed = needs ?? Greyed.Unless(sent, L10n.T("Your pump doesn't send this")),
            Says = needs is null,
        };
    }
}
