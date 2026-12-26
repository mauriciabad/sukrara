// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Lang;
import Toybox.Math;
import Toybox.Time.Gregorian;

// THE LAYOUT: every value of the face as a pure function of the input model (AuraInput), the port of aura.js
// renderVals() (SPEC.md §3–§6). Coordinates: the screen's centre is (0, 0), y down; angles clockwise from 12 o'clock.
// AuraDraw draws it; the tests compare it with contracts/watchface/aura/expect.json (SPEC.md §10). The dials' drawing,
// the halo and the seconds sweep are face-aura's: only their inputs (info) are here.
class AuraModel {
    var inp as AuraInput;
    var pal as Dictionary;
    var lang as String;
    var aod as Boolean;
    var night as Boolean;
    var awake as Boolean;

    // the reading: Sukrara's decisions
    var fr as String = "fresh";
    var hasValue as Boolean = false;
    var struck as Boolean = false;
    var current as Boolean = false;
    var lo as Boolean = false;
    var hi as Boolean = false;
    var bk as String = "tight";
    var ck as String = "tight";
    var out as Boolean = false;
    var lowSide as Boolean = false;
    var trendOn as Boolean = false;
    var doubled as Boolean = false;
    var readTxt as String = "";
    var pill as Array? = null; // [kind, text, tonal, icon]
    var needed as Boolean = false;
    var valueOn as Boolean = false;
    var timeOn as Boolean = false;
    var pillOn as Boolean = false;
    var topRow as Boolean = true;
    var topOn as Boolean = true;
    var msgKind as String? = null; // warm, ended, none, gap
    var chipKind as String? = null; // pill, age, update
    var upd as String? = null; // which app to update (SPEC.md §6.6b): phone, face; null = none
    var updT1 as String = "";
    var updT2 as String = "";
    var spark as Boolean = false;

    // the rows (SPEC.md §4)
    var T as Number = 68;
    var V as Number = 60;
    var TF as Number = 26;
    var roomy as Boolean = true;
    var cap2 as Number = 40;
    var chipH as Number = 0;
    var tfBase as Float = 0.0;
    var tTop as Float = 0.0;
    var tBase as Float = 0.0;
    var vTop as Float = 0.0;
    var vBase as Float = 0.0;
    var chipC as Float = 0.0;

    // the time
    var tStr as String = "";
    var tFs as Float = 0.0;
    var tW as Float = 0.0;
    var txs as Array = [] as Array; // each glyph's centre x

    // the value
    var vStr as String = "";
    var vFs as Float = 0.0;
    var vW as Float = 0.0;
    var vxs as Array = [] as Array; // each glyph's centre x
    var gap as Float = 0.0;
    var box as Float = 0.0;
    var total as Float = 0.0;
    var x0 as Float = 0.0;
    var vFill as Number = 0;
    var inverted as Boolean = false;
    var blkCol as Number = 0; // the very-low block: very low; always-on at 35 % (SPEC.md §8)
    var ax as Float = 0.0;
    var ay as Float = 0.0;
    var deg as Float = 0.0;
    var drawDeg as Float = 0.0; // the angle the arrow is drawn at (deg, or on its way there: the glide)
    var arrowPts as Array = [] as Array; // polygons (each [[x, y], ...]) already rotated and placed
    var arrowD as Boolean = false;
    var ringD as Boolean = false;
    var ringR as Float = 0.0;
    var ringW as Float = 0.0;
    var blk as Array = [] as Array; // x, y, w, h
    var strike as Array = [] as Array; // x1, x2, y, width
    var revealD as Boolean = false;
    var reveal as Array = [] as Array; // x1, x2, y

    // the sparkline
    var sx as Float = 0.0;
    var sy as Float = 0.0;
    var SH as Float = 0.0;
    var spPts as Array = [] as Array; // runs of points (a gap breaks the line)
    var spLimits as Array = [] as Array; // y of the high and low limits
    var spMid as Float = 0.0; // the sparkline window's middle, mg/dL
    var spSeries as Array = [] as Array; // the sparkline's readings, oldest first (5 min apart, null = missed)
    var spFramed as Boolean = false; // the window frames the person's range
    var spEnd as Array = [0.0, 0.0] as Array;
    var spRay as Array = [0.0, 0.0] as Array; // the ray's end
    var spLineCol as Number = 0;
    var spRayCol as Number = 0;
    var spEndFill as Number? = null; // null = hollow
    var spEndStroke as Number? = null;
    var beadCol as Number = 0;

    // the chip row
    var rx0 as Float = 0.0;
    var ageW as Float = 0.0;
    var pillX as Float = 0.0;
    var pillW as Float = 0.0;
    var pillFill as Number = 0;
    var pillTonal as Boolean = false;
    var pillFg as Number = 0;

    // a message
    var msgX as Float = 0.0; // the group's left (warm, ended)
    var msgT1 as String = "";
    var msgT2 as String = "";
    var warmFrac as Float = 0.0;

    // the rails
    var railOn as Boolean = false;
    var beadOn as Boolean = false;
    var beadA as Float = 0.0;
    var beadDrawA as Float = 0.0; // the angle the bead is drawn at (beadA, or on its way there: the glide)
    var zone as Array? = null; // [from, to] degrees
    var zoneOn as Boolean = false;
    var trail as Array = [] as Array; // [deg, r, opacity] per drawn point
    var trailDeg as Array = [] as Array; // the 6 places (degrees), drawn or not (the tests)
    var trailOk as Array = [] as Array;

    // the battery
    var battery as Float = 0.0;
    var battCol as Number = 0;
    var battFs as Number = 22;
    var battBold as Boolean = false;
    var battL1 as String = "";
    var battLit as Number = 0;
    var by1 as Float = 0.0;

    // the sides (SPEC.md §6.8-6.9b): each battery, sensor, level (the glucose rail) or none
    var sideL as String = "battery";
    var sideR as String = "level";
    var battOn as Boolean = false; // a battery rail on either side
    var sensOn as Boolean = false; // a sensor rail on either side (and monitoring)
    var marks as Boolean = false; // both labels get their mark
    var mkW as Number = 0; // the mark and its gap (24 with marks)
    // the sensor rail
    var sensT as String = "";
    var sensFs as Number = 22;
    var sensCol as Number = 0;
    var sensBold as Boolean = false;
    var sensN as Number = 15; // segments
    var sensLeftH as Float = 0.0; // hours left
    var warmSt as Boolean = false;
    var sensWarm as Float = 0.0; // the warm-up's fraction (the progress bar)
    var sensEnded as Boolean = false;
    var sy1 as Float = 0.0;
    // the dial's focus x: 30 (the bead on the right), -30 (only on the left), 0 (both sides)
    var focusX as Float = 30.0;

