// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Testing;
using Kind = Sukrara.Core.Treatment.Kind;
using Origin = Sukrara.Core.Treatment.Origin;
using When = Sukrara.Core.TreatmentForm.When;

namespace Sukrara.App.Tests;

/// <summary>What Add treatment and Edit treatment decide while the person types (#315): one thing open at a time, its
/// keys, and what is saved. The Mac runs its windows for this; here the windows only show these forms.</summary>
public class TimeInTheWindowTests
{
    readonly FakeClock clock = new();
    readonly List<Treatment> saved = [];
    readonly List<Kind> refuses = [];
    int closed;

    long NowS => clock.Now.ToUnixTimeSeconds();

    static When At(TreatmentForm.Day day, int minute) => new(new When.Picked.At(day, minute));

    AddTreatmentForm Add(
        When? when = null, QuickActions? quick = null, TreatmentForm.Fields? fields = null, Treatment? pen = null,
        (long, double)? bolus = null) =>
        new(Kind.Carbs, quick, fields ?? new TreatmentForm.Fields(Carbs: "45"), when, clock)
        {
            Save = entries =>
            {
                saved.AddRange(entries.Where(e => !refuses.Contains(e.K)));
                return Task.FromResult<ValueList<Treatment>>([.. entries.Where(e => refuses.Contains(e.K))]);
            },
            Close = () => closed++,
            PenDuplicate = _ => pen,
            PumpDuplicate = _ => bolus,
        };

    static QuickActions Quick(Func<Treatment, bool>? stores = null) => new(() => new SetNow(
        new SetChoice([new MySet("minimed-extended", 7), new MySet("minimed-sure-t", 2)], "minimed-extended"), null))
    {
        Save = (_, entry) => Task.FromResult(stores?.Invoke(entry) ?? true),
        Delete = stored => Task.FromResult(stores?.Invoke(stored) ?? true),
    };

    [Fact]
    public void OneThingIsOpenAtATime()
    {
        var f = Add();
        Assert.True(f.Cursor == Kind.Carbs && !f.TimeOpen);
        // the time unfolds: the cursor leaves
        f.ToggleTime();
        Assert.True(f.TimeOpen && f.Cursor == null);
        // Esc folds it first and the cursor is back; the next one cancels
        f.Escape();
        Assert.True(!f.TimeOpen && f.Cursor == Kind.Carbs && closed == 0);
        // a field folds it, with its time kept
        f.ToggleTime();
        f.When = WhenPicker.Picked(TreatmentForm.DayChoice.Yesterday, f.When, NowS);
        f.CursorIn(Kind.Rapid);
        Assert.True(!f.TimeOpen && f.When.Choice(NowS) == TreatmentForm.DayChoice.Yesterday);
        // asked for again while it is open: the cursor goes there and what was typed stays
        f.ToggleTime();
        f.Ask(Kind.Long);
        Assert.True(!f.TimeOpen && f.Cursor == Kind.Long && f.Fields.Carbs == "45");
        // *Now* is the way back
        f.When = WhenPicker.Picked(TreatmentForm.DayChoice.Now, f.When, NowS);
        Assert.Equal("Now", WhenButton.Label(f.When, clock.Now));
        f.Escape();
        Assert.Equal(1, closed);
        Assert.Empty(saved);
    }

    [Fact]
    public async Task WhatIsPickedIsSaved()
    {
        var f = Add();
        // *Other day* starts at the first day without a button, at this time of day
        f.When = WhenPicker.Picked(TreatmentForm.DayChoice.Other, f.When, NowS);
        await f.Commit();
        Assert.Equal(TreatmentForm.Day.Of(NowS).Adding(-2), TreatmentForm.Day.Of(Assert.Single(saved).T));
        Assert.True(f.Saved && closed == 1);
        // one Enter that reaches both the field and the button saves once
        await f.Commit();
        Assert.Single(saved);
    }

    [Fact]
    public async Task LaterThanNowIsNeverSaved()
    {
        var f = Add(At(TreatmentForm.Day.Of(NowS).Adding(1), 600));
        Assert.Equal("Can't be in the future", f.Greyed?.Reason);
        await f.Commit();
        Assert.Empty(saved);
        // *Now* is the way out
        f.When = WhenPicker.Picked(TreatmentForm.DayChoice.Now, f.When, NowS);
        await f.Commit();
        Assert.Equal(NowS, Assert.Single(saved).T);
    }

