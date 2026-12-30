// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import Network
import SukraraCore

/// Juggluco's web server (Juggluco › Settings › Web server, "Local only" off) as this Mac reads it on the home network.
/// Pure: requests to build and answers to parse; `JugglucoLanSource` does the I/O.
///
/// - `GET /api/v1/status.json` → `"name": "juggluco"` identifies the server (Juggluco has no Bonjour).
/// - `GET /api/v1/entries.json?count=N&interval=0` → the history, every minute (Nightscout entries; `delta` is the
///   sensor's rate × 5, `direction` "" = no rate).
/// - `GET /x/live` → Server-Sent Events, one `glucose` event per new reading (`timestamp` s, `glucoseMgDl`,
///   `rateMgDlPerMinute`, `sensorId`).
/// - `GET /sgv.json?count=1&sensor=Y` → the newest entry with `sensor_status` "dd-mm-yy HH:MM (…)": the running
///   sensor's start in the phone's local time (Android's Juggluco source reads the same).
/// - `GET /x/stream?header&mg/dL&starttime=…&endtime=…` → every value of every sensor, with its name: the only answer with
///   two sensors' values side by side (#374). The live stream has a number for the sensor, the history one sensor at a time.
/// - The API secret travels as `api-secret: sha1hex(secret)`.
public enum JugglucoApi {
    /// Juggluco's web server port.
    public static let port = 17580
    /// The history asked at the first connection (a day of minutes) and after a reconnect.
    public static let firstCount = 1600
    public static let againCount = 180
    /// The most a reconnect asks for: a sensor's life (15 days and one of margin), as Android's first history.
    public static let gapCount = 16 * 24 * 60

    public static func sha1hex(_ secret: String) -> String {
        Insecure.SHA1.hash(data: Data(secret.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    /// The headers of every request: the hashed secret when one is set.
    public static func headers(secret: String) -> [String: String] {
        secret.isEmpty ? [:] : ["api-secret": sha1hex(secret)]
    }

    /// `http://<host>:<port>` for an address in a private range; nil for anything else (a public address, a name).
    public static func base(_ address: LanAddress, port: Int = port) -> URL? {
        guard address.isPrivate else { return nil }
        return URL(string: "http://\(address):\(port)")
    }

    public static func statusURL(_ base: URL) -> URL { base.appending(path: "api/v1/status.json") }

    public static func entriesURL(_ base: URL, count: Int) -> URL {
        base.appending(path: "api/v1/entries.json").appending(queryItems: [
            URLQueryItem(name: "count", value: String(count)), URLQueryItem(name: "interval", value: "0"),
        ])
    }

    /// One page of the read-back of everything (#299): readings before `beforeMs` (epoch ms; Juggluco compares whole
    /// seconds, `$lt` leaves that second out) from every sensor Juggluco stored (its `getitems` walks them all, newest
    /// first), `historyPage` at most, `historyInterval` seconds apart (Juggluco's own default thinning: about one every
    /// 5 minutes). Juggluco decodes `%5B`, `%5D` and `%24` in the query (watchserver.cpp `rewriteperc`).
    public static func historyURL(_ base: URL, beforeMs: Int64) -> URL {
        base.appending(path: "api/v1/entries.json").appending(queryItems: [
            URLQueryItem(name: "count", value: String(historyPage)),
            URLQueryItem(name: "interval", value: String(historyInterval)),
            URLQueryItem(name: "find[date][$lt]", value: String(beforeMs)),
        ])
    }

    /// The read-back's page and the seconds between its readings.
    public static let historyPage = 5000
    public static let historyInterval = 270

    public static func liveURL(_ base: URL) -> URL { base.appending(path: "x/live") }

    public static func sensorURL(_ base: URL) -> URL {
        base.appending(path: "sgv.json").appending(queryItems: [
            URLQueryItem(name: "count", value: "1"), URLQueryItem(name: "sensor", value: "Y"),
        ])
    }

    /// Juggluco publishes no wear length or warm-up: the defaults (`SensorTiming`, the Libre 3 / 3 Plus ones), as
    /// Android's Juggluco source.
    public static let wearSeconds = Int(SensorTiming.defaultWear)
    public static let warmupSeconds = Int(SensorTiming.defaultWarmup)

    /// The running sensor from `sgv.json?sensor=Y`: its start (`sensor_status` "09-10-26 08:05 (9d 3h)", the phone's
    /// local time, taken as this Mac's: they share the home network), end and warm-up. nil without one.
    public static func sensor(_ data: Data, zone: TimeZone = .current) -> WearerSensor? {
        guard let list = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]],
            let status = list.first?["sensor_status"] as? String, status.count >= 14
        else { return nil }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = zone
        f.dateFormat = "dd-MM-yy HH:mm"
        guard let date = f.date(from: String(status.prefix(14))) else { return nil }
        let start = Int(date.timeIntervalSince1970)
        return WearerSensor(start: start, end: start + wearSeconds, warmupEnd: start + warmupSeconds)
    }

    /// A live event's `sensorId` (a new one = a new sensor in Juggluco: its start is read again), nil without one.
    public static func liveSensorId(_ data: Data) -> Int? {
        guard let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        return (obj["sensorId"] as? NSNumber)?.intValue
    }

    /// Whether `error` is macOS refusing this app the local network (System Settings › Privacy & Security › Local
    /// Network off): the failed connection's path, which URLSession puts in the error (or an underlying one), is
    /// unsatisfied with "local network denied". Anything else (nothing there, a timeout) is not.
    public static func isLocalNetworkDenied(_ error: any Error) -> Bool {
        if let e = error as? JugglucoError { return e == .localNetworkDenied }
        var next: NSError? = error as NSError
        var depth = 0
        while let ns = next, depth < 4 {
            for value in ns.userInfo.values {
                let object = value as AnyObject
                if let path = object as? nw_path_t,
                    nw_path_get_unsatisfied_reason(path) == nw_path_unsatisfied_reason_local_network_denied
                {
                    return true
                }
            }
            next = ns.userInfo[NSUnderlyingErrorKey] as? NSError
            depth += 1
        }
        return false
    }
    /// Whether a status answer is Juggluco's.
    public static func isJuggluco(status data: Data) -> Bool {
        guard let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return false }
        return (obj["name"] as? String)?.lowercased() == "juggluco"
    }

