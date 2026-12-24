// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Whose sound comes first when several wait: the more serious one.</summary>
enum AlertTurn
{
    /// <summary>Before anything.</summary>
    VeryLow,
    Low,
    /// <summary>Also <i>Sensor ended</i> and <i>Sukrara stopped monitoring</i>, which take its place.</summary>
    NoData,
    Other,
}

/// <summary>A sound that couldn't be played, and why. <paramref name="Told"/>: it had been said to be heard, for its turn was
/// certain, and never sounded.</summary>
readonly record struct Unplayed(string Why, bool Told);

/// <summary>Plays the alerts' own sounds (Windows only: on the Mac the notification plays them). One sound at a time, and
/// one per notification: a new one of the same notification replaces its old one.</summary>
interface AlertPlaying
{
    /// <summary>Plays <paramref name="sound"/> (<see cref="AlertSound.Pack"/>'s name) for the notification
    /// <paramref name="id"/>: once, or again and again <paramref name="untilAnswered"/> (until <see cref="Stop"/>).
    /// <paramref name="failed"/>: it can't be heard, and why; the caller rings another way. It may come at once or later
    /// (the speakers went away), at most once, and never after <see cref="Stop"/>. <paramref name="heard"/>: it sounds, or
    /// its turn is certain, behind one that does; once. Should its turn not come after all, <paramref name="failed"/> says
    /// so.</summary>
    void Play(
        string id, string sound, bool untilAnswered, AlertTurn turn, Action<Unplayed> failed, Action heard);

    /// <summary>The notification was answered, or is gone: its sound ends at once.</summary>
    void Stop(string id);

    /// <summary>There are speakers, others than before: what couldn't be heard can be played now.</summary>
    event Action? OutputFound;
}

/// <summary>What can play one sound on the PC's default output. Everything is called and answers on the UI
/// thread.</summary>
interface SoundOutput
{
    /// <summary>Plays <paramref name="clip"/> once. <paramref name="started"/>: it sounds now.
    /// <paramref name="ended"/>: null = it played to its end, else why it can't. A second call ends the first
    /// one.</summary>
    void Play(SoundClip clip, Action started, Action<string?> ended);

    /// <summary>Silence at once: neither <c>started</c> nor <c>ended</c> comes after it.</summary>
    void Stop();

    /// <summary>The default output is another one now (headphones plugged in or out); false = there is none
    /// left.</summary>
    event Action<bool>? OutputChanged;
}

/// <summary>Whose turn it is to sound.
/// <list type="bullet">
/// <item>Two alerts at once both sound, one after the other: a very low before anything, then one like an alarm before one
/// that sounds once, then by <see cref="AlertTurn"/>. An alarm sounds again after every other until it is
/// answered.</item>
/// <item>One that waits behind a sound that is heard will be heard: that is said at once, and taken back if it
/// isn't.</item>
/// <item>Nothing is trusted to play: a sound that doesn't start, or doesn't end, in its time has failed. It is tried once
/// more, then the caller hears of it and lets Windows ring.</item>
/// <item>Another output (the headphones came out): the sound that was playing starts again there, and the caller hears of
/// it: an alarm that had failed can ring now.</item>
/// </list></summary>
sealed class AlertPlayer : AlertPlaying
{
    /// <summary>How long (s) a sound may take to start: the first one wakes Windows' audio, on a busy PC.</summary>
    internal const double StartsWithin = 4;
    /// <summary>How much longer than itself (s) it may take to end.</summary>
    internal const double EndsWithin = 4;
    /// <summary>The silence (s) between two sounds, and between a sound and itself.</summary>
    internal const double Pause = 1;
    const int Tries = 2;

    static readonly Log log = new("sounds");

    sealed class Ring(
        string id, string name, SoundClip clip, bool untilAnswered, AlertTurn turn, Action<Unplayed> failed, Action heard)
    {
        public string Id => id;
        public string Name => name;
        public SoundClip Clip => clip;
        public bool UntilAnswered => untilAnswered;
        public int Tried { get; set; }
        /// <summary>It has sounded.</summary>
        public bool Sounded { get; set; }
        bool told;

        /// <summary>It is heard, or will be.</summary>
        public void Tell()
        {
            if (told) return;
            told = true;
            heard();
        }

        public void Fail(string why) => failed(new(why, Told: told && !Sounded));

        /// <summary>The smaller one sounds first.</summary>
        (bool, bool, AlertTurn) Order => (turn != AlertTurn.VeryLow, !untilAnswered, turn);

        /// <summary>Whether its turn is before <paramref name="other"/>'s, which waits already: also before one more round of
        /// an alarm.</summary>
        public bool GoesBefore(Ring other) => other.Sounded || Order.CompareTo(other.Order) < 0;
    }

