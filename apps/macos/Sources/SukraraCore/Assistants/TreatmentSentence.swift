// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What a sentence said (`TreatmentSentence.read`).
public struct Said: Equatable, Sendable {
    /// What was understood, in the order it was said, at most one per kind: a form sets these kinds, and leaves the others
    /// as they are.
    public var treatments: [SaidTreatment]
    /// nil: every word was explained and nothing is odd. Only then may a sentence ever be logged without the person
    /// seeing the form.
    public var unclear: Unclear?
    /// It is about what was there before (*no, eran 9*, *quita la rápida*). A treatment without a time keeps the one the
    /// form has.
    public var corrects = false
    /// The kinds the form empties first: *no, 18 de lenta* over 18 of rapid takes the rapid away.
    public var removes: Set<Treatment.Kind> = []
}

public struct SaidTreatment: Equatable, Sendable {
    /// Rapid, long or carbs.
    public var kind: Treatment.Kind
    /// Units to 0.1 or whole grams, within the treatment form's limits.
    public var amount: Double
    /// When it happened, as the form holds it: `.ago` or `.at`; nil = not said, so now.
    public var time: TreatmentForm.When.Pick?
    /// Not what this person usually logs: to be looked at.
    public var odd: OddAmount?

    public init(kind: Treatment.Kind, amount: Double, time: TreatmentForm.When.Pick? = nil, odd: OddAmount? = nil) {
        self.kind = kind
        self.amount = amount
        self.time = time
        self.odd = odd
    }
}

public enum OddAmount: String, CaseIterable, Sendable {
    case far
    case otherInsulin = "other_insulin"
}

/// Why a sentence isn't clear as a whole, and the `words` of it that this is about (empty: all of it).
public struct Unclear: Equatable, Sendable {
    public var why: Why
    public var words = ""
}

/// Raw value: its texts in contracts/assistants/sentences/texts.json.
public enum Why: String, CaseIterable, Sendable {
    case nothing, question, denied, plan, correction, kind
    case noAmount = "no_amount"
    case foodWeight = "food_weight"
    case each, twice
    case sameAmount = "same_amount"
    case limit, time, unknown, odd
}

/// The amounts this person logged in the last 30 days, in any order; empty = not known.
public struct UsualAmounts: Equatable, Sendable {
    public var rapid: [Double], long: [Double], carbs: [Double]

    public init(rapid: [Double] = [], long: [Double] = [], carbs: [Double] = []) {
        self.rapid = rapid
        self.long = long
        self.carbs = carbs
    }
}

/// What a person said (*me he puesto 9 y 16 de lenta*) → treatments, by the rules of contracts/assistants (README).
/// Android and Windows run the same in Kotlin. A sentence is written as letters, one a word (*TN&NoL*); each amount is
/// paired with its kind (*Tn&j*); only a row that has one of the listed shapes is clear.
public enum TreatmentSentence {
    /// The languages it reads: the one the recogniser listened in, not the app's.
    public static let languages: Set<String> = ["es", "ca", "en"]

    private static let maxLength = 400
    private static let readers = [
        "es": SentenceWords(SentenceRules.es), "ca": SentenceWords(SentenceRules.ca),
        "en": SentenceWords(SentenceRules.en),
    ]

    /// `language`: one of `languages`, with a region or not (`es-ES`). `before`: what the form holds or was logged last,
    /// which *no, eran 9* corrects; without it there is nothing to correct.
    public static func read(
        _ text: String, language: String, now: Date = .now, zone: TimeZone = .current,
        usual: UsualAmounts = UsualAmounts(), before: [SaidTreatment] = []
    ) -> Said {
        let code = String(language.lowercased().prefix { $0 != "-" && $0 != "_" })
        guard let reader = readers[code], text.utf16.count <= maxLength else {
            return Said(treatments: [], unclear: Unclear(why: .unknown))
        }
        var reading = SentenceReading(tokens: reader.tokens(text), said: text, now: now, zone: zone, usual: usual)
        return reading.result(before)
    }
}

/// A letter of the row: a word of the sentence, or an amount with what it is of.
private struct Thing: Hashable {
    let letter: Character
    /// The token of its number, else of its word.
    let at: Int
    var kind: Treatment.Kind?

    /// `j` insulin, `h` carbs, `u` units of no kind, `n` a number alone.
    var isAmount: Bool { "jhun".contains(letter) }
}

