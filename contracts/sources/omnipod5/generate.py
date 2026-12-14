# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes reader.json (python3 -I generate.py): THE Omnipod 5 notification reader (#292; docs/53 §3.4.1, docs/50
# "In Sukrara" I4). The rule below is THE reference Android implements (:core:model omnipod/Omnipod5Read, run by
# Omnipod5ReadTest); change a rule or a case here, run it, review the diff.
# The words are Omnipod 5 4.1.0's own (com.insulet.myblue.pdm), read with `aapt2 dump resources` from the string table
# of a bundle the owner downloaded (nothing installed, run or decompiled): only the short texts the reader needs, in
# English, Spanish (the US Spanish the phone app speaks), German and French. Not yet seen live in a notification: the
# first real post's diagnostic line confirms or corrects them. At run time the reader loads these names' texts from the
# installed app in every language it carries; none of these words are in the app's code.
import json
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))

STATUS = "status_bar_notification"
MODES = {
    "status_bar_automated_mode": "automated",
    "status_bar_limited_mode": "limited",
    "status_bar_manual_mode": "manual",
    "status_bar_no_active_pod": "no_pod",
}
ACTIVITY = "hypo_protect_is_active"
GLUCOSE = "glucose"
INFO = "info"
INFO_NAMES = [
    "app_use_blocked_title", "device_has_been_modified_title", "device_not_compatible_title",
    "do_not_disturb_needed_title", "exact_alarms_needed_title", "network_connection_required_title",
    "network_connection_required_for_app_updates_title", "new_update_available", "update_software_title",
    "not_enough_storage_title", "os_compatibility_not_tested_header", "timezone_change_attention",
    "os_update_available", "stop_battery_optimization_title", "turn_bluetooth_on_title", "turn_notifications_on_title",
    "update_time_zone_title", "no_pod_title", "pod_expiration_title", "pod_expiration_hrs_reminder_title",
    "missed_bolus_title", "bolus_bg_check_title", "custom_bg_check_title", "pod_bg_check_title", "sensor_ending_title",
    "cgm_communication_not_available_title", "notification_initialization_string", "notification_policy_access_string",
    "system_message_notification_restorer_string",
]
# The app's titles -> alarm kind (contracts/pump/model.json), 'other' where the title doesn't say what stops, GLUCOSE or
# INFO. Meanings from the Omnipod 5 user guides' alarm pages: EN-US pp. 185-197 and 390-394
# (https://www.omnipod.com/sites/default/files/Omnipod-5_User-guide.pdf), ES-US pp. 189-201.
NAMES = {
    "occlusion_alarm": "occlusion",  # Blockage Detected: insulin delivery stopped
    "pod_alarm": "delivery_stopped",  # Pod Error: insulin delivery stopped
    "pod_expired": "pod_expired",  # hazard: delivery stopped at the pod's end; the advisory below
    "pod_shut_off": "delivery_stopped",  # hazard: the pod shut itself off; the advisory below
    "nav_menu_resume_insulin": "delivery_stopped",  # Start Insulin: the pause is over, insulin still paused
    "low_reservoir": "insulin_low",
    "low_pod_insulin_reminder_title": "insulin_low",
    "exit_cl_title_1": "automation_exit",  # Automated Delivery Restriction: switched to Limited
    "missed_egvs_title": "sensor_signal",  # Missing Sensor Values
    "cgm_missing_values": "sensor_signal",
    "pdm_alarm": "other",  # Omnipod 5 App error: the guide doesn't say insulin stops
    "data_corruption_alarm": "other",  # remove the Pod now
    "system_alarm": "other",  # remove the Pod now
    "below_threshold_title": GLUCOSE,  # Urgent Low Glucose
    "check_bg_header": GLUCOSE,  # the automated mode's low / high glucose advisories
    "high_glucose": GLUCOSE,
    "low_glucose": GLUCOSE,
}
NAMES.update({n: INFO for n in INFO_NAMES})
# Hazard and advisory alarms under one title (guide pp. 189 / 194, 191 / 195): the advisory's body -> 'other' (insulin
# still goes in), another body -> the title's kind, no body -> 'other'.
ADVISORIES = {"pod_expired": ["pod_expired_text"], "pod_shut_off": ["auto_off_text_lockscreen"]}

