// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

// What is known of the insulin pens, in the words of Android's rules (Kotlin/sharing PenFacts.kt writes the same names). Times are epoch s.

/// One dose of a pen; `key` names it to the rules.
nonisolated struct PenDose: Codable, Hashable, Identifiable, Sendable {
    var key: String
    var t: Int64
    var units: Double
    var primed = false
    /// It came with this read, into an injection that was logged before.
    var isNew = false
    /// The pen marked it incomplete: it counts with the units the pen reports.
    var incomplete = false
    var id: String { key }
}

/// An entry that was typed by hand; `by`: where.
nonisolated struct PenTyped: Codable, Hashable, Identifiable, Sendable {
    var id: String
    var units: Double
    var t: Int64
    var by = Treatment.Origin.phone
}

/// One injection: never the sum of several.
nonisolated struct PenInjection: Codable, Hashable, Identifiable, Sendable {
    var id: String
    var kind: Treatment.Kind
    var units: Double
    var t: Int64
    var primed: Double = 0
    var doses: [PenDose] = []
    var replaced: PenTyped?
    /// It was in the log already, with these units.
    var before: Double?

    var injected: [PenDose] { doses.filter { !$0.primed } }
}

/// *Priming or injected?*, or, `same`, *Same injection?*
nonisolated struct PenQuestion: Codable, Hashable, Identifiable, Sendable {
    var id: String
    var serial: String
    var pen: String
    var kind: Treatment.Kind
    var same: Bool
    /// Its doses as they were shown: a question that changed since isn't answered.
    var keys: [String]
    var doses: [PenDose]
    var units: Double
    var t: Int64
    var candidates: [PenTyped] = []
    var asked: Int64 = 0
}

nonisolated enum PenAnswer: Hashable, Sendable {
    /// These doses, by their key, were priming; the others were injected.
    case primed(Set<String>)
    /// The pen's injection is this typed entry; nil = another injection.
    case same(String?)
}

/// What a scan brought.
nonisolated struct PenRead: Codable, Hashable, Sendable {
    enum End: String, Codable, Sendable {
        case read
        /// Gone before it said what it is.
        case lost
        /// A pen that stopped answering. Nothing of a part is used.
        case brokeOff
        case notAPen
    }
    var end: End
    var pen: Pen?
    /// The first time this iPhone reads it; `isKnown`: the log has injections of it already.
    var isFirst = false
    var isKnown = false
    /// Doses from before it was read the first time: left out.
    var older = 0
    /// A model nobody has tried: it is compared with its display first.
    var needsCheck = false
    var notUsable = false
    /// Newest first: what this read brings into the log.
    var injections: [PenInjection] = []
    var questions: [PenQuestion] = []
    /// Small doses that an injection may still follow.
    var waiting: [PenDose] = []
    /// The pen's clock was set: `held` waits in its doses.
    var clockChanged = false
    var held: [PenDose] = []
    /// The injection just before a pen's first read.
    var offer: PenInjection?
    var last: PenInjection?
    /// An injection of the read is older than three days: the oldest one's time.
    var oldest: Int64?

    /// Nobody knows its insulin yet: the person says it, and before that nothing of it is logged.
    var isNew: Bool { isFirst && !isKnown }
}

nonisolated struct Pen: Codable, Hashable, Identifiable, Sendable {
    enum Check: String, Codable, Sendable { case none, ok, failed }
    struct Review: Codable, Hashable, Sendable {
        var at: Int64
        var since: Int64
        var entries: Int
        var keys: [String]
    }
    var serial: String
    var name: String
    var model: String
    var kind: Treatment.Kind
    var since: Int64
    var lastScan: Int64
    var older = 0
    var untested = false
    /// Of an untested one: whether it matched its display.
    var check = Check.none
    /// Of one to be checked: the dose its display should show, and when it was read.
    var shows: PenDose?
    var readAt: Int64?
    var look: String?
    /// The last read that logged an injection older than three days.
    var review: Review?
    var id: String { serial }

    var picture: PenLook { PenCatalog.look(of: look) }
}

