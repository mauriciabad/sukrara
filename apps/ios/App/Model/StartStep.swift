// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What fills the app's window. There is always a page: just after it was started, iOS may take minutes to say what it
/// allows, so no page waits for that (`phone.setUp` is the app's own).
nonisolated enum AppPage: Equatable, Sendable {
    case start
    case home

    /// `before`: the page until now.
    static func of(
        isReady: Bool, why: WhyFacts.State, source: SourceFacts, link: LinkFacts, phone: PhoneFacts, before: AppPage
    ) -> AppPage {
        // home says *Starting…*, and what a build without logic is; the first question of a first start needs nothing
        if why == .noLogic { return .home }
        guard isReady else { return phone.setUp ? .home : .start }
        guard phone.setUp else { return .start }
        // no source: the first start, whatever was set up before. How a request ended is said first, by home.
        if source.person == nil { return link.state == .none ? .start : .home }
        // chosen in the first start, which goes on with the scan. A sensor forgotten in Settings takes nobody out of there
        return source.lacksSensor && before == .start ? .start : .home
    }
}

/// The steps that pair a sensor: in the first start, and from home for a new one.
nonisolated enum SensorStep: Hashable, Sendable {
    /// `atOnce`: iOS's scan sheet opens with the page, for the person just asked for it.
    case scan(atOnce: Bool)
    case libreAppHasIt
    /// The account a new sensor will belong to.
    case accountForNew
    case stopLibreApp
}

/// What a step of the pairing led to.
nonisolated enum SensorAnswer: Hashable, Sendable {
    case next(SensorStep)
    case paired
    /// *Keep It in the Libre App*.
    case left
}

/// The steps of the first start. Someone who follows: invite, silent mode, permissions, home. Someone with a sensor:
/// where from, silent mode, permissions, the scan (and the Libre app, if it has the sensor), levels, home. What was
/// answered in an earlier first start isn't asked again.
nonisolated enum StartStep: Hashable, Sendable {
    case whereFrom
    /// Someone else, or your own other phone.
    case followSomeone(Whose)
    case scanCode(Whose)
    case follow(InviteFacts, Whose)
    /// The invite of a link that was opened, while it is looked up.
    case openedInvite
    /// The account or site whose glucose it is.
    case account(SourceKind, Whose)
    case silentLow
    case permissions
    case permissionsOff
    case sensor(SensorStep)
    case levels

    /// The steps so far with an opened invite on top; nil = it was answered or isn't wanted. *Back* leads to where the
    /// person was.
    static func path(_ steps: [StartStep], with invite: OpenedInvite?) -> [StartStep] {
        let before = steps.prefix { $0 != .openedInvite }
        return switch invite {
        case nil: Array(before)
        case .lookingUp, .failed: before + [.openedInvite]
        case .found(let invite): before + [.follow(invite, .theirs)]
        }
    }

    /// What comes once the source is chosen; nil = home.
    static func afterSource(_ source: SourceFacts, _ phone: PhoneFacts) -> StartStep? {
        if !phone.setUp { return .silentLow }
        if source.readsSensor, phone.bluetooth == .notAsked { return .permissions }
        return afterPermissions(source)
    }

    /// What comes when the permissions are settled: the scan's page is read before iOS's sheet covers it. nil = home, for someone who follows is done.
    static func afterPermissions(_ source: SourceFacts) -> StartStep? {
        source.readsSensor ? .sensor(.scan(atOnce: false)) : nil
    }

    /// Where a first start that iOS ended goes on: at the step the facts say. Empty = its first page; nil = nothing is
    /// left to ask.
    static func resumed(_ source: SourceFacts, _ phone: PhoneFacts) -> [StartStep]? {
        guard source.person != nil else { return [] }
        if source.readsSensor {
            switch source.pairing {
            case .none: break
            case .libreAppHasIt: return [.sensor(.scan(atOnce: false)), .sensor(.libreAppHasIt)]
            case .signedIn: return [.sensor(.scan(atOnce: false)), .sensor(.stopLibreApp)]
            case .paired: return phone.setUp ? nil : [.levels]
            }
        }
        guard phone.setUp || (phone.notifications != .notAsked && phone.alarms != .notAsked) else {
            return [.silentLow]
        }
        if source.readsSensor {
            return phone.bluetooth == .notAsked ? [.permissions] : [.sensor(.scan(atOnce: false))]
        }
        return phone.setUp || phone.canAlert(readsSensor: false) ? nil : [.permissionsOff]
    }
}