WORDS = {
    "en": {
        "status_bar_automated_mode": "Automated Mode",
        "status_bar_limited_mode": "Limited",
        "status_bar_manual_mode": "Manual Mode",
        "status_bar_no_active_pod": "No active Pod",
        "occlusion_alarm": "Blockage Detected",
        "pod_alarm": "Pod Error",
        "pod_expired": "Pod Expired",
        "pod_shut_off": "Pod Shut-Off",
        "nav_menu_resume_insulin": "Start Insulin",
        "low_reservoir": "Low Pod Insulin",
        "low_pod_insulin_reminder_title": "Low Pod Insulin",
        "exit_cl_title_1": "Automated Delivery Restriction",
        "missed_egvs_title": "Missing Sensor Values",
        "cgm_missing_values": "Missing Sensor Values",
        "pdm_alarm": "Omnipod\u00a05 App error",
        "data_corruption_alarm": "Omnipod\u00a05 App memory corruption",
        "system_alarm": "System Error",
        "below_threshold_title": "Urgent Low Glucose",
        "check_bg_header": "Check blood glucose",
        "high_glucose": "High Glucose",
        "low_glucose": "Low Glucose",
        "app_use_blocked_title": "App use blocked",
        "device_has_been_modified_title": "Device has been modified",
        "device_not_compatible_title": "Device not compatible",
        "do_not_disturb_needed_title": "Turn Do Not Disturb access ON",
        "exact_alarms_needed_title": "Turn Alarms & Reminders ON",
        "network_connection_required_title": "Connect to a wireless network",
        "network_connection_required_for_app_updates_title": "Connect to a wireless network",
        "new_update_available": "Update Omnipod\u00a05",
        "update_software_title": "Update Omnipod\u00a05",
        "not_enough_storage_title": "Not enough storage",
        "os_compatibility_not_tested_header": "Attention",
        "timezone_change_attention": "Attention",
        "os_update_available": "Update OS",
        "stop_battery_optimization_title": "Stop optimizing battery usage",
        "turn_bluetooth_on_title": "Turn Bluetooth ON",
        "turn_notifications_on_title": "Turn Notifications ON",
        "update_time_zone_title": "Update time zone",
        "no_pod_title": "No Active Pod",
        "pod_expiration_title": "Pod Expiration",
        "pod_expiration_hrs_reminder_title": "Pod Expiration",
        "missed_bolus_title": "Missed Bolus",
        "bolus_bg_check_title": "Check BG",
        "custom_bg_check_title": "Check BG",
        "pod_bg_check_title": "Check BG",
        "sensor_ending_title": "Sensor Ending",
        "cgm_communication_not_available_title": "Sensor communication not available",
        "notification_initialization_string": "Checking Notification",
        "notification_policy_access_string": "Establishing Notification Policy Access",
        "system_message_notification_restorer_string": "Checking for System Messages",
        "status_bar_notification": "%1$s (IOB: %2$s U)",
        "hypo_protect_is_active": "Activity is ON",
        "pod_expired_text": "Change Pod now.",
        "auto_off_text_lockscreen": "The Omnipod\u00a05 App has not communicated with your Pod in the last %1$s hours.",
    },
    "es": {
        "status_bar_automated_mode": "Modo Automatizado",
        "status_bar_limited_mode": "Limitado",
        "status_bar_manual_mode": "Modo Manual",
        "status_bar_no_active_pod": "No hay ningún Pod activo",
        "occlusion_alarm": "Bloqueo detectado",
        "pod_alarm": "Error del Pod",
        "pod_expired": "Pod caducado",
        "pod_shut_off": "Apagado del Pod",
        "nav_menu_resume_insulin": "Iniciar la Insulina",
        "low_reservoir": "Pod con insulina baja",
        "low_pod_insulin_reminder_title": "Pod con insulina baja",
        "exit_cl_title_1": "Restricción de entrega automatizada",
        "missed_egvs_title": "Faltan los valores del sensor",
        "cgm_missing_values": "Faltan los valores del sensor",
        "pdm_alarm": "Error de la aplicación Omnipod\u00a05",
        "data_corruption_alarm": "Corrupción de memoria de la aplicación Omnipod\u00a05",
        "system_alarm": "Error del sistema",
        "below_threshold_title": "Glucosa baja urgente",
        "check_bg_header": "Revise la glucosa en sangre",
        "high_glucose": "Glucosa alta",
        "low_glucose": "Glucosa baja",
        "app_use_blocked_title": "Se ha bloqueado el uso de la aplicación",
        "device_has_been_modified_title": "El dispositivo se ha modificado",
        "device_not_compatible_title": "Dispositivo no compatible",
        "do_not_disturb_needed_title": "PRENDER acceso a No molestar",
        "exact_alarms_needed_title": "PRENDER Alarmas & recordatorios",
        "network_connection_required_title": "Conectar a una red inalámbrica",
        "network_connection_required_for_app_updates_title": "Conectar a una red inalámbrica",
        "new_update_available": "Actualizar Omnipod\u00a05",
        "update_software_title": "Actualizar Omnipod\u00a05",
        "not_enough_storage_title": "Sin almacenamiento suficiente",
        "os_compatibility_not_tested_header": "Atención",
        "timezone_change_attention": "Atención",
        "os_update_available": "Actualizar OS",
        "stop_battery_optimization_title": "Detener optimización de uso de la batería",
        "turn_bluetooth_on_title": "PRENDER Bluetooth",
        "turn_notifications_on_title": "PRENDER notificaciones",
        "update_time_zone_title": "Actualizar zona horaria",
        "no_pod_title": "No hay ningún Pod activo",
        "pod_expiration_title": "Caducidad del Pod",
        "pod_expiration_hrs_reminder_title": "Caducidad del Pod",
        "missed_bolus_title": "Bolo omitido",
        "bolus_bg_check_title": "Revisar GS",
        "custom_bg_check_title": "Revisar GS",
        "pod_bg_check_title": "Revisar GS",
        "sensor_ending_title": "Finalización del sensor",
        "cgm_communication_not_available_title": "La comunicación con el sensor no está disponible",
        "notification_initialization_string": "Comprobando la notificación",
        "notification_policy_access_string": "Estableciendo el acceso a la política de notificaciones",
        "system_message_notification_restorer_string": "Checking for System Messages",
        "status_bar_notification": "%1$s (IOB: %2$s U)",
        "hypo_protect_is_active": "La Actividad está prendida",
        "pod_expired_text": "Cambiar el Pod ahora.",
        "auto_off_text_lockscreen": "La aplicación Omnipod\u00a05 no se ha comunicado con su Pod en las últimas %1$s horas.",
    },
    "de": {
        "status_bar_automated_mode": "Automatisierter Modus",
        "status_bar_limited_mode": "Eingeschränkt",
        "status_bar_manual_mode": "Manueller Modus",
        "status_bar_no_active_pod": "Kein aktiver Pod",
        "occlusion_alarm": "Verstopfung erkannt",
        "pod_alarm": "Pod-Fehler",
        "pod_expired": "Pod-Ende überschritten",
        "pod_shut_off": "Pod-Abschaltung",
        "nav_menu_resume_insulin": "Insulin starten",
        "low_reservoir": "Wenig Insulin im Pod",
        "low_pod_insulin_reminder_title": "Wenig Insulin im Pod",
        "exit_cl_title_1": "Automatisierte Abgabebeschränkung",
        "missed_egvs_title": "Fehlende Sensorwerte",
        "cgm_missing_values": "Fehlende Sensorwerte",
        "pdm_alarm": "Fehler in Omnipod\u00a05-App",
        "data_corruption_alarm": "Speicherfehler der Omnipod\u00a05-App",
        "system_alarm": "Systemfehler",
        "below_threshold_title": "Dringend niedriger Blutzucker",
        "check_bg_header": "Blutzucker prüfen",
        "high_glucose": "Hohe Glukose",
        "low_glucose": "Niedrige Glukose",
        "app_use_blocked_title": "App-Nutzung gesperrt",
        "device_has_been_modified_title": "Gerät wurde geändert",
        "device_not_compatible_title": "Gerät nicht kompatibel",
        "do_not_disturb_needed_title": "„Zugriff bitte nicht stören“ einschalten",
        "exact_alarms_needed_title": "Alarmerinnerungshinweise & EINSCHALTEN",
        "network_connection_required_title": "Mit einem WLAN verbinden",
        "network_connection_required_for_app_updates_title": "Mit einem WLAN verbinden",
        "new_update_available": "Aktualisierung Omnipod\u00a05",
        "update_software_title": "Omnipod\u00a05 aktualisieren",
        "not_enough_storage_title": "Kein ausreichender Speicherplatz",
        "os_compatibility_not_tested_header": "Achtung",
        "timezone_change_attention": "Achtung",
        "os_update_available": "Betriebssystem aktualisieren",
        "stop_battery_optimization_title": "Ende des optimierten Batterieverbrauchs",
        "turn_bluetooth_on_title": "Bluetooth EINSCHALTEN",
        "turn_notifications_on_title": "Benachrichtigungen einschalten",
        "update_time_zone_title": "Zeitzone aktualisieren",
        "no_pod_title": "Kein aktiver Pod",
        "pod_expiration_title": "Pod-Ende",
        "pod_expiration_hrs_reminder_title": "Pod-Ende",
        "missed_bolus_title": "Verpasster Bolus",
        "bolus_bg_check_title": "BZ prüfen",
        "custom_bg_check_title": "BZ prüfen",
        "pod_bg_check_title": "BZ prüfen",
        "sensor_ending_title": "Sensor-Ende",
        "cgm_communication_not_available_title": "Sensorkommunikation nicht verfügbar",
        "notification_initialization_string": "Meldung wird geprüft",
        "notification_policy_access_string": "Festlegen des Zugriffs auf die Meldungsrichtlinie",
        "system_message_notification_restorer_string": "Checking for System Messages",
        "status_bar_notification": "%1$s (AI: %2$s E)",
        "hypo_protect_is_active": "Aktivität ist AN",
        "pod_expired_text": "Pod jetzt auswechseln.",
        "auto_off_text_lockscreen": "Die Omnipod\u00a05-App hat in den letzten %1$s Stunden nicht mit Ihrem Pod kommuniziert.",
    },
    "fr": {
        "status_bar_automated_mode": "Mode Automatisé",
        "status_bar_limited_mode": "Limité",
        "status_bar_manual_mode": "Mode Manuel",
        "status_bar_no_active_pod": "Aucun Pod actif",
        "occlusion_alarm": "Blocage détecté",
        "pod_alarm": "Erreur du Pod",
        "pod_expired": "Pod Périmé",
        "pod_shut_off": "Arrêt du Pod",
        "nav_menu_resume_insulin": "Démarrer l'administration de l'insuline",
        "low_reservoir": "Insuline du Pod basse",
        "low_pod_insulin_reminder_title": "Insuline du Pod basse",
        "exit_cl_title_1": "Restriction de l'administration Automatisée",
        "missed_egvs_title": "Valeurs du capteur manquantes",
        "cgm_missing_values": "Valeurs du capteur manquantes",
        "pdm_alarm": "Erreur de l'Application Omnipod\u00a05",
        "data_corruption_alarm": "Mémoire de l'Application Omnipod\u00a05 endommagée",
        "system_alarm": "Erreur du système",
        "below_threshold_title": "Attention : Glucose bas",
        "check_bg_header": "Vérifier la glycémie",
        "high_glucose": "Glucose élevé",
        "low_glucose": "Glucose bas",
        "app_use_blocked_title": "L'utilisation de l'application est bloquée",
        "device_has_been_modified_title": "L'appareil a été modifié",
        "device_not_compatible_title": "Appareil incompatible",
        "do_not_disturb_needed_title": "Activer l'accès à Ne Pas Déranger",
        "exact_alarms_needed_title": "Activer les rappels & les alarmes",
        "network_connection_required_title": "Connectez-vous à un réseau sans fil",
        "network_connection_required_for_app_updates_title": "Connectez-vous à un réseau sans fil",
        "new_update_available": "Mettre à jour Omnipod\u00a05",
        "update_software_title": "Mettre à jour Omnipod\u00a05",
        "not_enough_storage_title": "Espace de stockage insuffisant",
        "os_compatibility_not_tested_header": "Attention",
        "timezone_change_attention": "Attention",
        "os_update_available": "Mettre à jour le système d'exploitation",
        "stop_battery_optimization_title": "Arrêter le mode Optimisation de la batterie",
        "turn_bluetooth_on_title": "Activer le Bluetooth",
        "turn_notifications_on_title": "Activer les notifications",
        "update_time_zone_title": "Mettre à jour le fuseau horaire",
        "no_pod_title": "Aucun Pod actif",
        "pod_expiration_title": "Péremption du Pod",
        "pod_expiration_hrs_reminder_title": "Péremption du Pod",
        "missed_bolus_title": "Bolus oublié",
        "bolus_bg_check_title": "Vérifier la glycémie",
        "custom_bg_check_title": "Vérifier la glycémie",
        "pod_bg_check_title": "Vérifier la glycémie",
        "sensor_ending_title": "Expiration du Capteur",
        "cgm_communication_not_available_title": "La communication avec le capteur n'est pas disponible",
        "notification_initialization_string": "Vérification des notifications",
        "notification_policy_access_string": "Établissement de l'accès à la politique de notifications",
        "system_message_notification_restorer_string": "Checking for System Messages",
        "status_bar_notification": "%1$s (InA\u00a0: %2$s U)",
        "hypo_protect_is_active": "Activité est activée",
        "pod_expired_text": "Remplacez le Pod maintenant.",
        "auto_off_text_lockscreen": "L'application Omnipod\u00a05 et votre Pod n'ont pas communiqué dans les %1$s dernières heures.",
    },
}

