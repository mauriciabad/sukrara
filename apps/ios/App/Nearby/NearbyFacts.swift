// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreBluetooth
import Foundation
import SukraraShare

// Bluetooth between two phones (PROTOCOL-v2 "Bluetooth link", "Nearby pairing"), as the screens know it: plain values.

/// Your own glucose to whoever follows you and is near (`SharingFacts.nearby`).
nonisolated struct SharingNearby: Equatable, Sendable {
    enum State: Equatable, Sendable {
        /// A switch is, or there is nobody to share with: nothing is sent.
        case off
        case starting
        /// iOS never asked for Bluetooth here, or the person refused it.
        case notAsked, refused
        case bluetoothOff
        case unsupported
        case on
    }

    /// Connected now, of a follower who proved it.
    struct Device: Equatable, Sendable {
        var follower: Follower.ID
        var isMac: Bool
    }

    var isOn = true
    var state = State.off
    var devices: [Device] = []
    /// The followers whose device was ever near.
    var known: Set<Follower.ID> = []
    /// Until when somebody beside this iPhone can ask to follow; nil = nobody can.
    var pairingEnds: Date?
}

/// The phone of whoever you follow, over Bluetooth (`LinkFacts.nearby`).
nonisolated struct NearbyLinkFacts: Equatable, Sendable {
    enum State: Equatable, Sendable {
        /// Nobody is followed or looked for, or this iPhone has no Bluetooth.
        case none
        case off
        /// Not asked or refused: `PhoneFacts.bluetooth` knows which.
        case notAllowed
        case searching, connected
    }

    /// What both people compare after asking beside their phone.
    struct Code: Equatable, Sendable {
        /// Six digits; nil = their phone hasn't answered yet.
        var digits: String?
        var isSame: Bool
    }

    var state = State.none
    /// A phone nearby that lets somebody ask now.
    var found: PhoneNearby?
    /// Asked beside their phone, and not allowed yet; nil = asked with a link, or not asked.
    var code: Code?
}

/// A phone nearby that lets somebody ask: its own words, not proven before the codes were compared.
nonisolated struct PhoneNearby: Hashable, Sendable {
    /// Their sharing identity.
    var of: String
    var name: String?
    /// It speaks another version, and can't be asked: true = they update, false = this iPhone does.
    var updatesThere: Bool?
}

nonisolated extension FollowerSnapshot {
    var nearbyFacts: NearbyLinkFacts {
        var facts = NearbyLinkFacts()
        facts.state =
            switch nearby {
            case nil: .none
            case .off: .off
            case .unauthorized: .notAllowed
            case .searching: .searching
            case .connected: .connected
            }
        facts.found = nearbyOffer.map {
            PhoneNearby(of: $0.invite.identity, name: $0.wearerName, updatesThere: $0.update.map { $0 == .wearer })
        }
        if case .requested(_, _, let pairing?) = link {
            facts.code = .init(digits: pairing.code, isSame: pairing.confirmed)
        }
        return facts
    }
}

/// THE seam for asking somebody beside this iPhone, beside `Logic`. Its state comes with `Fact.link`.
protocol NearbyFollowing: AnyObject {
    /// Looks for phones that let somebody ask, while a page shows them. Nothing is sent to one that wasn't chosen.
    func search(nearby isOn: Bool) async
    /// The person allowed Bluetooth just now.
    func bluetoothAllowed() async
    /// Asks them. `.used` = it isn't offered any more.
    func join(nearby offer: PhoneNearby, whose: Whose, as name: String) async -> Answer
    /// The person compared the codes. Not the same: it ends here, and nobody is told.
    func compared(isSame: Bool) async -> Answer
}

/// A logic without it.
final class NobodyNearby: NearbyFollowing {
    static let shared = NobodyNearby()

    func search(nearby isOn: Bool) async {}
    func bluetoothAllowed() async {}
    func join(nearby offer: PhoneNearby, whose: Whose, as name: String) async -> Answer { .failure(.noLogic) }
    func compared(isSame: Bool) async -> Answer { .failure(.noLogic) }
}

/// Bluetooth of this iPhone. A simulator has none, and nothing made up goes out over it.
nonisolated enum ThisBluetooth {
    static var isThere: Bool {
        #if targetEnvironment(simulator)
            false
        #else
            true
        #endif
    }
}
