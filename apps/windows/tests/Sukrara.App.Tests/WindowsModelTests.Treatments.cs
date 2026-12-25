// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;
using Kind = Sukrara.Core.Treatment.Kind;
using Origin = Sukrara.Core.Treatment.Origin;
using Row = Sukrara.App.TreatmentsModel.Row;
using When = Sukrara.Core.TreatmentForm.When;

namespace Sukrara.App.Tests;

// The treatment suites of the Mac's WindowsModelTests.swift, over the same names.

/// <summary>Keeps what was sent, and answers <see cref="Accept"/>, or what <see cref="Answer"/> does.</summary>
sealed class RecordingSender : TreatmentActions
{
    public List<Treatment> Sent { get; } = [];
    public bool Accept { get; set; } = true;
    /// <summary>The log's answer to an entry when it comes later, or never.</summary>
    public Func<Treatment, Task<bool>>? Answer { get; set; }

    public Task<bool> Send(Treatment treatment)
    {
        Sent.Add(treatment);
        return Answer?.Invoke(treatment) ?? Task.FromResult(Accept);
    }
}

/// <summary>Add treatment's time button, quiet line and the Treatments page's days.</summary>
public class AddTreatmentFormTests
{
    static readonly DateTimeOffset now = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
    static readonly long n = now.ToUnixTimeSeconds();

    [Fact]
    public void TheTimeButtonsWords()
    {
        string Label(long ago) => WhenButton.Label(new When(n - ago), now);
        // the same clock time some days ago, whatever the clock changed in between
        DateTimeOffset DaysAgo(int days) =>
            TimeZoneInfo.Local.Moments(TimeZoneInfo.Local.LocalTime(n).AddDays(-days))[0];
        string LabelOf(int days) => WhenButton.Label(new When(DaysAgo(days).ToUnixTimeSeconds()), now);
        Assert.Equal("Now", WhenButton.Label(new When(), now));
        Assert.Equal("15 min ago", WhenButton.Label(new When(new When.Picked.Ago(15)), now));
        // any time in the last hour counts too
        Assert.Equal("20 min ago", Label(20 * 60));
        Assert.Equal("59 min ago", Label(59 * 60 + 59));
        Assert.StartsWith("Today ", Label(30));
        Assert.StartsWith("Yesterday ", LabelOf(1));
        // an older day by its name, with the year when it is another
        var then = DaysAgo(5);
        Assert.Equal($"{Clock.NamedDay(DateOnly.FromDateTime(then.DateTime))} {Clock.Time(then)}", LabelOf(5));
        Assert.Contains($"{DaysAgo(400).Year}", LabelOf(400));
        // later than now keeps its words
        var tomorrow = new When(new When.Picked.At(TreatmentForm.Day.Of(n).Adding(1), 600));
        var ten = TimeZoneInfo.Local.Moments(TimeZoneInfo.Local.LocalTime(n).Date.AddDays(1).AddHours(10))[0];
        Assert.EndsWith(Clock.Time(ten), WhenButton.Label(tomorrow, now));
    }

    [Fact]
    public void QuietLineSaysWhatTheEntriesQuiet()
    {
        var s = new AlertSettings();
        Assert.Equal("Highs quiet for 1 h · lows quiet for 15 min", TreatmentQuietNote.Of(true, true, n, n, s, false));
        Assert.Equal("Lows quiet for 5 min", TreatmentQuietNote.Of(false, true, n - 600, n, s, false));
        Assert.Null(TreatmentQuietNote.Of(true, false, n, n, s, mirroring: true));
        Assert.Null(TreatmentQuietNote.Of(false, true, n - 3600, n, s, false));
        Assert.Null(TreatmentQuietNote.Of(true, true, n, n, s with { On = false }, false));
    }

    [Fact]
    public void ThePageShows31DaysByDay()
    {
        long[] agos = [0, 1, 3600, 86_400 + 60, 30 * 86_400, 32 * 86_400];
        var rows = agos.Select((ago, i) => new Row(new Treatment(Kind.Carbs, 10, n - ago, 1, Origin.Phone, Id: $"{i}"), null));
        var days = TreatmentsModel.ByDay(rows.Reverse(), now, zone: TimeZoneInfo.Utc);
        // newest first, nothing older than 31 days
        Assert.Equal(["0", "1", "2", "3", "4"], days.SelectMany(d => d.Rows).Select(r => r.Id));
        Assert.Equal(days.Count, days.Select(d => d.Day).Distinct().Count());
    }