PLACEHOLDER = re.compile(r"%(?:([0-9]+)\$)?[sd]")
NUMBER = re.compile(r"^\d+(?:[.,\u066b]\d+)?$")  # Arabic's decimal separator too
DASHES = re.compile("^[-‐‑–—]+$")


def squash(s):
    s = s.replace(" ", " ").replace(" ", " ").replace("…", ".").replace("...", ".")
    return re.sub(r"\s+", " ", s).strip()


def norm(s):
    return squash(s).lower()


def words(languages):
    status, modes, activity, titles, advisories = [], {}, [], {}, {}
    clash, mode_clash = set(), set()
    for w in languages:
        if STATUS in w and len(PLACEHOLDER.findall(w[STATUS])) == 2 and squash(w[STATUS]) not in status:
            status.append(squash(w[STATUS]))
        if ACTIVITY in w and norm(w[ACTIVITY]) not in activity:
            activity.append(norm(w[ACTIVITY]))
        for name, mode in MODES.items():
            if name not in w or not norm(w[name]):
                continue
            t = norm(w[name])
            if modes.get(t, mode) != mode:
                mode_clash.add(t)
            modes[t] = mode
        for name, kind in NAMES.items():
            if name not in w or PLACEHOLDER.search(w[name]) or not norm(w[name]):
                continue
            t = norm(w[name])
            if titles.get(t, kind) != kind:
                clash.add(t)
            titles[t] = kind
            for body in ADVISORIES.get(name, []):
                if body in w and norm(w[body]) not in advisories.setdefault(t, []):
                    advisories[t].append(norm(w[body]))
    for c in clash:
        titles.pop(c, None)
        advisories.pop(c, None)
    for c in mode_clash:
        modes.pop(c, None)
    return {"status": status, "modes": dict(sorted(modes.items())), "activity": activity,
            "titles": dict(sorted(titles.items())), "advisories": dict(sorted(advisories.items()))}


