// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Application;
import Toybox.Lang;
import Toybox.Test;

// The complications' values per state (Slots, SPEC §10), the expiry's next run (Expiry), and what a new alert's
// notification offers (Alerts.choices). apps/garmin/tools/link-test.sh app.
(:test)
module SlotCases {
    const T = 1794823776;

    // an app payload at the phone's time T with a reading [v] mg/dL taken [ago] s before, in [unit]
    function payload(v as Number, ago as Number, unit as String) as Dictionary {
        // the history's 216 slots (24 h): 100 mg/dL ("~$," on its own), 213 times no change ("O"), a gap ("}"), 110
        // ("Y": +10)
        var hist = "~$,";
        for (var i = 0; i < 213; i++) {
            hist += "O";
        }
        hist += "}Y";
        return {"v" => SukraraFace.VERSION, "p" => "app", "sent" => T, "unit" => unit, "bands" => [55, 70, 140, 180, 250, 300],
            "g" => {"t" => T - ago, "v" => v, "rate" => 1.0, "band" => 1, "deg" => -45, "old" => T - ago + 301}, "hist" => hist, "st" => null,
            "sensor" => {"s" => "active"}, "ring" => [], "last" => null};
    }

    function take(p as Dictionary) as Void {
        Link.reset();
        Link.accept(p, T);
    }
}

(:test)
function slotsValue(logger as Logger) as Boolean {
    var T = SlotCases.T;
    SlotCases.take(SlotCases.payload(175, 60, "mgdl"));
    Test.assertEqual(Slots.value(Link.payload(), T, T), "175");
    Test.assertEqualMessage(Slots.value(Link.payload(), T + 240, T), "175", "5 min");
    Test.assertEqualMessage(Slots.value(Link.payload(), T + 241, T), "---", "old once Sukrara says it is");
    // a source every 5 minutes (#418): the value stays until the next reading is overdue, and the ranges say when
    var slow = SlotCases.payload(175, 60, "mgdl");
    (slow.get("g") as Dictionary).put("old", T - 60 + 426);
    SlotCases.take(slow);
    Test.assertEqualMessage(Slots.value(Link.payload(), T + 365, T), "175", "a 5-minute source: 7:05");
    Test.assertEqualMessage(Slots.value(Link.payload(), T + 366, T), "---", "a 5-minute source: old");
    Test.assertEqualMessage(Slots.data(Link.payload(), T)[7], Slots.earlier(T + 366), "a 5-minute source: when it turns old");
    Test.assertMessage(!AppInput.build(T + 365, false).old && AppInput.build(T + 366, false).old, "the app's screens strike with it");
    // and only while the next run comes in time to take it away: a minute late at most; with a source every minute, which
    // no run can suit better, before the reading is 10 min old
    Test.assertEqualMessage(Slots.value(Link.payload(), T, T + 366 + 60), "175", "a 5-minute source: the run a minute late");
    Test.assertEqualMessage(Slots.value(Link.payload(), T, T + 366 + 61), "---", "a 5-minute source: the run too late");
    SlotCases.take(SlotCases.payload(175, 60, "mgdl"));
    Test.assertEqualMessage(Slots.value(Link.payload(), T, T - 60 + 600), "175", "a source every minute: the run before 10 min");
    Test.assertEqualMessage(Slots.value(Link.payload(), T, T - 60 + 601), "---", "a source every minute: the run too late");
    SlotCases.take(SlotCases.payload(175, 60, "mmol"));
    Test.assertEqual(Slots.value(Link.payload(), T, T), "9.7");
    SlotCases.take(SlotCases.payload(38, 0, "mgdl"));
    Test.assertEqual(Slots.value(Link.payload(), T, T), "LO");
    SlotCases.take(SlotCases.payload(420, 0, "mgdl"));
    Test.assertEqual(Slots.value(Link.payload(), T, T), "HI");
    // a payload of a newer version: its glucose alone still fills the complications (no trend, no history)
    var newer = SlotCases.payload(175, 60, "mgdl");
    newer.put("v", SukraraFace.VERSION + 1);
    Link.reset();
    Link.accept(Link.readable(newer), T);
    Test.assertEqualMessage(Slots.value(Link.payload(), T, T), "175", "a newer payload's glucose");
    Test.assertEqualMessage(Slots.data(Link.payload(), T)[1], 0.0, "no trend");
    Test.assertEqualMessage(Slots.graph(Link.payload())[1], 0.0, "no history");
    Test.assertEqualMessage(Link.update(), SukraraFace.UPDATE_APP, "this app to update");
    var p = SlotCases.payload(120, 0, "mgdl");
    p.put("g", null);
    SlotCases.take(p);
    Test.assertEqualMessage(Slots.value(Link.payload(), T, T), "---", "no reading");
    p = SlotCases.payload(120, 0, "mgdl");
    p.put("sensor", {"s" => "warmup", "start" => T - 120, "ready" => T + 3000, "hold" => T + 3600});
    p.put("g", {"t" => T - 200, "v" => 120});
    SlotCases.take(p);
    Test.assertEqualMessage(Slots.value(Link.payload(), T, T), "---", "warming up");
    Link.reset();
    Test.assertEqualMessage(Slots.value(null, T, T), "---", "nothing from the phone");
    return true;
}

