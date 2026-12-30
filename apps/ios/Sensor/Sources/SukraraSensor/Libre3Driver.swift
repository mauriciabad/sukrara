// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import RoundWhiteDiscKit
import SukraraCore

/// What the driver learns, for the source.
struct SensorEvents {
    var state: (SensorDriverState) -> Void
    var live: (Reading) -> Void
    /// Older values, of a gap.
    var filled: ([Reading]) -> Void
    /// The same in the sensor's own words, once it was told above: the live value with its number, and 5-minute values, all that
    /// come, also what was told before.
    var said: (_ live: MinuteValue?, _ fives: [MinuteValue]) -> Void
    /// All that it keeps from that minute on was sent again (`resend`), and is in `said`.
    var resent: (Int) -> Void
    var progress: (SensorProgress) -> Void
    var started: (TimeInterval) -> Void
    /// The key that ours said yes to.
    var key: (Data) -> Void
    /// The keys that a sensor may have taken: it may say yes and not be heard. By iOS's id of that sensor, all that it has.
    var unproven: (UUID, [Data]) -> Void
    /// It said yes before, and turns this iPhone away now.
    var refused: () -> Void
    var ended: () -> Void
}

enum SensorDriverState: Equatable, Sendable {
    case handshake
    /// It knows us; no value yet.
    case authorized
    case warmingUp(minutesLeft: Int)
    case live
    case ended
    /// Refused again and again: another phone or app scanned it.
    case taken
}

/// The FreeStyle Libre 3 / 3 Plus over a link. The bytes are RoundWhiteDiscKit's protocol.md; what Sukrara does with
/// them is Android's `Libre3Driver` and its tests. Nothing is written to the sensor but the handshake and requests for
/// the values it keeps.
final class Libre3Driver: SensorDriver {
    /// Where the handshake is: what the sensor has to send next.
    enum Step: String {
        case idle = "not started"
        case accepted = "waiting for: our certificate accepted"
        case certificate = "waiting for: the sensor's certificate"
        case sensorKey = "waiting for: the sensor's key"
        case challenge = "waiting for: its challenge"
        case answer = "waiting for: its answer to ours"
        case done = "authorized"
    }

    /// Refusals in a row that mean the sensor is someone else's now. A clear no counts more than a lost link.
    static let refusalsToStop = 6
    /// A key that a sensor may have taken goes once that sensor itself said no to it so often: once or twice is a glitch.
    static let refusalsToForget = 3
    static let glucoseWait: TimeInterval = 120
    static let handshakeWait: TimeInterval = 40
    /// For one that may be somebody else's: a real one took 5 s.
    static let trialWait: TimeInterval = 15
    /// The scan's start and the minute the sensor is in may be this far apart (they agreed to seconds on a real one).
    static let startOff: TimeInterval = 600
    static let historyStep = 5
    static let historyBack = 24 * 60
    static let minutesBack = 3 * 60

    private let pairing: SensorPairing
    private let credential: AppIdentity
    private let trusted: [Data]
    private let events: SensorEvents
    private let clock: SensorClock
    private let random: () -> Data
    private let log: (String) -> Void
    private let start: SensorStart
    private weak var link: (any SensorLink)?

    // the handshake
    /// The one in use.
    private var key: Data?
    /// The one ours said yes to.
    private var proven: Data?
    /// Those that got no answer, the newest last, each with the sensor it was made with: another person's never costs ours its
    /// key.
    private var unproven: [UUID: [Unproven]]
    private struct Unproven {
        var key: Data
        /// Its turn comes before the next full pairing.
        var isDue = true
        var refusals = 0
    }
    /// What this connection tries, until it is known how that went. No key: the full pairing.
    private var turn: (sensor: UUID, key: Data?)?
    /// Who is at the other end, by iOS's id.
    private var sensor: UUID?
    /// It said yes, and hasn't shown yet that it is the scanned one.
    private var isUnsure = false
    private(set) var step = Step.idle
    /// The full pairing (certificates and keys), not the short way with a key of before.
    private var isFull = false
    private var announced: UInt8?
    private var message = BleFraming.NotifyReassembler()
    private var ephemeral = EphemeralKeyPair()
    private var sensorStatic: P256.KeyAgreement.PublicKey?
    private var r1 = Data()
    private var r2 = Data()
    private var refusals = 0

