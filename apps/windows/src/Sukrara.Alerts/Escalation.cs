// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Alerts;

/// <summary>The wearer's wait for an answer to a very low (SPEC §4 "No answer to a very low", #39): what goes to the
/// followers from the wearer's run without this phone's actions (§2), with its very low escalated (<c>esc</c>) once
/// nobody answered it on the wearer's phone for <c>Escalation.Min</c> minutes, and <c>answered</c> when it was answered
/// after that. The same rule as Android's <c>AlertMachine</c>; the PC never is the wearer, so here it drives the shared
/// timelines' wearer (<c>contracts/alerts/scenarios</c>), and the follower side shows what it sends
/// (<see cref="AlertMirror"/>).</summary>
public sealed class EscalationWatch
{
    /// <summary>What the followers get.</summary>
    public abstract record Event
    {
        Event() { }

        /// <summary>A firing; <c>Esc</c> = minutes without an answer (escalated), null = not escalated.</summary>
        public sealed record Fire(AlertFiring Firing, int? Esc) : Event;
        public sealed record Clear(AlertFiring Firing) : Event;
        /// <summary>The firing on screen again without sound (<c>show</c>, SPEC §1 "Showing an alert").</summary>
        public sealed record Show(AlertFiring Firing) : Event;
        /// <summary>The escalated very low <c>Id</c> was answered on the wearer's phone.</summary>
        public sealed record Answered(AlertKind Kind, string Id) : Event;
    }

    /// <summary>The newest very-low firing the followers got in this stretch (null = none).</summary>
    string? id;
    /// <summary>The stretch's first very-low firing.</summary>
    DateTimeOffset? since;
    bool sent;
    bool answered;

    /// <summary>The stretch is over (Swift's <c>self = EscalationWatch()</c>).</summary>
    void Reset()
    {
        id = null;
        since = null;
        sent = false;
        answered = false;
    }

    /// <summary>Carbs logged at or after the very low first fired: an answer on the wearer's phone.</summary>
    public bool AnsweredBy(IEnumerable<AlertTreatment> treatments) =>
        treatments.Any(x => x.Kind == TreatmentKind.Carbs && x.At >= since);

    /// <summary>One input on the wearer at <paramref name="t"/>: <paramref name="shared"/> = the effects of the run
    /// without this phone's actions, <paramref name="answer"/> = the input is an answer on this phone (a tap, swipe or
    /// opening the app, a notification action, Mute all, carbs), <paramref name="newest"/> = that run's very low still
    /// up (sent again escalated when no repeat goes out now).</summary>
    public ValueList<Event> Step(
        IEnumerable<AlertEffect> shared, bool answer, AlertFiring? newest, EscalationSettings s, DateTimeOffset t)
    {
        var o = new List<Event>();
        int Minutes() => Math.Max(s.Min, (int)(t.TimeIntervalSince(since ?? t) / 60));
        foreach (var e in shared)
        {
            switch (e)
            {
                case AlertEffect.Fire { Firing: { Kind: AlertKind.VeryLow } f }:
                    if (id == null)
                    {
                        Reset();
                        since = t;
                    }
                    id = f.Id;
                    o.Add(new Event.Fire(f, sent && !answered ? Minutes() : null));
                    break;
                case AlertEffect.Fire { Firing: var f }:
                    // another level kind now: the very low is over
                    if (f.Kind.Group == AlertGroup.Level) Reset();
                    o.Add(new Event.Fire(f, null));
                    break;
                case AlertEffect.Clear { Firing: var f }:
                    if (f.Kind == AlertKind.VeryLow) Reset();
                    o.Add(new Event.Clear(f));
                    break;
                case AlertEffect.Show { Firing: var f }: o.Add(new Event.Show(f)); break;
            }
        }
        if (id is { } up && !answered && answer)
        {
            if (sent) o.Add(new Event.Answered(AlertKind.VeryLow, up));
            answered = true;
        }
        if (Due(s) is { } due && t >= due)
        {
            var last = o.FindLastIndex(e => e is Event.Fire { Firing.Kind: AlertKind.VeryLow });
            if (last >= 0) o[last] = ((Event.Fire)o[last]) with { Esc = Minutes() };
            else if (newest is { Kind: AlertKind.VeryLow }) o.Add(new Event.Fire(newest with { At = t }, Minutes()));
            sent = true;
        }
        return o.ToValueList();
    }

    /// <summary>When the escalation comes due (the timer), or null.</summary>
    public DateTimeOffset? Due(EscalationSettings s) =>
        id != null && !sent && !answered && s.On ? since?.Adding(s.Min * 60.0) : null;

    /// <summary>The clock was set back by <paramref name="d"/>: the wait keeps its length.</summary>
    public void ShiftBack(double d) => since = since?.ShiftedBack(d);
}