(:test)
function slotsDataAndGraph(logger as Logger) as Boolean {
    var T = SlotCases.T;
    SlotCases.take(SlotCases.payload(175, 60, "mgdl"));
    var d = Slots.data(Link.payload(), T);
    Test.assertEqual(d.size(), 9);
    Test.assertEqualMessage(d[0], 0.0, "mg/dL");
    Test.assertEqualMessage(d[1], 3.0, "band 1: forty-five up");
    Test.assertEqualMessage(([d[2], d[3], d[4], d[5]]).toString(), ([70.0, 180.0, 55.0, 250.0]).toString(), "low, high, very low, very high");
    // Floats, as CGM+ GB's ranges are: each time the largest Float not after the true one (128 s steps there)
    var times = [T - 60, T - 60 + 301, T - 60 + Slots.TOO_OLD_S];
    for (var i = 0; i < 3; i++) {
        var f = d[6 + i] as Float;
        Test.assertMessage(f.toLong() <= times[i].toLong(), "time " + i + ": never later");
        Test.assertMessage(times[i].toLong() - f.toLong() < 128, "time " + i + ": under 128 s earlier");
    }
    var g = Slots.graph(Link.payload());
    Test.assertEqual(g.size(), 288);
    Test.assertEqualMessage(([g[0], g[1], g[2], g[3]]).toString(), ([175.0, 110.0, 0.0, 100.0]).toString(), "newest first, a gap is 0");
    // past 12 h the history is every 10 min: a mark on one, a mark between two (their mean), the oldest
    Test.assertEqualMessage(([g[144], g[145], g[146], g[287]]).toString(), ([100.0, 100.0, 100.0, 100.0]).toString(), "24 h");
    SlotCases.take(SlotCases.payload(175, 60, "mmol"));
    d = Slots.data(Link.payload(), T);
    Test.assertEqualMessage(([d[0], d[2], d[3]]).toString(), ([1.0, 3.9, 10.0]).toString(), "mmol/L");
    Test.assertEqualMessage(Slots.graph(Link.payload())[0], 9.7, "the graph in mmol/L");
    Test.assertEqual(Slots.trend({"v" => 100, "band" => 3}), 1);
    Test.assertEqual(Slots.trend({"v" => 100, "band" => 0}), 4);
    Test.assertEqual(Slots.trend({"v" => 100, "band" => -3}), 7);
    Test.assertEqual(Slots.trend({"v" => 100, "band" => null}), 0);
    Test.assertEqual(Slots.trend({"v" => 39, "band" => null}), 9);
    return true;
}

