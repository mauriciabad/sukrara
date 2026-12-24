// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// The device the map is on: it names itself (*This Mac*), and a Mac uploads nothing.
public enum FlowDevice: String, CaseIterable, Sendable { case phone, mac }

/// Whose glucose shows: it words the sentences. `unsaid` = the Mac, which doesn't ask.
public enum FlowWhose: String, CaseIterable, Sendable { case yours, theirs, unsaid }

/// Where the glucose comes from (sources.json ids, both apps').
public enum FlowSource: String, CaseIterable, Sendable {
    case sensor, phoneApp, dexcomApp, lanJuggluco, nightscout, libreLinkUp, dexcomShare, miniMed, sukrara

    public init(_ kind: SourceKind) { self = FlowSource(rawValue: kind.rawValue)! }
}

/// The sensor, as far as the ways need it: who else hears it, and which clinic's site takes its glucose.
public enum FlowSensor: String, CaseIterable, Sendable {
    case libre3, libre2, dexcomG7, dexcomG6, another
}

/// The pump chosen (sources.json `pumpSystems`' ids); none = nil.
public enum FlowPump: String, CaseIterable, Sendable {
    case miniMed, nightscout, sukrara, omnipod5, aaps, medtrum, tandem, other
}

/// A piece of the way the app knows about by itself: what it says of each goes in `FlowState.links`.
public enum FlowLink: String, CaseIterable, Sendable {
    /// The sensor to Sukrara.
    case sensor
    /// Juggluco to Sukrara.
    case juggluco
    /// The Dexcom app's notification to Sukrara.
    case dexcomApp
    /// The pump to its app: MiniMed Mobile lost it.
    case pump
    /// The pump's app to Sukrara.
    case pumpApp
    /// CareLink to Sukrara.
    case careLink
    /// LibreLinkUp, Dexcom Share or the Nightscout site to Sukrara.
    case account
    /// Into that account, when it is known to have only old data.
    case upload
    /// The other Sukrara to this one.
    case other
    /// Their glucose to the other Sukrara (sources/status.json).
    case otherSource
}

/// One place of the person's clinic that Sukrara sends to (Android's alone).
public struct FlowSend: Equatable, Sendable {
    public let place: FlowPlace
    public let glucose: Bool
    public let now: FlowNow

    public init(_ place: FlowPlace, glucose: Bool = true, now: FlowNow = .works) {
        self.place = place
        self.glucose = glucose
        self.now = now
    }
}

/// What the map is drawn from: what the app knows now, never what was chosen and hasn't connected. `pumpHeld`: the pump
/// hub withholds the pump. `links`: every link that doesn't simply work.
public struct FlowState: Sendable {
    public var device: FlowDevice
    public var whose: FlowWhose
    /// Their name, when it is known.
    public var name: String?
    public var source: FlowSource?
    public var sensor: FlowSensor?
    public var pump: FlowPump?
    public var pumpHeld = false
    /// Somebody said this pump is the person's whose glucose shows (`PumpPerson.said`): what an EasyView account's needs.
    public var pumpSaid = false
    public var links: [FlowLink: FlowNow] = [:]
    /// MiniMed Mobile's notification is read (never on a Mac).
    public var notification = true
    /// CareLink is signed in.
    public var careLink = true
    /// What uploads to the Nightscout site, when the site says it: *Loop*, *Trio*.
    public var looper: String?
    /// Where the other Sukrara gets the glucose (its source status); nil = it hasn't said.
    public var otherSource: FlowSource?
    /// Where Sukrara sends for the clinic, and whether the map may suggest it: Android's, always empty on a Mac.
    public var sends: [FlowSend] = []
    public var suggest = false

    /// A Mac's, unless said otherwise (the contract's cases run Android's too).
    public init(device: FlowDevice = .mac, whose: FlowWhose = .unsaid, source: FlowSource? = nil, pump: FlowPump? = nil)
    {
        self.device = device
        self.whose = whose
        self.source = source
        self.pump = pump
    }
}

/// The lists' sections, each with its own map (Settings › Source › *Choose Source…*, *Choose Pump…*).
public enum FlowList: String, CaseIterable, Sendable {
    case sensor, app, online, other, pumpTogether, pumpApart, pumpNothing
}

