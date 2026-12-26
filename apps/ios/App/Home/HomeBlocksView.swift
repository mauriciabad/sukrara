// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// The blocks between the card and the log (`HomeBlock.of` says which).
struct HomeBlocks: View {
    let blocks: [HomeBlock]
    let now: Date
    let scan: () -> Void
    /// What to do when a scanned sensor gives no first reading.
    let help: () -> Void
    let openSource: () -> Void

    var body: some View {
        ForEach(blocks) { block in
            Section {
                BlockView(block: block, now: now, scan: scan, help: help, openSource: openSource)
                    .listRowInsets(EdgeInsets(top: 14, leading: 16, bottom: 16, trailing: 16))
                    .listRowBackground(Color.group)
            }
        }
    }
}

private struct BlockView: View {
    let block: HomeBlock
    let now: Date
    let scan: () -> Void
    let help: () -> Void
    let openSource: () -> Void

    var body: some View {
        switch block {
        case .alert(let kind, let minutes, let relaxed, let quickCarbs):
            AlertBlock(kind: kind, everyMin: minutes, isRelaxed: relaxed, quickCarbs: quickCarbs)
        case .treated(let kind, let entry, let until, let undo):
            TreatedBlock(kind: kind, entry: entry, until: until, undo: undo, now: now)
        case .sideMuted(let kind, let until): SideMutedBlock(kind: kind, until: until, now: now)
        case .muted(let mute): MutedBlock(mute: mute, now: now)
        case .alertsOff: AlertsOffBlock()
        case .noReadings(let state, let canMute, let isFirst):
            NoReadingsBlock(
                state: state, canMute: canMute, isFirst: isFirst, scan: scan, help: help, openSource: openSource)
        case .warmUp(let until): WarmUpBlock(until: until)
        case .noSensor: NoSensorBlock(scan: scan, openSource: openSource)
        case .cantRing(let notifications, let alarms, let asks):
            CantRingBlock(notifications: notifications, alarms: alarms, asks: asks)
        case .noLogic: NoLogicBlock()
        }
    }
}

/// A block: its mark, what it is, one line, its buttons. A package's card (`HomeCard`) is one too.
struct Block<Mark: View, Buttons: View>: View {
    let title: Text
    let line: Text?
    /// A sensor was scanned and has given no reading yet.
    var isFirst = false
    @ViewBuilder let mark: Mark
    @ViewBuilder let buttons: Buttons
    @Environment(\.ignoresTouches) private var ignoresTouches
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                mark.font(.title3).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    title.font(.headline).accessibilityAddTraits(.isHeader)
                    // the largest text leaves no room on the first screen for what comes after the paragraph
                    if isFirst, size.isAccessibilitySize { noLowsYet.padding(.vertical, 8) }
                    if let line {
                        // a list's row without buttons cut it to one line
                        line.font(.subheadline).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            if isFirst, !size.isAccessibilitySize { noLowsYet }
            buttons.allowsHitTesting(!ignoresTouches)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Whatever holds the first reading up, and never in passing at the end of a paragraph.
    private var noLowsYet: some View {
        Label {
            Text("Until the first reading, nothing here warns you of a low.")
        } icon: {
            Image(systemName: "bell.slash.fill").foregroundStyle(Color.primary)
        }
        .font(.subheadline).fontWeight(.semibold)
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
            case .letter(let letter): Text(verbatim: letter)
            }
        }
        .foregroundStyle(kind.tint)
    }
}

private struct AlertBlock: View {
    let kind: AlertKind
    let everyMin: Int
    let isRelaxed: Bool
    let quickCarbs: QuickCarbs
    @Environment(AppModel.self) private var model
    @State private var isWorking = false
    @State private var problem: Problem?

