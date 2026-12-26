// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import OSLog
import SukraraAlerts
import SukraraCore

#if os(iOS)
    import UIKit
#endif

// Its part of the hub: what it keeps is stored here, what it wants to hear is a function of `HubPart`, and `hub` has the rest (its log,
// alerts, files, clock). For the screens it changes `door`; what they ask is a function of `SendingAsks` (Model/Logic+Sending.swift).

/// Sending to LibreView, Nightscout and Tidepool: in the hub. LibreView's stands in the hub itself (`LiveLibreView`), for it hears the
/// sensor's own words; the other two read the files (`LiveUploads`).
final class SendingPart: HubPart, SendingAsks {
    private unowned let hub: LiveLogic
    private let door: SendingDoor
    private var to: LiveUploads?
    /// The history that is open, with the source it was opened for.
    private var opened: (id: String, kind: SourceKind?)?
    /// What the engines were told last; of nothing else they get anything.
    private var told: OpenGlucose?
    /// The Nightscout site that is known, whether it is the source or not, as `Account.login` has it.
    private var site: String?
    private var own = OwnHistories()
    private lazy var ownFile: JSONFileStore<OwnHistories> = hub.files.store("sending-histories", hub.clock)
    private var saving: Task<Void, Never>?
    /// The earlier ones, once one was asked for.
    private var files: [String: OpenHistory<KeptLog>] = [:]
    /// Who sends; nil = nobody, as in a build without Kotlin. A test puts its own here before the hub starts.
    var engines: (LiveLogic) -> LiveUploads.Engines? = { SendingPart.androids($0) }

    init(_ hub: LiveLogic, _ door: SendingDoor) {
        (self.hub, self.door) = (hub, door)
        door.hub = self
    }

    func begin() async {
        own = await ownFile.load() ?? own
        guard let engines = engines(hub) else { return }
        let to = LiveUploads(engines, histories: HubHistories(self), hold: hub.hold) { [door] in door.facts = $0 }
        self.to = to
        door.facts = to.facts
    }

    func filesAgain() async {
        guard let was = await ownFile.back() else { return }
        (own, files) = (.joined(was, own), [:])
        await ownFile.taken()
        tellWhose()
    }

    func heard(_ fact: Fact) {
        switch fact {
        case .accounts(let now):
            site = now[.nightscout]?.login
            tellWhose()
        case .source, .glucose, .sensor: tellWhose()
        case .treatments: to?.look()
        default: break
        }
    }

    /// Once they are on the disk, where they are read.
    func added(_ readings: [Reading]) {
        hub.line.add { [weak self] in self?.tellWhose() }
    }

    func cameToFront() { to?.look() }
    func woken() async { to?.look() }

    private func tellWhose() {
        let now = openGlucose
        keepOwn(now)
        told = now
        if let now, now.whose == .yours, now.kind != .sukrara { told?.before = own.before }
        to?.reads(told, sensor: hub.worn, newest: hub.readings.newest?.t)
    }

    /// Whose glucose is open; nil while the source or its history is changing, so that no reading goes out as another person's, or as
    /// another source's (#402).
    private var openGlucose: OpenGlucose? {
        let source = hub.state.source
        guard let history = hub.history else {
            opened = nil
            // what a forgotten sensor left stays this person's, and what waits of it still goes
            guard source.kind == .sensor, let past = hub.state.past, own.open?.id == past else { return nil }
            return OpenGlucose(id: past, whose: .yours, kind: .sensor)
        }
        if opened?.id != history.id { opened = (history.id, source.kind) }
        guard let whose = source.person, let kind = source.kind, kind == opened?.kind,
            hub.goesOut || (hub.state.isOwn == false && !(whose == .yours && kind != .sukrara))
        else { return nil }
        return OpenGlucose(
            id: history.id, whose: whose, kind: kind, site: kind == .nightscout ? site(of: history.id) : nil)
    }

    /// The whole address, with the port and the path. A made-up site on this computer isn't found, and gets nothing.
    private func site(of history: String) -> String? {
        if let known = site.map({ NightscoutSite.parse($0).root }), KeptHistory.id(.nightscout, known) == history {
            return known
        }
        return own.open?.id == history ? own.open?.site : nil
    }

    private func keepOwn(_ now: OpenGlucose?) {
        guard let now, now.id == hub.history?.id else { return }
        let before = own
        if hub.goesOut {
            own.reads(now.id, now.kind, site: now.site, now: hub.clock.now)
        } else {
            own.leaves(now: hub.clock.now)
            if now.whose == .theirs { own.disowns(now.id) }
        }
        guard own != before else { return }
        files = [:]
        saving = Task { [own, ownFile, saving] in
            await saving?.value
            try? await ownFile.save(own)
        }
    }

    /// For the tests: what is known of the own histories is on the disk.
    func settled() async { await saving?.value }

    /// The files of a history the engines may read now.
    private func files(of key: String) async -> OpenHistory<KeptLog>? {
        guard let told else { return nil }
        if told.key == key, let open = hub.history, open.id == told.id { return open.files }
        guard told.whose == .yours, own.has(key) else { return nil }
        let opened = await opened(key)
        guard self.told == told else { return nil }
        files[key] = opened
        return opened
    }

