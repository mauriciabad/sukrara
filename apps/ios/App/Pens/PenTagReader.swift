// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@preconcurrency import CoreNFC
import Foundation
import Synchronization
import os

/// iOS's sheet to scan an insulin pen: a tag of ISO 7816 (NFC Forum Type 4) whose application stands in Info.plist, the only ones iOS shows an app.
/// The sheet stays open while the pen is lifted and put back, up to iOS's minute; nothing of a read that broke off is used.
final class PenTagReader: NSObject, PenScanning {
    private static let tries = 6
    private let log = Logger(subsystem: "app.mauri.sukrara", category: "pens")
    private var session: NFCTagReaderSession?
    private var read: (@Sendable (any PenLine) -> PenRead)?
    private var done: ((Result<PenRead, PenScanEnd>) -> Void)?
    private var broken = 0

    static var isAvailable: Bool {
        #if DEBUG && targetEnvironment(simulator)
            true
        #else
            NFCTagReaderSession.readingAvailable
        #endif
    }

    func scan(_ read: @escaping @Sendable (any PenLine) -> PenRead) async -> Result<PenRead, PenScanEnd> {
        guard done == nil else { return .failure(.other) }
        guard NFCTagReaderSession.readingAvailable else { return .failure(.noNfc) }
        guard let session = NFCTagReaderSession(pollingOption: .iso14443, delegate: self, queue: .main) else {
            return .failure(.notAllowed)
        }
        self.session = session
        self.read = read
        broken = 0
        session.alertMessage = String(
            localized: .pens("Hold the end of your pen, where the dose shows, to the top of the iPhone."))
        return await withCheckedContinuation { answer in
            done = { answer.resume(returning: $0) }
            session.begin()
        }
    }

    private func end(_ result: Result<PenRead, PenScanEnd>) {
        let done = done
        (self.done, session, read) = (nil, nil, nil)
        done?(result)
    }

    private func touched(_ tag: NFCTag, in session: NFCTagReaderSession) async {
        guard case .iso7816(let pen) = tag, let read else { return again(.notAPen) }
        do {
            try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, any Error>) in
                session.connect(to: tag) { if let error = $0 { c.resume(throwing: error) } else { c.resume() } }
            }
        } catch { return again(.brokeOff) }
        let line = NFCPenLine(pen) { [weak self] share in
            Task { @MainActor in self?.came(share) }
        }
        // it waits for each answer of the pen: never on the main thread
        let result = await withCheckedContinuation { c in
            DispatchQueue.global(qos: .userInitiated).async { c.resume(returning: read(line)) }
        }
        guard session === self.session else { return }
        switch result.end {
        case .read:
            session.alertMessage = String(localized: .pens("Pen read."))
            session.invalidate()
            end(.success(result))
        case .notAPen: again(.notAPen)
        case .lost, .brokeOff: again(.brokeOff)
        }
    }

    private func came(_ share: Double) {
        session?.alertMessage = String(
            localized: .pens("Reading your pen, hold still: \(share.formatted(.percent.precision(.fractionLength(0))))")
        )
    }

    /// The sheet goes on, and the next touch starts over.
    private func again(_ why: PenScanEnd) {
        broken += 1
        log.info("pen scan: \(String(describing: why), privacy: .public), \(self.broken)")
        guard let session else { return }
        guard broken < Self.tries else {
            session.invalidate(
                errorMessage: String(
                    localized: why == .notAPen
                        ? .pens("This isn't a pen Sukrara can read.") : .pens("The pen didn't answer.")))
            return end(.failure(why))
        }
        session.alertMessage = String(
            localized: why == .notAPen
                ? .pens("This isn't a pen Sukrara can read.")
                : .pens("The pen moved away. Hold it there a little longer."))
        session.restartPolling()
    }
}

extension PenTagReader: @preconcurrency NFCTagReaderSessionDelegate {
    func tagReaderSessionDidBecomeActive(_ session: NFCTagReaderSession) {}

    func tagReaderSession(_ session: NFCTagReaderSession, didDetect tags: [NFCTag]) {
        guard session === self.session, let tag = tags.first else { return }
        Task { await touched(tag, in: session) }
    }

    func tagReaderSession(_ session: NFCTagReaderSession, didInvalidateWithError error: any Error) {
        guard session === self.session else { return }
        let code = (error as? NFCReaderError)?.code
        log.info("pen scan: ended by iOS, \(code?.rawValue ?? -1)")
        let isTouched = broken > 0
        switch code {
        case .readerSessionInvalidationErrorUserCanceled: end(.failure(.closed))
        case .readerSessionInvalidationErrorSessionTimeout: end(.failure(isTouched ? .brokeOff : .timedOut))
        case .readerErrorSecurityViolation: end(.failure(.notAllowed))
        case .readerErrorRadioDisabled, .readerErrorUnsupportedFeature: end(.failure(.noNfc))
        default: end(.failure(.other))
        }
    }
}

/// One touch of the pen. Asked from the thread that reads, which waits for iOS's answer.
private nonisolated final class NFCPenLine: PenLine, @unchecked Sendable {
    /// A pen may take 3 s for an answer.
    private static let patience: TimeInterval = 5
    private let pen: any NFCISO7816Tag
    private let tell: @Sendable (Double) -> Void
    private var told = 0.0

    init(_ pen: any NFCISO7816Tag, telling tell: @escaping @Sendable (Double) -> Void) {
        self.pen = pen
        self.tell = tell
    }

    func send(_ command: String) -> String? {
        guard let bytes = Data(hexDigits: command), let apdu = NFCISO7816APDU(data: bytes) else { return nil }
        let answer = Mutex<String?>(nil)
        let came = DispatchSemaphore(value: 0)
        pen.sendCommand(apdu: apdu) { data, sw1, sw2, error in
            if error == nil {
                answer.withLock { $0 = (data + [sw1, sw2]).map { String(format: "%02X", $0) }.joined() }
            }
            came.signal()
        }
        guard came.wait(timeout: .now() + Self.patience) == .success else { return nil }
        return answer.withLock { $0 }
    }

    func answered() { tell(0) }

    func came(_ share: Double) {
        // the sheet's words, not each of 45 parts
        guard share - told >= 0.1 || share >= 1 else { return }
        told = share
        tell(share)
    }
}

nonisolated extension Data {
    init?(hexDigits text: String) {
        let digits = text.compactMap(\.hexDigitValue)
        guard digits.count == text.count, digits.count.isMultiple(of: 2) else { return nil }
        self.init(stride(from: 0, to: digits.count, by: 2).map { UInt8(digits[$0] * 16 + digits[$0 + 1]) })
    }
}
