// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The Libre 3's characteristics, by what they carry.
enum SensorChannel: String, CaseIterable, Sendable {
    case command = "2198"
    case challenge = "22CE"
    case certificate = "23FA"
    case control = "1338"
    case status = "1482"
    case events = "1BEE"
    case glucose = "177A"
    case history = "195A"
    /// One value a minute, kept by the sensor and sent again after a gap (the *clinical* stream).
    case minutes = "1AB8"
    case factory = "1D24"

    static let service = uuid("10CC")
    static let securityService = uuid("203A")

    var uuid: String { Self.uuid(rawValue) }

    static func uuid(_ short: String) -> String { "0898\(short)-EF89-11E9-81B4-2A2AE2DBCCE4" }

    /// The sensor's data, all of it: it drops a link after 60 s that listens to fewer (seen on Android, 2026-10-15).
    static let data: [SensorChannel] = [.control, .events, .history, .minutes, .factory, .glucose, .status]
}

/// What waits. One of each at most.
enum SensorTimer: Hashable {
    case handshake, glucose, gap
}

/// The connection as the driver uses it. Operations run one after the other, in this order.
protocol SensorLink: AnyObject {
    func listen(_ channel: SensorChannel)
    func write(_ data: Data, _ channel: SensorChannel)
    /// Drops this connection; the next one is already asked for when this returns.
    func reconnect()
    /// iOS's id of the sensor.
    var sensor: UUID? { get }
    /// It came without a name, and whose it is isn't known yet.
    var isTrial: Bool { get }
    /// It is the one that was scanned.
    func recognised()
    /// The sensor doesn't know us. True: whose it is wasn't known and it is let go, so that says nothing of ours. `counts`: it
    /// says something of whose it is; one that never took a key refuses that too when it is ours.
    func refusedUs(counts: Bool) -> Bool
    /// By its minutes it isn't the one that was scanned: dropped, and tried again only after a long rest.
    func disown()
    /// Another phone's by all signs: dropped, and asked again only after a long rest.
    func retreat()
    /// Drops it and connects no more until asked.
    func close()
    func wait(_ seconds: TimeInterval, _ timer: SensorTimer, then: @escaping () -> Void)
    func cancel(_ timer: SensorTimer)
}

/// What speaks a sensor's language over a link.
protocol SensorDriver: AnyObject {
    /// Connected, and every characteristic is there.
    func connected(_ link: any SensorLink)
    func received(_ data: Data, _ channel: SensorChannel)
    /// A write the sensor refused. True = go on; the link ends otherwise.
    func refused(_ channel: SensorChannel) -> Bool
    /// `bySensor`: it hung up itself; else the radio lost it, Bluetooth went off or we dropped it.
    func disconnected(bySensor: Bool)
}