    /// <summary>A point and a comma are both the decimal mark, whatever the PC's region: "4,5" is never 45.</summary>
    [Theory, InlineData("4,5", 4.5), InlineData("4.5", 4.5), InlineData("45", 45), InlineData("0,25", 0.3)]
    public async Task AnAmountIsNeverGuessed(string typed, double units)
    {
        var f = Add(fields: new TreatmentForm.Fields());
        Assert.NotNull(f.Greyed);
        f.Type(Kind.Rapid, typed);
        await f.Commit();
        Assert.True(Assert.Single(saved) is { K: Kind.Rapid } e && e.A == units);
    }

    [Theory, InlineData("100,5"), InlineData("0"), InlineData("4,5,1"), InlineData(".")]
    public async Task AnAmountThatIsNoneIsSaidAndNotSaved(string typed)
    {
        var f = Add();
        f.Type(Kind.Long, typed);
        Assert.True(f.IsInvalid(Kind.Long) && f.HasInvalidAmount && f.Greyed?.Reason == TreatmentsView.Limits);
        await f.Commit();
        Assert.Empty(saved);
    }

    [Fact]
    public void TheStepperKeepsToTheLimits()
    {
        var check = new Check();
        foreach (var (kind, text, sign, want) in new[]
        {
            (Kind.Rapid, "", 1, "0.5"), (Kind.Rapid, "4,3", 1, "4.5"), (Kind.Rapid, "0.5", -1, "0.5"),
            (Kind.Long, "18", 1, "19"), (Kind.Long, "100", 1, "100"), (Kind.Carbs, "", 1, "5"), (Kind.Carbs, "32", 1, "35"),
            (Kind.Carbs, "5", -1, "1"), (Kind.Carbs, "498", 1, "500"),
        }) check.Equal(L10n.Decimal(want), AmountField.Stepped(kind, text, sign), $"{kind} {text} {sign}");
        check.Done(9);
    }

    /// <summary>Not stored: the window stays and says so with what was typed still in it; saved again, it logs only
    /// what isn't in the log yet.</summary>
    [Fact]
    public async Task WhatCantBeStoredStaysTyped()
    {
        var f = Add(fields: new TreatmentForm.Fields(Rapid: "4,5", Carbs: "45", Note: "pasta"));
        refuses.Add(Kind.Rapid);
        await f.Commit();
        Assert.Equal([Kind.Carbs, Kind.Note], saved.Select(e => e.K));
        Assert.Equal(new TreatmentForm.Fields(Rapid: "4,5"), f.Fields);
        Assert.True(closed == 0 && !f.Saved && f.Problem == "Treatment not saved. Try again.");
        refuses.Clear();
        await f.Commit();
        Assert.Equal([Kind.Carbs, Kind.Note, Kind.Rapid], saved.Select(e => e.K));
        Assert.True(closed == 1 && f.Problem == null);
    }

    /// <summary>While a save is on its way nothing is saved twice.</summary>
    [Fact]
    public async Task ASaveOnItsWayIsWaitedFor()
    {
        var stored = new TaskCompletionSource<ValueList<Treatment>>();
        var saves = 0;
        var f = new AddTreatmentForm(Kind.Carbs, fields: new TreatmentForm.Fields(Carbs: "45"), clock: clock)
        {
            Save = _ => { saves++; return stored.Task; },
            Close = () => closed++,
        };
        var first = f.Commit();
        Assert.True(f.Storing && f.Greyed?.Reason == "One moment…");
        await f.Commit();
        Assert.True(saves == 1 && closed == 0);
        stored.SetResult([]);
        await first;
        Assert.Equal(1, closed);
    }

    /// <summary>What the fields hold when Save is pressed is what is logged, also when the form hasn't heard of the
    /// last key ("45" and Enter at once is never 4).</summary>
    [Fact]
    public async Task SaveReadsTheFields()
    {
        var f = Add(fields: new TreatmentForm.Fields(Carbs: "4"));
        f.Held = kind => kind switch { Kind.Carbs => "45", Kind.Rapid => "4,5", Kind.Long => "", _ => "pasta" };
        await f.Commit();
        Assert.Equal([(Kind.Rapid, 4.5, ""), (Kind.Carbs, 45, ""), (Kind.Note, 0, "pasta")], saved.Select(e => (e.K, e.A, e.N)));
        // and what they hold decides whether it can be saved
        f = Add(fields: new TreatmentForm.Fields(Carbs: "45"));
        f.Held = kind => kind == Kind.Carbs ? "4500" : null;
        await f.Commit();
        Assert.True(saved.Count == 3 && f.HasInvalidAmount);
        // the edit dialog the same
        var edits = new List<EditTreatmentForm.Edited>();
        var e = new EditTreatmentForm(new Treatment(Kind.Rapid, 4, NowS - 60, 1, Origin.Mac, Id: "e"), clock: clock)
        {
            Save = edit =>
            {
                edits.Add(edit);
                return Task.FromResult(true);
            },
            Held = () => "4,5",
        };
        await e.Commit();
        Assert.Equal(4.5, Assert.Single(edits).Amount);
    }