    // the date
    var dateWd as String = "";
    var dateDay as String = "";
    var dateMo as String = "";

    // the fields: runs [type, ...] measured; top: x of each run; bottom: arc offsets
    var topRuns as Array = [] as Array;
    var topX as Array = [] as Array;
    var topW as Float = 0.0;
    var tfIcon as Number = 22;
    var bottomRuns as Array = [] as Array;
    var bottomOff as Array = [] as Array;

    // the dial's inputs (SPEC.md §6.12; drawn by face-aura) and the sweep's
    var ext as Float = 0.0;
    var toward as Float = 0.0;
    var I as Float = 1.0;
    var spd as Float = 0.0;
    var levelY as Float = 60.0;
    var idealY as Float = 15.3;
    var dialCol as Number = 0;
    var sweepOn as Boolean = false;
    var sweepCol as Number = 0;
    var sweepDeg as Number = 0;

    // the clock
    var nowInfo as Gregorian.Info;

    function initialize(input as AuraInput) {
        inp = input;
        lang = input.lang;
        aod = input.mode.equals("aod");
        night = input.mode.equals("night");
        awake = !aod && !night;
        pal = AuraPalette.of(input.mode);
        nowInfo = AuraMath.info(input.now, input.utc);
        reading();
        rows();
        value();
        sparkline();
        chipRow();
        message();
        rails();
        dialInfo();
        batteryLabel();
        timeAndDate();
        topField();
        bottomFields();
    }

    // --- the reading: Sukrara's decisions (aura.js "the reading") ---
    function band(g as Float) as String {
        var l = inp.limits;
        if (g <= l[0]) {
            return "veryLow";
        }
        if (g < l[1]) {
            return "low";
        }
        if (g <= l[2]) {
            return "tight";
        }
        if (g < l[3]) {
            return "target";
        }
        if (g < l[4]) {
            return "high";
        }
        return "veryHigh";
    }

    function c(key as String) as Number {
        return pal[key] as Number;
    }

    hidden function reading() as Void {
        var s = inp.sensor;
        var reads = s.equals("ok") || s.equals("ending") || s.equals("endedSending");
        var a = inp.age;
        fr = a <= 1.5 ? "fresh" : a <= 20 ? (inp.old ? "stale" : "late") : a < 180 ? "gap" : "long";
        hasValue = reads && (fr.equals("fresh") || fr.equals("late") || fr.equals("stale"));
        struck = hasValue && fr.equals("stale");
        current = hasValue && !struck;
        var g = inp.glucose;
        lo = g < 40;
        hi = g > 400;
        bk = lo ? "veryLow" : hi ? "veryHigh" : band(g);
        ck = hi || g >= inp.limits[5] ? "extremelyHigh" : bk;
        out = !bk.equals("tight") && !bk.equals("target");
        lowSide = bk.equals("veryLow") || bk.equals("low");
        trendOn = inp.trend && inp.rate != null && !lo && !hi && !struck;
        var r = inp.rate != null ? inp.rate : 0.0;
        doubled = inp.doubled != null ? inp.doubled : AuraMath.abs(r) >= 3;
        readTxt = timeText(inp.now - (a * 60).toNumber());

        // the pill: Sukrara's need or what holds it, short, with its icon
        var left = inp.left != null ? AuraWords.dur(lang, inp.left) : AuraWords.muted(lang);
        pill = null;
        if (current) {
            if (inp.status.equals("auto") && out) {
                pill = lowSide ? ["carbs", AuraWords.carbs(lang), false, "carbs"] : ["rapid", AuraWords.insulin(lang), false, "rapid"];
            } else if (inp.status.equals("quiet") && out) {
                pill = [lowSide ? "carbs" : "rapid", left, true, "paused"];
            } else if (inp.status.equals("muted")) {
                pill = out ? [lowSide ? "carbs" : "rapid", left, true, "paused"] : ["note", left, true, "off"];
            }
        }
        if (pill == null && s.equals("endedSending") && hasValue) {
            pill = ["note", AuraWords.ended(lang), false, "sensor"];
        }
        if (s.equals("ended")) {
            pill = ["note", AuraWords.replace(lang), false, "sensor"];
        }
        // a payload of another version: its glucose alone, the update line in the chip row's place (SPEC.md §6.6b)
        upd = "phone".equals(inp.update) || "face".equals(inp.update) ? inp.update : null;
        if (upd != null) {
            pill = null;
        }
        needed = pill != null && !(pill[2] as Boolean) && (pill[0].equals("carbs") || pill[0].equals("rapid"));
        var priv = inp.privacy.equals("private");
        var revealed = inp.privacy.equals("revealed");
        valueOn = hasValue && (!priv || needed || revealed);
        // the reading's time isn't the number: it shows in private too
        timeOn = upd == null && hasValue && (fr.equals("late") || fr.equals("stale"));
        pillOn = pill != null && (hasValue || s.equals("ended"));
        topRow = !inp.topField.equals("none") || !inp.topField2.equals("none");
        topOn = !aod && topRow;
        msgKind = s.equals("warmup") || s.equals("almost") ? "warm" : s.equals("ended") ? "ended" : s.equals("none") ? "none" : !hasValue ? "gap" : null;
        chipKind = upd != null ? "update" : pillOn ? "pill" : timeOn || "warm".equals(msgKind) ? "age" : null;
        spark = inp.trendStyle.equals("spark");
        revealD = revealed && hasValue;
    }

    // Sukrara's Freshness.timeText: the clock while it's today's and at most 12 h old, the weekday with it from 12 h or
    // another day, the date after 6 days (contracts/graph/freshness/freshness.json "times")
    function timeText(at as Number) as String {
        var i = AuraMath.info(at, inp.utc);
        var t = AuraMath.clock(i, inp.is24);
        var ageS = inp.now - at;
        if (ageS > 6 * 86400) {
            return (i.day as Number).toString() + AuraMath.NB + AuraWords.monthsShort(lang)[(i.month as Number) - 1];
        }
        var sameDay = i.day == nowInfo.day && i.month == nowInfo.month && i.year == nowInfo.year;
        if (ageS > 12 * 3600 || !sameDay) {
            return AuraWords.days(lang)[(i.day_of_week as Number) - 1] + AuraMath.NB + t;
        }
        return t;
    }

