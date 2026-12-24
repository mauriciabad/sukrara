// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Windows.Media.Core;
using Windows.Media.Devices;
using Windows.Media.Playback;

namespace Sukrara.App;

/// <summary>The PC's speakers, through Windows' media player. It needs the launch's mode, so a test or a picture's render
/// can't make one: whoever listens for alerts there would take its sound for one (#364; the Mac's
/// <c>AlertBeep</c>).</summary>
sealed class SystemSoundOutput : SoundOutput, IDisposable
{
    readonly SynchronizationContext ui =
        SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");
    /// <summary>A player per sound: nothing an old one still says can be taken for the new one's.</summary>
    MediaPlayer? player;

    public event Action<bool>? OutputChanged;

    public SystemSoundOutput(LaunchMode mode)
    {
        if (!mode.MakesSound) throw new InvalidOperationException("only the app makes a sound");
        MediaDevice.DefaultAudioRenderDeviceChanged += DeviceChanged;
    }

    void DeviceChanged(object sender, DefaultAudioRenderDeviceChangedEventArgs e)
    {
        // the same change is told once per role
        if (e.Role != AudioDeviceRole.Default) return;
        var there = !string.IsNullOrEmpty(e.Id);
        ui.Post(_ => OutputChanged?.Invoke(there), null);
    }

    public void Play(SoundClip clip, Action started, Action<string?> ended)
    {
        Stop();
        if (string.IsNullOrEmpty(MediaDevice.GetDefaultAudioRenderId(AudioDeviceRole.Default)))
        {
            ended("no speakers or headphones");
            return;
        }
        var mine = new MediaPlayer { AudioCategory = MediaPlayerAudioCategory.Alerts, AutoPlay = false };
        // not a song: no media keys, nothing on the lock screen
        mine.CommandManager.IsEnabled = false;
        player = mine;
        // Windows tells from its own threads; only the player in use counts by the time it is heard
        void Tell(Action body) => ui.Post(_ => { if (player == mine) body(); }, null);
        mine.PlaybackSession.PlaybackStateChanged += (session, _) =>
        {
            if (session.PlaybackState == MediaPlaybackState.Playing) Tell(started);
        };
        mine.MediaEnded += (_, _) => Tell(() => ended(null));
        mine.MediaFailed += (_, e) =>
        {
            var why = $"{e.Error} 0x{e.ExtendedErrorCode?.HResult ?? 0:X8}";
            Tell(() => ended(why));
        };
        mine.Source = MediaSource.CreateFromStream(new MemoryStream(clip.Wav).AsRandomAccessStream(), "audio/wav");
        mine.Play();
    }

    public void Stop()
    {
        var old = player;
        player = null;
        old?.Dispose();
    }

    public void Dispose()
    {
        MediaDevice.DefaultAudioRenderDeviceChanged -= DeviceChanged;
        Stop();
    }
}
