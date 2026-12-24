// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>How far an entry this PC wrote has got (PROTOCOL-v2 "Treatments").</summary>
enum TreatmentDeliveryState
{
    Sending,
    Sent,
    Accepted,
    /// <summary>No relay took it and the phone isn't near; Retry sends it again.</summary>
    Failed,
}

/// <summary>What the treatment windows need from the follower runtime (its <c>Send</c> behind an adapter) or from this
/// PC's own log.</summary>
interface TreatmentActions
{
    /// <summary>Signs and sends a new version of <paramref name="treatment"/> (new entry, edit or tombstone). False =
    /// it isn't in the log: not allowed, or this PC couldn't store it.</summary>
    Task<bool> Send(Treatment treatment);
}

/// <summary>The Treatments page's state: entries newest first, delivery per entry, and edit / delete with undo (Ctrl+Z
/// or the bar's Undo for 10 s). Used on the UI thread; <see cref="Changed"/> says when to draw again.</summary>
sealed class TreatmentsModel
{
    public const double UndoSeconds = 10;

    /// <param name="Delivery">null for entries this PC didn't write.</param>
    public sealed record Row(Treatment Treatment, TreatmentDeliveryState? Delivery)
    {
        public string Id => Treatment.Id;
    }

    public enum UndoKind { Deleted, Changed }

    /// <summary>The last edit or delete, which the bar's Undo (Ctrl+Z) takes back until <paramref name="Until"/>.
    /// </summary>
    /// <param name="Before">The entry as it was before: Undo sends it again as a newer version.</param>
    /// <param name="Shown">The entry the bar names (the deleted one, or the changed one as it is now).</param>
    public sealed record UndoOffer(UndoKind Kind, Row Before, Treatment Shown, DateTimeOffset Until);

    readonly TimeSource clock;
    UndoOffer? undo;

    /// <param name="clock">null = the PC's.</param>
    public TreatmentsModel(IEnumerable<Row> rows, bool canWrite, TreatmentActions? actions, TimeSource? clock = null)
    {
        Rows = NewestFirst(rows);
        CanWrite = canWrite;
        Actions = actions;
        this.clock = clock ?? new SystemClock();
    }

    /// <summary>Something the page shows changed.</summary>
    public event Action? Changed;

    public ValueList<Row> Rows { get; private set; }

    /// <summary>What the bar offers to take back, and when the offer ends.</summary>
    public UndoOffer? Undo
    {
        get => undo;
        private set
        {
            undo = value;
            Changed?.Invoke();
        }
    }

    /// <summary>The wearer allowed this PC to add treatments.</summary>
    public bool CanWrite { get; private set; }
    /// <summary>Her sets and the one a change records now: a <i>Set changed</i> entry's picker, and a custom set's
    /// name. </summary>
    public Func<SetChoice> SetChoice { get; set; } = () => new SetChoice();
    /// <summary>This PC follows someone (else there is nobody to add treatments for).</summary>
    public bool IsFollowing { get; set; }
    /// <summary>The wearer's name as the follow shows it (null = not following): the rows' "Logged on Ana's phone".
    /// </summary>
    public string? Wearer { get; set; }
    /// <summary>The entries that came from the Nightscout site (read-only here: <i>From Nightscout · change it
    /// there</i>). </summary>
    public ValueSet<string> Pulled { get; set; } = [];
    /// <summary>The pump's manual boluses and meals from CareLink (read-only: <i>From your pump</i>). Every treatment
    /// the pump hub's bolus details name is the pump's too (<see cref="PumpEntries"/>).</summary>
    public ValueSet<string> FromPump { get; set; } = [];
    /// <summary>THE pump hub's state (<c>AppModel.Pump</c>): its bolus details (delivered of programmed, the extended
    /// part), its unconfirmed boluses and its automatic doses (docs/50 "Treatments").</summary>
    public Func<PumpState> Pump { get; set; } = () => PumpState.None;
    /// <summary>A line under the list about where the entries go (<i>This token can only read…</i>), null = none.
    /// </summary>
    public string? Note { get; set; }
    /// <summary>Where entries go: the follower runtime (the wearer's log) or this PC's own log.</summary>
    public TreatmentActions? Actions { get; set; }

