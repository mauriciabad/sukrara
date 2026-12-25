// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// The app identifiers. They must match `Bundle/*.plist.in` and the
/// entitlements that `Bundle/bundle.sh` writes.
public enum SukraraIDs {
    public static let teamID = "QWUV9H4A3G"
    public static let appBundleID = "app.mauri.sukrara"
    public static let widgetBundleID = "app.mauri.sukrara.widget"
    #if os(macOS)
        /// macOS team-prefixed App Group: authorised by the Team ID in the signature, no provisioning profile.
        public static let appGroup = "\(teamID).app.mauri.sukrara"
    #else
        /// iOS and watchOS App Groups start with `group.` and need a provisioning profile.
        public static let appGroup = "group.app.mauri.sukrara"
    #endif
    /// Info.plist key carrying the App Group, so app and widget read the same value the bundle was signed with.
    public static let appGroupInfoKey = "SukraraAppGroup"
    public static let keychainService = "app.mauri.sukrara"
    /// The data-protection keychain group (`keychain-access-groups`; only a provisioning profile grants it, so
    /// `Bundle/bundle.sh` adds it only with one).
    public static let keychainAccessGroup = "\(teamID).app.mauri.sukrara"
    /// Universal links for the web invite (`com.apple.developer.associated-domains`, with a provisioning profile; the
    /// site serves `website/public/.well-known/apple-app-site-association`).
    public static let associatedDomain = "applinks:sukrara.mauri.app"
    /// The standard defaults domain (= the bundle id); keys come from the settings schema.
    public static let defaultsDomain = appBundleID
    public static let urlScheme = "sukrara"

    /// The app links a widget tap opens (Info.plist CFBundleURLTypes; the app routes them in `AppLink`).
    public enum Link {
        /// Quick Add treatment (it focuses carbs while low).
        public static let newTreatment = "\(urlScheme)://treatment/new"
        /// The menu bar panel (the widget has no data).
        public static let panel = "\(urlScheme)://open"
    }

    /// WidgetKit kinds. Renaming one removes the widgets people placed.
    public enum WidgetKind {
        public static let value = "app.mauri.sukrara.widget.value"
        public static let graph = "app.mauri.sukrara.widget.graph"
        public static let combined = "app.mauri.sukrara.widget.combined"
        public static let all = [value, graph, combined]
    }
}
