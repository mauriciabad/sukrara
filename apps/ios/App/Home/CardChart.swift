// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Accessibility
import SukraraCore
import SukraraGraph
import SwiftUI

/// The graph for VoiceOver's audio graph: the readings of the hours shown, one every five minutes.
struct CardChart: AXChartDescriptorRepresentable {
    let data: CardData
    let look: LookFacts

    func makeChartDescriptor() -> AXChartDescriptor {
        AXChartDescriptor(
            title: String(localized: "Graph"), summary: nil, xAxis: time, yAxis: glucose, series: [readings])
    }

    func updateChartDescriptor(_ descriptor: AXChartDescriptor) {
        descriptor.xAxis = time
        descriptor.yAxis = glucose
        descriptor.series = [readings]
    }

    private var start: TimeInterval {
        data.now - (GlucoseCard.chartSpan(surface: .appPanel, config: look.config) ?? 12 * 3600)
    }

    private var points: [GraphReading] {
        var next = start
        return data.readings.filter { reading in
            guard reading.t >= next else { return false }
            next = reading.t + 5 * 60
            return true
        }
    }

    private var time: AXNumericDataAxisDescriptor {
        AXNumericDataAxisDescriptor(title: String(localized: "Time"), range: start...data.now, gridlinePositions: []) {
            Clock.time(Date(timeIntervalSince1970: $0))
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
