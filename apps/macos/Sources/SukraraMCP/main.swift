// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore

// What ChatGPT, Claude and other programs on this Mac start to ask Sukrara (Contents/Helpers/SukraraMCP, both versions):
// it speaks the Model Context Protocol over stdin and stdout and passes each question to the Sukrara that is open. It
// reads and keeps nothing itself, and its sandbox lets it reach only Sukrara's App Group: no network, no files.

/// Sukrara.app around this helper; nil = a bare build.
let app: URL? = {
    var path = [CChar](repeating: 0, count: Int(4 * MAXPATHLEN))
    guard proc_pidpath(getpid(), &path, UInt32(path.count)) > 0 else { return nil }
    let bundle = URL(filePath: String(cString: path)).deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent()
    return bundle.pathExtension == "app" ? bundle : nil
}()
let info = app.flatMap { NSDictionary(contentsOf: $0.appending(path: "Contents/Info.plist")) }
let secret = ProcessInfo.processInfo.environment[AssistantLink.secretVariable] ?? ""
var socket = AssistantLink.socket()
#if DEBUG
    // a dev run's own folder, never the installed Sukrara's
    socket = ProcessInfo.processInfo.environment["SUKRARA_ASK"].map { URL(filePath: $0).appending(path: "ask") }
#endif

let talk = AssistantProtocol(version: info?["CFBundleShortVersionString"] as? String ?? "0") { action, arguments in
    let call = AssistantLink.Call(secret: secret, action: action, arguments: arguments)
    if let socket, let reply = AssistantLink.ask(call, at: socket) { return reply }
    let open = !NSRunningApplication.runningApplications(withBundleIdentifier: SukraraIDs.appBundleID).isEmpty
    return open ? .off() : .closed()
}
while let line = readLine() {
    guard let answer = talk.answer(to: Data(line.utf8)) else { continue }
    // one line each, and nothing else ever goes to stdout
    guard (try? FileHandle.standardOutput.write(contentsOf: answer + Data("\n".utf8))) != nil else { break }
}
