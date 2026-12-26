// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the map of how the glucose arrives is drawn from (`FlowMap`), as this iPhone knows it.
nonisolated struct Arrives: Equatable, Sendable {
    var source = SourceFacts()
    var link = LinkFacts()
    var why = WhyFacts()
    /// The followed person's name.
    var name: String?
    var hasReadings = false
    var pump = PumpState.none
    var sensor: FlowSensor?
    /// `ClinicSends`.
    var sends: [FlowSend] = []

    func state(at now: Date) -> FlowState {
        var state = FlowState(
            device: .phone, whose: whose, source: flowSource, pump: system.flatMap(Self.flow))
        state.name = name
        state.sensor = sensor
        state.sends = sends
        // iOS shows no app another's notifications: a 780G comes through CareLink alone
        state.notification = false
        guard let kind = source.kind else { return state }
        func say(_ link: FlowLink, _ now: FlowNow) { if now != .works { state.links[link] = now } }
        switch kind {
        case .sensor: say(.sensor, glucose)
        case .careLink: say(.careLink, glucose)
        case .libreLinkUp, .dexcomShare, .nightscout: say(.account, glucose)
        case .lanJuggluco: say(.juggluco, glucose)
        case .sukrara:
            state.otherSource = (link.status?.src).flatMap(FlowSource.init(rawValue:))
            // their phone is there, and what it reads gives nothing
            if isTheirSource { say(.otherSource, .broken) } else { say(.other, glucose) }
        }
        if let system, system.source?.rawValue != kind.catalog {
            switch system {
            case .miniMed: say(.careLink, pumpLink(now))
            // the map has one word for both accounts: the glucose's
            case .nightscout: if ![.libreLinkUp, .dexcomShare].contains(kind) { say(.account, pumpLink(now)) }
            default: say(.pumpApp, pumpLink(now))
            }
        }
        return state
    }

    private var whose: FlowWhose {
        switch source.person {
        case .yours: .yours
        case .theirs: .theirs
        case nil: .unsaid
        }
    }

    private var flowSource: FlowSource? { source.kind.flatMap { FlowSource(rawValue: $0.catalog) } }

    /// The pump that is on the card; one that isn't is never drawn.
    private var system: PumpSystem? { pump.source.flatMap { PumpSystem.of(pump: $0.id) } }

    private static func flow(_ system: PumpSystem) -> FlowPump? {
        switch system {
        case .tandem, .tandemMobi: .tandem
        default: FlowPump(rawValue: system.rawValue)
        }
    }

    private func pumpLink(_ now: Date) -> FlowNow {
        guard pump.status != nil else { return .waiting }
        return pump.link(Int64(now.timeIntervalSince1970)) == .fresh ? .works : .broken
    }

    /// Only what works may look as if glucose came, and nothing is broken before it ever did, unless something says why.
    private var glucose: FlowNow {
        switch why.state {
        case .live: hasReadings ? .works : .waiting
        case .connecting, .warmUp, .noLogic: .waiting
        case .sensorQuiet, .sensorSilent, .wearerQuiet: hasReadings ? .broken : .waiting
        case .otherSensor(let sensor): sensor.state.isOnItsWay ? .waiting : .broken
        case .sensorElsewhere, .sensorTaken, .bluetoothOff, .bluetoothRefused, .sensorEnded,
            .theirSource, .offline,
            .maintenance, .account, .otherVersion:
            .broken
        }
    }

    private var isTheirSource: Bool {
        switch why.state {
        case .theirSource, .maintenance, .sensorEnded, .warmUp: true
        default: false
        }
    }
}
