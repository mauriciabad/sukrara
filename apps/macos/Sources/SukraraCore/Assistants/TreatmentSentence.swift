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
/// Android and Windows run the same in Kotlin. A sentence is written as letters, one a word (*T N & N o L*), and laid out
/// with tiles: a word that no tile covers makes the whole unclear, never a guess.
public enum TreatmentSentence {
    /// The languages it reads: the one the recogniser listened in, not the app's.
    public static let languages: Set<String> = ["es", "ca", "en"]

    private static let maxLength = 400
    private static let es = SentenceReader(SentenceRules.es)
    private static let ca = SentenceReader(SentenceRules.ca)
    private static let en = SentenceReader(SentenceRules.en)

    /// `language`: one of `languages`, with a region or not (`es-ES`). `before`: what the form holds or was logged last,
    /// which *no, eran 9* corrects; without it there is nothing to correct.
    public static func read(
        _ text: String, language: String, now: Date = .now, zone: TimeZone = .current,
        usual: UsualAmounts = UsualAmounts(), before: [SaidTreatment] = []
    ) -> Said {
        let code = String(language.lowercased().prefix { $0 != "-" && $0 != "_" })
        guard let reader = ["es": es, "ca": ca, "en": en][code], text.utf16.count <= maxLength else {
            return Said(treatments: [], unclear: Unclear(why: .unknown))
        }
        var reading = SentenceReading(reader, text, now: now, zone: zone, usual: usual, before: before)
        return reading.result()
    }
}

/// A pattern of the rules, which Android's Kotlin reads the same way.
private struct Pattern: Sendable {
    struct Match {
        let range: NSRange
        let text: NSString
        let result: NSTextCheckingResult
        let pattern: String

        var end: Int { range.location + range.length }
        var string: String { text.substring(with: range) }

        /// The range of a named group; nil when this pattern has none, or it took no part.
        func group(_ name: String) -> NSRange? {
            guard pattern.contains("(?<\(name)>") else { return nil }
            let r = result.range(withName: name)
            return r.location == NSNotFound ? nil : r
        }

        func string(_ name: String) -> String? { group(name).map(text.substring(with:)) }
    }

    let pattern: String
    private let regex: NSRegularExpression

    init(_ pattern: String) {
        self.pattern = pattern
        // the rules are code: every pattern is compiled by the tests
        regex = try! NSRegularExpression(pattern: pattern)  // swiftlint:disable:this force_try
    }

    /// One that a whole text matches or not: with `here`.
    init(whole pattern: String) { self.init("(?:\(pattern))$") }

    /// The first match from `from` on, or only one that starts there (`here`); what stands around it counts.
    func find(_ text: NSString, from: Int = 0, here: Bool = false) -> Match? {
        var options: NSRegularExpression.MatchingOptions = [.withTransparentBounds, .withoutAnchoringBounds]
        if here { options.insert(.anchored) }
        let range = NSRange(location: from, length: text.length - from)
        return regex.firstMatch(in: text as String, options: options, range: range)
            .map { Match(range: $0.range, text: text, result: $0, pattern: pattern) }
    }

    func matches(_ s: String) -> Bool { find(s as NSString, here: true) != nil }

    func replace(_ s: String, _ template: String) -> String {
        regex.stringByReplacingMatches(
            in: s, range: NSRange(location: 0, length: (s as NSString).length), withTemplate: template)
    }
}

/// One word or phrase: its letter, a number's or a time's value, how it was written.
private struct Token {
    let letter: Character
    var value = 0.0
    var text: String
    /// Which half of the day a clock time says.
    var part = ""
}

private func plain(_ text: String) -> String {
    String(
        String.UnicodeScalarView(
            text.lowercased().decomposedStringWithCanonicalMapping.unicodeScalars
                .filter { $0.properties.generalCategory != .nonspacingMark }))
}

private func letters(_ tokens: [Token]) -> String { String(tokens.map(\.letter)) }

