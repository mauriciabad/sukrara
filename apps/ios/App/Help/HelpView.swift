// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Settings › Help and Feedback: report a problem and suggest an idea (a draft left halfway is named on its row), then what
/// answers most questions, and what this isn't for.
struct HelpView: View {
    @State private var drafts: [ReportKind: Date] = [:]

    var body: some View {
        List {
            Section {
                row(
                    .problem, .settings("Report a Problem"),
                    .settings("Something doesn't work, or you have a question"),
                    IconTile(mark: .symbol("ladybug.fill"), colour: .tileBlue))
                row(
                    .idea, .settings("Suggest an Idea"), .settings("What would make Sukrara better for you"),
                    IconTile(mark: .symbol("lightbulb.fill"), colour: .tileOrange))
            }
            Section {
                NavigationLink(value: SettingsPage.reliability) {
                    HelpRow(
                        title: Text(.settings("Alert Reliability")),
                        line: Text(.settings("What alerts need to ring on this iPhone")),
                        icon: IconTile(mark: .symbol("checkmark"), colour: .tileGreen))
                }
            } footer: {
                Text(.settings("Not for emergencies or medical questions: call your doctor or the emergency services."))
            }
        }
        .navigationTitle(Text(.settings("Help and Feedback")))
        .navigationBarTitleDisplayMode(.inline)
        // also on the way back from a report
        .onAppear {
            drafts = ReportKind.allCases.reduce(into: [:]) { $0[$1] = Help.files.draft($1)?.at }
        }
    }

    private func row(
        _ kind: ReportKind, _ title: LocalizedStringResource, _ line: LocalizedStringResource, _ icon: IconTile
    ) -> some View {
        NavigationLink {
            WriteReportPage(kind: kind)
        } label: {
            HelpRow(
                title: Text(title),
                line: drafts[kind].map { Text(verbatim: ReportWords.draft($0)) } ?? Text(line), icon: icon)
        }
    }
}

/// A row of these pages: its icon, what it is, a line.
struct HelpRow: View {
    let title: Text
    let line: Text
    let icon: IconTile

    var body: some View {
        HStack(spacing: 16) {
            icon
            VStack(alignment: .leading, spacing: 2) {
                title
                line.font(.subheadline).foregroundStyle(.secondary)
            }
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        }
        .accessibilityElement(children: .combine)
    }
}

/// Home's card for a day after a crash that Sukrara came back from: below everything that is about glucose, and once.
struct CrashCard: View {
    let crash: CrashRecord
    @Environment(AppModel.self) private var model
    @State private var isReporting = false

    var body: some View {
        Block(
            title: Text(.settings("Sukrara stopped \(ReportWords.moment(crash.at))")),
            line: Text(.settings("It works again now. A report helps to fix it."))
        ) {
            Image(systemName: "ladybug.fill").foregroundStyle(.secondary)
        } buttons: {
            ButtonPair {
                Button {
                    isReporting = true
                } label: {
                    WideLabel(verbatim: String(localized: .settings("Report")))
                }
                .blockButton(.accentColor)
                Button {
                    model.doors.settings.sawCrash()
                } label: {
                    WideLabel(verbatim: String(localized: .settings("Close")))
                }
                .blockButton()
            }
        }
        // the last crash can be reported from Settings too
        .sheet(isPresented: $isReporting, onDismiss: { model.doors.settings.sawCrash() }) {
            NavigationStack {
                WriteReportPage(kind: .problem)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button(.settings("Close"), systemImage: "xmark", role: .close) { isReporting = false }
                        }
                    }
            }
        }
    }
}