    var body: some View {
        Block(title: Text(verbatim: Words.alert(kind)), line: Text(verbatim: Words.repeats(everyMin: everyMin))) {
            AlertMark(kind: kind)
        } buttons: {
            switch quickCarbs {
            case .none: EmptyView()
            case .offered:
                ButtonPair {
                    ForEach([15.0, 20.0], id: \.self) { grams in
                        Button {
                            act { await model.logCarbs(grams) }
                        } label: {
                            // the + says that it logs: under *Low*, the carbs alone read as advice
                            WideLabel(verbatim: Words.carbs(grams), symbol: "plus", colour: .carbsText)
                        }
                        .blockButton(.carbs)
                        .accessibilityLabel("Log \(Int(grams)) grams of carbs")
                    }
                }
            case .logged(let change):
                LoggedCarbs(change: change) { act { await model.undo(change) } }
            }
            ButtonPair {
                Button {
                    act { await isRelaxed ? model.repeatAsUsual(kind.side) : model.repeatLess(kind.side) }
                } label: {
                    WideLabel(isRelaxed ? "Repeat as Usual" : "Repeat Less", symbol: "repeat")
                }
                .blockButton()
                MuteSideMenu(side: kind.side, title: "Mute", symbol: "bell.slash", problem: $problem)
            }
        }
        .problemAlert($problem)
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

/// *15g carbs logged*, in the place of the buttons that logged them, while the alert goes on.
private struct LoggedCarbs: View {
    let change: LogChange
    let undo: () -> Void

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) {
                text.lineLimit(1)
                Spacer(minLength: 0)
                button.fixedSize()
            }
            VStack(alignment: .leading, spacing: 12) {
                text
                button
            }
        }
    }

    private var text: some View {
        // not a `Label`: in a list its mark takes more room than it measures, and the words would be cut
        HStack(spacing: 8) {
            KindMark(kind: .carbs)
            Text("\(change.entries.map(Words.treatment).joined(separator: ", ")) logged")
        }
        .fontWeight(.semibold)
    }

    private var button: some View {
        Button(action: undo) { WideLabel("Undo", symbol: "arrow.uturn.backward", colour: .accentColor) }
            .blockButton(.accentColor)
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
                        WideLabel("Undo", symbol: "arrow.uturn.backward", colour: .accentColor)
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
                    WideLabel("Unmute", colour: .accentColor)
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
                    WideLabel("Unmute", colour: .accentColor)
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
        .sheet(isPresented: $isPicking) { MuteUntilView(mute) }
        .problemAlert($problem)
    }
}

private struct NoReadingsBlock: View {
    let state: WhyFacts.State
    let canMute: Bool
    let isFirst: Bool
    let scan: () -> Void
    let help: () -> Void
    let openSource: () -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var problem: Problem?

    var body: some View {
        Block(
            title: Text(verbatim: Words.noReadings(state, model.followed, model.source.kind)), line: line,
            isFirst: isFirst
        ) {
            EmptyView()
        } buttons: {
            if canScan || asksOther || needsSource || needsHelp || state == .bluetoothRefused || canMute
                || mayBeElsewhere
            {
                ButtonPair {
                    if needsHelp {
                        Button(action: help) { WideLabel("What to Do", colour: .accentColor) }
                            .blockButton(.accentColor)
                    }
                    if needsSource {
                        Button(action: openSource) { WideLabel("Go to Source", colour: .accentColor) }
                            .blockButton(.accentColor)
                    }
                    if canScan {
                        Button(action: scan) {
                            WideLabel(
                                state != .sensorEnded
                                    ? "Scan Again"
                                    : model.source.otherSensor == nil ? "Scan New Sensor" : "New Sensor",
                                colour: .accentColor)
                        }
                        .blockButton(.accentColor)
                    }
                    if case .otherSensor(let sensor) = state { OtherSensorButtons(sensor: sensor, setUp: scan) }
                    if mayBeElsewhere { ForgetSensorButton(problem: $problem) }
                    if state == .bluetoothRefused {
                        Button {
                            if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                        } label: {
                            WideLabel("Open Settings", colour: .accentColor)
                        }
                        .blockButton(.accentColor)
                    }
                    if canMute {
                        MuteSideMenu(side: .noData, title: "Mute", symbol: "bell.slash", problem: $problem)
                    }
                }
            }
        }
        .problemAlert($problem)
    }

    private var asksOther: Bool {
        if case .otherSensor(let sensor) = state { OtherSensorButtons.has(sensor) } else { false }
    }

    private var canScan: Bool { (state == .sensorEnded || mayBeElsewhere) && model.source.readsSensor }

    /// Another phone has it, or may have it: it is read here again, or left there.
    private var mayBeElsewhere: Bool { [.sensorElsewhere, .sensorTaken, .sensorSilent].contains(state) }

    private var needsHelp: Bool { if case .connecting(let link) = state { link.isLate } else { false } }

    /// Its page has what ends it.
    private var needsSource: Bool { if case .account(let trouble) = state { trouble.needsPerson } else { false } }

    private var line: Text {
        switch state {
        case .connecting(let link): Text(verbatim: Words.line(link))
        case .otherSensor(let sensor): Text(verbatim: Words.line(sensor))
        case .sensorEnded where model.source.otherSensor?.isReadAlong == true:
            Text(.sensors("No readings until you start a new sensor in the Dexcom app and set it up here."))
        case .account(let trouble): Text(verbatim: Words.line(trouble, model.source.kind))
        case .theirSource(let status): Text(verbatim: StatusWords().why(status.st) ?? "")
        case .otherVersion(true):
            Text("The person you follow has a newer Sukrara. Readings come again once this one is updated.")
        case .otherVersion(false):
            Text("Their Sukrara is older than this one. Readings come again once they update it.")
        default: Text(phrase)
        }
    }

