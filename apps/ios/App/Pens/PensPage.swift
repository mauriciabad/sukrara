// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// Settings › Insulin Pens.
struct PensPage: View {
    @Environment(AppModel.self) private var model
    @State private var reads = false

    var body: some View {
        let door = model.doors.pens
        EveryMinute { now in
            List {
                Section {
                    ReadPenButton(isOn: $reads)
                } footer: {
                    Text(
                        .pens(
                            "Hold the end of the pen, where the dose shows, to the top of the iPhone. You see its doses before anything is logged. It reads the NovoPen Echo Plus and the NovoPen 6."
                        ))
                }
                if !door.questions.isEmpty {
                    Section {
                        ForEach(door.questions) { question in
                            NavigationLink(value: PenRoute.question(question)) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(PenWords.title(question))
                                    Text(verbatim: PenWords.question(question, now: now))
                                        .font(.subheadline).foregroundStyle(.secondary)
                                }
                            }
                        }
                    } header: {
                        Text(.pens("To Answer"))
                    }
                }
                if !door.pens.isEmpty {
                    Section {
                        ForEach(door.pens) { pen in
                            NavigationLink(value: PenRoute.pen(pen.serial)) { PenRow(pen: pen, now: now) }
                        }
                    } header: {
                        Text(.pens("Your Pens"))
                    }
                }
                Section {
                    NavigationLink(value: PenRoute.rules) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(.pens("Automatic Detection"))
                            Text(
                                .pens(
                                    "Priming under \(PenWords.units(door.settings.primeBelow)), one injection within \(Durations.text(Int(door.settings.cluster)))"
                                )
                            )
                            .font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .navigationTitle(Text(.pens("Insulin Pens")))
        .readsPen($reads)
        .navigationDestination(for: PenRoute.self) { $0.page }
    }
}

enum PenRoute: Hashable {
    case pen(String), doses(String), question(PenQuestion), rules

    @ViewBuilder var page: some View {
        switch self {
        case .pen(let serial): PenPage(serial: serial)
        case .doses(let serial): PenDosesPage(serial: serial)
        case .question(let question): PenQuestionPage(question: question)
        case .rules: PenRulesPage()
        }
    }
}

private struct PenRow: View {
    let pen: Pen
    let now: Date

    var body: some View {
        HStack(spacing: 12) {
            PenPicture(look: pen.picture)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: pen.name)
                Group {
                    if pen.check == .failed {
                        Text(.pens("Not logged: it didn't match its display"))
                    } else {
                        Text(
                            verbatim:
                                "\(String(localized: PenWords.kind(pen.kind))) · \(PenWords.when(pen.lastScan, now: now))"
                        )
                    }
                }
                .font(.subheadline).foregroundStyle(.secondary)
            }
        }
        .accessibilityElement(children: .combine)
    }
}

/// One pen: what it is called, its insulin, its doses, and the ways out.
struct PenPage: View {
    let serial: String
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var forgets = false
    @State private var undoes = false
    @State private var trouble: PenTrouble?
    @FocusState private var isNaming: Bool

    var body: some View {
        if let pen = model.doors.pens.pens.first(where: { $0.serial == serial }) {
            EveryMinute { now in list(pen, now) }
                .navigationTitle(Text(verbatim: pen.name))
                .navigationBarTitleDisplayMode(.inline)
                .onAppear { name = pen.name }
                .onChange(of: isNaming) { if !isNaming { rename(pen) } }
                .penTroubleAlert($trouble)
        } else {
            ContentUnavailableView {
                Text(.pens("This pen isn't here any more"))
            }
        }
    }

    private func list(_ pen: Pen, _ now: Date) -> some View {
        List {
            Section {
                LabeledContent {
                    TextField(pen.model, text: $name)
                        .multilineTextAlignment(.trailing)
                        .submitLabel(.done)
                        .focused($isNaming)
                } label: {
                    Text(.pens("Name"))
                }
                Picker(
                    selection: Binding {
                        pen.kind
                    } set: { kind in
                        ask { await $0.set(serial, kind: kind) }
                    }
                ) {
                    Text(.pens("Rapid")).tag(Treatment.Kind.rapid)
                    Text(.pens("Long-Acting")).tag(Treatment.Kind.long)
                } label: {
                    Text(.pens("Insulin"))
                }
                Picker(
                    selection: Binding {
                        pen.picture
                    } set: { look in
                        ask { await $0.set(serial, look: look) }
                    }
                ) {
                    ForEach(PenCatalog.pens) {
                        Text(verbatim: "\($0.name), \(String(localized: colour($0.color)))").tag($0.look)
                    }
                    Text(.pens("Another pen")).tag(PenLook.other)
                } label: {
                    HStack(spacing: 12) {
                        PenPicture(look: pen.picture)
                        Text(.pens("Model and Colour"))
                    }
                }
            } footer: {
                Text(
                    .pens(
                        "Its doses are logged as this insulin from the next read on. The model only changes the picture."
                    ))
            }
            Section {
                NavigationLink(value: PenRoute.doses(serial)) { Text(.pens("Doses Read")) }
                LabeledContent {
                    Text(verbatim: PenWords.when(pen.lastScan, now: now))
                } label: {
                    Text(.pens("Last Read"))
                }
                if let review = pen.review {
                    Button(.pens("Undo the Read of \(PenWords.when(review.at, now: now))")) { undoes = true }
                        .confirmationDialog(
                            Text(.pens("Undo this read?")), isPresented: $undoes, titleVisibility: .visible
                        ) {
                            Button(.pens("Undo Read"), role: .destructive) { ask { await $0.undoBig(serial) } }
                        } message: {
                            Text(
                                .pens(
                                    "\(review.entries) treatments leave your log. The ones you logged by hand that they replaced come back. You can log each again in Doses Read."
                                ))
                        }
                }
            }
            Section {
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
                if pen.untested, pen.check != .none {
                    Button(.pens("Check It Again")) { ask { await $0.checkAgain(serial) } }
                }
            } footer: {
                if pen.untested {
                    Text(
                        pen.check == .failed
                            ? .pens(
                                "It didn't match its display, so nothing of it is logged. Checked again, the next read asks you to compare it."
                            )
                            : pen.check == .none
                                ? .pens("The next read asks you to compare it with its display.")
                                : .pens("Nobody else has tried this model yet. Look at its display now and then."))
                }
            }
            Section {
                Button(.pens("Forget This Pen"), role: .destructive) { forgets = true }
                    .confirmationDialog(
                        Text(.pens("Forget this pen?")), isPresented: $forgets, titleVisibility: .visible
                    ) {
                        Button(.pens("Forget Pen"), role: .destructive) {
                            ask {
                                await $0.forget(serial)
                            } done: {
                                dismiss()
                            }
                        }
                    } message: {
                        Text(.pens("What it logged stays in your log. Read again, it is a new pen."))
                    }
            }
        }
    }

