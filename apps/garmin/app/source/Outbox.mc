// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Application;
import Toybox.Communications;
import Toybox.Cryptography;
import Toybox.Lang;
import Toybox.StringUtil;
import Toybox.System;
import Toybox.Time;

// THE OUTBOX (contracts/watchface/payload README "Entries from the watch", "Mute from the watch"): every entry and mute
// the person confirms waits in storage with the watch's own id until the phone answers for it; sent from the foreground
// at once and from the background on every run (a callback there isn't guaranteed: the outbox, not the callback, is the
// truth). Each try is signed with the key only Garmin Connect's push carries. The person can take one back while it waits (back).
(:background)
module Outbox {
    const STORE = "sukOutbox";
    const KEY = "sukKey"; // the phone's signing key, hex (push only; never sent back, never shown)
    const LEAD = "sukLead"; // the phone's clock minus the watch's, s (signed)
    const SENT = "sukSent"; // when the phone last stored one (watch clock): "Sent"
    const NOTE = "sukNote"; // what became of the last ones that left: [their id, the phone's word], the newest last (said)
    // What the person took back while it waited (back): [id, k, a, at] an entry, [id] a mute, the newest last. The background may
    // be about to send that very one, in a process of its own: it marks it as tried first and looks here then (sendNext), and
    // back() writes here first and looks for the mark then, so one of the two always sees the other. And an entry that the phone's
    // messages show all the same is undone there (received).
    const BACK = "sukBack";
    // The entries that left without being logged, until the person has seen it here (SPEC §6 "Not logged"), the newest last:
    // [k, a, at (watch clock), its id's first 8 characters, r: why]
    const LOST = "sukLost";
    const ENTRIES = "http://127.0.0.1:17582/sukrara/entries";
    const MUTE = "http://127.0.0.1:17582/sukrara/mute";
    const UNDO = "http://127.0.0.1:17582/sukrara/undo";
    const MAX = 24;
    const SENT_SHOWN_S = 600;
    // THE LATE RULE (SPEC §13.1): true = an entry waits for the phone however long it is away (the outbox sends it when
    // the phone is back); false = one not sent within NEVER_LATE_S is dropped and the person told "Not logged".
    const SEND_LATE = true;
    const NEVER_LATE_S = 120;
    // What silences (Mute, Remind less) never waits longer than this, whatever SEND_LATE says: no alert is silenced by an
    // old press. The phone holds it to the same (contracts/watchface/payload README "Mute from the watch").
    const MUTE_LATE_S = 600;

    var _done as Method? = null;
    var _sending as String? = null; // the id of what is on its way, its `w`, since when, and whether it is its first try
    var _w as String? = null;
    var _since as Number = 0;
    var _first as Boolean = false;
    var _clockTries as Number = 0;

    function items() as Array<Dictionary> {
        var v = Application.Storage.getValue(STORE);
        return v instanceof Array ? v as Array<Dictionary> : [] as Array<Dictionary>;
    }

    function save(list as Array<Dictionary>) as Void {
        Application.Storage.setValue(STORE, list);
    }

    function key() as String? {
        var k = Application.Storage.getValue(KEY);
        return k instanceof String && k.length() == 64 ? k : null;
    }

    function lead() as Number {
        var l = Application.Storage.getValue(LEAD);
        return l instanceof Number ? l : 0;
    }