    /// <summary>The pump's piles and automatic runs sit between her entries by time (docs/50 "Treatments"; Android's
    /// <c>TreatmentListTest</c> the same), and a pump bolus reads as the pump says it.</summary>
    [Fact]
    public void ThePageAddsThePumpsRows()
    {
        var meal = new Treatment(Kind.Rapid, 2.1, n - 100 * 60, 1, Origin.Phone, Id: "meal");
        var pump = new PumpState
        {
            Doses = [.. new[] { -130, -110, -90, -80 }.Select(m => new AutoDose(n + m * 60, 0.5, Bolus: true))],
            Boluses =
            [
                new PumpBolusDetail("u", n - 3600, Delivered: 1.5, Programmed: 1.5, Unconfirmed: true),
                new PumpBolusDetail(
                    "b", meal.T, Treatment: "meal", Delivered: 2.1, Programmed: 4, Ended: BolusEnd.Cancelled),
            ],
        };
        var days = TreatmentsModel.ByDay([new Row(meal, null)], now, pump, TimeZoneInfo.Utc);
        Assert.Equal(
            ["pile-u", $"run-{n - 90 * 60}", "meal", $"run-{n - 130 * 60}"], days.SelectMany(d => d.Rows).Select(r => r.Id));
        var bolus = TreatmentsModel.Bolus(meal, pump);
        Assert.Equal(new BolusText(BolusLook.Short, 2.1, Of: 4), bolus);
        Assert.Equal("2.1 of 4u rapid insulin", TreatmentsView.Title(meal, [], bolus));
        // as the page draws them: read-only, with the lock's words
        var model = new TreatmentsModel([new Row(meal, TreatmentDeliveryState.Sent)], canWrite: true, actions: null);
        var lines = days.SelectMany(d => d.Rows)
            .Select(i => TreatmentRow.Of(i, model, pump, model.PumpEntries(pump), [], now)).ToList();
        Assert.All(lines, l => Assert.True(l is { FromPump: true, CanChange: false, Elsewhere: not null }));
        Assert.Equal(
            ["1.5u?", "Automatic: 2 doses, 1u", "2.1 of 4u rapid insulin", "Automatic: 2 doses, 1u"], lines.Select(l => l.Title));
    }
}

public class TreatmentsUndoTests
{
    internal static readonly Treatment Mine = new(Kind.Rapid, 4, 1000, 1, Origin.Mac, Id: "a");
    static readonly Treatment phones = new(Kind.Carbs, 30, 900, 1, Origin.Phone, Id: "b");
    static readonly Dictionary<string, TreatmentDeliveryState> accepted = new() { ["a"] = TreatmentDeliveryState.Accepted };

    readonly FakeClock clock = new(DateTimeOffset.FromUnixTimeSeconds(2000));
    readonly RecordingSender sender = new();

    TreatmentsModel Model(TreatmentDeliveryState? delivery = TreatmentDeliveryState.Accepted, Treatment? entry = null) =>
        new([new Row(entry ?? Mine, delivery)], canWrite: true, sender, clock);

    [Fact]
    public async Task DeleteSendsATombstoneAndUndoBringsItBack()
    {
        var m = Model();
        Assert.True(await m.Delete(m.Rows[0]));
        Assert.True(m.Rows.Count == 0 && m.UndoAvailable);
        Assert.True(sender.Sent[^1].Del);
        clock.Advance(5);
        Assert.True(await m.UndoLast());
        Assert.Equal([new Row(Mine with { U = sender.Sent[^1].U }, TreatmentDeliveryState.Sending)], m.Rows);
        Assert.False(sender.Sent[^1].Del);
        Assert.True(sender.Sent[^1].U > sender.Sent[0].U);
    }