nonisolated struct PensNow: Codable, Hashable, Sendable {
    var pens: [Pen] = []
    var questions: [PenQuestion] = []
    /// Then small doses that wait will be asked about.
    var wake: Int64?
}

nonisolated struct PenSession: Codable, Hashable, Identifiable, Sendable {
    enum Status: String, Codable, Sendable {
        case logged = "Logged"
        case merged = "Merged"
        case corrected = "Corrected"
        case priming = "Priming"
        case waiting = "Waiting"
        case review = "Review"
        case notLogged = "NotLogged"
        case before = "Before"
        case ignored = "Ignored"
    }
    var serial: String
    var t: Int64
    var units: Double
    var primed: Double
    var status: Status
    var entry: String?
    var question: String?
    var mergedFrom: Double?
    var doses: [PenDose] = []
    /// Held back after the pen's clock changed: the logged injection they belong to.
    var joins: PenTyped?
    var id: String { (doses.first?.key ?? "") + status.rawValue }
}

/// A pen's entry of the log; `version` = its `u`.
nonisolated struct PenEntry: Codable, Hashable, Identifiable, Sendable {
    var id: String
    var pen: String
    var kind: Treatment.Kind
    var units: Double
    var primed: Double
    var t: Int64
    var note: String
    var doses: [PenDose]
    var version: Int64
    var replacedUnits: Double?
    var replacedAt: Int64?
}

/// The pens' record as it is now, and the entries that changed: written at once or not at all.
nonisolated struct PenChanges: Codable, Sendable {
    var ledger: String
    var entries: [Treatment]
}

/// *Automatic detection* (contracts/settings `pens.*`), kept in `live/pens.json`.
nonisolated struct PenSettings: Codable, Equatable, Sendable {
    var primeBelow = SettingsSpec.penPrimeBelow.default
    var cluster = SettingsSpec.penCluster.default
    var primeBefore = SettingsSpec.penPrimeBefore.default
    var pending = SettingsSpec.penPending.default
    var match = SettingsSpec.penMatch.default
    var matchUnits = SettingsSpec.penMatchUnits.default
    var matchShare = SettingsSpec.penMatchShare.default
    var offer = SettingsSpec.penOffer.default
}

/// Why no pen can be read here now.
nonisolated enum PenBlock: Equatable, Sendable {
    case noNfc
    /// The glucose is someone else's: their insulin goes into their log, from their phone.
    case notYours
    /// Your other phone has the log, and reads the pen.
    case otherPhone
    /// Your site has it.
    case site
    /// No glucose comes from anywhere yet, so there is no log.
    case noSource
    /// This build is without Android's rules.
    case noLogic
}

nonisolated enum PenTrouble: Error, Equatable, Sendable {
    /// The log or a pen's record changed while this was open: nothing was written.
    case changed
    case notStored, notAllowed
}

/// How a scan ended that brought nothing.
nonisolated enum PenScanEnd: Error, Equatable, Sendable {
    /// The person closed iOS's sheet: nothing to say.
    case closed
    case timedOut, brokeOff, notAPen, noNfc, notAllowed, other
}

/// What the person chose on the read's page.
nonisolated struct PenChoices: Equatable, Sendable {
    /// A new pen's insulin; nil = not said yet, and nothing of it can be logged.
    var kind: Treatment.Kind?
    var takesOffer = false
    /// By the question's id; one that isn't here waits on home.
    var answers: [String: PenAnswer] = [:]
    /// The small doses that wait, when one of them was an injection: which were priming.
    var waiting: Set<String>?
    /// The meal's carbs, in the same write as the doses: both are in the log then, or neither.
    var carbs: Carbs?

    struct Carbs: Equatable, Sendable {
        var grams: Double
        /// The injection's time.
        var t: Int64
    }
}
