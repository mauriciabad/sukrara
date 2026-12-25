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

    /// Moves `files` from `directory` into `kept/<info.id>/` (replacing an earlier copy of the same identity) and
    /// writes its `kept.json`. A file that isn't there is skipped. All of it or nothing: when it can't be kept (a full disk) every
    /// file goes back where it was and this throws, so the caller deletes nothing.
    public static func keep(from directory: URL, files: [String], as info: Info, in kept: URL) throws {
        let fm = FileManager.default
        let folder = folder(info.id, in: kept)
        try? fm.removeItem(at: folder)
        try fm.createDirectory(at: folder, withIntermediateDirectories: true)
        var moved: [(from: URL, to: URL)] = []
        do {
            for name in files {
                let from = directory.appending(path: name, directoryHint: .notDirectory)
                guard fm.fileExists(atPath: from.path) else { continue }
                let to = folder.appending(path: name, directoryHint: .notDirectory)
                try fm.moveItem(at: from, to: to)
                moved.append((from, to))
            }
            write(info, in: kept)
            // without it nothing lists the folder
            guard Self.info(info.id, in: kept) != nil else { throw CocoaError(.fileWriteOutOfSpace) }
        } catch {
            for file in moved { try? fm.moveItem(at: file.to, to: file.from) }
            if moved.allSatisfy({ !fm.fileExists(atPath: $0.to.path) }) { try? fm.removeItem(at: folder) }
            throw error
        }
    }

    /// An earlier history of `id` that couldn't be joined to what is kept of them now (a full disk) goes on under a name of its
    /// own: a kept history is never replaced. A folder moves without room; its `kept.json` goes first, as it names the old one.
    public static func putApart(_ id: String, in kept: URL) {
        guard var info = info(id, in: kept) else { return }
        info.id = "\(id)-\(info.keptAt)"
        reading(id, in: kept)
        try? FileManager.default.moveItem(at: folder(id, in: kept), to: folder(info.id, in: kept))
        write(info, in: kept)
    }

    /// The kept histories, newest first.
    public static func list(in kept: URL) -> [Info] {
        let folders =
            (try? FileManager.default.contentsOfDirectory(at: kept, includingPropertiesForKeys: nil)) ?? []
        return folders.compactMap { info($0.lastPathComponent, in: kept) }
            .sorted { ($0.keptAt, $0.id) > ($1.keptAt, $1.id) }
    }

    /// What the kept history `id` says of itself, else what its folder shows (`kept.json` is written once it isn't read
    /// any more: a full disk or a crash can leave it out, and the history must still be listed). nil = nothing there.
    public static func info(_ id: String, in kept: URL) -> Info? {
        let folder = folder(id, in: kept)
        let said = (try? Data(contentsOf: folder.appending(path: infoFile, directoryHint: .notDirectory)))
            .flatMap { try? JSONDecoder().decode(Info.self, from: $0) }
        if let said { return said }
        let log = log(id, in: kept)
        guard holdsData(folder) || log?.holds == true else { return nil }
        let at = (try? FileManager.default.attributesOfItem(atPath: folder.path))?[.modificationDate] as? Date
        return Info(id: id, name: log?.name, keptAt: Int((at ?? Date()).timeIntervalSince1970))
    }

    /// Whether `folder` holds readings or pump rows (their files are written with the first one).
    private static func holdsData(_ folder: URL) -> Bool {
        let graph = folder.appending(path: graphFolder, directoryHint: .isDirectory)
        func has(_ name: String, in dir: URL) -> Bool {
            FileManager.default.fileExists(atPath: dir.appending(path: name, directoryHint: .notDirectory).path)
        }
        return has(PumpFileStore.folderName, in: folder)
            || ReadingsFileStore.files.contains { has($0, in: folder) || has($0, in: graph) }
    }

    /// The source's `state.json` in a folder: the person's name, their live treatments, and whether it holds anything of
    /// theirs (nil = none, or a source without one).
    private static func log(_ id: String, in kept: URL) -> (name: String?, live: [Treatment], holds: Bool)? {
        if Info(id: id, name: nil, keptAt: 0).kind == .lanJuggluco {
            // Juggluco names nobody, and has nothing but this Mac's treatments
            let file = folder(id, in: kept).appending(path: TreatmentFileStore.fileName, directoryHint: .notDirectory)
            return (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode(TreatmentLog.self, from: $0) }
                .map { (nil, $0.live, !$0.entries.isEmpty) }
        }
        let file = folder(id, in: kept).appending(path: stateFile, directoryHint: .notDirectory)
        guard let data = try? Data(contentsOf: file) else { return nil }
        switch Info(id: id, name: nil, keptAt: 0).kind {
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
        case .sukrara, .lanJuggluco, nil: return nil
        }
    }

    /// Writes `info` into its folder (made when missing).
    public static func write(_ info: Info, in kept: URL) {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        guard let data = try? encoder.encode(info) else { return }
        try? StoreFiles.write(
            data, to: folder(info.id, in: kept).appending(path: infoFile, directoryHint: .notDirectory))
    }

    /// The folder of a kept history.
    public static func folder(_ id: String, in kept: URL) -> URL {
        kept.appending(path: id, directoryHint: .isDirectory)
    }

    /// Deletes a kept history (Settings › Source's *Delete*).
    public static func delete(_ id: String, in kept: URL) {
        try? FileManager.default.removeItem(at: folder(id, in: kept))
    }

    // MARK: - continuing

    /// A leave with *Keep it*: `id` waits for the next identity read to continue it (only the last leave waits).
    public static func awaitNext(_ id: String, in kept: URL) {
        for var other in list(in: kept) where other.awaitingNext || other.id == id {
            other.awaitingNext = other.id == id
            write(other, in: kept)
        }
    }

    /// `current` is read: the kept history waiting for the next identity is continued by it (not by itself). Never one wearer's by
    /// another's: two followed Sukraras say whose they are by their keys, so another key is another person (#392).
    public static func continueAwaiting(by current: String, in kept: URL) {
        let follow = Info(id: current, name: nil, keptAt: 0).kind == .sukrara
        for var info in list(in: kept) where info.awaitingNext {
            info.awaitingNext = false
            if info.id != current, !(follow && info.kind == .sukrara) { info.continuedBy = current }
            write(info, in: kept)
        }
    }

    /// The kept histories `current` continues, directly or through another kept one, oldest continuation first (the
    /// order `LinkRules.continuing` merges them in).
    public static func continuing(_ current: String, in kept: URL) -> [Info] {
        let all = list(in: kept)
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
    public static func treatments(_ info: Info, in kept: URL) async -> [Treatment] {
        guard info.kind == .sukrara else { return log(info.id, in: kept)?.live ?? [] }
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
        if logged || holdsData(folder(info.id, in: kept)) { write(info, in: kept) } else { delete(info.id, in: kept) }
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
        let all = try await ReadingsFileStore(directory: folder(id, in: kept)).load(since: .distantPast)
        if !all.isEmpty { try await store.merge(all) }
    }
}
