// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraSensor
import SwiftUI

/// What happened between this iPhone and the sensor, to read and to send. Its lines stay English: whoever helps reads
/// them.
struct SensorLogPage: View {
    @State private var lines: [String] = []
    @State private var file: URL?

    var body: some View {
        List {
            Section {
                ForEach(Array(lines.enumerated().reversed()), id: \.offset) { _, line in
                    Text(verbatim: line)
                        .font(.caption.monospaced())
                        .textSelection(.enabled)
                }
            } footer: {
                Text(
                    "Newest first. No glucose values, no account and no keys are in it, and only the end of the serial number."
                )
            }
        }
        .navigationTitle("Sensor Log")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let file { ShareLink(item: file) }
        }
        .task {
            while !Task.isCancelled {
                let now = Libre3Source.log.tail(400)
                if now != lines {
                    lines = now
                    file = try? Libre3Source.log.export()
                }
                try? await Task.sleep(for: .seconds(2))
            }
        }
        .overlay {
            if lines.isEmpty { ContentUnavailableView("Nothing yet", systemImage: "sensor.tag.radiowaves.forward") }
        }
    }
}

/// The way to it from the pages that scan: a failed scan leaves nobody without it.
struct SensorLogButton: View {
    @State private var isOpen = false

    var body: some View {
        Button("Sensor Log") { isOpen = true }
            .quietButton()
            .sheet(isPresented: $isOpen) {
                NavigationStack {
                    SensorLogPage()
                        .toolbar {
                            ToolbarItem(placement: .cancellationAction) {
                                Button("Close", role: .close) { isOpen = false }
                            }
                        }
                }
                .takesFiles()
            }
    }
}
