// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Sukrara on other devices (Settings › General › About, #179; OtherDevices.swift): each other app's page on the
/// website (what it does, how to get it), never a download. The pages are website/src/content/docs/android.mdx and mac.mdx
/// (Spanish in es/).</summary>
sealed record OtherDevice(string Name, string Summary, string Url)
{
    /// <summary>The apps a PC lists: Android (the wearer's phone, or a follower's) and the Mac.</summary>
    public static ValueList<OtherDevice> All =>
    [
        new(
            L10n.T("Sukrara for Android"), L10n.T("Reads the sensor, alerts and shares with this PC"),
            "https://sukrara.mauri.app/android/"),
        new(L10n.T("Sukrara for Mac"), L10n.T("The same as here, on a Mac"), "https://sukrara.mauri.app/mac/"),
    ];
}
