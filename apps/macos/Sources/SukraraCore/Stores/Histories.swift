// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// One identity's history open for reading and writing, in its own folder (`KeptHistory`): the readings, LibreLinkUp's
/// graph points and the source's log (`state.json`), the log in memory too.
public struct OpenHistory<Log: Codable & Sendable & Joinable>: Sendable {
    public let readings: any ReadingsStoring
    public let graph: any ReadingsStoring
    public let file: JSONFileStore<Log>
    /// The log as it is now: a change sets it here at once, then saves it.
    public var log: Log

    /// Opens `id`'s folder; `new` is the log of one that has none. Writes nothing.
    public static func open(_ id: String, new: Log, in kept: URL, clock: any TimeSource) async -> OpenHistory {
        let folder = KeptHistory.folder(id, in: kept)
        let file = JSONFileStore<Log>(
            url: folder.appending(path: KeptHistory.stateFile, directoryHint: .notDirectory), clock: clock)
        return OpenHistory(
            readings: ReadingsFileStore(directory: folder, clock: clock),
            graph: ReadingsFileStore(
                directory: folder.appending(path: KeptHistory.graphFolder, directoryHint: .isDirectory), clock: clock),
            file: file, log: await file.load() ?? new)
    }
}

extension OpenHistory {
    /// *Delete*: nothing of it stays in the files or in memory. The stores stay the ones of these files, so a write already
    /// on its way can't bring anything back beside them. (The log in memory is the source's to set anew first.)
    public func empty() async {
        try? await readings.removeAll()
        try? await graph.removeAll()
        await file.remove()
    }
}

/// The histories a source has opened in this run, by its own key (a patient id, a site), and the one it reads now.
///
/// They stay open: one store per file, so a late answer still goes to its own person's and one who comes back finds what
/// the disk had no room for.
public struct Histories<Log: Codable & Sendable & Joinable>: Sendable {
    private var opened: [String: OpenHistory<Log>] = [:]
    /// Whose it reads ("" = nobody's yet).
    public private(set) var key = ""

    public init() {}

    public var current: OpenHistory<Log>? { opened[key] }

    /// The keys of the histories open in this run whose kept-history id (`KeptHistory.id`) is `id`.
    public func keys(of id: String, _ kind: SourceKind) -> [String] {
        opened.keys.filter { KeptHistory.id(kind, $0) == id }
    }

    public subscript(_ key: String) -> OpenHistory<Log>? { opened[key] }

    /// Reads `key` from now on. `history` is what was opened for it, unless it is open already.
    public mutating func read(_ key: String, _ history: OpenHistory<Log>) {
        if opened[key] == nil { opened[key] = history }
        self.key = key
    }

    /// Changes the log of `key`'s history (nothing when it isn't open).
    public mutating func setLog(_ log: Log, of key: String) { opened[key]?.log = log }

    /// The log of `key`'s history couldn't be read when it was opened, and now it can (`JSONFileStore.back`): it and the one that
    /// began without it become one. (The source then says `taken` to the file.)
    public mutating func join(_ kept: Log, of key: String) {
        opened[key].map { opened[key]?.log = .joined(kept, $0.log) }
    }

    /// Reads nobody's.
    public mutating func readNobody() { key = "" }

    /// The histories `gone` says of have another folder now (`NightscoutSource.move`): they are opened again from there.
    public mutating func close(where gone: (String) -> Bool) {
        for key in opened.keys where gone(key) { opened[key] = nil }
    }
}

/// A source that keeps a history per person (`Histories`).
public protocol HistoryKeeping: Sendable {
    /// Settings › Source's *Delete* took the kept history `id` (`KeptHistory.id`): nothing of it stays in memory either. If
    /// its person is the one read, they are read again at once, into a new one: a delete never stops the glucose.
    func deleted(_ id: String) async
}

extension HistoryKeeping {
    public func deleted(_ id: String) async {}
}
