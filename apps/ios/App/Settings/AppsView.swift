// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Settings › Share with Apps: where your glucose goes by itself.
struct AppsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        EveryMinute { now in
            List {
                Section {
                    if let facts = model.libreView {
                        NavigationLink {
                            LibreViewUploadView()
                        } label: {
                            row("LibreView", Words.uploadLine(facts, now: now)) { libreView }
                        }
                    } else {
                        row("LibreView", String(localized: .sending("For your clinic")), icon: { libreView })
                            .opacity(0.45).greyed(.notYet)
                    }
                    place(.nightscout, facts.nightscout.map { .init($0, model.source) }, now) {
                        ServiceLogo(kind: .nightscout)
                    }
                    place(.tidepool, facts.tidepool.map { .init($0, model.source) }, now) {
                        IconTile(mark: .letter("T"), colour: .tilePurple)
                    }
                }
            }
        }
        .navigationTitle("Share with Apps")
        .navigationBarTitleDisplayMode(.inline)
    }

    private var facts: UploadsFacts { model.doors.sending.facts }

    /// nil = this build can't send there.
    @ViewBuilder private func place(
        _ place: UploadPlace, _ facts: PlaceFacts?, _ now: Date, icon: () -> some View
    ) -> some View {
        if let facts {
            NavigationLink {
                UploadPage(place: place)
            } label: {
                row("\(place.name)", Words.sendingLine(facts, now: now), icon: icon)
            }
        } else {
            row("\(place.name)", String(localized: Greyed.notYet.reason), icon: icon).opacity(0.45).greyed(.notYet)
        }
    }

    private var libreView: some View { IconTile(mark: .letter("L"), colour: .tileOrange) }

    /// Names of services: the same in every language, but for Apple's.
    private func row(_ name: LocalizedStringResource, _ line: String, icon: () -> some View) -> some View {
        Beside(spacing: 16) {
            icon()
            VStack(alignment: .leading, spacing: 2) {
                Text(name)
                Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary)
            }
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        }
        .accessibilityElement(children: .combine)
    }
}
