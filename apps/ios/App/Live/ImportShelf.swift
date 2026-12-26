// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// One import kept on this iPhone: what it added, and what it left out.
nonisolated struct KeptImport: Codable, Equatable, Identifiable, Sendable {
    var v = 1
    /// Its folder's name.
    var id = UUID().uuidString.lowercased()
    var source: ImportSource
    /// When it was imported.
    var at: Date
    var readings = 0
    var entries = 0
    /// Measurements and entries that were here before, or twice in the file.
    var alreadyHere = 0
    /// Rows Sukrara has no place for (finger-sticks, ketones, food in servings).
    var skipped = 0
    /// Too new: the last 15 minutes are the source's.
    var tooNew = 0
    /// The first and last of what was added.
    var from: Date?
    var to: Date?

    var isEmpty: Bool { readings == 0 && entries == 0 }
}

/// Why a file brought nothing.
nonisolated enum ImportRefusal: Error, Equatable, Sendable {
    case notGlucoseData
    /// The first time that couldn't be read, as written.
    case unknownDates(String)
    case tooMuch
    case unreadable
    case notStored
    /// Imports are only for one's own glucose, read here: somebody else's comes from them.
    case theirs
    /// No source is chosen yet: nobody knows whose glucose this is.
    case noSource
    /// A settings file that isn't one.
    case notSettings
}