    private var phrase: LocalizedStringKey {
        switch state {
        case .sensorElsewhere:
            "It turned this iPhone away and has been silent since. Another phone reads it now? Forget it here. If not, keep this iPhone near it, or scan it again."
        case .sensorSilent:
            "Silent for an hour or more. Another phone reads it now? Forget it here. If not, keep this iPhone near it, or scan it again."
        case .sensorTaken: "Scan it to read it here again. The other one then stops."
        case .bluetoothOff: "Turn it on in Control Center or Settings, and the sensor reconnects at once."
        case .bluetoothRefused: "Without it there are no readings from the sensor."
        case .sensorEnded: "No readings until you start a new sensor."
        case .wearerQuiet where model.isFollowing: "Their phone may be off, offline or out of battery."
        case .wearerQuiet: "It may be off, offline or out of battery."
        case .offline: "Readings come back by themselves once there is a connection."
        case .maintenance: "Readings come back by themselves when it is over."
        case .live where !model.source.readsSensor: "They come back by themselves."
        case .live, .sensorQuiet, .warmUp, .noLogic, .account, .theirSource, .otherVersion, .connecting, .otherSensor:
            "Keep the phone near it. It reconnects by itself."
        }
    }
}

/// It stays with the other phone: nothing rings here for it any more.
private struct ForgetSensorButton: View {
    @Binding var problem: Problem?
    @State private var isAsking = false

    var body: some View {
        Button {
            isAsking = true
        } label: {
            WideLabel("Forget This Sensor")
        }
        .blockButton()
        .asksToForgetSensor($isAsking, $problem)
    }
}

private struct WarmUpBlock: View {
    let until: Date?
    @Environment(AppModel.self) private var model

    var body: some View {
        Block(
            title: until.map { Text("Nothing to do until \(Clock.time($0))") } ?? Text("Warming Up"),
            line: Text(
                "Your glucose and its graph start here then. You can use other apps or lock the iPhone. Don't swipe Sukrara away: that stops its readings and alerts."
            ),
            isFirst: model.why.isFirst
        ) {
            EmptyView()
        } buttons: {
            EmptyView()
        }
    }
}

/// After *Forget This Sensor*: what that means, and the two ways on.
/// The switch of Settings › Alerts, said for as long as it is off.
private struct AlertsOffBlock: View {
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    var body: some View {
        Block(title: Text("Alerts are off"), line: Text("Nothing rings, not even for a very low.")) {
            Image(systemName: "bell.slash.fill").foregroundStyle(.caution)
        } buttons: {
            Button {
                Task {
                    var rules = model.alerts.rules
                    rules.on = true
                    problem = await model.set(alerts: rules)
                }
            } label: {
                WideLabel("Turn On Alerts", colour: .accentColor)
            }
            .blockButton(.accentColor)
        }
        .problemAlert($problem)
    }
}

private struct NoSensorBlock: View {
    let scan: () -> Void
    let openSource: () -> Void

    var body: some View {
        Block(
            title: Text("No sensor on this iPhone"),
            line: Text("No readings come and no alerts ring until you scan one.")
        ) {
            EmptyView()
        } buttons: {
            ButtonPair {
                Button(action: scan) { WideLabel("Scan Your Sensor", colour: .accentColor) }
                    .blockButton(.accentColor)
                Button(action: openSource) { WideLabel("Go to Source") }.blockButton()
            }
        }
    }
}

private struct CantRingBlock: View {
    let notifications: Bool
    let alarms: Bool
    let asks: Bool
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        Block(title: Text("Alerts may not ring"), line: Text(line)) {
            Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.caution)
        } buttons: {
            Button {
                if asks {
                    Task { await model.askToAlert(bluetooth: model.source.readsSensor) }
                    return
                }
                let page =
                    notifications
                    ? UIApplication.openNotificationSettingsURLString : UIApplication.openSettingsURLString
                if let url = URL(string: page) { openURL(url) }
            } label: {
                WideLabel(asks ? "Continue" : "Open Settings", colour: .accentColor)
            }
            .blockButton(.accentColor)
        }
    }

    private var line: LocalizedStringKey {
        if asks { return "iPhone still has to ask you whether they may." }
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
