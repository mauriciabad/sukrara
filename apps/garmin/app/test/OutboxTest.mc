// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Application;
import Toybox.Lang;
import Toybox.Test;
import Toybox.Time;

// The watch app's outbox against contracts/watchface/payload entries.json and mutes.json (WriteCases, generated): the
// signed text and the HMAC of every case, the fields as sent, the amounts as the phone stores them, and what every
// answer does to the outbox. apps/garmin/tools/link-test.sh app.
(:test)
module OutboxCases {
    // the outbox item a case's request was made from
    function item(body as Dictionary, mute as Boolean) as Dictionary {
        if (!body.hasKey("k") && !body.hasKey("do")) {
            return {"w" => "u", "id" => body.get("id"), "st" => "new", "c" => WriteCases.NOW}; // an undo
        }
        // a mute's c is sent (the watch's clock is the phone's here); an entry's only says when it was confirmed
        var c = body.get("c");
        var it = {"w" => mute ? "m" : "e", "id" => body.get("id"), "st" => "new",
            "c" => c instanceof String ? c.toNumber() : WriteCases.NOW};
        var fields = mute ? ["do", "side", "min"] : ["k", "a", "t", "f"];
        for (var i = 0; i < fields.size(); i++) {
            it.put(fields[i], body.get(fields[i]));
        }
        if ("1".equals(body.get("late"))) {
            it.put("late", "1"); // it waited for its key (Outbox.received)
        }
        return it;
    }

    function all() as Array {
        var out = [] as Array;
        var e = WriteCases.entries();
        for (var i = 0; i < e.size(); i++) {
            out.add([e[i], false]);
        }
        var m = WriteCases.mutes();
        for (var i = 0; i < m.size(); i++) {
            out.add([m[i], true]);
        }
        var u = WriteCases.undos();
        for (var i = 0; i < u.size(); i++) {
            out.add([u[i], false]);
        }
        return out;
    }

    // a fresh outbox holding [it], with the fixtures' key
    function start(it as Dictionary) as Void {
        Outbox.reset();
        Application.Storage.setValue(Outbox.KEY, WriteCases.KEY);
        Outbox.save([it] as Array<Dictionary>);
    }

    // the first case of [list] the phone answers [r]
    function answered(list as Array, r as String) as Dictionary {
        for (var i = 0; i < list.size(); i++) {
            if (r.equals(((list[i] as Dictionary).get("answer") as Dictionary).get("r"))) {
                return list[i] as Dictionary;
            }
        }
        throw new Lang.InvalidValueException(r);
    }
}

// every case's signed text is the watch's, and every case the phone accepts is signed as the watch signs it
(:test)
function outboxSignsEveryCase(logger as Logger) as Boolean {
    var ok = true;
    var all = OutboxCases.all();
    for (var i = 0; i < all.size(); i++) {
        var c = all[i][0] as Dictionary;
        var body = c.get("body") as Dictionary;
        // a write of another version (or of the builds before writes said one) is another app's, not this one's
        if (!SukraraFace.VERSION.toString().equals(body.get("v"))) {
            continue;
        }
        // nor is a mute that doesn't say when it was pressed, or an entry that doesn't say whether it waited for its key
        // (the builds before 26 December 2026)
        if (body.hasKey("do") && !body.hasKey("c") || body.hasKey("k") && !body.hasKey("late")) {
            continue;
        }
        var it = OutboxCases.item(body, all[i][1] as Boolean);
        var text = Outbox.signed(it, body.get("s") as String);
        if (!text.equals(c.get("signed"))) {
            logger.error(c.get("name") + ": signed " + text + ", the case says " + c.get("signed"));
            ok = false;
        }
        if ("sig".equals((c.get("answer") as Dictionary).get("r"))) {
            continue;
        }
        var sent = Outbox.params(it, (body.get("s") as String).toNumber(), WriteCases.KEY);
        var keys = body.keys();
        for (var k = 0; k < keys.size(); k++) {
            if (!body.get(keys[k]).equals(sent.get(keys[k]))) {
                logger.error(c.get("name") + ": " + keys[k] + " = " + sent.get(keys[k]) + ", the case sends " + body.get(keys[k]));
                ok = false;
            }
        }
        if (sent.size() != body.size()) {
            logger.error(c.get("name") + ": " + sent.size() + " fields, the case sends " + body.size());
            ok = false;
        }
    }
    return ok;
}

// what the phone stored is the amount as the watch writes it (insulin one decimal at most, whole grams)
(:test)
function outboxAmountsAsThePhoneStores(logger as Logger) as Boolean {
    var ok = true;
    var e = WriteCases.entries();
    for (var i = 0; i < e.size(); i++) {
        var c = e[i] as Dictionary;
        var s = c.get("stores");
        if (!(s instanceof Dictionary)) {
            continue;
        }
        var a = Outbox.amount(s.get("k") as String, (s.get("a") as Numeric).toFloat());
        if (a.toFloat() != (s.get("a") as Numeric).toFloat() || a.find(".0") != null) {
            logger.error(c.get("name") + ": " + a);
            ok = false;
        }
    }
    Test.assertEqual(Outbox.amount("rapid", 4.5), "4.5");
    Test.assertEqual(Outbox.amount("long", 14.0), "14");
    Test.assertEqual(Outbox.amount("carbs", 30.0), "30");
    return ok;
}