// the Log complication: the watch's last treatment (the card's chain), as its setting says
(:test)
function slotsLog(logger as Logger) as Boolean {
    var T = SlotCases.T;
    var p = SlotCases.payload(120, 0, "mgdl");
    var rapid = {"k" => "rapid", "a" => 4.5, "t" => T - 3900, "m" => T + 600};
    var carbs = {"k" => "carbs", "a" => 50.0, "t" => T - 3900, "m" => T - 100};
    p.put("last", {"t" => T - 3900, "items" => [rapid, carbs], "until" => T + 6000, "next" => null});
    SlotCases.take(p);
    Test.assertEqual(Slots.log(Link.payload(), T, "since"), "1h 5m");
    Test.assertEqual(Slots.log(Link.payload(), T, "amount"), "4.5u");
    Test.assertEqual(Slots.log(Link.payload(), T, "both"), "4.5u 1h5m");
    Test.assertEqual(Slots.log(Link.payload(), T - 3900 + 720, "since"), "12m");
    Test.assertEqual(Slots.log(Link.payload(), T - 3900 + 7 * 3600, "since"), "Log");
    Test.assertEqualMessage(Slots.log(Link.payload(), T + 6000, "since"), "Log", "the chain's step ended: nothing");
    p.put("last", {"t" => T - 600, "items" => [{"k" => "carbs", "a" => 50.0, "t" => T - 600, "m" => T + 600}],
        "until" => -1, "next" => null});
    SlotCases.take(p);
    Test.assertEqual(Slots.log(Link.payload(), T, "amount"), "50g");
    Test.assertEqual(Durations.short(7 * 3600, " "), "7h");
    p.put("last", null);
    SlotCases.take(p);
    Test.assertEqual(Slots.log(Link.payload(), T, "both"), "Log");
    return true;
}

// the next background run: when the reading turns old, never within 5 min of the last temporal run; a source every 5
// minutes keeps the runs in step with its readings
(:test)
function slotsExpiry(logger as Logger) as Boolean {
    var now = 100000;
    // a source every minute: the reading taken 61 s ago turns old in 4 min
    Test.assertEqualMessage(Expiry.next(now - 300, now - 61, now + 240, now), now + 240, "a reading that turns old in 4 min");
    Test.assertEqualMessage(Expiry.next(now - 60, now - 201, now + 100, now), now + 240, "Garmin's floor: 5 min after the last run");
    Test.assertEqualMessage(Expiry.next(now - 60, now - 31, now + 270, now), now + 270, "the expiry after the floor");
    Test.assertEqualMessage(Expiry.next(now - 600, now - 901, now - 600, now), now + 300, "already old: every 5 min");
    Test.assertEqualMessage(Expiry.next(null, null, null, now), now + 300, "nothing yet: in 5 min");
    // a source every 5 minutes (MiniMed: old 7:06 after the reading)
    Test.assertEqualMessage(Expiry.next(null, now, now + 426, now), now + 426, "a 5-minute source: when it turns old");
    Test.assertEqualMessage(Expiry.next(now, now - 126, now + 300, now), now + 300, "and the one it brought then: 5 min after it");
    Test.assertEqualMessage(Expiry.next(now, now - 186, now + 240, now), now + 300, "a minute out of step: the floor");
    Test.assertEqualMessage(Expiry.next(now, now - 187, now + 239, now), now + 539, "more: the run in step with the reading after next");
    Test.assertEqualMessage(Expiry.next(now, now - 427, now - 1, now), now + 300, "old a second ago, nothing newer: in 5 min");
    Test.assertEqualMessage(Expiry.next(now, now - 726, now - 300, now), now + 300, "still nothing: in step");
    Test.assertEqualMessage(Expiry.next(null, now - 526, now - 100, now), now + 200, "the app's start: in step");
    return true;
}