    // the data
    private var cipher: DataPlaneCrypto?
    private var sent: UInt16 = 0
    private var glucose = Data()
    private var authorizedAt: TimeInterval = 0
    private var waitsSince: TimeInterval = 0
    private var hasCounted = false
    /// When the last live value came, by the clock that is never set.
    private var last: (minute: Int, at: TimeInterval)?
    /// The sensor has sent something since the last request; how many waits passed without.
    private var hasAnswered = false
    private var silences = 0
    private var hasAsked = false
    private var hasEnded = false
    private var lifeCount = 0
    private var fill: GapFill
    private var asksMinutes = false

    // its own words, for whoever wants them
    private var fives: [MinuteValue] = []
    /// Wanted once more, from that minute on, as soon as nothing else is asked.
    private var wanted: Int?
    /// Asked for now, and the newest minute that came of it.
    private var resending: (from: Int, newest: Int)?
    /// It didn't send them: not asked again on this connection.
    private var isRefusing = false
    /// The questions about the gap aren't over.
    private var isAsking = false

    init(
        pairing: SensorPairing, credential: AppIdentity, trusted: [Data] = Libre3PatchSigningKey.known,
        progress: SensorProgress, events: SensorEvents, clock: SensorClock = .phone,
        random: @escaping () -> Data = { Data((0..<16).map { _ in UInt8.random(in: .min ... .max) }) },
        log: @escaping (String) -> Void
    ) {
        self.pairing = pairing
        self.credential = credential
        self.trusted = trusted
        self.events = events
        self.clock = clock
        self.random = random
        self.log = log
        fill = GapFill(progress)
        proven = pairing.key
        unproven = (pairing.unproven ?? [:]).mapValues { $0.map { Unproven(key: $0) } }
        hasEnded = pairing.ended != nil
        start = SensorStart(saved: pairing.start, clock: clock, moved: events.started)
    }

    /// Epoch s; nil until the sensor counted.
    var startTime: TimeInterval? { start.time }

    /// It should have sent a value by now (iOS may have slept through the wait).
    var isLate: Bool { step == .done && waitsSince > 0 && clock.now() - waitsSince > Self.glucoseWait + 30 }

    // MARK: the link

    func connected(_ link: any SensorLink) {
        self.link = link
        reset()
        events.state(.handshake)
        for channel in [SensorChannel.command, .certificate, .challenge] { link.listen(channel) }
        let isTrial = link.isTrial
        let wait = isTrial ? Self.trialWait : Self.handshakeWait
        link.wait(wait, .handshake) { [weak self] in
            guard let self, step != .done else { return }
            // a link that is there and a sensor that doesn't answer. Of one that may be somebody else's it says nothing
            if step == .answer, !isTrial {
                // silence, or a wait that iOS let come late: no word against the key
                turnIsOver(.unanswered)
                refuse(by: 1)
            }
            fail("no end of the handshake in \(Int(wait)) s, \(step.rawValue)")
        }
        sensor = link.sensor
        key = proven ?? sensor.flatMap { unproven[$0]?.last(where: \.isDue)?.key }
        isFull = key == nil
        turn = proven == nil ? sensor.map { ($0, key) } : nil
        if !isFull {
            log("handshake: with the key of \(proven != nil ? "before" : "an earlier try")")
            startChallenge()
        } else {
            ephemeral = EphemeralKeyPair()
            log("handshake: the full pairing")
            go(.accepted)
            link.write(Data([0x01]), .command)
            link.write(Data([0x02]), .command)
            send(credential.certificate.raw, .certificate)
            link.write(Data([0x03]), .command)
        }
    }

    func disconnected(bySensor: Bool) {
        link?.cancel(.handshake)
        link?.cancel(.glucose)
        let was = step
        if was == .done {
            let after = Int(clock.now() - authorizedAt)
            log("link lost \(after) s after it was authorized" + (after < 90 ? ": early" : ""))
        } else if was != .idle {
            log("link lost, \(was.rawValue)")
        }
        // Core Bluetooth connects whatever is there: only the sensor's answer proves that it still knows us. A weak signal
        // breaks links too, and never means that
        let isRefusal = was == .answer && bySensor
        turnIsOver(isRefusal ? .refused : bySensor ? .unanswered : .broken)
        reset()
        if isRefusal { refuse(by: 1) }
    }

