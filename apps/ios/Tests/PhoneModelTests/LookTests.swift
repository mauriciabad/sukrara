// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import PhoneModel

/// How the glucose is shown, which sensor gives it, and by which way it comes.
struct LookTests {
    private let now = Date(timeIntervalSince1970: 1_798_135_200)

    init() { AppLanguage.forced = .en }

    // MARK: whose look it is

    @Test func theirCardKeepsWhatIsThisIPhonesOwn() {
        var own = LookFacts(unit: .mmol, wears: ["a": "gs1"])
        (own.config.metricsSmaller, own.config.arrows) = (true, .stacked)
        var theirs = GraphConfig()
        theirs.arrows = .stepped
        let shown = own.shown(as: theirs)
        #expect(shown.unit == .mmol && shown.wears == ["a": "gs1"])
        #expect(shown.config.arrows == .stepped && shown.config.metricsSmaller)
        #expect(own.shown(as: nil) == own)
    }

    /// What the schema has as each device's own stays this iPhone's beside theirs, and is kept as it is changed.
    @Test func whatStandsBesideTheGraphIsThisIPhonesOwn() {
        var own = LookFacts()
        (own.config.setTime, own.config.reservoir, own.config.sensorTime) = (false, false, false)
        own.config.pump.shape = .cookie
        var theirs = GraphConfig()
        (theirs.battery, theirs.iobGraph, theirs.pump.reservoir) = (false, false, .time)
        var shown = own.shown(as: theirs)
        #expect(!shown.config.setTime && !shown.config.reservoir && !shown.config.sensorTime && shown.config.battery)
        #expect(shown.config.pump.shape == .cookie)
        #expect(!shown.config.iobGraph && shown.config.pump.reservoir == .time)
        (shown.config.setTime, shown.config.iobGraph) = (true, true)
        let kept = own.with(shown, while: theirs)
        #expect(kept.config.setTime && !kept.config.reservoir && kept.config.pump.reservoir == .both)
    }