    /// Nightscout entries → readings, oldest first. Throws on an answer that isn't a list of entries, or that has
    /// entries written by Sukrara (that server isn't Juggluco: never read our own values back as new).
    public static func entries(_ data: Data, now: Date) throws -> [Reading] {
        guard let list = try JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
            throw JugglucoError.badAnswer
        }
        if list.contains(where: { ($0["device"] as? String) == "Sukrara" }) { throw JugglucoError.notJuggluco }
        return list.compactMap { reading(entry: $0, now: now) }.sorted { $0.t < $1.t }
    }

    /// One Nightscout entry.
    static func reading(entry e: [String: Any], now: Date) -> Reading? {
        guard let ms = (e["date"] as? NSNumber)?.doubleValue, let sgv = (e["sgv"] as? NSNumber)?.doubleValue
        else { return nil }
        let direction = (e["direction"] as? String) ?? ""
        let rate = direction.isEmpty ? nil : (e["delta"] as? NSNumber).map { $0.doubleValue / 5 }
        return reading(t: ms / 1000, mgdl: sgv, rate: rate, now: now)
    }

    /// The short names of the sensors in a list of entries: `_id` is "3MH00ABCDE#1234" (watchserver.cpp writes the sensor's
    /// name and the reading's number). None for a server that names them another way.
    public static func sensors(_ data: Data) -> Set<String> {
        guard let list = (try? JSONSerialization.jsonObject(with: data)) as? [[String: Any]] else { return [] }
        return Set(
            list.compactMap { e in
                guard let id = e["_id"] as? String, let end = id.lastIndex(of: "#"), end > id.startIndex else {
                    return nil
                }
                return String(id[..<end])
            })
    }

    /// An answer with no entry at all.
    static func isEmptyList(_ data: Data) -> Bool {
        ((try? JSONSerialization.jsonObject(with: data)) as? [Any])?.isEmpty == true
    }

    /// One SSE `glucose` event's data line (without "data:") → a reading, or nil.
    public static func live(_ data: Data, now: Date) -> Reading? {
        guard let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
            let t = (obj["timestamp"] as? NSNumber)?.doubleValue,
            let mgdl = (obj["glucoseMgDl"] as? NSNumber)?.doubleValue
        else { return nil }
        return reading(t: t, mgdl: mgdl, rate: (obj["rateMgDlPerMinute"] as? NSNumber)?.doubleValue, now: now)
    }

    /// A value as stored: none for a number that isn't a measurement (0, negative, NaN, absurd), a time before 1970 or in the
    /// future; LO / HI as the flags (`GlucoseRange.normalised`).
    static func reading(t: Double, mgdl: Double, rate: Double?, now: Date) -> Reading? {
        guard t.isFinite, t >= 0, mgdl.isFinite, mgdl >= 1, mgdl <= 1000, t <= now.timeIntervalSince1970 + 60
        else {
            return nil
        }
        let r = rate.flatMap { $0.isFinite ? $0 : nil }
        return GlucoseRange.normalised(
            Reading(t: Date(timeIntervalSince1970: t.rounded()), mgdl: Int(mgdl.rounded()), sensorRate: r))
    }
}

