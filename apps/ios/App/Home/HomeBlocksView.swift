// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// The blocks between the card and the log (`HomeBlock.of` says which).
struct HomeBlocks: View {
    let now: Date
    @Binding var path: [HomeRoute]
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let blocks = HomeBlock.of(
            why: model.why, alerts: model.alerts, phone: model.phone, treatments: model.treatments,
            oneTap: model.oneTap, logsInOneTap: model.logsInOneTap, now: now)
        ForEach(blocks) { block in
            Section {
                BlockView(block: block, now: now, path: $path)
                    .listRowInsets(EdgeInsets(top: 14, leading: 16, bottom: 16, trailing: 16))
                    .listRowBackground(Color.group)
            }
        }
        .animation(reduceMotion ? nil : .default, value: blocks)
        .onChange(of: ringing(blocks)) { _, kind in
            // an open app shows no notification: the block is the alert, so VoiceOver says that it came
            if let kind { AccessibilityNotification.Announcement(Words.alert(kind)).post() }
        }
    }

    private func ringing(_ blocks: [HomeBlock]) -> AlertKind? {
        for case .alert(let kind, _, _, _) in blocks { return kind }
        return nil
    }
}

private struct BlockView: View {
    let block: HomeBlock
    let now: Date
    @Binding var path: [HomeRoute]

    var body: some View {
        switch block {
        case .alert(let kind, let minutes, let relaxed, let quickCarbs):
            AlertBlock(kind: kind, everyMin: minutes, isRelaxed: relaxed, hasQuickCarbs: quickCarbs)
        case .treated(let kind, let entry, let until, let undo):
            TreatedBlock(kind: kind, entry: entry, until: until, undo: undo, now: now)
        case .sideMuted(let kind, let until): SideMutedBlock(kind: kind, until: until, now: now)
        case .muted(let mute): MutedBlock(mute: mute, now: now)
        case .noReadings(let state, let canMute): NoReadingsBlock(state: state, canMute: canMute, path: $path)
        case .warmUp(let until): WarmUpBlock(until: until)
        case .cantRing(let notifications, let alarms): CantRingBlock(notifications: notifications, alarms: alarms)
        case .noLogic: NoLogicBlock()
        }
    }
}

/// A block: its mark, what it is, one line, its buttons.
private struct Block<Mark: View, Buttons: View>: View {
    let title: Text
    let line: Text?
    @ViewBuilder let mark: Mark
    @ViewBuilder let buttons: Buttons

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                mark.font(.title3).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    title.font(.headline).accessibilityAddTraits(.isHeader)
                    if let line { line.font(.subheadline).foregroundStyle(.secondary) }
                }
            }
            buttons
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

extension AlertKind {
    /// The level's own mark; the trend's and *No Readings*' are SF Symbols.
    var mark: IconTile.Mark {
        switch self {
        case .veryLow: .own("dia-very-low")
        case .low: .own("dia-low")
        case .high: .own("dia-high")
        case .veryHigh: .own("dia-very-high")
        case .extremelyHigh: .own("dia-extremely-high")
        case .fallingFast: .symbol("arrow.down")
        case .risingFast: .symbol("arrow.up")
        case .noData: .symbol("antenna.radiowaves.left.and.right.slash")
        }
    }

    var tint: Color {
        switch self {
        case .veryLow, .low, .fallingFast: .low
        case .high, .veryHigh, .extremelyHigh, .risingFast: .caution
        case .noData: .secondary
        }
    }
}

/// An alert's mark, bare, in its colour.
private struct AlertMark: View {
    let kind: AlertKind
    @ScaledMetric(relativeTo: .title3) private var side: CGFloat = 27

    var body: some View {
        Group {
            switch kind.mark {
            case .own(let name): Image(name).resizable().scaledToFit().frame(width: side, height: side)
            case .symbol(let name): Image(systemName: name)
            }
        }
        .foregroundStyle(kind.tint)
    }
}

private struct AlertBlock: View {
    let kind: AlertKind
    let everyMin: Int
    let isRelaxed: Bool
    let hasQuickCarbs: Bool
    @Environment(AppModel.self) private var model
    @State private var isWorking = false
    @State private var logged = 0
    @State private var problem: Problem?

