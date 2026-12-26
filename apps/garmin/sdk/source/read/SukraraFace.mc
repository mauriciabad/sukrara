// SukraraFace — https://sukrara.mauri.app/developers/garmin-faces/
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: 0BSD
import Toybox.Lang;
import Toybox.StringUtil;

// What a watch face makes of Sukrara's payload (https://sukrara.mauri.app/schemas/watch-payload.json, version 7) at
// the watch time it draws: the value in the person's unit, LO / HI, its age and freshness, the trend, what Sukrara
// asks, the last treatment, the pump's active insulin and state, the sensor, today's time in range. Every age is worked out again at every draw from the
// payload's absolute times, so an old value is never shown as current. Sukrara on the phone decides everything; this
// only counts time.
//
// Sukrara's own watch apps read their payloads with this same code.
(:background :glance)
module SukraraFace {
    // the payload version this barrel reads; the barrel's major version is the same number
    const VERSION = 7;
    // the freshness steps, seconds since the reading: from LATE_S its age is shown, once it is old (oldAt: Sukrara
    // decides when) it is struck through and grey without the trend, from GONE_S there is no value ("No reading
    // since"), from NO_CHART_S no chart
    const LATE_S = 90;
    // no reading is struck before this: oldAt's answer for a payload without Sukrara's own
    const STRUCK_S = 300;
    const GONE_S = 1200;
    const NO_CHART_S = 10800;
    // a stored payload this far ahead of the watch clock gives way to any new one (the phone's clock was wrong)
    const AHEAD_S = 300;

    // Reading.freshness
    enum {
        CURRENT, // up to LATE_S: the value alone
        LATE, // its age beside it
        STRUCK, // old: struck through, grey, no trend
        GONE // no value
    }

    // True when [p] is a payload of this version and [profile] ("face" for every watch face).
    function valid(p as Object?, profile as String) as Boolean {
        if (!(p instanceof Dictionary)) {
            return false;
        }
        var d = p as Dictionary<String, Object?>;
        return d.get("v") == VERSION && profile.equals(d.get("p")) && d.get("sent") instanceof Number;
    }

    // THE VERSION RULE (contracts/apps/formats.json, the payload's "versions"): the version of [p] when it is a payload
    // of [profile] of another version (a whole-number v, the profile, a whole-number sent: parts that never move),
    // else null. Its glucose still reads (glucoseOnly); which app to update is toUpdate's.
    function otherVersion(p as Object?, profile as String) as Number? {
        if (!(p instanceof Dictionary)) {
            return null;
        }
        var d = p as Dictionary<String, Object?>;
        var v = d.get("v");
        return v instanceof Number && v != VERSION && profile.equals(d.get("p")) && d.get("sent") instanceof Number ? v : null;
    }

    // What this version reads of [p], a payload of another version (otherVersion): the parts that never move (v, p,
    // sent, unit, bands and the glucose's t and v) as a payload of this version, so the current value stays on the
    // watch, ageing; nothing else of it (no trend, history, status or anything newer).
    function glucoseOnly(p as Dictionary) as Dictionary {
        var out = {"v" => VERSION, "p" => p.get("p"), "sent" => p.get("sent")} as Dictionary;
        var u = p.get("unit");
        if (u instanceof String) {
            out.put("unit", u);
        }
        var b = p.get("bands");
        if (b instanceof Array) {
            out.put("bands", b);
        }
        var g = p.get("g");
        out.put("g", g instanceof Dictionary && g.get("t") instanceof Number && g.get("v") instanceof Number
            ? {"t" => g.get("t"), "v" => g.get("v"), "rate" => null, "band" => null, "deg" => null}
            : null);
        out.put("hist", "");
        return out;
    }

    // The history's slots (the payload's `hist`): slot k counted back from the newest reading (1 = the one before it)
    // stands HIST_STEP_MIN × k minutes before it for the first HIST_FINE slots (12 h), then every 2 × HIST_STEP_MIN
    // (the app's 24 h: a point every 2–3 px at each of its zooms on the widest watch)
    const HIST_STEP_MIN = 5;
    const HIST_FINE = 144;
    // no payload's `hist` is longer (24 h of readings, each on its own: 3 characters): reading one would take the watch
    // longer than it lets an app work
    const HIST_MOST = 700;

