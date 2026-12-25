// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Core;
using When = Sukrara.Core.TreatmentForm.When;

namespace Sukrara.App;

/// <summary>The kinds' names and units (their badge is the chart's marker:
/// <c>GlucoseCard.TreatmentBadge</c>).</summary>
static class TreatmentKindLook
{
    public static string Name(Treatment.Kind k) => k switch
    {
        Treatment.Kind.Rapid => L10n.T("Rapid"),
        Treatment.Kind.Long => L10n.T("Long"),
        Treatment.Kind.Carbs => L10n.T("Carbs"),
        Treatment.Kind.Note => L10n.T("Note"),
        _ => L10n.T("Set changed"),
    };

    public static string Unit(Treatment.Kind k) => k == Treatment.Kind.Carbs ? "g" : "u";
}

/// <summary>An amount of rapid, long or carbs, typed or stepped: rapid in 0.5u steps, long in 1u, carbs in 5g, within
/// the form's limits (<see cref="TreatmentForm"/>). Add treatment and Edit treatment.</summary>
static class AmountField
{
    /// <summary><paramref name="text"/> one step up (<paramref name="sign"/> 1) or down (−1), written as numbers are
    /// here. </summary>
    public static string Stepped(Treatment.Kind kind, string text, int sign)
    {
        var grams = kind == Treatment.Kind.Carbs;
        var step = kind == Treatment.Kind.Rapid ? 0.5 : grams ? 5 : 1;
        return L10n.Decimal(NumberField.Stepped(
            text, sign * step, grams ? 1 : 0.5, grams ? TreatmentForm.MaxGrams : TreatmentForm.MaxUnits,
            grams ? 0 : 1));
    }
}

/// <summary>Add treatment without its controls (the Mac's <c>AddTreatmentView</c>), so that what is saved is tested:
/// Rapid, Long and Carbs, a Note, and when they happened. One thing is open at a time: the time unfolds under the title
/// line, and a field taking the cursor folds it. Enter saves, Esc folds the time, then cancels. For a pump user
/// <i>Treatment</i> | <i>Set</i> has the title's place (<see cref="Quick"/>): <i>Set</i> is the set change, with a time
/// of its own.</summary>
sealed class AddTreatmentForm
{
    readonly TimeSource clock;
    readonly Treatment.Kind initialFocus;
    /// <summary>Where the cursor was when the time unfolded, and where it goes back to.</summary>
    Treatment.Kind? left;
    ValueList<string> setIds;
    When when;
    /// <summary>What was sent and isn't known to be in the log, with the time picked then.</summary>
    readonly Dictionary<Treatment.Kind, (Treatment Entry, When.Picked Pick)> sent = [];
    /// <summary>What came of the last save, if it isn't all logged.</summary>
    LogAnswer? problem;
    /// <summary>A question was answered, and what follows from it isn't done yet.</summary>
    bool answering;

    /// <param name="focus">THE kinds' order's first (<see cref="KindOrder"/>): the cursor starts in it.</param>
    /// <param name="quick">A pump user's two sides; null = only treatments, as for a pen user.</param>
    public AddTreatmentForm(
        Treatment.Kind focus, QuickActions? quick = null, TreatmentForm.Fields? fields = null, When? when = null,
        TimeSource? clock = null)
    {
        this.clock = clock ?? new SystemClock();
        initialFocus = focus;
        Quick = quick;
        Fields = fields ?? new TreatmentForm.Fields();
        this.when = when ?? new When();
        setIds = quick?.SetIds ?? [];
        Cursor = SetShown == null ? focus : null;
        if (quick == null) return;
        quick.SideChanged += SideChanged;
        quick.Changed += Refresh;
    }

    /// <summary>Something the window shows changed.</summary>
    public event Action? Changed;
    /// <summary>The cursor belongs in <see cref="Cursor"/> now.</summary>
    public event Action? CursorMoved;

