// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// What the hub keeps of one person's log beside the readings.
nonisolated struct KeptLog: Codable, Sendable {
    var v = 1
    /// Logged on this iPhone, deleted ones too.
    var own = TreatmentLog()
    /// What came with the glucose, as last told.
    var given: [Treatment] = []
    var locks: [String: LogFacts.Lock] = [:]
    var name: String?
    /// The first name alone, where the source has first and last name.
    var firstName: String?
    var sensor: SensorInfo?
    /// When the source last answered, once the sensor was past its end.
    var answered: Date?
    /// From when on this source was read (`LiveLogic.begun`).
    var readsSince: Date?
    /// The readings a clock set back leaves out; nil = never set back.
    var earlier: EarlierClock?
    /// What is known of the insulin pens whose doses are in `own` (`PensPart`), as Android's rules write it; nil = none was read.
    var pens: String?
    /// When that was written: the pens are the person's, and of their histories the last one written knows most of them.
    var pensAt: Date?
    /// Who else wrote an entry of `own`, by its id: followers who may add; nil = nobody ever did.
    var writers: [String: Writers]?

    /// The followers who wrote it first and last; nil = this iPhone's person.
    struct Writers: Codable, Equatable, Sendable {
        var creator: String?
        var author: String?
        /// The version of the entry that is the author's: a later one was written by somebody else (on a Nightscout site).
        var u: Int64?
    }

    /// Written here or by a follower, into `own` or into the source's log.
    mutating func wrote(_ entries: [SharedEntry]) {
        for one in entries where one.creator != nil || one.author != nil || writers?[one.treatment.id] != nil {
            let now = Writers(creator: one.creator, author: one.author, u: one.treatment.u)
            writers = (writers ?? [:]).merging([one.treatment.id: now]) { $1 }
        }
    }
}

/// What was read when the app ended.
nonisolated struct KeptSource: Codable, Equatable, Sendable {
    var v = 1
    var source = SourceFacts()
    /// Whose glucose (`SourceNews.history`); nil = nobody's.
    var history: String?
    /// The one a forgotten sensor left, while no other glucose is read.
    var past: String?
    /// `history` is the glucose of this iPhone's own person, read here and not from another Sukrara: only then may it go out to
    /// followers. Kept with `history`, never worked out from `source`: that one changes first (#402).
    var isOwn: Bool?
    /// What was chosen for followers.
    var sharing: KeptSharing?
    /// A source has said it: nobody read is then what was chosen too, and nothing that isn't known.
    var isSaid: Bool?
}

