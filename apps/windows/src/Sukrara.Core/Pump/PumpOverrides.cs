// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>A state that takes a header slot: since when, and its set end (an end: a ring; none: a square).</summary>
public sealed record PumpOverride(OverrideKind Kind, long? Since, long? End);

/// <summary>The states that take a header slot, most important first (contracts/pump/README.md "Overrides";
/// cases/overrides.json; docs/50 "Slots and their priority").</summary>
public static class PumpOverrides
{
    /// <summary><paramref name="treatment"/>: the last treatment logged in Sukrara while it holds a slot (its kind
    /// becomes <c>Treatment</c>).</summary>
    public static ValueList<PumpOverride> Active(
        long now, PumpStatus status, IReadOnlyList<PumpMode> modes, PumpOverride? treatment = null)
    {
        var o = new List<PumpOverride>();
        void Add(OverrideKind kind, long? since, long? end) => o.Add(new PumpOverride(kind, since, end));
        bool Has(OverrideKind kind) => o.Any(x => x.Kind == kind);
        var running = modes.Where(m => m.Start <= now && (m.End is not { } e || e > now))
            .OrderByDescending(m => m.Start).ToList();
        PumpMode? First(ModeKind kind) => running.FirstOrDefault(m => m.Kind == kind);
        var d = status.Delivery;
        var flow = PumpRate.StateFlow(now, status, modes);
        switch (flow)
        {
            case PumpFlow.Stopped:
                Add(OverrideKind.Stopped, First(ModeKind.Stopped)?.Start, null);
                break;
            case PumpFlow.PauseOver:
                Add(OverrideKind.PauseOver, First(ModeKind.Pause)?.ExpectedEnd ?? d?.Until, null);
                break;
            case PumpFlow.Paused:
                var pause = First(ModeKind.Pause);
                Add(OverrideKind.Paused, pause?.Start, pause != null ? pause.ExpectedEnd : d?.Until);
                break;
        }
        // a stop or a pause cancels any bolus on every pump: a bolus only beside insulin that flows
        if (status.Bolus is { } b && flow is null or PumpFlow.Holding)
        {
            switch (b.Phase)
            {
                case BolusPhase.Starting or BolusPhase.Delivering:
                    Add(OverrideKind.Bolus, null, null);
                    // a dual wave: its slow part to come takes its own place (until its end, when the source says it)
                    if (b.ExtUnits > 0 && b.ExtMinutes > 0) Add(OverrideKind.Extended, null, b.End);
                    break;
                case BolusPhase.Extended when b.End is not { } end || end > now:
                    Add(OverrideKind.Extended, null, b.End);
                    break;
            }
        }
        foreach (var m in running)
        {
            if (m.ExpectedEnd <= now) continue;
            OverrideKind? kind = m.Kind switch
            {
                ModeKind.Limited => OverrideKind.Limited,
                ModeKind.Manual => OverrideKind.Manual,
                ModeKind.More => OverrideKind.More,
                ModeKind.Less => OverrideKind.Less,
                ModeKind.Sleep => OverrideKind.Sleep,
                _ => null,
            };
            if (kind is { } k && !Has(k)) Add(k, m.Start, m.ExpectedEnd);
        }
        OverrideKind? said = status.Automation?.State switch
        {
            Automation.Limited => OverrideKind.Limited,
            Automation.Manual or Automation.Off => OverrideKind.Manual,
            _ => null,
        };
        if (said is { } s && !Has(s)) Add(s, status.Automation?.Since, null);
        if (treatment != null) o.Add(treatment with { Kind = OverrideKind.Treatment });
        return [.. o.OrderBy(x => x.Kind)];
    }
}
