// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore

/// Where this iPhone sends the person's own glucose or treatments for their clinic, as the map of how the glucose arrives draws it
/// (`FlowState.sends`; Android's `clinicSends`): what each really gets, and whether it does.
nonisolated enum ClinicSends {
    static func of(_ source: SourceFacts, _ libreView: LibreViewFacts?, _ tidepool: TidepoolFacts?) -> [FlowSend] {
        guard source.person == .yours, let kind = source.kind else { return [] }
        return [libreView.flatMap { send($0) }, tidepool.flatMap { send($0, of: kind) }].compactMap(\.self)
    }

    private static func send(_ facts: LibreViewFacts) -> FlowSend? {
        // a glucose LibreView doesn't get isn't a break: the treatments still go
        let glucose = facts.sends.glucose && facts.readsSensor && facts.beside == nil
        guard facts.isOn, glucose || facts.sends.treatments else { return nil }
        let now: FlowNow
        switch facts.state {
        case .off, .signIn: return nil
        case .waiting, .libreAppUnknown: now = .waiting
        case .sent: now = .works
        case .signInAgain, .otherDevice, .libreAppStopped, .behind, .failing: now = .broken
        }
        return FlowSend(.libreView, glucose: glucose, now: now)
    }

    private static func send(_ facts: TidepoolFacts, of kind: SourceKind) -> FlowSend? {
        let goes =
            switch kind {
            // maybe a service sends the glucose there itself: the person says it doesn't
            case .nightscout, .careLink: facts.sends.fromSource
            case .libreLinkUp: facts.sends.fromLibreLinkUp
            case .dexcomShare: facts.sends.fromDexcom
            case .sensor, .sukrara, .lanJuggluco: true
            }
        let glucose = facts.sends.glucose && goes
        guard facts.isOn, glucose || facts.sends.treatments else { return nil }
        let now: FlowNow
        switch facts.state {
        case .off, .signIn, .sameAsSource: return nil
        case .waiting, .beside: now = .waiting
        case .sent: now = .works
        case .signInAgain, .failing: now = .broken
        }
        return FlowSend(.tidepool, glucose: glucose, now: now)
    }
}
