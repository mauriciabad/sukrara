// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Home's quiet line: somebody asks to follow you or stopped, or sharing stopped without your doing. Under what rings, never over it.
struct SharingSignRow: View {
    let now: Date
    @Environment(AppModel.self) private var model

    var body: some View {
        if let sign = SharingSign.of(model.sharing) {
            Section {
                Button {
                    // as the notification's tap: this row goes with the answer, so a sheet can't hang on it
                    model.opensSharing = true
                } label: {
                    HStack {
                        row(sign)
                        Spacer(minLength: 8)
                        Image(systemName: "chevron.forward")
                            .font(.footnote.weight(.semibold))
                            .foregroundStyle(.tertiary)
                            .accessibilityHidden(true)
                    }
                }
                .tint(.primary)
            }
            .listRowBackground(Color.group)
        }
    }

    @ViewBuilder private func row(_ sign: SharingSign) -> some View {
        switch sign {
        case .asks(let requests):
            PersonRow(
                name: requests[0].name, picture: requests[0].picture, title: Words.asks(requests),
                line: requests.count == 1
                    ? Words.used(requests[0], now: now) : String(localized: "They see nothing until you allow them"))
        case .left(let left):
            PersonRow(
                name: left[0].name, picture: left[0].picture, title: Words.left(left), line: Words.whatLeftMeans(left))
        case .lost(let names):
            Label {
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: Words.lost(names))
                    Text("They need a new invite").font(.subheadline).foregroundStyle(.secondary)
                }
            } icon: {
                Image(systemName: "person.2.slash")
            }
        case .broken, .older:
            Label("Nobody gets your glucose now", systemImage: "person.2.slash")
        case .elsewhere:
            Label("Another phone shares as you", systemImage: "person.2.slash")
        case .off:
            Label("Sharing is off: your followers get nothing", systemImage: "person.2.slash")
        }
    }
}

/// The notification or home's line was tapped: who asks, as soon as it is known; the whole page when that is several, or
/// nobody any more.
struct OpensSharing: ViewModifier {
    @Binding var path: NavigationPath
    @Environment(AppModel.self) private var model
    @State private var sheet: InviteSheet.Start?

    func body(content: Content) -> some View {
        content
            .onChange(of: model.opensSharing, initial: true) { open() }
            .onChange(of: model.sharing) { open() }
            .sheet(item: $sheet) { InviteSheet(start: $0) }
    }

    private func open() {
        guard model.opensSharing, let facts = model.sharing, facts.page != .starting, facts.page != .locked else {
            return
        }
        model.opensSharing = false
        if case .asks(let requests) = SharingSign.of(facts), requests.count == 1 {
            sheet = .request(requests[0])
        } else {
            path.append(HomeRoute.sharing)
        }
    }
}
