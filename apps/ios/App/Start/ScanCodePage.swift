// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AVFoundation
import SwiftUI
import UIKit
import VisionKit

/// *Scan Their QR Code*: the camera, with iOS's own scanner. iOS asks for the camera here, where the person sees why.
struct ScanCodePage: View {
    let whose: Whose
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var work = PageWork()
    /// The codes that can't be used. They may stay before the camera: each is said once.
    @State private var refused: Set<String> = []
    @State private var cantScan = false
    @State private var problem: Problem?

    var body: some View {
        Group {
            if cantScan || !DataScannerViewController.isSupported {
                ContentUnavailableView {
                    Label("The Camera Can't Be Used", systemImage: "camera")
                } description: {
                    Text("Allow it for Sukrara in Settings, or go back and paste the link.")
                } actions: {
                    Button("Open Settings") {
                        if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                    }
                    .mainButton()
                }
            } else {
                CodeScanner(isPaused: work.isRunning || problem != nil, found: found, failed: { cantScan = true })
                    .ignoresSafeArea()
                    .accessibilityLabel("The camera, looking for the QR code")
            }
        }
        .navigationTitle(whose == .theirs ? "Scan Their QR Code" : "Scan the QR Code")
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
        .ends(work)
    }

    private func found(_ text: String) {
        guard !refused.contains(text) else { return }
        work.run {
            await model.lookUp(invite: text)
        } then: { found in
            switch found {
            // back from *Follow Ana?* is the list of ways, not the camera
            case .success(let invite): path = path.dropLast() + [.follow(invite, whose)]
            case .failure(let error):
                // without internet the same code may do later
                if error.problem.why != .offline { refused.insert(text) }
                problem = error.problem
            }
        }
    }
}

private struct CodeScanner: UIViewControllerRepresentable {
    let isPaused: Bool
    let found: (String) -> Void
    let failed: () -> Void

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [.barcode(symbologies: [.qr])], isHighlightingEnabled: true)
        scanner.delegate = context.coordinator
        return scanner
    }

    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {
        context.coordinator.found = found
        context.coordinator.failed = failed
        if isPaused {
            scanner.stopScanning()
        } else if !scanner.isScanning {
            Task {
                // iOS asks the first time
                guard await AVCaptureDevice.requestAccess(for: .video) else { return failed() }
                do { try scanner.startScanning() } catch { failed() }
            }
        }
    }

    static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) {
        scanner.stopScanning()
    }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        var found: (String) -> Void = { _ in }
        var failed: () -> Void = {}

        func dataScanner(
            _ scanner: DataScannerViewController, didAdd added: [RecognizedItem], allItems: [RecognizedItem]
        ) {
            for case .barcode(let code) in added {
                if let text = code.payloadStringValue { return found(text) }
            }
        }

        func dataScanner(
            _ scanner: DataScannerViewController,
            becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable
        ) {
            failed()
        }
    }
}