// THE ANSWER RULE, one answer of each kind from the fixtures
(:test)
function outboxEveryAnswer(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    var e = WriteCases.entries();
    var m = WriteCases.mutes();
    // [r] from [list]: the outbox after the phone's answer, and the rule's go-on
    var gone = ["stored", "known", "id", "kind", "amount", "when", "off"];
    for (var i = 0; i < gone.size(); i++) {
        var c = OutboxCases.answered(e, gone[i]);
        var it = OutboxCases.item(c.get("body") as Dictionary, false);
        OutboxCases.start(it);
        Test.assertMessage(Outbox.answer(it.get("id"), 200, c.get("answer"), now), gone[i] + ": goes on");
        Test.assertEqualMessage(Outbox.items().size(), 0, gone[i] + ": leaves the outbox");
        // logged, or kept to be said until somebody has seen that it wasn't
        var lost = Outbox.wasLost(it.get("id") as String);
        Test.assertEqualMessage(lost, i > 1, gone[i] + ": Not logged");
        Test.assertEqualMessage("" + Sending.state(now), i > 1 ? "lost" : i == 0 ? "sent" : "null", gone[i] + ": what the glance says");
    }
    var mgone = ["done", "known", "action", "id", "when"];
    for (var i = 0; i < mgone.size(); i++) {
        var c = OutboxCases.answered(m, mgone[i]);
        var it = OutboxCases.item(c.get("body") as Dictionary, true);
        OutboxCases.start(it);
        Outbox.answer(it.get("id"), 200, c.get("answer"), now);
        Test.assertEqualMessage(Outbox.items().size(), 0, "mute " + mgone[i] + ": leaves the outbox");
        Test.assertEqualMessage(Outbox.lost().size(), 0, "mute " + mgone[i] + ": no dose");
    }
    // stored: Sent, and the person hears Logged
    var c = OutboxCases.answered(e, "stored");
    var it = OutboxCases.item(c.get("body") as Dictionary, false);
    OutboxCases.start(it);
    Outbox.answer(it.get("id"), 200, c.get("answer"), now);
    Test.assertEqualMessage(Sending.state(now + 60), "sent", "Sent after stored");
    Test.assertMessage(Sending.state(now + Outbox.SENT_SHOWN_S) == null, "then nothing");
    Test.assertEqualMessage(Outbox.said(it.get("id") as String), "stored", "Logged");
    // when / off: dropped, and the person is told why
    var told = ["when", "off"];
    for (var i = 0; i < told.size(); i++) {
        c = OutboxCases.answered(e, told[i]);
        it = OutboxCases.item(c.get("body") as Dictionary, false);
        OutboxCases.start(it);
        Outbox.answer(it.get("id"), 200, c.get("answer"), now);
        Test.assertEqualMessage(Outbox.said(it.get("id") as String), told[i], told[i] + ": told");
    }
    // sig: kept, not sent again until a push brings a key
    c = OutboxCases.answered(e, "sig");
    it = OutboxCases.item(c.get("body") as Dictionary, false);
    OutboxCases.start(it);
    Outbox.answer(it.get("id"), 200, c.get("answer"), now);
    Test.assertEqualMessage(Outbox.items().size(), 1, "sig: kept");
    Test.assertMessage(Outbox.next(now) == null, "sig: waits");
    Test.assertEqualMessage(Sending.state(now), "wait", "Waiting for the phone");
    Outbox.received({"sent" => now, "key" => WriteCases.KEY}, now);
    Test.assertMessage(Outbox.next(now) == null, "the same key: still waits");
    Outbox.received({"sent" => now, "key" => "ff" + WriteCases.KEY.substring(2, 64)}, now);
    Test.assertEqualMessage((Outbox.next(now) as Dictionary).get("id"), it.get("id"), "a new key: sent again");
    // clock: the phone's now becomes the lead, and it goes again
    c = OutboxCases.answered(e, "clock");
    it = OutboxCases.item(c.get("body") as Dictionary, false);
    OutboxCases.start(it);
    Outbox.flush(null);
    var phone = (c.get("answer") as Dictionary).get("now") as Number;
    Test.assertMessage(Outbox.answer(it.get("id"), 200, c.get("answer"), now - 400), "clock: again");
    Test.assertEqualMessage(Outbox.lead(), phone - (now - 400), "clock: the lead from the phone's now");
    Test.assertEqualMessage((Outbox.next(now) as Dictionary).get("id"), it.get("id"), "clock: kept, sent again");
    Outbox.answer(it.get("id"), 200, c.get("answer"), now);
    Test.assertMessage(!Outbox.answer(it.get("id"), 200, c.get("answer"), now), "clock: twice at most per flush");
    // pen: waits for the person; Log anyway sends it again with f = 1, Cancel drops it
    c = OutboxCases.answered(e, "pen");
    it = OutboxCases.item(c.get("body") as Dictionary, false);
    OutboxCases.start(it);
    Outbox.answer(it.get("id"), 200, c.get("answer"), now);
    Test.assertEqualMessage(Sending.state(now), "ask", "pen: the person is asked");
    Test.assertMessage(Outbox.next(now) == null, "pen: not sent meanwhile");
    Outbox.pen(it.get("id") as String, true);
    var again = Outbox.next(now) as Dictionary;
    Test.assertEqualMessage(again.get("f"), "1", "Log anyway: f = 1");
    Test.assertMessage(Outbox.signed(again, "1").find("|1|1") != null, "Log anyway: f signed");
    Outbox.answer(it.get("id"), 200, c.get("answer"), now);
    Outbox.pen(it.get("id") as String, false);
    Test.assertEqualMessage(Outbox.items().size(), 0, "Cancel: dropped");
    // v: the phone speaks another version: kept, not sent again until a payload of this version comes; the screen and
    // the glance say to update Sukrara on the phone (the answer's v is older)
    c = OutboxCases.answered(e, "v");
    it = OutboxCases.item(c.get("body") as Dictionary, false);
    OutboxCases.start(it);
    Link.reset();
    Test.assertMessage(!Outbox.answer(it.get("id"), 200, {"id" => it.get("id"), "r" => "v", "v" => 4}, now), "v: stop");
    Test.assertEqualMessage(Outbox.items().size(), 1, "v: kept");
    Test.assertMessage(Outbox.next(now) == null, "v: waits");
    Test.assertEqualMessage(Sending.state(now), "update", "v: Waiting, update Sukrara");
    Test.assertEqualMessage(Link.update(), SukraraFace.UPDATE_PHONE, "v: an older phone");
    Outbox.received({"sent" => now}, now);
    Test.assertMessage(Outbox.next(now) == null, "still another version: still waits");
    Link.readable({"v" => SukraraFace.VERSION, "p" => Link.PROFILE, "sent" => now});
    Outbox.received({"sent" => now}, now);
    Test.assertEqualMessage((Outbox.next(now) as Dictionary).get("id"), it.get("id"), "a payload of this version: sent again");
    Link.reset();
    // no phone, an old phone, another entry's answer: kept, stop for now
    c = OutboxCases.answered(e, "stored");
    it = OutboxCases.item(c.get("body") as Dictionary, false);
    var codes = [-104, -300, 404, -400];
    for (var i = 0; i < codes.size(); i++) {
        OutboxCases.start(it);
        Test.assertMessage(!Outbox.answer(it.get("id"), codes[i], null, now), codes[i] + ": stop");
        Test.assertEqualMessage(Outbox.items().size(), 1, codes[i] + ": kept");
    }
    OutboxCases.start(it);
    Test.assertMessage(!Outbox.answer(it.get("id"), 200, {"id" => "another", "r" => "stored"}, now), "another id: stop");
    Test.assertEqualMessage(Outbox.items().size(), 1, "another id: kept");
    Outbox.reset();
    return true;
}

