// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using When = Sukrara.Core.TreatmentForm.When;

namespace Sukrara.App;

/// <summary>Edit treatment without its controls (a dialog over the Treatments page, for an entry this PC wrote): its
/// amount, or a note's text, and when it happened: the time button unfolds the time as in Add treatment, on the entry's
/// own day, and any past day can be picked. The same limits as Add treatment; Save is off while nothing changed, the
/// amount is outside them or the time is later than now. A <i>Set changed</i> entry edits its note, its time and, when
/// she uses two or more set types, its type.</summary>
sealed class EditTreatmentForm
{
    /// <summary>The entry as it will be: the amount (0 for a note or a set change), the note, the time (epoch s) and a
    /// set change's type and length (null = kept).</summary>
    public readonly record struct Edited(double Amount, string Note, long At, (string Type, int? Days)? Set);

    readonly SetChoice sets;
    readonly TimeSource clock;

    /// <param name="sets">Her set types (a set change's picker shows with two or more) and her own types'
    /// lengths.</param>
    public EditTreatmentForm(Treatment treatment, SetChoice? sets = null, TimeSource? clock = null)
    {
        Treatment = treatment;
        this.sets = sets ?? new SetChoice();
        this.clock = clock ?? new SystemClock();
        Text = TextOf(treatment);
        SetType = treatment.St;
        When = new When(treatment.T);
    }

    public event Action? Changed;

    public Treatment Treatment { get; }
    /// <summary>Logs the edit, waited for: when it isn't known to be in the log the dialog says so, with what was typed
    /// still in it.</summary>
    public Func<Edited, Task<LogAnswer>> Save { get; init; } = _ => Task.FromResult(LogAnswer.Refused);
    /// <summary>Whether the log has the last version sent of the entry.</summary>
    public Func<bool> IsLogged { get; init; } = () => false;
    /// <summary>What the field holds on screen at this moment (as in <see cref="AddTreatmentForm.Held"/>).</summary>
    public Func<string?> Held { get; set; } = () => null;
    /// <summary>The dialog is done: saved, or cancelled.</summary>
    public Action Close { get; init; } = () => { };

    /// <summary>The amount, or the note, as typed.</summary>
    public string Text { get; private set; }
    public string? SetType { get; set => Pick(ref field, value); }
    /// <summary>The entry's own time, to the second, until another is picked.</summary>
    public When When { get; set => Pick(ref field, value); }
    public bool TimeOpen { get; set => Set(ref field, value); }
    /// <summary>The save is on its way.</summary>
    public bool Storing { get; private set => Set(ref field, value); }
    /// <summary>The person closed the dialog while the save was on its way: it closes once that is in the log.</summary>
    public bool Leaving { get; private set => Set(ref field, value); }
    /// <summary>What came of the last save, if it isn't logged.</summary>
    LogAnswer? problem;
    /// <summary>The same in words; null = nothing to say.</summary>
    public string? Problem =>
        problem is { } answer ? TreatmentsView.Problem(answer, L10n.T("Treatment not saved. Try again.")) : null;
    public bool Unconfirmed => problem == LogAnswer.Unconfirmed;

    readonly record struct Typed(string Text, string? SetType, When.Picked Pick);
    Typed AsTyped => new(Text, SetType, When.Pick);
    /// <summary>The edit that was sent and isn't known to be in the log, and what was typed then.</summary>
    (Edited Edit, Typed As)? sent;

    /// <summary>Nothing while the save is on its way: what is saved is what the dialog shows.</summary>
    void Pick<T>(ref T field, T value)
    {
        if (Storing) Changed?.Invoke();
        else Set(ref field, value);
    }

    void Set<T>(ref T field, T value)
    {
        if (EqualityComparer<T>.Default.Equals(field, value)) return;
        field = value;
        Changed?.Invoke();
    }

    bool HasAmount => HasAmountOf(Treatment);
    static bool HasAmountOf(Treatment t) => t.K is not (Treatment.Kind.Note or Treatment.Kind.Site);

    /// <summary>What was typed, and what the field keeps of it. Nothing while the save is on its way: what is saved is
    /// what the dialog shows.</summary>
    public void Type(string typed)
    {
        if (!Storing) Text = HasAmount ? TreatmentForm.FilterAmount(typed) : TreatmentForm.FilterNote(typed, Text);
        Changed?.Invoke();
    }