    /// <summary>#315: a set change that can't be stored is never listed as logged, corrected or deleted; saved again,
    /// it is.</summary>
    [Fact]
    public async Task ASetChangeIsLoggedOnlyOnceItIsStored()
    {
        var m = new TreatmentsModel([], canWrite: true, sender, clock);
        var change = new Treatment(Kind.Site, 0, 1000, 1, Origin.Mac, Id: "s", St: "minimed-quick-set", Sd: 3);
        sender.Accept = false;
        Assert.Equal(LogAnswer.Refused, await m.Log(change));
        Assert.Empty(m.Rows);
        sender.Accept = true;
        Assert.Equal(LogAnswer.Logged, await m.Log(change));
        // the same entry, as a newer version of the one that was refused
        Assert.True(sender.Sent[1].U > sender.Sent[0].U);
        Assert.Equal([new Row(change with { U = sender.Sent[1].U }, TreatmentDeliveryState.Sending)], m.Rows);
        // corrected: the stored one stays as it is until the new version is in the log
        var corrected = change with { St = "minimed-extended", Sd = 7 };
        sender.Accept = false;
        Assert.Equal(LogAnswer.Refused, await m.Log(corrected, correcting: m.Rows[0]));
        Assert.True(m.Rows[0].Treatment.St == "minimed-quick-set" && !m.UndoAvailable);
        Assert.False(await m.Delete(m.Rows[0]));
        Assert.Equal(["s"], m.Rows.Select(r => r.Id));
        sender.Accept = true;
        Assert.Equal(LogAnswer.Logged, await m.Log(corrected, correcting: m.Rows[0]));
        Assert.True(m.Rows[0].Treatment.St == "minimed-extended" && m.UndoAvailable);
        Assert.True(m.Rows[0].Treatment.U > change.U);
    }

    [Fact]
    public async Task UndoEndsAfterTenSeconds()
    {
        var m = Model();
        await m.Delete(m.Rows[0]);
        Assert.Empty(m.Rows);
        clock.Advance(TreatmentsModel.UndoSeconds + 0.1);
        Assert.False(m.UndoAvailable);
        await m.UndoLast();
        Assert.Empty(m.Rows);
        Assert.Single(sender.Sent);
    }

    [Fact]
    public async Task EditSendsANewerVersionAndUndoTakesItBack()
    {
        var m = Model();
        Assert.Equal(LogAnswer.Logged, await m.Edit(m.Rows[0], 5.5, "", 1100));
        Assert.Equal(
            [new Row(Mine with { A = 5.5, T = 1100, U = sender.Sent[0].U }, TreatmentDeliveryState.Sending)], m.Rows);
        Assert.True(sender.Sent[0].U > Mine.U);
        Assert.True(m.Undo is { Kind: TreatmentsModel.UndoKind.Changed, Shown.A: 5.5 });
        clock.Advance(3);
        Assert.True(await m.UndoLast());
        Assert.True(m.Rows[0].Treatment is { A: 4, T: 1000 } && !m.UndoAvailable);
        Assert.True(sender.Sent.Count == 2 && sender.Sent[1].U > sender.Sent[0].U && !sender.Sent[1].Del);
    }

    /// <summary>#324: an edit or an Undo this PC can't store (a full disk) changes nothing in the list, never says
    /// <i>Changed</i>, and can be tried again.</summary>
    [Fact]
    public async Task AnEditOrUndoThatCantBeStoredChangesNothing()
    {
        var m = Model();
        sender.Accept = false;
        Assert.Equal(LogAnswer.Refused, await m.Edit(m.Rows[0], 5.5, "", 1100));
        Assert.Equal([new Row(Mine, TreatmentDeliveryState.Accepted)], m.Rows);
        Assert.Null(m.Undo);
        sender.Accept = true;
        Assert.Equal(LogAnswer.Logged, await m.Edit(m.Rows[0], 5.5, "", 1100));
        sender.Accept = false;
        Assert.False(await m.UndoLast());
        Assert.True(m.Rows[0].Treatment.A == 5.5 && m.UndoAvailable);
        sender.Accept = true;
        Assert.True(await m.UndoLast());
        Assert.True(m.Rows[0].Treatment.A == 4 && !m.UndoAvailable);
    }