// a payload whose tx has the entry's id (its first 8 characters): the answer was lost after the phone stored it
(:test)
function outboxSeenInThePayload(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    var it = Outbox.entry("rapid", 4.5, now);
    OutboxCases.start(it);
    Outbox.received({"sent" => now + 30, "tx" => {"t" => [now], "k" => ["rapid"], "a" => [4.5], "i" => ["0b6c1f5e"]}}, now);
    Test.assertEqualMessage(Outbox.items().size(), 1, "another entry's id: kept");
    Test.assertEqualMessage(Outbox.lead(), 30, "the lead from the payload's sent");
    Outbox.received({"sent" => now, "tx" => {"i" => [(it.get("id") as String).substring(0, 8)]}}, now);
    Test.assertEqualMessage(Outbox.items().size(), 0, "its id: gone");
    Outbox.reset();
    return true;
}

// the watch's ids: lowercase UUID v4, new each time; an entry's time on the phone's clock
(:test)
function outboxIds(logger as Logger) as Boolean {
    Outbox.reset();
    var a = Outbox.uuid();
    var b = Outbox.uuid();
    Test.assertEqual(a.length(), 36);
    Test.assertMessage(!a.equals(b), "new each time");
    Test.assertEqual(a.substring(14, 15), "4");
    Test.assertMessage("89ab".find(a.substring(19, 20)) != null, "the variant");
    Test.assertEqual(a, a.toLower());
    Test.assertEqual(a.substring(8, 9) + a.substring(13, 14) + a.substring(18, 19) + a.substring(23, 24), "----");
    Outbox.received({"sent" => 1000 + 90}, 1000);
    var e = Outbox.entry("carbs", 45.0, 900);
    Test.assertEqual(Outbox.taken(e), "990");
    Test.assertEqual(e.get("a"), "45");
    Outbox.reset();
    return true;
}

// Undo (undos.json): what every answer does to the undo, and an undo waits for its entry's stored / known
(:test)
function outboxUndo(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    var u = WriteCases.undos();
    // done / gone / unknown (it never arrived): Undone; off / foreign: Not undone, and never sent once more
    var said = {"done" => "done", "gone" => "done", "off" => "off", "unknown" => "done", "foreign" => "foreign"};
    var rs = said.keys();
    for (var i = 0; i < rs.size(); i++) {
        var c = OutboxCases.answered(u, rs[i] as String);
        var it = OutboxCases.item(c.get("body") as Dictionary, false);
        OutboxCases.start(it);
        Application.Storage.deleteValue(Outbox.NOTE);
        Test.assertMessage(Outbox.answer(it.get("id"), 200, c.get("answer"), now), rs[i] + ": goes on");
        Test.assertEqualMessage(Outbox.items().size(), 0, rs[i] + ": leaves the outbox");
        var r = Outbox.said(it.get("id") as String);
        Test.assertMessage((said.get(rs[i]) as String).equals(r), rs[i] + ": told " + r);
        var v = new LogView("rapid", 0);
        v.id = it.get("id") as String;
        v.item = it;
        v.state = "undoing";
        v.undone();
        v.stopTimer();
        Test.assertEqualMessage(v.state, "said", rs[i] + ": the screen's word");
        Test.assertEqualMessage(v.saidText, "done".equals(r) ? "Undone" : "Not undone", rs[i] + ": which");
        Test.assertEqualMessage(Outbox.items().size(), 0, rs[i] + ": not sent again");
    }
    // sig: kept until a key
    var c = OutboxCases.answered(u, "sig");
    var it = OutboxCases.item(c.get("body") as Dictionary, false);
    OutboxCases.start(it);
    Outbox.answer(it.get("id"), 200, c.get("answer"), now);
    Test.assertEqualMessage(Outbox.items().size(), 1, "undo sig: kept");
    // the undo waits while its entry is in the outbox, and goes once the entry left it
    var e = OutboxCases.answered(WriteCases.entries(), "stored");
    var entry = OutboxCases.item(e.get("body") as Dictionary, false);
    OutboxCases.start(entry);
    Outbox.add(Outbox.undo(entry.get("id") as String, "rapid", "4.5", now));
    Test.assertEqualMessage((Outbox.next(now) as Dictionary).get("w"), "e", "the entry first");
    Outbox.answer(entry.get("id"), 200, e.get("answer"), now);
    var next = Outbox.next(now) as Dictionary;
    Test.assertEqualMessage(next.get("w"), "u", "then its undo");
    Test.assertEqualMessage(next.get("id"), entry.get("id"), "by the entry's id");
    var sent = Outbox.params(next, now, WriteCases.KEY);
    Test.assertEqualMessage(sent.size(), 4, "v, id, s, mac");
    Outbox.reset();
    return true;
}