    // --- the big numbers' type (SPEC.md §2): Atkinson Hyperlegible Next at weight 600, the font's own (proportional)
    // figures' advances and its kern pairs, per em; the tabular figures' width ---
    // (per mille of the em; one string of the kern pairs, each " ab" at 3 x its index: cheaper on the heap than arrays)
    const NUM_GLYPHS = "0123456789:.LOHI";
    const NUM_ADV = [656, 430, 569, 592, 621, 602, 617, 529, 621, 578, 253, 253, 548, 737, 699, 415];
    const KERN_PAIRS = " 23 24 28 41 42 44 49 51 53 55 56 59 61 67 71 73 74 77 78 7. 81 82 87 89 92 94 .1 .O LO O. OI IO ";
    const KERN = [-4, -13, -10, -6, -9, 10, -24, -20, -20, -6, -7, -4, -26, -6, 20, 10,
        -44, 30, -20, -30, -20, -10, -10, -19, -20, -4, -30, -30, -30, -30, -23, -23];
    const TNUM = 0.632;

    // a kerned run of the font's figures at fs px: each glyph's centre (its advance centred) into xs; the run's width
    hidden function glyphRun(str as String, fs as Float, xs as Array?) as Float {
        var w = 0.0;
        var cs = str.toCharArray();
        for (var i = 0; i < cs.size(); i++) {
            var k = NUM_GLYPHS.find(cs[i].toString());
            var a = k != null ? NUM_ADV[k] / 1000.0 : 0.6;
            if (i > 0) {
                var p = KERN_PAIRS.find(" " + cs[i - 1].toString() + cs[i].toString() + " ");
                if (p != null) {
                    w += KERN[p / 3] / 1000.0;
                }
            }
            if (xs != null) {
                xs.add((w + a / 2) * fs);
            }
            w += a;
        }
        return w * fs;
    }

    // the time: the hour, the colon and the tens of minutes as one kerned run, the last digit tabular (a centred cell,
    // no kerning into it); tFit: the width with the widest tens digit (0-5) at this hour, so the size changes only with it
    var tFit as Float = 0.0;

    hidden function timeGeom(TT as Number) as Void {
        tFs = TT / 0.668;
        txs = [];
        var n = tStr.length();
        var head = glyphRun(tStr.substring(0, n - 1) as String, tFs, txs);
        var cell = TNUM * tFs;
        txs.add(head + cell / 2);
        tW = head + cell;
        tFit = 0.0;
        var pre = tStr.substring(0, n - 2) as String;
        for (var d = 0; d <= 5; d++) {
            tFit = AuraMath.max(tFit, glyphRun(pre + d.toString(), tFs, null));
        }
        tFit += cell;
    }

    // the value: one kerned run (it changes only with a reading)
    hidden function valueGeom(VV as Number) as Void {
        vFs = VV / 0.668;
        vxs = [];
        vW = glyphRun(vStr, vFs, vxs);
        gap = 0.08 * vFs;
        box = 0.62 * vFs;
        total = spark ? vW + 14 + 100 : vW + gap + box;
    }

    var battDaysT as String = "";
    var battPctT as String = "";
    var battBoth as Boolean = false;

    // the sparkline row's half width: the circle's (the side labels sit above the row and never narrow it, SPEC.md §4)
    hidden function rowHalf() as Float {
        return AuraMath.min(halfAt(vTop), halfAt(vBase));
    }

    function halfAt(y as Float) as Float {
        return Math.sqrt(AuraMath.max(0, 171 * 171 - y * y)).toFloat() - 6;
    }

    // lay the rows out with the first size set that fits
    hidden function fitRows() as Void {
        // the time grows by its string: the larger time sizes first, up to ~1.27 x the value's cap (SPEC.md §4)
        var sets = "pill".equals(chipKind) || "update".equals(chipKind)
            ? [[68, 54, 24], [66, 54, 24], [64, 54, 24], [62, 54, 24]]
            : "age".equals(chipKind)
                ? [[70, 56, 24], [68, 56, 24], [66, 56, 24], [64, 56, 24], [62, 54, 24]]
                : [[76, 60, 26], [74, 60, 26], [72, 60, 26], [70, 60, 26], [68, 60, 26], [66, 58, 26], [64, 56, 25], [62, 54, 24]];
        for (var n = 0; n < sets.size(); n++) {
            var set = sets[n] as Array<Number>;
            T = set[0];
            V = set[1];
            TF = set[2];
            roomy = chipKind == null;
            cap2 = roomy ? 40 : 36;
            var vb = "gap".equals(msgKind)
                ? 16.7 + 12 + cap2
                : "warm".equals(msgKind) ? 34 : "ended".equals(msgKind) ? 32 : "none".equals(msgKind) ? 20 : V;
            chipH = "pill".equals(chipKind) ? 38 : "age".equals(chipKind) ? 17 : "update".equals(chipKind) ? 44 : 0;
            var tfc = topRow ? TF * 0.668 : 0.0;
            var H = (topRow ? tfc + 20 : 0) + T + 22 + vb + (chipH > 0 ? 18 + chipH : 0);
            var y = -7 - H / 2.0;
            if (topRow) {
                tfBase = y + tfc;
                y += tfc + 20;
            } else {
                tfBase = y;
            }
            tTop = y;
            tBase = y + T;
            y += T + 22;
            vTop = y;
            vBase = y + vb;
            y += vb;
            chipC = chipH > 0 ? y + 18 + chipH / 2.0 : y;
            timeGeom(T);
            valueGeom(V);
            var okT = tFit / 2 <= halfAt(tTop);
            // the sparkline: the value, 14 px, the shortest box (76 px, 30 min) and the ray's 24 px
            var okV = !hasValue || (spark ? 2 * rowHalf() >= vW + 14 + 76 + RAY - 0.000000001
                : total / 2 <= halfAt(vTop) && total / 2 <= halfAt(vBase));
            if (okT && okV) {
                return;
            }
        }
    }

    hidden function rows() as Void {
        var g = inp.glucose;
        vStr = lo
            ? "LO"
            : hi ? "HI" : inp.unit.equals("mmol") ? (g / 18.0182).format("%.1f") : Math.floor(g + 0.5).toNumber().toString();
        tStr = AuraMath.clock(nowInfo, inp.is24);
        // the battery label: days, percent or both on one line (9d · 86%)
        battery = inp.battery;
        battDaysT = battery < 1
            ? AuraWords.h(lang, AuraMath.max(1, Math.floor(battery * 24 + 0.5)).toNumber())
            : AuraWords.d(lang, Math.floor(battery + 0.5).toNumber());
        var pct = inp.batteryPct != null ? inp.batteryPct.toFloat() : Math.floor(battery * 10 + 0.5).toFloat();
        battPctT = AuraMath.clamp(Math.floor(pct + 0.5), 0, 100).toNumber().toString() + "%";
        battBoth = inp.battLabel.equals("both");
        battL1 = battBoth
            ? battDaysT + AuraMath.NB + "·" + AuraMath.NB + battPctT
            : inp.battLabel.equals("percent") ? battPctT : battDaysT;
        battFs = battBoth ? 20 : 22;
        sides();
        fitRows();
    }

