// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App;

/// <summary>A feature that is on and in use but Windows blocks it, so it silently does nothing (BlockedFeatures.swift,
/// docs/40). The panel names the first, under the notifications warning; the settings page that holds the feature keeps
/// the fix. Every item has a way out besides allowing it: turning the feature off, or, where there is no switch, <i>Not
/// now</i> (until the next launch).</summary>
enum BlockedFeature
{
    /// <summary>Following someone, Bluetooth not allowed for Sukrara: no readings from the phone nearby when the
    /// internet is down (the Bluetooth path has no switch: it is the backup of the internet one).</summary>
    BluetoothFollowing,
    /// <summary><i>Start with Windows</i> is on but switched off in Windows' own list: after a restart nothing monitors
    /// until Sukrara is opened by hand.</summary>
    OpenAtLogin,
}

static class BlockedFeatures
{
    extension(BlockedFeature feature)
    {
        /// <summary>The feature has a switch here (<i>Turn off</i> is the way out); else <i>Not now</i>.</summary>
        public bool CanTurnOff => feature == BlockedFeature.OpenAtLogin;

        public string Title => feature switch
        {
            BlockedFeature.BluetoothFollowing => L10n.T("Bluetooth is blocked"),
            _ => L10n.T("Sukrara won't start with Windows"),
        };

        public string Text => feature switch
        {
            BlockedFeature.BluetoothFollowing => L10n.T(
                "Allow Bluetooth so readings still come from the phone nearby when the internet is down."),
            _ => L10n.T(
                "It's switched off in Windows' startup apps. Switch it on, or Sukrara won't start after a restart and nothing alerts you."),
        };

        /// <summary>The button that opens the page of Windows' Settings where it is allowed
        /// (<c>SettingsPage</c>).</summary>
        public string Allow => feature switch
        {
            BlockedFeature.BluetoothFollowing => L10n.T("Open Bluetooth settings"),
            _ => L10n.T("Open startup apps"),
        };

        public string SettingsPage => feature switch
        {
            BlockedFeature.BluetoothFollowing => "ms-settings:privacy-radios",
            _ => LoginItem.StartupApps,
        };

        /// <summary>What is blocked now, in case order.</summary>
        /// <param name="bluetooth">Someone is followed and Windows doesn't let Sukrara use Bluetooth.</param>
        public static IReadOnlyList<BlockedFeature> Of(bool bluetooth, LoginItem.Status? login)
        {
            var blocked = new List<BlockedFeature>();
            if (bluetooth) blocked.Add(BlockedFeature.BluetoothFollowing);
            if (login == LoginItem.Status.NeedsApproval) blocked.Add(BlockedFeature.OpenAtLogin);
            return blocked;
        }
    }
}
