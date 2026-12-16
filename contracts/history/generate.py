# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes carelink-csv.json (python3 -I generate.py): CareLink's *Data export (CSV)* → what Import history keeps
# (docs/52 "What maps to what", D5, D7). Every export here is synthetic (Example;Alex, serial NG0000000X…), laid out like
# the real ones docs/52 measured: UTF-8 BOM, ';' cells, '.' decimals, CRLF, YYYY/MM/DD + HH:MM:SS in pump-local time,
# the 3-line header block, Pump / Aggregated Auto Insulin Data / Sensor sections each with the 54-column header, rows
# newest first, each bolus as a programmed row then a programmed + delivered row with one Bolus Number. The oracle is the
# scenario, not a second parser: each event has its true UTC time, the pump's clock writes it (its offset, New Device
# Time changes), and the expected readings / entries are the scenario's own times and amounts.
import json
import math
import os
from datetime import datetime, timedelta, timezone

HERE = os.path.dirname(os.path.abspath(__file__))

HEADER = [
    "Index", "Date", "Time", "New Device Time", "BG Source", "BG Reading (mg/dL)", "Linked BG Meter ID",
    "Basal Rate (U/h)", "Temp Basal Amount", "Temp Basal Type", "Temp Basal Duration (h:mm:ss)", "Bolus Type",
    "Bolus Volume Selected (U)", "Bolus Volume Delivered (U)", "Bolus Duration (h:mm:ss)", "Prime Type",
    "Prime Volume Delivered (U)", "Estimated Reservoir Volume after Fill (U)", "Alert", "User Cleared Alerts", "Suspend",
    "Rewind", "BWZ Estimate (U)", "BWZ Target High BG (mg/dL)", "BWZ Target Low BG (mg/dL)", "BWZ Carb Ratio (g/U)",
    "BWZ Insulin Sensitivity (mg/dL/U)", "BWZ Carb Input (grams)", "BWZ BG/SG Input (mg/dL)",
    "BWZ Correction Estimate (U)", "BWZ Food Estimate (U)", "BWZ Active Insulin (U)", "BWZ Status",
    "System BG Check (mg/dL)", "Sensor Glucose (mg/dL)", "ISIG Value", "Event Marker", "Bolus Number",
    "Bolus Cancellation Reason", "BWZ Unabsorbed Insulin Total (U)", "Final Bolus Estimate", "Scroll Step Size",
    "Insulin Action Curve Time", "Sensor System BG Check Rejected Reason", "Preset Bolus", "Bolus Source",
    "BLE Network Device", "Device Update Event", "Network Device Associated Reason",
    "Network Device Disassociated Reason", "Network Device Disconnected Reason", "Sensor Exception",
    "Preset Temp Basal Name", "Sensor State",
]
assert len(HEADER) == 54

# Bolus Source of an automatic dose listed one by one -> a correction (else the auto basal)
AUTO = {"CLOSED_LOOP_AUTO_BASAL": False, "CLOSED_LOOP_MICRO_BOLUS": False, "CLOSED_LOOP_AUTO_BOLUS": True}

# Spanish names at the same places (a translated export, read by position)
SPANISH = {
    "Index": "Índice", "Date": "Fecha", "Time": "Hora", "New Device Time": "Nueva hora del dispositivo",
    "Bolus Type": "Tipo de bolo", "Bolus Volume Selected (U)": "Volumen de bolo seleccionado (U)",
    "Bolus Volume Delivered (U)": "Volumen de bolo administrado (U)", "BWZ Carb Input (grams)":
    "Entrada de HC del asistente (gramos)", "BWZ Status": "Estado del asistente", "Sensor Glucose (mg/dL)":
    "Glucosa del sensor (mg/dL)", "Bolus Number": "Número de bolo", "Bolus Source": "Origen del bolo",
    "Bolus Cancellation Reason": "Motivo de cancelación del bolo", "Sensor Exception": "Excepción del sensor",
    "Event Marker": "Marcador de evento",
}

MODEL = "MiniMed 780G MMT-1886"
MGDL_PER_MMOL = 18.0182


def utc(s):
    return datetime.strptime(s, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)


def epoch(t):
    return int(t.timestamp())


class Clock:
    """A pump's clock: its newest offset from UTC (s) and its changes ([UTC instant, new - old s], any order)."""

    def __init__(self, offset_s, changes=()):
        self.offset = offset_s
        self.changes = [(utc(t), d) for t, d in changes]

    def local(self, t):
        """What the pump wrote for the true time t."""
        shift = sum(d for at, d in self.changes if t < at)
        return (t + timedelta(seconds=self.offset - shift)).replace(tzinfo=None)


def fmt_date(local):
    return local.strftime("%Y/%m/%d")


def fmt_time(local):
    return local.strftime("%H:%M:%S")


class Export:
    """One synthetic CSV: devices with sections of rows (each row a dict of header name → cell)."""

    def __init__(self, sep=";", decimal=".", bom=True, crlf=True, mmol=False, header=None):
        self.sep, self.decimal, self.bom, self.crlf, self.mmol = sep, decimal, bom, crlf, mmol
        self.header = header or HEADER
        self.sections = []  # (serial, kind, label, rows)
        self.readings = []  # (utc, mgdl)
        self.entries = []  # (kind, amount, utc)
        self.pump_events = 0
        self.skipped = 0
        # the pump's own history (CareLinkPumpRows): true UTC times
        self.doses, self.stops, self.modes, self.parts, self.alarms, self.iob, self.boluses = [], [], [], [], [], [], []

    def num(self, v, places=3):
        s = ("%." + str(places) + "f") % v
        return s.replace(".", self.decimal)

    def section(self, serial, kind, aggregated=False):
        rows = []
        self.sections.append((serial, kind, aggregated, rows))
        return rows

    def unit(self, name):
        return name.replace("(mg/dL)", "(mmol/L)") if self.mmol else name

    def text(self):
        nl = "\r\n" if self.crlf else "\n"
        sep = self.sep
        cols = [self.unit(h) for h in self.header]
        lines = [
            sep.join(["Last Name", "First Name", "Patient ID", "System ID", "Start Date", "End Date", "Device", MODEL,
                      "Hardware Version", "A2.01", "Firmware Version", "10.00"]),
            sep.join(['"Example"', '"Alex"', '""', '""', '"01/12/2026 00:00:00"', '"14/12/2026 23:59:59"',
                      '"Serial Number"', "NG0000000X", "Software Version", "2.10W"]),
            sep.join(["Patient DOB", "", "", "", "", "", "CGM", "Instinct Go", "Sensor Firmware Version", "0.0.0.000"]),
            "",
            "",
        ]
        for serial, kind, aggregated, rows in self.sections:
            label = "Aggregated Auto Insulin Data " if aggregated else "------- "
            lines.append(sep.join(["-------", MODEL, kind, serial, label]))
            lines.append(sep.join(cols))
            for i, (local, cells, _) in enumerate(rows):
                out = [""] * len(HEADER)
                out[0] = "%d.00000" % (i + 1)
                out[1] = fmt_date(local)
                out[2] = fmt_time(local)
                for k, v in cells.items():
                    out[HEADER.index(k)] = v
                lines.append(sep.join(out))
            lines.append("")
        body = nl.join(lines) + nl
        return ("\ufeff" if self.bom else "") + body