    // A payload arrived at the watch time [now]: its lead, its key (a new key retries what the phone couldn't check),
    // and the entries it already has (tx.i: an answer lost after the phone stored it).
    function received(p as Dictionary, now as Number) as Void {
        Application.Storage.setValue(LEAD, (p.get("sent") as Number) - now);
        var k = p.get("key");
        var list = items();
        var changed = false;
        // a payload of this version: what waited for an update goes again
        if (Link.update() == null) {
            for (var i = 0; i < list.size(); i++) {
                if ("v".equals(list[i].get("st"))) {
                    list[i].put("st", "new");
                    changed = true;
                }
            }
        }
        var fresh = k instanceof String && k.length() == 64 && !k.equals(Application.Storage.getValue(KEY));
        if (fresh) {
            for (var i = 0; i < list.size(); i++) {
                // What a new key finds here waited for it, not for the phone to be near: the person saw that it wasn't on the
                // phone and may have logged it there, so the entry says so and the phone asks (README "What waited for a
                // key"). Not one with the phone's question: whoever answers it says it anew.
                if ("e".equals(list[i].get("w")) && !"pen".equals(list[i].get("st"))) {
                    list[i].put("late", "1");
                }
                if ("sig".equals(list[i].get("st"))) {
                    list[i].put("st", "new");
                }
                changed = true;
            }
        }
        var tx = p.get("tx");
        var ids = tx instanceof Dictionary ? tx.get("i") : null;
        if (ids instanceof Array) {
            for (var i = list.size() - 1; i >= 0; i--) {
                var id = list[i].get("id") as String;
                if ("e".equals(list[i].get("w")) && ids.indexOf(id.substring(0, 8)) >= 0) {
                    list.remove(list[i]);
                    changed = true;
                }
            }
            // logged after all, with a tap on the phone's list: Not logged would have it logged once more
            found(ids);
            // taken back, and in the phone's log all the same: undone there
            var back = array(BACK);
            for (var i = 0; i < back.size(); i++) {
                var b = back[i] as Array;
                if (b.size() > 1 && ids.indexOf((b[0] as String).substring(0, 8)) >= 0 && find(list, b[0]) == null) {
                    list.add({"w" => "u", "id" => b[0], "k" => b[1], "a" => b[2], "at" => b[3], "b" => 1, "st" => "new", "c" => now});
                    changed = true;
                }
            }
        }
        if (changed) {
            save(list);
        }
        // after what waited for it says so: nothing is signed with it before
        if (fresh) {
            Application.Storage.setValue(KEY, k);
        }
    }

    // The amount as the phone stores it: insulin with at most one decimal ("4.5", "14"), carbs in whole grams (the Log
    // complication says it too, from the background).
    function amount(k as String, a as Float) as String {
        if (k.equals("carbs")) {
            return a.toNumber().toString();
        }
        var tenths = (a * 10).toNumber();
        return tenths % 10 == 0 ? (tenths / 10).toString() : (tenths / 10) + "." + (tenths % 10);
    }

    // when the entry [it] was taken, on the phone's clock (`t`): with the lead of now, not of when it was confirmed. A push that
    // Garmin held back for hours says a wrong one until the phone's clock answer or its next message mends it, and the dose
    // would be logged those hours too early. The builds before 26 December 2026 kept the time itself.
    function taken(it as Dictionary) as String {
        var at = it.get("at");
        return at instanceof Number ? (at + lead()).toString() : it.get("t") as String;
    }

    function find(list as Array<Dictionary>, id) as Dictionary? {
        for (var i = 0; i < list.size(); i++) {
            if (list[i].get("id").equals(id)) {
                return list[i];
            }
        }
        return null;
    }

    // when the person confirmed it, on the phone's clock (`c`: a mute says it, as an old one isn't done)
    function pressed(it as Dictionary) as String {
        var c = it.get("c");
        return ((c instanceof Number ? c : 0) + lead()).toString();
    }

    // whether the entry [it] waited for the key that signs it (received): "1", else "0"
    function late(it as Dictionary) as String {
        return it.get("late") != null ? "1" : "0";
    }

    // What the HMAC covers: id|k|a|t|s|f|late (an entry), id|do|side|min|s|c (a mute) or id|s (an undo), the strings exactly
    // as sent.
    function signed(it as Dictionary, s as String) as String {
        if ("u".equals(it.get("w"))) {
            return it.get("id") + "|" + s;
        }
        if ("m".equals(it.get("w"))) {
            return it.get("id") + "|" + it.get("do") + "|" + it.get("side") + "|" + it.get("min") + "|" + s + "|" + pressed(it);
        }
        return it.get("id") + "|" + it.get("k") + "|" + it.get("a") + "|" + taken(it) + "|" + s + "|" + it.get("f")
            + "|" + late(it);
    }

    // The request's fields, every value a string, signed with [keyHex] at the phone's time [s]; `v` the payload version
    // this app speaks (not signed: the phone answers another one first, contracts/apps/formats.json).
    function params(it as Dictionary, s as Number, keyHex as String) as Dictionary {
        var out = {"v" => SukraraFace.VERSION.toString(), "id" => it.get("id"), "s" => s.toString()} as Dictionary;
        var w = it.get("w");
        var fields = "m".equals(w) ? ["do", "side", "min"] : "u".equals(w) ? [] : ["k", "a", "t", "f"];
        for (var i = 0; i < fields.size(); i++) {
            out.put(fields[i], "t".equals(fields[i]) ? taken(it) : it.get(fields[i]));
        }
        if ("m".equals(w)) {
            out.put("c", pressed(it));
        } else if (!"u".equals(w)) {
            out.put("late", late(it));
        }
        out.put("mac", mac(keyHex, signed(it, s.toString())));
        return out;
    }

