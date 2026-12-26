// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The histories this Mac holds (one person, one link; docs/44 Appendix G findings 5 and 16), under
/// `SukraraPaths.kept`: one folder per identity (`id`: a LibreLinkUp patient, a CareLink account and its patient, a
/// Dexcom account, a Nightscout site, the wearer of a follow left with *Keep it*).
///
/// THE rule of whose data is whose (#323): the folder's name says it, and a folder never becomes another's. The source
/// reads and writes the identity's folder in place (`Histories`), so a change of person opens another folder and
/// copies, moves and empties nothing: a full disk, a crash or a quick change back can't lose or mix anything. A history
/// goes only with Settings › Source's *Delete*.
///
/// In a folder: the readings (`ReadingsFileStore`; LibreLinkUp's graph points in `graph/`), the source's `state.json`
/// (this Mac's treatments, the sensor; from Juggluco on the network `treatments.json`), MiniMed's pump rows (`pump/`) and, once it isn't read any more, `kept.json` (who,
/// when, what continues it). The next identity read after a leave with *Keep it* continues the kept follow: its readings
/// show before that identity's (`continuing`, merged by `LinkRules.continuing`). Settings › Source lists the others
/// (*Also saved on this Mac*, *Delete*).
public enum KeptHistory {
    /// What a kept history says of itself.
    public struct Info: Codable, Equatable, Sendable {
        /// The folder's name: the source and its identity (`id(_:_:)`).
        public var id: String
        /// The person's name as the source gave it (nil = none).
        public var name: String?
        /// When it was kept (epoch s).
        public var keptAt: Int
        /// Left with *Keep it*: the next identity read continues it (until one is read).
        public var awaitingNext: Bool
        /// The identity (a kept-history `id`) that continues it: its readings show before that identity's.
        public var continuedBy: String?

        public init(
            id: String, name: String?, keptAt: Int = Int(Date().timeIntervalSince1970), awaitingNext: Bool = false,
            continuedBy: String? = nil
        ) {
            self.id = id
            self.name = name
            self.keptAt = keptAt
            self.awaitingNext = awaitingNext
            self.continuedBy = continuedBy
        }

        /// The source it came from (`SourceKind`), from the id.
        public var kind: SourceKind? {
            id.split(separator: "-", maxSplits: 1).first.flatMap { SourceKind(rawValue: String($0)) }
        }
    }

    public static let infoFile = "kept.json"
    /// The source's own state file (LibreLinkUp's, Nightscout's) and LibreLinkUp's graph folder, as kept.
    public static let stateFile = "state.json"
    public static let graphFolder = "graph"

    /// The folder's name for `key` (the wearer's identity, a patient id, a site) read through `kind`. A key that doesn't
    /// fit a file name as it is gets its hash too: `ana.b` and `ana-b` are two people, never one folder.
    public static func id(_ kind: SourceKind, _ key: String) -> String {
        let safe = String(key.lowercased().map { $0.isLetter || $0.isNumber ? $0 : "_" }.prefix(64))
        return safe == key
            ? "\(kind.rawValue)-\(safe)" : PumpPerson.id("\(kind.rawValue)-\(safe)", key).replacing(":", with: "-")
    }

    /// Moves `files` (with what stands in for one that can't be read, `KeptFile`) from `directory` into `kept/<info.id>/` and
    /// writes its `kept.json`. A file that isn't there is skipped. An earlier history of the same identity still there couldn't be
    /// read when it was to come back (`restore`): it stays, as one of its own. false = the disk refused it, and `directory`
    /// has all of them still.
    @discardableResult
    public static func keep(from directory: URL, files: [String], as info: Info, in kept: URL) -> Bool {
        let fm = FileManager.default
        let folder = folder(info.id, in: kept)
        let there = files.flatMap { name in
            let from = directory.appending(path: name, directoryHint: .notDirectory)
            return ([from] + StoreFiles.standIns(of: from)).filter { fm.fileExists(atPath: $0.path) }
        }
        if holdsData(folder) || holdsLog(folder) {
            // kept already, and the app ended before that was noted
            if there.isEmpty { return true }
            let aside = StoreFiles.free(info.id, beside: folder)
            var earlier = Self.info(info.id, in: kept) ?? info
            guard (try? fm.moveItem(at: folder, to: aside)) != nil else { return false }
            earlier.id = aside.lastPathComponent
            write(earlier, in: kept)
        }
        try? fm.removeItem(at: folder)
        try? fm.createDirectory(at: folder, withIntermediateDirectories: true)
        var moved: [(from: URL, to: URL)] = []
        for one in there {
            let to = folder.appending(path: one.lastPathComponent, directoryHint: .notDirectory)
            guard (try? fm.moveItem(at: one, to: to)) != nil else {
                for one in moved { try? fm.moveItem(at: one.to, to: one.from) }
                // only an empty one goes
                if (try? fm.contentsOfDirectory(atPath: folder.path))?.isEmpty == true {
                    try? fm.removeItem(at: folder)
                }
                return false
            }
            moved.append((one, to))
        }
        write(info, in: kept)
        return true
    }

