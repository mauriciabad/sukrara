// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// What Siri, Shortcuts and Spotlight ask (`AssistantQuestion`), answered from what the card, the log and the Glucose Report show.
/// The sentences are the assistants' own (`AssistantAnswer`), the same as on the Mac. It needs no screen.
/// Asked only where SUKRARA_ASKS is on (Config/Shared.xcconfig); `aloud`, the control's, always.
struct AskedGlucose {
    let logic: LiveLogic
    let model: AppModel
    /// What whoever holds this iPhone sees anyway: unlocked, all of it.
    var sees: () async -> InSight = { .all }
    /// How long an answer waits for what is still to come (s): Siri gives up on an app that says nothing for about ten seconds.
    var patience: TimeInterval = 4
    /// The language it answers in: the app's, its numbers as a voice reads them.
    var words = CardWords.spoken

    enum InSight: Sendable {
        /// Unlocked, or locked with the Live Activity, which has the person's name.
        case all
        /// Locked with a Lock Screen widget: the glucose, and nobody's name.
        case nameless
        /// Locked, and nothing there shows the glucose: nobody hears it either.
        case nothing
    }

    /// What *Read Glucose Aloud* says.
    func aloud() async -> String {
        let seen = await sees()
        guard seen != .nothing else { return QuickWords.unlockFirst }
        await freshen()
        return model.spokenGlucose(named: seen == .all, words)
    }

    func answer(_ question: AssistantQuestion) async -> AssistantReply {
        let seen = await sees()
        guard seen != .nothing else { return AssistantReply(QuickWords.unlockFirst, error: true) }
        if case .treatments = question { await freshen(log: true) } else { await freshen() }
        let readings: [Reading]
        if case .period(let period) = question { readings = await stored(period) } else { readings = [] }
        return await Self.said(question, model.assistantFacts(readings, named: seen == .all, words))
    }

    /// iOS may have started Sukrara for just this: an account or a site is asked, and a sensor that is due is waited for, a moment.
    /// `log`: also where the glucose kept from before is new and the treatments weren't read since that start. Another Sukrara's come
    /// apart from its glucose: they are waited for too.
    func freshen(log: Bool = false) async {
        let end = ContinuousClock.now + .seconds(patience)
        await logic.settled()
        let isDue = model.readings.last.map { model.now.timeIntervalSince1970 - $0.t > Self.due } ?? true
        if isDue || (log && !model.hasReadTheLog) {
            await logic.wake(atMost: patience)
        }
        while log, model.source.kind == .sukrara, !model.hasReadTheLog, ContinuousClock.now < end, !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(100))
        }
    }

    /// A sensor's next reading should be here (s).
    private static let due: TimeInterval = 75

    /// Those of `period` and a bit before: *last night* reaches back two days at most.
    private func stored(_ period: AssistantQuestion.Period) async -> [Reading] {
        guard let history = model.glucose.history else { return [] }
        let days = Double(period.days ?? 2) + 1
        return await logic.readings(of: history, from: model.now.addingTimeInterval(-days * 86_400), to: model.now)
            .map { Reading(t: Date(timeIntervalSince1970: $0.t), mgdl: $0.sgv) }
    }

    /// Up to 90 days of readings are counted: beside the main thread.
    @concurrent nonisolated private static func said(_ question: AssistantQuestion, _ facts: AssistantFacts) async
        -> AssistantReply
    { AssistantAnswer.of(question, facts) }
}

extension AppModel {
    /// `readings`: those of the period asked about; `named`: another person's name may be said.
    fileprivate func assistantFacts(_ readings: [Reading], named: Bool, _ words: CardWords)
        -> AssistantFacts
    {
        let night = alerts.rules.night
        return AssistantFacts(
            whose: whose(named: named), ready: isReady && glucose.history != nil, card: card(at: now),
            readings: readings,
            treatments: treatments, log: assistantLog, config: look.config, unit: look.unit,
            night: (night.from, night.to),
            // one that is used and silent now too
            automaticInsulin: pump.source != nil || pumpUse.usesPump,
            // the card would only say that nothing comes
            reason: source.kind == nil || source.lacksSensor ? Words.lock(.noSensor) : nil,
            clockBehind: why.state.isClock, words: words)
    }

    /// What was logged on the site or in the account is here, or none is to come from there.
    fileprivate var hasReadTheLog: Bool {
        switch source.kind {
        case .nightscout: accounts[.nightscout]?.bothWays == false || accounts[.nightscout]?.treatmentsRead != nil
        case .careLink: accounts[.careLink]?.treatmentsRead != nil
        case .sukrara: hasTheirLog
        case .sensor, .libreLinkUp, .dexcomShare, .lanJuggluco, nil: true
        }
    }

    /// Whether what the person logs elsewhere comes here: *none* is only said where this iPhone can know.
    private var assistantLog: AssistantFacts.Log {
        switch source.kind {
        // beside a sensor no pump's boluses come here, only what is logged
        case .sensor: return pumpUse.usesPump ? .here : .own
        case .libreLinkUp, .dexcomShare, .lanJuggluco: return .here
        case .careLink:
            return .arrives(
                from: (accounts[.careLink]?.treatmentsRead?.lowerBound ?? now).timeIntervalSince1970, read: true)
        case .nightscout:
            let site = accounts[.nightscout]
            guard site?.bothWays != false else { return .here }
            return .site(
                site?.treatmentsRead.map { $0.lowerBound.timeIntervalSince1970...$0.upperBound.timeIntervalSince1970 })
        case .sukrara, nil: return .arrives(read: hasReadTheLog)
        }
    }

    /// Another person's glucose is never answered as if it were yours: their name, or where it comes from. A name that is an address
    /// (someone's email) isn't told.
    fileprivate func whose(named: Bool) -> AssistantFacts.Whose? {
        guard isFollowing else { return nil }
        guard named, let name = spokenName, !AssistantAnswer.hasAddress(name) else {
            return .source(Words.name(source.kind))
        }
        return .person(name)
    }
}

nonisolated extension WhyFacts.State {
    /// This iPhone's clock is behind: the last value looks newer than it is.
    fileprivate var isClock: Bool { if case .account(let trouble) = self { trouble.isClock } else { false } }
}
