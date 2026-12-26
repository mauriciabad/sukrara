// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// The history and the settings as files: what comes in, what goes out, and the report over both. The hub has them
/// (`LiveLogic`); the reading and writing is beside the main thread, and whoever cancels the task stops it.
@Observable
final class FileDesk {
    /// What was imported on this iPhone, the newest first.
    private(set) var imports: [KeptImport] = []

    @ObservationIgnored private unowned let logic: LiveLogic
    @ObservationIgnored private let shelf: ImportShelf
    @ObservationIgnored private let clock: any TimeSource
    /// The settings a file's took the place of, for as long as they are offered back.
    private(set) var before: SettingsBefore?
    @ObservationIgnored private let beforeFile: JSONFileStore<SettingsBefore>
    /// The file on its way in: one at a time, and the next one opened takes its place.
    private(set) var incoming: ImportRun?
    /// An alert rings: no sheet covers it, and `incoming` waits until it is asked for.
    private(set) var isAside = false
    /// Android's import: CareLink's file and what accounts have. nil in a build without Android's Kotlin.
    @ObservationIgnored var engine: (any HistoryEngine)?
    /// CareLink's last 90 days, which come by themselves.
    private(set) var careLinkDays: CareLinkFillDesk?
    /// The page and the sheets over it that can show the file, the uppermost last (`TakesFiles`).
    var places: [UUID] = []
    /// Where the files wait for the share sheet: only the last one of each kind, and none after a start.
    private nonisolated let outbox: URL

    init(
        _ logic: LiveLogic, _ shelf: ImportShelf, before: URL, clock: any TimeSource, outbox: URL = .temporaryDirectory
    ) {
        beforeFile = JSONFileStore(url: before, clock: clock)
        self.logic = logic
        self.shelf = shelf
        self.clock = clock
        self.outbox = outbox.appending(path: "outbox", directoryHint: .isDirectory)
        try? FileManager.default.removeItem(at: self.outbox)
    }

    func look() async {
        imports = await shelf.kept()
        let kept = await beforeFile.load()
        guard let kept else { return before = nil }
        // those of now: the file was only half taken, and the start put them back itself
        let now = await logic.settings()
        let isOver = clock.now.timeIntervalSince(kept.at) >= SettingsBefore.stays || kept.settings == now
        before = isOver ? nil : kept
        if isOver { try? await beforeFile.save(nil) }
    }

    // MARK: what CareLink brings by itself

    /// `file`: where it got to.
    func fill(from lender: any LendsCareLink, file: URL) {
        guard let engine else { return }
        let place = FillPlace(lender.careLinkReports, shelf, file: file) { [weak logic] in
            guard let own = await logic?.ownHistory(), own.isWhole else { return nil }
            return Self.beside(own)
        }
        let days = CareLinkFillDesk(
            engine, place,
            isOwn: { [weak logic] in logic.map { $0.isOwn && $0.state.source.kind == .careLink } ?? false },
            changed: { [weak self] in
                _ = await self?.logic.changeImports { _ in .success(()) }
                await self?.look()
            })
        lender.onCareLink = { [weak days] in days?.hears($0) }
        careLinkDays = days
    }

    /// The person deleted what was kept of `history`: what came by itself of that account goes too.
    func forgotten(_ history: String) async {
        await look()
        for one in imports where one.byItself == history { _ = await remove(one.id) }
    }

    // MARK: in

    /// A file chosen here, or opened with Sukrara from another app.
    func open(_ file: URL, aside: Bool = false) {
        close()
        let run = ImportRun(file, self)
        (incoming, isAside) = (run, aside)
        run.start()
    }

    /// What an account has: shown and asked about as a file.
    func fetch(_ fetching: Fetching) {
        close()
        let run = ImportRun(fetching, self)
        (incoming, isAside) = (run, false)
        run.start()
    }

