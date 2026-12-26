// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Which LibreView the sensor's glucose may go to. Decided here alone, and tested: what isn't a person's own never reaches the real
/// one, where a doctor reads it.
nonisolated enum LibreViewPlace: Equatable {
    case real
    /// A made-up one on this computer (tools/librelinkup-probe/fake.py).
    case only(URL)
    /// None: this build doesn't send.
    case none

    /// `isMadeUp`: the glucose is an example's or a made-up server's. A debug build and a simulator never ask the real one either,
    /// whatever they read. `url`: `LIBREVIEW_URL` in the environment. `isOpen`: this build may ask the real one at all (`isOpen`).
    static func of(isMadeUp: Bool, isDebug: Bool, isSimulator: Bool, isOpen: Bool = true, url: String?)
        -> LibreViewPlace
    {
        guard isMadeUp || isDebug || isSimulator else { return isOpen ? .real : .none }
        guard let url = url.flatMap(URL.init(string:)), isHere(url) else { return .none }
        return .only(url)
    }

    /// Whether LibreView is in this build: `SUKRARA_LIBREVIEW` in Config/App.xcconfig, the one place that decides it. Without it the
    /// row is greyed, and nobody can turn it on.
    static var isInThisBuild: Bool { Bundle.main.object(forInfoDictionaryKey: "SukraraLibreView") as? String == "YES" }

    static func isHere(_ url: URL) -> Bool {
        url.scheme == "http" && ["127.0.0.1", "localhost"].contains(url.host() ?? "") && url.user() == nil
    }

    /// Whether something may be sent to `url`: asked again at every request, for a server says itself where the next one goes.
    func allows(_ url: URL) -> Bool {
        switch self {
        case .real: url.scheme == "https"
        case .only: Self.isHere(url)
        case .none: false
        }
    }
}