    static readonly Treatment pen = new(Kind.Rapid, 8.5, 1_799_999_000, 1, Origin.Phone, Pen: "NP1");

    /// <summary>Cancel on <i>Already logged by the pen?</i>: the carbs of the same save are saved, the insulin stays
    /// typed. </summary>
    [Fact]
    public Task ThePensInsulinIsAskedAbout() => MainThread.Run(async () =>
    {
        var f = Add(fields: new TreatmentForm.Fields(Rapid: "8", Carbs: "45"), pen: pen);
        await f.Commit();
        Assert.True(f.Asking is { Title: "Already logged by the pen?" } && saved.Count == 0);
        // Enter again answers nothing
        await f.Commit();
        Assert.Empty(saved);
        f.Asking!.Cancelled();
        await MainThread.Until(() => saved.Count > 0);
        Assert.Equal([Kind.Carbs], saved.Select(e => e.K));
        Assert.True(f.Fields == new TreatmentForm.Fields(Rapid: "8") && f.Cursor == Kind.Rapid && closed == 0);
        await f.Commit();
        f.Asking!.Answers[0].Act();
        await MainThread.Until(() => closed > 0);
        Assert.Equal([Kind.Carbs, Kind.Rapid], saved.Select(e => e.K));
        Assert.Equal(1, closed);
    });

    /// <summary>The window closed with the question on it: the dialog that goes with it answers nothing.</summary>
    [Fact]
    public Task AClosedWindowAnswersNothing() => MainThread.Run(async () =>
    {
        var f = Add(fields: new TreatmentForm.Fields(Rapid: "8", Carbs: "45"), pen: pen);
        await f.Commit();
        var question = f.Asking!;
        f.WindowClosed();
        question.Cancelled();
        question.Answers[0].Act();
        await Task.Delay(20);
        Assert.Empty(saved);
    });

    [Fact]
    public Task ThePumpsBolusIsAskedAbout() => MainThread.Run(async () =>
    {
        var f = Add(fields: new TreatmentForm.Fields(Rapid: "4", Carbs: "45"), bolus: (NowS - 600, 3.5));
        await f.Commit();
        Assert.Equal("Already given by your pump?", f.Asking?.Title);
        Assert.StartsWith($"Your pump gave {L10n.Decimal("3.5")}u at ", f.Asking!.Text);
        f.Asking.Cancelled();
        Assert.True(f.Asking == null && saved.Count == 0 && f.Fields.Carbs == "45", "nothing is saved, nothing is lost");
        await f.Commit();
        f.Asking!.Answers[0].Act();
        await MainThread.Until(() => closed > 0);
        Assert.Equal([Kind.Rapid, Kind.Carbs], saved.Select(e => e.K));
    });

    /// <summary>Each side has its own time, and the other one starts folded.</summary>
    [Fact]
    public async Task TheSetHasItsOwnTime()
    {
        var quick = Quick();
        quick.Start();
        var f = Add(quick: quick);
        f.ToggleTime();
        quick.Side = QuickSide.Set;
        Assert.True(!f.TimeOpen && f.Cursor == null);
        f.ToggleTime();
        f.When = WhenPicker.Picked(TreatmentForm.DayChoice.Yesterday, f.When, NowS);
        Assert.Equal(TreatmentForm.DayChoice.Yesterday, quick.When.Choice(NowS));
        quick.Side = QuickSide.Treatment;
        Assert.True(!f.TimeOpen && f.Cursor == Kind.Carbs && f.When == new When());
        await f.Commit();
        Assert.Equal(NowS, Assert.Single(saved).T);
        // the set side holds what she picked: it shows instead of closing
        Assert.True(quick.Side == QuickSide.Set && closed == 0 && f.Fields == new TreatmentForm.Fields());
        await f.Commit();
        Assert.Equal(1, closed);
    }

    /// <summary>The sets' cards and the time close each other, and Esc closes them before it cancels.</summary>
    [Fact]
    public void TheCardsAndTheTimeCloseEachOther()
    {
        var quick = Quick();
        quick.Start();
        quick.Side = QuickSide.Set;
        var f = Add(quick: quick);
        f.ToggleTime();
        f.OpenSets();
        Assert.True(quick.Choosing && !f.TimeOpen);
        f.ToggleTime();
        Assert.True(!quick.Choosing && f.TimeOpen);
        f.OpenSets();
        f.Escape();
        Assert.True(!quick.Choosing && closed == 0);
        f.OpenSets();
        f.ChooseSet("minimed-sure-t");
        Assert.True(!quick.Choosing && quick.Records == ("minimed-sure-t", 2));
        // what is typed in the note is this side's
        f.Type(Kind.Note, "left arm");
        Assert.True(quick.Note == "left arm" && f.Fields.Note == "");
    }

