// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Settings › Infusion set (#315; InfusionSetPane.swift; Android's the same, but for the reminders, which its phone
/// rings): the set she wears, its days left and <i>Log change…</i>, the last change, <i>My infusion sets</i> and its time left
/// on the graph. It works with any pump, also one Sukrara can't read. Without a pump it is greyed below the way to one;
/// following someone, what is on their phone is.</summary>
static class InfusionSetPane
{
    /// <summary>The set drawn where none is known yet.</summary>
    const string Pictured = "minimed-extended";

    /// <summary>Empty where no sets are kept (a render or a test without the app).</summary>
    public static SettingsForm Form(SettingsHost host) =>
        host.Sets is { } sets ? new SettingsForm([.. Sections(host.Model, sets)]) : new SettingsForm([]);

    static IEnumerable<SettingsSection> Sections(SettingsModel model, InfusionSetModel sets)
    {
        var needsPump = Greyed.Unless(model.HasPump, L10n.T("Needs an insulin pump"));
        if (needsPump != null)
            foreach (var section in SharedSections.ChoosePump(model)) yield return section;
        yield return Worn(sets, needsPump);
        yield return Mine(sets, needsPump);
        yield return new SettingsSection(
        [
            new PageRow(L10n.T("Time left"), () => model.Open(new SettingsPage.Part(GraphPart.Set)))
            {
                Detail = GraphPart.Set.Detail, Value = NumberSettingRow.OnOff(model.Shows(GraphPart.Set)),
                Picture = new RowPicture.TimeLeft(PartKind.Site), Greyed = needsPump, Says = false,
            },
        ])
        { Title = L10n.T("On the graph") };
    }

    // MARK: the set she wears

    static SettingsSection Worn(InfusionSetModel sets, Greyed? needsPump)
    {
        var worn = needsPump is null ? sets.Worn : null;
        var first = needsPump is null && !sets.Theirs && sets.Mine.Count == 0 && worn?.LifeDays is null;
        return new SettingsSection(
        [
            first ? NoSetsYet(sets) : Header(sets, worn, needsPump),
            .. worn is null ? Array.Empty<SettingsRow>() : [LastChange(sets, worn)],
        ])
        {
            Id = "worn",
            Footer = worn != null || needsPump is null && sets.Mine.Count > 0
                ? L10n.T("The reminders to change it come from Sukrara on an Android phone.") : null,
        };
    }

    /// <summary>Its name, <i>5 days left</i> with the graph's <i>Time left</i> icon and colour, <i>Change it on Mon 21 Dec</i>,
    /// and <i>Log change…</i>; without a pump, what would be here.</summary>
    static WornRow Header(InfusionSetModel sets, PumpPart? worn, Greyed? needsPump)
    {
        var mine = sets.Mine;
        var left = worn is null ? null : sets.Left(worn);
        var level = left is { } n ? PumpDays.Level(n) : CareLevel.Ok;
        var shown = worn is null ? mine.FirstOrDefault()?.Id : worn.Type;
        var pod = worn?.Look == SiteLook.Pod;
        var drawing = SetTypeLook.Picture(shown, mine) ?? (worn is null ? SetTypeLook.Picture(Pictured, []) : null);
        return new WornRow(
            worn is null && shown is null ? L10n.T("Your infusion set") : SetTypeLook.Name(shown, mine))
        {
            Id = "worn",
            // one she wears that nobody can name: the card's own icon, never a guess
            Picture = drawing is null
                ? new RowPicture.SetGlyph(pod, CareLevel.Ok, WornRow.Side) : new RowPicture.Drawing(drawing, WornRow.Side),
            State = left is { } days ? SetWords.Sentence(SetWords.Left(days))
                : needsPump != null ? L10n.T("The days it has left")
                : worn is null ? L10n.T("No set change logged yet") : null,
            StateIcon = left != null || needsPump != null ? new RowPicture.SetGlyph(pod, level) : null,
            Level = level,
            Detail = worn is null ? null : Due(sets, worn, left),
            Button = new Act(L10n.T("Log change…"), sets.LogChange)
            {
                Greyed = sets.LogBlocked is { } why ? new Greyed(why) : null,
            },
            Greyed = needsPump,
            Says = false,
        };
    }

