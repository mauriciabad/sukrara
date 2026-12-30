// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;
import Toybox.Time.Gregorian;
import Toybox.Timer;
import Toybox.WatchUi;

// THE DEBUG CASE LOADER (SPEC.md §10): the face showing every case of contracts/watchface/aura/cases.json in turn, at least
// 6 s each, the reference's fixed clock (Mon 16 Nov 2026, UTC), and printing each case's layout once (AuraDump) for
// apps/garmin/aura/tools/garmin_test.py. Only in the 'cases' build (cases.jungle, manifest-cases.xml): the release face
// never has it, and every symbol here is (:debug), so a release build of these files strips it too.
(:debug)
module AuraCases {
    const PERIOD_MS = 6000;

    // a case's input model: the reference's defaults, then the case's cfg (SPEC.md §3)
    function input(i as Number) as AuraInput {
        var c = WatchUi.loadResource(AuraCaseTable.res(i)) as Dictionary;
        var cfg = c["cfg"] as Dictionary;
        var inp = new AuraInput();
        inp.utc = true;
        inp.is24 = true;
        var t = str(cfg, "time", "10:09:36");
        if (t.equals("live")) {
            inp.now = Time.now().value();
        } else {
            var h = t.substring(0, t.find(":")).toNumber();
            var rest = t.substring(t.find(":") + 1, t.length());
            var m = rest.substring(0, 2).toNumber();
            var s = rest.substring(3, 5).toNumber();
            inp.now = Gregorian.moment({:year => 2026, :month => 11, :day => 16, :hour => h, :minute => m, :second => s}).value();
        }
        if (cfg.hasKey("glucose")) { inp.glucose = num(cfg["glucose"]); }
        if (cfg.hasKey("rate")) { inp.rate = cfg["rate"] == null ? null : num(cfg["rate"]); }
        if (cfg.hasKey("trend")) { inp.trend = cfg["trend"] as Boolean; }
        if (cfg.hasKey("age")) { inp.age = num(cfg["age"]); }
        inp.old = cfg.hasKey("old") ? cfg["old"] as Boolean : inp.age > 5;
        if (cfg.hasKey("history")) { inp.history = cfg["history"] as Array; }
        if (cfg.hasKey("spark")) { inp.spark = cfg["spark"] as Array; }
        inp.sensor = str(cfg, "sensor", inp.sensor);
        inp.status = str(cfg, "status", inp.status);
        if (cfg.hasKey("left")) { inp.left = cfg["left"] instanceof String ? null : num(cfg["left"]); }
        inp.mode = str(cfg, "mode", inp.mode);
        inp.privacy = str(cfg, "privacy", inp.privacy);
        inp.update = str(cfg, "update", inp.update);
        if (cfg.hasKey("reveal")) { inp.reveal = num(cfg["reveal"]); }
        inp.unit = str(cfg, "unit", inp.unit);
        inp.lang = str(cfg, "lang", inp.lang);
        if (cfg.hasKey("battery")) { inp.battery = num(cfg["battery"]); }
        if (cfg.hasKey("batteryPct")) { inp.batteryPct = num(cfg["batteryPct"]).toNumber(); }
        inp.battLabel = str(cfg, "battLabel", inp.battLabel);
        if (cfg.hasKey("rangeColour")) { inp.rangeColour = cfg["rangeColour"] as Boolean; }
        if (cfg.hasKey("seconds")) { inp.seconds = cfg["seconds"] as Boolean; }
        inp.halo = str(cfg, "halo", inp.halo);
        inp.topField = str(cfg, "topField", inp.topField);
        inp.topField2 = str(cfg, "topField2", inp.topField2);
        if (cfg.hasKey("fields")) { inp.fields = cfg["fields"] as Array; }
        // the fields' values: the reference's fixed ones (aura.js fieldData()), steps and time in range, the case's vals
        inp.vals = fieldData(inp.lang);
        if (cfg.hasKey("steps")) { inp.vals["steps"] = num(cfg["steps"]).toNumber(); }
        if (cfg.hasKey("tir")) { inp.vals["tir"] = cfg["tir"] == null ? null : num(cfg["tir"]).toNumber(); }
        if (cfg.hasKey("vals")) {
            var v = cfg["vals"] as Dictionary;
            var ks = v.keys();
            for (var n = 0; n < ks.size(); n++) {
                inp.vals[ks[n]] = v[ks[n]];
            }
        }
        if (cfg.hasKey("statute")) { inp.statute = cfg["statute"] as Boolean; }
        inp.tz2Label = str(cfg, "tz2Label", inp.tz2Label);
        if (cfg.hasKey("last")) {
            var last = cfg["last"] as Dictionary;
            var items = last["items"] as Array;
            inp.lastItems = [];
            for (var n = 0; n < items.size(); n++) {
                var it = items[n] as Dictionary;
                inp.lastItems.add([it["k"], it["a"]]);
            }
            if (last.hasKey("ago")) { inp.lastAgo = num(last["ago"]); }
        } else {
            inp.lastItems = [[str(cfg, "lastKind", "rapid"), cfg.hasKey("lastAmount") ? cfg["lastAmount"] : 2]];
            if (cfg.hasKey("lastAgo")) { inp.lastAgo = num(cfg["lastAgo"]); }
        }
        if (cfg.hasKey("pump")) {
            var pump = cfg["pump"] as Dictionary;
            inp.iob = pump["iob"] as String?;
            inp.iobOld = pump["old"] == true;
        }
        if (cfg.hasKey("limits")) { inp.limits = cfg["limits"] as Array; }
        if (cfg.hasKey("phone")) { inp.phone = cfg["phone"] as Boolean; }
        inp.dial = dial(str(cfg, "dial", "halftone"));
        inp.trendStyle = str(cfg, "trendStyle", inp.trendStyle);
        if (cfg.hasKey("warm")) { inp.warm = num(cfg["warm"]); }
        if (cfg.hasKey("sensorLeft")) { inp.sensorLeft = num(cfg["sensorLeft"]); }
        if (cfg.hasKey("sensorLife")) { inp.sensorLife = num(cfg["sensorLife"]); }
        if (cfg.hasKey("sensorDates")) { inp.sensorDates = cfg["sensorDates"] as Boolean; }
        inp.sideL = str(cfg, "sideL", inp.sideL);
        inp.sideR = str(cfg, "sideR", inp.sideR);
        return inp;
    }