    /// The kept histories, newest first.
    public static func list(in kept: URL) -> [Info] { listed(in: kept, now: Date()).all }

    /// `list`, and whether it says of each what it goes on from: not while the folders or a `kept.json` can't be read (#426), nor for
    /// the time asked about after one was damaged or couldn't be written.
    public static func listed(in kept: URL, now: Date) -> (all: [Info], isWhole: Bool) {
        let folders: [URL]
        do {
            folders = try FileManager.default.contentsOfDirectory(at: kept, includingPropertiesForKeys: nil)
        } catch { return ([], StoreFiles.isNoFile(error)) }
        let each = folders.filter(\.hasDirectoryPath).map { told($0.lastPathComponent, in: kept, now: now) }
        return (
            each.compactMap(\.info).sorted { ($0.keptAt, $0.id) > ($1.keptAt, $1.id) }, each.allSatisfy(\.isKnown)
        )
    }

    /// What the kept history `id` says of itself, else what its folder shows (`kept.json` is written once it isn't read
    /// any more: a full disk or a crash can leave it out, and the history must still be listed). nil = nothing there.
    public static func info(_ id: String, in kept: URL) -> Info? { told(id, in: kept, now: Date()).info }

    private static func told(_ id: String, in kept: URL, now: Date) -> (info: Info?, isKnown: Bool) {
        let folder = folder(id, in: kept)
        let file = folder.appending(path: infoFile, directoryHint: .notDirectory)
        var isKnown = true
        switch StoreFiles.look(file) {
        // a follow's is put here with it, all at once: a full disk refused it
        case .none:
            isKnown = Info(id: id, name: nil, keptAt: 0).kind != .sukrara || !StoreFiles.isRecent(folder, now: now)
        case .unread: isKnown = false
        case .data(let data):
            if let said = try? JSONDecoder().decode(Info.self, from: data) { return (said, true) }
            isKnown = !StoreFiles.isRecent(file, now: now)
        }
        var log: Log?
        if case .data(let data) = StoreFiles.look(logFile(id, in: kept)) { log = Self.log(id, data) }
        guard holdsData(folder) || log?.holds == true else { return (nil, isKnown) }
        let at = (try? FileManager.default.attributesOfItem(atPath: folder.path))?[.modificationDate] as? Date
        return (Info(id: id, name: log?.name, keptAt: Int((at ?? now).timeIntervalSince1970)), isKnown)
    }

    /// Whether `folder` holds readings or pump rows (their files are written with the first one).
    private static func holdsData(_ folder: URL) -> Bool {
        let graph = folder.appending(path: graphFolder, directoryHint: .isDirectory)
        func has(_ name: String, in dir: URL) -> Bool {
            FileManager.default.fileExists(atPath: dir.appending(path: name, directoryHint: .notDirectory).path)
        }
        func hasStandIn(in dir: URL) -> Bool {
            !StoreFiles.standIns(of: dir.appending(path: ReadingsFileStore.fileName, directoryHint: .notDirectory))
                .isEmpty
        }
        return has(PumpFileStore.folderName, in: folder)
            || ReadingsFileStore.files.contains { has($0, in: folder) || has($0, in: graph) }
            || hasStandIn(in: folder) || hasStandIn(in: graph)
    }

    /// Whether `folder` has a log that can't be read now, or what stands in for one: nobody knows that it holds nothing.
    private static func holdsLog(_ folder: URL) -> Bool {
        [stateFile, TreatmentFileStore.fileName].contains {
            let file = folder.appending(path: $0, directoryHint: .notDirectory)
            return StoreFiles.isUnread(file) || !StoreFiles.standIns(of: file).isEmpty
        }
    }

    /// The person's name, their live treatments, and whether there is anything of theirs.
    private typealias Log = (name: String?, live: [Treatment], holds: Bool)

