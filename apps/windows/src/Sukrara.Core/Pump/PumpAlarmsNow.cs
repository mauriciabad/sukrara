// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>What a follower knows of the wearer's pump alarms now (contracts/alerts/SPEC.md §8): the newest pump
/// event's alarms open at its <paramref name="T"/> (the source's last contact), old from <paramref name="StaleS"/>
/// after it (<see cref="PumpFresh.StaleAfterS"/>, the moment the card strikes the pump). <paramref name="Pump"/> false
/// = the wearer has no pump any more (<c>{"v":5,"type":"pump"}</c>). The newest event is the whole truth of now: an
/// alarm it doesn't list as open is over.</summary>
public sealed record PumpAlarmsNow(long T, long StaleS, ValueList<PumpAlarm>? Open = null, bool Pump = true)
{
    public ValueList<PumpAlarm> Open { get; init; } = Open ?? [];

    /// <summary>Fresh at <paramref name="now"/>: not old yet (a time in the future counts as now).</summary>
    public bool Fresh(long now) => Pump && now - Math.Min(T, now) < StaleS;

    public static readonly PumpAlarmsNow NoPump = new(0, 0, Pump: false);

    /// <summary>A follower's: the wearer's pump event as one update from the source <paramref name="info"/>: its rows'
    /// alarms and the status's without <c>clr</c>, its <c>t</c>, old by the source's cadence. null = no status (a
    /// chunk).</summary>
    public static PumpAlarmsNow? Of(PumpUpdate u, PumpSourceInfo info)
    {
        if (u.Status is not { } st) return null;
        var open = u.Alarms.Where(a => a.Cleared == null).ToList();
        if (st.Alarm is { Cleared: null } alarm && !open.Any(x => x.Kind == alarm.Kind && x.T == alarm.T)) open.Add(alarm);
        return new PumpAlarmsNow(st.T, PumpFresh.StaleAfterS(info.EveryS, info.DelayS), [.. open]);
    }
}
