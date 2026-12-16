// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import AppKit
    import SukraraCore
    import SwiftUI

    /// `sukrara-snap flow <dir>`: every map of `maps` on one sheet: light, dark, and in a narrow column.
    public enum FlowSnapshots {
        public static func render(_ maps: [(String, FlowPicture)], to dir: URL) throws -> Int {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            NSApplication.shared.applicationIconImage = BrandIcon.image
            let sheets = [("flow", false, 400.0), ("flow-dark", true, 400), ("flow-narrow", false, 250)]
            for (name, dark, width) in sheets {
                let view = sheet(maps, width: width)
                    .environment(\.colorScheme, dark ? .dark : .light)
                let data = try WindowSnapshots.png(view, appearance: dark ? .darkAqua : .aqua)
                try data.write(to: dir.appending(path: "\(name).png"))
            }
            return sheets.count
        }

        private static func sheet(_ maps: [(String, FlowPicture)], width: Double) -> some View {
            let columns = 4
            return Grid(alignment: .topLeading, horizontalSpacing: 12, verticalSpacing: 10) {
                ForEach(Array(stride(from: 0, to: maps.count, by: columns)), id: \.self) { row in
                    GridRow {
                        ForEach(row..<min(row + columns, maps.count), id: \.self) { i in
                            VStack(alignment: .leading, spacing: 4) {
                                Text(verbatim: maps[i].0).font(.caption).lineLimit(1)
                                FlowLine(picture: maps[i].1, still: true)
                                    .frame(width: width)
                                    .padding(.horizontal, 8)
                                    .background(
                                        RoundedRectangle(cornerRadius: 10).fill(Color(nsColor: .controlBackgroundColor))
                                    )
                            }
                        }
                    }
                }
            }
            .padding(12)
            .background(Color(nsColor: .windowBackgroundColor))
        }
    }
#endif
