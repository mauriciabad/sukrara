// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The graph on its own, where the crown goes back in time: away from you is earlier, a tap of the wrist at each reading. What is
/// read stands above with its time and what was logged by then. After a minute without a touch, or when an alert begins, it is
/// at now again: an old value must not be taken for the one of now.
struct GraphPage: View {
    let card: WidgetSnapshot
    /// How many readings back.
    @State private var back = 0.0
    @State private var hours: Int
    @Environment(\.displayScale) private var scale
    @Environment(\.isLuminanceReduced) private var isDimmed

    static let spans = [3, 6, 12, 24]
    static let staysBack: Duration = .seconds(60)

    init(card: WidgetSnapshot) {
        self.card = card
        _hours = State(initialValue: Self.spans.min { abs($0 - card.config.hours) < abs($1 - card.config.hours) } ?? 12)
        #if DEBUG
            _back = State(initialValue: UserDefaults.standard.double(forKey: "back"))
        #endif
    }

    private var readings: [GraphReading] { card.data.readings }

    var body: some View {
        TimelineView(.periodic(from: .now, by: isDimmed ? 60 : 5)) { time in
            let data = card.data(at: time.date)
            let look = GraphWindow(
                readings: readings, marks: card.data.marks, back: Int(back.rounded()), hours: hours, now: data.now)
            GeometryReader { place in
                if let image = GlucoseCard.picture(
                    surface: .watchLook, size: place.size, config: card.config, data: data, unit: card.unit, dark: true,
                    scale: scale, view: look.view
                ).image {
                    Image(decorative: image, scale: scale)
                        .offset(x: -GlucoseCard.overflowRoom, y: -GlucoseCard.overflowRoom)
                }
            }
            .accessibilityElement()
            .accessibilityLabel(look.moment.spoken(now: data.now, unit: card.unit, bands: card.config.bands))
            .accessibilityAdjustableAction { way in
                let step = Double(max(1, hours))
                back = min(max(0, back + (way == .decrement ? step : -step)), Double(max(0, readings.count - 1)))
            }
        }
        .scenePadding(.horizontal)
        .focusable()
        .digitalCrownRotation(
            $back, from: 0, through: Double(max(1, readings.count - 1)), by: 1, sensitivity: .medium,
            isContinuous: false,
            isHapticFeedbackEnabled: true
        )
        .toolbar {
            ToolbarItemGroup(placement: .bottomBar) {
                Button {
                    hours = Self.spans[((Self.spans.firstIndex(of: hours) ?? 1) + 1) % Self.spans.count]
                } label: {
                    Text("\(hours)h").monospacedDigit()
                }
                .accessibilityLabel("\(hours) hours")
                .accessibilityHint("Shows more or fewer hours")
                Spacer()
                if back > 0 {
                    Button("Now") { withAnimation { back = 0 } }.tint(.accentColor)
                }
            }
        }
        .task(id: back) {
            guard back > 0 else { return }
            #if DEBUG
                if UserDefaults.standard.double(forKey: "back") > 0 { return }
            #endif
            try? await Task.sleep(for: Self.staysBack)
            if !Task.isCancelled { withAnimation { back = 0 } }
        }
        .onChange(of: readings.last?.t) { old, new in
            // what is read stays where it is, one reading further back
            guard back > 0, let old, new != nil else { return }
            back += Double(readings.count - readings.firstIndex(from: old + 1))
        }
        .onChange(of: card.data.alerts.status) { _, new in
            if case .needed = new { back = 0 }
        }
    }
}

/// Where the window stands for a reading so far back: up to now while that is in its later part, else around it.
struct GraphWindow: Equatable {
    let moment: GraphMoment
    let view: ChartView

    init(readings: [GraphReading], marks: [GraphMark], back: Int, hours: Int, now: TimeInterval) {
        let span = TimeInterval(hours) * 3600
        let i = readings.count - 1 - min(max(back, 0), readings.count - 1)
        let t = readings.indices.contains(i) ? readings[i].t : now
        moment = .at(t, readings: readings, marks: marks, near: 300)
        // the line stands at most two fifths before the end; the first reading is the window's first
        let end = min(now, max(t + span * 0.4, (readings.first?.t ?? now) + span))
        var view = ChartView(end: end, span: span, reading: MomentLook(moment, shown: back > 0 ? 1 : 0))
        view.looksBack = true
        self.view = view
    }
}