    /// <summary>What the field starts with: the amount as the rows write it ("4.5"), or the note.</summary>
    public static string TextOf(Treatment t) => HasAmountOf(t) ? TreatmentsView.Amount(t.A) : t.N;

    /// <summary>The edit as typed: (amount, note), or null when it can't be saved (an amount outside the limits, an
    /// empty note).</summary>
    public static (double Amount, string Note)? EditedOf(Treatment t, string text)
    {
        var note = Treatment.Truncated(text.Trim());
        return t.K switch
        {
            Treatment.Kind.Site => (0, note),
            Treatment.Kind.Note => note.Length == 0 ? null : (0, note),
            _ => TreatmentForm.Parse(text, grams: t.K == Treatment.Kind.Carbs) is TreatmentForm.Amount.Value a
                ? (a.Of, t.N) : null,
        };
    }

    public DateTimeOffset Now => clock.Now;
    long NowS => Now.ToUnixTimeSeconds();

    /// <summary>The set change's new type and length (null = unchanged).</summary>
    (string Type, int? Days)? NewSet =>
        Treatment.K == Treatment.Kind.Site && SetType is { } type && type != Treatment.St ? (type, sets.Days(type)) : null;

    /// <summary>Her sets, and the one it was logged with also after she stopped using it; shown with two or
    /// more.</summary>
    public ValueList<MySet> Sets => sets.Sets;
    public ValueList<string> SetIds =>
    [
        .. Treatment.St is { } st && sets.Sets.All(s => s.Id != st) ? [st] : ValueList<string>.Empty,
        .. sets.Sets.Select(s => s.Id),
    ];

    /// <summary>What Save stores; null = nothing to save, or it can't be.</summary>
    public Edited? Result =>
        // sent before as it still stands here: the same edit, its time included
        sent is { } s && s.As == AsTyped ? s.Edit
        : EditedOf(Treatment, Text) is { } e && When.Resolve(NowS) is { } at
        && (e.Amount != Treatment.A || e.Note != Treatment.N || at != Treatment.T || NewSet != null)
            ? new Edited(e.Amount, e.Note, at, NewSet) : null;

    public bool Invalid =>
        HasAmount && TreatmentForm.Parse(Text, grams: Treatment.K == Treatment.Kind.Carbs) is TreatmentForm.Amount.Invalid;

    /// <summary>Why Save can't be pressed.</summary>
    public Greyed? Greyed =>
        Greyed.During(Storing)
        ?? Greyed.Unless(!Invalid, TreatmentsView.Limits)
        ?? Greyed.Unless(EditedOf(Treatment, Text) != null, L10n.T("Type an amount or a note"))
        ?? Greyed.Unless(!When.Later(NowS), L10n.T("Can't be in the future"))
        ?? Greyed.Unless(Result != null, L10n.T("Nothing changed yet"));

    /// <summary>Esc folds the time, then cancels.</summary>
    public void Escape()
    {
        if (TimeOpen) TimeOpen = false;
        else Cancel();
    }

    /// <summary><i>Cancel</i>: not while the save is on its way, or an edit that then isn't logged would be gone without a
    /// word.</summary>
    public void Cancel()
    {
        if (Storing) Leaving = true;
        else Close();
    }

    /// <summary>The minute or the log changed: what nobody confirmed may be there now.</summary>
    public void Refresh()
    {
        if (!Storing && sent is { } s && IsLogged())
        {
            (sent, problem) = (null, null);
            if (s.As == AsTyped)
            {
                Close();
                return;
            }
        }
        Changed?.Invoke();
    }

    public async Task Commit()
    {
        if (Storing) return;
        if (Held() is { } held && held != Text) Type(held);
        if (Greyed != null || Result is not { } edited) return;
        problem = null;
        Storing = true;
        var answer = await Save(edited);
        if (answer != LogAnswer.Logged) (sent, problem) = ((edited, AsTyped), answer);
        Storing = false;
        if (answer == LogAnswer.Logged) Close();
        else Leaving = false;
    }
}
