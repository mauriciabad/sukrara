// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
@preconcurrency import MetricKit

/// Where Sukrara stopped the last time it crashed, as iOS tells it at the next start: kept on this iPhone, and sent only in a
/// report. Only addresses in the code and iOS's own codes are taken: an error's own words may quote anything.
final class CrashKeeper: NSObject, MXMetricManagerSubscriber {
    static let shared = CrashKeeper()

    private nonisolated let files: ReportFiles

    private override init() {
        files = Help.files
        super.init()
    }

    func start() { MXMetricManager.shared.add(self) }

    // iOS asks for nothing more than that it is there
    nonisolated func didReceive(_ payloads: [MXMetricPayload]) {}

    nonisolated func didReceive(_ payloads: [MXDiagnosticPayload]) {
        for payload in payloads {
            guard let crash = payload.crashDiagnostics?.last else { continue }
            let record = CrashRecord(at: payload.timeStampEnd, text: Self.text(crash, at: payload.timeStampEnd))
            files.save(record)
            Task { @MainActor in Live.shared.model.doors.settings.tell(crash: files.crash) }
        }
    }

    private nonisolated static func text(_ crash: MXCrashDiagnostic, at: Date) -> String {
        let about = crash.metaData
        var lines = [
            "app: \(crash.applicationVersion) (\(about.applicationBuildVersion))",
            "phone: \(about.deviceType) \(about.osVersion)", "at: \(at.formatted(.iso8601))",
        ]
        if let signal = crash.signal { lines.append("signal: \(signal)") }
        if let type = crash.exceptionType { lines.append("exception: \(type) code \(crash.exceptionCode ?? 0)") }
        if let name = crash.exceptionReason?.exceptionName { lines.append("name: \(name)") }
        if let why = crash.terminationReason { lines.append("ended: \(why)") }
        return (lines + frames(crash.callStackTree.jsonRepresentation())).joined(separator: "\n")
    }

    /// The thread that crashed, one line a call, the innermost first: "Sukrara +123456". Each binary's id is said once.
    nonisolated static func frames(_ json: Data) -> [String] {
        guard let tree = try? JSONDecoder().decode(Tree.self, from: json),
            let stack = tree.callStacks.first(where: { $0.threadAttributed == true }) ?? tree.callStacks.first
        else { return [] }
        var (lines, ids): ([String], [String: String]) = ([], [:])
        var frame = stack.callStackRootFrames.first
        while let now = frame, lines.count < 100 {
            let name = now.binaryName ?? "?"
            lines.append("\(name) +\(now.offsetIntoBinaryTextSegment ?? 0)")
            if let id = now.binaryUUID { ids[name] = id }
            frame = now.subFrames?.first
        }
        return lines + ids.sorted { $0.key < $1.key }.map { "\($0.key): \($0.value)" }
    }

    private nonisolated struct Tree: Decodable {
        struct Stack: Decodable {
            var threadAttributed: Bool?
            var callStackRootFrames: [Frame]
        }
        var callStacks: [Stack]
    }

    private nonisolated final class Frame: Decodable {
        let binaryName: String?
        let binaryUUID: String?
        let offsetIntoBinaryTextSegment: Int?
        let subFrames: [Frame]?
    }
}
