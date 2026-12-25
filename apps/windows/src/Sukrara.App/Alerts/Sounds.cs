// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections.Concurrent;
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What an alert rings.</summary>
abstract record AlertSound
{
    AlertSound() { }

    public sealed record NoSound : AlertSound;
    /// <summary>The person chose no sound for it.</summary>
    public static readonly AlertSound None = new NoSound();

    public sealed record SystemSound : AlertSound;
    /// <summary>Windows' notification sound (an alert like an alarm: its alarm).</summary>
    public static readonly AlertSound System = new SystemSound();

    public sealed record AlarmSound(bool Again) : AlertSound;
    /// <summary>Windows' own alarm sound, whatever the person chose: what rings when Sukrara can't play its own. Again and
    /// again while its notification waits for an answer.</summary>
    public static readonly AlertSound Alarm = new AlarmSound(Again: true);
    /// <summary>The same, once.</summary>
    public static readonly AlertSound AlarmOnce = new AlarmSound(Again: false);

    /// <summary>A sound of Sukrara's, <c>&lt;pack>_&lt;kind>_&lt;variant></c> (the
    /// <c>contracts/alerts/sounds/mac/*.caf</c> inside the app, without extension).</summary>
    public sealed record Pack(string Name) : AlertSound;
}

/// <summary>A sound ready to play: a WAV file's bytes, and how long it lasts.</summary>
sealed record SoundClip(byte[] Wav, double Seconds);

/// <summary>The alert sound packs. Sukrara plays them itself, so an answer stops them at once: nothing is copied to
/// Windows (the Mac's Notification Center needs copies, hence <c>install</c> and <c>sync</c> there).</summary>
static class SoundLibrary
{
    public const int Variants = 3;
    static readonly Log log = new("sounds");
    static readonly ConcurrentDictionary<string, SoundClip> clips = new(StringComparer.Ordinal);

    /// <summary>The sound for <paramref name="kind"/>: with shuffle a random variant other than
    /// <paramref name="last"/>, else variant 1.</summary>
    public static AlertSound Pick(AlertKind kind, AlertSettings s, int? last = null, Random? random = null)
    {
        var pack = s.SoundPack(kind);
        if (pack == "none") return AlertSound.None;
        // "system", and a pack this version doesn't have
        if (!AlertSoundSettings.Packs.Contains(pack)) return AlertSound.System;
        var choices = Enumerable.Range(1, Variants).Where(n => n != last).ToArray();
        var variant = s.Sounds.Shuffle ? choices[(random ?? Random.Shared).Next(choices.Length)] : 1;
        return new AlertSound.Pack($"{pack}_{kind.RawValue}_{variant}");
    }

    /// <summary>Every sound inside the app, by name.</summary>
    public static IEnumerable<string> All =>
        from pack in AlertSoundSettings.Packs
        from kind in AlertKind.AllCases
        from variant in Enumerable.Range(1, Variants)
        select $"{pack}_{kind.RawValue}_{variant}";

    /// <summary>The sound <paramref name="name"/>; null when the app doesn't have it or it is damaged (the caller rings
    /// Windows' alarm).</summary>
    public static SoundClip? Load(string name)
    {
        if (clips.TryGetValue(name, out var known)) return known;
        try
        {
            using var file = typeof(SoundLibrary).Assembly.GetManifestResourceStream($"Sounds/{name}.caf")
                ?? throw new InvalidDataException("not in the app");
            using var bytes = new MemoryStream();
            file.CopyTo(bytes);
            return clips[name] = ImaSound.Decode(bytes.ToArray()).Clip;
        }
        catch (InvalidDataException e)
        {
            log.Error($"sound {name} can't be read", e);
            return null;
        }
    }
}
