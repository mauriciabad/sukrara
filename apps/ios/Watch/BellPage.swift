// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// The bell: which alerts are up, which are muted and until when, each with its way out. It is about the person whose glucose the pages
/// show, and about this iPhone's alerts alone, as the iPhone's own bell.
struct BellPage: View {
    let name: String?
    @Environment(WatchModel.self) private var model

    var body: some View {
        TimelineView(.periodic(from: PageClock.began, by: 15)) { time in
            let now = time.date.timeIntervalSince1970
            List {
                if let at = model.bell?.asOf(isNear: model.phone == .fine) {
                    Label("As of \(Clock.time(Date(timeIntervalSince1970: at)))", systemImage: "iphone.slash")
                        .font(.footnote).foregroundStyle(.secondary).listRowBackground(Color.clear)
                }
                ForEach(model.post.box.answers) { Unanswered(item: $0) }
                if let bell = model.bell {
                    if !bell.isOn {
                        Row(
                            title: String(localized: "Alerts are off"),
                            line: String(localized: "Turn them on in Sukrara on your iPhone"), symbol: "bell.slash.fill"
                        )
                    } else {
                        ForEach(bell.sides) { SideSection(side: $0, bell: bell, now: now) }
                        all(bell, now)
                        if let night = bell.night, night > now {
                            Label(
                                "Night alerts until \(Clock.time(Date(timeIntervalSince1970: night)))",
                                systemImage: "moon"
                            )
                            .font(.footnote).foregroundStyle(.secondary).listRowBackground(Color.clear)
                        }
                    }
                } else {
                    Text("Your iPhone hasn't said yet").foregroundStyle(.secondary).listRowBackground(Color.clear)
                }
            }
        }
        .pageName(name.map { Text(verbatim: $0) } ?? Text("Alerts"))
        // what is looked at now is asked for now
        .task { await model.look() }
    }

    @ViewBuilder private func all(_ bell: WatchBell, _ now: TimeInterval) -> some View {
        Section {
            if let all = bell.all, !all.isOver(at: now) {
                Row(title: BellWords.muted(.all), line: BellWords.until(all), symbol: "bell.slash.fill")
                Button("Unmute", systemImage: "bell") { model.answer(.unmute(.all), whose: bell.whose) }
                Button("Change Time", systemImage: "clock") { model.sheet = .lengths(.all, whose: bell.whose) }
            } else {
                if bell.sides.isEmpty {
                    Row(title: String(localized: "Alerts on"), line: nil, symbol: "bell.fill")
                }
                Button("Mute Alerts", systemImage: "bell.slash") { model.sheet = .lengths(.all, whose: bell.whose) }
            }
        } footer: {
            Text("Every alert on your iPhone, very low too")
        }
    }
}

private struct Row: View {
    let title: String
    let line: String?
    let symbol: String
    var tint: Color = .secondary

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: symbol).foregroundStyle(tint).frame(width: 24)
            VStack(alignment: .leading, spacing: 0) {
                Text(verbatim: title).font(.headline)
                if let line { Text(verbatim: line).font(.footnote).foregroundStyle(.secondary) }
            }
        }
        .accessibilityElement(children: .combine)
        .listRowBackground(Color.clear)
    }
}

/// One side: what is up or quiet, and what can be done about it.
private struct SideSection: View {
    let side: WatchBell.Side
    let bell: WatchBell
    let now: TimeInterval
    @Environment(WatchModel.self) private var model

    var body: some View {
        let isQuiet = side.isQuiet(at: now)
        Section {
            Row(
                title: side.isUp && !isQuiet
                    ? BellWords.alert(side.kind) : isQuiet ? BellWords.muted(side.side) : BellWords.side(side.side),
                line: isQuiet ? side.quiet.map(BellWords.quiet) : BellWords.repeats(side.every),
                symbol: isQuiet ? "bell.slash.fill" : side.isUp ? "bell.and.waves.left.and.right.fill" : "repeat",
                tint: side.isUp && !isQuiet ? (side.side == .low ? .red : .orange) : .secondary)
            // all of them are muted: that one is ended first
            if !bell.isAllMuted(at: now) {
                if side.isLess {
                    Button("Repeat as Usual", systemImage: "repeat") { answer(.repeatAsUsual(side.side)) }
                } else if side.canLess, side.isUp, !isQuiet {
                    Button("Repeat Less", systemImage: "repeat") { answer(.repeatLess(side.side)) }
                }
                if isQuiet {
                    if case .muted = side.quiet {
                        Button("Unmute", systemImage: "bell") { answer(.unmute(side.side)) }
                        Button("Change Time", systemImage: "clock") {
                            model.sheet = .lengths(side.side, whose: bell.whose)
                        }
                    } else {
                        Button("Alert Me Anyway", systemImage: "bell") { answer(.unmute(side.side)) }
                    }
                } else {
                    Button("Mute", systemImage: "bell.slash") { model.sheet = .lengths(side.side, whose: bell.whose) }
                }
            }
        }
    }

    private func answer(_ what: WatchAct.What) { model.answer(what, whose: bell.whose) }
}

/// Pressed here, and the iPhone hasn't said that it is done: a tap says more, and takes it back.
private struct Unanswered: View {
    let item: WatchOutbox.Item
    @Environment(WatchModel.self) private var model

    var body: some View {
        Button {
            model.sheet = .answer(item.id, item.act.what, whose: item.act.whose)
        } label: {
            HStack(spacing: 8) {
                if item.trouble == nil {
                    ProgressView().frame(width: 24)
                } else {
                    Image(systemName: "exclamationmark.circle").frame(width: 24)
                }
                VStack(alignment: .leading, spacing: 0) {
                    Text(verbatim: title).font(.headline)
                    Text(stand).font(.footnote).foregroundStyle(.secondary)
                }
            }
            .accessibilityElement(children: .combine)
        }
    }

    private var stand: LocalizedStringKey {
        if item.trouble != nil { return "Not done" }
        return item.isUnsure ? "No answer from your iPhone" : "Not on your iPhone yet"
    }

    private var title: String {
        switch item.act.what {
        case .mute(let side, _): BellWords.mute(side)
        case .unmute: String(localized: "Unmute")
        case .repeatLess: String(localized: "Repeat Less")
        default: String(localized: "Repeat as Usual")
        }
    }
}

/// *Mute*: how long, all in sight. No keyboard.
struct MuteLengths: View {
    let side: WatchAct.Side
    /// Those of the alert that was answered, or of the bell.
    let whose: String?
    @Environment(WatchModel.self) private var model
    @Environment(\.dynamicTypeSize) private var type

    var body: some View {
        let bell = model.bell ?? WatchBell(at: 0)
        let lengths = side == .all ? bell.allLengths : bell.lengths
        ScrollView {
            VStack(alignment: .leading, spacing: 6) {
                Text(verbatim: BellWords.mute(side)).font(.headline).padding(.leading, 4)
                LazyVGrid(
                    columns: Array(repeating: GridItem(spacing: 6), count: type.isAccessibilitySize ? 1 : 2), spacing: 6
                ) {
                    ForEach(lengths.filter { $0 > 0 }, id: \.self) { button($0) }
                }
                if lengths.contains(0) { button(0) }
            }
            .scenePadding(.horizontal)
        }
    }

    private func button(_ minutes: Int) -> some View {
        Button {
            model.answer(.mute(side, minutes: minutes), whose: whose)
        } label: {
            Text(verbatim: BellWords.length(minutes)).fontWeight(.semibold).lineLimit(2).minimumScaleFactor(0.8)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity, minHeight: 34)
        }
    }
}
