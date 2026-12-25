// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Sukrara.Alerts;

namespace Sukrara.App;

/// <summary>▶ in Settings › Alerts (AlertsRangesPane.swift's <c>PreviewButton</c>): a pack's sound for an alert, once.
/// </summary>
sealed partial class SoundPreview(SoundOutput output)
{
    static readonly Core.Log log = new("sounds");

    public void Play(string pack, AlertKind kind)
    {
        var sound = SoundLibrary.Pick(
            kind, new AlertSettings { Sounds = new AlertSoundSettings { Pack = pack, Shuffle = false } });
        if (sound is AlertSound.Pack { Name: var name } && SoundLibrary.Load(name) is { } clip)
            output.Play(clip, started: () => { }, ended: why =>
            {
                if (why != null) log.Error($"the sound chosen wasn't heard: {why}");
            });
        // Windows' own, and what an alert falls back to when the app's file is damaged
        else if (sound is not AlertSound.NoSound) MessageBeep(0);
    }

    [LibraryImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool MessageBeep(uint type);
}
