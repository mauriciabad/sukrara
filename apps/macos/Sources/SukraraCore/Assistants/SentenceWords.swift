// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A pattern of the rules, which Android's Kotlin reads the same way.
struct SentencePattern: Sendable {
    struct Match {
        let range: Range<Int>
        fileprivate let text: NSString
        fileprivate let result: NSTextCheckingResult
        fileprivate let pattern: String

        var string: String { text.substring(with: result.range) }

        /// Where a named group is; nil when this pattern has none, or it took no part.
        func group(_ name: String) -> Range<Int>? {
            pattern.contains("(?<\(name)>") ? Range(result.range(withName: name)) : nil
        }

        func string(_ name: String) -> String? { group(name).map { text.substring(with: NSRange($0)) } }
    }

    private let regex: NSRegularExpression

    init(_ pattern: String) {
        // the rules are code: every pattern is compiled by the tests
        regex = try! NSRegularExpression(pattern: pattern)  // swiftlint:disable:this force_try
    }

    /// Between two spaces: whole words.
    init(words pattern: String) { self.init(#"(?<!\S)(?:\#(pattern))(?!\S)"#) }

    /// The first match from `from` on, or only one that starts there (`here`), or takes all of it (`whole`).
    func find(_ text: String, from: Int = 0, here: Bool = false) -> Match? {
        let text = text as NSString
        var options: NSRegularExpression.MatchingOptions = [.withTransparentBounds, .withoutAnchoringBounds]
        if here { options.insert(.anchored) }
        return regex.firstMatch(
            in: text as String, options: options, range: NSRange(location: from, length: text.length - from)
        ).map { Match(range: Range($0.range)!, text: text, result: $0, pattern: regex.pattern) }
    }

    func replace(_ s: String, _ template: String) -> String {
        regex.stringByReplacingMatches(
            in: s, range: NSRange(location: 0, length: (s as NSString).length), withTemplate: template)
    }
}

/// One word or phrase: its letter, a number's or a time's value, how it was written.
struct SentenceToken {
    let letter: Character
    var value = 0.0
    var text: String
    /// Which half of the day a clock time says.
    var part = ""
}

/// One language's words and phrases: from a text to its letters.
struct SentenceWords: Sendable {
    private typealias Swap = (from: SentencePattern, to: String)

    private static let marks: [Swap] = SentenceRules.marks.map { (SentencePattern($0.from), $0.to) }
    private static let number = SentencePattern("(?:\(SentenceRules.number))$")
    private static let parts = ["am", "morning", "pm", "night", "noon"]
    /// Words of the longest number: *ciento cuarenta y cinco*.
    private static let longest = 6

    /// word → class.
    private let classes: [String: String]
    private let rewrite: [Swap]
    private let amounts: [Swap]
    private let phrases: [(what: String, add: Int, pattern: SentencePattern)]
    private let numbers: [String: Int]
    private let one: Set<String>

    init(_ rules: SentenceRules.Language) {
        classes = Dictionary(
            uniqueKeysWithValues: rules.words.flatMap { name, words in
                words.split(separator: " ").map { (String($0), name) }
            })
        rewrite = rules.rewrite.map { (SentencePattern(words: $0.from), $0.to) }
        amounts = rules.amounts.map { (SentencePattern(words: $0.from), $0.to) }
        phrases = rules.phrases.map { ($0.what, $0.add, SentencePattern(words: $0.pattern)) }
        one = Set(rules.one)
        let below = rules.numbers.split(separator: ",").map { $0.split(separator: "=") }.map {
            (String($0[0]), Int($0[1])!)
        }
        var numbers = Dictionary(uniqueKeysWithValues: below)
        for (hundred, v) in rules.hundreds {
            numbers[hundred] = v
            for (word, i) in below where i > 0 {
                numbers["\(hundred) \(word)"] = v + i
                numbers["\(hundred) \(rules.hundredsJoin) \(word)"] = v + i
            }
        }
        self.numbers = numbers
    }

    func tokens(_ text: String) -> [SentenceToken] {
        func with(_ s: String, _ swaps: [Swap]) -> String { swaps.reduce(s) { $1.from.replace($0, $1.to) } }
        func words(_ s: String) -> [String] { s.split(whereSeparator: \.isWhitespace).map(String.init) }
        let spaced = words(with(Self.plain(text), Self.marks)).joined(separator: " ")
        let written = words(with(spaced, rewrite).replacingOccurrences(of: "'", with: ""))
        let out = named(with(numbered(written), amounts))
        // *un plátano*: no number
        return out.indices.filter {
            out[$0].letter != "1" || $0 + 1 == out.count || "&,TEDPV".contains(out[$0 + 1].letter)
        }.map { out[$0] }
    }

    /// Lower case, without accents.
    static func plain(_ text: String) -> String {
        String(
            String.UnicodeScalarView(
                text.lowercased().decomposedStringWithCanonicalMapping.unicodeScalars
                    .filter { $0.properties.generalCategory != .nonspacingMark }))
    }

    /// *cuarenta y cinco* and *45* → `#45`; an article alone, which may be a one → `@`.
    private func numbered(_ words: [String]) -> String {
        var out: [String] = []
        var i = 0
        while i < words.count {
            func phrase(_ n: Int) -> String { words[i..<i + n].joined(separator: " ") }
            let length = (1...min(Self.longest, words.count - i)).last { numbers[phrase($0)] != nil } ?? 1
            let isDigits = Self.number.find(words[i], here: true) != nil
            if length == 1 && one.contains(words[i]) {
                out.append("@")
            } else {
                out.append(numbers[phrase(length)].map { "#\($0)" } ?? (isDigits ? "#" : "") + words[i])
            }
            i += length
        }
        return out.joined(separator: " ")
    }

    /// Phrases first (the one that starts first, then the longest), then words.
    private func named(_ text: String) -> [SentenceToken] {
        var out: [SentenceToken] = []
        var from = 0
        let end = text.utf16.count
        while from < end {
            var best: (what: String, add: Int, match: SentencePattern.Match)?
            for p in phrases {
                guard let m = p.pattern.find(text, from: from) else { continue }
                if let b = best?.match.range, (m.range.lowerBound, -m.range.upperBound) >= (b.lowerBound, -b.upperBound)
                {
                    continue
                }
                best = (p.what, p.add, m)
            }
            let until = best?.match.range.lowerBound ?? end
            words((text as NSString).substring(with: NSRange(location: from, length: until - from)), &out)
            guard let best else { break }
            if let l = letter(best.what) {
                let value = time(best.what, best.match, best.add)
                out.append(SentenceToken(letter: l, value: value, text: best.match.string, part: part(best.match)))
            }
            from = best.match.range.upperBound
        }
        return out
    }

    private func words(_ text: String, _ out: inout [SentenceToken]) {
        for w in text.split(separator: " ").map(String.init) {
            if w.hasPrefix("#") {
                out.append(SentenceToken(letter: "N", value: Double(w.dropFirst()) ?? 0, text: String(w.dropFirst())))
            } else if w == "@" {
                out.append(SentenceToken(letter: "1", text: "1"))
            } else if w == "," {
                if let last = out.last, last.letter != "," { out.append(SentenceToken(letter: ",", text: w)) }
            } else if let l = classes[w].map(letter) ?? "?" {
                out.append(SentenceToken(letter: l, text: w))
            }
        }
    }

    /// nil: says nothing (*skip*, *filler*).
    private func letter(_ name: String) -> Character? { SentenceRules.letters[name].map(Character.init) }

    /// Minutes: ago, or of the day; not a number when it is no time (*at 230* is a glucose, *at 12.4* too).
    private func time(_ what: String, _ m: SentencePattern.Match, _ add: Int) -> Double {
        func number(_ name: String) -> Double {
            guard let s = m.string(name) else { return 0 }
            if s == "@" { return 1 }
            if s.hasPrefix("#") { return Double(s.dropFirst()) ?? 0 }
            let clock = s.split { $0 == ":" || $0 == "." }.compactMap { Double($0) }
            return clock[1] < 60 ? clock[0] + clock[1] / 60 : .nan
        }
        let hours = m.string("hours") ?? ""
        let isWhole = !hours.hasPrefix("#") || !hours.contains(".") || hours.hasSuffix(".50")
        if what == "clock",
            !isWhole || number("hours") > 24 || number("quarters") > 3 || max(number("minutes"), number("less")) >= 60
        {
            return .nan
        }
        return (number("hours") * 60 + number("quarters") * 15 + number("minutes") - number("less") + Double(add))
            .rounded()
    }

    /// Which half of the day a clock time says: *de la noche*, or written as `09:00`.
    private func part(_ m: SentencePattern.Match) -> String {
        Self.parts.first { m.group($0) != nil }
            ?? ((m.string("hours") ?? "").drop { $0 == "#" }.hasPrefix("0") ? "24" : "")
    }
}