    public QuickActions? Quick { get; }
    /// <summary>The quiet line for entries logged at a time (epoch s): rapid insulin, carbs; null = nothing to say.
    /// </summary>
    public Func<bool, bool, long, string?> Quiet { get; init; } = (_, _, _) => null;
    /// <summary>Every pen entry close enough in time to be the same injection as an insulin in the entries.</summary>
    public Func<ValueList<Treatment>, ValueList<Treatment>> PenDuplicates { get; init; } = _ => [];
    /// <summary>The pump's boluses near a rapid dose in the entries (<see cref="PumpList.Near"/>).</summary>
    public Func<ValueList<Treatment>, ValueList<(long T, double Units)>> PumpDuplicates { get; init; } = _ => [];
    /// <summary>Logs the entries, waited for, and says what came of each, in their order. The Mac's window closes before
    /// it knows; here a dose that isn't in the log is still in the window, and it says so.</summary>
    public required Func<ValueList<Treatment>, Task<ValueList<LogAnswer>>> Save { get; init; }
    /// <summary>Whether the log has the last version sent of an entry, by its id.</summary>
    public Func<string, bool> IsLogged { get; init; } = _ => false;
    /// <summary>Closes the window: everything is saved, or it was cancelled.</summary>
    public required Action Close { get; init; }
    /// <summary>Opens the log, to look whether an entry nobody confirmed is there.</summary>
    public Action OpenLog { get; init; } = () => { };
    /// <summary>What the field of a kind holds on screen at this moment; null = there is no such field. Save asks it:
    /// what is logged is what the person sees, never only what the form heard last.</summary>
    public Func<Treatment.Kind, string?> Held { get; set; } = _ => null;

    public TreatmentForm.Fields Fields { get; private set; }
    /// <summary>The time is unfolded.</summary>
    public bool TimeOpen { get; private set; }
    /// <summary>The field the cursor is in, or was last; null = in none.</summary>
    public Treatment.Kind? Cursor { get; private set; }
    /// <summary>A save is on its way (the buttons and the fields wait).</summary>
    public bool Storing { get; private set; }
    /// <summary>A save, or what an answer to its question started, isn't done: the window can't close.</summary>
    public bool Busy => Storing || answering;
    /// <summary>The person closed the window while a save was on its way: it closes once that is in the log, and stays if
    /// it isn't.</summary>
    public bool Leaving { get; private set; }
    /// <summary>What nobody had confirmed is in the log, and something else stands in its field now, in words.</summary>
    public string? Landed { get; private set; }
    /// <summary>Everything is in the log: the window closes.</summary>
    public bool Saved { get; private set; }
    /// <summary>The question Save asks first: the same insulin logged twice counts twice as active, and can keep a high
    /// quiet, so Enter doesn't answer it.</summary>
    public Question? Asking { get; private set; }

    public DateTimeOffset Now => clock.Now;
    long NowS => Now.ToUnixTimeSeconds();

    /// <summary>The set's side shows: the time, the note and the buttons are about the set change.</summary>
    public QuickActions? SetShown => Quick is { Side: QuickSide.Set } q ? q : null;

    void Tell() => Changed?.Invoke();

    // MARK: what is typed

    /// <summary>The time of the side shown.</summary>
    public When When
    {
        get => SetShown?.When ?? when;
        set
        {
            // what is saved is what the window shows
            if (Busy || Asking != null) { }
            else if (SetShown is { } q) q.When = value;
            else when = value;
            Tell();
        }
    }

    /// <summary>The note of the side shown.</summary>
    public string Note => SetShown?.Note ?? Fields.Note;

    public string TextOf(Treatment.Kind kind) => kind switch
    {
        Treatment.Kind.Rapid => Fields.Rapid,
        Treatment.Kind.Long => Fields.Long,
        Treatment.Kind.Carbs => Fields.Carbs,
        _ => Note,
    };

