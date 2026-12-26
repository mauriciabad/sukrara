// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Settings › Share with Apps: where your glucose goes by itself, and what a later version brings.
struct AppsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        EveryMinute { now in
            List {
                Section {
                    NavigationLink {
                        LibreViewUploadView()
                    } label: {
                        row("LibreView", line(now)) { IconTile(mark: .letter("L"), colour: .tileOrange) }
                    }
                }
                Section("Not in This Version Yet") {
                    later("Nightscout", "Your own Nightscout site") { ServiceLogo(kind: .nightscout) }
                    later("Tidepool", "One place for you and your clinic") {
                        IconTile(mark: .letter("T"), colour: .tilePurple)
                    }
                }
            }
        }
        .navigationTitle("Share with Apps")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func line(_ now: Date) -> String {
        guard let facts = model.libreView else { return String(localized: Greyed.notYet.reason) }
        return Words.uploadLine(facts, now: now)
    }

    /// Names of services: the same in every language, but for Apple's.
    private func row(_ name: LocalizedStringResource, _ line: String, icon: () -> some View) -> some View {
        HStack(spacing: 16) {
            icon()
            VStack(alignment: .leading, spacing: 2) {
                Text(name)
                Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary)
            }
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        }
        .accessibilityElement(children: .combine)
    }

    private func later(
        _ name: LocalizedStringResource, _ line: LocalizedStringResource, icon: () -> some View
    ) -> some View {
        row(name, String(localized: line), icon: icon).opacity(0.45).greyed(.notYet)
    }
}
