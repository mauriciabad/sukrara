// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// How an import by Android's Kotlin goes on.
nonisolated struct FetchStep: Equatable, Sendable {
    /// 0...1; nil = how much there is isn't known.
    var done: Double?
    /// How far back it is.
    var reached: Date?
}

/// How it ended. What it brought is in its folder.
nonisolated struct FetchEnd: Equatable, Sendable {
    var alreadyHere = 0
    var tooNew = 0
    var skipped = 0
    /// Of a pump whose clock can't be told.
    var noClock = 0
    /// By the person, before it was through.
    var isStopped = false
    var refusal: ImportRefusal?
}

/// One import, ready to go.
nonisolated struct Fetching: Sendable {
    let source: ImportSource
    /// Puts what is new into the folder. A task that is cancelled stops it, and what came until then stays there.
    let run: @Sendable (_ folder: ImportFolder, _ step: @escaping @Sendable (FetchStep) -> Void) async -> FetchEnd
}

/// Tandem's own sign-in page, on its way: Sukrara never sees the password and keeps nothing of it.
nonisolated struct TandemDoor: Sendable {
    let page: URL
    /// Whether `url` is where the sign-in comes back. That page is never opened.
    let isBack: @Sendable (URL) -> Bool
    let fetching: @Sendable (_ back: URL) -> Fetching
}

/// Android's import of a history (`KotlinHistory`), for what this app's Swift doesn't read.
protocol HistoryEngine: AnyObject {
    /// `head`: the first characters of a file.
    func isCareLink(_ head: String) -> Bool
    func careLink(_ text: String) -> Fetching
    /// All of the account that is signed in under *Tidepool*; nil = it can't be asked.
    func tidepool() -> Fetching?
    /// In the United States Tandem has other accounts than elsewhere.
    func tandem(isUnitedStates: Bool) -> TandemDoor?
    /// CareLink's last 90 days by themselves; `state`: called on any thread.
    func careLinkDays(_ place: FillPlace, state: @escaping @Sendable (FillState) -> Void) -> any CareLinkDays
}

/// What Android's Kotlin asks of where an import goes.
nonisolated protocol ImportKeeping: Sendable {
    func readings(from: Date, to: Date) async -> [ImportFolder.Here]
    func all() async -> [ImportFolder.HereEntry]
    /// false: there is no room.
    func keep(_ some: [Reading]) async -> Bool
    func keep(_ some: [Treatment]) async -> Bool
    func keep(_ info: PumpSourceInfo, _ rows: PumpUpdate) async -> Bool
}

/// Who shows the pumps' pasts that came with imports (`PumpDesk`).
protocol TakesPumpPasts: AnyObject {
    /// All there are now.
    func imported(_ pasts: [(info: PumpSourceInfo, rows: PumpUpdate)])
}

/// Where one import puts what is new, beside what is here: of no weight until the person says yes (`ImportShelf.add`).
actor ImportFolder: ImportKeeping {
    /// A reading that is here, and whose it is (contracts/sources: `carelink`, `import-tidepool` …).
    struct Here: Sendable {
        var reading: Reading
        var source: String
    }

    /// An entry that is here. `isPumps`: a pump gave it. `from`: the import it came with.
    struct HereEntry: Sendable {
        var entry: Treatment
        var isPumps = false
        var from: ImportSource?
    }

    private let source: ImportSource
    private let here: @Sendable (Date, Date) async -> [Here]
    let entries: [HereEntry]
    private let readings: ReadingsFileStore
    private let pump: PumpFileStore
    private(set) var brought = KeptImport(source: .file, at: .distantPast)
    private(set) var new: [Treatment] = []

    init(
        _ place: URL, source: ImportSource, clock: any TimeSource, entries: [HereEntry],
        here: @escaping @Sendable (Date, Date) async -> [Here]
    ) {
        (self.source, self.here, self.entries) = (source, here, entries)
        readings = ReadingsFileStore(directory: place, clock: clock)
        pump = PumpFileStore(
            directory: place.appending(path: PumpFileStore.folderName, directoryHint: .isDirectory), clock: clock)
    }

    /// Without this import's own.
    func all() -> [HereEntry] { entries }

    /// In [from, to), this import's own too.
    func readings(from: Date, to: Date) async -> [Here] {
        let own = (try? await readings.load(from: from, to: to)) ?? []
        return await here(from, to) + own.map { Here(reading: $0, source: source.reader) }
    }

    /// false: there is no room.
    func keep(_ some: [Reading]) async -> Bool {
        guard !some.isEmpty else { return true }
        do { try await readings.merge(some.sorted { $0.t < $1.t }) } catch { return false }
        brought.readings += some.count
        for reading in some { reach(reading.t) }
        return true
    }

    func keep(_ some: [Treatment]) -> Bool {
        new += some
        brought.entries += some.count
        for entry in some { reach(Date(timeIntervalSince1970: TimeInterval(entry.t))) }
        return true
    }

    func keep(_ info: PumpSourceInfo, _ rows: PumpUpdate) async -> Bool {
        do {
            if brought.hasPump != true { try await pump.attach(info) }
            try await pump.store(info, rows)
        } catch { return false }
        brought.hasPump = true
        return true
    }

    private func reach(_ at: Date) {
        brought.from = min(brought.from ?? at, at)
        brought.to = max(brought.to ?? at, at)
    }
}

nonisolated extension ImportSource {
    /// Whose its readings are for the rules of what is the same one (contracts/sources/dedup.json).
    var reader: String { "import-\(rawValue)" }
}
