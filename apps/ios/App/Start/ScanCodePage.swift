// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AVFoundation
import SwiftUI
import UIKit
import VisionKit

/// *Scan Their QR Code*: the camera, with iOS's own scanner. iOS asks for the camera here, where the person sees why.
struct ScanCodePage: View {
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var isLooking = false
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
                CodeScanner(isPaused: isLooking || problem != nil, found: found, failed: { cantScan = true })
                    .ignoresSafeArea()
                    .accessibilityLabel("The camera, looking for their QR code")
            }
        }
        .navigationTitle("Scan Their QR Code")
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($problem)
    }

    private func found(_ text: String) {
        guard !isLooking else { return }
        isLooking = true
        Task {
            switch await model.lookUp(invite: text) {
            // back from *Follow Ana?* is the list of ways, not the camera
            case .success(let invite): path = [.followSomeone, .follow(invite)]
            case .failure(let error): problem = error.problem
            }
            isLooking = false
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
