// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import SukraraCore
    import SukraraGraph
    import SwiftUI
    import WatchKit
    import WidgetKit

    /// The states of the approved drawings, made up, for pictures: `-scene low`, `-page faces`. Never in a release build.
    enum WatchScene: String, CaseIterable {
        case ordinary, low, high, old, none, muted, following, waiting, away, newer, empty
        /// Logging: nothing known yet, not allowed, one tap done, not saved, a pen's question, on the watch only.
        case first, locked, tapped, refused, pens, kept

        static var atLaunch: WatchScene? {
            UserDefaults.standard.string(forKey: "scene").flatMap(WatchScene.init)
        }

        /// `-after saved`: how it went with what was pressed.
        static var after: WatchAfter? {
            switch UserDefaults.standard.string(forKey: "after") {
            case "sending": .sending
            case "kept": .kept
            case "saved": .saved(isSent: false, quiet: .init(highs: Date.now.timeIntervalSince1970 + 7200))
            case "sent": .saved(isSent: true, quiet: nil)
            case "gone": .gone
            default: nil
            }
        }

        /// What waits on the watch.
        var box: WatchOutbox {
            var box = WatchOutbox()
            let now = Date.now.timeIntervalSince1970
            let entry = WatchAct.Entry(
                k: self == .tapped ? .carbs : .rapid, a: self == .tapped ? 15 : 3.5, t: Int64(now) - 60)
            switch self {
            case .kept, .tapped, .refused, .pens:
                box.add(WatchAct(id: Self.pressed, at: now - 60, whose: "example", what: .log(entry)))
            default: break
            }
            if self == .refused { box.hear(.init(id: Self.pressed, outcome: .refused(.failed)), at: now) }
            if self == .pens {
                box.hear(
                    .init(id: Self.pressed, outcome: .pens([.init(id: "p", a: 3.5, t: Int64(now) - 240)])), at: now)
            }
            return box
        }
        static let pressed = "pressed"
        var tapped: WatchOneTap? {
            self == .tapped ? WatchOneTap(id: Self.pressed, a: 15, at: Date.now.timeIntervalSince1970 - 60) : nil
        }
        private var log: WatchLogging {
            var log = WatchLogging(
                whose: "example", no: self == .locked ? .notAllowed(name: "Ana") : nil,
                kinds: [
                    .init(k: .rapid, usual: [3, 3.5, 4]), .init(k: .carbs, usual: [15, 30, 40]),
                    .init(k: .long, usual: [18]),
                ],
                inOneTap: self != .following && self != .locked, fixed: ["3"])
            if isLow { log.kinds.swapAt(0, 1) }
            if self == .first { log.kinds = log.kinds.map { .init(k: $0.k) } }
            return log
        }
        private var isLow: Bool { self == .low || self == .tapped }

        var read: WatchMessage.Read? {
            switch self {
            case .waiting: nil
            case .newer: .other(version: WatchMessage.version + 1)
            case .empty: .message(WatchMessage(count: 1, sent: 0))
            default: .message(message)
            }
        }

        private var message: WatchMessage {
            let now = Date.now.timeIntervalSince1970
            let ago: TimeInterval = self == .old || self == .away || self == .kept ? 480 : self == .none ? 1500 : 20
            let last: Double = isLow ? 64 : self == .high ? 214 : 112
            let days = Self.readings(until: now - ago, last: last, slope: isLow ? -1.2 : self == .high ? 0.8 : 0)
            var config = GraphConfig()
            config.hours = 12
            let doses = isLow ? (252.0, 240.0, 2.0) : (66, 64, 3.5)
            let marks =
                self == .first
                ? []
                : [
                    GraphMark(t: now - doses.0 * 60, k: "rapid", a: doses.2, id: "1"),
                    GraphMark(t: now - doses.1 * 60, k: "carbs", a: 40, id: "2"),
                    GraphMark(t: now - 364 * 60, k: "rapid", a: 4.5, id: "3"),
                    GraphMark(t: now - 362 * 60, k: "carbs", a: 45, id: "4"),
                    GraphMark(t: now - 900 * 60, k: "long", a: 18, id: "5"),
                    GraphMark(t: now - 930 * 60, k: "note", a: 0, n: "Example", id: "6"),
                ]
            var data = CardData(
                readings: days, marks: marks,
                sensor: SensorInfo(start: now - 6 * 86_400, end: now + 8 * 86_400, warmupEnd: now - 6 * 86_400 + 3600),
                now: now)
            switch self {
            case .low, .tapped: data.alerts.status = .needed(.low)
            case .high: data.alerts.status = .needed(.high)
            case .muted: data.alerts.status = .muted(until: now + 42 * 60)
            default: break
            }
            let unit: GlucoseUnit = UserDefaults.standard.string(forKey: "unit") == "mmol" ? .mmol : .mgdl
            let card = WidgetSnapshot(
                writtenAt: now, data: data, config: config, unit: unit,
                name: self == .following || self == .locked ? "Ana" : nil
            ).light()
            let whole = WatchMessage(
                count: 1, sent: now, card: card,
                report: WatchMessage.periods.map { GlucoseReport.count(days, days: $0, now: now, config: config) },
                log: log)
            // as it comes over the air
            guard let bytes = try? whole.packed(), case .message(let came) = WatchMessage.read(bytes) else {
                return whole
            }
            return came
        }

        /// A made-up fortnight that ends at `last`.
        private static func readings(until end: TimeInterval, last: Double, slope: Double) -> [GraphReading] {
            var all = RealisticSynthetic.readings(until: end, days: 14)
            for i in all.indices.suffix(100) {
                let before = (end - all[i].t) / 60
                let share = min(1, max(0, (100 - before) / 50))
                all[i].v = (all[i].v * (1 - share) + (last - slope * min(before, 40)) * share).rounded()
            }
            for i in all.indices.suffix(100) where i >= 5 {
                all[i].rate = (all[i].v - all[i - 5].v) / ((all[i].t - all[i - 5].t) / 60)
            }
            return all
        }
    }

    /// `-dim 1`: as with the wrist down. `-text ax`: the largest text. Set on each page: a stack of pages doesn't hand them on.
    struct DebugLook: ViewModifier {
        func body(content: Content) -> some View {
            if UserDefaults.standard.bool(forKey: "dim") {
                content.environment(\.isLuminanceReduced, true)
            } else if UserDefaults.standard.string(forKey: "text") == "ax" {
                content.dynamicTypeSize(.accessibility3)
            } else {
                content
            }
        }
    }

    /// `-page …`: one page, or the complications in boxes of their real sizes.
    struct DebugPage: View {
        let name: String
        @Environment(WatchModel.self) private var model

        static var atLaunch: DebugPage? { UserDefaults.standard.string(forKey: "page").map(DebugPage.init) }

        /// `-page log`, `form`, `carbs`, `sure`, `entry`, `fixed`, `trouble`, `after`.
        private var sheet: WatchSheet? {
            let entry = WatchAct.Entry(k: .rapid, a: 3.5, t: Int64(Date.now.timeIntervalSince1970))
            return switch name {
            case "log": .log(nil)
            case "form": .log(.rapid)
            case "carbs": .log(.carbs)
            case "sure": .sure(15)
            case "entry": .entry("1")
            case "fixed": .entry("3")
            case "trouble": .trouble(WatchScene.pressed)
            case "after": .after(.init(did: .logged, act: "", entry: entry, back: .act("")))
            default: nil
            }
        }

        private var isTinted: Bool { UserDefaults.standard.bool(forKey: "tinted") }

        var body: some View {
            Group {
                switch name {
                case "large": faces { large }
                case "value": faces { value }
                case "small": faces { small }
                // without the push, to tell the page's own faults from it
                case "graph-alone":
                    if case .message(let m) = model.read, let card = m.card {
                        NavigationStack { GraphPage(card: card).asPictured() }
                    }
                default:
                    RootView().onAppear {
                        model.page = WatchPage(rawValue: name) ?? .overview
                        model.sheet = sheet
                    }.task {
                        guard name == "graph" else { return }
                        // as a tap would, once the first page stands
                        try? await Task.sleep(for: .seconds(1))
                        model.looksBack = true
                    }
                }
            }
            .overlay(alignment: .bottom) {
                Text(verbatim: "Example data").font(.system(size: 9, weight: .bold)).foregroundStyle(.yellow)
                    .frame(maxHeight: .infinity, alignment: .bottom).padding(.bottom, 3).ignoresSafeArea()
            }
            .redacted(reason: UserDefaults.standard.bool(forKey: "hidden") ? .privacy : [])
        }

        private func faces<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
            ScrollView { VStack(spacing: 6) { content() }.frame(maxWidth: .infinity) }.tint(isTinted ? .orange : nil)
        }

        @ViewBuilder private var large: some View {
            ForEach([FaceView.Look.both, .graph], id: \.self) {
                face($0, .accessoryRectangular).frame(width: Self.width, height: 72)
            }
        }

        private var value: some View { face(.value, .accessoryRectangular).frame(width: Self.width, height: 72) }
        private static var width: CGFloat { WKInterfaceDevice.current().screenBounds.width - 26 }

        @ViewBuilder private var small: some View {
            HStack(spacing: 12) {
                face(.both, .accessoryCircular).frame(width: 50, height: 50)
                face(.dose, .accessoryCircular).frame(width: 50, height: 50)
                face(.both, .accessoryCorner).frame(width: 60, height: 40)
            }
            face(.both, .accessoryInline).font(.system(size: 15))
            face(.both, .accessoryCircular).frame(width: 104, height: 104)
        }

        private func face(_ look: FaceView.Look, _ family: WidgetFamily) -> some View {
            FaceView(look: look, family: family, read: model.read, now: .now, isTinted: isTinted)
        }
    }
#endif
