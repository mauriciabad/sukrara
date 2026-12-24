// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>A temp basal record in Nightscout's <c>Temp Basal</c> shape: <paramref name="Percent"/> is Nightscout's
/// change from the scheduled basal (−30 = 70 %), <paramref name="Suspend"/> a record that says it is a suspend
/// (Loop's).</summary>
public sealed record TempRecord(
    long T, double DurationMin, double? Absolute = null, double? Percent = null, bool Suspend = false);

/// <summary>Temp basal records → delivery intervals, the reading traps (contracts/pump/README.md "Reading traps";
/// cases/delivery.json).</summary>
public static class PumpDelivery
{
    /// <summary><paramref name="scheduled"/>: the profile's basal (u/h, null = unknown). Records in any order; the
    /// newest may still run at <paramref name="now"/>.</summary>
    public static ValueList<DeliveryInterval> FromTemps(IEnumerable<TempRecord> records, double? scheduled, long now)
    {
        var sorted = records.OrderBy(r => r.T).ToList();
        var o = new List<DeliveryInterval>();
        for (var i = 0; i < sorted.Count; i++)
        {
            var r = sorted[i];
            var next = i + 1 < sorted.Count ? sorted[i + 1].T : (long?)null;
            if (r.DurationMin <= 0)
            {
                // a cancel: back to scheduled, not 0 u/h
                o.Add(new DeliveryInterval(DeliveryKind.Scheduled, r.T, next, Rate: scheduled));
                continue;
            }
            var expectedEnd = r.T + Num.Long(r.DurationMin * 60);
            var end = next <= expectedEnd ? next : expectedEnd <= now ? expectedEnd : (long?)null;
            o.Add(
                r.Suspend
                    ? new DeliveryInterval(
                        DeliveryKind.Suspended, r.T, end, expectedEnd, Rate: 0, Why: SuspendWhy.Person)
                    : new DeliveryInterval(
                        DeliveryKind.Temp, r.T, end, expectedEnd, Rate: r.Absolute ?? scheduled * (100 + r.Percent) / 100,
                        Percent: 100 + r.Percent));
            if (end == expectedEnd && (next is not { } n || n > expectedEnd))
                o.Add(new DeliveryInterval(DeliveryKind.Scheduled, expectedEnd, next, Rate: scheduled));
        }
        return [.. o];
    }
}
