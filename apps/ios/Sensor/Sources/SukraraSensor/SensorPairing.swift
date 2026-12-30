// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import SukraraCore

/// A sensor this iPhone may read: what the scan answered and what the first connection made of it. Secret (`pin`,
/// `key`): only in the Keychain, never in a log.
public struct SensorPairing: Codable, Equatable, Sendable {
    public var serial: String
    /// 12 hex digits, upper case: the name it advertises.
    public var address: String
    var pin: Data
    /// Epoch s on this phone's clock; 0 = not known until its first count.
    public var start: TimeInterval
    /// Minutes.
    public var warmup: Int
    public var wear: Int
    /// What later connections prove themselves with; nil until the sensor said yes to one.
    var key: Data?
    /// Keys that were sent to a sensor and got no answer: it may have said yes to any of them. By iOS's id of the sensor they
    /// were made with, for it may be another person's; the newest last.
    var unproven: [UUID: [Data]]?
    /// iOS's own id of it on this iPhone.
    var peripheral: UUID?
    /// The id by which NFC knows it, as iOS gives it.
    public var tag: Data?
    /// Sensors that said another name, by iOS's ids: never tried again.
    var others: Set<UUID>?
    /// Those that are another person's by all signs but their name, and when each may be tried again (epoch s): one's own
    /// sensor may have had a bad hour.
    var doubted: [UUID: TimeInterval]?
    /// When it said that it ended (epoch s).
    public var ended: TimeInterval?
    /// From the scan until its first value was here; nil since then.
    var wait: FirstWait?
    /// When it was scanned here last (epoch s): what it told before, whoever read it then has. nil: scanned with a version that
    /// didn't keep it.
    var scanned: TimeInterval?
    /// Since when it turns this iPhone away (epoch s), though it had said yes before; nil once it says yes again.
    var refused: TimeInterval?

    /// It said yes to this iPhone since the scan.
    var isProven: Bool { key != nil }

    var warmupEnd: TimeInterval { start + TimeInterval(warmup * 60) }
    var end: TimeInterval { start + TimeInterval(wear * 60) }

    /// The same for the same sensor, and says nothing of which one.
    var mark: String { SHA256.hash(data: Data(serial.utf8)).prefix(8).map { String(format: "%02x", $0) }.joined() }

    /// All a log may say of which sensor it is.
    var shortSerial: String { "…" + serial.suffix(3) }
}

/// A sensor was scanned and hasn't given a value yet.
struct FirstWait: Codable, Equatable, Sendable {
    /// The scan (epoch s).
    var since: TimeInterval
    /// It was running before: something else read it.
    var tookOver: Bool
    /// When it first said yes.
    var yes: TimeInterval?
}

/// Where secrets are kept: the Keychain, or a dictionary in tests.
public protocol SecretStore {
    /// Nil = there is none. Throws when it can't be told now (before the first unlock after a restart).
    func read(_ name: String) throws -> Data?
    func write(_ data: Data, _ name: String) throws
    func remove(_ name: String) throws
}

public struct KeychainError: Error { let status: OSStatus }

/// Readable with the phone locked, once it was unlocked after a restart; never in a backup or on another device.
public struct Keychain: SecretStore {
    private let service: String

    public init(service: String = "app.mauri.sukrara.sensor") { self.service = service }

    private func query(_ name: String) -> [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: service, kSecAttrAccount: name]
    }

    public func read(_ name: String) throws -> Data? {
        var q = query(name)
        q[kSecReturnData] = true
        var out: CFTypeRef?
        let status = SecItemCopyMatching(q as CFDictionary, &out)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess else { throw KeychainError(status: status) }
        return out as? Data
    }

    public func write(_ data: Data, _ name: String) throws {
        let values: [CFString: Any] = [
            kSecValueData: data, kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        var status = SecItemUpdate(query(name) as CFDictionary, values as CFDictionary)
        if status == errSecItemNotFound {
            status = SecItemAdd(query(name).merging(values) { $1 } as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw KeychainError(status: status) }
    }

    public func remove(_ name: String) throws {
        let status = SecItemDelete(query(name) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw KeychainError(status: status) }
    }
}
