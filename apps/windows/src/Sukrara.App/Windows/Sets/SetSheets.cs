// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>A set of the catalogue she uses: how many days it lasts her (its maker's, or her own), what kind it is and
/// the pumps it fits. Its days count at once, also for the one she wears: the line under them says the day it is due
/// then. </summary>
static class SetSheet
{
    /// <summary>Its form; null = it isn't on her list any more (another window took it out).</summary>
    /// <param name="removed">It left the list: the dialog closes.</param>
    public static SettingsForm? Form(InfusionSetModel sets, string id, Action removed)
    {
        if (PumpSets.Set(id) is not { } known || sets.Mine.FirstOrDefault(s => s.Id == id) is not { } set) return null;
        return new SettingsForm(
        [
            new SettingsSection(
            [
                SetDays.Row(
                    set.Days, days => MainActor.Start(() => sets.Put(new MySet(id, days))),
                    days => SetDays.Under(days, known.Days, sets.Worn, id, sets)),
                new TextRow(L10n.T("Type")) { Value = SetWords.Type(known.Kind) },
                new TextRow(L10n.T("Pumps it fits")) { Value = SetWords.Pumps(known.Pumps) },
            ]) { Id = "set" },
            Remove(sets, id, removed),
        ]);
    }

    /// <summary><i>Remove from my sets</i>, with what stays.</summary>
    public static SettingsSection Remove(InfusionSetModel sets, string id, Action removed) => new([])
    {
        Id = "remove",
        Footer = L10n.T("The changes you logged with it stay"),
        Buttons =
        [
            new Act(L10n.T("Remove from my sets"), () =>
            {
                MainActor.Start(() => sets.Remove(id));
                removed();
            }) { Destructive = true },
        ],
    };
}

/// <summary><i>Days it lasts</i>.</summary>
static class SetDays
{
    public static NumberRow Row(int days, Action<int> set, Func<int, string> under) =>
        new(L10n.T("Days it lasts"), SettingsSpec.SetDays, days, v => set(Num.Int(v))) { Span = v => under(Num.Int(v)) };

    /// <summary>The lines under it: what its maker says, then the day it is due while she wears it.</summary>
    /// <param name="maker">The maker's days; null = a custom set's, nobody says them.</param>
    /// <param name="worn">The set she wears; null = none is known, or its days don't count yet.</param>
    public static string Under(int days, int? maker, PumpPart? worn, string? id, InfusionSetModel sets)
    {
        string says;
        if (maker is not { } its) says = L10n.T("Then it is time to change it");
        else if (its == days) says = L10n.T("What its maker says. Change it if yours lasts less");
        else
        {
            var length = SetTypeLook.Days(its);
            says = L10n.F($"Its maker says {length}");
        }
        if (id == null || worn?.Type != id || sets.Due(worn with { LifeDays = days }) is not { } due) return says;
        var day = SetChangeText.Day(due);
        return $"{says}\n{L10n.F($"The one you wear is due on {day}")}";
    }
}

/// <summary><i>Custom set</i>: a set the list doesn't have, by its name, how many days it lasts and the drawing most
/// like it. One she added before opens here too, to change or remove it.</summary>
/// <param name="set">null = a new one.</param>
sealed class CustomSetDraft(MySet? set)
{
    public event Action? Changed;

    public MySet? Set { get; } = set;
    public string Name { get; private set; } = set?.Name ?? "";
    public int Days { get; private set; } = set?.Days ?? (int)SettingsSpec.SetDays.Default;
    public string Look { get; private set; } = set?.Look ?? SetCatalog.CustomLooks[0];
    /// <summary>Its days as typed: <i>Save</i> waits for a wrong number.</summary>
    NumberDraft Numbers => field ??= new NumberDraft(() => Changed?.Invoke());

    /// <summary>Whether a name still fits (a longer one is refused as it is typed).</summary>
    public static bool Fits(string name) => PumpSets.Prefix(name, SetConfig.NameMax) == name;