    // The minutes before the newest reading of the history's slot [k] (1 = the one before it).
    function slotMin(k as Number) as Number {
        return k <= HIST_FINE ? HIST_STEP_MIN * k : HIST_STEP_MIN * (HIST_FINE + 2 * (k - HIST_FINE));
    }

    // The payload's `hist` as readings, oldest first: mg/dL, null = no reading in that slot; [] when it is none.
    // `hist` is a string, a character per slot, oldest first (README "hist"): each character one of the 91 from "#" to
    // "~" without "\", its index the reading's change from the one before it (index − 44 mg/dL); "}" (89) a gap; "~"
    // (90) a reading of its own in the next two characters (91 × the first + the second), as the first one is.
    function readings(hist as Object?) as Array {
        if (!(hist instanceof String) || (hist as String).length() == 0 || (hist as String).length() > HIST_MOST) {
            return [] as Array;
        }
        // its bytes (a byte each: the 64 KB background and glance decode it too), then the slots counted, then read
        var b = StringUtil.convertEncodedString(hist as String, {
            :fromRepresentation => StringUtil.REPRESENTATION_STRING_PLAIN_TEXT,
            :toRepresentation => StringUtil.REPRESENTATION_BYTE_ARRAY,
        }) as ByteArray;
        var n = b.size();
        for (var i = 0; i < b.size(); i++) {
            if (b[i] == 126) {
                n -= 2;
                i += 2;
            }
        }
        var out = new [n > 0 ? n : 0] as Array;
        var v = 0;
        var j = 0;
        for (var i = 0; i < b.size() && j < out.size(); i++) {
            var k = histSymbol(b[i]);
            if (k == 89) {
                j++;
                continue;
            }
            if (k == 90 && i + 2 < b.size()) {
                v = histSymbol(b[i + 1]) * 91 + histSymbol(b[i + 2]);
                i += 2;
            } else {
                v += k - 44;
            }
            out[j] = v;
            j++;
        }
        return out;
    }

    // a character's index among the 91 (byte [c]: "#" 35 is 0; "\" 92 is skipped)
    function histSymbol(c as Number) as Number {
        return c - (c > 92 ? 36 : 35);
    }

    // toUpdate's answers: this app (the phone is newer), or Sukrara on the phone (it is older)
    const UPDATE_APP = "app";
    const UPDATE_PHONE = "phone";

    // Which app to update after a payload of version [other] (otherVersion; null = none): the smaller version's.
    function toUpdate(other as Number?) as String? {
        return other == null || other == VERSION ? null : other > VERSION ? UPDATE_APP : UPDATE_PHONE;
    }

    // The order rule: whether [incoming] (valid) replaces the payload kept, sent at [storedSent] (null: none), at the
    // watch time [now]. The newest by `sent` wins, unless the kept one is more than AHEAD_S ahead of the watch clock.
    // It takes the kept one's `sent` only, so a background or a glance never needs to hold two payloads at once.
    function replaces(storedSent as Number?, incoming as Dictionary, now as Number) as Boolean {
        if (storedSent == null) {
            return true;
        }
        var s = storedSent as Number;
        return (incoming.get("sent") as Number) >= s || s - now > AHEAD_S;
    }

    // How far the phone's clock is ahead of the watch's when a payload sent at [sent] arrives at [now] (never below 0:
    // a watch clock ahead only makes readings older).
    function skewOf(sent as Number, now as Number) as Number {
        return sent > now ? sent - now : 0;
    }

    // mg/dL [mgdl] as the person reads it: "112", "6.2" (mmol/L, one decimal), "LO" under 40, "HI" over 400.
    function text(mgdl as Number, unit as String) as String {
        if (mgdl < 40) {
            return "LO";
        }
        if (mgdl > 400) {
            return "HI";
        }
        return unit.equals("mmol") ? (mgdl / 18.0182).format("%.1f") : mgdl.toString();
    }

