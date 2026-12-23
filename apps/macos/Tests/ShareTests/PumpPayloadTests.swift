// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import SukraraShare

/// The pump event and the chunk's pump rows as a follower reads them (PROTOCOL-v2 "Pump", sharing 4), and what the
/// follow hands the app's pump hub (`FollowerPumpFeed`). Synthetic values only.
@Suite(.endsInTime) struct PumpPayloadTests {
    static let t = 1_792_086_400
    static let event = """
        {"v":5,"type":"pump",
         "src":{"id":"minimed","rank":"online","every":300,"delay":90,"bw":60,"caps":["iob","max","bolus","shiny"]},
         "model":"minimed_780g","algo":"pump","t":\(t),
         "auto":{"st":"automatic","name":"SmartGuard","since":1792000000,"t":\(t)},
         "dlv":{"k":"automated","uh":0.85,"t":\(t)},
         "iob":{"u":1.35,"counts":"bolus","t":\(t)},
         "ins":{"u":112,"t":1792086100},"bat":{"pct":80,"chg":false,"t":1792086100},"ctl":{"pct":46,"t":\(t)},
         "bolus":{"ph":"delivering","u":2.1,"of":6,"est":true,"t":1792086380},
         "alarm":{"k":"insulin_low","t":1792080000},
         "max":3,"usual":0.8,"peak":4.2,
         "rows":{"dose":[[1792082100,0.05,0],[1792082400,0.1,1]],
                 "ivl":[{"k":"automated","start":1792080000}],
                 "mode":[{"id":"m1","k":"less","name":"Gym","start":1792080000,"exp":1792090000,"by":"person"},
                         {"id":"m2","k":"party","start":1792080000}],
                 "part":[{"k":"site","look":"set","life":3,"start":1791900000,"by":"pump"},{"k":"cat","start":1}]}}
        """