/// The hub's files, in the app's own container. Every one can be read and written with the iPhone locked, from the first
/// time it was unlocked on: iOS wakes the app in a pocket.
nonisolated struct LiveFiles: Sendable {
    let paths: SukraraPaths

    private var folder: URL { paths.appSupport.appending(path: "live", directoryHint: .isDirectory) }
    /// One folder per person (`SourceNews.history`): two histories never share a file.
    private var histories: URL { folder.appending(path: "histories", directoryHint: .isDirectory) }
    private var sourceFile: URL { file("source.json") }
    var alertSettings: URL { file("alerts.json") }
    /// What came from files (`ImportShelf`).
    /// Where CareLink's days by themselves got to.
    var careLinkDays: URL { folder.appending(path: "carelink-days.json", directoryHint: .notDirectory) }
    var imports: URL { folder.appending(path: "imports", directoryHint: .isDirectory) }
    /// The settings before those of a file (`FileDesk`).
    var settingsBefore: URL { file("settings-before.json") }
    /// While those of a file take their place: all of them as they were (`LiveLogic.set(_:)`).
    private var settingsHalf: URL { file("settings-half.json") }
    /// Whether the sensor's end goes into the calendar, and which have (`SensorCalendar`).
    var sensorCalendar: URL { file("sensor-calendar.json") }
    /// The last day's alerts (`PastAlerts`).
    var pastAlerts: URL { file("past-alerts.json") }
    /// The followers' messages that were handled.
    var sharingHandled: URL { file("sharing-handled.json") }
    /// Not in a backup (`ThisIPhone`).
    var thisIPhone: URL { file("this-iphone") }
    /// The rules' state for the followers (`FollowersAlerts`).
    var followersAlerts: URL { file("followers-alerts.json") }

    /// Where what LibreView has and still lacks is kept (`KotlinLibreView`): no password, no token.
    var libreView: URL { folder }

    private func file(_ name: String) -> URL { folder.appending(path: name, directoryHint: .notDirectory) }

    /// What was read when the app ended, and where it is kept. `isKnown`: false = there was a file, and it can't be read or is damaged,
    /// now or at an earlier start that ended before another one was written.
    func openSource(_ clock: any TimeSource) -> (store: JSONFileStore<KeptSource>, now: KeptSource, isKnown: Bool) {
        var file = KeptFile<KeptSource>.json(sourceFile)
        let now = file.read(now: clock.now)
        let isKnown = !file.isUnread && (now != nil || !StoreFiles.hasDamagedCopy(sourceFile))
        return (JSONFileStore(file, read: now, clock: clock), now ?? KeptSource(), isKnown)
    }
    /// A package's own file, `live/<name>.json`: what must survive the app's end. A setting in it has its place in the schema.
    func store<Value: Codable & Sendable & Joinable>(_ name: String, _ clock: any TimeSource) -> JSONFileStore<Value> {
        JSONFileStore(url: file("\(name).json"), clock: clock)
    }
    func look(_ clock: any TimeSource) -> JSONFileStore<LookFacts> {
        JSONFileStore(url: file("look.json"), clock: clock)
    }
    func sensorEnd(_ clock: any TimeSource) -> JSONFileStore<SensorEndSettings> {
        JSONFileStore(url: file("sensor-end.json"), clock: clock)
    }

    /// `was`: the app was ended while a file's settings were half taken, and these are those of before; nil = it wasn't.
    func openSettingsHalf(_ clock: any TimeSource) -> (store: JSONFileStore<OwnSettings>, was: OwnSettings?) {
        var file = KeptFile<OwnSettings>.json(settingsHalf)
        let was = file.read(now: clock.now)
        return (JSONFileStore(file, read: was, clock: clock), was)
    }

    func pumpCare(_ clock: any TimeSource) -> JSONFileStore<KeptPumpCare> {
        JSONFileStore(url: file("pump-care.json"), clock: clock)
    }
    func pumpCareMemory(_ clock: any TimeSource) -> JSONFileStore<PumpCareMemory> {
        JSONFileStore(url: file("pump-care-memory.json"), clock: clock)
    }

    /// A folder's name says whose it is, and can hold any id (an address, a key).
    static func folderName(_ history: String) -> String {
        let hash = SHA256.hash(data: Data(history.utf8)).prefix(8).map { String(format: "%02x", $0) }.joined()
        let safe = history.lowercased().map { $0.isASCII && ($0.isLetter || $0.isNumber) ? $0 : "_" }.prefix(40)
        return String(safe) + "-" + hash
    }

    func open(_ history: String, _ clock: any TimeSource) async -> OpenHistory<KeptLog> {
        await .open(Self.folderName(history), new: KeptLog(), in: histories, clock: clock)
    }

    /// The person deleted this history.
    func forget(_ history: String) {
        try? FileManager.default.removeItem(
            at: histories.appending(path: Self.folderName(history), directoryHint: .isDirectory))
    }

    func prepare() {
        let fm = FileManager.default
        for folder in [paths.appSupport, folder, histories] {
            try? fm.createDirectory(at: folder, withIntermediateDirectories: true)
            #if os(iOS)
                // what is written in a folder gets its protection
                try? fm.setAttributes(
                    [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication], ofItemAtPath: folder.path
                )
            #endif
        }
        if !fm.fileExists(atPath: unlocked.path) { _ = isUnlockedOnce }
    }

    /// The iPhone was started and not unlocked yet: nothing kept can be read, and must not be taken for nothing. Only that:
    /// with a file that can't be read for another reason the app goes on (`KeptFile`), else it would never start again. iOS says it
    /// with EPERM; with any other answer it counts as locked unless the iPhone was surely unlocked.
    var isLocked: Bool {
        guard case .unread(let error) = StoreFiles.look(sourceFile) else { return false }
        return StoreFiles.isLocked(error) || !isUnlockedOnce
    }

    /// Nothing but a file that iOS lets be read and written from the first unlock on.
    var unlocked: URL { file("unlocked") }

    /// The iPhone was unlocked since it was started: such a file can be read, or made.
    private var isUnlockedOnce: Bool {
        if case .data(let data) = StoreFiles.look(unlocked), !data.isEmpty { return true }
        return (try? Data("1".utf8).write(to: unlocked, options: .completeFileProtectionUntilFirstUserAuthentication))
            != nil
    }

    func loadAlertSettings(now: Date = Date()) -> AlertSettings {
        var file = alertFile
        return file.read(now: now) ?? AlertSettings()
    }

    /// The person's own alert settings. While their file can't be read the rules run with the defaults, every alert on.
    var alertFile: KeptFile<AlertSettings> {
        KeptFile(
            alertSettings,
            decode: {
                guard try JSONSerialization.jsonObject(with: $0) is [String: Any] else {
                    throw CocoaError(.coderInvalidValue)
                }
                return .decode($0)
            }, encode: { $0.encoded() }, join: { .joined($0, $1) })
    }

    /// There may be something to look at again (`LiveLogic.lookAgain`).
    var hasUnread: Bool { UnreadFiles.shared.hasNews(in: paths.appSupport) }
    /// What can't be read for long.
    func unread(now: Date) -> [StoreIssue] {
        UnreadFiles.shared.lasting(in: paths.appSupport, now: now)
    }
}
