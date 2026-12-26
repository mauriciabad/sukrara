// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import RoundWhiteDiscKit
import Testing

@testable import SukraraSensor

/// A made-up Libre 3: its side of the handshake with keys of its own, its data, and the radio it is reached by. It says
/// no and drops the link where a test wants it.
final class FakeSensor: SensorRadio {
    // the makers' keys, made up for this test
    let signer = P256.Signing.PrivateKey()
    let appKey = P256.KeyAgreement.PrivateKey()
    let id = UUID()
    let own = P256.KeyAgreement.PrivateKey()
    var pin = Data([0x9a, 0x94, 0x8f, 0x6e])
    let address = "18321 9B71D11".replacingOccurrences(of: " ", with: "")

    weak var delegate: (any SensorRadioDelegate)?
    var state = RadioState.on
    var isNear = true
    var isKnown = true

    /// Drops the link when it gets this command.
    var dropsAt: UInt8?
    /// Answers with this code at the certificate, instead of going on.
    var refusesWith: UInt8?
    /// Another phone scanned it: neither its PIN nor its key counts any more.
    var isTaken = false
    /// The link breaks for want of signal.
    var isWeak = false
    /// It doesn't answer a wrong answer.
    var isMute = false
    var controlFails = false
    /// The key it keeps from the last full pairing.
    private(set) var kept: Data?
    /// The link breaks just after it said yes.
    var dropsAfterYes = false
    /// So often it hangs up where it should answer a full pairing: glitches.
    var goodbyes = 0
    /// The same with the key of before.
    var shortGoodbyes = 0
    enum Once { case hangsUpAtTheStart, refusesThePIN }
    /// It takes one full pairing in its life, as a Libre 3 Plus may: this is what it does at the next.
    var pairsOnce: Once?
    /// iOS forgets what it was asked to do later.
    var losesDelays = false
    /// iOS refuses every delay, not only one that isn't a whole number of seconds; or every connect.
    var refusesDelays = false
    var refusesConnects = false
    /// The ones beside it take any PIN.
    var neighboursSayYes = false

    private(set) var connects = 0
    private(set) var connectsToOurs = 0
    private(set) var drops = 0
    private(set) var fullPairings = 0
    private(set) var listening: [SensorChannel] = []
    private(set) var asked: [Data] = []
    private(set) var isConnected = false
    private(set) var isPending = false
    private(set) var isSearching = false
    private(set) var searches = 0
    /// What iOS was asked to wait before each connect.
    private(set) var delays: [TimeInterval] = []

    private var certificateIn = Data()
    private var challengeIn = Data()
    private var ephemeral = P256.KeyAgreement.PrivateKey()
    private var phonePoint = Data()
    private var trying = Data()
    private var r1 = Data()
    private var nonce = Data()
    private(set) var cipher: DataPlaneCrypto?
    private var sequence: UInt16 = 0
    /// `isLink`: it goes with the link.
    private var work: [(isLink: Bool, run: () -> Void)] = []
    /// Set: a free sensor isn't heard all the time but calls this often, as a real one does once a minute. Each at its own
    /// second: those beside it 20 s earlier than ours, 21, …
    var callsEvery: TimeInterval?
    var clock: HandClock!
    /// Set: it counts its minutes from then, and says so once somebody listens. Those beside it from `neighboursStarted`.
    var started: TimeInterval?
    var neighboursStarted: TimeInterval?

    private(set) lazy var credential: AppIdentity = {
        var raw = Data([3, 3]) + Data(0..<16) + Data(count: 15) + appKey.publicKey.x963Representation
        raw += try! signer.signature(for: raw).rawRepresentation
        return try! AppIdentity(label: "test", privateKey: appKey, certificate: PhoneCert(raw: raw))
    }()

    var pairing: SensorPairing {
        SensorPairing(serial: "0A1B2C3D4", address: address, pin: pin, start: 0, warmup: 60, wear: 21_600)
    }

