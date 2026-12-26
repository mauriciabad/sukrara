// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// What the uploads read of the iPhone's own files. Of the one history that is asked for, and nothing of one that isn't open any
/// more (#402); what was imported isn't among it.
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
}

/// Whose glucose is open, and from where: the engines hear it before they are asked for anything.
nonisolated struct OpenGlucose: Equatable, Sendable {
    var id: String
    var whose: Whose
    var kind: SourceKind
}

/// Whoever sends to a Nightscout site: Android's uploader (`KotlinNightscout`), or a test's. It lets nobody wait.
protocol NightscoutEngine: NightscoutUpload {
    /// nil = nobody's. `site`: the Nightscout site the glucose comes from, if it does.
    func reads(_ history: OpenGlucose?, site: String?)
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
    /// The Nightscout site that is known, whether it is the source or not.
    private var site: String?

    /// Whose glucose is open from here on; nil = nobody's, or it isn't settled yet.
    func reads(_ history: OpenGlucose?, sensor: WornSensor?, newest: Date?) {
        self.newest = newest
        let sensor = history?.kind == .sensor && history?.whose == .yours ? sensor : nil
        if history != open {
            open = history
            tellWhose()
            toTidepool.reads(history)
        }
        if sensor != self.sensor {
            self.sensor = sensor
            toNightscout.wears(sensor)
        }
        look()
    }

    func knows(site: String?) {
        guard site != self.site else { return }
        self.site = site
        if open?.kind == .nightscout { tellWhose() }
    }

    /// Glucose of a site whose address isn't known yet could go back to that very site: until then it is nobody's.
    private func tellWhose() {
        let isFromSite = open?.kind == .nightscout
        toNightscout.reads(isFromSite && site == nil ? nil : open, site: isFromSite ? site : nil)
    }

    /// Readings were kept.
    func kept(newest: Date?) {
        self.newest = newest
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