    /// <summary>The log is another program's: an answer can come late or never. After ten seconds the entry counts as not
    /// confirmed, and a yes that comes later lists it all the same.</summary>
    [Fact]
    public Task AnAnswerThatDoesntComeIsntWaitedForForEver() => MainThread.Run(async () =>
    {
        double? waited = null;
        var late = new TaskCompletionSource<bool>();
        sender.Answer = _ => late.Task;
        var m = new TreatmentsModel([], canWrite: true, sender, clock, (seconds, _) =>
        {
            waited = seconds;
            return Task.CompletedTask;
        });
        var entry = new Treatment(Kind.Rapid, 4, 1000, 1, Origin.Mac, Id: "a");
        Assert.Equal(LogAnswer.Unconfirmed, await m.Log(entry));
        Assert.True(waited == TreatmentsModel.AnswerSeconds && m.Rows.Count == 0 && !m.IsLogged("a"));
        // sent again: the same entry, a newer version of it
        Assert.Equal(LogAnswer.Unconfirmed, await m.Log(entry));
        Assert.Equal(["a", "a"], sender.Sent.Select(t => t.Id));
        Assert.True(sender.Sent[1].U > sender.Sent[0].U);
        late.SetResult(true);
        await MainThread.Until(() => m.IsLogged("a"));
        Assert.Equal(sender.Sent[1].U, Assert.Single(m.Rows).Treatment.U);
    });

    /// <summary>A delete nobody confirmed didn't happen for all this PC knows; confirmed late, it did.</summary>
    [Fact]
    public Task ADeleteThatIsntConfirmedBringsTheEntryBack() => MainThread.Run(async () =>
    {
        var late = new TaskCompletionSource<bool>();
        sender.Answer = _ => late.Task;
        var m = new TreatmentsModel(
            [new Row(Mine, TreatmentDeliveryState.Accepted)], canWrite: true, sender, clock, (_, _) => Task.CompletedTask);
        Assert.False(await m.Delete(m.Rows[0]));
        Assert.Equal([Mine], m.Rows.Select(r => r.Treatment));
        late.SetResult(true);
        await MainThread.Until(() => m.Rows.Count == 0);
        Assert.Empty(m.Rows);
    });

    /// <summary>Two presses of <i>Log set change</i> are one change: while the first is on its way, and for some seconds
    /// after it is in the log. Taken back, or some time later, it is another one.</summary>
    [Fact]
    public Task TwoQuickPressesAreOneSetChange() => MainThread.Run(async () =>
    {
        var m = new TreatmentsModel([], canWrite: true, sender, clock, (_, _) => new TaskCompletionSource().Task);
        Treatment Press() => new(Kind.Site, 0, clock.Now.ToUnixTimeSeconds(), 1, Origin.Mac, St: "minimed-extended", Sd: 7);
        var answer = new TaskCompletionSource<bool>();
        sender.Answer = _ => answer.Task;
        var (first, second) = (m.LogSetChange(Press()), m.LogSetChange(Press()));
        answer.SetResult(true);
        Assert.Equal((await first).Change.Id, (await second).Change.Id);
        sender.Answer = null;
        clock.Advance(TreatmentsModel.SamePress - 1);
        Assert.Equal((await first).Change, (await m.LogSetChange(Press())).Change);
        Assert.Single(sender.Sent);
        clock.Advance(2);
        await m.LogSetChange(Press());
        Assert.Equal(2, m.Rows.Count);
        Assert.True(await m.Delete(m.Rows[0]));
        await m.LogSetChange(Press());
        Assert.Equal(2, m.Rows.Count);
        // nobody confirmed it: the next press sends the same change again
        sender.Accept = false;
        clock.Advance(60);
        var refused = await m.LogSetChange(Press());
        clock.Advance(60);
        sender.Accept = true;
        var again = await m.LogSetChange(Press());
        Assert.True(refused.Answer == LogAnswer.Refused && again.Answer == LogAnswer.Logged);
        Assert.Equal(refused.Change.Id, again.Change.Id);
    });

    [Fact]
    public async Task AnEditWithoutAChangeSendsNothing()
    {
        var m = Model(TreatmentDeliveryState.Sent);
        Assert.Equal(LogAnswer.Logged, await m.Edit(m.Rows[0], 4, "", 1000));
        Assert.Empty(sender.Sent);
        Assert.Null(m.Undo);
    }

