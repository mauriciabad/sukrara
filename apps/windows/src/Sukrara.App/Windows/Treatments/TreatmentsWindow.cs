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
    /// <summary>A pen entry of an insulin kind in the entries close enough in time to be the same injection (null =
    /// none). </summary>
    public Func<ValueList<Treatment>, Treatment?> PenDuplicate { get; init; } = _ => null;
    /// <summary>The pump bolus near a rapid dose in the entries (<see cref="PumpList.Near"/>); null = none.</summary>
    public Func<ValueList<Treatment>, (long T, double Units)?> PumpDuplicate { get; init; } = _ => null;
    /// <summary>Logs the entries, waited for, and says which couldn't be stored. The Mac's window closes before it
    /// knows; here a dose that isn't in the log is still in the window, and it says so.</summary>
    public required Func<ValueList<Treatment>, Task<ValueList<Treatment>>> Save { get; init; }
    /// <summary>The window is done: everything is saved, or it was cancelled.</summary>
    public required Action Close { get; init; }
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
    /// <summary>What was typed couldn't be stored: it is still in the window.</summary>
    public bool NotSaved { get; private set; }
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
            if (SetShown is { } q) q.When = value;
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
        if (Storing)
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

    /// <summary>The last write couldn't be stored, in words; null = it could.</summary>
    public string? Problem =>
        SetShown is not { } q ? NotSaved ? L10n.T("Treatment not saved. Try again.") : null
        : q.Problem is { } p ? SetChangeText.Problem(p, q.Now().Word) : null;

    // MARK: one thing is open at a time

    /// <summary>The time button: unfolds the time, or folds it.</summary>
    public void ToggleTime()
    {
        if (TimeOpen)
        {
            Fold();
            return;
        }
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
        if (SetShown is not { } q) return;
        TimeOpen = false;
        Cursor = null;
        q.Choosing = true;
        Tell();
    }

    public void ChooseSet(string id)
    {
        if (SetShown is not { } q) return;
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
        Tell();
    }

    /// <summary>Esc closes the time first, or the sets' cards; then it cancels.</summary>
    public void Escape()
    {
        if (TimeOpen) Fold();
        else if (SetShown is { Choosing: true } q) q.Choosing = false;
        else Close();
    }

    // MARK: saving

    /// <summary>Why Save can't be pressed: a save on its way, nothing typed, an amount over its limit, a logged change
    /// not changed yet, or a time later than now.</summary>
    public Greyed? Greyed
    {
        get
        {
            var time = Greyed.Unless(!When.Later(NowS), L10n.T("Can't be in the future"));
            if (Greyed.During(Storing) is { } busy) return busy;
            if (SetShown is { } q) return Greyed.Unless(q.CanSave, L10n.T("Nothing changed yet")) ?? time;
            return Greyed.Unless(!Fields.HasInvalidAmount, TreatmentsView.Limits)
                ?? Greyed.Unless(Fields.CanSave, L10n.T("Type an amount or a note")) ?? time;
        }
    }

    /// <summary>Save: the side shown.</summary>
    public async Task Commit()
    {
        // one Enter can reach both the field and the button: save once
        if (Storing || Saved || Asking != null) return;
        Hear();
        if (Greyed != null) return;
        var now = Now;
        if (SetShown is { } q)
        {
            if (q.Entry(now) is { } change) await Store(q, QuickActions.Failure.NotSaved, () => q.Save(q.Stored, change));
            return;
        }
        if (when.Resolve(now.ToUnixTimeSeconds()) is not { } at) return;
        var entries = Fields.Treatments(at, TreatmentsModel.Millis(now));
        if (entries.Count == 0) return;
        if (PenDuplicate(entries) is { } pen) Ask(PenQuestion(pen, entries));
        // near a pump bolus: the same insulin never twice without asking
        else if (PumpDuplicate(entries) is { } bolus) Ask(PumpQuestion(bolus.T, bolus.Units, entries));
        else await Finish(entries);
    }

    void Ask(Question question)
    {
        Asking = question;
        Tell();
    }

    /// <summary>Once: a second click while the question closes answers nothing, nor does one whose window
    /// closed.</summary>
    void Answer(Func<Task> then)
    {
        if (Asking == null) return;
        Asking = null;
        Tell();
        MainActor.Start(then);
    }

    /// <summary>The window closed, also with a question on it: closing it answers nothing, and nothing is
    /// logged.</summary>
    public void WindowClosed() => Asking = null;

    Question PenQuestion(Treatment pen, ValueList<Treatment> entries) =>
        new(L10n.T("Already logged by the pen?"), PenLine(pen),
            [new(L10n.T("Log anyway"), () => Answer(() => Finish(entries)))])
        { Cancelled = () => Answer(() => KeepInsulin(pen.K, entries)) };

    Question PumpQuestion(long t, double units, ValueList<Treatment> entries)
    {
        var (amount, at) = (TreatmentsView.Amount(units), TreatmentsView.Time(t));
        return new Question(
            L10n.T("Already given by your pump?"), L10n.F($"Your pump gave {amount}u at {at}. Log this dose too?"),
            [new(L10n.T("Log anyway"), () => Answer(() => Finish(entries)))])
        {
            Cancelled = () => Answer(() =>
            {
                MoveCursor(Treatment.Kind.Rapid);
                return Task.CompletedTask;
            }),
        };
    }

    /// <summary>"8.5u rapid at 12:40".</summary>
    public static string PenLine(Treatment t)
    {
        var (amount, at) = (TreatmentsView.Amount(t.A), TreatmentsView.Time(t.T));
        return t.K == Treatment.Kind.Long
            ? L10n.F($"{amount}u long-acting at {at}") : L10n.F($"{amount}u rapid at {at}");
    }

    /// <summary>Logs <paramref name="entries"/>. What is in the log leaves the form at once, so saving again never logs
    /// it twice; what couldn't be stored stays typed, and false says so.</summary>
    async Task<bool> Log(ValueList<Treatment> entries)
    {
        Storing = true;
        NotSaved = false;
        Tell();
        var refused = await Save(entries);
        Storing = false;
        foreach (var e in entries)
            if (!refused.Contains(e)) Fields = With(e.K, "");
        NotSaved = refused.Count > 0;
        Tell();
        return !NotSaved;
    }

    /// <summary>Cancel on the pen question: everything else of this save is saved; the insulin of the pen's kind stays
    /// typed.</summary>
    async Task KeepInsulin(Treatment.Kind pens, ValueList<Treatment> entries)
    {
        ValueList<Treatment> rest = [.. entries.Where(e => e.K != pens)];
        if (rest.Count > 0) await Log(rest);
        MoveCursor(pens);
    }

    async Task Finish(ValueList<Treatment> entries)
    {
        if (!await Log(entries)) return;
        // the set side still holds something she typed or picked: it shows instead of closing
        if (Quick is { Touched: true } q)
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
        if (SetShown is { Stored: { } stored } q && !Storing)
            await Store(q, QuickActions.Failure.NotDeleted, () => q.Delete(stored));
    }

    /// <summary>A set change's write, waited for: only once it is stored the window goes on; else it says so and keeps
    /// her choice.</summary>
    async Task Store(QuickActions q, QuickActions.Failure problem, Func<Task<bool>> write)
    {
        Storing = true;
        q.Problem = null;
        Tell();
        var stored = await write();
        Storing = false;
        if (!stored)
        {
            q.Problem = problem;
            Tell();
            return;
        }
        // the treatment typed on the other side shows, else the window closes
        if (Fields != new TreatmentForm.Fields())
        {
            q.Start();
            q.Side = QuickSide.Treatment;
            return;
        }
        Done();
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