    private func colour(_ id: String) -> LocalizedStringResource {
        switch id {
        case "red": .pens("red")
        case "silver": .pens("silver")
        default: .pens("blue")
        }
    }

    private func rename(_ pen: Pen) {
        guard name != pen.name else { return }
        ask { [name] in await $0.rename(serial, name) }
    }

    private func ask(_ change: @escaping (any PensAsks) async -> PenTrouble?, done: @escaping () -> Void = {}) {
        guard let hub = model.doors.pens.hub else { return }
        Task {
            trouble = await change(hub)
            if trouble == nil { done() }
        }
    }
}

/// *Automatic Detection*: the limits of Android's rules, for doses read from now on.
struct PenRulesPage: View {
    @Environment(AppModel.self) private var model
    @State private var trouble: PenTrouble?

    var body: some View {
        List {
            number(.penPrimeBelow, \.primeBelow, .pens("Priming Is Smaller Than"), "u")
            number(.penPrimeBefore, \.primeBefore, .pens("Priming Ahead of an Injection"), minutes)
            number(.penCluster, \.cluster, .pens("Doses of One Injection Are Within"), minutes)
            number(.penPending, \.pending, .pens("Small Doses Wait for an Injection"), minutes)
            number(.penOffer, \.offer, .pens("Last Injection of a New Pen, up to"), String(localized: .pens("hours")))
            number(.penMatch, \.match, .pens("Logged by Hand, the Same if Within"), minutes)
            number(.penMatchUnits, \.matchUnits, .pens("And if the Amounts Differ by up to"), "u")
            number(.penMatchShare, \.matchShare, .pens("Or, of a Big Dose, by up to"), "%")
            Section {
                let why = Greyed.unless(model.doors.pens.settings != PenSettings(), .pens("Everything is as at first"))
                Button(.pens("Reset")) { set(PenSettings()) }.opacity(why == nil ? 1 : 0.45).greyed(why)
            } footer: {
                Text(.pens("These are for doses read from now on. What is logged stays as it is."))
            }
        }
        .navigationTitle(Text(.pens("Automatic Detection")))
        .navigationBarTitleDisplayMode(.inline)
        .penTroubleAlert($trouble)
    }

    private var minutes: String { String(localized: .pens("minutes")) }

    private func number(
        _ id: PenNumber, _ path: WritableKeyPath<PenSettings, Double>, _ title: LocalizedStringResource, _ unit: String
    ) -> some View {
        NumberSection(
            title: LocalizedStringKey(String(localized: title)), spec: id.spec, unitName: unit,
            shown: { "\(Words.localNumber(id.spec.text($0)))\(unit == "u" ? "" : " ")\(unit)" },
            level: Binding {
                model.doors.pens.settings[keyPath: path]
            } set: {
                var new = model.doors.pens.settings
                new[keyPath: path] = $0
                set(new)
            }, greyed: nil)
    }

    private func set(_ new: PenSettings) { Task { trouble = await model.doors.pens.hub?.set(new) } }
}

private enum PenNumber {
    case penPrimeBelow, penCluster, penPrimeBefore, penPending, penMatch, penMatchUnits, penMatchShare, penOffer

    var spec: NumberSpec {
        switch self {
        case .penPrimeBelow: SettingsSpec.Numbers.penPrimeBelow
        case .penCluster: SettingsSpec.Numbers.penCluster
        case .penPrimeBefore: SettingsSpec.Numbers.penPrimeBefore
        case .penPending: SettingsSpec.Numbers.penPending
        case .penMatch: SettingsSpec.Numbers.penMatch
        case .penMatchUnits: SettingsSpec.Numbers.penMatchUnits
        case .penMatchShare: SettingsSpec.Numbers.penMatchShare
        case .penOffer: SettingsSpec.Numbers.penOffer
        }
    }
}
