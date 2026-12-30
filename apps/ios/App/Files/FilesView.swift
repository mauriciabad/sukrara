// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI
import UniformTypeIdentifiers

/// Settings › Import and Export: the history and the settings as files, in and out, and what was imported.
struct FilesView: View {
    @Environment(AppModel.self) private var model
    @State private var isPicking = false
    @State private var types: [UTType] = []
    @State private var goes: KeptImport?
    @State private var asksBack = false
    @State private var problem: Problem?

    var body: some View {
        List {
            WaitingFile()
            if let desk = model.fileDesk {
                Section {
                    Button("Import History", systemImage: "square.and.arrow.down") {
                        pick([.commaSeparatedText, .plainText])
                    }
                    .greyedInList(.imports(model.importRefusal))
                    ImportPlaceRows()
                    NavigationLink {
                        ExportView(desk: desk)
                    } label: {
                        Label("Export Data", systemImage: "square.and.arrow.up")
                    }
                    .greyed(.noReadings(model))
                } header: {
                    Text("History")
                } footer: {
                    Text(
                        "From LibreView: sign in at libreview.com, open Glucose History, tap Download glucose data, then choose that file here. A file that Sukrara exported works too. You see what is new before anything is added."
                    )
                }
                Section {
                    Button("Import Settings", systemImage: "square.and.arrow.down") { pick([.json, .plainText]) }
                    SettingsExportRow(desk: desk)
                    Button(.history("Reset All Settings"), systemImage: "arrow.counterclockwise") {
                        Task { await desk.openStandard() }
                    }
                    if let before = desk.before {
                        Button("Put Back the Settings from Before", systemImage: "arrow.uturn.backward") {
                            asksBack = true
                        }
                        .confirmationDialog(
                            "Put back the settings from before the file?", isPresented: $asksBack,
                            titleVisibility: .visible
                        ) {
                            Button("Put Back") { done { await desk.putBack() } }
                            Button("Cancel", role: .cancel) {}
                        } message: {
                            // a question has no list: which alerts, by their names
                            Text(verbatim: putBack(before, desk))
                        }
                    }
                } header: {
                    Text("Settings File")
                } footer: {
                    Text(
                        "Alerts, ranges, the graph and the sensor's reminders, for another iPhone or for Sukrara on Android. No account, nobody's name."
                    )
                }
                if !desk.imports.isEmpty {
                    Section("Imported") {
                        ForEach(desk.imports) { one in
                            NavigationLink {
                                ImportedView(one: one)
                            } label: {
                                ImportRow(one: one)
                            }
                            // not `.destructive`: the list would take the row away before the question is answered
                            .swipeActions { Button("Delete", systemImage: "trash") { goes = one }.tint(.red) }
                            // on its row: the question points at what it is about
                            .deletesImport(Binding(get: { goes?.id == one.id ? goes : nil }, set: { goes = $0 }))
                        }
                    }
                }
            }
        }
        .navigationTitle("Import and Export")
        .navigationBarTitleDisplayMode(.inline)
        .task { await model.fileDesk?.look() }
        // another one was opened from outside meanwhile
        .onChange(of: model.fileDesk?.incoming?.id) { isPicking = false }
        .fileImporter(isPresented: $isPicking, allowedContentTypes: types) { result in
            if case .success(let url) = result { model.open(file: url) }
        }
        .problemAlert($problem)
    }

    private func putBack(_ before: SettingsBefore, _ desk: FileDesk) -> String {
        let quieter = desk.old.map(model.quieter) ?? QuieterFile()
        let names = (quieter.ways + quieter.later.flatMap(\.ways)).map(Words.name)
        let followers = desk.old.map { old in Words.followersToo(areOn: old.alerts.on) }
        return [
            String(
                localized:
                    "Alerts, ranges, the graph and the sensor's reminders are again as on \(Clock.dateTime(before.at)), and what you changed since goes."
            ),
            quieter.asked.map { Words.file($0).map { "\($0.title). \($0.text)" }.joined(separator: "\n") },
            names.isEmpty
                ? nil : String(localized: "Quieter then: \(Set(names).sorted().formatted(.list(type: .and)))."),
            desk.old.map(model.reachesFollowers) == true ? followers.map { "\($0.title). \($0.text)" } : nil,
        ]
        .compactMap(\.self).joined(separator: "\n\n")
    }

    private func pick(_ new: [UTType]) {
        types = new
        isPicking = true
    }

    private func done(_ work: @escaping () async -> Answer) {
        Task { if case .failure(let why) = await work() { problem = Problem(doing: .settings, why: why) } }
    }

}

/// One import: what it brought, and the way to take it out again.
private struct ImportedView: View {
    let one: KeptImport
    @Environment(\.dismiss) private var dismiss
    @State private var goes: KeptImport?

