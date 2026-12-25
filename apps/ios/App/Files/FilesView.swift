// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI
import UniformTypeIdentifiers

/// A file to read: its sheet is one per file.
struct OpenedFile: Identifiable {
    let id = UUID()
    let url: URL
}

/// Settings › Import and Export: the history and the settings as files, in and out, and what was imported.
struct FilesView: View {
    @Environment(AppModel.self) private var model
    @State private var isPicking = false
    @State private var types: [UTType] = []
    @State private var picked: OpenedFile?
    @State private var goes: KeptImport?
    @State private var asksBack = false
    @State private var problem: Problem?

    var body: some View {
        List {
            if let desk = model.fileDesk {
                Section {
                    Button("Import History", systemImage: "square.and.arrow.down") {
                        pick([.commaSeparatedText, .plainText])
                    }
                    .greyed(why(desk.refusal))
                    NavigationLink {
                        ExportView(desk: desk)
                    } label: {
                        Label("Export Data", systemImage: "square.and.arrow.up")
                    }
                } header: {
                    Text("History")
                } footer: {
                    Text(
                        "Imports LibreView's file (Download glucose data) and what Sukrara exports on any device. You see what is new before anything is added."
                    )
                }
                Section {
                    Button("Import Settings", systemImage: "square.and.arrow.down") { pick([.json, .plainText]) }
                    SettingsExportRow(desk: desk)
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
                            Text(
                                "Alerts, ranges, the graph and the sensor's reminders are again as on \(Clock.dateTime(before.at)). What you changed since goes."
                            )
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
                            ImportRow(one: one)
                                .swipeActions { delete(one) }
                                .contextMenu { delete(one) }
                        }
                    }
                }
            }
        }
        .navigationTitle("Import and Export")
        .navigationBarTitleDisplayMode(.inline)
        .task { await model.fileDesk?.look() }
        .fileImporter(isPresented: $isPicking, allowedContentTypes: types) { result in
            if case .success(let url) = result { picked = OpenedFile(url: url) }
        }
        .sheet(item: $picked) { ImportSheet(file: $0.url) }
        .confirmationDialog(
            "Delete what this import added?",
            isPresented: Binding(get: { goes != nil }, set: { if !$0 { goes = nil } }), titleVisibility: .visible,
            presenting: goes
        ) { one in
            Button("Delete", role: .destructive) { done { await model.fileDesk?.remove(one.id) ?? .success(()) } }
            Button("Cancel", role: .cancel) {}
        } message: { _ in
            Text("What you changed in its treatments goes too. The file can be imported again.")
        }
        .problemAlert($problem)
    }

    private func pick(_ new: [UTType]) {
        types = new
        isPicking = true
    }

    private func done(_ work: @escaping () async -> Answer) {
        Task { if case .failure(let why) = await work() { problem = Problem(doing: .settings, why: why) } }
    }

    // not `.destructive`: the list would take the row away before the question is answered
    private func delete(_ one: KeptImport) -> some View {
        Button("Delete", systemImage: "trash") { goes = one }.tint(.red)
    }

    private func why(_ refusal: ImportRefusal?) -> Greyed? {
        switch refusal {
        case .theirs: .unless(false, "Their history comes from them")
        case .noSource: .unless(false, "Choose where the glucose comes from first")
        default: nil
        }
    }
}

/// One import: where it came from, the days it covers, how much it added.
private struct ImportRow: View {
    let one: KeptImport

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(FileWords.title(one.source))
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
    @State private var isSaving = false
    @State private var isSaved = false

    var body: some View {
        List {
            Section {
                Picker("Period", selection: $period) {
                    ForEach(GlucoseCsv.Period.offered(sensor: FileDesk.sensor(model.sensor)), id: \.self) {
                        Text(FileWords.title($0)).tag($0)
                    }
                }
            } footer: {
                Text(
                    "A spreadsheet file (CSV) in LibreView's format, for your clinic, Tidepool or another Sukrara: a row every 5 minutes, with insulin, carbs and notes. It has no name in it, and whoever gets it can read it."
                )
            }
            Section("In the File") {
                if let made {
                    LabeledContent("Readings", value: made.readings.formatted())
                    LabeledContent("Treatments", value: made.treatments.formatted())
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
            (made, done, hasFailed, isSaved) = (nil, 0, false, false)
            do {
                made = try await desk.export(period) { now in Task { @MainActor in done = max(done, now) } }
            } catch is CancellationError {} catch { hasFailed = true }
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
        FileRepresentation(exportedContentType: .commaSeparatedText) { SentTransferredFile($0.url) }
    }
}