    /// <summary>What was typed in <paramref name="kind"/>'s field, and what the field keeps of it. Nothing while a save
    /// is on its way: what is saved is what the window shows.</summary>
    public void Type(Treatment.Kind kind, string typed)
    {
        // nor while a question asks about it
        if (Busy || Asking != null)
        {
            Tell();
            return;
        }
        Take(kind, typed);
        Tell();
    }

    void Take(Treatment.Kind kind, string typed)
    {
        if (kind == Treatment.Kind.Note && SetShown is { } q) q.Note = TreatmentForm.FilterNote(typed, q.Note);
        else
            Fields = With(
                kind, kind == Treatment.Kind.Note
                    ? TreatmentForm.FilterNote(typed, Fields.Note) : TreatmentForm.FilterAmount(typed));
    }

    /// <summary>Takes what the fields hold now.</summary>
    void Hear()
    {
        foreach (var kind in (Treatment.Kind[])[.. KindOrder.Usual, Treatment.Kind.Note])
            if (Held(kind) is { } text && text != TextOf(kind)) Take(kind, text);
        Tell();
    }

    TreatmentForm.Fields With(Treatment.Kind kind, string text) => kind switch
    {
        Treatment.Kind.Rapid => Fields with { Rapid = text },
        Treatment.Kind.Long => Fields with { Long = text },
        Treatment.Kind.Carbs => Fields with { Carbs = text },
        _ => Fields with { Note = text },
    };

    /// <summary>The stepper beside an amount, and the arrow keys.</summary>
    public void Step(Treatment.Kind kind, int sign) => Type(kind, AmountField.Stepped(kind, TextOf(kind), sign));

    public bool IsInvalid(Treatment.Kind kind) =>
        TreatmentForm.Parse(TextOf(kind), grams: kind == Treatment.Kind.Carbs) is TreatmentForm.Amount.Invalid;

    /// <summary>An amount on the side shown is over its limit.</summary>
    public bool HasInvalidAmount => SetShown == null && Fields.HasInvalidAmount;

    /// <summary>"96 / 100" once the note is nearly full (UTF-8 bytes); null before.</summary>
    public (string Text, string Spoken)? NoteRoom
    {
        get
        {
            var bytes = Encoding.UTF8.GetByteCount(Note);
            if (bytes <= Treatment.NoteBytes - 20) return null;
            var room = Treatment.NoteBytes - bytes;
            return ($"{bytes} / {Treatment.NoteBytes}", L10n.F($"{room} characters left"));
        }
    }

    /// <summary>Which alerts the entries will quiet. A time later than now isn't saved: it quiets nothing.</summary>
    public string? QuietLine
    {
        get
        {
            bool Has(Treatment.Kind k) => Fields.Amounts.Any(a => a.Kind == k && a.Amount is TreatmentForm.Amount.Value);
            return SetShown == null && when.Resolve(NowS) is { } at
                ? Quiet(Has(Treatment.Kind.Rapid), Has(Treatment.Kind.Carbs), at) : null;
        }
    }

    /// <summary>What was typed isn't known to be in the log, in words; null = nothing to say.</summary>
    public string? Problem =>
        SetShown is { } q ? q.Problem is { } p ? SetChangeText.Problem(p, q.Now().Word) : null
        : problem is { } answer ? TreatmentsView.Problem(answer, L10n.T("Treatment not saved. Try again.")) : Landed;

    /// <summary>Nobody confirmed it: the window offers to look at the log.</summary>
    public bool Unconfirmed =>
        SetShown is { } q ? q.Problem == QuickActions.Failure.Unconfirmed : problem == LogAnswer.Unconfirmed;

    // MARK: one thing is open at a time

    /// <summary>The time button: unfolds the time, or folds it.</summary>
    public void ToggleTime()
    {
        if (TimeOpen)
        {
            Fold();
            return;
        }
        if (Busy) return;
        left = Cursor;
        Cursor = null;
        TimeOpen = true;
        if (Quick is { } q) q.Choosing = false;
        Tell();
    }