    // When the glucose [g] (the payload's `g`) turns old, on the phone's clock: from this second it is struck through.
    // Sukrara decides it (`old`), by how often the source sends and how late: 5 minutes with one a minute, up to 8 with
    // one every 5 minutes. 5 minutes without it: an older Sukrara on the phone sends none (the same version), and a
    // payload of another version is read for its glucose alone.
    function oldAt(g as Dictionary<String, Object?>) as Number {
        var old = g.get("old");
        return old instanceof Number ? old : (g.get("t") as Number) + STRUCK_S + 1;
    }

    // The freshness step of the glucose [g] at the phone's time [t]: CURRENT, LATE, STRUCK or GONE.
    function freshness(g as Dictionary<String, Object?>, t as Number) as Number {
        var ageS = t - (g.get("t") as Number);
        return ageS > GONE_S ? GONE : t >= oldAt(g) ? STRUCK : ageS > LATE_S ? LATE : CURRENT;
    }

    // The last treatment at the phone's time [t]: the first of `last`, `last.next`, … whose `until` is still ahead
    // (−1 = never); null = none.
    function treatment(p as Dictionary, t as Number) as Dictionary? {
        var s = p.get("last");
        while (s instanceof Dictionary) {
            var until = s.get("until");
            if (!(until instanceof Number && until != -1 && t >= until)) {
                return s;
            }
            s = s.get("next");
        }
        return null;
    }

    // A treatment's amount as dosed, without its unit ("4.5", "1.725", "30"): insulin to 0.001 u with trailing zeros
    // dropped (a pump's 0.025 u steps), [carbs] whole grams; a stored float's noise never shows as a decimal.
    function amount(a as Numeric, carbs as Boolean) as String {
        var m = (a.toFloat().abs() * (carbs ? 1 : 1000) + 0.5).toNumber();
        if (carbs) {
            return m.toString();
        }
        var f = m % 1000;
        var s = (m / 1000).toString();
        if (f == 0) {
            return s;
        }
        var n = 3;
        while (f % 10 == 0) {
            f /= 10;
            n -= 1;
        }
        return s + "." + f.format("%0" + n + "d");
    }

    // Active insulin as Sukrara writes it, without its unit ("0.25", "2.4", "12", "-0.3"): two decimals under 1, one
    // from 1, trailing zeros dropped.
    function units(a as Float) as String {
        var m = (a.abs() * 1000 + 0.5).toNumber();
        var c = (m + 5) / 10;
        var s;
        if (c < 100) {
            if (c == 0) {
                return "0";
            }
            s = "0." + (c % 10 == 0 ? (c / 10).toString() : c.format("%02d"));
        } else {
            var t = (m + 50) / 100;
            s = (t / 10).toString() + (t % 10 == 0 ? "" : "." + (t % 10));
        }
        return (a < 0 ? "-" : "") + s;
    }

    // The payload at one watch time. Times are the watch clock's (epoch s), the phone's clock lead already applied.
    // (:sukraraFace): what a face draws with (text, trend, level); Sukrara's watch app and data field leave them out
    // (their jungles exclude sukraraFace: the app's glance has 64 KB). Named for the barrel, so it never clashes with an
    // annotation of the face that uses it.
    class Reading {
        var now as Number; // the watch time it was worked out for
        var unit as String = "mgdl"; // mgdl, mmol
        var bands as Array<Number> = [55, 70, 140, 180, 250, 300] as Array<Number>; // the person's limits, mg/dL:
        // [veryLow, low, tight, high, veryHigh, extremelyHigh]; in range is low…high

        // --- the newest reading (mgdl null: none, or not monitoring) ---
        var mgdl as Number? = null; // < 40 = LO, > 400 = HI
        var readAt as Number = 0; // its time
        var ageS as Number = 0; // its age at now, never negative
        var freshness as Number = GONE; // CURRENT, LATE, STRUCK, GONE
        var rate as Float? = null; // mg/dL per minute; null = no trend (always for LO / HI)
        var band as Number? = null; // the trend's band −3…3 (±3 = the doubled arrow); null = no trend
        var deg as Float? = null; // the arrow's rotation, degrees (negative = up); null = no trend
        var doubled as Boolean = false; // the doubled arrow
        // the readings before it, oldest first (null = a gap): history[i] stands slotMin(history.size() - i) minutes before
        // it (a face gets 3 h, 5 min apart)
        var history as Array = [] as Array;

