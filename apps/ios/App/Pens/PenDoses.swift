// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// Everything a pen had, by injection, newest first: logged or not, and the way to change either.
struct PenDosesPage: View {
    let serial: String
    @Environment(AppModel.self) private var model
    @State private var sessions: [PenSession]?
    @State private var open: PenSession?
    @State private var entry: PenEntry?

    var body: some View {
        EveryMinute { now in
            List {
                ForEach(days, id: \.day) { day in
                    Section {
                        ForEach(day.sessions) { session in
                            Button {
                                show(session)
                            } label: {
                                SessionRow(session: session)
                            }.foregroundStyle(.primary)
                        }
                    } header: {
                        Text(verbatim: Words.day(day.day, now: now))
                    }
                }
            }
        }
        .overlay {
            if sessions?.isEmpty == true {
                ContentUnavailableView {
                    Text(.pens("No Doses Yet"))
                } description: {
                    Text(.pens("They show here once the pen is read."))
                }
            }
        }
        .navigationTitle(Text(.pens("Doses Read")))
        .navigationBarTitleDisplayMode(.inline)
        // again whenever the log or the pens changed
        .task(id: [model.treatments.map(\.u).max() ?? 0, Int64(model.doors.pens.pens.hashValue)]) { await look() }
        .sheet(item: $open) { PenSessionView(session: $0) }
        .sheet(item: $entry) { PenEntryView(entry: $0) }
    }

    private func look() async { sessions = await model.doors.pens.hub?.sessions(serial) ?? [] }

    private func show(_ session: PenSession) {
        switch session.status {
        case .logged, .merged, .corrected:
            guard let id = session.entry else { return }
            Task { entry = await model.doors.pens.hub?.entry(id) }
        default: open = session
        }
    }

    private var days: [(day: Date, sessions: [PenSession])] {
        let calendar = Calendar.current
        return Dictionary(grouping: sessions ?? []) {
            calendar.startOfDay(for: Date(timeIntervalSince1970: TimeInterval($0.t)))
        }
        .sorted { $0.key > $1.key }
        .map { ($0.key, $0.value.sorted { $0.t > $1.t }) }
    }
}

private struct SessionRow: View {
    let session: PenSession

    var body: some View {
        LabeledContent {
            Text(verbatim: Words.time(session.t)).monospacedDigit().foregroundStyle(Color.secondary)
        } label: {
            Text(verbatim: PenWords.units(session.units > 0 ? session.units : session.primed)).monospacedDigit()
            // said here: in a button it has the title's own ink
            Text(PenWords.status(session)).font(.subheadline).foregroundStyle(Color.secondary)
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }
}

/// An injection of the pen that isn't in the log: each dose's role, and *Log*.
struct PenSessionView: View {
    let session: PenSession
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var primed: Set<String>
    @State private var replaces: PenTyped?
    @State private var trouble: PenTrouble?
    @State private var done = 0

    init(session: PenSession) {
        self.session = session
        // priming alone isn't logged: whoever opens it here means that it was one
        let suggested = Set(session.doses.filter(\.primed).map(\.key))
        _primed = State(initialValue: suggested.count == session.doses.count ? [] : suggested)
    }

