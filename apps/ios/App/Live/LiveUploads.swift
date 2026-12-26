// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// What the uploads read of the iPhone's own files, by `OpenGlucose.key` or an earlier one's id. Nothing of a history that isn't open, nor
/// one's own from before it (#402); what was imported isn't among it.
nonisolated protocol UploadHistories: AnyObject, Sendable {
    /// Each with its trend, as the card shows it, oldest first: from `from` on and before `to`.
    func readings(in history: String, from: Date, to: Date) async -> [Reading]
    /// Changed since then, deleted ones too.
    func entries(in history: String, since: Date) async -> [SentEntry]
}

nonisolated struct SentEntry: Equatable, Sendable {
    var entry: SharedEntry
    /// Who else gave it: a site or a pump (`LogFacts.Lock`); nil = logged in Sukrara.
    var via: LogFacts.Lock?
    /// A pen's whose read isn't over: it waits.
    var isHeld = false
}

/// Whose glucose is open, and from where: the engines hear it before they are asked for anything.
nonisolated struct OpenGlucose: Equatable, Sendable {
    var id: String
    var whose: Whose
    var kind: SourceKind
    /// The Nightscout site it comes from, once it is known.
    var site: String?
    /// One's own from before, oldest first: what waits in it still goes.
    var before: [EarlierGlucose] = []

    /// What the engines ask with: the same history said to be somebody else's is another one, so that nothing of it goes as one's own.
    var key: String { whose == .yours ? id : "theirs/" + id }
}

/// What this iPhone read of its own person from one source. Another source has a history of its own; on Android it goes on with the one.
nonisolated struct EarlierGlucose: Codable, Equatable, Sendable {
    var id: String
    var kind: SourceKind
    var site: String?
    /// When something else was read; nil = it is read now, or was last.
    var until: Date?
}

/// The own histories that something may still wait in, kept over the app's end. What a followed person's glucose was isn't among them.
nonisolated struct OwnHistories: Codable, Equatable, Sendable {
    var v = 1
    var open: EarlierGlucose?
    /// Before it, oldest first; one that was gone back to stands there more than once.
    var before: [EarlierGlucose] = []
    /// Those the person said were never theirs: a file that couldn't be read for a while doesn't bring them back.
    var disowned: Set<String>?

    /// Longer than that nothing waits: the uploads look 30 days back.
    static let keeps: TimeInterval = 31 * 86400

    /// It is read from now on, or still.
    mutating func reads(_ id: String, _ kind: SourceKind, site: String?, now: Date) {
        if open?.id != id || open?.kind != kind {
            leaves(now: now)
            open = EarlierGlucose(id: id, kind: kind)
        }
        disowned?.remove(id)
        // it was the last one before a file could be read again
        for i in before.indices where before[i].until == nil { before[i].until = now }
        if let site { open?.site = site }
        before.removeAll { now.timeIntervalSince($0.until ?? now) > Self.keeps }
    }

    /// Somebody else's is read from now on.
    mutating func leaves(now: Date) {
        guard var last = open else { return }
        last.until = now
        before.append(last)
        open = nil
    }

    /// The person says that it never was their own.
    mutating func disowns(_ id: String) {
        before.removeAll { $0.id == id }
        if open?.id == id { open = nil }
        disowned = (disowned ?? []).union([id])
    }

    func has(_ id: String) -> Bool { open?.id == id || before.contains { $0.id == id } }
}

/// Whoever sends to a Nightscout site: Android's uploader (`KotlinNightscout`), or a test's. It lets nobody wait.
protocol NightscoutEngine: NightscoutUpload {
    /// nil = nobody's.
    func reads(_ history: OpenGlucose?)
    /// The sensor this iPhone reads for its own person: the site shows its age.
    func wears(_ sensor: WornSensor?)
    /// What waits goes up. `done`: all that could be done about it now is.
    func look(newest: Date?, battery: PhoneBattery?, done: @escaping @Sendable () -> Void)
}

protocol TidepoolEngine: TidepoolUpload {
    func reads(_ history: OpenGlucose?)
    func look(newest: Date?, done: @escaping @Sendable () -> Void)
}

nonisolated struct PhoneBattery: Equatable, Sendable {
    var percent: Int
    var isCharging: Bool
}

