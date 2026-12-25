// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// From the scan to the first value: what is known of it, and from when on it takes longer than it should.
///
/// Until the sensor has let Sukrara in, nobody can tell *out of reach* from *held by something else*: a Libre 3 has one link
/// and says nothing by radio while something has it (docs/01). Just after a takeover it was at the phone a moment ago, so it
/// is most likely held.
public struct FirstReading: Equatable, Sendable {
    public enum Stage: Equatable, Sendable {
        /// Not found yet, or it hasn't let Sukrara in.
        case looking
        /// It let Sukrara in and is connected: only the value is missing.
        case connected
        /// It knows Sukrara and warms up: from here on it comes back by itself, wherever the app is.
        case warmingUp
    }

    public var stage: Stage
    public var isLate: Bool
    /// Something else read it until the scan.
    public var tookOver: Bool
    /// When that changes if nothing happens; nil = it doesn't.
    public var next: Date?

    /// A sensor nothing holds is found in some 10 s (docs/01, a Mac); Android says it is slow after as long.
    static let found: TimeInterval = 45
    /// A new sensor may not send at once.
    static let foundNew: TimeInterval = 300
    /// Its last minutes come within seconds of the handshake, a live value within one or two minutes.
    static let value: TimeInterval = 180

    /// `isKnown`: it said yes to this iPhone since the scan. `lost`: since when it isn't connected, nil = it is.
    static func of(_ wait: FirstWait, isKnown: Bool, lost: TimeInterval?, warmupEnd: TimeInterval?, now: TimeInterval)
        -> FirstReading
    {
        let ready = warmupEnd ?? 0
        if isKnown, ready > now {
            return FirstReading(
                stage: .warmingUp, isLate: false, tookOver: wait.tookOver, next: Date(timeIntervalSince1970: ready))
        }
        let isConnected = isKnown && lost == nil
        let since = isKnown ? max(wait.since, ready, lost ?? 0) : wait.since
        let late = since + (isConnected ? value : wait.tookOver || isKnown ? found : foundNew)
        return FirstReading(
            stage: isConnected ? .connected : .looking, isLate: now >= late, tookOver: wait.tookOver,
            next: now >= late ? nil : Date(timeIntervalSince1970: late))
    }
}
