// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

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