/// THE map of how the glucose and the pump reach Sukrara (#315, contracts/sources/flow.json; Android's the same): the
/// stops, the ways with their signs, and what VoiceOver reads. One pure function of what the app knows, so a page can't
/// draw something it doesn't. Where anything stands is `FlowLayout`'s.
///
/// The rules: a way Sukrara uses is always drawn; one it doesn't use only when the person must know it. A pump that isn't
/// on the card never reaches Sukrara here either, whatever the caller says (`held`).
public enum FlowMap {
    /// The map of `s`.
    public static func of(_ s: FlowState) -> FlowPicture {
        var d = Drawing(s: s)
        return d.draw()
    }

    /// The map of a section of the lists: how it works in general, with the person's own source where it shows.
    public static func list(_ section: FlowList, _ s: FlowState = FlowState()) -> FlowPicture {
        var d = Drawing(s: s)
        return d.list(section)
    }

    /// The pump isn't known to be the person's whose glucose shows (docs/44 "Whose pump", `PumpPerson`).
    public static func held(_ s: FlowState) -> Bool {
        s.pumpHeld
            || (!s.pumpSaid
                && (s.pump == .medtrum || (s.whose != .yours && (s.pump == .omnipod5 || s.pump == .aaps))))
    }

    /// What to suggest for the clinic, best first (Android `FlowMap.suggested`; never on a Mac).
    public static func suggested(_ s: FlowState) -> [FlowPlace] {
        guard s.suggest, s.sends.isEmpty, s.device != .mac, s.whose == .yours else { return [] }
        switch s.source {
        case .sensor: return s.sensor == .libre3 ? [.libreView, .tidepool] : [.tidepool]
        case .phoneApp: return s.sensor == .libre2 ? [.libreView, .tidepool] : [.tidepool]
        default: return []
        }
    }
}

/// One map being drawn.
private struct Drawing {
    let s: FlowState
    var stops: [FlowPlace: FlowStop] = [:]
    var ways: [FlowWay] = []
    var says: [FlowSaid] = []

    init(s: FlowState) { self.s = s }

    private var mac: Bool { s.device == .mac }

    // MARK: words

    private func person(_ yours: FlowWord, _ named: FlowWord, _ the: FlowWord) -> FlowName {
        if s.whose == .yours { return FlowName(yours) }
        if s.whose == .theirs, let name = s.name { return FlowName(named, name) }
        return FlowName(the)
    }

    private var sensor: FlowName { person(.yourSensor, .namedSensor, .theSensor) }

    /// This phone's own pump app while the glucose is someone else's: the pump is yours.
    private var mine: Bool { !s.pumpSaid && s.whose == .theirs && (s.pump == .omnipod5 || s.pump == .aaps) }
    /// An EasyView account's beside someone else's glucose, and nobody said whose: neither yours nor theirs.
    private var nobodys: Bool { !s.pumpSaid && s.whose == .theirs && s.pump == .medtrum }
    private var pump: FlowName {
        if mine { return FlowName(.yourPump) }
        return nobodys ? FlowName(.thePump) : person(.yourPump, .namedPump, .thePump)
    }

    private mutating func say(_ what: FlowSay, _ args: FlowName...) { says.append(FlowSaid(say: what, args: args)) }

    // MARK: stops and ways

    private mutating func stop(
        _ place: FlowPlace, _ name: FlowName? = nil, grey: Bool = false, note: FlowWord? = nil, offer: [FlowPlace] = []
    ) {
        guard stops[place] == nil else { return }
        stops[place] = FlowStop(place: place, name: name ?? .usual(place), grey: grey, note: note, offer: offer)
    }

    /// A way between two places, each put on the map as itself when nothing else named it before.
    private mutating func way(_ from: FlowPlace, _ to: FlowPlace, _ via: FlowVia, _ now: FlowNow = .works) {
        stop(from)
        stop(to)
        ways.append(FlowWay(from: from, to: to, via: via, now: now))
    }

    private func now(_ link: FlowLink) -> FlowNow { s.links[link] ?? .works }

    private func works(_ link: FlowLink) -> Bool { now(link) == .works }

    private mutating func sukrara() {
        stop(.sukrara, FlowName(stops[.other] == nil ? .sukrara : mac ? .thisMac : .thisPhone))
    }

    private var looper: FlowName? { s.looper.map { FlowName(.given, $0) } }