    var body: some View {
        Block(title: Text(verbatim: Words.alert(kind)), line: Text(verbatim: Words.repeats(everyMin: everyMin))) {
            AlertMark(kind: kind)
        } buttons: {
            if hasQuickCarbs {
                ButtonPair {
                    ForEach([15.0, 20.0], id: \.self) { grams in
                        Button {
                            log(grams)
                        } label: {
                            WideLabel(verbatim: Words.carbs(grams), symbol: "circle.fill")
                        }
                        .blockButton(.carbs)
                    }
                }
            }
            ButtonPair {
                Button {
                    act { isRelaxed ? await model.repeatAsUsual(kind.side) : await model.repeatLess(kind.side) }
                } label: {
                    WideLabel(isRelaxed ? "Repeat as Usual" : "Repeat Less", symbol: "repeat")
                }
                .blockButton()
                MuteSideMenu(side: kind.side, title: "Mute", symbol: "bell.slash", problem: $problem)
            }
        }
        .sensoryFeedback(.success, trigger: logged)
        .problemAlert($problem)
    }

    /// One tap, one entry: the block turns into the other once it is stored.
    private func log(_ grams: Double) {
        act {
            let problem = await model.logCarbs(grams)
            if problem == nil { logged += 1 }
            return problem
        }
    }

    private func act(_ work: @escaping () async -> Problem?) {
        guard !isWorking else { return }
        isWorking = true
        Task {
            problem = await work()
            isWorking = false
        }
    }
}

/// *Mute* of one side, for a time.
private struct MuteSideMenu: View {
    let side: AlertSide
    let title: LocalizedStringKey
    let symbol: String?
    @Binding var problem: Problem?
    @Environment(AppModel.self) private var model

    var body: some View {
        Menu {
            Section(title) {
                ForEach(AlertLimits.mutePresets, id: \.self) { minutes in
                    Button {
                        Task { problem = await model.mute(side, minutes: minutes) }
                    } label: {
                        Text(verbatim: MuteCopy.choice(minutes))
                    }
                }
            }
        } label: {
            WideLabel(title, symbol: symbol)
        }
        .menuOrder(.fixed)
        .blockButton()
    }
}

/// Quiet because of what was logged: how long, *Undo* for what was logged here in one tap, and the way back to the alert.
private struct TreatedBlock: View {
    let kind: AlertKind
    let entry: Treatment
    let until: Date
    let undo: LogChange?
    let now: Date
    @Environment(AppModel.self) private var model
    @State private var takesTouches = false
    @State private var problem: Problem?

    var body: some View {
        Block(
            title: Text("\(Words.treatment(entry)) logged"),
            line: Text(verbatim: Words.muted(kind.side, until: until, now: now))
        ) {
            KindMark(kind: entry.k)
        } buttons: {
            ButtonPair {
                if let undo {
                    Button {
                        Task { problem = await model.undo(undo) }
                    } label: {
                        WideLabel("Undo", symbol: "arrow.uturn.backward")
                    }
                    .blockButton(.accentColor)
                }
                Button {
                    Task { problem = await model.unmute(kind.side) }
                } label: {
                    WideLabel("Alert Me Anyway")
                }
                .blockButton()
            }
            // it takes the place of the buttons just pressed: a second tap of the same finger isn't an answer
            .allowsHitTesting(takesTouches)
        }
        .task {
            try? await Task.sleep(for: .seconds(1))
            takesTouches = true
        }
        .problemAlert($problem)
    }
}

private struct SideMutedBlock: View {
    let kind: AlertKind
    let until: Date?
    let now: Date
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    var body: some View {
        Block(title: Text(verbatim: Words.muted(kind.side, until: until, now: now)), line: nil) {
            Image(systemName: "bell.slash.fill")
        } buttons: {
            ButtonPair {
                Button {
                    Task { problem = await model.unmute(kind.side) }
                } label: {
                    WideLabel("Unmute")
                }
                .blockButton(.accentColor)
                MuteSideMenu(side: kind.side, title: "Change Time", symbol: nil, problem: $problem)
            }
        }
        .problemAlert($problem)
    }
}

