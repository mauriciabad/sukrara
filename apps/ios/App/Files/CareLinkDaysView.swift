// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

import SwiftUI

/// *From CareLink*, first: the last 90 days, which come by themselves. How far they are, what they wait for, why they broke off.
struct CareLinkDaysSection: View {
    let desk: CareLinkFillDesk

    private typealias Words = CareLinkDaysWords

    var body: some View {
        switch desk.access {
        case .none: EmptyView()
        case .carePartner:
            Section(Words.title) {
                Text(
                    .history(
                        "CareLink gives its reports only to the person with the pump, not to a care partner. The last 24 hours come by themselves; older days come with the file."
                    ))
            }
        case .signedOut:
            Section(Words.title) {
                Text(.history("CareLink signed Sukrara out. Sign in again and the missing days go on by themselves."))
                NavigationLink {
                    AccountPage(kind: .careLink, whose: .yours) {}
                } label: {
                    Text(.history("Sign In Again"))
                }
            }
        case .open: open(desk.state)
        }
    }

    private func open(_ now: FillState) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 6) {
                Text(Words.head(now))
                if now.stage == .running {
                    ProgressView(value: Double(now.daysDone), total: Double(max(1, now.days)))
                        .accessibilityHidden(true)
                }
                ForEach(Array(Words.lines(now).enumerated()), id: \.offset) { line in
                    Text(line.element).font(.subheadline).foregroundStyle(.secondary).contentTransition(.numericText())
                }
            }
            .animation(.default, value: now)
            .accessibilityElement(children: .combine)
            if let ask = Words.ask(now) {
                Button {
                    desk.bringBack()
                } label: {
                    Text(ask)
                }
            }
            if now.stage == .running || now.stage == .retrying {
                Button(role: .cancel) {
                    desk.stop()
                } label: {
                    Text(.history("Stop"))
                }
            }
        } header: {
            Text(Words.title)
        } footer: {
            Text(
                .history(
                    "Only what is missing is added, nothing is changed. It is under Imported, where all of it can be deleted."
                ))
        }
    }
}