    /// Everything that waits happens now, in order, as on the main queue.
    func run(once: Bool = false) {
        var left = 5_000
        repeat {
            left -= 1
            if left < 0 {
                Issue.record("it never comes to rest: \(connects) connections, iOS refused \(refusedByIOS)")
                return work.removeAll()
            }
            if !work.isEmpty { work.removeFirst().run() }
        } while !once && !work.isEmpty
    }

    /// Something of the link that is there.
    private func link(_ run: @escaping () -> Void) { work.append((true, run)) }

    /// Something that waits for the next call of `id`.
    private func atCall(of id: UUID, after delay: TimeInterval = 0, _ run: @escaping () -> Void) {
        var wait = delay
        if let callsEvery {
            let early = neighbours.firstIndex { $0.id == id }.map { 20 + TimeInterval($0) } ?? 0
            wait += callsEvery - (clock.running + delay + early).truncatingRemainder(dividingBy: callsEvery)
        }
        if wait == 0 {
            work.append((false, run))
        } else {
            _ = clock.later(wait) { [self] in work.append((false, run)) }
        }
    }

    // MARK: SensorRadio

    /// So often iOS refused what it was asked.
    private(set) var refusedByIOS = 0

    /// iOS takes a delay of whole seconds only, and says so at once by a connect that failed (`CBErrorDomain 1`:
    /// LoopKit/G7SensorKit #103).
    private func refuses(_ delay: TimeInterval) -> Bool {
        guard refusesConnects || delay != delay.rounded() || refusesDelays && delay > 0 else { return false }
        refusedByIOS += 1
        return true
    }

    func connect(_ id: UUID, delay: TimeInterval) -> Bool {
        isAtNeighbour = neighbours.contains { $0.id == id }
        let isAsked = met.remove(id) != nil
        asks.remove(id)
        at = id
        guard isAtNeighbour || isKnown && id == self.id else { return false }
        if !isAtNeighbour { connectsToOurs += 1 }
        delays.append(delay)
        if refuses(delay) {
            work.append((false, { [self] in delegate?.lost("CBErrorDomain 1", bySensor: false) }))
            return true
        }
        isPending = true
        near(isAsked: isAsked)
        return true
    }

    /// It is near (again): iOS's pending connect does its work.
    func near(isAsked: Bool = false) {
        guard isNear || isAtNeighbour, isPending, state == .on else { return }
        let connect = { [self] in
            guard isPending, isNear || isAtNeighbour else { return }
            isPending = false
            isConnected = true
            connects += 1
            cipher = nil
            phonePoint = Data()
            listening = []
            delegate?.connected()
            delegate?.ready(missing: [])
        }
        if losesDelays, delays.last ?? 0 > 0 { return }
        // one that was asked is connected already. The short pauses are skipped
        let pause = delays.last ?? 0
        if isAsked {
            work.append((false, connect))
        } else {
            atCall(of: at, after: pause < LinkKeeper.rest ? 0 : pause, connect)
        }
    }

    /// The screen is dark: iOS tells of a sensor and not its name.
    var isDark = false
    /// What iOS hears once it is connected; nil = nothing.
    lazy var saysItIs: String? = address
    /// Other people's sensors beside it: they refuse our PIN.
    var neighbours: [(id: UUID, name: String?)] = []
    private var isAtNeighbour = false
    private lazy var at = id
    /// Connected to only to hear their name, and let go of.
    private(set) var askedOnes: [UUID] = []
    private(set) var leftOnes: [UUID] = []

    /// What iOS is asked to connect to, and what it has connected to, only to hear its name.
    private var asks: Set<UUID> = []
    /// Heard in this search: iOS keeps nobody else to connect to.
    private var seen: Set<UUID> = []
    private var met: Set<UUID> = []

    var hearsNames: Bool { !isDark }
    /// Set: with the screen on, the name comes so long after the sensor was first heard.
    var secondPacket: TimeInterval?