/// The cheapest ways to pair the amounts and the kinds of the rest of a sentence: what all of them have, what any has.
private struct Way {
    var cost = 0
    var sure: Set<Thing> = []
    var maybe: Set<Thing> = []
    var row: [Thing] = []
}

private enum Shapes {
    static let pairs = SentenceRules.pairs.map { ($0, SentencePattern($0.pattern)) }
    static let told = SentencePattern("(?:\(SentenceRules.told))$")
    static let fixes = SentenceRules.fixes.map { SentencePattern("(?:\($0))$") }
    static let vetoes = SentenceRules.vetoes.map { ($0, SentencePattern($0.pattern)) }
}

private func text(_ row: some Sequence<Thing>) -> String { String(row.map(\.letter)) }
private func text(_ tokens: some Sequence<SentenceToken>) -> String { String(tokens.map(\.letter)) }

private func has(_ text: String, _ letters: String) -> Bool { text.contains { letters.contains($0) } }

private struct SentenceReading {
    /// Amounts in a clear sentence: three, and those a correction puts right.
    private static let mostAmounts = 6

    let tokens: [SentenceToken]
    let said: String
    let now: Date
    let zone: TimeZone
    let usual: UsualAmounts
    var unclear: Unclear?

    mutating func result(_ form: [SaidTreatment]) -> Said {
        // *6 unidades, lantus, 18*: a comma is no proof of what belongs together
        let way = pair(breath: 0)
        let row = way.sure == way.maybe ? Self.withoutCommas(way.row) : []
        guard !row.isEmpty, row.count(where: \.isAmount) <= Self.mostAmounts,
            var out = fixed(row, form) ?? told(row, form) ?? fixedInside(row, form)
        else { return guessed(pair(breath: 1), form) }
        if out.treatments.contains(where: { $0.odd != nil }) { unclear(.odd) }
        out.unclear = unclear
        return out
    }

    private mutating func unclear(_ why: Why, _ words: some Sequence<Int> = []) {
        if unclear == nil { unclear = Unclear(why: why, words: own(words)) }
    }

    // MARK: Pairing

    /// From the end to the start: at each word every pair that fits, or the word itself. An amount or a kind that stays
    /// alone costs, so *18 lenta 4 rápida* has one cheapest way; *6 unidades lantus 18 unidades* has two, and asks.
    private func pair(breath: Int) -> Way {
        let letters = text(tokens)
        var ways = [Way](repeating: Way(), count: tokens.count + 1)
        for i in tokens.indices.reversed() {
            var best: Way?
            for (p, pattern) in Shapes.pairs {
                guard let words = pattern.find(letters, from: i, here: true)?.range else { continue }
                let number = words.first { tokens[$0].letter == "N" }
                let thing = Thing(
                    letter: Character(p.letter), at: number ?? words.upperBound - 1,
                    kind: Treatment.Kind(rawValue: p.kind))
                // *la lenta me la he puesto a las 8, 18*: what else stands in it goes first
                let inside = words.filter { $0 != thing.at && "AKWxTPmr".contains(tokens[$0].letter) }
                var w = ways[words.upperBound]
                w.cost += p.cost == 1 ? breath : p.cost
                w.row = inside.map { Thing(letter: tokens[$0].letter, at: $0) } + [thing] + w.row
                if number != nil {
                    w.sure.insert(thing)
                    w.maybe.insert(thing)
                }
                if best == nil || w.cost < best!.cost {
                    best = w
                } else if w.cost == best!.cost {
                    best!.sure.formIntersection(w.sure)
                    best!.maybe.formUnion(w.maybe)
                }
            }
            if best == nil {
                best = ways[i + 1]
                best!.row.insert(Thing(letter: tokens[i].letter, at: i), at: 0)
            }
            ways[i] = best!
        }
        return ways[0]
    }

    /// A comma between two amounts is an *and*, one behind a *no* makes it *no, …*; any other is a breath.
    private static func withoutCommas(_ row: [Thing]) -> [Thing] {
        row.indices.compactMap { i in
            guard row[i].letter == "," else { return row[i] }
            let last = i > 0 ? row[i - 1] : nil
            if last?.letter == "z" { return row[i] }
            let next = i + 1 < row.count && row[i + 1].isAmount
            return next && (last?.isAmount == true || last?.letter == "m") ? Thing(letter: "&", at: row[i].at) : nil
        }
    }

    // MARK: Told

