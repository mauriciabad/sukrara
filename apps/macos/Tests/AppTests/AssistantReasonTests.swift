// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import Testing

@testable import SukraraApp

/// Why there is no value goes to the company behind an assistant (docs/69): whatever the reason, never with the address
/// this Mac reads from.
@Suite struct AssistantReasonTests {
    /// The reason after `reason`, so that a new one doesn't compile until it has its place in the row. Its texts, where it has
    /// any that come from outside, are `address` (`service` is a name of ours).
    private static func next(_ reason: NoDataReason, _ address: String) -> NoDataReason? {
        switch reason {
        case .offlineBuild: .noSource
        case .noSource: .notFollowing
        case .notFollowing: .waitingApproval
        case .waitingApproval: .declined
        case .declined: .inviteUsed
        case .inviteUsed: .inviteExpired
        case .inviteExpired: .revoked
        case .revoked: .broken(.keyUnreadable)
        case .broken(.keyUnreadable): .broken(.stateDamaged)
        case .broken(.stateDamaged): .broken(.keyNotRemoved)
        case .broken(.keyNotRemoved): .wearer(.silent(since: nil))
        case .wearer(.silent):
            .wearer(.source(WearerStatus(src: address, st: address, sensor: address, at: 0), heardAt: 0))
        case .wearer(.source): .updateToFollow(thisApp: true)
        case .updateToFollow(true): .updateToFollow(thisApp: false)
        case .updateToFollow(false): .juggluco(.looking)
        case .juggluco(.looking): .juggluco(.notFound)
        case .juggluco(.notFound): .juggluco(.firstReading)
        case .juggluco(.firstReading): .juggluco(.refusedSecret)
        case .juggluco(.refusedSecret): .juggluco(.localNetworkDenied)
        case .juggluco(.localNetworkDenied): .juggluco(.another)
        case .juggluco(.another): .juggluco(.unreachable(host: address))
        case .juggluco(.unreachable): .juggluco(.notHomeNetwork(typed: address))
        case .juggluco(.notHomeNetwork): .nightscout(.noSite)
        case .nightscout(.noSite): .nightscout(.connecting)
        case .nightscout(.connecting): .nightscout(.noGlucose)
        case .nightscout(.noGlucose): .nightscout(.silent(since: 0))
        case .nightscout(.silent): .nightscout(.offline)
        case .nightscout(.offline): .nightscout(.unreachable(host: address))
        case .nightscout(.unreachable): .nightscout(.signedOut)
        case .nightscout(.signedOut): .nightscout(.rateLimited)
        case .nightscout(.rateLimited): .libreLinkUp(.notSignedIn)
        case .libreLinkUp(.notSignedIn): .libreLinkUp(.connecting)
        case .libreLinkUp(.connecting): .libreLinkUp(.noGlucose)
        case .libreLinkUp(.noGlucose): .libreLinkUp(.silent(since: 0))
        case .libreLinkUp(.silent): .libreLinkUp(.offline)
        case .libreLinkUp(.offline): .libreLinkUp(.unreachable)
        case .libreLinkUp(.unreachable): .libreLinkUp(.signedOut)
        case .libreLinkUp(.signedOut): .libreLinkUp(.rateLimited)
        case .libreLinkUp(.rateLimited): .libreLinkUp(.terms)
        case .libreLinkUp(.terms): .libreLinkUp(.notShared)
        case .libreLinkUp(.notShared): .libreLinkUp(.pickedGone)
        case .libreLinkUp(.pickedGone): .libreLinkUp(.stopped)
        case .libreLinkUp(.stopped): .libreLinkUp(.maintenance(until: 0))
        case .libreLinkUp(.maintenance): .careLink(.notSignedIn)
        case .careLink(.notSignedIn): .careLink(.connecting)
        case .careLink(.connecting): .careLink(.noGlucose)
        case .careLink(.noGlucose): .careLink(.silent(since: 0))
        case .careLink(.silent): .careLink(.offline)
        case .careLink(.offline): .careLink(.unreachable)
        case .careLink(.unreachable): .careLink(.signedOut)
        case .careLink(.signedOut): .careLink(.rateLimited)
        case .careLink(.rateLimited): .careLink(.notShared)
        case .careLink(.notShared): .careLink(.pickedGone)
        case .careLink(.pickedGone): .careLink(.choose)
        case .careLink(.choose): .careLink(.stopped)
        case .careLink(.stopped): .dexcomShare(.notSignedIn)
        case .dexcomShare(.notSignedIn): .dexcomShare(.connecting)
        case .dexcomShare(.connecting): .dexcomShare(.noGlucose)
        case .dexcomShare(.noGlucose): .dexcomShare(.silent(since: 0))
        case .dexcomShare(.silent): .dexcomShare(.offline)
        case .dexcomShare(.offline): .dexcomShare(.unreachable)
        case .dexcomShare(.unreachable): .dexcomShare(.signedOut)
        case .dexcomShare(.signedOut): .dexcomShare(.rateLimited)
        case .dexcomShare(.rateLimited): .dexcomShare(.stopped)
        case .dexcomShare(.stopped): .accountUnreadable(service: "LibreLinkUp")
        case .accountUnreadable: .accountRefused(service: "LibreLinkUp")
        case .accountRefused: .accountLost(service: "LibreLinkUp")
        case .accountLost: .clockBehind(minutes: 30)
        case .clockBehind: nil
        }
    }

    @Test(arguments: ["ns.example.org", "192.168.1.77", "raspberrypi"])
    func noReasonHasAnAddress(_ address: String) {
        var reasons: [NoDataReason] = [.offlineBuild]
        while let after = Self.next(reasons[reasons.count - 1], address) { reasons.append(after) }
        #expect(reasons.count > 60)
        for reason in reasons {
            let told = NoDataText.told(reason, now: 60, wearer: "Anna")
            #expect(!told.isEmpty && !told.contains(address), "\(reason): \(told)")
            // and the answer has it as it is: what the answers themselves hold back is none of these
            let facts = AssistantFacts(
                whose: nil, card: CardData(readings: [], now: 60), readings: [], treatments: [], log: .own,
                config: GraphConfig(),
                unit: .mgdl, night: (1320, 420), reason: told, words: .en)
            let answer = AssistantAnswer.of(.now, facts)
            #expect(answer.error && answer.text.localizedCaseInsensitiveContains(told), "\(reason): \(answer.text)")
        }
    }
}
