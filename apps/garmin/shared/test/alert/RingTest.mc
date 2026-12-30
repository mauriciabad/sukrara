// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Lang;
import Toybox.Test;

// The ring decision every app makes (shared/alert Ring): what rings at a watch time, what is new since the kinds an app
// last announced, what logging answers it. apps/garmin/tools/link-test.sh app | field.
(:test)
function ringUntilTheReadingIsOld(logger as Logger) as Boolean {
    var t = 1794823776;
    var low = {"k" => "low", "side" => "low", "relaxed" => false, "less" => true};
    var nodata = {"k" => "no_data", "side" => "none", "relaxed" => false, "less" => false};
    var p = {"g" => {"t" => t, "v" => 62, "old" => t + 421}, "ring" => [low, nodata]};
    Test.assertEqual((Ring.kinds(Ring.now(p, t + 60, 0))).toString(), (["low", "no_data"]).toString());
    Test.assertEqualMessage((Ring.kinds(Ring.now(p, t + 420, 0))).toString(), (["low", "no_data"]).toString(), "until Sukrara says it is old");
    Test.assertEqualMessage((Ring.kinds(Ring.now(p, t + 421, 0))).toString(), (["no_data"]).toString(), "old: only no data");
    Test.assertEqualMessage((Ring.kinds(Ring.now(p, t + 301, 120))).toString(), (["no_data"]).toString(), "the phone's clock ahead: older");
    Test.assertEqualMessage(Ring.now({"g" => null, "ring" => [nodata]}, t, 0).size(), 1, "no reading: no data rings");
    Test.assertEqualMessage(Ring.now({"g" => null, "ring" => [low]}, t, 0).size(), 0, "no reading: nothing else");
    Test.assertEqualMessage(Ring.now(null, t, 0).size(), 0, "no payload");
    Test.assertEqualMessage(Ring.now({"g" => {"t" => t, "v" => 62}}, t, 0).size(), 0, "the face's profile: no ring");
    return true;
}

// the app's and the data field's cases (payload/cases.json `watch`): the step the value is at and what the wrist rings,
// for a source every minute and one every 5 minutes (#418)
(:test)
function ringEveryCase(logger as Logger) as Boolean {
    var ok = true;
    var checked = 0;
    var cases = Link.PROFILE.equals("app") ? SukraraFaceCases.app() : SukraraFaceCases.field();
    for (var c = 0; c < cases.size(); c++) {
        var k = cases[c] as Dictionary;
        var checks = k.get("watch");
        for (var w = 0; checks instanceof Array && w < checks.size(); w++) {
            var check = checks[w] as Dictionary;
            var at = SukraraFaceCases.NOW + (check.get("at") as Number);
            Link.reset();
            Link.accept(k.get("payload"), SukraraFaceCases.NOW);
            var got = SukraraFaceExpect.inputs(Link.inputs(at) as SukraraFace.Reading, Link.skew);
            got.put("ring", Ring.kinds(Ring.now(Link.payload(), at, Link.skew)));
            ok = SukraraFaceExpect.check(k.get("name") + " @" + check.get("at"), check.get("expect") as Dictionary, got, logger) && ok;
            // the input of the app's surfaces and the field strikes with it
            Test.assertEqualMessage(Readings.input(at).old, !"late".equals((check.get("expect") as Dictionary).get("freshness")), k.get("name") + ": the input");
            checked++;
        }
    }
    Link.reset();
    Test.assertMessage(checked > 3, "the profile's cases have watch checks");
    return ok;
}

(:test)
function ringNewKinds(logger as Logger) as Boolean {
    var low = {"k" => "low", "side" => "low"};
    var falling = {"k" => "falling_fast", "side" => "low"};
    Test.assertEqualMessage((Ring.kinds(Ring.fresh([low], []))).toString(), (["low"]).toString(), "first seen: new");
    Test.assertEqualMessage(Ring.fresh([low], ["low"]).size(), 0, "still ringing: not again");
    Test.assertEqualMessage((Ring.kinds(Ring.fresh([low, falling], ["low"]))).toString(), (["falling_fast"]).toString(), "another kind: new");
    Test.assertEqualMessage((Ring.kinds(Ring.fresh([low], ["very_low"]))).toString(), (["low"]).toString(), "very low went, low came: new");
    Test.assertEqual(Ring.treatment("low"), "carbs");
    Test.assertEqual(Ring.treatment("high"), "rapid");
    Test.assertMessage(Ring.treatment("none") == null, "no data: none");
    return true;
}
