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
    /// Always show the handover warning before presenting the NFC sheet.
    case scan
    case libreAppHasIt
    /// The account a new sensor will belong to.
    case accountForNew
    case stopLibreApp
    /// The sensor was scanned, and no first reading comes.
    case noAnswer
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
    case findNearby(Whose)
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
    /// A package's (`StartPlace`), by its id: offered on the first page, or asked right before home.
    case place(String, isOffered: Bool)

    /// The steps so far with an opened invite on top; nil = it was answered or isn't wanted. *Back* leads to where the
    /// person was.
    static func path(_ steps: [StartStep], with invite: OpenedInvite?) -> [StartStep] {
        switch invite {
        // an answered one's page stays until the next step comes
        case nil: Array(steps.prefix { $0 != .openedInvite })
        case .lookingUp, .failed: withoutInvite(steps) + [.openedInvite]
        case .found(let invite): withoutInvite(steps) + [.follow(invite, .theirs)]
        }
    }

    /// Where the person was before the invite on top. A newer one takes its place.
    fileprivate static func withoutInvite(_ steps: [StartStep]) -> [StartStep] {
        let before = steps.prefix { $0 != .openedInvite }
        if case .follow? = before.last { return before.dropLast() }
        return Array(before)
    }

    /// It is asked once a source is chosen: whoever was here when an invite came goes on here.
    fileprivate var isAfterSource: Bool {
        switch self {
        case .silentLow, .permissions, .permissionsOff, .sensor, .levels: true
        case .place(_, let isOffered): !isOffered
        case .whereFrom, .followSomeone, .scanCode, .findNearby, .follow, .openedInvite, .account: false
        }
    }

    /// What comes once the source is chosen; nil = home.
    static func afterSource(_ source: SourceFacts, _ phone: PhoneFacts) -> StartStep? {
        if !phone.setUp { return .silentLow }
        if source.readsSensor, phone.bluetooth == .notAsked { return .permissions }
        return afterPermissions(source, phone)
    }

    /// What comes when the permissions are settled: the scan's page is read before iOS's sheet covers it; with an account, the
    /// alert levels. nil = home: someone who follows another Sukrara has the levels from there.
    static func afterPermissions(_ source: SourceFacts, _ phone: PhoneFacts) -> StartStep? {
        if source.readsSensor { return .sensor(.scan) }
        return phone.setUp || source.isLinked ? nil : .levels
    }

    /// Where a first start that iOS ended goes on: at the step the facts say. Empty = its first page; nil = nothing is
    /// left to ask.
    static func resumed(_ source: SourceFacts, _ phone: PhoneFacts) -> [StartStep]? {
        guard source.person != nil else { return [] }
        if source.readsSensor {
            switch source.pairing {
            case .none: break
            case .libreAppHasIt: return [.sensor(.scan), .sensor(.libreAppHasIt)]
            case .signedIn: return [.sensor(.scan), .sensor(.stopLibreApp)]
            case .paired: return phone.setUp ? nil : [.levels]
            }
        }
        guard phone.setUp || (phone.notifications != .notAsked && phone.alarms != .notAsked) else {
            return [.silentLow]
        }
        if source.readsSensor {
            return phone.bluetooth == .notAsked ? [.permissions] : [.sensor(.scan)]
        }
        if phone.setUp { return nil }
        if !phone.canAlert(readsSensor: false) { return [.permissionsOff] }
        return source.isLinked ? nil : [.levels]
    }
}

/// The way through the first start: the steps its `NavigationStack` shows, and what the facts do to them.
nonisolated struct StartWay: Equatable, Sendable {
    /// What the way goes by.
    struct Facts: Equatable, Sendable {
        /// The logic and iOS have told what is so.
        var isKnown = false
        var invite: OpenedInvite?
        /// `AppModel.asked`.
        var asked: String?
        var source = SourceFacts()
        var phone = PhoneFacts()
    }

    /// The person changes it too, with a row or *Back*.
    var path: [StartStep] = []
    private var before = Facts()

    init(path: [StartStep] = []) { self.path = path }

    /// The facts are these now. true = nothing is left to ask.
    mutating func take(_ now: Facts) -> Bool {
        defer { before = now }
        var isOver = false
        if now.isKnown, !before.isKnown {
            // whoever was quicker than iOS goes on from there
            if StartStep.withoutInvite(path).isEmpty || now.asked != nil {
                if let steps = StartStep.resumed(now.source, now.phone) { path = steps } else { isOver = true }
            }
            // over: home shows the invite
            path = isOver ? [] : StartStep.path(path, with: now.invite)
        } else if now.invite != before.invite {
            path = StartStep.path(path, with: now.invite)
        }
        // asked, also when the answer came after *Back*: the request is out, and the way on is after it
        if before.isKnown, now.asked != nil, now.asked != before.asked {
            let steps = StartStep.withoutInvite(path)
            if now.source.isLinked {
                // no way back to another source: home has *Cancel Request*. What was answered before isn't asked again
                if let next = StartStep.resumed(now.source, now.phone) { path = next } else { isOver = true }
            } else if steps.last?.isAfterSource == true {
                path = steps
            } else {
                chosen(now.source, now.phone)
            }
        }
        // home comes by itself where the first start was over before
        return isOver && !now.phone.setUp
    }

    /// The source is chosen, and what is asked next lies on top.
    mutating func chosen(_ source: SourceFacts, _ phone: PhoneFacts) {
        if let next = StartStep.afterSource(source, phone) { path.append(next) }
    }
}

/// TestFlight counts from upload. Counting from the build instead gives at least two weeks' notice.
nonisolated enum BetaBuild {
    static func needsUpdate(
        at now: Date, built: String? = Bundle.main.object(forInfoDictionaryKey: "SukraraBetaBuilt") as? String
    ) -> Bool {
        guard let built, let seconds = TimeInterval(built), seconds > 0 else { return false }
        return now.timeIntervalSince1970 - seconds >= 76 * 86400
    }
}