    func ask(_ id: UUID, delay: TimeInterval) {
        askedOnes.append(id)
        guard seen.contains(id) else { return }
        if refuses(delay) { return work.append((false, { [self] in delegate?.parted(id) })) }
        asks.insert(id)
        if delay > 0, losesDelays { return }
        hearAsked(id, after: delay)
    }

    private func hearAsked(_ id: UUID, after delay: TimeInterval = 0) {
        atCall(of: id, after: delay) { [self] in
            guard asks.contains(id), id != self.id || isNear, state == .on else { return }
            asks.remove(id)
            met.insert(id)
            delegate?.met(id, name: nil)
            let name = id == self.id ? saysItIs : neighbours.first { $0.id == id }?.name
            if let name { delegate?.met(id, name: name) }
        }
    }

    func leave(_ id: UUID) {
        guard asks.remove(id) != nil || met.remove(id) != nil else { return }
        met.remove(id)
        leftOnes.append(id)
    }

    /// iOS learns the name of the one it is connected to only now.
    func saysItsName(_ name: String, at id: UUID) { delegate?.met(id, name: name) }

    /// The Libre app on this iPhone holds the link: found within the call.
    var isHeld = false

    /// The other phone lets go of it: it is there for whoever looks or waits.
    func letGo() {
        isNear = true
        if isSearching { search(for: address) }
        if asks.contains(id) { hearAsked(id) }
        near()
    }

    func search(for name: String) {
        isSearching = true
        searches += 1
        seen = []
        if isHeld { return delegate!.saw(id, name: address) }
        let search = searches
        for other in neighbours {
            atCall(of: other.id) { [self] in
                guard isSearching, searches == search else { return }
                seen.insert(other.id)
                delegate?.saw(other.id, name: nil)
                // its second packet
                if !isDark, let name = other.name { delegate?.saw(other.id, name: name) }
            }
        }
        guard isNear, name == address else { return }
        atCall(of: id) { [self] in
            guard isSearching, searches == search, isNear else { return }
            isKnown = true
            seen.insert(id)
            guard let secondPacket else {
                delegate?.saw(id, name: isDark ? nil : address)
                return
            }
            delegate?.saw(id, name: nil)
            _ = clock.later(secondPacket) { [self] in delegate?.saw(id, name: address) }
        }
    }

    func stopSearch() { isSearching = false }

    func drop() {
        isPending = false
        guard isConnected else { return }
        isConnected = false
        drops += 1
        work.removeAll(where: \.isLink)
    }

    /// iOS ended the app: nothing that was asked of it is left.
    func appEnded() {
        drop()
        stopSearch()
        asks = []
        met = []
        work.removeAll()
    }

    /// The link breaks from the sensor's side.
    func leave(itself: Bool = true) {
        isConnected = false
        work.removeAll(where: \.isLink)
        link { [self] in delegate?.lost(itself ? "CBErrorDomain 7" : "CBErrorDomain 6", bySensor: itself) }
    }

    func bluetooth(_ state: RadioState) {
        self.state = state
        if state != .on {
            isConnected = false
            isPending = false
            asks = []
            met = []
            work.removeAll()
        }
        delegate?.radioChanged()
    }

    func listen(_ channel: SensorChannel) {
        listening.append(channel)
        link { [self] in delegate?.done(channel, error: nil) }
        if channel == .status, let started = isAtNeighbour ? neighboursStarted : started {
            link { [self] in status(Int((clock.now - started) / 60) - 1) }
        }
    }

