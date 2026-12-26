// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// Shows the file on its way in (`FileDesk.incoming`) over the page or sheet it is on: what is half typed under it
/// stays. On the app's page and on every sheet of the app; the uppermost shows it.
struct TakesFiles: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var size
    @State private var place = UUID()
    @State private var shown: ImportRun?

    private var isUppermost: Bool { model.fileDesk?.places.last == place }
    private var wanted: ImportRun? { isUppermost ? model.shownFile : nil }

    func body(content: Content) -> some View {
        content
            .onAppear { model.fileDesk?.places.append(place) }
            .onDisappear { model.fileDesk?.places.removeAll { $0 == place } }
            .task(id: wanted?.id) {
                // another file took its place, or an alert came: that sheet goes at once
                if shown?.id != wanted?.id { shown = nil }
                // SwiftUI forgets a sheet that comes while one of iOS's own is up (to share, to choose a file, a
                // question)
                while wanted != nil, Self.sheetsUp >= model.fileDesk?.places.count ?? 0 {
                    try? await Task.sleep(for: .milliseconds(200))
                    if Task.isCancelled { return }
                }
                shown = wanted
            }
            .sheet(
                item: Binding(
                    get: { shown },
                    set: {
                        // swiped away
                        if $0 == nil, let shown, shown.id == wanted?.id { model.fileDesk?.close() }
                        shown = $0
                    })
            ) { run in
                NavigationStack { ImportPage(run: run).navigationBarTitleDisplayMode(.inline) }
                    // the largest text: half a sheet would hold one alert of three
                    .presentationDetents(size.isAccessibilitySize ? [.large] : [.medium, .large])
                    // not the glass of a half sheet: the page under it would show between these words
                    .presentationBackground(Color(uiColor: .systemGroupedBackground))
                    .id(run.id)
            }
    }

    /// What lies over the app's page, iOS's own too.
    private static var sheetsUp: Int {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        var top = scenes.compactMap(\.keyWindow).first?.rootViewController
        var count = 0
        while let next = top?.presentedViewController { (top, count) = (next, count + 1) }
        return count
    }
}

extension View {
    func takesFiles() -> some View { modifier(TakesFiles()) }
}

/// A file that waits because an alert rings, or something was tapped outside the app: wherever the app may be then, and
/// where files are imported.
struct WaitingFile: View {
    /// On a white page the group is grey, as home's others; else a list's own.
    var isOnWhite = false
    @Environment(AppModel.self) private var model

    var body: some View {
        if let desk = model.fileDesk, let run = desk.waiting {
            Section {
                WaitingFileBlock(run: run, desk: desk)
                    .listRowInsets(WaitingFileBlock.insets)
                    .listRowBackground(isOnWhite ? Color.group : nil)
            }
        }
    }
}

private struct WaitingFileBlock: View {
    let run: ImportRun
    let desk: FileDesk

    static let insets = EdgeInsets(top: 14, leading: 16, bottom: 16, trailing: 16)

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                Image(systemName: "doc").font(.title3).foregroundStyle(.tint).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("A file is waiting").font(.headline).accessibilityAddTraits(.isHeader)
                    Text(verbatim: run.name).font(.subheadline).foregroundStyle(.secondary)
                }
            }
            ButtonPair {
                Button {
                    desk.close()
                } label: {
                    WideLabel("Don't Import")
                }.blockButton()
                Button {
                    desk.show()
                } label: {
                    WideLabel("Show")
                }.blockButton()
            }
        }
    }
}

/// The same on a page that is no list, which scrolls here: under it, or with the largest text after it, for there it would
/// lie over half of the page.
private struct WaitingFileBelow: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var size

    func body(content: Content) -> some View {
        ScrollView {
            VStack(spacing: 32) {
                content
                if size.isAccessibilitySize { block }
            }
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .safeAreaInset(edge: .bottom) { if !size.isAccessibilitySize { block } }
    }

    @ViewBuilder private var block: some View {
        if let desk = model.fileDesk, let run = desk.waiting {
            WaitingFileBlock(run: run, desk: desk)
                .padding(WaitingFileBlock.insets)
                .background(Color.group, in: .rect(cornerRadius: 26))
                .padding(.horizontal, 16)
                .padding(.bottom, 8)
        }
    }
}

extension View {
    /// Makes the page scroll, and shows below what waits (`WaitingFile`).
    func scrollsOverWaitingFile() -> some View { modifier(WaitingFileBelow()) }
}

/// What an import adds, or added.
struct ImportAmounts: View {
    let one: KeptImport

