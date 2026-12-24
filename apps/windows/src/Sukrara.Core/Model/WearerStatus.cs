// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The wearer's source status as a follower keeps it (#265, PROTOCOL-v2 "Source status",
/// contracts/sources/status.json). Unknown values are kept as sent and shown as unknown.</summary>
/// <param name="Src">Where the wearer's phone gets the glucose, a sources.json id.</param>
/// <param name="St">How that is going.</param>
/// <param name="At">When the phone said it, the event's <c>created_at</c>.</param>
/// <param name="Sensor">The sensor family when the phone reads it itself.</param>
/// <param name="Until">LibreView's maintenance end, epoch s.</param>
/// <param name="Every">The most seconds to the phone's next sign of life.</param>
public sealed record WearerStatus(
    string Src, string St, int At, string? Sensor = null, int? Until = null, int Every = WearerStatus.EveryDefault)
{
    public const int EveryDefault = 300;
    public const int EveryMin = 60;
    public const int EveryMax = 3600;
    /// <summary>How late past <c>2 × every</c> a phone still counts as heard (status.json <c>grace_s</c>).</summary>
    public const int Grace = 120;

    /// <summary>The states that bring readings (status.json <c>fine</c>).</summary>
    public static readonly ValueSet<string> Fine = ["live", "late", "connecting", "warmingUp"];

    /// <summary>Every <c>st</c> of status.json <c>states</c>.</summary>
    public static readonly ValueSet<string> States =
    [
        .. Fine, "noReadings", "bluetoothOff", "twoApps", "scanNeeded", "pairAgain", "needsThem", "ended", "noSensor",
        "monitoringStopped", "clockBehind", "appMissing", "appUnreachable", "appRefused", "noNewReadings", "offline",
        "unreachable", "signedOut", "rateLimited", "actionNeeded", "notShared", "stopped", "maintenance",
        "notificationAccess", "pumpOutOfRange", "pumpAppQuiet", "pumpAppChanged", "dexcomAccess", "dexcomMissing",
        "dexcomQuiet", "dexcomChanged",
    ];

    /// <summary>The sources a wearer shares from (status.json <c>sources</c>).</summary>
    public static readonly ValueList<string> Sources =
        ["sensor", "phoneApp", "nightscout", "libreLinkUp", "miniMed", "dexcomApp", "dexcomShare"];

    /// <summary>A known state that says why nothing comes.</summary>
    public bool Problem => States.Contains(St) && !Fine.Contains(St);

    /// <summary><paramref name="every"/> as a follower uses it: missing = 300, clamped to 60…3600.</summary>
    public static int EveryOf(int? every) => Math.Clamp(every ?? EveryDefault, EveryMin, EveryMax);

    /// <summary>The wearer's phone is connected (status.json <c>connected</c>): heard (<paramref name="heardAt"/>,
    /// epoch s; null = never) within <c>2 × every + 120</c> s of <paramref name="now"/>.</summary>
    public static bool Connected(int? heardAt, int? every, int now) => now - heardAt <= 2 * EveryOf(every) + Grace;

    /// <summary>When the wearer's phone was last heard: the newest of the newest reading's time and the status's, never
    /// later than now. null = never.</summary>
    public static int? Heard(int? reading, WearerStatus? status, int now) =>
        (reading, status?.At) switch
        {
            ({ } a, { } b) => Math.Min(Math.Max(a, b), now),
            var (a, b) => (a ?? b) is { } one ? Math.Min(one, now) : null,
        };
}

/// <summary>What a follower says when the wearer's readings don't come (status.json <c>reasons</c>).</summary>
public abstract record WearerQuiet
{
    WearerQuiet() { }

    /// <summary>The wearer's phone isn't heard: <paramref name="Since"/> = when it last was (epoch s), null = never.
    /// </summary>
    public sealed record Silent(double? Since) : WearerQuiet;

    /// <summary>The phone is connected (heard at <paramref name="HeardAt"/>) and its source says why nothing comes, or
    /// (a fine or unknown state) its readings simply haven't arrived here.</summary>
    public sealed record Source(WearerStatus Status, double HeardAt) : WearerQuiet;

    /// <summary>The reason for <paramref name="status"/> at <paramref name="now"/> with the phone last heard at
    /// <paramref name="heardAt"/> (epoch s).</summary>
    public static WearerQuiet Of(WearerStatus? status, int? heardAt, int now) =>
        status != null && heardAt is { } heard && WearerStatus.Connected(heard, status.Every, now)
            ? new Source(status, heard) : new Silent(heardAt);

    /// <summary>The no-data alert's headline context (status.json <c>alert</c>, copy.json <c>why</c>): <c>phone</c>
    /// when not heard, <c>maintenance</c> for LibreView's, the source's id for another problem, null for a fine or
    /// unknown state. </summary>
    public string? Alert => this switch
    {
        Source { Status.Problem: false } => null,
        Source { Status.St: "maintenance" } => "maintenance",
        Source { Status.Src: var src } when WearerStatus.Sources.Contains(src) => src,
        _ => "phone",
    };
}

