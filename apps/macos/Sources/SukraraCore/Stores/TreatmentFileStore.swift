// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The treatment log: `treatments.json` under the App Support folder (`FollowedTreatments`, atomic writes). A
/// damaged file (or another format version) is moved aside (`treatments.json.corrupt-<unix s>`), the log starts
/// empty and `issue` says so; the wearer's phone re-sends the last 30 days of entries on the next subscription. One that can't be
/// read now stays, and the log goes beside it until it can (`KeptFile`).
public actor TreatmentFileStore: TreatmentStoring {
    public static let fileName = "treatments.json"

    public let url: URL
    private let clock: any TimeSource
    private var cache: FollowedTreatments?
    private var file: KeptFile<FollowedTreatments>
    public var issue: StoreIssue? { file.issue }

    public init(directory: URL, clock: any TimeSource = SystemClock()) {
        url = directory.appending(path: Self.fileName, directoryHint: .notDirectory)
        self.clock = clock
        file = KeptFile(
            url,
            decode: {
                let log = try JSONDecoder().decode(FollowedTreatments.self, from: $0)
                guard log.v == FollowedTreatments.formatVersion else { throw CocoaError(.coderInvalidValue) }
                return log
            }, encode: KeptFile<FollowedTreatments>.encoded, join: { .joined($0, $1) })
    }

    public func load() -> FollowedTreatments {
        // what the file had goes on being joined to every save of this run: one may be under way that began without it
        if file.look(now: clock.now), let kept = file.owed { cache = cache.map { .joined(kept, $0) } ?? kept }
        if let cache { return cache }
        let log = file.read(now: clock.now) ?? FollowedTreatments()
        cache = log
        return log
    }

    /// The whole log, for whoever puts it elsewhere and then deletes it here: throws when the file can't be read now.
    public func all() throws -> FollowedTreatments {
        let log = load()
        if file.isUnread { throw CocoaError(.fileReadUnknown, userInfo: [NSFilePathErrorKey: url.path]) }
        return log
    }

    public func save(_ log: FollowedTreatments) throws {
        cache = log
        cache = try file.save(log, now: clock.now)
    }

    /// Forgets every entry (unfollow).
    public func removeAll() {
        cache = FollowedTreatments()
        file.remove()
    }
}
