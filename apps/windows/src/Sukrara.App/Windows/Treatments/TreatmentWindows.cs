// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The treatment half of the Mac's <c>WindowCoordinator</c>: opens Add treatment on the right field and side,
/// and carries what it saves to the log. The windows' coordinator owns it and gives it the window (<see cref="Show"/>,
/// <see cref="CloseWindow"/>).</summary>
/// <param name="clock">null = the PC's.</param>
sealed class TreatmentWindows(AppModel model, TreatmentsModel treatments, TimeSource? clock = null)
{
    readonly TimeSource clock = clock ?? new SystemClock();
    /// <summary>The new reservoir the window already opened on <i>Set</i> for: the phone asks the question and keeps
    /// the answer, so here it is offered once.</summary>
    long? refillShown;

    /// <summary>Shows the window of a form, or brings it to the front when it already shows it.</summary>
    public required Action<AddTreatmentForm> Show { get; init; }
    /// <summary>Closes that window; it answers with <see cref="Closed"/>, as when the person closes it.</summary>
    public required Action CloseWindow { get; init; }
    /// <summary><i>Add a set…</i>: Settings › Infusion set, on its list.</summary>
    public required Action AddSet { get; init; }
    /// <summary>The Pump page: where <i>Log set change</i> says why this PC can't.</summary>
    public required Action OpenPump { get; init; }

    /// <summary>The form while its window is open.</summary>
    public AddTreatmentForm? Open { get; private set; }

    /// <summary>The window closed: the next one starts empty.</summary>
    public void Closed() => Open = null;

    long NowS => clock.Now.ToUnixTimeSeconds();

    /// <summary>Add treatment: the cursor is in the field THE kinds' order puts first (<see cref="KindOrder"/> over
    /// <c>AppModel.KindFacts</c>). A pump user's window has two sides (<see cref="QuickActions"/>). It always opens
    /// beside the taskbar, from wherever it is asked for (docs/65-windows-look.md): the Mac's <c>atPointer</c> has no
    /// twin.</summary>
    /// <param name="answering">The alert whose <i>Treatment</i> opened it, counted as ringing.</param>
    /// <param name="treatment">Opened to log one (<i>Eat carbs</i>, <i>Take insulin</i>), so on
    /// <i>Treatment</i>.</param>
    /// <param name="logged">The set change just logged, shown on <i>Set</i>.</param>
    public void OpenAddTreatment(AlertKind? answering = null, bool treatment = false, Treatment? logged = null)
    {
        var facts = model.KindFacts;
        if (answering is { } alert) facts = facts with { Ringing = [.. facts.Ringing, alert.RawValue] };
        var field = KindOrder.Focus(facts, NowS);
        var asked = treatment || answering != null;
        if (Open is not { } form)
        {
            Open = form = NewForm(field, model.LogsSetChanges ? NewQuick(facts, logged, asked) : null);
        }
        else if (logged != null && form.Quick is { } quick)
        {
            if (!quick.Touched) quick.Start(logged);
            quick.Side = QuickSide.Set;
        }
        else
        {
            // already open: the cursor moves to that field (nothing typed is lost)
            if (asked && form.Quick is { } q) q.Side = QuickSide.Treatment;
            form.Ask(field);
        }
        Show(form);
    }

    /// <summary><i>Log change…</i> (<paramref name="logged"/> null) and <i>Last change</i>'s <i>Edit…</i> in Settings ›
    /// Infusion set: the same window, on its set side.</summary>
    public void OpenSetChange(Treatment? logged = null)
    {
        OpenAddTreatment(logged: logged);
        if (Open?.Quick is { } quick) quick.Side = QuickSide.Set;
    }

    /// <summary><i>Log set change</i> (the panel, the right-click menu, the high-glucose checklist): logged at once,
    /// the last set and now; then the window opens on that change, to correct or delete it.</summary>
    public async Task LogSetChange()
    {
        if (!treatments.CanWrite)
        {
            OpenPump();
            return;
        }
        var choice = model.SetChoice;
        var change = new Treatment(
            Treatment.Kind.Site, 0, NowS, TreatmentsModel.Millis(clock.Now), Treatment.Origin.Mac,
            St: choice.Next, Sd: choice.Days(choice.Next));
        if (await treatments.Log(change))
        {
            OpenAddTreatment(logged: change);
            return;
        }
        // not stored: the window says so, the same change ready to save again
        OpenAddTreatment(treatment: true);
        if (Open?.Quick is not { } quick) return;
        if (!quick.Touched) quick.Start();
        quick.Side = QuickSide.Set;
        quick.Problem = QuickActions.Failure.NotSaved;
    }

