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
        private var hasScanned = false

        init(_ scene: DebugScene) {
            self.scene = scene
            facts = DebugFacts(scene, now: .now)
        }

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
            tell(.treatments(facts.treatments))
            tell(.alerts(facts.alerts))
            tell(.link(facts.link))
            tell(.source(facts.source))
            tell(.look(LookFacts()))
        }

        private func done() -> Answer {
            tellAll()
            return .success(())
        }

        /// As long as a real answer may take, so that spinners are seen.
        private func wait() async { try? await Task.sleep(for: .milliseconds(700)) }

        func log(_ entries: [Treatment]) async -> Answer {
            for entry in entries {
                facts.treatments.removeAll { $0.id == entry.id }
                facts.treatments.append(entry)
            }
            let isLow = facts.alerts.active.contains { $0.kind.isLowSide }
            if isLow, let carbs = entries.first(where: { $0.k == .carbs }) {
                if carbs.del { ringAgain() } else { facts.quietLow(by: carbs, .now) }
            }
            return done()
        }

        private func ringAgain() {
            facts.alerts.quiets = []
            facts.alerts.card = CardAlerts(
                status: facts.alerts.active.contains { $0.kind != .noData } ? .needed(.low) : .none)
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
            facts.alerts.mirroring = facts.link.state == .following && alerts.source == .wearer
            return done()
        }

        func choose(_ person: Whose, _ kind: SourceKind) async -> Answer {
            facts.source = SourceFacts(person: person, kind: kind)
            return done()
        }

        func lookUp(invite: String) async -> Result<InviteFacts, Refusal> {
            await wait()
            return invite.contains("join#")
                ? .success(InviteFacts(link: invite, by: "Ana")) : .failure(.notAnInvite)
        }

        func join(_ invite: InviteFacts, as name: String) async -> Answer {
            await wait()
            facts.follow(as: .requested(code: "4821"), .now)
            facts.link.me = name
            return done()
        }

        func stopFollowing() async -> Answer {
            facts = DebugFacts(.firstStart, now: .now)
            return done()
        }

        /// The first scan finds a sensor the Libre app has, the second one takes it.
        func scanSensor() async -> Result<ScanOutcome, Refusal> {
            await wait()
            guard hasScanned else {
                hasScanned = true
                return .success(.libreAppHasIt)
            }
            facts = DebugFacts(.warmUp, now: .now)
            tellAll()
            return .success(.paired)
        }

        func signInToLibreView(email: String, password: String) async -> Answer {
            await wait()
            return email.contains("@") ? .success(()) : .failure(.refused)
        }
    }

    /// What iOS would say, without its questions: a debug scene never leaves a permission behind.
    final class ScriptedPhone: Phone {
        private var state: PhoneFacts

        init(_ scene: DebugScene) {
            let isFirst = scene == .firstStart || scene == .invited
            state =
                isFirst
                ? PhoneFacts()
                : PhoneFacts(notifications: .allowed, alarms: .allowed, bluetooth: .allowed, setUp: true)
            if scene == .notificationsOff { state.notifications = .denied }
        }

        func facts() async -> PhoneFacts { state }

        /// Notifications are refused, so that the page about it is seen too.
        func askToAlert(bluetooth: Bool) async {
            state.notifications = .denied
            state.alarms = .allowed
            if bluetooth { state.bluetooth = .allowed }
        }

        func finishSetUp() { state.setUp = true }
    }
#endif
