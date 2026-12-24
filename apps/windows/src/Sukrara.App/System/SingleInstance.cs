// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Security.Cryptography;
using System.Text;

namespace Sukrara.App;

/// <summary>One Sukrara at a time per person and data folder: two would ring twice for the same low. A second launch
/// asks the running one to open its panel and leaves. A dev run has its own folder, so it runs beside the installed
/// app.</summary>
sealed class SingleInstance : IDisposable
{
    readonly Mutex mutex;
    readonly EventWaitHandle asked;
    RegisteredWaitHandle? waiting;

    SingleInstance(Mutex mutex, EventWaitHandle asked) => (this.mutex, this.asked) = (mutex, asked);

    /// <summary>The claim, or null when another Sukrara has it (and was asked to open its panel).</summary>
    public static SingleInstance? Claim(DataScope data)
    {
        // per session (Local\): each person signed in to the PC has their own
        var hash = Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(data.Paths.Root.ToUpperInvariant())))[..16];
        var name = $@"Local\{data.SecretsService}.{hash}";
        var asked = new EventWaitHandle(false, EventResetMode.AutoReset, name + ".open");
        var mutex = new Mutex(false, name);
        bool mine;
        try { mine = mutex.WaitOne(0); }
        catch (AbandonedMutexException) { mine = true; } // the last one was ended from outside: it is ours now
        if (mine) return new SingleInstance(mutex, asked);
        asked.Set();
        asked.Dispose();
        mutex.Dispose();
        return null;
    }

    /// <summary>Calls <paramref name="open"/> (on a pool thread) each time another launch asks for the panel.</summary>
    public void WhenAsked(Action open) =>
        waiting = ThreadPool.RegisterWaitForSingleObject(asked, (_, _) => open(), null, Timeout.Infinite, false);

    public void Dispose()
    {
        waiting?.Unregister(null);
        mutex.ReleaseMutex();
        mutex.Dispose();
        asked.Dispose();
    }
}