    /// <summary>Folds the time; the cursor goes back to where it was.</summary>
    public void Fold()
    {
        if (!TimeOpen) return;
        TimeOpen = false;
        MoveCursor(left);
    }

    /// <summary>The cursor went into a field: what is open closes.</summary>
    public void CursorIn(Treatment.Kind field)
    {
        Cursor = field;
        TimeOpen = false;
        if (Quick is { } q) q.Choosing = false;
        Tell();
    }

    /// <summary>Add treatment asked for again while it is open: the cursor goes to that field and nothing typed is
    /// lost. Not while the set's side or a question shows.</summary>
    public void Ask(Treatment.Kind field)
    {
        if (SetShown != null || Asking != null) return;
        CursorIn(field);
        CursorMoved?.Invoke();
    }

    void MoveCursor(Treatment.Kind? field)
    {
        Cursor = field;
        Tell();
        CursorMoved?.Invoke();
    }

    void SideChanged()
    {
        TimeOpen = false;
        MoveCursor(SetShown == null ? initialFocus : null);
    }

    /// <summary>The set was pressed, or one of its cards (null = the one before stays).</summary>
    public void OpenSets()
    {
        if (SetShown is not { } q || Busy) return;
        TimeOpen = false;
        Cursor = null;
        q.Choosing = true;
        Tell();
    }

    public void ChooseSet(string id)
    {
        if (SetShown is not { } q || Busy) return;
        q.Type = id;
        q.Choosing = false;
    }

    /// <summary>The minute, or something under the window, changed: "20 min ago" and a time later than now follow the
    /// clock, and a set added from here is chosen once it is on her list.</summary>
    public void Refresh()
    {
        if (Quick is { } q && q.SetIds is var ids && !ids.Equals(setIds))
        {
            setIds = ids;
            q.SetsChanged(ids);
        }
        Confirm();
        if (!Saved) Tell();
    }

    /// <summary>Esc closes the time first, or the sets' cards; then it cancels.</summary>
    public void Escape()
    {
        if (TimeOpen) Fold();
        else if (SetShown is { Choosing: true } q) q.Choosing = false;
        else Cancel();
    }

    /// <summary><i>Cancel</i>.</summary>
    public void Cancel()
    {
        if (Leave()) Close();
    }

    /// <summary>The person closes the window (<i>Cancel</i>, Esc, its ×). Not while a save is on its way: a dose that then
    /// isn't logged would be gone without a word.</summary>
    /// <returns>Whether it closes now.</returns>
    public bool Leave()
    {
        if (!Busy) return true;
        Leaving = true;
        Tell();
        return false;
    }

    // MARK: saving

    /// <summary>Why Save can't be pressed: a save on its way, nothing typed, an amount over its limit, a logged change
    /// not changed yet, or a time later than now.</summary>
    public Greyed? Greyed
    {
        get
        {
            var time = Greyed.Unless(!When.Later(NowS), L10n.T("Can't be in the future"));
            if (Greyed.During(Busy) is { } busy) return busy;
            if (SetShown is { } q) return Greyed.Unless(q.CanSave, L10n.T("Nothing changed yet")) ?? time;
            return Greyed.Unless(!Fields.HasInvalidAmount, TreatmentsView.Limits)
                ?? Greyed.Unless(Fields.CanSave, L10n.T("Type an amount or a note")) ?? time;
        }
    }

    /// <summary>Save: the side shown.</summary>
    public async Task Commit()
    {
        // one Enter can reach both the field and the button: save once
        if (Busy || Saved || Asking != null) return;
        Hear();
        if (Greyed != null) return;
        var now = Now;
        if (SetShown is { } q)
        {
            if (q.Entry(now) is { } change) await Log(q, change);
            return;
        }
        if (when.Resolve(now.ToUnixTimeSeconds()) is not { } at) return;
        var entries = Entries(at, now);
        // near a pen's entry or a pump bolus: the same insulin never twice without asking
        var found = Near(entries);
        if (found.IsEmpty) await Finish(entries);
        else Ask(found, entries, again: false);
    }