    /// The source's `state.json`; Juggluco names nobody, and has nothing but this Mac's treatments.
    private static func logFile(_ id: String, in kept: URL) -> URL {
        let isJuggluco = Info(id: id, name: nil, keptAt: 0).kind == .lanJuggluco
        return folder(id, in: kept).appending(
            path: isJuggluco ? TreatmentFileStore.fileName : stateFile, directoryHint: .notDirectory)
    }

    /// What `data`, the `logFile` of `id`, says; nil = damaged, or a source without one.
    private static func log(_ id: String, _ data: Data) -> Log? {
        switch Info(id: id, name: nil, keptAt: 0).kind {
        case .lanJuggluco:
            guard let s = try? JSONDecoder().decode(TreatmentLog.self, from: data) else { return nil }
            return (nil, s.live, !s.entries.isEmpty)
        case .libreLinkUp:
            guard let s = try? JSONDecoder().decode(LibreLinkUpState.self, from: data) else { return nil }
            return (s.name.isEmpty ? nil : s.name, s.live, s.holds)
        case .nightscout:
            guard let s = try? JSONDecoder().decode(NightscoutState.self, from: data) else { return nil }
            return (NightscoutSite.parse(s.site).host, s.live, s.holds)
        case .miniMed:
            guard let s = try? JSONDecoder().decode(CareLinkState.self, from: data) else { return nil }
            let all = (s.live + s.pumpEntries.map(\.treatment)).sorted { ($0.t, $0.id) < ($1.t, $1.id) }
            return (s.name.isEmpty ? nil : s.name, all, s.holds)
        case .dexcomShare:
            guard let s = try? JSONDecoder().decode(DexcomShareState.self, from: data) else { return nil }
            return (s.name.isEmpty ? nil : s.name, s.live, s.holds)
        case .sukrara, nil: return nil
        }
    }

    /// Writes `info` into its folder (made when missing).
    public static func write(_ info: Info, in kept: URL) {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        guard let data = try? encoder.encode(info) else { return }
        let file = folder(info.id, in: kept).appending(path: infoFile, directoryHint: .notDirectory)
        // what it says can't be known now, and may be more than `info`
        if StoreFiles.isUnread(file) { return }
        try? StoreFiles.write(data, to: file)
    }

    /// The folder of a kept history.
    public static func folder(_ id: String, in kept: URL) -> URL {
        kept.appending(path: id, directoryHint: .isDirectory)
    }

    /// Deletes a kept history (Settings › Source's *Delete*).
    public static func delete(_ id: String, in kept: URL) {
        try? FileManager.default.removeItem(at: folder(id, in: kept))
    }

    /// The history of `kind` that is being read, as the folders alone say it: the one without `kept.json`; the one written last when
    /// a crash or a full disk left that out of another.
    public static func inUse(_ kind: SourceKind, in kept: URL) -> String? {
        let fm = FileManager.default
        let files = ReadingsFileStore.files + [TreatmentFileStore.fileName, stateFile]
        func written(_ folder: URL) -> Date {
            let names = (try? fm.contentsOfDirectory(atPath: folder.path)) ?? []
            return names.compactMap {
                (try? fm.attributesOfItem(atPath: folder.appending(path: $0).path))?[.modificationDate] as? Date
            }.max() ?? .distantPast
        }
        return ((try? fm.contentsOfDirectory(atPath: kept.path)) ?? [])
            .filter { id in
                let folder = folder(id, in: kept)
                return id.hasPrefix("\(kind.rawValue)-")
                    && !fm.fileExists(atPath: folder.appending(path: infoFile).path)
                    && (holdsData(folder) || holdsLog(folder)
                        || files.contains { fm.fileExists(atPath: folder.appending(path: $0).path) })
            }
            .max { written(folder($0, in: kept)) < written(folder($1, in: kept)) }
    }

    // MARK: - continuing

    /// A leave with *Keep it*: `id` waits for the next identity read to continue it (only the last leave waits).
    public static func awaitNext(_ id: String, in kept: URL) {
        for var other in list(in: kept) where other.awaitingNext || other.id == id {
            other.awaitingNext = other.id == id
            write(other, in: kept)
        }
    }

    /// `current` is read: the kept history waiting for the next identity is continued by it (not by itself).
    public static func continueAwaiting(by current: String, in kept: URL) {
        for var info in list(in: kept) where info.awaitingNext {
            info.awaitingNext = false
            if info.id != current { info.continuedBy = current }
            write(info, in: kept)
        }
    }