    /// The whole row tells treatments; nil = it doesn't.
    private mutating func told(_ row: [Thing], _ form: [SaidTreatment]) -> Said? {
        guard Shapes.told.find(text(row), here: true) != nil else { return nil }
        let times = times(row)
        let things = row.filter(\.isAmount)
        // without a kind it is rapid only when all the rest is sure; before bed it is more likely the long-acting
        let nameless = things.filter { $0.kind == nil }
        var out: [SaidTreatment] = []
        for rapid: Treatment.Kind? in nameless.isEmpty || has(text(row), "B") ? [nil] : [.rapid, nil] {
            out = []
            for t in things {
                if let kind = t.kind ?? rapid, let said = treatment(t, kind, times[t], form) { out.append(said) }
            }
            out = once(out)
            if out.count == things.count { break }
            if !nameless.isEmpty { unclear(.kind, nameless.map(\.at)) }
        }
        // *y 5 de rápida*, *otras 5*, *2 de corrección*: on top of what is there
        let adds = has(text(row), "mr") || row.first { !"V=".contains($0.letter) }?.letter == "&"
        let there = Set(form.map(\.kind))
        if adds, out.contains(where: { there.contains($0.kind) }) {
            unclear(.twice)
            out.removeAll { there.contains($0.kind) }
        }
        // the form holds this very amount of the other insulin
        let insulin = out.filter { $0.kind != .carbs }
        if insulin.count == 1,
            form.contains(where: { $0.kind != .carbs && $0.kind != insulin[0].kind && $0.amount == insulin[0].amount })
        {
            unclear(.sameAmount)
        }
        return Said(treatments: out)
    }

    /// Of two amounts of one kind neither.
    private mutating func once(_ said: [SaidTreatment]) -> [SaidTreatment] {
        let out = said.filter { t in said.count(where: { $0.kind == t.kind }) == 1 }
        if out.count < said.count { unclear(.twice) }
        return out
    }

    /// One time for a verb and all its amounts, or one for each. A verb without one has that of the verb before when it
    /// stood in front: *a las 2 he comido 45 y me he puesto 6*.
    private mutating func times(_ row: [Thing]) -> [Thing: SentenceToken] {
        var out: [Thing: SentenceToken] = [:]
        var starts = [0]
        for verb in row.indices where "TPED".contains(row[verb].letter) {
            let from = (row[..<verb].lastIndex { !"xAKWB".contains($0.letter) } ?? -1) + 1
            // *6 a las 2 he comido 45*: which of them at two?
            if from > 0, row[from - 1].isAmount, let time = row[from..<verb].first(where: { "AK".contains($0.letter) })
            {
                unclear(.time, [time.at])
            }
            starts.append(from)
        }
        var inFront: SentenceToken?
        var isOpen = false
        for (from, to) in zip(starts, starts.dropFirst() + [row.count]) {
            let all = row[from..<to].filter { $0.isAmount || "AK".contains($0.letter) }
            let things = all.filter(\.isAmount), times = all.filter { !$0.isAmount }.map { tokens[$0.at] }
            let twos = stride(from: 0, to: all.count, by: 2).map { all[$0..<min($0 + 2, all.count)] }
            if things.isEmpty || times.isEmpty {
                inFront = times.last ?? inFront
                for t in things { out[t] = inFront }
                isOpen = isOpen || !things.isEmpty && inFront == nil
            } else if times.count == 1 && !(all[0].isAmount && all[all.count - 1].isAmount) {
                for t in things { out[t] = times[0] }
                inFront = all[0].isAmount ? nil : times[0]
                // *me he puesto 6 y he comido 45 gramos hace una hora*: the six as well?
                if all[0].isAmount && isOpen && times[0].value != 0 { unclear(.time, [all[all.count - 1].at]) }
            } else if times.count == things.count, twos.allSatisfy({ $0.first!.isAmount != $0.last!.isAmount }) {
                for (t, time) in zip(things, times) { out[t] = time }
            } else {
                unclear(.time, all.filter { !$0.isAmount }.map(\.at))
            }
        }
        return out
    }

    // MARK: Fixes