    /// <summary>What is typed, as entries at <paramref name="at"/>. What was sent before and isn't known to be in the log
    /// keeps its id, also with another amount: the first one may be there after all, and this corrects it instead of standing
    /// beside it. It keeps its time too, while no other was picked: that was when it happened.</summary>
    ValueList<Treatment> Entries(long at, DateTimeOffset now) =>
    [
        .. Fields.Treatments(at, TreatmentsModel.Millis(now)).Select(e => sent.TryGetValue(e.K, out var s)
            ? e with { Id = s.Entry.Id, T = s.Pick == when.Pick ? s.Entry.T : e.T } : e),
    ];

    /// <summary>What is in the log near the insulin typed, each oldest first.</summary>
    sealed record Asked(ValueList<Treatment> Pens, ValueList<(long T, double Units)> Pump)
    {
        public bool IsEmpty => Pens.Count == 0 && Pump.Count == 0;

        /// <summary>Every dose of <paramref name="other"/> is in this question, with no less insulin (a second injection can
        /// join one the pen logged).</summary>
        public bool Names(Asked other) =>
            other.Pens.All(o => Pens.Any(p => p.Id == o.Id && p.A >= o.A))
            && other.Pump.All(o => Pump.Any(p => p.T == o.T && p.Units >= o.Units));
    }

    Asked Near(ValueList<Treatment> entries) => new(PenDuplicates(entries), PumpDuplicates(entries));

    /// <summary>Asks before <paramref name="entries"/> are logged. <i>Cancel</i> saves nothing: everything stays typed
    /// (#389).</summary>
    void Ask(Asked found, ValueList<Treatment> entries, bool again)
    {
        Asking = TwiceQuestion(found.Pens, found.Pump, again, log: () => Answer(() => LogAnyway(found, entries))) with
        {
            Cancelled = () => Answer(() => Task.CompletedTask),
        };
        Tell();
    }

    /// <summary><i>Log anyway</i>: saves everything typed, unless a dose that the question didn't name is in the log by now
    /// (the pen read on the phone meanwhile, a bolus). Then a new question names that one too.</summary>
    Task LogAnyway(Asked asked, ValueList<Treatment> entries)
    {
        var found = Near(entries);
        if (asked.Names(found)) return Finish(entries);
        Ask(found, entries, again: true);
        return Task.CompletedTask;
    }

    /// <summary>The same insulin logged twice counts twice as active, and can keep a high quiet: no answer on Enter. One
    /// question names every dose that may be in the log already, as <i>Log anyway</i> logs all that is typed; without it
    /// nothing is saved and the form stays as it was (#389).</summary>
    /// <param name="again">A dose came while it was open.</param>
    public static Question TwiceQuestion(
        ValueList<Treatment> pens, ValueList<(long T, double Units)> pump, bool again, Action log)
    {
        string Text(bool spoken) => string.Join('\n',
        [
            .. pens.Select(p => PenLine(p, spoken)),
            .. pump.Select(p =>
            {
                var (amount, at) = (Units(p.Units, spoken), TreatmentsView.Time(p.T));
                return L10n.F($"Your pump gave {amount} at {at}");
            }),
            L10n.T("Log what you typed too?"),
        ]);
        return new Question(
            again ? L10n.T("Another dose was just logged")
                : pens.Count == 0 ? L10n.T("Already given by your pump?") : L10n.T("Already logged by the pen?"),
            Text(spoken: false), [new(L10n.T("Log anyway"), log)])
        { Spoken = Text(spoken: true) };
    }

    /// <summary>Once: a second click while the question closes answers nothing, nor does one whose window closed. Until
    /// what follows is done, or asks the next question, nothing else can be saved.</summary>
    void Answer(Func<Task> then)
    {
        if (Asking == null) return;
        Asking = null;
        answering = true;
        Tell();
        MainActor.Start(async () =>
        {
            try { await then(); }
            finally { (answering, Leaving) = (false, false); }
            if (!Saved) Tell();
        });
    }

