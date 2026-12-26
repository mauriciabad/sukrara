// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore

/// Puts Sukrara into an AI app's settings with a secret of its own: Claude takes a small extension file and asks the
/// person, ChatGPT (and Codex) read a table in ~/.codex/config.toml, any other app gets the text to paste.
enum AssistantSetup {
    static let claudeID = "com.anthropic.claudefordesktop"
    static let chatGPTID = "com.openai.codex"

    /// The program they start, inside this Sukrara: updated with it.
    static var helper: String { Bundle.main.bundleURL.appending(path: "Contents/Helpers/SukraraMCP").path }

    /// macOS runs an app opened from the disk image or Downloads from a folder that is gone the next time.
    static var willMove: Bool { helper.contains("/AppTranslocation/") || helper.hasPrefix("/Volumes/") }

    static func app(_ id: String) -> URL? { NSWorkspace.shared.urlForApplication(withBundleIdentifier: id) }

    // MARK: Claude

    /// Opens the extension in Claude, which shows what it is and asks to install it. False = Claude didn't open.
    static func openInClaude(secret: String) async -> Bool {
        guard let claude = app(claudeID) else { return false }
        clear()
        let file = folder.appending(path: "Sukrara.mcpb")
        do {
            try FileManager.default.createDirectory(
                at: folder, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
            try claudeExtension(helper: helper, secret: secret, version: WindowCoordinator.version).write(to: file)
            _ = try await NSWorkspace.shared.open(
                [file], withApplicationAt: claude, configuration: NSWorkspace.OpenConfiguration())
        } catch { return false }
        // Claude reads it when it opens and when *Install* is pressed
        ending = Task {
            guard (try? await Task.sleep(for: .seconds(600))) != nil else { return }
            clear()
        }
        return true
    }

    /// The ten minutes of the file that is there now: *Try Again* makes another one, with its own.
    private static var ending: Task<Void, Never>?

    private static let folder = FileManager.default.temporaryDirectory.appending(
        path: "\(Bundle.main.bundleIdentifier ?? "dev").claude")

    /// The file for Claude has its secret: it goes once Claude has asked, after ten minutes, and when Sukrara opens or quits.
    static func clear() {
        ending?.cancel()
        try? FileManager.default.removeItem(at: folder)
    }

    /// A desktop extension (MCPB, manifest 0.3) with settings alone: what it starts is `helper`.
    nonisolated static func claudeExtension(helper: String, secret: String, version: String) throws -> Data {
        let manifest: [String: Any] = [
            "manifest_version": "0.3", "name": "sukrara", "display_name": "Sukrara", "version": version,
            "description":
                "Asks Sukrara on this Mac for the glucose, its summaries and the treatments logged. It only reads.",
            "author": ["name": "Maurici Abad", "url": "https://sukrara.mauri.app"],
            "privacy_policies": ["https://sukrara.mauri.app/privacy"],
            "server": [
                "type": "binary", "entry_point": "README.txt",
                "mcp_config": [
                    "command": helper, "args": [String](), "env": [AssistantLink.secretVariable: secret],
                ],
            ],
            "tools": AssistantAction.allCases.map { ["name": $0.rawValue] },
            "compatibility": ["platforms": ["darwin"]],
        ]
        let json = try JSONSerialization.data(
            withJSONObject: manifest, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes])
        return Zip.stored([
            ("manifest.json", json), ("README.txt", Data("Starts SukraraMCP inside Sukrara.app.\n".utf8)),
        ])
    }

    // MARK: ChatGPT

    enum ChatGPTResult { case done, cancelled, notThere, unreadable }

