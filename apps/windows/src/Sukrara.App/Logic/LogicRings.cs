// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What shows and sounds an alert on this PC.</summary>
/// <param name="Center">Windows' notifications.</param>
/// <param name="Player">Sukrara's own sounds.</param>
/// <param name="Sound">Whether what it plays can be heard.</param>
/// <param name="Text">The words; null = the person's language.</param>
sealed record AlertDelivery(
    NotificationPosting Center, AlertPlaying Player, Func<PcSoundState> Sound, AlertText? Text = null);

/// <summary>Rings what the logic says to ring, through the <see cref="App.Notifier"/>, and answers each time who was heard
/// (docs/67 "Rings"). The logic decides whether and when; here is only how, so the same alert rings as often as it is told
/// to. Used on the UI thread.</summary>
sealed class LogicRings
{
    /// <summary>A ring nobody was heard for by then (s) wasn't heard: the logic waits 3 s for the answer.</summary>
    internal const double AnswerWithin = 2.5;

    static readonly Log log = new("alerts");

    readonly AlertDelivery delivery;
    readonly AppModel model;
    readonly Func<AlertSettings> rules;
    readonly Action<ToLogic> send;
    readonly TimeSource clock;
    readonly Func<double, CancellationToken, Task> sleep;
    /// <summary>The last ring of each slot that is up, dismissed or not.</summary>
    readonly Dictionary<string, FromLogic.Ring> up = [];
    /// <summary>The sides whose note says that they are muted, and until when.</summary>
    readonly Dictionary<AlertSide, DateTimeOffset> muted = [];
    /// <summary>The slots whose notification the person dismissed or clicked: only a new ring brings it back.</summary>
    readonly HashSet<string> seen = [];
    /// <summary>The rings that wait for their answer, by their slot. <c>Again</c>: it was told as heard, and its turn to sound
    /// never came.</summary>
    readonly Dictionary<string, (FromLogic.Ring Ring, bool Again)> asked = [];
    /// <summary>The rings told as heard by Sukrara's own sound.</summary>
    readonly Dictionary<string, FromLogic.Ring> told = [];
    /// <summary>The rules as the ring being shown wants them: how it rings is decided already.</summary>
    AlertSettings? ringing;

    /// <param name="delivery">Shows and sounds.</param>
    /// <param name="model">The unit, the ranges and whether this PC can add treatments.</param>
    /// <param name="rules">The alert settings in force.</param>
    /// <param name="send">Tells the logic.</param>
    /// <param name="zone">The time zone now, for the night's rules.</param>
    /// <param name="failedSteps">Gets the notifications Windows refused.</param>
    public LogicRings(
        AlertDelivery delivery, AppModel model, Func<AlertSettings> rules, Action<ToLogic> send, TimeSource clock,
        Func<double, CancellationToken, Task> sleep, Func<TimeZoneInfo> zone, Action<ValueSet<string>> failedSteps)
    {
        (this.delivery, this.model, this.rules, this.send) = (delivery, model, rules, send);
        (this.clock, this.sleep) = (clock, sleep);
        Notifier = new Notifier(
            delivery.Center, delivery.Player, () => ringing ?? rules(), delivery.Text, clock, () => model.Unit,
            () => model.Graph.Bands, () => model.Settings.Value(WindowsSettings.ThroughFocus), zone)
        {
            Why = () => Because,
            EventLog = log.Info,
            OnFailedSteps = failedSteps,
            OnHeard = Heard,
            OnTurnLost = TurnLost,
        };
    }

    public Notifier Notifier { get; }

    /// <summary>Why no data comes, as the last <i>No data</i> says it.</summary>
    public AlertText.Why? Because { get; private set; }

    // MARK: from the logic

    public void Ring(FromLogic.Ring r)
    {
        // this one crossed with the person's answer to it
        if (!r.Sound && seen.Contains(r.Slot) && up.GetValueOrDefault(r.Slot)?.Id == r.Id) return;
        seen.Remove(r.Slot);
        // the wearer answered on their phone what nobody had: what rings here for it is over
        if (!r.Sound && up.GetValueOrDefault(r.Slot) is { Escalated: true } was && was.Id == r.Id && !r.Escalated)
            Notifier.Answered(NotificationID(r.Slot));
        up[r.Slot] = r;
        if (r.Slot == AlertGroup.NoData.RawValue) Because = r.Because?.Why;
        if (r.Q != null) Expect(r);
        Show(r, r.Sound);
    }