    func write(_ data: Data, _ channel: SensorChannel) {
        if channel == .control {
            link { [self] in delegate?.done(channel, error: controlFails ? "CBATTErrorDomain 128" : nil) }
            if let cipher, let frame = try? DataFrame.parse(data), let plain = try? cipher.decrypt(frame, kind: .kind0)
            {
                asked.append(plain)
            }
            return
        }
        link { [self] in
            delegate?.done(channel, error: nil)
            switch channel {
            case .certificate: certificateIn += data.dropFirst(2)
            case .challenge: challengeIn += data.dropFirst(2)
            case .command: command(data[data.startIndex])
            default: break
            }
        }
    }

    // MARK: its side of the handshake

    private func say(_ code: UInt8, _ message: Data = Data(), on channel: SensorChannel = .certificate) {
        let command = message.isEmpty ? Data([code]) : Data([code, UInt8(message.count)])
        link { [self] in delegate?.received(command, .command) }
        for (index, at) in stride(from: 0, to: message.count, by: 19).enumerated() {
            let part = Data([UInt8(index)]) + message[at..<min(at + 19, message.count)]
            link { [self] in delegate?.received(part, channel) }
        }
    }

    private func command(_ code: UInt8) {
        if dropsAt == code { return leave(itself: !isWeak) }
        if isMute, code == 0x08 { return }
        switch code {
        case 0x02: certificateIn = Data()
        case 0x03:
            fullPairings += 1
            if pairsOnce == .hangsUpAtTheStart, kept != nil { return leave() }
            if let refusesWith { return say(refusesWith) }
            if certificateIn == credential.certificate.raw { say(0x04) } else { leave() }
        case 0x09:
            var raw = Data([1]) + Data(count: 10) + own.publicKey.x963Representation
            raw += try! signer.signature(for: raw).rawRepresentation
            say(0x0a, raw)
            certificateIn = Data()
        case 0x0e:
            phonePoint = Data(certificateIn.prefix(65))
            ephemeral = P256.KeyAgreement.PrivateKey()
            let ze = try! ephemeral.sharedSecretFromKeyAgreement(with: .init(x963Representation: phonePoint))
            let zs = try! own.sharedSecretFromKeyAgreement(with: appKey.publicKey)
            var hash = SHA256()
            hash.update(data: Data([0, 0, 0, 1]))
            ze.withUnsafeBytes { hash.update(bufferPointer: $0) }
            zs.withUnsafeBytes { hash.update(bufferPointer: $0) }
            trying = Data(hash.finalize().prefix(16))
            say(0x0f, ephemeral.publicKey.x963Representation)
        case 0x11:
            if phonePoint.isEmpty { trying = kept ?? Data(count: 16) }
            r1 = Data((0..<16).map { _ in UInt8.random(in: 0...255) })
            nonce = Data(1...7)
            challengeIn = Data()
            say(0x08, r1 + nonce, on: .challenge)
        case 0x08:
            if !phonePoint.isEmpty, goodbyes > 0 {
                goodbyes -= 1
                return leave()
            }
            if phonePoint.isEmpty, shortGoodbyes > 0 {
                shortGoodbyes -= 1
                return leave()
            }
            if pairsOnce == .refusesThePIN, !phonePoint.isEmpty, kept != nil { return leave() }
            let aes = AESCCM.commonCryptoBlockEncrypt(key: trying)
            guard !isTaken, !isAtNeighbour || neighboursSayYes,
                let plain = try? AESCCM.decrypt(
                    nonce: nonce, ciphertext: Data(challengeIn.prefix(36)),
                    tag: Data(challengeIn.dropFirst(36).prefix(4)),
                    aes: aes), Data(plain.suffix(4)) == pin
            else { return leave() }
            if !phonePoint.isEmpty { kept = trying }
            phonePoint = Data()
            if dropsAfterYes {
                dropsAfterYes = false
                return leave(itself: !isWeak)
            }
            let secret = Data(0x10..<0x20)
            let iv = Data(0x30..<0x38)
            cipher = try! DataPlaneCrypto(kEnc: secret, ivEnc: iv)
            sequence = 0
            let answerNonce = Data(11...17)
            let (sealed, tag) = try! AESCCM.encrypt(
                nonce: answerNonce, plaintext: Data(plain[16..<32]) + r1 + secret + iv, tagLength: 4, aes: aes)
            say(0x08, sealed + tag + answerNonce, on: .challenge)
        default: break
        }
    }