    /// <summary>No set added yet: what adding one is good for, and the way to it.</summary>
    static WornRow NoSetsYet(InfusionSetModel sets) => new(L10n.T("No infusion sets yet"))
    {
        Id = "worn",
        Picture = SetTypeLook.Picture(Pictured, []) is { } drawing ? new RowPicture.Drawing(drawing, WornRow.Side) : null,
        Detail = L10n.T("Sukrara counts the days of the ones you use."),
        Button = Add(sets, null),
    };

    static string? Due(InfusionSetModel sets, PumpPart worn, int? left)
    {
        // due today: the state says it
        if (left is null or 0 || sets.Due(worn) is not { } due) return null;
        var day = SetChangeText.Day(due);
        return left < 0 ? L10n.F($"It was due on {day}") : L10n.F($"Change it on {day}");
    }

    /// <summary>When the set went in, and who says so; <i>Edit…</i> corrects the entry where this PC may.</summary>
    static TextRow LastChange(InfusionSetModel sets, PumpPart worn)
    {
        var at = $"{Clock.NamedDay(DateOnly.FromDateTime(TimeZoneInfo.Local.LocalTime(worn.Start)))}, "
            + Clock.Time(DateTimeOffset.FromUnixTimeSeconds(worn.Start));
        return new TextRow(L10n.T("Last change"))
        {
            Value = worn.By == PartBy.Pump ? L10n.F($"{at} · from the pump") : at,
            Buttons = sets.Last is { } last
                ? [new Act(L10n.T("Edit…"), () => sets.EditChange(last)) { Spoken = L10n.T("Edit set change") }] : [],
        };
    }

    // MARK: her list

    /// <summary><i>My infusion sets</i>: the ones she uses with their drawings, the one she wears marked <i>In use</i>.
    /// </summary>
    static SettingsSection Mine(InfusionSetModel sets, Greyed? needsPump)
    {
        var mine = sets.Mine;
        var theirs = Greyed.Theirs(sets.Theirs);
        var greyed = needsPump ?? theirs;
        return new SettingsSection(
        [
            .. mine.Select(s => Row(sets, s, mine, greyed)),
            .. sets.Removed is { } removed ? [Undo(sets, removed)] : Array.Empty<SettingsRow>(),
        ])
        {
            Title = L10n.T("My infusion sets"),
            Greyed = needsPump is null ? theirs : null,
            Footer = mine.Count == 0 ? L10n.T("The ones you use, from a list with pictures")
                : L10n.T("A new change starts with the set you used last. You can pick another one there."),
            Buttons = [Add(sets, greyed)],
        };
    }

    static Act Add(InfusionSetModel sets, Greyed? greyed) =>
        new(L10n.T("Add infusion set…"), () => sets.Asked = new InfusionSetModel.Sheet.Add()) { Greyed = greyed };

    static TextRow Row(InfusionSetModel sets, MySet set, ValueList<MySet> mine, Greyed? greyed)
    {
        var name = SetTypeLook.Name(set.Id, mine);
        var known = PumpSets.Set(set.Id);
        return new TextRow(name)
        {
            Id = set.Id,
            Detail = $"{known?.Brand ?? L10n.T("Custom set")} · {SetTypeLook.Days(set.Days)}",
            Picture = SetTypeLook.Picture(set.Id, mine) is { } drawing ? new RowPicture.Drawing(drawing) : null,
            Value = set.Id == sets.Worn?.Type ? L10n.T("In use") : null,
            Buttons =
            [
                new Act(L10n.T("Details…"), () => sets.Asked = known is null
                    ? new InfusionSetModel.Sheet.Custom(set) : new InfusionSetModel.Sheet.Known(set.Id))
                {
                    Spoken = L10n.F($"{name} details"),
                },
            ],
            Greyed = greyed,
            Says = false,
            Settings = ["pump.sets"],
        };
    }

    /// <summary>What was just taken off the list, until the list changes again.</summary>
    static TextRow Undo(InfusionSetModel sets, string name) => new(L10n.F($"{name} removed from My infusion sets"))
    {
        Id = "undo",
        Buttons = [new Act(L10n.T("Undo"), sets.UndoRemove)],
    };
}
