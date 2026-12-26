// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Alerts;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.LogicStandIn;

/// <summary>What the rules show, as messages to the window (Kotlin's <c>AlertPresenter</c> at the logic's end).</summary>
sealed class PipeNotifier(Pipe pipe, TimeSource clock, Func<AlertSettings> settings, Func<TimeZoneInfo> zone) : AlertNotifying
{
    /// <summary>The last ring of each slot that is up.</summary>
    readonly Dictionary<string, FromLogic.Ring> up = [];
    readonly HashSet<AlertSide> muted = [];
    /// <summary>The questions whose <c>rang</c> hasn't come.</summary>
    readonly Dictionary<int, string> asked = [];
    readonly List<AlertSide> back = [];
    int questions, firings;

    AlertSettings Rules => settings().At(clock.Now, zone());

    public bool Unanswered => asked.Count > 0;

    public ValueList<AlertSide> TakeBack()
    {
        ValueList<AlertSide> now = [.. back];
        back.Clear();
        return now;
    }

    public void ClearAll()
    {
        foreach (var slot in up.Keys.ToList()) Clear(slot);
        foreach (var side in muted.ToList()) RemoveMuted(side);
    }

    public void Rang(ToLogic.Rang rang)
    {
        if (!asked.Remove(rang.Q, out var id) || id != rang.Id) Fail($"an answer to no ring: {rang.Q}");
        if (rang.Heard == HeardBy.Nobody != (rang.Why != null)) Fail("a why without nobody, or nobody without it");
    }

    /// <summary>A mistake of the window's ends the timeline there.</summary>
    static void Fail(string what)
    {
        Console.Error.WriteLine(what);
        Environment.Exit(9);
    }

    void Ring(FromLogic.Ring ring)
    {
        int? q = ring.Sound ? ++questions : null;
        if (q is { } asks) asked[asks] = ring.Id;
        up[ring.Slot] = ring;
        pipe.Say(ring with { Q = q });
    }

    static FromLogic.Ring Notice(string slot, string kind, string id, bool sound, bool alarm, long at) => new(
        null, id, slot, kind, null, sound, alarm, false, 0, 1, at, null, null, null, 0, false, null, null);

    string Firing(string slot, bool sound) => sound || !up.TryGetValue(slot, out var last) ? $"{slot}-{++firings}" : last.Id;

    long Now => clock.Now.ToUnixTimeSeconds();

    public void Post(AlertFiring f, bool sound, string category, bool escalated = false)
    {
        var relaxed = category.StartsWith(AlertNotificationIDs.AlertRelaxedCategory, StringComparison.Ordinal);
        Ring(new(
            null, f.Id, f.Kind.Group.RawValue, f.Kind.RawValue, f.Kind.Side, sound,
            Rules.Ringing()[f.Kind].Alarm || escalated, escalated, f.Treated, f.N, f.At.ToUnixTimeSeconds(),
            f.Threshold,
            f.Reading is { } r
                ? new(r.At.ToUnixTimeSeconds(), (int)r.Mgdl, null, r.Rate, r.Band, TrendFrom.Readings) : null,
            null, relaxed ? settings().NotificationActions.RelaxMin : 0,
            !relaxed && !category.StartsWith(AlertNotificationIDs.AlertMuteOnlyCategory, StringComparison.Ordinal), null,
            null));
    }

    public void PostPump(PumpAlertKind kind, PumpAlarm cause, bool sound)
    {
        var slot = kind.RawValue;
        Ring(Notice(slot, cause.Kind.RawValue, Firing(slot, sound), sound, alarm: false, Now));
    }

    public void PostSensorEnded(bool sure, bool sound)
    {
        var rule = Rules.Ringing()[AlertKind.NoData];
        // it takes no data's place, and rings as it does
        Ring(Notice(
            LogicSlot.SensorEnded, LogicSlot.SensorEnded, Firing(LogicSlot.SensorEnded, sound), sound && rule.On, rule.Alarm,
            Now) with
        { Sure = sure });
    }

    public void PostHighCheck(bool sound) => Ring(Notice(
        LogicSlot.HighCheck, LogicSlot.HighCheck, Firing(LogicSlot.HighCheck, sound), sound, alarm: false, Now) with
    { Side = AlertSide.High });

    void Clear(string slot)
    {
        up.Remove(slot);
        pipe.Say(new FromLogic.Clear(slot));
    }

    public void Clear(AlertGroup group) => Clear(group.RawValue);
    public void ClearPump(PumpAlertKind kind) => Clear(kind.RawValue);
    public void ClearSensorEnded() => Clear(LogicSlot.SensorEnded);
    public void ClearHighCheck() => Clear(LogicSlot.HighCheck);

    public void PostMuted(AlertSide side, DateTimeOffset until, string category)
    {
        muted.Add(side);
        pipe.Say(new FromLogic.Muted(side, until.ToUnixTimeSeconds()));
    }

    public void RemoveMuted(AlertSide side)
    {
        muted.Remove(side);
        pipe.Say(new FromLogic.Muted(side, null));
    }

    public void Log(string line)
    {
        foreach (var side in AlertSide.AllCases)
            if (line == AlertLog.Back(side)) back.Add(side);
    }

    /// <summary>What the person's <c>seen</c> asks of the rules.</summary>
    public AlertAction Seen(ToLogic.Seen seen) =>
        seen.Slot == LogicSlot.SensorEnded ? new AlertAction.SensorEndedSeen()
        : seen.Slot == LogicSlot.HighCheck ? new AlertAction.HighCheckSeen()
        : PumpAlertKind.FromRawValue(seen.Slot) is { } pump ? new AlertAction.PumpSeen(pump)
        : new AlertAction.Dismissed(up.GetValueOrDefault(seen.Slot)?.Side ?? AlertSide.NoData, seen.Id);

    // the window's alone: it stops its sounds by itself, before it says what the person did
    public void Answered(string id) { }
    public void SilenceAll() { }
    public void PostTest(AlertKind kind, Action<bool>? shown = null) { }
    public void AskImportant() { }
    public void MonitoringStopped(string? reason) { }
}

/// <summary>Where <see cref="LastWord"/> would leave its notice with Windows: here it says when it would, which is the
/// logic's <c>plan</c>.</summary>
sealed class PlanCenter(Pipe pipe) : NotificationPosting
{
    long? said = -1;

    void Plan(long? noData)
    {
        if (noData == said) return;
        said = noData;
        pipe.Say(new FromLogic.Plan(noData));
    }

    public void Add(NotificationRequest request, Action<NotificationError?> done)
    {
        if (request is { Id: LastWord.Id, At: { } at }) Plan(at.AddSeconds(-LastWord.Margin).ToUnixTimeSeconds());
        done(null);
    }

    public void RemoveDelivered(params IReadOnlyList<string> ids) { }

    public void RemoveScheduled(params IReadOnlyList<string> ids)
    {
        if (ids.Contains(LastWord.Id)) Plan(null);
    }

    public NotificationState State => new(NotificationPermission.Allowed, TimeSensitive.On);
}
#endif