    @Test func theEventReadsEveryPart() throws {
        let p = try PumpPayload.decode(Self.event)
        let src = try #require(p.source)
        #expect(src.id == "minimed" && src.every == 300 && src.delay == 90 && src.bw == 60)
        #expect(src.caps.sendsIob && src.caps.sendsMax && src.caps.liveBolus && !src.caps.liveRate)
        let st = try #require(p.status)
        #expect(st.t == Int64(Self.t) && st.model == "minimed_780g" && st.algorithm == .pump)
        #expect(st.automation?.state == .automatic && st.automation?.name == "SmartGuard")
        #expect(st.delivery?.rate == 0.85 && st.delivery?.kind == .automated)
        #expect(st.iob == PumpIob(units: 1.35, counts: .bolus, t: Int64(Self.t)))
        #expect(st.insulin?.units == 112 && st.battery?.pct == 80 && st.battery?.charging == false)
        #expect(st.bolus?.phase == .delivering && st.bolus?.programmed == 6 && st.bolus?.estimated == true)
        #expect(st.alarm?.kind == .insulinLow)
        #expect(st.usual == 0.8 && st.peak == 4.2 && p.maxBasal == 3)
        #expect(
            p.rows.doses == [
                AutoDose(t: 1_792_082_100, units: 0.05, bolus: false),
                AutoDose(t: 1_792_082_400, units: 0.1, bolus: true),
            ])
        #expect(p.rows.intervals.count == 1)
        // a kind this app doesn't know: the row goes
        #expect(p.rows.modes.map(\.id) == ["m1"] && p.rows.modes.first?.name == "Gym")
        #expect(p.rows.parts.map(\.kind) == [.site])
    }

    @Test func unknownIdsReadAsUnknownOrGo() throws {
        let json = """
            {"v":5,"type":"pump","src":{"id":"x","rank":"?","every":60,"delay":0,"caps":[]},"algo":"cloud","t":10,
             "auto":{"st":"turbo","t":10},"dlv":{"k":"warp","t":10},"iob":{"u":1,"counts":"magic","t":10},
             "bolus":{"ph":"teleport","t":10},"alarm":{"k":"meteor","t":10}}
            """
        let st = try #require(try PumpPayload.decode(json).status)
        #expect(st.algorithm == .unknown && st.automation?.state == .unknown && st.delivery?.kind == .unknown)
        #expect(st.iob == nil && st.bolus == nil && st.alarm == nil)
    }

    @Test func noSourceIsNoPumpAndOtherVersionsAreRefused() throws {
        #expect(try PumpPayload.decode(#"{"v":5,"type":"pump"}"#) == .none)
        #expect(throws: PayloadError.self) { try PumpPayload.decode(#"{"v":3,"type":"pump"}"#) }
        #expect(throws: PayloadError.self) { try PumpPayload.decode(#"{"v":5,"type":"status"}"#) }
        #expect(throws: PayloadError.self) {
            try PumpPayload.decode(#"{"v":5,"type":"pump","src":{"id":"x","every":1,"delay":0},"t":1.5}"#)
        }
    }

    @Test func theChunkCarriesTheHoursRows() throws {
        let h = 1_792_083_600
        let c = try ChunkPayload.decode(
            """
            {"v":5,"h":\(h),"dev":"","r":[],"p":{"iob":[[\(h + 300),1.2]],"dose":[[\(h + 300),0.05,false]],
             "alarm":[{"k":"occlusion","t":\(h + 600),"clr":\(h + 900)}]}}
            """)
        #expect(c.readings.isEmpty)
        #expect(c.pump?.iob == [IobPoint(t: Int64(h + 300), units: 1.2)])
        #expect(c.pump?.doses.first?.bolus == false && c.pump?.alarms.first?.cleared == Int64(h + 900))
        #expect(try ChunkPayload.decode(#"{"v":5,"h":0,"dev":"","r":[]}"#).pump == nil)
    }

    @Test func theFeedAttachesUpdatesAndForgets() throws {
        let p = try PumpPayload.decode(Self.event)
        var feed = FollowerPumpFeed()
        // rows before any event wait for the source
        #expect(feed.rows(hour: 3600, PumpRows()).isEmpty)
        let first = feed.pump(p)
        let info = try #require(FollowerPumpFeed.info(p))
        #expect(info.id == "sukrara" && info.rank == .sukrara && info.model == "minimed_780g" && info.everyS == 300)
        #expect(info.bolusWindowMin == 60 && info.caps.sendsIob)
        #expect(first.count == 2)
        #expect(first.first == .source(info, FollowerPumpFeed.update(p)))
        #expect(first.last == .update(FollowerPumpFeed.update(hour: 3600, PumpRows())))
        #expect(FollowerPumpFeed.update(hour: 3600, PumpRows()).covers == PumpSpan(from: 3600, to: 7199))
        // the same source: one update; another cadence: attached again
        #expect(feed.pump(p) == [.update(FollowerPumpFeed.update(p))])
        var slower = p
        slower.source?.every = 900
        #expect(feed.pump(slower).first.map { if case .source = $0 { true } else { false } } == true)
        #expect(feed.pump(.none) == [.detach])
        #expect(feed.pump(.none).isEmpty)
        #expect(feed.forget() == [.forget])
    }

    /// An older version of the wearer's shares the pump of an EasyView account, which may be another person's: refused,
    /// and its hours' rows never join the wearer's own pump.
    @Test func aPumpNotKnownToBeTheWearersIsNoPump() throws {
        let p = try PumpPayload.decode(Self.event)
        var medtrum = p
        medtrum.source?.id = "medtrum"
        var feed = FollowerPumpFeed()
        #expect(feed.rows(hour: 3600, PumpRows()).isEmpty)
        #expect(feed.pump(medtrum) == [.detach])
        #expect(feed.info == nil)
        #expect(feed.rows(hour: 3600, PumpRows()).isEmpty)
        #expect(feed.pump(p).count == 1)
        #expect(feed.pump(medtrum) == [.detach])
        // a wearer who said it is theirs shares it by the id that names what it reads
        medtrum.source?.id = "medtrum:0000000a"
        #expect(feed.pump(medtrum).count == 1)
    }
}
