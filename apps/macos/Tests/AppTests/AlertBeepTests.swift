// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Foundation
import Testing

@testable import SukraraApp

/// #364: a test or a render never makes a sound on the Mac it runs on, where someone listens for real alerts.
@Suite struct AlertBeepTests {
    @Test func onlyTheAppMakesSounds() {
        let render = SnapshotRequest(surface: "windows", outputDirectory: URL(fileURLWithPath: "/tmp"))
        #expect(LaunchMode.normal.makesSound)
        #expect([LaunchMode.test, .fixture, .snapshot(render)].allSatisfy { !$0.makesSound })
    }

    /// AppKit's beep is off in this process.
    @Test func macOSDoesntBeepInATest() {
        _ = TestApp.shared
        #expect(!AlertBeep.isOn)
        AlertBeep.follow(.normal)
        #expect(!AlertBeep.isOn, "never turned back on")
    }

    /// A test that opens a window takes AppKit from `TestApp`: AppKit beeps at any key or click nothing answers.
    @Test func everyTestWithAWindowIsSilent() throws {
        let tests = LocalizationTests.macRoot.appending(path: "Tests")
        let files = try #require(FileManager.default.enumerator(at: tests, includingPropertiesForKeys: nil))
            .compactMap { $0 as? URL }
            .filter {
                $0.pathExtension == "swift"
                    && !["TestApp.swift", "AlertBeepTests.swift"].contains($0.lastPathComponent)
            }
        #expect(files.count > 50)
        for file in files {
            let code = try String(contentsOf: file, encoding: .utf8).split(separator: "\n")
                .filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }.joined(separator: "\n")
            #expect(!code.contains("NSApplication.shared"), "\(file.lastPathComponent): TestApp.shared")
            if code.contains(/\b(NS(Window|Panel|HostingController)|AppWindows)\(|\bNSApp\./) {
                #expect(code.contains("TestApp.shared"), "\(file.lastPathComponent): TestApp.shared first")
            }
        }
    }
}
