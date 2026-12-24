// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Whose turn it is to sound, and that a sound nobody hears is always told. The waits are the test's: they end
/// when it says so.</summary>
public sealed class AlertPlayerTests
{
    /// <summary>Speakers that answer when the test says so.</summary>
    sealed class Speakers : SoundOutput
    {
        public List<double> Played { get; } = [];
        public int Stops { get; private set; }
        public Action? Started { get; private set; }
        public Action<string?>? Ended { get; private set; }
        public Exception? Throws { get; set; }
        public event Action? OutputChanged;

        public void Play(SoundClip clip, Action started, Action<string?> ended)
        {
            if (Throws is { } e) throw e;
            Played.Add(clip.Seconds);
            (Started, Ended) = (started, ended);
        }

        public void Stop()
        {
            Stops++;
            (Started, Ended) = (null, null);
        }

        public void ChangeOutput() => OutputChanged?.Invoke();
    }

    readonly Speakers speakers = new();
    readonly List<(double Seconds, TaskCompletionSource Done)> waits = [];
    readonly List<string> failures = [];
    AlertPlayer player = null!;

    /// <summary>Each sound is told apart by its length.</summary>
    static readonly Dictionary<string, SoundClip> clips = new()
    {
        ["low"] = new([], 1),
        ["fast"] = new([], 2),
        ["very_low"] = new([], 3),
        ["no_data"] = new([], 4),
    };

    Task Run(Func<Task> test) => MainThread.Run(() =>
    {
        player = new AlertPlayer(speakers, clips.GetValueOrDefault, async (seconds, stop) =>
        {
            var done = new TaskCompletionSource();
            waits.Add((seconds, done));
            await done.Task.WaitAsync(stop);
        });
        return test();
    });

    void Play(string sound, bool untilAnswered = false) =>
        player.Play(sound, sound, untilAnswered, why => failures.Add($"{sound}: {why}"));

    /// <summary>The last wait begun is over.</summary>
    async Task Elapses(double seconds)
    {
        await MainThread.Until(() => waits.Count > 0 && waits[^1].Seconds == seconds);
        Assert.Equal(seconds, waits[^1].Seconds);
        waits[^1].Done.SetResult();
        await Settled();
    }

    static async Task Settled()
    {
        for (var i = 0; i < 5; i++) await Task.Yield();
    }

    async Task PlaysToItsEnd()
    {
        speakers.Started!();
        speakers.Ended!(null);
        await Settled();
    }

    [Fact]
    public Task TwoAlertsAtOnceBothSoundOneAfterTheOther() => Run(async () =>
    {
        Play("low");
        Play("fast");
        Assert.Equal([1d], speakers.Played);
        await PlaysToItsEnd();
        await Elapses(AlertPlayer.Pause);
        Assert.Equal([1d, 2], speakers.Played);
        await PlaysToItsEnd();
        Assert.Empty(failures);
    });

    [Fact]
    public Task AnAlarmGoesOnUntilItIsAnswered() => Run(async () =>
    {
        Play("very_low", untilAnswered: true);
        for (var i = 1; i <= 5; i++)
        {
            Assert.Equal(i, speakers.Played.Count);
            await PlaysToItsEnd();
            await Elapses(AlertPlayer.Pause);
        }
        player.Stop("very_low");
        Assert.Null(speakers.Ended); // silence at once
        await Settled();
        Assert.Equal(6, speakers.Played.Count);
    });

    /// <summary>Answered in the silence between two rounds: no other round.</summary>
    [Fact]
    public Task AnAnswerInThePauseEndsItToo() => Run(async () =>
    {
        Play("very_low", untilAnswered: true);
        await PlaysToItsEnd();
        player.Stop("very_low");
        await Elapses(AlertPlayer.Pause);
        Assert.Single(speakers.Played);
    });

    /// <summary>The alarm goes before what waits, and lets another alert sound once between its rounds.</summary>
    [Fact]
    public Task AnAlarmGoesFirstAndOthersBetweenItsRounds() => Run(async () =>
    {
        Play("low");
        Play("fast");
        Play("very_low", untilAnswered: true);
        for (var i = 0; i < 4; i++)
        {
            await PlaysToItsEnd();
            await Elapses(AlertPlayer.Pause);
        }
        Assert.Equal([1d, 3, 2, 3, 3], speakers.Played);
    });

