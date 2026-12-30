// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The words of an alert notification in the person's language (English, Spanish): every case of
/// <c>contracts/alerts/copy.json</c> a computer shows, the words Android and the Mac write too (<c>AlertCopyTests</c>;
/// the state lines are <see cref="MuteCopy"/>'s). Self-contained: the value, the direction and what it means, readable on
/// the lock screen without opening the app. Buttons are in sentence case with the glossary's words, as the rest of
/// Windows.</summary>
/// <param name="Language">The language it speaks.</param>
sealed record AlertText(AppLanguage Language)
{
    /// <summary>The unit every number is written in (<c>general.unit</c>; contracts/settings/units.json).</summary>
    public GlucoseUnit Unit { get; init; } = GlucoseUnit.Mgdl;
    /// <summary>The age the newest reading turns old at (<c>GraphReading.Stale</c>, null = 5 min): the value's look is
    /// the card's.</summary>
    public double? Stale { get; init; }
    /// <summary>The locale the numbers are written in (<see cref="Preferred"/>: this PC's, as everywhere else), null =
    /// the language's.</summary>
    public CultureInfo? Numbers { get; init; }

    /// <summary>The language Windows is displayed in when Sukrara speaks it, else English.</summary>
    public static AlertText Preferred() =>
        new(AppLanguage.Current) { Numbers = AppLanguage.Current.Locale };

    /// <summary>Why no data comes, when the source knows it and it isn't an error (contracts/alerts/copy.json
    /// <c>why</c>). The alert still rings on time.</summary>
    public abstract record Why
    {
        Why() { }

        /// <summary>LibreView's maintenance; <c>Ends</c> = its end as the clock writes it (null = none known).</summary>
        public sealed record Maintenance(string? Ends) : Why;
        /// <summary>A follower reading another version than the wearer's (docs/48); <c>ThisApp</c> = this PC updates
        /// (<i>Update</i>), else the wearer's.</summary>
        public sealed record Update(bool ThisApp) : Why;
        /// <summary>A follower's no data (#265): which side is quiet, the wearer's phone (<c>phone</c>) or its source
        /// (<c>sensor</c>, <c>phoneApp</c>, <c>nightscout</c>, <c>libreLinkUp</c>, <c>miniMed</c>:
        /// contracts/sources/status.json).</summary>
        public sealed record Wearer(string From) : Why;
    }

    bool En => Language == AppLanguage.En;

    string Say(string en, string es) => En ? en : es;

    /// <summary>The notification title: the headline only (the same words on every platform, contracts/alerts/SPEC.md
    /// §1).</summary>
    public string Title(AlertFiring f) => Headline(f);

    /// <summary>The title with why no data comes: "No data · LibreView maintenance", "No data · update
    /// Sukrara".</summary>
    public string Title(AlertFiring f, bool escalated, Why? why)
    {
        if (f.Kind != AlertKind.NoData || why is null) return Title(f, escalated);
        var context = why switch
        {
            Why.Maintenance => Say("LibreView maintenance", "mantenimiento de LibreView"),
            Why.Update { ThisApp: true } => Say("update Sukrara", "actualiza Sukrara"),
            Why.Update => Say("their Sukrara needs an update", "su Sukrara necesita actualizarse"),
            Why.Wearer { From: var from } => new StatusWords(Language).AlertFrom(from == "phone" ? null : from),
            _ => throw new ArgumentOutOfRangeException(nameof(why), why, null),
        };
        return $"{Headline(f)} · {context}";
    }

    /// <summary>The body with why no data comes: the maintenance's end first when known ("Until 23:00 · last reading
    /// 22:04 · 72 mg/dL"), else the usual body.</summary>
    public string Body(AlertFiring f, DateTimeOffset now, Why? why)
    {
        if (f.Kind != AlertKind.NoData || why is not Why.Maintenance { Ends: { } ends } || f.Reading is not { } r)
            return Body(f, now);
        var at = TimeText(r, now);
        return Say(
            $"Until {ends} · last reading {at} · {Value(r)}", $"Hasta las {ends} · última lectura {at} · {Value(r)}");
    }

