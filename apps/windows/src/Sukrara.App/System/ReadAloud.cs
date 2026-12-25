// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary><i>Read glucose aloud</i> (#159; ReadAloud.swift): what Narrator says for the glucose on the taskbar
/// (<c>MenubarTitle.AccessibilityLabel</c>: THE glucose sentence, then the mute) said on demand, without looking: from
/// the right-click menu and the system-wide keyboard shortcut (<see cref="GlobalShortcut"/>), in Windows' voice for
/// Sukrara's language. Asked again while it speaks, it stops.
/// <para>The Mac lets VoiceOver say it when it is on. Here Windows' voice always does: a screen reader may keep quiet
/// about an app that isn't in front, which is where the shortcut is used, and silence would pass for nothing to
/// say.</para></summary>
sealed class ReadAloud(Voice voice)
{
    public void Toggle(string text)
    {
        if (voice.Speaking) voice.Stop();
        // the language the app's words are in, so the voice reads them right
        else voice.Speak(text, AppLanguage.Current);
    }
}

/// <summary>A voice that reads a text (<see cref="WindowsVoice"/>; tests fake it).</summary>
interface Voice
{
    /// <summary>It speaks, or is about to.</summary>
    bool Speaking { get; }
    void Speak(string text, AppLanguage language);
    void Stop();
}