/// One's own data on its way to a Nightscout site and to Tidepool. The hub calls it last, once a reading was judged by the alerts and is
/// on the disk; nothing here is waited for, and nothing runs for a place that is off.
final class LiveUploads: Uploads {
    struct Engines {
        var nightscout:
            (_ histories: any UploadHistories, _ telling: @escaping (NightscoutUploadFacts) -> Void) ->
                any NightscoutEngine
        var tidepool:
            (_ histories: any UploadHistories, _ telling: @escaping (TidepoolFacts) -> Void) -> any TidepoolEngine
        var battery: () -> PhoneBattery? = { nil }
    }

    /// All that the Keychain has of it (Android's `SecretName`). Of an app that was deleted it is nobody's any more.
    static let accounts = ["nightscout", "tidepool", "tidepool-email"]

    private let toNightscout: any NightscoutEngine
    private let toTidepool: any TidepoolEngine
    private let tell: (UploadsFacts) -> Void
    private(set) var facts = UploadsFacts(nightscout: .init(), tidepool: .init())
    private var rounds: (nightscout: Round?, tidepool: Round?)

    init(
        _ engines: Engines, histories: any UploadHistories, hold: @escaping (String) -> @Sendable () -> Void,
        telling tell: @escaping (UploadsFacts) -> Void
    ) {
        self.tell = tell
        let news = News()
        toNightscout = engines.nightscout(histories) { news.nightscout($0) }
        toTidepool = engines.tidepool(histories) { news.tidepool($0) }
        news.nightscout = { [weak self] now in self?.take { $0.nightscout = now } }
        news.tidepool = { [weak self] now in self?.take { $0.tidepool = now } }
        rounds.nightscout = Round(hold: { hold("nightscout") }) { [weak self] done in
            guard let self else { return done() }
            toNightscout.look(newest: newest, battery: engines.battery(), done: done)
        }
        rounds.tidepool = Round(hold: { hold("tidepool") }) { [weak self] done in
            guard let self else { return done() }
            toTidepool.look(newest: newest, done: done)
        }
    }

    private final class News {
        var nightscout: (NightscoutUploadFacts) -> Void = { _ in }
        var tidepool: (TidepoolFacts) -> Void = { _ in }
    }

    private func take(_ change: (inout UploadsFacts) -> Void) {
        let before = facts
        change(&facts)
        guard facts != before else { return }
        tell(facts)
        // it was on when the app was ended, or is from now on
        if facts.nightscout?.isOn == true, before.nightscout?.isOn != true { rounds.nightscout?.ask() }
        if facts.tidepool?.isOn == true, before.tidepool?.isOn != true { rounds.tidepool?.ask() }
    }

    // MARK: What the hub hands over

    /// The newest reading that is on the disk.
    private var newest: Date?
    private var open: OpenGlucose?
    private var sensor: WornSensor?

    /// Whose glucose is open from here on; nil = nobody's, or it isn't settled yet. Also when readings were kept.
    func reads(_ history: OpenGlucose?, sensor: WornSensor?, newest: Date?) {
        self.newest = newest
        let sensor = history?.kind == .sensor && history?.whose == .yours ? sensor : nil
        if history != open {
            open = history
            // of a site whose address isn't known yet it could go back to that very site: until then it is nobody's
            toNightscout.reads(history?.kind == .nightscout && history?.site == nil ? nil : history)
            toTidepool.reads(history)
        }
        if sensor != self.sensor {
            self.sensor = sensor
            toNightscout.wears(sensor)
        }
        look()
    }

    /// What waits goes up: an entry changed, Sukrara was opened, or iOS gave it a moment.
    func look() {
        if facts.nightscout?.isOn == true { rounds.nightscout?.ask() }
        if facts.tidepool?.isOn == true { rounds.tidepool?.ask() }
    }

    /// One look at a time, and one more for all that came meanwhile. Each has some of iOS's time.
    private final class Round {
        private var isRunning = false
        private var isDue = false
        private let hold: () -> @Sendable () -> Void
        private let go: (@escaping @Sendable () -> Void) -> Void

        init(hold: @escaping () -> @Sendable () -> Void, _ go: @escaping (@escaping @Sendable () -> Void) -> Void) {
            (self.hold, self.go) = (hold, go)
        }

        func ask() {
            guard !isRunning else { return isDue = true }
            isRunning = true
            isDue = false
            let release = hold()
            go { [weak self] in
                release()
                Task { @MainActor in self?.ended() }
            }
        }

        private func ended() {
            isRunning = false
            if isDue { ask() }
        }
    }

    // MARK: What the pages ask

    var nightscout: any NightscoutUpload { toNightscout }
    var tidepool: any TidepoolUpload { toTidepool }
}
