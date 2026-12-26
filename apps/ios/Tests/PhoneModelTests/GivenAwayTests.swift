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
        #expect(settings.contains("\nSWIFT_ACTIVE_COMPILATION_CONDITIONS = PENS_$(SUKRARA_PENS)\n"))
    }
}