/// <summary>The follower's words for the wearer's source (contracts/sources/status.json <c>sources</c>, <c>phone</c>,
/// <c>sensors</c>, <c>states</c>, <c>words</c>), in the two languages Sukrara speaks: the panel, the widget, the alert
/// and Settings use these (<c>StatusFixtureTests</c> checks them against the contract).</summary>
public sealed class StatusWords(AppLanguage? language = null)
{
    public AppLanguage Language { get; } = language ?? AppLanguage.Current;

    string Say(string en, string es) => Language == AppLanguage.En ? en : es;

    /// <summary>The source's name (Settings' row), null for an unknown one.</summary>
    public string? Name(string src) => src switch
    {
        "sensor" => Say("Sensor, read by Sukrara", "Sensor, leído por Sukrara"),
        "phoneApp" => "Juggluco",
        "nightscout" => "Nightscout",
        "libreLinkUp" => "LibreLinkUp",
        "miniMed" => "MiniMed",
        "dexcomApp" => Say("Dexcom app", "App Dexcom"),
        "dexcomShare" => "Dexcom Share",
        _ => null,
    };

    /// <summary>The source after "No readings from" and "nothing from"; an unknown one, and the phone, is "their
    /// phone". </summary>
    public string From(string? src) => src switch
    {
        "sensor" => Say("their sensor", "su sensor"),
        "phoneApp" => "Juggluco",
        "nightscout" => Say("their Nightscout site", "su sitio de Nightscout"),
        "libreLinkUp" => "LibreLinkUp",
        "miniMed" => "MiniMed",
        "dexcomApp" => Say("their Dexcom app", "su app Dexcom"),
        "dexcomShare" => "Dexcom Share",
        _ => Say("their phone", "su móvil"),
    };

    /// <summary>The sensor family's name (brand names: the same in both languages), null for an unknown one.</summary>
    public static string? Sensor(string? family) => family switch
    {
        "libre3" => "FreeStyle Libre 3",
        "dexcom-g7" => "Dexcom G7",
        "dexcom-g6" => "Dexcom G6",
        "accu-chek-smartguide" => "Accu-Chek SmartGuide",
        "aidex-x" => "AiDEX X",
        _ => null,
    };

    /// <summary>Why nothing comes, by problem state.</summary>
    static readonly Dictionary<string, (string En, string Es)> whys = new(StringComparer.Ordinal)
    {
        ["noReadings"] = (
            "The sensor may be out of range of their phone.",
            "Puede que el sensor esté fuera del alcance de su móvil."),
        ["bluetoothOff"] = ("Bluetooth is off on their phone.", "El Bluetooth de su móvil está apagado."),
        ["twoApps"] = (
            "Another app on their phone has the sensor too.",
            "Otra app de su móvil también tiene el sensor."),
        ["scanNeeded"] = (
            "They need to scan the sensor with their phone.",
            "Tienen que escanear el sensor con su móvil."),
        ["pairAgain"] = ("They need to pair the sensor again.", "Tienen que volver a emparejar el sensor."),
        ["needsThem"] = (
            "Sukrara on their phone needs them to do something.",
            "Sukrara en su móvil necesita que hagan algo."),
        ["ended"] = ("The sensor has ended.", "El sensor ha terminado."),
        ["noSensor"] = ("Their phone has no sensor set up.", "Su móvil no tiene ningún sensor configurado."),
        ["monitoringStopped"] = (
            "Android stopped Sukrara on their phone; opening Sukrara resumes it.",
            "Android detuvo Sukrara en su móvil; al abrir Sukrara se reanuda."),
        ["clockBehind"] = (
            "Their phone's clock is behind, so it drops the new readings.",
            "El reloj de su móvil va atrasado, así que descarta las lecturas nuevas."),
        ["appMissing"] = ("Juggluco isn't installed on their phone.", "Juggluco no está instalado en su móvil."),
        ["appUnreachable"] = (
            "Juggluco doesn't answer: its web server may be off.",
            "Juggluco no responde: puede que su servidor web esté apagado."),
        ["appRefused"] = (
            "Juggluco refuses Sukrara: the API secrets differ.",
            "Juggluco rechaza Sukrara: los secretos de la API no coinciden."),
        ["noNewReadings"] = ("It answers, but has nothing new.", "Responde, pero no tiene nada nuevo."),
        ["offline"] = ("Their phone has no internet.", "Su móvil no tiene internet."),
        ["unreachable"] = ("It doesn't answer their phone.", "No responde a su móvil."),
        ["signedOut"] = (
            "It signed their phone out: they sign in again in Sukrara.",
            "Cerró la sesión de su móvil: tienen que volver a iniciarla en Sukrara."),
        ["rateLimited"] = (
            "It asked their phone to wait; it tries again by itself.",
            "Pidió a su móvil que espere; lo vuelve a intentar solo."),
        ["actionNeeded"] = (
            "It asks them to accept new terms in its app.",
            "Les pide aceptar condiciones nuevas en su app."),
        ["notShared"] = ("No one shares with their account any more.", "Ya nadie comparte con su cuenta."),
        ["stopped"] = (
            "It stopped answering Sukrara; an update of Sukrara may fix it.",
            "Dejó de responder a Sukrara; una actualización de Sukrara puede arreglarlo."),
        ["maintenance"] = (
            "LibreView is down for maintenance; it comes back by itself.",
            "LibreView está en mantenimiento; vuelve solo."),
        ["notificationAccess"] = (
            "Sukrara on their phone can't read MiniMed Mobile's notification.",
            "Sukrara en su móvil no puede leer la notificación de MiniMed Mobile."),
        ["pumpOutOfRange"] = (
            "Their pump is out of range of their phone.",
            "Su bomba está fuera del alcance de su móvil."),
        ["pumpAppQuiet"] = (
            "MiniMed Mobile on their phone isn't posting.",
            "MiniMed Mobile no publica nada en su móvil."),
        ["pumpAppChanged"] = (
            "Sukrara can't read MiniMed Mobile since its update.",
            "Sukrara no puede leer MiniMed Mobile desde su actualización."),
        ["dexcomAccess"] = (
            "Sukrara on their phone can't read the Dexcom app's notification.",
            "Sukrara en su móvil no puede leer la notificación de la app Dexcom."),
        ["dexcomMissing"] = (
            "The Dexcom app isn't installed on their phone.",
            "La app Dexcom no está instalada en su móvil."),
        ["dexcomQuiet"] = (
            "The Dexcom app on their phone shows no notification with the glucose.",
            "La app Dexcom no muestra ninguna notificación con la glucosa en su móvil."),
        ["dexcomChanged"] = (
            "Sukrara can't read the Dexcom app since its update.",
            "Sukrara no puede leer la app Dexcom desde su actualización."),
    };