        // --- what Sukrara asks (the pill) ---
        var status as String = "none"; // none, auto (treat the side), quiet (treated), muted (a side or all)
        var side as String? = null; // low, high; null = all (muted) or none
        var left as Number? = null; // seconds left of a quiet / mute; null = no end (or none)

        // --- the last treatment (null = none) ---
        var last as Array<Dictionary>? = null; // [{k: rapid / carbs, a: amount, t, m}], as Sukrara's card
        var lastAt as Number? = null; // its time

        // --- the sensor ---
        var sensor as String = "ok"; // none (nothing paired), warmup, almost (ready, no reading yet), ok, ending, ended
        var warm as Float? = null; // warm-up done 0…1 (warmup, almost)
        var readyAt as Number? = null; // when the warm-up ends (warmup, almost)
        var sensorLife as Float? = null; // the sensor's whole life, days (when the phone knows its dates)
        var sensorLeft as Float? = null; // hours left of it

        var tir as Number? = null; // today's time in range on the phone, whole %; null = not enough data

        // --- the pump (pumpAt null: no pump, or its data is lost) ---
        var pumpAt as Number? = null; // its data's time
        var iob as Float? = null; // its active insulin, units; null = its source sends none
        var iobOld as Boolean = false; // its data is old: struck, its age beside it (as Sukrara's card)
        var mode as String? = null; // its state while fresh: stopped, pauseOver, paused, limited, manual, more, less, sleep
        var modeWord as String? = null; // the state as Sukrara's card says it: "Paused", "+35%", "Sleep", her own name

        // [payload] a valid payload, [skew] SukraraFace.skewOf at its arrival, [now] the watch time.
        function initialize(payload as Dictionary, skew as Number, now as Number) {
            self.now = now;
            var p = payload as Dictionary<String, Object?>;
            var t = now + skew; // the phone's clock now
            var u = p.get("unit");
            unit = u instanceof String ? u : "mgdl";
            var b = p.get("bands");
            if (b instanceof Array && b.size() == 6) {
                var n = 0;
                while (n < 6 && b[n] instanceof Number) {
                    n++;
                }
                if (n == 6) {
                    bands = b as Array<Number>;
                }
            }
            var g = timed(p.get("g"), ["t"] as Array<String>);
            if (g != null) {
                var v = g.get("v");
                mgdl = v instanceof Number ? v : null;
                readAt = (g.get("t") as Number) - skew;
                ageS = now > readAt ? now - readAt : 0;
                freshness = SukraraFace.freshness(g, t);
                rate = num(g.get("rate"));
                var k = g.get("band");
                band = k instanceof Number ? k : null;
                doubled = k == 3 || k == -3;
                deg = num(g.get("deg"));
                history = readings(p.get("hist"));
            }
            pill(dict(p.get("st")), t);
            var l = timed(treatment(payload, t), ["t"] as Array<String>);
            if (l != null) {
                var items = l.get("items");
                last = items instanceof Array ? items as Array<Dictionary> : null;
                lastAt = (l.get("t") as Number) - skew;
            }
            sensorAt(dict(p.get("sensor")), g, t, skew);
            var x = timed(p.get("tir"), ["until"] as Array<String>);
            var pct = x != null && t < (x.get("until") as Number) ? x.get("pct") : null;
            tir = pct instanceof Number ? pct : null;
            readPump(timed(p.get("pump"), ["t", "old", "lost"] as Array<String>), t, skew);
        }

        // the pump until its data is lost: old from `old`, its state only while fresh and until its set end
        private function readPump(x as Dictionary<String, Object?>?, t as Number, skew as Number) as Void {
            if (x == null || t >= (x.get("lost") as Number)) {
                return;
            }
            pumpAt = (x.get("t") as Number) - skew;
            iob = num(x.get("iob"));
            iobOld = t >= (x.get("old") as Number);
            var m = dict(x.get("m"));
            var end = m != null ? m.get("until") : null;
            if (m != null && !iobOld && !(end instanceof Number && end != -1 && t >= end)) {
                mode = m.get("k") as String;
                modeWord = m.get("w") as String;
            }
        }