    // --- the sides and the sensor rail's label (SPEC.md §6.8-6.9b) ---
    hidden function side(k as String) as String {
        return k.equals("battery") || k.equals("sensor") || k.equals("level") ? k : "none";
    }

    hidden function sides() as Void {
        sideL = side(inp.sideL);
        sideR = side(inp.sideR);
        var s = inp.sensor;
        battOn = sideL.equals("battery") || sideR.equals("battery");
        sensOn = (sideL.equals("sensor") || sideR.equals("sensor")) && !s.equals("none");
        warmSt = s.equals("warmup") || s.equals("almost");
        sensWarm = s.equals("almost") ? 0.96 : AuraMath.clamp(inp.warm, 0.02, 0.98).toFloat();
        sensEnded = s.equals("ended") || s.equals("endedSending");
        sensLeftH = inp.sensorLeft != null ? inp.sensorLeft as Float : s.equals("ending") ? 5.0 : 225.6;
        // days left, hours on the last day; the warm-up's minutes to ready; nothing almost ready or ended; -- no dates
        if (warmSt) {
            var min = inp.readyMin != null ? inp.readyMin as Float : (1 - sensWarm) * 60;
            sensT = s.equals("almost") ? "" : AuraWords.dur(lang, min);
        } else if (sensEnded) {
            sensT = "";
        } else if (!inp.sensorDates) {
            sensT = "--";
        } else if (sensLeftH >= 24) {
            sensT = AuraWords.d(lang, Math.floor(sensLeftH / 24).toNumber());
        } else {
            sensT = AuraWords.h(lang, AuraMath.max(1, Math.ceil(sensLeftH)).toNumber());
        }
        // the marks only tell two labels apart: a battery and a sensor label both on screen
        marks = battOn && sensOn && !sensT.equals("");
        mkW = marks ? 24 : 0;
        var life = inp.sensorLife;
        sensN = AuraMath.min(30, AuraMath.max(1, Math.ceil(life - 0.000001))).toNumber();
        focusX = sideL.equals("level") ? (sideR.equals("level") ? 0.0 : -30.0) : 30.0;
    }

    // how much of the sensor rail's segment i is lit, 0 to 1 (the warm-up: a progress bar along the whole rail)
    function sensLit(i as Number) as Float {
        if (warmSt) {
            return AuraMath.clamp(sensWarm * sensN - i, 0, 1).toFloat();
        }
        if (sensEnded || !inp.sensorDates) {
            return 0.0;
        }
        var per = inp.sensorLife / sensN;
        return i < Math.ceil(sensLeftH / 24 / per - 0.000000001) ? 1.0 : 0.0;
    }

    // --- the value with Sukrara's arrow (SPEC.md §6.4) ---
    // the sparkline's box: its width and how far back it reaches (minutes)
    var SW as Float = 100.0;
    var spAge as Float = 60.0;
    const SPAN_MAX = 180.0; // the sparkline reaches back at most 3 hours (SPEC.md §6.5)
    const RAY = 24.0; // past now: the trend ray (22 px at any angle) and the end dot, clear of the rail
    const STEPS = [20, 30, 45, 60, 90, 120, 180]; // the steep trim's spans (minutes)

    hidden function value() as Void {
        x0 = -total / 2;
        sparkWindow();
        if (spark) {
            // the row: the value, 14 px, the box and RAY, one group centred on the circle's width (SPEC.md §6.5); the box
            // takes what's left up to the span of the steep trim (never stretched: the time scale is fixed)
            var xh = rowHalf();
            var kt = 100 / Math.ln(7);
            var span = steepSpan();
            SW = AuraMath.min(2 * xh - vW - 14 - RAY, kt * Math.ln(1 + span / 10)).toFloat();
            spAge = AuraMath.min(SPAN_MAX, 10 * (Math.pow(Math.E, SW / kt) - 1)).toFloat();
            total = vW + 14 + SW;
            x0 = AuraMath.clamp(-(total + RAY) / 2, -xh, xh - total - RAY).toFloat();
            sx = x0 + vW + 14;
        }
        ax = AuraMath.r1(spark ? 0 : x0 + vW + gap + box / 2);
        ay = AuraMath.r1(vBase - V / 2.0);
        inverted = !struck && bk.equals("veryLow");
        blkCol = aod ? 0x441715 : c("veryLow");
        vFill = c("ink");
        if (struck) {
            vFill = c("grey");
        } else if (inverted) {
            vFill = aod ? c("ink") : 0xFFFFFF; // always-on: the dimmer ink on the dimmed block (SPEC.md §8)
        } else if (out) {
            vFill = c(ck);
        } else if (inp.rangeColour) {
            vFill = c(bk);
        }
        var r = inp.rate != null ? inp.rate : 0.0;
        deg = AuraMath.r1(-AuraMath.clamp(r / 3, -1, 1) * 90);
        arrow(deg);
        arrowD = valueOn && !spark && trendOn;
        ringD = !spark && !trendOn;
        ringR = AuraMath.r1(0.24 * box);
        ringW = AuraMath.r1(0.11 * box);
        var blkR = spark ? x0 + vW : x0 + total;
        blk = [AuraMath.r1(x0 - 12), AuraMath.r1(vBase - V - 12), AuraMath.r1(blkR - x0 + 24), V + 24];
        strike = [AuraMath.r1(x0 - 6), AuraMath.r1(x0 + vW + 6), AuraMath.r1(vBase - V * 0.48), AuraMath.r1(0.075 * vFs)];
        var len = AuraMath.clamp(inp.reveal, 0, 1) * vW;
        reveal = [AuraMath.r1(x0 + vW / 2 - len / 2), AuraMath.r1(x0 + vW / 2 + len / 2), AuraMath.r1(vBase + 13)];
        beadCol = out ? c(ck) : inp.rangeColour ? c(bk) : c("now");
    }