// what silences doesn't wait: 10 min without the phone and it leaves the outbox unsent, whatever build put it there;
// an entry and what brings alerts back wait on
(:test)
function outboxNoOldMute(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    var acts = ["mute", "less", "unmute", "usual"];
    for (var i = 0; i < acts.size(); i++) {
        var it = Outbox.mute(acts[i], "low", i == 0 ? 30 : 0);
        it.put("c", now - 600);
        OutboxCases.start(it);
        Test.assertMessage(Outbox.next(now) != null, acts[i] + " after 10 min: goes");
        var late = Outbox.next(now + 1);
        var silences = i < 2;
        Test.assertMessage((late == null) == silences, acts[i] + " a second later");
        Test.assertEqualMessage(Outbox.items().size(), silences ? 0 : 1, acts[i] + " a second later: in the outbox");
    }
    var old = Outbox.entry("rapid", 4.5, now - 3600);
    old.put("c", now - 3600);
    OutboxCases.start(old);
    Test.assertMessage(Outbox.next(now) != null, "an entry of an hour ago: goes");
    Outbox.reset();
    return true;
}

// a mute says muted only once the phone did it: while it waits and when it is refused, the watch says so (#429)
(:test)
function muteSaysWhatBecameOfIt(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    var m = WriteCases.mutes();
    var said = {"done" => null, "known" => null, "when" => Rez.Strings.NotSentShort, "action" => Rez.Strings.NotSentShort};
    var rs = said.keys();
    for (var i = 0; i < rs.size(); i++) {
        var c = OutboxCases.answered(m, rs[i] as String);
        var it = OutboxCases.item(c.get("body") as Dictionary, true);
        OutboxCases.start(it);
        var id = it.get("id") as String;
        Test.assertMessage(AppMute.failed(id) == Rez.Strings.SendWait, rs[i] + ": waiting before the answer");
        Outbox.answer(id, 200, c.get("answer"), now);
        Test.assertMessage(AppMute.failed(id) == said.get(rs[i]), rs[i] + ": said after it");
        Test.assertEqualMessage(Outbox.said(id), rs[i], rs[i] + ": the phone's word is kept");
    }
    Outbox.reset();
    return true;
}

// a dose is logged when it was taken, also when it was confirmed while the watch had the phone's clock wrong: a message that
// Garmin held back for 8 h had said it, until the phone's clock answer
(:test)
function outboxTimeByTheLeadOfNow(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    Outbox.reset();
    Outbox.received({"sent" => now - 28800}, now);
    var it = Outbox.entry("rapid", 4.5, now - 60);
    Outbox.add(it);
    Test.assertMessage(Outbox.answer(it.get("id"), 200, {"id" => it.get("id"), "r" => "clock", "now" => now}, now), "clock: again");
    var sent = Outbox.params(Outbox.next(now) as Dictionary, now, WriteCases.KEY);
    Test.assertEqualMessage(sent.get("t"), (now - 60).toString(), "a minute ago, not 8 h");
    Test.assertMessage(Outbox.signed(it, "1").find("|" + (now - 60) + "|1|") != null, "and signed so");
    // one that a build from before kept has its time already
    Test.assertEqualMessage(Outbox.taken({"t" => "990"}), "990", "kept by the build before");
    Outbox.reset();
    return true;
}

// the phone asked about an entry while nobody looked (Already logged by your pen?): the app asks it when it opens
(:test)
function logAsksWhatThePhoneAsked(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    var c = OutboxCases.answered(WriteCases.entries(), "pen");
    var it = OutboxCases.item(c.get("body") as Dictionary, false);
    OutboxCases.start(it);
    Test.assertMessage(Outbox.asked() == null, "nothing asked yet");
    Outbox.answer(it.get("id"), 200, c.get("answer"), now);
    var asked = Outbox.asked() as Dictionary;
    var v = new LogView(asked.get("k") as String, 1);
    v.ask(asked);
    Test.assertEqualMessage(v.state, "pen", "the question's screen");
    Test.assertEqualMessage(v.id, it.get("id"), "about that entry");
    Test.assertEqualMessage(v.at, ((c.get("body") as Dictionary).get("t") as String).toNumber(), "when it was taken");
    Test.assertMessage(v.penText.length() > 0, "what the pen logged");
    Test.assertEqualMessage(v.sel, 0, "Cancel first");
    Outbox.pen(v.id as String, false);
    Test.assertMessage(Outbox.asked() == null, "answered: not asked again");
    Outbox.reset();
    return true;
}