    /// <summary>The window closed, also with a question on it: closing it answers nothing, and nothing is
    /// logged.</summary>
    public void WindowClosed() => Asking = null;

    /// <summary>"8.5u rapid at 12:40"; Narrator: "8.5 units rapid at 12:40".</summary>
    public static string PenLine(Treatment t, bool spoken = false)
    {
        var (amount, at) = (Units(t.A, spoken), TreatmentsView.Time(t.T));
        return t.K == Treatment.Kind.Long
            ? L10n.F($"{amount} long-acting at {at}") : L10n.F($"{amount} rapid at {at}");
    }

    static string Units(double a, bool spoken)
    {
        var n = TreatmentsView.Amount(a);
        return !spoken ? $"{n}u" : n == "1" ? L10n.T("1 unit") : L10n.F($"{n} units");
    }

    /// <summary>Logs everything typed; then the window goes on.</summary>
    async Task Finish(ValueList<Treatment> entries)
    {
        if (await Log(entries)) Next();
    }

    /// <summary>Logs <paramref name="entries"/>. What is in the log leaves the form at once, so saving again never logs
    /// it twice; what isn't, or isn't known to be, stays typed, and false says so.</summary>
    async Task<bool> Log(ValueList<Treatment> entries)
    {
        Storing = true;
        (problem, Landed) = (null, null);
        Tell();
        var answers = await Save(entries);
        Storing = false;
        foreach (var (e, answer) in entries.Zip(answers))
        {
            if (answer == LogAnswer.Logged)
            {
                sent.Remove(e.K);
                Fields = With(e.K, "");
                continue;
            }
            sent[e.K] = (e, when.Pick);
            // one nobody confirmed may be there: that is said of them all, and saving again is right for each
            if (problem != LogAnswer.Unconfirmed) problem = answer;
        }
        Leaving &= problem == null;
        Tell();
        return problem == null;
    }

    /// <summary>Everything typed on this side is logged.</summary>
    void Next()
    {
        // the set side still holds something she typed or picked: it shows instead of closing
        if (!Leaving && Quick is { Touched: true } q)
        {
            when = new When();
            q.Side = QuickSide.Set;
            return;
        }
        Done();
    }

    /// <summary><i>Delete</i>: the logged change the set's side corrects.</summary>
    public async Task DeleteChange()
    {
        if (SetShown is not { Stored: { } stored } q || Busy) return;
        Begin(q);
        var deleted = await q.Delete(stored);
        Storing = false;
        if (!deleted) q.Problem = QuickActions.Failure.NotDeleted;
        After(q, deleted);
    }

    /// <summary>A set change's write, waited for: only once it is in the log the window goes on; else it says so and
    /// keeps her choice.</summary>
    async Task Log(QuickActions q, Treatment change)
    {
        Begin(q);
        var answer = await q.Save(q.Stored, change);
        Storing = false;
        if (answer != LogAnswer.Logged) q.NotLogged(change, answer);
        After(q, answer == LogAnswer.Logged);
    }

    void Begin(QuickActions q)
    {
        Storing = true;
        q.Problem = null;
        Tell();
    }

    void After(QuickActions q, bool done)
    {
        if (!done)
        {
            Leaving = false;
            Tell();
            return;
        }
        // the treatment typed on the other side shows, else the window closes
        if (!Leaving && Fields != new TreatmentForm.Fields())
        {
            q.Start();
            q.Side = QuickSide.Treatment;
            return;
        }
        Done();
    }