private enum Compiled {
    static let marks = SentenceRules.marks.map { (Pattern($0.from), $0.to) }
    static let number = Pattern(whole: SentenceRules.number)
    static let article = Pattern(SentenceRules.article)
    static let edits = SentenceRules.edits.map { Pattern($0) }
    static let correction = Pattern(whole: SentenceRules.correction)
    static let removes = Pattern(SentenceRules.removes)
    static let renames = Pattern(whole: SentenceRules.renames)
    static let tiles = SentenceRules.tiles.map { ($0.kind, Pattern($0.pattern)) }
    static let vetoes = SentenceRules.vetoes.map { ($0, Pattern($0.pattern)) }
    /// What stands between the words as written.
    static let between = Pattern(
        #"[\s\u0085\u00a0\u1680\u2000-\u200b\u2028\u2029\u202f\u205f\u2060\u3000\ufeff;:!?¡¿]+|[.,](?![0-9])"#)
    /// What is no letter, digit or sign of ours, as the rules' last mark writes it.
    static let strange = Pattern("[^ -~]+")
    static let macro = Pattern("\\{([a-z]+)\\}")
}

/// One language's words and phrases, compiled.
private struct SentenceReader: Sendable {
    private static let parts = ["am", "morning", "pm", "night", "noon", "bed", "bedtime"]
    /// Words of the longest number: *ciento cuarenta y cinco*.
    private static let longest = 6

    /// word → class; the language's own over the common ones.
    private let classes: [String: String]
    private let rewrite: [(Pattern, String)]
    private let amounts: [(Pattern, String)]
    private let phrases: [(what: String, add: Int, pattern: Pattern)]
    private let numbers: [String: Int]
    private let one: Set<String>

