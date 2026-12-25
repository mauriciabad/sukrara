// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Accessibility
import SukraraCore
import SukraraGraph
import SwiftUI

/// The graph for VoiceOver's audio graph: the readings of the hours shown, one every five minutes or more.
struct CardChart: AXChartDescriptorRepresentable {
    let data: CardData
    let look: LookFacts
    /// The hours it plays; nil = the usual ones up to now.
    var window: ClosedRange<TimeInterval>?

    func makeChartDescriptor() -> AXChartDescriptor {
        AXChartDescriptor(
            title: String(localized: "Graph"), summary: nil, xAxis: time, yAxis: glucose, series: [readings])
    }

    func updateChartDescriptor(_ descriptor: AXChartDescriptor) {
        descriptor.xAxis = time
        descriptor.yAxis = glucose
        descriptor.series = [readings]
    }

    private var hours: ClosedRange<TimeInterval> {
        window ?? (data.now - (GlucoseCard.chartSpan(surface: CardView.surface, config: look.config) ?? 12 * 3600))
        ...data.now
    }

    private var points: [GraphReading] {
        let hours = hours
        var next = hours.lowerBound
        // a longer window plays as many notes as twelve hours do
        let apart = max(5 * 60, (hours.upperBound - hours.lowerBound) / 144)
        return data.readings.filter { reading in
            guard reading.t >= next, reading.t <= hours.upperBound else { return false }
            next = reading.t + apart
            return true
        }
    }

    private var time: AXNumericDataAxisDescriptor {
        AXNumericDataAxisDescriptor(title: String(localized: "Time"), range: hours, gridlinePositions: []) {
            GlucoseCard.spokenTime($0, now: data.now)
        }
    }

    private var glucose: AXNumericDataAxisDescriptor {
        let values = points.map { look.unit.shown($0.v) }
        let unit = look.unit
        return AXNumericDataAxisDescriptor(
            title: String(localized: "Glucose"), range: (values.min() ?? 0)...(values.max() ?? 0), gridlinePositions: []
        ) {
            Words.localNumber(String(format: "%.\(unit.decimals)f", $0)) + " " + unit.symbol
        }
    }

    private var readings: AXDataSeriesDescriptor {
        AXDataSeriesDescriptor(
            name: String(localized: "Glucose"), isContinuous: true,
            dataPoints: points.map { AXDataPoint(x: $0.t, y: look.unit.shown($0.v)) })
    }
}