extension [Reading] {
    /// These are the readings `stored` has: of the ones taken near one of them (a minute), most are that same one, to the
    /// second and the value. Two sensors read at different seconds; where they don't, their values differ.
    func agree(with stored: [Reading]) -> Bool {
        let held = Dictionary(stored.map { ($0.t, $0.mgdl) }, uniquingKeysWith: { a, _ in a })
        let minutes = Set(stored.map { Int($0.t.timeIntervalSince1970) / 60 })
        let near = filter { r in
            let m = Int(r.t.timeIntervalSince1970) / 60
            return minutes.contains(m) || minutes.contains(m - 1) || minutes.contains(m + 1)
        }
        return !near.isEmpty && near.filter { held[$0.t] == $0.mgdl }.count * 2 >= near.count
    }
}

/// Server-Sent Events, line by line: the `data:` of each `glucose` event (Juggluco sends one data line per event).
public struct SseParser: Sendable {
    private var event = "message"

    public init() {}

    /// The event data when `line` completes a `glucose` event, else nil.
    public mutating func feed(_ line: String) -> Data? {
        if line.isEmpty {
            event = "message"
            return nil
        }
        if line.hasPrefix("event:") {
            event = line.dropFirst(6).trimmingCharacters(in: .whitespaces)
            return nil
        }
        guard line.hasPrefix("data:") else { return nil }
        defer { event = "message" }
        return event == "glucose" ? Data(line.dropFirst(5).trimmingCharacters(in: .whitespaces).utf8) : nil
    }
}

public enum JugglucoError: Error, Equatable, Sendable {
    case badAnswer
    case notJuggluco
    /// 401 / 403: the API secret is missing or wrong.
    case unauthorized
    case status(Int)
    /// macOS doesn't let Sukrara use the local network (Privacy & Security › Local Network).
    case localNetworkDenied
}

/// An IPv4 address.
public struct LanAddress: Sendable, Hashable, CustomStringConvertible {
    public let value: UInt32

    public init(_ value: UInt32) { self.value = value }

    /// "192.168.1.23" → the address; nil for anything else (names, IPv6, ports).
    public init?(_ text: String) {
        let parts = text.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 4 else { return nil }
        var v: UInt32 = 0
        for p in parts {
            guard p.count <= 3, p.allSatisfy(\.isASCII), let n = UInt32(p), n <= 255 else { return nil }
            v = v << 8 | n
        }
        value = v
    }

    public var description: String {
        "\(value >> 24).\((value >> 16) & 255).\((value >> 8) & 255).\(value & 255)"
    }

    /// The home-network ranges (RFC 1918): 10/8, 172.16/12, 192.168/16. Only these are ever contacted in plain http.
    public var isPrivate: Bool {
        value >> 24 == 10 || value >> 20 == 0xAC1 || value >> 16 == 0xC0A8
    }
}

/// One of the Mac's IPv4 interfaces.
public struct LanInterface: Sendable, Equatable {
    public var address: LanAddress
    public var netmask: LanAddress
    public var up: Bool
    public var loopback: Bool

    public init(address: LanAddress, netmask: LanAddress, up: Bool = true, loopback: Bool = false) {
        self.address = address
        self.netmask = netmask
        self.up = up
        self.loopback = loopback
    }

    /// The other hosts of the networks of `interfaces` worth probing: up, not loopback, private ranges only (no
    /// link-local 169.254, nothing public), at most /22 (1022 hosts) each, never the Mac itself.
    public static func hosts(_ interfaces: [LanInterface]) -> [LanAddress] {
        var seen = Set<LanAddress>()
        var out: [LanAddress] = []
        for i in interfaces where i.up && !i.loopback && i.address.isPrivate {
            let size = ~i.netmask.value
            guard size >= 3, size <= 1023 else { continue }
            let net = i.address.value & i.netmask.value
            for h in 1..<size where net | h != i.address.value {
                let a = LanAddress(net | h)
                if seen.insert(a).inserted { out.append(a) }
            }
        }
        return out
    }

    /// The Mac's IPv4 interfaces now (`getifaddrs`). Of an iPhone only Wi-Fi and its own hotspot: a carrier's network has private
    /// addresses too, and nobody's Juggluco.
    public static func current() -> [LanInterface] {
        var out: [LanInterface] = []
        var ifap: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifap) == 0, let first = ifap else { return [] }
        defer { freeifaddrs(ifap) }
        for ptr in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let ifa = ptr.pointee
            guard let addr = ifa.ifa_addr, addr.pointee.sa_family == UInt8(AF_INET), let mask = ifa.ifa_netmask
            else { continue }
            #if os(iOS)
                let name = String(cString: ifa.ifa_name)
                guard name.hasPrefix("en") || name.hasPrefix("bridge") else { continue }
            #endif
            func v4(_ p: UnsafeMutablePointer<sockaddr>) -> UInt32 {
                p.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { UInt32(bigEndian: $0.pointee.sin_addr.s_addr) }
            }
            out.append(
                LanInterface(
                    address: LanAddress(v4(addr)), netmask: LanAddress(v4(mask)),
                    up: ifa.ifa_flags & UInt32(IFF_UP) != 0, loopback: ifa.ifa_flags & UInt32(IFF_LOOPBACK) != 0))
        }
        return out
    }
}