    // the arrow's polygons turned to d degrees and placed (deg, or an angle of the glide on a new reading, SPEC.md §7)
    function arrow(d as Numeric) as Void {
        drawDeg = d.toFloat();
        var s = box * 1.05;
        var polys = [
            [[-0.42, -0.07], [0.25, -0.07], [0.25, 0.07], [-0.42, 0.07]],
            [[0.46, 0.0], [0.06, 0.3], [0.16, 0.0], [0.06, -0.3]],
        ];
        if (doubled) {
            polys.add([[0.12, 0.0], [-0.28, 0.3], [-0.18, 0.0], [-0.28, -0.3]]);
        }
        var t = d * Math.PI / 180;
        var co = Math.cos(t);
        var si = Math.sin(t);
        arrowPts = [];
        for (var i = 0; i < polys.size(); i++) {
            var p = polys[i] as Array;
            var q = [];
            for (var j = 0; j < p.size(); j++) {
                var px = AuraMath.r1(p[j][0] * s);
                var py = AuraMath.r1(p[j][1] * s);
                q.add([ax + px * co - py * si, ay + px * si + py * co]);
            }
            arrowPts.add(q);
        }
    }

    // --- the sparkline: up to the last 3 hours (100 px = the last hour, at any width), log time, a fixed scale (0.6 px per mg/dL) whose window pans (SPEC.md §6.5) ---
    const SPARK_PX = 0.6;
    const SPARK_FADE = 12.0;

    // a value's height: straight on the fixed scale around spMid, squeezed into the fade band beyond the box
    function sparkY(v as Numeric) as Float {
        var y = sy + SH / 2 - (v - spMid) * SPARK_PX;
        if (y < sy) {
            y = sy - SPARK_FADE * (1 - Math.pow(Math.E, (y - sy) / SPARK_FADE));
        } else if (y > sy + SH) {
            y = sy + SH + SPARK_FADE * (1 - Math.pow(Math.E, (sy + SH - y) / SPARK_FADE));
        }
        return AuraMath.r1(y);
    }

    // the opacity at a height: 1 in the box, 0.45 at 6 px out, 0.15 at the fade band's edge
    function sparkFade(y as Numeric) as Float {
        var d = y < sy ? sy - y : y > sy + SH ? y - sy - SH : 0.0;
        if (d <= 0) {
            return 1.0;
        }
        return d <= SPARK_FADE / 2 ? 1 - 0.55 * d / (SPARK_FADE / 2) : AuraMath.max(0.15, 0.45 - 0.3 * (d - SPARK_FADE / 2) / (SPARK_FADE / 2));
    }

    // the sparkline's series and its window (they decide where the visible line starts, so before the row's width)
    hidden function sparkWindow() as Void {
        SH = V + 14.0;
        sy = vBase - V - 6;
        var g = inp.glucose;
        var series;
        if (inp.spark != null) {
            series = inp.spark;
        } else if (inp.history != null) {
            series = (inp.history as Array).slice(0, null);
            series.add(g);
        } else if (inp.rate != null) {
            // the reference's made-up 3 h (aura.js madeUp(); only the cases come without history: the phone always
            // sends its slots)
            series = [];
            var rt = inp.rate as Float;
            for (var j = 36; j >= 0; j--) {
                var k = 5.0 * j;
                var e = 1 - Math.pow(Math.E, -k / 45);
                var v = g - 40 * rt * (1 - Math.pow(Math.E, -k / 40)) + 24 * e * e * Math.sin(k / 28 + 0.6);
                series.add(j == 0 ? g : Math.round(AuraMath.clamp(v, 40, 400) * 10) / 10.0);
            }
        } else {
            series = [g];
        }
        // the window: frame the person's range when the hour fits with it, else the hour's middle, the newest inside
        var n = series.size();
        var hLo = null;
        var hHi = null;
        var newest = g;
        for (var j = 0; j < n; j++) {
            var v = series[j];
            if (v == null || inp.age + 5 * (n - 1 - j) > 60) {
                continue;
            }
            hLo = hLo == null || v < hLo ? v : hLo;
            hHi = hHi == null || v > hHi ? v : hHi;
            newest = v;
        }
        if (hLo == null) {
            hLo = g;
            hHi = g;
        }
        var span = SH / SPARK_PX;
        var rLo = AuraMath.min(hLo, inp.limits[1]);
        var rHi = AuraMath.max(hHi, inp.limits[3]);
        spFramed = rHi - rLo <= span;
        spMid = spFramed ? (rLo + rHi) / 2.0 : AuraMath.clamp((hLo + hHi) / 2.0, newest - 0.4 * span, newest + 0.4 * span);
        spSeries = series;
    }

    // the steep trim: going back from now, the first reading more than half the fade band (6 px) out of the box is the
    // last one drawn; its age rounded up to a step is the span (minutes); nothing leaves the box: 180 (SPEC.md §6.5)
    hidden function steepSpan() as Float {
        var n = spSeries.size();
        for (var j = n - 1; j >= 0; j--) {
            var v = spSeries[j];
            if (v == null) {
                continue;
            }
            var y0 = sy + SH / 2 - (v - spMid) * SPARK_PX;
            if (y0 < sy - SPARK_FADE / 2 || y0 > sy + SH + SPARK_FADE / 2) {
                var need = inp.age + 5 * (n - 1 - j);
                for (var i = 0; i < STEPS.size(); i++) {
                    if (STEPS[i] >= need - 0.000000001) {
                        return STEPS[i].toFloat();
                    }
                }
                return SPAN_MAX;
            }
        }
        return SPAN_MAX;
    }

    hidden function sparkline() as Void {
        if (!spark) {
            SW = 100.0;
            sx = x0 + vW + 14;
        }
        var g = inp.glucose;
        var series = spSeries;
        var n = series.size();
        spPts = [];
        var run = [];
        var ln7 = Math.ln(7);
        var last = null;
        for (var j = 0; j < n; j++) {
            var a = inp.age + 5 * (n - 1 - j);
            if (a > spAge + 0.000001) {
                continue;
            }
            var v = series[j];
            if (v == null) {
                if (run.size() > 0) {
                    spPts.add(run);
                    run = [];
                }
                continue;
            }
            last = [AuraMath.r1(sx + SW - 100 * Math.ln(1 + a / 10.0) / ln7), sparkY(v)];
            run.add(last);
        }
        if (run.size() > 0) {
            spPts.add(run);
        }
        spEnd = last != null ? last : [AuraMath.r1(sx + SW), sparkY(g)];
        var rad = deg * Math.PI / 180;
        spRay = [spEnd[0] + AuraMath.r1(22 * Math.cos(rad)), spEnd[1] + AuraMath.r1(22 * Math.sin(rad))];
        spLimits = [sparkY(inp.limits[3]), sparkY(inp.limits[1])];
        spLineCol = struck ? c("dim") : c("soft");
        spRayCol = inverted ? c("veryLow") : vFill;
        spEndFill = current && trendOn ? beadCol : null;
        spEndStroke = current && trendOn ? null : struck ? c("grey") : vFill;
    }

