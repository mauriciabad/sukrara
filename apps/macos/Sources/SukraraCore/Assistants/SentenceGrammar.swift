// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The commands of one language, as contracts/assistants/sentences writes them (README "How it is written"): a sentence
/// is one of them from its first word to its last, or it says nothing. No word is ever passed over.
struct SentenceGrammar: Sendable {
    private indirect enum Part: Sendable {
        case word(String), note(String), place(String), all([Part]), one([Part])
    }

    /// How far a reading got, and what was said on the way.
    private struct Way: Hashable {
        var at: Int
        var notes: [String] = []
    }

    private let places: [String: Part]

    init(_ texts: [String: String]) {
        places = texts.mapValues { text in
            let spaced = "()[]|".reduce(text) { $0.replacingOccurrences(of: String($1), with: " \($1) ") }
            var rest = spaced.split(separator: " ").map(String.init)[...]
            return Self.oneOf(&rest)
        }
    }

    /// Up to the bracket that closes it: the ways that `|` divides.
    private static func oneOf(_ rest: inout ArraySlice<String>) -> Part {
        var ways: [[Part]] = [[]]
        while let piece = rest.popFirst(), piece != ")", piece != "]" {
            let name = String(piece.dropFirst().dropLast())
            switch piece.first {
            case "|": ways.append([])
            case "(": ways[ways.count - 1].append(oneOf(&rest))
            case "[": ways[ways.count - 1].append(.one([oneOf(&rest), .all([])]))
            case "<": ways[ways.count - 1].append(.place(name))
            case "{": ways[ways.count - 1].append(.note(name))
            default: ways[ways.count - 1] += words(piece).map(Part.word)
            }
        }
        return .one(ways.map(Part.all))
    }

    /// Without capitals, accents and what recognisers write in two ways; a comma is a word.
    static func words(_ text: String) -> [String] {
        let letters = text.decomposedStringWithCanonicalMapping.unicodeScalars.filter { !(0x300...0x36F ~= $0.value) }
            .map { "A"..."Z" ~= $0 ? Unicode.Scalar($0.value + 32)! : $0 }
        var plain = String(String.UnicodeScalarView(letters))
        for (from, to) in SentenceRules.spelling {
            plain = plain.replacingOccurrences(of: from, with: to, options: .regularExpression)
        }
        return pieces(plain)
    }

    /// At its spaces, also where an accent stands on one, which Swift takes for another character.
    static func pieces(_ text: String) -> [String] {
        text.unicodeScalars.split(separator: " ").map { String(String.UnicodeScalarView($0)) }
    }

    /// What all of `words` says: the notes of each way it can be read. `stuck`: the word no command goes on with.
    func read(_ words: [String]) -> (readings: Set<[String]>, stuck: Int) {
        var stuck = 0
        var known: [String: Set<Way>] = [:]
        func ways(_ part: Part, _ at: Int) -> Set<Way> {
            switch part {
            case .word(let word):
                stuck = max(stuck, at)
                return at < words.count && words[at] == word ? [Way(at: at + 1)] : []
            case .note(let note): return [Way(at: at, notes: [note])]
            case .place("digits"):
                let isNumber = at < words.count && words[at].wholeMatch(of: #/(0|[1-9][0-9]{0,2})(\.[0-9])?/#) != nil
                return isNumber ? [Way(at: at + 1, notes: [words[at]])] : []
            case .place(let name):
                let key = "\(name) \(at)"
                if known[key] == nil { known[key] = places[name].map { ways($0, at) } ?? [] }
                return known[key]!
            case .one(let parts): return Set(parts.flatMap { ways($0, at) })
            case .all(let parts):
                return parts.reduce([Way(at: at)]) { found, next in
                    Set(found.flatMap { way in ways(next, way.at).map { Way(at: $0.at, notes: way.notes + $0.notes) } })
                }
            }
        }
        let whole = ways(.place("command"), 0).filter { $0.at == words.count }
        return (Set(whole.map(\.notes)), stuck)
    }
}