    // MARK: its data

    func send(_ plain: Data, _ kind: DataPlanePacketKind, _ channel: SensorChannel) {
        guard let cipher else { return }
        sequence += 1
        let raw = try! cipher.encrypt(plaintext: plain, sequence: sequence, kind: kind).raw
        guard channel == .glucose else {
            delegate?.received(raw, channel)
            return
        }
        delegate?.received(Data(raw.prefix(15)), channel)
        delegate?.received(Data(raw.dropFirst(15)), channel)
    }

    func status(_ minute: Int, state: UInt8 = 4) {
        send(words(minute, 0, 0) + Data([0, state]) + words(minute) + Data(count: 2), .kind2, .status)
    }

    func glucose(_ minute: Int, _ mgdl: Int, rate: Int = 50, old: (Int, Int) = (0, 0)) {
        send(
            words(minute, mgdl, rate, 0, 0, old.0, old.1) + Data([0]) + words(mgdl, old.1) + Data(count: 10), .kind3,
            .glucose)
    }

    func history(_ first: Int, _ values: [Int]) {
        send(words(first) + values.reduce(Data()) { $0 + words($1) }, .kind4, .history)
    }

    func minute(_ minute: Int, _ mgdl: Int) {
        send(words(minute, 0, 0, 0, 0, mgdl, 0), .kind5, .minutes)
    }

    func words(_ all: Int...) -> Data { all.reduce(Data()) { $0 + Data([UInt8($1 & 0xff), UInt8($1 >> 8 & 0xff)]) } }
}

/// Clocks and waits a test moves by hand.
final class HandClock {
    var now: TimeInterval = 1_800_000_000
    var running: TimeInterval = 5_000
    private var waits: [(at: TimeInterval, id: Int, work: @MainActor () -> Void)] = []
    private var ids = 0
    /// What goes on by itself after a wait: the radio.
    var settle: () -> Void = {}

    /// It runs on while the app thinks: no two looks at it say the same, and hardly ever a whole number of seconds is left.
    var clock: SensorClock {
        SensorClock(
            now: { self.now },
            running: {
                self.running += 0.001
                return self.running
            })
    }

    func later(_ seconds: TimeInterval, _ work: @escaping @MainActor () -> Void) -> @MainActor () -> Void {
        ids += 1
        let id = ids
        waits.append((running + seconds, id, work))
        return { self.waits.removeAll { $0.id == id } }
    }

    func pass(_ seconds: TimeInterval) {
        let end = running + seconds
        var left = 5_000
        while let next = waits.filter({ $0.at <= end }).min(by: { ($0.at, $0.id) < ($1.at, $1.id) }) {
            left -= 1
            if left < 0 {
                Issue.record("a wait that never ends")
                break
            }
            waits.removeAll { $0.id == next.id }
            now += max(0, next.at - running)
            running = max(running, next.at)
            next.work()
            settle()
        }
        // the looks at it may have taken it past the end: it never goes back
        now += max(0, end - running)
        running = max(running, end)
    }

    /// iOS lets the app sleep: the time goes on and nothing runs.
    func sleep(_ seconds: TimeInterval) {
        now += seconds
        running += seconds
        waits = waits.map { ($0.at + seconds, $0.id, $0.work) }
    }
}

final class MemoryStore: SecretStore {
    var values: [String: Data] = [:]
    var isLocked = false
    func read(_ name: String) throws -> Data? {
        if isLocked { throw KeychainError(status: errSecInteractionNotAllowed) }
        return values[name]
    }
    func write(_ data: Data, _ name: String) throws { values[name] = data }
    func remove(_ name: String) throws { values[name] = nil }
}