    /// <summary>A follower's title for the wearer's very low nobody answered on the wearer's phone (#39).</summary>
    public string Title(AlertFiring f, bool escalated) =>
        Headline(f) + (escalated ? Say(" · no response", " · sin respuesta") : "");

    /// <summary>The body (registered glyph surface <c>alert-notification</c>, contracts/graph/surfaces): the value and
    /// arrow (<c>69 mg/dL ↘</c>), with the rate for falling / rising fast (<c>· falling 2.4 mg/dL/min</c>, <c>· falling
    /// 0.13 mmol/L/min</c>), and for no data when the last reading came and its value. The reading's look at
    /// <paramref name="now"/> is the card's (<c>GlucoseCard.Face</c>): once late its time follows (<c>69 mg/dL ↘ ·
    /// 14:05</c>); once old the ring replaces the arrow and the rate goes (a notification can't strike text through;
    /// Android does, and the picture beside this does). Never the alert level, never a made-up number: the sensor's LO /
    /// HI as such (not its stored 39 / 401), and without a reading it says so.</summary>
    public string Body(AlertFiring f, DateTimeOffset now)
    {
        if (f.Kind == AlertKind.NoData)
        {
            // a source that never delivered a reading: nothing to count from but its start, nothing to show
            if (f.Reading is not { } last) return Say("No reading yet", "Aún no hay lecturas");
            // when it came, not "for 20 min": a time never goes out of date on a notification left up
            return Say("Last reading ", "Última lectura ") + $"{TimeText(last, now)} · {Value(last)}";
        }
        if (f.Reading is not { } r) return Say("No recent reading", "Sin lectura reciente");
        var look = Look(r, now, Stale);
        var text = $"{Value(r)} {look.ArrowText}";
        if (!look.Strike && r.Rate is { } rate && f.Kind.Group == AlertGroup.Rate)
        {
            var way = f.Kind == AlertKind.FallingFast ? Say("falling", "baja") : Say("rising", "sube");
            text += $" · {way} {Unit.RateText(Math.Abs(rate), Locale)} {Unit.RateSymbol}";
        }
        return look.Fresh == Freshness.Fresh ? text : $"{text} · {TimeText(r, now)}";
    }

    static string TimeText(GlucoseSample r, DateTimeOffset now) =>
        Freshness.TimeText(r.At.TimeIntervalSince1970, now: now.TimeIntervalSince1970);

    /// <summary><paramref name="r"/>'s look at <paramref name="now"/>, old from <paramref name="stale"/> (the newest
    /// reading's, null = 5 min), the card's: the alert notification's surface asks <c>GlucoseCard.Face</c> as itself.
    /// <paramref name="unit"/> only matters to the picture, which writes the look's own text.</summary>
    public static GlucoseLook Look(
        GlucoseSample r, DateTimeOffset now, double? stale = null, GlucoseUnit unit = GlucoseUnit.Mgdl) =>
        GlucoseCard.Face(
            new CardData
            {
                Readings = [new GraphReading(r.At.TimeIntervalSince1970, r.Mgdl, r.Rate, r.Band, stale)],
                Now = now.TimeIntervalSince1970,
            },
            unit, CardSurface.AlertNotification);

    CultureInfo Locale => Numbers ?? CultureInfo.GetCultureInfo(Language.RawValue);

    /// <summary><c>69 mg/dL</c> / <c>3,8 mmol/L</c> (the person's unit, the language's decimal separator), or the
    /// sensor's LO / HI with what it means, the bound in the unit.</summary>
    string Value(GlucoseSample r)
    {
        string Shown(int mgdl) => $"{Unit.Format(mgdl, Locale)} {Unit.Symbol}";
        if (r.IsLo) return Say("LO · below ", "LO · por debajo de ") + Shown(GlucoseRange.Floor);
        if (r.IsHi) return Say("HI · above ", "HI · por encima de ") + Shown(GlucoseRange.Ceiling);
        return Shown(Num.Int(r.Mgdl));
    }

