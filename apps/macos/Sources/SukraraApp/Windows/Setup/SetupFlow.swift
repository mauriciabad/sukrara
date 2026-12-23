// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The Mac's first-run walk as a pure state machine: Welcome → Do you have Sukrara on your phone? → Do you use an insulin
/// pump? → Source (both only when the Mac reads it itself: the pump decides how the glucose can arrive, and a followed
/// phone brings its own) → Follow (or Connect Juggluco / Nightscout / LibreLinkUp / Dexcom Share) → Alerts (thresholds confirmed explicitly) → Notifications → Open at login → Done. The Mac doesn't ask whose glucose (the owner, 2026-11-18). A Mac
/// that finished setup before the source question existed has it unfinished: the panel's *Finish Setup…* asks it.
/// Every step but the source's two can be skipped; a skipped step keeps "Finish setup" visible in the panel until it's
/// done. The step states persist under the schema key `setup.steps`.
public struct SetupFlow: Equatable, Sendable {
    public enum Step: String, CaseIterable, Codable, Sendable {
        case welcome, phone, pump, source, follow, alerts, notifications, openAtLogin
    }

    /// The walk's steps in this build: *Do you use an insulin pump?* only where Settings › Pump exists
    /// (`SettingsModel.pumpOffered`: debug builds until a pump source ships).
    public static var steps: [Step] { Step.allCases.filter { $0 != .pump || SettingsModel.pumpOffered } }

    public enum StepState: String, Codable, Sendable {
        case done, skipped
    }

    public private(set) var states: [Step: StepState]
    /// The step on screen; nil = the walk is over (Done page or closed).
    public private(set) var current: Step? {
        didSet { wentBack = false }
    }
    /// The last move was Back: the setup window slides the step in from the leading edge (forward: the trailing one).
    public private(set) var wentBack = false

    public init(states: [Step: StepState] = [:]) {
        self.states = states
        self.current = Self.steps.first { states[$0] == nil && !Self.passed($0, states) }
    }

    /// The walk was never finished or skipped through: open it at launch.
    public var isFirstRun: Bool { states.isEmpty }
    /// Steps left to do: skipped or never reached ("Finish setup" lists them; empty = setup complete).
    public var unfinished: [Step] {
        Self.steps.filter { $0 != .welcome && states[$0] != .done && !Self.passed($0, states) }
    }

    /// *Do you use an insulin pump?*, which a later step's answer went past (a followed phone brings its own; people who
    /// finished the walk before it existed): not asked (Android's `SetupMachine.passed`); *Choose Pump…* answers it.
    static func passed(_ step: Step, _ states: [Step: StepState]) -> Bool {
        guard step == .pump, states[step] == nil, let i = steps.firstIndex(of: step) else { return false }
        return steps.dropFirst(i + 1).contains { states[$0] != nil }
    }
    public var needsFinishing: Bool { !isFirstRun && !unfinished.isEmpty }
    public var isComplete: Bool { unfinished.isEmpty }

    public mutating func complete(_ step: Step) { record(step, .done) }
    public mutating func skip(_ step: Step) { record(step, .skipped) }

    /// Back to the previous step (Back button), over the steps in `over` (the source step when the phone is
    /// followed); the state of the step left stays as it was.
    public mutating func back(over: Set<Step> = []) {
        guard let c = current, let i = Self.steps.firstIndex(of: c) else { return }
        guard let previous = Self.steps[..<i].last(where: { !over.contains($0) }) else { return }
        current = previous
        wentBack = true
    }

    /// "Finish now" (the Done page): the first unfinished step.
    public mutating func resume() { current = unfinished.first }

    /// "Finish Setup…": the walk resumes exactly where it was left (the step on screen when the window closed; after a
    /// relaunch the first step not reached), never back at an earlier skipped step; once the walk is over, the first
    /// unfinished step. Android's home banner does the same (`SetupMachine.card`).
    public mutating func reopen() { if current == nil { resume() } }

    /// Jump to one step (Finish setup row → that step).
    public mutating func open(_ step: Step) { current = step }

    private mutating func record(_ step: Step, _ state: StepState) {
        // Skipping never overwrites a step already done (e.g. Follow done earlier, then walking past it again).
        if !(state == .skipped && states[step] == .done) { states[step] = state }
        let order = Self.steps
        guard let i = order.firstIndex(of: step) else { return }
        current = order.dropFirst(i + 1).first { states[$0] != .done && !Self.passed($0, states) }
    }

    // MARK: Persistence (`setup.steps`)

    public init(store: some SettingsStoring) {
        let data = store.value(MacSettings.setupSteps)
        let raw = (try? JSONDecoder().decode([String: StepState].self, from: data)) ?? [:]
        self.init(
            states: Dictionary(uniqueKeysWithValues: raw.compactMap { k, v in Step(rawValue: k).map { ($0, v) } }))
    }

    public func save(to store: some SettingsStoring) {
        let raw = Dictionary(uniqueKeysWithValues: states.map { ($0.key.rawValue, $0.value) })
        let e = JSONEncoder()
        e.outputFormatting = .sortedKeys
        store.set((try? e.encode(raw)) ?? Data(), for: MacSettings.setupSteps)
    }
}
