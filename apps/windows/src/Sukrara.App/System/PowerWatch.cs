// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;

namespace Sukrara.App;

/// <summary>Tells when the PC goes to sleep and wakes (the Mac's <c>NSWorkspace.didWakeNotification</c>), also when
/// Windows wakes it by itself for a moment. Both come on the UI thread. Made there.</summary>
sealed unsafe partial class PowerWatch : IDisposable
{
    /// <summary>The PC goes to sleep: Windows waits for what this does, <see cref="Patience"/> at most.</summary>
    public event Action? WillSleep;
    public event Action? DidWake;

    /// <summary>Windows gives an app about two seconds before it sleeps anyway.</summary>
    static readonly TimeSpan Patience = TimeSpan.FromSeconds(1.5);

    const uint DEVICE_NOTIFY_CALLBACK = 2;
    /// <summary><c>PBT_APMSUSPEND</c> and <c>PBT_APMRESUMEAUTOMATIC</c>: every wake sends the second, also one nobody
    /// asked for.</summary>
    const uint Suspends = 4, Resumes = 0x12;

    [StructLayout(LayoutKind.Sequential)]
    struct Subscription
    {
        public delegate* unmanaged<nint, uint, nint, uint> Callback;
        public nint Context;
    }

    [LibraryImport("powrprof")]
    private static partial uint PowerRegisterSuspendResumeNotification(
        uint flags, in Subscription recipient, out nint registration);

    [LibraryImport("powrprof")]
    private static partial uint PowerUnregisterSuspendResumeNotification(nint registration);

    readonly SynchronizationContext ui =
        SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");
    readonly nint registration;
    GCHandle self;

    public PowerWatch()
    {
        self = GCHandle.Alloc(this);
        var error = PowerRegisterSuspendResumeNotification(
            DEVICE_NOTIFY_CALLBACK, new Subscription { Callback = &Changed, Context = GCHandle.ToIntPtr(self) },
            out registration);
        if (error == 0) return;
        self.Free();
        // without it the PC's sleep would pass for a phone that went silent
        throw new InvalidOperationException($"Windows doesn't tell when it sleeps ({error})");
    }

    /// <summary>On a thread of Windows'.</summary>
    [UnmanagedCallersOnly]
    static uint Changed(nint context, uint what, nint setting)
    {
        if (GCHandle.FromIntPtr(context).Target is not PowerWatch watch) return 0;
        if (what == Resumes) watch.ui.Post(_ => watch.DidWake?.Invoke(), null);
        if (what == Suspends)
        {
            // not disposed: the turn may come after the wait
            var done = new ManualResetEventSlim();
            watch.ui.Post(_ =>
            {
                try { watch.WillSleep?.Invoke(); }
                finally { done.Set(); }
            }, null);
            done.Wait(Patience);
        }
        return 0;
    }

    public void Dispose()
    {
        if (!self.IsAllocated) return;
        PowerUnregisterSuspendResumeNotification(registration);
        self.Free();
    }
}