    DateTimeOffset Now => clock.Now;

    static ValueList<Row> NewestFirst(IEnumerable<Row> rows) => [.. rows.OrderByDescending(r => r.Treatment.T)];

    /// <summary>By their ids; of two with the same one, the first.</summary>
    static Dictionary<string, T> ById<T>(IEnumerable<Row> rows, Func<Row, T> value) =>
        rows.DistinctBy(r => r.Id).ToDictionary(r => r.Id, value);

    void Show(ValueList<Row> rows)
    {
        Rows = rows;
        Changed?.Invoke();
    }

    /// <summary>How close in time a typed insulin entry and a pen entry of the same kind are taken for the same
    /// injection. </summary>
    public const long PenWindow = 45 * 60;

    /// <summary>The newest pen entry of an insulin kind in <paramref name="entries"/> within <see cref="PenWindow"/> of
    /// it (Add treatment asks first).</summary>
    public Treatment? PenDuplicate(IEnumerable<Treatment> entries)
    {
        var insulin = entries.Where(e => e.K is Treatment.Kind.Rapid or Treatment.Kind.Long).ToList();
        return Rows.Select(r => r.Treatment)
            .Where(pen => pen.FromPen && !pen.Del
                && insulin.Any(e => e.K == pen.K && Math.Abs(e.T - pen.T) <= PenWindow))
            .MaxBy(t => t.T);
    }

    /// <summary>This PC wrote the entry: it has a delivery state (the runtime keeps one for every entry this PC sent;
    /// they travel as <c>o: follower</c>, like every writer's). Never the phone's, a pen's or another
    /// follower's.</summary>
    public static bool IsMine(Row row) => row.Delivery != null;

    /// <summary>Only the entries this PC wrote can be edited or deleted, and only while the wearer allows it to write.
    /// </summary>
    public bool CanChange(Row row) => CanWrite && IsMine(row);

    public bool UndoAvailable => Undo is { } u && u.Until > Now;

    UndoOffer Offer(UndoKind kind, Row before, Treatment shown) =>
        new(kind, before, shown, Now.AddingTimeInterval(UndoSeconds));

    /// <summary>False = not deleted: the entry came back.</summary>
    public async Task<bool> Delete(Row row)
    {
        if (!CanChange(row) || !Rows.Contains(row)) return false;
        Rows = [.. Rows.Where(r => r != row)];
        Undo = Offer(UndoKind.Deleted, row, row.Treatment);
        // not sent = not deleted: the entry comes back (the phone still has it) instead of vanishing only here
        if (await Sent(row.Treatment with { Del = true, U = VersionAfter(row.Treatment) })) return true;
        Undo = null;
        Insert(row);
        return false;
    }

    /// <summary>A new entry, or <paramref name="correcting"/> corrected, waited for until it is in the log, so nothing
    /// says logged what wasn't; false = it isn't: nothing changed here, and it is still where it was typed, to save
    /// again. </summary>
    public async Task<bool> Log(Treatment change, Row? correcting = null)
    {
        var t = change;
        if (correcting != null)
        {
            if (!CanChange(correcting) || Find(correcting.Id) is not { } current) return false;
            t = change with { U = VersionAfter(current.Treatment) };
        }
        if (!await Store(t)) return false;
        if (correcting != null) Undo = Offer(UndoKind.Changed, correcting, t);
        return true;
    }

    /// <summary>Saves a changed amount (0 for a note), note text and time as a newer version of the entry; nothing
    /// happens when nothing changed. A send no relay took shows <i>Not sent</i> with Retry, like a new entry. False =
    /// this PC couldn't store it: the entry stays as it was, and nothing says <i>Changed</i>.</summary>
    /// <param name="set">A <i>Set changed</i> entry's type and days, when they change too (null = kept).</param>
    public async Task<bool> Edit(Row row, double amount, string note, long at, (string Type, int? Days)? set = null)
    {
        if (!CanChange(row) || Find(row.Id) is not { } current) return false;
        var e = current.Treatment with { A = amount, N = Treatment.Truncated(note), T = at };
        if (set is { } s && e.K == Treatment.Kind.Site) e = e with { St = s.Type, Sd = s.Days };
        if (e == current.Treatment) return true;
        e = e with { U = VersionAfter(current.Treatment) };
        if (!await Store(e)) return false;
        Undo = Offer(UndoKind.Changed, current, e);
        return true;
    }

