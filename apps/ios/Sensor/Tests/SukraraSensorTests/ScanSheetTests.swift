// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import SukraraSensor

/// iOS's sheet and the sensor's answer end in any order.
@Suite struct ScanSheetTests {
    private enum End: Error { case closed, tooMany }

    private final class Scan {
        var said: [Result<ScanResult, End>] = []
        var waits: [@MainActor () -> Void] = []
        var sheet: ScanSheet<End>!
        init() {
            sheet = ScanSheet(later: { [unowned self] _, work in waits.append(work) }) { [unowned self] in
                said.append($0)
            }
        }
        var end: End? { if case .failure(let end) = said.first { end } else { nil } }
        var isPaired: Bool { if case .success(.paired) = said.first { true } else { false } }
    }

    private let paired = ScanResult.paired(FakeSensor().pairing, isNew: false)

    /// The person closes it, or its time is over, while the takeover's answer is on its way.
    @Test func closedBeforeTheAnswer() {
        let scan = Scan()
        scan.sheet.touched()
        scan.sheet.closed(.closed)
        #expect(scan.said.isEmpty)
        scan.sheet.answered(paired)
        #expect(scan.isPaired)
        scan.waits.forEach { $0() }
        #expect(scan.said.count == 1)
    }

    @Test func closedAndNoAnswer() {
        let scan = Scan()
        scan.sheet.touched()
        scan.sheet.closed(.closed)
        #expect(!scan.sheet.broke())
        #expect(scan.end == .closed && scan.said.count == 1)
    }

    @Test func closedAndNothingEverComes() {
        let scan = Scan()
        scan.sheet.touched()
        scan.sheet.closed(.closed)
        scan.waits.forEach { $0() }
        #expect(scan.end == .closed && scan.said.count == 1)
    }

    @Test func closedWithNothingHeldToIt() {
        let scan = Scan()
        scan.sheet.touched()
        #expect(scan.sheet.broke())
        scan.sheet.closed(.closed)
        #expect(scan.end == .closed && scan.waits.isEmpty)
    }

    /// iOS says that the sheet is gone also after we closed it ourselves.
    @Test func itsEndIsSaidOnce() {
        let scan = Scan()
        scan.sheet.touched()
        scan.sheet.answered(paired)
        scan.sheet.closed(.closed)
        scan.sheet.gaveUp(.tooMany)
        #expect(scan.said.count == 1 && scan.isPaired)
    }
}
