// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import UIKit

    /// `-at 0.4`: the page (or the sheet over it) between its top (0) and its end (1), for pictures. A list's rows come after
    /// it and have their heights only once they were on the screen, so it is asked for several times.
    enum ExampleScroll {
        static func atLaunch() async {
            let part = UserDefaults.standard.double(forKey: "at")
            guard part > 0 else { return }
            for _ in 0..<12 {
                try? await Task.sleep(for: .milliseconds(250))
                guard let list = uppermost.flatMap(scrolling) else { continue }
                let inset = list.adjustedContentInset
                let room = list.contentSize.height + inset.top + inset.bottom - list.bounds.height
                list.setContentOffset(CGPoint(x: 0, y: max(room, 0) * part - inset.top), animated: false)
            }
        }

        private static var uppermost: UIView? {
            let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            var top = scenes.compactMap(\.keyWindow).first?.rootViewController
            while let next = top?.presentedViewController { top = next }
            return top?.view
        }

        /// The largest view in `view` that scrolls up and down.
        private static func scrolling(_ view: UIView) -> UIScrollView? {
            let mine = (view as? UIScrollView).flatMap { $0.contentSize.height > $0.bounds.height ? $0 : nil }
            return ([mine] + view.subviews.map(scrolling)).compactMap { $0 }
                .max { $0.bounds.height * $0.bounds.width < $1.bounds.height * $1.bounds.width }
        }
    }
#endif