// an entry says that it waited for its key: the person saw Waiting for the phone with the phone there, and may have logged it
// on it (README "What waited for a key"). Waiting for the phone to be near is no such wait, however long
(:test)
function outboxSaysWhatWaitedForItsKey(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    var other = "ff" + WriteCases.KEY.substring(2, 64);
    Outbox.reset();
    // no key yet: the phone made one, and Garmin holds the push back. A fetch brings the glucose, never a key
    var a = Outbox.entry("rapid", 4.5, now - 7200);
    Outbox.add(a);
    Outbox.add(Outbox.mute("unmute", "low", 0));
    Outbox.received({"sent" => now - 3600}, now - 3600);
    Test.assertEqualMessage(Outbox.late(Outbox.items()[0]), "0", "no key, nothing to say yet");
    Outbox.received({"sent" => now, "key" => WriteCases.KEY}, now);
    var sent = Outbox.params(Outbox.next(now) as Dictionary, now, WriteCases.KEY);
    Test.assertEqualMessage(sent.get("id"), a.get("id"), "it goes with the key");
    Test.assertEqualMessage(sent.get("late"), "1", "and says that it waited for it");
    var text = Outbox.signed(Outbox.items()[0], "1");
    Test.assertEqualMessage(text.substring(text.length() - 6, text.length()), "|1|0|1", "signed: s, f, late");
    Test.assertMessage(!Outbox.params(Outbox.items()[1], now, WriteCases.KEY).hasKey("late"), "a mute says when, not that");
    // with the key: 8 hours without the phone, and the pushes after it bring the same key
    Outbox.save([] as Array<Dictionary>);
    Outbox.add(Outbox.entry("rapid", 2.0, now - 28800));
    Outbox.received({"sent" => now, "key" => WriteCases.KEY}, now);
    Test.assertEqualMessage(Outbox.params(Outbox.next(now) as Dictionary, now, WriteCases.KEY).get("late"), "0", "the phone was away");
    // another phone, or the same with a new key: what it couldn't check waited too
    var it = Outbox.items()[0];
    Outbox.answer(it.get("id"), 200, {"id" => it.get("id"), "r" => "sig"}, now);
    Outbox.received({"sent" => now, "key" => other}, now);
    Test.assertEqualMessage(Outbox.params(Outbox.next(now) as Dictionary, now, other).get("late"), "1", "a key it didn't have");
    // what silences was for the glucose the watch showed before that key, maybe another person's; what brings alerts back stays
    Outbox.save([] as Array<Dictionary>);
    Outbox.add(Outbox.mute("mute", "low", 30));
    Outbox.add(Outbox.mute("unmute", "high", 0));
    Outbox.received({"sent" => now, "key" => other}, now);
    Test.assertEqualMessage(Outbox.items().size(), 2, "the same key again");
    Outbox.received({"sent" => now, "key" => WriteCases.KEY}, now);
    Test.assertEqualMessage((Outbox.next(now) as Dictionary).get("do"), "unmute", "the mute doesn't go");
    Test.assertEqualMessage(Outbox.items().size(), 1, "nor stay");
    // the phone's question is answered now, by who sees it: no wait
    Outbox.reset();
    it = Outbox.entry("rapid", 4.0, now);
    OutboxCases.start(it);
    Outbox.answer(it.get("id"), 200, {"id" => it.get("id"), "r" => "pen", "pen" => {"t" => now, "a" => 4.0}}, now);
    Outbox.received({"sent" => now, "key" => other}, now);
    Outbox.pen(it.get("id") as String, true);
    Test.assertEqualMessage(Outbox.params(Outbox.next(now) as Dictionary, now, other).get("late"), "0", "Log anyway");
    Outbox.reset();
    return true;
}

// what wasn't logged is said on the watch until somebody has seen it: the glance's line, then the app's screen, gone with a press
(:test)
function notLoggedIsSaidUntilSeen(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    Outbox.reset();
    Outbox.received({"sent" => now + 30, "key" => WriteCases.KEY}, now);
    var a = Outbox.entry("rapid", 4.5, now - 3600);
    var b = Outbox.entry("carbs", 30.0, now - 1800);
    var c = Outbox.entry("long", 14.0, now);
    Outbox.add(a);
    Outbox.add(b);
    Outbox.add(c);
    Outbox.answer(a.get("id"), 200, {"id" => a.get("id"), "r" => "when"}, now);
    Test.assertEqualMessage(Sending.state(now), "lost", "before what still waits");
    Outbox.answer(b.get("id"), 200, {"id" => b.get("id"), "r" => "off"}, now);
    Outbox.answer(c.get("id"), 200, {"id" => c.get("id"), "r" => "stored", "e" => {}}, now);
    Test.assertEqualMessage(Sending.state(now), "lost", "before Sent");
    Test.assertMessage(!Outbox.wasLost(c.get("id") as String), "the third is in the log");
    var l = Outbox.lost();
    Test.assertEqualMessage(l.size(), 2, "both kept");
    Test.assertEqualMessage(l[0][0] + " " + l[0][1] + " " + l[0][2], "rapid 4.5 " + (now - 3600), "what and when, on the watch's clock");
    // the screen, as the app opens it: it stays until a press, one that is meant for it
    var v = new LogView("carbs", 0);
    v.notLogged();
    Test.assertEqualMessage(v.state, "lost", "its screen");
    v.seen();
    Test.assertEqualMessage(Outbox.lost().size(), 2, "a press as it comes up isn't for it");
    // one refused meanwhile, by the background, is still to be seen
    Outbox.add(c);
    Outbox.answer(c.get("id"), 200, {"id" => c.get("id"), "r" => "when"}, now);
    v._t0 -= 1000;
    v.back();
    Test.assertEqualMessage(Outbox.lost().size(), 1, "seen: the two it said");
    Test.assertMessage(Outbox.wasLost(c.get("id") as String), "not the one that came since");
    // logged with a tap on the phone's list: the next message has it, and nobody is sent to log it again
    Outbox.received({"sent" => now, "tx" => {"i" => ["0b6c1f5e"]}}, now);
    Test.assertEqualMessage(Sending.state(now), "lost", "another entry's id: still said");
    Outbox.received({"sent" => now, "tx" => {"i" => ["0b6c1f5e", (c.get("id") as String).substring(0, 8)]}}, now);
    Test.assertEqualMessage(Sending.state(now), "sent", "the glance's line goes");
    // more than the outbox holds: the oldest entry leaves it, and that is said too
    Outbox.reset();
    Outbox.add(a);
    for (var i = 0; i < Outbox.MAX; i++) {
        Outbox.add(Outbox.entry("carbs", 5.0, now));
    }
    Test.assertEqualMessage(Outbox.items().size(), Outbox.MAX, "full");
    Test.assertMessage(Outbox.wasLost(a.get("id") as String), "the oldest made room");
    Outbox.reset();
    return true;
}