    var body: some View {
        if let days = FileWords.days(one) { LabeledContent("Days", value: days) }
        LabeledContent("New Readings", value: FileWords.count(one.readings))
        LabeledContent("New Treatments", value: FileWords.count(one.entries))
        if one.hasPump == true {
            LabeledContent {
                Text(.history("Included"))
            } label: {
                Text(.history("The Pump's Own History"))
            }
        }
    }
}

/// What of the file isn't added, and why.
struct ImportLeftOut: View {
    let one: KeptImport

    var body: some View {
        if one.alreadyHere + one.skipped + one.tooNew + (one.noClock ?? 0) > 0 {
            Section("Left Out") {
                if one.alreadyHere > 0 { LabeledContent("Here Already", value: FileWords.count(one.alreadyHere)) }
                if one.tooNew > 0 {
                    LabeledContent("From the Last 15 Minutes or Later", value: FileWords.count(one.tooNew))
                }
                if one.skipped > 0 { LabeledContent("Fingersticks and Others", value: FileWords.count(one.skipped)) }
                if let noClock = one.noClock {
                    LabeledContent {
                        Text(verbatim: FileWords.count(noClock))
                    } label: {
                        Text(.history("From a Pump Whose Clock Isn't Known"))
                    }
                }
            }
        }
    }
}

private struct ImportPage: View {
    @Bindable var run: ImportRun
    @Environment(AppModel.self) private var model

    var body: some View {
        content
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    switch run.stage {
                    case .asks(let one) where !one.isEmpty: cancel
                    case .asksSettings(let found) where found.count > 0: cancel
                    case .asks, .asksSettings, .refused: Button(role: .close) { close() }
                    default: EmptyView()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    switch run.stage {
                    case .asks(let one) where !one.isEmpty:
                        Button("Add", role: .confirm) { Task { await run.add() } }.tint(.prominent)
                    case .asksSettings(let found) where found.count > 0:
                        Button(role: .confirm) {
                            Task { await run.takeSettings() }
                        } label: {
                            if run.isStandard { Text(.history("Reset")) } else { Text("Use") }
                        }
                        .tint(.prominent)
                    case .added, .tookSettings:
                        Button(role: .confirm) { close() }.tint(.prominent).accessibilityLabel("Done")
                    case .asks, .asksSettings, .refused, .reading, .over: EmptyView()
                    }
                }
            }
            .onChange(of: run.stage) { if run.stage == .over { close() } }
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

    private var cancel: some View { Button(role: .cancel) { close() } }

    private func close() { model.fileDesk?.close() }

    @ViewBuilder private var content: some View {
        switch run.stage {
        case .reading(let done, let reached):
            VStack(spacing: 20) {
                if run.source == nil {
                    ProgressView(value: done ?? 0) { Text("Reading the file…") }
                } else {
                    ProgressView(value: done) {
                        Text(.history("Asking \(run.name)…"))
                    } currentValueLabel: {
                        if let reached {
                            Text(.history("Back to \(reached.formatted(date: .abbreviated, time: .omitted))"))
                        }
                    }
                    .progressViewStyle(.linear)
                }
                // an account's: what came until then is asked about
                Button("Stop", role: .cancel) { if run.source == nil { close() } else { run.enough() } }
                    .buttonStyle(.bordered)
            }
            .padding(32)
            .frame(maxHeight: .infinity)
        case .asks(let one): preview(one)
        case .added(let one): done("Added", FileWords.amounts(one))
        case .asksSettings(let found): settings(found)
        case .tookSettings(let filed): took(filed)
        case .refused(let why):
            let words = FileWords.refusal(why)
            ContentUnavailableView(
                words.title, systemImage: run.source == nil ? "doc.badge.ellipsis" : "exclamationmark.icloud",
                description: Text(words.text))
        case .over: Color.clear
        }
    }

