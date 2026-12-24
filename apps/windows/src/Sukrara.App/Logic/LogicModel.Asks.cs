// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

// What the windows ask of the logic.
sealed partial class LogicModel
{
    /// <summary>How long (s) an answer may take: one the logic gives by itself, and one that has to ask someone or read years
    /// of readings.</summary>
    const double AnswerWithin = 10, LongAnswerWithin = 60;
    /// <summary>A treatment whose answer the logic took to its end is looked for in the log of the next run, for so long
    /// (s): longer than who saved it waits to be told, for then it isn't refused but not confirmed.</summary>
    const double ConfirmedWithin = 30;

    async Task<bool> Done(ToLogic.Ask question, double within = AnswerWithin) =>
        await guard.Ask(question, within) is FromLogic.Ok;

    public override void Opened() => Tell(new ToLogic.Opened());

    // MARK: the alerts

    public override async Task<bool> Perform(AlertAction action)
    {
        // the sound stops first, whatever the logic says
        switch (action)
        {
            case AlertAction.Mute { Side: var side, Minutes: var minutes }:
                rings.Quiet(side);
                var muted = await OrShownAgain(new ToLogic.Mute(side, minutes), side);
                // one that rang before the logic heard of it
                if (muted) rings.Quiet(side);
                return muted;
            case AlertAction.Unmute { Side: var side }: return await OrShownAgain(new ToLogic.Unmute(side), side);
            case AlertAction.RemindLess { Side: var side }:
                return ShownAgain(side) && await Done(new ToLogic.RemindLess(side));
            case AlertAction.RemindAsUsual { Side: var side }:
                return ShownAgain(side) && await Done(new ToLogic.RemindAsUsual(side));
            case AlertAction.MuteAll { Until: var until }:
                rings.Notifier.SilenceAll();
                var all = await Done(
                    new ToLogic.MuteAll(until >= Mutes.MuteAllForever ? null : until.ToUnixTimeSeconds()));
                if (all) rings.Notifier.SilenceAll();
                return all;
            case AlertAction.UnmuteAll: return await Done(new ToLogic.UnmuteAll());
            // nothing of these is the logic's: Windows took the notification away, and Add treatment opens beside it
            case AlertAction.Reshow { Side: var side }: return ShownAgain(side);
            case AlertAction.Treatment { Side: var side }: return ShownAgain(side);
            case AlertAction.Dismissed { Side: var side, Firing: var firing }:
                return await Seen(side.MainKind.Group.RawValue, firing);
            case AlertAction.PumpSeen { Kind: var kind }: return await Seen(kind.RawValue);
            case AlertAction.SensorEndedSeen: return await Seen(LogicSlot.SensorEnded);
            case AlertAction.HighCheckSeen: return await Seen(LogicSlot.HighCheck);
            default: throw new ArgumentOutOfRangeException(nameof(action), action, null);
        }
    }

    bool ShownAgain(AlertSide side)
    {
        rings.Quiet(side);
        rings.Reshow(side);
        return true;
    }

    /// <summary>What takes the notification away. It didn't happen: then the notification is there again, for the alert or its
    /// mute goes on.</summary>
    async Task<bool> OrShownAgain(ToLogic.Ask question, AlertSide side)
    {
        var done = await Done(question);
        if (!done) rings.Reshow(side);
        return done;
    }

    async Task<bool> Seen(string slot, string? firing = null) =>
        rings.Seen(slot, firing) is not { } seen || await Done(seen);

    /// <summary>The window's own, also while the logic isn't ready.</summary>
    public override string? NoTestAlert => null;

    public override Task<bool> SendTestAlert(AlertKind kind)
    {
        var shown = new TaskCompletionSource<bool>();
        rings.Notifier.PostTest(kind, taken => shown.TrySetResult(taken));
        return shown.Task;
    }

    // MARK: the source, the link, the pump

    public override async Task<bool> RetrySource() =>
        SourceKind is { } kind && await Done(new ToLogic.Retry(kind), LongAnswerWithin);

    public override Task<bool> SetProfile(Profile me)
    {
        var profile = LogicProfile.Of(me);
        return Done(new ToLogic.Profile(profile.Name, profile.Avatar));
    }

    public override async Task<bool> LeaveLink(bool keepHistory)
    {
        if (!await Done(new ToLogic.Leave(keepHistory), LongAnswerWithin)) return false;
        // there is nobody's to go by any more
        Settings.Set(SettingsFrom.Custom.RawValue, WindowsSettings.SettingsFrom);
        return true;
    }

    public override Task<bool> AnswerPump(AccountPump asked, bool same) => Done(new ToLogic.PumpIs(asked, same));

    // MARK: treatments and readings

    public override async Task<bool> Send(Treatment treatment)
    {
        switch (await guard.Ask(new ToLogic.Log(treatment), AnswerWithin))
        {
            case FromLogic.Ok: return true;
            // it was never told
            case FromLogic.Failed { Q: null }: return false;
            // it said no
            case FromLogic.Failed { Reason: not (LogicProcess.NotRunning or LogicProcess.NoAnswer) } no:
                log.Error($"a treatment not logged: {no.Reason}");
                return false;
        }
        // it ended, or hangs and will be ended, with or without the entry on the disk: the next run's log has it or not
        var enough = clock.Now.AddingTimeInterval(ConfirmedWithin);
        while (!Logged(treatment) && clock.Now < enough) await sleep(1, CancellationToken.None);
        return Logged(treatment);
    }

    /// <summary>The log of the run that goes on has <paramref name="treatment"/>, or a later version of it. A deleted one is
    /// in it when no live one is.</summary>
    bool Logged(Treatment treatment)
    {
        if (!Ready) return false;
        var kept = states.Treatments.Entries.FirstOrDefault(t => t.Id == treatment.Id);
        return treatment.Del ? kept == null : kept?.U >= treatment.U;
    }

    /// <exception cref="IOException">They couldn't be read: an export must not look as if there were none.</exception>
    public override async Task<ValueList<Reading>> StoredReadings(DateTimeOffset since)
    {
        var answer = await guard.Ask(
            new ToLogic.Stored(Math.Max(0, since.ToUnixTimeSeconds())), LongAnswerWithin);
        var stored = answer is FromLogic.Ok ok ? await Task.Run(() => ok.Answer<LogicAnswer.Stored>()?.List
            // as stored: the sensor's own rate, and no trend
            .Select(r => new Reading(DateTimeOffset.FromUnixTimeSeconds(r.T), r.Mgdl, r.Rate)).ToValueList()) : null;
        return stored ?? throw new IOException(L10n.T("Your stored readings can't be read now. Try again."));
    }
}