    /// <summary>The headline in the language (English: the engine's SPEC copy; highs never suggest more
    /// insulin).</summary>
    public string Headline(AlertFiring f)
    {
        if (En) return f.Headline;
        var title = f.Kind switch
        {
            AlertKind.VeryLow => "Muy baja",
            AlertKind.Low => "Baja",
            AlertKind.High => "Alta",
            AlertKind.VeryHigh => "Muy alta",
            AlertKind.ExtremelyHigh => "Extremadamente alta",
            AlertKind.FallingFast => "Bajada rápida",
            AlertKind.RisingFast => "Subida rápida",
            _ => "Sin datos",
        };
        if (f.Treated <= 0 || f.Kind.Group != AlertGroup.Level) return title;
        if (f.Kind.IsLowSide) return title + (f.Treated == 1 ? " · come más" : " · vuelve a comer");
        return title + (f.Treated == 1 ? " · sigue tras la insulina" : " · sigue tras más insulina");
    }

    /// <summary><i>Sensor ended</i> (SPEC §10, copy.json <c>sensor_ended</c>; not <paramref name="sure"/>:
    /// <c>sensor_ended_unsure</c>).</summary>
    public string SensorEnded(bool sure) =>
        sure ? Say("Sensor ended", "Sensor finalizado") : Say("No readings", "Sin lecturas");

    public string SensorEndedBody(bool sure) => sure
        ? Say("No readings until a new sensor starts.", "No hay lecturas hasta que empiece un sensor nuevo.")
        : Say(
            "The last sensor known reached its end. A new one may have started.",
            "El último sensor conocido llegó a su fin. Puede que ya haya empezado otro.");

    /// <summary>A follower's notification title for the wearer's pump alarm (SPEC §8, copy.json
    /// <c>pump_headline</c>).</summary>
    public string PumpHeadline(PumpAlertKind k) => k switch
    {
        PumpAlertKind.Stopped => Say("Insulin stopped", "Insulina detenida"),
        PumpAlertKind.Blocked => Say("Insulin flow blocked", "Flujo de insulina bloqueado"),
        PumpAlertKind.Empty => Say("No insulin left", "Sin insulina"),
        PumpAlertKind.InsulinLow => Say("Insulin low", "Queda poca insulina"),
        PumpAlertKind.BatteryLow => Say("Pump battery low", "Batería de la bomba baja"),
        PumpAlertKind.Automation => Say("Automation off", "Modo automático desactivado"),
        _ => Say("Fingerstick needed", "Hace falta una glucemia capilar"),
    };

    /// <summary>Its body: what the wearer does on the pump, per pump alarm (copy.json <c>pump_body</c>; null = not one a
    /// follower hears).</summary>
    public string? PumpBody(AlarmKind alarm) => alarm switch
    {
        AlarmKind.DeliveryStopped => Say("Restart it on the pump", "Hay que reanudarla en la bomba"),
        AlarmKind.BatteryEmpty =>
            Say("Battery empty · change or charge it", "Batería agotada · hay que cambiarla o cargarla"),
        AlarmKind.PodExpired => Say("Pod expired · change the pod", "Pod caducado · hay que cambiar el pod"),
        AlarmKind.SiteDetached =>
            Say("The set came off · change the set", "El set se ha soltado · hay que cambiar el set"),
        AlarmKind.Occlusion => Say(
            "Check glucose and change the set or pod", "Hay que revisar la glucosa y cambiar el set o el pod"),
        AlarmKind.InsulinEmpty => Say(
            "Refill the reservoir or change the pod", "Hay que rellenar el reservorio o cambiar el pod"),
        AlarmKind.InsulinLow => Say(
            "Refill the reservoir or change the pod soon",
            "Pronto habrá que rellenar el reservorio o cambiar el pod"),
        AlarmKind.BatteryLow => Say("Change or charge it soon", "Pronto habrá que cambiarla o cargarla"),
        AlarmKind.AutomationExit => Say("Turn it back on at the pump", "Hay que reactivarlo en la bomba"),
        AlarmKind.BgRequired => Say(
            "Enter it on the pump to stay automatic",
            "Hay que introducirla en la bomba para seguir en automático"),
        _ => null,
    };

    /// <summary>The muted note: "Lows muted" / "Until 10:42" (<see cref="MuteCopy"/>,
    /// contracts/alerts/copy.json).</summary>
    public string MutedTitle(AlertSide side) => MuteCopy.NotificationTitle(side, Language);

    public string MutedBody(string until) => MuteCopy.NotificationText(until, Language);

