// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Tells the person that Sukrara itself died (Windows only). Everything else that rings needs Sukrara running; if
/// it crashes, or is ended from outside, nothing would ever ring again and nobody would know.
/// <para>So one notification always waits in Windows for a little after the moment <i>No data</i> would ring if nothing
/// new came. Every reading moves it on. While Sukrara lives it never shows: at that moment Sukrara rings <i>No data</i> by
/// itself, or knows why not, and moves it on first. With Sukrara gone nobody moves it, and Windows shows it with its own
/// alarm sound: "Sukrara may have stopped", with a button that opens it.</para>
/// <list type="bullet">
/// <item><b>When</b> comes from the alert engine itself, run ahead on a copy (<see cref="NextNoData"/>): its night rules,
/// mutes, repeats and the time a source has to answer after a sleep all count. Never while <i>No data</i> is off or nothing
/// is read.</item>
/// <item><b>Taken away</b> on Quit and before the PC sleeps: Sukrara isn't dead then. Awake again it is put back once the
/// engine knows how long the source has to answer.</item>
/// <item><b>What it can't do:</b> ring on a PC that sleeps or is off. Windows drops a scheduled notification that is more
/// than 5 minutes late
/// (<see href="https://learn.microsoft.com/windows/apps/develop/notifications/app-notifications/app-notifications-scheduled">Schedule
/// an app notification</see>).</item>
/// <item><b>The first show</b>: Windows takes a scheduled notification of an app that has never shown one, and at its
/// moment drops it without a word. So each opening first shows one that nobody sees (silent, not on screen, taken away
/// after <see cref="FirstStays"/>) and schedules after it. Microsoft documents neither; tried by hand on 2026-12-24,
/// Windows 11 build 26300, with ids that have no program at all: never shown before → dropped, 2 of 2; shown before →
/// it came, 2 of 2; shown before only like this first one → it came, 1 of 1. Not tried: Windows 10, during Do not disturb,
/// with sound, after a restart of Windows.</item>
/// </list></summary>
/// <param name="later">Does something on the UI thread after so many seconds; null = really.</param>
sealed class LastWord(
    NotificationPosting center, TimeSource clock, AlertText? text = null, Action<double, Action>? later = null)
{
    public const string Id = "app.mauri.sukrara.last-word";
    public const string Category = "app.mauri.sukrara.last-word";
    public const string FirstId = "app.mauri.sukrara.first";
    /// <summary>How long the first one stays (s), as it was tried.</summary>
    public const double FirstStays = 2;

    /// <summary>How long after <i>No data</i>'s moment it shows (s): longer than a living Sukrara can be late, so the two
    /// never both ring. Sukrara's timer looks at the clock every 15 s, and small corrections of the PC's clock count as
    /// none up to 60 s (<see cref="ClockWatch.Tolerance"/>); a Sukrara that crashed is open again by itself within seconds
    /// and moves this on. And no longer than the source gets to answer before <i>No data</i> rings
    /// (<see cref="AlertEngine.Asks"/>): the person waits 2 minutes more, not 10.</summary>
    public const double Margin = AlertEngine.Asks;

    /// <summary>How far ahead a ring is looked for: over a night's rules and the longest Mute all.</summary>
    static readonly TimeSpan horizon = TimeSpan.FromHours(48);
    /// <summary>More steps than two days of repeats take: the end of the search whatever the rules do.</summary>
    const int MostSteps = 5000;

    static readonly Log log = new("alerts");
    readonly AlertText text = text ?? AlertText.Preferred();
    readonly Action<double, Action> later = later ?? ((seconds, body) => MainActor.Start(async () =>
    {
        await Sleep.For(seconds, CancellationToken.None);
        body();
    }));

    /// <summary>Windows took this run's first one.</summary>
    bool introduced;

    /// <summary>How long (s) after saying so the PC may take to sleep. Windows doesn't say when a sleep was called
    /// off.</summary>
    const double SleepsWithin = 120;
    /// <summary>The PC said that it goes to sleep: for how long (s) it had slept and been awake by then.</summary>
    (double Asleep, double Awake)? sleeping;
    double Awake => (clock.Monotonic ?? clock.Now.TimeIntervalSince1970) - (clock.Asleep ?? 0);

    /// <summary>What Windows holds now (null = nothing); <c>Known</c> false = whatever the last run left.</summary>
    (bool Known, DateTimeOffset? At, bool Alarm) held;

    /// <summary>Sukrara is open: one that showed while it was not is over, and Windows gets its first one.</summary>
    public void Opened()
    {
        center.RemoveDelivered(Id);
        Introduce();
    }

    /// <summary>The PC goes to sleep: Sukrara isn't dead while it can't run. It stays away, whatever still comes in the second
    /// or two until then, until the PC has slept, <see cref="DidWake"/> says so, or it didn't sleep after all
    /// (<see cref="StaysAwake"/>).</summary>
    public void WillSleep()
    {
        sleeping = (clock.Asleep ?? 0, Awake);
        Remove();
    }

    public void DidWake() => sleeping = null;

    bool GoesToSleep
    {
        get
        {
            if (sleeping is { } since
                && (clock.Asleep - since.Asleep > 1 || Math.Abs(Awake - since.Awake) >= SleepsWithin)) sleeping = null;
            return sleeping != null;
        }
    }

    /// <summary>When a PC that said it goes to sleep and hasn't is taken to be awake: it is to be followed again then; null =
    /// it isn't going to.</summary>
    public DateTimeOffset? StaysAwake => GoesToSleep && sleeping is { } since
        ? clock.Now.AddingTimeInterval(Math.Max(0, SleepsWithin - Math.Abs(Awake - since.Awake))) : null;

    /// <summary>Quit: nothing waits, and nothing of it stays in the list.</summary>
    public void Closed()
    {
        Remove();
        center.RemoveDelivered(FirstId);
    }

    /// <summary>At every opening and not once per installation: Windows and Sukrara's own data can each forget without the
    /// other.</summary>
    void Introduce()
    {
        introduced = true;
        center.Add(new(FirstId, new(text.FirstTitle, "", InterruptionLevel.Passive)), error =>
        {
            if (error == null) return;
            log.Error($"without a first notification the notice for a stopped Sukrara may not come: {error}");
            // the next one to schedule tries again
            introduced = false;
        });
        if (introduced) later(FirstStays, Introduced);
    }

    void Introduced()
    {
        center.RemoveDelivered(FirstId);
        // refused meanwhile: the next reading tries again, not this
        if (!introduced) return;
        // what was scheduled meanwhile once more: shown, gone, scheduled is the order that was tried
        if (held is not (true, { } at, var alarm)) return;
        held = default;
        Keep(at, alarm);
    }

    /// <summary>Puts it in its place for what <paramref name="engine"/> knows now. <paramref name="before"/>: the source of
    /// the last run, while the app hasn't said yet what is set up; <paramref name="closed"/>: for how long (s) Sukrara was
    /// closed before this run.</summary>
    public void Follow(AlertEngine engine, SourceBefore? before = null, double closed = 0)
    {
        if (GoesToSleep) return;
        var now = clock.Now;
        var ring = NextNoData(engine, now, before, closed);
        Follow(ring, alarm: ring is { } at && engine.SettingsInForce(at)[AlertKind.NoData].Alarm);
    }

    /// <summary>The same where whoever runs the rules says when <i>No data</i> would ring (null = never), and whether like an
    /// <paramref name="alarm"/>.</summary>
    public void Follow(DateTimeOffset? noData, bool alarm)
    {
        if (GoesToSleep) return;
        if (noData is { } ring) Keep(ring.AddingTimeInterval(Margin), alarm);
        else Remove();
    }

    void Keep(DateTimeOffset at, bool alarm)
    {
        if (held == (true, at, alarm)) return;
        if (!introduced) Introduce();
        held = (true, at, alarm);
        // Windows replaces the one under the same id
        center.Add(
            Request(text, at, alarm),
            error =>
            {
                if (error == null) return;
                log.Error($"the notice for a stopped Sukrara isn't scheduled: {error}");
                // the one from before would come while Sukrara runs; the next reading tries again
                center.RemoveScheduled(Id);
                held = (true, null, false);
            });
    }

    /// <summary>The notice as Windows gets it, for <paramref name="at"/>. It stays on screen until it is answered, for no
    /// other alert comes any more; it sounds again and again only where the person has No data ring like an
    /// <paramref name="alarm"/>.</summary>
    internal static NotificationRequest Request(AlertText text, DateTimeOffset at, bool alarm) =>
        new(Id, new(text.LastWordTitle, text.LastWordBody, InterruptionLevel.Alarm)
        {
            Category = Category,
            Sound = alarm ? AlertSound.Alarm : AlertSound.AlarmOnce,
        }, At: at);

    /// <summary>Nothing waits any more: Quit, the PC goes to sleep, or Sukrara's own <i>No data</i> is about to
    /// ring.</summary>
    public void Remove()
    {
        if (held == (true, null, false)) return;
        held = (true, null, false);
        center.RemoveScheduled(Id);
    }

    /// <summary>When <i>No data</i> rings next if nothing at all comes from now on (null = it doesn't): the engine's own
    /// rules, on a copy of <paramref name="engine"/> that is woken each time it asks to be.</summary>
    internal static DateTimeOffset? NextNoData(
        AlertEngine engine, DateTimeOffset now, SourceBefore? before = null, double closed = 0)
    {
        var (ahead, _) = AlertEngine.Restore(engine.TakeSnapshot(), engine.Context, now);
        bool Rings(AlertInput input, DateTimeOffset t) =>
            ahead.Handle(input, t, rng: () => 0).Any(e => e is AlertEffect.Fire { Firing.Kind: AlertKind.NoData });

        // what the saved state leaves out: the last reading from before Sukrara opened (the same start changes nothing
        // else), and the source nobody has named yet in this run
        if (Rings(new AlertInput.Source(engine.Context.SourceStart, engine.Kept), now)) return now;
        if (before is { } was && Rings(new AlertInput.Source(ahead.SourceStart(was, now), was.Last, closed), now))
            return now;
        var t = now;
        for (var step = 0; step < MostSteps; step++)
        {
            if (ahead.NextCheck(t) is not { } next || next - now > horizon) return null;
            t = next;
            if (Rings(new AlertInput.Tick(), t)) return t;
        }
        log.Error("no end to the search for the next No data");
        return null;
    }
}
