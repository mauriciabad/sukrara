// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using static Sukrara.Core.NoDataReason;

namespace Sukrara.App;

/// <summary>The widgets' own words, in the two languages the app speaks (WidgetWords.swift; the card's words are the renderer's
/// <c>CardWords</c>). The names are also in the package's manifest, where Windows' widget picker reads them.</summary>
sealed class WidgetWords(AppLanguage? language = null)
{
    readonly AppLanguage language = language ?? AppLanguage.Current;

    string Say(string en, string es) => language == AppLanguage.En ? en : es;

    public string ValueName => Say("Glucose only", "Solo glucosa");
    public string ValueDescription =>
        Say("Current glucose, trend and time in range.", "Glucosa actual, tendencia y tiempo en rango.");
    public string GraphName => Say("Graph only", "Solo gráfica");
    public string GraphDescription =>
        Say("The graph with time in range beside it.", "La gráfica con el tiempo en rango al lado.");
    public string CombinedName => Say("Glucose and graph", "Glucosa y gráfica");
    public string CombinedDescription =>
        Say("Value, time-in-range rings and the graph.", "Valor, anillos de tiempo en rango y la gráfica.");

    /// <summary>No snapshot to show: the app isn't running or set up yet, or says it in a format this widget doesn't read.
    /// </summary>
    public string OpenApp => Say("Open Sukrara", "Abre Sukrara");

    /// <summary>"Glucose: no data." before a reason.</summary>
    public string NoData => Say("Glucose: no data.", "Glucosa: sin datos.");

    // MARK: only Windows' board

    /// <summary>What a widget shows while the board is closed, so the board opens with this and never with an old
    /// number.</summary>
    public (string Title, string Next) Resting => (
        Say("Getting your glucose…", "Obteniendo tu glucosa…"),
        Say("If it doesn't show, open Sukrara", "Si no aparece, abre Sukrara"));

    /// <summary>When the reading under this text is from, <paramref name="when"/> with its day: the board can go on showing a card
    /// that nobody draws again.</summary>
    public string LastReading(string when) => Say($"Last reading {when}", $"Última lectura {when}");

    /// <summary>What a click does, for Narrator.</summary>
    public string Click => Say("Opens Sukrara", "Abre Sukrara");

    // MARK: why there is no value