    private func done() -> FlowPicture {
        FlowPicture(stops: stops.values.sorted { $0.place.order < $1.place.order }, ways: ways, says: says)
    }

    // MARK: what is in use

    mutating func draw() -> FlowPicture {
        // MiniMed's glucose comes out of its pump: they are one thing there
        let own: FlowPump? =
            s.source == .miniMed ? .miniMed : s.pump == .sukrara && s.source != .sukrara ? nil : s.pump
        // an Omnipod 5 reads its own sensor, also before anything brings the glucose here
        let pumpsOwn = s.source == nil && own == .omnipod5 && !FlowMap.held(s)
        switch s.source {
        case nil: if !pumpsOwn { stop(.sensor, grey: true) }
        case .sensor: direct(own)
        case .phoneApp: juggluco(.phone)
        case .dexcomApp: dexcom(own, share: false)
        case .lanJuggluco: juggluco(.network)
        case .nightscout: site(withPump: own == .nightscout && !FlowMap.held(s))
        case .libreLinkUp: if own == .omnipod5, !FlowMap.held(s) { throughOmnipod() } else { libreLinkUp() }
        case .dexcomShare: dexcom(own, share: true)
        case .miniMed: miniMed()
        case .sukrara: other(withPump: own == .sukrara)
        }
        if stops[.pump] == nil, let own { pumpApart(own) }
        if pumpsOwn { way(.sensor, .pump, .bluetooth) }
        if s.source == nil { say(says.isEmpty ? .nothing : .chooseGlucose) }
        sukrara()
        if s.source != nil { clinic() }
        return done()
    }

    private mutating func direct(_ own: FlowPump?) {
        let app = s.sensor == .dexcomG7
        let heard = (app || s.sensor == .dexcomG6) && takesDexcom(own)
        if app { way(.sensor, .dexcomApp, .bluetooth) }
        way(.sensor, .sukrara, .bluetooth, now(.sensor))
        switch now(.sensor) {
        case .broken: say(.sensorLost, sensor)
        case .waiting: say(.glucoseWaiting)
        default:
            if app, heard {
                say(.directDexcomPump, sensor, pump)
            } else if app {
                say(.directDexcom, sensor)
            } else if heard {
                say(.directPump, sensor, pump)
            } else {
                say(.direct, sensor)
            }
        }
        if heard { pumpBeside(own) }
    }

    /// An Omnipod 5 and a Tandem take a Dexcom's glucose themselves, beside Sukrara.
    private func takesDexcom(_ own: FlowPump?) -> Bool {
        (own == .omnipod5 || own == .tandem) && !FlowMap.held(s)
    }

    private mutating func pumpBeside(_ own: FlowPump?) {
        way(.sensor, .pump, .bluetooth)
        if own == .omnipod5 { pumpApp(.omnipod5, .theOmnipod5App) } else { say(.pumpNotLive, pump) }
    }

    /// The Dexcom app has the sensor, and Sukrara reads the app's notification or, through the internet, what it shares.
    private mutating func dexcom(_ own: FlowPump?, share: Bool) {
        let heard = takesDexcom(own)
        way(.sensor, .dexcomApp, .bluetooth)
        var stopped = false
        if share {
            way(.dexcomApp, .dexcomShare, .internet, now(.upload))
            way(.dexcomShare, .sukrara, .internet, now(.account))
            stopped = accountStopped(.dexcomShare)
        } else {
            way(.dexcomApp, .sukrara, .phone, now(.dexcomApp))
            switch now(.dexcomApp) {
            case .broken: say(.glucoseStopped, FlowName(.theDexcomApp))
            case .waiting: say(.glucoseWaiting)
            default: break
            }
            stopped = !works(.dexcomApp)
        }
        if !stopped {
            if heard {
                say(share ? .dexcomSharePump : .dexcomOnPhonePump, sensor, pump)
            } else {
                say(share ? .dexcomShare : .dexcomOnPhone, sensor)
            }
        }
        if heard { pumpBeside(own) }
    }

    private mutating func juggluco(_ via: FlowVia) {
        let phone = via == .phone
        // someone else's glucose in this phone's Juggluco: how it got there isn't known
        let far = phone && s.whose == .theirs
        way(.sensor, .juggluco, far ? .either : .bluetooth)
        way(.juggluco, .sukrara, via, now(.juggluco))
        switch now(.juggluco) {
        case .broken: say(.glucoseStopped, FlowName(.juggluco))
        case .waiting: say(.glucoseWaiting)
        default: if far { say(.onPhoneOnly) } else { say(phone ? .onPhone : .onNetwork, sensor) }
        }
    }