    // aura.js fieldData(): the fields' values in the reference
    function fieldData(lang as String) as Dictionary {
        return {
            "steps" => 6420, "tir" => 82, "floors" => 8, "calories" => 1840, "intensity" => 95, "pushes" => 3120,
            "heart" => 64, "bodyBattery" => 62, "stress" => 28, "spo2" => 97, "respiration" => 14, "sleep" => 84,
            "recovery" => 1080, "weather" => {"t" => 14, "sky" => "sun"}, "temperature" => 21,
            "highLow" => {"hi" => 18, "lo" => 9}, "forecast1" => {"hi" => 19, "lo" => 10, "sky" => "cloudSun"},
            "forecast2" => {"hi" => 16, "lo" => 9, "sky" => "rain"}, "forecast3" => {"hi" => 12, "lo" => 6, "sky" => "cloud"},
            "sunrise" => 7 * 60 + 51, "sunset" => 17 * 60 + 42, "pressure" => 1013, "altitude" => 1240,
            "tz2" => 4 * 60 + 9, "events" => "14:30", "solar" => 40, "notifications" => 3,
            "training" => lang.equals("es") ? "Productivo" : "Productive", "vo2Run" => 52, "vo2Bike" => 48,
            "runWeek" => 24.6, "bikeWeek" => 142.3, "race5k" => 1361, "race10k" => 2850, "raceHalf" => 6312,
            "raceMarathon" => 13265, "pace5k" => 272, "pace10k" => 285, "paceHalf" => 299, "paceMarathon" => 315,
            "golf" => "84(+12)",
        };
    }

    function id(i as Number) as String {
        return (WatchUi.loadResource(AuraCaseTable.res(i)) as Dictionary)["id"] as String;
    }

    function filter(i as Number) as String {
        var cfg = (WatchUi.loadResource(AuraCaseTable.res(i)) as Dictionary)["cfg"] as Dictionary;
        return str(cfg, "filter", "none");
    }

    // the reference's dial names → the setting's (SPEC.md §11)
    function dial(d as String) as String {
        return d.equals("halftone") ? "grain" : d.equals("topo") ? "contours" : d.equals("water") ? "waterline" : d.equals("laser") ? "lasers" : d;
    }