    init(_ rules: SentenceRules.Language) {
        var classes: [String: String] = [:]
        for list in [SentenceRules.words, rules.words] {
            for (name, words) in list { for w in words.split(separator: " ") { classes[String(w)] = name } }
        }
        self.classes = classes
        let byClass = Dictionary(grouping: classes.keys.sorted(), by: { classes[$0]! }).mapValues {
            $0.joined(separator: "|")
        }
        let named = ["rapid", "long", "insulin", "carbs", "grams", "ration", "unit"].compactMap { byClass[$0] }.joined(
            separator: "|")
        let macros = byClass.merging([
            "n": #"(?:#\d[\d.]*(?!\S)|@)"#, "g": #"#\d[\d.]*(?!\S)"#, "h": #"(?:#\d[\d.]*(?!\S)|@|\d+[:.]\d\d)"#,
            "part": rules.part, "moving": rules.moving,
            // the number before it is no amount: no unit or kind follows, or one with a number of its own
            "free": #"(?! (?:(?:\#(byClass["of"] ?? "")) )?(?:\#(named))(?!\S)(?! #))"#,
        ]) { $1 }
        func whole(_ pattern: String) -> Pattern {
            var out = pattern
            while let m = Compiled.macro.find(out as NSString) {
                let name = String(m.string.dropFirst().dropLast())
                out = (out as NSString).replacingCharacters(in: m.range, with: macros[name] ?? "(?!)")
            }
            return Pattern(#"(?<!\S)(?:\#(out))(?!\S)"#)
        }
        rewrite = rules.rewrite.map { (whole($0.from), $0.to) }
        amounts = rules.amounts.map { (whole($0.from), $0.to) }
        phrases = (rules.phrases + SentenceRules.phrases).map { ($0.what, $0.add, whole($0.pattern)) }
        one = Set(rules.one)

        func join(_ words: String...) -> String { words.filter { !$0.isEmpty }.joined(separator: " ") }
        var small = rules.also
        for (i, w) in rules.small.split(separator: " ").enumerated() { small[String(w)] = i }
        var below = small
        for (ten, v) in rules.tens {
            if !ten.contains(" ") { below[ten] = v }
            for (word, i) in small where 1...9 ~= i { below[join(ten, rules.tensJoin, word)] = v + i }
        }
        var numbers = below
        for (hundred, v) in rules.hundreds {
            numbers[hundred] = v
            for (word, i) in below where i > 0 {
                numbers[join(hundred, word)] = v + i
                numbers[join(hundred, rules.hundredsJoin, word)] = v + i
            }
        }
        // *9 U*: a unit, though *trenta-u* is 31
        self.numbers = numbers.filter { classes[$0.key] == nil }
    }

    func tokens(_ text: String) -> [Token] {
        func with(_ s: String, _ rules: [(Pattern, String)]) -> String { rules.reduce(s) { $1.0.replace($0, $1.1) } }
        func words(_ s: String) -> [String] { s.split(whereSeparator: \.isWhitespace).map(String.init) }
        let spaced = words(with(plain(text), Compiled.marks)).joined(separator: " ")
        let out = named(
            with(numbered(words(with(spaced, rewrite).replacingOccurrences(of: "'", with: ""))), amounts) as NSString)
        let s = letters(out) as NSString
        return out.enumerated().filter { Compiled.article.find(s, from: $0.offset, here: true) == nil }.map(\.element)
    }

    /// *cuarenta y cinco* and *45* → `#45`; an article alone, which may be a one → `@`.
    private func numbered(_ words: [String]) -> String {
        var out: [String] = []
        var i = 0
        while i < words.count {
            let word = words[i]
            let lone = one.contains(word) || Compiled.number.matches(word)
            func phrase(_ n: Int) -> String { words[i..<i + n].joined(separator: " ") }
            let length = (1...min(Self.longest, words.count - i)).reversed().first {
                $0 == 1 && lone || numbers[phrase($0)] != nil
            }
            if let length, length > 1 || !lone {
                out.append("#\(numbers[phrase(length)]!)")
            } else {
                out.append(length == nil ? word : one.contains(word) ? "@" : "#\(word)")
            }
            i += length ?? 1
        }
        return out.joined(separator: " ")
    }

    /// Phrases first (the one that starts first, then the longest), then words.
    private func named(_ text: NSString) -> [Token] {
        var out: [Token] = []
        var from = 0
        while from < text.length {
            var best: (what: String, add: Int, match: Pattern.Match)?
            for p in phrases {
                guard let m = p.pattern.find(text, from: from) else { continue }
                if let b = best?.match, (m.range.location, -m.end) >= (b.range.location, -b.end) { continue }
                best = (p.what, p.add, m)
            }
            words(
                text.substring(
                    with: NSRange(location: from, length: (best?.match.range.location ?? text.length) - from)), &out)
            guard let best else { break }
            if let l = letter(best.what) {
                out.append(
                    Token(
                        letter: l, value: time(best.what, best.match, best.add), text: best.match.string,
                        part: part(best.match))
                )
            }
            from = best.match.end
        }
        return out
    }

    private func words(_ text: String, _ out: inout [Token]) {
        for w in text.split(separator: " ").map(String.init) {
            if w.hasPrefix("#") {
                out.append(Token(letter: "N", value: Double(w.dropFirst()) ?? 0, text: String(w.dropFirst())))
            } else if w == "@" {
                out.append(Token(letter: "1", value: 1, text: "1"))
            } else if w == "," {
                if let last = out.last, last.letter != "," { out.append(Token(letter: ",", text: ",")) }
            } else if let l = classes[w].map(letter) ?? "?" {
                out.append(Token(letter: l, text: w))
            }
        }
    }

    /// nil: says nothing (a filler, what the glucose was).
    private func letter(_ name: String) -> Character? { SentenceRules.letters[name].map(Character.init) }

    private func time(_ what: String, _ m: Pattern.Match, _ add: Int) -> Double {
        func number(_ name: String) -> Double {
            guard let s = m.string(name) else { return 0 }
            if s == "@" { return 1 }
            if s.hasPrefix("#") { return Double(s.dropFirst()) ?? 0 }
            let clock = s.split { $0 == ":" || $0 == "." }.compactMap { Double($0) }
            return clock[0] + clock[1] / 60
        }
        // *at 230* is a glucose
        if what == "clock" && (number("hours") > 24 || number("minutes") >= 60) { return .nan }
        return (number("hours") * 60 + number("quarters") * 15 + number("minutes") - number("less") + Double(add))
            .rounded()
    }

    /// Which half of the day a clock time says: *de la noche*, or written as `09:00`.
    private func part(_ m: Pattern.Match) -> String {
        if let p = Self.parts.first(where: { m.group($0) != nil }) { return p }
        return (m.string("hours") ?? "").drop { $0 == "#" }.hasPrefix("0") ? "24" : ""
    }
}

/// An amount at token `at` and what a tile calls it: a kind, *insulin* (units, no kind), *bare* (only a number) or *before*.
private struct Entry: Hashable {
    let at: Int
    let name: String
    let tenfold: Bool
}

/// The best ways to lay the rest of a sentence: what all of them have, what any has, and the words that some leave over.
private struct Way {
    var cost = 0
    var sure: Set<Entry> = []
    var maybe: Set<Entry> = []
    var gaps: Set<Int> = []
}

private struct SentenceReading {
    private static let halfDay = 720
    private static let unnamed: Set<String> = ["insulin", "bare"]

