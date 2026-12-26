// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import PhoneModel

/// The packages' tables of words (App/Texts), written by hand: whatever a page says is in its table, in Spanish too.
struct TextTablesTests {
    private static let app = URL(filePath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent().appending(path: "App")

    /// Key → the Spanish texts of `table`, more than one where the number changes the words.
    private func spanish(_ table: String) throws -> [String: [String]] {
        let data = try Data(contentsOf: Self.app.appending(path: "Texts/\(table).xcstrings"))
        let root = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        let strings = try #require(root["strings"] as? [String: [String: Any]])
        return strings.filter { $0.value["shouldTranslate"] as? Bool != false }.mapValues {
            Self.values(($0["localizations"] as? [String: Any])?["es"])
        }
    }

    private static func values(_ node: Any?) -> [String] {
        guard let node = node as? [String: Any] else { return [] }
        return ((node["stringUnit"] as? [String: Any])?["value"] as? String).map { [$0] } ?? node.values.flatMap(values)
    }

    private static func normal(_ key: String) -> String { key.replacing(/%(?:\d+\$)?(lld|lf|@|d)/, with: "%@") }

    @Test func everyTableIsKnown() throws {
        let files = try FileManager.default.contentsOfDirectory(atPath: Self.app.appending(path: "Texts").path)
            .filter { $0.hasSuffix(".xcstrings") }.map { String($0.dropLast(".xcstrings".count)) }
        #expect(Set(files) == Set(L10n.tables))
    }

    @Test(arguments: L10n.tables) func everyWordHasItsSpanish(_ table: String) throws {
        let missing = try spanish(table).filter { $0.value.isEmpty || $0.value.contains("") }.keys.sorted()
        #expect(missing.isEmpty, "no Spanish in Texts/\(table).xcstrings: \(missing)")
    }

    /// `.pump("…")` anywhere in the app is a key of Texts/Pump.xcstrings.
    @Test(arguments: L10n.tables) func everyWordOfAPageIsInItsTable(_ table: String) throws {
        let data = try Data(contentsOf: Self.app.appending(path: "Texts/\(table).xcstrings"))
        let root = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        let keys = Set(try #require(root["strings"] as? [String: Any]).keys.map(Self.normal))
        let files =
            FileManager.default.enumerator(at: Self.app, includingPropertiesForKeys: nil)?
            .compactMap { $0 as? URL }.filter { $0.pathExtension == "swift" } ?? []
        let call = ".\(table.prefix(1).lowercased() + table.dropFirst())("
        var used: Set<String> = []
        for file in files {
            // a comment may show how it is written
            let lines = try String(contentsOf: file, encoding: .utf8).split(separator: "\n")
                .filter { !$0.drop(while: \.isWhitespace).hasPrefix("//") }
            used.formUnion(Self.literals(after: call, in: lines.joined(separator: "\n")))
        }
        #expect(used.subtracting(keys).isEmpty, "not in Texts/\(table).xcstrings: \(used.subtracting(keys).sorted())")
    }

    @Test func aWordWithSomethingInItIsRead() {
        let source =
            #"Text(.pump("Set, \(days(of: "a", 2)) days \"old\"")) + Text(.pump( "Two")); tell(.pump("me")); f(.pump(now))"#
        #expect(Self.literals(after: ".pump(", in: source) == ["Set, %@ days \"old\"", "Two"])
    }

    /// The keys of the literals that follow `call`: each `\(…)` as "%@". What a source tells the hub (`tell(.history("me"))`) is no word.
    private static func literals(after call: String, in source: String) -> [String] {
        source.ranges(of: call).compactMap { found in
            var rest = source[found.upperBound...].drop(while: \.isWhitespace)
            guard rest.first == "\"", !source[..<found.lowerBound].hasSuffix("tell(") else { return nil }
            rest.removeFirst()
            return literal(&rest)
        }
    }

    /// Reads up to the closing quote, and takes it.
    private static func literal(_ rest: inout Substring) -> String {
        var key = ""
        while let next = rest.popFirst(), next != "\"" {
            guard next == "\\", let escaped = rest.popFirst() else {
                key.append(next)
                continue
            }
            guard escaped == "(" else {
                key.append(escaped == "n" ? "\n" : escaped)
                continue
            }
            var depth = 1
            while depth > 0, let inner = rest.popFirst() {
                if inner == "\"" { _ = literal(&rest) }
                if inner == "(" { depth += 1 } else if inner == ")" { depth -= 1 }
            }
            key += "%@"
        }
        return key
    }
}