    /// <summary>A no-data reason (<see cref="NoDataReason"/>, #72) in fewer words than the panel's: what it is, and where to go
    /// (the click opens the panel, which has the action).</summary>
    public (string Title, string Next) Reason(NoDataReason reason)
    {
        var follow = Say("Open Sukrara to follow with an invite", "Abre Sukrara para seguir con una invitación");
        var why = Say("Open Sukrara to see why", "Abre Sukrara para ver por qué");
        var internet = Say("Over the internet", "Por internet");
        var network = Say("On this network", "En esta red");
        var signIn = Say("Open Sukrara to sign in", "Abre Sukrara para iniciar sesión");
        var signInAgain = Say("Open Sukrara to sign in again", "Abre Sukrara para volver a iniciar sesión");
        var offline = (
            Say("No internet", "Sin internet"),
            Say("Sukrara catches up when you're back", "Sukrara se pone al día cuando vuelva"));
        (string, string) Connecting(string service) =>
            (Say($"Connecting to {service}", $"Conectando con {service}"), internet);
        (string, string) NotSignedIn(string service) =>
            (Say($"Not signed in to {service}", $"No has iniciado sesión en {service}"), signIn);
        (string, string) NoReading(string service) =>
            (Say($"No reading from {service}", $"Sin lecturas de {service}"), why);
        return reason switch
        {
            OfflineBuild => (Say("Not monitoring", "Sin monitorizar"), Say("Development build", "Versión de desarrollo")),
            NoSource => (Say("No source", "Sin fuente"), Say("Open Sukrara to pick one", "Abre Sukrara para elegir una")),
            Nightscout(NightscoutWait.NoSite) => (
                Say("Not connected to Nightscout", "Sin conexión con Nightscout"),
                Say("Open Sukrara to connect", "Abre Sukrara para conectar")),
            NotFollowing => (Say("Not following anyone yet", "Aún no sigues a nadie"), follow),
            WaitingApproval => (
                Say("Waiting for them to allow this PC", "Esperando a que permita este PC"),
                Say("They allow it on their phone", "Lo permite en su móvil")),
            Declined => (Say("They declined", "Lo ha rechazado"), follow),
            InviteUsed => (Say("The invite was used by another device", "Otro dispositivo usó la invitación"), follow),
            InviteExpired => (
                Say("The invite expired before they answered", "La invitación caducó sin respuesta"), follow),
            Revoked => (Say("They stopped sharing", "Ha dejado de compartir"), follow),
            Broken => (Say("Following stopped", "Se dejó de seguir"), why),
            AccountUnreadable(var service) =>
                (Say($"Can't read your {service} account", $"No se puede leer tu cuenta de {service}"), why),
            AccountRefused(var service) => (
                Say($"Sukrara isn't allowed to read your {service} account",
                    $"Sukrara no tiene permiso para leer tu cuenta de {service}"),
                Say("Open Sukrara to try again", "Abre Sukrara para reintentarlo")),
            AccountLost(var service) =>
                (Say($"Sukrara no longer has your {service} account", $"Sukrara ya no tiene tu cuenta de {service}"), signInAgain),
            ClockBehind => (
                Say("This PC's clock is behind", "El reloj de este PC va atrasado"),
                Say("Set the date and time to automatic", "Pon la fecha y la hora en automático")),
            NoDataReason.Wearer(var quiet) => Wearer(quiet),
            UpdateToFollow(var thisApp) => thisApp
                ? (Say("Update Sukrara", "Actualiza Sukrara"),
                    Say("Until then, new readings can't be shown", "Hasta entonces, no se pueden mostrar las lecturas nuevas"))
                : (Say("Their phone needs to update Sukrara", "Su móvil tiene que actualizar Sukrara"),
                    Say("New readings come once they update it", "Las lecturas nuevas llegarán cuando la actualice")),
            Juggluco(JugglucoWait.Looking) => (Say("Looking for Juggluco", "Buscando Juggluco"), network),
            Juggluco(JugglucoWait.FirstReading) =>
                (Say("Waiting for Juggluco's first reading", "Esperando la primera lectura de Juggluco"), network),
            Juggluco => NoReading("Juggluco"),
            Nightscout(NightscoutWait.Connecting) => Connecting("Nightscout"),
            Nightscout(NightscoutWait.Offline) => offline,
            Nightscout(NightscoutWait.SignedOut) =>
                (Say("Nightscout refused the token", "Nightscout rechazó el token"), signInAgain),
            Nightscout => NoReading("Nightscout"),
            NoDataReason.LibreLinkUp(LibreLinkUpWait.NotSignedIn) => NotSignedIn("LibreLinkUp"),
            NoDataReason.LibreLinkUp(LibreLinkUpWait.Connecting) => Connecting("LibreLinkUp"),
            NoDataReason.LibreLinkUp(LibreLinkUpWait.Offline) => offline,
            NoDataReason.LibreLinkUp(LibreLinkUpWait.SignedOut) =>
                (Say("LibreLinkUp refused the password", "LibreLinkUp rechazó la contraseña"), signInAgain),
            NoDataReason.LibreLinkUp(LibreLinkUpWait.Maintenance(var until)) => (
                Say("LibreView maintenance", "Mantenimiento de LibreView"),
                until is { } end
                    ? Say($"Until {ClockText(end)}", $"Hasta las {ClockText(end)}")
                    : Say("Glucose comes back by itself", "La glucosa vuelve sola")),
            NoDataReason.LibreLinkUp => NoReading("LibreLinkUp"),
            NoDataReason.DexcomShare(DexcomShareWait.NotSignedIn) => NotSignedIn("Dexcom Share"),
            NoDataReason.DexcomShare(DexcomShareWait.Connecting) => Connecting("Dexcom Share"),
            NoDataReason.DexcomShare(DexcomShareWait.Offline) => offline,
            NoDataReason.DexcomShare(DexcomShareWait.SignedOut) =>
                (Say("Dexcom refused the password", "Dexcom rechazó la contraseña"), signInAgain),
            NoDataReason.DexcomShare => NoReading("Dexcom Share"),
            CareLink(CareLinkWait.NotSignedIn) => NotSignedIn("CareLink"),
            CareLink(CareLinkWait.Connecting) => Connecting("CareLink"),
            CareLink(CareLinkWait.Offline) => offline,
            CareLink(CareLinkWait.Silent) => (
                Say("Nothing new from CareLink", "Nada nuevo de CareLink"),
                Say("MiniMed Mobile hasn't uploaded", "MiniMed Mobile no ha subido datos")),
            CareLink(CareLinkWait.SignedOut) => (
                Say("CareLink signed Sukrara out", "CareLink cerró la sesión de Sukrara"),
                Say("Open Sukrara to sign in again", "Abre Sukrara para volver a entrar")),
            CareLink => NoReading("CareLink"),
            _ => throw new ArgumentOutOfRangeException(nameof(reason), reason, "a reason without words"),
        };
    }

    /// <summary>Which side is quiet while following (#265, contracts/sources/status.json): the wearer's phone, its source (the
    /// panel's title and why), or readings that haven't arrived from a working source.</summary>
    (string Title, string Next) Wearer(WearerQuiet quiet)
    {
        var words = new StatusWords(language);
        var connected = Say("Their phone is connected", "Su móvil está conectado");
        return quiet switch
        {
            WearerQuiet.Source { Status: { Problem: true } s } => (
                words.TitleSource(s.Src),
                s is { St: "maintenance", Until: { } until } ? words.MaintenanceUntil(ClockText(until))
                    : words.Why(s.St) ?? connected),
            WearerQuiet.Source => (words.TitleNotArriving, connected),
            _ => (words.TitleSilent, Say("Their phone may be off or offline", "Su móvil puede estar apagado o sin conexión")),
        };
    }

    /// <summary>A clock time (epoch s) as THE clock writes it.</summary>
    static string ClockText(double t) => Core.Clock.Time(DateTimeOffset.FromTimeIntervalSince1970(t));
}
