// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// No logic yet: a release build shows no value and says so, and does nothing it is asked for.
final class UnconnectedLogic: Logic {
    let sharing: any Sharing = NoSharing()
    let doors = Doors()
    func start(telling tell: @escaping (Fact) -> Void) {
        tell(.why(WhyFacts(state: .noLogic)))
        tell(.ready)
    }

    private let no = Answer.failure(.noLogic)

    func log(_ entries: [Treatment]) async -> Answer { no }
    func mute(_ side: AlertSide, minutes: Int) async -> Answer { no }
    func unmute(_ side: AlertSide) async -> Answer { no }
    func repeatLess(_ side: AlertSide) async -> Answer { no }
    func repeatAsUsual(_ side: AlertSide) async -> Answer { no }
    func muteAll(_ mute: MuteAll) async -> Answer { no }
    func unmuteAll() async -> Answer { no }
    func set(alerts: AlertSettings) async -> Answer { no }
    func set(look: LookFacts) async -> Answer { no }
    func set(sensorEnd: SensorEndSettings) async -> Answer { no }
    func choose(_ person: Whose, _ kind: SourceKind) async -> Answer { no }
    func lookUp(invite: String) async -> Result<InviteFacts, Refusal> { .failure(.noLogic) }
    func open(invite: String) async -> Answer { no }
    func forgetInvite() async {}
    func join(_ invite: InviteFacts, whose: Whose, as name: String) async -> Answer { no }
    func stopFollowing() async -> Answer { no }
    func scanSensor() async -> Result<ScanOutcome, Refusal> { .failure(.noLogic) }
    func signInToLibreView(email: String, password: String) async -> Answer { no }
    func forgetSensor() async -> Answer { no }
    let accounts: any Accounts = NoAccounts()
}

/// The phone of a build without logic: it asks nothing, because nothing could ring.
final class UnconnectedPhone: Phone {
    let isSetUp = true
    func facts() async -> PhoneFacts {
        PhoneFacts(notifications: .allowed, alarms: .allowed, bluetooth: .allowed, setUp: true)
    }
    func askToAlert(bluetooth: Bool) async {}
    func finishSetUp() {}
}