    /// The glucose's online account: what it says when it stopped or hasn't brought any yet; false = it works.
    private mutating func accountStopped(_ account: FlowWord, both: Bool = false) -> Bool {
        if now(.account) == .broken || now(.upload) == .broken {
            say(both ? .bothStopped : .glucoseStopped, FlowName(account))
            return true
        }
        if now(.account) == .waiting || now(.upload) == .waiting {
            say(.glucoseWaiting)
            return true
        }
        return false
    }

    private mutating func libreLinkUp() {
        way(.sensor, .libreApp, .bluetooth)
        way(.libreApp, .libreLinkUp, .internet, now(.upload))
        way(.libreLinkUp, .sukrara, .internet, now(.account))
        if !accountStopped(.libreLinkUp) { say(.libreLinkUp, sensor) }
    }

    private mutating func site(withPump: Bool) {
        if let looper { stop(.app, looper) }
        way(.sensor, .app, .bluetooth)
        if withPump { way(.pump, .app, .bluetooth) }
        way(.app, .nightscout, .internet, now(.upload))
        way(.nightscout, .sukrara, .internet, now(.account))
        if accountStopped(.nightscout, both: withPump) { return }
        let app = looper ?? FlowName(.anApp)
        if withPump { say(.siteBoth, sensor, pump, app) } else { say(.site, app) }
    }

    /// An Omnipod 5 with a Libre 2 Plus or 3 Plus: the pod hears the sensor, its app sends the glucose to LibreLinkUp.
    private mutating func throughOmnipod() {
        way(.sensor, .pump, .bluetooth)
        way(.pump, .omnipod5, .bluetooth, now(.pump))
        way(.omnipod5, .sukrara, .phone, now(.pumpApp))
        way(.omnipod5, .libreLinkUp, .internet, now(.upload))
        way(.libreLinkUp, .sukrara, .internet, now(.account))
        let app = FlowName(.theOmnipod5App)
        let account = FlowName(.libreLinkUp)
        guard works(.pump) else { return say(.pumpLost, app, pump) }
        if works(.account), works(.upload) {
            if works(.pumpApp) {
                say(.throughPump, sensor, pump, app)
                say(.pumpThereGlucoseOnline, account)
            } else {
                say(.glucoseOnline, account)
                pumpQuiet(app)
            }
        } else {
            _ = accountStopped(.libreLinkUp)
            if works(.pumpApp) { say(.pumpOnPhone, pump, app) } else { pumpQuiet(app) }
        }
    }

    private mutating func miniMed() {
        let phone = s.notification && !mac && s.whose == .yours
        let online = s.careLink || !phone
        way(.sensor, .pump, .bluetooth)
        way(.pump, .miniMed, .bluetooth, now(.pump))
        if phone { way(.miniMed, .sukrara, .phone, now(.pumpApp)) }
        if online {
            way(.miniMed, .careLink, .internet)
            way(.careLink, .sukrara, .internet, now(.careLink))
        }
        let app = FlowName(.miniMed)
        let account = FlowName(.careLink)
        let here = phone && works(.pumpApp)
        let there = online && works(.careLink)
        if now(.pump) == .broken {
            say(.pumpLost, app, pump)
        } else if now(.pump) == .waiting {
            say(.glucoseWaiting)
        } else if here || there {
            let all = (!phone || here) && (!online || there)
            if all { say(.throughPump, sensor, pump, app) }
            if here, there {
                say(.bothWays, app, account)
            } else if here {
                say(all ? .bothOnPhone : .bothArriveOnPhone, app)
                if !all { say(.nothingThrough, account) }
            } else {
                say(all ? .bothOnline : .bothArriveOnline, account)
                if !all { say(.nothingThrough, app) }
            }
        } else if !phone || now(.pumpApp) == .waiting, !online || now(.careLink) == .waiting {
            say(.glucoseWaiting)
        } else if phone, online {
            say(.bothStoppedTwice, app, account)
        } else {
            say(.bothStopped, phone ? app : account)
        }
    }