def pattern(fmt):
    out, order, at = "^", [], 0
    for m in PLACEHOLDER.finditer(fmt):
        out += re.escape(fmt[at:m.start()]) + "(.+?)"
        order.append(int(m.group(1)) if m.group(1) else len(order) + 1)
        at = m.end()
    return re.compile(out + re.escape(fmt[at:]) + "$"), order


def body_matches(fmt, b):
    return pattern(fmt)[0].match(b) is not None if PLACEHOLDER.search(fmt) else fmt == b


def number(s):
    t = s.strip()
    if not NUMBER.match(t):
        return None
    v = float("".join("." if c in ".,\u066b" else str(int(c)) for c in t))
    return v if 0 <= v <= 100 else None


def status(mode, word, iob_text, activity):
    iob = number(iob_text) if iob_text is not None else None
    partly = [p for p, on in (("mode", mode is None),
                              ("iob", iob_text is not None and iob is None and not DASHES.match(iob_text))) if on]
    state = "NO_POD" if mode == "no_pod" else "STATUS"
    return {"state": state, "mode": None if mode == "no_pod" else mode, "modeWord": word, "iob": iob,
            "activity": activity and state == "STATUS", "kind": None, "title": None,
            "partly": ",".join(partly) or None}


def reading(state, kind=None, title=None):
    return {"state": state, "mode": None, "modeWord": None, "iob": None, "activity": False, "kind": kind,
            "title": title, "partly": None}