    function hex(b as ByteArray) as String {
        return StringUtil.convertEncodedString(b, {
            :fromRepresentation => StringUtil.REPRESENTATION_BYTE_ARRAY,
            :toRepresentation => StringUtil.REPRESENTATION_STRING_HEX
        }) as String;
    }

    // HMAC-SHA256 of [text] with the key [keyHex] (its 32 bytes), lowercase hex
    function mac(keyHex as String, text as String) as String {
        var key = StringUtil.convertEncodedString(keyHex, {
            :fromRepresentation => StringUtil.REPRESENTATION_STRING_HEX,
            :toRepresentation => StringUtil.REPRESENTATION_BYTE_ARRAY
        }) as ByteArray;
        var h = new Cryptography.HashBasedMessageAuthenticationCode({
            :algorithm => Cryptography.HASH_SHA256,
            :key => key
        });
        h.update(StringUtil.convertEncodedString(text, {
            :fromRepresentation => StringUtil.REPRESENTATION_STRING_PLAIN_TEXT,
            :toRepresentation => StringUtil.REPRESENTATION_BYTE_ARRAY
        }) as ByteArray);
        return hex(h.digest()).toLower();
    }

    // how long [it] may wait for the phone, s; null = however long it is away
    function patience(it as Dictionary) as Number? {
        if ("mute".equals(it.get("do")) || "less".equals(it.get("do"))) {
            return MUTE_LATE_S;
        }
        return SEND_LATE ? null : NEVER_LATE_S;
    }

    // the next item to send at the watch time [now]: a new one (a sig waits for a new key, a pen for the person);
    // one that waited past its patience is dropped first
    function next(now as Number) as Dictionary? {
        var list = items();
        for (var i = 0; i < list.size(); i++) {
            var it = list[i];
            var most = patience(it);
            var c = it.get("c");
            if (most != null && now - (c instanceof Number ? c : 0) > most) {
                list.remove(it);
                save(list);
                tell("late", it, now);
                return next(now);
            }
            if ("new".equals(it.get("st")) && !("u".equals(it.get("w")) && waiting(list, it.get("id")))) {
                return it;
            }
        }
        return null;
    }

    // an undo waits while its entry is still in the outbox (it goes after the entry's stored / known)
    function waiting(list as Array<Dictionary>, id) as Boolean {
        for (var i = 0; i < list.size(); i++) {
            if ("e".equals(list[i].get("w")) && list[i].get("id").equals(id)) {
                return true;
            }
        }
        return false;
    }

    // Sends the outbox one item at a time; [done] (no arguments) once nothing more goes now. Without a key nothing is
    // sent: a write needs one delivered push.
    function flush(done as Method?) as Void {
        _done = done;
        if (busy()) {
            return; // what goes now takes the rest along, and says when it is through
        }
        _clockTries = 0;
        sendNext();
    }

    // whether something is on its way (given up after half a minute without a callback)
    function busy() as Boolean {
        return _sending != null && System.getTimer() - _since < 30000;
    }

    function sendNext() as Void {
        var it = next(Time.now().value());
        var k = key();
        if (it == null || k == null) {
            finish();
            return;
        }
        _sending = it.get("id") as String;
        _w = it.get("w") as String;
        _since = System.getTimer();
        _first = it.get("tr") == null;
        if (_first) {
            tried(true);
        }
        if (!"u".equals(_w) && wasTaken(_sending)) {
            var list = items();
            list.remove(find(list, _sending));
            save(list);
            _sending = null;
            sendNext();
            return;
        }
        var s = Time.now().value() + lead();
        var w = it.get("w");
        Communications.makeWebRequest("m".equals(w) ? MUTE : "u".equals(w) ? UNDO : ENTRIES, params(it, s, k), {
            :method => Communications.HTTP_REQUEST_METHOD_POST,
            :headers => {"Content-Type" => Communications.REQUEST_CONTENT_TYPE_JSON},
            :responseType => Communications.HTTP_RESPONSE_CONTENT_TYPE_JSON
        }, new Lang.Method(Outbox, :onAnswer));
    }

