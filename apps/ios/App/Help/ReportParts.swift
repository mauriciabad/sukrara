// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// *About This iPhone* (an idea: only the version), opened: every detail that goes, and the switch that leaves them out.
struct AboutPart: View {
    let desk: ReportDesk

    var body: some View {
        List {
            Toggle(
                .settings("Send These Details"),
                isOn: Binding(get: { desk.draft.about }, set: { on in desk.edit { $0.about = on } }))
            Section {
                ForEach(desk.about) { line in
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: line.title)
                        Text(verbatim: line.value).font(.subheadline).foregroundStyle(.secondary).textSelection(
                            .enabled)
                    }
                    .accessibilityElement(children: .combine)
                }
            }
        }
        .navigationTitle(Text(desk.kind == .idea ? .settings("Version") : .settings("About This iPhone")))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// *Recent Activity*, opened: how far back, and every line that goes.
struct ActivityPart: View {
    let desk: ReportDesk

    var body: some View {
        List {
            Section {
                Toggle(
                    .settings("Send Recent Activity"),
                    isOn: Binding(get: { desk.draft.activity }, set: { on in desk.edit { $0.activity = on } }))
                Picker(
                    .settings("How Far Back"),
                    selection: Binding(get: { desk.draft.span }, set: { span in desk.edit { $0.span = span } })
                ) {
                    ForEach(ActivitySpan.allCases, id: \.self) { Text($0.name).tag($0) }
                }
            } footer: {
                Text(.settings("What Sukrara did, minute by minute, as it will be sent. Its lines are in English."))
            }
            if let lines = desk.activity {
                Section {
                    if lines.isEmpty {
                        Text(.settings("Nothing noted in this time.")).foregroundStyle(.secondary)
                    } else {
                        ForEach(Array(lines.enumerated()), id: \.offset) { ActivityLine(text: $0.element) }
                    }
                }
                .environment(\.defaultMinListRowHeight, 1)
            } else {
                ProgressView().frame(maxWidth: .infinity).listRowBackground(Color.clear)
            }
        }
        .navigationTitle(Text(.settings("Recent Activity")))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// One line of the log, close to the next.
struct ActivityLine: View {
    let text: String

    var body: some View {
        Text(verbatim: text).font(.caption.monospaced()).textSelection(.enabled)
            .listRowSeparator(.hidden)
            .listRowInsets(EdgeInsets(top: 2, leading: 16, bottom: 2, trailing: 16))
    }
}

/// *Last Crash*, opened: the record as it goes.
struct CrashPart: View {
    let desk: ReportDesk

    var body: some View {
        List {
            Section {
                Toggle(
                    .settings("Send the Last Crash"),
                    isOn: Binding(get: { desk.draft.crash }, set: { on in desk.edit { $0.crash = on } }))
            } footer: {
                Text(.settings("Where Sukrara stopped and why, as it will be sent."))
            }
            Text(verbatim: desk.crashText).font(.caption.monospaced()).textSelection(.enabled)
        }
        .navigationTitle(Text(.settings("Last Crash")))
        .navigationBarTitleDisplayMode(.inline)
    }
}
