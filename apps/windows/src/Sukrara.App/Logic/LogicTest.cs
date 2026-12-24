// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

// What crosses only with a logic started with `--test` (docs/67 "Tests"): the timelines of contracts/alerts/scenarios give its
// rules what its sources would, and the time. Nothing of it is in a release.
abstract partial record ToLogic
{
    /// <summary>What time it is now. Nothing is looked at for it: that is <see cref="Clock"/>'s, so that what comes at the
    /// same moment comes first.</summary>
    /// <param name="Elapsed">The clock that never jumps (s): a clock that was set is told from time that passed by it alone. It
    /// counts the time asleep, and on through <see cref="Again"/> and a process that ended.</param>
    public sealed record Time(long T, long Elapsed) : Ask;

    /// <summary>One of these. <paramref name="Device"/> begins a timeline: rules with nothing saved, on that device.
    ///</summary>
    /// <param name="Device"><c>computer</c> (rules of its own), <c>mirror</c> (repeats the wearer's alerts) or <c>phone</c>
    /// (the wearer's own).</param>
    /// <param name="Reading">A reading.</param>
    /// <param name="Doses">All the insulin and carbs logged.</param>
    /// <param name="Sensor">The sensor's life.</param>
    /// <param name="Source">When another source began.</param>
    /// <param name="Event">An alert event of the wearer's phone.</param>
    /// <param name="End">What the source says of its sensor's end.</param>
    /// <param name="Pump">The alarms the wearer's pump has now.</param>
    /// <param name="PumpSet">Her infusion set.</param>
    public sealed record Given(
        string? Device = null, GivenReading? Reading = null, ValueList<GivenDose>? Doses = null,
        GivenSensor? Sensor = null, long? Source = null, GivenEvent? Event = null, SensorEndNow? End = null,
        PumpAlarmsNow? Pump = null, GivenSet? PumpSet = null) : Ask;

    /// <summary>The rules start anew from what is on the disk, in the same process.</summary>
    public sealed record Again : Ask;
}

abstract partial record FromLogic
{
    /// <summary>What a test needs and no ring tells, before each <see cref="Ok"/>.</summary>
    /// <param name="Back">The sides whose Mute or <i>Repeat less</i> ended back in range.</param>
    /// <param name="Events">The alert events the wearer's phone sends its followers.</param>
    /// <param name="Next">When the rules look again by themselves; null = never.</param>
    public sealed record Did(ValueList<AlertSide> Back, ValueList<GivenEvent> Events, long? Next) : FromLogic;
}

sealed partial class LogicModel
{
    /// <summary>For a test: every message, once it is taken up.</summary>
    internal Action<FromLogic>? Heard { get; set; }

    /// <summary>For a test: asks as a source would say it.</summary>
    internal Task<FromLogic> Ask(ToLogic.Ask question) => guard.Ask(question, LongAnswerWithin);

    /// <summary>For a test: how often the logic has beaten.</summary>
    internal int Beats => guard.Beats;

    /// <summary>For a test: the logic's process ends without a goodbye.</summary>
    internal void KillLogic() => guard.Kill();
}

/// <param name="Held">The rate the fast alerts judge (contracts/trend).</param>
sealed record GivenReading(long T, double Mgdl, double? Rate, int? Band, double? Held);

sealed record GivenDose(TreatmentKind Kind, long At);

sealed record GivenSensor(long Start, long End, long WarmUntil);

/// <param name="Since">When it went in; null = not known.</param>
sealed record GivenSet(long? Since);

/// <param name="State"><c>fire</c>, <c>show</c>, <c>clear</c> or <c>answered</c> (contracts/protocol/PROTOCOL-v2.md
/// "Alerts").</param>
/// <param name="Esc">Nobody answered it there for so many minutes (#39).</param>
sealed record GivenEvent(
    string State, string Id, AlertKind Kind, long At, GivenReading? Reading, double? Threshold, int N, int Treated,
    int? Esc);
#endif