    /// <summary>What nobody confirmed is in the log after all: it counts as logged. Typed over since, it is said: what
    /// stands there now would be another entry.</summary>
    void Confirm()
    {
        if (Busy || Saved || Asking != null) return;
        if (Quick is { } q && q.Confirmed())
        {
            if (SetShown != null) After(q, done: true);
            else q.Start();
            return;
        }
        var there = sent.Values.Select(s => s.Entry).Where(e => IsLogged(e.Id)).ToList();
        if (there.Count == 0) return;
        foreach (var e in there)
        {
            sent.Remove(e.K);
            if (Fields.Treatments(e.T, e.U).Any(typed => (typed.K, typed.A, typed.N) == (e.K, e.A, e.N)))
                Fields = With(e.K, "");
            else Landed = TreatmentsView.Landed(e);
        }
        if (sent.Count == 0) problem = null;
        if (SetShown == null && Fields == new TreatmentForm.Fields()) Next();
    }

    void Done()
    {
        Saved = true;
        Tell();
        Close();
    }
}

/// <summary>The Treatments page's words (the Mac's window of the same name): the last 31 days grouped by day, newest
/// first. </summary>
static class TreatmentsView
{
    /// <summary>Under an entry the log gave no answer about.</summary>
    public static string Unconfirmed =>
        L10n.T("Not confirmed. It may be in the log already: saving it again doesn't log it twice.");

    /// <summary>What a window that waits for the log says to the person who closed it.</summary>
    public static string Waiting => L10n.T("Saving. The window closes once it is in the log.");

    /// <summary>What a write that isn't known to be in the log says; null = it is there.</summary>
    /// <param name="refused">When the log said no.</param>
    public static string? Problem(LogAnswer answer, string refused) => answer switch
    {
        LogAnswer.Logged => null,
        LogAnswer.Unconfirmed => Unconfirmed,
        _ => refused,
    };

    /// <summary>What is said of an entry that turned out to be logged after something else was typed over it.</summary>
    public static string Landed(Treatment t)
    {
        var (entry, at) = (Title(t, []), Time(t.T));
        return L10n.F($"{entry} at {at} is in the log now. What you typed since is another one.");
    }

    /// <summary>The red line under an amount over its limit.</summary>
    public static string Limits => L10n.T("Insulin up to 100u, carbs up to 500g.");

    /// <summary>Whether a note still fits (a longer one is refused as it is typed).</summary>
    public static bool FitsNote(string text) => Encoding.UTF8.GetByteCount(text) <= Treatment.NoteBytes;

    /// <summary>A pump bolus's dose, its amounts exactly as the pump gives them: "4.5u", "2.1 of 4u", "3u now + 3u over
    /// 2h" (with "2.1 of 6u · " before it when it stopped short), "1.5u?" (Android's <c>bolusText</c> the
    /// same).</summary>
    public static string BolusText(BolusText b)
    {
        var given = Amount(b.Units);
        var units = $"{given}u";
        string? of = null;
        if (b.Of is { } programmed)
        {
            var whole = Amount(programmed);
            of = L10n.F($"{given} of {whole}u");
        }
        switch (b.Look)
        {
            case BolusLook.Short: return of ?? units;
            case BolusLook.Unconfirmed: return $"{units}?";
            case BolusLook.Extended:
                var (now, slow) = (Amount(b.Now ?? 0), Amount(b.Ext ?? 0));
                var time = Durations.Compact(b.Minutes ?? 0, DurationWords.Current);
                var parts = L10n.F($"{now}u now + {slow}u over {time}");
                return of == null ? parts : $"{of} · {parts}";
            default: return units;
        }
    }

    /// <summary>"From the pen · 1.5u primed" ("From the pen" without priming); null for an entry typed by
    /// hand.</summary>
    public static string? PenLine(Treatment t)
    {
        if (!t.FromPen) return null;
        if (t.Pr is not > 0) return L10n.T("From the pen");
        var primed = Amount(t.Pr.Value);
        return L10n.F($"From the pen · {primed}u primed");
    }

    /// <summary>One dose the pen recorded: "8u", "1u primed".</summary>
    public static string DoseText(Treatment.PenDose d)
    {
        var amount = Amount(d.A);
        return d.P ? L10n.F($"{amount}u primed") : $"{amount}u";
    }

