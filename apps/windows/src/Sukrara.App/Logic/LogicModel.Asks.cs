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
            case AlertAction.Mute { Side: var side, Minutes: var minutes }: return await Mute(side, minutes);
            case AlertAction.Unmute { Side: var side }:
                rings.KeepAway(side);
                return await OrShownAgain(side, () => new ToLogic.Unmute(side)) is not false;
            case AlertAction.RemindLess { Side: var side }: return await Remind(side, new ToLogic.RemindLess(side));
            case AlertAction.RemindAsUsual { Side: var side }:
                return await Remind(side, new ToLogic.RemindAsUsual(side));
            case AlertAction.MuteAll { Until: var until }: return await MuteAll(until);
            case AlertAction.UnmuteAll:
                if (Deaf) hushed = DateTimeOffset.MinValue;
                return await OnceReady(() => new ToLogic.UnmuteAll()) is not false;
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

    async Task<bool> Mute(AlertSide side, int minutes)
    {
        rings.Quiet(side);
        rings.KeepAway(side);
        var clicked = guard.Steady;
        // its minutes count from the click, however late the logic hears of it
        var muted = await OrShownAgain(side, () =>
            (int)Math.Ceiling(minutes - (guard.Steady - clicked) / 60) is > 0 and var left
                ? new ToLogic.Mute(side, left) : null);
        // one that rang before the logic heard of it
        if (muted == true) rings.Quiet(side);
        return muted is not false;
    }

    async Task<bool> MuteAll(DateTimeOffset until)
    {
        rings.Notifier.SilenceAll();
        if (Deaf) hushed = until;
        var muted = await OnceReady(() => until > clock.Now
            ? new ToLogic.MuteAll(until >= Mutes.MuteAllForever ? null : until.ToUnixTimeSeconds()) : null);
        if (muted == true) rings.Notifier.SilenceAll();
        return muted is not false;
    }

    /// <summary>The alert goes on, so what Windows took away is there again as soon as the logic hears of it.</summary>
    async Task<bool> Remind(AlertSide side, ToLogic.Ask question)
    {
        rings.Quiet(side);
        rings.KeepAway(side);
        return await OnceReady(() =>
        {
            rings.Reshow(side);
            return question;
        }) is not false;
    }

    bool ShownAgain(AlertSide side)
    {
        rings.Quiet(side);
        rings.Reshow(side);
        return true;
    }

    /// <summary>What takes the notification away. It didn't happen, or nothing of it was left: then the notification is there
    /// again, for the alert or its mute goes on.</summary>
    async Task<bool?> OrShownAgain(AlertSide side, Func<ToLogic.Ask?> question)
    {
        var done = await OnceReady(() =>
        {
            rings.LetCome(side);
            return question();
        });
        if (done != true) rings.Reshow(side);
        return done;
    }

    async Task<bool> Seen(string slot, string? firing = null) =>
        !rings.Seen(slot, firing) || await OnceReady(() => rings.StillSeen(slot)) is not false;

    // MARK: answered before it is ready

    /// <summary>What a person answered while the logic couldn't hear, in its order: with the click that starts Sukrara, or while
    /// it is started again. Only in memory: with the window it is gone.</summary>
    readonly List<(Func<ToLogic.Ask?> Question, TaskCompletionSource<Task<bool?>> Told)> kept = [];
    /// <summary>Until when nothing is to sound here, as they said meanwhile; null = they said nothing of it.</summary>
    DateTimeOffset? hushed;

    /// <summary>It isn't ready, and may yet be: another version never is.</summary>
    bool Deaf => !Ready && Standing != LogicStanding.OtherVersion;

    /// <summary>An answer to an alert, told now, or once the logic is ready.</summary>
    /// <param name="question">What there is to say at that moment; null = nothing any more.</param>
    /// <returns>Whether it is done; null = there was nothing to say any more.</returns>
    Task<bool?> OnceReady(Func<ToLogic.Ask?> question)
    {
        if (!Deaf) return Told(question);
        var told = new TaskCompletionSource<Task<bool?>>(TaskCreationOptions.RunContinuationsAsynchronously);
        kept.Add((question, told));
        return told.Task.Unwrap();
    }

    async Task<bool?> Told(Func<ToLogic.Ask?> question) => question() is { } left ? await Done(left) : null;

    void TellKept()
    {
        var waited = kept.ToList();
        kept.Clear();
        // each is on its way before the next one is asked
        foreach (var (question, told) in waited) told.SetResult(Told(question));
    }

    /// <summary>The window's own, also while the logic isn't ready.</summary>
    public override string? NoTestAlert => null;

    public override NoticeContent? NotSaving => states.Saves?.Trouble is { } trouble ? LogicText.NotSaving(trouble) : null;

    public override bool DiskFull => states.Saves?.Trouble == "full";

    public override Task<bool> SendTestAlert(AlertKind kind)
    {
        var shown = new TaskCompletionSource<bool>();
        rings.Notifier.PostTest(kind, taken => shown.TrySetResult(taken));
        return shown.Task;
    }

    public override void AskImportantNotifications() => rings.Notifier.AskImportant();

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
        switch (await guard.Ask(new ToLogic.Log(treatment, HistoryNow), AnswerWithin))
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
        // all of one person: another one by now, and the next piece isn't given
        var (all, history) = (new List<Reading>(), HistoryNow);
        for (long? next = Math.Max(0, since.ToUnixTimeSeconds()); next is { } from;)
        {
            var piece = await guard.Ask(new ToLogic.Stored(from, history), LongAnswerWithin) is FromLogic.Ok ok
                ? await Task.Run(() => ok.Answer<LogicAnswer.Stored>()) : null;
            if (piece == null || piece.Next <= from) throw new IOException(L10n.T("Your stored readings can't be read now. Try again."));
            // as stored: the sensor's own rate, and no trend
            all.AddRange(piece.List.Select(r => new Reading(DateTimeOffset.FromUnixTimeSeconds(r.T), r.Mgdl, r.Rate)));
            next = piece.Next;
        }
        return all.ToValueList();
    }
}