    [Fact]
    public async Task AChangedEntryStaysListedWhileItsUndoIsOffered()
    {
        var m = Model(TreatmentDeliveryState.Sent);
        await m.Edit(m.Rows[0], 6, "", 1000);
        m.Sync([Mine with { A = 6, O = Origin.Follower }], accepted, canWrite: true);
        Assert.True(m.Rows is [{ Treatment.A: 6, Delivery: TreatmentDeliveryState.Accepted }]);
    }

    /// <summary>The runtime keeps this PC's entries as <c>o: follower</c> (how every writer sends them): they stay this
    /// PC's to edit and delete by their delivery state; another follower's entry never is.</summary>
    [Fact]
    public void OwnEntriesStayChangeableInTheRuntimesCopy()
    {
        var m = new TreatmentsModel([], canWrite: true, actions: null);
        var own = Mine with { O = Origin.Follower };
        var other = new Treatment(Kind.Carbs, 20, 950, 1, Origin.Follower, Id: "c");
        m.Sync([own, other, phones], accepted, canWrite: true);
        Assert.Equal([true, false, false], m.Rows.Select(m.CanChange));
        Assert.Equal("Logged on this PC", TreatmentsView.LoggedBy(own, mine: true));
        Assert.Equal("Logged on Ana's phone", TreatmentsView.LoggedBy(phones, wearer: "Ana"));
        m.Sync([own], accepted, canWrite: false);
        Assert.False(m.CanChange(m.Rows[0]));
    }

    [Fact]
    public void TheEditDialogParsesLikeAddTreatment()
    {
        Assert.Equal("4", EditTreatmentForm.TextOf(Mine));
        Assert.Equal((4.5, ""), EditTreatmentForm.EditedOf(Mine, "4,5"));
        Assert.Equal((4.5, ""), EditTreatmentForm.EditedOf(Mine, "4.5"));
        Assert.Null(EditTreatmentForm.EditedOf(Mine, "150"));
        Assert.Equal((30, ""), EditTreatmentForm.EditedOf(phones, "30.4"));
        var note = new Treatment(Kind.Note, 0, 1000, 1, Origin.Mac, "Walk", Id: "n");
        Assert.Equal((0, "Run"), EditTreatmentForm.EditedOf(note, "  Run "));
        Assert.Null(EditTreatmentForm.EditedOf(note, " "));
    }

    [Fact]
    public async Task ThePhonesEntriesCantBeChanged()
    {
        var m = Model(delivery: null, phones);
        Assert.False(m.CanChange(m.Rows[0]));
        Assert.False(await m.Delete(m.Rows[0]));
        Assert.Equal(LogAnswer.Refused, await m.Edit(m.Rows[0], 5, "", 900));
        Assert.Single(m.Rows);
        Assert.Empty(sender.Sent);
    }

    [Fact]
    public async Task RefusedSendShowsFailedAndRetrySendsAgain()
    {
        sender.Accept = false;
        var m = new TreatmentsModel([], canWrite: true, sender, clock);
        await m.Add([Mine]);
        Assert.Equal(TreatmentDeliveryState.Failed, m.Rows[0].Delivery);
        // the log never had it: what the log says next doesn't take it away
        m.Sync([phones], accepted, canWrite: true);
        Assert.Equal(["a", "b"], m.Rows.Select(r => r.Id));
        sender.Accept = true;
        await m.Retry(m.Rows[0]);
        Assert.True(m.Rows[0].Delivery == TreatmentDeliveryState.Sending && sender.Sent.Count == 2);
    }

    /// <summary>Two rows with one id (a log's and the pump's) are no reason to stop the app.</summary>
    [Fact]
    public void AnEntryListedTwiceIsShown()
    {
        var m = new TreatmentsModel([], canWrite: true, actions: null);
        m.Sync([Mine, Mine], accepted, canWrite: true);
        m.Sync([Mine, Mine], accepted, canWrite: true);
        var pump = new PumpState { Doses = [new AutoDose(1000, 0.5, Bolus: true)] };
        Assert.NotEmpty(TreatmentsModel.ByDay(m.Rows, DateTimeOffset.FromUnixTimeSeconds(2000), pump, TimeZoneInfo.Utc));
    }
}