    /// <summary>Settings › Alerts › Send test alert: "Test · Low".</summary>
    public string TestTitle(AlertFiring f) => $"{Say("Test", "Prueba")} · {Title(f)}";

    // The buttons: a short name for the result, never an ellipsis (the owner's review, 2026-11-14)
    public string Mute => Say("Mute", "Silenciar");
    /// <summary>Above the list of lengths <i>Mute</i> uses (the Mac has a text field with a placeholder).</summary>
    public string MuteFor => Say("Mute for", "Silenciar durante");
    /// <summary>The glossary's words (<i>Repeat less</i>); copy.json's <i>Remind less</i> is what the other apps still
    /// say.</summary>
    public string RemindLess => Say("Repeat less", "Repetir menos");
    public string RemindAsUsual => Say("Repeat as usual", "Repetir como siempre");
    public string Unmute => Say("Unmute", "Reactivar");
    public string Treatment => Say("Treatment", "Tratamiento");
    public string Update => Say("Update", "Actualizar");

    /// <summary>On a test alert like an alarm, which would else go on.</summary>
    public string Stop => Say("Stop", "Parar");

    // the unexplained-high checklist (contracts/alerts/SPEC.md §9): never a dose
    public string HighCheckTitle => Say("Still high after your bolus", "Sigue alta tras tu bolo");
    public string HighCheckBody => Say(
        "Site: wet, sore, red, or the cannula out?\nTubing or pod: air, a kink, a leak?\n"
            + "Ketones: test them, and follow your care team’s plan.",
        "Zona: ¿mojada, dolorida, roja o la cánula fuera?\nTubo o pod: ¿aire, un pliegue, una fuga?\n"
            + "Cetonas: mídelas y sigue el plan de tu equipo médico.");
    public string HighCheckChanged => Say("Set changed", "Equipo cambiado");
    public string HighCheckOff => Say("Turn off", "Desactivar");

    // Sukrara itself stopped (`LastWord`, Windows only); the first is there for 2 s, in the list alone
    public string FirstTitle => Say("Sukrara is open", "Sukrara está abierto");
    public string LastWordTitle => Say("Sukrara may have stopped", "Puede que Sukrara se haya detenido");
    public string LastWordBody => Say(
        "No glucose readings or alerts until you open it.", "Sin lecturas de glucosa ni alertas hasta que lo abras.");
    public string OpenSukrara => Say("Open Sukrara", "Abrir Sukrara");

    // an update that matters (`UpdateNotice.Matters`, Windows only)
    public string UpdateMattersTitle => Say("This version of Sukrara may not alert you", "Puede que esta versión de Sukrara no te avise");
    public string UpdateMattersBody(string? version) => version is null
        ? Say("A new version cures it. Update it now.", "Una nueva versión lo corrige. Actualízala ahora.")
        : Say($"Sukrara {version} cures it. Update it now.", $"Sukrara {version} lo corrige. Actualízala ahora.");
    public string UpdateMattersLaterBody => Say(
        "Keep your phone's alerts on until the Microsoft Store has the version that cures it. Sukrara will tell you.",
        "Deja activadas las alertas de tu móvil hasta que Microsoft Store tenga la versión que lo corrige. Sukrara te avisará.");

    // an update that doesn't watch (`UpdateNotice`, Windows only)
    public string UpdateNoticeTitle =>
        Say("Sukrara isn't monitoring your glucose", "Sukrara no está monitorizando tu glucosa");
    public string UpdateNoticeBody => Say(
        "It was updated and gives no alerts on this PC yet. Open it. If it doesn't open, go back to the version before.",
        "Se ha actualizado y aún no da alertas en este PC. Ábrela. Si no se abre, vuelve a la versión anterior.");
    public string UpdateNoticeStoreBody => Say(
        "It was closed to be updated and gives no alerts on this PC. Open it.",
        "Se ha cerrado para actualizarse y no da alertas en este PC. Ábrela.");
    public string UpdateNoticeStore => Say("Open the Store", "Abrir la Store");
    public string UpdateNoticeBack => Say("Go back", "Volver a la anterior");
    public string UpdateNoticeHelp => Say("What to do", "Qué hacer");
}
