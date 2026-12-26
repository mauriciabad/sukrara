// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

/// What no iPhone app that is given away (TestFlight, the App Store) may have in it (docs/20).
struct GivenAwayTests {
    private static let phone = URL(filePath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent()

    /// Another maker's logo needs that maker's yes.
    @Test func noOtherMakersLogo() throws {
        let logos = try FileManager.default.contentsOfDirectory(
            atPath: Self.phone.appending(path: "App/Assets.xcassets/Logos").path)
        #expect(Set(logos.filter { $0.hasSuffix(".imageset") }) == ["libre-3.imageset", "sukrara.imageset"])
    }

    /// The insulin pens' reader comes from xDrip+: a build has it only when somebody asks for it. What was built is looked into by
    /// Kotlin/for-xcode.sh.
    @Test func thePensReaderIsInNoReleaseByItself() throws {
        let settings = try String(
            contentsOf: Self.phone.appending(path: "Config/Shared.xcconfig"), encoding: .utf8)
        let said = settings.split(separator: "\n").filter { $0.hasPrefix("SUKRARA_PENS") }
        #expect(said == ["SUKRARA_PENS = NO", "SUKRARA_PENS[config=Debug] = YES"])
        #expect(settings.contains("\nSWIFT_ACTIVE_COMPILATION_CONDITIONS = PENS_$(SUKRARA_PENS) "))
    }

    /// Asking Siri, Shortcuts and Spotlight for the glucose is in no build, a debug one neither, until its answers are cured (#200): the flag
    /// is off, the module with those actions isn't linked, and nothing names it, its actions or its phrases without the flag.
    @Test func nobodyIsAskedForTheGlucoseYet() throws {
        let config = Self.phone.appending(path: "Config")
        let settings = try FileManager.default.contentsOfDirectory(at: config, includingPropertiesForKeys: nil)
            .filter { $0.pathExtension == "xcconfig" }.map { try String(contentsOf: $0, encoding: .utf8) }
            .joined(separator: "\n").split(separator: "\n")
        #expect(settings.filter { $0.hasPrefix("SUKRARA_ASKS") } == ["SUKRARA_ASKS = NO"])
        let conditions = settings.filter { $0.hasPrefix("SWIFT_ACTIVE_COMPILATION_CONDITIONS") }
        #expect(conditions.count == 2 && conditions.allSatisfy { $0.hasSuffix(" ASKS_$(SUKRARA_ASKS)") })
        let project = try String(
            contentsOf: Self.phone.appending(path: "Sukrara.xcodeproj/project.xcproj"), encoding: .utf8)
        #expect(project.contains("\"SukraraCore\"") && !project.contains("SukraraIntents"))
        let asking =
            #/SukraraIntents|AssistantDoor|GlucoseNowIntent|GlucosePeriodIntent|LastTreatmentsIntent|"Ask Siri"/#
        var files = 0
        for folder in ["App", "Shared", "Widget"] {
            let all = FileManager.default.enumerator(
                at: Self.phone.appending(path: folder), includingPropertiesForKeys: nil)
            for file in (all?.compactMap { $0 as? URL } ?? []) where file.pathExtension == "swift" {
                files += 1
                let left = Self.without("ASKS_YES", try String(contentsOf: file, encoding: .utf8))
                #expect(left.firstMatch(of: asking) == nil, "\(file.lastPathComponent)")
            }
        }
        #expect(files > 100)
    }

    /// `source` as it is compiled without `flag`.
    private static func without(_ flag: String, _ source: String) -> String {
        /// One for each `#if` around the line: whether it is in.
        var open: [Bool] = []
        return source.split(separator: "\n", omittingEmptySubsequences: false).filter { line in
            let words = line.trimmingCharacters(in: .whitespaces)
            if words.hasPrefix("#if ") {
                open.append(words != "#if \(flag)")
            } else if words == "#else" {
                // the other side of this flag is in; of another flag both are
                _ = open.popLast()
                open.append(true)
            } else if words == "#endif" {
                _ = open.popLast()
            }
            return !open.contains(false)
        }.joined(separator: "\n")
    }
}
