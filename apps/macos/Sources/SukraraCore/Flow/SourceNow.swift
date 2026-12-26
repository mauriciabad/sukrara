// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The pump of a separate account (EasyView), which can't say whose it is (`PumpPerson`), beside the glucose shown now:
/// what *Is this Ana's pump?* asks about, and what was said. Android `WhosePumpState`.
public struct AccountPump: Hashable, Sendable {
    /// The pump source's id: one per account and person it follows.
    public var id: String
    /// Whom the account follows, as it names them.
    public var follows: String?
    /// The id of the person whose glucose shows; nil = this Mac can't tell (Juggluco on the network): nothing is asked, and
    /// the pump stays hidden.
    public var shown: String?
    /// Their name, as their source says it.
    public var shownName: String?
    /// The site their glucose comes from, when that is all that is known of them.
    public var site: String?
    /// Theirs (true), someone else's (false); nil = nobody said it of the person shown now.
    public var said: Bool?

    public init(
        id: String, follows: String? = nil, shown: String? = nil, shownName: String? = nil, site: String? = nil,
        said: Bool? = nil
    ) {
        self.id = id
        self.follows = follows
        self.shown = shown
        self.shownName = shownName
        self.site = site
        self.said = said
    }

    /// Sukrara asks whose it is now.
    public var asks: Bool { shown != nil && said == nil }
}

/// Why a chosen pump doesn't show; it must never look in use (Android `PumpHeld`).
public enum PumpHeld: CaseIterable, Sendable {
    /// Nobody has said whose pump it is, or another person's glucose shows now.
    case notSaid
    /// Somebody said it is someone else's.
    case someoneElses
    /// This Mac can't tell whose glucose it shows, so it can't ask.
    case cantTell
    /// It brings its own glucose, and the glucose comes from elsewhere.
    case ownGlucose
}

/// What Settings › Source knows of the glucose and the pump now (Android `SourceNow`): the hubs' own answers, never what was
/// only chosen. The map (`flow`) and the rows are made of it, so a pump that doesn't show never looks as if it arrived.
public struct SourceNow: Hashable, Sendable {
    /// Where the glucose comes from; nil = nothing chosen.
    public var kind: SourceKind?
    /// The person's name, as the source says it.
    public var name: String?
    /// The Nightscout site's host, for its glucose alone.
    public var site: String?
    /// The newest reading's time; nil = none yet.
    public var latest: Date?
    /// How the glucose comes (`glucose(health:hasReadings:)`).
    public var glucose: FlowNow
    /// The pump in use (`PumpSystem.inUse`).
    public var pump: PumpSystem?
    /// The pump hub's answer.
    public var pumpState: PumpState
    /// EasyView's pump; nil = not signed in, or nobody picked yet.
    public var account: AccountPump?
    /// The followed phone is connected and its own source gives nothing (sources/status.json).
    public var otherStopped: Bool
    /// Where the followed phone gets the glucose; nil = it hasn't said.
    public var otherSource: FlowSource?

    public init(
        kind: SourceKind? = nil, name: String? = nil, site: String? = nil, latest: Date? = nil,
        glucose: FlowNow = .waiting, pump: PumpSystem? = nil, pumpState: PumpState = .none,
        account: AccountPump? = nil, otherStopped: Bool = false, otherSource: FlowSource? = nil
    ) {
        self.kind = kind
        self.name = name
        self.site = site
        self.latest = latest
        self.glucose = glucose
        self.pump = pump
        self.pumpState = pumpState
        self.account = account
        self.otherStopped = otherStopped
        self.otherSource = otherSource
    }

    /// The pump comes with the glucose: one service brings both, so one row.
    public var together: Bool { pump?.source != nil && pump?.source == kind }

    /// The hub reads this pump's own source.
    private var reads: Bool { pump != nil && pumpState.source.flatMap { PumpSystem.of(pump: $0.id) } == pump }

    /// When the pump last spoke (epoch s); nil = nothing of it shows.
    public var pumpAt: Int64? { reads ? pumpState.status?.t : nil }

    public func pumpLink(_ now: Int64) -> PumpLink? { reads && pumpState.status != nil ? pumpState.link(now) : nil }

    /// Why the pump doesn't show; nil = it does, or only its data is missing.
    public var held: PumpHeld? {
        guard let pump, kind != nil else { return nil }
        if pump.apart(kind) { return .ownGlucose }
        guard pump == .medtrum else { return nil }
        guard let account else { return .notSaid }
        if account.shown == nil { return .cantTell }
        return switch account.said {
        case true: nil
        case false: .someoneElses
        default: .notSaid
        }
    }

    /// The map's state at `now` (epoch s).
    public func flow(_ now: Int64) -> FlowState {
        var s = FlowState(source: kind.map(FlowSource.init), pump: flowPump)
        s.name = name
        s.pumpHeld = held != nil
        s.pumpSaid = account?.said == true
        s.otherSource = kind == .sukrara ? otherSource : nil
        func link(_ l: FlowLink, _ now: FlowNow) { if now != .works { s.links[l] = now } }
        switch kind {
        case nil: break
        case .lanJuggluco: link(.juggluco, glucose)
        case .nightscout, .libreLinkUp, .dexcomShare: link(.account, glucose)
        case .miniMed: link(.careLink, glucose)
        case .sukrara: if otherStopped { link(.otherSource, .broken) } else { link(.other, glucose) }
        }
        if let pump, !together, !pump.unread, held == nil { link(.pumpApp, pumpNow(now)) }
        return s
    }

    private func pumpNow(_ now: Int64) -> FlowNow {
        guard pumpAt != nil else { return .waiting }
        return pumpLink(now) == .fresh ? .works : .broken
    }

    /// A pump that only comes with the glucose is drawn once it speaks, or was chosen; a site without one draws none.
    private var flowPump: FlowPump? {
        switch pump {
        case nil: nil
        case .nightscout: reads || held != nil ? .nightscout : nil
        case .tandem, .tandemMobi: .tandem
        case let pump?: FlowPump(rawValue: pump.rawValue)
        }
    }

    /// How an online source's glucose comes, by its state (sources/health.json): only `works` may look as if data came, and
    /// nothing is broken before the first reading unless the source says so.
    public static func glucose(health: SourceHealth.State, hasReadings: Bool) -> FlowNow {
        switch health {
        case .connecting: .waiting
        case .live, .late, .warmingUp: hasReadings ? .works : .waiting
        case .noNewReadings: hasReadings ? .broken : .waiting
        case .offline, .unreachable, .signedOut, .rateLimited, .actionNeeded, .notShared, .stopped, .maintenance:
            .broken
        }
    }
}
