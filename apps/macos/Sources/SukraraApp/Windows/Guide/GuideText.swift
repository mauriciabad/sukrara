// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The *What the Symbols Mean* window's words: THE guide's (contracts/guide/guide.json `en`, the Spanish in the String Catalog;
/// GuideTextTests holds both to it). Looked up as they are (`L10n.raw`): a sentence may hold a "%".
enum GuideText {
    /// The window's title, the Help menu's item and Settings › General's button (Mac title case).
    static var title: String { L10n.t("What the Symbols Mean") }
    static var intro: String { L10n.raw("Made-up examples, drawn as your card draws them.") }

    /// A section's heading, in the window's language.
    static func section(_ id: String) -> String { L10n.raw(sectionEnglish(id)) }

    /// An item's sentence, in the window's language: also what VoiceOver reads for its picture.
    static func sentence(_ id: String) -> String { L10n.raw(english(id)) }

    static func sectionEnglish(_ id: String) -> String {
        switch id {
        case "rules": "How to read it"
        case "value": "The value"
        case "slots": "Beside the value"
        case "shape": "Active insulin"
        case "states": "The pump's states"
        case "chart": "The graph"
        case "pump-chart": "Your pump on the graph"
        default: id
        }
    }

    static func english(_ id: String) -> String {
        switch id {
        case "rule-pill": "A filled label under the value asks you to do something now."
        case "rule-colour": "Colour never speaks alone: a word, an icon or a shape says the same."
        case "rule-ring":
            "A ring ends: it shows the time left. A filled square doesn't: it shows the time since it began."
        case "rule-fill": "Blue fill is always active insulin: the more insulin, the deeper the blue."
        case "rule-octagon": "An octagon: the pump isn't working as usual. Grey is suspended, red is stopped."
        case "value": "Your newest glucose, in its range's colour."
        case "arrow": "Where it's heading: the steeper the arrow, the faster."
        case "late": "After a minute and a half, the reading's time shows under it."
        case "old": "Old: struck through and grey, with a circle instead of the arrow."
        case "no-readings": "No reading for 20 minutes: the time of the last one."
        case "tir": "Time in range over 7 days, and 30 days fainter. The ring shows each range's share."
        case "rewards": "A laurel from 90 % in range, flowers from 95 %, a crown at 100 %."
        case "last": "Your last treatment: the time since, the amounts, and a ring while it keeps alerts quiet."
        case "shape": "Your pump's active insulin, in units."
        case "shape-rate": "Under it, what the pump gives now; the shape sharpens as it gives more."
        case "shape-holding": "Round with 0/h: the pump holds insulin back by itself, as it should."
        case "shape-bolus": "A bolus going in: its ring fills up to the dose."
        case "shape-stopped": "Stopped by the pump: the label says what to fix."
        case "shape-old": "Grey and struck through: the pump's data is old."
        case "state-less": "Less insulin, such as Exercise or Temp Target: violet, with its value."
        case "state-more": "More insulin, such as Eating Soon: amber."
        case "state-sleep": "Sleep: indigo."
        case "state-limited": "Automation limited, until it's back."
        case "state-manual": "Manual mode: the pump doesn't adjust insulin by itself."
        case "state-extended": "An extended bolus: what's still to come, and its time left."
        case "chart-readings": "Each dot is a reading in its range's colour; the bands are your ranges."
        case "chart-column": "On the left, each range's share of the graph's hours, as piled dots."
        case "chart-treatments":
            "Triangles are insulin (hollow: long-acting), dots are carbs. The line is how long alerts stay quiet."
        case "chart-sensor": "The sensor's days left."
        case "chart-insulin": "The blue area is the active insulin graph: how much was still working at each moment."
        case "chart-floor":
            "Under it, the pump status line marks what isn't usual: insulin suspended or stopped, basal at 0, a mode."
        case "chart-bands":
            "Behind the curve, hatching is insulin suspended, dots are auto mode limited and a tint is a mode."
        case "chart-pump-marks":
            "On the treatment row: balls are a bolus the pump didn't confirm, a plate a meal announced by size, an icon a pump alarm."
        case "chart-parts": "Your pump's parts over the sensor's days: battery, insulin left and the set's days."
        default: id
        }
    }
}
