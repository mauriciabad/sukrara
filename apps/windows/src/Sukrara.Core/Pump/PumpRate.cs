// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The rate the shape's point shows and the flow it comes with; <paramref name="Uh"/> null = no live rate (the
/// neutral form).</summary>
public sealed record PumpRateNow(double? Uh, PumpFlow Flow);

/// <summary>THE rate and the flow now (contracts/pump/README.md "The rate", "Holding and the flow"; cases/rate.json,
/// holding.json).</summary>
public static class PumpRate
{
    public const long SlotS = 300;
    /// <summary>Three whole empty slots with no automatic insulin: holding.</summary>
    public const long HoldS = 900;
    /// <summary>A source with no automatic dose in this long sends none: no live rate from doses.</summary>
    public const long DosesS = 86_400;

    /// <summary>The start of <paramref name="t"/>'s 5-minute slot.</summary>
    public static long SlotOf(long t) => (t % SlotS < 0 ? t / SlotS - 1 : t / SlotS) * SlotS;

    /// <summary>Doses grouped into their 5-minute slots, oldest first.</summary>
    public static ValueList<AutoSlot> Slots(IEnumerable<AutoDose> doses) =>
    [
        .. doses.GroupBy(d => SlotOf(d.T))
            .Select(g => new AutoSlot(
                g.Key, g.Where(d => !d.Bolus).Sum(d => d.Units), g.Where(d => d.Bolus).Sum(d => d.Units), g.Count()))
            .OrderBy(s => s.Start),
    ];

    /// <summary>The rate and flow now: holding, paused, pause over and stopped show 0 at once, even with no live rate.
    /// </summary>
    public static PumpRateNow Now(
        long now, PumpStatus status, IReadOnlyList<PumpMode> modes, IReadOnlyList<AutoSlot> slots,
        IReadOnlyList<DeliveryInterval> intervals, int windowMin, bool corrections, int? bolusWindowMin = null,
        bool liveRate = false)
    {
        var flow = Flow(now, status, modes, slots, intervals);
        // what the pump's state says is known even where the source sends no rate: 0 goes in
        return flow != PumpFlow.Flowing
            ? new PumpRateNow(0, flow)
            : new PumpRateNow(Uh(now, status, slots, windowMin, corrections, bolusWindowMin, liveRate), flow);
    }

    /// <summary>The rate before the flow: the reported rate plus the window's automatic boluses, or a dose-only window.
    /// A source that reports its rate (<paramref name="liveRate"/>) but doesn't know it now has no live rate: its slots
    /// hold only boluses, never its basal.</summary>
    public static double? Uh(
        long now, PumpStatus status, IReadOnlyList<AutoSlot> slots, int windowMin, bool corrections,
        int? bolusWindowMin = null, bool liveRate = false)
    {
        var bolusW = (bolusWindowMin ?? windowMin) * 60L;
        var w = windowMin * 60L;
        if (status.Delivery?.Rate is { } reported)
            return corrections ? reported + InWindow(slots, now, bolusW).Sum(s => s.Bolus) * 3600 / bolusW : reported;
        if (liveRate || status.Automation?.State is Automation.Manual or Automation.Off) return null;
        if (!InWindow(slots, now, DosesS).Any()) return null;
        var got = InWindow(slots, now, w).ToList();
        return (got.Sum(s => s.Basal) + (corrections ? got.Sum(s => s.Bolus) : 0)) * 3600 / w;
    }

    /// <summary>Stopped, pause over, paused, holding, else flowing (contracts/pump/README.md "Holding and the flow").
    /// </summary>
    public static PumpFlow Flow(
        long now, PumpStatus status, IReadOnlyList<PumpMode> modes, IReadOnlyList<AutoSlot> slots,
        IReadOnlyList<DeliveryInterval> intervals) =>
        StateFlow(now, status, modes)
        ?? (Holding(now, status, slots, intervals) ? PumpFlow.Holding : PumpFlow.Flowing);

    /// <summary>The flow the pump's state and the modes say (stopped, pause over, paused, holding), null =
    /// none.</summary>
    public static PumpFlow? StateFlow(long now, PumpStatus status, IReadOnlyList<PumpMode> modes)
    {
        var running = modes.Where(m => m.Start <= now && (m.End is not { } e || e > now)).ToList();
        var d = status.Delivery;
        var suspended = d?.Kind == DeliveryKind.Suspended;
        if (running.Any(m => m.Kind == ModeKind.Stopped) || suspended && d?.Why == SuspendWhy.Fault)
            return PumpFlow.Stopped;
        var pause = running.FirstOrDefault(m => m.Kind == ModeKind.Pause);
        var byHer = suspended && d?.Why is null or SuspendWhy.Person;
        if (pause?.ExpectedEnd <= now || byHer && d?.Until <= now) return PumpFlow.PauseOver;
        if (pause != null || byHer) return PumpFlow.Paused;
        return suspended ? PumpFlow.Holding : null;
    }

    /// <summary>Holding without the pump saying so: automation automatic, the source's rate unknown or 0, and no
    /// automatic insulin in the 15 min before the last contact, with something known before them.</summary>
    public static bool Holding(
        long now, PumpStatus status, IReadOnlyList<AutoSlot> slots, IReadOnlyList<DeliveryInterval> intervals)
    {
        if (status.Automation?.State != Automation.Automatic || status.Delivery?.Rate > 0) return false;
        var cover = Math.Min(now, status.T);
        var from = cover - HoldS;
        if (!slots.Any(s => s.Start < from) && !intervals.Any(i => i.Start < from)) return false;
        var slotInsulin = slots.Any(s => s.Units > 0 && s.Start + SlotS > from && s.Start < cover);
        var ivInsulin = intervals.Any(
            i => i.Kind != DeliveryKind.Suspended && i.Rate > 0 && i.Start < cover && (i.End ?? long.MaxValue) > from);
        return !slotInsulin && !ivInsulin;
    }

    /// <summary>The slots whose start is in <c>(now − w, now]</c>.</summary>
    static IEnumerable<AutoSlot> InWindow(IReadOnlyList<AutoSlot> slots, long now, long w) =>
        slots.Where(s => s.Start > now - w && s.Start <= now);
}