    /// Writes Sukrara's table in ~/.codex; the App Store version may only write where the person says, so it asks for it.
    /// `secret` is made only once the folder is given.
    static func addToChatGPT(secret: () -> String) async -> ChatGPTResult {
        var folder = realHome.appending(path: ".codex", directoryHint: .isDirectory)
        if NSHomeDirectory() != realHome.path {
            let panel = NSOpenPanel()
            panel.canChooseDirectories = true
            panel.canChooseFiles = false
            panel.showsHiddenFiles = true
            panel.directoryURL = folder
            panel.message = L10n.t("Click Allow without choosing anything: this is ChatGPT's settings folder.")
            panel.prompt = L10n.t("Allow")
            guard await panel.begin() == .OK, let chosen = panel.url else { return .cancelled }
            folder = chosen
        }
        guard folder.lastPathComponent == ".codex", FileManager.default.fileExists(atPath: folder.path) else {
            return .notThere
        }
        let file = folder.appending(path: "config.toml").resolvingSymlinksInPath()
        do {
            let now =
                FileManager.default.fileExists(atPath: file.path) ? try String(contentsOf: file, encoding: .utf8) : ""
            guard canAdd(to: now) else { return .unreadable }
            try chatGPTSettings(now, helper: helper, secret: secret()).write(
                to: file, atomically: true, encoding: .utf8)
            try FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: file.path)
            return .done
        } catch { return .unreadable }
    }

    /// Whether a table can be added at the end: not where the servers are written in one line, or Sukrara with dots.
    nonisolated static func canAdd(to text: String) -> Bool {
        !text.components(separatedBy: .newlines).contains {
            let key = bare($0)
            return key.hasPrefix("mcp_servers=") || key.hasPrefix("mcp_servers.") || key.hasPrefix("sukrara=")
                || key.hasPrefix("sukrara.")
        }
    }

    /// `text` with Sukrara's table at its end instead of the one it had; every other line stays as it is.
    nonisolated static func chatGPTSettings(_ text: String, helper: String, secret: String) -> String {
        var own = false
        var lines = text.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n").filter { line in
            let key = bare(line)
            if key.hasPrefix("[") {
                own = key.hasPrefix("[mcp_servers.sukrara]") || key.hasPrefix("[mcp_servers.sukrara.")
            }
            return !own || key.hasPrefix("#")  // a comment is the person's
        }
        while lines.last?.trimmingCharacters(in: .whitespaces).isEmpty == true { lines.removeLast() }
        func quoted(_ s: String) -> String {
            "\"" + s.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "\"", with: "\\\"") + "\""
        }
        lines += lines.isEmpty ? [] : [""]
        lines += [
            "[mcp_servers.sukrara]", "command = \(quoted(helper))", "",
            "[mcp_servers.sukrara.env]", "\(AssistantLink.secretVariable) = \(quoted(secret))", "",
        ]
        return lines.joined(separator: "\n")
    }

    nonisolated private static func bare(_ line: some StringProtocol) -> String {
        String(line).filter { !$0.isWhitespace && $0 != "\"" && $0 != "'" }
    }

    /// The home folder itself: the App Store version's own is its container.
    private static var realHome: URL {
        getpwuid(getuid()).map { URL(filePath: String(cString: $0.pointee.pw_dir)) }
            ?? FileManager.default.homeDirectoryForCurrentUser
    }

    // MARK: any other app

    /// What most apps with MCP take in their settings file.
    nonisolated static func json(helper: String, secret: String) -> String {
        let all = [
            "mcpServers": [
                "sukrara": ["command": helper, "env": [AssistantLink.secretVariable: secret]] as [String: Any]
            ]
        ]
        let data = try? JSONSerialization.data(
            withJSONObject: all, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes])
        return data.map { String(decoding: $0, as: UTF8.self) } ?? ""
    }

    /// Claude Code, in a terminal.
    nonisolated static func claudeCode(helper: String, secret: String) -> String {
        let path = "'" + helper.replacingOccurrences(of: "'", with: "'\\''") + "'"
        // an entry it had would stay, with a secret that opens nothing any more
        return
            "claude mcp remove --scope user sukrara 2>/dev/null; claude mcp add --scope user --env \(AssistantLink.secretVariable)=\(secret) --transport stdio sukrara -- \(path)"
    }
}

/// A zip of small files, not compressed: what Claude's extension needs, and nothing of macOS makes one without a folder in it.
enum Zip {
    nonisolated static func stored(_ files: [(name: String, data: Data)]) -> Data {
        var body = Data()
        var index = Data()
        func put(_ values: UInt16..., to d: inout Data) {
            for v in values { withUnsafeBytes(of: v.littleEndian) { d.append(contentsOf: $0) } }
        }
        func put(_ values: UInt32..., to d: inout Data) {
            for v in values { withUnsafeBytes(of: v.littleEndian) { d.append(contentsOf: $0) } }
        }
        for file in files {
            let size = UInt32(file.data.count), start = UInt32(body.count)
            var head = Data()
            // version 2.0, no flags, stored, midnight of 1 January 1980
            put(20, 0, 0, 0, 0x21 as UInt16, to: &head)
            put(crc32(file.data), size, size, to: &head)
            put(UInt16(file.name.utf8.count), 0, to: &head)
            put(0x0403_4b50 as UInt32, to: &body)
            body += head + Data(file.name.utf8) + file.data
            put(0x0201_4b50 as UInt32, to: &index)
            put(20 as UInt16, to: &index)
            index += head
            put(0, 0, 0 as UInt16, to: &index)
            put(0, start, to: &index)
            index += Data(file.name.utf8)
        }
        var end = Data()
        put(0x0605_4b50 as UInt32, to: &end)
        put(0, 0, UInt16(files.count), UInt16(files.count), to: &end)
        put(UInt32(index.count), UInt32(body.count), to: &end)
        put(0 as UInt16, to: &end)
        return body + index + end
    }

    nonisolated static func crc32(_ data: Data) -> UInt32 {
        ~data.reduce(~0 as UInt32) { crc, byte in
            (0..<8).reduce(crc ^ UInt32(byte)) { c, _ in c >> 1 ^ (c & 1 == 1 ? 0xedb8_8320 : 0) }
        }
    }
}
