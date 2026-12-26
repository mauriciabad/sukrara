// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>One line of the Treatments page as it reads (#207, docs/37-treatment-list.md): the badge, what it was and
/// when, where a read-only entry lives, the delivery only when it says something, the glucose then. The page draws it
/// and decides nothing.</summary>
sealed record TreatmentRow
{
    /// <summary>One line of the pen's or the pump's doses.</summary>
    /// <param name="Quiet">In the secondary colour (an air shot).</param>
    public sealed record Dose(string Text, string Time, string Spoken, bool Quiet = false);

    /// <summary>The line's, stable over redraws.</summary>
    public required string Id { get; init; }
    /// <summary>What <c>GlucoseCard.TreatmentBadge</c> draws; null = the automatic doses' own neutral badge.</summary>
    public string? Badge { get; init; }
    public required string Title { get; init; }
    /// <summary>"From the pen · 1.5u primed"; null = typed by hand.</summary>
    public string? Pen { get; init; }
    /// <summary>An amount's own note.</summary>
    public string? Note { get; init; }
    /// <summary>"12:40 · 47m ago".</summary>
    public required string When { get; init; }
    /// <summary>Where a read-only entry lives (<i>From Nightscout · change it there</i>), under its time; null = none.
    /// </summary>
    public string? Elsewhere { get; init; }
    /// <summary>Her pump gave it: the lock, and the menu says why there is no <i>Edit</i> or <i>Delete</i>.</summary>
    public bool FromPump { get; init; }
    /// <summary>Who logged it: the tooltip, and Narrator's explanation.</summary>
    public string? LoggedBy { get; init; }
    public ValueList<Dose> Doses { get; init; } = [];
    /// <summary>The entry; null = a line of the pump's, no treatment.</summary>
    public TreatmentsModel.Row? Row { get; init; }
    public bool CanChange { get; init; }
    public TreatmentsModel.DeliveryShown? Delivery { get; init; }
    public Reading? Glucose { get; init; }

    /// <summary>What Narrator reads as one: its lines.</summary>
    public string Spoken => string.Join(", ", new[] { Title, Pen, Note, When, Elsewhere }.OfType<string>());

    /// <summary>"Glucose then 142 milligrams per decilitre, rising": the card's words for that reading and its own
    /// trend. </summary>
    public static string GlucoseSpoken(Reading reading, GlucoseUnit unit)
    {
        var spoken = GlucoseCard.SpokenReading(reading.Mgdl, reading.Trend?.Band, unit);
        return L10n.F($"Glucose then {spoken}");
    }

    /// <summary>The line of <paramref name="item"/>.</summary>
    /// <param name="ofPump">The entries the pump gave (<see cref="TreatmentsModel.PumpEntries"/>).</param>
    /// <param name="readings">Where the glucose then comes from.</param>
    public static TreatmentRow Of(
        TreatmentsModel.Item item, TreatmentsModel model, PumpState pump, IReadOnlySet<string> ofPump,
        IReadOnlyList<Reading> readings, DateTimeOffset now) => item switch
        {
            TreatmentsModel.Item.Entry e => Of(e.Row, model, pump, ofPump.Contains(e.Row.Id), readings, now),
            // never a treatment, never counted as given (docs/50 "Treatments": the ball pile, "1.5u?")
            TreatmentsModel.Item.Pile p => new TreatmentRow
            {
                Id = item.Id,
                Badge = "unconfirmed",
                Title = TreatmentsView.BolusText(new BolusText(BolusLook.Unconfirmed, p.Of.Units)),
                When = TreatmentsView.When(p.Of.T, now),
                Elsewhere = L10n.T("Not confirmed by your pump · check its history"),
                FromPump = true,
            },
            // never a bolus she gave: no treatment, no alert reads it
            TreatmentsModel.Item.Run { Of: var run } => new TreatmentRow
            {
                Id = item.Id,
                Title = RunTitle(run),
                When = $"{RunTime(run)} · {TreatmentsView.Since(DateTimeOffset.FromUnixTimeSeconds(run.To), now)}",
                Elsewhere = L10n.T("From your pump · given on its own"),
                FromPump = true,
                Doses = run.Count < 2 ? [] :
                [
                    .. run.Doses.Reverse().Select(d =>
                {
                    var (text, time) = ($"{TreatmentsView.Amount(d.Units)}u", TreatmentsView.Time(d.T));
                    return new Dose(text, time, $"{text}, {time}");
                }),
            ],
            },
            _ => throw new NotSupportedException(),
        };

    static TreatmentRow Of(
        TreatmentsModel.Row row, TreatmentsModel model, PumpState pump, bool fromPump, IReadOnlyList<Reading> readings,
        DateTimeOffset now)
    {
        var t = row.Treatment;
        var elsewhere = fromPump ? L10n.T("From your pump · read-only")
            : model.Pulled.Contains(t.Id) ? L10n.T("From Nightscout · change it there") : null;
        return new TreatmentRow
        {
            Id = t.Id,
            Badge = t.K.RawValue,
            Title = TreatmentsView.Title(t, model.SetChoice().Sets, fromPump ? TreatmentsModel.Bolus(t, pump) : null),
            Pen = TreatmentsView.PenLine(t),
            Note = t.K != Treatment.Kind.Note && t.N.Length > 0 ? t.N : null,
            When = TreatmentsView.When(t.T, now),
            Elsewhere = elsewhere,
            FromPump = fromPump,
            LoggedBy = elsewhere ?? TreatmentsView.LoggedBy(t, TreatmentsModel.IsMine(row), model.Wearer),
            Doses = t.Pd is { Count: > 1 } doses
                ? [.. doses.Select(d => new Dose(
                    TreatmentsView.DoseText(d), TreatmentsView.Time(d.T), TreatmentsView.DoseSpoken(d), Quiet: d.P))]
                : [],
            Row = row,
            CanChange = model.CanChange(row) && !fromPump,
            Delivery = model.Shown(row),
            Glucose = TreatmentsModel.GlucoseThen(readings, row),
        };
    }

    /// <summary>"Automatic: 9 doses, 2.4u" ("1 dose").</summary>
    public static string RunTitle(PumpRun run)
    {
        var u = $"{TreatmentsView.Amount(run.Units)}u";
        return run.Count == 1 ? L10n.F($"Automatic: 1 dose, {u}") : L10n.F($"Automatic: {run.Count} doses, {u}");
    }

    /// <summary>"14:20–15:05", one dose's "14:20".</summary>
    public static string RunTime(PumpRun run)
    {
        var to = TreatmentsView.Time(run.To);
        return run.From == run.To ? to : $"{TreatmentsView.Time(run.From)}–{to}";
    }
}