    /// <summary>Takes back the last edit or delete: the entry as it was, sent as a newer version (it wins over the
    /// tombstone or the change). False = this PC couldn't store that: nothing came back, and it is offered
    /// again.</summary>
    public async Task<bool> UndoLast()
    {
        if (!UndoAvailable || Undo is not { } u) return true;
        Undo = null;
        var before = u.Before.Treatment;
        if (await Store(before with { Del = false, U = VersionAfter(Find(u.Before.Id)?.Treatment ?? u.Shown) })) return true;
        Undo = u with { Until = Now.AddingTimeInterval(UndoSeconds) };
        return false;
    }

    Row? Find(string id) => Rows.FirstOrDefault(r => r.Id == id);

    async Task<bool> Sent(Treatment t) => Actions is { } to && await to.Send(t);

    /// <summary>Sends <paramref name="t"/> and lists it once it is in the log; false = it isn't, and the list stays as
    /// it was.</summary>
    async Task<bool> Store(Treatment t)
    {
        if (!await Sent(t)) return false;
        // the runtime may have listed it meanwhile, with how far it got
        if (Find(t.Id)?.Treatment.U != t.U) Insert(new Row(t, TreatmentDeliveryState.Sending));
        return true;
    }

    /// <summary>A version strictly newer than <paramref name="t"/>'s (the clock's milliseconds, or one more when the
    /// clock hasn't moved on).</summary>
    long VersionAfter(Treatment t) => Math.Max(Millis(Now), t.U + 1);

    /// <summary>Lists <paramref name="treatments"/> at once and sends them: one that isn't stored stays listed as
    /// <i>Not sent</i>, with Retry. For what nobody has typed in a window that could keep it.</summary>
    public async Task Add(IEnumerable<Treatment> treatments)
    {
        foreach (var t in treatments)
        {
            Insert(new Row(t, TreatmentDeliveryState.Sending));
            await SendListed(t);
        }
    }

    public async Task Retry(Row row)
    {
        if (row.Delivery != TreatmentDeliveryState.Failed) return;
        Set(row.Id, TreatmentDeliveryState.Sending);
        await SendListed(row.Treatment);
    }

    /// <summary>The runtime reported a delivery change (relay OK, the phone's echo, or a timeout).</summary>
    public void Set(string id, TreatmentDeliveryState state)
    {
        if (Find(id) is not { } row) return;
        NoteAccepted(id, row.Delivery, state);
        Show([.. Rows.Select(r => r.Id == id ? r with { Delivery = state } : r)]);
    }

    // MARK: what a row's delivery shows (status only when it says something)

    /// <summary>How long an entry the phone has just accepted shows its "On the phone" check before it fades out.
    /// </summary>
    public const double AcceptedSeconds = 3;

    /// <summary>The entries that became accepted while this model watched, and until when their check shows.</summary>
    public ValueMap<string, DateTimeOffset> JustAccepted { get; private set; } = ValueMap<string, DateTimeOffset>.Empty;

    /// <summary>What a row's delivery shows: <i>Sending</i> while it travels, <i>Not sent</i> with Retry when it
    /// failed, and the "On the phone" check only for <see cref="AcceptedSeconds"/> after the phone accepted it; nothing
    /// for an entry that has arrived (relay took it, the phone has it) or one this PC didn't write.</summary>
    public enum DeliveryShown { Sending, Failed, Accepted }

    public static DeliveryShown? Shown(TreatmentDeliveryState? delivery, DateTimeOffset? acceptedUntil, DateTimeOffset now) =>
        delivery switch
        {
            TreatmentDeliveryState.Sending => DeliveryShown.Sending,
            TreatmentDeliveryState.Failed => DeliveryShown.Failed,
            TreatmentDeliveryState.Accepted when acceptedUntil > now => DeliveryShown.Accepted,
            _ => null,
        };

    public DeliveryShown? Shown(Row row) => Shown(row.Delivery, AcceptedUntil(row.Id), Now);

