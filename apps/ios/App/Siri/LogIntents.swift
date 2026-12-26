// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents
import SukraraCore
import SwiftUI

// `log` and `undo_last` of contracts/assistants/actions.json for Siri, Shortcuts, the Action button and Spotlight: their names,
// options and limits (`SiriTextsTests`). They run with the iPhone locked, as an alert's text field does; every one is asked
// about first. `correct_last` waits for the rules (a correction logs nothing yet).

struct LogTreatmentIntent: AppIntent {
    static let title = LocalizedStringResource("Log a treatment", table: "Siri")
    static let description = IntentDescription(
        LocalizedStringResource(
            "Saves insulin or carbs you took, once you have said yes. With nothing filled in it asks what you took.",
            table: "Siri"))
    static let authenticationPolicy = IntentAuthenticationPolicy.alwaysAllowed

    /// One sentence: Siri can't take two amounts in a phrase.
    @Parameter(
        title: LocalizedStringResource("What you took", table: "Siri"),
        requestValueDialog: IntentDialog(LocalizedStringResource("What did you take?", table: "Siri")))
    var sentence: String?
    @Parameter(
        title: LocalizedStringResource("Rapid insulin", table: "Siri"), controlStyle: .field, inclusiveRange: (0.1, 100)
    )
    var rapid: Double?
    @Parameter(
        title: LocalizedStringResource("Long-acting insulin", table: "Siri"), controlStyle: .field,
        inclusiveRange: (0.1, 100))
    var long: Double?
    @Parameter(title: LocalizedStringResource("Carbs", table: "Siri"), controlStyle: .field, inclusiveRange: (1, 500))
    var carbs: Double?
    @Parameter(
        title: LocalizedStringResource("Minutes ago", table: "Siri"), default: 0, controlStyle: .field,
        inclusiveRange: (0, 720))
    var minutesAgo: Int

    static var parameterSummary: some ParameterSummary {
        Summary("Log \(\.$rapid) of rapid, \(\.$long) of long-acting insulin, \(\.$carbs) of carbs", table: "Siri") {
            \.$sentence
            \.$minutesAgo
        }
    }

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog & ShowsSnippetIntent {
        guard let quick = QuickDoor.quick else { throw NotDone(QuickWords.notSaved) }
        if let why = await quick.refusal() { throw NotDone(why) }
        let doses = try await doses(quick)
        let now = Int64(Date.now.timeIntervalSince1970)
        let quiets = quick.quiets(doses)
        try await requestConfirmation(
            actionName: .custom(
                acceptLabel: LocalizedStringResource("Save", table: "Siri"),
                acceptAlternatives: [LocalizedStringResource("Yes, save it", table: "Siri")],
                denyLabel: LocalizedStringResource("Don't Save", table: "Siri"),
                denyAlternatives: [LocalizedStringResource("No, don't save it", table: "Siri")]),
            dialog: "\(QuickWords.askAloud(doses, now: now))"
        ) {
            DosesView(entries: doses.map(\.entry), line: quiets)
        }
        switch await quick.save(doses) {
        case .success(let change):
            return .result(
                dialog: "\(QuickWords.savedAloud(change.entries, quiets: quiets))",
                snippetIntent: LoggedIntent(ids: change.entries.map(\.id), line: quiets))
        case .failure(let failure): throw NotDone(Words.title(failure.problem) + ". " + Words.text(failure.problem))
        }
    }

    @MainActor private func doses(_ quick: QuickLog) async throws -> [Dose] {
        if rapid != nil || long != nil || carbs != nil {
            guard let doses = quick.doses(rapid: rapid, long: long, carbs: carbs, minutesAgo: minutesAgo) else {
                throw NotDone(QuickWords.amountNotPossible)
            }
            return doses
        }
        var said = if let sentence { sentence } else { try await $sentence.requestValue() }
        // asked again as often as it isn't understood: the person ends it, as every question of Siri's
        while true {
            switch quick.read(said, in: languages) {
            case .understood(let doses): return doses
            case .unclear(let why): said = try await $sentence.requestValue("\(QuickWords.why(why))")
            }
        }
    }

    /// The one Siri listened in first.
    @MainActor private var languages: [String] {
        var all = QuickLog.languages()
        if #available(iOS 27, *), let heard = systemContext.locale.language.languageCode?.identifier,
            TreatmentSentence.languages.contains(heard)
        {
            all.removeAll { $0 == heard }
            all.insert(heard, at: 0)
        }
        return all
    }
}

struct UndoLastIntent: AppIntent {
    static let title = LocalizedStringResource("Undo the last treatment", table: "Siri")
    static let description = IntentDescription(
        LocalizedStringResource(
            "Takes back what was last logged with Siri, a shortcut or an alert's text field.", table: "Siri"))
    static let authenticationPolicy = IntentAuthenticationPolicy.alwaysAllowed

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
        switch await QuickDoor.quick?.undoLast() {
        case .done(let entries): return .result(dialog: "\(QuickWords.undoneAloud(entries))")
        case .nothing, nil: throw NotDone(QuickWords.nothingToUndo)
        case .failed(let problem): throw NotDone(Words.title(problem) + ". " + Words.text(problem))
        }
    }
}

/// What was saved, with *Undo*: iOS draws it again after the press, and then it says so.
struct LoggedIntent: SnippetIntent {
    static let title = LocalizedStringResource("Log a treatment", table: "Siri")
    static let isDiscoverable = false
    static let authenticationPolicy = IntentAuthenticationPolicy.alwaysAllowed

    @Parameter(title: LocalizedStringResource("Log a treatment", table: "Siri")) var ids: [String]
    @Parameter(title: LocalizedStringResource("Log a treatment", table: "Siri")) var line: String?

    init() {}
    init(ids: [String], line: String?) { (self.ids, self.line) = (ids, line) }

    @MainActor func perform() async throws -> some IntentResult & ShowsSnippetView {
        let entries = QuickDoor.quick?.entries(ids) ?? []
        return .result(view: LoggedView(entries: entries, line: line))
    }
}

/// It wasn't done, and why: Siri says it, Shortcuts stops there.
nonisolated struct NotDone: Error, CustomLocalizedStringResourceConvertible {
    let why: String
    init(_ why: String) { self.why = why }
    var localizedStringResource: LocalizedStringResource { "\(why)" }
}

/// Kind, amount and unit, large: what the yes is about.
struct DosesView: View {
    let entries: [Treatment]
    /// What goes quiet with it.
    let line: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            ForEach(entries, id: \.id) { entry in
                HStack(alignment: .firstTextBaseline, spacing: 10) {
                    KindMark(kind: entry.k)
                    Text(verbatim: Words.treatment(entry)).font(.title3.weight(.semibold))
                    Spacer(minLength: 8)
                    Text(verbatim: Words.time(entry.t)).font(.subheadline).foregroundStyle(.secondary)
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(Text(verbatim: "\(QuickWords.spoken(entry)), \(Words.time(entry.t))"))
            }
            if let line { Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding()
    }
}

struct LoggedView: View {
    let entries: [Treatment]
    let line: String?

    var body: some View {
        if entries.isEmpty {
            Label {
                Text("Undone", tableName: "Siri")
            } icon: {
                Image(systemName: "arrow.uturn.backward")
            }
            .font(.title3.weight(.semibold))
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding()
        } else {
            VStack(alignment: .leading, spacing: 0) {
                DosesView(entries: entries, line: line)
                Button(intent: UndoLastIntent()) { Text("Undo", tableName: "Siri").frame(maxWidth: .infinity) }
                    .buttonStyle(.bordered)
                    .padding([.horizontal, .bottom])
            }
        }
    }
}