    // --- the chip row: the reading's time once it's late, then the pill (SPEC.md §6.6) ---
    hidden function chipRow() as Void {
        ageW = timeOn ? AuraMath.tw(readTxt, 24) : 0.0;
        pillW = pillOn ? 15.2 + 23.6 + 9.5 + AuraMath.tw(pill[1] as String, 24) + 17.1 : 0.0;
        var gapA = timeOn && pillOn ? 14 : 0;
        rx0 = -(ageW + gapA + pillW) / 2;
        pillX = rx0 + ageW + gapA;
        if (pillOn) {
            pillTonal = pill[2] as Boolean;
            pillFill = pal[pill[0]] != null ? c(pill[0] as String) : c("note");
            pillFg = pillTonal ? pillFill : 0x1C1C1E;
        }
        // the update line (SPEC.md §6.6b): the app to update, then where; centred lines at chipC - 5 and chipC + 22
        updT1 = "face".equals(upd) ? AuraWords.updFace(lang) : AuraWords.updSukrara(lang);
        updT2 = "face".equals(upd) ? AuraWords.inConnectIq(lang) : AuraWords.onPhone(lang);
    }

    // --- a message instead of a value: never a figure that could pass for glucose (SPEC.md §6.7) ---
    hidden function message() as Void {
        if ("warm".equals(msgKind)) {
            var almost = inp.sensor.equals("almost");
            warmFrac = almost ? 0.96 : AuraMath.clamp(inp.warm, 0.02, 0.98);
            msgT1 = AuraWords.warming(lang);
            msgX = -(34 + 12 + AuraMath.tw(msgT1, 32)) / 2;
            var readyMin = inp.readyMin != null ? inp.readyMin : (1 - warmFrac) * 60;
            var ready = AuraMath.info(inp.now + (readyMin * 60).toNumber(), inp.utc);
            msgT2 = upd != null ? "" : almost ? AuraWords.almost(lang) : AuraWords.readyAt(lang, AuraMath.clock(ready, inp.is24));
        } else if ("ended".equals(msgKind)) {
            msgT1 = AuraWords.ended(lang);
            msgX = -(26 + 12 + AuraMath.tw(msgT1, 32)) / 2;
        } else if ("none".equals(msgKind)) {
            msgT1 = AuraWords.noYet(lang);
        } else if ("gap".equals(msgKind)) {
            msgT1 = AuraWords.noSince(lang);
            msgT2 = readTxt;
        }
    }

    // --- the level rail: Kovatchev's scale, the person's limits as notches (SPEC.md §6.8) ---
    hidden function rails() as Void {
        var l = inp.limits;
        railOn = !inp.sensor.equals("none") && !aod; // no side element in always-on (SPEC.md §8)
        beadOn = hasValue && railOn;
        var g = inp.glucose;
        beadA = lo ? 133.0 : hi ? 47.0 : AuraMath.ang(g);
        beadDrawA = beadA;
        zone = null;
        if (bk.equals("veryLow")) {
            zone = [AuraMath.ang(l[0]), 133.0];
        } else if (bk.equals("low")) {
            zone = [AuraMath.ang(l[1]), AuraMath.ang(l[0])];
        } else if (bk.equals("high")) {
            zone = [AuraMath.ang(l[4]), AuraMath.ang(l[3])];
        } else if (bk.equals("veryHigh")) {
            zone = [47.0, AuraMath.ang(l[4])];
        }
        zoneOn = beadOn && out && !struck && !aod;
        var hist = [];
        var r = inp.rate != null ? inp.rate : 0.0;
        if (inp.history != null) {
            hist = inp.history as Array;
        } else if (inp.spark != null) {
            var sp = inp.spark as Array;
            hist = sp.slice(sp.size() >= 7 ? sp.size() - 7 : 0, sp.size() - 1);
        } else if (trendOn) {
            for (var k = 6; k >= 1; k--) {
                hist.add(g - r * 5 * k);
            }
        }
        var trailOn = beadOn && !struck && !aod && !lo && !hi;
        trail = [];
        trailDeg = [];
        trailOk = [];
        for (var i = 0; i < 6; i++) {
            var idx = hist.size() - 6 + i;
            var v = idx >= 0 ? hist[idx] : null;
            var ok = trailOn && v != null;
            var d = AuraMath.r1(ok ? AuraMath.ang(v) : beadA);
            trailDeg.add(d);
            trailOk.add(ok);
            if (ok) {
                trail.add([d, AuraMath.r1(2.2 + i * 0.45), AuraMath.r1(0.1 + i * 0.07)]);
            }
        }
    }

    // --- the dial's inputs and the sweep's colour (SPEC.md §6.11, §6.12) ---
    hidden function dialInfo() as Void {
        var g = inp.glucose;
        var kv = AuraMath.K(AuraMath.clamp(g, 40, 400));
        ext = hasValue ? AuraMath.clamp(AuraMath.abs(kv) / 1.9, 0, 1) : 0.0;
        var side = kv >= 0 ? 1 : -1;
        var r = inp.rate != null ? inp.rate : 0.0;
        toward = current && trendOn ? AuraMath.clamp(-side * r / 2, -1, 1) * AuraMath.min(1, AuraMath.abs(kv) / 0.3) : 0.0;
        I = 1 + 0.65 * AuraMath.max(0, -toward) - 0.55 * AuraMath.max(0, toward);
        spd = trendOn ? AuraMath.clamp(AuraMath.abs(r) / 3, 0, 1) : 0.0;
        levelY = hasValue ? AuraMath.r1(-182 * Math.cos(beadA * Math.PI / 180)) : 60.0;
        idealY = AuraMath.r1(-182 * Math.cos(AuraMath.ang(112.5) * Math.PI / 180));
        dialCol = !current ? c("grey") : out ? c(ck) : inp.rangeColour ? c(bk) : c("neutral");
        sweepOn = awake && inp.seconds;
        sweepCol = current ? beadCol : c("grey");
        sweepDeg = (nowInfo.sec as Number) * 6;
    }

    // --- the battery: rail and label (SPEC.md §6.9) ---
    hidden function batteryLabel() as Void {
        battLit = AuraMath.clamp(Math.ceil(battery), 0, 10).toNumber();
        battCol = battery < 1 ? c("low") : battery < 2 ? c("high") : c("soft");
        battBold = battery < 2;
        // the side labels above the row: their top 3 px under the time's baseline (SPEC.md §4)
        by1 = AuraMath.r1(tBase + 3 + battFs * 0.668);
        sensCol = inp.sensor.equals("ending") ? c("high") : c("soft");
        sensBold = inp.sensor.equals("ending");
        sy1 = AuraMath.r1(tBase + 3 + sensFs * 0.668);
    }