    DateTimeOffset? AcceptedUntil(string id) => JustAccepted.TryGetValue(id, out var until) ? until : null;

    /// <summary>The checks whose time is over go (the page fades them out).</summary>
    public void DropAcceptedShown()
    {
        var now = Now;
        var over = JustAccepted.Where(p => p.Value <= now).Select(p => p.Key).ToList();
        if (over.Count == 0) return;
        foreach (var id in over) JustAccepted = JustAccepted.Without(id);
        Changed?.Invoke();
    }

    void NoteAccepted(string id, TreatmentDeliveryState? from, TreatmentDeliveryState? to)
    {
        if (to != TreatmentDeliveryState.Accepted) JustAccepted = JustAccepted.Without(id);
        else if (from is not (null or TreatmentDeliveryState.Accepted))
            JustAccepted = JustAccepted.With(id, Now.AddingTimeInterval(AcceptedSeconds));
    }

    // MARK: glucose then

    /// <summary>The readings (oldest first, each with its own trend: <c>AppModel.Readings</c>) a row's glucose then
    /// comes from.</summary>
    public Func<IReadOnlyList<Reading>> Readings { get; set; } = () => [];
    /// <summary>The unit the card writes values in.</summary>
    public Func<GlucoseUnit> Unit { get; set; } = () => GlucoseUnit.Mgdl;
    /// <summary>How the card draws the trend arrow (<c>GraphConfig.DrawnArrows</c>).</summary>
    public Func<ArrowStyle> Arrows { get; set; } = () => ArrowStyle.Turning;

    /// <summary>How far from an entry's time a reading may be to be its glucose then.</summary>
    public const double GlucoseThenWindow = 5 * 60;

    /// <summary>The reading nearest <paramref name="t"/> within ±<see cref="GlucoseThenWindow"/> in
    /// <paramref name="readings"/> (oldest first), the earlier one on a tie; null when none is that close.</summary>
    public static Reading? GlucoseThen(IReadOnlyList<Reading> readings, DateTimeOffset t)
    {
        // the first reading at or after t
        int lo = 0, hi = readings.Count;
        while (lo < hi)
        {
            var mid = (lo + hi) / 2;
            if (readings[mid].T < t) lo = mid + 1;
            else hi = mid;
        }
        Reading?[] around = [lo > 0 ? readings[lo - 1] : null, lo < readings.Count ? readings[lo] : null];
        var best = around.OfType<Reading>().MinBy(r => (r.T - t).Duration());
        return best != null && Math.Abs(best.T.TimeIntervalSince(t)) <= GlucoseThenWindow ? best : null;
    }

    /// <summary>The glucose then of <paramref name="row"/>'s entry, from <paramref name="readings"/> (read once for a
    /// whole list: <see cref="Readings"/>).</summary>
    public static Reading? GlucoseThen(IReadOnlyList<Reading> readings, Row row) =>
        GlucoseThen(readings, DateTimeOffset.FromUnixTimeSeconds(row.Treatment.T));

    /// <summary>The runtime's newest list (visible entries) and the delivery of each entry this PC wrote. A row marked
    /// failed here stays failed while the runtime still holds it as sending (Retry is its exit); the entry just deleted
    /// (undo offered) stays hidden until the runtime's tombstone arrives.</summary>
    public void Sync(
        IEnumerable<Treatment> treatments, IReadOnlyDictionary<string, TreatmentDeliveryState> deliveries, bool canWrite)
    {
        CanWrite = canWrite;
        var failed = ById(Rows.Where(r => r.Delivery == TreatmentDeliveryState.Failed), r => r);
        var before = ById(Rows, r => r.Delivery);
        var hidden = Undo is { Kind: UndoKind.Deleted } u ? u.Before.Id : null;
        var synced = treatments.Where(t => !t.Del && t.Id != hidden).Select(t =>
        {
            TreatmentDeliveryState? d = deliveries.TryGetValue(t.Id, out var known) ? known : null;
            return new Row(
                t, failed.ContainsKey(t.Id) && d == TreatmentDeliveryState.Sending ? TreatmentDeliveryState.Failed : d);
        }).ToList();
        foreach (var row in synced)
            if (before.TryGetValue(row.Id, out var from)) NoteAccepted(row.Id, from, row.Delivery);
        // an entry the runtime refused never reached it: keep it on screen with Retry instead of dropping it
        var ids = synced.Select(r => r.Id).ToHashSet();
        Show(NewestFirst([.. synced, .. failed.Values.Where(r => !ids.Contains(r.Id))]));
    }