/// <summary>The Treatments page's rows (#207): the glucose then, and the delivery shown only while it says something.
/// </summary>
public class TreatmentRowTests
{
    static DateTimeOffset At(double s) => DateTimeOffset.FromTimeIntervalSince1970(s);
    static readonly Reading[] readings = [new(At(1000), 100), new(At(1300), 120), new(At(1600), 140)];

    [Fact]
    public void GlucoseThenIsTheNearestReadingWithinFiveMinutes()
    {
        var check = new Check();
        // a tie: the earlier reading; before the first and after the last, up to 5 min away
        foreach (var (at, want) in new (double, int?)[]
        {
            (1290, 120), (1000, 100), (1500, 140), (1150, 100), (1450, 120), (700, 100), (1900, 140), (699, null), (1901, null),
        }) check.Equal(want, TreatmentsModel.GlucoseThen(readings, At(at))?.Mgdl, $"at {at}");
        check.Done(9);
        Assert.Null(TreatmentsModel.GlucoseThen([], At(1000)));
        Assert.Equal(100, TreatmentsModel.GlucoseThen(readings, new Row(TreatmentsUndoTests.Mine, null))?.Mgdl);
    }

    [Fact]
    public void DeliveryShowsOnlyWhenItSaysSomething()
    {
        var now = At(5000);
        Assert.Equal(
            TreatmentsModel.DeliveryShown.Sending, TreatmentsModel.Shown(TreatmentDeliveryState.Sending, null, now));
        Assert.Equal(TreatmentsModel.DeliveryShown.Failed, TreatmentsModel.Shown(TreatmentDeliveryState.Failed, null, now));
        Assert.Null(TreatmentsModel.Shown(TreatmentDeliveryState.Sent, null, now));
        Assert.Null(TreatmentsModel.Shown(TreatmentDeliveryState.Accepted, null, now));
        Assert.Equal(
            TreatmentsModel.DeliveryShown.Accepted, TreatmentsModel.Shown(TreatmentDeliveryState.Accepted, At(5001), now));
        Assert.Null(TreatmentsModel.Shown(TreatmentDeliveryState.Accepted, now, now));
        Assert.Null(TreatmentsModel.Shown(null, At(5001), now));
    }

    [Fact]
    public async Task AnEntryAcceptedWhileWatchedShowsItsCheckForThreeSeconds()
    {
        var clock = new FakeClock(At(2000));
        var m = new TreatmentsModel([], canWrite: true, new RecordingSender(), clock);
        var accepted = new Dictionary<string, TreatmentDeliveryState> { ["a"] = TreatmentDeliveryState.Accepted };
        await m.Add([TreatmentsUndoTests.Mine]);
        Assert.Equal(TreatmentsModel.DeliveryShown.Sending, m.Shown(m.Rows[0]));
        m.Set("a", TreatmentDeliveryState.Sent);
        Assert.Null(m.Shown(m.Rows[0]));
        m.Sync([TreatmentsUndoTests.Mine], accepted, canWrite: true);
        Assert.Equal(TreatmentsModel.DeliveryShown.Accepted, m.Shown(m.Rows[0]));
        clock.Advance(TreatmentsModel.AcceptedSeconds - 0.1);
        m.DropAcceptedShown();
        Assert.Equal(TreatmentsModel.DeliveryShown.Accepted, m.Shown(m.Rows[0]));
        clock.Advance(0.2);
        Assert.Null(m.Shown(m.Rows[0]));
        // the page's fade-out clears it; a later sync of the same state shows nothing again
        m.DropAcceptedShown();
        m.Sync([TreatmentsUndoTests.Mine], accepted, canWrite: true);
        Assert.Null(m.Shown(m.Rows[0]));
        Assert.Empty(m.JustAccepted);
    }

    [Fact]
    public void EntriesAlreadyAcceptedWhenTheyFirstArriveShowNoCheck()
    {
        var m = new TreatmentsModel([], canWrite: true, actions: null);
        m.Sync(
            [TreatmentsUndoTests.Mine],
            new Dictionary<string, TreatmentDeliveryState> { ["a"] = TreatmentDeliveryState.Accepted }, canWrite: true);
        Assert.Null(m.Shown(m.Rows[0]));
        m.Set("a", TreatmentDeliveryState.Accepted);
        Assert.Null(m.Shown(m.Rows[0]));
    }
}
