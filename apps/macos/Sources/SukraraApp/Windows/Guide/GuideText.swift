// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The *Graph and Metrics* window's words: THE guide's (contracts/guide/guide.json `en`, the Spanish in the String Catalog;
/// GuideTextTests holds both to it). Looked up as they are (`L10n.raw`): a sentence may hold a "%".
enum GuideText {
    /// The window's title, the Help menu's item and Settings › General's button (Mac title case).
    static let titleEnglish = "Graph and Metrics"
    static var title: String { L10n.raw(titleEnglish) }
    static let introEnglish = "Made-up examples, with your units and ranges."
    /// The window's first line.
    static var intro: String { L10n.raw(introEnglish) }
    static let summaryEnglish = "Your glucose, and everything beside it and on the graph"
    /// What the window is (Settings › General's button).
    static var summary: String { L10n.raw(summaryEnglish) }
    static let tipTitleEnglish = "Graph and metrics"
    static let tipEnglish = "Your glucose, and everything beside it and on the graph, with an example of each."
    /// The panel's tip about it.
    static var tipTitle: String { L10n.raw(tipTitleEnglish) }
    static var tip: String { L10n.raw(tipEnglish) }

    /// A section's heading, in the window's language.
    static func section(_ id: String) -> String { L10n.raw(sectionEnglish(id)) }

    /// An item's sentence, or what a symbol means, in the window's language: VoiceOver reads it for the picture.
    static func sentence(_ id: String) -> String? { english(id).map(L10n.raw) }

    /// A symbol's name, in the window's language.
    static func name(_ id: String) -> String? { nameEnglish(id).map(L10n.raw) }

    static func sectionEnglish(_ id: String) -> String {
        switch id {
        case "rules": "How to read it"
        case "value": "The value"
        case "slots": "Beside the value"
        case "shape": "Active insulin"
        case "chart": "The graph"
        case "marks": "Treatments"
        case "pump-chart": "Your pump on the graph"
        case "states": "Pump status"
        case "pump-marks": "Marks from your pump"
        case "left": "Time left"
        default: id
        }
    }

    /// A symbol's name in English, its row's in Settings where it has one; nil = the item isn't a symbol.
    static func nameEnglish(_ id: String) -> String? {
        switch id {
        case "metric-tir": "Time in range"
        case "metric-rewards": "Rewards"
        case "metric-gmi": "GMI"
        case "metric-average": "Average glucose"
        case "metric-cv": "Variability"
        case "metric-iob": "Active insulin"
        case "metric-last": "Last treatment"
        case "mark-rapid": "Rapid insulin"
        case "mark-long": "Long-acting insulin"
        case "mark-carbs": "Carbs"
        case "mark-note": "Notes"
        case "status-stopped": "Insulin stopped"
        case "status-paused": "Insulin suspended"
        case "status-holding": "Basal at 0"
        case "status-limited": "Auto mode limited"
        case "status-manual": "Manual mode"
        case "status-less": "Less insulin"
        case "status-more": "More insulin"
        case "status-sleep": "Sleep mode"
        case "metric-bolus": "Bolus in progress"
        case "metric-extended": "Extended bolus"
        case "mark-unconfirmed": "Bolus not confirmed"
        case "mark-meal-usual": "Meal announced by size"
        case "alarm-stopped": "Pump alarm: insulin stopped"
        case "alarm-signal": "Pump alarm: no sensor signal"
        case "alarm-automation": "Pump alarm: auto mode needs you"
        case "left-sensor": "Sensor"
        case "left-set": "Infusion set"
        case "left-reservoir": "Reservoir"
        case "left-battery": "Pump battery"
        default: nil
        }
    }

    /// An item's sentence in English, or what a symbol means; nil = the symbol's name says it all.
    static func english(_ id: String) -> String? {
        switch id {
        case "rule-pill": "A filled label under the value asks you to do something now."
        case "rule-colour": "Colour never speaks alone: a word, an icon or a shape says the same."
        case "rule-ring":
            "A ring ends: it shows the time left. A filled square doesn't: it shows the time since it began."
        case "rule-fill": "Blue fill is always active insulin: the more insulin, the deeper the blue."
        case "rule-octagon": "An octagon: the pump isn't working as usual. The status beside it says why."
        case "value": "Your newest glucose, in its range's colour."
        case "arrow": "Where it's heading: the steeper the arrow, the faster."
        case "late": "After a minute and a half, the reading's time shows under it."
        case "old": "Old: struck through and grey, with a circle instead of the arrow."
        case "no-readings": "No reading for 20 minutes: the time of the last one."
        case "metric-tir": "A ring of the time in each range"
        case "metric-rewards": "Laurel from 90%, flowers from 95%, crown at 100%"
        case "metric-gmi": "The A1c your average points to · goal: under 7%"
        case "metric-average": "The mean of your readings"
        case "metric-cv": "How much your glucose swings · goal: 36% or less"
        case "metric-iob": "Insulin still working, as your pump counts it"
        case "metric-last": "How long ago it was and how much. The ring is what's left of its automatic mute."
        case "shape-rate": "Under the number, what the pump gives now; the shape sharpens as it gives more."
        case "shape-holding": "Round with 0/h: basal at 0. It's normal."
        case "shape-stopped": "Insulin stopped: the label says what to fix."
        case "shape-old": "Grey and struck through: the pump's data is old."
        case "chart-readings": "Each dot is a reading in its range's colour; the bands are your ranges."
        case "chart-column": "On the left, each range's share of the graph's hours, as piled dots."
        case "chart-treatments": "Under it, your treatments. The line is how long alerts stay quiet."
        case "chart-insulin": "The blue area is the active insulin graph: how much was still working at each moment."
        case "chart-floor": "Under it, the pump status line shows each status while it lasts."
        case "chart-bands": "A status can also shade the graph above the line."
        case "status-stopped": "Something failed, such as a blockage"
        case "status-paused": "You told the pump to stop"
        case "status-holding": "Auto mode gives no basal for a while. It's normal"
        case "status-limited": "Auto mode is on but can't adjust to your glucose"
        case "status-manual": "Auto mode is off: you set the basal"
        case "status-less": "Such as Exercise, Activity or Temp Target"
        case "status-more": "Such as Eating Soon on AAPS"
        case "status-sleep": "For the night, as on Tandem pumps"
        case "metric-bolus": "How much has gone in so far"
        case "metric-extended": "How much is still to go in"
        case "mark-unconfirmed": "The pump didn't say whether it went in"
        case "mark-meal-usual": "The fuller the plate, the bigger the meal"
        case "left-sensor": "Until it ends, then past its end (−9m)"
        case "left-set": "Until you change it"
        case "left-reservoir": "Insulin left, and for how long"
        case "left-battery": "Charge left, and for how long"
        default: nil
        }
    }
}