    public void DismissUndo() => Undo = null;

    async Task SendListed(Treatment t)
    {
        if (!await Sent(t)) Set(t.Id, TreatmentDeliveryState.Failed);
    }

    void Insert(Row row) => Show(NewestFirst([.. Rows.Where(r => r.Id != row.Id), row]));

    /// <summary>How far back the Treatments page lists entries: as Android's page and the chart
    /// (<c>ChartView.MaxSpan</c>).</summary>
    public const int ShownDays = 31;

    /// <summary>One line of the list: her entry, the pump's unconfirmed bolus (the ball pile) or a run of automatic
    /// doses. </summary>
    public abstract record Item
    {
        Item() { }
        public sealed record Entry(Row Row) : Item;
        public sealed record Pile(PumpPile Of) : Item;
        public sealed record Run(PumpRun Of) : Item;

        public string Id => this switch
        {
            Entry e => e.Row.Id,
            Pile p => $"pile-{p.Of.Record}",
            Run r => r.Of.Id,
            _ => throw new NotSupportedException(),
        };

        /// <summary>When it happened (a run: its last dose).</summary>
        public long T => this switch
        {
            Entry e => e.Row.Treatment.T,
            Pile p => p.Of.T,
            Run r => r.Of.To,
            _ => throw new NotSupportedException(),
        };
    }

    /// <summary>The entries the pump gave: CareLink's and every one the hub's bolus details name (read-only, the lock).
    /// </summary>
    public ValueSet<string> PumpEntries(PumpState state) =>
        [.. FromPump, .. state.Boluses.Select(b => b.Treatment).OfType<string>()];

    /// <summary>The hub's bolus detail of a listed entry (how a pump bolus reads), null = none.</summary>
    public static BolusText? Bolus(Treatment t, PumpState state) =>
        t.K == Treatment.Kind.Rapid && state.Boluses.FirstOrDefault(b => b.Treatment == t.Id) is { } d
            ? PumpList.Bolus(d) : null;

    /// <summary><paramref name="rows"/> and what the pump adds (<c>PumpList.Rows</c>: its unconfirmed boluses, its
    /// automatic runs) from the last <see cref="ShownDays"/> calendar days (today included), grouped by day, newest day
    /// and line first.</summary>
    public static ValueList<(DateOnly Day, ValueList<Item> Rows)> ByDay(
        IEnumerable<Row> rows, DateTimeOffset now, PumpState? pump = null, TimeZoneInfo? zone = null)
    {
        var (here, state) = (zone ?? TimeZoneInfo.Local, pump ?? PumpState.None);
        DateOnly Day(long t) => DateOnly.FromDateTime(here.LocalTime(t));
        var today = Day(now.ToUnixTimeSeconds());
        var from = here.Moments(today.AddDays(1 - ShownDays).ToDateTime(TimeOnly.MinValue))[0].ToUnixTimeSeconds();
        var listed = rows.Where(r => r.Treatment.T >= from).ToList();
        var items = listed.Select(r => (Item)new Item.Entry(r)).ToList();
        if (state.Boluses.Count > 0 || state.Doses.Count > 0)
        {
            var extra = PumpList.Rows(
                ById(listed, r => r.Treatment.T), state.Boluses, state.Doses, here, from,
                now.ToUnixTimeSeconds() + 3600);
            items.AddRange(extra.Piles.Select(p => new Item.Pile(p)));
            items.AddRange(extra.Runs.Select(r => new Item.Run(r)));
        }
        return
        [
            .. items.OrderByDescending(i => i.T).ThenBy(i => i.Id, StringComparer.Ordinal)
                .GroupBy(i => Day(i.T)).Select(g => (g.Key, g.ToValueList())),
        ];
    }

    public static long Millis(DateTimeOffset d) => Num.Long(d.TimeIntervalSince1970 * 1000);
}
