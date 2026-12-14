// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// A source's history row (#299, #302; one pattern: Nightscout, Juggluco): what its read-back does and how far it has
/// got, with its one action (*Stop* while one runs, *Bring Back Your History* otherwise), read by VoiceOver when it
/// changes. `idle`, `fills` and `retrying` are the source's own words.
struct HistoryRow: View {
    let fill: FillStatus
    /// How far back a running read-back has got.
    let to: Date?
    let idle: String
    var fills = L10n.t("Missing days come back by themselves")
    let retrying: String
    let help: String
    let bringBack: () -> Void
    let stop: () -> Void

    var body: some View {
        let line = Self.line(fill: fill, to: to, idle: idle, fills: fills, retrying: retrying)
        HStack(alignment: .firstTextBaseline) {
            VStack(alignment: .leading, spacing: 2) {
                Text(L10n.t("History"))
                Text(line)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                    .contentTransition(.opacity)
            }
            Spacer()
            if fill == .running {
                Button(L10n.t("Stop"), action: stop)
            } else {
                Button(L10n.t("Bring Back Your History"), action: bringBack).help(help)
            }
        }
        .accessibilityElement(children: .combine)
        .onChange(of: fill) { _, _ in AccessibilityNotification.Announcement(line).post() }
    }

    static func line(fill: FillStatus, to: Date?, idle: String, fills: String, retrying: String) -> String {
        switch fill {
        case .running:
            let to = to.map { $0.formatted(.dateTime.day().month(.abbreviated).year()) } ?? ""
            return L10n.t("Bringing back readings: back to \(to)…")
        case .fills: return fills
        case .stopped: return L10n.t("Stopped: missing days wait for you")
        case .retrying: return retrying
        case .none: return idle
        }
    }
}
