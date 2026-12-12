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

    def sg(self, t, mgdl, mmol=None):
        x = self.x
        if x.mmol:
            cell = x.num(float(mmol), 1)
            kept = math.floor(float(mmol) * MGDL_PER_MMOL + 0.5)
        else:
            cell = str(mgdl)
            kept = mgdl
        self.sensor.append((self.at(t), {"Sensor Glucose (mg/dL)": cell}, utc(t)))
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
        self.pump.append((end, done, utc(t) + timedelta(seconds=lasts_s)))
        if keep and delivered > 0:
            x.entries.append(("RapidInsulin", round(delivered, 3), utc(t)))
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
                                              "Bolus Volume Delivered (U)": x.num(amount)}), done))
        x.entries.append(("RapidInsulin", round(normal + square, 3), utc(t)))

    def cancelled_alone(self, t):
        """CareLink's lone cancellation row (a Bolus Number, a reason, no volume): a pump event."""
        self.pump.append((self.at(t), {"Bolus Number": str(self.next()), "Bolus Cancellation Reason": "User Request"}, utc(t)))
        self.x.pump_events += 1

    def wizard(self, t, carbs, status="Delivered", unit="grams"):
        x = self.x
        self.pump.append((self.at(t), {"BWZ Carb Input (grams)": x.num(carbs, 2), "BWZ Status": status,
                                       "BWZ Estimate (U)": x.num(1.5, 1)}, utc(t)))
        if status == "Delivered" and carbs > 0 and unit == "grams":
            x.entries.append(("Carbs", round(carbs), utc(t)))
        else:
            x.pump_events += 1

    def event(self, t, **cells):
        """Any other pump row (basal, suspend, alert, prime, a meter BG): a pump event."""
        self.pump.append((self.at(t), {k.replace("_", " "): v for k, v in cells.items()}, utc(t)))
        self.x.pump_events += 1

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
    }


def sensor_day(p, start, n, first=110, step=5):
    """n readings every 5 min from start (true UTC), at :18 past like the 780G writes them; values that don't repeat
    in a pattern (a real day's don't), so no other clock offset lines them up."""
    t0 = utc(start)
    for i in range(n):
        t = t0 + timedelta(minutes=5 * i, seconds=18)
        p.sg(t.strftime("%Y-%m-%dT%H:%M:%SZ"), first + ((i * i * 7 + i * step) % 89))


CASES = []


def case(name, x, zone, offsets, stored=None, note=""):
    CASES.append({
        "name": name,
        "note": note,
        "zone": zone,
        "stored": stored or [],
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
p.event("2026-12-11T09:10:00Z", Suspend="USER_SUSPEND")
p.event("2026-12-11T09:30:00Z", Suspend="NORMAL_PUMPING")
p.event("2026-12-11T09:31:00Z", Alert="ALERT ON LOW: vibration")
p.event("2026-12-11T09:32:00Z", **{"BG Source": "USER_ACCEPTED_REMOTE_BG", "BG Reading (mg/dL)": "98"})
p.event("2026-12-11T09:33:00Z", Rewind="Rewind")
p.event("2026-12-11T09:34:00Z", **{"Prime Type": "Tubing Fill", "Prime Volume Delivered (U)": "8.0"})
p.auto("2026-12-11", 14.25)
p.auto("2026-12-10", 12.9)
p.write()
case("the measured layout: BOM, ';', CRLF, header block, three sections, newest first", x, "Europe/Madrid",
     {"NG0000000X": 3600},
     note="a manual bolus pair kept at its programmed row's time with the delivered dose, the wizard's carbs, a correction; "
          "the lone cancellation row, basal, suspend, alert, meter BG, rewind, prime and the aggregated automatic insulin "
          "are pump events; the sensor exception and the marker are skipped")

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
     note="an allow-list of manual sources: CLOSED_LOOP_AUTO_*, an unknown source and a bolus with nothing delivered are "
          "pump events, never guessed")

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

# Files that aren't CareLink's export: never read as one.
NOT_CARELINK = [
    {"name": "LibreView's Glucose Data", "csv": "Glucose Data,Generated on,11-14-2026 3:00 PM UTC,Generated by,Example Alex\r\n"
     "Device,Serial Number,Device Timestamp,Record Type,Historic Glucose mg/dL,Scan Glucose mg/dL\r\n"},
    {"name": "a spreadsheet that happens to have an Index column", "csv": "Index;Name;Value\r\n1;a;2\r\n"},
]


def main():
    out = {
        "_about": [
            "CareLink's Data export (CSV) → what Import history keeps (docs/52 D5, D7, 'What maps to what'). Each case:",
            "'csv' = a synthetic export (Example;Alex, made-up serials; the measured layout and its variants);",
            "'zone' = the phone's zone; 'stored' = readings already on the phone ([epoch s, mg/dL], any source);",
            "'expect': 'offsets' = each device's anchor (pump-local minus UTC, s: the offset most of its last day's",
            "readings agree on with the same value stored within 2 min, else the phone's zone at its newest row), then",
            "'readings' [epoch s, mg/dL] (mmol/L x 18.0182, rounded) and 'entries' [kind, amount, epoch s] (a bolus at",
            "its programmed row's time with the delivered dose, summed over a dual wave's parts; the wizard's carbs in",
            "grams), 'pumpEvents' = Pump and Aggregated rows nothing was kept from (automatic insulin, unknown sources,",
            "basal, suspend, alerts, meter BGs, clock changes…), 'skipped' = Sensor rows that are no reading.",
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


if __name__ == "__main__":
    main()