        // [x] as a number, null when it isn't one: a wrong kind of value would stop the watch face
        private function num(x as Object?) as Float? {
            return x instanceof Number || x instanceof Float || x instanceof Double ? (x as Numeric).toFloat() : null;
        }

        // [x] as a payload's dictionary, null when it isn't one
        private function dict(x as Object?) as Dictionary<String, Object?>? {
            return x instanceof Dictionary ? x as Dictionary<String, Object?> : null;
        }

        // [x] as a part of the payload that has its [times], null when one is missing or no number: that part is left out by
        // itself, and the glucose stays
        private function timed(x as Object?, times as Array<String>) as Dictionary<String, Object?>? {
            var d = dict(x);
            for (var i = 0; d != null && i < times.size(); i++) {
                if (!(d.get(times[i]) instanceof Number)) {
                    d = null;
                }
            }
            return d;
        }

        // needed → auto, taken → quiet, paused / muted → muted; a countdown that ran out shows nothing
        private function pill(st as Dictionary<String, Object?>?, t as Number) as Void {
            if (st == null) {
                return;
            }
            var until = st.get("until");
            if (until instanceof Number && until != -1) {
                if (until <= t) {
                    return;
                }
                left = until - t;
            }
            var k = st.get("k");
            status = "needed".equals(k) ? "auto" : "taken".equals(k) ? "quiet" : "paused".equals(k) || "muted".equals(k) ? "muted" : "none";
            side = st.get("side") as String?;
        }

        private function sensorAt(s as Dictionary<String, Object?>?, g as Dictionary<String, Object?>?, t as Number, skew as Number) as Void {
            if (s == null) {
                return;
            }
            var state = s.get("s");
            if ("none".equals(state) || "ended".equals(state)) {
                sensor = state as String;
            } else if ("warmup".equals(state) && timed(s, ["start", "ready", "hold"] as Array<String>) != null) {
                var start = s.get("start") as Number;
                var ready = s.get("ready") as Number;
                // a reading since the start ends the warm-up early
                if (t < (s.get("hold") as Number) && !(g != null && (g.get("t") as Number) >= start)) {
                    sensor = t >= ready ? "almost" : "warmup";
                    var w = ready > start ? (t - start).toFloat() / (ready - start) : 1.0;
                    warm = w < 0.0 ? 0.0 : w > 1.0 ? 1.0 : w;
                    readyAt = ready - skew;
                }
            } else if ("active".equals(state)) {
                var end = s.get("end");
                var start = s.get("start");
                var warn = s.get("warn");
                if (end instanceof Number && start instanceof Number && end > start) {
                    sensorLife = (end - start) / 86400.0;
                    sensorLeft = (end > t ? end - t : 0) / 3600.0;
                }
                if (end instanceof Number && t >= end) {
                    sensor = "ended";
                } else if (end instanceof Number && warn instanceof Number && t >= warn) {
                    sensor = "ending";
                    sensorLeft = (end - t) / 3600.0;
                }
            }
        }

        // The value as the person reads it ("112", "6.2", "LO", "HI"); null with no value to show (none, or GONE).
        (:sukraraFace)
        function text() as String? {
            return mgdl == null || freshness == GONE ? null : SukraraFace.text(mgdl as Number, unit);
        }

        // Whether to draw the trend arrow now: a trend, a value that isn't struck through, not LO / HI.
        (:sukraraFace)
        function trend() as Boolean {
            return deg != null && mgdl != null && freshness <= LATE && (mgdl as Number) >= 40 && (mgdl as Number) <= 400;
        }

        // The value's place among the person's limits, as Sukrara colours it: −2 very low (≤ veryLow), −1 low
        // (< low), 0 in range, 1 high (≥ high), 2 very high (≥ veryHigh), 3 extremely high (≥ extremelyHigh); null
        // without a value.
        (:sukraraFace)
        function level() as Number? {
            if (mgdl == null) {
                return null;
            }
            var v = mgdl as Number;
            return v <= bands[0] ? -2 : v < bands[1] ? -1 : v < bands[3] ? 0 : v < bands[4] ? 1 : v < bands[5] ? 2 : 3;
        }
    }
}
