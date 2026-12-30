// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import RoundWhiteDiscKit

/// What a scan with the phone held to a sensor found (Android `Libre3Nfc.Result`).
public enum ScanResult: Equatable, Sendable {
    /// Sukrara's now. Whatever read it before is refused from here on.
    case paired(SensorPairing, isNew: Bool)
    /// Nothing was changed: the LibreView account is needed first.
    case needsAccount(isNew: Bool)
    /// Another account, or the newest Libre app, started it. Nothing was changed.
    case otherAccount
    case ended
    case libre2
    case notASensor
    /// A Lingo, or something newer than this code.
    case unsupported
    case failed
}

/// A new sensor didn't say clearly whether it has started: scan on, it is read afresh.
struct StartUnclear: Error {}

/// One ISO 15693 command of the sensor's maker: its code and parameters; the answer without the frame.
public typealias TagCommand = (_ code: UInt8, _ parameters: Data) async throws -> Data

/// The NFC half of starting or taking over a Libre 3 / 3 Plus: its patch info, then *activate* (A0, a new one) or *switch
/// receiver* (A8, a running one), whose answer is the address, the PIN and the start.
public struct Libre3Scan {
    /// The LibreView account's id, nil = not signed in.
    let account: String?
    let clock: SensorClock
    let log: (String) -> Void

    public init(account: String?, clock: SensorClock = .phone, log: @escaping (String) -> Void) {
        self.account = account
        self.clock = clock
        self.log = log
    }

    /// The tag's maker, before any command: 0x7A Abbott; 0x07 (TI) a Libre 1 or 2.
    public static func refusal(maker: Int) -> ScanResult? {
        switch maker {
        case 0x7a: nil
        case 0x07: .libre2
        default: .notASensor
        }
    }

    /// *Activate* and *switch receiver*: after one of them whoever read the sensor before may be out.
    public static func changesTheSensor(_ code: UInt8) -> Bool {
        [.activate, .switchReceiver].contains(NFCActivationCommandCode(rawValue: code))
    }

    /// Throws what `command` throws: the phone was moved, and the same tap may go on.
    public func run(_ command: TagCommand) async throws -> ScanResult {
        let answer = try await command(0xa1, Data())
        guard let info = try? Libre3NFCPatchInfo(raw: answer) else {
            log("scan: the patch info can't be read (\(answer.count) bytes)")
            return .unsupported
        }
        let state = Int(info.stateByte)
        log(
            "scan: sensor …\(info.serialNumber.suffix(3)), \(PatchState.name(state)), type \(info.productType), "
                + "generation \(info.generation), region \(info.region), security \(info.securityVersion), "
                + "firmware \(info.firmwareVersion), "
                + "warm-up \(info.warmupMinutes) min, wear \(info.wearDurationMinutes) min"  // duration-ok: a log line
        )
        guard info.productType != 9 else { return .unsupported }
        let isNew = state == PatchState.neverStarted
        if state > PatchState.expired { return .ended }
        guard let account else {
            log("scan: no LibreView account yet, nothing sent")
            return .needsAccount(isNew: isNew)
        }
        for candidate in isNew ? ReceiverIds.forStart(account: account) : ReceiverIds.forTakeover(account: account) {
            let now = clock.now()
            let answer = try await command(
                isNew ? NFCActivationCommandCode.activate.rawValue : NFCActivationCommandCode.switchReceiver.rawValue,
                NFCActivationCommand.customRequestParameters(
                    timeSeconds: UInt32(clamping: Int(now) - 1), receiverID: candidate.id))
            if let ok = try? Libre3NFCActivationResponse(raw: answer) {
                log("scan: \(isNew ? "started" : "taken over") (receiver id as the \(candidate.form) makes it)")
                return .paired(pairing(info, ok, now: now, isNew: isNew), isNew: isNew)
            }
            guard let code = Self.refusal(answer) else {
                log("scan: an answer of \(answer.count) bytes that can't be read")
                return .failed
            }
            log("scan: refused, \(Self.name(code)) (receiver id as the \(candidate.form) makes it)")
            // its yes to the first try may have been lost: the next touch reads what it is now
            if isNew, code != 0xb0, code != 0xb1 { throw StartUnclear() }
            guard code == 0xb1 else { return code == 0xb0 ? .ended : .failed }
        }
        return .otherAccount
    }

    /// `(00) A5 01 <code>`.
    static func refusal(_ answer: Data) -> UInt8? {
        let bytes = Array(answer.first == 0 ? answer.dropFirst() : answer)
        return bytes.count == 3 && bytes[0] == 0xa5 && bytes[1] == 1 ? bytes[2] : nil
    }

    static func name(_ code: UInt8) -> String {
        let name =
            switch code {
            case 0xb0: "it has ended"
            case 0xb1: "bound to another receiver id"
            default: "unknown reason"
            }
        return "\(name) (\(String(format: "%02X", code)))"
    }

    private func pairing(
        _ info: Libre3NFCPatchInfo, _ answer: Libre3NFCActivationResponse, now: TimeInterval, isNew: Bool
    ) -> SensorPairing {
        let raw = answer.activationTimeRaw.reversed().reduce(0) { $0 << 8 | Int($1) }
        let warmup = info.warmupMinutes > 0 ? Int(info.warmupMinutes) : 60
        let wear = info.wearDurationMinutes > 0 ? Int(info.wearDurationMinutes) : 14 * 24 * 60
        // a start that can't be: the sensor's own count will say it
        let could = (now - TimeInterval(wear * 60) - 86_400)...(now + 120)
        let start = could.contains(TimeInterval(raw)) ? TimeInterval(raw) : 0
        if start == 0 { log("scan: no start in the answer") }
        return SensorPairing(
            serial: info.serialNumber.trimmingCharacters(in: .controlCharacters),
            address: answer.bleAddressLittleEndian.reversed().map { String(format: "%02X", $0) }.joined(),
            pin: answer.blePIN, start: start, warmup: warmup, wear: wear,
            wait: FirstWait(since: now, tookOver: !isNew), scanned: now)
    }
}