    /// <summary>A set change that can't be stored or deleted: the window says so and keeps her choice.</summary>
    [Fact]
    public async Task ASetChangeThatCantBeStoredStays()
    {
        var stores = false;
        var quick = Quick(_ => stores);
        quick.Start(new Treatment(Kind.Site, 0, NowS - 60, 1, Origin.Mac, Id: "s", St: "minimed-extended", Sd: 7));
        quick.Side = QuickSide.Set;
        var f = Add(quick: quick);
        Assert.Equal("Nothing changed yet", f.Greyed?.Reason);
        f.Type(Kind.Note, "left arm");
        await f.Commit();
        Assert.True(f.Problem == "Set change not saved. Try again." && quick.Note == "left arm" && closed == 0);
        await f.DeleteChange();
        Assert.True(f.Problem == "Set change not deleted. Try again." && closed == 0);
        stores = true;
        await f.Commit();
        // the carbs typed on the other side show next
        Assert.True(quick.Side == QuickSide.Treatment && closed == 0 && f.Problem == null && quick.Stored == null);
    }

    /// <summary>"20 min ago" counts from the moment of saving, and a note is kept within its bytes.</summary>
    [Fact]
    public async Task MinutesAgoCountFromTheSaving()
    {
        var f = Add(new When(new When.Picked.Ago(20)));
        f.Type(Kind.Note, new string('a', 90));
        Assert.Equal(("90 / 100", "10 characters left"), f.NoteRoom);
        f.Type(Kind.Note, new string('a', 101));
        Assert.Equal(90, f.Fields.Note.Length);
        clock.Advance(300);
        await f.Commit();
        Assert.All(saved, e => Assert.Equal(NowS - 20 * 60, e.T));
    }

    /// <summary>An edit opens on the entry's own day; opened and closed untouched, nothing moved.</summary>
    [Fact]
    public async Task AnEditKeepsItsTime()
    {
        var edits = new List<EditTreatmentForm.Edited>();
        var stores = false;
        var own = NowS - 4 * 86_400 - 17;
        var f = new EditTreatmentForm(new Treatment(Kind.Carbs, 30, own, 1, Origin.Mac, Id: "e"), clock: clock)
        {
            Save = e =>
            {
                edits.Add(e);
                return Task.FromResult(stores);
            },
            Close = () => closed++,
        };
        Assert.Equal(TreatmentForm.DayChoice.Other, f.When.Choice(NowS));
        f.TimeOpen = true;
        await f.Commit();
        Assert.Empty(edits);
        f.Escape();
        Assert.True(!f.TimeOpen && closed == 0);
        f.When = WhenPicker.Picked(TreatmentForm.DayChoice.Today, f.When, NowS);
        f.When = WhenPicker.Picked(TreatmentForm.DayChoice.Other, f.When, NowS);
        Assert.Equal("Nothing changed yet", f.Greyed?.Reason); // its own day and minute again: the same time
        f.When = WhenPicker.Picked(TreatmentForm.DayChoice.Now, f.When, NowS);
        // not stored: the dialog says so, with the same time still picked
        await f.Commit();
        Assert.True(f.NotSaved && closed == 0);
        stores = true;
        await f.Commit();
        Assert.True(!f.NotSaved && closed == 1);
        Assert.Equal(new EditTreatmentForm.Edited(30, "", NowS, null), edits[^1]);
    }

    /// <summary>A set change's edit: its type with that set's days, and the one it was logged with stays in the list.
    /// </summary>
    [Fact]
    public async Task ASetChangesTypeIsEdited()
    {
        var edits = new List<EditTreatmentForm.Edited>();
        var entry = new Treatment(Kind.Site, 0, NowS - 90, 1, Origin.Mac, "arm", Id: "s", St: "minimed-mio", Sd: 3);
        var f = new EditTreatmentForm(entry, new SetChoice([new("minimed-extended", 6)]), clock)
        {
            Save = e =>
            {
                edits.Add(e);
                return Task.FromResult(true);
            },
        };
        Assert.Equal(["minimed-mio", "minimed-extended"], f.SetIds);
        f.SetType = "minimed-extended";
        await f.Commit();
        Assert.Equal(new EditTreatmentForm.Edited(0, "arm", entry.T, ("minimed-extended", 6)), Assert.Single(edits));
    }

    /// <summary>The words around the minutes' buttons are the language's.</summary>
    [Fact]
    public void TheMinutesHaveTheirWords() => Assert.Equal(("", "min ago"), WhenPicker.AgoWords());
}