    /// <summary>A new ring of the same notification takes its old sound's place: never two for one alert.</summary>
    [Fact]
    public Task ANewRingOfTheSameAlertReplacesItsSound() => Run(async () =>
    {
        player.Play("level", "low", untilAnswered: false, _ => { });
        player.Play("level", "very_low", untilAnswered: true, _ => { });
        Assert.Equal([1d, 3], speakers.Played);
        await PlaysToItsEnd();
        await Elapses(AlertPlayer.Pause);
        Assert.Equal([1d, 3, 3], speakers.Played);
        player.Stop("level");
        await Settled();
        Assert.Equal(3, speakers.Played.Count);
    });

    [Fact]
    public Task StoppingOneLetsTheNextSoundAtOnce() => Run(async () =>
    {
        Play("very_low", untilAnswered: true);
        Play("low");
        player.Stop("very_low");
        Assert.Equal([3d, 1], speakers.Played);
        await Settled();
    });

    // MARK: failures

    /// <summary>Tried twice, then told: Windows rings. The next alert is tried again.</summary>
    [Fact]
    public Task AFailureIsTriedAgainThenTold() => Run(async () =>
    {
        Play("very_low", untilAnswered: true);
        speakers.Ended!("broken");
        Assert.Empty(failures);
        Assert.Equal(2, speakers.Played.Count);
        speakers.Ended!("broken");
        Assert.Equal(["very_low: broken"], failures);
        await Settled();
        Assert.Equal(2, speakers.Played.Count); // it is Windows' now
        Play("low");
        Assert.Equal(3, speakers.Played.Count);
    });

    /// <summary>Windows says nothing at all: silence isn't taken for a sound.</summary>
    [Fact]
    public Task ASoundThatNeverStartsHasFailed() => Run(async () =>
    {
        Play("low");
        await Elapses(AlertPlayer.StartsWithin);
        Assert.Empty(failures);
        await Elapses(AlertPlayer.StartsWithin);
        Assert.Equal(["low: it doesn't start"], failures);
    });

    [Fact]
    public Task ASoundThatNeverEndsHasFailed() => Run(async () =>
    {
        Play("low");
        for (var i = 0; i < 2; i++)
        {
            speakers.Started!();
            await Elapses(1 + AlertPlayer.EndsWithin);
        }
        Assert.Equal(["low: it doesn't end"], failures);
    });

    [Fact]
    public Task AnErrorOfWindowsIsAFailure() => Run(() =>
    {
        speakers.Throws = new InvalidOperationException("no audio service");
        Play("low");
        Assert.StartsWith("low: InvalidOperationException", Assert.Single(failures));
        return Task.CompletedTask;
    });

    [Fact]
    public Task ASoundTheAppDoesntHaveIsTold() => Run(() =>
    {
        Play("harp");
        Assert.Equal(["harp: no such sound"], failures);
        Assert.Empty(speakers.Played);
        return Task.CompletedTask;
    });

    /// <summary>One that failed leaves the turn to the next.</summary>
    [Fact]
    public Task AFailureDoesntHoldTheOthersBack() => Run(async () =>
    {
        Play("low");
        Play("fast");
        speakers.Ended!("broken");
        speakers.Ended!("broken");
        await Settled();
        Assert.Equal([1d, 1, 2], speakers.Played);
    });

    /// <summary>Whoever is told may ring something else at once.</summary>
    [Fact]
    public Task WhatAFailureLeadsToMaySound() => Run(() =>
    {
        player.Play("low", "low", untilAnswered: false, _ => Play("fast"));
        speakers.Ended!("broken");
        speakers.Ended!("broken");
        Assert.Equal([1d, 1, 2], speakers.Played);
        return Task.CompletedTask;
    });

    /// <summary>The headphones come out in the middle: the sound starts again on the speakers, with both its
    /// tries.</summary>
    [Fact]
    public Task AnotherOutputStartsTheSoundAgain() => Run(async () =>
    {
        Play("very_low", untilAnswered: true);
        speakers.Started!();
        speakers.Ended!("gone");
        speakers.ChangeOutput();
        Assert.Equal(3, speakers.Played.Count);
        speakers.Ended!("gone");
        Assert.Empty(failures);
        await PlaysToItsEnd();
        // nothing plays: nothing starts
        player.Stop("very_low");
        var played = speakers.Played.Count;
        speakers.ChangeOutput();
        Assert.Equal(played, speakers.Played.Count);
    });
}