def decide(post, v):
    title = squash(post["title"] or "")
    if not title:
        return reading("NOT_RECOGNISED", None if post["ongoing"] else "other")
    n = norm(title)
    body = norm(post["text"] if post["text"] is not None else (post["bigText"] or ""))
    activity = bool(body) and body in v["activity"]
    for f in v["status"]:
        re_, order = pattern(f)
        m = re_.match(title)
        if m:
            mode_text = m.group(order.index(1) + 1).strip()
            iob_text = m.group(order.index(2) + 1).strip()
            return status(v["modes"].get(norm(mode_text)), mode_text, iob_text, activity)
    if n in v["modes"]:
        return status(v["modes"][n], title, None, activity)
    kind = v["titles"].get(n)
    if kind is None:
        return reading("NOT_RECOGNISED", None if post["ongoing"] else "other", title)
    if kind == GLUCOSE:
        return reading("GLUCOSE", title=title)
    if kind == INFO:
        return reading("INFO", title=title)
    bodies = v["advisories"].get(n)
    if bodies is not None and (not body or any(body_matches(b, body) for b in bodies)):
        kind = "other"
    return reading("ALARM", kind, title)


VOCAB = words(WORDS.values())
T = 1797120000
cases = []


def post(title, text=None, ongoing=False, big=None, channel="unknown"):
    return {"ongoing": ongoing, "channel": channel, "postTime": T, "title": title, "text": text, "bigText": big}


