// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore

// Starts Sukrara for Mac again when it stops by its own fault (#321). Sukrara starts this helper with itself and it
// waits, using no processor, until Sukrara ends: quit → it ends too; a fault → it does what `RestartRule` says. It
// registers nothing with macOS and never outlives a quit, so it needs no permission and leaves nothing behind.

guard CommandLine.arguments.count == 2,
    let order = try? JSONDecoder().decode(RestartOrder.self, from: Data(CommandLine.arguments[1].utf8))
else { exit(2) }

/// Waits for the end of the app: how, and what the kernel said.
func waitForEnd(of pid: pid_t) -> (end: AppEnd, reason: String) {
    let queue = kqueue()
    var change = kevent(
        ident: UInt(pid), filter: Int16(EVFILT_PROC), flags: UInt16(EV_ADD | EV_ONESHOT),
        fflags: UInt32(NOTE_EXIT) | UInt32(NOTE_EXITSTATUS) | UInt32(NOTE_EXIT_DETAIL), data: 0, udata: nil)
    var event = kevent()
    let listens = kevent(queue, &change, 1, nil, 0, nil) == 0
    let gone = !listens && errno == ESRCH
    if listens { while kevent(queue, nil, 0, &event, 1, nil) < 0 && errno == EINTR {} }
    // the app's end of the pipe closes with it: "q" is there or never comes
    var byte: UInt8 = 0
    var got = read(STDIN_FILENO, &byte, 1)
    while got < 0 && errno == EINTR { got = read(STDIN_FILENO, &byte, 1) }
    let saidQuit = got == 1 && byte == RestartOrder.quitting
    guard listens else {
        // it ended before this helper could listen: a start that failed at once. Any other refusal: not known, so
        // nothing that could be a wish to close it is undone
        return (saidQuit ? .quit : gone ? .fault : .closed, "unknown")
    }
    let detail = Int32(truncatingIfNeeded: event.data)
    let macOS = AppStop.macOS(detail)
    let status = detail & 0xffff
    return (
        AppEnd(status: status, saidQuit: saidQuit, byMacOS: macOS != nil), macOS ?? AppStop.reason(status: status)
    )
}

/// Opens Sukrara without taking the keyboard from what the person is doing. False = macOS couldn't.
@MainActor func open() async -> Bool {
    let how = NSWorkspace.OpenConfiguration()
    how.activates = false
    how.addsToRecentItems = false
    for _ in 0..<5 {
        guard let app = try? await NSWorkspace.shared.openApplication(at: order.app, configuration: how) else {
            return false
        }
        // on a busy Mac the one that ended is still on macOS's list
        if app.processIdentifier != order.pid { return true }
        try? await Task.sleep(for: .seconds(1))
    }
    return false
}

/// Says that nobody is monitoring, in front of everything and without taking the keyboard. True = open Sukrara. It
/// goes by itself when Sukrara is opened another way.
@MainActor func ask(_ title: String, _ text: String, isOpened: () -> Bool) async -> Bool {
    let icon = order.app.appending(path: "Contents/Resources/AppIcon.icns")
    let words: [CFString: Any] = [
        kCFUserNotificationAlertHeaderKey: title,
        kCFUserNotificationAlertMessageKey: text,
        kCFUserNotificationDefaultButtonTitleKey: order.words.open,
        kCFUserNotificationAlternateButtonTitleKey: order.words.close,
        kCFUserNotificationIconURLKey: icon as CFURL,
    ]
    var error: Int32 = 0
    guard
        let alert = CFUserNotificationCreate(
            nil, 0, CFOptionFlags(kCFUserNotificationStopAlertLevel), &error, words as CFDictionary)
    else { return false }
    while true {
        var answer: CFOptionFlags = 0
        let result = CFUserNotificationReceiveResponse(alert, 0.1, &answer)
        if result == 0 { return answer & 0x3 == CFOptionFlags(kCFUserNotificationDefaultResponse) }
        // anything but "not answered yet": the alert is gone with what shows it (a log out)
        guard result == MACH_RCV_TIMED_OUT else { return false }
        if isOpened() {
            CFUserNotificationCancel(alert)
            return false
        }
        try? await Task.sleep(for: .seconds(1))
    }
}

let started = ContinuousClock.now
let ended = waitForEnd(of: order.pid)
let at = Date()
let ran = (ContinuousClock.now - started) / .seconds(1)
let files = StopFiles(directory: order.directory)
let next = RestartRule.next(after: ended.end, before: order.inARow, ran: ran)
if ended.end == .quit { exit(0) }
let stop = AppStop(
    at: at, first: next.inARow > 1 ? order.first ?? at : at, inARow: next.inARow, reason: ended.reason,
    restarts: next.step != .giveUp && next.step != .stay)
files.save(stop)
let saved = files.holds(stop)

/// Sukrara was opened since it stopped (every start takes the stop), also when it was quit again: then it is no
/// longer this helper's to open.
@MainActor func isOpened() -> Bool {
    if saved { return !files.holds(stop) }
    return NSRunningApplication.runningApplications(withBundleIdentifier: order.bundleID).contains {
        $0.processIdentifier != order.pid && !$0.isTerminated
    }
}

/// Asks to open Sukrara, again while macOS can't.
@MainActor func askToOpen(_ title: String, _ text: String) async {
    guard await ask(title, text, isOpened: isOpened) else { return }
    while await !open() {
        guard await ask(order.words.cannotOpenTitle, order.words.cannotOpenText, isOpened: isOpened) else { return }
    }
}

switch next.step {
case .stay: break
case .restart(let wait):
    try? await Task.sleep(for: .seconds(wait), tolerance: .zero)
    // or moved to the Trash
    guard !isOpened(), FileManager.default.fileExists(atPath: order.app.path) else { break }
    if await !open() { await askToOpen(order.words.cannotOpenTitle, order.words.cannotOpenText) }
case .giveUp:
    await askToOpen(order.words.title, order.words.text)
}