    // the one on its way was sent: from here on the phone may have it, whatever the watch hears (`tr`). Not [on]: it surely didn't
    // arrive, or the phone said that it didn't take it
    function tried(on as Boolean) as Void {
        var list = items();
        var it = find(list, _sending);
        if (it != null && it.get("w").equals(_w)) {
            if (on) {
                it.put("tr", 1);
            } else {
                it.remove("tr");
            }
            save(list);
        }
    }

    function array(key as String) as Array {
        var l = Application.Storage.getValue(key);
        return l instanceof Array ? l : [] as Array;
    }

    function wasTaken(id) as Boolean {
        var b = array(BACK);
        for (var i = 0; i < b.size(); i++) {
            if (id.equals((b[i] as Array)[0])) {
                return true;
            }
        }
        return false;
    }

    function onAnswer(code as Number, data as Dictionary or String or Null) as Void {
        var go = answer(_sending, code, data, Time.now().value());
        _sending = null;
        if (go) {
            sendNext();
        } else {
            finish();
        }
    }

    function finish() as Void {
        var d = _done;
        _done = null;
        if (d != null) {
            d.invoke();
        }
    }

    // THE ANSWER RULE: the phone's answer [data] (HTTP [code]) for the item [id] at the watch time [now]; true = go on
    // with the next item. README's tables: stored / known / done (an undo's gone too)
    // leave the outbox; an undo's unknown (it never arrived) is as done, foreign drops it; sig waits for a key; clock takes the
    // phone's now and goes again (twice at most per flush); pen waits for the person; id / kind / amount / when / off /
    // action / bad drop it, and an entry they drop is said to be Not logged (LOST); v (the phone speaks another version)
    // keeps it until a payload of this version comes; anything else (no phone, a timeout) keeps it.
    // About one that the person took back meanwhile nothing more is said: its undo goes next.
    function answer(id, code as Number, data, now as Number) as Boolean {
        // -104 no phone, -101 a full queue, -102 too large: Garmin didn't send it
        var r = code == 200 && data instanceof Dictionary ? data.get("r") : null;
        if (_first && (code == -104 || code == -101 || code == -102 || ["sig", "clock", "v", "pen"].indexOf(r) >= 0)) {
            tried(false);
        }
        var list = items();
        var it = id != null ? find(list, id) : null;
        if (it == null) {
            return r != null && id != null && id.equals((data as Dictionary).get("id"));
        }
        if (code != 200 || !(data instanceof Dictionary) || !id.equals(data.get("id"))) {
            return false;
        }
        if (_w != null && !it.get("w").equals(_w)) {
            return true;
        }
        if ("v".equals(r)) {
            // the phone speaks another version: it waits (Waiting: update Sukrara) until a payload of this one comes
            it.put("st", "v");
            save(list);
            Link.other(data.get("v"));
            return false;
        }
        if ("sig".equals(r)) {
            it.put("st", "sig");
            save(list);
            return true;
        }
        if ("clock".equals(r)) {
            var phone = data.get("now");
            if (phone instanceof Number && _clockTries < 2) {
                _clockTries += 1;
                Application.Storage.setValue(LEAD, phone - now);
                return true;
            }
            return false;
        }
        if ("pen".equals(r)) {
            it.put("st", "pen");
            it.put("pen", data.get("pen"));
            save(list);
            tell("pen", it, now);
            return true;
        }
        list.remove(it);
        save(list);
        if ("stored".equals(r)) {
            Application.Storage.setValue(SENT, now);
            tell("stored", it, now);
        } else if ("u".equals(it.get("w")) && ("gone".equals(r) || "unknown".equals(r))) {
            tell("done", it, now); // deleted already, or never there: as done
        } else if ("known".equals(r) || "done".equals(r) || "when".equals(r) || "off".equals(r) || "e".equals(it.get("w"))) {
            tell(r as String, it, now);
        }
        return true;
    }

