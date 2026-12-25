// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// One file, chosen here or opened with Sukrara: it is read, says what of it is new, and is added only then.
struct ImportSheet: View {
    let file: URL
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var run: ImportRun?

    var body: some View {
        NavigationStack {
            Group {
                if let run { ImportPage(run: run) } else { Color.clear }
            }
            .navigationBarTitleDisplayMode(.inline)
        }
        .presentationDetents([.medium, .large])
        .onAppear {
            guard run == nil, let desk = model.fileDesk else { return }
            run = ImportRun(file, desk)
            run?.start()
        }
        .onDisappear { run?.stop() }
        .onChange(of: run?.stage) { if run?.stage == .over { dismiss() } }
    }
}

private struct ImportPage: View {
    @Bindable var run: ImportRun
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        content
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    switch run.stage {
                    case .asks, .asksSettings: Button("Cancel", systemImage: "xmark", role: .cancel) { dismiss() }
                    default: EmptyView()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    switch run.stage {
                    case .asks(let one) where !one.isEmpty: Button("Add") { Task { await run.add() } }
                    case .asksSettings(let found) where found.count > 0:
                        Button("Use") { Task { await run.takeSettings() } }
                    case .added, .tookSettings, .refused: Button("Done", systemImage: "checkmark") { dismiss() }
                    default: EmptyView()
                    }
                }
            }
            .sensoryFeedback(trigger: run.stage) { _, now in
                switch now {
                case .added, .tookSettings: .success
                case .refused: .error
                default: nil
                }
            }
            .alert("Not Saved", isPresented: $run.isNotStored) {
            } message: {
                Text("This iPhone couldn't save it. Is there room on it? Nothing was changed.")
            }
    }

    @ViewBuilder private var content: some View {
        switch run.stage {
        case .reading(let done):
            VStack(spacing: 20) {
                ProgressView(value: done) { Text("Reading the file…") }
                Button("Stop", role: .cancel) { dismiss() }.buttonStyle(.bordered)
            }
            .padding(32)
            .frame(maxHeight: .infinity)
        case .asks(let one): preview(one)
        case .added(let one): done("Added", FileWords.amounts(one))
        case .asksSettings(let found): settings(found)
        case .tookSettings(let count): done("Settings in Use", String(localized: "\(count) settings"))
        case .refused(let why):
            let words = FileWords.refusal(why)
            ContentUnavailableView(words.title, systemImage: "doc.badge.ellipsis", description: Text(words.text))
        case .over: Color.clear
        }
    }

    private func preview(_ one: KeptImport) -> some View {
        List {
            Section {
                if one.isEmpty {
                    Text("Nothing new: everything in it is here already.")
                } else {
                    if let days = FileWords.days(one) { LabeledContent("Days", value: days) }
                    LabeledContent("New Readings", value: one.readings.formatted())
                    LabeledContent("New Treatments", value: one.entries.formatted())
                }
            } footer: {
                if !one.isEmpty {
                    Text(
                        "They show in the graph, the report and the export, and never set off or stop an alert. You can take them out again, all together."
                    )
                }
            }
            if one.alreadyHere + one.skipped + one.tooNew > 0 {
                Section("Left Out") {
                    if one.alreadyHere > 0 { LabeledContent("Here Already", value: one.alreadyHere.formatted()) }
                    if one.tooNew > 0 { LabeledContent("From the Last 15 Minutes", value: one.tooNew.formatted()) }
                    if one.skipped > 0 { LabeledContent("Finger-Sticks and Others", value: one.skipped.formatted()) }
                }
            }
        }
        .navigationTitle(FileWords.title(one.source))
    }

    private func settings(_ found: SettingsFile.Found) -> some View {
        List {
            Section {
                LabeledContent("For This iPhone", value: found.count.formatted())
                if found.unused > 0 { LabeledContent("For Things It Doesn't Have", value: found.unused.formatted()) }
            } footer: {
                if found.count == 0 { Text("Nothing in this file is for this iPhone.") }
            }
            if found.hasAlerts {
                Section {
                    ForEach(AlertKind.asListed, id: \.self) { kind in
                        LabeledContent(Words.alert(kind), value: level(kind, found.settings))
                    }
                    LabeledContent("Night Alerts", value: Words.night(found.settings.alerts.night, until: nil))
                } header: {
                    Text("Alerts from the File")
                } footer: {
                    alertsFooter(found.settings.alerts)
                }
            }
        }
        .navigationTitle("Settings File")
    }

    /// Whether they count now, and what gets so much quieter that Settings would ask first.
    @ViewBuilder private func alertsFooter(_ new: AlertSettings) -> some View {
        if model.alerts.mirroring {
            Text("While this iPhone alerts by their settings, these wait.")
        } else if !new.on {
            Text("In this file the alerts are off: this iPhone won't ring.").foregroundStyle(.low)
        } else {
            VStack(alignment: .leading, spacing: 6) {
                if let less = model.alerts.rules.quieter(new, alarmsAllowed: model.phone.alarms != .denied) {
                    Text(verbatim: Words.text(less, new)).foregroundStyle(.low)
                }
                Text("Look at them before you use them: from then on this iPhone rings by these.")
            }
        }
    }

    private func level(_ kind: AlertKind, _ settings: OwnSettings) -> String {
        guard settings.alerts.on, settings.alerts[kind].on else { return String(localized: "Off") }
        return Words.level(kind, settings.alerts[kind].threshold, settings.look.unit)
    }

    private func done(_ title: LocalizedStringKey, _ text: String) -> some View {
        ContentUnavailableView {
            Label(title, systemImage: "checkmark.circle.fill").foregroundStyle(.green)
        } description: {
            Text(text)
        } actions: {
            Button("Undo", systemImage: "arrow.uturn.backward") { Task { await run.undo() } }.buttonStyle(.bordered)
        }
    }
}
