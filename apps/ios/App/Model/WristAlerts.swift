// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts

/// Where the alerts come for somebody who wears an Apple Watch, while the iPhone is locked: iOS gives a notification to the watch
/// alone then (support.apple.com/108369: "on your Apple Watch or iPhone, but not both"), and an alarm to both (AlarmKit: "the system
/// forwards the alert presentation to a paired watch"). Only said on pages: it changes nothing about how anything rings.
nonisolated struct WristAlerts: Equatable, Sendable {
    /// Those that only the watch gets then, by day and at night.
    let byDay: [AlertKind]
    let atNight: [AlertKind]
    /// Some alert is on, by day or at night.
    let areOn: Bool

    /// `rules`: those in force. `kinds`: in the order they are listed. `preset`: one that only the pump rings for never comes to
    /// the wrist (SPEC §2).
    init(
        _ rules: AlertSettings, alarmsAllowed: Bool, kinds: [AlertKind] = AlertKind.allCases,
        by preset: RingPreset = .asSet
    ) {
        let kinds = kinds.filter { preset != .quiet || RingPreset.safetyNet.contains($0) }
        func only(_ reaches: Set<Reach>, atNight: Bool) -> [AlertKind] {
            kinds.filter {
                reaches.contains(rules.reach($0, atNight: atNight, alarmsAllowed: alarmsAllowed, by: preset))
            }
        }
        byDay = only([.notification, .silent], atNight: false)
        atNight = only([.notification, .silent], atNight: true)
        areOn = [false, true].contains { !only([.notification, .silent, .alarm], atNight: $0).isEmpty }
    }

    /// Every alert that is on comes to the iPhone too.
    var isNone: Bool { byDay.isEmpty && atNight.isEmpty }

    /// "High and No Readings", or a line for the day and one for the night where they differ.
    var lines: [String] {
        if isNone { return [String(localized: .watch("All your alerts ring like an alarm"))] }
        if byDay == atNight { return [Self.list(byDay)] }
        return [
            String(localized: .watch("By day: \(Self.list(byDay))")),
            String(localized: .watch("At night: \(Self.list(atNight))")),
        ]
    }

    private static func list(_ kinds: [AlertKind]) -> String {
        kinds.isEmpty
            ? String(localized: .watch("none"))
            : kinds.map(Words.alert).formatted(.list(type: .and).locale(L10n.locale))
    }
}

nonisolated extension WatchOpensOn {
    var name: LocalizedStringResource { self == .overview ? .watch("Overview") : .watch("Number") }

    /// What is on it.
    var line: LocalizedStringResource {
        switch self {
        case .overview: .watch("Your glucose, one metric, the graph and what you logged")
        case .number: .watch("Your glucose large, its range in words and the last 3 hours")
        }
    }
}

nonisolated extension LocalizedStringResource {
    /// The words about the Apple Watch: Shared/Watch.xcstrings.
    static func watch(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Watch")
    }
}
