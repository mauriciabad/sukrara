// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The widget's own words in the two languages the app speaks (the card's words are the renderer's `CardWords`):
/// like the renderer, the extension carries no string catalog.
struct WidgetWords: Sendable {
    let valueName, valueDescription, graphName, graphDescription, combinedName, combinedDescription: String
    /// No snapshot to show: the app isn't running or set up yet, or wrote a format this widget doesn't read.
    let openApp: String
    let openAppSpoken: String
    /// "Glucose: no data." before a reason, for VoiceOver.
    let noData: String
    /// A no-data reason (`NoDataReason`, #72) in fewer words than the panel's: what it is, and where to go (the
    /// click opens the panel, which has the action).
    let reason: @Sendable (NoDataReason) -> (title: String, next: String)

    static let en = WidgetWords(
        valueName: "Glucose only", valueDescription: "Current glucose, trend and time in range.",
        graphName: "Graph only", graphDescription: "The graph with time in range beside it.",
        combinedName: "Glucose and graph", combinedDescription: "Value, time-in-range rings and the graph.",
        openApp: "Open Sukrara", openAppSpoken: "Glucose: no data. Open Sukrara.", noData: "Glucose: no data.",
        reason: { r in
            let follow = "Open Sukrara to follow with an invite"
            let why = "Open Sukrara to see why"
            switch r {
            case .offlineBuild: return ("Not monitoring", "Development build")
            case .noSource: return ("No source", "Open Sukrara to pick one")
            case .nightscout(.noSite): return ("Not connected to Nightscout", "Open Sukrara to connect")
            case .notFollowing: return ("Not following anyone yet", follow)
            case .waitingApproval: return ("Waiting for them to allow this Mac", "They allow it on their phone")
            case .declined: return ("They declined", follow)
            case .inviteUsed: return ("The invite was used by another device", follow)
            case .inviteExpired: return ("The invite expired before they answered", follow)
            case .revoked: return ("They stopped sharing", follow)
            case .broken: return ("Following stopped", why)
            case .accountUnreadable(let service): return ("Can't read your \(service) account", why)
            case .accountRefused(let service):
                return ("Sukrara isn't allowed to read your \(service) account", "Open Sukrara to try again")
            case .accountLost(let service):
                return ("Sukrara no longer has your \(service) account", "Open Sukrara to sign in again")
            case .clockBehind: return ("This Mac's clock is behind", "Set the date and time to automatic")
            case .wearer(let quiet): return Self.wearer(quiet, .en)
            case .updateToFollow(let thisApp):
                return thisApp
                    ? ("Update Sukrara", "Until then, new readings can't be shown")
                    : ("Their phone needs to update Sukrara", "New readings come once they update it")
            case .juggluco(.looking): return ("Looking for Juggluco", "On this network")
            case .juggluco(.firstReading): return ("Waiting for Juggluco's first reading", "On this network")
            case .juggluco: return ("No reading from Juggluco", why)
            case .nightscout(.connecting): return ("Connecting to Nightscout", "Over the internet")
            case .nightscout(.offline): return ("No internet", "Sukrara catches up when you're back")
            case .nightscout(.signedOut): return ("Nightscout refused the token", "Open Sukrara to sign in again")
            case .nightscout: return ("No reading from Nightscout", why)
            case .libreLinkUp(.notSignedIn): return ("Not signed in to LibreLinkUp", "Open Sukrara to sign in")
            case .libreLinkUp(.connecting): return ("Connecting to LibreLinkUp", "Over the internet")
            case .libreLinkUp(.offline): return ("No internet", "Sukrara catches up when you're back")
            case .libreLinkUp(.signedOut):
                return ("LibreLinkUp refused the password", "Open Sukrara to sign in again")
            case .libreLinkUp(.maintenance(let until)):
                return (
                    "LibreView maintenance", until.map { "Until \(Self.clock($0))" } ?? "Glucose comes back by itself"
                )
            case .libreLinkUp: return ("No reading from LibreLinkUp", why)
            case .dexcomShare(.notSignedIn): return ("Not signed in to Dexcom Share", "Open Sukrara to sign in")
            case .dexcomShare(.connecting): return ("Connecting to Dexcom Share", "Over the internet")
            case .dexcomShare(.offline): return ("No internet", "Sukrara catches up when you're back")
            case .dexcomShare(.signedOut): return ("Dexcom refused the password", "Open Sukrara to sign in again")
            case .dexcomShare: return ("No reading from Dexcom Share", why)
            case .careLink(.notSignedIn): return ("Not signed in to CareLink", "Open Sukrara to sign in")
            case .careLink(.connecting): return ("Connecting to CareLink", "Over the internet")
            case .careLink(.offline): return ("No internet", "Sukrara catches up when you're back")
            case .careLink(.silent): return ("Nothing new from CareLink", "MiniMed Mobile hasn't uploaded")
            case .careLink(.signedOut): return ("CareLink signed Sukrara out", "Open Sukrara to sign in again")
            case .careLink: return ("No reading from CareLink", why)
            }
        })