    /// Followers hear a switch as a switch and a number as a number, and nothing that is each device's own.
    @Test func followersHearThePumpsLook() throws {
        var config = GraphConfig()
        (config.iobGraph, config.pumpLine, config.setTime) = (false, true, false)
        config.pump.scale = PumpScale(auto: false, colourTimes: 3)
        (config.pump.windowMin, config.pump.shape, config.pump.modeNames) = (60, .cookie, [.less: "Gym"])
        let said = try #require(try JSONSerialization.jsonObject(with: Data(config.wire.utf8)) as? [String: Any])
        #expect(said["iob"] as? Bool == false && said["pumpLine"] as? Bool == true)
        #expect(said["pumpScaleAuto"] as? Bool == false && said["colourTimes"] as? Double == 3)
        #expect(said["pumpWindow"] as? Int == 60 && (said["pumpModeNames"] as? String)?.contains("Gym") == true)
        #expect(said["setTime"] == nil && said["reservoir"] == nil && said["shape"] == nil && said["pumpShape"] == nil)
        // and an iPhone that follows takes it from there
        let theirs = GraphConfig.theirs(WearerSettings(json: #"{"graph":\#(config.wire)}"#, wearer: "Ana"))
        #expect(!theirs.iobGraph && theirs.pump.windowMin == 60 && theirs.pump.scale == config.pump.scale)
        #expect(theirs.pump.modeNames == [.less: "Gym"] && theirs.setTime)
    }

    @Test func nothingChosenWhileTheirsShowsChangesOnesOwnCard() {
        var own = LookFacts()
        own.config.arrows = .stacked
        var theirs = GraphConfig()
        theirs.arrows = .stepped
        var new = own.shown(as: theirs)
        (new.config.metricsShown, new.config.metricsSmaller, new.unit) = (0, true, .mmol)
        let kept = own.with(new, while: theirs)
        #expect(kept.config.arrows == .stacked && kept.config.metricsShown == 3)
        #expect(kept.config.metricsSmaller && kept.unit == .mmol)
        #expect(own.with(new, while: nil) == new)
    }

    /// A look kept before somebody could say the sensor is read as it was.
    @Test func anOlderFileOfTheLookIsRead() throws {
        var kept = try #require(
            try JSONSerialization.jsonObject(
                with: JSONEncoder().encode(LookFacts(unit: .mmol, wears: ["a": "b"])))
                as? [String: Any])
        kept["wears"] = nil
        let read = try JSONDecoder().decode(
            LookFacts.self, from: JSONSerialization.data(withJSONObject: kept))
        #expect(read == LookFacts(unit: .mmol))
    }

    // MARK: the sensor

    private func worn(
        _ kind: PhoneModel.SourceKind?, family: String? = nil, history: String? = "h",
        wears: [String: String]? = nil
    ) -> WornKind {
        var link = LinkFacts()
        link.status = WearerStatus(src: "sensor", st: "live", sensor: family, at: 0)
        return .of(SourceFacts(person: .yours, kind: kind), link, history: history, wears: wears)
    }

    @Test func theSensorIsNeverGuessed() {
        #expect(worn(.sensor).name == "FreeStyle Libre 3" && worn(.sensor).look == .libre3)
        #expect(!worn(.sensor).isAsked)
        #expect(worn(nil) == WornKind())
        for kind in [PhoneModel.SourceKind.libreLinkUp, .dexcomShare, .careLink, .nightscout] {
            let unsaid = worn(kind)
            #expect(unsaid.name == nil && unsaid.look == .other && unsaid.flow == nil && unsaid.isAsked)
        }
    }

    /// Only their maker's where the source has no others, and never another person's sensor.
    @Test func itIsAskedOnlyWhereTheSourceDoesntSay() {
        #expect(worn(.libreLinkUp).choices.allSatisfy { $0.brand == "Abbott" })
        #expect(worn(.careLink).choices.allSatisfy { $0.brand == "MiniMed" })
        #expect(worn(.nightscout).choices.count == 30)
        let said = ["h": "gs1", "other": "libre-2"]
        #expect(worn(.nightscout, wears: said).look == .gs1)
        #expect(worn(.nightscout, history: "third", wears: said).name == nil)
        #expect(worn(.nightscout, wears: ["h": "no such one"]).name == nil)
        // a followed phone's word is the only one
        #expect(worn(.sukrara, family: "dexcom-g7", wears: said).look == .dexcomG7)
        #expect(worn(.sukrara, family: "a new one", wears: said) == WornKind())
        #expect(!worn(.sukrara).isAsked)
    }

    @Test func aSearchAlsoFindsTheOnesNoLongerMade() {
        let all = SensorCatalog.choices("nightscout")
        func ids(_ search: String, chosen: String? = nil) -> [String] {
            SensorShelf(all, chosen: SensorCatalog.of(chosen), search: search).brands.flatMap(\.sensors)
                .map(\.id)
        }
        #expect(!ids("").contains("dexcom-g6") && ids("G6").contains("dexcom-g6"))
        #expect(ids("", chosen: "dexcom-g6").contains("dexcom-g6"))
        #expect(ids("sinocare").count == 2 && ids(" ican ").count == 2 && ids("zzz").isEmpty)
    }

    // MARK: how it arrives

    private func picture(
        _ kind: PhoneModel.SourceKind?, _ why: WhyFacts.State = .live, person: Whose? = .yours,
        reads: Bool = true,
        status: WearerStatus? = nil, pump: PumpState = .none, sends: [FlowSend] = []
    ) -> FlowState {
        var link = LinkFacts()
        link.status = status
        return Arrives(
            source: SourceFacts(person: person, kind: kind), link: link, why: WhyFacts(state: why),
            name: "Ana",
            hasReadings: reads, pump: pump, sends: sends
        ).state(at: now)
    }

    @Test func onlyWhatWorksLooksAsIfItWorked() {
        #expect(picture(.sensor).links.isEmpty)
        #expect(picture(.sensor, reads: false).links == [.sensor: .waiting])
        #expect(picture(.sensor, .sensorQuiet).links == [.sensor: .broken])
        #expect(picture(.sensor, .bluetoothOff, reads: false).links == [.sensor: .broken])
        #expect(picture(.sensor, .connecting(FirstLink())).links == [.sensor: .waiting])
        #expect(picture(.libreLinkUp, .account(.silent(never: false))).links == [.account: .broken])
        #expect(picture(.careLink, .offline).links == [.careLink: .broken])
        #expect(picture(nil).source == nil)
    }

    private func pump(_ id: String, minutesAgo: Double) -> PumpState {
        var pump = PumpState()
        pump.source = PumpSourceInfo(
            id: id, model: "minimed_780g", algorithm: .pump, caps: CareLinkPumpMap.info.caps, rank: .online,
            everyS: 300, delayS: 0)
        let t = Int64(now.timeIntervalSince1970 - minutesAgo * 60)
        pump.status = PumpStatus(t: t, model: "minimed_780g", algorithm: .pump)
        return pump
    }

    /// iOS shows no app another's notifications: a 780G reaches this iPhone through CareLink, beside another sensor too.
    @Test func aPumpBreaksWhereItReallyComes() {
        #expect(FlowMap.of(picture(.careLink)).says.map(\.say) == [.throughPump, .bothOnline])
        #expect(picture(.sensor, pump: pump("carelink", minutesAgo: 2)).links.isEmpty)
        #expect(picture(.sensor, pump: pump("carelink", minutesAgo: 600)).links == [.careLink: .broken])
        #expect(picture(.sensor, pump: pump("nightscout:x", minutesAgo: 600)).links == [.account: .broken])
        // the glucose of LibreLinkUp arrives, whatever the site's pump does
        #expect(picture(.libreLinkUp, pump: pump("nightscout:x", minutesAgo: 600)).links.isEmpty)
        #expect(picture(.sensor, pump: pump("medtrum", minutesAgo: 600)).links == [.pumpApp: .broken])
    }

    /// Their phone that isn't heard, and their phone whose source gives nothing, are two places on the way.
    @Test func theirSourceBreaksBeforeTheirPhone() {
        let status = WearerStatus(src: "libreLinkUp", st: "noNewReadings", at: 0)
        let source = picture(.sukrara, .theirSource(status), person: .theirs, status: status)
        #expect(source.links == [.otherSource: .broken] && source.otherSource == .libreLinkUp)
        let phone = picture(.sukrara, .wearerQuiet, person: .theirs, status: status)
        #expect(phone.links == [.other: .broken])
    }

    /// Only what the clinic really gets stands after Sukrara, and only of the person's own glucose.
    @Test func theClinicIsOnTheMapWhileItGetsSomething() {
        var libreView = LibreViewFacts()
        var tidepool = TidepoolFacts()
        func sends(_ kind: PhoneModel.SourceKind = .sensor, _ whose: Whose = .yours) -> [FlowSend] {
            ClinicSends.of(SourceFacts(person: whose, kind: kind), libreView, tidepool)
        }
        #expect(sends().isEmpty)
        (libreView.isOn, libreView.state, libreView.readsSensor) = (true, .sent, true)
        #expect(sends() == [FlowSend(.libreView)] && sends(.sensor, .theirs).isEmpty)
        // beside the Libre app only the treatments go up
        libreView.beside = "Libre 3"
        #expect(sends() == [FlowSend(.libreView, glucose: false)])
        libreView.sends.treatments = false
        #expect(sends().isEmpty)
        libreView = LibreViewFacts()
        (libreView.isOn, libreView.state) = (true, .otherDevice)
        #expect(sends() == [FlowSend(.libreView, glucose: false, now: .broken)])
        libreView.state = .signIn
        (tidepool.isOn, tidepool.state) = (true, .waiting)
        #expect(sends() == [FlowSend(.tidepool, now: .waiting)])
        #expect(sends(.nightscout) == [FlowSend(.tidepool, glucose: false, now: .waiting)])
        tidepool.state = .failing
        #expect(sends(.libreLinkUp) == [FlowSend(.tidepool, now: .broken)])
        let map = FlowMap.of(picture(.sensor, sends: sends()))
        #expect(map.stops.contains { $0.place == .tidepool })
    }

    /// Every map of an iPhone is said in the contract's words, in both languages, and the package's table has them.
    @Test func theMapsWordsAreTheContracts() throws {
        let contract = try json(Contracts.url("sources/flow.json"))
        // where `L10n` looks for them
        var table: [String: Any] = [:]
        for name in ["Texts/Look.xcstrings", "Localizable.xcstrings"] {
            let words = try json(Self.app.appending(path: name))["strings"] as? [String: Any] ?? [:]
            table.merge(words) { $1 }
        }
        func spanish(_ key: String) -> String? {
            let entry = (table[key] as? [String: Any])?["localizations"] as? [String: Any]
            return ((entry?["es"] as? [String: Any])?["stringUnit"] as? [String: Any])?["value"]
                as? String
        }
        func check(_ id: String, _ key: String?, _ kind: String) throws {
            let want = try #require((contract[kind] as? [String: Any])?[id] as? [String: String], "\(id)")
            let texts = want.mapValues { $0.replacing(/%(\d)\$s/) { "%\($0.output.1)$@" } }
            #expect(key == texts["en"], "\(id)")
            #expect(key.flatMap(spanish) == texts["es"], "\(id)")
        }
        let status = WearerStatus(src: "sensor", st: "live", sensor: "libre3", at: 0)
        let states: [WhyFacts.State] = [
            .live, .connecting(FirstLink()), .sensorQuiet, .sensorEnded, .warmUp, .wearerQuiet,
            .theirSource(status),
            .offline, .maintenance, .account(.silent(never: false)),
        ]
        var maps = [FlowMap.of(picture(nil))]
        for kind in PhoneModel.SourceKind.allCases {
            for why in states {
                for person in [Whose.yours, .theirs] {
                    for reads in [true, false] {
                        maps.append(
                            FlowMap.of(picture(kind, why, person: person, reads: reads, status: status)))
                    }
                }
            }
        }
        for id in ["carelink", "nightscout:x", "medtrum"] {
            for minutes in [2.0, 600] {
                for kind in PhoneModel.SourceKind.allCases {
                    maps.append(FlowMap.of(picture(kind, pump: pump(id, minutesAgo: minutes))))
                }
            }
        }
        for now in [FlowNow.works, .waiting, .broken] {
            for glucose in [true, false] {
                maps.append(FlowMap.of(picture(.sensor, sends: [FlowSend(.libreView, glucose: glucose, now: now)])))
            }
        }
        let names = maps.flatMap { $0.stops.map(\.name) + $0.says.flatMap(\.args) }
        for word in Set(names.map(\.word)) where word.brand == nil && word != .given {
            try check(word.rawValue, FlowTexts.english(word), "words")
        }
        for say in Set(maps.flatMap(\.says).map(\.say)) {
            try check(say.rawValue, FlowTexts.english(say), "sentences")
        }
    }

    // MARK: their source

    @Test func theirSourceSaysHowItDoes() {
        var link = LinkFacts()
        #expect(TheirSource.of(link, at: now) == nil)
        let at = Int(now.timeIntervalSince1970)
        link.heard = now.addingTimeInterval(-60)
        link.status = WearerStatus(src: "libreLinkUp", st: "live", at: at - 60)
        #expect(TheirSource.of(link, at: now)?.line == "Working")
        #expect(TheirSource.of(link, at: now)?.kind == .libreLinkUp)
        link.status?.st = "noNewReadings"
        let silent = TheirSource.of(link, at: now)
        #expect(silent?.isTrouble == true && silent?.line == "It answers, but has nothing new.")
        // what it said an hour ago is no word about now
        link.heard = now.addingTimeInterval(-3600)
        #expect(TheirSource.of(link, at: now)?.line.contains("isn't heard") == true)
        link.status?.src = "a new one"
        #expect(TheirSource.of(link, at: now)?.name == nil)
    }

    // MARK: words

    private static let app = URL(filePath: #filePath).deletingLastPathComponent()
        .deletingLastPathComponent()
        .deletingLastPathComponent().appending(path: "App")

    private func json(_ url: URL) throws -> [String: Any] {
        try #require(try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    }

    /// What the pages say is in a table, in Spanish too: a missing one would show in English.
    @Test func everyTextHasSpanish() throws {
        var known: Set<String> = []
        func plain(_ key: String) -> String { key.replacing(/%(?:\d+\$)?(lld|lf|@|d)/, with: "%@") }
        for name in ["Texts/Look.xcstrings", "Localizable.xcstrings"] {
            for (key, entry) in try json(Self.app.appending(path: name))["strings"] as? [String: Any]
                ?? [:]
            {
                let texts = (entry as? [String: Any])?["localizations"] as? [String: Any]
                if texts?["es"] != nil { known.insert(plain(key)) }
            }
        }
        let files = try FileManager.default.contentsOfDirectory(
            at: Self.app.appending(path: "Look"), includingPropertiesForKeys: nil
        ).filter { $0.pathExtension == "swift" }
        #expect(files.count > 4)
        var missing: Set<String> = []
        for file in files {
            for match in try String(contentsOf: file, encoding: .utf8).matches(
                of: /L10n\.(?:t|raw)\(\s*"([^"\\]+)"/)
            {
                if !known.contains(plain(String(match.output.1))) { missing.insert(String(match.output.1)) }
            }
        }
        #expect(missing.isEmpty, "\(missing.sorted())")
    }

    /// The days that the scale of active insulin's shape counts are days on its page, not "168 h".
    @Test func theScalesDaysAreDays() {
        #expect(PumpGraphWords.days(1) == "1 day" && PumpGraphWords.days(7) == "7 days")
        #expect(PumpGraphWords.number("pump.tipDays", GraphConfig()) == "7 days")
    }
}