    /// The whole row corrects the form, or takes something out of it; nil = it doesn't. When nobody can tell what it
    /// corrects, nothing changes.
    private mutating func fixed(_ row: [Thing], _ form: [SaidTreatment]) -> Said? {
        let text = text(row)
        for pattern in Shapes.fixes {
            guard let m = pattern.find(text, here: true) else { continue }
            func things(_ group: String) -> [Thing] { m.group(group).map { Array(row[$0]) } ?? [] }
            let new = things("new").filter { $0.letter != "&" }
            let lead = String(text.prefix(m.group("new")?.lowerBound ?? 0))
            if form.isEmpty && !new.isEmpty && !has(lead, "zs!cb") { continue }
            let out =
                new.isEmpty
                ? removed(things("gone").first, all: has(text, "a"), things("rest"), form)
                : changed(things("old").first, new, lead, form)
            let changed = out.map { $0.removes.union($0.treatments.map(\.kind)) } ?? []
            // the same amount stays in another place of the form: was that the one meant?
            let stay = form.filter { !changed.contains($0.kind) }.map(\.amount)
            if let out, !out.treatments.contains(where: { stay.contains($0.amount) }) { return out }
            unclear(.correction)
            // nothing there to correct
            let named = form.isEmpty ? new.filter { $0.isAmount && $0.kind != nil } : []
            return Said(treatments: named.compactMap { treatment($0, $0.kind!, nil, form) }, corrects: true)
        }
        return nil
    }

    /// The one amount of the form that `t` names, by its kind, its unit or its amount.
    private func entry(_ t: Thing, _ form: [SaidTreatment]) -> SaidTreatment? {
        let all = form.filter { f in
            (t.kind == nil || t.kind == f.kind) && !("uI".contains(t.letter) && f.kind == .carbs)
                && (!t.isAmount || f.amount == amount(t))
        }
        return all.count == 1 ? all[0] : nil
    }

    /// `new` takes the place of `old`; if that isn't said, of what is there of its kind, or the only thing it can be.
    private mutating func changed(_ old: Thing?, _ new: [Thing], _ lead: String, _ form: [SaidTreatment]) -> Said? {
        let insulin = form.filter { $0.kind != .carbs }
        // *no, 4 de rápida y 18 de lenta*: both are said, nothing is inferred
        let isBoth = !insulin.isEmpty && Set(new.map(\.kind)).isSuperset(of: [.rapid, .long])
        var out = Said(treatments: [], corrects: true)
        for t in new {
            var was = old.map { entry($0, form) } ?? form.first { $0.kind == t.kind }
            if was == nil && old == nil && !isBoth {
                // *I actually took 6*, *correction, 20 units*: another one? *No era lenta*: is it or isn't it?
                if new.count > 1 || has(lead, t.kind == nil ? "rTP" : "TP") { return nil }
                if t.kind != nil && (lead.contains("zb") || lead.contains("z=")) { return nil }
                // of another kind: the same amount, or a *no* and only the other insulin there
                let same = form.filter { t.isAmount && $0.amount == amount(t) }
                let isOnly = !t.isAmount || form.count == 1 && t.kind != .carbs && has(lead, "z!cbr")
                let may = t.letter == "n" ? form : t.letter == "u" || same.isEmpty && isOnly ? insulin : same
                was = may.count == 1 ? may[0] : nil
            }
            guard let kind = t.kind ?? was?.kind, was != nil || isBoth, t.letter != "u" || kind != .carbs,
                let said = t.isAmount ? treatment(t, kind, nil, form) : treatment(kind, was!.amount, most: most(kind))
            else { return nil }
            if let was, was.kind != kind {
                // *cambia 18 por 20 de lenta*: one thing at a time; insulin is never carbs of another amount
                let isOne = said.amount == was.amount || old == nil && kind != .carbs && was.kind != .carbs
                if !isOne || form.contains(where: { $0.kind == kind }) { return nil }
                out.removes.insert(was.kind)
            }
            out.treatments.append(said)
        }
        let isSame = out.treatments.allSatisfy { t in form.contains { $0.kind == t.kind && $0.amount == t.amount } }
        return isSame || Set(out.treatments.map(\.kind)).count < new.count ? nil : out
    }

    /// *Quita la rápida*, *borra los 9*, *quita todo*, and what comes instead: *y pon 18 de lenta*.
    private mutating func removed(_ gone: Thing?, all: Bool, _ rest: [Thing], _ form: [SaidTreatment]) -> Said? {
        let one = gone.map { entry($0, form) } ?? (form.count == 1 ? form[0] : nil)
        let kinds = Set(all ? form.map(\.kind) : [one?.kind].compactMap { $0 })
        if kinds.isEmpty { return nil }
        if rest.isEmpty { return Said(treatments: [], corrects: true, removes: kinds) }
        guard rest.allSatisfy({ !$0.isAmount || $0.kind != nil }),
            let next = told(rest, form.filter { !kinds.contains($0.kind) })
        else { return nil }
        return Said(
            treatments: next.treatments, corrects: true, removes: kinds.subtracting(next.treatments.map(\.kind)))
    }

