// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;
using When = Sukrara.Core.TreatmentForm.When;

namespace Sukrara.App;

/// <summary>What the window knows of her set now.</summary>
/// <param name="Offer">Her sets.</param>
/// <param name="Part">The card's badge; null = nothing to count from, so no number.</param>
/// <param name="Word">What the switch calls it.</param>
/// <param name="DayStartMin">When a pump day starts.</param>
/// <param name="Zone">null = the PC's.</param>
/// <param name="Adds">Her list is this PC's to add to; false while it follows someone.</param>
sealed record SetNow(
    SetChoice Offer, PumpCard.Part? Part, SetWord Word = SetWord.Set, int DayStartMin = 420, TimeZoneInfo? Zone = null,
    bool Adds = true)
{
    public TimeZoneInfo Zone { get; init; } = Zone ?? TimeZoneInfo.Local;
}

/// <summary>A pump user's quick actions (#315; docs/FEATURES.md "Treatments"): which side of the Add treatment window
/// shows, and the set change's own form. The set side logs a new change, or corrects the one this PC logged under 6 h
/// ago (<c>PumpSets.Correct</c>), never a second one by mistake.</summary>
/// <param name="now">Her set now, read as the window draws.</param>
sealed class QuickActions(Func<SetNow> now)
{
    readonly record struct Typed(string? Type, string Note, When.Picked When);

    /// <summary>The last <i>Save</i> or <i>Delete</i> isn't known to be in the log: the window says so, with what she
    /// chose still in it.</summary>
    public enum Failure { NotSaved, Unconfirmed, NotDeleted }

    Typed opened = new(null, "", new When.Picked.Now());
    /// <summary>Her sets when <i>Add a set…</i> was opened from here (<see cref="SetsChanged"/>); null = it wasn't.
    /// </summary>
    ValueList<string>? before;
    /// <summary>What was sent and isn't known to be in the log, and what was chosen then: saved again it is the same
    /// entry.</summary>
    (Treatment Entry, Typed As)? sent;

    /// <summary>Something of it changed.</summary>
    public event Action? Changed;
    /// <summary>The side changed (the window's title follows it).</summary>
    public event Action? SideChanged;

    public Func<SetNow> Now { get; } = now;
    /// <summary>Logs the new change, or the stored one changed, and waits for it.</summary>
    public Func<Treatment?, Treatment, Task<LogAnswer>> Save { get; init; } = (_, _) => Task.FromResult(LogAnswer.Logged);
    /// <summary>Whether the log has the last version sent of an entry.</summary>
    public Func<string, bool> IsLogged { get; init; } = _ => false;
    public Func<Treatment, Task<bool>> Delete { get; init; } = _ => Task.FromResult(true);
    /// <summary><i>Add a set…</i>: where her sets are.</summary>
    public Action AddSet { get; init; } = () => { };

    public QuickSide Side
    {
        get;
        set
        {
            if (field == value) return;
            field = value;
            Choosing = false;
            SideChanged?.Invoke();
            Changed?.Invoke();
        }
    }

    /// <summary>The change being corrected (null = a new one).</summary>
    public Treatment? Stored { get; private set; }
    /// <summary>The new reservoir a new one starts at, epoch s.</summary>
    public long? Reservoir { get; private set; }
    /// <summary>The sets are open as cards; one thing is open at a time, so the time or a field closes them.</summary>
    public bool Choosing { get; set => Set(ref field, value); }
    /// <summary>The set picked (null = the one <c>SetChoice.Next</c> gives a new change).</summary>
    public string? Type { get; set => Set(ref field, value); }
    public string Note { get; set => Set(ref field, value); } = "";
    /// <summary>When it went in: the logged change's own time, the new reservoir's, or <i>Now</i>, until she picks
    /// another. </summary>
    public When When { get; set => Set(ref field, value); } = new();
    public Failure? Problem { get; set => Set(ref field, value); }

    void Set<T>(ref T field, T value)
    {
        if (EqualityComparer<T>.Default.Equals(field, value)) return;
        field = value;
        Changed?.Invoke();
    }

    /// <summary>The set side from the start: <paramref name="stored"/> to correct, else a new change at
    /// <paramref name="reservoir"/>'s time, else now.</summary>
    public void Start(Treatment? stored = null, long? reservoir = null)
    {
        Stored = stored;
        Reservoir = stored == null ? reservoir : null;
        Type = stored?.St;
        Note = stored?.N ?? "";
        When = new When(stored?.T ?? Reservoir);
        opened = AsTyped;
        sent = null;
        Problem = null;
        Choosing = false;
        before = null;
        Changed?.Invoke();
    }

    /// <summary>What the cards offer: her sets, and the stored change's own with the days it was logged with, also once
    /// it left her list.</summary>
    public ValueList<MySet> Options
    {
        get
        {
            var offer = Now().Offer;
            if (Stored?.St is not { } st || (Stored.Sd ?? offer.Days(st)) is not { } days) return offer.Sets;
            return offer.Sets.Any(s => s.Id == st)
                ? [.. offer.Sets.Select(s => s.Id == st ? s with { Days = days } : s)]
                : [new MySet(st, days), .. offer.Sets];
        }
    }

    /// <summary>The + after the cards.</summary>
    public void Add()
    {
        before = SetIds;
        AddSet();
    }

    /// <summary>Her sets' ids now.</summary>
    public ValueList<string> SetIds => [.. Now().Offer.Sets.Select(s => s.Id)];

    /// <summary>Her list changed under the window: the set that is new since <see cref="Add"/> is the one that went in
    /// (taken out again, it no longer is).</summary>
    public void SetsChanged(IReadOnlyList<string> ids)
    {
        if (before is not { } had) return;
        if (ids.LastOrDefault(id => !had.Contains(id)) is { } added) Type = added;
        else if (Type is { } t && !ids.Contains(t)) Type = Stored?.St;
    }