    public void Type(string name)
    {
        Name = PumpSets.Prefix(name, SetConfig.NameMax);
        Changed?.Invoke();
    }

    public void Pick(string look)
    {
        Look = look;
        Changed?.Invoke();
    }

    /// <summary>What is under the name: its days, and the way to take one of hers off the list.</summary>
    public SettingsForm Form(InfusionSetModel sets, Action removed) => new(
    [
        new SettingsSection(
        [
            SetDays.Row(Days, days =>
            {
                Days = days;
                Changed?.Invoke();
            }, days => SetDays.Under(
                // what is typed here counts with *Save*
                days, maker: null, Set?.Days == days ? sets.Worn : null, Set?.Id, sets)) with { Draft = Numbers },
        ]) { Id = "days" },
        .. Set is { } hers ? [SetSheet.Remove(sets, hers.Id, removed)] : Array.Empty<SettingsSection>(),
    ]);

    public Greyed? Greyed => Greyed.Unless(Name.Trim().Length > 0, L10n.T("Type a name")) ?? Numbers.Greyed;

    /// <summary>The set as <i>Save</i> puts it on her list.</summary>
    public MySet Saved => new(Set?.Id ?? PumpSets.NewCustomId(), Days, Name.Trim(), Look);
}

/// <summary><i>Add infusion set</i>: the pump's sets first, then every other brand's, all in one list to search; a
/// click adds one, another takes it out. Ended ones only by the search.</summary>
static class AddSetList
{
    /// <summary>A set in the list: its drawing, its name, its days and kind, and whether it is hers.</summary>
    /// <param name="Of">The catalogue's; null = one of her custom ones, there until a click takes it out.</param>
    public sealed record Line(string Id, string Title, string Detail, bool Added, Picture? Picture, CatalogSet? Of);

    /// <param name="Title">null = the search's.</param>
    public sealed record Group(string? Title, ValueList<Line> Lines);

    /// <summary>What the list shows for <paramref name="query"/>; an empty one shows it all. No group = nothing
    /// matches. </summary>
    public static ValueList<Group> Of(InfusionSetModel sets, string query)
    {
        var mine = sets.Mine;
        if (query.Trim().Length > 0)
        {
            var found = PumpSets.Search(query);
            return found.Count == 0 ? [] : [new Group(null, [.. found.Select(s => Known(s, mine, brand: true))])];
        }
        var groups = new List<Group>();
        var own = mine.Where(s => PumpSets.IsCustom(s.Id)).ToList();
        if (own.Count > 0) groups.Add(new Group(L10n.T("Custom sets"), [.. own.Select(s => Own(s, mine))]));
        var model = sets.PumpModel;
        var hers = PumpSets.ForPump(model);
        if (hers.Count > 0)
        {
            var pump = SetCatalog.Pumps.TryGetValue(model!, out var name) ? name : L10n.T("Pump");
            groups.Add(new Group(L10n.F($"For your {pump}"), [.. hers.Select(s => Known(s, mine))]));
        }
        groups.AddRange(PumpSets.Brands(model).Select(b => new Group(b.Brand, [.. b.Sets.Select(s => Known(s, mine))])));
        return [.. groups];
    }

    static Line Known(CatalogSet set, ValueList<MySet> mine, bool brand = false)
    {
        var kind = set.Status == SetStatus.Ended ? L10n.T("no longer sold") : SetWords.Kind(set.Kind);
        string[] said = [.. brand ? [set.Brand] : Array.Empty<string>(), SetTypeLook.Days(set.Days), kind];
        return new Line(
            set.Id, set.Name, string.Join(" · ", said), mine.Any(s => s.Id == set.Id), SetTypeLook.Picture(set.Id, mine),
            set);
    }

    static Line Own(MySet set, ValueList<MySet> mine) => new(
        set.Id, SetTypeLook.Name(set.Id, mine), SetTypeLook.Days(set.Days), Added: true, SetTypeLook.Picture(set.Id, mine),
        Of: null);
}