    var body: some View {
        List {
            Section {
                LabeledContent("Imported", value: Clock.dateTime(one.at))
                ImportAmounts(one: one)
            }
            ImportLeftOut(one: one)
            Section {
                Button("Delete Import", role: .destructive) { goes = one }
                    .deletesImport($goes) { dismiss() }
            }
        }
        .navigationTitle(FileWords.title(one.source))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// Asks before an import goes.
private struct DeletesImport: ViewModifier {
    @Binding var goes: KeptImport?
    let gone: () -> Void
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    func body(content: Content) -> some View {
        content
            .confirmationDialog(
                "Delete what this import added?",
                isPresented: Binding(get: { goes != nil }, set: { if !$0 { goes = nil } }), titleVisibility: .visible,
                presenting: goes
            ) { one in
                Button("Delete", role: .destructive) {
                    Task {
                        switch await model.fileDesk?.remove(one.id) {
                        case .failure(let why): problem = Problem(doing: .settings, why: why)
                        case .success, nil: gone()
                        }
                    }
                }
                Button("Cancel", role: .cancel) {}
            } message: { _ in
                Text("What you changed in its treatments goes too. The file can be imported again.")
            }
            .problemAlert($problem)
    }
}

extension Greyed {
    /// Nobody's glucose is here yet: a request to follow waits for its answer.
    static func noReadings(_ model: AppModel) -> Greyed? { .unless(model.glucose.history != nil, "No readings yet") }
}

extension View {
    fileprivate func deletesImport(_ goes: Binding<KeptImport?>, gone: @escaping () -> Void = {}) -> some View {
        modifier(DeletesImport(goes: goes, gone: gone))
    }
}

/// One import: where it came from, the days it covers, how much it added.
private struct ImportRow: View {
    let one: KeptImport

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(FileWords.title(one.source))
            if one.byItself != nil { Text(.history("Came by itself")).font(.subheadline) }
            if let days = FileWords.days(one) { Text(days).font(.subheadline) }
            Text(FileWords.amounts(one)).font(.subheadline).foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .combine)
    }
}

/// *Export Settings*: the file is written when the page shows, so that the share sheet opens at once.
private struct SettingsExportRow: View {
    let desk: FileDesk
    @State private var file: URL?
    @State private var hasFailed = false

    var body: some View {
        Group {
            if hasFailed {
                Text("Couldn't write the file. Is there room on this iPhone?")
            } else if let file {
                ShareLink(item: file) { Label("Export Settings", systemImage: "square.and.arrow.up") }
            } else {
                Label("Export Settings", systemImage: "square.and.arrow.up").foregroundStyle(.secondary)
            }
        }
        .task(id: desk.settings) {
            file = try? await desk.writeSettings()
            hasFailed = file == nil && !Task.isCancelled
        }
    }
}

/// *Export Data*: a period, what the file has, and where it goes.
struct ExportView: View {
    let desk: FileDesk
    @Environment(AppModel.self) private var model
    @State private var period = GlucoseCsv.Period.d14
    @State private var made: FileDesk.Export?
    @State private var done = 0.0
    @State private var hasFailed = false
    /// Nobody's readings are here any more: there is nothing to write.
    @State private var hasNone = false
    @State private var isSaving = false
    @State private var isSaved = false
    @Environment(\.dynamicTypeSize) private var size

    private var periods: some View {
        Picker("Period", selection: $period) {
            ForEach(GlucoseCsv.Period.offered(sensor: FileDesk.sensor(model.sensor)), id: \.self) {
                Text(FileWords.title($0)).tag($0)
            }
        }
    }

    var body: some View {
        List {
            Section {
                // in a menu's one line the largest text would be cut
                if size.isAccessibilitySize { periods.pickerStyle(.inline).labelsHidden() } else { periods }
            } header: {
                if size.isAccessibilitySize { Text("Period") }
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    Text(
                        "A spreadsheet file (CSV) in LibreView's format, for your clinic, Tidepool or another Sukrara: a row every 5 minutes, with insulin, carbs and notes. It has no name in it, and whoever gets it can read it."
                    )
                    if model.glucose.whose == .theirs {
                        Text(.history("Only what this iPhone has received: it is their data, not yours."))
                    }
                }
            }
            Section("In the File") {
                if let made {
                    LabeledContent("Readings", value: FileWords.count(made.readings))
                    LabeledContent("Treatments", value: FileWords.count(made.treatments))
                } else if hasNone {
                    Text("No readings yet")
                } else if hasFailed {
                    Text("Couldn't write the file. Is there room on this iPhone?")
                } else {
                    ProgressView(value: done) { Text("Writing the file…") }
                }
            }
            Section {
                if let made {
                    ShareLink(item: made.file) { Label("Share", systemImage: "square.and.arrow.up") }
                    Button(isSaved ? "Saved" : "Save to Files", systemImage: isSaved ? "checkmark" : "folder") {
                        isSaving = true
                    }
                } else {
                    Label("Share", systemImage: "square.and.arrow.up").foregroundStyle(.secondary)
                    Label("Save to Files", systemImage: "folder").foregroundStyle(.secondary)
                }
            }
        }
        .navigationTitle("Export Data")
        .navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.success, trigger: isSaved) { $1 }
        // another period, or leaving the page, stops the one being written
        .task(id: period) {
            (made, done, hasFailed, hasNone, isSaved) = (nil, 0, false, false, false)
            do {
                made = try await desk.export(period) { now in Task { @MainActor in done = max(done, now) } }
            } catch is CancellationError {
            } catch ImportRefusal.noSource { hasNone = true } catch { hasFailed = true }
        }
        .fileExporter(
            isPresented: $isSaving, item: made.map { WrittenFile(url: $0.file) }, contentTypes: [.commaSeparatedText],
            defaultFilename: made?.file.lastPathComponent
        ) { if case .success = $0 { isSaved = true } }
    }
}

private struct WrittenFile: Transferable {
    let url: URL
    static var transferRepresentation: some TransferRepresentation {
        // without a name of its own iOS's exporter ends the app, whatever `defaultFilename` says (seen on iOS 27)
        FileRepresentation(exportedContentType: .commaSeparatedText) { SentTransferredFile($0.url) }
            .suggestedFileName { $0.url.lastPathComponent }
    }
}