    /// <summary>Narrator: "12:37, 1 unit, primed".</summary>
    public static string DoseSpoken(Treatment.PenDose d)
    {
        var (at, amount) = (Time(d.T), Amount(d.A));
        return d.P ? L10n.F($"{at}, {amount} units, primed") : L10n.F($"{at}, {amount} units");
    }

    /// <summary>"4.5" (Spanish "4,5"), "12": <see cref="AmountText"/> as every number here.</summary>
    public static string Amount(double a) => AmountText.Of(a, AppLanguage.Current.Locale);

    /// <summary>An epoch second as a clock time.</summary>
    public static string Time(long t) => Clock.Time(DateTimeOffset.FromUnixTimeSeconds(t));

    /// <summary>"12:40 · 47m ago".</summary>
    public static string When(long t, DateTimeOffset now) =>
        $"{Time(t)} · {Since(DateTimeOffset.FromUnixTimeSeconds(t), now)}";

    /// <summary>"Logged on Ana's phone", "Logged on this PC", "Logged by someone who follows you", "Read from the pen
    /// on Ana's phone".</summary>
    /// <param name="mine">This PC wrote it.</param>
    /// <param name="wearer">The followed person's name; null = "their phone".</param>
    public static string LoggedBy(Treatment t, bool mine = false, string? wearer = null)
    {
        if (t.FromPen)
            return wearer == null ? L10n.T("Read from the pen on their phone")
                : L10n.F($"Read from the pen on {wearer}'s phone");
        if (mine) return L10n.T("Logged on this PC");
        return t.O switch
        {
            Treatment.Origin.Phone =>
                wearer == null ? L10n.T("Logged on their phone") : L10n.F($"Logged on {wearer}'s phone"),
            // a Mac or a PC: both write the same origin
            Treatment.Origin.Mac => L10n.T("Logged on a computer"),
            _ => L10n.T("Logged by someone who follows you"),
        };
    }

    /// <summary>"just now", "12m ago", "3h 5m ago".</summary>
    public static string Since(DateTimeOffset at, DateTimeOffset now)
    {
        var minutes = (int)(Math.Max(0, now.TimeIntervalSince(at)) / 60);
        if (minutes < 1) return L10n.T("just now");
        var ago = Durations.Compact(minutes, DurationWords.Current);
        return L10n.F($"{ago} ago");
    }

    /// <summary>"Today", "Yesterday", "Monday 26 Oct".</summary>
    public static string DayTitle(DateOnly day, DateTimeOffset now, TimeZoneInfo? zone = null)
    {
        var today = DateOnly.FromDateTime((zone ?? TimeZoneInfo.Local).LocalTime(now.ToUnixTimeSeconds()));
        return day == today ? L10n.T("Today") : day == today.AddDays(-1) ? L10n.T("Yesterday")
            : Clock.NamedDay(day, full: true);
    }

    /// <summary>"4.5u rapid insulin", "30g carbs", the note's text; a pump bolus as <paramref name="bolus"/> reads
    /// ("2.1 of 4u rapid insulin", "3u now + 3u over 2h").</summary>
    /// <param name="mine"><i>My infusion sets</i>: a custom set's name.</param>
    public static string Title(Treatment t, IReadOnlyList<MySet> mine, BolusText? bolus = null)
    {
        var a = Amount(t.A);
        switch (t.K)
        {
            case Treatment.Kind.Rapid:
                if (bolus == null) return L10n.F($"{a}u rapid insulin");
                var dose = BolusText(bolus);
                return bolus.Look == BolusLook.Extended ? dose : L10n.F($"{dose} rapid insulin");
            case Treatment.Kind.Long: return L10n.F($"{a}u long-acting insulin");
            case Treatment.Kind.Carbs: return L10n.F($"{a}g carbs");
            case Treatment.Kind.Note: return t.N;
            default: return SetTypeLook.Entry(t, mine);
        }
    }
}