// THE FETCH ALONE, the phone's messages lost (#418): whenever the first run comes, how old a value gets in a complication
// before the next run, and how often it is "---". A source [every] s whose readings reach the phone [delay] s later and
// turn old [old] s after their time.
(:test)
module FetchAlone {
    // [the oldest value that stood (s), the longest one stood old (s), runs that left "---", those after the second run]
    function run(every as Number, delay as Number, old as Number) as Array<Number> {
        var out = [0, 0, 0, 0] as Array<Number>;
        for (var first = 0; first < every; first += every / 20) {
            var now = 100000 / every * every + first;
            for (var i = 0; i < 6; i++) {
                var t = (now - delay) / every * every;
                var next = Expiry.next(now, t, t + old, now);
                Test.assertMessage(next >= now + 300, "never within Garmin's floor");
                if (now < t + old && next <= Expiry.until(t, t + old)) {
                    out[0] = next - t > out[0] ? next - t : out[0];
                    out[1] = next - t - old > out[1] ? next - t - old : out[1];
                } else {
                    out[2] += 1;
                    out[3] += i > 1 ? 1 : 0;
                }
                now = next;
            }
        }
        return out;
    }
}

(:test)
function slotsFetchAlone(logger as Logger) as Boolean {
    var names = ["Dexcom", "MiniMed", "CareLink", "Nightscout"];
    var delays = [10, 65, 84, 107];
    var olds = [421, 426, 451, 481];
    for (var i = 0; i < 4; i++) {
        var r = FetchAlone.run(300, delays[i], olds[i]);
        logger.debug(names[i] + " " + r);
        Test.assertMessage(r[0] <= 600, names[i] + ": never older than 10 min, as before #418: " + r[0]);
        Test.assertMessage(r[1] <= 60, names[i] + ": old for a minute at most: " + r[1]);
        Test.assertMessage(r[3] == 0, names[i] + ": in step from the second run, no \"---\" after it: " + r[3]);
    }
    var fast = FetchAlone.run(60, 60, 301);
    logger.debug("a source every minute " + fast);
    Test.assertMessage(fast[2] == 0, "a source every minute: never \"---\"");
    Test.assertMessage(fast[0] <= 420, "a source every minute: 5 min after the fetch: " + fast[0]);
    return true;
}

// what a run or the app's start registers (#217): the expiry, then 5 min from now, then the Duration, so a refused
// Moment never leaves the background without a next run; nothing when the right Moment stands
(:test)
function slotsExpiryPlan(logger as Logger) as Boolean {
    var now = 100000;
    var d = -1;
    Test.assertEqualMessage(Expiry.plan(null, now, now - 61, now + 240, now).toString(), [now + 300, d].toString(),
        "a temporal run, nothing registered (its Moment ran): 5 min after it, else the Duration");
    Test.assertEqualMessage(Expiry.plan(null, null, now - 61, now + 240, now).toString(), [now + 240, now + 300, d].toString(),
        "the app's start (the watch tells no last run): the expiry, else 5 min from now, else the Duration");
    Test.assertEqualMessage(Expiry.plan(d, now - 120, now - 31, now + 270, now).toString(), [now + 270, now + 300, d].toString(),
        "a push while the Duration stands: the expiry replaces it");
    Test.assertEqualMessage(Expiry.plan(now + 270, now - 120, now - 31, now + 270, now).size(), 0,
        "the expiry already registered: left alone");
    Test.assertEqualMessage(Expiry.plan(now + 200, now - 120, now - 31, now + 270, now).toString(), [now + 270, now + 300, d].toString(),
        "a newer reading: its own expiry");
    Test.assertEqualMessage(Expiry.plan(now - 3600, null, null, null, now).toString(), [now + 300, d].toString(),
        "a Moment that never ran: 5 min from now");
    Test.assertEqualMessage(Expiry.plan(now + 30, null, now - 430, now - 129, now).size(), 0,
        "the app opened while an old value waits for its run: the run stays, not 5 min from now");
    return true;
}

