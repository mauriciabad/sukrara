// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents
import SukraraCore

// The questions of contracts/assistants as actions of the system: Spotlight and Shortcuts on the Mac, and what the iPhone
// app builds its Siri phrases on. Names and options are the list's (`AssistantIntentsTests`), the answers `AssistantAnswer`'s.
// The texts' Spanish is Bundle/es.lproj/Assistants.strings: the system reads it from the app, not from this module.

/// For the app that links this module (Xcode finds the intents through it).
public struct SukraraIntentsPackage: AppIntentsPackage {}

/// Who answers: the app sets it at its start.
@MainActor public enum AssistantDoor {
    public static var answer: @MainActor (AssistantQuestion) async -> AssistantReply = { question in
        // the action opened the app, and its start isn't over
        for _ in 0..<100 where !isSet { try? await Task.sleep(for: .milliseconds(100)) }
        return isSet ? await answer(question) : .closed()
    }
    {
        didSet { isSet = true }
    }
    private static var isSet = false
}

/// No value: the shortcut stops here and says why.
struct NoAnswer: Error, CustomLocalizedStringResourceConvertible {
    let why: String
    var localizedStringResource: LocalizedStringResource { "\(why)" }
}

@MainActor private func said(_ question: AssistantQuestion) async throws -> String {
    let reply = await AssistantDoor.answer(question)
    guard !reply.error else { throw NoAnswer(why: reply.text) }
    return reply.text
}

public struct GlucoseNowIntent: AppIntent {
    public static let title = LocalizedStringResource("Glucose now", table: "Assistants")
    public static let description = IntentDescription(
        LocalizedStringResource("The value, its trend, its range and how old it is.", table: "Assistants"))
    #if os(iOS)
        /// Whoever holds the locked iPhone can read it on its Lock Screen (widgets, Live Activity); whether Siri answers a locked
        /// iPhone at all is iOS's own switch.
        public static let authenticationPolicy = IntentAuthenticationPolicy.alwaysAllowed
    #else
        public static let authenticationPolicy = IntentAuthenticationPolicy.requiresLocalDeviceAuthentication
    #endif

    public init() {}

    public func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog {
        let text = try await said(.now)
        return .result(value: text, dialog: "\(text)")
    }
}

public struct GlucosePeriodIntent: AppIntent {
    public static let title = LocalizedStringResource("Glucose over a period", table: "Assistants")
    public static let description = IntentDescription(
        LocalizedStringResource(
            "The average, the time in range, the lowest and highest value and the lows.", table: "Assistants"))
    #if os(iOS)
        /// Days of it, and the log, are on no Lock Screen.
        public static let authenticationPolicy = IntentAuthenticationPolicy.requiresAuthentication
    #else
        public static let authenticationPolicy = IntentAuthenticationPolicy.requiresLocalDeviceAuthentication
    #endif

    @Parameter(title: LocalizedStringResource("Period", table: "Assistants"), default: .today)
    public var period: AssistantPeriodChoice

    public static var parameterSummary: some ParameterSummary { Summary("Glucose: \(\.$period)", table: "Assistants") }

    public init() {}

    public func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog {
        let text = try await said(.period(period.asked))
        return .result(value: text, dialog: "\(text)")
    }
}

public struct LastTreatmentsIntent: AppIntent {
    public static let title = LocalizedStringResource("Last treatments", table: "Assistants")
    public static let description = IntentDescription(
        LocalizedStringResource(
            "The insulin and carbs logged in the last hours, with their totals.", table: "Assistants"))
    #if os(iOS)
        /// Days of it, and the log, are on no Lock Screen.
        public static let authenticationPolicy = IntentAuthenticationPolicy.requiresAuthentication
    #else
        public static let authenticationPolicy = IntentAuthenticationPolicy.requiresLocalDeviceAuthentication
    #endif

    @Parameter(title: LocalizedStringResource("Hours back", table: "Assistants"), default: 24, inclusiveRange: (1, 72))
    public var hours: Int
    @Parameter(title: LocalizedStringResource("Kind", table: "Assistants"))
    public var kind: AssistantKind?

    public static var parameterSummary: some ParameterSummary {
        Summary("Treatments of the last \(\.$hours) hours", table: "Assistants") { \.$kind }
    }

    public init() {}

    public func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog {
        let text = try await said(
            .treatments(hours: hours, kind: kind.flatMap { Treatment.Kind(rawValue: $0.rawValue) }))
        return .result(value: text, dialog: "\(text)")
    }
}

/// `AssistantPeriod`, as a choice in Shortcuts and in Siri's phrases. Its own enum: Xcode writes no actions for one of another module.
public enum AssistantPeriodChoice: String, AppEnum {
    case lastNight = "last_night"
    case today, yesterday
    case days7 = "7_days"
    case days14 = "14_days"
    case days30 = "30_days"
    case days90 = "90_days"

    var asked: AssistantPeriod {
        switch self {
        case .lastNight: .lastNight
        case .today: .today
        case .yesterday: .yesterday
        case .days7: .days7
        case .days14: .days14
        case .days30: .days30
        case .days90: .days90
        }
    }

    public static let typeDisplayRepresentation = TypeDisplayRepresentation(
        name: LocalizedStringResource("Period", table: "Assistants"))
    public static let caseDisplayRepresentations: [AssistantPeriodChoice: DisplayRepresentation] = [
        .lastNight: DisplayRepresentation(title: LocalizedStringResource("Last night", table: "Assistants")),
        .today: DisplayRepresentation(title: LocalizedStringResource("Today", table: "Assistants")),
        .yesterday: DisplayRepresentation(title: LocalizedStringResource("Yesterday", table: "Assistants")),
        .days7: DisplayRepresentation(title: LocalizedStringResource("Last 7 days", table: "Assistants")),
        .days14: DisplayRepresentation(title: LocalizedStringResource("Last 14 days", table: "Assistants")),
        .days30: DisplayRepresentation(title: LocalizedStringResource("Last 30 days", table: "Assistants")),
        .days90: DisplayRepresentation(title: LocalizedStringResource("Last 90 days", table: "Assistants")),
    ]
}

/// `AssistantQuestion.kinds`, as a choice in Shortcuts.
public enum AssistantKind: String, AppEnum {
    case rapid, long, carbs

    public static let typeDisplayRepresentation = TypeDisplayRepresentation(
        name: LocalizedStringResource("Kind", table: "Assistants"))
    public static let caseDisplayRepresentations: [AssistantKind: DisplayRepresentation] = [
        .rapid: DisplayRepresentation(title: LocalizedStringResource("Rapid insulin", table: "Assistants")),
        .long: DisplayRepresentation(title: LocalizedStringResource("Long-acting insulin", table: "Assistants")),
        .carbs: DisplayRepresentation(title: LocalizedStringResource("Carbs", table: "Assistants")),
    ]
}
