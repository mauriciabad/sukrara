// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The alert settings (ONE key <c>alerts</c>, contracts/alerts/SPEC.md §3) for the settings pages. Safety rule
/// (contracts/settings/README.md): an unreadable stored value never turns alerts off or drops an alert level — the last
/// value decoded stays in use (else the SPEC defaults, alerts ON) and <see cref="ReadError"/> shows a visible error with
/// "Reset alert settings" as its exit. (The Mac's also settles what an earlier version stored of the night, #405: Windows
/// never had one.)</summary>
sealed class AlertSettingsStore
{
    readonly SettingsStoring store;

    public AlertSettings Settings { get; private set; } = new();
    public bool ReadError { get; private set; }

    /// <summary><see cref="Settings"/> or <see cref="ReadError"/> may have changed.</summary>
    public event Action? Changed;

    /// <summary>The pump in use now (a <c>source.pump</c> id, "" = none): an answer to <i>Where should your alerts
    /// ring?</i> is stored with it.</summary>
    public Func<string> PumpNow { get; set; } = () => "";

    public AlertSettingsStore(SettingsStoring store)
    {
        this.store = store;
        Reload();
    }

    /// <summary>Re-reads the stored value; keeps the current one when it can't be decoded.</summary>
    public void Reload()
    {
        var data = store.Value(WindowsSettings.Alerts);
        if (data.Length == 0)
        {
            ReadError = false;
        }
        else if (IsJson(data))
        {
            Settings = AlertSettings.Decode(data);
            ReadError = false;
        }
        else
        {
            ReadError = true;
        }
        Changed?.Invoke();
    }

    /// <summary>Whether <see cref="AlertSettings.Decode"/> reads it: it takes any JSON (a bad field only loses itself), and
    /// for anything else it would give the defaults without a word.</summary>
    static bool IsJson(byte[] data)
    {
        try
        {
            using var _ = JsonDocument.Parse(data);
            return true;
        }
        catch (JsonException) { return false; }
    }

    public void Update(Func<AlertSettings, AlertSettings> change)
    {
        var s = change(Settings);
        // whichever window made it (contracts/alerts/SPEC.md §2 "Alert sources"): the answer is about one pump
        if (!s.Rings.Equals(Settings.Rings)) s = s with { RingsPump = PumpNow() };
        if (s.Rings.Count == 0) s = s with { RingsPump = "" };
        Settings = s;
        store.Set(s.Encoded(), WindowsSettings.Alerts);
        ReadError = false;
        Changed?.Invoke();
    }

    /// <summary>The exit from the read error, and "Defaults": the SPEC §3 defaults (alerts ON).</summary>
    public void ResetToDefaults() => Update(was => new AlertSettings { Source = was.Source });
}