    function num(v) as Float {
        return v instanceof String ? (v as String).toFloat() : (v as Numeric).toFloat();
    }

    function str(cfg as Dictionary, k as String, d as String) as String {
        return cfg.hasKey(k) && cfg[k] != null ? cfg[k].toString() : d;
    }
}

(:debug)
class AuraCasesApp extends AuraApp {
    function initialize() {
        AuraApp.initialize();
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        return [new AuraCasesView()];
    }
}

(:debug)
class AuraCasesView extends AuraView {
    var shown as Number = -1;
    var timed as Number = -1;
    var start as Number = 0;
    var step as Number = 0;
    var pendingDump as AuraModel? = null;
    var readyAt as Number = 0;
    var combo as Number = 0;
    var comboBad as Number = 0;
    var timer as Timer.Timer? = null;
    var frames as Timer.Timer? = null;

    function combos() as Void {
        comboBad += AuraCombos.run(combo, combo + 3);
        combo += 3;
        if (combo >= AuraCombos.count()) {
            timer.stop();
            System.println("COMBOS|" + AuraCombos.count() + "|" + comboBad);
        }
    }

    function initialize() {
        AuraView.initialize();
        start = System.getTimer();
        // a watch-app (a face's 128 KB can't hold the face and this loader's layout dump): its frames come from a
        // timer, 1 Hz like an awake face
        frames = new Timer.Timer();
        frames.start(method(:frame), 1000, true);
    }

    function frame() as Void {
        // A heavy dial's final paint and hundreds of diagnostic prints in the same callback
        // trip the watchdog. Dump that exact frame on the next tick, then signal the camera.
        var model = pendingDump;
        if (model != null) {
            var id = AuraCases.id(shown);
            AuraDump.dump(id, model);
            System.println("CASE " + shown + " " + id + " " + AuraCases.filter(shown));
            pendingDump = null;
            readyAt = System.getTimer();
        }
        WatchUi.requestUpdate();
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        // Some laser dials take more than six frames to paint. Give the harness time to
        // capture two matching screenshots after CASE, regardless of how late it arrived.
        var now = System.getTimer();
        if (now - start >= AuraCases.PERIOD_MS &&
            (step == 0 || (shown >= 0 && pendingDump == null && now - readyAt >= 3000))) {
            step++;
            start = now;
            shown = -1;
            timed = -1;
        }
        if (step == 0) {
            // the calibration frame: four 2 x 2 white squares at known pixels (tools/simshot.py finds the screen with them)
            dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
            dc.clear();
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(100, 100, 2, 2);
            dc.fillRectangle(288, 100, 2, 2);
            dc.fillRectangle(100, 288, 2, 2);
            dc.fillRectangle(288, 288, 2, 2);
            if (shown != -2) {
                shown = -2;
                System.println("CAL");
            }
            return;
        }
        if (AuraCaseTable.COMBOS && step > AuraCaseTable.COUNT && combo < AuraCombos.count()) {
            // after the cases: the battery label against every row (AuraCombos), a few per timer tick (the watchdog
            // allows only a handful of layouts per call)
            dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
            dc.clear();
            if (timer == null) {
                timer = new Timer.Timer();
                timer.start(method(:combos), 50, true);
            }
            return;
        }
        var i = (step - 1) % AuraCaseTable.COUNT;
        var t0 = System.getTimer();
        var m = new AuraModel(AuraCases.input(i));
        var t1 = System.getTimer();
        AuraDraw.draw(dc, m, 0, 0);
        var t2 = System.getTimer();
        // the cost of a frame (SPEC.md §13): the layout and the paint in ms (the frames of a case that paint the dial's
        // cache, then one that copies it) and the memory in use (bytes, of the total)
        if (i != shown || timed != i) {
            if (i == shown) {
                timed = i;
            }
            var st = System.getSystemStats();
            System.println("PERF|" + AuraCases.id(i) + "|" + (i != shown ? "first" : "next") + "|" + (t1 - t0) + "|" +
                (t2 - t1) + "|" + st.usedMemory + "|" + st.totalMemory);
        }
        if (i != shown && !AuraDials.painting()) {
            shown = i;
            pendingDump = m;
        }
    }
}