    var body: some View {
        let units = session.doses.filter { !primed.contains($0.key) }.map(\.units).reduce(0, +)
        NavigationStack {
            EveryMinute { now in
                Form {
                    Section {
                        ForEach(session.doses) { dose in
                            DoseRole(
                                dose: dose,
                                isPrimed: Binding {
                                    primed.contains(dose.key)
                                } set: {
                                    if $0 { primed.insert(dose.key) } else { primed.remove(dose.key) }
                                }, now: now)
                        }
                        if let replaces { Replaces(typed: replaces) }
                    } header: {
                        Text(PenWords.status(session))
                    } footer: {
                        if session.status == .ignored {
                            Text(.pens("The pen's clock is ahead, so its time isn't known."))
                        }
                    }
                    if session.status != .ignored {
                        Section {
                            let why = Greyed.unless(units > 0, .pens("All of it is priming"))
                            Button(action: log) {
                                Text(
                                    session.joins.map {
                                        .pens("Add \(PenWords.units(units)) to the Injection of \(Words.time($0.t))")
                                    }
                                        ?? .pens("Log \(PenWords.units(units))"))
                            }
                            .opacity(why == nil ? 1 : 0.45)
                            .greyed(why)
                        }
                    }
                }
            }
            .navigationTitle(Text(.pens("Not in Your Log")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(role: .close) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
        .sensoryFeedback(.success, trigger: done)
        .penTroubleAlert($trouble)
        .task { if session.joins == nil { replaces = await model.doors.pens.hub?.replaces(session) } }
    }

    private func log() {
        guard let hub = model.doors.pens.hub else { return }
        Task {
            trouble = await hub.log(session, primed: primed)
            guard trouble == nil else { return }
            done += 1
            dismiss()
        }
    }
}

/// A pen's entry of the log. Its amount is the pen's own: what can be wrong is which dose was priming.
struct PenEntryView: View {
    let entry: PenEntry
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var primed: Set<String>
    @State private var note: String
    @State private var trouble: PenTrouble?
    @State private var problem: Problem?
    @State private var done = 0

    init(entry: PenEntry) {
        self.entry = entry
        _primed = State(initialValue: Set(entry.doses.filter(\.primed).map(\.key)))
        _note = State(initialValue: entry.note)
    }

    var body: some View {
        let units = entry.doses.filter { !primed.contains($0.key) }.map(\.units).reduce(0, +)
        NavigationStack {
            EveryMinute { now in
                Form {
                    Section {
                        LabeledContent {
                            Text(verbatim: PenWords.when(entry.t, now: now))
                        } label: {
                            Label {
                                Text(verbatim: PenWords.units(units)).monospacedDigit().contentTransition(
                                    .numericText())
                            } icon: {
                                KindMark(kind: entry.kind)
                            }
                        }
                        ForEach(entry.doses) { dose in
                            DoseRole(
                                dose: dose,
                                isPrimed: Binding {
                                    primed.contains(dose.key)
                                } set: { isPrimed in
                                    withAnimation(.snappy) {
                                        if isPrimed { primed.insert(dose.key) } else { primed.remove(dose.key) }
                                    }
                                }, now: now)
                        }
                    } header: {
                        Text(.pens("From \(entry.pen)"))
                    } footer: {
                        VStack(alignment: .leading, spacing: 4) {
                            if let units = entry.replacedUnits, let at = entry.replacedAt {
                                Text(
                                    verbatim: String(
                                        localized: .pens(
                                            "It took the place of the \(PenWords.units(units)) you logged by hand at \(Words.time(at))."
                                        )
                                    ).oneStop)
                            }
                            if units == 0 {
                                Text(.pens("With all of it priming, it leaves your log.")).foregroundStyle(.low)
                            }
                        }
                    }
                    Section {
                        LabeledContent("Note") {
                            TextField(
                                "Optional",
                                text: Binding {
                                    note
                                } set: {
                                    note = TreatmentForm.filterNote($0, old: note)
                                }
                            )
                            .multilineTextAlignment(.trailing)
                            .submitLabel(.done)
                        }
                    }
                }
            }
            .navigationTitle("Edit Treatment")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(role: .confirm, action: save).tint(.prominent) }
            }
        }
        .presentationDetents([.medium, .large])
        .interactiveDismissDisabled(hasChanged)
        .sensoryFeedback(.success, trigger: done)
        .penTroubleAlert($trouble)
        .problemAlert($problem)
    }

    private var before: Set<String> { Set(entry.doses.filter(\.primed).map(\.key)) }
    private var hasChanged: Bool { primed != before || note != entry.note }

    private func save() {
        guard hasChanged else { return dismiss() }
        guard let hub = model.doors.pens.hub else { return }
        Task {
            if primed != before {
                trouble = await hub.correct(entry, primed: primed)
                guard trouble == nil else { return }
            }
            if note != entry.note, let old = model.treatments.first(where: { $0.id == entry.id }) {
                var new = old
                new.n = Treatment.truncated(note.trimmingCharacters(in: .whitespacesAndNewlines))
                problem = await model.edit(old, to: new)
                guard problem == nil else { return }
            }
            done += 1
            dismiss()
        }
    }
}

/// A treatment's own sheet: a pen's entry by its doses, every other one as it was typed.
struct TreatmentSheet: View {
    let job: TreatmentJob
    @Environment(AppModel.self) private var model
    @State private var entry: PenEntry?
    @State private var hasLooked = false

    var body: some View {
        if let entry {
            PenEntryView(entry: entry)
        } else if case .edit(let treatment) = job, treatment.fromPen, model.doors.pens.block == nil, !hasLooked {
            Color(uiColor: .systemGroupedBackground)
                .task {
                    entry = await model.doors.pens.hub?.entry(treatment.id)
                    hasLooked = true
                }
        } else {
            TreatmentEditor(job: job)
        }
    }
}

/// One question on a page of its own, from Settings and from home.
struct PenQuestionPage: View {
    let question: PenQuestion
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var answer: PenAnswer?
    @State private var trouble: PenTrouble?
    @State private var done = 0

    var body: some View {
        EveryMinute { now in
            Form {
                Section {
                    QuestionRows(question: question, answer: $answer, now: now)
                } header: {
                    Text(verbatim: question.pen)
                }
                Section {
                    let why = Greyed.unless(answer != nil, .pens("Choose what it was first"))
                    Button(.pens("Save"), action: save).opacity(why == nil ? 1 : 0.45).greyed(why)
                }
            }
        }
        .navigationTitle(Text(PenWords.title(question)))
        .navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.success, trigger: done)
        .penTroubleAlert($trouble)
    }

    private func save() {
        guard let answer, let hub = model.doors.pens.hub else { return }
        Task {
            trouble = await hub.answer(question, answer)
            guard trouble == nil else { return }
            done += 1
            dismiss()
        }
    }
}
