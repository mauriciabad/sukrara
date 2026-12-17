// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

/// The map and the rows of Settings › Source say what the hubs say: a pump that doesn't show never looks in use (Android
/// `SourceNowTest`).
@Suite struct SourceNowTests {
    private static let now: Int64 = 1_752_563_491
    private static let medtrum = "medtrum:0000000a"

    private static func pump(_ id: String, age: Int64 = 60) -> PumpState {
        var info = EasyViewPumpMap.info
        info.id = id
        var hub = PumpHub()
        hub.attach(info)
        hub.apply(PumpUpdate(status: PumpStatus(t: now - age)), from: id, now: now)
        return hub.state(now, glucose: nil, madeUp: [id])
    }

    private static func source(
        _ kind: SourceKind?, glucose: FlowNow = .works, pump: PumpSystem? = nil, state: PumpState = .none,
        account: AccountPump? = nil
    ) -> SourceNow {
        SourceNow(
            kind: kind, name: "Ana", latest: Date(timeIntervalSince1970: TimeInterval(now - 60)), glucose: glucose,
            pump: pump, pumpState: state, account: account)
    }

    private static func account(_ said: Bool?, shown: String? = "ana") -> AccountPump {
        AccountPump(id: medtrum, follows: "Lucía", shown: shown, shownName: "Ana", said: said)
    }

    /// The stops that reach Sukrara whole.
    private func arrive(_ n: SourceNow) -> Set<FlowPlace> {
        let p = FlowMap.of(n.flow(Self.now))
        return Set(p.ways.filter { $0.to == .sukrara && $0.now == .works && !p.faint($0) }.map(\.from))
    }

    @Test func whatArrivesIsDrawnWhole() {
        #expect(arrive(Self.source(.miniMed, pump: .miniMed, state: Self.pump("minimed"))) == [.careLink])
        #expect(arrive(Self.source(.sukrara, pump: .sukrara, state: Self.pump("sukrara"))) == [.other])
        #expect(arrive(Self.source(.nightscout, pump: .nightscout, state: Self.pump("nightscout:1"))) == [.nightscout])
        #expect(
            arrive(
                Self.source(
                    .libreLinkUp, pump: .medtrum, state: Self.pump(Self.medtrum), account: Self.account(true)))
                == [.libreLinkUp, .easyView])
        #expect(arrive(Self.source(nil, glucose: .waiting)).isEmpty)
    }

    /// Whatever a hub or a caller says, an EasyView pump nobody answered for has no whole way to Sukrara.
    @Test func aPumpThatDoesntShowNeverReachesSukrara() {
        let held: [(SourceNow, PumpHeld)] = [
            (Self.source(.libreLinkUp, pump: .medtrum, account: Self.account(nil)), .notSaid),
            (Self.source(.libreLinkUp, pump: .medtrum), .notSaid),
            (Self.source(.libreLinkUp, pump: .medtrum, account: Self.account(false)), .someoneElses),
            (Self.source(.lanJuggluco, pump: .medtrum, account: Self.account(nil, shown: nil)), .cantTell),
            (Self.source(.lanJuggluco, pump: .medtrum, account: Self.account(true, shown: nil)), .cantTell),
            (Self.source(.libreLinkUp, pump: .miniMed, state: Self.pump("minimed")), .ownGlucose),
        ]
        for (n, why) in held {
            #expect(n.held == why)
            for state in [n.pumpState, Self.pump(Self.medtrum)] {
                var n = n
                n.pumpState = state
                #expect(arrive(n).isDisjoint(with: [.easyView, .careLink, .miniMed, .pump]), "\(why)")
            }
        }
    }

    @Test func whatStoppedBreaksWhereItBroke() {
        let ok = Self.source(.libreLinkUp, pump: .medtrum, state: Self.pump(Self.medtrum), account: Self.account(true))
        // old pump data never looks as if it came
        var old = ok
        old.pumpState = Self.pump(Self.medtrum, age: 7200)
        #expect(arrive(old) == [.libreLinkUp])
        // another source's data in the hub isn't this pump's
        var other = ok
        other.pumpState = Self.pump("sukrara")
        #expect(other.pumpAt == nil && arrive(other) == [.libreLinkUp])
        #expect(arrive(Self.source(.miniMed, glucose: .broken, pump: .miniMed)).isEmpty)
        // the followed phone is heard and its own source gives nothing: that way breaks, not the one here
        var quiet = Self.source(.sukrara, glucose: .broken)
        quiet.otherStopped = true
        let p = FlowMap.of(quiet.flow(Self.now))
        #expect(p.ways.first { $0.from == .sensor }?.now == .broken)
        #expect(p.says.map(\.say) == [.otherNoGlucose] && arrive(quiet).isEmpty)
    }

    /// Only a reading that came makes a source look as if data came.
    @Test func noStateWithoutAReadingWorks() {
        for s in SourceHealth.State.allCases {
            #expect(SourceNow.glucose(health: s, hasReadings: false) != .works, "\(s)")
        }
        for s in [SourceHealth.State.offline, .unreachable, .signedOut, .notShared, .stopped, .noNewReadings] {
            #expect(SourceNow.glucose(health: s, hasReadings: true) == .broken, "\(s)")
        }
    }

    /// Android `PumpSystem.inUse`: the pump that comes with the glucose, else the one chosen, else the one whose data shows.
    @Test func thePumpInUse() {
        #expect(PumpSystem.inUse(chosen: "", glucose: .miniMed, read: nil) == .miniMed)
        #expect(PumpSystem.inUse(chosen: "none", glucose: .libreLinkUp, read: nil) == nil)
        #expect(PumpSystem.inUse(chosen: "", glucose: .libreLinkUp, read: Self.medtrum) == .medtrum)
        #expect(PumpSystem.inUse(chosen: "medtrum", glucose: .libreLinkUp, read: nil) == .medtrum)
        #expect(PumpSystem.inUse(chosen: "", glucose: .nightscout, read: "nightscout:1") == .nightscout)
        #expect(PumpSystem.inUse(chosen: "tandem", glucose: .nightscout, read: "nightscout:1") == .tandem)
        #expect(PumpSystem.inUse(chosen: "", glucose: .sukrara, read: "sukrara") == .sukrara)
        // the followed pump is never one to choose
        #expect(PumpSystem.inUse(chosen: "sukrara", glucose: .libreLinkUp, read: nil) == nil)
        #expect(PumpSystem.miniMed.apart(.libreLinkUp) && !PumpSystem.miniMed.apart(.miniMed))
        #expect(PumpSystem.allCases.filter(\.unread) == [.tandem, .tandemMobi, .other])
    }
}
