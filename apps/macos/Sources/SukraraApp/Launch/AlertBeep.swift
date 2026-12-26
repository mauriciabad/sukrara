// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import AppKit

    /// macOS's alert beep in this process. AppKit plays it by itself (a key nothing answers, a click behind a dialog),
    /// also in a test that types into a window nobody sees: test runs beeped on the owner's Mac hundreds of times a day
    /// (#364), beside an app whose sounds mean something. AppKit's own switch, not public, so only in debug builds; the
    /// tests fail if a macOS no longer has it.
    public enum AlertBeep {
        private static let get = NSSelectorFromString("_alertType")
        private static let set = NSSelectorFromString("_setAlertType:")

        /// On only where `mode` may make a sound.
        public static func follow(_ mode: LaunchMode) {
            guard !mode.makesSound, let method = class_getClassMethod(NSSound.self, set) else { return }
            typealias Set = @convention(c) (AnyClass, Selector, UInt) -> Void
            unsafeBitCast(method_getImplementation(method), to: Set.self)(NSSound.self, set, 0)
        }

        /// Whether a beep of this process is heard (or flashes the screen: Accessibility's choice).
        static var isOn: Bool {
            guard let method = class_getClassMethod(NSSound.self, get) else { return true }
            typealias Get = @convention(c) (AnyClass, Selector) -> UInt
            return unsafeBitCast(method_getImplementation(method), to: Get.self)(NSSound.self, get) != 0
        }
    }
#endif