    function tell(r as String, it as Dictionary, now as Number) as Void {
        // an entry that isn't in the log: said until it is seen, whether or not somebody looks now
        if ("e".equals(it.get("w")) && !"stored".equals(r) && !"known".equals(r) && !"pen".equals(r)) {
            var l = array(LOST);
            l.add([it.get("k"), it.get("a"), (taken(it).toNumber() as Number) - lead(), (it.get("id") as String).substring(0, 8), r]);
            Application.Storage.setValue(LOST, l.size() > MAX ? l.slice(l.size() - MAX, null) : l);
        }
        var n = array(NOTE);
        n.add([it.get("id"), r]);
        Application.Storage.setValue(NOTE, n.size() > 6 ? n.slice(-6, null) : n);
    }

    // of those, the ones in [ids] (their first 8 characters) need no saying any more: seen, or in the log
    function found(ids as Array) as Void {
        var l = array(LOST);
        var n = l.size();
        for (var i = n - 1; i >= 0; i--) {
            if (ids.indexOf((l[i] as Array)[3]) >= 0) {
                l.remove(l[i]);
            }
        }
        if (l.size() < n) {
            if (l.size() > 0) {
                Application.Storage.setValue(LOST, l);
            } else {
                Application.Storage.deleteValue(LOST);
            }
        }
    }
}

// The outbox's part that only the app's screens call: out of the background's code, which the glance's 64 KB hold too
module Outbox {
    // An entry the person confirmed: [k] rapid / long / carbs, [a] the amount, [at] when it was taken (watch clock).
    function entry(k as String, a as Float, at as Number) as Dictionary {
        return {"w" => "e", "id" => uuid(), "k" => k, "a" => amount(k, a), "at" => at, "f" => "0", "st" => "new",
            "c" => Time.now().value()};
    }

    // A mute action: [act] mute / unmute / less / usual, [side] all / low / high, [min] 15 / 30 / 60 / 120 / 0.
    function mute(act as String, side as String, min as Number) as Dictionary {
        return {"w" => "m", "id" => uuid(), "do" => act, "side" => side, "min" => min.toString(), "st" => "new",
            "c" => Time.now().value()};
    }

    // Undo of the entry [id] the watch logged (README "Undo from the watch"): sent only once the entry left the outbox. What it was
    // ([k], [a] as the phone stores it, [at]) is for the screens: only the id goes
    function undo(id as String, k, a, at) as Dictionary {
        return {"w" => "u", "id" => id, "k" => k, "a" => a, "at" => at, "st" => "new", "c" => Time.now().value()};
    }

    const LEFT = 0; // it wasn't here any more: the phone has answered
    const OUT = 1; // gone for good: it was never sent
    const GOES = 2; // it may have arrived: its undo, or its opposite, goes in its place
    const MAYBE = 3; // what brings alerts back: the phone may have done it, and nothing brings the old mute's time back

    // The person takes back [id] while it waits (SPEC §6.1, README "Taking back what waits"): [what became of it, the id of what
    // goes instead]. It never arrives later: what was never sent is dropped here, what was is undone on the phone.
    function back(id as String) as Array {
        var it = find(items(), id);
        if (it == null) {
            return [LEFT, null];
        }
        // written before the outbox is read again (BACK)
        var b = array(BACK);
        b.add("e".equals(it.get("w")) ? [id, it.get("k"), it.get("a"), (taken(it).toNumber() as Number) - lead()] : [id]);
        Application.Storage.setValue(BACK, b.size() > 12 ? b.slice(-12, null) : b);
        var list = items();
        it = find(list, id);
        if (it == null) {
            notTaken(id);
            return [LEFT, null];
        }
        list.remove(it);
        var act = it.get("do");
        var go = null;
        if (it.get("tr") != null) {
            if ("e".equals(it.get("w"))) {
                go = undo(id, it.get("k"), it.get("a"), (taken(it).toNumber() as Number) - lead());
            } else if ("mute".equals(act) || "less".equals(act)) {
                go = mute("mute".equals(act) ? "unmute" : "usual", it.get("side") as String, 0);
            }
        }
        if (go != null) {
            go.put("b", 1);
            list.add(go);
        }
        save(list);
        return [go != null ? GOES : it.get("tr") != null ? MAYBE : OUT, go != null ? go.get("id") : null];
    }

    // [id] isn't taken back after all: it had left just before
    function notTaken(id as String) as Void {
        var b = array(BACK);
        for (var i = b.size() - 1; i >= 0; i--) {
            if (id.equals((b[i] as Array)[0])) {
                b.remove(b[i]);
            }
        }
        Application.Storage.setValue(BACK, b);
    }