    Typed AsTyped => new(Type, Note, When.Pick);

    /// <summary>She changed something since it opened (a new reservoir's time alone isn't hers).</summary>
    public bool Touched => AsTyped != opened;

    /// <summary>A new change always saves; the one logged already once something changed.</summary>
    public bool CanSave => Stored == null || Touched;

    /// <summary>The set it records: its length as she has it now, the stored one's as recorded until another is picked.
    /// </summary>
    public (string? Type, int? Days) Records
    {
        get
        {
            if (Stored is { } s && Type == s.St) return (s.St, s.Sd);
            var offer = Now().Offer;
            var type = Type ?? offer.Next;
            return (type, offer.Days(type));
        }
    }

    /// <summary>The change as it saves at <paramref name="date"/>; null = its time is later than that.</summary>
    public Treatment? Entry(DateTimeOffset date)
    {
        var nowS = date.ToUnixTimeSeconds();
        if (When.Resolve(nowS) is not { } at) return null;
        var (type, days) = Records;
        var e = Stored ?? sent?.Entry ?? new Treatment(
            Treatment.Kind.Site, 0, nowS, TreatmentsModel.Millis(date), Treatment.Origin.Mac);
        // sent before at the time still picked: that was when it went in, however long ago it was sent
        if (Stored == null && sent is { } s && s.As.When == When.Pick) at = s.Entry.T;
        return e with { T = at, N = Treatment.Truncated(Note.Trim()), St = type, Sd = days };
    }

    /// <summary><paramref name="entry"/> was sent and isn't known to be in the log.</summary>
    /// <param name="typed">It is what stands here; false = it was logged from elsewhere, with one press. What she had chosen
    /// here then corrects it, unless that corrects another change already.</param>
    public void NotLogged(Treatment entry, LogAnswer answer, bool typed = true)
    {
        if (typed || Stored == null) sent = (entry, typed ? AsTyped : opened);
        Problem = answer == LogAnswer.Unconfirmed ? Failure.Unconfirmed : Failure.NotSaved;
    }

    /// <summary>The log has meanwhile what nobody confirmed, and it still stands here as it was sent. Chosen otherwise
    /// since, it is the logged change from now on, which <i>Save</i> corrects.</summary>
    public bool Confirmed()
    {
        if (sent is not { } s || !IsLogged(s.Entry.Id)) return false;
        if (s.As == AsTyped) return true;
        (Stored, opened, sent) = (s.Entry, s.As, null);
        Problem = null;
        return false;
    }
}

/// <summary>The set change's words.</summary>
static class SetChangeText
{
    /// <summary>The switch's: short, beside the time.</summary>
    public static string Word(SetWord w) => w switch
    {
        SetWord.Pod => L10n.T("Pod"),
        SetWord.Patch => L10n.T("Patch"),
        _ => L10n.T("Set"),
    };

    /// <summary>The side in full: Narrator and the window's title.</summary>
    public static string Title(SetWord w) => w switch
    {
        SetWord.Pod => L10n.T("Pod change"),
        SetWord.Patch => L10n.T("Patch change"),
        _ => L10n.T("Set change"),
    };

    /// <summary>"Set change not saved. Try again."</summary>
    public static string Problem(QuickActions.Failure p, SetWord w) => (p, w) switch
    {
        (QuickActions.Failure.Unconfirmed, _) => TreatmentsView.Unconfirmed,
        (QuickActions.Failure.NotSaved, SetWord.Pod) => L10n.T("Pod change not saved. Try again."),
        (QuickActions.Failure.NotSaved, SetWord.Patch) => L10n.T("Patch change not saved. Try again."),
        (QuickActions.Failure.NotSaved, _) => L10n.T("Set change not saved. Try again."),
        (_, SetWord.Pod) => L10n.T("Pod change not deleted. Try again."),
        (_, SetWord.Patch) => L10n.T("Patch change not deleted. Try again."),
        _ => L10n.T("Set change not deleted. Try again."),
    };

    /// <summary>"Set change, due today" / ", 2 days left" / ", 1 day late".</summary>
    public static string Spoken(SetWord w, int? left) => left switch
    {
        null => Title(w),
        1 => $"{Title(w)}, {L10n.T("1 day left")}",
        > 1 => $"{Title(w)}, {L10n.F($"{left.Value} days left")}",
        0 => $"{Title(w)}, {L10n.T("due today")}",
        -1 => $"{Title(w)}, {L10n.T("1 day late")}",
        _ => $"{Title(w)}, {L10n.F($"{-left.Value} days late")}",
    };

    /// <summary>"Wed 23 Dec" for an epoch day.</summary>
    public static string Day(long epochDay) =>
        Clock.NamedDay(DateOnly.FromDateTime(DateTime.UnixEpoch).AddDays((int)epochDay));

    /// <summary>Under the set's name: "Next change Wed 23 Dec"; "With the new reservoir · next …" while it stands at
    /// that time; a logged change "Changed today 11:54 · next …". null: a set with no days has no next
    /// change.</summary>
    public static string? Line(QuickActions q, SetNow set, DateTimeOffset now)
    {
        var at = q.When.Shown(now.ToUnixTimeSeconds());
        var next = q.Records.Days is { } days ? Day(PumpDays.Due(at, days, set.DayStartMin, set.Zone)) : null;
        var head = q.Stored != null ? PumpPageText.Changed(at, now)
            : q.Reservoir == at ? L10n.T("With the new reservoir") : null;
        if (next == null) return head;
        return head == null ? L10n.F($"Next change {next}") : L10n.F($"{head} · next {next}");
    }
}
