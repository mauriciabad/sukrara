// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The readings history under `SukraraPaths.appSupport` (`ReadingsFileStore`; fake: `SukraraTesting`).
public protocol ReadingsStoring: Sendable {
    /// Readings measured at or after `since`, oldest first.
    func load(since: Date) async throws -> [Reading]
    /// Those from `from` on and before `to`, oldest first.
    func load(from: Date, to: Date) async throws -> [Reading]
    /// The oldest one's time; nil = none is stored.
    func oldest() async throws -> Date?
    /// Every reading, for whoever puts them elsewhere and then deletes them here: throws when a file of them can't be read now.
    func all() async throws -> [Reading]
    /// True once after a file that couldn't be read has been: a view that was loaded before lacks what it had.
    func cameBack() async -> Bool
    /// Adds readings; one per timestamp: the first reading stored for a `t` is kept (the sync fixtures' rule).
    func merge(_ readings: [Reading]) async throws
    /// Adds readings from a source that may correct one (the wearer's phone, CareLink): another value at a stored `t`
    /// replaces it.
    func correct(_ readings: [Reading]) async throws
    /// Forgets every reading (unfollow: two people's history never mix).
    func removeAll() async throws
    /// The file was unreadable and moved aside (shown to the person).
    var issue: StoreIssue? { get async }
}

extension ReadingsStoring {
    public func load(from: Date, to: Date) async throws -> [Reading] {
        try await load(since: from).filter { $0.t < to }
    }

    public func oldest() async throws -> Date? { try await load(since: .distantPast).first?.t }

    public func all() async throws -> [Reading] { try await load(since: .distantPast) }

    public func cameBack() async -> Bool { false }
}

/// The treatment log under `SukraraPaths.appSupport` (`TreatmentFileStore`).
public protocol TreatmentStoring: Sendable {
    func load() async throws -> FollowedTreatments
    func save(_ log: FollowedTreatments) async throws
    /// Forgets every entry (unfollow).
    func removeAll() async throws
    /// The file was unreadable and moved aside (shown to the person).
    var issue: StoreIssue? { get async }
}

/// Secrets (identity and follower keys) in the Keychain, service `SukraraIDs.keychainService` (`KeychainStore`).
public protocol SecretStoring: Sendable {
    /// The stored bytes, or nil when the account has no item.
    func read(account: String) throws -> Data?
    func write(_ data: Data, account: String) throws
    /// Removes the item; removing a missing item is not an error.
    func delete(account: String) throws
}

/// User settings in the standard defaults domain, keyed by the schema (`SettingSpec`).
public protocol SettingsStoring: Sendable {
    /// The stored value, or the spec's default when nothing (or a value of another type) is stored.
    func value<Value>(_ spec: SettingSpec<Value>) -> Value
    func set<Value>(_ value: Value, for spec: SettingSpec<Value>)
}

/// A damaged file that was moved aside (`<name>.corrupt-<unix s>`), or one that can't be read for long (`isUnread`): shown to
/// the person, never silently treated as "no data".
public struct StoreIssue: Sendable, Hashable {
    public var file: String
    /// nil = there is no copy: the file is where it was.
    public var quarantined: URL?
    /// It is there, and what comes is kept beside it until it can be read (`UnreadFiles`).
    public var isUnread: Bool

    public init(file: String, quarantined: URL?, isUnread: Bool = false) {
        self.file = file
        self.quarantined = quarantined
        self.isUnread = isUnread
    }
}
