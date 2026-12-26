// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// What a pen brought, before anything of it is in the log: ✓ logs what this page shows. ✕ logs nothing, and the pen keeps its doses.
struct PenReadView: View {
    @State var found: PenRead
    let saved: () -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var choices = PenChoices()
    @State private var carbs: String
    @State private var isBusy = false
    @State private var done = 0
    @State private var trouble: PenTrouble?
    /// ✓ with an amount of carbs that can't be.
    @State private var wantsMore = false
    /// ✓ before anybody said what is in a new pen.
    @State private var wantsKind = false

    init(read: PenRead, carbs: String = "", saved: @escaping () -> Void = {}) {
        found = read
        self.saved = saved
        _carbs = State(initialValue: carbs)
        _choices = State(initialValue: Self.first(read))
    }

    /// What is chosen before anybody touched it: a new pen's last injection, shown large, and what the rules suggest for small doses. Never its
    /// insulin: 20u of a long-acting one would be in the log as rapid.
    private static func first(_ read: PenRead) -> PenChoices { PenChoices(takesOffer: read.offer != nil) }

    var body: some View {
        NavigationStack {
            EveryMinute { now in
                Form {
                    if found.needsCheck, let pen = found.pen {
                        PenCheckSection(pen: pen, now: now, matches: matches, doesNotMatch: doesNotMatch)
                    } else if found.notUsable, let pen = found.pen {
                        notUsable(pen)
                    } else {
                        result(now)
                    }
                }
            }
            .navigationTitle(Text(verbatim: found.pen?.name ?? ""))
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
        .sensoryFeedback(.warning, trigger: wantsKind) { $1 }
        .penTroubleAlert($trouble)
        // what was open is gone by then: the pen is read again, or it is in the log
        .onChange(of: trouble) { if trouble == nil { dismiss() } }
        .onDisappear { model.doors.pens.hub?.drop() }
    }

    /// ✓ would write something.
    private var hasSomething: Bool {
        !found.needsCheck && !found.notUsable
            && (found.isFirst || !found.injections.isEmpty || !found.questions.isEmpty || !found.waiting.isEmpty)
    }

    // MARK: what it shows

    @ViewBuilder private func result(_ now: Date) -> some View {
        if found.isFirst { newPen(now) }
        ForEach(found.injections) { InjectionSection(injection: $0, now: now, isOnly: found.injections.count == 1) }
        ForEach(found.questions) { question in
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
        if !found.waiting.isEmpty { waiting(now) }
        if !found.held.isEmpty {
            Section {
                ForEach(found.held) { DoseLine(dose: $0, now: now) }
            } header: {
                Text(.pens("The Pen's Clock Changed"))
            } footer: {
                Text(
                    .pens(
                        "These may be in your log already, so none was added. Look at them in the pen's doses, in Settings › Insulin Pens."
                    ))
            }
        }
        if !hasSomething, found.held.isEmpty { nothing(now) }
        if logs { alsoTook }
    }

    private func newPen(_ now: Date) -> some View {
        Group {
            Section {
                if let pen = found.pen {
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
                if found.isNew {
                    Picker(selection: kind) {
                        if choices.kind == nil { Text(.pens("Choose")).tag(Treatment.Kind?.none) }
                        Text(.pens("Rapid")).tag(Treatment.Kind?.some(.rapid))
                        Text(.pens("Long-Acting")).tag(Treatment.Kind?.some(.long))
                    } label: {
                        Text(.pens("Insulin"))
                    }
                } else if let pen = found.pen {
                    // what this read brings is of that insulin already; another one is chosen in the pen's settings, for the reads to come
                    LabeledContent {
                        Text(pen.kind == .long ? .pens("Long-Acting") : .pens("Rapid"))
                    } label: {
                        Text(.pens("Insulin"))
                    }
                }
            } header: {
                Text(found.isKnown ? .pens("Your Pen Again") : .pens("New Pen"))
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if wantsKind { Text(.pens("Choose the insulin first.")).foregroundStyle(.low) }
                    Text(
                        .pens(
                            "Add it only if it's yours: what you inject with it goes into your log each time you read it."
                        ))
                    if found.older > 0 { Text(.pens("\(found.older) doses from before are left out.")) }
                }
            }
            if let offer = found.offer {
                Section {
                    Toggle(isOn: $choices.takesOffer) { InjectionLine(injection: offer, now: now, hasKind: hasKind) }
                    if choices.takesOffer, hasKind, let typed = offer.replaced { Replaces(typed: typed) }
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
            ForEach(found.waiting) { dose in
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
            if let last = found.last {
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

    private var kind: Binding<Treatment.Kind?> {
        Binding {
            choices.kind
        } set: {
            if let kind = $0 { choose(kind) }
        }
    }

    private var hasKind: Bool { !found.isNew || choices.kind != nil }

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
            var primed = choices.waiting ?? Set(found.waiting.map(\.key))
            if isPrimed { primed.insert(dose.key) } else { primed.remove(dose.key) }
            choices.waiting = primed.count == found.waiting.count ? nil : primed
        }
    }

    /// When the newest injection that ✓ logs was; nil = it logs none.
    private var newest: Int64? {
        var times = found.injections.map(\.t)
        if choices.takesOffer, let offer = found.offer { times.append(offer.t) }
        if let primed = choices.waiting { times += found.waiting.filter { !primed.contains($0.key) }.map(\.t) }
        for question in found.questions {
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
        guard hasKind else { return wantsKind = true }
        let typed = TreatmentForm.Fields(carbs: logs ? carbs : "")
        guard !typed.hasInvalidAmount else { return wantsMore = true }
        var choices = choices
        if let newest, let grams = typed.entries?.first(where: { $0.kind == .carbs })?.amount {
            choices.carbs = .init(grams: grams, t: newest)
        }
        isBusy = true
        Task { [choices] in
            defer { isBusy = false }
            trouble = await hub.save(choices)
            guard trouble == nil else { return }
            done += 1
            dismiss()
            saved()
        }
    }

    /// What is in a new pen. What its last injection takes the place of goes by it, so the page is as the rules say it now.
    private func choose(_ kind: Treatment.Kind) {
        guard !isBusy, let pen = found.pen, let hub = model.doors.pens.hub else { return }
        isBusy = true
        Task {
            let now = await hub.choose(kind, for: pen)
            isBusy = false
            guard let now else { return trouble = .changed }
            (choices.kind, wantsKind) = (kind, false)
            withAnimation { found = now }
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
            withAnimation { found = now }
        }
    }

    private func doesNotMatch(_ pen: Pen) {
        guard !isBusy, let hub = model.doors.pens.hub else { return }
        isBusy = true
        Task {
            trouble = await hub.doesNotMatch(pen)
            isBusy = false
            guard trouble == nil else { return }
            withAnimation { (found.needsCheck, found.notUsable) = (false, true) }
        }
    }
}