private struct MutedBlock: View {
    let mute: MuteAll
    let now: Date
    @Environment(AppModel.self) private var model
    @State private var isPicking = false
    @State private var problem: Problem?

    var body: some View {
        Block(
            title: Text(verbatim: Words.muted(mute, now: now)),
            line: Text("Very low and no readings included, on this phone only")
        ) {
            Image(systemName: "bell.slash.fill")
        } buttons: {
            ButtonPair {
                Button {
                    Task { problem = await model.unmuteAll() }
                } label: {
                    WideLabel("Unmute")
                }
                .blockButton(.accentColor)
                Menu {
                    MuteLengths(title: "Change Time", isPicking: $isPicking) { mute in
                        Task { problem = await model.muteAll(mute) }
                    }
                } label: {
                    WideLabel("Change Time")
                }
                .menuOrder(.fixed)
                .blockButton()
            }
        }
        .sheet(isPresented: $isPicking) { MuteUntilView() }
        .problemAlert($problem)
    }
}

private struct NoReadingsBlock: View {
    let state: WhyFacts.State
    let canMute: Bool
    @Binding var path: [HomeRoute]
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var problem: Problem?

    var body: some View {
        Block(title: Text(title), line: Text(line)) {
            EmptyView()
        } buttons: {
            ButtonPair {
                if state == .bluetoothOff {
                    Button {
                        if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                    } label: {
                        WideLabel("Open Settings")
                    }
                    .blockButton(.accentColor)
                } else if !model.isFollowing {
                    Button {
                        path.append(.sensor)
                    } label: {
                        WideLabel("Sensor Details")
                    }
                    .blockButton()
                }
                if canMute { MuteSideMenu(side: .noData, title: "Mute", symbol: "bell.slash", problem: $problem) }
            }
        }
        .problemAlert($problem)
    }

    private var title: LocalizedStringKey {
        switch state {
        case .bluetoothOff: "Bluetooth is off"
        case .sensorEnded: "The sensor has ended"
        case .wearerQuiet: "No readings from \(Words.person(model.glucose.name))"
        case .offline: "No internet"
        case .live, .sensorQuiet, .warmUp, .noLogic: "No readings from the sensor"
        }
    }

    private var line: LocalizedStringKey {
        switch state {
        case .bluetoothOff: "Turn it on, and the sensor reconnects at once."
        case .sensorEnded: "No readings until you start a new sensor."
        case .wearerQuiet: "Their phone may be off, offline or out of battery."
        case .offline: "Readings come back by themselves once there is a connection."
        case .live, .sensorQuiet, .warmUp, .noLogic: "Keep the phone near it. It reconnects by itself."
        }
    }
}

private struct WarmUpBlock: View {
    let until: Date?

    var body: some View {
        Block(
            title: until.map { Text("Nothing to do until \(Clock.time($0))") } ?? Text("Warming Up"),
            line: Text(
                "Your glucose and its graph start here then. You can use other apps or lock the iPhone. Don't swipe Sukrara away: that stops its readings and alerts."
            )
        ) {
            EmptyView()
        } buttons: {
            EmptyView()
        }
    }
}

private struct CantRingBlock: View {
    let notifications: Bool
    let alarms: Bool
    @Environment(\.openURL) private var openURL

    var body: some View {
        Block(title: Text("Alerts may not ring"), line: Text(line)) {
            Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.caution)
        } buttons: {
            Button {
                let page =
                    notifications
                    ? UIApplication.openNotificationSettingsURLString : UIApplication.openSettingsURLString
                if let url = URL(string: page) { openURL(url) }
            } label: {
                WideLabel("Open Settings")
            }
            .blockButton(.accentColor)
        }
    }

    private var line: LocalizedStringKey {
        if notifications && alarms { return "Notifications and alarms are off for Sukrara." }
        return notifications ? "Notifications are off for Sukrara." : "Alarms are off for Sukrara."
    }
}

private struct NoLogicBlock: View {
    var body: some View {
        Block(
            title: Text("This version shows no glucose"),
            line: Text("It has the pages of Sukrara for iPhone and nothing to read or follow yet. It never alerts.")
        ) {
            Image(systemName: "info.circle.fill").foregroundStyle(.secondary)
        } buttons: {
            EmptyView()
        }
    }
}
