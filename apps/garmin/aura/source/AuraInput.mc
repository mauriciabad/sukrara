// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Lang;

// THE INPUT MODEL: everything the face draws from, one object, the port of aura.js opt(cfg) (SPEC.md §3). The layout
// (AuraModel) is a pure function of it, so the unit tests and the debug case loader fill it from cases.json and the
// face fills it from the watch, the settings and THE SEAM (AuraData.current(), what Sukrara on the phone sent).
// Defaults are the reference's (every case starts from them). Times the face counts itself are absolute (epoch s):
// the face computes the age, the time left and the time since at every draw (ground rule 1, SPEC.md §3).
class AuraInput {
    // --- the reading (Sukrara decides; AuraData) ---
    var glucose as Float = 112.0; // mg/dL; < 40 = LO, > 400 = HI
    var rate as Float? = 0.4; // mg/dL/min, Sukrara's trend; null = no trend
    var trend as Boolean = true; // false = no trend even with a rate
    var doubled as Boolean? = null; // Sukrara's doubled arrow (TrendAngle.isDouble); null = |rate| >= 3 (the reference)
    var age as Float = 0.5; // minutes since the reading: now - its time, never negative (a reading ahead is fresh)
    var old as Boolean = false; // struck through: Sukrara decides when (up to 8 min with a source every 5 min)
    var history as Array? = null; // the readings before this one, 5 min apart, oldest first (null = a gap)
    var spark as Array? = null; // the sparkline's series, current last (null: history + the reading)
    var sensor as String = "ok"; // ok, warmup, almost, ending, endedSending, ended, none (nothing paired)
    var status as String = "auto"; // auto, quiet (held after a treatment), muted
    var left as Float? = 25.0; // minutes left of a quiet / mute; null = no end
    var lastItems as Array = [["rapid", 2]] as Array; // the last treatment: [kind (rapid, long, carbs), amount]
    var lastAgo as Float = 80.0; // minutes since it
    var iob as String? = null; // the pump's active insulin as the card writes it ("2.4"); null = no pump (or none sent)
    var iobOld as Boolean = false; // its data is old: dimmed
    var warm as Float = 0.45; // warm-up done, 0..1
    var readyMin as Float? = null; // minutes until the sensor is ready (null: (1 - warm) h, the reference's fake)
    var sensorLeft as Float? = null; // hours left of the sensor's life (null: the reference's, 5 when ending, else 225.6)
    var sensorLife as Float = 15.0; // the sensor's whole life, days (its start to its end)
    var sensorDates as Boolean = true; // false: the phone sent no dates (the sensor rail says --)
    var unit as String = "mgdl"; // mgdl, mmol
    var limits as Array = [55, 70, 140, 180, 250, 300] as Array; // very low, low, very good, high, very high, extreme

    // --- the watch ---
    var now as Number = 0; // epoch s (the clock)
    var utc as Boolean = false; // true: show now in UTC (the tests' fixed clock), false: the watch's zone
    var is24 as Boolean = true;
    var lang as String = "en"; // en, es
    var battery as Float = 8.6; // days left
    var batteryPct as Number? = null; // null = days x 10 (the reference)
    var mode as String = "awake"; // awake, aod, night
    var privacy as String = "open"; // open, private, revealed (held)
    var reveal as Float = 0.6; // revealed: the fraction of the 5 s left
    var phone as Boolean = true; // the phone in reach
    var update as String = "none"; // which app to update (the payload's version rule, SPEC.md §6.6b): none, phone, face
    // the fields' values by field key (SPEC.md §6.10, aura.js fieldData()), the shown fields' only; a key missing or
    // null = the watch hasn't it (the field says --). In the watch's unit: the weather {"t", "sky"}, a day's high and
    // low {"hi", "lo", "sky"}, times of day in minutes after midnight, durations in minutes, race times and paces in
    // seconds, distances in km or mi, the pressure in hPa. Today's time in range (Sukrara's) is "tir".
    var vals as Dictionary = {} as Dictionary;
    var statute as Boolean = false; // the watch's units: ft, mi
    var tz2Label as String = "NYC"; // the second zone's city

    // --- the face's settings (SPEC.md §11, SettingsSpec) ---
    var dial as String = "grain"; // grain, black, map, contours, waterline, lasers, glow
    var halo as String = "outline"; // outline, box, none
    var trendStyle as String = "spark"; // arrow, spark
    var seconds as Boolean = true;
    var rangeColour as Boolean = true;
    var topField as String = "steps";
    var topField2 as String = "none";
    var fields as Array = ["tir", "treatment"] as Array;
    var battLabel as String = "days"; // days, percent, both
    var sideL as String = "battery"; // the side elements: battery, sensor, level (the glucose rail), none
    var sideR as String = "level";

    function initialize() {}
}
