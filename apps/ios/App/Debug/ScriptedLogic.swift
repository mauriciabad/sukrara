// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import SukraraAlerts
    import SukraraCore
    import SukraraGraph

    /// A logic that is a script: it starts from a scene and answers what it is asked with the state a person would then
    /// see. No rule of the alerts is in it; what the real one works out is written down here case by case.
    final class ScriptedLogic: Logic {
        private let scene: DebugScene
        private var facts: DebugFacts
        private var tell: (Fact) -> Void = { _ in }
        private let who: SharingScene
        private let upload: LibreViewScene
        let doors = Doors()

        init(_ scene: DebugScene, sharing: SharingScene = .nobody, upload: LibreViewScene = .off) {
            self.scene = scene
            who = sharing
            self.upload = upload
            facts = DebugFacts(scene, now: .now)
            facts.link.nearby = .atLaunch
            if facts.link.nearby.state == .connected { facts.link.path = .nearby }
            doors.show(scene)
            doors.pump.care?.log = { [weak self] in await self?.log($0) ?? .failure(.notStored) }
        }

        private lazy var scripted: ScriptedSharing? = {
            guard who != .later else { return nil }
            let isYours = facts.source.person == .yours && facts.source.kind != .sukrara
            return ScriptedSharing(who.facts(isYours: isYours, now: .now)) { [weak self] in self?.tell($0) }
        }()
        var sharing: any Sharing { scripted ?? NoSharing() }
        private lazy var scriptedPumps = ScriptedPumps { [weak self] in self?.tell($0) }
        var pumps: any Pumps { scriptedPumps }

        /// The scene's pump, and its infusion set by the log.
        private func lookAtPump() {
            var now = PumpCare.Now()
            now.history = facts.glucose.history ?? "example"
            (now.isTheirs, now.isLinked) = (facts.source.person == .theirs, facts.source.isLinked)
            (now.glucose, now.otherSensor) = (facts.source.kind, facts.source.otherSensor)
            now.changes = facts.treatments.filter { $0.k == .site }
            if [.pump, .pumpLate].contains(scene) {
                let use = ScriptedPump.use(late: scene == .pumpLate, now: .now)
                now.pump = ScriptedPump.state(late: scene == .pumpLate, now: .now)
                now.use = PumpCare.PumpUse(use)
                tell(.pump(now.pump))
                tell(.pumpUse(use))
            } else {
                now.use = PumpCare.PumpUse(scriptedPumps.facts)
            }
            doors.pump.care?.look(now)
            _ = doors.pump.care?.telling()
        }
        private lazy var uploads: ScriptedLibreView? = {
            guard upload != .later else { return nil }
            let reads = facts.source.readsSensor && facts.source.pairing == .paired
            return ScriptedLibreView(upload.facts(reads: reads, now: .now)) { [weak self] in self?.tell($0) }
        }()
        private lazy var none = NoLibreView()
        var libreView: any LibreViewUpload { uploads ?? none }

        func start(telling tell: @escaping (Fact) -> Void) {
            self.tell = tell
            tellAll()
            if scene != .starting { tell(.ready) }
        }

        private func tellAll() {
            tell(.glucose(facts.glucose))
            tell(.why(facts.why))
            tell(.readings(facts.readings))
            tell(.sensor(facts.sensor))
            tell(.treatments(LogFacts(entries: facts.treatments, locks: facts.locks)))
            tell(.alerts(facts.alerts))
            tell(.link(facts.link))
            tell(.source(facts.source))
            tell(.accounts(facts.accounts))
            if let (source, accounts) = scriptedPumps.source {
                tell(.source(source))
                tell(.accounts(accounts))
            }
            tell(.pumpUse(scriptedPumps.facts))
            tell(.look(facts.look))
            tell(.sensorEnd(facts.sensorEnd))
            if let scripted { tell(.sharing(scripted.facts)) }
            lookAtPump()
            if let uploads { tell(.libreView(uploads.facts)) }
        }

        /// The days before those the scene tells, made up as they are asked for: `-days 90`.
        private var past: [GraphReading] = []

        func oldestReading(of history: String) async -> Date? {
            let days = UserDefaults.standard.integer(forKey: "days")
            guard days > 0, let first = facts.readings.first?.t else { return nil }
            // off the main thread, as a real history is read: 90 days held home up for 2½ s after its first frame
            past = await Task.detached { RealisticSynthetic.readings(until: first - 60, days: days - 7) }.value
            return past.first.map { Date(timeIntervalSince1970: $0.t) }
        }

        func readings(of history: String, from: Date, to: Date) async -> [GraphReading] {
            Array(
                past[
                    past.firstIndex(from: from.timeIntervalSince1970)..<past.firstIndex(from: to.timeIntervalSince1970)]
            )
        }

        private func done() -> Answer {
            tellAll()
            return .success(())
        }

        /// As long as a real answer may take, so that spinners are seen.
        private func wait(_ seconds: Double = 0.7) async { try? await Task.sleep(for: .seconds(seconds)) }

        func log(_ entries: [Treatment]) async -> Answer {
            for entry in entries {
                facts.treatments.removeAll { $0.id == entry.id }
                facts.treatments.append(entry)
            }
            // carbs quiet a low, insulin a high
            for (kind, rule, side) in [
                (Treatment.Kind.carbs, facts.alerts.rules.muteAfterCarbs, AlertSide.low),
                (.rapid, facts.alerts.rules.muteAfterInsulin, .high),
            ] {
                guard rule.on, facts.alerts.active.contains(where: { $0.kind.side == side }),
                    let entry = entries.first(where: { $0.k == kind })
                else { continue }
                if entry.del { ringAgain() } else { facts.quiet(side, by: entry, minutes: rule.min) }
            }
            return done()
        }

        private func ringAgain() {
            facts.alerts.quiets = []
            let side = facts.alerts.active.first { $0.kind.side == .low || $0.kind.side == .high }?.kind.side
            facts.alerts.card = CardAlerts(status: side.map { .needed($0 == .low ? .low : .high) } ?? .none)
        }

        func mute(_ side: AlertSide, minutes: Int) async -> Answer {
            let until = Date.now.addingTimeInterval(TimeInterval(minutes * 60))
            facts.alerts.quiets = AlertKind.allCases.filter { $0.side == side }
                .map { .init(kind: $0, reason: .muted(until: until)) }
            if side == .low || side == .high {
                facts.alerts.card.status = .paused(side == .low ? .low : .high, until: until.timeIntervalSince1970)
            }
            return done()
        }

        func unmute(_ side: AlertSide) async -> Answer {
            ringAgain()
            return done()
        }

        func repeatLess(_ side: AlertSide) async -> Answer {
            facts.alerts.relaxed[side] = facts.alerts.rules.notificationActions.relaxMin
            return done()
        }

        func repeatAsUsual(_ side: AlertSide) async -> Answer {
            facts.alerts.relaxed[side] = nil
            return done()
        }

        func muteAll(_ mute: MuteAll) async -> Answer {
            facts.alerts.muteAll = mute
            let until = if case .until(let end) = mute { end.timeIntervalSince1970 } else { AlertStatus.never }
            facts.alerts.card.status = .muted(until: until)
            return done()
        }

        func unmuteAll() async -> Answer {
            facts.alerts.muteAll = nil
            ringAgain()
            return done()
        }

        func set(alerts: AlertSettings) async -> Answer {
            facts.alerts.rules = alerts
            let night = alerts.night
            facts.alerts.nightUntil =
                night.isActive(at: .now, in: .current) ? night.nextSwitch(after: .now, in: .current) : nil
            facts.alerts.settingsFromThem = facts.source.isLinked && alerts.source == .wearer
            facts.alerts.mirroring = facts.link.state == .following && facts.alerts.settingsFromThem
            return done()
        }

        func set(look: LookFacts) async -> Answer {
            facts.look = look
            return done()
        }

        func set(sensorEnd: SensorEndSettings) async -> Answer {
            facts.sensorEnd = sensorEnd
            return done()
        }

        func choose(_ person: Whose, _ kind: SourceKind) async -> Answer {
            facts.source = SourceFacts(person: person, kind: kind)
            return done()
        }

        lazy var accounts: any Accounts = ScriptedAccounts(tell: { [weak self] in self?.tell($0) })

        func lookUp(invite: String) async -> Result<InviteFacts, Refusal> {
            await wait()
            return invite.contains("join#")
                ? .success(InviteFacts(link: invite, by: "Ana", of: "ana")) : .failure(.notAnInvite)
        }

        func open(invite: String) async -> Answer {
            switch await lookUp(invite: invite) {
            case .success(let found):
                facts.link.opened = found
                return done()
            case .failure(let why): return .failure(why)
            }
        }

        func forgetInvite() async {
            facts.link.opened = nil
            tell(.link(facts.link))
        }

        func join(_ invite: InviteFacts, whose: Whose, as name: String) async -> Answer {
            await wait()
            facts.follow(as: .requested(code: "4821"), whose: whose, .now)
            facts.link.me = name.isEmpty ? nil : name
            return done()
        }

        func stopFollowing() async -> Answer {
            let look = facts.look
            facts = DebugFacts(.firstStart, now: .now)
            facts.look = look
            return done()
        }

        /// The first scan finds a sensor the Libre app has, the second one takes it. In *First start, a new sensor* and
        /// from home there is no Libre app.
        func scanSensor() async -> Result<ScanOutcome, Refusal> {
            await wait(2)
            if scene == .firstStart || scene == .invited, facts.source.pairing == .none {
                facts.source.pairing = .libreAppHasIt
                tell(.source(facts.source))
                return .success(.libreAppHasIt)
            }
            let (rules, look) = (facts.alerts.rules, facts.look)
            facts = DebugFacts(.warmUp, now: .now)
            (facts.alerts.rules, facts.look) = (rules, look)
            tellAll()
            return .success(.paired)
        }

        /// `-otherSensor waitsForApp`: how the sensor of another brand stands; without it, it reads.
        func pair(_ family: OtherSensorFamily) async -> Answer {
            let states: [String: OtherSensor.State] = [
                "searching": .searching, "notFound": .notFound, "found": .found, "enterPin": .enterPin,
                "waitsForApp": .waitsForApp, "noSession": .noSession,
                "isItYours": .isItYours(.now.addingTimeInterval(-9 * 86_400)), "calibration": .calibration,
                "error": .sensorError, "wrongPin": .wrongPin,
            ]
            facts.source = SourceFacts(person: .yours, kind: .sensor, pairing: .paired, otherSensor: family)
            // settings-ok: said at the start, never kept
            if let state = UserDefaults.standard.string(forKey: "otherSensor").flatMap({ states[$0] }) {
                facts.why = WhyFacts(
                    state: .otherSensor(OtherSensor(state: state, family: family)),
                    since: facts.readings.last.map { Date(timeIntervalSince1970: $0.t) },
                    isFirst: state.isOnItsWay)
            }
            tellAll()
            return .success(())
        }

        /// Any address with an @: nothing is sent, so a real password has no place here.
        func signInToLibreView(email: String, password: String) async -> Answer {
            await wait()
            guard email.contains("@") else { return .failure(.refused) }
            facts.source.pairing = .signedIn
            tell(.source(facts.source))
            return .success(())
        }

        func forgetSensor() async -> Answer {
            facts.source.pairing = .none
            tell(.source(facts.source))
            return .success(())
        }
    }

    /// What iOS would say, without its questions: a debug scene never leaves a permission behind.
    final class ScriptedPhone: Phone {
        private var state: PhoneFacts
        private var asked = Date.distantFuture

        init(_ scene: DebugScene) {
            let isFirst = scene.isFirstStart
            state =
                isFirst
                ? PhoneFacts()
                : PhoneFacts(notifications: .allowed, alarms: .allowed, bluetooth: .allowed, setUp: true)
            if scene == .notificationsOff { state.notifications = .denied }
            if scene == .bluetoothRefused { state.bluetooth = .denied }
        }

        /// Refused, notifications are on when the app comes back: as if the person had turned them on in Settings.
        var isSetUp: Bool { state.setUp }
        func facts() async -> PhoneFacts {
            if asked.addingTimeInterval(2) < .now { state.notifications = .allowed }
            return state
        }

        /// Notifications are refused, so that the page about it is seen too.
        func askToAlert(bluetooth: Bool) async {
            asked = .now
            state.notifications = .denied
            state.alarms = .allowed
            if bluetooth { state.bluetooth = .allowed }
        }

        func finishSetUp() { state.setUp = true }
    }
#endif
