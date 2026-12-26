// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// One of the card's choices that Android and the Mac keep as a text (contracts/settings/settings.json), by its id there: the
/// settings file and the followers' devices get it in the same words.
nonisolated struct LookText: Sendable {
    let id: String
    let read: @Sendable (GraphConfig) -> String
    /// False: `text` is none of its values, and nothing changed.
    let take: @Sendable (_ config: inout GraphConfig, _ text: String) -> Bool

    static let all: [LookText] = [
        LookText("graph.arrowStyle", \.arrows), LookText("glucose.trend", \.trend),
        LookText("glucose.trendSame", \.trendSame), LookText("graph.ringRange", \.ringRange),
        LookText("graph.metricsSide", \.mainLeft, no: "right", yes: "left"),
        LookText("graph.temporaryPlace", \.temporaryBefore, no: "after", yes: "before"),
        LookText("graph.metricsFit", \.metricsSmaller, no: "fewer", yes: "smaller"),
        LookText("graph.metricsCount", { "\($0.metricsShown)" }) { config, text in
            // settings-ok: an enum's four values
            guard let count = Int(text), (0...3).contains(count) else { return false }
            config.metricsShown = count
            return true
        },
        // empty = by the pump
        LookText("graph.slots", { $0.slots.map(GraphConfig.slotsText) ?? "" }) { config, text in
            guard !text.isEmpty else {
                config.slots = nil
                return true
            }
            guard let slots = GraphConfig.parseSlots(text) else { return false }
            config.slots = slots
            return true
        },
        LookText("graph.ringOrder", { GraphConfig.ringOrderText($0.ringOrder) }) { config, text in
            guard let order = GraphConfig.parseRingOrder(text) else { return false }
            config.ringOrder = order
            return true
        },
        LookText("pump.statusMetrics", { PumpLook.statusesText($0.pump.statuses) }) { config, text in
            config.pump.statuses = PumpLook.statuses(text)
            return true
        },
        LookText("graph.marks", \.marks.settingsText) { config, text in
            // a kind it doesn't name keeps its standard: a text without any is none
            guard MarkShow.kindIds.contains(where: { text.contains("\($0):") }) else { return false }
            config.marks = MarkShow.parseSettings(text)
            return true
        },
        // empty = none
        LookText("graph.lines", { GraphConfig.linesText($0.lines) }) { config, text in
            let lines = GraphConfig.parseLines(text)
            guard !lines.isEmpty || text.isEmpty else { return false }
            config.lines = lines
            return true
        },
    ]

    private init(
        _ id: String, _ read: @escaping @Sendable (GraphConfig) -> String,
        take: @escaping @Sendable (inout GraphConfig, String) -> Bool
    ) {
        (self.id, self.read, self.take) = (id, read, take)
    }

    private init<Choice: RawRepresentable<String>>(
        _ id: String, _ at: WritableKeyPath<GraphConfig, Choice> & Sendable
    ) {
        self.init(id, { $0[keyPath: at].rawValue }) { config, text in
            guard let choice = Choice(rawValue: text) else { return false }
            config[keyPath: at] = choice
            return true
        }
    }

    private init(
        _ id: String, _ at: WritableKeyPath<GraphConfig, Bool> & Sendable, no: String, yes: String
    ) {
        self.init(id, { $0[keyPath: at] ? yes : no }) { config, text in
            guard text == no || text == yes else { return false }
            config[keyPath: at] = text == yes
            return true
        }
    }
}

/// How long a treatment stays beside the glucose: hours in every file, seconds here.
nonisolated struct LookHours: Sendable {
    let id: String
    let at: WritableKeyPath<LastShown, TimeInterval> & Sendable
    let format: NumberSpec

    static let all = [
        LookHours(id: "graph.lastRapidHours", at: \.rapid, format: SettingsSpec.rapidHours),
        LookHours(id: "graph.lastCarbsHours", at: \.carbs, format: SettingsSpec.carbsHours),
    ]

    func read(_ config: GraphConfig) -> Double { config.lastShown[keyPath: at] / 3600 }
    func take(_ config: inout GraphConfig, _ hours: Double) {
        config.lastShown[keyPath: at] = format.coerce(hours) * 3600
    }
}