// what Garmin's notification offers for each ring item
(:test)
function slotsAlertChoices(logger as Logger) as Boolean {
    var t = Alerts.TREAT;
    var l = Alerts.LESS;
    var u = Alerts.USUAL;
    var m = Alerts.MUTE30;
    Test.assertEqual((Alerts.choices({"k" => "low", "side" => "low", "less" => true, "relaxed" => false})).toString(), ([t, l, m]).toString());
    Test.assertEqual((Alerts.choices({"k" => "low", "side" => "low", "less" => false, "relaxed" => true})).toString(), ([t, u, m]).toString());
    Test.assertEqual((Alerts.choices({"k" => "high", "side" => "high", "less" => false, "relaxed" => false})).toString(), ([t, m]).toString());
    Test.assertEqual((Alerts.choices({"k" => "no_data", "side" => "none", "less" => false, "relaxed" => false})).toString(), ([]).toString());
    // a new kind is announced once; one that went and came back again
    var T = SlotCases.T;
    var p = SlotCases.payload(62, 30, "mgdl");
    p.put("ring", [{"k" => "low", "side" => "low", "less" => true, "relaxed" => false}]);
    SlotCases.take(p);
    Application.Storage.deleteValue(Alerts.RUNG);
    Test.assertEqual((Ring.kinds(Alerts.news(Link.payload(), Link.skew, T))).toString(), (["low"]).toString());
    Test.assertEqual(Alerts.news(Link.payload(), Link.skew, T + 60).size(), 0);
    Test.assertEqualMessage(Alerts.news(Link.payload(), Link.skew, T + 400).size(), 0, "the reading aged: nothing rings");
    Test.assertEqualMessage((Ring.kinds(Alerts.news(Link.payload(), Link.skew, T + 60))).toString(), (["low"]).toString(), "rings again: new");
    Application.Storage.deleteValue(Alerts.RUNG);
    Link.reset();
    return true;
}

// the notification's icon: the alert's colour (a level alert its band, a rate alert the value's, no data grey), as the
// app's alert screen; its trend words from THE trend's band
(:test)
function slotsAlertIcon(logger as Logger) as Boolean {
    var b = [55, 70, 140, 180, 250, 300];
    Test.assertEqual(Alerts.colour("high", 207, b), "high");
    Test.assertEqual(Alerts.colour("very_low", 50, b), "veryLow");
    Test.assertEqual(Alerts.colour("extremely_high", 320, b), "extremelyHigh");
    Test.assertEqualMessage(Alerts.colour("falling_fast", 120, b), "tight", "a rate alert: the value's band");
    Test.assertEqual(Alerts.colour("rising_fast", 180, b), "high");
    Test.assertEqual(Alerts.colour("rising_fast", 179, b), "target");
    Test.assertEqual(Alerts.colour("falling_fast", 55, b), "veryLow");
    Test.assertEqual(Alerts.colour("rising_fast", 301, b), "extremelyHigh");
    Test.assertEqual(Alerts.colour("no_data", 120, b), "grey");
    Test.assertEqual(Alerts.colour("falling_fast", null, b), "grey");
    Test.assert(Alerts.trend(1) == Rez.Strings.TrendRising);
    Test.assert(Alerts.trend(-3) == Rez.Strings.TrendFallingVeryFast);
    Test.assert(Alerts.trend(null) == null);
    return true;
}

// CGM-GB-data's times round toward earlier: 2^30 + 100 is nearest the Float 2^30 + 128 (later); it gives 2^30
(:test)
function slotsTimesNeverLater(logger as Logger) as Boolean {
    var b = 1073741824;
    Test.assertMessage((b + 100).toFloat().toLong() > (b + 100).toLong(), "a plain toFloat rounds this one later");
    Test.assertMessage(Slots.earlier(b + 100).toLong() == b.toLong(), "earlier: the step before");
    Test.assertMessage(Slots.earlier(b + 128).toLong() == (b + 128).toLong(), "a Float time stays");
    Test.assertMessage(Slots.earlier(1794825276).toLong() <= 1794825276l, "today's times: never later");
    Test.assertMessage(1794825276l - Slots.earlier(1794825276).toLong() < 128, "under 128 s earlier");
    Test.assertMessage(Slots.earlier(1000).toLong() == 1000l, "small numbers exact");
    return true;
}