    AddTreatmentForm NewForm(Treatment.Kind field, QuickActions? quick) => new(field, quick, clock: clock)
    {
        Quiet = (rapid, carbs, at) => TreatmentQuietNote.Of(
            rapid, carbs, at, NowS, model.Alerts?.Settings, model.Alerts?.Mirroring ?? false),
        PenDuplicate = treatments.PenDuplicate,
        PumpDuplicate = entries =>
            model.Pump.Source != null && entries.FirstOrDefault(e => e.K == Treatment.Kind.Rapid) is { } rapid
                ? PumpList.Near(model.Pump.Boluses, rapid.T) : null,
        Save = LogAll,
        Close = CloseWindow,
    };

    /// <summary>Logs <paramref name="entries"/> one after another, and returns the ones that aren't in the
    /// log.</summary>
    async Task<ValueList<Treatment>> LogAll(ValueList<Treatment> entries)
    {
        var refused = new List<Treatment>();
        foreach (var e in entries)
            if (!await treatments.Log(e)) refused.Add(e);
        return [.. refused];
    }

    /// <summary>The window's two sides as it opens: the change logged under 6 h ago that this PC wrote, else a new one
    /// (at a new reservoir's time), and the side (<see cref="PumpSets.Opens"/>).</summary>
    QuickActions NewQuick(KindFacts facts, Treatment? logged, bool treatment)
    {
        var quick = new QuickActions(SetNow) { Save = SaveChange, Delete = DeleteChange, AddSet = AddSet };
        if (logged != null)
        {
            quick.Start(logged);
            quick.Side = QuickSide.Set;
            return quick;
        }
        var now = NowS;
        var rows = treatments.Rows.Where(r => r.Treatment.K == Treatment.Kind.Site).ToList();
        var correct = PumpSets.Correct([.. rows.Select(r => SiteEntry.Of(r.Treatment)!)], now);
        var stored = correct is { } i && treatments.CanChange(rows[i]) ? rows[i].Treatment : null;
        var site = PumpCard.Site(model.Pump, now, model.PumpParams, model.SiteEntries);
        var reservoirs = model.Pump.Parts
            .Where(p => p.Kind == PartKind.Insulin && p.By == PartBy.Pump && p.Start <= now).Select(p => (long?)p.Start);
        var refill = reservoirs.Max() is { } r && PumpSets.RefillAsk(now, r, site?.Start, refillShown) ? r : (long?)null;
        quick.Start(stored, refill);
        quick.Side = PumpSets.Opens(
            refill: refill != null, correcting: stored != null, low: KindOrder.Low(facts), ringing: facts.Ringing.Count > 0,
            treatment: treatment);
        if (quick.Side == QuickSide.Set) refillShown = refill;
        return quick;
    }

    /// <summary>Her set now, as the card has it.</summary>
    SetNow SetNow()
    {
        var (pump, parameters, sites, now) = (model.Pump, model.PumpParams, model.SiteEntries, NowS);
        return new SetNow(
            model.SetChoice, PumpCard.SitePart(pump, now, parameters, sites),
            PumpSets.Word(pump.Status?.Model ?? pump.Source?.Model, PumpCard.Site(pump, now, parameters, sites)?.Look),
            parameters.DayStartMin, parameters.Zone,
            Adds: !model.FollowsSomeoneElse);
    }

    TreatmentsModel.Row? RowOf(Treatment t) => treatments.Rows.FirstOrDefault(r => r.Id == t.Id);

    async Task<bool> SaveChange(Treatment? stored, Treatment entry) =>
        stored == null ? await treatments.Log(entry)
        : RowOf(stored) is { } row && await treatments.Log(entry, correcting: row);

    async Task<bool> DeleteChange(Treatment stored) => RowOf(stored) is { } row && await treatments.Delete(row);
}
