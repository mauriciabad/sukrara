// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The wearer's sensor as their phone last reported it: <c>sensor.json</c> (absent = the wearer knows no
/// sensor). A file, not a setting: it is the followed person's data and "Stop following" wipes it with the
/// readings.</summary>
public sealed class SensorStateStore(string url, TimeSource? clock = null) : JsonFileStore<WearerSensor>(url, clock);

/// <summary>The newest settings mirrored from the wearer: <c>wearer-settings.json</c>.</summary>
public sealed class WearerSettingsStore(string url, TimeSource? clock = null)
    : JsonFileStore<MirroredSettings>(url, clock);

public static class SensorStatePlace
{
    extension(SukraraPaths paths)
    {
        public string SensorFile => Path.Combine(paths.Data, "sensor.json");
        public string WearerSettingsFile => Path.Combine(paths.Data, "wearer-settings.json");
    }
}
