// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph

extension GraphConfig {
    /// The card as the followed person set it on their phone, with Sukrara's own for what they don't say.
    static func theirs(_ settings: WearerSettings?) -> GraphConfig { load(from: OnlyTheirs(), wearer: settings) }
}

/// A store without a value of its own: whoever follows sees what the wearer set.
nonisolated private struct OnlyTheirs: SettingsStoring {
    func value<Value>(_ spec: SettingSpec<Value>) -> Value {
        spec.key == MacSettings.settingsFrom.key
            ? (SettingsFrom.wearer.rawValue as? Value ?? spec.defaultValue) : spec.defaultValue
    }
    func set<Value>(_ value: Value, for spec: SettingSpec<Value>) {}
}
