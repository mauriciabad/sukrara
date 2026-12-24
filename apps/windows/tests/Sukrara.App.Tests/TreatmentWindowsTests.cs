// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG // over the made-up person of the debug builds
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;
using Kind = Sukrara.Core.Treatment.Kind;

namespace Sukrara.App.Tests;

/// <summary>How Add treatment opens and what it logs: the field and the side it starts on, the set change it corrects,
/// and what it asks first.</summary>
public class TreatmentWindowsTests
{
    /// <summary>The made-up person's Add treatment, and the window that would show.</summary>
    sealed class World
    {
        readonly FixtureWorld person;

        public World(string? pump = null)
        {
            person = new FixtureWorld(pump);
            Windows = new TreatmentWindows(Model, Treatments, Clock)
            {
                Show = _ => Fronts++,
                CloseWindow = () => Windows!.Closed(),
                AddSet = () => { },
                OpenPump = () => { },
                OpenLog = () => { },
            };
        }

        public FixtureModel Model => person.App;
        public TreatmentsModel Treatments => person.Treatments;
        public FakeClock Clock => person.Clock;
        public long NowS => person.NowS;
        public TreatmentWindows Windows { get; }
        public int Fronts { get; private set; }
        public AddTreatmentForm Form => Windows.Open ?? throw new InvalidOperationException("no window is open");
        /// <summary>What was logged on this PC just now.</summary>
        public IEnumerable<Treatment> Logged(Kind kind) =>
            Model.TreatmentLog.Entries.Where(t => t.K == kind && t.O == Treatment.Origin.Mac && t.T >= NowS - 60);
    }

    /// <summary>THE kinds' order decides the field; the alert that is answered counts as ringing.</summary>
    [Fact]
    public Task TheCursorStartsWhereTheAnswerIs() => MainThread.Run(() =>
    {
        var w = new World();
        w.Windows.OpenAddTreatment();
        Assert.Equal(Kind.Rapid, w.Form.Cursor);
        Assert.Null(w.Form.Quick); // a pen user's window has no second side
        // asked for again, by a low: the same window, with what was typed, and the cursor in carbs
        var form = w.Form;
        form.Type(Kind.Rapid, "4,5");
        w.Windows.OpenAddTreatment(answering: AlertKind.Low);
        Assert.True(form == w.Form && form.Cursor == Kind.Carbs && form.Fields.Rapid == "4,5" && w.Fronts == 2);
        form.Escape();
        Assert.Null(w.Windows.Open);
        w.Windows.OpenAddTreatment(answering: AlertKind.High);
        Assert.True(w.Form.Cursor == Kind.Rapid && w.Form.Fields.Rapid == "", "the next window starts empty");
        w.Form.Close();
        w.Model.Glucose = FixtureModel.Scene.Low;
        w.Windows.OpenAddTreatment();
        Assert.Equal(Kind.Carbs, w.Form.Cursor);
    });

    [Fact]
    public Task WhatIsSavedIsInTheLog() => MainThread.Run(async () =>
    {
        var w = new World();
        w.Windows.OpenAddTreatment();
        w.Form.Type(Kind.Rapid, "4,5");
        w.Form.Type(Kind.Carbs, "45");
        Assert.Equal("Highs quiet for 1 h · lows quiet for 15 min", w.Form.QuietLine);
        await w.Form.Commit();
        Assert.Null(w.Windows.Open);
        Assert.Equal([4.5], w.Logged(Kind.Rapid).Select(t => t.A));
        Assert.Equal([45], w.Logged(Kind.Carbs).Select(t => t.A));
        // and in the page's list, without waiting for the log's next word
        Assert.Equal(2, w.Treatments.Rows.Count(r => r.Delivery == TreatmentDeliveryState.Sending));
    });

    /// <summary>A log that takes nothing (the wearer hasn't allowed it): nothing is lost and nothing says
    /// saved.</summary>
    [Fact]
    public Task WhatTheLogRefusesStaysInTheWindow() => MainThread.Run(async () =>
    {
        var w = new World();
        w.Windows.OpenAddTreatment();
        w.Form.Type(Kind.Rapid, "4,5");
        w.Treatments.Actions = null;
        await w.Form.Commit();
        Assert.True(w.Form.Fields.Rapid == "4,5" && w.Form.Problem == "Treatment not saved. Try again.");
        Assert.Empty(w.Logged(Kind.Rapid));
        Assert.DoesNotContain(w.Treatments.Rows, r => r.Delivery == TreatmentDeliveryState.Sending);
    });

