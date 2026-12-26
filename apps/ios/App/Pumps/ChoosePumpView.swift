// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI
import UIKit

/// What stands for a pump: its drawing; an app or a site for many pumps has its own icon until the data says which pump it is.
struct PumpPictureView: View {
    let pump: PumpSystem?
    /// As its data says it.
    var model: String?
    @ScaledMetric(relativeTo: .body) private var side: CGFloat = 36

    var body: some View {
        Group {
            if let look {
                Image("\(look.fromSet ? "SetLooks" : "PumpLooks")/\(look.rawValue)").resizable().scaledToFit()
            } else {
                switch pump {
                case .nightscout: ServiceLogo(kind: .nightscout)
                case .sukrara: ServiceLogo(kind: .sukrara)
                case .aaps: Image(uiImage: UIImage(named: "aaps") ?? UIImage()).resizable().scaledToFit().padding(3)
                default: Image(systemName: "syringe").foregroundStyle(.secondary)
                }
            }
        }
        .frame(width: side, height: side)
        .accessibilityHidden(true)
    }

    private var look: PumpPicture? {
        switch pump {
        case .miniMed: .minimed
        case .omnipod5: .pod
        case .medtrum: .patchSmall
        case .tandem: .tslim
        case .tandemMobi: .mobi
        case .other: .other
        case .nightscout, .sukrara: PumpCatalog.of(model)?.look
        case .aaps, nil: nil
        }
    }
}

/// A row named after a pump: its picture, its name, a line.
struct PumpLabel: View {
    let pump: PumpSystem?
    var model: String?
    let title: String
    var line: String?

    var body: some View {
        HStack(spacing: 14) {
            PumpPictureView(pump: pump, model: model)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: title).foregroundStyle(.primary)
                if let line { Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        }
        .accessibilityElement(children: .combine)
    }
}

/// Settings › Source: the pump that is used, how its data comes, and the way to another one.
struct PumpSection: View {
    let now: Date
    @Environment(AppModel.self) private var model

    var body: some View {
        let use = model.pumpUse
        Section {
            if let pump = use.pump {
                if pump == .medtrum {
                    NavigationLink {
                        MedtrumView()
                    } label: {
                        label(use, pump)
                    }
                } else {
                    label(use, pump)
                }
            } else if use.isAnswered {
                PumpLabel(pump: nil, title: String(localized: .careLink("No pump")), line: Words.state(use, now: now))
            }
            NavigationLink {
                ChoosePumpView()
            } label: {
                Text(
                    verbatim: use.isAnswered || use.pump != nil
                        ? String(localized: .careLink("Change Pump")) : String(localized: .careLink("Choose Pump"))
                )
                .foregroundStyle(.tint)
            }
            if use.pump != .medtrum, let easy = use.easyView {
                NavigationLink {
                    MedtrumView()
                } label: {
                    LabeledContent("EasyView") { Text(verbatim: easy.email) }
                }
            }
        } header: {
            Text(.careLink("Insulin Pump"))
        } footer: {
            if let why = Words.why(use) {
                Text(verbatim: why)
            } else if use.pump == nil, !use.isAnswered {
                Text(.careLink("Sukrara shows its active insulin and status. It never controls it."))
            }
        }
    }

    private func label(_ use: PumpFacts, _ pump: PumpSystem) -> some View {
        let known = model.pump.status?.model
        return PumpLabel(
            pump: pump, model: known, title: Words.name(pump, model: known), line: Words.state(use, now: now))
    }
}

