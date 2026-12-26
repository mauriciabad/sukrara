// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The Model Context Protocol as `SukraraMCP` speaks it over stdin and stdout with ChatGPT, Claude and other programs on
/// this Mac: the three reading tools and nothing else. Both ways of opening are served: the handshake (`initialize`, to
/// 2025-11-25) and the one without (2026-07-28). Pure: `ask` passes a tool's call on to Sukrara.
public struct AssistantProtocol {
    public static let modern = ["2026-07-28"]
    public static let legacy = ["2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"]

    let version: String
    let language: AppLanguage
    let ask: (_ action: String, _ arguments: [String: Any]) -> AssistantReply

    /// `version`: Sukrara's.
    public init(
        version: String, language: AppLanguage = .current,
        ask: @escaping (_ action: String, _ arguments: [String: Any]) -> AssistantReply
    ) {
        self.version = version
        self.language = language
        self.ask = ask
    }

    /// The answer to one line; nil = nothing to answer (a notification).
    public func answer(to line: Data) -> Data? {
        guard let any = try? JSONSerialization.jsonObject(with: line) else {
            return Self.line(["id": NSNull(), "error": Self.error(-32700, "Parse error")])
        }
        guard let message = any as? [String: Any], let method = message["method"] as? String else {
            // an answer to something never asked, or a batch (gone since 2025-06-18)
            return any is [Any] ? Self.line(["id": NSNull(), "error": Self.error(-32600, "Invalid request")]) : nil
        }
        guard let id = message["id"], !(id is NSNull) else { return nil }
        let params = message["params"] as? [String: Any] ?? [:]
        let asked = (params["_meta"] as? [String: Any])?["io.modelcontextprotocol/protocolVersion"] as? String
        if let asked, !Self.modern.contains(asked) {
            var wrong = Self.error(-32022, "Unsupported protocol version")
            wrong["data"] = ["supported": Self.modern + Self.legacy, "requested": asked]
            return Self.line(["id": id, "error": wrong])
        }
        var out: [String: Any] = ["id": id]
        switch result(method, params) {
        case .success(var result):
            if asked != nil || method == "server/discover" {
                result["resultType"] = "complete"
                result["_meta"] = ["io.modelcontextprotocol/serverInfo": server]
                if method != "tools/call" {
                    result["ttlMs"] = 3_600_000
                    result["cacheScope"] = "private"
                }
            }
            out["result"] = result
        case .failure(let wrong): out["error"] = Self.error(wrong.code, wrong.message)
        }
        return Self.line(out)
    }

    private struct Wrong: Error {
        var code: Int
        var message: String
    }

    private func result(_ method: String, _ params: [String: Any]) -> Result<[String: Any], Wrong> {
        switch method {
        case "server/discover":
            return .success([
                "supportedVersions": Self.modern + Self.legacy, "capabilities": ["tools": [String: Any]()],
                "instructions": Self.instructions,
            ])
        case "initialize":
            let wanted = params["protocolVersion"] as? String ?? ""
            return .success([
                "protocolVersion": Self.legacy.contains(wanted) ? wanted : Self.legacy[0],
                "capabilities": ["tools": [String: Any]()], "serverInfo": server, "instructions": Self.instructions,
            ])
        case "ping": return .success([:])
        case "tools/list": return .success(["tools": AssistantTool.all.map { $0.json(language) }])
        case "tools/call":
            let name = params["name"] as? String ?? ""
            guard AssistantAction(rawValue: name) != nil else {
                return .failure(Wrong(code: -32602, message: "Unknown tool"))
            }
            guard let arguments = (params["arguments"] ?? [String: Any]()) as? [String: Any] else {
                return .failure(Wrong(code: -32602, message: "Invalid arguments"))
            }
            let reply = ask(name, arguments)
            return .success(["content": [["type": "text", "text": reply.text]], "isError": reply.error])
        default: return .failure(Wrong(code: -32601, message: "Method not found"))
        }
    }

    private var server: [String: Any] { ["name": "sukrara", "title": "Sukrara", "version": version] }

    /// What every program is told once, beside each tool's own description.
    static let instructions = """
        Sukrara shows the glucose of the person who wears a sensor, and these tools only read it. Say what they answer as \
        it is, with whose it is and its age, and work out no other numbers. When a tool fails, Sukrara doesn't know: say so, \
        and never that there was nothing. \
        Never suggest insulin, a dose, a ratio or a change of therapy: that is for the person and their care team.
        """

    private static func error(_ code: Int, _ message: String) -> [String: Any] { ["code": code, "message": message] }