// what the phone answers while the person looks: Not logged, on the same screen; an entry the next message already shows (its
// answer was lost) is Logged
(:test)
function logSaysWhatBecameOfTheEntry(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    var said = {"stored" => "done", "known" => "done", "when" => "lost", "off" => "lost", "amount" => "lost"};
    var rs = said.keys();
    for (var i = 0; i < rs.size(); i++) {
        var c = OutboxCases.answered(WriteCases.entries(), rs[i] as String);
        var it = OutboxCases.item(c.get("body") as Dictionary, false);
        OutboxCases.start(it);
        var v = new LogView("rapid", 0);
        v.id = it.get("id") as String;
        v.state = "sending";
        Outbox.answer(it.get("id"), 200, c.get("answer"), now);
        v.answered();
        Test.assertEqualMessage(v.state, said.get(rs[i]), rs[i] + ": the screen");
        v.stopTimer();
    }
    var e = Outbox.entry("rapid", 4.5, now);
    OutboxCases.start(e);
    var w = new LogView("rapid", 0);
    w.id = e.get("id") as String;
    w.state = "sending";
    Outbox.received({"sent" => now, "tx" => {"i" => [(e.get("id") as String).substring(0, 8)]}}, now);
    w.answered();
    Test.assertEqualMessage(w.state, "done", "in the phone's log: Logged");
    w.stopTimer();
    Outbox.reset();
    return true;
}

// the glance says Not logged whatever else it has to say (a pill, a late reading's time), inside its area and clear of the two
// places: on this watch, with its fonts, in the narrowest area any watch has (248 units)
(:test)
function glanceSaysNotLogged(logger as Logger) as Boolean {
    var ok = true;
    var text = AppWords.s(Rez.Strings.NotLogged);
    var all = SukraraFaceCases.app();
    AppDrawApp.measurer();
    AppDraw.glance = true;
    AppDraw.once = false;
    AppDraw.table = null;
    AppDraw.scale(GlanceFontTable.GS);
    var gw = AppDraw.gw;
    AppDraw.gw = 248.0;
    var drawn = 0;
    for (var i = 0; i < all.size(); i++) {
        var p = (all[i] as Dictionary).get("payload") as Dictionary;
        var sent = p.get("sent") as Number;
        for (var late = 0; late < 2; late++) {
            Link.reset();
            Outbox.reset();
            Link.accept(p, sent);
            Application.Storage.setValue(Outbox.LOST, [["rapid", "4.5", sent, "0b6c1f5e", "when"]]);
            var d = AppInput.build(sent + late * 120, false);
            if (d.g == null || d.noValue() || d.update != null) {
                continue; // no reading to stand beside: the app says it
            }
            var g = new AppG();
            AppParts.glance(g, d);
            var found = false;
            for (var j = 0; j < g.els.size(); j++) {
                var e = g.els[j] as Array;
                if ((e[0] as Number) == 5 && text.equals(e[3])) {
                    found = true;
                    var right = (e[1] as Numeric) + AppDraw.ww(text, AppDraw.GL);
                    if (right > -83 + 248) {
                        logger.error("case " + i + ": ends at " + right);
                        ok = false;
                    }
                }
            }
            drawn += 1;
            if (!found) {
                logger.error("case " + i + ", " + (late * 2) + " min later: not there");
                ok = false;
            }
        }
    }
    // its Spanish is wider: it has the row for itself where it needs it
    Test.assertMessage(AppDraw.ww("No registrado", AppDraw.GL) <= 248, "the Spanish fits the row");
    Test.assertMessage(drawn > 4, "some were drawn");
    AppDraw.gw = gw;
    AppDraw.release();
    AppDraw.glance = false;
    Outbox.reset();
    Link.reset();
    return ok;
}

// ---- what waits for the phone, seen and taken back (SPEC §6.1) -------------------------------------------------------------
(:test)
module WaitCases {
    // what a process that is about to send [it] has done up to its request (Outbox.sendNext)
    function onItsWay(it as Dictionary) as Void {
        Outbox._sending = it.get("id") as String;
        Outbox._w = it.get("w") as String;
        Outbox._first = it.get("tr") == null;
        Outbox.tried(true);
    }

    function start(it as Dictionary) as Dictionary {
        OutboxCases.start(it);
        return Outbox.items()[0];
    }

    // the texts of a display list
    function texts(g as AppG) as Array<String> {
        var out = [] as Array<String>;
        for (var i = 0; i < g.els.size(); i++) {
            var e = g.els[i] as Array;
            if ((e[0] as Number) == 5) {
                out.add(e[3] as String);
            }
        }
        return out;
    }
}

// Undo while it waits, the phone never reached: gone at once, and nothing of it goes later, by any process
(:test)
function takenBackBeforeItWasSent(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    var it = WaitCases.start(Outbox.entry("carbs", 5.0, now));
    var id = it.get("id") as String;
    // tried with no phone near: Garmin says it didn't go
    WaitCases.onItsWay(it);
    Test.assertMessage(Outbox.items()[0].get("tr") != null, "marked before it goes");
    Outbox.answer(id, -104, null, now);
    Test.assertMessage(Outbox.items()[0].get("tr") == null, "it didn't go");
    Test.assertEqualMessage(Outbox.back(id)[0], Outbox.OUT, "gone for good");
    Test.assertEqualMessage(Outbox.items().size(), 0, "nothing waits");
    Test.assertMessage(Sending.state(now) == null, "the glance says nothing");
    Test.assertEqualMessage(Outbox.lost().size(), 0, "and nobody hears Not logged");
    // the background read the outbox before that and writes it back: it looks before it sends
    Outbox.save([it] as Array<Dictionary>);
    Outbox._sending = null;
    var asked = Outbox.next(now) as Dictionary;
    Test.assertEqualMessage(asked.get("id"), id, "back in the outbox");
    Outbox.flush(null);
    Test.assertEqualMessage(Outbox.items().size(), 0, "never sent");
    Test.assertMessage(!Outbox.busy(), "nothing on its way");
    Outbox.reset();
    return true;
}