    // --- the time and the date (SPEC.md §6.1, §6.3) ---
    hidden function timeAndDate() as Void {
        dateWd = AuraWords.weekdays(lang)[(nowInfo.day_of_week as Number) - 1] + AuraMath.NB;
        dateDay = (nowInfo.day as Number).toString();
        dateMo = AuraMath.NB + AuraWords.months(lang)[(nowInfo.month as Number) - 1];
    }

    // --- the fields (SPEC.md §6.2, §6.10) ---
    // a run: ["i", icon, colour] | ["s", text, colour, weight] | ["g", width]; measure() appends the width
    function fieldRuns(key as String) as Array {
        var ink = c("ink");
        var soft = c("soft");
        if (key.equals("sensor")) {
            return [["i", "sensor", soft], ["g", 5], ["s", AuraWords.dur(lang, sensLeftH * 60), ink, 500]];
        } else if (key.equals("noPhone")) {
            return [["i", "phoneOff", soft], ["g", 5], ["s", AuraWords.noPhone(lang), ink, 500]];
        } else if (key.equals("treatment")) {
            var r = [];
            var items = inp.lastItems;
            // a pump's active insulin first (docs/54 P3): its drop and amount in rapid's colour, grey once old
            if (inp.iob != null) {
                var ic = inp.iobOld ? soft : c("rapid");
                r.add(["i", "drop", ic]);
                r.add(["g", 4]);
                r.add(["s", AuraWords.amount(lang, "rapid", inp.iob as String), ic, 600]);
            }
            if (items.size() == 0) {
                return r;
            }
            for (var n = 0; n < items.size(); n++) {
                var it = items[n] as Array;
                var k = it[0] as String;
                var kc = pal[k] != null ? c(k) : c("rapid");
                if (n > 0 || r.size() > 0) {
                    r.add(["g", 8]);
                }
                r.add(["i", k, kc]);
                r.add(["g", 4]);
                r.add(["s", AuraWords.amount(lang, k, it[1] as Numeric or String), kc, 600]);
            }
            r.add(["g", 9]);
            r.add(["s", AuraWords.dur(lang, inp.lastAgo), soft, 500]);
            return r;
        }
        var f = AuraFields.spec(key);
        if (f == null) {
            return [];
        }
        var v = inp.vals[key];
        var fm = f[2] as String;
        var ic = f[0] as String;
        // the weather's and the forecasts' icon is their sky's (the sun while it isn't known)
        if ((fm.equals("w") || fm.equals("f")) && v instanceof Dictionary && v["sky"] != null) {
            ic = v["sky"] as String;
        }
        return [["i", ic, soft], ["g", f[1]], ["s", fieldText(key, fm, v), ink, 500]];
    }

    // a field's text by its format (AuraFields.spec, aura.js fmt())
    hidden function fieldText(key as String, fm as String, v) as String {
        var NB = AuraMath.NB;
        var dow = (nowInfo.day_of_week as Number) - 1;
        if (fm.equals("D")) {
            return (nowInfo.day as Number).toString() + NB + AuraWords.monthsShort(lang)[(nowInfo.month as Number) - 1];
        } else if (fm.equals("W")) {
            return AuraWords.days(lang)[dow] + NB + (nowInfo.day as Number).toString();
        } else if (fm.equals("f")) {
            var n = key.substring(8, 9).toNumber() as Number;
            return AuraWords.days(lang)[(dow + n) % 7] + NB + (v == null || (v as Dictionary)["hi"] == null ? "--" : highLow(v));
        } else if (fm.equals("z")) {
            return inp.tz2Label + NB + (v == null ? "--" : minutes(rnd(v)));
        } else if (fm.equals("B")) {
            return battPctT;
        }
        var race = fm.equals("r") || fm.equals("c");
        var pre = race ? ["5K", "10K", "21K", "42K"][["5k", "10k", "Half", "Marathon"].indexOf(key.substring(4, key.length()))] + NB : "";
        if (v == null || "".equals(v)) {
            return pre + "--";
        }
        if (v instanceof String) {
            return pre + v; // a value the watch writes itself ("10.2K")
        }
        if (fm.equals("n")) {
            return AuraWords.thousands(lang, rnd(v));
        } else if (fm.equals("p")) {
            return rnd(v).toString();
        } else if (fm.equals("%")) {
            return rnd(v).toString() + "%";
        } else if (fm.equals("d")) {
            return rnd(v).toString() + "°";
        } else if (fm.equals("w")) {
            var t = (v as Dictionary)["t"];
            return t == null ? "--" : rnd(t).toString() + "°";
        } else if (fm.equals("h")) {
            return highLow(v);
        } else if (fm.equals("t")) {
            return minutes(rnd(v));
        } else if (fm.equals("a")) {
            return AuraWords.thousands(lang, rnd(v)) + NB + (inp.statute ? "ft" : "m");
        } else if (fm.equals("k")) {
            var x = (v as Numeric).toFloat();
            var s = x < 100 ? (Math.floor(x * 10 + 0.5) / 10.0).format("%.1f") : AuraWords.thousands(lang, rnd(x));
            if (AuraWords.es(lang)) {
                var i = s.find(".");
                if (i != null) {
                    s = s.substring(0, i) + "," + s.substring(i + 1, s.length());
                }
            }
            return s + NB + (inp.statute ? "mi" : "km");
        } else if (fm.equals("P")) {
            return rnd(v).toString() + NB + "hPa";
        } else if (fm.equals("u")) {
            return AuraWords.dur(lang, (v as Numeric).toFloat());
        } else if (fm.equals("r")) {
            var sec = rnd(v);
            var h = sec / 3600;
            return pre + (h > 0 ? h.toString() + ":" + (sec / 60 % 60).format("%02d") + ":" + (sec % 60).format("%02d") : mss(sec));
        } else if (fm.equals("c")) {
            return pre + mss(rnd(v)) + "/" + (inp.statute ? "mi" : "km");
        }
        return v.toString();
    }

    // a number rounded half up, as the reference's Math.round
    function rnd(v) as Number {
        return Math.floor((v as Numeric).toFloat() + 0.5).toNumber();
    }

    hidden function mss(sec as Number) as String {
        return (sec / 60).toString() + ":" + (sec % 60).format("%02d");
    }

    hidden function highLow(v) as String {
        var d = v as Dictionary;
        return degrees(d["hi"]) + "/" + degrees(d["lo"]);
    }

    // a forecast can come without one of its temperatures
    hidden function degrees(t) as String {
        return t == null ? "--" : rnd(t).toString() + "°";
    }