    /// The logs of one's own histories before the one that is open, as they were left: nothing is written there any more. What belongs to the
    /// person and not to a source is in them too (their pens, what was typed just before the source changed).
    /// nil = one of them can't be read now, or which they are.
    func earlier() async -> [KeptLog]? {
        guard await !ownFile.isUnread else { return nil }
        let now = own
        var logs: [KeptLog] = []
        for id in Set(now.before.map(\.id)) where id != hub.history?.id {
            let opened = await opened(id)
            // another one is open now: it may be one of these
            guard own == now else { return await earlier() }
            guard await !opened.file.isUnread else { return nil }
            files[id] = opened
            logs.append(opened.log)
        }
        return logs
    }

    private func opened(_ key: String) async -> OpenHistory<KeptLog> {
        if let known = files[key] { return known }
        return await hub.files.open(key, hub.clock)
    }

    /// The files as the uploads read them.
    @MainActor private final class HubHistories: UploadHistories {
        // an upload may ask after the hub has gone; asked before, both stay until the answer
        private weak let part: SendingPart?
        private weak let hub: LiveLogic?
        init(_ part: SendingPart) { (self.part, hub) = (part, part.hub) }

        @MainActor func readings(in history: String, from: Date, to: Date) async -> [Reading] {
            guard let hub, let part, let files = await part.files(of: history) else { return [] }
            defer { withExtendedLifetime(hub) {} }
            let told = part.told
            // a trend is worked out from the readings before it
            let stored = try? await files.readings.load(from: from.addingTimeInterval(-Readings.context), to: to)
            let trend = hub.look.config.usedTrend
            let found = await Readings.outgoing(stored ?? [], from: from, files.log.earlier, trend)
            return part.told?.key == told?.key ? found : []
        }

        @MainActor func entries(in history: String, since: Date) async -> [SentEntry] {
            guard let hub, let part, let kept = await part.files(of: history)?.log else { return [] }
            defer { withExtendedLifetime(hub) {} }
            return part.entries(of: kept, since: since)
        }
    }

    /// What was logged, changed or deleted since then, with who wrote it.
    func entries(of kept: KeptLog, since: Date) -> [SentEntry] {
        LiveLogic.facts(of: kept).entries.filter { Double($0.u) >= since.timeIntervalSince1970 * 1000 }.map {
            let writers = kept.writers?[$0.id]
            let author = writers?.u == $0.u ? writers?.author : nil
            var entry = $0
            if author != nil { entry.o = .follower }
            return SentEntry(
                entry: SharedEntry(treatment: entry, creator: writers?.creator, author: author),
                via: kept.locks[$0.id], isHeld: hub.parts.pens.isOpen($0))
        }
    }

    // MARK: What the pages ask

    var uploads: any Uploads { to ?? none }
    private let none = NoUploads()

    /// Android's uploaders, where `LibreViewPlace` lets them send: a debug build, a simulator and made-up glucose reach only this computer.
    private static func androids(_ hub: LiveLogic) -> LiveUploads.Engines? {
        #if canImport(SukraraKotlin)
            guard let secrets = hub.secrets else { return nil }
            #if DEBUG
                let isDebug = true
            #else
                let isDebug = false
            #endif
            #if targetEnvironment(simulator)
                let isSimulator = true
            #else
                let isSimulator = false
            #endif
            // `NIGHTSCOUT_URL`, `TIDEPOOL_URL`: tools/nightscout-fake and a made-up Tidepool on this computer
            let environment = ProcessInfo.processInfo.environment
            func place(_ name: String) -> LibreViewPlace {
                .of(isMadeUp: hub.isMadeUp, isDebug: isDebug, isSimulator: isSimulator, url: environment[name])
            }
            let (site, tidepool) = (place("NIGHTSCOUT_URL"), place("TIDEPOOL_URL"))
            guard site != .none, tidepool != .none else { return nil }
            let line = Logger(subsystem: SukraraIDs.appBundleID, category: "uploads")
            let log: @Sendable (String) -> Void = { line.notice("\($0, privacy: .public)") }
            let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
            let folder = hub.files.libreView
            #if os(iOS)
                UIDevice.current.isBatteryMonitoringEnabled = true
            #endif
            return LiveUploads.Engines(
                nightscout: {
                    KotlinNightscout(
                        place: site, version: version, folder: folder, secrets: secrets, histories: $0, log: log,
                        telling: $1)
                },
                tidepool: {
                    KotlinTidepool(
                        place: tidepool, version: version, folder: folder, secrets: secrets, histories: $0, log: log,
                        telling: $1)
                },
                battery: { battery })
        #else
            return nil
        #endif
    }
    /// This iPhone's; nil = not known, as on a simulator.
    private static var battery: PhoneBattery? {
        #if os(iOS)
            let (level, state) = (UIDevice.current.batteryLevel, UIDevice.current.batteryState)
            guard level >= 0 else { return nil }
            return PhoneBattery(percent: Int((level * 100).rounded()), isCharging: state == .charging || state == .full)
        #else
            return nil
        #endif
    }
}