    // the phone's word for [id], one of the last that left the outbox (tell), else null
    function said(id as String) as String? {
        var n = array(NOTE);
        for (var i = n.size() - 1; i >= 0; i--) {
            if (id.equals((n[i] as Array)[0])) {
                return (n[i] as Array)[1] as String;
            }
        }
        return null;
    }

    // the entries that weren't logged and nobody has seen yet (LOST)
    function lost() as Array {
        return array(LOST);
    }

    function add(item as Dictionary) as Void {
        var list = items();
        list.add(item);
        while (list.size() > MAX) {
            var old = list[0];
            list.remove(old);
            tell("full", old, Time.now().value());
        }
        save(list);
    }

    // The entry the phone has a question about (Already logged by your pen?) that nobody has answered yet; null = none.
    function asked() as Dictionary? {
        var list = items();
        for (var i = 0; i < list.size(); i++) {
            if ("pen".equals(list[i].get("st"))) {
                return list[i];
            }
        }
        return null;
    }

    // The person answered the phone's pen question for [id]: [anyway] = Log anyway (sent again with f = 1), else Cancel.
    function pen(id as String, anyway as Boolean) as Void {
        var list = items();
        var it = find(list, id);
        if (it == null) {
            return;
        }
        if (anyway) {
            it.put("f", "1");
            it.put("st", "new");
            it.remove("pen");
        } else {
            list.remove(it);
        }
        save(list);
    }

    // a lowercase UUID v4 (the version and variant bits set on 16 random bytes)
    function uuid() as String {
        var b = Cryptography.randomBytes(16);
        b[6] = (b[6] & 0x0f) | 0x40;
        b[8] = (b[8] & 0x3f) | 0x80;
        var h = hex(b).toLower();
        return h.substring(0, 8) + "-" + h.substring(8, 12) + "-" + h.substring(12, 16) + "-" + h.substring(16, 20) + "-"
            + h.substring(20, 32);
    }

    // whether the entry [id] left the outbox without being logged
    function wasLost(id as String) as Boolean {
        var l = lost();
        for (var i = 0; i < l.size(); i++) {
            if (id.substring(0, 8).equals((l[i] as Array)[3])) {
                return true;
            }
        }
        return false;
    }

    // the person has seen [l] of them (one that came meanwhile stays)
    function seen(l as Array) as Void {
        var ids = [] as Array;
        for (var i = 0; i < l.size(); i++) {
            ids.add((l[i] as Array)[3]);
        }
        found(ids);
    }

    // Forgets everything (the tests).
    function reset() as Void {
        Application.Storage.deleteValue(STORE);
        Application.Storage.deleteValue(KEY);
        Application.Storage.deleteValue(LEAD);
        Application.Storage.deleteValue(SENT);
        Application.Storage.deleteValue(NOTE);
        Application.Storage.deleteValue(LOST);
        Application.Storage.deleteValue(BACK);
        _sending = null;
        _w = null;
        _first = false;
        _done = null;
        _clockTries = 0;
    }
}

// What the screen and the glance say about the outbox at the watch time [now]: "ask" (the phone asked about a pen), "lost"
// (an entry wasn't logged and nobody has seen that: Not logged), "update" (the phone speaks another version: Waiting,
// update Sukrara), "wait" (Waiting for the phone), "sent" (the phone stored the last one in the last 10 minutes), or null.
(:glance)
module Sending {
    function state(now as Number) as String? {
        // read and let go before the outbox: the glance has 64 KB
        var lost = Application.Storage.getValue(Outbox.LOST) != null;
        var v = Application.Storage.getValue(Outbox.STORE);
        if (v instanceof Array && v.size() > 0) {
            var update = false;
            for (var i = 0; i < v.size(); i++) {
                var st = (v[i] as Dictionary).get("st");
                if ("pen".equals(st)) {
                    return "ask";
                }
                update = update || "v".equals(st);
            }
            return lost ? "lost" : update ? "update" : "wait";
        }
        if (lost) {
            return "lost";
        }
        var s = Application.Storage.getValue(Outbox.SENT);
        return s instanceof Number && now - s < Outbox.SENT_SHOWN_S ? "sent" : null;
    }
}
