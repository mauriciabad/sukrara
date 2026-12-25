// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Buffers.Binary;
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App.Tests;

/// <summary>The alert sounds inside the app: which one rings, and that every one of them can.</summary>
public sealed class SoundsTests
{
    [Fact]
    public void PickHonoursPackOverridesAndShuffle()
    {
        var s = new AlertSettings
        {
            Sounds = new() { Kinds = new[] { ("low", "none"), ("high", "system") }.ToValueMap(p => p.Item1, p => p.Item2) },
        };
        Assert.Equal(AlertSound.None, SoundLibrary.Pick(AlertKind.Low, s));
        Assert.Equal(AlertSound.System, SoundLibrary.Pick(AlertKind.High, s));
        // a pack of a version to come
        Assert.Equal(
            AlertSound.System, SoundLibrary.Pick(AlertKind.Low, new() { Sounds = new() { Pack = "harp" } }));
        var first = s with { Sounds = s.Sounds with { Shuffle = false } };
        Assert.Equal(new AlertSound.Pack("quest_very_low_1"), SoundLibrary.Pick(AlertKind.VeryLow, first));
        for (var i = 0; i < 20; i++)
            Assert.NotEqual(
                new AlertSound.Pack("quest_very_low_2"), SoundLibrary.Pick(AlertKind.VeryLow, s, last: 2));
    }

    /// <summary>Whatever the settings can ring is in the app: each pack × kind × variant.</summary>
    [Fact]
    public void EveryPackHasEveryKindThreeTimes() =>
        Assert.Equal(AlertSoundSettings.Packs.Count * AlertKind.AllCases.Count * 3, SoundLibrary.All.Distinct().Count());

    public static TheoryData<string> All => [.. SoundLibrary.All];

    /// <summary>Every sound decodes, and rightly: each packet repeats the decoder's state, and not one disagrees with where
    /// the packet before ended. It is loud, starts and ends at rest (no click), and lasts as a sound of ours does.</summary>
    [Theory, MemberData(nameof(All))]
    public void EverySoundDecodesExactly(string name)
    {
        using var file = typeof(SoundLibrary).Assembly.GetManifestResourceStream($"Sounds/{name}.caf");
        Assert.NotNull(file);
        using var bytes = new MemoryStream();
        file.CopyTo(bytes);
        var sound = ImaSound.Decode(bytes.ToArray());
        Assert.Equal(0, sound.Disagreements);
        Assert.Equal(44_100, sound.Rate);
        Assert.InRange(sound.Seconds, 0.4, 6);
        Assert.InRange(sound.Samples.Max(s => Math.Abs((int)s)), 8_000, 32_768);
        Assert.InRange(sound.Samples.TakeLast(20).Max(s => Math.Abs((int)s)), 0, 2_000);
    }

    [Fact]
    public void TheClipIsAWavFileOfTheSameSamples()
    {
        var clip = SoundLibrary.Load("quest_low_1");
        Assert.NotNull(clip);
        var wav = clip.Wav.AsSpan();
        Assert.True(wav.StartsWith("RIFF"u8) && wav[8..].StartsWith("WAVEfmt "u8) && wav[36..].StartsWith("data"u8));
        Assert.Equal(wav.Length - 8, BinaryPrimitives.ReadInt32LittleEndian(wav[4..]));
        var bytes = BinaryPrimitives.ReadInt32LittleEndian(wav[40..]);
        Assert.Equal(wav.Length - 44, bytes);
        Assert.Equal(clip.Seconds, bytes / 2 / 44_100.0, 6);
        Assert.Same(clip, SoundLibrary.Load("quest_low_1")); // read once
    }

    /// <summary>One that isn't there, or is damaged, is told: the caller lets Windows ring.</summary>
    [Fact]
    public void AMissingOrDamagedSoundIsNoSound()
    {
        Assert.Null(SoundLibrary.Load("quest_nothing_1"));
        using var file = typeof(SoundLibrary).Assembly.GetManifestResourceStream("Sounds/quest_low_1.caf")!;
        using var all = new MemoryStream();
        file.CopyTo(all);
        var good = all.ToArray();
        foreach (var bad in new[] { [], "RIFF0000"u8.ToArray(), good[..60], good[..(good.Length / 2)] })
            Assert.Throws<InvalidDataException>(() => ImaSound.Decode(bad));
        var stereo = good.ToArray();
        // `desc`: its count of channels
        stereo[8 + 12 + 27] = 2;
        Assert.Throws<InvalidDataException>(() => ImaSound.Decode(stereo));
        // one packet's state changed: the decoder says so
        var wrong = good.ToArray();
        var data = wrong.AsSpan().IndexOf("data"u8) + 12 + 4;
        wrong[data + 34 * 40 + 1] ^= 0x15;
        Assert.InRange(ImaSound.Decode(wrong).Disagreements, 1, 2);
    }

    /// <summary>#364: a test or a render never makes a sound on the PC it runs on, where someone listens for real alerts:
    /// the PC's speakers can't even be had there. (The Mac also turns off macOS's own beep in those runs, which a window
    /// makes by itself; Windows' windows don't.)</summary>
    [Fact]
    public void OnlyTheAppMakesSounds()
    {
        SynchronizationContext.SetSynchronizationContext(new SynchronizationContext());
        LaunchMode[] silent =
        [
            new LaunchMode.Test(), new LaunchMode.Fixture(), new LaunchMode.Snapshot(new("windows", "C:\\Temp")),
        ];
        Assert.All(silent, m => Assert.Throws<InvalidOperationException>(() => new SystemSoundOutput(m)));
        Assert.True(new LaunchMode.Normal().MakesSound);
    }
}
