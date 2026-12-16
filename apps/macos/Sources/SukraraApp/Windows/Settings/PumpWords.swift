// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph

/// Whose word it is (contracts/pump/words.json; Android `PumpWords`): the connected pump's own name for its auto mode and
/// for its mode with less insulin. A title is the same for everybody, in the glossary's words; never another pump's.
enum PumpWords: CaseIterable {
    case miniMed, omnipod, tandem, plain

    /// The model id, or what its family's ids start with.
    private var model: String? {
        switch self {
        case .miniMed: "minimed_780g"
        case .omnipod: "omnipod_5"
        case .tandem: "tandem"
        case .plain: nil
        }
    }

    static func of(_ model: String?) -> PumpWords {
        allCases.first { w in w.model.map { model?.hasPrefix($0) == true } ?? false } ?? .plain
    }

    /// Its auto mode, as a sentence starts with it.
    var auto: String {
        switch self {
        case .miniMed: L10n.t("SmartGuard")
        case .omnipod: L10n.t("Automated Mode")
        case .tandem: L10n.t("Control-IQ")
        case .plain: L10n.t("Auto mode")
        }
    }

    /// Its mode with less insulin; nil = the plain row.
    var less: String? {
        switch self {
        case .miniMed: L10n.t("Temp Target")
        case .omnipod: L10n.t("Activity")
        case .tandem: L10n.t("Exercise")
        case .plain: nil
        }
    }

    /// A status's name and what it means.
    func status(_ kind: OverrideKind) -> (title: String, detail: String) {
        switch kind {
        case .stopped: (L10n.t("Insulin stopped"), L10n.t("Something failed, such as a blockage"))
        case .paused: (L10n.t("Insulin suspended"), L10n.t("You told the pump to stop"))
        case .limited: (L10n.t("Auto mode limited"), L10n.t("\(auto) is on but can't adjust to your glucose"))
        case .manual: (L10n.t("Manual mode"), L10n.t("\(auto) is off: you set the basal"))
        case .less:
            less.map { ($0, L10n.t("A higher glucose goal for a while, as for exercise")) }
                ?? (L10n.t("Mode with less insulin"), L10n.t("Such as Exercise, Activity or Temp Target"))
        case .bolus: (L10n.t("Bolus in progress"), L10n.t("How much has gone in so far"))
        case .extended: (L10n.t("Extended bolus"), L10n.t("How much is still to go in"))
        case .more: (L10n.t("Mode with more insulin"), L10n.t("Such as Eating Soon on AAPS"))
        default: (L10n.t("Sleep mode"), L10n.t("For the night, as on Tandem pumps"))
        }
    }

    /// The same on the pump status line, with *Basal at 0*, the line's alone.
    func line(_ kind: FloorKind) -> (title: String, detail: String) {
        guard let status = Self.statusOf[kind] else {
            return (L10n.t("Basal at 0"), L10n.t("\(auto) gives no basal for a while. It's normal"))
        }
        return self.status(status)
    }

    private static let statusOf: [FloorKind: OverrideKind] = [
        .stopped: .stopped, .paused: .paused, .limited: .limited, .manual: .manual, .less: .less, .more: .more,
        .sleep: .sleep,
    ]

    /// The statuses `source` can send beside the glucose: what its table says, else any its capabilities allow.
    static func sends(_ source: PumpSourceInfo) -> Set<OverrideKind> {
        let all = table[source.id] ?? Set(PumpLook.statuses)
        return source.caps.liveBolus ? all : all.subtracting([.bolus, .extended])
    }

    private static let table: [String: Set<OverrideKind>] = [
        "minimed": [.paused, .limited, .manual, .less], "omnipod5": [.limited, .manual, .less],
    ]

    /// The line's it can send: those, and *Basal at 0*, which Sukrara sees in its doses.
    static func line(_ source: PumpSourceInfo) -> Set<FloorKind> {
        let sent = sends(source)
        return Set(statusOf.filter { sent.contains($0.value) }.keys).union([.holding])
    }

    /// "Your MiniMed 780G doesn't send these".
    static func notSent(_ name: String?) -> String {
        name.map { L10n.t("Your \($0) doesn't send these") } ?? L10n.t("Your pump doesn't send these")
    }
}