    private var tokens: [Token]
    private let said: String
    private let now: Date
    private let zone: TimeZone
    private let usual: UsualAmounts
    /// What the form still holds.
    private var form: [SaidTreatment]
    private var unclear: Unclear?
    /// The sentence corrects the form's amounts, or began by taking one away: what an amount without a kind then is.
    private var corrects = false
    private var afterRemoving = false

    init(
        _ reader: SentenceReader, _ said: String, now: Date, zone: TimeZone, usual: UsualAmounts,
        before: [SaidTreatment]
    ) {
        tokens = reader.tokens(said)
        self.said = said
        self.now = now
        self.zone = zone
        self.usual = usual
        form = before
    }

    private mutating func unclear(_ why: Why, _ words: String = "") {
        if unclear == nil { unclear = Unclear(why: why, words: words) }
    }

    mutating func result() -> Said {
        let nothingBefore = form.isEmpty
        // *otras 5*, *añade 3*: on top of what is there; *la otra insulina* stays, a kind nobody named
        let more = tokens.contains { $0.letter == "m" }
        if !letters(tokens).contains("mI") { tokens.removeAll { $0.letter == "m" } }
        Compiled.edits.forEach { edit($0) }
        guard let removed = removed() else { return cantTell() }
        form.removeAll { removed.contains($0.kind) }
        if !removed.isEmpty && tokens.isEmpty { return Said(treatments: [], corrects: true, removes: removed) }
        afterRemoving = !removed.isEmpty
        if !nothingBefore, let m = Compiled.renames.find(letters(tokens) as NSString, here: true) { return renamed(m) }
        let amounts = Compiled.correction.matches(letters(tokens))
        // *no* or *eran*, not only *perdón*, which may just as well begin something forgotten
        let denied = tokens.contains { "z!cb".contains($0.letter) }
        // without a comma nobody knows whether *no era lenta* is *no, it was* or *it wasn't*
        let loose = letters(tokens).contains("z=") || letters(tokens).contains("zb")
        if amounts { tokens.removeAll { "zs!c=btV".contains($0.letter) } }
        corrects = amounts && !nothingBefore
        var treatments = treatments(Array(letters(tokens)), corrects: amounts)
        let isHeld = { [form] (t: SaidTreatment) in form.contains { $0.kind == t.kind } }
        if more && treatments.contains(where: isHeld) {
            unclear(.twice)
            treatments.removeAll(where: isHeld)
        }
        let about = amounts || !removed.isEmpty
        if about && nothingBefore { unclear(.correction) }
        if !about && isTheOthers(treatments) { unclear(.sameAmount) }
        if !about || nothingBefore {
            return Said(treatments: treatments, unclear: unclearOr(treatments), corrects: about)
        }
        // a correction is taken whole or not at all
        guard let replaced = amounts ? replaced(treatments, denied: denied) : [], unclear == nil,
            !(loose && !replaced.isEmpty)
        else { return cantTell() }
        // *it's not 9* over 9
        let same = treatments.allSatisfy { t in
            t.time == nil && form.contains { $0.kind == t.kind && $0.amount == t.amount }
        }
        if replaced.isEmpty && removed.isEmpty && same { return cantTell() }
        return Said(
            treatments: treatments, unclear: unclearOr(treatments), corrects: true,
            removes: removed.union(replaced).subtracting(treatments.map(\.kind)))
    }

    private func cantTell() -> Said {
        Said(treatments: [], unclear: unclear ?? Unclear(why: .correction), corrects: true)
    }

