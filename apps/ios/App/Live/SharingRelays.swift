// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Where one's own glucose may go out. Decided here alone, and tested: what is made up reaches no real relay, ever.
nonisolated enum SharingRelays: Equatable {
    /// Those of PROTOCOL-v2.
    case real
    /// This one instead, on this computer.
    case only(URL)
    /// None: this version of the app doesn't share.
    case none

    /// `isMadeUp`: the glucose is an example's or a made-up server's, with that server's own `relay`. On a simulator all of it
    /// is, also what comes by the real app's way (libre3sim). `port`: a debug build's `-relay 7447`, tools/relay on this computer.
    static func of(isMadeUp: Bool, relay: URL?, isSimulator: Bool, port: String?) -> SharingRelays {
        guard isMadeUp || isSimulator else { return .real }
        let here = port.flatMap(UInt16.init).flatMap { URL(string: "ws://127.0.0.1:\($0)") }
        return (relay ?? here).map(SharingRelays.only) ?? .none
    }

    /// For the engine: nil = the real ones.
    var instead: [String]? {
        switch self {
        case .real: nil
        case .only(let relay): [relay.absoluteString]
        case .none: []
        }
    }
}