    func refused(_ channel: SensorChannel) -> Bool {
        // a request it won't take now costs old values, never the live ones
        channel == .control
    }

    private func reset() {
        step = .idle
        isUnsure = false
        cipher = nil
        announced = nil
        message = BleFraming.NotifyReassembler()
        sent = 0
        glucose = Data()
        waitsSince = 0
        hasCounted = false
        hasAsked = false
        asksMinutes = false
        last = nil
        (wanted, resending, isRefusing, isAsking) = (nil, nil, false, false)
        link?.cancel(.gap)
        tellWords()
    }

    private func fail(_ why: String) {
        log("dropping the link: \(why)")
        turnIsOver(.unanswered)
        reset()
        link?.reconnect()
    }

    private enum TurnEnd {
        /// The sensor said no.
        case refused
        /// It fell silent, went away or spoke out of turn: that says nothing of the key, but another way may do better.
        case unanswered
        /// The radio lost it.
        case broken
    }

    /// Until ours has said yes, the full pairing takes turns with all the keys that it may have taken unheard, the newest first:
    /// it says yes to a key once, and a sensor may do the full pairing only once in its life (a Libre 3 Plus). So no key goes
    /// for the one of a later pairing, but only once that sensor itself said no to it again and again.
    private func turnIsOver(_ end: TurnEnd) {
        guard let turn else { return }
        self.turn = nil
        guard var keys = unproven[turn.sensor] else { return }
        if let key = turn.key {
            guard end != .broken, let tried = keys.firstIndex(where: { $0.key == key }) else { return }
            keys[tried].isDue = false
            if end == .refused { keys[tried].refusals += 1 }
            keys.removeAll { $0.refusals >= Self.refusalsToForget }
        } else {
            for i in keys.indices { keys[i].isDue = true }
        }
        keep(keys, of: turn.sensor)
    }

    private func keep(_ keys: [Unproven], of sensor: UUID) {
        let isNew = keys.map(\.key) != unproven[sensor]?.map(\.key)
        unproven[sensor] = keys
        if isNew { events.unproven(sensor, keys.map(\.key)) }
    }

    /// The sensor said no, or left when it had to say yes.
    private func refuse(by count: Int) {
        turnIsOver(.refused)
        // with a key of a try it may be ours all the same, which never took that one
        if link?.refusedUs(counts: isFull || proven != nil) == true { return reset() }
        refusals += count
        log("not recognised by the sensor (\(refusals) of \(Self.refusalsToStop))")
        if proven != nil { events.refused() }
        guard refusals >= Self.refusalsToStop else { return }
        log("another phone or app has the sensor: asking it once an hour until it is scanned again")
        // of one that never said yes each key has its turn again; else one more no is enough
        if proven == nil { refusals = 0 }
        reset()
        events.state(.taken)
        // not for ever: with the iPhone locked nobody would ask again, and six goodbyes may be a bad quarter of an hour
        link?.retreat()
    }

    /// One without a name that said yes may be another person's all the same: the minute it is in has to fit the start that the
    /// scan gave before anything of it is told or kept. True: it is ours.
    private func isOurs(at minute: Int) -> Bool {
        guard isUnsure else { return true }
        if link?.isTrial == true {
            // 0: it hasn't counted yet
            guard minute > 0 else { return false }
            guard let start = start.time,
                abs(clock.now() - TimeInterval(60 * (minute + 1)) - start) <= Self.startOff
            else {
                log("its minutes don't fit the scan: let go")
                link?.disown()
                return false
            }
            log("its minutes fit the scan")
            link?.recognised()
        }
        isKnown()
        return true
    }

    private func isKnown() {
        isUnsure = false
        if proven == nil, let key {
            proven = key
            unproven = [:]
            events.key(key)
        }
        refusals = 0
        events.state(.authorized)
    }

    // MARK: the handshake

    private func go(_ next: Step) {
        step = next
        announced = nil
        message = BleFraming.NotifyReassembler()
        log("handshake: \(next.rawValue)")
    }

    private func send(_ data: Data, _ channel: SensorChannel) {
        for part in BleFraming.fragmentForWrite(data) { link?.write(part, channel) }
    }

    private func startChallenge() {
        go(.challenge)
        link?.write(Data([0x11]), .command)
    }