    private func unclearOr(_ treatments: [SaidTreatment]) -> Unclear? {
        unclear ?? (treatments.contains { $0.odd != nil } ? Unclear(why: .odd) : nil)
    }

    private mutating func treatments(_ s: [Character], corrects: Bool) -> [SaidTreatment] {
        func any(_ of: String, in s: [Character]) -> Bool { s.contains { of.contains($0) } }
        if !any("N1qzZpYda", in: s) {
            let strange = s.contains("?")
            let about = strange ? "?" : "RLICGQ"
            unclear(
                strange ? .unknown : any(about, in: s) ? .noAmount : .nothing,
                tokens.filter { about.contains($0.letter) }.map { own($0.text) }.joined(separator: " "))
        }
        var leaves = ""
        for (veto, pattern) in Compiled.vetoes {
            guard let m = pattern.find(String(s) as NSString) else { continue }
            unclear(Why(rawValue: veto.why)!, own(m.range.location..<m.end))
            if leaves.isEmpty { leaves = veto.leaves }
        }
        let way = lay(s, corrects: corrects)
        let doubtful = way.sure.filter {
            Self.unnamed.contains($0.name) && !self.corrects && mayBeAnother($0.at, s, way.gaps)
        }
        if !doubtful.isEmpty {
            unclear(.kind, doubtful.map(\.at).sorted().map { own($0..<$0 + 1) }.joined(separator: " "))
        }
        if !way.gaps.isEmpty || way.sure != way.maybe {
            let left = way.gaps.union(way.maybe.subtracting(way.sure).map(\.at)).sorted()
            let c = left.map { s[$0] }
            unclear(
                any("N1", in: c) ? .kind : any("RLICGQ", in: c) ? .noAmount : .unknown,
                left.map { own($0..<$0 + 1) }.joined(separator: " "))
        }
        let entries = way.sure.subtracting(doubtful).sorted { $0.at < $1.at }
        let times = times(s, entries)
        if leaves == "all" { return [] }
        var found: [SaidTreatment] = []
        for e in entries {
            if let t = treatment(e, s, times[e]), leaves != "carbs" || t.kind != .carbs { found.append(t) }
        }
        let out = found.filter { t in found.filter { $0.kind == t.kind }.count == 1 }
        if out.count < found.count { unclear(.twice) }
        if out.isEmpty { unclear(.nothing) }
        return out
    }

    /// Units without a kind are rapid, but not beside a word that says something else, with a kind left over, or before
    /// bed.
    private func mayBeAnother(_ at: Int, _ s: [Character], _ gaps: Set<Int>) -> Bool {
        if afterRemoving || tokens.contains(where: { $0.letter == "W" && $0.part.hasPrefix("bed") }) { return true }
        let next = s.indices.first { $0 > at && !"UoI,".contains(s[$0]) }
        let last = s.indices.last { $0 < at && !"oI,=".contains(s[$0]) }
        return gaps.contains { "RL".contains(s[$0]) || "?XY".contains(s[$0]) && ($0 == next || $0 == last) }
    }

    /// *Quita la rápida*, *borra los 9*, *quita todo*, at the start of the sentence: the kinds it takes from the form;
    /// nil = can't tell.
    private mutating func removed() -> Set<Treatment.Kind>? {
        guard let m = Compiled.removes.find(letters(tokens) as NSString, here: true) else { return [] }
        let letter = m.string("kind")
        let amount = m.group("amount").map { tokens[$0.location].value }
        let gone = form.filter { t in
            (letter.map { Self.isKind(t.kind, $0) } ?? true) && (amount == nil || t.amount == amount)
        }
        guard !gone.isEmpty, gone.count == 1 || m.group("all") != nil else { return nil }
        tokens.removeFirst(m.range.length)
        return Set(gone.map(\.kind))
    }

    private static func isKind(_ kind: Treatment.Kind, _ letter: String) -> Bool {
        (kind == .rapid ? "RI" : kind == .long ? "LI" : "C").contains(letter)
    }

