// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore

// Its part of the door, for the screens `model.doors.pens`: the states they show are stored in `PensDoor`, what a person can do is a function of
// `PensAsks`. Its words: `Text(.pens("…"))`, `String(localized: .pens("…"))`, English and Spanish in Texts/Pens.xcstrings.

/// Insulin pens by NFC: what the screens see.
@Observable
final class PensDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any PensAsks)?
    #if DEBUG
        /// Who answers in a made-up scene, kept here since nobody else does.
        @ObservationIgnored var script: (any PensAsks)?
    #endif

    var pens: [Pen] = []
    /// What the pens still ask, the oldest first.
    var questions: [PenQuestion] = []
    var settings = PenSettings()
    /// nil = a pen can be read.
    var block: PenBlock? = .noSource
    /// A control, a shortcut or a card of home asked for a scan: home opens it.
    var asksToRead = false

    /// From a control or a shortcut: where no pen can be read, Sukrara just opens.
    func readIfPossible() { if block == nil { asksToRead = true } }

    /// The newest read of any pen.
    var lastScan: Int64? { pens.filter { $0.check != .failed }.map(\.lastScan).max() }

    #if DEBUG
        func show(_ scene: DebugScene) { PenScript.show(scene, self) }
    #endif
}

/// What a person can ask of it. A read stays open, and changes nothing, until it is saved or dropped.
protocol PensAsks: AnyObject {
    func scan(by scanner: any PenScanning) async -> Result<PenRead, PenScanEnd>
    /// *It matches*: the untested pen's display shows what was read.
    func matches(_ pen: Pen) async -> PenRead
    /// *It doesn't*: nothing of that pen is logged from here on.
    func doesNotMatch(_ pen: Pen) async -> PenTrouble?
    /// What a new pen has in it: the page's read again, as it is with that insulin; nil = the page is over.
    func choose(_ kind: Treatment.Kind, for pen: Pen) async -> PenRead?
    /// All of the open read, with what was chosen on its page, in one write.
    func save(_ choices: PenChoices) async -> PenTrouble?
    func drop()

    func answer(_ question: PenQuestion, _ answer: PenAnswer) async -> PenTrouble?
    func sessions(_ serial: String) async -> [PenSession]
    func entry(_ id: String) async -> PenEntry?
    func replaces(_ session: PenSession) async -> PenTyped?
    func log(_ session: PenSession, primed: Set<String>) async -> PenTrouble?
    func correct(_ entry: PenEntry, primed: Set<String>) async -> PenTrouble?

    func rename(_ serial: String, _ name: String) async -> PenTrouble?
    func set(_ serial: String, kind: Treatment.Kind) async -> PenTrouble?
    func set(_ serial: String, look: PenLook) async -> PenTrouble?
    func forget(_ serial: String) async -> PenTrouble?
    func checkAgain(_ serial: String) async -> PenTrouble?
    func undoBig(_ serial: String) async -> PenTrouble?
    func set(_ settings: PenSettings) async -> PenTrouble?
}

nonisolated extension LocalizedStringResource {
    static func pens(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Pens")
    }
}