    public void Clear(string slot)
    {
        up.Remove(slot);
        seen.Remove(slot);
        told.Remove(slot);
        // over before Windows was heard in its place: nobody has to hear of it any more
        if (asked.GetValueOrDefault(slot).Again) asked.Remove(slot);
        if (AlertGroup.FromRawValue(slot) is { } group) Notifier.Clear(group);
        else if (PumpAlertKind.FromRawValue(slot) is { } pump) Notifier.ClearPump(pump);
        else if (slot == LogicSlot.SensorEnded) Notifier.ClearSensorEnded();
        else if (slot == LogicSlot.HighCheck) Notifier.ClearHighCheck();
    }

    public void Muted(FromLogic.Muted m)
    {
        if (m.Until is not { } end)
        {
            muted.Remove(m.Side);
            Notifier.RemoveMuted(m.Side);
            return;
        }
        muted[m.Side] = DateTimeOffset.FromUnixTimeSeconds(end);
        ShowMuted(m.Side);
    }

    /// <summary>The logic has ended: nobody waits for an answer any more. What rings goes on until the person answers
    /// it.</summary>
    public void Forsaken()
    {
        asked.Clear();
        told.Clear();
    }

    /// <summary>The logic runs, and <paramref name="active"/> are the alerts whose condition holds: one that ended while it was
    /// gone goes, for nobody will say so any more. Also one of a Sukrara that ended before this one, which only Windows still
    /// knows. (It clears the other slots by itself: docs/67.)</summary>
    public void Resumed(IEnumerable<AlertGroup> active)
    {
        foreach (var gone in AlertGroup.AllCases.Except(active)) Clear(gone.RawValue);
    }

    // MARK: showing

    static string NotificationID(string slot) =>
        AlertGroup.FromRawValue(slot) is { } group ? AlertNotificationIDs.NotificationID(group)
        : PumpAlertKind.FromRawValue(slot) is { } pump ? AlertNotificationIDs.PumpNotificationID(pump)
        : slot == LogicSlot.SensorEnded ? AlertNotificationIDs.SensorEndedID : AlertNotificationIDs.HighCheckID;

    void Show(FromLogic.Ring r, bool sound)
    {
        var kind = AlertKind.FromRawValue(r.Kind);
        ringing = Ringing(kind ?? AlertKind.NoData, r.Alarm);
        try
        {
            if (r.Slot == LogicSlot.SensorEnded) Notifier.PostSensorEnded(r.Sure ?? true, sound);
            else if (r.Slot == LogicSlot.HighCheck) Notifier.PostHighCheck(sound);
            else if (PumpAlertKind.FromRawValue(r.Slot) is { } pump)
                Notifier.PostPump(
                    pump, new PumpAlarm(AlarmKind.FromRawValue(r.Kind) ?? AlarmKind.Other, r.At), sound);
            else if (kind is { } of)
                Notifier.Post(
                    Firing(r, of), sound,
                    AlertNotificationIDs.Category(of, r.Relaxed > 0, r.CanRelax, model.TreatmentLog.CanWrite),
                    r.Escalated);
            else log.Error("a ring of a kind nobody knows");
        }
        finally { ringing = null; }
    }

    /// <summary>The rules in force, but for <paramref name="kind"/>, which rings as the logic says, day and night and
    /// wherever else her alarms ring.</summary>
    AlertSettings Ringing(AlertKind kind, bool alarm)
    {
        var s = rules();
        return s.With(kind, s[kind] with { On = true, Alarm = alarm }) with { Rings = [], Night = new() };
    }

    static AlertFiring Firing(FromLogic.Ring r, AlertKind kind) => new(
        r.Id, kind, DateTimeOffset.FromUnixTimeSeconds(r.At), r.Threshold ?? 0, r.N, r.Treated,
        r.Reading is { } reading ? new GlucoseSample(reading.Reading) : null);

    void ShowMuted(AlertSide side) =>
        Notifier.PostMuted(side, muted[side], AlertNotificationIDs.MutedCategory(side, model.TreatmentLog.CanWrite));

    // MARK: who was heard

    void Expect(FromLogic.Ring r)
    {
        // each gets its answer: the one before in its place wasn't heard before this one came
        if (asked.ContainsKey(r.Slot)) Answer(r.Slot, HeardBy.Nobody, Unheard.Error);
        told.Remove(r.Slot);
        Expect(r, again: false);
    }