    /// *10, no, perdón, 12*: the second amount takes the first one's place.
    private mutating func fixedInside(_ row: [Thing], _ form: [SaidTreatment]) -> Said? {
        guard let no = row.firstIndex(where: { "zs!".contains($0.letter) }), row[..<no].count(where: \.isAmount) == 1,
            row[no].letter != "z" || no + 1 < row.count && ",s!".contains(row[no + 1].letter),
            let first = told(Array(row[..<no]), form), first.treatments.count == 1,
            let second = fixed(Array(row[no...]), first.treatments), unclear == nil, second.removes.isEmpty
        else { return nil }
        var out = Said(treatments: second.treatments)
        for i in out.treatments.indices { out.treatments[i].time = first.treatments[0].time }
        return out
    }

    // MARK: Not clear

    /// What was understood all the same: the amounts that name their kind. The rest is asked about.
    private mutating func guessed(_ way: Way, _ form: [SaidTreatment]) -> Said {
        let letters = text(tokens)
        func find(_ of: String) -> [Int] { tokens.indices.filter { of.contains(tokens[$0].letter) } }
        unclear = nil
        var leaves = ""
        for (veto, pattern) in Shapes.vetoes {
            guard let m = pattern.find(letters) else { continue }
            unclear(Why(rawValue: veto.why)!, m.range)
            if leaves.isEmpty { leaves = veto.leaves }
        }
        let named = way.sure.filter { $0.kind != nil }.sorted { $0.at < $1.at }
        let open = Set(way.maybe.filter { !"kl".contains($0.letter) }.map(\.at)).subtracting(named.map(\.at))
        if !open.isEmpty { unclear(.kind, open.sorted()) }
        let alone = way.row.filter { "RLCIGQU".contains($0.letter) }
        if has(letters, "?") { unclear(.unknown, find("?")) }
        if !alone.isEmpty { unclear(.noAmount, alone.map(\.at)) }
        // *ayer a las 3*: not today's three
        let times = has(letters, "Y") ? [:] : times(way.row)
        // a number without its kind and an insulin without its number: whose is whose?
        let isCrossed = !open.isEmpty && has(text(alone), "RLI")
        let out = once(
            named.filter { leaves != "all" && ($0.kind == .carbs ? leaves != "carbs" : !isCrossed) }
                .compactMap { treatment($0, $0.kind!, times[$0], form) })
        if has(letters, "X") { unclear(.unknown, find("X")) }
        unclear(out.isEmpty ? .nothing : .unknown, tokens.indices)
        return Said(treatments: out, unclear: unclear)
    }

    // MARK: Amounts

    private func amount(_ t: Thing) -> Double {
        let isRation = t.letter == "h" && tokens[max(0, t.at - 2)...].prefix(4).contains { $0.letter == "Q" }
        return tokens[t.at].value * (isRation ? 10 : 1)
    }

    private mutating func treatment(
        _ t: Thing, _ kind: Treatment.Kind, _ time: SentenceToken?, _ form: [SaidTreatment]
    ) -> SaidTreatment? {
        guard var said = treatment(kind, amount(t), most: t.kind == nil ? SentenceRules.oddBareInsulin : most(kind))
        else {
            unclear(.limit, [t.at])
            return nil
        }
        // not a rapid dose of theirs, their usual long one, or the one that is there: which insulin?
        if t.kind == nil, kind == .rapid, !form.contains(where: { $0.kind == .rapid }),
            said.odd != nil || usually(usual.long, said.amount, least: 1) > usually(usual.rapid, said.amount, least: 1)
                || form.contains(where: { $0.kind == .long && $0.amount == said.amount })
        {
            unclear(.kind, [t.at])
            return nil
        }
        said.time = time.flatMap { self.time($0) }
        return said
    }

    /// What nobody is likely to take at once.
    private func most(_ kind: Treatment.Kind) -> Double {
        kind == .rapid ? SentenceRules.oddRapid : kind == .long ? SentenceRules.oddLong : SentenceRules.oddCarbs
    }

