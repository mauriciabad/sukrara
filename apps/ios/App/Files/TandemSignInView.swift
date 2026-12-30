// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import WebKit

/// Tandem's own sign-in page. Its way back is caught before it loads; nothing on it is read or filled in, and nothing of it stays.
struct TandemSignInView: View {
    let door: TandemDoor
    let back: (URL) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var isLoading = true
    @State private var hasFailed = false
    @State private var tries = 0

    var body: some View {
        TandemWeb(door: door, isLoading: $isLoading, hasFailed: $hasFailed, back: back)
            .id(tries)
            .ignoresSafeArea(edges: .bottom)
            .overlay {
                if hasFailed {
                    ContentUnavailableView {
                        Label {
                            Text(.history("Tandem's Page Didn't Open"))
                        } icon: {
                            Image(systemName: "wifi.exclamationmark")
                        }
                    } description: {
                        Text(.history("Check the internet and try again."))
                    } actions: {
                        Button(.history("Try Again")) {
                            hasFailed = false
                            tries += 1
                        }
                        .buttonStyle(.bordered)
                    }
                    .background(Color(uiColor: .systemBackground))
                } else if isLoading {
                    ProgressView()
                }
            }
            .navigationTitle(Text(verbatim: "Tandem Source"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
            }
    }
}

private struct TandemWeb: UIViewRepresentable {
    let door: TandemDoor
    @Binding var isLoading: Bool
    @Binding var hasFailed: Bool
    let back: (URL) -> Void

    func makeUIView(context: Context) -> WKWebView {
        let how = WKWebViewConfiguration()
        how.websiteDataStore = .nonPersistent()
        let view = WKWebView(frame: .zero, configuration: how)
        view.navigationDelegate = context.coordinator
        view.load(URLRequest(url: door.page))
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) { context.coordinator.page = self }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, WKNavigationDelegate {
        var page: TandemWeb
        private var isBack = false

        init(_ page: TandemWeb) { self.page = page }

        func webView(
            _ webView: WKWebView, decidePolicyFor action: WKNavigationAction
        ) async -> WKNavigationActionPolicy {
            guard let url = action.request.url else { return .cancel }
            if page.door.isBack(url) {
                if !isBack {
                    isBack = true
                    page.back(url)
                }
                return .cancel
            }
            return url.scheme == "https" || url.absoluteString == "about:blank" ? .allow : .cancel
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) { page.isLoading = false }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: any Error) {
            failed(error)
        }

        func webView(
            _ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: any Error
        ) { failed(error) }

        private func failed(_ error: any Error) {
            // a page that made way for the next one, or the way back, which is never opened
            let code = (error as NSError).code
            guard !isBack, code != NSURLErrorCancelled, code != 102 else { return }
            (page.isLoading, page.hasFailed) = (false, true)
        }
    }
}