    private func preview(_ one: KeptImport) -> some View {
        List {
            if one.isEmpty {
                Section {
                    if one.noClock == nil {
                        Text("Nothing new: everything in it is here already.")
                    } else {
                        Text(
                            .history(
                                "Nothing was added: Sukrara can't tell what time the pump's clock showed, and guessing could add everything twice. Import a file that reaches until today."
                            ))
                    }
                }
            } else {
                if one.isPart == true {
                    Section {
                        Label {
                            Text(
                                .history(
                                    "Not everything came. Add this, and import again later for the rest: nothing is added twice."
                                ))
                        } icon: {
                            Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.caution)
                        }
                    }
                }
                Section {
                    ImportAmounts(one: one)
                } footer: {
                    Text(
                        "They show in the graph, the report and the export, and never set off or stop an alert. In Settings › Import and Export you can take them out again."
                    )
                }
            }
            ImportLeftOut(one: one)
        }
        .navigationTitle(FileWords.title(one.source))
    }

    private func settings(_ found: SettingsFile.Found) -> some View {
        List {
            let quieter = model.quieter(with: found.settings)
            // first of all, and not under a list of alerts that a half sheet cuts
            QuieterRows(what: quieter, unit: found.settings.look.unit)
            if model.reachesFollowers(found.settings) {
                Section {
                    Label {
                        let words = Words.followersToo(areOn: found.settings.alerts.on)
                        Text(verbatim: words.title)
                        Text(verbatim: words.text)
                    } icon: {
                        Image(systemName: "person.2")
                    }
                }
            }
            if found.count == 0 { Section { Text("Nothing in this file is for this iPhone.") } }
            if let desk = model.fileDesk, found.count + found.unused > 0 { FiledRows(filed: desk.filed(found)) }
            if found.hasAlerts {
                Section {
                    let now = model.fileDesk?.settings ?? found.settings
                    let alerts = FiledAlert.all(now.alerts, to: found.settings.alerts, found.settings.look.unit)
                    ForEach(alerts.prefix(AlertKind.asListed.count), content: change)
                    let night = [now, found.settings].map { Words.night($0.alerts.night, until: nil) }
                    change(
                        FiledAlert(
                            name: String(localized: "Night Alerts"), then: night[1],
                            now: night[0] == night[1] ? nil : night[0]))
                    ForEach(alerts.dropFirst(AlertKind.asListed.count), content: change)
                } header: {
                    if run.isStandard { Text(.history("The Standard Alerts")) } else { Text("Alerts from the File") }
                } footer: {
                    if quieter.isByTheirs {
                        Text(
                            "This iPhone goes on with their levels, repeats and night, and these wait. How an alert rings here, and all of No Readings, is the file's from then on."
                        )
                    } else if found.settings.alerts.on {
                        Text("Look at them before you use them: from then on this iPhone rings by these.")
                    }
                }
            }
        }
        .navigationTitle(run.isStandard ? Text(.history("Standard Settings")) : Text("Settings File"))
    }

    /// What was done, setting by setting, and the way back.
    private func took(_ filed: FiledSettings) -> some View {
        List {
            Section {
                Label {
                    Text("Settings in Use").font(.headline)
                } icon: {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                }
                Button("Undo", systemImage: "arrow.uturn.backward") { Task { await run.undo() } }
            } footer: {
                Text(.history("For 30 days you can put them back in Settings › Import and Export too."))
            }
            FiledRows(filed: filed, isDone: true)
        }
    }

    /// An alert as in the file, and how it is now where that is something else.
    private func change(_ alert: FiledAlert) -> some View {
        LabeledContent {
            Text(verbatim: alert.then).foregroundStyle(alert.now == nil ? .secondary : .primary)
        } label: {
            Text(verbatim: alert.name)
            if let now = alert.now { Text("Now: \(now)") }
        }
    }

    private func done(_ title: LocalizedStringKey, _ text: String) -> some View {
        ContentUnavailableView {
            Label {
                Text(title)
            } icon: {
                Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
            }
        } description: {
            Text(text)
        } actions: {
            Button("Undo", systemImage: "arrow.uturn.backward") { Task { await run.undo() } }.buttonStyle(.bordered)
        }
    }
}

/// All that gets quieter then, the worst of it in words first.
private struct QuieterRows: View {
    let what: QuieterFile
    let unit: GlucoseUnit

    var body: some View {
        if what.asked != nil || !what.ways.isEmpty {
            Section {
                // one for each alert, by its name: read before *Use*, which a half sheet shows too
                ForEach(what.asked.map(Words.file) ?? [], id: \.title) { line in
                    Label {
                        Text(verbatim: line.title).fontWeight(.semibold)
                        Text(verbatim: line.text)
                    } icon: {
                        Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.low)
                    }
                }
                rows(what.ways)
            } header: {
                Text("Quieter with These Settings")
            }
        }
        ForEach(what.later, id: \.when) { later in
            Section {
                rows(later.ways)
            } header: {
                if later == what.later.first { Text("Quieter Later") }
            } footer: {
                Text(verbatim: Words.when(later.when, inTheirs: what.isByTheirs))
            }
        }
    }

    private func rows(_ ways: [QuieterWay]) -> some View {
        ForEach(ways, id: \.self) { way in
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: Words.name(way)).fontWeight(.semibold)
                let change = Words.change(way, unit)
                Group {
                    Text(verbatim: change.then)
                    if let now = change.now { Text("Now: \(now)").foregroundStyle(.secondary) }
                }
                .font(.subheadline)
            }
            .accessibilityElement(children: .combine)
        }
    }
}