    /// As the form rounds and limits it; nil = not possible.
    private func treatment(_ kind: Treatment.Kind, _ value: Double, most: Double) -> SaidTreatment? {
        let amount = kind == .carbs ? (value + 0.5).rounded(.down) : (value * 10 + 0.5).rounded(.down) / 10
        guard amount > 0, value <= (kind == .carbs ? SentenceRules.carbs : SentenceRules.insulin) else { return nil }
        let much = amount > most && usually(usualOf(kind), amount) == 0
        return SaidTreatment(kind: kind, amount: amount, odd: odd(kind, amount) ?? (much ? .far : nil))
    }

    private func usualOf(_ kind: Treatment.Kind) -> [Double] {
        kind == .long ? usual.long : kind == .carbs ? usual.carbs : usual.rapid
    }

    /// How many of the amounts they logged are about this one; under three nobody knows.
    private func usually(_ known: [Double], _ amount: Double, least: Double = 0) -> Int {
        let near = known.count { abs($0 - amount) <= max(least, $0 * SentenceRules.oddUsualSame) }
        return Double(known.count) < SentenceRules.oddUsualNeeds ? 0 : near
    }

    private func odd(_ kind: Treatment.Kind, _ amount: Double) -> OddAmount? {
        let known = usualOf(kind)
        let more = kind == .carbs ? SentenceRules.oddUsualCarbsMore : SentenceRules.oddUsualRapidMore
        let isTheirs = known.contains {
            kind == .long
                ? abs($0 - amount) <= max(SentenceRules.oddUsualLongMore, $0 * SentenceRules.oddUsualLongShare)
                : amount <= max($0 * SentenceRules.oddUsualTimes, $0 + more)
        }
        if isTheirs { return nil }
        if usually(kind == .long ? usual.rapid : kind == .rapid ? usual.long : [], amount) > 0 { return .otherInsulin }
        return Double(known.count) >= SentenceRules.oddUsualNeeds ? .far : nil
    }

    // MARK: Times

    private mutating func time(_ t: SentenceToken) -> TreatmentForm.When.Pick? {
        let half = 720
        guard t.value.isFinite, t.letter == "K" || t.value <= SentenceRules.minutesAgo else {
            unclear(.time)
            return nil
        }
        let value = Int(t.value)
        if t.letter == "A" { return value > 0 ? .ago(value) : nil }
        func floorMod(_ a: Int, _ b: Int) -> Int { ((a % b) + b) % b }
        // both halves of the day unless it says which one; the latest that has been
        let hour = floorMod(value, half)
        let minutes: [Int] =
            switch t.part {
            case "am": [hour]
            case "morning": [value < half ? hour : hour + half]
            case "pm": [hour + half]
            case "night": hour < 300 ? [hour] : hour < 420 ? [] : [hour + half]
            case "noon": [hour < half / 2 ? hour + half : hour]
            case "24": [value]
            default: value >= half + 60 ? [value % (2 * half)] : [hour, hour + half]
            }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let c = calendar.dateComponents([.hour, .minute], from: now)
        let present = c.hour! * 60 + c.minute!
        let ago = minutes.map { floorMod(present - $0, 2 * half) }.min() ?? 2 * half
        guard Double(ago) <= 60 * (minutes.count > 1 ? SentenceRules.clockHours : SentenceRules.clockHoursNamed) else {
            unclear(.time)
            return nil
        }
        let today = TreatmentForm.Day(now, zone: zone)
        return .at(ago > present ? today.adding(-1, zone: zone) : today, minute: floorMod(present - ago, 2 * half))
    }

    /// Words as the person wrote them, accents too.
    private func own(_ words: some Sequence<Int>) -> String {
        var written: [String: String] = [:]
        for w in said.split(whereSeparator: \.isWhitespace) {
            let word = w.trimmingCharacters(in: .alphanumerics.inverted)
            written[SentenceWords.plain(word).replacingOccurrences(of: ",", with: ".")] = word
        }
        var out: [String] = []
        for w in words.flatMap({ tokens[$0].text.split(separator: " ") }) where w != "@" && w != "," {
            let word = String(w.drop { $0 == "#" })
            // *diez-y-seis* and *_5* are the rules' own spelling
            let plain = word.replacingOccurrences(of: "-", with: " ").replacingOccurrences(of: "_", with: ".")
            out.append(written[word] ?? plain)
        }
        return out.joined(separator: " ")
    }
}
