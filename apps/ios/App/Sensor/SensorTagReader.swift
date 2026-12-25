// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@preconcurrency import CoreNFC
import Foundation
import SukraraSensor

/// iOS's scan sheet, for one sensor. A tap that breaks off goes on with the next one while the sheet is open.
final class SensorTagReader: NSObject {
    enum End: Error {
        case closed, timedOut, notAllowed, noRadio, other
    }

    private static let tries = 8
    private let log: (String) -> Void
    private var session: NFCTagReaderSession?
    private var sheet: ScanSheet<End>?
    private var work: ((Data, @escaping TagCommand) async throws -> ScanResult)?
    private var broken = 0

    init(log: @escaping (String) -> Void) { self.log = log }

    static var isAvailable: Bool {
        #if DEBUG && targetEnvironment(simulator)
            if SimulatedSensor.isThere { return true }
        #endif
        return NFCTagReaderSession.readingAvailable
    }

    /// Opens the sheet and does `work` with the sensor held to the phone: its NFC id, and what sends it a command.
    func scan(_ work: @escaping (Data, @escaping TagCommand) async throws -> ScanResult) async -> Result<
        ScanResult, End
    > {
        #if DEBUG && targetEnvironment(simulator)
            if SimulatedSensor.isThere {
                do { return .success(try await work(Data(), SimulatedSensor.command)) } catch {
                    return .failure(.other)
                }
            }
        #endif
        guard sheet == nil else { return .failure(.other) }
        guard let session = NFCTagReaderSession(pollingOption: .iso15693, delegate: self, queue: .main) else {
            log("scan: iOS gives no NFC session")
            return .failure(.notAllowed)
        }
        self.work = work
        self.session = session
        broken = 0
        session.alertMessage = String(localized: "Hold the top of the iPhone to the sensor.")
        let result = await withCheckedContinuation { done in
            sheet = ScanSheet { done.resume(returning: $0) }
            session.begin()
        }
        sheet = nil
        self.session = nil
        self.work = nil
        return result
    }

    private func read(_ tag: NFCTag, in session: NFCTagReaderSession) async {
        guard let sheet else { return }
        sheet.touched()
        guard case .iso15693(let sensor) = tag else { return again("not a sensor's kind of tag") }
        do {
            try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, any Error>) in
                session.connect(to: tag) { error in
                    if let error { c.resume(throwing: error) } else { c.resume() }
                }
            }
            let result: ScanResult
            if let refusal = Libre3Scan.refusal(maker: sensor.icManufacturerCode) {
                log("scan: a tag of maker \(String(format: "%02X", sensor.icManufacturerCode))")
                result = refusal
            } else if let work {
                result = try await work(sensor.identifier) { try await Self.command($0, $1, sensor) }
            } else {
                return
            }
            switch result {
            case .paired(_, let isNew):
                // not that it is read: the first reading is still to come
                session.alertMessage =
                    isNew
                    ? String(localized: "Started. It warms up now.")
                    : String(localized: "Done. The first reading takes a minute or two.")
                session.invalidate()
            case .needsAccount:
                session.alertMessage = String(localized: "Sensor found.")
                session.invalidate()
            default: session.invalidate(errorMessage: String(localized: "Sukrara can't read this one."))
            }
            sheet.answered(result)
        } catch {
            again((error as NSError).name)
        }
    }

    /// The phone moved: the sheet stays open and the next touch starts over. Nothing on the sensor is lost by that.
    private func again(_ why: String) {
        broken += 1
        log("scan: broke off, \(why)")
        guard let session, let sheet, sheet.broke() else { return }
        guard broken < Self.tries else {
            session.invalidate(errorMessage: String(localized: "The sensor didn't answer."))
            return sheet.gaveUp(.other)
        }
        session.alertMessage = String(localized: "Hold still a little longer.")
        session.restartPolling()
    }

    /// One command, again when only the radio failed.
    private static func command(_ code: UInt8, _ parameters: Data, _ sensor: any NFCISO15693Tag) async throws -> Data {
        // a sensor is started once: whether it did is read afresh at the next touch
        let isStart = code == 0xa0
        for _ in 0..<(isStart ? 0 : 3) {
            do {
                return try await once(code, parameters, sensor)
            } catch let error as NFCReaderError
                where error.code == .readerTransceiveErrorTagResponseError
                || error.code == .readerTransceiveErrorRetryExceeded
            { continue }
        }
        return try await once(code, parameters, sensor)
    }

    private static func once(_ code: UInt8, _ parameters: Data, _ sensor: any NFCISO15693Tag) async throws -> Data {
        try await withCheckedThrowingContinuation { c in
            // iOS adds the maker's code itself
            sensor.customCommand(
                requestFlags: .highDataRate, customCommandCode: Int(code), customRequestParameters: parameters
            ) { (answer: Data, error: (any Error)?) in
                if let error { c.resume(throwing: error) } else { c.resume(returning: answer) }
            }
        }
    }
}

extension SensorTagReader: @preconcurrency NFCTagReaderSessionDelegate {
    func tagReaderSessionDidBecomeActive(_ session: NFCTagReaderSession) { log("scan: iOS's sheet is open") }

    func tagReaderSession(_ session: NFCTagReaderSession, didDetect tags: [NFCTag]) {
        guard session === self.session else { return }
        guard let tag = tags.first, tags.count == 1 else { return again("\(tags.count) tags at once") }
        Task { await read(tag, in: session) }
    }

    func tagReaderSession(_ session: NFCTagReaderSession, didInvalidateWithError error: any Error) {
        // ours, after a result
        guard session === self.session, let sheet, !sheet.isOver else { return }
        log("scan: ended by iOS, \((error as NSError).name)")
        switch (error as? NFCReaderError)?.code {
        case .readerSessionInvalidationErrorUserCanceled: sheet.closed(.closed)
        case .readerSessionInvalidationErrorSessionTimeout: sheet.closed(.timedOut)
        case .readerErrorSecurityViolation: sheet.closed(.notAllowed)
        case .readerErrorRadioDisabled, .readerErrorUnsupportedFeature: sheet.closed(.noRadio)
        default: sheet.closed(.other)
        }
    }
}

extension NSError {
    /// NFC's errors by name: what a log is read for.
    fileprivate var name: String {
        guard domain == NFCReaderError.errorDomain else { return "\(domain) \(code)" }
        let name: String? =
            switch NFCReaderError.Code(rawValue: code) {
            case .readerErrorUnsupportedFeature: "NFC not supported"
            case .readerErrorSecurityViolation: "not allowed, the entitlement is missing"
            case .readerErrorRadioDisabled: "NFC is off"
            case .readerTransceiveErrorTagConnectionLost: "the sensor went out of reach"
            case .readerTransceiveErrorRetryExceeded: "too many retries"
            case .readerTransceiveErrorTagResponseError: "the sensor answered with an error"
            case .readerTransceiveErrorTagNotConnected: "not connected"
            case .readerTransceiveErrorSessionInvalidated: "the sheet was closed"
            case .readerSessionInvalidationErrorUserCanceled: "closed by the person"
            case .readerSessionInvalidationErrorSessionTimeout: "nothing was scanned in time"
            case .readerSessionInvalidationErrorSessionTerminatedUnexpectedly: "ended unexpectedly"
            case .readerSessionInvalidationErrorSystemIsBusy: "NFC is busy"
            default: nil
            }
        return "\(name ?? "NFC error") (\(code))"
    }
}
