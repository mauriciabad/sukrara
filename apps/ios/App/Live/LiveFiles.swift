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
    var sensor: SensorInfo?
    /// When the source last answered, once the sensor was past its end.
    var answered: Date?
    /// From when on this source was read (`LiveLogic.begun`).
    var readsSince: Date?
    /// The readings a clock set back leaves out; nil = never set back.
    var earlier: EarlierClock?
    /// Who else wrote an entry of `own`, by its id: followers who may add; nil = nobody ever did.
    var writers: [String: Writers]?

    /// The followers who wrote it first and last; nil = this iPhone's person.
    struct Writers: Codable, Equatable, Sendable {
        var creator: String?
        var author: String?
    }

    /// What the source's log holds from now on; `isShared`: others see it too. One that is gone from it was deleted on the site,
    /// and the source says no more of it: that it is deleted is kept in `own`, or whoever follows would go on seeing it. Not when
    /// nothing is left: a source that lost or emptied its file says that too, and nobody's doses are taken back for it.
    mutating func given(_ now: [Treatment], isShared: Bool, at time: Date) {
        let there = Set(now.map(\.id))
        let gone = given.filter { !$0.del && !there.contains($0.id) && own.entries[$0.id]?.del != true }
        given = now
        guard isShared, !now.isEmpty else { return }
        own.merge(
            gone.map {
                var one = $0
                (one.del, one.u) = (true, max(Int64(time.timeIntervalSince1970 * 1000), $0.u + 1))
                return one
            })
        // nor a follower did it, who would have been told already
        for one in gone { writers?[one.id]?.author = nil }
    }

    /// Written here or by a follower, into `own` or into the source's log: that one tells nothing more of what is deleted.
    mutating func wrote(_ entries: [SharedEntry]) {
        own.merge(entries.map(\.treatment).filter(\.del))
        for one in entries {
            let now = Writers(creator: one.creator, author: one.author)
            if now != Writers() || writers?[one.treatment.id] != nil {
                writers = (writers ?? [:]).merging([one.treatment.id: now]) { $1 }
            }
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
    /// The followers' messages that were handled.
    var sharingHandled: URL { file("sharing-handled.json") }
    /// The rules' state for the followers (`FollowersAlerts`).
    var followersAlerts: URL { file("followers-alerts.json") }

    private func file(_ name: String) -> URL { folder.appending(path: name, directoryHint: .notDirectory) }

    func source(_ clock: any TimeSource) -> JSONFileStore<KeptSource> { JSONFileStore(url: sourceFile, clock: clock) }
    func look(_ clock: any TimeSource) -> JSONFileStore<LookFacts> {
        JSONFileStore(url: file("look.json"), clock: clock)
    }
    func sensorEnd(_ clock: any TimeSource) -> JSONFileStore<SensorEndSettings> {
        JSONFileStore(url: file("sensor-end.json"), clock: clock)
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
    }

    /// The iPhone was started and not unlocked yet: what is kept can't be read, and must not be taken for nothing.
    var isLocked: Bool {
        FileManager.default.fileExists(atPath: sourceFile.path) && (try? Data(contentsOf: sourceFile)) == nil
    }

    func loadSource() -> KeptSource {
        (try? Data(contentsOf: sourceFile)).flatMap { try? JSONDecoder().decode(KeptSource.self, from: $0) }
            ?? KeptSource()
    }

    func loadAlertSettings() -> AlertSettings {
        (try? Data(contentsOf: alertSettings)).map(AlertSettings.decode) ?? AlertSettings()
    }

    func save(_ settings: AlertSettings) throws { try StoreFiles.write(settings.encoded(), to: alertSettings) }
}