    func received(_ data: Data, _ channel: SensorChannel) {
        guard !data.isEmpty else { return }
        switch channel {
        case .command:
            guard step != .done else { return log("command after the handshake: \(data.hex)") }
            announced = data[data.startIndex]
            advance()
        case .certificate, .challenge:
            guard step != .done, step != .idle else { return }
            do { try message.feed(data) } catch { return fail("a piece of the message is missing, \(step.rawValue)") }
            advance()
        case .glucose: glucosePart(data)
        case .status: status(data)
        case .history: history(data)
        case .minutes: minute(data)
        case .control, .events, .factory: break
        }
    }

    /// Goes on when both have come: the command that announces the message, and all its bytes.
    private func advance() {
        let (code, size): (UInt8, Int) =
            switch step {
            case .idle, .done: (0, .max)
            case .accepted: (0x04, 0)
            case .certificate: (0x0a, SensorCert.totalSize)
            case .sensorKey: (0x0f, 65)
            case .challenge: (0x08, 23)
            case .answer: (0x08, Phase6Response.wireSize)
            }
        if let announced, announced != code {
            let said = String(format: "%02X", announced)
            log("the sensor said \(said), \(step.rawValue)")
            refuse(by: 2)
            return fail("it didn't go on")
        }
        guard announced == code, message.availableBytes >= size else { return }
        do {
            let bytes = try message.take(size)
            switch step {
            case .idle, .done: break
            case .accepted:
                go(.certificate)
                link?.write(Data([0x09]), .command)
            case .certificate: try takeCertificate(bytes)
            case .sensorKey: try takeKey(bytes)
            case .challenge: try answer(bytes)
            case .answer: try check(bytes)
            }
        } catch {
            fail("\(type(of: error)), \(step.rawValue)")
        }
    }

    private func takeCertificate(_ bytes: Data) throws {
        let certificate = try SensorCert(raw: bytes)
        guard let index = try certificate.verifiedSigningKeyIndex(in: trusted) else {
            return fail("the sensor's certificate isn't signed by a known key")
        }
        log("the sensor's certificate is good (signer \(index))")
        // by DiaBLE its bytes 1 to 8 are the NFC id. Once a real one has said so, this alone tells whose it is, before any key
        if let tag = pairing.tag { log("its certificate names the scanned sensor: \(Self.names(bytes, tag))") }
        sensorStatic = try EphemeralExchange.parsePeerPubkey(certificate.staticPub)
        go(.sensorKey)
        link?.write(Data([0x0d]), .command)
        send(ephemeral.publicKey65 + Data(count: 7), .certificate)
        link?.write(Data([0x0e]), .command)
    }

    /// Whether `certificate` holds the id `tag`, either way round, and where.
    static func names(_ certificate: Data, _ tag: Data) -> String {
        for (id, how) in [(tag, ""), (Data(tag.reversed()), ", the other way round")] where !id.isEmpty {
            if let at = certificate.range(of: id) {
                return "yes, byte \(certificate.distance(from: certificate.startIndex, to: at.lowerBound))" + how
            }
        }
        return "no"
    }

    private func takeKey(_ bytes: Data) throws {
        guard let sensorStatic else { return fail("no certificate") }
        key = try credential.authKey(
            phoneEphemeral: ephemeral.privateKey, sensorEphemeral: EphemeralExchange.parsePeerPubkey(bytes),
            sensorStatic: sensorStatic)
        startChallenge()
    }

    private func answer(_ bytes: Data) throws {
        guard let key else { return fail("no key") }
        r1 = Data(bytes.prefix(16))
        r2 = random()
        // kept before it is sent: if the link breaks now the sensor may have said yes already, and it says it once
        if isFull, let sensor { keep((unproven[sensor] ?? []) + [Unproven(key: key)], of: sensor) }
        let sealed = try Phase5Challenge.encrypt(
            plaintext: r1 + r2 + pairing.pin, sessionKey: key, nonce: Data(bytes.suffix(7)))
        go(.answer)
        send(sealed.wireBytes, .challenge)
        link?.write(Data([0x08]), .command)
    }