    readonly SoundOutput output;
    readonly Func<string, SoundClip?> load;
    readonly Func<double, CancellationToken, Task> sleep;
    /// <summary>Waiting for their turn, the next one first.</summary>
    readonly List<Ring> waiting = [];
    Ring? playing;
    /// <summary><see cref="playing"/> has started to sound.</summary>
    bool sounds;
    /// <summary>What is waited for: the sound's start, its end, or the pause's.</summary>
    MainTask? wait;

    public AlertPlayer(
        SoundOutput output, Func<string, SoundClip?>? load = null, Func<double, CancellationToken, Task>? sleep = null)
    {
        this.output = output;
        this.load = load ?? SoundLibrary.Load;
        this.sleep = sleep ?? Sleep.For;
        output.OutputChanged += there =>
        {
            if (playing is { } ring)
            {
                log.Info("another output: the sound starts again");
                ring.Tried = 0;
                Start(ring);
            }
            if (there) OutputFound?.Invoke();
        };
    }

    public event Action? OutputFound;

    public void Play(
        string id, string sound, bool untilAnswered, AlertTurn turn, Action<Unplayed> failed, Action heard)
    {
        Stop(id);
        if (load(sound) is not { } clip)
        {
            failed(new("no such sound", Told: false));
            return;
        }
        var ring = new Ring(id, sound, clip, untilAnswered, turn, failed, heard);
        var behind = waiting.FindIndex(ring.GoesBefore);
        waiting.Insert(behind < 0 ? waiting.Count : behind, ring);
        // the silence after a sound is no reason to wait
        if (playing == null) Next();
        else if (sounds) ring.Tell();
    }

    public void Stop(string id)
    {
        waiting.RemoveAll(r => r.Id == id);
        if (playing?.Id != id) return;
        output.Stop();
        playing = null;
        Next();
    }

    void Next()
    {
        wait?.Cancel();
        wait = null;
        if (waiting.Count == 0) return;
        var ring = waiting[0];
        waiting.RemoveAt(0);
        ring.Tried = 0;
        playing = ring;
        Start(ring);
    }

    void Start(Ring ring)
    {
        ring.Tried++;
        sounds = false;
        Within(StartsWithin, ring, "it doesn't start");
        try
        {
            output.Play(
                ring.Clip,
                started: () =>
                {
                    (sounds, ring.Sounded) = (true, true);
                    Within(ring.Clip.Seconds + EndsWithin, ring, "it doesn't end");
                    ring.Tell();
                    // the others have their turn after it
                    foreach (var next in waiting.ToList()) next.Tell();
                },
                ended: why =>
                {
                    if (why == null) Played(ring);
                    else Failed(ring, why);
                });
        }
        // whatever is wrong with this PC's audio, the alert has to ring another way
        catch (Exception e)
        {
            log.Error("a sound can't be played", e);
            Failed(ring, $"{e.GetType().Name} 0x{e.HResult:X8}");
        }
    }

    /// <summary>The sound has failed unless something else is waited for by then.</summary>
    void Within(double seconds, Ring ring, string why) => After(seconds, () => Failed(ring, why));

    void After(double seconds, Action then)
    {
        wait?.Cancel();
        wait = MainActor.Start(async stop =>
        {
            await sleep(seconds, stop);
            stop.ThrowIfCancellationRequested();
            then();
        });
    }

    void Played(Ring ring)
    {
        if (playing != ring) return;
        playing = null;
        if (ring.UntilAnswered) waiting.Add(ring);
        if (waiting.Count == 0) wait?.Cancel();
        else After(Pause, Next);
    }

    void Failed(Ring ring, string why)
    {
        if (playing != ring) return;
        output.Stop();
        log.Error($"sound {ring.Name} failed: {why}");
        if (ring.Tried < Tries)
        {
            Start(ring);
            return;
        }
        playing = null;
        ring.Fail(why);
        // what that led to may have started another
        if (playing == null) Next();
    }
}