def C(name, p, expect_state=None):
    got = decide(p, VOCAB)
    if expect_state is not None:
        assert got["state"] == expect_state, (name, got)
    cases.append({"name": name, "post": p, "expect": got})


def fmt(f, *args):
    out = f
    for i, a in enumerate(args, 1):
        out = out.replace(f"%{i}$s", a)
    return out


SEP = {"en": ".", "es": ".", "de": ",", "fr": ","}
for lang, w in WORDS.items():
    f, sep = w[STATUS], SEP[lang]
    auto, limited, manual, nopod = (w[n] for n in MODES)
    C(f"{lang}: automated, active insulin", post(fmt(f, auto, f"0{sep}85"), ongoing=True), "STATUS")
    C(f"{lang}: automated, none active", post(fmt(f, auto, "0"), ongoing=True), "STATUS")
    C(f"{lang}: limited", post(fmt(f, limited, f"2{sep}1"), ongoing=True), "STATUS")
    C(f"{lang}: manual", post(fmt(f, manual, f"12{sep}35"), ongoing=True), "STATUS")
    C(f"{lang}: no active Pod in the status line", post(fmt(f, nopod, "0"), ongoing=True), "NO_POD")
    C(f"{lang}: the mode word alone", post(auto, ongoing=True), "STATUS")
    C(f"{lang}: active insulin as dashes", post(fmt(f, auto, "--"), ongoing=True), "STATUS")
    C(f"{lang}: Activity on, said in the text", post(fmt(f, auto, f"1{sep}5"), text=w[ACTIVITY], ongoing=True), "STATUS")
    C(f"{lang}: a mode the app's words lack (read in part)", post(fmt(f, "Turbo", "1"), ongoing=True), "STATUS")
    C(f"{lang}: active insulin that isn't a number (read in part)", post(fmt(f, auto, "1.2.3"), ongoing=True), "STATUS")
    for name, kind in NAMES.items():
        if kind == INFO and name not in ("turn_bluetooth_on_title", "pod_expiration_title", "system_message_notification_restorer_string"):
            continue
        C(f"{lang}: {name}", post(w[name], text="…"))
    C(f"{lang}: pod_expired, the advisory's body", post(w["pod_expired"], text=w["pod_expired_text"]), "ALARM")
    C(f"{lang}: pod_expired, no body", post(w["pod_expired"]), "ALARM")
    C(f"{lang}: pod_shut_off, the advisory's body",
      post(w["pod_shut_off"], text=w["auto_off_text_lockscreen"].replace("%1$s", "8")), "ALARM")
    C(f"{lang}: a title the app's words lack (generic alarm)", post("Pod Out of Insulin" if lang == "en" else "Pod sin insulina"),
      "NOT_RECOGNISED")
    C(f"{lang}: an ongoing post the words lack", post("Bolus 2 U", ongoing=True), "NOT_RECOGNISED")
