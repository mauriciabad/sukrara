// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using System.Runtime.InteropServices.Marshalling;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Whether what Sukrara plays can be heard on this PC.</summary>
enum PcSoundState
{
    /// <summary>Also when Windows doesn't say: never a guess.</summary>
    On,
    /// <summary>The PC is muted, or its volume at zero.</summary>
    Off,
    /// <summary>The same for Sukrara alone, in Windows' volume mixer.</summary>
    SukraraOff,
    /// <summary>No speakers, no headphones.</summary>
    NoOutput,
}

/// <summary>The PC's own sound, on the output it plays alerts through (the Mac's <c>MacSound</c>).</summary>
static partial class PcSound
{
    static readonly Guid Enumerator = new("BCDE0395-E52F-467C-8E3D-C4579291692E");
    const uint InProcess = 1;
    const int Speakers = 0, Everyday = 0;
    /// <summary><c>E_NOTFOUND</c>: no output of that kind.</summary>
    const int NotFound = unchecked((int)0x80070490);

    [LibraryImport("ole32")]
    private static partial int CoCreateInstance(
        in Guid type, nint outer, uint context, in Guid wanted, out IMMDeviceEnumerator made);

    [GeneratedComInterface, Guid("A95664D2-9614-4F35-A746-DE8DB63617E6")]
    internal partial interface IMMDeviceEnumerator
    {
        void EnumAudioEndpoints(int flow, uint states, out nint devices);
        [PreserveSig] int GetDefaultAudioEndpoint(int flow, int role, out IMMDevice? device);
    }

    [GeneratedComInterface, Guid("D666063F-1587-4E43-81F1-B948E807363F")]
    internal partial interface IMMDevice
    {
        void Activate(in Guid wanted, uint context, nint parameters, out nint made);
    }

    [GeneratedComInterface, Guid("5CDF2C82-841E-4546-9722-0CF74078229A")]
    internal partial interface IAudioEndpointVolume
    {
        // in the interface's own order: only the two Get… at the end are used
        void RegisterControlChangeNotify(nint notify);
        void UnregisterControlChangeNotify(nint notify);
        void GetChannelCount(out uint count);
        void SetMasterVolumeLevel(float db, in Guid context);
        void SetMasterVolumeLevelScalar(float level, in Guid context);
        void GetMasterVolumeLevel(out float db);
        void GetMasterVolumeLevelScalar(out float level);
        void SetChannelVolumeLevel(uint channel, float db, in Guid context);
        void SetChannelVolumeLevelScalar(uint channel, float level, in Guid context);
        void GetChannelVolumeLevel(uint channel, out float db);
        void GetChannelVolumeLevelScalar(uint channel, out float level);
        void SetMute(int mute, in Guid context);
        void GetMute(out int mute);
    }

    [GeneratedComInterface, Guid("BFA971F1-4D5E-40BB-935E-967039BFBEE4")]
    internal partial interface IAudioSessionManager
    {
        void GetAudioSessionControl(nint session, uint flags, out nint control);
        void GetSimpleAudioVolume(nint session, uint flags, out ISimpleAudioVolume volume);
    }

    [GeneratedComInterface, Guid("87CE5498-68D6-44E5-9215-6DA47EF883D8")]
    internal partial interface ISimpleAudioVolume
    {
        void SetMasterVolume(float level, in Guid context);
        void GetMasterVolume(out float level);
        void SetMute(int mute, in Guid context);
        void GetMute(out int mute);
    }

    static readonly Log log = new("sounds");

    public static PcSoundState State
    {
        get
        {
            try
            {
                Marshal.ThrowExceptionForHR(CoCreateInstance(
                    Enumerator, 0, InProcess, typeof(IMMDeviceEnumerator).GUID, out var devices));
                var found = devices.GetDefaultAudioEndpoint(Speakers, Everyday, out var output);
                if (found == NotFound) return PcSoundState.NoOutput;
                Marshal.ThrowExceptionForHR(found);
                var volume = Made<IAudioEndpointVolume>(output!);
                volume.GetMute(out var muted);
                volume.GetMasterVolumeLevelScalar(out var level);
                // Sukrara's own row in the mixer
                Made<IAudioSessionManager>(output!).GetSimpleAudioVolume(0, 0, out var mixer);
                mixer.GetMute(out var mixerMuted);
                mixer.GetMasterVolume(out var mixerLevel);
                return Of(muted != 0, level, mixerMuted != 0, mixerLevel);
            }
            // any kind of error: it is asked as an alert rings, which must never fail for it
            catch (Exception e)
            {
                log.Error("Windows doesn't say whether its sound is on", e);
                return PcSoundState.On;
            }
        }
    }

    /// <summary><paramref name="muted"/>, <paramref name="level"/>: the PC's; the other two Sukrara's in the
    /// mixer.</summary>
    internal static PcSoundState Of(bool muted, double level, bool mixerMuted, double mixerLevel) =>
        muted || level <= 0 ? PcSoundState.Off
        : mixerMuted || mixerLevel <= 0 ? PcSoundState.SukraraOff : PcSoundState.On;

    static T Made<T>(IMMDevice device) where T : class
    {
        device.Activate(typeof(T).GUID, InProcess, 0, out var made);
        try { return (T)new StrategyBasedComWrappers().GetOrCreateObjectForComInstance(made, CreateObjectFlags.None); }
        finally { Marshal.Release(made); }
    }
}
