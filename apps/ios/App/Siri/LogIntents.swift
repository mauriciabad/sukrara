// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents
import Foundation
import SukraraCore
import SwiftUI

// `log` and `undo_last` of contracts/assistants/actions.json for Siri, Shortcuts, the Action button and Spotlight: their names,
// options and limits (`SiriTextsTests`). They run with the iPhone locked, as an alert's text field does; every one is asked
// about first. Each amount is a field of its own that names its kind: nothing here reads a sentence (`QuickLog.readsSentences`), and
// `correct_last` isn't here for the same reason.

struct LogTreatmentIntent: AppIntent {
    static let title = LocalizedStringResource("Log a treatment", table: "Siri")
    static let description = IntentDescription(
        LocalizedStringResource(
            "Saves insulin or carbs you took, once you have said yes. With nothing filled in it asks which and how much.",
            table: "Siri"))
    static let authenticationPolicy = IntentAuthenticationPolicy.alwaysAllowed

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
    /// What a phrase names, *Log carbs in Sukrara*: then Siri asks for that amount. In Shortcuts each kind has its field instead, so the
    /// summary leaves it out.
    @Parameter(
        title: LocalizedStringResource("Kind", table: "Siri"),
        requestValueDialog: IntentDialog(LocalizedStringResource("What did you take?", table: "Siri")))
    var kind: SiriKind?

    static var parameterSummary: some ParameterSummary {
        Summary("Log \(\.$rapid) of rapid, \(\.$long) of long-acting insulin, \(\.$carbs) of carbs", table: "Siri") {
            \.$minutesAgo
        }
    }

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog & ShowsSnippetIntent {
        guard let quick = QuickDoor.quick else { throw NotDone(QuickWords.notSaved) }
        if let why = await quick.refusal() { throw NotDone(why) }
        let doses = try await doses(quick)
        let change = try await saved(doses, quick)
        let quiets = quick.quiets(doses)
        return .result(
            dialog: "\(QuickWords.savedAloud(change.entries, isSent: quick.isSent, quiets: quiets))",
            snippetIntent: LoggedIntent(
                change.entries, line: [quick.whose, quiets].compactMap(\.self).joined(separator: "\n")))
    }

    /// Asks, and saves what was said yes to.
    @MainActor private func saved(_ doses: [Dose], _ quick: QuickLog) async throws -> LogChange {
        while true {
            let question = quick.question(doses)
            let words = QuickWords.askAloud(
                doses, whose: quick.whose, pens: quick.pens(doses, aloud: true),
                now: Int64(PhoneClock().now.timeIntervalSince1970))
            let line = (quick.pens(doses) + [quick.quiets(doses)].compactMap(\.self)).joined(separator: "\n")
            let shown = DosesView(entries: doses.map(\.entry), whose: quick.whose, line: line)
            try await requestConfirmation(
                actionName: .custom(
                    acceptLabel: LocalizedStringResource("Save", table: "Siri"),
                    acceptAlternatives: [LocalizedStringResource("Yes, save it", table: "Siri")],
                    denyLabel: LocalizedStringResource("Don't Save", table: "Siri"),
                    denyAlternatives: [LocalizedStringResource("No, don't save it", table: "Siri")]),
                dialog: "\(words)"
            ) { @Sendable in shown }
            switch await quick.save(question) {
            case .success(let change): return change
            // asked again, with that dose named
            case .failure(.newPen): continue
            case .failure(.waits): throw NotDone(QuickWords.waitsAloud(doses.map(\.entry)))
            case .failure(.anotherLog): throw NotDone(QuickWords.notSaved + ". " + QuickWords.anotherLog)
            case .failure(.problem(let problem)): throw NotDone(Words.title(problem) + ". " + Words.text(problem))
            }
        }
    }

    @MainActor private func doses(_ quick: QuickLog) async throws -> [Dose] {
        var (rapid, long, carbs) = (rapid, long, carbs)
        if rapid == nil, long == nil, carbs == nil {
            let asked = if let kind { kind } else { try await $kind.requestValue() }
            // Siri reads the number, within the field's limits
            switch asked {
            case .rapid: rapid = try await $rapid.requestValue("\(QuickWords.howMuch(.rapid))")
            case .long: long = try await $long.requestValue("\(QuickWords.howMuch(.long))")
            case .carbs: carbs = try await $carbs.requestValue("\(QuickWords.howMuch(.carbs))")
            }
        }
        guard let doses = quick.doses(rapid: rapid, long: long, carbs: carbs, minutesAgo: minutesAgo) else {
            throw NotDone(QuickWords.amountNotPossible)
        }
        return doses
    }
}

/// What can be logged by its name. Of this module: Xcode reads a choice only from the one that has the action.
enum SiriKind: String, AppEnum {
    case rapid, long, carbs

    static let typeDisplayRepresentation = TypeDisplayRepresentation(
        name: LocalizedStringResource("Kind", table: "Siri"))
    static let caseDisplayRepresentations: [SiriKind: DisplayRepresentation] = [
        .rapid: DisplayRepresentation(title: LocalizedStringResource("Rapid insulin", table: "Siri")),
        .long: DisplayRepresentation(title: LocalizedStringResource("Long-acting insulin", table: "Siri")),
        .carbs: DisplayRepresentation(title: LocalizedStringResource("Carbs", table: "Siri")),
    ]
}