    private mutating func other(withPump: Bool) {
        let name: FlowName =
            s.whose == .yours
            ? FlowName(.yourPhone) : s.name.map { FlowName(.namedSukrara, $0) } ?? FlowName(.otherPhone)
        stop(.other, name)
        sukrara()
        // the other phone reads the sensor or an app on it: by Bluetooth. Any other source: it may come by the internet
        let near = [.sensor, .phoneApp, .dexcomApp].contains(s.otherSource)
        let via: FlowVia = near ? .bluetooth : .either
        way(.sensor, .other, via, now(.otherSource))
        if withPump { way(.pump, .other, via) }
        way(.other, .sukrara, .either, now(.other))
        if now(.other) == .broken {
            say(.otherStopped, name)
        } else if now(.other) == .waiting || now(.otherSource) == .waiting {
            say(.glucoseWaiting)
        } else if now(.otherSource) == .broken {
            say(.otherNoGlucose, name)
        } else {
            say(withPump ? .otherBoth : .other, name)
        }
    }

    // MARK: a pump with a way of its own

    private mutating func pumpQuiet(_ app: FlowName) {
        if now(.pumpApp) == .waiting || now(.pump) == .waiting {
            say(.pumpWaiting, pump)
        } else {
            say(.pumpStopped, pump, app)
        }
    }

    /// The pump, its `app` on this phone and Sukrara.
    private mutating func pumpApp(_ app: FlowPlace, _ called: FlowWord) {
        let held = FlowMap.held(s)
        way(.pump, app, .bluetooth, now(.pump))
        way(app, .sukrara, .phone, held ? .held : now(.pumpApp))
        if held {
            say(.pumpHeld, pump)
        } else if works(.pump), works(.pumpApp) {
            say(.pumpOnPhone, pump, FlowName(called))
        } else {
            pumpQuiet(FlowName(called))
        }
    }

    private mutating func pumpApart(_ which: FlowPump) {
        let held = FlowMap.held(s)
        if mine { stop(.pump, FlowName(.yourPumpName)) }
        switch which {
        case .omnipod5: pumpApp(.omnipod5, .theOmnipod5App)
        case .aaps: pumpApp(.aaps, .aaps)
        case .medtrum:
            way(.pump, .easyPatch, .bluetooth)
            way(.easyPatch, .easyView, .internet)
            way(.easyView, .sukrara, .internet, held ? .held : now(.pumpApp))
            if held {
                say(.pumpHeld, pump)
            } else if works(.pumpApp) {
                say(.pumpOnline, pump, FlowName(.easyPatch), FlowName(.easyView))
            } else {
                pumpQuiet(FlowName(.easyView))
            }
        case .miniMed: miniMedPump(held)
        case .nightscout:
            // another site's pump than the one read now: it has no way here
            if s.source == .nightscout {
                stop(.pump, grey: true)
                return say(.pumpHeld, pump)
            }
            if let looper { stop(.app, looper) }
            way(.pump, .app, .bluetooth)
            way(.app, .nightscout, .internet, held ? .works : now(.upload))
            way(.nightscout, .sukrara, .internet, held ? .held : now(.account))
            if held {
                say(.pumpHeld, pump)
            } else if works(.upload), works(.account) {
                say(.pumpOnline, pump, looper ?? FlowName(.anApp), FlowName(.nightscout))
            } else {
                say(.pumpStopped, pump, FlowName(.nightscout))
            }
        case .sukrara, .tandem, .other:
            // nothing arrives from it, and nothing more is known: grey, before the first stop
            stop(.pump, grey: true)
            if s.source != nil { say(.pumpNothing, pump) }
        }
    }

    /// A 780G beside another sensor: the pump by MiniMed Mobile's notification and CareLink, as far as each is on.
    private mutating func miniMedPump(_ held: Bool) {
        let phone = s.notification && !mac && s.whose == .yours
        let online = s.careLink || !phone
        let app = FlowName(.miniMed)
        let account = FlowName(.careLink)
        way(.pump, .miniMed, .bluetooth, now(.pump))
        if phone { way(.miniMed, .sukrara, .phone, held ? .held : now(.pumpApp)) }
        if online {
            way(.miniMed, .careLink, .internet)
            way(.careLink, .sukrara, .internet, held ? .held : now(.careLink))
        }
        let here = phone && works(.pumpApp)
        let there = online && works(.careLink)
        if held {
            say(.pumpHeld, pump)
        } else if !works(.pump) || (!here && !there) {
            pumpQuiet(phone || !works(.pump) ? app : account)
        } else if here, there {
            say(.pumpBothWays, pump, app, account)
        } else if here {
            say(.pumpOnPhone, pump, app)
            if online { say(.nothingThrough, account) }
        } else {
            say(.pumpOnline, pump, app, account)
            if phone { say(.nothingThrough, app) }
        }
    }

