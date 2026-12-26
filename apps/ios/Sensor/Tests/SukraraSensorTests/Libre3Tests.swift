// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import RoundWhiteDiscKit
import SukraraCore
import SukraraShare
import Testing

@testable import SukraraSensor

private let contracts = URL(filePath: #filePath).appending(path: "../../../../../../contracts").standardized

/// The same bytes as on Android (contracts/sensor/traces/libre3.txt, `Libre3DriverTest`) give the same.
@Suite struct ValueTests {
    static let traces: [String: Data] = {
        let text = try! String(contentsOf: contracts.appending(path: "sensor/traces/libre3.txt"), encoding: .utf8)
        return Dictionary(
            uniqueKeysWithValues: text.split(separator: "\n").filter { !$0.hasPrefix("#") }.map {
                let parts = $0.split(separator: " ")
                return (String(parts[0]), Data(hex: String(parts[1]))!)
            })
    }()

    private func value(_ name: String) throws -> Libre3Value {
        let packet = try #require(Self.traces[name])
        return Libre3Value(capped: packet.word(2), uncapped: packet.word(15))
    }

    @Test(arguments: ["lo", "lo-unflagged"]) func lo(name: String) throws { #expect(try value(name) == .lo) }

    @Test(arguments: ["hi", "hi-over", "hi-unflagged"]) func hi(name: String) throws {
        // shown as 401, and told in the sensor's own number (Android's `Libre3GlucoseTest`)
        #expect(try value(name) == .hi(["hi": 450, "hi-over": 401, "hi-unflagged": 450][name]!))
        #expect(try value(name).mgdl == 401)
    }

    @Test(arguments: ["too-hot", "too-cold", "dq-low", "flag-contradicts", "no-range"])
    func noValue(name: String) throws { #expect(try value(name).mgdl == nil) }

    @Test func numbers() {
        #expect(Libre3Value(capped: 120, uncapped: 121) == .number(121))
        #expect(Libre3Value(capped: 120, uncapped: 0) == .number(120))
        #expect(Libre3Value(capped: 10, uncapped: 0).mgdl == nil)
        #expect(Libre3Value(word: 120) == .number(120))
        #expect(Libre3Value(word: 0x8078).mgdl == nil)
        #expect(Libre3Value(word: 0).mgdl == nil)
    }

    /// NIST SP 800-38C, example 1: a 7-byte nonce and a 4-byte tag, the handshake's sizes.
    @Test func cipher() throws {
        let aes = AESCCM.commonCryptoBlockEncrypt(key: Data(0x40...0x4f))
        let (sealed, tag) = try AESCCM.encrypt(
            nonce: Data(0x10...0x16), plaintext: Data(0x20...0x23), aad: Data(0...7), tagLength: 4, aes: aes)
        #expect((sealed + tag).hex == "7162015b4dac255d")
    }
}

extension ScanResult {
    /// Nil: not paired.
    fileprivate var isNew: Bool? { if case .paired(_, let isNew) = self { isNew } else { nil } }
}

/// Android's `Libre3NfcTest`: the same answers, read the same.
@Suite struct ScanTests {
    static let account = "01234567-89ab-cdef-0123-456789abcdef"
    static let running = Data(hex: "00A500010001000000C04E1E0D0101040C043036385A4D524631382F97")!
    static let paired = Data(hex: "00A500111DB71932189A948F6E9F0A7562A2FA")!

    private func scan(
        account: String? = account, state: UInt8 = 4, now: TimeInterval = 1_651_900_000,
        _ answers: @escaping (UInt8, Data) -> Data
    ) async throws -> (ScanResult, sent: [(UInt8, Data)], log: [String]) {
        var log: [String] = []
        var sent: [(UInt8, Data)] = []
        var info = Self.running
        info[17] = state
        let scan = Libre3Scan(account: account, clock: SensorClock(now: { now }, running: { 0 })) { log.append($0) }
        let result = try await scan.run { code, parameters in
            if code == 0xa1 { return info }
            sent.append((code, parameters))
            return answers(code, parameters)
        }
        return (result, sent, log)
    }

    @Test func takeover() async throws {
        let (result, sent, log) = try await scan { _, _ in Self.paired }
        guard case .paired(let pairing, isNew: false) = result else { return #expect(Bool(false), "\(result)") }
        #expect(pairing.serial == "068ZMRF18")
        #expect(pairing.address == "183219B71D11")
        #expect(pairing.pin == Data(hex: "9A948F6E"))
        #expect(pairing.start == 1_651_837_599)
        #expect(pairing.warmup == 60 && pairing.wear == 20_160)
        #expect(pairing.key == nil)
        // for LibreView: what the sensor told before it, whoever read it then has
        #expect(pairing.scanned == 1_651_900_000)
        #expect(sent.map(\.0) == [0xa8])
        // now − 1 and the receiver id of contracts/sensor/libreview-auth.json
        let body = sent[0].1
        #expect(body.word(0) | body.word(2) << 16 == 1_651_899_999)
        #expect(body.word(4) | body.word(6) << 16 == 3_078_366_504)
        #expect(!log.joined().contains("068ZMRF18") && !log.joined().contains("9a948f6e"))
        #expect(!log.joined().contains("183219B71D11") && !log.joined().contains("3078366504"))
    }

    @Test func commandBytes() {
        #expect(
            NFCActivationCommand.customRequestParameters(timeSeconds: 8, receiverID: 12).hex == "080000000c0000006320")
        #expect(
            NFCActivationCommand.customRequestParameters(timeSeconds: 0x6286_428c, receiverID: 0x1f41_6d8d).hex
                == "8c4286628d6d411fbc93")
    }

    /// The newer Libre app makes the number its own way: tried in the same tap.
    @Test func theOtherForm() async throws {
        var tries = 0
        let (result, sent, _) = try await scan { _, _ in
            tries += 1
            return tries == 1 ? Data([0xa5, 0x01, 0xb1]) : Self.paired
        }
        #expect(sent.count == 2)
        #expect(sent[0].1.dropFirst(4).prefix(4) != sent[1].1.dropFirst(4).prefix(4))
        #expect(result.isNew == false)
    }

    @Test func refusals() async throws {
        #expect(try await scan { _, _ in Data([0x00, 0xa5, 0x01, 0xb1]) }.0 == .otherAccount)
        #expect(try await scan { _, _ in Data([0xa5, 0x01, 0xb0]) }.0 == .ended)
        #expect(try await scan { _, _ in Data([0xa5, 0x01, 0xb7]) }.0 == .failed)
        #expect(try await scan { _, _ in Data([0x00]) }.0 == .failed)
        let ended = try await scan(state: 6) { _, _ in Self.paired }
        #expect(ended.0 == .ended && ended.sent.isEmpty)
        #expect(Libre3Scan.refusal(maker: 0x07) == .libre2)
        #expect(Libre3Scan.refusal(maker: 0x04) == .notASensor)
        #expect(Libre3Scan.refusal(maker: 0x7a) == nil)
    }

    /// Without an account nothing is sent: a scan that changes something must be worth it.
    @Test func withoutAnAccount() async throws {
        let running = try await scan(account: nil) { _, _ in Self.paired }
        #expect(running.0 == .needsAccount(isNew: false) && running.sent.isEmpty)
        let new = try await scan(account: nil, state: 1) { _, _ in Self.paired }
        #expect(new.0 == .needsAccount(isNew: true) && new.sent.isEmpty)
    }

    @Test func aNewSensorIsStarted() async throws {
        let (result, sent, _) = try await scan(state: 1, now: 1_651_837_600) { _, _ in Self.paired }
        #expect(sent.map(\.0) == [0xa0])
        #expect(result.isNew == true)
    }

    @Test func aStartThatCantBeIsNotKnown() async throws {
        let (result, _, _) = try await scan(now: 1_800_000_000) { _, _ in Self.paired }
        guard case .paired(let pairing, _) = result else { return #expect(Bool(false)) }
        #expect(pairing.start == 0)
    }
}

@Suite struct SignInTests {
    struct Fake: LibreLinkUpHTTP {
        let answers: [String: (Int, String)]
        func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String]) {
            guard let answer = answers[request.url!.host()!] else { throw URLError(.notConnectedToInternet) }
            return (answer.0, Data(answer.1.utf8), [:])
        }
    }

    private func signIn(_ answers: [String: (Int, String)]) async -> (Result<String, LibreViewSignIn.Failure>, String) {
        var log = ""
        let result = await LibreViewSignIn(http: Fake(answers: answers)) { log += $0 + "\n" }
            .signIn(email: "someone@example.com", password: "a secret")
        return (result, log)
    }

    /// contracts/sensor/libreview-auth.json, as Android reads it.
    @Test func answers() async throws {
        struct File: Decodable {
            struct Case: Decodable {
                struct Expect: Decodable {
                    let kind: String
                    let accountId: String?
                    let receiverId: UInt32?
                }
                let name: String
                let expect: Expect
            }
            let cases: [Case]
        }
        let data = try Data(contentsOf: contracts.appending(path: "sensor/libreview-auth.json"))
        let file = try JSONDecoder().decode(File.self, from: data)
        let raw = try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])["cases"] as! [[String: Any]]
        for (test, json) in zip(file.cases, raw) {
            let body = String(decoding: try JSONSerialization.data(withJSONObject: json["body"]!), as: UTF8.self)
            let (result, log) = await signIn(["api.libreview.io": (200, body)])
            switch test.expect.kind {
            case "account":
                let id = try result.get()
                #expect(id == test.expect.accountId)
                #expect(ReceiverIds.forStart(account: id).map(\.id) == [test.expect.receiverId])
                #expect(!log.contains(id))
            case "redirect": #expect(result == .failure(.offline), "goes to the region, which this test hasn't")
            case "badCredentials": #expect(result == .failure(.wrongPassword))
            case "acceptTerms": #expect(result == .failure(.terms))
            default: #expect(result == .failure(.other), "\(test.name)")
            }
            #expect(!log.contains("someone") && !log.contains("secret"))
        }
    }

    @Test func anotherRegion() async throws {
        let id = ScanTests.account
        let (result, _) = await signIn([
            "api.libreview.io": (200, #"{"status":0,"data":{"redirect":true,"region":"eu"}}"#),
            "api-eu.libreview.io": (
                200, #"{"status":0,"data":{"user":{"id":"\#(id)"},"authTicket":{"token":"t","expires":1900000000}}}"#
            ),
        ])
        #expect(result == .success(id))
    }
}

@Suite struct FileTests {
    @Test func theLogKeepsItsSizeAndCountsRepeats() throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: "sensor-tests-\(UUID())")
        defer { try? FileManager.default.removeItem(at: folder) }
        let log = SensorLog(folder: folder, limit: 2_000)
        for i in 0..<200 { log.add("line \(i)") }
        #expect(log.text.utf8.count < 4_100)
        #expect(log.tail(1).first?.hasSuffix("line 199") == true)
        for _ in 0..<50 { log.add("the same") }
        log.add("another")
        #expect(
            log.tail(3).map { $0.split(separator: " ", maxSplits: 1).last! } == [
                "the same", "(the last line 49 more times)", "another",
            ])
        let again = SensorLog(folder: folder, limit: 2_000)
        again.add("after a restart")
        #expect(again.text.contains("another") && again.text.contains("after a restart"))
    }

    @Test func onlyTheKnownCredentialIsTaken() async {
        let folder = FileManager.default.temporaryDirectory.appending(path: "sensor-tests-\(UUID())")
        let credential = AppCredential(folder: folder, fetch: { _ in Data("something else".utf8) }) { _ in }
        await #expect(throws: AppCredential.Failure.self) { try await credential.load() }
        #expect(credential.saved() == nil)
    }
}