    private func check(_ bytes: Data) throws {
        guard let key else { return fail("no key") }
        let secrets: Phase6SessionMaterial
        do {
            secrets = try Phase6Response.decode(bytes).decrypt(aes: AESCCM.commonCryptoBlockEncrypt(key: key))
        } catch {
            refuse(by: 1)
            return fail("its answer can't be read with our key")
        }
        guard secrets.phoneR2 == r2, secrets.sensorR1 == r1 else {
            refuse(by: 2)
            return fail("its answer isn't to our question")
        }
        cipher = try DataPlaneCrypto(sessionMaterial: secrets)
        authorizedAt = clock.now()
        step = .done
        turn = nil
        log("authorized")
        link?.cancel(.handshake)
        if link?.isTrial == true { isUnsure = true } else { isKnown() }
        SensorChannel.data.forEach { link?.listen($0) }
        waitForGlucose()
    }

    // MARK: the data

    private func open(_ packet: Data, _ kind: DataPlanePacketKind) -> Data? {
        guard let cipher, let frame = try? DataFrame.parse(packet) else { return nil }
        return try? cipher.decrypt(frame, kind: kind)
    }

    private func waitForGlucose(more seconds: TimeInterval = 0) {
        waitsSince = clock.now() + seconds
        link?.wait(Self.glucoseWait + seconds, .glucose) { [weak self] in self?.noGlucose() }
    }

    private func noGlucose() {
        if !isUnsure, hasEnded || PatchState.giveUp(lifeCount: lifeCount, wear: pairing.wear) {
            log("nothing more after its end: not connecting any more")
            events.ended()
            events.state(.ended)
            link?.close()
        } else {
            fail("no glucose for \(Int(Self.glucoseWait)) s")
        }
    }

    /// The sensor is in this minute now: the start is what follows from it. The first count of a connection is fresh, as
    /// the handshake just was, and so is one that came a minute after the last. Another may have waited until iOS woke the
    /// app: only a start that would put it in the future moves then. True: it is of now.
    @discardableResult
    private func counts(_ minute: Int, running: Bool = true, live: Bool = false) -> Bool {
        let age = TimeInterval(60 * (minute + 1))
        let regular =
            last.map { abs(clock.running() - $0.at - TimeInterval(60 * (minute - $0.minute))) < SensorStart.jitter }
        if live, regular ?? isNear(age) {
            // a live value comes at the turn of its minute
            hasCounted = true
            start.says(age: age)
        } else if running, !live, !hasCounted {
            hasCounted = true
            start.says(age: age, late: 60, early: 60 + SensorStart.jitter)
        } else {
            start.measured(age: age, early: 60 + SensorStart.jitter)
        }
        return regular ?? true
    }

    /// Fits the start known to two minutes, or none is known.
    private func isNear(_ age: TimeInterval) -> Bool {
        start.time.map { abs(clock.now() - age - $0) <= 120 } ?? true
    }

    private func time(of minute: Int) -> TimeInterval? { start.time.map { $0 + TimeInterval(60 * (minute + 1)) } }

    /// 35 bytes in two pieces, 15 and 20.
    private func glucosePart(_ data: Data) {
        if data.count == 15 { glucose = Data() }
        glucose.append(data)
        guard glucose.count >= 35 else { return }
        let packet = Data(glucose.prefix(35))
        glucose = Data()
        guard let d = open(packet, .kind3) else { return fail("a glucose packet can't be read") }
        guard d.count >= 29 else { return fail("a glucose packet of \(d.count) bytes") }
        let minute = d.word(0)
        guard isOurs(at: minute) else { return }
        guard minute >= pairing.warmup else { return log("minute \(minute): still warming up, no value") }
        let value = Libre3Value(capped: d.word(2), uncapped: d.word(15))
        guard let mgdl = value.mgdl else {
            // the wait for glucose goes on: a sensor that only errs is dropped and tried again, as on Android
            if case .none(let why) = value { log("minute \(minute): \(why)") }
            return
        }
        if let newest = fill.progress.newest, minute <= newest { return keep(minute: minute, mgdl) }
        let isFresh = counts(minute, live: true)
        last = (minute, clock.running())
        lifeCount = max(lifeCount, minute)
        waitForGlucose()
        let now = clock.now()
        let measured = time(of: minute) ?? now
        // on its way for a moment: now, as on Android; one that iOS held back keeps its own time
        let at = isFresh && abs(now - measured) <= 90 ? now : min(measured, now)
        let slope = Int(Int16(truncatingIfNeeded: d.word(4)))
        let itsRate = slope != Int(Int16.min) ? Double(slope) / 100 : nil
        let rate = if case .number = value { itsRate } else { Double?.none }
        fill.tell(minute)
        log("minute \(minute): \(value.name)" + (now - at > 90 ? ", \(Int(now - at)) s late" : ""))
        events.state(.live)
        events.live(Reading(t: Date(timeIntervalSince1970: at), mgdl: mgdl, sensorRate: rate))
        events.progress(fill.progress)
        // the 5-minute value that comes along, about 17 minutes old
        let old = d.word(10)
        let five = (1...minute).contains(old) && Libre3Value.valid.contains(d.word(12)) ? d.word(12) : nil
        if let five { say(five: old, five) }
        let time = Date(timeIntervalSince1970: at)
        tellWords(live: value.said.map { MinuteValue(minute: minute, mgdl: $0, at: time, rate: itsRate) })
        if let five { keep(five: old, five) }
    }