    /// <summary>Why nothing comes, for a problem state; null for a fine or unknown one.</summary>
    public string? Why(string st) => whys.TryGetValue(st, out var why) ? Say(why.En, why.Es) : null;

    /// <summary>"LibreView is down for maintenance until 23:00." (<paramref name="until"/> as the clock writes it).
    /// </summary>
    public string MaintenanceUntil(string until) =>
        Say($"LibreView is down for maintenance until {until}.", $"LibreView está en mantenimiento hasta las {until}.");

    /// <summary>"Their phone is connected: last heard 10:12."</summary>
    public string Connected(string time) =>
        Say($"Their phone is connected: last heard {time}.", $"Su móvil está conectado: última señal {time}.");

    public string TitleSilent => Say("No readings from their phone", "No llegan lecturas de su móvil");
    public string TitleNotArriving => Say("Readings aren't arriving", "Las lecturas no llegan");

    /// <summary>"No readings from LibreLinkUp" (an unknown source: "from their phone").</summary>
    public string TitleSource(string? src) => Say($"No readings from {From(src)}", $"Sin lecturas de {From(src)}");

    public string Silent(string time) => Say(
        $"Last heard {time}. Their phone may be off, offline or out of battery.",
        $"Última señal {time}. Puede que su móvil esté apagado, sin conexión o sin batería.");

    public string SilentNever => Say(
        "Nothing heard yet. Their phone may be off, offline or out of battery.",
        "Aún no ha llegado nada. Puede que su móvil esté apagado, sin conexión o sin batería.");

    public string NotArriving(string? src) => Say(
        $"Their phone gets readings from {From(src)}, but they haven't arrived here.",
        $"Su móvil recibe lecturas de {From(src)}, pero no han llegado aquí.");

    public string RowSource => Say("Their source", "Su fuente");
    public string RowSensor => "Sensor";
    public string RowFine => Say("Working", "Funciona");

    /// <summary>The no-data alert's context for a source: "nothing from LibreLinkUp".</summary>
    public string AlertFrom(string? src) => Say($"nothing from {From(src)}", $"nada de {From(src)}");

    /// <summary>The reason's title and body (status.json <c>reasons</c>): <paramref name="time"/> = when the phone was
    /// last heard as the card writes a time, <paramref name="until"/> = LibreView maintenance's end as the clock writes
    /// it.</summary>
    public (string Title, string Body) Reason(WearerQuiet quiet, Func<double, string> time, Func<int, string> until)
    {
        if (quiet is not WearerQuiet.Source(var s, var heardAt))
            return (TitleSilent, quiet is WearerQuiet.Silent { Since: { } since } ? Silent(time(since)) : SilentNever);
        var line = Connected(time(heardAt));
        if (!s.Problem) return (TitleNotArriving, NotArriving(s.Src) + " " + line);
        var reason = s is { St: "maintenance", Until: { } end } ? MaintenanceUntil(until(end)) : Why(s.St) ?? "";
        return (TitleSource(s.Src), reason + " " + line);
    }

    /// <summary>How the source is doing in Settings' row: <i>Working</i> for a fine state, else why (an unknown state:
    /// nothing).</summary>
    public string? State(WearerStatus s, Func<int, string> until)
    {
        if (WearerStatus.Fine.Contains(s.St)) return RowFine;
        return s is { St: "maintenance", Until: { } end } ? MaintenanceUntil(until(end)) : Why(s.St);
    }
}