    /// *Reset All Settings*: the standard ones come as a file's do, with all they change said first, *Undo* and *Put Back* after it.
    func openStandard() async {
        let now = await logic.settings()
        let file = outbox.appending(path: "standard/" + SettingsFile.name(clock.now))
        var standard = OwnSettings()
        // those that come with an account or a page of sharing begin with it
        (standard.uploadsEvery, standard.libreViewEvery) = (
            now.uploadsEvery.map { _ in Int(SettingsSpec.nostrInterval.default) },
            now.libreViewEvery.map { _ in SettingsSpec.libreViewInterval.default }
        )
        standard.look = standard.look.after(now.look)
        guard let data = try? SettingsFile.write(standard, app: ""), (try? StoreFiles.write(data, to: file)) != nil
        else {
            return
        }
        close()
        let run = ImportRun(file, self, isStandard: true)
        (incoming, isAside) = (run, false)
        run.start()
    }

    /// `found`, setting by setting, over those of now.
    func filed(_ found: SettingsFile.Found) -> FiledSettings { FiledSettings(again(found), over: logic.ownSettings) }

    /// An alert came.
    func stepAside() {
        guard let incoming else { return }
        if incoming.isDone { close() } else { isAside = true }
    }

    /// Its yes was done. The alert that came meanwhile, maybe by these settings, put it aside, but nothing is left to ask.
    func finished(_ run: ImportRun) { if isAside, incoming === run, run.isDone { close() } }

    /// The file that waits to be asked for. Not while its yes is being done: there is no more *Don't Import* then.
    var waiting: ImportRun? { isAside && incoming?.isBusy == false ? incoming : nil }

    /// Asked for. The settings may have been changed since the file was read.
    func show() {
        incoming?.lookAgain()
        isAside = false
    }

    /// *Done*, *Stop* or the no.
    func close() {
        incoming?.stop()
        (incoming, isAside) = (nil, false)
    }

    /// Why nothing can be imported now, before a file is asked for; nil = it can.
    var refusal: ImportRefusal? {
        if !logic.isOwn { return .theirs }
        return logic.hasHistory ? nil : .noSource
    }

    /// Reads `file` and says what of it is new. Nothing changes until `add`.
    func read(_ file: URL, progress: @escaping @Sendable (Double) -> Void) async throws -> ImportShelf.Waiting {
        // the file may have started the app: whose glucose is here is known once what was kept is read
        await logic.settled()
        if let refusal { throw refusal }
        guard let own = await logic.ownHistory() else { throw ImportRefusal.noSource }
        let shelf = shelf
        if let engine, let head = await PickedFile.head(file), engine.isCareLink(head) {
            let text = try await PickedFile.open(file) { try PickedFile.text($0) }
            return try await shelf.fetch(engine.careLink(text), beside: Self.beside(own)) { progress($0.done ?? 0) }
        }
        do {
            return try await PickedFile.open(file) {
                try await shelf.read(
                    $0, zone: .current, beside: Self.beside(own), progress: progress)
            }
        } catch let problem as HistoryFile.Problem {
            throw switch problem {
            case .notGlucoseData: ImportRefusal.notGlucoseData
            case .unknownDates(let first): ImportRefusal.unknownDates(first)
            case .tooMuch: ImportRefusal.tooMuch
            case .unreadable: ImportRefusal.unreadable
            }
        }
    }

    /// As `read`, of an account.
    func read(_ fetching: Fetching, step: @escaping @Sendable (FetchStep) -> Void) async throws -> ImportShelf.Waiting {
        await logic.settled()
        if let refusal { throw refusal }
        guard let own = await logic.ownHistory() else { throw ImportRefusal.noSource }
        return try await shelf.fetch(fetching, beside: Self.beside(own), step: step)
    }

    private nonisolated static func beside(_ own: OwnHistory) -> ImportShelf.Own {
        .init(
            readings: own.readings, entries: own.log.entries, reader: own.reader,
            pumps: Set(own.log.locks.filter { $0.value == .pump }.keys))
    }

    func add(_ waiting: ImportShelf.Waiting) async -> Answer {
        let answer = await logic.changeImports { await $0.add(waiting) }
        await look()
        return answer
    }

    func drop(_ waiting: ImportShelf.Waiting) async { await shelf.drop(waiting) }

    /// *Undo*, and *Delete* later: all of what one import brought goes.
    func remove(_ id: String) async -> Answer {
        if imports.contains(where: { $0.id == id && $0.byItself != nil }) { await careLinkDays?.removed() }
        let answer = await logic.changeImports { await $0.remove(id) }
        await look()
        return answer
    }