    /// *No, de lenta*: the same amount, of the other kind.
    private mutating func renamed(_ m: Pattern.Match) -> Said {
        guard let letter = m.string("kind"),
            let kind = [Treatment.Kind.rapid, .long, .carbs].first(where: { Self.isKind($0, letter) }),
            !form.contains(where: { $0.kind == kind })
        else { return cantTell() }
        let from = m.string("from")
        let others = form.filter { o in from.map { Self.isKind(o.kind, $0) } ?? true }
        let insulin = others.filter { $0.kind != .carbs }
        let was = kind == .carbs || insulin.isEmpty ? others : insulin
        guard was.count == 1, let said = treatment(kind, was[0].amount, most: most(kind)), said.amount == was[0].amount
        else { return cantTell() }
        return Said(treatments: [said], unclear: unclearOr([said]), corrects: true, removes: [was[0].kind])
    }

    /// The kinds of the form that `said` takes the place of, when it doesn't name them; nil = can't tell, so nothing
    /// changes.
    private func replaced(_ said: [SaidTreatment], denied: Bool) -> Set<Treatment.Kind>? {
        let again = form.filter { f in said.contains { $0.kind == f.kind } }
        let kept = form.filter { f in !said.contains { $0.kind == f.kind } }
        if kept.isEmpty { return [] }
        // what was put right is what another one holds: both can't be true
        let moved = said.contains { s in
            again.contains { $0.kind == s.kind && $0.amount != s.amount } && kept.contains { $0.amount == s.amount }
        }
        if moved { return nil }
        var out: Set<Treatment.Kind> = []
        for new in said where !again.contains(where: { $0.kind == new.kind }) {
            let same = kept.filter { $0.amount == new.amount && !out.contains($0.kind) }
            if same.count == 1 {
                out.insert(same[0].kind)
            } else if same.isEmpty && again.contains(where: { $0.amount == new.amount }) {
                continue
            } else if denied && form.count == 1 && said.count == 1 && new.kind != .carbs && kept[0].kind != .carbs {
                out.insert(kept[0].kind)
            } else {
                return nil
            }
        }
        return out
    }

    /// The form holds this very amount of the other insulin, and the sentence doesn't say that it corrects it.
    private func isTheOthers(_ said: [SaidTreatment]) -> Bool {
        let kept = form.filter { f in f.kind != .carbs && !said.contains { $0.kind == f.kind } }.map(\.amount)
        return said.contains { $0.kind != .carbs && kept.contains($0.amount) }
    }

    /// *10, no, perdón, 12*: the second amount takes the first one's place.
    private mutating func edit(_ pattern: Pattern) {
        while let m = pattern.find(letters(tokens) as NSString), let drop = m.group("drop") {
            if let from = m.group("from"), let to = m.group("to") { tokens[to.location] = tokens[from.location] }
            tokens.removeSubrange(drop.location..<drop.location + drop.length)
        }
    }

    /// From the end to the start: at each word every tile that fits, or the word left over, which costs.
    private func lay(_ s: [Character], corrects: Bool) -> Way {
        let text = String(s) as NSString
        var ways = [Way](repeating: Way(), count: s.count + 1)
        for i in s.indices.reversed() {
            var options: [Way] = []
            func add(_ next: Int, _ entry: Entry? = nil, gap: Bool = false) {
                var w = ways[next]
                if let entry {
                    w.sure.insert(entry)
                    w.maybe.insert(entry)
                }
                if gap {
                    w.cost += 1
                    w.gaps.insert(i)
                }
                options.append(w)
            }
            add(i + 1, gap: true)
            if corrects && s[i] == "N" && s.count(where: { $0 == "N" }) == 1 {
                add(i + 1, Entry(at: i, name: "before", tenfold: false))
            }
            for (kind, pattern) in Compiled.tiles {
                guard let m = pattern.find(text, from: i, here: true), m.range.length > 0 else { continue }
                let number = s[i...].firstIndex(of: "N") ?? i
                add(m.end, kind.isEmpty ? nil : Entry(at: number, name: kind, tenfold: m.string.contains("Q")))
            }
            let least = options.map(\.cost).min() ?? 0
            let best = options.filter { $0.cost == least }
            ways[i] = best.dropFirst().reduce(best[0]) {
                Way(
                    cost: least, sure: $0.sure.intersection($1.sure), maybe: $0.maybe.union($1.maybe),
                    gaps: $0.gaps.union($1.gaps))
            }
        }
        return ways[0]
    }

