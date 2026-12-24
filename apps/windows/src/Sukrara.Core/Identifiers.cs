// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The app's identifiers. They must match <c>src/Sukrara/app.manifest</c> and the installer.</summary>
public static class SukraraIDs
{
    /// <summary>The AppUserModelID: what groups its windows, notifications and jump list in Windows.</summary>
    public const string AppID = "app.mauri.sukrara";
    /// <summary>The name its keys and passwords are kept under (never a dev run's: <c>DataScope</c>).</summary>
    public const string SecretsService = AppID;
    public const string UrlScheme = "sukrara";
    /// <summary>The site whose links open the app (invites).</summary>
    public const string Site = "sukrara.mauri.app";
    /// <summary>The folder's name under the person's local app data.</summary>
    public const string Folder = "Sukrara";

    /// <summary>The app links a widget, a notification or the taskbar button's list opens.</summary>
    public static class Link
    {
        /// <summary>Quick Add treatment (it focuses carbs while low).</summary>
        public const string NewTreatment = UrlScheme + "://treatment/new";
        /// <summary>The panel at the tray.</summary>
        public const string Panel = UrlScheme + "://open";
        /// <summary>Pages of the window.</summary>
        public const string Treatments = UrlScheme + "://treatments", Report = UrlScheme + "://report",
            Settings = UrlScheme + "://settings";
    }
}
