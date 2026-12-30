// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Something iOS asks about, and what it answered.
struct PermissionRow: View {
    enum Permission { case notifications, alarms, bluetooth }

    let permission: Permission
    let state: PhoneFacts.Permission

    var body: some View {
        HStack(spacing: 14) {
            Beside {
                IconTile(mark: mark, colour: colour)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                    Text(line).font(.subheadline).foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
            }
            switch state {
            case .notAsked: EmptyView()
            case .allowed: Image(systemName: "checkmark").foregroundStyle(.good).accessibilityHidden(true)
            case .denied:
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.caution).accessibilityHidden(true)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var mark: IconTile.Mark {
        switch permission {
        case .notifications: .symbol("bell.fill")
        case .alarms: .symbol("alarm.fill")
        case .bluetooth: .symbol("dot.radiowaves.left.and.right")
        }
    }

    private var colour: Color {
        switch permission {
        case .notifications: .tileRed
        case .alarms: .tileOrange
        case .bluetooth: .tileBlue
        }
    }

    private var title: LocalizedStringKey {
        switch permission {
        case .notifications: "Notifications"
        case .alarms: "Alarms"
        case .bluetooth: "Bluetooth"
        }
    }

    private var line: LocalizedStringKey {
        switch (permission, state) {
        case (.notifications, .notAsked): "Without them no alert can show"
        case (.notifications, .allowed): "On: highs and other alerts show"
        case (.notifications, .denied): "Off: highs and other alerts don't show"
        case (.alarms, .notAsked): "For what rings in silent mode too"
        case (.alarms, .allowed): "On: what rings like an alarm can ring"
        case (.alarms, .denied): "Off: nothing rings in silent mode"
        case (.bluetooth, .notAsked): "The sensor sends its readings over it"
        case (.bluetooth, .allowed): "On: the sensor can send its readings"
        case (.bluetooth, .denied): "Off: no readings from the sensor"
        }
    }
}
