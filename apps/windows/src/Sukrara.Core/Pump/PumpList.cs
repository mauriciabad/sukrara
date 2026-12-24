// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>How a pump bolus reads in its row (<c>PumpList.Bolus</c>).</summary>
public enum BolusLook { Plain, Short, Extended, Unconfirmed }

/// <summary>A pump bolus as its row says it: <paramref name="Units"/> given (unconfirmed: the programmed dose),
/// <paramref name="Of"/> what was programmed when it stopped short or is still going in, and an extended bolus's part
/// <paramref name="Now"/> and the slow part <paramref name="Ext"/> over <paramref name="Minutes"/>.</summary>
public sealed record BolusText(
    BolusLook Look, double Units, double? Of = null, double? Now = null, double? Ext = null, int? Minutes = null);

/// <summary>The pump's unconfirmed bolus in the list (the ball pile, "1.5u?"): never a treatment.</summary>
public sealed record PumpPile(string Record, long T, double Units)
{
    public string Id => Record;
}

/// <summary>One stretch of automatic boluses in the list ("Automatic: 9 doses, 2.4u, 14:20–15:05"), its doses oldest
/// first. </summary>
public sealed record PumpRun(long From, long To, ValueList<AutoDose> Doses)
{
    public int Count => Doses.Count;
    public double Units => Num.Rounded(Doses.Sum(d => d.Units) * 1000) / 1000;
    public string Id => $"run-{From}";
}

/// <summary>What the pump adds to her entries in a list: <c>Piles</c> and <c>Runs</c>, each oldest first.</summary>
public sealed record PumpListRows(ValueList<PumpPile>? Piles = null, ValueList<PumpRun>? Runs = null)
{
    public ValueList<PumpPile> Piles { get; init; } = Piles ?? [];
    public ValueList<PumpRun> Runs { get; init; } = Runs ?? [];
}

/// <summary>The treatment list for pump users (docs/50 "Treatments", contracts/pump/README.md "The treatment list",
/// cases/list.json): how a pump bolus reads, the unconfirmed piles and the automatic runs a list shows beside her
/// entries, the pump bolus near a dose she logs, and her boluses for the reservoir's daily use.</summary>
public static class PumpList
{
    /// <summary>A dose she logs this close to a pump bolus may be the same insulin: Add Treatment asks first.</summary>
    public const long NearS = 1800;
    /// <summary>A longer gap between two automatic boluses starts a new run.</summary>
    public const long RunGapS = 3600;
    internal const double Eps = 0.0005;

    /// <summary>How <paramref name="d"/> reads in its row.</summary>
    public static BolusText Bolus(PumpBolusDetail d)
    {
        var given = d.Delivered ?? d.Programmed ?? 0;
        if (d.Unconfirmed) return new BolusText(BolusLook.Unconfirmed, d.Programmed ?? given);
        var cut = d.Programmed - given > Eps;
        if (d is { ExtUnits: > 0 and { } ext, ExtMinutes: > 0 and { } minutes })
        {
            var now = Math.Max(0, Num.Rounded(((d.Programmed ?? given) - ext) * 1000) / 1000);
            // an extended bolus still running is no stop: only one that ended short says "of"
            var ended = d.Ended is { } e && e != BolusEnd.Completed;
            return new BolusText(BolusLook.Extended, given, cut && ended ? d.Programmed : null, now, ext, minutes);
        }
        return cut ? new BolusText(BolusLook.Short, given, d.Programmed) : new BolusText(BolusLook.Plain, given);
    }

    /// <summary>What the list adds between <paramref name="from"/> and <paramref name="to"/> (epoch s) beside
    /// <paramref name="entries"/> (the listed treatments' times by id): the pump's unconfirmed boluses as piles and its
    /// automatic boluses as runs. A run ends after a gap over <see cref="RunGapS"/>, at any listed row between two
    /// doses, and at local midnight in <paramref name="zone"/>.</summary>
    public static PumpListRows Rows(
        IReadOnlyDictionary<string, long> entries, IEnumerable<PumpBolusDetail> boluses, IEnumerable<AutoDose> doses,
        TimeZoneInfo zone, long from, long to)
    {
        ValueList<PumpPile> piles =
        [
            .. boluses.Where(b => b.Treatment == null && b.Unconfirmed && b.T >= from && b.T <= to)
                .OrderBy(b => b.T).ThenBy(b => b.Record, StringComparer.Ordinal)
                .Select(b => new PumpPile(b.Record, b.T, Bolus(b).Units)),
        ];
        long[] marks = [.. entries.Values, .. piles.Select(p => p.T)];
        DateTime Day(long t) => zone.LocalTime(t).Date;
        var runs = new List<PumpRun>();
        var current = new List<AutoDose>();
        void Close()
        {
            if (current.Count > 0) runs.Add(new PumpRun(current[0].T, current[^1].T, [.. current]));
            current.Clear();
        }
        foreach (var d in doses.Where(d => d.Bolus && d.T >= from && d.T <= to).OrderBy(d => d.T))
        {
            if (current.Count > 0 && current[^1].T is var prev
                && (d.T - prev > RunGapS || marks.Any(m => m >= prev && m < d.T) || Day(prev) != Day(d.T))) Close();
            current.Add(d);
        }
        Close();
        return new PumpListRows(piles, [.. runs]);
    }

    /// <summary>The pump bolus within <see cref="NearS"/> of <paramref name="t"/> (the nearest; a tie: the later) as
    /// (time, units), else null.</summary>
    public static (long T, double Units)? Near(IEnumerable<PumpBolusDetail> boluses, long t) =>
        boluses.Where(b => Math.Abs(b.T - t) <= NearS && (b.Treatment != null || b.Unconfirmed))
            .MinBy(b => (Math.Abs(b.T - t), -b.T)) is { } near ? (near.T, Bolus(near).Units) : null;

    /// <summary>Her boluses for the reservoir's daily use: with bolus details from the pump its boluses only (what she
    /// injected never came from the reservoir; an unconfirmed one as programmed, the safe side), else the
    /// <paramref name="rapid"/> she logged.</summary>
    public static ValueList<(long T, double Units)> Given(
        IEnumerable<(long T, double Units)> rapid, IEnumerable<PumpBolusDetail> boluses)
    {
        var pump = boluses.Where(b => b.Treatment != null || b.Unconfirmed).OrderBy(b => b.T).ToList();
        return pump.Count == 0 ? rapid.ToValueList() : [.. pump.Select(b => (b.T, Bolus(b).Units))];
    }
}
