// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Security

/// Where the person's own devices keep a sharing identity between them, so that a new iPhone can bring the followers along.
nonisolated protocol IdentityKeeping: Sendable {
    /// Without their keys.
    func all() throws -> [KeptIdentity]
    func key(of id: KeptIdentity.ID) throws -> String?
    /// Does nothing when it is there already.
    func keep(_ key: String, as id: KeptIdentity.ID, name: String?) throws
    func forget(_ id: KeptIdentity.ID) throws
}

/// Nobody's: a test, or a version that can't.
nonisolated struct NoCloud: IdentityKeeping {
    func all() throws -> [KeptIdentity] { [] }
    func key(of id: KeptIdentity.ID) throws -> String? { nil }
    func keep(_ key: String, as id: KeptIdentity.ID, name: String?) throws {}
    func forget(_ id: KeptIdentity.ID) throws {}
}

/// iCloud's keychain: Apple passes it on between the person's devices so that not even Apple can read it. With *Passwords &
/// Keychain* off in iCloud's settings it stays on this iPhone, and nothing tells an app so.
nonisolated struct IdentityInCloud: IdentityKeeping {
    private struct Item: Codable, Equatable {
        var v = 1
        var key: String
        var name: String?
    }

    /// Not the service of what never leaves the iPhone.
    private let service: String

    init(service: String = "app.mauri.sukrara.identity") { self.service = service }

    private var one: [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
            kSecAttrSynchronizable as String: true,
        ]
    }

    private func one(_ id: String) -> [String: Any] { one.merging([kSecAttrAccount as String: id]) { $1 } }

    func all() throws -> [KeptIdentity] {
        let ask: [String: Any] = [
            kSecReturnAttributes as String: true, kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitAll,
        ]
        var found: AnyObject?
        let status = SecItemCopyMatching(one.merging(ask) { $1 } as CFDictionary, &found)
        if status == errSecItemNotFound { return [] }
        try check(status)
        return (found as? [[String: Any]] ?? []).compactMap { it in
            guard let id = it[kSecAttrAccount as String] as? String,
                let data = it[kSecValueData as String] as? Data,
                let item = try? JSONDecoder().decode(Item.self, from: data)
            else { return nil }
            return KeptIdentity(id: id, name: item.name, kept: it[kSecAttrModificationDate as String] as? Date)
        }
        .sorted { ($0.kept ?? .distantPast) > ($1.kept ?? .distantPast) }
    }

    func key(of id: KeptIdentity.ID) throws -> String? { try item(id)?.key }

    private func item(_ id: String) throws -> Item? {
        var found: AnyObject?
        let status = SecItemCopyMatching(
            one(id).merging([kSecReturnData as String: true]) { $1 } as CFDictionary, &found)
        if status == errSecItemNotFound { return nil }
        try check(status)
        return (found as? Data).flatMap { try? JSONDecoder().decode(Item.self, from: $0) }
    }

    func keep(_ key: String, as id: KeptIdentity.ID, name: String?) throws {
        let new = Item(key: key, name: name)
        guard try item(id) != new else { return }
        let data = try JSONEncoder().encode(new)
        let status = SecItemUpdate(one(id) as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if status != errSecItemNotFound { return try check(status) }
        let add: [String: Any] = [
            kSecValueData as String: data, kSecAttrLabel as String: "Sukrara",
            // read also when iOS wakes Sukrara in a pocket
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlock,
        ]
        try check(SecItemAdd(one(id).merging(add) { $1 } as CFDictionary, nil))
    }

    func forget(_ id: KeptIdentity.ID) throws {
        let status = SecItemDelete(one(id) as CFDictionary)
        if status != errSecItemNotFound { try check(status) }
    }

    private struct Refused: Error { let status: OSStatus }
    private func check(_ status: OSStatus) throws { if status != errSecSuccess { throw Refused(status: status) } }
}

/// Says that this iPhone was here before: a file that no backup holds. Settings that were marked and no file → they came back with a
/// backup, and the keychain's list of followers may be as old as that (#410).
nonisolated struct ThisIPhone: Sendable {
    let file: URL?

    var isMarked: Bool { file.map { FileManager.default.fileExists(atPath: $0.path) } ?? true }

    /// false = the disk refused, or it can't be kept out of the backups: then it would say nothing.
    func mark() -> Bool {
        guard var file else { return false }
        do {
            try Data().write(to: file, options: .atomic)
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try file.setResourceValues(values)
            return true
        } catch {
            try? FileManager.default.removeItem(at: file)
            return false
        }
    }
}
