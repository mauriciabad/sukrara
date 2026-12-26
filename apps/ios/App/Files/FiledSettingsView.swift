// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// In a settings file's sheet, before *Use* and after it: how many settings change, are so already and stay out, each with its page.
struct FiledRows: View {
    let filed: FiledSettings
    /// It was used: what changed, not what would.
    var isDone = false

    var body: some View {
        Section {
            if filed.changed.isEmpty {
                Text(.history("Nothing changes: all of it is so already."))
            } else {
                let title: LocalizedStringResource = isDone ? .history("What Changed") : .history("What Changes")
                row(title, filed.changed.count) { FiledLines(lines: filed.changed, isDone: isDone) }
            }
            if !filed.same.isEmpty {
                row(.history("The Same as Before"), filed.same.count) { FiledLines(lines: filed.same, isDone: isDone) }
            }
            if !filed.left.isEmpty {
                row(.history("Left Out"), filed.left.reduce(0) { $0 + $1.count }) { FiledLeft(left: filed.left) }
            }
        } header: {
            Text(.history("Setting by Setting"))
        }
    }

    private func row(
        _ title: LocalizedStringResource, _ count: Int, @ViewBuilder page: () -> some View
    ) -> some View {
        NavigationLink {
            page().navigationTitle(Text(title)).navigationBarTitleDisplayMode(.inline)
        } label: {
            LabeledContent {
                Text(verbatim: FileWords.count(count))
            } label: {
                Text(title)
            }
        }
    }
}

private struct FiledLines: View {
    let lines: [FiledSettings.Line]
    let isDone: Bool

    var body: some View {
        List(lines) { line in
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: line.name).font(.subheadline).foregroundStyle(.secondary)
                Text(verbatim: line.then)
                if line.isChanged {
                    Text(isDone ? .history("Before: \(line.now)") : .history("Now: \(line.now)"))
                        .font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .accessibilityElement(children: .combine)
        }
    }
}

private struct FiledLeft: View {
    let left: [FiledSettings.Left]

    var body: some View {
        List(left) { one in
            LabeledContent {
                Text(verbatim: FileWords.count(one.count))
            } label: {
                Text(one.area.title)
                Text(one.area.why)
            }
        }
    }
}

extension FiledSettings.Area {
    var title: LocalizedStringResource {
        switch self {
        case .broken: .history("With a value that can't be")
        case .own: .history("Each phone's own")
        case .graph: .history("More of the graph")
        case .pump: .history("More of the pump")
        case .pens: .history("How Android reads pens")
        case .statusBar: .history("Status bar")
        case .lockScreen: .history("Android's lock screen")
        case .car: .history("Android Auto")
        case .androidAlerts: .history("How Android lets alerts through")
        case .updates: .history("Updates")
        case .apps: .history("Apps on the Android phone")
        case .unknown: .history("From another version")
        }
    }

    var why: LocalizedStringResource {
        switch self {
        case .broken: .history("They stay as they are here.")
        case .own:
            .history(
                "Where glucose comes from, accounts, who follows, where alerts ring, the calendar and the widgets are chosen on each phone."
            )
        case .graph: .history("The pump's, the set's and the insulin's numbers beside it: not in the iPhone app yet.")
        case .pump: .history("Its line, colours and scale: not in the iPhone app yet.")
        case .pens: .history("An iPhone reads a pen when you ask it to.")
        case .statusBar: .history("iPhone lets no app write in its status bar.")
        case .lockScreen: .history("An iPhone has widgets and the Live Activity there.")
        case .car: .history("CarPlay has the widget and the Live Activity.")
        case .androidAlerts: .history("Settings › Alert Reliability says what iPhone lets through.")
        case .updates: .history("The App Store updates Sukrara.")
        case .apps: .history("They get glucose from Sukrara on that phone.")
        case .unknown: .history("This Sukrara doesn't know them.")
        }
    }
}