    private static func line(_ message: [String: Any]) -> Data? {
        var all = message
        all["jsonrpc"] = "2.0"
        return try? JSONSerialization.data(withJSONObject: all, options: [.sortedKeys, .withoutEscapingSlashes])
    }
}

/// A reading action as an AI program is told of it: contracts/assistants/actions.json word for word (`AssistantToolsTests`).
public struct AssistantTool: Sendable {
    public struct Choice: Sendable {
        public var name: String
        public var title: (en: String, es: String)
        public var values: [String]
        public var standard: String?
    }
    public var action: AssistantAction
    public var title: (en: String, es: String)
    public var model: (en: String, es: String)
    public var choice: Choice?
    /// `last_treatments`' hours back.
    public var hours: (en: String, es: String)?

    func json(_ language: AppLanguage) -> [String: Any] {
        func said(_ text: (en: String, es: String)) -> String { language == .es ? text.es : text.en }
        var properties: [String: Any] = [:]
        if let choice {
            var p: [String: Any] = ["type": "string", "enum": choice.values, "description": said(choice.title)]
            p["default"] = choice.standard
            properties[choice.name] = p
        }
        if let hours {
            properties["hours"] = [
                "type": "integer", "minimum": AssistantQuestion.hours.lowerBound,
                "maximum": AssistantQuestion.hours.upperBound, "default": AssistantQuestion.defaultHours,
                "description": said(hours),
            ]
        }
        return [
            "name": action.rawValue, "title": said(title), "description": said(model),
            "inputSchema": ["type": "object", "properties": properties, "additionalProperties": false],
            "annotations": [
                "title": said(title), "readOnlyHint": true, "destructiveHint": false, "idempotentHint": true,
                "openWorldHint": false,
            ],
        ]
    }

    public static let all: [AssistantTool] = [
        AssistantTool(
            action: .glucoseNow, title: ("Glucose now", "Glucosa ahora"),
            model: (
                """
                The latest glucose of the person who wears the sensor: value, unit, trend, range and how long ago it \
                was measured. Call it again for every question about now: an earlier answer is old within minutes. \
                Say the age and, when the answer names a person, whose glucose it is. If it fails there is no \
                current value: say so, and give no number. Never suggest insulin, a dose or a change of therapy.
                """,
                """
                La última glucosa de la persona que lleva el sensor: valor, unidad, tendencia, rango y hace cuánto \
                se midió. Pídela de nuevo para cada pregunta sobre ahora: una respuesta anterior queda vieja en \
                minutos. Di la antigüedad y, si la respuesta nombra a una persona, de quién es. Si falla, no hay \
                valor actual: dilo, sin ningún número. No sugieras nunca insulina, una dosis ni un cambio de \
                tratamiento.
                """
            )),
        AssistantTool(
            action: .glucosePeriod, title: ("Glucose over a period", "Glucosa en un periodo"),
            model: (
                """
                A summary of the glucose over a period, already worked out: average, time in range, the lowest and \
                the highest value with their times, and how many lows there were. Repeat its numbers as they are: \
                don't work out others from them. Never suggest insulin, a dose or a change of therapy.
                """,
                """
                Un resumen de la glucosa en un periodo, ya calculado: media, tiempo en rango, el valor más bajo y el \
                más alto con su hora, y cuántas bajas hubo. Repite sus números tal cual: no calcules otros con \
                ellos. No sugieras nunca insulina, una dosis ni un cambio de tratamiento.
                """
            ),
            choice: Choice(
                name: "period", title: ("Period", "Periodo"),
                values: AssistantQuestion.Period.allCases.map(\.rawValue), standard: "today")),
        AssistantTool(
            action: .lastTreatments, title: ("Last treatments", "Últimos tratamientos"),
            model: (
                """
                The treatments logged in the last hours, newest first: rapid insulin, long-acting insulin and carbs, \
                with amounts and times. What isn't in it may still have been taken: it wasn't logged, or Sukrara \
                can't see it. When the answer says what may be missing, say that first; if it fails, nobody knows \
                what was logged. Never suggest insulin, a dose or a change of therapy.
                """,
                """
                Los tratamientos registrados en las últimas horas, primero el más reciente: insulina rápida, insulina \
                lenta e hidratos, con cantidad y hora. Lo que no está puede haberse tomado igual: no se registró, o \
                Sukrara no puede verlo. Si la respuesta dice qué puede faltar, dilo primero; si falla, no se sabe qué \
                se registró. No sugieras nunca insulina, una dosis ni un cambio de tratamiento.
                """
            ),
            choice: Choice(
                name: "kind", title: ("Kind", "Tipo"),
                values: AssistantQuestion.kinds.map(\.rawValue), standard: nil),
            hours: ("Hours back", "Horas atrás")),
    ]
}
