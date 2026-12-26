// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What a sentence said (`TreatmentSentence.read`).
public struct Said: Equatable, Sendable {
    /// What was said, in that order, at most one per kind: a form sets these kinds, and leaves the others as they are.
    public var treatments: [SaidTreatment] = []
    /// nil: the whole sentence is one of the commands. `.odd`: it is, and an amount deserves a second look. Anything
    /// else: it isn't, and nothing is to be filled in. A form is what it goes into, never what is stored.
    public var unclear: Unclear?
    /// It is about what was there before (*no, 9 unidades*, *quita la rápida*). A treatment without a time keeps the one
    /// the form has.
    public var corrects = false
    /// The kinds the form empties first: *no, 18 de lenta* over 18 of rapid takes the rapid away.
    public var removes: Set<Treatment.Kind> = []
}

public struct SaidTreatment: Equatable, Sendable {
    /// Rapid, long or carbs.
    public var kind: Treatment.Kind
    /// Units to 0.1 or whole grams, within the treatment form's limits.
    public var amount: Double
    /// When it happened, as the form holds it. `.now`: that was said (*ahora*, *acabo de*), whatever time the form has; nil: nothing
    /// was, so the form's time, or now.
    public var time: TreatmentForm.When.Pick?
    /// To be looked at, and why.
    public var odd: OddAmount?

    public init(kind: Treatment.Kind, amount: Double, time: TreatmentForm.When.Pick? = nil, odd: OddAmount? = nil) {
        self.kind = kind
        self.amount = amount
        self.time = time
        self.odd = odd
    }
}

/// Raw value: its text in contracts/assistants/sentences/texts.json.
public enum OddAmount: String, CaseIterable, Sendable {
    /// Not what this person usually logs, or what they take of the other insulin.
    case far
    case otherInsulin = "other_insulin"
    /// *9 unidades*, beside carbs or while it isn't known what they usually take of both insulins: the kind may be a word that wasn't
    /// heard. Or *it was 3*, which may have been a time.
    case kind
    /// *No, de lenta*: the amount is the one that was there.
    case amount
    /// *4:30*, which is how recognisers write *cuatro y media*.
    case half
    /// *4 hidratos*, or *no, 4*: grams, or raciones?
    case few
}

/// Why nothing was filled in, and the `words` nobody understood (only with `.unknown`).
public struct Unclear: Equatable, Sendable {
    public var why: Why
    public var words = ""
}

/// Raw value: its texts in contracts/assistants/sentences/texts.json. Of a sentence that can be read in several ways, none
/// of which will do, the first of these is said.
public enum Why: String, CaseIterable, Sendable {
    case twice, correction, limit, time
    case sameAmount = "same_amount"
    case noAmount = "no_amount"
    case kind, nothing, unknown, odd
}

/// The amounts this person logged in the last 30 days, in any order; empty = not known.
public struct UsualAmounts: Equatable, Sendable {
    public var rapid: [Double], long: [Double], carbs: [Double]
    /// false: on a pump, so an amount without its kind can't be the long-acting's.
    public var takesLong: Bool

    public init(rapid: [Double] = [], long: [Double] = [], carbs: [Double] = [], takesLong: Bool = true) {
        self.rapid = rapid
        self.long = long
        self.carbs = carbs
        self.takesLong = takesLong
    }
}