    /// The kept histories `current` continues, directly or through another kept one, oldest continuation first (the
    /// order `LinkRules.continuing` merges them in).
    public static func continuing(_ current: String, in kept: URL) -> [Info] {
        continuing(current, among: list(in: kept))
    }

    public static func continuing(_ current: String, among all: [Info]) -> [Info] {
        var chain: [Info] = []
        var next = [current]
        var seen: Set<String> = [current]
        while let id = next.popLast() {
            for info in all where info.continuedBy == id && seen.insert(info.id).inserted {
                chain.insert(info, at: 0)
                next.append(info.id)
            }
        }
        return chain
    }

    /// The kept histories not shown with `current` (nil = nothing read now): Settings › Source lists them.
    public static func notShown(with current: String?, in kept: URL) -> [Info] {
        notShown(with: Set([current].compactMap { $0 }), in: kept)
    }

    /// The same for several in use, each with those it continues.
    public static func notShown(with inUse: Set<String>, in kept: URL) -> [Info] {
        let shown = inUse.union(inUse.flatMap { continuing($0, in: kept).map(\.id) })
        return list(in: kept).filter { !shown.contains($0.id) }
    }

    /// The readings of the kept history `id` measured at or after `since`, oldest first: its readings store, with
    /// LibreLinkUp's graph points (`graph/`) in its gaps.
    public static func readings(_ id: String, in kept: URL, since: Date = .distantPast) async -> [Reading] {
        let folder = folder(id, in: kept)
        let live = (try? await ReadingsFileStore(directory: folder).load(since: since)) ?? []
        let graph = folder.appending(path: graphFolder, directoryHint: .isDirectory)
        guard FileManager.default.fileExists(atPath: graph.path) else { return live }
        let points = (try? await ReadingsFileStore(directory: graph).load(since: since)) ?? []
        return LibreLinkUp.merge(live: live, graph: points)
    }

    /// The live treatments of a kept history, in the format its source keeps them (the follow's `treatments.json`,
    /// LibreLinkUp's, Dexcom Share's, Nightscout's or MiniMed's `state.json`: its pump's entries with this Mac's), oldest first.
    public static func treatments(_ info: Info, in kept: URL, now: Date = Date()) async -> [Treatment] {
        guard info.kind == .sukrara else {
            let file = logFile(info.id, in: kept)
            // no store has it open: whoever goes on with it has to know that it isn't all here. A damaged one counts as long as the
            // copy that a store makes of one would (`lostLately`)
            var all: Log?
            let isMissing: Bool
            switch StoreFiles.look(file) {
            case .none: isMissing = false
            case .unread: isMissing = true
            case .data(let data):
                all = log(info.id, data)
                isMissing = all == nil && StoreFiles.isRecent(file, now: now)
            }
            if isMissing { UnreadFiles.shared.add(file, now: now) } else { UnreadFiles.shared.remove(file) }
            return all?.live ?? []
        }
        return await TreatmentFileStore(directory: folder(info.id, in: kept)).load().log.live
    }

    // MARK: - reading and leaving one

    /// A source reads `id` from now on: it is no kept history while it does.
    public static func reading(_ id: String, in kept: URL) {
        try? FileManager.default.removeItem(
            at: folder(id, in: kept).appending(path: infoFile, directoryHint: .notDirectory))
    }

    /// A source reads someone else from now on: `info`'s history stays where it is and says who it is. One that holds
    /// nothing (`logged`: its log holds something of theirs) goes. Nothing depends on this working (`info`).
    public static func left(_ info: Info, logged: Bool, in kept: URL) {
        let folder = folder(info.id, in: kept)
        if logged || holdsData(folder) || holdsLog(folder) { write(info, in: kept) } else { delete(info.id, in: kept) }
    }

    /// The same person's site has another address: their folder takes its name, `new`'s goes (its history was joined to
    /// theirs first). Throws, with theirs as it was, when the disk refuses it.
    public static func rename(_ old: String, to new: String, in kept: URL) throws {
        let to = folder(new, in: kept)
        if FileManager.default.fileExists(atPath: to.path) { try FileManager.default.removeItem(at: to) }
        try FileManager.default.moveItem(at: folder(old, in: kept), to: to)
    }

    /// The same wearer followed again: their kept readings go back into the follow's `store`. Throws, with the kept ones
    /// still there, when they couldn't be written.
    public static func restore(_ id: String, into store: any ReadingsStoring, in kept: URL) async throws {
        let all = try await ReadingsFileStore(directory: folder(id, in: kept)).all()
        if !all.isEmpty { try await store.merge(all) }
    }
}
