// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// What a pen brought, before anything of it is in the log: ✓ logs what this page shows. ✕ logs nothing, and the pen keeps its doses.
struct PenReadView: View {
    @State var read: PenRead
    let saved: () -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var choices = PenChoices()
    @State private var carbs: String
    @State private var isBusy = false
    @State private var done = 0
    @State private var trouble: PenTrouble?
    @State private var problem: Problem?
    /// ✓ with an amount of carbs that can't be.
    @State private var wantsMore = false

    init(read: PenRead, carbs: String = "", saved: @escaping () -> Void = {}) {
        self.read = read
        self.saved = saved
        _carbs = State(initialValue: carbs)
        _choices = State(initialValue: Self.first(read))
    }

    /// What is chosen before anybody touched it: a new pen's last injection, shown large, and what the rules suggest for small doses.
    private static func first(_ read: PenRead) -> PenChoices {
        PenChoices(kind: read.isFirst ? read.pen?.kind : nil, takesOffer: read.offer != nil)
    }

    var body: some View {
        NavigationStack {
            EveryMinute { now in
                Form {
                    if read.needsCheck, let pen = read.pen {
                        PenCheckSection(pen: pen, now: now, matches: matches, doesNotMatch: doesNotMatch)
                    } else if read.notUsable, let pen = read.pen {
                        notUsable(pen)
                    } else {
                        result(now)
                    }
                }
            }
            .navigationTitle(Text(verbatim: read.pen?.name ?? ""))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if hasSomething {
                    ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { close() } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(role: .confirm, action: save).tint(.prominent)
                    }
                } else {
                    ToolbarItem(placement: .cancellationAction) { Button(role: .close) { close() } }
                }
            }
        }
        // a dose is never thrown away by a swipe; ✕ does
        .interactiveDismissDisabled(hasSomething)
        .sensoryFeedback(.success, trigger: done)
        .penTroubleAlert($trouble)
        .problemAlert($problem)
        // what was open is gone by then: the pen is read again, or it is in the log
        .onChange(of: trouble) { if trouble == nil { dismiss() } }
        .onChange(of: problem) { if problem == nil { dismiss() } }
        .onDisappear { model.doors.pens.hub?.drop() }
    }

    /// ✓ would write something.
    private var hasSomething: Bool {
        !read.needsCheck && !read.notUsable
            && (read.isFirst || !read.injections.isEmpty || !read.questions.isEmpty || !read.waiting.isEmpty)
    }

    // MARK: what it shows

    @ViewBuilder private func result(_ now: Date) -> some View {
        if read.isFirst { newPen(now) }
        ForEach(read.injections) { InjectionSection(injection: $0, now: now, isOnly: read.injections.count == 1) }
        ForEach(read.questions) { question in
            Section {
                QuestionRows(question: question, answer: answer(question), now: now)
            } header: {
                Text(PenWords.title(question))
            } footer: {
                if choices.answers[question.id] == nil {
                    Text(.pens("Not answered, it isn't logged: it waits on Home."))
                }
            }
        }
        if !read.waiting.isEmpty { waiting(now) }
        if !read.held.isEmpty {
            Section {
                ForEach(read.held) { DoseLine(dose: $0, now: now) }
            } header: {
                Text(.pens("The Pen's Clock Changed"))
            } footer: {
                Text(
                    .pens(
                        "These may be in your log already, so none was added. Look at them in the pen's doses, in Settings › Insulin Pens."
                    ))
            }
        }
        if !hasSomething, read.held.isEmpty { nothing(now) }
        if logs { alsoTook }
    }

    private func newPen(_ now: Date) -> some View {
        Group {
            Section {
                if let pen = read.pen {
                    LabeledContent {
                        Text(verbatim: pen.model)
                    } label: {
                        Text(.pens("Model"))
                    }
                    LabeledContent {
                        Text(verbatim: pen.serial).textSelection(.enabled)
                    } label: {
                        Text(.pens("Serial Number"))
                    }
                }
                Picker(selection: kind) {
                    Text(.pens("Rapid")).tag(Treatment.Kind.rapid)
                    Text(.pens("Long-Acting")).tag(Treatment.Kind.long)
                } label: {
                    Text(.pens("Insulin"))
                }
            } header: {
                Text(read.isKnown ? .pens("Your Pen Again") : .pens("New Pen"))
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    Text(
                        .pens(
                            "Add it only if it's yours: what you inject with it goes into your log each time you read it."
                        ))
                    if read.older > 0 { Text(.pens("\(read.older) doses from before are left out.")) }
                }
            }
            if let offer = read.offer {
                Section {
                    Toggle(isOn: $choices.takesOffer) { InjectionLine(injection: offer.of(choices.kind), now: now) }
                    if choices.takesOffer, let typed = offer.replaced { Replaces(typed: typed) }
                } header: {
                    Text(.pens("Last Injection"))
                } footer: {
                    Text(.pens("On, it is logged now."))
                }
            }
        }
    }

    private func waiting(_ now: Date) -> some View {
        Section {
            ForEach(read.waiting) { dose in
                DoseRole(dose: dose, isPrimed: primed(dose), now: now)
            }
        } header: {
            Text(.pens("Only Small Doses So Far"))
        } footer: {
            Text(
                .pens("They look like priming. Inject, then read the pen again: or say here that it was the injection.")
            )
        }
    }

    private func nothing(_ now: Date) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(.pens("Nothing New")).font(.headline)
                Text(.pens("Everything on this pen is in your log, or was left out before."))
                    .font(.subheadline).foregroundStyle(.secondary)
            }
            if let last = read.last {
                LabeledContent {
                    Text(verbatim: PenWords.when(last.t, now: now))
                } label: {
                    Label {
                        Text(verbatim: PenWords.units(last.units))
                    } icon: {
                        KindMark(kind: last.kind)
                    }
                }
                .accessibilityElement(children: .combine)
            }
        }
    }

    private func notUsable(_ pen: Pen) -> some View {
        Section {
            Text(.pens("This pen didn't match its display, so nothing of it is logged."))
        } footer: {
            Text(.pens("To check it again: Settings › Insulin Pens › \(pen.name)."))
        }
    }

    /// The meal's carbs with the dose, in one go.
    private var alsoTook: some View {
        Section {
            LabeledContent {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    TextField(
                        "0",
                        text: Binding {
                            carbs
                        } set: {
                            carbs = TreatmentForm.filterAmount($0)
                        }
                    )
                    .keyboardType(.numberPad)
                    .multilineTextAlignment(.trailing)
                    .accessibilityLabel("Carbs, grams")
                    Text(verbatim: "g").accessibilityHidden(true)
                }
            } label: {
                Label {
                    Text("Carbs")
                } icon: {
                    KindMark(kind: .carbs)
                }
            }
        } header: {
            Text(.pens("Also Took"))
        } footer: {
            if wantsMore { Text("Up to 100u of insulin and 500g of carbs").foregroundStyle(.low) }
        }
    }

    // MARK: what is chosen

    private var kind: Binding<Treatment.Kind> {
        Binding {
            choices.kind ?? .rapid
        } set: {
            choices.kind = $0
        }
    }

    private func answer(_ question: PenQuestion) -> Binding<PenAnswer?> {
        Binding {
            choices.answers[question.id]
        } set: {
            choices.answers[question.id] = $0
        }
    }

    /// Of the small doses that wait: all are priming until one is said to be the injection.
    private func primed(_ dose: PenDose) -> Binding<Bool> {
        Binding {
            choices.waiting?.contains(dose.key) ?? true
        } set: { isPrimed in
            var primed = choices.waiting ?? Set(read.waiting.map(\.key))
            if isPrimed { primed.insert(dose.key) } else { primed.remove(dose.key) }
            choices.waiting = primed.count == read.waiting.count ? nil : primed
        }
    }

    /// When the newest injection that ✓ logs was; nil = it logs none.
    private var newest: Int64? {
        var times = read.injections.map(\.t)
        if choices.takesOffer, let offer = read.offer { times.append(offer.t) }
        if let primed = choices.waiting { times += read.waiting.filter { !primed.contains($0.key) }.map(\.t) }
        for question in read.questions {
            switch choices.answers[question.id] {
            case .primed(let keys): times += question.doses.filter { !keys.contains($0.key) }.map(\.t)
            case .same: times.append(question.t)
            case nil: break
            }
        }
        return times.max()
    }

    private var logs: Bool { newest != nil }

    // MARK: what is asked

    private func close() {
        model.doors.pens.hub?.drop()
        dismiss()
    }

    private func save() {
        guard !isBusy, let hub = model.doors.pens.hub else { return }
        let typed = TreatmentForm.Fields(carbs: logs ? carbs : "")
        guard !typed.hasInvalidAmount else { return wantsMore = true }
        isBusy = true
        Task {
            defer { isBusy = false }
            trouble = await hub.save(choices)
            guard trouble == nil else { return }
            if let entries = typed.entries, !entries.isEmpty, let newest {
                problem = await model.add(entries, at: newest)
            }
            guard problem == nil else { return }
            done += 1
            dismiss()
            saved()
        }
    }

    private func matches(_ pen: Pen) {
        guard !isBusy, let hub = model.doors.pens.hub else { return }
        isBusy = true
        Task {
            let now = await hub.matches(pen)
            isBusy = false
            guard now.end == .read, !now.needsCheck else { return trouble = .changed }
            choices = Self.first(now)
            withAnimation { read = now }
        }
    }

    private func doesNotMatch(_ pen: Pen) {
        guard !isBusy, let hub = model.doors.pens.hub else { return }
        isBusy = true
        Task {
            trouble = await hub.doesNotMatch(pen)
            isBusy = false
            guard trouble == nil else { return }
            withAnimation { (read.needsCheck, read.notUsable) = (false, true) }
        }
    }
}

extension PenInjection {
    /// As it is logged with a new pen's insulin.
    fileprivate func of(_ kind: Treatment.Kind?) -> PenInjection {
        var new = self
        new.kind = kind ?? self.kind
        return new
    }
}