/// A locked iPhone asks for Face ID or the code: whoever holds it may not take insulin out of the log.
struct UndoLastIntent: AppIntent {
    static let title = LocalizedStringResource("Undo the last treatment", table: "Siri")
    static let description = IntentDescription(
        LocalizedStringResource(
            "Takes back what was last logged with Siri, a shortcut or an alert's text field.", table: "Siri"))
    static let authenticationPolicy = IntentAuthenticationPolicy.requiresAuthentication
    static let supportedModes: IntentModes = [.background, .foreground(.dynamic)]

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
        guard let quick = QuickDoor.quick else { throw NotDone(QuickWords.nothingToUndo) }
        switch await quick.undoLast() {
        case .done(let entries): return .result(dialog: "\(QuickWords.undoneAloud(entries))")
        case .nothing: throw NotDone(QuickWords.nothingToUndo)
        case .changed(let now):
            // it stays as it is; where it can be changed is opened once the person says so
            let words = QuickWords.notUndone + ". " + QuickWords.changedSince(now)
            try await continueInForeground("\(words)")
            quick.open(now[0])
            return .result(dialog: "\(words)")
        case .notYet: throw NotDone(QuickWords.notUndone + ". " + QuickWords.stillStarting)
        case .failed(let problem): throw NotDone(Words.title(problem) + ". " + Words.text(problem))
        }
    }
}

/// *Undo* under Siri's answer: exactly what stands there.
struct UndoShownIntent: AppIntent {
    static let title = LocalizedStringResource("Undo", table: "Siri")
    static let isDiscoverable = false
    static let authenticationPolicy = IntentAuthenticationPolicy.requiresAuthentication

    @Parameter(title: LocalizedStringResource("Undo", table: "Siri")) var saved: String

    init() {}
    init(_ saved: String) { self.saved = saved }

    /// What became of it is on the answer, which iOS draws again.
    @MainActor func perform() async throws -> some IntentResult {
        _ = await QuickDoor.quick?.undo(Saved.read(saved))
        return .result()
    }
}

/// What was saved, with *Undo*: iOS draws it again after the press, and then it says so.
struct LoggedIntent: SnippetIntent {
    static let title = LocalizedStringResource("Log a treatment", table: "Siri")
    static let isDiscoverable = false
    static let authenticationPolicy = IntentAuthenticationPolicy.alwaysAllowed

    @Parameter(title: LocalizedStringResource("Log a treatment", table: "Siri")) var saved: String
    @Parameter(title: LocalizedStringResource("Log a treatment", table: "Siri")) var line: String?

    init() {}
    init(_ saved: [Treatment], line: String?) { (self.saved, self.line) = (Saved.text(saved), line) }

    @MainActor func perform() async throws -> some IntentResult & ShowsSnippetView {
        let shown = await QuickDoor.quick?.shown(Saved.read(saved)) ?? .changed
        return .result(view: LoggedView(shown: shown, saved: saved, line: line))
    }
}

/// The entries as they were saved, through iOS and back.
nonisolated enum Saved {
    static func text(_ entries: [Treatment]) -> String {
        (try? JSONEncoder().encode(entries)).map { String(decoding: $0, as: UTF8.self) } ?? ""
    }
    static func read(_ text: String) -> [Treatment] {
        (try? JSONDecoder().decode([Treatment].self, from: Data(text.utf8))) ?? []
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
    /// Another person's log.
    var whose: String?
    /// What goes quiet with it.
    let line: String?
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let whose { Text(verbatim: whose).font(.subheadline.weight(.medium)) }
            ForEach(entries, id: \.id) { entry in
                // the largest text: the time under the amount, which had no room for its unit beside it
                let layout =
                    size.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2))
                    : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: 10))
                layout {
                    HStack(alignment: .firstTextBaseline, spacing: 10) {
                        KindMark(kind: entry.k)
                        Text(verbatim: Words.treatment(entry)).font(.title3.weight(.semibold))
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Text(verbatim: Words.time(entry.t)).font(.subheadline).foregroundStyle(.secondary)
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(Text(verbatim: "\(QuickWords.spoken(entry)), \(Words.time(entry.t))"))
            }
            if let line, !line.isEmpty { Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding()
    }
}

struct LoggedView: View {
    let shown: QuickLog.Shown
    /// For *Undo* (`Saved`).
    let saved: String
    let line: String?

    var body: some View {
        switch shown {
        case .there(let entries):
            VStack(alignment: .leading, spacing: 0) {
                DosesView(entries: entries, line: line)
                Button(intent: UndoShownIntent(saved)) {
                    Text("Undo", tableName: "Siri").frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .padding([.horizontal, .bottom])
            }
        case .undone:
            Label {
                Text("Undone", tableName: "Siri")
            } icon: {
                Image(systemName: "arrow.uturn.backward")
            }
            .font(.title3.weight(.semibold))
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding()
        case .changed:
            Text(verbatim: QuickWords.otherNow)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
        }
    }
}