C("an alarm title with no-break spaces and a line break in the body", post("Omnipod 5 App error", text="An error\nhas occurred."),
  "ALARM")
C("the title with odd spacing", post("  Automated   Mode  (IOB: 0.5 U) ", ongoing=True), "STATUS")
C("no title", post(None, text="something"), "NOT_RECOGNISED")
C("no title, ongoing", post("", ongoing=True), "NOT_RECOGNISED")
C("Arabic-Indic digits", post("Automated Mode (IOB: ٠٫٨٥ U)", ongoing=True), "STATUS")

# a title two kinds share in some language is dropped from both (never a guess)
CLASH_WORDS = {"occlusion_alarm": "Problem", "system_alarm": "Problem", "pod_alarm": "Pod Error",
               "status_bar_automated_mode": "Auto", "status_bar_manual_mode": "Auto", "status_bar_limited_mode": "Limited"}


def dump(name, obj):
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=1)
        f.write("\n")


dump("reader.json", {
    "_about": [
        "THE Omnipod 5 notification reader (#292; docs/53 3.4.1, docs/50 'In Sukrara' I4): one post of Omnipod 5",
        "(com.insulet.myblue.pdm) on this phone -> what it says. Run by Android Omnipod5ReadTest (:core:model). Written",
        "by generate.py, THE reference. 'status' / 'modes' / 'activity' / 'names' / 'advisories': the app's string",
        "resources the reader loads by name from the installed app, in every language it carries, and what each is.",
        "'words': those texts from Omnipod 5 4.1.0's own resources (EN, ES = the US Spanish, DE, FR), not yet seen live.",
        "'vocabulary': every language through 'norm' (a no-break space as a space, spaces squashed, lower case); a title",
        "or mode word two meanings share is dropped. The rule: a title that is a status format (its %1$s a mode word,",
        "%2$s active insulin, any script's digits, '.' or ',') or a mode word alone -> STATUS (NO_POD for 'no active",
        "Pod'), 'partly' naming what wasn't read; the text equal to 'Activity is ON' -> activity. Else a known title:",
        "GLUCOSE / INFO (no pump alarm), or ALARM with its kind, where a title both a hazard and an advisory carries",
        "(Pod Expired, Pod Shut-Off) is 'other' with the advisory's body or none. Anything else -> NOT_RECOGNISED: a",
        "generic pump alarm ('other') when not ongoing, nothing when ongoing. Every post not read whole writes its",
        "diagnostic line (channel id, title, text, digits masked). Channel ids, the ongoing flag and when an alarm's post",
        "goes are unknown until a capture.",
    ],
    "source": "Omnipod 5 4.1.0's resources (aapt2 dump of the string table; com.insulet.myblue.pdm)",
    "status": STATUS,
    "modes": MODES,
    "activity": ACTIVITY,
    "names": NAMES,
    "advisories": ADVISORIES,
    "words": WORDS,
    "vocabulary": VOCAB,
    "clash": {"words": CLASH_WORDS, "vocabulary": words([CLASH_WORDS])},
    "cases": cases,
})
print(f"reader.json: {len(cases)} cases")