    void Expect(FromLogic.Ring r, bool again)
    {
        asked[r.Slot] = (r, again);
        MainActor.Start(async () =>
        {
            await sleep(AnswerWithin, CancellationToken.None);
            if (asked.GetValueOrDefault(r.Slot) == (r, again)) Answer(r.Slot, HeardBy.Nobody, WhyNobody);
        });
    }

    /// <summary>The notification <paramref name="id"/> was told as heard and didn't sound: unless Windows is heard now,
    /// nobody was.</summary>
    void TurnLost(string id)
    {
        if (told.FirstOrDefault(t => NotificationID(t.Key) == id).Value is not { } r) return;
        told.Remove(r.Slot);
        Expect(r, again: true);
    }

    /// <summary>The person answered <paramref name="slot"/>'s alert before anybody was heard: they have noticed it, and it
    /// needn't ring again for that.</summary>
    void Noticed(string slot)
    {
        told.Remove(slot);
        if (asked.ContainsKey(slot)) Answer(slot, HeardBy.Windows, null);
    }

    /// <summary>The notification <paramref name="id"/> sounds.</summary>
    void Heard(string id, HeardBy by)
    {
        if (asked.Keys.FirstOrDefault(slot => NotificationID(slot) == id) is not { } slot) return;
        // it plays, and Windows turns it down to nothing
        var silent = delivery.Sound() switch
        {
            PcSoundState.NoOutput or PcSoundState.Off => true,
            PcSoundState.SukraraOff => by == HeardBy.Sukrara,
            _ => false,
        };
        if (silent) Answer(slot, HeardBy.Nobody, WhyNobody);
        else Answer(slot, by, null);
    }

    void Answer(string slot, HeardBy by, Unheard? why)
    {
        if (!asked.Remove(slot, out var question)) return;
        var (r, again) = question;
        // it was told as heard, and is
        if (again && by != HeardBy.Nobody) return;
        if (by == HeardBy.Sukrara) told[slot] = r;
        if (why is { } reason) log.Error($"nobody heard {r.Kind}: {reason.RawValue}");
        send(new ToLogic.Rang(r.Q!.Value, r.Id, by, why));
    }

    Unheard WhyNobody
    {
        get
        {
            var state = delivery.Center.State;
            return state.Permission.Off ? Unheard.NotificationsOff
                : delivery.Sound() switch
                {
                    PcSoundState.NoOutput => Unheard.NoDevice,
                    PcSoundState.Off or PcSoundState.SukraraOff => Unheard.Muted,
                    _ => state.Sounds ? Unheard.Error : Unheard.Muted,
                };
        }
    }

    // MARK: the person's answers

    /// <summary>The person acted on <paramref name="side"/>, here or on the notification: its sound stops now, Windows' own
    /// too, whatever the logic says to it.</summary>
    public void Quiet(AlertSide side)
    {
        var slot = side.MainKind.Group.RawValue;
        if (up.GetValueOrDefault(slot)?.Side != side) return;
        Notifier.Silence(NotificationID(slot));
        Noticed(slot);
    }

    /// <summary>Windows takes a notification away once one of its buttons is used: <paramref name="side"/>'s comes back
    /// without sound, its alert or, with none up, the note that it is muted.</summary>
    public void Reshow(AlertSide side)
    {
        var slot = side.MainKind.Group.RawValue;
        if (up.GetValueOrDefault(slot) is { } r && r.Side == side)
        {
            seen.Remove(slot);
            Show(r, sound: false);
        }
        else if (muted.GetValueOrDefault(side) > clock.Now) ShowMuted(side);
    }

    /// <summary>The person dismissed or clicked the notification of <paramref name="slot"/>.</summary>
    /// <param name="firing">The one it was of; null = the last.</param>
    /// <returns>What to tell the logic; null = it was of an alert that has since given way to another.</returns>
    public ToLogic.Seen? Seen(string slot, string? firing = null)
    {
        var last = up.GetValueOrDefault(slot);
        if ((firing ?? last?.Id) is not { } id || last != null && last.Id != id) return null;
        Notifier.Answered(NotificationID(slot));
        Noticed(slot);
        if (last != null) seen.Add(slot);
        return new(slot, id);
    }
}
