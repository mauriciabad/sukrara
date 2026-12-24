// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG // over the made-up person of the debug builds
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Settings › Infusion set (#315): her list, the set she wears and its words.</summary>
public class InfusionSetPaneTests
{
    static readonly MySet extended = new("minimed-extended", 7);
    static readonly CatalogSet sureT = PumpSets.Set("minimed-sure-t")!;

    sealed class World
    {
        readonly FixtureWorld person;

        public World(string? pump = null)
        {
            person = new FixtureWorld(pump);
            Sets = new InfusionSetModel(App, Treatments, Store, person.Clock);
        }

        public FixtureModel App => person.App;
        public TreatmentsModel Treatments => person.Treatments;
        public InMemorySettingsStore Store => person.Store;
        public InfusionSetModel Sets { get; }
        public string[] Ids => [.. Sets.Mine.Select(s => s.Id)];
    }

    [Fact]
    public Task HerListKeepsItsOrderAndComesBackWithUndo() => MainThread.Run(async () =>
    {
        var w = new World();
        await w.Sets.Put(extended);
        await w.Sets.Toggle(sureT);
        Assert.Equal(["minimed-extended", "minimed-sure-t"], w.Ids);
        Assert.Equal(w.Sets.Mine, w.Store.SetConfig.Sets);
        // her own days, in the same place
        await w.Sets.Put(extended with { Days = 6 });
        Assert.Equal(extended with { Days = 6 }, w.Sets.Mine[0]);
        await w.Sets.Remove(extended.Id);
        Assert.Equal(["minimed-sure-t"], w.Ids);
        w.Sets.UndoRemove();
        Assert.Equal(["minimed-extended", "minimed-sure-t"], w.Ids);
        Assert.Null(w.Sets.Removed);
        // a second click on a set of the list takes it out
        await w.Sets.Toggle(sureT);
        Assert.Equal(["minimed-extended"], w.Ids);
        // another change ends the offer: taking it back now would lose that one
        await w.Sets.Put(new MySet("own-1a2b3c4d", 4, "The blue one", "pod"));
        w.Sets.UndoRemove();
        Assert.Equal(["minimed-extended", "own-1a2b3c4d"], w.Ids);
    });

    /// <summary><i>Days it lasts</i> of the set she wears is also its change's: its due day moves on every
    /// device.</summary>
    [Fact]
    public Task TheWornSetsDaysAreItsChangesToo() => MainThread.Run(async () =>
    {
        var w = new World();
        Assert.True(w.Sets.Worn is { Type: "minimed-extended", LifeDays: 7 } && w.Sets.Last?.Id == "fixture-site");
        await w.Sets.Put(extended);
        await w.Sets.Put(extended with { Days = 5 });
        w.App.Sync(w.Treatments);
        Assert.True(w.Sets.Worn is { LifeDays: 5 } worn && w.Sets.Left(worn) == 2);
        Assert.Equal("Extended · 2 days left", w.Sets.Summary);
        // off her list and on it again: the days it was logged with
        await w.Sets.Remove(extended.Id);
        Assert.Equal(5, w.Sets.Worn?.LifeDays);
        await w.Sets.Put(extended);
        Assert.Equal(5, w.Sets.Mine[0].Days);
    });

    /// <summary>The pump's sets first, then every other brand's; an ended one only by the search.</summary>
    [Fact]
    public Task TheListOffersThePumpsSetsFirst() => MainThread.Run(async () =>
    {
        var w = new World("auto");
        var model = w.Sets.PumpModel;
        var all = AddSetList.Of(w.Sets, " ");
        Assert.Equal($"For your {SetCatalog.Pumps[model!]}", all[0].Title);
        Assert.Equal(PumpSets.ForPump(model).Select(s => s.Id), all[0].Lines.Select(l => l.Id));
        Assert.All(all.SelectMany(g => g.Lines), l => Assert.True(l is { Added: false, Picture: not null, Of: not null }));
        await w.Sets.Put(new MySet("own-1a2b3c4d", 4, "The blue one", "pod"));
        await w.Sets.Toggle(sureT);
        all = AddSetList.Of(w.Sets, "");
        Assert.True(all[0] is { Title: "Custom sets", Lines: [{ Title: "The blue one", Detail: "4 days", Added: true }] });
        Assert.Contains(all.SelectMany(g => g.Lines), l => l is { Id: "minimed-sure-t", Added: true });
        var ended = Assert.Single(AddSetList.Of(w.Sets, "tenderlink"));
        Assert.True(ended is { Title: null, Lines: [{ Detail: "Accu-Chek · 3 days · no longer sold" }] });
        Assert.Empty(AddSetList.Of(w.Sets, "nothing like this"));
    });

    /// <summary>A set's sheet: its days count at once, its maker's words and the day the worn one is due follow them.
    /// </summary>
    [Fact]
    public Task ASetsSheet() => MainThread.Run(async () =>
    {
        var w = new World();
        await w.Sets.Put(extended);
        var removed = 0;
        SettingsForm? Form() => SetSheet.Form(w.Sets, extended.Id, () => removed++);
        var days = Assert.IsType<NumberRow>(Form()!.Sections[0].Rows[0]);
        var due = SetChangeText.Day(w.Sets.Due(w.Sets.Worn!)!.Value);
        Assert.Equal(
            $"What its maker says. Change it if yours lasts less\nThe one you wear is due on {due}", days.Span!(7));
        Assert.StartsWith("Its maker says 7 days\n", days.Span(5));
        days.Set(5);
        await MainThread.Until(() => w.Sets.Mine[0].Days == 5);
        Assert.Equal(5, ((NumberRow)Form()!.Sections[0].Rows[0]).Number);
        Form()!.Sections[1].Buttons[0].Do();
        await MainThread.Until(() => w.Sets.Mine.Count == 0);
        Assert.Equal(1, removed);
        Assert.Null(Form());
    });

    [Fact]
    public Task ACustomSetNeedsAName() => MainThread.Run(() =>
    {
        var w = new World();
        var draft = new CustomSetDraft(null);
        Assert.Equal("Type a name", draft.Greyed?.Reason);
        Assert.False(CustomSetDraft.Fits(new string('é', 41)));
        draft.Type("  My set ");
        ((NumberRow)draft.Form(w.Sets, () => { }).Sections[0].Rows[0]).Set(4);
        draft.Pick("grip");
        Assert.True(draft.Greyed == null && draft.Saved is { Name: "My set", Days: 4, Look: "grip" });
        Assert.True(PumpSets.IsCustom(draft.Saved.Id));
        Assert.Single(draft.Form(w.Sets, () => { }).Sections); // a new one has nothing to be removed from
        var hers = new MySet("own-1a2b3c4d", 4, "The blue one", "pod");
        Assert.Equal(hers, new CustomSetDraft(hers).Saved);
    });

    // MARK: the page

    static void UsesTandem(SettingsStoring store) => store.Set(PumpSystem.Tandem.RawValue, WindowsSettings.SourcePump);

    static SettingsSection Of(PumpSettings page, string id) =>
        InfusionSetPane.Form(page.Host).Sections.Single(s => s.Id == id);

    /// <summary>With a pump Sukrara can't read: the set she wears, its days, and the way to log a change.</summary>
    [Fact]
    public Task TheSetSheWears() => MainThread.Run(() =>
    {
        var page = new PumpSettings(settings: UsesTandem);
        var worn = Of(page, "worn");
        var top = Assert.IsType<WornRow>(worn.Rows[0]);
        var due = SetChangeText.Day(page.Sets.Due(page.Sets.Worn!)!.Value);
        Assert.Equal(("Extended", "4 days left", $"Change it on {due}"), (top.Title, top.State, top.Detail));
        Assert.Equal(CareLevel.Ok, top.Level);
        Assert.True(top is { Greyed: null, Button: { Title: "Log change…", Greyed: null } });
        top.Button!.Do();
        var last = Assert.IsType<TextRow>(worn.Rows[1]);
        Assert.Single(last.Buttons).Do();
        Assert.Equal(["log", "fixture-site"], page.Asked);
        // late: the card's colour, and the day it was
        page.Person.Clock.Advance(6 * 86_400);
        top = (WornRow)Of(page, "worn").Rows[0];
        Assert.Equal(("2 days late", CareLevel.Error, $"It was due on {due}"), (top.State, top.Level, top.Detail));
        page.Person.Clock.Advance(-2 * 86_400);
        top = (WornRow)Of(page, "worn").Rows[0];
        Assert.Equal(("Change today", CareLevel.Warning, null), (top.State, top.Level, top.Detail));
    });

    /// <summary>Her list: a set opens its sheet, one taken off can be put back, and the empty list says what it is
    /// for.</summary>
    [Fact]
    public Task HerListOnThePage() => MainThread.Run(async () =>
    {
        var page = new PumpSettings(settings: UsesTandem);
        var list = Of(page, "My infusion sets");
        Assert.True(list is { Rows.Count: 0, Footer: "The ones you use, from a list with pictures", Greyed: null });
        list.Buttons.Single().Do();
        Assert.IsType<InfusionSetModel.Sheet.Add>(page.Sets.Asked);
        await page.Sets.Put(extended);
        await page.Sets.Put(new MySet("own-1a2b3c4d", 4, "The blue one", "pod"));
        var rows = Of(page, "My infusion sets").Rows.Cast<TextRow>().ToList();
        Assert.Equal([("Extended", "MiniMed · 7 days", "In use"), ("The blue one", "Custom set · 4 days", null)],
            rows.Select(r => (r.Title, r.Detail, r.Value)));
        Assert.Equal("Extended details", rows[0].Buttons.Single().Spoken);
        rows[0].Buttons.Single().Do();
        Assert.Equal(new InfusionSetModel.Sheet.Known(extended.Id), page.Sets.Asked);
        rows[1].Buttons.Single().Do();
        Assert.Equal(new InfusionSetModel.Sheet.Custom(page.Sets.Mine[1]), page.Sets.Asked);
        await page.Sets.Remove("own-1a2b3c4d");
        var undo = Assert.IsType<TextRow>(Of(page, "My infusion sets").Rows[^1]);
        Assert.Equal("The blue one removed from My infusion sets", undo.Title);
        undo.Buttons.Single().Do();
        Assert.Equal(["Extended", "The blue one"], Of(page, "My infusion sets").Rows.Select(r => r.Title));
    });

    /// <summary>Without a pump everything stays in its place, greyed under the way to one.</summary>
    [Fact]
    public Task WithoutAPumpItWaitsForOne() => MainThread.Run(() =>
    {
        var form = InfusionSetPane.Form(new PumpSettings().Host);
        Assert.Equal(["choose-pump", "worn", "My infusion sets", "On the graph"], form.Sections.Select(s => s.Id));
        var top = Assert.IsType<WornRow>(form.Sections[1].Rows.Single());
        Assert.Equal(("Your infusion set", "The days it has left"), (top.Title, top.State));
        Assert.All(
            new[] { top.Greyed, form.Sections[2].Buttons.Single().Greyed, form.Sections[3].Rows.Single().Greyed },
            g => Assert.Equal("Needs an insulin pump", g?.Reason));
    });

    /// <summary><i>Add a set…</i> of the Add treatment window opens the page with the catalogue over it.</summary>
    [Fact]
    public Task AddASetLandsOnTheList() => MainThread.Run(() =>
    {
        var person = new FixtureWorld("auto");
        var opened = new Opened();
        var windows = new WindowCoordinator(person.App, opened);
        opened.Settings = windows.Settings;
        windows.AddTreatment.OpenSetChange();
        var quick = opened.Form!.Quick!;
        Assert.True(quick.Now().Adds);
        quick.AddSet();
        Assert.Equal(SettingsPane.InfusionSet, windows.Settings.Pane);
        Assert.IsType<InfusionSetModel.Sheet.Add>(windows.Sets.Asked);
    });

    /// <summary>The windows, as far as this page goes.</summary>
    sealed class Opened : WindowOpening
    {
        public SettingsModel? Settings { get; set; }
        public AddTreatmentForm? Form { get; private set; }

        public void Go(PageId page, string? where = null)
        {
            if (page == PageId.Settings && where != null) Settings!.Go(where);
        }

        public void OpenPanel() { }
        public void Show(AddTreatmentForm form) => Form = form;
        public void CloseAddTreatment() => Form = null;
        public void OpenFollow() { }
    }

    /// <summary>The Insulin pump page's row, and the words of the days left.</summary>
    [Fact]
    public void TheDaysLeftInWords()
    {
        Assert.Equal(
            ["5 days left", "1 day left", "change today", "1 day late", "2 days late"],
            new[] { 5, 1, 0, -1, -2 }.Select(SetWords.Left));
        Assert.Equal("Change today", SetWords.Sentence(SetWords.Left(0)));
        Assert.Equal(
            "MiniMed 780G, Flex, 770G, twiist", SetWords.Pumps(["minimed_780g", "minimed_flex", "minimed_770g", "twiist"]));
    }

    /// <summary>Every kind and every custom look has its words.</summary>
    [Fact]
    public void EveryKindAndLookIsNamed()
    {
        Assert.All(SetKind.AllCases, k => Assert.True(SetWords.Kind(k).Length > 0 && SetWords.Type(k).Length > 0));
        Assert.Equal(SetCatalog.CustomLooks.Count, SetCatalog.CustomLooks.Select(SetWords.Look).Distinct().Count());
    }
}
#endif