/// What came from files, beside the readings the source brings and never among them: the alert rules read only those,
/// so no import can ring, end or put off an alert. A folder per import, so that one is there whole or not at all, and
/// can go again whole.
///
/// The person's own history, whatever source is read: it stays when that changes, and doesn't show while somebody else
/// is followed.
actor ImportShelf {
    private struct Kept {
        var about: KeptImport
        let readings: ReadingsFileStore
        let file: JSONFileStore<TreatmentLog>
        var log: TreatmentLog
    }

    /// A file that was read, waiting for a yes.
    struct Waiting: Sendable, Identifiable {
        let about: KeptImport
        fileprivate let folder: URL
        var id: String { about.id }
    }

    /// The person's history that a file is compared with.
    struct Own: Sendable {
        var readings: (any ReadingsStoring)?
        /// Every entry, deleted ones too.
        var entries: [Treatment]
    }

    private static let aboutFile = "import.json"
    private static let logFile = "entries.json"
    /// What starts so was never said yes to.
    private static let waiting = ".waiting-"

    private let folder: URL
    private let clock: any TimeSource
    private var all: [String: Kept]?
    /// The folders whose files couldn't be read: opened once they can be.
    private var unread: Set<URL> = []

    init(folder: URL, clock: any TimeSource) {
        self.folder = folder
        self.clock = clock
    }

    private func opened() async -> [String: Kept] {
        if all != nil {
            await lookAgain()
            return all ?? [:]
        }
        var found: [String: Kept] = [:]
        let names = (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []
        for name in names {
            let place = folder.appending(path: name, directoryHint: .isDirectory)
            // the app ended while a file was read, or before the answer
            if name.hasPrefix(Self.waiting) {
                try? FileManager.default.removeItem(at: place)
            } else if let kept = await open(place) {
                found[kept.about.id] = kept
            }
        }
        if let all { return all }
        all = found
        return found
    }

    private func lookAgain() async {
        for place in unread where !StoreFiles.isUnread(place.appending(path: Self.aboutFile)) {
            unread.remove(place)
            if let kept = await open(place) { all?[kept.about.id] = kept }
        }
        for (id, one) in all ?? [:] {
            guard let was = await one.file.back(), let log = all?[id]?.log else { continue }
            all?[id]?.log = .joined(was, log)
            await one.file.taken()
        }
    }

    private func open(_ place: URL) async -> Kept? {
        let data: Data
        switch StoreFiles.look(place.appending(path: Self.aboutFile)) {
        case .none: return nil
        case .unread:
            unread.insert(place)
            return nil
        case .data(let found): data = found
        }
        guard let about = try? JSONDecoder().decode(KeptImport.self, from: data) else { return nil }
        let file = JSONFileStore<TreatmentLog>(url: place.appending(path: Self.logFile), clock: clock)
        return Kept(
            about: about, readings: ReadingsFileStore(directory: place, clock: clock), file: file,
            log: await file.load() ?? TreatmentLog())
    }

    // MARK: what is here

    /// The newest import first.
    func kept() async -> [KeptImport] { await opened().values.map(\.about).sorted { $0.at > $1.at } }

    /// Those from `from` on and before `to`, oldest first.
    func readings(from: Date, to: Date) async -> [Reading] {
        var found: [Reading] = []
        for one in await opened().values
        where (one.about.to ?? .distantPast) >= from && (one.about.from ?? .distantFuture) < to {
            guard let some = try? await one.readings.load(from: from, to: to), !some.isEmpty else {
                continue
            }
            found = found.isEmpty ? some : ImportRules.joined(found, some)
        }
        return found
    }

    func oldest() async -> Date? {
        var first: Date?
        for one in await opened().values {
            if let t = try? await one.readings.oldest() { first = min(first ?? t, t) }
        }
        return first
    }

    /// Every entry, deleted ones too.
    func entries() async -> [Treatment] { await opened().values.flatMap { $0.log.entries.values } }

    /// What shows of it beside the source's own.
    struct Shown: Sendable {
        /// The days the card's graph can scroll to, with their trends.
        var graph: [GraphReading] = []
        /// Those that didn't come another way too.
        var entries: [Treatment] = []
        var isEmpty: Bool { graph.isEmpty && entries.isEmpty }
    }

    @concurrent nonisolated func shown(beside own: [Treatment], from: Date, _ trend: TrendUse) async
        -> Shown
    {
        let near = await readings(from: from.addingTimeInterval(-Readings.context), to: .distantFuture)
        let all = await entries()
        return Shown(
            graph: near.isEmpty ? [] : await Readings.worked(near, from: from, nil, trend),
            entries: all.isEmpty ? [] : ImportRules.entries(own, adding: all.map { ImportEntry($0) }))
    }

    // MARK: changes

    /// Changes `entries` in the imports they came with; nil = one of them came with none.
    func log(_ entries: [Treatment]) async -> Answer? {
        let before = await opened()
        var by: [String: [Treatment]] = [:]
        for entry in entries {
            guard let id = before.first(where: { $0.value.log.entries[entry.id] != nil })?.key else {
                return nil
            }
            by[id, default: []].append(entry)
        }
        for (id, entries) in by {
            guard var one = all?[id] else { continue }
            one.log.merge(entries)
            all?[id]?.log = one.log
            do { try await one.file.save(one.log) } catch {
                // as the disk has it
                all?[id]?.log = before[id]?.log ?? TreatmentLog()
                return .failure(.notStored)
            }
        }
        return .success(())
    }

    /// Reads `file` into a folder of its own, beside `own` and what was imported before: nothing of it counts until
    /// `add`. Cancelled, or refused, it leaves nothing.
    nonisolated func read(
        _ file: URL, zone: TimeZone, beside own: Own, progress: @escaping @Sendable (Double) -> Void
    ) async throws -> Waiting {
        // the first look at the folder clears what an ended app left there: before this file has its place in it
        _ = await opened()
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let place = folder.appending(
            path: Self.waiting + UUID().uuidString, directoryHint: .isDirectory)
        do {
            return try await read(file, into: place, zone: zone, beside: own, progress: progress)
        } catch {
            try? FileManager.default.removeItem(at: place)
            throw error
        }
    }

    @concurrent nonisolated private func read(
        _ file: URL, into place: URL, zone: TimeZone, beside own: Own,
        progress: @Sendable (Double) -> Void
    ) async throws -> Waiting {
        let now = clock.now
        let found = try HistoryFile.read(file, zone: zone, now: now) { progress($0 * 0.8) }
        var about = KeptImport(source: found.source, at: now)
        about.skipped = found.skipped
        let newest = now.addingTimeInterval(-ImportRules.newestAge)
        let reach = TimeInterval(FileClock.reach)

        // each day at the time zone it was written in
        var zones = FileClock()
        var placed: [HistoryFile.Row] = []
        placed.reserveCapacity(found.count)
        try await found.eachMonth { month in
            try Task.checkCancellation()
            guard found.isLocal, let first = month.first?.t, let last = month.last?.t else {
                placed += month.map(HistoryFile.Row.init)
                return
            }
            let near = await stored(own, from: first - reach, to: last + reach)
            placed += zones.place(month, beside: near).map(HistoryFile.Row.init)
        }
        placed.sort { $0.at < $1.at }
        about.tooNew = placed.count
        placed.removeAll { $0.at > newest }
        about.tooNew -= placed.count

        // then what is new of it, a month at a time
        let readings = ReadingsFileStore(directory: place, clock: clock)
        try FileManager.default.createDirectory(at: place, withIntermediateDirectories: true)
        var from = 0
        var last: Date?
        while from < placed.count {
            try Task.checkCancellation()
            progress(0.8 + 0.2 * Double(from) / Double(placed.count))
            let end = placed[from].at.addingTimeInterval(31 * 86_400)
            var to = from
            while to < placed.count, placed[to].at < end { to += 1 }
            let part = placed[from..<to].map(\.reading)
            let near = await stored(
                own, from: part[0].t - ReadingRank.gap, to: part[part.count - 1].t + ReadingRank.gap)
            let new = ImportRules.filling(near, with: part, after: last)
            about.alreadyHere += part.count - new.count
            if let first = new.first {
                do { try await readings.merge(new) } catch { throw ImportRefusal.notStored }
                about.readings += new.count
                about.from = min(about.from ?? first.t, first.t)
                about.to = new.last?.t
                last = new.last?.t
            }
            from = to
        }

        let past = zones.place(found.entries).filter {
            TimeInterval($0.treatment.t) < now.timeIntervalSince1970
        }
        about.tooNew += found.entries.count - past.count
        let imported = await entries()
        let ids = Set(imported.map(\.id))
        let new = ImportRules.entries(
            own.entries.filter { !ids.contains($0.id) } + imported, adding: past)
        about.alreadyHere += past.count - new.count
        about.entries = new.count
        if let first = new.first, let final = new.last {
            let (start, end) = (
                Date(timeIntervalSince1970: Double(first.t)), Date(timeIntervalSince1970: Double(final.t))
            )
            about.from = min(about.from ?? start, start)
            about.to = max(about.to ?? end, end)
        }
        try Task.checkCancellation()
        do {
            try StoreFiles.write(
                try JSONEncoder().encode(TreatmentLog(entries: new)),
                to: place.appending(path: Self.logFile))
            try StoreFiles.write(
                try JSONEncoder().encode(about), to: place.appending(path: Self.aboutFile))
        } catch { throw ImportRefusal.notStored }
        progress(1)
        return Waiting(about: about, folder: place)
    }

    /// What is kept in [from, to), the source's and the imported ones.
    nonisolated private func stored(_ own: Own, from: Date, to: Date) async -> [Reading] {
        ImportRules.joined(
            (try? await own.readings?.load(from: from, to: to)) ?? [], await readings(from: from, to: to))
    }

    /// The yes: from here on it is part of the history.
    func add(_ waiting: Waiting) async -> Answer {
        _ = await opened()
        let place = folder.appending(path: waiting.about.id, directoryHint: .isDirectory)
        do { try FileManager.default.moveItem(at: waiting.folder, to: place) } catch {
            return .failure(.notStored)
        }
        guard let kept = await open(place) else {
            try? FileManager.default.removeItem(at: place)
            return .failure(.notStored)
        }
        all?[kept.about.id] = kept
        return .success(())
    }

    /// The no.
    func drop(_ waiting: Waiting) { try? FileManager.default.removeItem(at: waiting.folder) }

    /// Everything one import brought goes, what was changed of it since too.
    func remove(_ id: String) async -> Answer {
        guard await opened()[id] != nil else { return .success(()) }
        do {
            try FileManager.default.removeItem(
                at: folder.appending(path: id, directoryHint: .isDirectory))
        } catch {
            return .failure(.notStored)
        }
        all?[id] = nil
        return .success(())
    }
}