/// Which pump, by what it does to the glucose. One that brings the glucose too goes on to its account, and is the pump once that
/// is the source; one that doesn't takes the place of one that does only with another source for the glucose.
struct ChoosePumpView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var flow: ChangeSourceFlow.Start?
    /// Waits for its source.
    @State private var next: Choice?
    @State private var leaves: Choice?
    @State private var opensMedtrum = false
    @State private var problem: Problem?
    @State private var work = PageWork()

    private enum Choice: Equatable {
        case none
        case pump(PumpSystem)

        var pump: PumpSystem? { if case .pump(let pump) = self { pump } else { nil } }
    }

    private var use: PumpFacts { model.pumpUse }

    var body: some View {
        List {
            Section {
                row(
                    .none, title: String(localized: .careLink("No pump")),
                    line: String(localized: .careLink("You use pens, or no insulin")))
            } footer: {
                Text(.careLink("Sukrara shows its active insulin and status. It never controls it."))
            }
            Section {
                row(
                    .pump(.miniMed),
                    line: String(localized: .careLink("With its own sensor: Instinct, Simplera Sync or Guardian 4")),
                    followed)
                row(
                    .pump(.nightscout), line: String(localized: .careLink("Or any pump the Nightscout site shows")),
                    followed)
            } header: {
                Text(.careLink("It Brings the Glucose Too"))
            }
            Section {
                row(.pump(.omnipod5), line: String(localized: .careLink("From its app's notifications")), .otherPhone)
                row(
                    .pump(.aaps), line: String(localized: .careLink("Dana, Omnipod DASH, Medtrum and others")),
                    .otherPhone)
                row(.pump(.medtrum), line: String(localized: .careLink("From its EasyView account, needs internet")))
            } header: {
                Text(.careLink("The Glucose Comes Separately"))
            }
            Section {
                row(.pump(.tandem), followed)
                row(.pump(.tandemMobi), followed)
                row(
                    .pump(.other), title: String(localized: .careLink("Pump not listed")),
                    line: String(localized: .careLink("Any other pump")), followed)
            } header: {
                Text(.careLink("Only the Glucose Arrives"))
            } footer: {
                Text(.careLink("Sukrara still counts your infusion set's days."))
            }
        }
        .navigationTitle(Text(.careLink("Choose Pump")))
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(isPresented: $opensMedtrum) { MedtrumView() }
        .sheet(item: $flow, onDismiss: changed) { start in
            ChangeSourceFlow(start: start, path: path)
        }
        .confirmationDialog(
            Text(.careLink("Your glucose came with your \(Words.name(.miniMed))")),
            isPresented: Binding(get: { leaves != nil }, set: { if !$0 { leaves = nil } }), titleVisibility: .visible,
            presenting: leaves
        ) { choice in
            Button {
                next = choice
                flow = .whose
            } label: {
                Text(.careLink("Choose Its Source"))
            }
            Button(role: .cancel) {
            } label: {
                Text(.careLink("Cancel"))
            }
        } message: { _ in
            Text(.careLink("Choose where it comes from now. Nothing changes until that one gives glucose."))
        }
        .problemAlert($problem)
        .ends(work)
    }

    private var followed: Greyed? {
        model.source.isLinked ? Greyed(reason: .careLink("Comes from the phone you follow")) : nil
    }

    @ViewBuilder private func row(
        _ choice: Choice, title: String? = nil, line: String? = nil, _ why: Greyed? = nil
    ) -> some View {
        let label = PumpLabel(
            pump: choice.pump, title: title ?? choice.pump.map { Words.name($0) } ?? "", line: line)
        if let why {
            label.greyedRow(why, says: why.reason)
        } else {
            Button {
                pick(choice)
            } label: {
                HStack {
                    label
                    if isUsed(choice) {
                        Image(systemName: "checkmark").foregroundStyle(Color.accentColor).fontWeight(.semibold)
                    }
                }
                .contentShape(.rect)
            }
            .tint(.primary)
            .accessibilityAddTraits(isUsed(choice) ? .isSelected : [])
        }
    }

    /// One that doesn't show never looks in use.
    private func isUsed(_ choice: Choice) -> Bool {
        guard let pump = choice.pump else { return use.isAnswered && use.pump == nil }
        return use.pump == pump && use.held == nil
    }

    // MARK: What a tap does

    private var path: [StartStep] {
        guard let kind = Self.source(next?.pump) else { return [] }
        return [.account(kind, model.source.person ?? .yours)]
    }

    private static func source(_ pump: PumpSystem?) -> SourceKind? {
        switch pump {
        case .miniMed: .careLink
        case .nightscout: .nightscout
        default: nil
        }
    }

    private func pick(_ choice: Choice) {
        if let kind = Self.source(choice.pump), model.source.kind != kind {
            next = choice
            flow = .whose
        } else if Self.source(choice.pump) == nil, model.source.kind == .careLink {
            leaves = choice
        } else {
            keep(choice)
        }
    }

    /// The sheet is closed: the pump goes with the source that was chosen in it, or nothing changed.
    private func changed() {
        guard let choice = next else { return }
        next = nil
        let chosen = [model.source.kind, model.source.next]
        if let kind = Self.source(choice.pump) {
            if chosen.contains(kind) { keep(choice) }
        } else if model.source.kind != .careLink || model.source.next != nil {
            keep(choice)
        }
    }

    private func keep(_ choice: Choice) {
        // Medtrum's is the pump once its account signed in
        if choice.pump == .medtrum, use.easyView == nil { return opensMedtrum = true }
        work.run {
            await model.pumps.choose(choice.pump)
        } then: { answer in
            if case .failure(let why) = answer { return problem = Problem(doing: .settings, why: why) }
            if choice.pump == .medtrum { opensMedtrum = true } else { dismiss() }
        }
    }
}

extension Greyed {
    fileprivate static let otherPhone = Greyed(reason: .careLink("Only on an Android phone"))
}
