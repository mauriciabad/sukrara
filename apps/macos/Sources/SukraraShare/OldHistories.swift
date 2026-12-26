// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Darwin
import Foundation
import SukraraCore
import Synchronization
import os

/// **A one-time step (#323; the owner's one exception to "no migrations", 23 December 2026).** Up to Sukrara for Mac 0.23.0
/// the person read through LibreLinkUp, CareLink, Nightscout or Juggluco was in a place all of a source's people took turns in, and
/// the others were copied aside under names two people could share. Treatments entered on this Mac exist nowhere else, so
/// the first start of a later version puts all of it into each person's own folder (`KeptHistory`), before anything opens
/// one.
///
/// **It can go** (this file, its call in `AppServices.model`, `OldHistoriesTests` and `OldHistoriesStartTests`, `NightscoutState.join(newer:)`) once nobody updates from 0.23.0 or
/// older any more: a few releases after the first one with #323.
///
/// | Old place, under Application Support | Goes to |
/// |---|---|
/// | `librelinkup/`, `carelink/`, `nightscout/`: readings, `graph/`, `state.json` | the person's folder |
/// | `kept/<source>-<name>/`: someone read before, MiniMed's pump rows in `pump.json` | the person's folder |
/// | `pump/`: the rows of MiniMed's pump | `pump/` in the person's folder |
/// | `juggluco/`: readings, treatments, how far back they were read | the first person's folder (`LanPeople.first`), or the
///   one's read last, when a later version had said whose that was (`reads.json`) |
///
/// - **Cut short** (a full disk, a crash): each piece leaves its old place only once it is in the new one, and `state.json`,
///   which says whose the rest is, goes last. So the next start goes on where this one stopped. Doing a piece twice adds
///   nothing.
/// - **A history already started in the new place** is joined with the old one, whichever goes on later: someone can go back
///   to 0.23.0 for some days, which starts again in the old places, and update again.
/// - **What can't be read isn't deleted**: a file the disk refuses, or the copy made of a damaged one, goes beside the
///   person's history (`setAside`). Of readings it goes where their store takes it up by itself once it can be read.
/// - **Whose it is comes from the files, never from a guess.** What nobody is named for goes to a folder of its own, listed
///   in Settings › Source (*Also saved on this Mac*) with its *Delete*.
public struct OldHistories: Sendable {
    let support: URL
    let kept: URL
    let clock: any TimeSource
    /// Runs before each change of the disk (tests end it there).
    let step: @Sendable () throws -> Void
    private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "histories")
    private static let sources: [SourceKind] = [.libreLinkUp, .nightscout, .miniMed]
    /// The key of a history nobody is named for. No person's own: those always have a hash (`KeptHistory.id`).
    static let unknown = "unknown"

    public init(paths: SukraraPaths) { self.init(paths: paths, clock: SystemClock()) }

    init(paths: SukraraPaths, clock: any TimeSource, step: @escaping @Sendable () throws -> Void = {}) {
        support = paths.appSupport
        kept = paths.kept
        self.clock = clock
        self.step = step
    }

    /// Carries them over, if there are any, and returns how many files couldn't be read and were set aside. The caller waits: a
    /// folder opened meanwhile would have two writers.
    @discardableResult
    public func carryOverNow() -> Int {
        guard isThere else { return 0 }
        let done = DispatchSemaphore(value: 0)
        Task.detached(priority: .userInitiated) {
            await carryOver()
            done.signal()
        }
        done.wait()
        return aside.count.withLock { $0 }
    }

    /// The files set aside in this run.
    private final class Aside: Sendable { let count = Mutex(0) }
    private let aside = Aside()

    /// Something is in an old place.
    var isThere: Bool {
        Self.sources.contains { kind in
            !contents(place(kind)).filter { !Self.isReads($0) }.isEmpty || !oldNames(kind).isEmpty
        } || !contents(juggluco).filter { !Self.isReads($0) }.isEmpty || !continuedByOldNames().isEmpty
            || sharedPumpHasMiniMed
    }

    func carryOver() async {
        for kind in Self.sources + [.lanJuggluco] {
            do {
                // first: whose the pump's rows are is read from the old places as they were
                if kind == .miniMed { try await carryPump() }
                if kind == .lanJuggluco { try await carryJuggluco() } else { try await carry(kind) }
            } catch {
                // the rest stays where it is: the next start goes on
                Self.log.error(
                    "\(kind.rawValue, privacy: .public): the earlier histories wait for the next start: \(String(describing: error), privacy: .public)"
                )
            }
        }
        renameContinuations()
    }

    // MARK: - whose it is

    /// What an old `state.json` says of whose it is and whom the account followed (nil fields = another source's).
    private struct Said: Decodable {
        var patient: String?
        var people: [LluPerson]?
        var whose: String?
        var patients: [CareLinkPatient]?
        var site: String?
        /// This Mac's treatments and the pump's in it, whatever they are.
        var entries: [String: Anything]?
        var fromPump: [String: Anything]?

        struct Anything: Decodable { init(from decoder: any Decoder) {} }

        var holds: Bool { entries?.isEmpty == false || fromPump?.isEmpty == false }
        /// The person's key, as their source names them now (nil = nobody).
        var key: String? {
            let key = patient ?? whose ?? site.map { NightscoutSite.parse($0).root }
            return key?.isEmpty == false ? key : nil
        }
    }

    private func said(in folder: URL) -> Said? {
        (try? Data(contentsOf: file(KeptHistory.stateFile, in: folder)))
            .flatMap { try? JSONDecoder().decode(Said.self, from: $0) }
    }

    /// A kept folder's name up to 0.23.0. Two keys could share one (`ana.b`, `ana-b`).
    static func oldName(_ kind: SourceKind, _ key: String) -> String {
        "\(kind.rawValue)-\(String(key.lowercased().map { $0.isLetter || $0.isNumber ? $0 : "_" }.prefix(64)))"
    }

    /// Every kept folder of `kind` with a name of 0.23.0 or before: the ones of today have a "-" before their hash.
    private func oldNames(_ kind: SourceKind) -> [String] {
        contents(kept).filter { Self.isOldName($0, kind) }
    }

    private static func isOldName(_ name: String, _ kind: SourceKind) -> Bool {
        let start = kind.rawValue + "-"
        guard name.hasPrefix(start), name != KeptHistory.id(kind, unknown) else { return false }
        return !name.dropFirst(start.count).contains("-")
    }

    /// Whose the kept folder `name` is, for certain: its own log says so, or its name can only be one person's.
    private func whose(_ name: String, _ kind: SourceKind, known: Set<String>) -> String? {
        if let key = said(in: KeptHistory.folder(name, in: kept))?.key {
            return Self.oldName(kind, key) == name ? key : nil
        }
        // LibreLinkUp's patient id is a UUID, and someone nothing was logged for has no log
        let id = name.dropFirst(kind.rawValue.count + 1).replacing("_", with: "-")
        if kind == .libreLinkUp, UUID(uuidString: String(id)) != nil { return String(id) }
        let matches = known.filter { Self.oldName(kind, $0) == name }
        return matches.count == 1 ? matches.first : nil
    }

    /// Every person of `kind` something on this Mac names.
    private func known(_ kind: SourceKind) -> Set<String> {
        var keys: Set<String> = []
        for folder in [place(kind)]
            + contents(kept).filter({ $0.hasPrefix(kind.rawValue + "-") })
            .map({ KeptHistory.folder($0, in: kept) })
        {
            if let said = said(in: folder) {
                if let key = said.key { keys.insert(key) }
                for p in said.people ?? [] { keys.insert(p.id) }
                if let account = said.whose.map(CareLinkState.account(of:)), !account.isEmpty {
                    keys.insert(CareLinkState.whose(account: account, patient: nil))
                    for p in said.patients ?? [] {
                        keys.insert(CareLinkState.whose(account: account, patient: p.username))
                    }
                }
            }
            // a site nothing was logged for: its host is its name
            if kind == .nightscout, let host = info(in: folder)?.name {
                keys.insert(NightscoutSite.parse(host).root)
            }
        }
        return keys
    }

    // MARK: - a source's people

    private func carry(_ kind: SourceKind) async throws {
        let known = known(kind)
        for name in oldNames(kind) {
            let from = KeptHistory.folder(name, in: kept)
            guard let key = whose(name, kind, known: known) else {
                // it stays, listed by the name it has
                try await bringPump(from, to: from)
                continue
            }
            let id = KeptHistory.id(kind, key)
            guard id != name else {
                try await bringPump(from, to: from)
                continue
            }
            if contents(KeptHistory.folder(id, in: kept)).isEmpty {
                // before anything else is there, so it is never listed without its name
                var info = info(in: from) ?? KeptHistory.Info(id: id, name: nil, keptAt: seconds)
                info.id = id
                try write(info)
            }
            try await bring(from, to: KeptHistory.folder(id, in: kept), kind)
            try remove(from)
        }
        try await carryRead(kind, place(kind))
    }

    /// The person the source read last.
    private func carryRead(_ kind: SourceKind, _ from: URL) async throws {
        let said = said(in: from)
        // whom it read and whom the account follows, for a start where nobody can be asked (the Keychain closed)
        let reads = file(Self.readsFile, in: from)
        if let said, !exists(reads) {
            switch kind {
            case .libreLinkUp:
                let last = LibreLinkUpSource.Reads(patient: said.key ?? "", people: said.people ?? [])
                try? StoreFiles.write(JSONEncoder().encode(last), to: reads)
            case .miniMed:
                let last = CareLinkSource.Reads(whose: said.key ?? "", patients: said.patients ?? [])
                try? StoreFiles.write(JSONEncoder().encode(last), to: reads)
            default: break
            }
        }
        if let key = said?.key {
            try await bring(from, to: KeptHistory.folder(KeptHistory.id(kind, key), in: kept), kind)
        } else {
            // signed out, with nobody's history left behind: only an empty log. One with treatments (a care partner who had
            // picked nobody yet could enter some) is nobody's, and listed
            if let said, !said.holds { try remove(file(KeptHistory.stateFile, in: from)) }
            let graph = from.appending(path: KeptHistory.graphFolder, directoryHint: .isDirectory)
            if exists(graph), contents(graph).isEmpty { try remove(graph) }
            if contents(from).contains(where: { !Self.isReads($0) }) {
                try await bring(from, to: nobodys(kind), kind)
            }
        }
        if exists(from), contents(from).isEmpty { try remove(from) }
    }

    /// The folder of what nobody is named for, listed from now on.
    private func nobodys(_ kind: SourceKind) throws -> URL {
        let id = KeptHistory.id(kind, Self.unknown)
        let folder = KeptHistory.folder(id, in: kept)
        if !exists(file(KeptHistory.infoFile, in: folder)) {
            try write(KeptHistory.Info(id: id, name: nil, keptAt: seconds))
        }
        return folder
    }

    /// Everything of one person's in `from` goes into their folder `to`; `state.json` last.
    private func bring(_ from: URL, to: URL, _ kind: SourceKind) async throws {
        try makeFolder(to)
        try await bringReadings(from, to: to, miniMed: kind == .miniMed)
        let graph = from.appending(path: KeptHistory.graphFolder, directoryHint: .isDirectory)
        if exists(graph) {
            let there = to.appending(path: KeptHistory.graphFolder, directoryHint: .isDirectory)
            try makeFolder(there)
            try await bringReadings(graph, to: there, miniMed: false)
            for name in contents(graph) { try move(name, from: graph, to: there) }
            try remove(graph)
        }
        try await bringPump(from, to: to)
        // what else is there is theirs too: copies of files that were damaged
        for name in contents(from)
        where ![KeptHistory.stateFile, KeptHistory.infoFile].contains(name) && !Self.isReads(name) {
            try move(name, from: from, to: to)
        }
        switch kind {
        case .libreLinkUp:
            try bringLog(from, to: to, as: LibreLinkUpState.self) { log, newer in
                if !newer.name.isEmpty { log.name = newer.name }
                log.sensor = [log.sensor, newer.sensor].compactMap { $0 }.max { $0.start < $1.start }
                log.entries.merge(newer.entries) { $0.u >= $1.u ? $0 : $1 }
            }
        case .nightscout:
            try bringLog(from, to: to, as: NightscoutState.self) { $0.join(newer: $1) }
        case .miniMed:
            try bringLog(from, to: to, as: CareLinkState.self) { log, newer in
                if !newer.name.isEmpty { log.name = newer.name }
                log.sensor = [log.sensor, newer.sensor].compactMap { $0 }.max { $0.end < $1.end }
                // what the next answer is read with: the last one's
                func answered(_ log: CareLinkState) -> Int { log.clocks?.anchors.last?.last ?? 0 }
                let last = answered(log) > answered(newer) ? log : newer
                log.pumpMemory = last.pumpMemory ?? log.pumpMemory
                log.clocks = last.clocks ?? log.clocks
                log.entries.merge(newer.entries) { $0.u >= $1.u ? $0 : $1 }
                log.fromPump = Self.join(log.fromPump, newer.fromPump)
            }
        default: break
        }
    }

    /// The pump's boluses and meals of both logs, each once. Each answer lists a day, so the two can share some, and the same
    /// one can be at another time in each (the pump's clock read anew): of one kind and amount, one for one, the nearest.
    /// What the new log has no such one for stays, whichever log is the later.
    static func join(
        _ old: [String: CareLinkTreatment], _ new: [String: CareLinkTreatment]
    ) -> [String: CareLinkTreatment] {
        guard let first = new.values.map(\.t).min(), let last = new.values.map(\.t).max() else { return old }
        var free = new
        /// Takes the new one nearest to `x` that is the same.
        func takes(_ x: CareLinkTreatment, _ apart: Int, _ same: (CareLinkTreatment) -> Bool) -> Bool {
            let near = free.values.filter { $0.kind == x.kind && abs($0.t - x.t) <= apart && same($0) }
                .min { (abs($0.t - x.t), $0.id) < (abs($1.t - x.t), $1.id) }
            if let near { free[near.id] = nil }
            return near != nil
        }
        // the ones both have at one time first, so none of them stands for another
        var left: [CareLinkTreatment] = []
        for x in old.values.sorted(by: { ($0.t, $0.id) < ($1.t, $1.id) }) {
            if free.removeValue(forKey: x.id) == nil, !takes(x, CareLink.sameEntry, { _ in true }) { left.append(x) }
        }
        var all = new
        for x in left {
            // before the new log's first one nothing is in it; after its last one it may have stopped
            let apart = x.t < first ? 0 : x.t <= last ? 86_400 : 3 * 3600
            if !takes(x, apart, { $0.amount == x.amount }) { all[x.id] = x }
        }
        return all
    }

    /// The readings stores of `from`: their files as they are, or joined when `to` has some.
    private func bringReadings(_ from: URL, to: URL, miniMed: Bool) async throws {
        let there = ReadingsFileStore.files.filter { exists(file($0, in: from)) }
        guard !there.isEmpty else { return }
        guard there.contains(where: { exists(file($0, in: to)) }) else {
            for name in there { try move(name, from: from, to: to) }
            return
        }
        // out of the way of what the stores write
        try setAside(readingsFiles, in: to, to: to)
        try setAside(readingsFiles, in: from, to: to)
        let old = ReadingsFileStore(directory: from, clock: clock)
        let new = ReadingsFileStore(directory: to, clock: clock)
        var readings = try await old.load(since: .distantPast)
        if miniMed {
            // the pump's clock may have been read anew: one value in one 5-minute slot is one reading, as for an answer
            readings = ReadingRank.freshSlots(stored: try await new.load(since: .distantPast), incoming: readings)
        }
        try step()
        try await new.merge(readings)
        try setAside(readingsFiles, in: from, to: to)
        for name in there where exists(file(name, in: from)) { try remove(file(name, in: from)) }
    }

    /// The log in `from`, with `join`ed the one `to` started meanwhile.
    private func bringLog<Log: Codable & Equatable>(
        _ from: URL, to: URL, as: Log.Type, _ join: (_ log: inout Log, _ newer: Log) -> Void
    ) throws {
        let (old, new) = (file(KeptHistory.stateFile, in: from), file(KeptHistory.stateFile, in: to))
        guard exists(old) else { return }
        guard var log = try? JSONDecoder().decode(Log.self, from: Data(contentsOf: old)) else {
            // damaged: beside the others, as every store does with one
            return try move(
                KeptHistory.stateFile, from: from, to: to, as: "\(KeptHistory.stateFile).corrupt-\(seconds)")
        }
        let was = log
        if exists(new) {
            if let newer = try? JSONDecoder().decode(Log.self, from: Data(contentsOf: new)) {
                join(&log, newer)
            } else {
                try move(
                    KeptHistory.stateFile, from: to, to: to, as: "\(KeptHistory.stateFile).corrupt-\(seconds)")
            }
        }
        if log == was, !exists(new) { return try move(KeptHistory.stateFile, from: from, to: to) }
        try step()
        try StoreFiles.write(JSONEncoder().encode(log), to: new)
        try remove(old)
    }

    // MARK: - Juggluco on the network

    private var juggluco: URL { support.appending(path: "juggluco", directoryHint: .isDirectory) }

    /// It had one history, of whoever's Juggluco answered: the first person's, or whom this Mac read when it went back to
    /// 0.23.0.
    private func carryJuggluco() async throws {
        guard contents(juggluco).contains(where: { !Self.isReads($0) }) else { return }
        let people: LanPeople?
        switch StoreFiles.look(file(Self.readsFile, in: juggluco)) {
        case .none: people = nil
        case .data(let data): people = try? JSONDecoder().decode(LanPeople.self, from: data)
        // whose it is can't be read now: it stays for the next start
        case .unread(let error): throw error
        }
        let to = KeptHistory.folder(KeptHistory.id(.lanJuggluco, people?.read ?? LanPeople.first), in: kept)
        try makeFolder(to)
        try await bringReadings(juggluco, to: to, miniMed: false)
        let (old, new) = (file(TreatmentFileStore.fileName, in: juggluco), file(TreatmentFileStore.fileName, in: to))
        if exists(old), exists(new),
            var log = try? JSONDecoder().decode(TreatmentLog.self, from: Data(contentsOf: old)),
            let newer = try? JSONDecoder().decode(TreatmentLog.self, from: Data(contentsOf: new))
        {
            log.merge(Array(newer.entries.values))
            try step()
            try StoreFiles.write(JSONEncoder().encode(log), to: new)
            try remove(old)
        }
        // the new one's own mark of how far back it read goes on
        let fill = file(LanHistory.fillFile, in: juggluco)
        if exists(fill), exists(file(LanHistory.fillFile, in: to)) { try remove(fill) }
        for name in contents(juggluco) where !Self.isReads(name) { try move(name, from: juggluco, to: to) }
        if contents(juggluco).isEmpty { try remove(juggluco) }
    }

    // MARK: - MiniMed's pump

    /// A person's pump rows as 0.23.0 kept them (`pump.json`).
    struct KeptPump: Codable {
        static let file = "pump.json"
        var info: PumpSourceInfo
        var rows: PumpUpdate
    }

    /// The rows kept with `from`'s history go into the pump stores of `to` (which can be the same folder).
    private func bringPump(_ from: URL, to: URL) async throws {
        // rows a start before this one put beside a history that couldn't be told whose it was
        let own = from.appending(path: PumpFileStore.folderName, directoryHint: .isDirectory)
        if from != to, exists(own) {
            try setAside(pumpFiles, in: own, to: to)
            let rows = try await PumpFileStore(directory: own, clock: clock).rows(CareLinkPumpMap.info.id)
            if let rows { try await add(rows, to: to) }
            try setAside(pumpFiles, in: own, to: to)
            try remove(own)
        }
        let old = file(KeptPump.file, in: from)
        guard exists(old) else { return }
        guard let pump = try? JSONDecoder().decode(KeptPump.self, from: Data(contentsOf: old)) else {
            return try move(KeptPump.file, from: from, to: to, as: "\(KeptPump.file).corrupt-\(seconds)")
        }
        try await add(pump.rows, to: to)
        try remove(old)
    }

    /// The rows of MiniMed's pump in the stores every pump shares: the person's read through CareLink then.
    private func carryPump() async throws {
        guard sharedPumpHasMiniMed else { return }
        // taking the rows out writes the files again without what couldn't be read
        try setAside(pumpFiles, in: sharedPump, to: sharedPump)
        let shared = PumpFileStore(directory: sharedPump, clock: clock)
        guard let rows = try await shared.rows(CareLinkPumpMap.info.id) else { return }
        if let span = Self.span(rows) {
            let to =
                if let owner = try await pumpOwner(span) {
                    KeptHistory.folder(KeptHistory.id(.miniMed, owner), in: kept)
                } else {
                    try nobodys(.miniMed)
                }
            try makeFolder(to)
            try await add(rows, to: to)
        }
        // only now, that they are in the other place
        try step()
        _ = try await shared.take(CareLinkPumpMap.info.id)
    }

    /// Whose the pump's rows between `span`'s two times are, nil when more than one person's is possible.
    ///
    /// 0.23.0 took the rows along when another person was picked, but not over a restart in between, nor when the account
    /// was signed out while another source was read: then the rows stayed for whoever came next. So everyone counts whose
    /// history has no rows of its own and was left after the first of these.
    private func pumpOwner(_ span: (first: Int64, last: Int64)) async throws -> String? {
        var people: [(key: String?, folder: URL, until: Int64)] = []
        if let key = said(in: place(.miniMed))?.key { people.append((key, place(.miniMed), .max)) }
        let known = known(.miniMed)
        for name in oldNames(.miniMed) {
            let folder = KeptHistory.folder(name, in: kept)
            let left = Int64(info(in: folder)?.keptAt ?? .max)
            let key = whose(name, .miniMed, known: known)
            guard !exists(file(KeptPump.file, in: folder)), left >= span.first, key == nil || key != people.first?.key
            else { continue }
            people.append((key, folder, left))
        }
        guard people.count == 1, let key = people[0].key else { return nil }
        // an answer reaches a day back, a suspend two: rows from long before the person's first reading, or from after they
        // were left, are someone's whose history was deleted since
        let day: Int64 = 86_400
        let readings = try await ReadingsFileStore(directory: people[0].folder, clock: clock).load(since: .distantPast)
        guard let first = readings.first.map({ Int64($0.t.timeIntervalSince1970) }), span.first >= first - 2 * day,
            people[0].until == .max || span.last <= people[0].until + day
        else { return nil }
        return key
    }

    private static func span(_ u: PumpUpdate) -> (first: Int64, last: Int64)? {
        let times =
            u.iob.map(\.t) + u.doses.map(\.t) + u.intervals.map(\.start) + u.modes.map(\.start) + u.parts.map(\.start)
            + u.alarms.map(\.t) + u.boluses.map(\.t) + [u.status?.t].compactMap { $0 }
        return times.min().flatMap { first in times.max().map { (first, $0) } }
    }

    /// `rows` added to the pump stores in `folder`: written whole beside them first, then put in their place in one step.
    private func add(_ rows: PumpUpdate, to folder: URL) async throws {
        let info = CareLinkPumpMap.info
        let place = folder.appending(path: PumpFileStore.folderName, directoryHint: .isDirectory)
        let beside = folder.appending(path: "pump.new", directoryHint: .isDirectory)
        if exists(beside) {
            try setAside(pumpFiles, in: beside, to: folder)
            try remove(beside)
        }
        if exists(place) { try setAside(pumpFiles, in: place, to: folder) }
        var all = rows
        if exists(place), let newer = try await PumpFileStore(directory: place, clock: clock).rows(info.id) {
            all = Self.join(rows, newer)
        }
        try step()
        try await PumpFileStore(directory: beside, clock: clock).put(info, all)
        try step()
        guard exists(place) else { return try FileManager.default.moveItem(at: beside, to: place) }
        guard renamex_np(beside.path, place.path, UInt32(RENAME_SWAP)) == 0 else {
            throw CocoaError(.fileWriteUnknown, userInfo: [NSFilePathErrorKey: place.path, "errno": errno])
        }
        try setAside(pumpFiles, in: beside, to: folder)
        try remove(beside)
    }

    /// The pump's rows of both stores: where the new store's answers listed everything, its insulin alone counts (no dose
    /// twice); any other row of either stays, whichever is the later.
    static func join(_ old: PumpUpdate, _ new: PumpUpdate) -> PumpUpdate {
        var all = PumpFeed(info: CareLinkPumpMap.info).merge(ended(old, by: new))
        for span in listed(new) { all = all.merge(PumpUpdate(covers: span)) }
        all = all.merge(ended(new, by: old))
        if let was = old.status, was.t > new.status?.t ?? .min {
            all.status = was
            all.maxBasal = old.maxBasal ?? all.maxBasal
        }
        return all.toUpdate()
    }

    /// The spans `rows`' answers listed in full: each left the active insulin at its time and lists the day before it (but
    /// its first half hour, as `CareLinkDisplay.covers`), from the first entry it has.
    private static func listed(_ rows: PumpUpdate) -> [PumpSpan] {
        let answers = rows.iob.map(\.t).sorted()
        let entries = (answers + rows.doses.map(\.t) + rows.intervals.map(\.start) + rows.boluses.map(\.t)).sorted()
        var spans: [PumpSpan] = []
        var i = 0
        for t in answers {
            while entries[i] < t - 86_400 + 1800 { i += 1 }
            if let last = spans.last, entries[i] <= last.to {
                spans[spans.count - 1].to = t
            } else {
                spans.append(PumpSpan(from: entries[i], to: t))
            }
        }
        return spans
    }

    /// `rows` with what still ran at their last answer ended by the first answer of `other` after it: nobody else ends it.
    private static func ended(_ rows: PumpUpdate, by other: PumpUpdate) -> PumpUpdate {
        let last = max(rows.iob.map(\.t).max() ?? .min, rows.status?.t ?? .min)
        guard let next = (other.iob.map(\.t) + [other.status?.t].compactMap { $0 }).filter({ $0 > last }).min() else {
            return rows
        }
        var u = rows
        for i in u.intervals.indices where u.intervals[i].end == nil {
            let start = u.intervals[i].start
            u.intervals[i].end = other.intervals.first { $0.start == start }?.end ?? max(start, next)
        }
        for i in u.modes.indices where u.modes[i].end == nil { u.modes[i].end = max(u.modes[i].start, next) }
        for i in u.alarms.indices where u.alarms[i].cleared == nil { u.alarms[i].cleared = max(u.alarms[i].t, next) }
        return u
    }

    private var sharedPump: URL {
        support.appending(path: PumpFileStore.folderName, directoryHint: .isDirectory)
    }

    /// The shared pump stores name MiniMed's (their files are read once at the start anyway).
    private var sharedPumpHasMiniMed: Bool {
        let name = Data("\"\(CareLinkPumpMap.info.id)\"".utf8)
        return ["pump.json", "pump-log.jsonl"].contains {
            (try? Data(contentsOf: file($0, in: sharedPump)))?.range(of: name) != nil
        }
    }

    // MARK: - what continues what

    /// The histories (a follow left with *Keep it*) said to be continued by one under its old name.
    private func continuedByOldNames() -> [(info: KeptHistory.Info, kind: SourceKind, old: String)] {
        contents(kept).compactMap { name in
            guard let info = info(in: KeptHistory.folder(name, in: kept)), let old = info.continuedBy,
                let kind = Self.sources.first(where: { Self.isOldName(old, $0) })
            else { return nil }
            return (info, kind, old)
        }
    }

    /// They are continued by the same person's folder of today.
    private func renameContinuations() {
        for (info, kind, old) in continuedByOldNames() where !exists(KeptHistory.folder(old, in: kept)) {
            guard let key = whose(old, kind, known: known(kind)) else { continue }
            var info = info
            info.continuedBy = KeptHistory.id(kind, key)
            try? write(info)
        }
    }

    // MARK: - files

    private static let readsFile = "reads.json"
    /// The source's own, which it joins or keeps itself (`KeptFile`): the file, what stands in for it, a copy of a damaged one.
    private static func isReads(_ name: String) -> Bool { name.hasPrefix(readsFile) }
    private var seconds: Int { Int(clock.now.timeIntervalSince1970) }

    /// Where `kind`'s person of the moment was.
    private func place(_ kind: SourceKind) -> URL {
        let name =
            switch kind {
            case .libreLinkUp: "librelinkup"
            case .nightscout: "nightscout"
            default: "carelink"
            }
        return support.appending(path: name, directoryHint: .isDirectory)
    }

    private func file(_ name: String, in folder: URL) -> URL {
        folder.appending(path: name, directoryHint: .notDirectory)
    }

    private func exists(_ url: URL) -> Bool { FileManager.default.fileExists(atPath: url.path) }

    /// What is in `folder` (none when it isn't there), without the Finder's own file.
    private func contents(_ folder: URL) -> [String] {
        ((try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []).filter { $0 != ".DS_Store" }
            .sorted()
    }

    /// The files of the readings and pump stores (`ReadingsFileStore`, `PumpFileStore`), and the folder of their months.
    private let readingsFiles = (names: [ReadingsFileStore.fileName], months: ReadingsFileStore.monthsFolder)
    private let pumpFiles = (names: ["pump.json", "pump-log.jsonl"], months: "pump-months")

    /// Of the store's `files` in `from`, what the disk refuses to read now, and the copies the store made of damaged ones,
    /// go beside the history in `to`: the rest can be written again or deleted.
    private func setAside(_ files: (names: [String], months: String), in from: URL, to: URL) throws {
        let months = from.appending(path: files.months, directoryHint: .isDirectory)
        if exists(months), (try? FileManager.default.contentsOfDirectory(atPath: months.path)) == nil {
            try move(files.months, from: from, to: to, as: "\(files.months).corrupt-\(seconds)")
        }
        for (folder, names) in [(from, contents(from)), (months, contents(months))] {
            for name in names {
                if name.contains(".corrupt-") {
                    if folder != to { try move(name, from: folder, to: to) }
                } else if folder == months || files.names.contains(name),
                    StoreFiles.isUnread(file(name, in: folder))
                {
                    guard files.months == readingsFiles.months else {
                        try move(name, from: folder, to: to, as: "\(name).corrupt-\(seconds)")
                        continue
                    }
                    let place = folder == from ? to : to.appending(path: files.months, directoryHint: .isDirectory)
                    try makeFolder(place)
                    // the stores' own name for one that waits to be read (`ReadingsFileStore`)
                    if !name.contains(StoreFiles.meanwhile) {
                        try move(name, from: folder, to: place, as: name + StoreFiles.meanwhile + "\(seconds)")
                    } else if folder != place {
                        try move(name, from: folder, to: place)
                    }
                }
            }
        }
    }

    /// `name` moved from one folder to another, beside one of the same name that is there already.
    private func move(_ name: String, from: URL, to: URL, as wanted: String? = nil) throws {
        let wanted = wanted ?? name
        var free = wanted
        var n = 1
        while exists(file(free, in: to)) {
            n += 1
            free = "\(wanted)-\(n)"
        }
        try step()
        try FileManager.default.moveItem(at: file(name, in: from), to: file(free, in: to))
        if free.contains(".corrupt-") || free.contains(StoreFiles.meanwhile) { aside.count.withLock { $0 += 1 } }
    }

    private func remove(_ url: URL) throws {
        try step()
        try FileManager.default.removeItem(at: url)
    }

    private func makeFolder(_ url: URL) throws {
        guard !exists(url) else { return }
        try step()
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
    }

    private func info(in folder: URL) -> KeptHistory.Info? {
        (try? Data(contentsOf: file(KeptHistory.infoFile, in: folder)))
            .flatMap { try? JSONDecoder().decode(KeptHistory.Info.self, from: $0) }
    }

    /// As `KeptHistory.write`, and it says when it couldn't.
    private func write(_ info: KeptHistory.Info) throws {
        try step()
        try StoreFiles.write(
            JSONEncoder().encode(info), to: file(KeptHistory.infoFile, in: KeptHistory.folder(info.id, in: kept)))
    }
}
