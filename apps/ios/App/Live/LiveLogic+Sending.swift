// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import OSLog
import SukraraAlerts
import SukraraCore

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
    /// Who sends; nil = nobody, as in a build without Kotlin. A test puts its own here before the hub starts.
    var engines: (LiveLogic) -> LiveUploads.Engines? = { SendingPart.androids($0) }

    init(_ hub: LiveLogic, _ door: SendingDoor) {
        (self.hub, self.door) = (hub, door)
        door.hub = self
    }

    func begin() async {
        guard let engines = engines(hub) else { return }
        let to = LiveUploads(engines, histories: HubHistories(hub), hold: hub.hold) { [door] in door.facts = $0 }
        self.to = to
        door.facts = to.facts
    }

    func heard(_ fact: Fact) {
        guard let to else { return }
        switch fact {
        case .accounts(let now): to.knows(site: now[.nightscout]?.login)
        case .source, .glucose, .sensor: to.reads(openGlucose, sensor: hub.worn, newest: hub.readings.newest?.t)
        case .treatments: to.look()
        default: break
        }
    }

    /// Once they are on the disk, where they are read.
    func added(_ readings: [Reading]) {
        hub.line.add { [weak self] in self?.lookAtNewest() }
    }

    private func lookAtNewest() { to?.kept(newest: hub.readings.newest?.t) }
    func cameToFront() { to?.look() }
    func woken() async { to?.look() }

    /// Whose glucose is open; nil while the source or its history is changing, so that no reading goes out as another person's, or as
    /// another source's (#402).
    private var openGlucose: OpenGlucose? {
        guard let history = hub.history else {
            opened = nil
            return nil
        }
        let source = hub.state.source
        if opened?.id != history.id { opened = (history.id, source.kind) }
        guard let whose = source.person, let kind = source.kind, kind == opened?.kind,
            hub.goesOut || (hub.state.isOwn == false && !(whose == .yours && kind != .sukrara))
        else { return nil }
        return OpenGlucose(id: history.id, whose: whose, kind: kind)
    }

    /// The files as the uploads read them.
    @MainActor private final class HubHistories: UploadHistories {
        private weak var hub: LiveLogic?
        init(_ hub: LiveLogic) { self.hub = hub }

        @MainActor func readings(in history: String, from: Date, to: Date) async -> [Reading] {
            guard let hub, let open = hub.history, open.id == history else { return [] }
            // a trend is worked out from the readings before it
            let stored = try? await open.files.readings.load(from: from.addingTimeInterval(-Readings.context), to: to)
            return await Readings.outgoing(stored ?? [], from: from, open.files.log.earlier, hub.look.config.usedTrend)
        }

        @MainActor func entries(in history: String, since: Date) async -> [SentEntry] {
            guard let hub, let open = hub.history, open.id == history else { return [] }
            let kept = open.files.log
            return hub.log.entries.filter { Double($0.u) >= since.timeIntervalSince1970 * 1000 }.map {
                let writers = kept.writers?[$0.id]
                let author = writers?.u == $0.u ? writers?.author : nil
                var entry = $0
                if author != nil { entry.o = .follower }
                return SentEntry(
                    entry: SharedEntry(treatment: entry, creator: writers?.creator, author: author),
                    via: kept.locks[$0.id])
            }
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
                })
        #else
            return nil
        #endif
    }
}