// Undo when it may have arrived (no answer, an answer still to come): its undo goes to the phone in its place
(:test)
function takenBackOnItsWay(logger as Logger) as Boolean {
    var now = WriteCases.NOW;
    var codes = [-2, -300, 503];
    for (var i = 0; i < codes.size(); i++) {
        var e = WaitCases.start(Outbox.entry("carbs", 5.0, now));
        WaitCases.onItsWay(e);
        Outbox.answer(e.get("id"), codes[i], null, now);
        var r = Outbox.back(e.get("id") as String);
        Test.assertEqualMessage(r[0], Outbox.GOES, codes[i] + ": it may be there");
        var u = Outbox.next(now) as Dictionary;
        Test.assertEqualMessage(u.get("w") + " " + u.get("id"), "u " + e.get("id"), codes[i] + ": its undo goes");
        Test.assertEqualMessage(u.get("k") + " " + u.get("a") + " " + u.get("at"), "carbs 5 " + now, "and the screen knows what it was");
        Test.assertEqualMessage(Outbox.params(u, now, WriteCases.KEY).size(), 4, "only the id goes");
    }
    // pressed while it is on its way: the phone's stored is about the entry, not about its undo, which goes next
    var it = WaitCases.start(Outbox.entry("carbs", 5.0, now));
    var id = it.get("id") as String;
    WaitCases.onItsWay(it);
    Test.assertEqualMessage(Outbox.back(id)[0], Outbox.GOES, "on its way");
    Test.assertMessage(Outbox.answer(id, 200, {"id" => id, "r" => "stored", "e" => {}}, now), "stored: goes on");
    Test.assertEqualMessage((Outbox.next(now) as Dictionary).get("w"), "u", "with its undo");
    Outbox._w = "u";
    Outbox.answer(id, 200, {"id" => id, "r" => "done"}, now);
    Test.assertEqualMessage(Outbox.said(id), "done", "Undone");
    Test.assertEqualMessage(Outbox.items().size(), 0, "nothing waits");
    // it never arrived: Undone as well
    it = WaitCases.start(Outbox.entry("carbs", 5.0, now));
    id = it.get("id") as String;
    WaitCases.onItsWay(it);
    Outbox.back(id);
    Outbox._w = "u";
    Outbox.answer(id, 200, {"id" => id, "r" => "unknown"}, now);
    Test.assertEqualMessage(Outbox.said(id), "done", "unknown: Undone");
    // the background wrote the outbox as it was just before Undo: the undo, gone without an answer, goes again
    it = WaitCases.start(Outbox.entry("carbs", 5.0, now));
    id = it.get("id") as String;
    WaitCases.onItsWay(it);
    var v = new LogView("carbs", 0);
    v.wait(Outbox.items()[0], false);
    Outbox.tell("stored", it, now);
    Outbox.back(id);
    v.item = Outbox.items()[0];
    v.state = "undoing";
    Outbox.save([] as Array<Dictionary>);
    v.undone();
    v.stopTimer();
    Test.assertEqualMessage(v.state, "undoing", "not Undone yet");
    Test.assertEqualMessage(Outbox.items()[0].get("w") + " " + Outbox.items()[0].get("id"), "u " + id, "its undo again");
    // it had left just before: Logged stands, and its own Undo is there
    it = WaitCases.start(Outbox.entry("carbs", 5.0, now));
    id = it.get("id") as String;
    Outbox._w = "e";
    Outbox.answer(id, 200, {"id" => id, "r" => "stored", "e" => {}}, now);
    Test.assertEqualMessage(Outbox.back(id)[0], Outbox.LEFT, "logged already");
    Outbox.received({"sent" => now, "tx" => {"i" => [id.substring(0, 8)]}}, now);
    Test.assertEqualMessage(Outbox.items().size(), 0, "and it stays logged");
    Outbox.reset();
    return true;
}

// a mute taken back: dropped, or followed by its opposite where the phone may have done it; what brings alerts back has no way back
(:test)
function takenBackMute(logger as Logger) as Boolean {
    var now = Time.now().value();
    var acts = [["mute", "unmute"], ["less", "usual"], ["unmute", null], ["usual", null]];
    for (var i = 0; i < acts.size(); i++) {
        var act = acts[i][0] as String;
        var it = WaitCases.start(Outbox.mute(act, "low", i == 0 ? 30 : 0));
        Test.assertEqualMessage(Outbox.back(it.get("id") as String)[0], Outbox.OUT, act + ": never sent");
        it = WaitCases.start(Outbox.mute(act, "low", i == 0 ? 30 : 0));
        WaitCases.onItsWay(it);
        var r = Outbox.back(it.get("id") as String);
        Test.assertEqualMessage(r[0], i < 2 ? Outbox.GOES : Outbox.MAYBE, act + ": may be done");
        Test.assertEqualMessage(Outbox.items().size(), i < 2 ? 1 : 0, act + ": what goes");
        if (i < 2) {
            var o = Outbox.items()[0];
            Test.assertEqualMessage(o.get("do") + " " + o.get("side"), acts[i][1] + " low", act + ": its opposite");
            Test.assertEqualMessage(o.get("id"), r[1], act + ": a write of its own");
            // the phone's answer to the mute itself comes after it
            Test.assertMessage(Outbox.answer(it.get("id"), 200, {"id" => it.get("id"), "r" => "done"}, now), act + ": goes on");
            Test.assertEqualMessage(Outbox.items().size(), 1, act + ": with its opposite");
        }
    }
    Outbox.reset();
    return true;
}