    /// <summary><i>Log set change</i>: logged at once with the set used last, then open to correct; within 6 h the
    /// set's side corrects that one, never a second.</summary>
    [Fact]
    public Task ASetChangeIsLoggedOnceAndCorrected() => MainThread.Run(async () =>
    {
        var w = new World("auto");
        await w.Windows.LogSetChange();
        var change = Assert.Single(w.Logged(Kind.Site));
        Assert.True(change is { St: "minimed-extended", Sd: 7 } && change.T == w.NowS);
        Assert.True(w.Form.Quick is { Side: QuickSide.Set } q && q.Stored == change);
        w.Form.Type(Kind.Note, "left arm");
        await w.Form.Commit();
        Assert.Null(w.Windows.Open);
        Assert.True(Assert.Single(w.Logged(Kind.Site)) is { N: "left arm" } corrected && corrected.Id == change.Id);

        w.Clock.Advance(5 * 3600);
        w.Windows.OpenSetChange();
        Assert.Equal(change.Id, w.Form.Quick?.Stored?.Id);
        w.Form.Close();
        w.Clock.Advance(2 * 3600);
        w.Windows.OpenSetChange();
        Assert.True(w.Form.Quick is { Stored: null, Side: QuickSide.Set }, "6 h later it is a new one");
    });

    /// <summary>Two quick presses in the panel, the menu or the checklist: one change, open to correct.</summary>
    [Fact]
    public Task TwoQuickPressesLogOneChange() => MainThread.Run(async () =>
    {
        var w = new World("auto");
        await Task.WhenAll(w.Windows.LogSetChange(), w.Windows.LogSetChange());
        w.Clock.Advance(2);
        await w.Windows.LogSetChange();
        var change = Assert.Single(w.Logged(Kind.Site));
        Assert.Equal(change, w.Form.Quick?.Stored);
    });

    /// <summary>A change nobody confirmed waits in the window as the same entry; the log shows it, and the window is
    /// done.</summary>
    [Fact]
    public Task ASetChangeNobodyConfirmed() => MainThread.Run(async () =>
    {
        var person = new FixtureWorld("auto");
        var (log, late) = (new RecordingSender(), new TaskCompletionSource<bool>());
        log.Answer = _ => late.Task;
        var treatments = new TreatmentsModel([], canWrite: true, log, person.Clock, (_, _) => Task.CompletedTask);
        TreatmentWindows windows = null!;
        windows = new TreatmentWindows(person.App, treatments, person.Clock)
        {
            Show = _ => { },
            CloseWindow = () => windows.Closed(),
            AddSet = () => { },
            OpenPump = () => { },
            OpenLog = () => { },
        };
        await windows.LogSetChange();
        Assert.True(windows.Open is { Unconfirmed: true, SetShown.Stored: null });
        await windows.Open!.Commit();
        Assert.True(log.Sent.Count == 2 && log.Sent[0].Id == log.Sent[1].Id && log.Sent[1].U > log.Sent[0].U);
        late.SetResult(true);
        await MainThread.Until(() => windows.Open == null);
        Assert.True(windows.Open == null && treatments.Rows.Count == 1);
    });

    /// <summary>Sukrara quits with a dose on its way: it is waited for, and said when nobody confirmed it.</summary>
    [Fact]
    public Task QuittingSaysWhatIsntConfirmed() => MainThread.Run(async () =>
    {
        var person = new FixtureWorld();
        var (log, enough) = (new RecordingSender(), new TaskCompletionSource());
        var answer = new TaskCompletionSource<bool>();
        log.Answer = _ => answer.Task;
        var treatments = new TreatmentsModel([], canWrite: true, log, person.Clock, (_, _) => enough.Task);
        TreatmentWindows windows = null!;
        windows = new TreatmentWindows(person.App, treatments, person.Clock)
        {
            Show = _ => { },
            CloseWindow = () => windows.Closed(),
            AddSet = () => { },
            OpenPump = () => { },
            OpenLog = () => { },
        };
        Assert.Null(await windows.LastWord());
        windows.OpenAddTreatment();
        windows.Open!.Type(Kind.Rapid, "4");
        var save = windows.Open.Commit();
        var word = windows.LastWord();
        Assert.False(word.IsCompleted);
        answer.SetResult(true);
        Assert.Null(await word);
        await save;
        answer = new();
        windows.OpenAddTreatment();
        windows.Open!.Type(Kind.Rapid, "5");
        save = windows.Open.Commit();
        word = windows.LastWord();
        enough.SetResult();
        Assert.StartsWith("Not confirmed: 5u rapid insulin (", await word);
        await save;
    });