    /// *Hace 20 minutos* at the start is about what follows, at the end about what was just said; in the middle an *and*
    /// decides.
    private mutating func times(_ s: [Character], _ entries: [Entry]) -> [Entry: Token] {
        var out: [Entry: Token] = [:]
        let at = s.indices.filter { "AK".contains(s[$0]) }
        func verb(_ from: Int, _ to: Int) -> Bool { s[from..<to].contains { "TEDP".contains($0) } }
        for p in at {
            let later = at.first { $0 > p } ?? s.count
            let past = entries.filter { $0.at < p }
            let next = entries.filter { $0.at > p && $0.at < later }
            var mine: [Entry]
            if past.isEmpty {
                mine = next
            } else if next.isEmpty {
                let last = past[past.count - 1]
                mine = Array(past.reversed().prefix { out[$0] == nil && !verb($0.at, last.at) })
                if mine.count < past.count, out[past[past.count - mine.count - 1]] == nil {
                    unclear(.time, own(p..<p + 1))
                }
                if mine.isEmpty { mine = [last] }
            } else if "&,".contains(s[p + 1]) && verb(p, next[0].at) {
                mine = [past[past.count - 1]]
            } else if s[p - 1] == "&" || verb(past[past.count - 1].at, p) {
                mine = next
            } else {
                mine = []
                unclear(.time, own(p..<p + 1))
            }
            for e in mine where out.updateValue(tokens[p], forKey: e) != nil { unclear(.time, own(p..<p + 1)) }
        }
        return out
    }

    private mutating func treatment(_ e: Entry, _ s: [Character], _ time: Token?) -> SaidTreatment? {
        let value = tokens[e.at].value * (e.tenfold ? 10 : 1)
        let kind: Treatment.Kind
        switch e.name {
        case "rapid": kind = .rapid
        case "long": kind = .long
        case "carbs": kind = .carbs
        case "before":
            guard form.count == 1 else {
                unclear(.correction, own(e.at..<e.at + 1))
                return nil
            }
            kind = form[0].kind
        case _ where corrects:
            // *no, eran 20 unidades*: of the insulin the form has
            let insulin = form.map(\.kind).filter { $0 != .carbs }
            guard insulin.count == 1 else {
                unclear(.correction, own(e.at..<e.at + 1))
                return nil
            }
            kind = insulin[0]
        default: kind = .rapid
        }
        func after(_ n: Int) -> Character { e.at + n < s.count ? s[e.at + n] : " " }
        // *45 gramos*, without a word of what
        let bareGrams = after(1) == "G" && !"Co".contains(after(2))
        let most = e.name == "bare" ? SentenceRules.oddBareInsulin : most(kind, bareGrams: bareGrams)
        guard var said = treatment(kind, value, most: most) else {
            unclear(.limit, own(e.at..<e.at + 1))
            return nil
        }
        if !corrects, Self.unnamed.contains(e.name), isUsual(usual.long, said.amount),
            !isUsual(usual.rapid, said.amount)
        {
            unclear(.kind, own(e.at..<e.at + 1))
            return nil
        }
        said.time = time.flatMap { self.time($0) }
        return said
    }

    /// What nobody is likely to take at once.
    private func most(_ kind: Treatment.Kind, bareGrams: Bool = false) -> Double {
        switch kind {
        case .rapid: SentenceRules.oddRapid
        case .long: SentenceRules.oddLong
        default: bareGrams ? SentenceRules.oddBareGrams : SentenceRules.oddCarbs
        }
    }

    /// As the form rounds and limits it; nil = not possible.
    private func treatment(_ kind: Treatment.Kind, _ value: Double, most: Double) -> SaidTreatment? {
        let amount = kind == .carbs ? (value + 0.5).rounded(.down) : (value * 10 + 0.5).rounded(.down) / 10
        guard amount > 0, value <= (kind == .carbs ? SentenceRules.carbs : SentenceRules.insulin) else { return nil }
        let much = amount > most && !isUsual(usualOf(kind), amount)
        return SaidTreatment(kind: kind, amount: amount, odd: odd(kind, amount) ?? (much ? .far : nil))
    }

