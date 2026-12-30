// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Lang;
import Toybox.Test;

// THE SEAM: what AuraData.current() hands the face, from the shared link's payload (SukraraFaceCases).
(:test)
function linkSeamReading(logger as Logger) as Boolean {
    var cases = SukraraFaceCases.cases();
    var now = SukraraFaceCases.NOW;
    Link.reset();
    AuraData._cache = null;
    Test.assert(AuraData.reading(now) == null);
    // in range: the watch clock 2 min behind the phone moves every time 2 min back (the age is the phone's)
    var first = (cases[0] as Dictionary).get("payload") as Dictionary;
    Link.accept(first, now - 120);
    var r = AuraData.reading(now - 90) as AuraReading;
    Test.assertEqualMessage(r.readAt, now - 30 - 120, "reading time on the watch clock");
    Test.assertEqualMessage(r.mgdl, 112, "value");
    Test.assertEqualMessage(r.status, "none", "no pill");
    Test.assertEqualMessage((r.history as Array).size(), 36, "history");
    Test.assertEqualMessage(((r.lastItems as Array)[0] as Array)[0], "rapid", "last treatment");
    Test.assertEqualMessage(r.tir, 82, "time in range");
    for (var i = 0; i < cases.size(); i++) {
        var k = cases[i] as Dictionary;
        var name = k.get("name") as String;
        Link.reset();
        AuraData._cache = null;
        Link.accept(k.get("payload"), now);
        r = AuraData.reading(now) as AuraReading;
        if (name.find("still sending") != null) {
            Test.assertEqualMessage(r.sensor, "endedSending", name);
        } else if (name.find("nothing paired") != null) {
            Test.assertEqualMessage(r.sensor, "none", name);
        } else if (name.find("Mute all") != null) {
            Test.assertEqualMessage(r.status, "muted", name);
            Test.assertMessage(r.statusUntil == null, name);
        } else if (name.find("high, insulin") != null) {
            Test.assertEqualMessage(r.status, "quiet", name);
            Test.assertEqualMessage(r.statusUntil, now + 2700, name);
            // the quiet ran out: no pill until the phone says what follows
            Test.assertEqualMessage((AuraData.reading(now + 2700) as AuraReading).status, "none", name);
        } else if (name.find("a meal") != null) {
            Test.assertEqualMessage((r.lastItems as Array).size(), 2, name);
            Test.assertEqualMessage(r.lastAt, now - 2100, name);
            // the insulin's quiet ends with the phone away: the carbs no longer ride along; 4 h on, nothing
            Test.assertEqualMessage(((AuraData.reading(now + 1500) as AuraReading).lastItems as Array).size(), 1, name);
            Test.assertMessage((AuraData.reading(now + 12300) as AuraReading).lastItems == null, name);
        } else if (name.find("warming up") != null) {
            Test.assertEqualMessage(r.sensor, "warmup", name);
            Test.assertEqualMessage(r.warmUntil, now + 2520, name);
        }
    }
    // a source every 5 minutes (#418): the seam strikes when Sukrara says, and an ended sensor's last value stays as long
    var slow = null;
    for (var i = 0; i < cases.size(); i++) {
        if (((cases[i] as Dictionary).get("name") as String).find("a 5-minute source") == 0) {
            slow = (cases[i] as Dictionary).get("payload") as Dictionary;
        }
    }
    var was = (slow as Dictionary).get("sensor");
    var old = ((slow as Dictionary).get("g") as Dictionary).get("old") as Number;
    slow.put("sensor", {"s" => "ended"});
    Link.reset();
    AuraData._cache = null;
    Link.accept(slow, now);
    r = AuraData.reading(old - 1) as AuraReading;
    Test.assertMessage(!r.old && r.sensor.equals("endedSending"), "ended, its last value not old yet: 7:05");
    r = AuraData.reading(old) as AuraReading;
    Test.assertMessage(r.old && r.sensor.equals("ended"), "ended, its last value old");
    slow.put("sensor", was);
    // a payload of a newer version (THE VERSION RULE): its glucose alone, no sensor, the face is the app to update
    Link.reset();
    AuraData._cache = null;
    var newer = {} as Dictionary<String, Object?>;
    var ks = first.keys();
    for (var i = 0; i < ks.size(); i++) {
        newer.put(ks[i] as String, first.get(ks[i]));
    }
    newer.put("v", SukraraFace.VERSION + 1);
    Link.accept(Link.readable(newer), now);
    r = AuraData.reading(now) as AuraReading;
    Test.assertEqualMessage(r.mgdl, 112, "the newer payload's glucose");
    Test.assertEqualMessage(r.status, "none", "no pill from a newer payload");
    Test.assertMessage(r.history == null && r.lastItems == null && r.tir == null && r.sensorEnds == null, "its glucose alone");
    Test.assertEqualMessage(Link.update(), SukraraFace.UPDATE_APP, "the face is the app to update");
    Link.reset();
    AuraData._cache = null;
    logger.debug("seam ok");
    return true;
}