class Pump:
    """One pump (its serial and clock) writing into an export: its Pump, Aggregated and Sensor sections."""

    def __init__(self, export, serial, clock):
        self.x, self.serial, self.clock = export, serial, clock
        self.pump, self.agg, self.sensor = [], [], []
        self.number = 100

    def at(self, t):
        return self.clock.local(utc(t))

    # Sensor section

    def sg(self, t, mgdl, mmol=None, written=None):
        """A reading at true time t; `written` = when the pump wrote its row, if later (a batch after a clock change:
        the row is on the clock of that moment, as the CareLink CSV of 2026-12-05 showed)."""
        x = self.x
        if x.mmol:
            cell = x.num(float(mmol), 1)
            kept = math.floor(float(mmol) * MGDL_PER_MMOL + 0.5)
        else:
            cell = str(mgdl)
            kept = mgdl
        local = self.at(t) if written is None else self.at(written) - (utc(written) - utc(t))
        self.sensor.append((local, {"Sensor Glucose (mg/dL)": cell}, utc(t)))
        x.readings.append((utc(t), kept))

    def sensor_row(self, t, **cells):
        """A Sensor row that is no reading (an exception, a marker): counted as skipped."""
        self.sensor.append((self.at(t), {k.replace("_", " "): v for k, v in cells.items()}, utc(t)))
        self.x.skipped += 1

    # Pump section

    def bolus(self, t, selected, delivered=None, source="CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS", lasts_s=40,
              kind="Normal", keep=True, cancelled=False, number=None):
        """A bolus programmed at t: its programmed row, then the delivered row lasts_s later (the same number)."""
        x = self.x
        n = number if number is not None else self.next()
        delivered = selected if delivered is None else delivered
        start = self.at(t)
        end = self.clock.local(utc(t) + timedelta(seconds=lasts_s))
        common = {"Bolus Type": kind, "Bolus Number": str(n), "Bolus Source": source}
        self.pump.append((start, dict(common, **{"Bolus Volume Selected (U)": x.num(selected)}), utc(t)))
        done = dict(common, **{"Bolus Volume Selected (U)": x.num(selected), "Bolus Volume Delivered (U)": x.num(delivered)})
        if cancelled:
            done["Bolus Cancellation Reason"] = "User Request"
        if kind == "Square":
            done["Bolus Duration (h:mm:ss)"] = "%d:%02d:00" % (lasts_s // 3600, lasts_s // 60 % 60)
        self.pump.append((end, done, utc(t) + timedelta(seconds=lasts_s)))
        if source in AUTO and delivered > 0:
            x.doses.append((utc(t), round(delivered, 3), AUTO[source]))
        elif keep and delivered > 0:
            x.entries.append(("RapidInsulin", round(delivered, 3), utc(t)))
            ext = [round(delivered, 3), lasts_s // 60] if kind == "Square" else None
            x.boluses.append((utc(t), round(delivered, 3), selected, ext, "cancelled" if cancelled else "completed"))
        else:
            x.pump_events += 2
        return n

    def dual(self, t, normal, square, lasts_s=7200):
        """A dual wave: its normal part and square part rows under one Bolus Number; the delivered total is kept."""
        x = self.x
        n = self.next()
        start = self.at(t)
        for kind, amount, after in (("Dual (normal part)", normal, 30), ("Dual (square part)", square, lasts_s)):
            common = {"Bolus Type": kind, "Bolus Number": str(n), "Bolus Source": "MANUAL"}
            self.pump.append((start, dict(common, **{"Bolus Volume Selected (U)": x.num(amount)}), utc(t)))
            done = utc(t) + timedelta(seconds=after)
            self.pump.append((self.clock.local(done),
                              dict(common, **{"Bolus Volume Selected (U)": x.num(amount),
                                              "Bolus Volume Delivered (U)": x.num(amount),
                                              "Bolus Duration (h:mm:ss)": "" if after == 30 else
                                              "%d:%02d:00" % (lasts_s // 3600, lasts_s // 60 % 60)}), done))
        x.entries.append(("RapidInsulin", round(normal + square, 3), utc(t)))
        x.boluses.append((utc(t), round(normal + square, 3), normal + square, [square, lasts_s // 60], "completed"))

    def cancelled_alone(self, t):
        """CareLink's lone cancellation row (a Bolus Number, a reason, no volume): a pump event."""
        self.pump.append((self.at(t), {"Bolus Number": str(self.next()), "Bolus Cancellation Reason": "User Request"}, utc(t)))
        self.x.pump_events += 1

    def wizard(self, t, carbs, status="Delivered", unit="grams", active=None):
        """`active` = the wizard's BWZ Active Insulin: a 780G leaves it empty (the public export of docs/52 [47])."""
        x = self.x
        cells = {"BWZ Carb Input (grams)": x.num(carbs, 2), "BWZ Status": status, "BWZ Estimate (U)": x.num(1.5, 1)}
        if active is not None:
            cells["BWZ Active Insulin (U)"] = x.num(active, 3)
            x.iob.append((utc(t), active))
        self.pump.append((self.at(t), cells, utc(t)))
        if status == "Delivered" and carbs > 0 and unit == "grams":
            x.entries.append(("Carbs", round(carbs), utc(t)))
        else:
            x.pump_events += 1

    def event(self, t, kept=False, **cells):
        """Any other pump row (basal, a glucose alert, a meter BG): a pump event nothing is kept from, unless `kept`."""
        self.pump.append((self.at(t), {k.replace("_", " "): v for k, v in cells.items()}, utc(t)))
        if not kept:
            self.x.pump_events += 1

    def stop(self, t, end, word, why, resumed="NORMAL_PUMPING"):
        """The insulin stopped from t to end: the two Suspend rows; her pause and a fault are modes too."""
        self.event(t, kept=True, Suspend=word)
        self.event(end, kept=True, Suspend=resumed)
        self.x.stops.append((utc(t), utc(end), why))
        if why != "low":
            self.x.modes.append(("pause" if why == "person" else "stopped", utc(t), utc(end)))

    def part(self, t, kind, **cells):
        """A row of a set or reservoir change; `kind` None = the change another row began."""
        self.event(t, kept=True, **cells)
        if kind:
            self.x.parts.append((kind, utc(t)))

    def alarm(self, t, name, kind, cleared=None):
        self.event(t, kept=True, Alert=name + ": vibration")
        if cleared:
            self.event(cleared, kept=True, **{"User Cleared Alerts": name})
        self.x.alarms.append((kind, utc(t), utc(cleared or t)))

    def new_time(self, t, delta_s):
        """The pump's clock moved by delta_s at t: the row CareLink writes (old time, New Device Time)."""
        # the clock just before the change (at t itself the pump already shows the new time)
        old = self.clock.local(utc(t) - timedelta(seconds=1)) + timedelta(seconds=1)
        new = old + timedelta(seconds=delta_s)
        self.pump.append((old, {"New Device Time": new.strftime("%Y/%m/%d %H:%M:%S")}, utc(t)))
        self.x.pump_events += 1

    def auto(self, day, units):
        """A day's automatic insulin, aggregated: never kept."""
        local = datetime.strptime(day, "%Y-%m-%d")
        self.agg.append((local, {"Bolus Type": "Normal", "Bolus Volume Selected (U)": self.x.num(units),
                                 "Bolus Volume Delivered (U)": self.x.num(units), "Bolus Source": "CLOSED_LOOP_AUTO_INSULIN"},
                         local.replace(tzinfo=timezone.utc)))
        self.x.pump_events += 1

    def next(self):
        self.number += 1
        return self.number

    def write(self, order="newest"):
        key = lambda r: r[2]  # by true time: CareLink lists what happened, newest first, whatever the clock said
        for kind, rows, aggregated in (("Pump", self.pump, False), ("Pump", self.agg, True), ("Sensor", self.sensor, False)):
            if not rows and kind == "Pump" and aggregated:
                continue
            target = self.x.section(self.serial, kind, aggregated)
            # newest first, as CareLink writes them; equal times keep the order they were made in
            target.extend(sorted(rows, key=key, reverse=(order == "newest")) if order != "asis" else rows)


def result(x, offsets):
    return {
        "readings": [[epoch(t), v] for t, v in sorted(x.readings)],
        "entries": [[k, a, epoch(t)] for k, a, t in sorted(x.entries, key=lambda e: (e[2], e[0]))],
        "pumpEvents": x.pump_events,
        "skipped": x.skipped,
        "offsets": offsets,
        "pump": {
            "doses": [[epoch(t), u, b] for t, u, b in sorted(x.doses)],
            "stops": [[epoch(a), epoch(b), w] for a, b, w in sorted(x.stops)],
            "modes": [[k, epoch(a), epoch(b)] for k, a, b in sorted(x.modes, key=lambda m: m[1])],
            "parts": [[k, epoch(t)] for k, t in sorted(x.parts, key=lambda p: (p[1], p[0]))],
            "alarms": [[k, epoch(a), epoch(b)] for k, a, b in sorted(x.alarms, key=lambda m: m[1])],
            "iob": [[epoch(t), u] for t, u in sorted(x.iob)],
            "boluses": [[epoch(b[0])] + list(b[1:]) for b in sorted(x.boluses, key=lambda b: b[0])],
        },
    }


def sensor_day(p, start, n, first=110, step=5):
    """n readings every 5 min from start (true UTC), at :18 past like the 780G writes them; values that don't repeat
    in a pattern (a real day's don't), so no other clock offset lines them up."""
    t0 = utc(start)
    for i in range(n):
        t = t0 + timedelta(minutes=5 * i, seconds=18)
        p.sg(t.strftime("%Y-%m-%dT%H:%M:%SZ"), first + ((i * i * 7 + i * step) % 89))


CASES = []


def case(name, x, zone, offsets, stored=None, note="", live=None):
    CASES.append({
        "name": name,
        "note": note,
        "zone": zone,
        "stored": stored or [],
        "live": live or [],
        "csv": x.text(),
        "expect": result(x, offsets),
    })


# 1. The measured layout (a Spanish account, the 780G, Madrid in winter: UTC+1), anchored by the phone's zone.
x = Export()
p = Pump(x, "NG0000000X", Clock(3600))
sensor_day(p, "2026-12-11T10:00:00Z", 12)
p.sensor_row("2026-12-11T09:40:13Z", **{"Sensor Exception": "SENSOR_INIT_CODE"})
p.sensor_row("2026-12-11T07:00:00Z", **{"Event Marker": "Start of the day"})
p.wizard("2026-12-11T10:20:05Z", 45)
p.bolus("2026-12-11T10:20:05Z", 4.5, lasts_s=55)
p.bolus("2026-12-11T10:52:41Z", 0.725, source="CLOSED_LOOP_BG_CORRECTION", lasts_s=12)
p.cancelled_alone("2026-12-11T10:35:00Z")
p.event("2026-12-11T09:00:00Z", **{"Basal Rate (U/h)": "0.800"})
p.stop("2026-12-11T09:10:00Z", "2026-12-11T09:30:00Z", "USER_SUSPEND", "person")
p.event("2026-12-11T09:31:00Z", Alert="ALERT ON LOW: vibration")
p.event("2026-12-11T09:32:00Z", **{"BG Source": "USER_ACCEPTED_REMOTE_BG", "BG Reading (mg/dL)": "98"})
p.part("2026-12-11T09:33:00Z", "insulin", Rewind="Rewind")
p.part("2026-12-11T09:34:00Z", None, **{"Prime Type": "Tubing Fill", "Prime Volume Delivered (U)": "8.0"})
p.auto("2026-12-11", 14.25)
p.auto("2026-12-10", 12.9)
p.write()
case("the measured layout: BOM, ';', CRLF, header block, three sections, newest first", x, "Europe/Madrid",
     {"NG0000000X": 3600},
     note="a manual bolus pair kept at its programmed row's time with the delivered dose, the wizard's carbs, a correction; "
          "the lone cancellation row, basal, the glucose alert, meter BG and the aggregated automatic insulin are pump "
          "events nothing is kept from; the pause and the reservoir change go to the pump's history; the sensor exception "
          "and the marker are skipped")

# 2. A US export: ',' cells, no BOM, LF, Sensor Calibration BG instead of System BG Check, New York in winter (UTC-5).
x = Export(sep=",", bom=False, crlf=False, header=[("Sensor Calibration BG (mg/dL)" if h == "System BG Check (mg/dL)" else h) for h in HEADER])
p = Pump(x, "NG0000001X", Clock(-5 * 3600))
sensor_day(p, "2026-12-11T15:00:00Z", 6, first=140)
p.wizard("2026-12-11T15:10:00Z", 30)
p.bolus("2026-12-11T15:10:00Z", 3.0, source="BOLUS_WIZARD", lasts_s=30)
p.bolus("2026-12-11T16:00:00Z", 1.0, source="MANUAL", lasts_s=20)
p.bolus("2026-12-11T16:30:00Z", 2.0, source="CLOSED_LOOP_FOOD_BOLUS", lasts_s=35)
p.write()
case("a US export: ',' cells, no BOM, LF lines, the older calibration column", x, "America/New_York",
     {"NG0000001X": -18000})

# 3. mmol/L with decimal commas (';' cells), Madrid.
x = Export(decimal=",", mmol=True)
p = Pump(x, "NG0000002X", Clock(3600))
for i, v in enumerate(["5.6", "6.1", "7.4", "3.9"]):
    p.sg("2026-12-11T12:%02d:18Z" % (5 * i), None, mmol=v)
p.bolus("2026-12-11T12:03:00Z", 2.35, source="BOLUS_WIZARD")
p.write()
case("mmol/L with decimal commas", x, "Europe/Madrid", {"NG0000002X": 3600})

# 4. mmol/L with decimal points.
x = Export(mmol=True)
p = Pump(x, "NG0000003X", Clock(3600))
for i, v in enumerate(["8.2", "8.0", "2.2"]):
    p.sg("2026-12-11T12:%02d:18Z" % (5 * i), None, mmol=v)
p.write()
case("mmol/L with decimal points", x, "Europe/Madrid", {"NG0000003X": 3600})

# 5. Doses: a stopped bolus keeps what was delivered, a dual wave its total, a square bolus, automatic and unknown
#    sources and a zero-carb or exchanges wizard left out.
x = Export()
p = Pump(x, "NG0000004X", Clock(3600))
sensor_day(p, "2026-12-11T18:00:00Z", 3)
p.bolus("2026-12-11T18:00:00Z", 6.0, delivered=2.1, cancelled=True, source="BOLUS_WIZARD", lasts_s=90)
p.dual("2026-12-11T19:00:00Z", 2.0, 1.5)
p.bolus("2026-12-11T20:00:00Z", 1.2, kind="Square", source="MANUAL", lasts_s=3600)
p.bolus("2026-12-11T21:00:00Z", 0.4, source="CLOSED_LOOP_AUTO_BOLUS", keep=False)
p.bolus("2026-12-11T21:05:00Z", 0.3, source="CLOSED_LOOP_AUTO_BASAL", keep=False)
p.bolus("2026-12-11T21:10:00Z", 1.0, source="SOMETHING_NEW", keep=False)
p.bolus("2026-12-11T21:15:00Z", 1.0, delivered=0, cancelled=True, source="MANUAL", keep=False)
p.wizard("2026-12-11T21:20:00Z", 0)
p.wizard("2026-12-11T21:25:00Z", 20, status="Not Delivered")
p.write()
case("doses: stopped, dual, square, automatic and unknown sources", x, "Europe/Madrid", {"NG0000004X": 3600},
     note="an allow-list of manual sources: an automatic dose (CLOSED_LOOP_AUTO_*) goes to the pump's history and is never "
          "an entry; an unknown source and a bolus with nothing delivered are pump events, never guessed")

# 6. Rows in no order inside their sections (CareLink's Index restarts and isn't by time).
x = Export()
p = Pump(x, "NG0000005X", Clock(3600))
sensor_day(p, "2026-12-11T06:00:00Z", 8)
p.bolus("2026-12-11T06:12:00Z", 3.0, source="MANUAL")
p.wizard("2026-12-11T06:12:00Z", 25)
p.sensor[2], p.sensor[6] = p.sensor[6], p.sensor[2]
p.sensor[0], p.sensor[5] = p.sensor[5], p.sensor[0]
p.write(order="asis")
case("rows in no order", x, "Europe/Madrid", {"NG0000005X": 3600})

# 7. Clock changes: the person moves the pump's clock forward an hour (summer time, 2026-03-29 in Madrid), and later,
#    travelling, back an hour; New Device Time rows place every row before them.
x = Export()
p = Pump(x, "NG0000006X", Clock(3600, [("2026-03-29T01:30:00Z", 3600), ("2026-04-02T10:00:00Z", -3600)]))
sensor_day(p, "2026-03-29T00:30:00Z", 24)  # 00:30 .. 02:25 UTC, across the forward change
sensor_day(p, "2026-04-02T09:20:00Z", 18, first=150)  # 09:20 .. 10:45 UTC, across the change back (an hour twice)
p.new_time("2026-03-29T01:30:00Z", 3600)
p.new_time("2026-04-02T10:00:00Z", -3600)
p.bolus("2026-03-29T01:00:00Z", 1.5, source="MANUAL")
p.bolus("2026-03-29T02:00:00Z", 2.5, source="MANUAL")
p.bolus("2026-04-02T09:45:00Z", 3.5, source="MANUAL")
p.bolus("2026-04-02T10:15:00Z", 4.5, source="MANUAL")
p.write()
case("the pump's clock moved forward, then back", x, "Europe/London", {"NG0000006X": 3600},
     note="the newest clock is anchored; older rows move by each New Device Time change after them; in the hour a change "
          "back repeats, a row's place in its section (newest first) says which side it is on")

# 8. Anchored by stored readings: the pump's clock is 7 minutes off the phone's zone; the readings CareLink brought live
#    (exact, anchored by CareLink) line the last day up.
x = Export()
p = Pump(x, "NG0000007X", Clock(3600 + 7 * 60))
sensor_day(p, "2026-12-12T08:00:00Z", 24)
p.bolus("2026-12-12T08:30:00Z", 2.0, source="MANUAL")
p.write()
stored = [[epoch(t), v] for t, v in x.readings[-10:]]
case("anchored by the readings already stored", x, "Europe/Madrid", {"NG0000007X": 3600 + 420}, stored=stored,
     note="the offset (whole minutes) most of the last day's readings agree on with the same value stored within 2 min")

# 9. Two pumps in one file (a replacement), each with its own clock: one anchored by stored readings, one by the zone.
x = Export()
a = Pump(x, "NG0000008X", Clock(3600 - 120))
sensor_day(a, "2026-12-01T10:00:00Z", 6, first=120)
a.bolus("2026-12-01T10:10:00Z", 1.0, source="MANUAL")
b = Pump(x, "NG0000009X", Clock(3600 + 180))
sensor_day(b, "2026-12-08T10:00:00Z", 12, first=90)
b.bolus("2026-12-08T10:10:00Z", 2.0, source="MANUAL")
a.write()
b.write()
stored = [[epoch(t), v] for t, v in x.readings[-8:]]
case("two pumps, two clocks", x, "Europe/Madrid", {"NG0000008X": 3600, "NG0000009X": 3600 + 180}, stored=stored,
     note="each device's sections are anchored on their own: the newer pump by the stored readings, the older one by the "
          "phone's zone (its own 2-minute error stays: nothing says otherwise)")


def shift_device(c, serial_times, shift_s):
    """Moves the expected times of one device's rows (those at serial_times) by shift_s."""
    e = c["expect"]
    e["readings"] = sorted([[t + shift_s, v] if t in serial_times else [t, v] for t, v in e["readings"]])
    e["entries"] = sorted([[k, a, t + shift_s] if t in serial_times else [k, a, t] for k, a, t in e["entries"]],
                          key=lambda r: (r[2], r[0]))
    e["pump"]["boluses"] = sorted([[b[0] + shift_s] + b[1:] if b[0] in serial_times else b for b in e["pump"]["boluses"]])


older = {epoch(utc("2026-12-01T10:00:00Z") + timedelta(minutes=5 * i, seconds=18)) for i in range(6)}
older.add(epoch(utc("2026-12-01T10:10:00Z")))
shift_device(CASES[-1], older, -120)

# 10. A translated header (names in Spanish, the same places): read by position.
x = Export(header=[SPANISH.get(h, h) for h in HEADER])
p = Pump(x, "NG0000010X", Clock(3600))
sensor_day(p, "2026-12-11T12:00:00Z", 4)
p.wizard("2026-12-11T12:05:00Z", 50)
p.bolus("2026-12-11T12:05:00Z", 5.0, source="BOLUS_WIZARD")
p.write()
case("a translated header, read by position", x, "Europe/Madrid", {"NG0000010X": 3600})

# 11. A clock change and the readings of the minutes before it written after it, on the new clock (the CSV of
#     2026-12-05: …10:22:17, then 11:27:18, 11:32:18… across a change at 10:39:52 -> 11:39:53): forward, then back.
for name, delta, zone, newest in (("forward", 3600, "Asia/Nicosia", 7200), ("back", -3600, "Europe/Madrid", 3600)):
    x = Export()
    at = "2026-12-05T09:39:52Z"
    p = Pump(x, "NG0000011X", Clock(newest, [(at, delta)]))
    p.new_time(at, delta)
    t0 = utc("2026-12-05T08:52:17Z")
    for i in range(24):
        t = t0 + timedelta(minutes=5 * i)
        late = utc(at) - timedelta(minutes=16) < t < utc(at)  # the last three before the change, written at 09:42
        p.sg(t.strftime("%Y-%m-%dT%H:%M:%SZ"), 110 + ((i * i * 7 + i * 3) % 89),
             written="2026-12-05T09:42:17Z" if late else None)
    p.bolus("2026-12-05T09:20:00Z", 2.0, source="MANUAL")
    p.write()
    case(f"the pump's clock set {name} by hand, the readings just before written after it on the new clock", x,
         zone, {"NG0000011X": newest},
         note="rows the new clock wrote for minutes before the change follow its rows without a gap; past them, an "
              "hour set back shows as the times jumping up again")

# 12. Readings that can't line the pump's clock up (a curve that repeats every 3 hours, as the fake's: every 3-hour
#     shift agrees almost as well), the pump on UTC+1, the phone on UTC+2 (Nicosia): the live channel's pump clock
#     places it, never the phone's zone (an hour off: each bolus a second time beside the live one, docs/52 D7 (2)).
#     The same file ending more than 26 h before the live clock's last upload (an older window): the zone, as before.
for name, live_last, expect in (("the live channel's pump clock when the readings can't line it up", "2026-12-12T20:01:20Z", 3600),
                                ("the phone's zone for an export that ends before the live channel's clocks",
                                 "2026-12-14T00:00:00Z", 7200)):
    x = Export()
    p = Pump(x, "NG0000012X", Clock(3600))
    t0 = utc("2026-12-12T12:04:00Z")
    for i in range(96):
        t = t0 + timedelta(minutes=5 * i)
        p.sg(t.strftime("%Y-%m-%dT%H:%M:%SZ"), round(130 + 70 * math.sin(2 * math.pi * epoch(t) / 10800)))
    p.wizard("2026-12-12T14:06:00Z", 55)
    p.bolus("2026-12-12T14:06:00Z", 6.5, source="CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS", lasts_s=40)
    p.write()
    stored = [[epoch(t), v] for t, v in x.readings]
    case(name, x, "Asia/Nicosia", {"NG0000012X": expect}, stored=stored, live=[[3600, epoch(utc(live_last))]],
         note="'live' = the live CareLink channel's pump clocks, oldest first: [pump-local minus UTC (s), the last upload "
              "it held for (epoch s)]; one holds from the one before (the oldest: 26 h before its last upload) on, the "
              "newest also after its last upload")
    if expect != 3600:  # placed on the phone's zone: every row as far off as the zone is from the pump's clock
        e = CASES[-1]["expect"]
        shift_device(CASES[-1], {t for t, _ in e["readings"]} | {t for _, _, t in e["entries"]}, 3600 - expect)

# 13. The pump's own history: automatic insulin dose by dose (an export without the daily totals), pauses, a hold before
#     a low, a fault, a set change (rewind, tubing, cannula; its suspend words), a reservoir seated again (a cannula fill
#     of 0 U), alarms with and without their clearing, the wizard's active insulin where the pump writes it.
x = Export()
p = Pump(x, "NG0000013X", Clock(3600))
sensor_day(p, "2026-12-11T08:00:00Z", 24)
for i in range(6):
    p.bolus("2026-12-11T08:%02d:30Z" % (5 * i), 0.075 + 0.025 * i, source="CLOSED_LOOP_AUTO_BASAL", lasts_s=2)
p.bolus("2026-12-11T08:31:00Z", 0.6, source="CLOSED_LOOP_AUTO_BOLUS", lasts_s=20)
p.wizard("2026-12-11T08:40:00Z", 40, active=1.35)
p.bolus("2026-12-11T08:40:00Z", 4.0, source="BOLUS_WIZARD")
p.stop("2026-12-11T09:00:00Z", "2026-12-11T09:25:00Z", "LOWSG_SUSPEND", "low", resumed="AUTO_RESUME_COMPLETE")
p.part("2026-12-11T09:40:00Z", "insulin", Rewind="Rewind")
p.stop("2026-12-11T09:41:00Z", "2026-12-11T09:46:00Z", "NEW_RESERVOIR_AND_SET", "person")
x.parts.append(("site", utc("2026-12-11T09:41:00Z")))
p.part("2026-12-11T09:43:00Z", None, **{"Prime Type": "Tubing Fill", "Prime Volume Delivered (U)": "9.2"})
p.part("2026-12-11T09:45:30Z", None, **{"Prime Type": "Cannula Fill", "Prime Volume Delivered (U)": "0.3",
                                        "Estimated Reservoir Volume after Fill (U)": "180.0"})
p.stop("2026-12-11T10:50:00Z", "2026-12-11T10:51:00Z", "NOTSEATED_SUSPEND", "person")
p.part("2026-12-11T10:51:00Z", "insulin", **{"Prime Type": "Cannula Fill", "Prime Volume Delivered (U)": "0",
                                             "Estimated Reservoir Volume after Fill (U)": "147.975"})
p.alarm("2026-12-11T11:00:00Z", "INSULIN FLOW BLOCKED", "occlusion", cleared="2026-12-11T11:04:00Z")
p.stop("2026-12-11T11:00:00Z", "2026-12-11T11:05:00Z", "ALARM_SUSPEND", "fault")
p.alarm("2026-12-11T11:20:00Z", "LOW RESERVOIR", "insulin_low")
p.event("2026-12-11T11:30:00Z", Alert="RISE ALERT: vibration")
p.event("2026-12-11T11:31:00Z", **{"User Cleared Alerts": "RISE ALERT"})
p.event("2026-12-11T11:40:00Z", Suspend="USER_SUSPEND")  # still paused at the report's end: not known how long
p.write()
case("the pump's history: every automatic dose, stops, a set change, alarms", x, "Europe/Madrid", {"NG0000013X": 3600},
     note="never an entry and never a quiet: the hub's imported history; a glucose alert is no pump alarm, a stop without "
          "its end is left out")

# Files that aren't CareLink's export: never read as one.
NOT_CARELINK = [
    {"name": "LibreView's Glucose Data", "csv": "Glucose Data,Generated on,11-14-2026 3:00 PM UTC,Generated by,Example Alex\r\n"
     "Device,Serial Number,Device Timestamp,Record Type,Historic Glucose mg/dL,Scan Glucose mg/dL\r\n"},
    {"name": "a spreadsheet that happens to have an Index column", "csv": "Index;Name;Value\r\n1;a;2\r\n"},
]


# ------------------------------------------------------------------ the report API (docs/52 H2): carelink-reports.json

WINDOW_DAYS = 14
POLL_FIRST_MS, POLL_MAX_MS, POLL_LIMIT_MS = 2000, 8000, 90000
FLAGS = ["Adherence", "AssessmentAndProgress", "BolusWizardFoodBolus", "DashBoard", "DataTable", "DeviceSettings",
         "EpisodeSummary", "Logbook", "Overview", "WeeklyReview", "SettingsHistory", "InsulinAssessment"]


def day(s):
    return datetime.strptime(s, "%Y-%m-%d").date()


def windows(first, last):
    """first..last (ISO days) as windows of WINDOW_DAYS days, newest first, each sharing its first day with the next
    one's last (the older window's pump clock is anchored by the readings the newer one stored)."""
    f, end = day(first), day(last)
    out = []
    if f > end:
        return out
    while True:
        start = max(f, end - timedelta(days=WINDOW_DAYS - 1))
        out.append([start.isoformat(), end.isoformat()])
        if start == f:
            return out
        end = start


def poll_waits():
    out, w, total = [], POLL_FIRST_MS, 0
    while total + w <= POLL_LIMIT_MS:
        out.append(w)
        total += w
        w = min(POLL_MAX_MS, w * 3 // 2)
    return out


def report_body(patient, first, last, client_time, totals=True):
    body = {"clientTime": client_time, "dailyDetailReportDays": [], "patientId": patient, "reportFileFormat": "CSV",
            "aggregatedCsvEnabled": totals}
    for f in FLAGS:
        body["reportShow" + f] = False
    body["startDate"], body["endDate"] = first, last
    return body


def synthetic_report(first, last, offset_s, glucose, now, serial="NG0000000X", step_s=300, phase_s=240, changes=()):
    """A synthetic report of the pump-local days first..last (ISO), nothing after `now` (UTC datetime): a reading every
    step_s on the 780G's grid (UTC phase_s past each step) from glucose(epoch s), every 6 h a meal (the wizard's carbs and
    its bolus, 2 min after a grid slot), once a day a manual bolus stopped part way, every 2 h an automatic correction
    (never kept), the daily automatic total (never kept); the pump's clock offset_s from UTC now, set by hand at each
    of `changes` ([UTC ISO, new - old s]: a New Device Time row, the rows before on the clock then). Returns the Export
    (its text(), readings, entries, pump_events). The same schedule as tools/carelink-probe/fake.py's live payload."""
    x = Export()
    p = Pump(x, serial, Clock(offset_s, changes))
    for at, delta in changes:
        if utc(at) <= now:
            p.new_time(at, delta)
    lo = datetime.combine(day(first), datetime.min.time()).replace(tzinfo=timezone.utc) - timedelta(seconds=offset_s)
    hi = datetime.combine(day(last) + timedelta(days=1), datetime.min.time()).replace(tzinfo=timezone.utc) - \
        timedelta(seconds=offset_s)
    hi = min(hi, now)
    t = epoch(lo)
    t += (phase_s - t) % step_s
    iso = lambda e: datetime.fromtimestamp(e, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    while t < epoch(hi):
        p.sg(iso(t), glucose(t))
        k = t // 300
        if k % 72 == 30:
            g = (40, 55, 70, 25)[k // 72 % 4]
            p.wizard(iso(t + 120), g)
            p.bolus(iso(t + 120), 6.5, source="CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS", lasts_s=40)
        if k % 288 == 150:
            p.bolus(iso(t + 150), 4.0, delivered=2.1, cancelled=True, source="MANUAL", lasts_s=90)
        if k % 24 == 7:
            p.bolus(iso(t + 30), 0.6, source="CLOSED_LOOP_AUTO_BOLUS", lasts_s=10, keep=False)
        t += step_s
    d = day(first)
    while d <= day(last):
        p.auto(d.isoformat(), 12.5)
        d += timedelta(days=1)
    p.write()
    return x


def sparse_report(first, last, offset_s, now, serial="NG0000000X"):
    """A small report for the contract: on its first and last days (pump-local), readings at 08:00:18 and 20:00:18, the
    wizard's 30 g and its bolus at 12:00, an automatic correction at 13:00 (never kept); nothing after `now`. A day two
    windows share is in both, as CareLink writes it."""
    x = Export()
    p = Pump(x, serial, Clock(offset_s))

    def at(d, hm):
        t = datetime.combine(day(d), datetime.strptime(hm, "%H:%M:%S").time()) - timedelta(seconds=offset_s)
        t = t.replace(tzinfo=timezone.utc)
        return t.strftime("%Y-%m-%dT%H:%M:%SZ") if t <= now else None

    for d in sorted({first, last}):
        for hm, v in (("08:00:18", 100 + day(d).day), ("20:00:18", 150 + day(d).day)):
            if at(d, hm):
                p.sg(at(d, hm), v)
        if at(d, "12:00:00"):
            p.wizard(at(d, "12:00:00"), 30)
            p.bolus(at(d, "12:00:00"), 3.0, source="BOLUS_WIZARD", lasts_s=30)
        if at(d, "13:00:00"):
            p.bolus(at(d, "13:00:00"), 0.4, source="CLOSED_LOOP_AUTO_BOLUS", keep=False)
    p.write()
    return x


EMPTY_REPORT = Export().text()  # the header block alone: days without data

ZONE = "Africa/Lagos"  # UTC+1 all year: the pump's clock and the phone's zone agree, no summer time in the period
ZONE_OFFSET = 3600
NOW = "2026-12-13T12:00:00Z"
TODAY = "2026-12-13"
PERIOD_FIRST = "2026-09-15"  # today and the 89 days before


CSVS = {"empty": EMPTY_REPORT}  # each window's CSV, by "first..last": shared by the imports


def window_csvs(ws, empty=()):
    """The expected readings and entries of the windows' CSVs, each once (shared days counted once)."""
    readings, entries, events = set(), set(), 0
    for i, (f, l) in enumerate(ws):
        x = sparse_report(f, l, ZONE_OFFSET, utc(NOW))
        CSVS[f + ".." + l] = x.text()
        if i in empty:
            continue
        readings |= {(epoch(t), v) for t, v in x.readings}
        entries |= {(k, a, epoch(t)) for k, a, t in x.entries}
        events += x.pump_events
    return sorted(readings), sorted(entries, key=lambda e: (e[2], e[0])), events


IMPORTS = []


def scenario(name, since=None, until=None, answers=None, done=0, empty=(), expect=None, note="", rng=None):
    """An online import: CareLink's range ({start, end} or an answer), the answers that differ from the happy path
    (per call: a list taken in order, then the happy answer), and what the import ends with."""
    first = max(day(PERIOD_FIRST), day(since)) if since else day(PERIOD_FIRST)
    last = min(day(TODAY), day(until)) if until else day(TODAY)
    ws = windows(first.isoformat(), last.isoformat())
    readings, entries, events = window_csvs(ws, empty)
    asked = ws[done:]
    if rng is None:
        rng = a(200, json.dumps({"start": (since or "2025-06-01") + "T00:00:00.000Z", "end": (until or TODAY) + "T23:59:59.000Z"}))
    e = {"outcome": "done", "windowsAsked": [w for w in asked], "readings": None, "entries": None}
    e.update(expect or {})
    if e["outcome"] == "done" and e["readings"] is None and not done:
        e["readings"], e["entries"] = len(readings), len(entries)
        e["pumpEvents"] = events
    IMPORTS.append({"name": name, "note": note, "range": rng, "windows": ws, "empty": list(empty), "startDone": done,
                    "answers": answers or {}, "expect": {k: v for k, v in e.items() if v is not None}})


def a(code, body="", ctype="application/json", retry=None):
    r = {"code": code, "body": body, "contentType": ctype}
    if retry is not None:
        r["retryAfter"] = retry
    return r


scenario("90 days: 7 windows, newest first, the shared days once",
         note="CareLink's data reaches further back than the period: every window of the 90 days is asked, newest first; "
              "each window shares its first day with the next one's last, whose readings are kept once")
scenario("CareLink's data starts 20 days ago: only those days are asked", since="2026-11-23",
         expect={"since": "2026-11-23"})
scenario("CareLink has nothing in the period: no report asked", since="2025-01-01", until="2026-08-01",
         expect={"outcome": "done", "none": True, "windowsAsked": []})
scenario("no range answer: the whole period is asked", rng=a(404, '{"message":"Not Found"}'),
         note="snapshotTimelinesRange only skips days: its refusal doesn't stop the import")
scenario("a window without data: its header block alone", empty=(2,))
scenario("continued after 3 windows: only the 4 left are asked", done=3,
         expect={"outcome": "done", "windowsAsked": windows(PERIOD_FIRST, TODAY)[3:]})
scenario("401 once: one refresh through the source's session, the same call again",
         answers={"generateReport": [a(401, '{"message":"Unauthorized"}')]}, expect={"refreshes": 1})
scenario("401 after a refresh: refused, the source stays signed in",
         answers={"users/me": [a(401), a(401)]},
         expect={"outcome": "refused", "refreshes": 1, "windowsAsked": [], "signedOut": False})
scenario("the refresh refused: the source is signed out (its own Sign in again)",
         answers={"users/me": [a(401)], "token": [a(403, '{"error":"invalid_grant"}')]},
         expect={"outcome": "signedOut", "refreshes": 1, "windowsAsked": [], "signedOut": True})
scenario("403 on generateReport: refused (the file's steps instead)",
         answers={"generateReport": [a(403, '{"message":"Forbidden"}')] * 2},
         expect={"outcome": "refused", "windowsAsked": [], "refusedKept": True})
scenario("404 on users/me: refused", answers={"users/me": [a(404)]}, expect={"outcome": "refused", "windowsAsked": []})
scenario("400 on generateReport: refused", answers={"generateReport": [a(400, '{"message":"Bad Request"}')] * 2},
         expect={"outcome": "refused", "windowsAsked": []})
scenario("no report with every automatic dose: the daily totals from then on", answers={"generateReport": [a(400, "")]},
         expect={"totalsAfter": 1},
         note="automatic insulin dose by dose is asked first ('aggregatedCsvEnabled' false); CareLink not making that "
              "report (any refusal, a failure, not its export) asks for the daily totals, as its website does, and this "
              "app version asks for nothing else again")
scenario("429 with Retry-After 7, then ok: waits 7 s", answers={"generateReport": [a(429, "", retry=7)]},
         expect={"busyWaitsMs": [7000]})
scenario("503 without Retry-After, four times: three waits of 30 s, then unavailable",
         answers={"users/me": [a(503)] * 4}, expect={"outcome": "unavailable", "busyWaitsMs": [30000] * 3, "windowsAsked": []})
scenario("503 asking 600 s: each wait capped at 120 s",
         answers={"users/me": [a(503, retry=600)] * 2}, expect={"busyWaitsMs": [120000] * 2})
scenario("500: unavailable at once", answers={"generateReport": [a(500)] * 2},
         expect={"outcome": "unavailable", "windowsAsked": []})
scenario("a maintenance page (200, text/html): unavailable",
         answers={"users/me": [a(200, "<!DOCTYPE html><html><body>Maintenance</body></html>", "text/html")]},
         expect={"outcome": "unavailable", "windowsAsked": []})
scenario("reportStatus FAILED: too slow", answers={"reportStatus": [a(200, '{"status":"FAILED"}')] * 2},
         expect={"outcome": "tooSlow", "windowsAsked": []})
scenario("reportStatus never READY: too slow after 90 s",
         answers={"reportStatus": [a(200, '{"status":"NOT_READY"}')] * (2 * (len(poll_waits()) + 1))},
         expect={"outcome": "tooSlow", "windowsAsked": [], "statusAsks": 2 * (len(poll_waits()) + 1)})
scenario("reportCsv isn't CareLink's export: refused",
         answers={"reportCsv": [a(200, "Date,Value\r\n2026-12-01,5\r\n", "text/csv")] * 2}, expect={"outcome": "refused", "windowsAsked": []})


def reports_contract():
    examples = {
        "users/me": a(200, json.dumps({"id": "SYNTHETIC-patient-1", "accountId": 99, "role": "PATIENT_OUS",
                                       "firstName": "Alex", "lastName": "Example"})),
        "snapshotTimelinesRange": a(200, json.dumps({"start": "2025-06-01T00:00:00.000Z", "end": TODAY + "T23:59:59.000Z"})),
        "generateReport": a(200, json.dumps({"uuid": "SYNTHETIC-report-1"})),
        "reportStatus": [a(200, '{"status":"NOT_READY"}'), a(200, '{"status":"READY"}')],
        "reportCsv": {"code": 200, "contentType": "application/csv", "body": "the window's CSV (no BOM, ';', CRLF)"},
    }
    return {
        "_about": [
            "Import history's online CareLink import (docs/52 H2): CareLink's report API on the account's CareLink host",
            "(baseUrlCareLink's origin), asked with the MiniMed source's access token (Authorization: Bearer; never a",
            "sign-in of its own; a 401 refreshes once through the source's session). 'calls': each call, its method, path",
            "and an example answer (the shapes measured on 2026-12-13, X1). 'body': generateReport's body. 'windows': a",
            "period as 14-day windows newest first, each sharing its first day with the next one's last. 'range':",
            "snapshotTimelinesRange's start / end as days (ISO date-time: its date; epoch ms: the UTC date). 'status':",
            "reportStatus's word. 'pollWaitsMs': the waits between reportStatus asks (90 s in all). 'answers': what an",
            "answer means. 'imports': whole imports against a fake CareLink (zone and pump clock UTC+1, now", NOW + ",",
            "the patient id of 'calls'): 'range' = snapshotTimelinesRange's answer; 'answers' = per call, the answers",
            "given first, in order (then the happy one: users/me, generateReport → {uuid}, reportStatus READY, the",
            "window's CSV from 'csv' by 'first..last', or 'csv.empty' for the windows in 'empty'; 'token' = the",
            "refresh); 'startDone' = windows already done; 'expect': 'outcome' (done,",
            "refused, signedOut, unavailable, tooSlow), the windows whose CSV was asked, readings and entries added,",
            "pump events, refreshes, busy waits (ms), whether the source ends signed out. Synthetic data only.",
            "Generated by generate.py (python3 -I); edit the generator, never this file.",
        ],
        "calls": {
            "users/me": {"method": "GET", "path": "/patient/users/me", "patientId": "id", "example": examples["users/me"]},
            "snapshotTimelinesRange": {"method": "GET", "path": "/patient/reports/snapshotTimelinesRange",
                                       "example": examples["snapshotTimelinesRange"]},
            "generateReport": {"method": "POST", "path": "/patient/reports/generateReport", "example": examples["generateReport"]},
            "reportStatus": {"method": "GET", "path": "/patient/reports/reportStatus?uuid=<uuid>",
                             "example": examples["reportStatus"]},
            "reportCsv": {"method": "GET", "path": "/patient/reports/reportCsv?uuid=<uuid>&dMInFileName=false",
                          "example": examples["reportCsv"]},
        },
        "body": {"patientId": "SYNTHETIC-patient-1", "window": ["2026-11-30", TODAY], "clientTime": "2026-12-13T13:00:00+01:00",
                 "expect": report_body("SYNTHETIC-patient-1", "2026-11-30", TODAY, "2026-12-13T13:00+01:00"),
                 "expectEveryDose": report_body("SYNTHETIC-patient-1", "2026-11-30", TODAY, "2026-12-13T13:00+01:00", False)},
        "windows": [
            {"first": PERIOD_FIRST, "last": TODAY, "expect": windows(PERIOD_FIRST, TODAY)},
            {"first": "2026-11-23", "last": TODAY, "expect": windows("2026-11-23", TODAY)},
            {"first": TODAY, "last": TODAY, "expect": windows(TODAY, TODAY)},
            {"first": "2026-12-01", "last": "2026-11-30", "expect": []},
        ],
        "range": [
            {"body": '{"start":"2026-10-02T00:00:00.000Z","end":"2026-12-13T09:55:00.000Z"}', "expect": ["2026-10-02", TODAY]},
            {"body": '{"start":"2026-10-02","end":"2026-12-13"}', "expect": ["2026-10-02", TODAY]},
            {"body": '{"start":1791072000000,"end":1797163200000}', "expect": ["2026-10-04", TODAY]},
            {"body": '{"start":null}', "expect": [None, None]},
            {"body": "[]", "expect": [None, None]},
        ],
        "status": [
            {"body": '{"status":"READY"}', "expect": "ready"},
            {"body": '{"status":"ready"}', "expect": "ready"},
            {"body": '{"status":"NOT_READY"}', "expect": "waiting"},
            {"body": '{"status":"IN_PROGRESS"}', "expect": "waiting"},
            {"body": '{"status":"FAILED"}', "expect": "failed"},
            {"body": '{"status":"ERROR"}', "expect": "failed"},
            {"body": "{}", "expect": "waiting"},
        ],
        "pollWaitsMs": poll_waits(),
        "answers": [
            dict(a(200, '{"id":"x"}'), json=True, expect="ok"),
            dict(a(200, "Index;Date", "application/csv"), json=False, expect="ok"),
            dict(a(200, "<!DOCTYPE html><html>Maintenance</html>", "text/html"), json=True, expect="down"),
            dict(a(200, "<!DOCTYPE html><html>Maintenance</html>", "text/html"), json=False, expect="down"),
            dict(a(200, "not json", "application/json"), json=True, expect="refused"),
            dict(a(401), json=True, expect="expired"),
            dict(a(400), json=True, expect="refused"),
            dict(a(403), json=True, expect="refused"),
            dict(a(404), json=True, expect="refused"),
            dict(a(429, retry=7), json=True, expect="busy"),
            dict(a(503), json=True, expect="busy"),
            dict(a(500), json=True, expect="down"),
            dict(a(502), json=False, expect="down"),
        ],
        "imports": IMPORTS,
        "csv": CSVS,
        "clockChange": clock_change(),
    }


def clock_change():
    """docs/51 'Clocks' (#299 field report): the pump set back an hour by hand at 13:30 UTC; a fresh sign-in at 18:00 left
    out what came before 14:29 (the live answer on two clocks). The fill asks for today; the report (pump-local, its
    New Device Time row) is placed by the live readings stored after 14:29, never by the phone's zone. 'lagging' = the
    same report while CareLink's history reached only 12:00 (before the change): nothing to line up with, left out."""
    now = datetime(2026, 12, 13, 18, 0, tzinfo=timezone.utc)
    change = "2026-12-13T13:30:00Z"
    glucose = lambda t: 60 + ((t // 300) ** 2 * 7 + (t // 300) * 13) % 280  # never the same run twice
    full = synthetic_report("2026-12-13", "2026-12-13", 3600, glucose, now, changes=[(change, -3600)])
    lag = synthetic_report("2026-12-13", "2026-12-13", 3600, glucose, datetime(2026, 12, 13, 12, 0, tzinfo=timezone.utc),
                           changes=[(change, -3600)])
    return {
        "_about": clock_change.__doc__.split("\n"),
        "now": "2026-12-13T18:00:00Z", "zone": "Europe/Rome", "leftOut": "2026-12-13T14:29:00Z",
        "window": "2026-12-13..2026-12-13",
        "csv": full.text().removeprefix("\ufeff"), "lagging": lag.text().removeprefix("\ufeff"),
        "readings": [[epoch(t), v] for t, v in full.readings],
    }


def main():
    out = {
        "_about": [
            "CareLink's Data export (CSV) → what Import history keeps (docs/52 D5, D7, 'What maps to what'). Each case:",
            "'csv' = a synthetic export (Example;Alex, made-up serials; the measured layout and its variants);",
            "'zone' = the phone's zone; 'stored' = readings already on the phone ([epoch s, mg/dL], any source);",
            "'live' = the live channel's pump clocks, oldest first ([pump-local minus UTC s, the last upload it held",
            "for, epoch s]; each holds from the one before on, the oldest from 26 h before its last upload, the newest",
            "also after it);",
            "'expect': 'offsets' = each device's anchor (pump-local minus UTC, s: the offset most of its last day's",
            "readings agree on with the same value stored within 2 min, else the live CareLink channel's pump clock",
            "that holds at its newest row ('live', below), else the phone's zone at its newest row), then",
            "'readings' [epoch s, mg/dL] (mmol/L x 18.0182, rounded) and 'entries' [kind, amount, epoch s] (a bolus at",
            "its programmed row's time with the delivered dose, summed over a dual wave's parts; the wizard's carbs in",
            "grams), 'pumpEvents' = Pump and Aggregated rows nothing was kept from (the day's automatic total, unknown",
            "sources, basal, glucose alerts, meter BGs, clock changes…), 'skipped' = Sensor rows that are no reading,",
            "'pump' = the pump's own history for the hub: doses [epoch s, units, correction], stops [from, to, why],",
            "modes [kind, from, to], parts [kind, at], alarms [kind, at, cleared], iob [at, units] (the wizard's own",
            "number), boluses [at, delivered, programmed, [slow part's units, minutes] | null, ended].",
            "Manual sources (an allow-list): BOLUS_WIZARD, MANUAL, CLOSED_LOOP_FOOD_BOLUS, CLOSED_LOOP_BG_CORRECTION,",
            "CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS. 'notCareLink': files never read as CareLink's export.",
            "Generated by generate.py (python3 -I); edit the generator, never this file.",
        ],
        "manualSources": ["BOLUS_WIZARD", "MANUAL", "CLOSED_LOOP_FOOD_BOLUS", "CLOSED_LOOP_BG_CORRECTION",
                          "CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS"],
        "cases": CASES,
        "notCareLink": NOT_CARELINK,
    }
    with open(os.path.join(HERE, "carelink-csv.json"), "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=1)
        f.write("\n")
    with open(os.path.join(HERE, "carelink-reports.json"), "w", encoding="utf-8") as f:
        json.dump(reports_contract(), f, ensure_ascii=False, indent=1)
        f.write("\n")


if __name__ == "__main__":
    main()
