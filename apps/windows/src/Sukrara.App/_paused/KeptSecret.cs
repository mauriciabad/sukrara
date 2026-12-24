// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>A source's secret the app hands over with its settings (Nightscout's token, Juggluco's API secret;
/// KeptSecret.swift), read from the secret store at launch and kept as the windows change it. A store that won't be read
/// is no empty secret (#353): <see cref="Unreadable"/> says so. It is read again after 5 s, doubling to 5 min, and by
/// <see cref="ReadNow"/>; once the person refused it (<see cref="Refused"/>) only when they ask, or at the next start.
/// Used on the UI thread.</summary>
sealed class KeptSecret
{
    readonly Func<string> read;
    readonly Func<double, CancellationToken, Task> sleep;
    MainTask? retry;

    /// <param name="read">Reads it, "" = none; throws <see cref="SecretsError"/> when the store won't be read.</param>
    /// <param name="sleep">The wait between two tries (tests don't wait).</param>
    public KeptSecret(Func<string> read, Func<double, CancellationToken, Task>? sleep = null)
    {
        this.read = read;
        this.sleep = sleep ?? Sleep.For;
        Load();
        TryAgainLater();
    }

    /// <summary>The secret kept as <paramref name="account"/> in <paramref name="secrets"/>.</summary>
    public static KeptSecret Of(SecretStoring secrets, string account) =>
        new(() => secrets.Read(account) is { } bytes ? Encoding.UTF8.GetString(bytes) : "");

    public string Value { get; private set; } = "";
    public bool Unreadable { get; private set; }
    /// <summary>Unreadable because the person said no when the system asked.</summary>
    public bool Refused { get; private set; }

    /// <summary>The store gave it after all, or the person refused it.</summary>
    public event Action? Changed;

    /// <summary>The person entered or removed it.</summary>
    public void Set(string value)
    {
        (Value, Unreadable, Refused) = (value, false, false);
        TryAgainLater();
    }

    /// <summary><i>Try again</i> (<paramref name="byPerson"/>), the network back, the PC awake: now instead of after the
    /// wait.</summary>
    public void ReadNow(bool byPerson)
    {
        if (!Unreadable || Refused && !byPerson) return;
        var was = Refused;
        Load();
        TryAgainLater();
        if (!Unreadable || Refused != was) Changed?.Invoke();
    }

    void Load()
    {
        try { (Value, Unreadable, Refused) = (read(), false, false); }
        catch (SecretsError e) { (Unreadable, Refused) = (true, e.IsRefusal); }
    }

    /// <summary>Reads again by itself while that can help: not once it is read, nor after a refusal.</summary>
    void TryAgainLater()
    {
        if (!Unreadable || Refused)
        {
            Stop();
            return;
        }
        retry ??= MainActor.Start(async cancel =>
        {
            for (var attempt = 0; ; attempt++)
            {
                await sleep(FollowerRuntime.KeychainBackoff.Delay(attempt, jitter: 1), cancel);
                cancel.ThrowIfCancellationRequested();
                ReadNow(byPerson: false);
            }
        });
    }

    /// <summary>No more reading by itself (the app quits).</summary>
    public void Stop()
    {
        retry?.Cancel();
        retry = null;
    }
}
