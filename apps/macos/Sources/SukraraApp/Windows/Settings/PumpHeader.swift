// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

extension SettingsModel {
    /// The pump's model id, when its source says it.
    var pumpModel: String? {
        let pump = pumpState()
        return pump.status?.model ?? pump.source?.model
    }

    /// Whose pump it is when this Mac shows someone else's: their name, blank when it isn't known; nil = this Mac's person's.
    var pumpWhose: String? {
        guard followsSomeoneElse() else { return nil }
        if case .following(let name, _, _) = follow.status { return wearer?.wearer ?? name }
        return wearer?.wearer ?? ""
    }

    /// What the pane's top says now.
    func pumpSays(now: Int64) -> PumpSays {
        .of(pumpState(), card: pumpCard(), user: pumpUser, chosen: sourceNow(), now: now)
    }
}

/// A status's icon in its own colour, without the graph's ground and line (the owner: they only make sense for the graph), as
/// large as the infusion set's beside its days left.
struct StatusIcon: View {
    let kind: FloorKind
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var scale

    var body: some View {
        let px = max(scale, 2)
        if let cg = PumpPreview.icon(kind, side: 18, scale: px, dark: scheme == .dark) {
            Image(decorative: cg, scale: px)
        }
    }
}

/// The top of Settings › Insulin Pump (#315; Android `PumpHeader`): which pump it is, then, smaller, what it does now with
/// the status's own icon (nothing to point out: in words alone) and how old its data is. *Source…* goes to where it
/// comes from; when the data doesn't come or there is no pump, the button that helps.
struct PumpHeader: View {
    let model: SettingsModel

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { context in
            content(Int64(context.date.timeIntervalSince1970))
        }
    }

    private func content(_ now: Int64) -> some View {
        let says = model.pumpSays(now: now)
        // nothing of it is here: it is the one chosen
        let chosen = model.pumpState().source == nil ? model.sourceNow().pump : nil
        return WornHeader(
            picture: (chosen?.drawing ?? PumpCatalog.look(of: model.pumpModel)).image,
            headline: says == .none
                ? L10n.t("No Insulin Pump")
                : chosen?.title ?? PumpPaneText.name(model.pumpModel, whose: model.pumpWhose),
            detail: detail(says)
        ) {
            state(says)
        } action: {
            action(says)
        }
    }

    /// The reason it says nothing, or how old what it says is.
    private func detail(_ says: PumpSays) -> String? {
        switch says {
        case .none: L10n.t("This page needs one")
        case .noSource: L10n.t("Choose where its data comes from")
        case .unread: L10n.t("It still counts your infusion set's days")
        case .held: SourceWords.reason(model.sourceNow())
        case .waiting: nil
        case .old(let age): L10n.t("Last data \(PumpPaneText.age(age)) ago")
        case .doing(_, let age), .auto(let age), .arrives(let age): PumpPaneText.updated(age)
        }
    }

    @ViewBuilder private func state(_ says: PumpSays) -> some View {
        switch says {
        case .none, .arrives: EmptyView()
        case .noSource, .waiting: WornState(L10n.t("Nothing from your pump yet"))
        case .held: WornState(L10n.t("Not shown"))
        case .unread: WornState(L10n.t("Sukrara can't read it"))
        case .old: WornState(L10n.t("No new data"))
        case .doing(let state, _):
            WornState(text: doing(state)) {
                if let kind = PumpPaneText.floor(state.kind) { StatusIcon(kind: kind) }
            }
        case .auto: WornState(L10n.t("\(PumpWords.of(model.pumpModel).auto) on"))
        }
    }

    /// "Temp Target until 21:30".
    private func doing(_ state: PumpCard.State) -> String {
        let name = PumpPaneText.state(state, of: model.pumpState(), model: model.pumpModel, look: model.graph.pump)
        guard let end = state.end, end > Int64(Date().timeIntervalSince1970) else { return name }
        return L10n.t("\(name) until \(Clock.time(Date(timeIntervalSince1970: TimeInterval(end))))")
    }

    @ViewBuilder private func action(_ says: PumpSays) -> some View {
        switch says {
        case .none: Button(L10n.t("Choose Pump…")) { model.choose(.pump) }
        case .noSource: Button(L10n.t("Choose Source…")) { model.choose(.source) }
        case .waiting, .old: Button(L10n.t("Check Source…")) { model.pane = .source }
        case .held, .unread, .doing, .auto, .arrives: Button(L10n.t("Source…")) { model.pane = .source }
        }
    }
}