    // MARK: its own words

    private func say(five minute: Int, _ mgdl: Int) {
        guard (pairing.warmup...max(pairing.warmup, lifeCount)).contains(minute), let at = time(of: minute) else {
            return
        }
        fives.append(MinuteValue(minute: minute, mgdl: mgdl, at: Date(timeIntervalSince1970: at)))
    }

    private func tellWords(live: MinuteValue? = nil) {
        guard live != nil || !fives.isEmpty else { return }
        let all = fives
        fives = []
        events.said(live, all)
    }

    /// Somebody lacks its 5-minute values from `minute` on: it sends them again once nothing else is asked of it.
    func resend(from minute: Int) {
        wanted = minute
        askAgain()
    }

    private func askAgain() {
        guard let minute = wanted, step == .done, !isUnsure, hasAsked, !isAsking, !isRefusing, resending == nil
        else { return }
        wanted = nil
        guard minute <= lifeCount - 16 else { return }
        resending = (minute, 0)
        ask(.historicalBackfillGreaterEqual(lifeCount: UInt16(clamping: max(Self.historyStep, minute))))
        afterGap()
    }

    /// Nothing more came for a while. Only an answer that reaches the newest values is a whole one: what is missing in it the
    /// sensor hasn't got.
    private func resendIsOver() {
        guard let (from, newest) = resending else { return }
        resending = nil
        // its newest one is 16 to 20 minutes old, and the answer took a moment
        if newest >= lifeCount - 22 { events.resent(from) } else { isRefusing = true }
    }

    private func status(_ packet: Data) {
        guard let d = open(packet, .kind2), d.count >= 12 else { return log("a status that can't be read") }
        let error = d.word(2)
        let state = Int(d[7])
        let minute = d.word(8)
        guard isOurs(at: minute) else { return }
        log(
            "status: \(PatchState.name(state)), minute \(minute) of \(pairing.wear)"
                + (error == 0 ? "" : ", error \(error)"))
        if minute > 0 { counts(minute, running: !PatchState.ended(state)) }
        lifeCount = minute
        if PatchState.ended(state) {
            if !hasEnded {
                hasEnded = true
                events.ended()
            }
            events.state(.ended)
            if PatchState.stopNow(state) {
                log("it has ended: not connecting any more")
                link?.close()
                return
            }
        }
        if minute < pairing.warmup {
            let left = pairing.warmup - minute
            events.state(.warmingUp(minutesLeft: left))
            waitForGlucose(more: TimeInterval(left * 60))
            return
        }
        guard !hasAsked, minute > 0 else { return }
        hasAsked = true
        // followed from its first value on: nothing is missing
        if fill.progress.whole == nil, minute <= pairing.warmup + 1 { fill.close(upTo: pairing.warmup - 1) }
        askHistory(now: minute)
    }

    private func ask(_ command: PatchControlCommand) {
        guard let cipher else { return }
        sent += 1
        guard let frame = try? cipher.encrypt(plaintext: command.plaintext, sequence: sent, kind: .patchControlWrite)
        else { return }
        log("asking for \(command.label)")
        hasAnswered = false
        silences = 0
        link?.write(frame.raw, .control)
    }

    /// The newest whole 5-minute value is about 17 minutes old.
    private func askHistory(now minute: Int) {
        let last = (minute - 16) / Self.historyStep * Self.historyStep
        let from = max(Self.historyStep, last - Self.historyBack, fill.progress.whole.map { $0 + 1 } ?? 0)
        asksMinutes = fill.progress.whole.map { minute - $0 > 1 } ?? true
        if from <= last { ask(.historicalBackfillGreaterEqual(lifeCount: UInt16(clamping: from))) }
        afterGap()
    }

