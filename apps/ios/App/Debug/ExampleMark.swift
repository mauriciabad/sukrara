// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SwiftUI
    import UIKit

    /// *Example data*: the yellow top of everything a debug build shows, so that nobody takes made-up glucose for real. It
    /// lives in a window of its own above the app's: over every page, sheet, menu and alert, and in the app switcher's
    /// picture. It fills the status bar's place, where no page has anything. Nothing takes it away.
    struct ExampleMark: ViewModifier {
        /// Whether the glucose is made up.
        let isShown: Bool

        func body(content: Content) -> some View { content.background { if isShown { ExampleWindowInstaller() } } }
    }

    private struct ExampleStrip: View {
        var body: some View {
            GeometryReader { geometry in
                Text("Example data")
                    .font(.system(size: 12, weight: .heavy))
                    .foregroundStyle(.black)
                    .frame(maxWidth: .infinity)
                    .frame(height: geometry.safeAreaInsets.top + 4, alignment: .bottom)
                    .background(.yellow)
                    .ignoresSafeArea()
            }
        }
    }

    /// Finds the scene this view is in and puts the window there, once.
    private struct ExampleWindowInstaller: UIViewRepresentable {
        func makeUIView(context: Context) -> Finder { Finder() }
        func updateUIView(_ view: Finder, context: Context) {}

        final class Finder: UIView {
            private var strip: UIWindow?

            override func didMoveToWindow() {
                super.didMoveToWindow()
                guard strip == nil, let scene = window?.windowScene else { return }
                let strip = UIWindow(windowScene: scene)
                strip.windowLevel = .alert + 1
                strip.isUserInteractionEnabled = false
                strip.backgroundColor = .clear
                let host = UIHostingController(rootView: ExampleStrip())
                host.view.backgroundColor = .clear
                strip.rootViewController = host
                strip.isHidden = false
                self.strip = strip
            }
        }
    }
#endif
