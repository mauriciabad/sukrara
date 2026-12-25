// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraAlerts
import SwiftUI
import Testing

@testable import SukraraApp

/// *Details…* beside *At night too* on an alert's sheet by day (#405). In this suite for its fields: see there.
extension TimeInTheWindowTests {
    /// The day's sheet closes and the night's opens; closed, neither comes back.
    @Test func detailsBesideTheLineOpensTheNight() async throws {
        let model = SettingsModel(
            store: scratchStore(), follow: FollowModel(status: .notFollowing, actions: nil), version: "0")
        model.settingsFrom = .custom
        model.alerts.update { $0.turnNight(on: true) }
        let h = try await Host(AlertsRangesPane(model: model).frame(width: 600, height: 2400))
        defer { h.close() }
        let on = NSAccessibility.Attribute(rawValue: "AXEnhancedUserInterface")
        NSApp.accessibilitySetValue(true, forAttribute: on)
        defer { NSApp.accessibilitySetValue(false, forAttribute: on) }

        func find(_ label: String, _ role: NSAccessibility.Role, in element: Any?) -> NSAccessibilityProtocol? {
            guard let e = element as? NSAccessibilityProtocol else { return nil }
            if e.accessibilityRole() == role, [e.accessibilityLabel(), e.accessibilityTitle()].contains(label) {
                return e
            }
            return (e.accessibilityChildren() ?? []).lazy.compactMap { find(label, role, in: $0) }.first
        }
        func press(_ label: String, in window: @autoclosure () -> NSWindow?) async throws {
            #expect(try await h.becomes { find(label, .button, in: window()?.contentView) != nil }, "no \(label)")
            #expect(find(label, .button, in: window()?.contentView)?.accessibilityPerformPress() == true, "\(label)")
        }
        try await press("Low alert details", in: h.window)
        #expect(try await h.becomes { h.window.attachedSheet != nil })
        let day = try #require(h.window.attachedSheet)
        try await press("Low alert at night", in: day)
        #expect(try await h.becomes { h.window.attachedSheet.map { $0 !== day } == true && !day.isVisible })
        let night = try #require(h.window.attachedSheet)
        // the night's own switch, and no way to itself
        #expect(try await h.becomes { find("Low alert at night", .checkBox, in: night.contentView) != nil })
        #expect(find("Low alert at night", .button, in: night.contentView) == nil)
        try await press("Done", in: night)
        #expect(try await h.becomes { h.window.attachedSheet == nil })
        try await Task.sleep(for: .milliseconds(500))
        #expect(h.window.attachedSheet == nil)
    }
}