    // MARK: out

    /// The sensor of *This Sensor*.
    static func sensor(_ sensor: SensorInfo?) -> GlucoseCsv.Sensor? {
        sensor.map {
            GlucoseCsv.Sensor(serial: "", start: Int64($0.start), end: $0.end.isFinite ? Int64($0.end) : .max / 2)
        }
    }

    /// What was written: the file, and what is in it.
    struct Export: Equatable, Sendable {
        var file: URL
        /// Rows of glucose, at most one per 5 minutes, and treatments.
        var readings = 0
        var treatments = 0
    }

    /// Writes `period` as LibreView's CSV, a month at a time: years of it are never in memory whole.
    func export(_ period: GlucoseCsv.Period, progress: @escaping @Sendable (Double) -> Void) async throws -> Export {
        guard let own = await logic.ownHistory() else { throw ImportRefusal.noSource }
        return try await Self.write(
            own, own.isWhole ? shelf : nil, period, sensor: Self.sensor(own.sensor), unit: logic.look.unit,
            now: clock.now,
            in: outbox.appending(path: "history", directoryHint: .isDirectory), progress: progress)
    }

    @concurrent nonisolated private static func write(
        _ own: OwnHistory, _ imports: ImportShelf?, _ period: GlucoseCsv.Period, sensor: GlucoseCsv.Sensor?,
        unit: GlucoseUnit,
        now: Date, in outbox: URL, progress: @Sendable (Double) -> Void
    ) async throws -> Export {
        let entries = own.log.entries.filter { !$0.del }
        let first = [try? await own.readings.oldest(), await imports?.oldest()].compactMap { $0 }.min()
        let oldest = min(first.map { Int64($0.timeIntervalSince1970) } ?? .max, entries.map(\.t).min() ?? .max)
        guard
            let range = period.range(
                now: Int64(now.timeIntervalSince1970), sensor: sensor, oldest: oldest == .max ? nil : oldest)
        else { throw ImportRefusal.noSource }
        let zone = TimeZone.current
        let file = outbox.appending(path: GlucoseCsv.fileName(from: range.from, to: range.to, zone: zone))
        do {
            try? FileManager.default.removeItem(at: outbox)
            try FileManager.default.createDirectory(at: outbox, withIntermediateDirectories: true)
            try Data(GlucoseCsv.head(generatedAt: Int64(now.timeIntervalSince1970), unit: unit).utf8).write(to: file)
            let out = try FileHandle(forWritingTo: file)
            defer { try? out.close() }
            try out.seekToEnd()
            var export = Export(file: file)
            var last: Int64?
            var from = range.from
            while from < range.to {
                try Task.checkCancellation()
                let to = min(from + 31 * 86_400, range.to)
                let readings = await own.readings(
                    from: Date(timeIntervalSince1970: Double(from)), to: Date(timeIntervalSince1970: Double(to)),
                    with: imports)
                let rows = GlucoseCsv.rows(
                    readings: readings, treatments: entries, from: from, to: to, zone: zone, sensor: sensor, unit: unit,
                    after: &last)
                try out.write(contentsOf: Data(rows.text.utf8))
                export.readings += rows.readings
                export.treatments += rows.treatments
                from = to
                progress(Double(from - range.from) / Double(range.to - range.from))
            }
            return export
        } catch let cancelled as CancellationError {
            try? FileManager.default.removeItem(at: file)
            throw cancelled
        } catch {
            try? FileManager.default.removeItem(at: file)
            throw ImportRefusal.notStored
        }
    }

    /// The report's numbers over the last `days`; nil = nobody's glucose is here.
    func report(days: Int) async -> GlucoseReport? {
        guard let own = await logic.ownHistory() else { return nil }
        let look = logic.look
        return await Self.count(own, own.isWhole ? shelf : nil, days: days, look, now: clock.now)
    }

    /// The numbers of several periods, for the Apple Watch, which has only the last day; none = nobody's glucose is here.
    func counted(days: [Int]) async -> [GlucoseReport.Counted] {
        guard let own = await logic.ownHistory(), let most = days.max() else { return [] }
        return await Self.count(own, own.isWhole ? shelf : nil, days, most, logic.look.config, now: clock.now)
    }

