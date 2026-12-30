// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What an assistant asks (contracts/assistants/actions.json, its reading half: nothing here logs, changes or mutes).
/// The Mac's ChatGPT and Claude (`AssistantProtocol`), Spotlight and Shortcuts (`SukraraIntents`) all end here;
/// `AssistantAnswer` (SukraraGraph) answers.
public enum AssistantQuestion: Equatable, Sendable {
    case now
    case period(Period)
    /// The treatments of the last `hours`, all kinds or one.
    case treatments(hours: Int, kind: Treatment.Kind?)

    public static let hours = 1...72
    public static let defaultHours = 24
    /// The kinds that can be asked for: a note is someone's free text, which a model could take for an order.
    public static let kinds: [Treatment.Kind] = [.rapid, .long, .carbs]

    /// The question a tool call means; nil = the action isn't known or an argument isn't one of its own.
    public init?(action: String, arguments: [String: Any]) {
        let known: Set<String> =
            switch AssistantAction(rawValue: action) {
            case .glucoseNow, nil: []
            case .glucosePeriod: ["period"]
            case .lastTreatments: ["hours", "kind"]
            }
        // `days: 3` isn't *today*: an answer to something else would be taken for the one asked for
        guard known.isSuperset(of: arguments.keys) else { return nil }
        switch (AssistantAction(rawValue: action), arguments) {
        case (.glucoseNow, _): self = .now
        case (.glucosePeriod, let a):
            guard let given = a["period"] else { self = .period(.today); return }
            guard let period = (given as? String).flatMap(Period.init(rawValue:)) else { return nil }
            self = .period(period)
        case (.lastTreatments, let a):
            var hours = Self.defaultHours, kind: Treatment.Kind?
            if let given = a["hours"] {
                guard let n = given as? Double, let whole = Int(exactly: n), Self.hours.contains(whole) else {
                    return nil
                }
                hours = whole
            }
            if let given = a["kind"] {
                guard let k = (given as? String).flatMap(Treatment.Kind.init(rawValue:)), Self.kinds.contains(k) else {
                    return nil
                }
                kind = k
            }
            self = .treatments(hours: hours, kind: kind)
        case (nil, _): return nil
        }
    }
}

/// The actions that only read, by their ids in contracts/assistants/actions.json.
public enum AssistantAction: String, CaseIterable, Sendable {
    case glucoseNow = "glucose_now"
    case glucosePeriod = "glucose_period"
    case lastTreatments = "last_treatments"
}

extension AssistantQuestion {
    public enum Period: String, CaseIterable, Sendable {
        case lastNight = "last_night"
        case today, yesterday
        case days7 = "7_days"
        case days14 = "14_days"
        case days30 = "30_days"
        case days90 = "90_days"

        /// The whole days back from now; nil = a night or a calendar day.
        public var days: Int? {
            switch self {
            case .lastNight, .today, .yesterday: nil
            case .days7: 7
            case .days14: 14
            case .days30: 30
            case .days90: 90
            }
        }
    }
}

/// What Sukrara answers: a finished text. `error` = there is no such value, and the text has no glucose in it (a model
/// told "ok" with unusable data makes up an answer; told "error" it says so: docs/69 "Rules for every assistant").
public struct AssistantReply: Codable, Equatable, Sendable {
    public var text: String
    public var error: Bool

    public init(_ text: String, error: Bool = false) {
        self.text = text
        self.error = error
    }
}

/// The answers that aren't about glucose: why there is none, and what the person can do. English and Spanish.
extension AssistantReply {
    private static func said(_ en: String, _ es: String, _ language: AppLanguage) -> AssistantReply {
        AssistantReply(language == .es ? es : en, error: true)
    }

    /// The iPhone's is started by the question itself: it only wasn't ready in time.
    public static func closed(_ language: AppLanguage = .current) -> AssistantReply {
        #if os(iOS)
            silent(language)
        #else
            said(
                "Sukrara isn't open on this Mac, so there is no glucose to tell. Open Sukrara and ask again.",
                "Sukrara no está abierta en este Mac, así que no hay glucosa que decir. Abre Sukrara y pregunta otra vez.",
                language)
        #endif
    }

    /// Sukrara has the question and didn't answer in time.
    public static func silent(_ language: AppLanguage = .current) -> AssistantReply {
        said(
            "Sukrara didn't answer in time. Ask again.", "Sukrara no ha respondido a tiempo. Pregunta otra vez.",
            language)
    }

    /// contracts/assistants/actions.json `off`, and where it is turned on.
    public static func off(_ language: AppLanguage = .current) -> AssistantReply {
        said(
            "This is turned off in Sukrara. It is turned on in Sukrara on this Mac: Settings › Assistants.",
            "Esto está desactivado en Sukrara. Se activa en Sukrara, en este Mac: Ajustes › Asistentes.", language)
    }

    public static func notConnected(_ language: AppLanguage = .current) -> AssistantReply {
        said(
            "This app isn't connected to Sukrara any more. Connect it again in Sukrara on this Mac: Settings › Assistants.",
            "Esta app ya no está conectada a Sukrara. Conéctala otra vez en Sukrara, en este Mac: Ajustes › Asistentes.",
            language)
    }

    /// Not one of the questions, or not one of its options.
    public static func unknown(_ language: AppLanguage = .current) -> AssistantReply {
        said(
            "Sukrara doesn't know that question or one of its options.",
            "Sukrara no conoce esa pregunta o una de sus opciones.", language)
    }

    /// `SukraraMCP` from before an update is still running.
    public static func updated(_ language: AppLanguage = .current) -> AssistantReply {
        said(
            "Sukrara was updated. Quit this app and open it again.",
            "Sukrara se ha actualizado. Sal de esta app y ábrela otra vez.", language)
    }
}