    private func isUsual(_ known: [Double], _ amount: Double) -> Bool {
        Double(known.count) >= SentenceRules.oddUsualNeeds
            && known.contains { abs($0 - amount) <= $0 * SentenceRules.oddUsualSame }
    }

    private func usualOf(_ kind: Treatment.Kind) -> [Double] {
        kind == .long ? usual.long : kind == .carbs ? usual.carbs : usual.rapid
    }

    private func odd(_ kind: Treatment.Kind, _ amount: Double) -> OddAmount? {
        let known = usualOf(kind)
        let far: Bool
        if kind == .long {
            far = known.allSatisfy {
                abs($0 - amount) > max(SentenceRules.oddUsualLongMore, $0 * SentenceRules.oddUsualLongShare)
            }
        } else {
            let more = kind == .carbs ? SentenceRules.oddUsualCarbsMore : SentenceRules.oddUsualRapidMore
            far = !known.contains { amount <= max($0 * SentenceRules.oddUsualTimes, $0 + more) }
        }
        if !far { return nil }
        if isUsual(kind == .long ? usual.rapid : kind == .rapid ? usual.long : [], amount) { return .otherInsulin }
        return Double(known.count) >= SentenceRules.oddUsualNeeds ? .far : nil
    }

    private mutating func time(_ t: Token) -> TreatmentForm.When.Pick? {
        if t.letter == "A" {
            if t.value > SentenceRules.minutesAgo {
                unclear(.time, own(t.text))
                return nil
            }
            return t.value > 0 ? .ago(Int(t.value)) : nil
        }
        guard t.value.isFinite else {
            unclear(.time, own(t.text))
            return nil
        }
        let day = 2 * Self.halfDay
        func floorMod(_ a: Int, _ b: Int) -> Int { ((a % b) + b) % b }
        let value = Int(t.value)
        let half = floorMod(value, Self.halfDay)
        // both halves of the day unless it says which one; the latest that has been
        let minutes: [Int]
        switch t.part {
        case "am": minutes = [half]
        case "morning": minutes = [value < Self.halfDay ? half : half + Self.halfDay]
        case "pm": minutes = [half + Self.halfDay]
        case "night": minutes = [half < Self.halfDay / 2 ? half : half + Self.halfDay]
        case "noon": minutes = [half < Self.halfDay / 2 ? half + Self.halfDay : half]
        case "24": minutes = [floorMod(value, day)]
        default: minutes = value >= Self.halfDay + 60 ? [value % day] : [half, half + Self.halfDay]
        }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let c = calendar.dateComponents([.hour, .minute], from: now)
        let present = (c.hour ?? 0) * 60 + (c.minute ?? 0)
        let ago = minutes.map { floorMod(present - $0, day) }.min() ?? 0
        let most = minutes.count > 1 ? SentenceRules.clockHours : SentenceRules.clockHoursNamed
        if Double(ago) > most * 60 {
            unclear(.time, own(t.text))
            return nil
        }
        let today = TreatmentForm.Day(now, zone: zone)
        return .at(ago > present ? today.adding(-1, zone: zone) : today, minute: floorMod(present - ago, day))
    }

    private func own(_ range: Range<Int>) -> String {
        range.filter(tokens.indices.contains).map { own(tokens[$0].text) }.joined(separator: " ")
    }

    /// A token's words as the person wrote them, accents too.
    private func own(_ text: String) -> String {
        let written = Dictionary(
            Compiled.between.replace(said, " ").split(separator: " ").map { w in
                let key = plain(String(w)).replacingOccurrences(of: ",", with: ".")
                return (Compiled.strange.replace(key, "_"), String(w))
            }, uniquingKeysWith: { $1 })
        return text.split(separator: " ").filter { $0 != "@" && $0 != "," }.map { String($0.drop { $0 == "#" }) }
            .map { written[$0] ?? $0.replacingOccurrences(of: "-", with: " ") }.joined(separator: " ")
    }
}