    [Fact]
    public Task ASetChangeThatCantBeStoredWaitsInTheWindow() => MainThread.Run(async () =>
    {
        var w = new World("auto");
        w.Treatments.Actions = null;
        await w.Windows.LogSetChange();
        Assert.Empty(w.Logged(Kind.Site));
        Assert.True(w.Form.SetShown is { Problem: QuickActions.Failure.NotSaved, Stored: null });
        w.Treatments.Actions = w.Model;
        await w.Form.Commit();
        Assert.Single(w.Logged(Kind.Site));
    });

    /// <summary>A new reservoir nobody answered about opens the set's side at its time, once; an alert or a card's pill
    /// never does.</summary>
    [Fact]
    public Task ANewReservoirOpensTheSet() => MainThread.Run(() =>
    {
        var w = new World("refill");
        w.Windows.OpenAddTreatment(treatment: true);
        Assert.Equal(QuickSide.Treatment, w.Form.Quick?.Side);
        w.Form.Close();
        w.Windows.OpenAddTreatment();
        Assert.True(w.Form.Quick is { Side: QuickSide.Set } q && q.Reservoir is { } at && at < w.NowS && q.When.Own == at);
        w.Form.Close();
        w.Windows.OpenAddTreatment();
        Assert.Equal(QuickSide.Treatment, w.Form.Quick?.Side);
    });

    /// <summary>A dose near a bolus of the pump is asked about, one further than half an hour from it isn't.</summary>
    [Fact]
    public Task TheSameInsulinIsAskedAbout() => MainThread.Run(async () =>
    {
        var w = new World("auto");
        var bolus = w.Model.Pump.Boluses.First(b => b.Unconfirmed);
        w.Windows.OpenAddTreatment(treatment: true);
        w.Form.Type(Kind.Rapid, "3");
        w.Form.When = new TreatmentForm.When(bolus.T + 600);
        await w.Form.Commit();
        Assert.Equal("Already given by your pump?", w.Form.Asking?.Title);
        Assert.DoesNotContain(w.Model.TreatmentLog.Entries, t => t.A == 3);
        w.Form.Asking!.Cancelled();
        await MainThread.Until(() => !w.Form.Busy);
        w.Form.When = new TreatmentForm.When(bolus.T + PumpList.NearS + 1);
        await w.Form.Commit();
        Assert.Contains(w.Model.TreatmentLog.Entries, t => t is { K: Kind.Rapid, A: 3 });
    });
}

/// <summary>THE kinds' order's facts on this PC (<c>AppModel.KindFacts</c>): the newest reading while fresh, the low
/// alert's threshold in force; never a pen read (a PC reads no pens). The rule itself: <c>KindOrderTests</c>.</summary>
public class KindFactsTests
{
    static Kind Focus(AppModel m) => KindOrder.Focus(m.KindFacts, m.Now.ToUnixTimeSeconds());

    [Fact]
    public Task TheFreshReadingAgainstTheLowThreshold() => MainThread.Run(() =>
    {
        var m = new FixtureWorld().App;
        m.Glucose = FixtureModel.Scene.Low;
        Assert.True(m.KindFacts is { Reading: < 70, LowBelow: 70, Pen: null } && Focus(m) == Kind.Carbs);
        // 25 min old: nothing is known now, the usual order
        m.Glucose = FixtureModel.Scene.Quiet;
        Assert.Null(m.KindFacts.Reading);
        Assert.Equal(KindOrder.Usual, KindOrder.Of(m.KindFacts with { Ringing = [] }, m.Now.ToUnixTimeSeconds()));
    });

    /// <summary>A pump linked: its boluses come in by themselves, so carbs first. <i>I use an insulin pump</i> alone
    /// isn't one.</summary>
    [Fact]
    public Task APumpLinked() => MainThread.Run(async () =>
    {
        var none = new FixtureWorld(settings: s => s.Set(PumpSystem.MiniMed.RawValue, WindowsSettings.SourcePump)).App;
        Assert.True(!none.KindFacts.Pump && none.LogsSetChanges);
        var linked = new FixtureWorld("set-late").App;
        Assert.True(linked.KindFacts.Pump && linked.LogsSetChanges && Focus(linked) == Kind.Carbs);
        Assert.Equal(CareLevel.Ok, linked.SetBadge?.Level);
        // without the change she logged since, the set the pump knows is a day late
        var logged = linked.TreatmentLog.Entries.Single(t => t.K == Kind.Site);
        Assert.True(await linked.Send(logged with { Del = true, U = logged.U + 1 }));
        Assert.Equal(CareLevel.Error, linked.SetBadge?.Level);
    });
}
#endif