// what page 1, the one list and the page of one say
(:test)
function waitingIsSaid(logger as Logger) as Boolean {
    var now = Time.now().value();
    AppView.setup();
    AppDrawApp.measurer();
    Outbox.reset();
    Test.assertMessage(AppWait.line(now) == null, "nothing waits: nothing said");
    // no key yet: Send now can't work, and it says what to do instead
    var a = Outbox.entry("carbs", 5.0, now - 720);
    a.put("c", now - 720);
    Outbox.add(a);
    var w = AppWait.line(now) as Array;
    Test.assertEqual(w[2], "5g not logged yet");
    Test.assertEqual(w[3], "5g waiting");
    Test.assertMessage(!AppWait.can(a), "no key: it can't go");
    Test.assertEqual(AppWait.foot(a, true), AppWords.s(Rez.Strings.WaitLogThere));
    var g = new AppG();
    AppWait.page(g, a, now, 0, false);
    var ts = WaitCases.texts(g);
    var want = ["Not logged yet", "5g carbs · " + AppInput.hm(now - 720), "Waiting for 12 min", "Send now", "Undo"];
    for (var i = 0; i < want.size(); i++) {
        Test.assertMessage(ts.indexOf(want[i]) >= 0, "the page says " + want[i]);
    }
    // with it: by itself once the phone is near; with the phone there and silent, what to do
    Application.Storage.setValue(Outbox.KEY, WriteCases.KEY);
    Test.assertMessage(AppWait.can(a), "it can go");
    Test.assertEqual(AppWait.foot(a, false), AppWords.s(Rez.Strings.WaitGoes));
    Test.assertEqual(AppWait.foot(a, true), AppWords.s(Rez.Strings.WaitNoAnswer));
    // two entries, then a mute too; one that waited its 10 minutes isn't said any more
    Outbox.add(Outbox.entry("rapid", 4.5, now));
    Test.assertEqual((AppWait.line(now) as Array)[2], "2 not logged yet");
    var m = Outbox.mute("mute", "low", 30);
    m.put("c", now);
    Outbox.add(m);
    Test.assertEqual((AppWait.line(now) as Array)[2], "3 not sent yet");
    Test.assertEqual((AppWait.rows(now)[2] as Array)[2], "Mute lows");
    Test.assertEqual(AppWait.title(m), "Not muted yet");
    Test.assertEqual(AppWait.foot(m, false), AppWords.s(Rez.Strings.WaitLowsRing));
    Test.assertEqualMessage(AppWait.items(now + 600).size(), 3, "10 minutes");
    Test.assertEqualMessage(AppWait.items(now + 601).size(), 2, "and it is let go");
    // the same kind just logged counts while it waits: said before the next one
    var v = new LogView("rapid", 0);
    Test.assertEqualMessage(v.same(), "4.5u 0 min ago", "4.5u was logged just now");
    // the list shows four at once, the selected one with one before it
    Test.assertEqual(AppWait.first(0, 6), 0);
    Test.assertEqual(AppWait.first(2, 6), 1);
    Test.assertEqual(AppWait.first(5, 6), 2);
    Test.assertEqual(AppWait.first(3, 4), 0);
    Outbox.reset();
    Link.reset();
    return true;
}

// the waiting page on the logging flow: after no answer it closes by itself, opened from the list it stays; Undo and what the
// background sent meanwhile
(:test)
function waitingPageFollows(logger as Logger) as Boolean {
    var now = Time.now().value();
    var e = WaitCases.start(Outbox.entry("carbs", 5.0, now));
    var v = new LogView("carbs", 0);
    v.id = e.get("id") as String;
    v.state = "sending";
    v.answered();
    Test.assertEqualMessage(v.state, "waits", "no answer: Not logged yet");
    Test.assertMessage(v.brief, "it closes by itself");
    v.turn();
    Test.assertEqualMessage(v.sel, 1, "Undo selected");
    Test.assertMessage(!v.brief, "touched: it stays");
    // the background sent it: Logged
    Outbox.answer(e.get("id"), 200, {"id" => e.get("id"), "r" => "stored", "e" => {}}, now);
    v.look();
    Test.assertEqualMessage(v.state, "done", "Logged");
    v.stopTimer();
    // opened from the list, and taken back
    e = WaitCases.start(Outbox.entry("rapid", 4.5, now - 60));
    v = new LogView("rapid", 0);
    v.wait(e, false);
    Test.assertMessage(!v.brief, "opened: it stays");
    v.act(1);
    Test.assertEqualMessage(v.state + " " + v.saidText, "said Undone", "Undone");
    Test.assertEqualMessage(Outbox.items().size(), 0, "gone");
    v.stopTimer();
    // a mute: the same page, and Muted once the phone did it
    var m = WaitCases.start(Outbox.mute("mute", "low", 30));
    var mv = new MuteView("low", "waits", "mute", 0);
    mv.wait(m, false);
    Test.assertEqualMessage(mv.sel, 0, "Send now first");
    Outbox._w = "m";
    Outbox.answer(m.get("id"), 200, {"id" => m.get("id"), "r" => "done"}, now);
    mv.look();
    Test.assertEqualMessage(mv.state, "done", "Lows muted");
    mv.stopTimer();
    // closed: an answer that comes later opens nothing and closes nothing
    e = WaitCases.start(Outbox.entry("rapid", 4.5, now));
    v = new LogView("rapid", 0);
    v.wait(e, false);
    v.close();
    Outbox._w = "e";
    Outbox.answer(e.get("id"), 200, {"id" => e.get("id"), "r" => "stored", "e" => {}}, now);
    v.answered();
    Test.assertEqualMessage(v.state, "waits", "nothing more");
    Outbox.reset();
    return true;
}