    @concurrent nonisolated private static func count(
        _ own: OwnHistory, _ imports: ImportShelf?, _ days: [Int], _ most: Int, _ config: GraphConfig, now: Date
    ) async -> [GlucoseReport.Counted] {
        let readings = await own.readings(
            from: now.addingTimeInterval(-Double(most) * 86_400 - 3600), to: now.addingTimeInterval(1), with: imports
        ).map(GlucoseRange.normalised).map(GraphReading.init)
        return days.map { GlucoseReport.count(readings, days: $0, now: now.timeIntervalSince1970, config: config) }
    }

    @concurrent nonisolated private static func count(
        _ own: OwnHistory, _ imports: ImportShelf?, days: Int, _ look: LookFacts, now: Date
    ) async -> GlucoseReport {
        // a trend and a gap are told from the readings before
        let readings = await own.readings(
            from: now.addingTimeInterval(-Double(days) * 86_400 - 3600), to: now.addingTimeInterval(1), with: imports)
        return .of(
            readings.map(GlucoseRange.normalised).map(GraphReading.init), days: days, now: now.timeIntervalSince1970,
            config: look.config, unit: look.unit)
    }

    // MARK: the settings

    func writeSettings() async throws -> URL {
        let now = await logic.settings()
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
        let file = outbox.appending(path: "settings/" + SettingsFile.name(clock.now))
        do { try StoreFiles.write(SettingsFile.write(now, app: version), to: file) } catch {
            throw ImportRefusal.notStored
        }
        return file
    }

    /// What the file would change; `take` does it.
    func readSettings(_ file: URL) async throws -> SettingsFile.Found {
        let now = await logic.settings()
        do {
            return try await PickedFile.open(file) { url in
                let size = try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? Int
                guard let size, size <= SettingsFile.mostBytes else { throw ImportRefusal.notSettings }
                guard let data = try? Data(contentsOf: url) else { throw ImportRefusal.unreadable }
                return try SettingsFile.read(data, over: now)
            }
        }
    }

    var settings: OwnSettings { logic.ownSettings }

    /// `found` over the settings of now: what was changed here since it was read stays, unless the file has it.
    func again(_ found: SettingsFile.Found) -> SettingsFile.Found {
        (try? SettingsFile.read(found.file, over: logic.ownSettings)) ?? found
    }

    /// The rules that would alert here with `alerts` as this iPhone's own: a follower's are the followed person's in
    /// part.
    func inForce(_ alerts: AlertSettings) -> AlertSettings { logic.inForce(own: alerts) }

    /// A file's settings from here on. Those before them are on the disk first: they can come back after the app was
    /// ended too.
    func take(_ found: SettingsFile.Found) async -> Answer {
        let now = await logic.settings()
        let settings = again(found).settings
        let old = SettingsBefore(at: clock.now, settings: now)
        do { try await beforeFile.save(old) } catch { return .failure(.notStored) }
        let answer = await logic.set(settings)
        if case .failure = answer { try? await beforeFile.save(before) } else { before = old }
        return answer
    }

    /// What *Put Back* gives: the settings from before the file, but for what no file had changed.
    var old: OwnSettings? {
        before.map {
            var old = $0.settings
            old.alerts = SettingsFile.keeping(logic.ownSettings.alerts, in: old.alerts)
            return old
        }
    }

    /// *Undo*, and *Put Back* later: the settings are again as they were before the file.
    func putBack() async -> Answer {
        guard let old else { return .success(()) }
        let answer = await logic.set(old)
        if case .success = answer {
            self.before = nil
            try? await beforeFile.save(nil)
        }
        return answer
    }
}

nonisolated struct SettingsBefore: Codable, Equatable, Sendable {
    /// When the file's came.
    var at: Date
    var settings: OwnSettings

    /// How long they are offered back.
    static let stays: TimeInterval = 30 * 86_400
}