    function minutes(m as Number?) as String {
        if (m == null) {
            return "--";
        }
        return AuraMath.hm((m / 60) % 24, m % 60, inp.is24);
    }

    hidden function measure(runs as Array, fs as Number, iw as Number) as Float {
        var w = 0.0;
        for (var i = 0; i < runs.size(); i++) {
            var rn = runs[i] as Array;
            var t = rn[0] as String;
            var x = t.equals("i") ? iw.toFloat() : t.equals("s") ? AuraMath.tw(rn[1] as String, fs) : (rn[1] as Number).toFloat();
            rn.add(x);
            w += x;
        }
        return w;
    }

    // the top fields' width even where they are hidden (always-on keeps their row; the halo's numbers use it)
    function topWidth() as Float {
        return topW;
    }

    function prio(k as String) as Number {
        return k.equals("sensor") || k.equals("noPhone") ? 3 : k.equals("treatment") ? 2 : 1;
    }

    var rowW as Float = 0.0; // the last built row's width

    // a row of fields: each field's run, 26 apart (a field with nothing to show takes no room)
    hidden function buildRow(keys as Array, fs as Number, iw as Number) as Array {
        var r = [];
        for (var i = 0; i < keys.size(); i++) {
            var f = fieldRuns(keys[i] as String);
            if (f.size() == 0) {
                continue;
            }
            if (r.size() > 0) {
                r.add(["g", 26]);
            }
            r.addAll(f);
        }
        rowW = measure(r, fs, iw);
        return r;
    }

    // too long for its room: the least important field goes (sensor ending, no phone 3 > the treatment 2 > the others 1;
    // of two alike, the later) until it fits or one is left (SPEC.md §6.2, §6.10)
    hidden function fitRow(keys as Array, fs as Number, iw as Number, room as Float) as Array {
        var r = buildRow(keys, fs, iw);
        while (keys.size() > 1 && rowW > room) {
            var drop = 0;
            for (var n = 1; n < keys.size(); n++) {
                if (prio(keys[n] as String) <= prio(keys[drop] as String)) {
                    drop = n;
                }
            }
            var kept = [];
            for (var n = 0; n < keys.size(); n++) {
                if (n != drop) {
                    kept.add(keys[n]);
                }
            }
            keys = kept;
            r = buildRow(keys, fs, iw);
        }
        return r;
    }

    // the chosen top fields (none, one or two)
    function topKeys() as Array {
        var ks = [];
        if (!inp.topField.equals("none")) {
            ks.add(inp.topField);
        }
        if (!inp.topField2.equals("none")) {
            ks.add(inp.topField2);
        }
        return ks;
    }

    // one centred run under the date, as wide as the circle at the row's cap height (the time's rule, SPEC.md §4)
    hidden function topField() as Void {
        tfIcon = Math.floor(TF * 0.83 + 0.5).toNumber();
        var runs = fitRow(topKeys(), TF, tfIcon, 2 * halfAt(tfBase - TF * 0.668));
        topW = rowW;
        topRuns = topOn ? runs : [];
        topX = [];
        var xx = -topW / 2;
        for (var i = 0; i < topRuns.size(); i++) {
            topX.add(xx);
            var rn = topRuns[i] as Array;
            xx += rn[rn.size() - 1] as Float;
        }
    }

    const BL = 172 * (232 - 128) * Math.PI / 180; // the bottom arc's length

    hidden function bottomFields() as Void {
        var keys = inp.fields.slice(0, 2);
        var second = keys.size() > 1 ? keys[1] : "treatment";
        // sensor ending takes the first field, unless a sensor rail already counts it down
        if (inp.sensor.equals("ending") && !sideL.equals("sensor") && !sideR.equals("sensor")) {
            keys = ["sensor", second];
        }
        if (!inp.phone) {
            keys = ["noPhone", second];
        }
        var runs = fitRow(keys, 24, 20, (BL - 8).toFloat());
        bottomRuns = aod ? [] : runs;
        bottomOff = [];
        var bs = AuraMath.max(0, (BL - rowW) / 2);
        for (var i = 0; i < runs.size(); i++) {
            bottomOff.add(bs);
            var rn = runs[i] as Array;
            bs += rn[rn.size() - 1] as Float;
        }
    }
}

// The three palettes (aura.js pal(); SPEC.md §2)
module AuraPalette {
    function of(mode as String) as Dictionary {
        var p = {
            "ink" => 0xFFFFFF, "soft" => 0xA3A3A8, "dim" => 0x6E6E73, "faint" => 0x3A3A3E, "grid" => 0x26262A,
            "band" => 0x38383E, "band2" => 0x4E4E55, "grey" => 0x8E8E93, "texture" => 0x19191C,
            "veryLow" => 0xC2413B, "low" => 0xF0524F, "tight" => 0x3DD47A, "target" => 0x8CC63F, "high" => 0xF5A524,
            "veryHigh" => 0xFF7A45, "extremelyHigh" => 0xE35BD0, "now" => 0xC6F432, "rapid" => 0x8AB4FF,
            "long" => 0xC9B0FF, "carbs" => 0xFFB74D, "note" => 0xB4B4B4, "neutral" => 0xA3A3A8,
        };
        if (mode.equals("night")) {
            var n = {
                "ink" => 0x8C8C92, "soft" => 0x5E5E64, "dim" => 0x46464B, "faint" => 0x2A2A2E, "grid" => 0x1A1A1D,
                "band" => 0x242428, "band2" => 0x303035, "grey" => 0x56565B, "veryLow" => 0xA63A35, "low" => 0xB8433F,
                "tight" => 0x2E9C5C, "target" => 0x6B9631, "high" => 0xB57C1E, "veryHigh" => 0xBC5C36,
                "extremelyHigh" => 0xA84A9C, "now" => 0x7E9A26, "rapid" => 0x5F7EB3, "long" => 0x8C7AB3,
                "carbs" => 0xB3833A, "note" => 0x7A7A7E, "neutral" => 0x5E5E64,
            };
            var ks = n.keys();
            for (var i = 0; i < ks.size(); i++) {
                p[ks[i]] = n[ks[i]];
            }
        } else if (mode.equals("aod")) {
            p["ink"] = 0xC9C9CE;
            p["soft"] = 0x7A7A80;
            p["dim"] = 0x55555A;
            p["faint"] = 0x323236;
            p["grid"] = 0x1C1C1F;
            p["band"] = 0x2A2A2E;
            p["band2"] = 0x2A2A2E;
            p["grey"] = 0x6E6E73;
            p["now"] = 0xA9CF2A;
        }
        return p;
    }
}
