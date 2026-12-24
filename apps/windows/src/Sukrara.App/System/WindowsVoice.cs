// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Sukrara.Core;
using Windows.Media.Core;
using Windows.Media.Playback;
using Windows.Media.SpeechSynthesis;

namespace Sukrara.App;

/// <summary>Windows' own voices (Settings › Time &amp; language › Speech). Used on the UI thread.</summary>
sealed class WindowsVoice : Voice, IDisposable
{
    static readonly Log log = new("voice");

    MediaPlayer? player;
    /// <summary>What is being made or played: a later one, or <see cref="Stop"/>, takes its place.</summary>
    object? speech;

    public bool Speaking => speech != null;

    public void Speak(string text, AppLanguage language)
    {
        Stop();
        var mine = speech = new object();
        MainActor.Start(async () =>
        {
            try
            {
                using var synthesizer = new SpeechSynthesizer();
                if (VoiceFor(language) is { } voice) synthesizer.Voice = voice;
                var sound = await synthesizer.SynthesizeTextToStreamAsync(text);
                if (speech == mine) Play(sound, mine);
            }
            // a PC without voices, or without a sound output: nothing can be read, and that must not end the app
            catch (Exception e) when (e is COMException or FileNotFoundException or UnauthorizedAccessException)
            {
                log.Error("glucose not read aloud", e);
                if (speech == mine) Stop();
            }
        });
    }

    void Play(SpeechSynthesisStream sound, object mine)
    {
        var ui = SynchronizationContext.Current!;
        void Over() => ui.Post(_ => { if (speech == mine) Stop(); }, null);
        player = new MediaPlayer { AudioCategory = MediaPlayerAudioCategory.Speech };
        // the keyboard's play key and Windows' media controls are for music
        player.CommandManager.IsEnabled = false;
        player.MediaEnded += (_, _) => Over();
        player.MediaFailed += (_, e) =>
        {
            log.Error($"glucose not read aloud: {e.Error}");
            Over();
        };
        player.Source = MediaSource.CreateFromStream(sound, sound.ContentType);
        player.Play();
    }

    /// <summary>Windows' chosen voice when it speaks <paramref name="language"/>, else the first that does; null = none
    /// does, and Windows' own choice reads it.</summary>
    static VoiceInformation? VoiceFor(AppLanguage language)
    {
        bool Speaks(VoiceInformation v) => v.Language.StartsWith(language.RawValue, StringComparison.OrdinalIgnoreCase);
        var chosen = SpeechSynthesizer.DefaultVoice;
        return chosen != null && Speaks(chosen) ? chosen : SpeechSynthesizer.AllVoices.FirstOrDefault(Speaks);
    }

    public void Stop()
    {
        speech = null;
        player?.Dispose();
        player = null;
    }

    public void Dispose() => Stop();
}
