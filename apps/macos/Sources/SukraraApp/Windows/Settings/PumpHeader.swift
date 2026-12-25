// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// What the top of Settings › Insulin Pump says under the pump's name (Android `PumpSays`): what the pump does now, else
/// what keeps Sukrara from saying it.
enum PumpSays: Equatable {
    /// No pump.
    case none
    /// She has one; nothing says where its data comes from.
    case noSource
    /// Chosen and not shown, for a reason Settings › Source says (`SourceNow.held`).
    case held
    /// Sukrara can't read it: its infusion set still counts.
    case unread
    /// Its source is there and hasn't said anything yet.
    case waiting
    /// Nothing new for this long (s): what it does now isn't known.
    case old(Int64)
    /// What isn't usual, most important first: stopped, suspended, limited, manual, a mode, with its end.
    case doing(PumpCard.State, Int64)
    /// Auto mode doses by itself.
    case auto(Int64)
    /// Its data arrives and says no more.
    case arrives(Int64)

    /// A bolus comes and goes in minutes and is on the card; the pane says the states that last.
    private static let passing: Set<OverrideKind> = [.bolus, .extended, .treatment]

    /// `chosen`: the pump as Settings › Source knows it, which says why nothing of it is here.
    static func of(_ pump: PumpState, card: PumpCard?, user: Bool, chosen: SourceNow = SourceNow(), now: Int64)
        -> PumpSays
    {
        guard pump.source != nil else {
            if chosen.held != nil { return .held }
            if chosen.pump?.unread == true { return .unread }
            return user ? .noSource : .none
        }
        guard let status = pump.status else { return .waiting }
        let age = max(0, now - status.t)
        guard pump.link(now) == .fresh else { return .old(age) }
        if let state = card?.states.first(where: { !passing.contains($0.kind) }) { return .doing(state, age) }
        return status.automation?.state == .automatic ? .auto(age) : .arrives(age)
    }
}

/// The words of the Insulin Pump pane.
enum PumpPaneText {
    /// The pump's name, whose it is when it isn't this Mac's person's ("Ana's MiniMed 780G"); not known: *Your Pump*.
    /// `whose`: nil = this Mac's person's; blank = not known whose.
    static func name(_ model: String?, whose: String?) -> String {
        let name = model.flatMap { SetCatalog.pumps[$0] ?? PumpCatalog.of($0)?.name }
        guard let whose else { return name ?? L10n.t("Your Pump") }
        if whose.isEmpty { return name ?? L10n.t("Their Pump") }
        return name.map { L10n.t("\(whose)'s \($0)") } ?? L10n.t("\(whose)'s Pump")
    }

    /// A pump's own mode, in full (the card shortens it).
    static func mode(_ m: PumpNamedMode) -> String {
        switch m {
        case .tempTarget: L10n.t("Temp Target")
        case .activity: L10n.t("Activity")
        case .exercise: L10n.t("Exercise")
        case .hypo: L10n.t("Hypo")
        case .eatingSoon: L10n.t("Eating Soon")
        case .sleep: L10n.t("Sleep")
        }
    }

    /// What a running `state` is called: its title, and for a mode her name, else the pump's, never another pump's.
    static func state(_ state: PumpCard.State, of pump: PumpState, model: String?, look: PumpLook) -> String {
        switch state.kind {
        case .pauseOver: return L10n.t("Insulin still suspended")
        case .stopped, .paused, .limited, .manual: return PumpWords.of(model).status(state.kind).title
        default:
            if let hers = look.modeNames[state.kind] { return hers }
            let own = pump.source.map { PumpNamedMode.of($0, model: model).filter { $0.kind == state.kind } } ?? []
            if own.count == 1 { return mode(own[0]) }
            return CardWords.current.modeName(state.name, state.kind)
        }
    }

    /// The status as the renderer knows its icon.
    static func floor(_ kind: OverrideKind) -> FloorKind? {
        switch kind {
        case .stopped: .stopped
        case .paused, .pauseOver: .paused
        case .limited: .limited
        case .manual: .manual
        case .more: .more
        case .less: .less
        case .sleep: .sleep
        case .bolus, .extended, .treatment: nil
        }
    }

    /// "2 min", "3 h 10 min", "3 days".
    static func age(_ s: Int64) -> String {
        s >= 2 * 86_400 ? SetTypeLook.days(Int(s / 86_400)) : Durations.text(Int(s / 60))
    }

    /// "Updated 2 min ago".
    static func updated(_ s: Int64) -> String {
        s < 60 ? L10n.t("Updated just now") : L10n.t("Updated \(age(s)) ago")
    }

    /// "112u · about 2 days left", "80 % · about 4 days left"; nil = not known now.
    static func left(_ part: PumpCard.Part?) -> String? {
        guard let part else { return nil }
        let amount: String
        if part.kind == .insulin {
            if let units = part.units {
                amount = "\(Int(clamping: max(0, units)))u"
            } else if let floor = part.atLeast {
                return ">\(Int(clamping: floor))u"  // no time is known beside it
            } else {
                return nil
            }
        } else {
            guard let pct = part.pct else { return nil }
            amount = CardWords.current.percent(Int(clamping: max(0, pct)))
        }
        if part.charging { return L10n.t("\(amount) · charging") }
        guard let hours = part.leftS.map({ Int($0 / 3600) }), hours >= 1 else { return amount }
        if hours < 24 {
            return hours == 1
                ? L10n.t("\(amount) · about 1 hour left") : L10n.t("\(amount) · about \(hours) hours left")
        }
        let days = hours / 24
        return days == 1 ? L10n.t("\(amount) · about 1 day left") : L10n.t("\(amount) · about \(days) days left")
    }
}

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