    // MARK: the clinic

    private mutating func clinic() {
        if mac { return }
        let arrives = ways.contains { $0.to == .sukrara && $0.now == .works }
        for send in s.sends {
            way(.sukrara, send.place, .internet, send.now)
            let name = FlowName.usual(send.place)
            if send.now == .broken {
                say(.clinicStopped, name)
            } else if send.now == .waiting {
                say(.clinicWaiting, name)
            } else if arrives, send.now == .works {
                say(send.glucose ? .clinicGlucose : .clinicTreatments, name)
            }
        }
        let offer = FlowMap.suggested(s)
        guard let first = offer.first else { return }
        stop(first, grey: true, note: .setUp, offer: offer)
        way(.sukrara, first, .internet, .offered)
        say(.clinicOffer, .usual(first))
    }

    // MARK: the lists

    mutating func list(_ section: FlowList) -> FlowPicture {
        switch section {
        case .sensor:
            way(.sensor, .sukrara, .bluetooth)
            say(.listSensor)
            listClinic(.libreOptional, .libreOnly, "Libre")
        case .app:
            // on a phone two apps can be here (Juggluco, the Dexcom app); a Mac reads Juggluco alone
            let app: FlowPlace = mac ? .juggluco : .app
            if !mac { stop(.app, FlowName(.appHere)) }
            way(.sensor, app, .bluetooth)
            way(app, .sukrara, mac ? .network : .phone)
            say(mac ? .listNetwork : .listPhone)
            listClinic(.libre2Optional, .libre2Only, "Libre\u{A0}2")
        case .online:
            way(.sensor, .app, .bluetooth)
            way(.app, .account, .internet)
            way(.account, .sukrara, .internet)
            say(.listOnline)
        case .other:
            stop(.other, FlowName(s.whose == .theirs ? .theirPhone : .otherPhone))
            way(.sensor, .other, .either)
            sukrara()
            way(.other, .sukrara, .either)
            say(.listOther)
        case .pumpTogether:
            way(.sensor, .pump, .bluetooth)
            way(.pump, .app, .bluetooth)
            if !mac { way(.app, .sukrara, .phone) }
            way(.app, .account, .internet)
            way(.account, .sukrara, .internet)
            say(mac ? .listTogetherOnline : .listTogether)
        case .pumpApart:
            ownWay()
            way(.pump, .app, .bluetooth)
            if mac {
                way(.app, .account, .internet)
                way(.account, .sukrara, .internet)
            } else {
                way(.app, .sukrara, .phone)
            }
            say(mac ? .listApartOnline : .listApart)
        case .pumpNothing:
            stop(.pump, grey: true)
            ownWay()
            say(.listGlucoseOnly)
        }
        sukrara()
        return done()
    }

    /// The glucose's own way in the pump's list, one line for whatever stands on it: by Bluetooth when today's source is
    /// on this phone, else Bluetooth or the internet.
    private mutating func ownWay() {
        let via: FlowVia =
            switch s.source {
            case .sensor, .phoneApp, .dexcomApp: .bluetooth
            case .lanJuggluco: .network
            default: .either
            }
        way(.sensor, .sukrara, via)
    }

    /// LibreView in the lists: what the section can do, so said with its condition and never a button.
    private mutating func listClinic(_ optional: FlowWord, _ only: FlowWord, _ sensor: String) {
        if mac || s.whose != .yours { return }
        let libre = FlowName(.given, sensor)
        for send in s.sends {
            if send.place == .libreView { stop(.libreView, note: only) }
            way(.sukrara, send.place, .internet)
            if send.place == .libreView { say(.listLibreViewOn, libre) } else { say(.listTidepool) }
        }
        if !s.sends.isEmpty || !s.suggest { return }
        stop(.libreView, grey: true, note: optional)
        way(.sukrara, .libreView, .internet, .offered)
        say(.listLibreView, libre)
    }
}
