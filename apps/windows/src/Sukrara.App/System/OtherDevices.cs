// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>About links to the website, one page per public platform (OtherDevices.swift, #179, #451).</summary>
sealed record OtherDevice(string Name, string Summary, string Url)
{
    public static ValueList<OtherDevice> All =>
    [
        new(
            L10n.T("Sukrara for Android"), L10n.T("Reads the sensor, alerts and shares with this PC"),
            "https://sukrara.mauri.app/android/"),
        new(L10n.T("Sukrara for Mac"), L10n.T("The same as here, on a Mac"), "https://sukrara.mauri.app/mac/"),
        new(
            L10n.T("Sukrara for Garmin"), L10n.T("Watch faces, app and data field · requires Android"),
            "https://sukrara.mauri.app/garmin/"),
        new(
            L10n.T("Sukrara for Pebble"), L10n.T("Watch faces, app and plugin · requires Android"),
            "https://sukrara.mauri.app/pebble/"),
    ];
}