    static let es = WidgetWords(
        valueName: "Solo glucosa", valueDescription: "Glucosa actual, tendencia y tiempo en rango.",
        graphName: "Solo gráfica", graphDescription: "La gráfica con el tiempo en rango al lado.",
        combinedName: "Glucosa y gráfica", combinedDescription: "Valor, anillos de tiempo en rango y la gráfica.",
        openApp: "Abre Sukrara", openAppSpoken: "Glucosa: sin datos. Abre Sukrara.", noData: "Glucosa: sin datos.",
        reason: { r in
            let follow = "Abre Sukrara para seguir con una invitación"
            let why = "Abre Sukrara para ver por qué"
            switch r {
            case .offlineBuild: return ("Sin monitorizar", "Versión de desarrollo")
            case .noSource: return ("Sin fuente", "Abre Sukrara para elegir una")
            case .nightscout(.noSite): return ("Sin conexión con Nightscout", "Abre Sukrara para conectar")
            case .notFollowing: return ("Aún no sigues a nadie", follow)
            case .waitingApproval:
                return ("Esperando a que permita este Mac", "Lo permite en su móvil")
            case .declined: return ("Lo ha rechazado", follow)
            case .inviteUsed: return ("Otro dispositivo usó la invitación", follow)
            case .inviteExpired: return ("La invitación caducó sin respuesta", follow)
            case .revoked: return ("Ha dejado de compartir", follow)
            case .broken: return ("Se dejó de seguir", why)
            case .accountUnreadable(let service): return ("No se puede leer tu cuenta de \(service)", why)
            case .accountRefused(let service):
                return ("Sukrara no tiene permiso para leer tu cuenta de \(service)", "Abre Sukrara para reintentarlo")
            case .accountLost(let service):
                return ("Sukrara ya no tiene tu cuenta de \(service)", "Abre Sukrara para volver a iniciar sesión")
            case .clockBehind:
                return ("El reloj de este Mac va atrasado", "Pon la fecha y la hora en automático")
            case .wearer(let quiet): return Self.wearer(quiet, .es)
            case .updateToFollow(let thisApp):
                return thisApp
                    ? ("Actualiza Sukrara", "Hasta entonces, no se pueden mostrar las lecturas nuevas")
                    : ("Su móvil tiene que actualizar Sukrara", "Las lecturas nuevas llegarán cuando la actualice")
            case .juggluco(.looking): return ("Buscando Juggluco", "En esta red")
            case .juggluco(.firstReading): return ("Esperando la primera lectura de Juggluco", "En esta red")
            case .juggluco: return ("Sin lecturas de Juggluco", why)
            case .nightscout(.connecting): return ("Conectando con Nightscout", "Por internet")
            case .nightscout(.offline): return ("Sin internet", "Sukrara se pone al día cuando vuelva")
            case .nightscout(.signedOut):
                return ("Nightscout rechazó el token", "Abre Sukrara para volver a iniciar sesión")
            case .nightscout: return ("Sin lecturas de Nightscout", why)
            case .libreLinkUp(.notSignedIn):
                return ("No has iniciado sesión en LibreLinkUp", "Abre Sukrara para iniciar sesión")
            case .libreLinkUp(.connecting): return ("Conectando con LibreLinkUp", "Por internet")
            case .libreLinkUp(.offline): return ("Sin internet", "Sukrara se pone al día cuando vuelva")
            case .libreLinkUp(.signedOut):
                return ("LibreLinkUp rechazó la contraseña", "Abre Sukrara para volver a iniciar sesión")
            case .libreLinkUp(.maintenance(let until)):
                return (
                    "Mantenimiento de LibreView",
                    until.map { "Hasta las \(Self.clock($0))" } ?? "La glucosa vuelve sola"
                )
            case .libreLinkUp: return ("Sin lecturas de LibreLinkUp", why)
            case .dexcomShare(.notSignedIn):
                return ("No has iniciado sesión en Dexcom Share", "Abre Sukrara para iniciar sesión")
            case .dexcomShare(.connecting): return ("Conectando con Dexcom Share", "Por internet")
            case .dexcomShare(.offline): return ("Sin internet", "Sukrara se pone al día cuando vuelva")
            case .dexcomShare(.signedOut):
                return ("Dexcom rechazó la contraseña", "Abre Sukrara para volver a iniciar sesión")
            case .dexcomShare: return ("Sin lecturas de Dexcom Share", why)
            case .careLink(.notSignedIn):
                return ("No has iniciado sesión en CareLink", "Abre Sukrara para iniciar sesión")
            case .careLink(.connecting): return ("Conectando con CareLink", "Por internet")
            case .careLink(.offline): return ("Sin internet", "Sukrara se pone al día cuando vuelva")
            case .careLink(.silent): return ("Nada nuevo de CareLink", "MiniMed Mobile no ha subido datos")
            case .careLink(.signedOut):
                return ("CareLink cerró la sesión de Sukrara", "Abre Sukrara para volver a entrar")
            case .careLink: return ("Sin lecturas de CareLink", why)
            }
        })

    /// Which side is quiet while following (#265, contracts/sources/status.json): the wearer's phone, its source (the
    /// panel's title and why), or readings that haven't arrived from a working source.
    static func wearer(_ quiet: WearerQuiet, _ language: AppLanguage) -> (title: String, next: String) {
        let words = StatusWords(language)
        let en = language == .en
        switch quiet {
        case .silent:
            return en
                ? (words.titleSilent, "Their phone may be off or offline")
                : (words.titleSilent, "Su móvil puede estar apagado o sin conexión")
        case .source(let s, _):
            let connected = en ? "Their phone is connected" : "Su móvil está conectado"
            guard s.problem else { return (words.titleNotArriving, connected) }
            if s.st == "maintenance", let until = s.until {
                return (words.titleSource(s.src), words.maintenanceUntil(clock(TimeInterval(until))))
            }
            return (words.titleSource(s.src), words.why(s.st) ?? connected)
        }
    }

    /// A clock time (epoch s) as THE clock writes it.
    static func clock(_ t: TimeInterval) -> String { Clock.time(Date(timeIntervalSince1970: t)) }

    static var current: WidgetWords {
        Bundle.preferredLocalizations(from: ["en", "es"]).first == "es" ? .es : .en
    }
}