/// The history of whoever's glucose shows, as the files read it.
nonisolated struct OwnHistory: Sendable {
    var readings: any ReadingsStoring
    /// With the imported ones when `isWhole`.
    var log: LogFacts
    var sensor: SensorInfo?
    var earlier: EarlierClock?
    /// It is the person's own: what was imported is part of it.
    var isWhole = false
    /// Whose the readings are (contracts/sources).
    var reader = ""

    func readings(from: Date, to: Date, with imports: ImportShelf?) async -> [Reading] {
        let stored = ((try? await readings.load(from: from, to: to)) ?? []).filter {
            !(earlier?.leavesOut($0.t) ?? false)
        }
        guard let imports else { return stored }
        return ImportRules.joined(stored, await imports.readings(from: from, to: to))
    }
}

/// A file of another app: *Files*, Mail, AirDrop.
nonisolated enum PickedFile {
    enum Kind: Sendable { case history, settings }

    /// Runs `body` with `file`, which may lie outside this app (and be fetched from iCloud first). What iOS copied into
    /// the app's own inbox goes afterwards.
    @concurrent static func open<T: Sendable>(_ file: URL, _ body: @Sendable (URL) async throws -> T) async throws -> T
    {
        let isOutside = file.startAccessingSecurityScopedResource()
        defer { if isOutside { file.stopAccessingSecurityScopedResource() } }
        var problem: NSError?
        var isThere = false
        // the copy in iCloud comes down here; it is read below, not in the block, so that *Stop* can stop it
        NSFileCoordinator().coordinate(readingItemAt: file, options: .withoutChanges, error: &problem) { url in
            isThere = FileManager.default.isReadableFile(atPath: url.path)
        }
        guard problem == nil, isThere else { throw ImportRefusal.unreadable }
        return try await body(file)
    }

    /// CareLink's export has 90 days at most: far bigger isn't one.
    private static let mostText = 64 << 20

    /// Its first characters; nil = it can't be read.
    @concurrent static func head(_ file: URL) async -> String? {
        try? await open(file) { url in
            let handle = try FileHandle(forReadingFrom: url)
            defer { try? handle.close() }
            return decoded(try handle.read(upToCount: 1 << 16) ?? Data())
        }
    }

    /// All of it.
    static func text(_ file: URL) throws -> String {
        let size = try? FileManager.default.attributesOfItem(atPath: file.path)[.size] as? Int
        guard let size, size <= mostText else { throw ImportRefusal.notGlucoseData }
        guard let data = try? Data(contentsOf: file) else { throw ImportRefusal.unreadable }
        return decoded(data)
    }

    /// UTF-16 with its mark, else UTF-8.
    private static func decoded(_ data: Data) -> String {
        let isWide = data.starts(with: [0xFF, 0xFE]) || data.starts(with: [0xFE, 0xFF])
        // a part of a file may end in half a character
        return isWide
            ? String(data: data.prefix(data.count & ~1), encoding: .utf16) ?? "" : String(decoding: data, as: UTF8.self)
    }

    /// What it looks like from its first characters: a settings file is JSON.
    @concurrent static func kind(_ file: URL) async -> Kind {
        let start = try? await open(file) { url in
            let handle = try FileHandle(forReadingFrom: url)
            defer { try? handle.close() }
            return try handle.read(upToCount: 64) ?? Data()
        }
        let first = (start ?? Data()).first { ![0x20, 0x09, 0x0A, 0x0D, 0xEF, 0xBB, 0xBF].contains($0) }
        return first == UInt8(ascii: "{") ? .settings : .history
    }

    /// iOS puts what AirDrop or a mail brings in an inbox of the app's own and leaves it there: `Documents/Inbox`, or
    /// `tmp/<app>-Inbox` as other developers saw. Nothing outside those two is touched.
    static func forget(
        _ file: URL, documents: URL = .documentsDirectory, temporary: URL = .temporaryDirectory
    ) {
        func parts(_ url: URL) -> [String] { url.resolvingSymlinksInPath().pathComponents }
        let file = file.resolvingSymlinksInPath()
        func isIn(_ folder: URL, _ isInbox: (String) -> Bool) -> Bool {
            let (above, path) = (parts(folder), file.pathComponents)
            return path.count > above.count + 1 && path.starts(with: above) && isInbox(path[above.count])
        }
        let isInInbox = isIn(documents) { $0 == "Inbox" } || isIn(temporary) { $0.hasSuffix("-Inbox") }
        if isInInbox { try? FileManager.default.removeItem(at: file) }
    }
}
