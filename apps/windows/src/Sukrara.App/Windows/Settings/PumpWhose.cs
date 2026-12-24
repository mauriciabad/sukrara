// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The words of the one question about a pump (PumpWhose.swift; docs/44 "Whose pump"; Android
/// <c>WhosePumpDialog</c>): by the name of the person whose glucose shows, else by the site it comes from, else as <i>Is it the
/// same person?</i>. A computer doesn't ask whose the glucose is, so it never says <i>yours</i>.</summary>
sealed record PumpQuestion(string Title, string Text, string Same, string Another)
{
    public PumpQuestion(AccountPump pump) : this("", "", "", L10n.T("Someone else's"))
    {
        var follows = pump.Follows is { } whom ? L10n.F($"This EasyView account follows {whom}.")
            : L10n.T("This EasyView account follows someone.");
        string rule;
        if (pump.ShownName is { } name)
        {
            (Title, Same) = (L10n.F($"Is this {name}'s pump?"), L10n.F($"It's {name}'s"));
            rule = L10n.F($"The pump shows beside {name}'s glucose only if it's the same person's: another person's active insulin would be dangerous.");
        }
        else
        {
            (Title, Same) = (L10n.T("Is it the same person?"), L10n.T("Same person"));
            rule = pump.Site is { } site
                ? L10n.F($"The pump shows beside the glucose from {site} only if it's the same person's: another person's active insulin would be dangerous.")
                : L10n.T("The pump shows beside the glucose only if it's the same person's: another person's active insulin would be dangerous.");
        }
        Text = $"{follows} {rule}";
    }

    /// <summary><i>Ana's</i>, <i>Someone else's</i>: the <i>Whose pump</i> row's value.</summary>
    public static string Value(AccountPump pump) => pump.Said switch
    {
        true => pump.ShownName is { } name ? L10n.F($"{name}'s") : L10n.T("Same person"),
        false => L10n.T("Someone else's"),
        _ => pump.Asks ? L10n.T("Not said yet") : L10n.T("Not known"),
    };
}

/// <summary>On the pump's own page (Android <c>WhosePumpGroup</c>): <i>Not shown</i> with the whole reason while it isn't, then
/// <i>Whose pump</i>, which asks any time. Nobody signed in: nothing to ask about yet.</summary>
static class PumpWhose
{
    public static SettingsSection Section(SourceSettings all)
    {
        var now = all.App.SourceNow;
        if (now.Account is not { } pump)
            return new([])
            {
                Id = "whose",
                Intro = L10n.T("Sukrara reads it from its EasyView account, and asks whose pump it is before it shows."),
            };
        return new(
        [
            .. now.Held != null
                ? [new NoticeRow(new(L10n.T("Not shown"), Reason(pump, now.Kind), NoticeTone.Note)) { Id = "held" }]
                : Array.Empty<SettingsRow>(),
            new TextRow(L10n.T("Whose pump"))
            {
                Value = PumpQuestion.Value(pump), Picture = new RowPicture.Glyph(SourceStatuses.Someone),
                Settings = ["source.pumpWhose"],
                Buttons =
                [
                    new Act(pump.Said is null ? L10n.T("Answer…") : L10n.T("Change…"), () => all.AskWhosePump(pump))
                    {
                        Greyed = Greyed.Unless(pump.Shown != null, L10n.T("Sukrara can't tell whose glucose this PC shows")),
                    },
                ],
            },
        ])
        { Id = "whose" };
    }

    /// <summary>Why the pump doesn't show, whole.</summary>
    public static string Reason(AccountPump pump, SourceKind? kind) =>
        pump.Shown is null
            ? kind == SourceKind.LanJuggluco
                ? L10n.T("Juggluco on this network doesn't say whose glucose it sends, so Sukrara can't tell if this pump is that person's. Another person's active insulin would be dangerous.")
                : L10n.T("This PC shows nobody's glucose yet. Once it does, Sukrara asks if this is their pump.")
        : pump.Said == false
            ? L10n.T("You said it's someone else's: another person's active insulin beside this glucose would be dangerous.")
            : L10n.T("An EasyView account follows someone. Until you say if that's the person whose glucose you see, this pump doesn't show: another person's active insulin would be dangerous.");
}