    /// The minutes are asked for once the history has come: the sensor refuses a request while it answers one.
    private func afterGap() {
        isAsking = true
        link?.wait(3, .gap) { [weak self] in
            guard let self else { return }
            tellGap()
            tellWords()
            guard step == .done, lifeCount > 0 else { return }
            if !hasAnswered, silences < 6 {
                // the request may still be on its way
                silences += 1
                return afterGap()
            }
            guard asksMinutes else {
                // unanswered, the gap stays open: the next connection asks again. The last minute may still come
                if resending != nil {
                    resendIsOver()
                } else if hasAnswered {
                    fill.close(upTo: lifeCount - 2)
                }
                events.progress(fill.progress)
                isAsking = false
                return askAgain()
            }
            asksMinutes = false
            let from = max(pairing.warmup, lifeCount - Self.minutesBack, fill.progress.whole.map { $0 + 1 } ?? 0)
            if from < lifeCount { ask(.clinicalBackfillGreaterEqual(lifeCount: UInt16(clamping: from))) }
            afterGap()
        }
    }

    private func history(_ packet: Data) {
        guard !isUnsure else { return }
        guard let d = open(packet, .kind4), d.count >= 4 else { return log("history that can't be read") }
        hasAnswered = true
        let first = d.word(0)
        for (index, at) in stride(from: 2, to: d.count - 1, by: 2).enumerated() {
            let (minute, value) = (first + index * Self.historyStep, d.word(at))
            if let now = resending { resending = (now.from, max(now.newest, minute)) }
            guard Libre3Value.valid.contains(value) else { continue }
            say(five: minute, value)
            // older than what is asked for a gap: sent again, and not for what Sukrara shows
            if minute >= lifeCount - Self.historyBack - 25 { keep(five: minute, value) }
        }
        if !fives.isEmpty { afterGap() }
    }

    private func minute(_ packet: Data) {
        guard !isUnsure, let cipher, let frame = try? DataFrame.parse(packet),
            let d = try? cipher.decryptTryingAllKinds(frame),
            let record = try? ClinicalReadingRecord(plaintext: d.plaintext)
        else { return }
        // the one of this very minute comes unasked
        if Int(record.lifeCount) < lifeCount { hasAnswered = true }
        guard let mgdl = Libre3Value(word: Int(record.currentGlucoseRaw)).mgdl else { return }
        keep(minute: Int(record.lifeCount), mgdl)
    }

    private func keep(minute: Int, _ mgdl: Int) {
        guard minute >= pairing.warmup else { return }
        fill.add(minute: minute, mgdl)
        if !fill.isEmpty { afterGap() }
    }

    private func keep(five minute: Int, _ mgdl: Int) {
        guard minute >= pairing.warmup else { return }
        fill.add(five: minute, GlucoseRange.normalised(Reading(t: .distantPast, mgdl: mgdl)).mgdl)
        if !fill.isEmpty { afterGap() }
    }

    /// Never one later than now, which would pass for newer than the live value (#355).
    private func tellGap() {
        let now = clock.now()
        let all = fill.take(before: lifeCount)
        let readings = all.map { kept in
            // the start is right to half a minute: a kept value still comes before the ones after it
            let latest = now - TimeInterval(60 * (lifeCount - kept.minute))
            return Reading(
                t: Date(timeIntervalSince1970: min(time(of: kept.minute) ?? latest, latest)), mgdl: kept.mgdl)
        }
        guard let last = all.last?.minute, !readings.isEmpty else { return }
        log("kept by the sensor and told now: \(readings.count), minutes \(all[0].minute) to \(last)")
        events.filled(readings)
        events.progress(fill.progress)
    }
}

extension Libre3Value {
    /// For the log, without the number.
    fileprivate var name: String {
        switch self {
        case .number: "a value"
        case .lo: "LO"
        case .hi: "HI"
        case .none(let why): why
        }
    }
}

extension Data {
    /// Two bytes, the low one first.
    func word(_ at: Int) -> Int { Int(self[startIndex + at]) | Int(self[startIndex + at + 1]) << 8 }

    var hex: String { map { String(format: "%02x", $0) }.joined() }
}
