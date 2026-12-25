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
    /// <summary>What the log answers to an entry; null = yes, or no to what it <see cref="refuses"/>.</summary>
    Func<Treatment, Task<LogAnswer>>? answers;
    /// <summary>The ids the log has.</summary>
    readonly HashSet<string> logged = [];
    int closed;

    long NowS => clock.Now.ToUnixTimeSeconds();

    static When At(TreatmentForm.Day day, int minute) => new(new When.Picked.At(day, minute));

    AddTreatmentForm Add(
        When? when = null, QuickActions? quick = null, TreatmentForm.Fields? fields = null, Treatment[]? pens = null,
        (long, double)? bolus = null) =>
        new(Kind.Carbs, quick, fields ?? new TreatmentForm.Fields(Carbs: "45"), when, clock)
        {
            Save = async entries => [.. await Task.WhenAll(entries.Select(Send).ToList())],
            IsLogged = logged.Contains,
            Close = () => closed++,
            PenDuplicates = entries => [.. (pens ?? []).Where(p => entries.Any(e => e.K == p.K))],
            PumpDuplicates = entries => bolus is { } b && entries.Any(e => e.K == Kind.Rapid) ? [b] : [],
        };

    async Task<LogAnswer> Send(Treatment e)
    {
        var answer = answers == null ? refuses.Contains(e.K) ? LogAnswer.Refused : LogAnswer.Logged : await answers(e);
        if (answer == LogAnswer.Logged) saved.Add(e);
        return answer;
    }

    static QuickActions Quick(Func<Treatment, bool>? stores = null) => new(() => new SetNow(
        new SetChoice([new MySet("minimed-extended", 7), new MySet("minimed-sure-t", 2)], "minimed-extended"), null))
    {
        Save = (_, entry) => Task.FromResult(stores?.Invoke(entry) ?? true ? LogAnswer.Logged : LogAnswer.Refused),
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
        var stored = new TaskCompletionSource<ValueList<LogAnswer>>();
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
        stored.SetResult([LogAnswer.Logged]);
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
                return Task.FromResult(LogAnswer.Logged);
            },
            Held = () => "4,5",
        };
        await e.Commit();
        Assert.Equal(4.5, Assert.Single(edits).Amount);
    }

    static readonly Treatment pen = new(Kind.Rapid, 8.5, 1_799_999_000, 1, Origin.Phone, Pen: "NP1");

    static readonly Treatment longPen = pen with { K = Kind.Long, A = 14, Id = "l" };

    /// <summary>The pens logged both doses, the pump gave one too, and they are typed again (#389). Left without an answer
    /// (<i>Cancel</i>, Enter, Esc), the question saves nothing, neither the other insulin nor the carbs, and the form is as it
    /// was: Save asks again.</summary>
    [Fact]
    public Task LeavingThePenQuestionSavesNothing() => MainThread.Run(async () =>
    {
        var typed = new TreatmentForm.Fields(Rapid: "4", Long: "14", Carbs: "45", Note: "pasta");
        var f = Add(fields: typed, pens: [pen, longPen], bolus: (NowS - 600, 3.5));
        f.CursorIn(Kind.Long);
        for (var i = 0; i < 2; i++)
        {
            await f.Commit();
            Assert.Equal("Already logged by the pen?", f.Asking?.Title);
            Assert.Equal(4, f.Asking!.Text.Split('\n').Length);
            // nothing changes under the question, and Enter again answers nothing
            f.Type(Kind.Rapid, "9");
            f.When = new When(NowS - 3600);
            await f.Commit();
            f.Asking.Cancelled();
            await MainThread.Until(() => !f.Busy);
            Assert.True(f.Asking == null && saved.Count == 0 && closed == 0);
            Assert.True(f.Fields == typed && f.When == new When() && f.Cursor == Kind.Long && f.Problem == null);
        }
    });

    /// <summary>A dose that arrives while the question is open isn't in it (#389): <i>Log anyway</i> saves nothing and asks again.
    /// The next one saves everything typed, once.</summary>
    [Fact]
    public Task LogAnywayLooksOnceMore() => MainThread.Run(async () =>
    {
        List<Treatment> pens = [pen];
        List<(long, double)> boluses = [];
        var f = new AddTreatmentForm(
            Kind.Rapid, fields: new TreatmentForm.Fields(Rapid: "4", Long: "14", Carbs: "45"), clock: clock)
        {
            Save = async entries => [.. await Task.WhenAll(entries.Select(Send).ToList())],
            Close = () => closed++,
            PenDuplicates = _ => [.. pens],
            PumpDuplicates = _ => [.. boluses],
        };
        async Task LogAnyway()
        {
            var question = f.Asking!;
            question.Answers[0].Act();
            question.Answers[0].Act(); // a second click while it closes
            // an Enter meanwhile starts no second save
            Assert.True(f.Busy && f.Greyed?.Reason == "One moment…");
            await f.Commit();
            await MainThread.Until(() => !f.Busy);
        }
        await f.Commit();
        Assert.Equal("Already logged by the pen?", f.Asking?.Title);
        foreach (var (arrives, doses) in new (Action, int)[]
        {
            (() => pens.Add(longPen), 2), (() => boluses.Add((NowS - 60, 3)), 3),
            // a second injection joined the one the pen had logged
            (() => pens[0] = pen with { A = 10, U = 2 }, 3),
        })
        {
            arrives();
            await LogAnyway();
            Assert.Equal("Another dose was just logged", f.Asking?.Title);
            Assert.Equal(doses + 1, f.Asking!.Text.Split('\n').Length);
            Assert.Empty(saved);
        }
        // one that went meanwhile is no reason to ask again
        boluses.Clear();
        await LogAnyway();
        Assert.True(f.Asking == null && closed == 1);
        Assert.Equal([Kind.Rapid, Kind.Long, Kind.Carbs], saved.Select(e => e.K));
    });

    /// <summary>Closed while a save is on its way (<i>Cancel</i>, Esc, the ×): the window waits, stays with what couldn't be
    /// logged, and closes by itself once it is.</summary>
    [Fact]
    public Task AWindowThatSavesDoesntClose() => MainThread.Run(async () =>
    {
        var answer = new TaskCompletionSource<LogAnswer>();
        answers = _ => answer.Task;
        var f = Add();
        var save = f.Commit();
        f.Escape();
        f.Cancel();
        Assert.True(!f.Leave() && f.Leaving && closed == 0);
        f.Type(Kind.Carbs, "20"); // nor does what is on its way change
        answer.SetResult(LogAnswer.Refused);
        await save;
        Assert.True(closed == 0 && !f.Leaving && f.Fields.Carbs == "45" && f.Problem == "Treatment not saved. Try again.");
        answer = new();
        save = f.Commit();
        f.Cancel();
        answer.SetResult(LogAnswer.Logged);
        await save;
        Assert.Equal(1, closed);
        // the edit dialog the same
        var edited = new TaskCompletionSource<LogAnswer>();
        var e = new EditTreatmentForm(new Treatment(Kind.Rapid, 4, NowS - 60, 1, Origin.Mac, Id: "e"), clock: clock)
        {
            Save = _ => edited.Task,
            Close = () => closed++,
        };
        e.Type("5");
        save = e.Commit();
        e.Escape();
        e.Cancel();
        e.When = new When(NowS - 600);
        Assert.True(closed == 1 && e.Leaving && e.When == new When(NowS - 60));
        edited.SetResult(LogAnswer.Refused);
        await save;
        Assert.True(closed == 1 && e is { Text: "5", Problem: "Treatment not saved. Try again.", Leaving: false });
    });

    /// <summary>Nobody confirmed it: it is said, it stays typed, and saved again it is the same entry at the same time. In
    /// the log after all, it counts as logged.</summary>
    [Fact]
    public Task WhatNobodyConfirmedIsNeverLoggedTwice() => MainThread.Run(async () =>
    {
        var sent = new List<Treatment>();
        answers = e =>
        {
            sent.Add(e);
            return Task.FromResult(e.K == Kind.Carbs ? LogAnswer.Logged : LogAnswer.Unconfirmed);
        };
        var f = Add(fields: new TreatmentForm.Fields(Rapid: "4", Carbs: "45"));
        await f.Commit();
        Assert.True(closed == 0 && f.Fields == new TreatmentForm.Fields(Rapid: "4") && f.Unconfirmed);
        Assert.Equal(TreatmentsView.Unconfirmed, f.Problem);
        clock.Advance(300);
        await f.Commit();
        Assert.True(sent[2].Id == sent[0].Id && sent[2].T == sent[0].T, "the same entry, when it happened");
        // another amount corrects it: a new entry could end beside the first one
        f.Type(Kind.Rapid, "5");
        await f.Commit();
        Assert.True(sent[3] is { A: 5 } && sent[3].Id == sent[0].Id);
        logged.Add(sent[0].Id);
        f.Refresh();
        Assert.True(f.Saved && closed == 1 && f.Problem == null);
    });

    /// <summary>It turns up in the log after something else was typed over it: that is said, and what is typed now is an
    /// entry of its own.</summary>
    [Fact]
    public Task AnotherAmountTypedOverALoggedOne() => MainThread.Run(async () =>
    {
        answers = _ => Task.FromResult(LogAnswer.Unconfirmed);
        var ids = new List<string>();
        var f = Add(fields: new TreatmentForm.Fields(Rapid: "4"));
        answers = e =>
        {
            ids.Add(e.Id);
            return Task.FromResult(LogAnswer.Unconfirmed);
        };
        await f.Commit();
        f.Type(Kind.Rapid, "6");
        logged.Add(ids[0]);
        f.Refresh();
        Assert.StartsWith("4u rapid insulin at ", f.Problem);
        Assert.True(f.Fields.Rapid == "6" && !f.Unconfirmed && closed == 0);
        await f.Commit();
        Assert.NotEqual(ids[0], ids[1]);
    });

    /// <summary>The same for an edit and a set change.</summary>
    [Fact]
    public Task AnEditOrASetChangeNobodyConfirmed() => MainThread.Run(async () =>
    {
        var (edits, there) = (new List<EditTreatmentForm.Edited>(), false);
        var e = new EditTreatmentForm(new Treatment(Kind.Rapid, 4, NowS - 60, 1, Origin.Mac, Id: "e"), clock: clock)
        {
            Save = edit =>
            {
                edits.Add(edit);
                return Task.FromResult(LogAnswer.Unconfirmed);
            },
            IsLogged = () => there,
            Close = () => closed++,
        };
        e.Type("5");
        e.When = WhenPicker.Picked(TreatmentForm.DayChoice.Now, e.When, NowS);
        await e.Commit();
        Assert.True(closed == 0 && e.Unconfirmed && e.Problem == TreatmentsView.Unconfirmed);
        clock.Advance(300);
        await e.Commit();
        Assert.Equal(edits[0], edits[1]);
        there = true;
        e.Refresh();
        Assert.True(closed == 1 && e.Problem == null);

        var changes = new List<Treatment>();
        var quick = new QuickActions(() => new SetNow(new SetChoice([new MySet("minimed-extended", 7)], "minimed-extended"), null))
        {
            Save = (_, entry) =>
            {
                changes.Add(entry);
                return Task.FromResult(LogAnswer.Unconfirmed);
            },
            IsLogged = logged.Contains,
        };
        quick.Start();
        quick.Side = QuickSide.Set;
        var f = Add(quick: quick, fields: new TreatmentForm.Fields());
        await f.Commit();
        Assert.True(f.Unconfirmed && closed == 1);
        clock.Advance(300);
        await f.Commit();
        Assert.True(changes[0].Id == changes[1].Id && changes[0].T == changes[1].T);
        // a note added since: it is the logged change that Save corrects now, never a second one
        f.Type(Kind.Note, "left arm");
        logged.Add(changes[0].Id);
        f.Refresh();
        Assert.True(closed == 1 && f.Problem == null && quick.Stored?.Id == changes[0].Id && quick.Note == "left arm");
        await f.Commit();
        f.Refresh();
        Assert.True(changes[2] is { N: "left arm" } && changes[2].Id == changes[0].Id && closed == 2);
    });

    /// <summary>The window closed with the question on it: the dialog that goes with it answers nothing.</summary>
    [Fact]
    public Task AClosedWindowAnswersNothing() => MainThread.Run(async () =>
    {
        var f = Add(fields: new TreatmentForm.Fields(Rapid: "8", Carbs: "45"), pens: [pen]);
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
        await MainThread.Until(() => !f.Busy);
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
                return Task.FromResult(stores ? LogAnswer.Logged : LogAnswer.Refused);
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
        Assert.True(f.Problem == "Treatment not saved. Try again." && closed == 0);
        stores = true;
        await f.Commit();
        Assert.True(f.Problem == null && closed == 1);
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
                return Task.FromResult(LogAnswer.Logged);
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
