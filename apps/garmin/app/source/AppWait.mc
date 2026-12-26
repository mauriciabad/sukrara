// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;
import Toybox.WatchUi;

// What waits for the phone (SPEC §6.1), ported from app.js waitLine, waitRow, S.waits, S.waitList: page 1's line, the one
// list's row, the list of them and the page of one, all from the outbox. The flows are LogView's (an entry, an undo) and
// MuteView's (a mute), in their state "waits".
module AppWait {
    const START = -1;
    const MIDDLE = 0;

    // the outbox's items that will still go at the watch time [now], the oldest first: not a mute that waited its 10 minutes
    // (the next try lets it go)
    function items(now as Number) as Array<Dictionary> {
        var l = Outbox.items();
        var out = [] as Array<Dictionary>;
        for (var i = 0; i < l.size(); i++) {
            var most = Outbox.patience(l[i]);
            if (most == null || now - confirmed(l[i]) <= most) {
                out.add(l[i]);
            }
        }
        return out;
    }

    function confirmed(it as Dictionary) as Number {
        var c = it.get("c");
        return c instanceof Number ? c : 0;
    }

    // when an entry (or an undo's) was taken, on the watch's clock; null = an undo that doesn't know
    function at(it as Dictionary) as Number? {
        if (it.get("at") == null && it.get("t") == null) {
            return null;
        }
        return (Outbox.taken(it).toNumber() as Number) - Outbox.lead();
    }

    // a time of the last day "11:02", else its day "25 Dec"
    function when(t as Number, now as Number) as String {
        if (now - t < 86400) {
            return AppInput.hm(t);
        }
        var c = Time.Gregorian.info(new Time.Moment(t), Time.FORMAT_MEDIUM);
        return c.day + " " + c.month;
    }

    function amt(it as Dictionary) as String {
        return AppMath.amt(it.get("k") as String, (it.get("a") as String).toFloat() as Float);
    }

    function what(it as Dictionary) as String {
        return AppLog.what(it.get("k") as String, (it.get("a") as String).toFloat() as Float);
    }

    // its mark and the mark's colour: the kind's, else the bell its alerts have
    function mark(it as Dictionary) as Array {
        var k = it.get("k");
        if (k instanceof String) {
            return [k, AppMath.pal(k)];
        }
        var act = it.get("do");
        return ["mute".equals(act) ? "bellOff" : "less".equals(act) ? "bellPause" : act != null ? "bell" : "phone", AppMath.pal("note")];
    }

    // what isn't done yet: Not logged yet, Not muted yet …
    function title(it as Dictionary) as String {
        var act = it.get("do");
        return AppWords.s("e".equals(it.get("w")) ? Rez.Strings.NotLoggedYet : "u".equals(it.get("w")) ? Rez.Strings.NotUndoneYet
            : "mute".equals(act) ? Rez.Strings.NotMutedYet : "unmute".equals(act) ? Rez.Strings.NotUnmutedYet : Rez.Strings.NotSentYet);
    }

    // ---- the line and the row ------------------------------------------------------------------------------------
    // what page 1 and the one list say of it at [now]: [the mark, its colour, the words, the short ones, the amount], null =
    // nothing waits
    function line(now as Number) as Array? {
        var l = items(now);
        var n = l.size();
        if (n == 0) {
            return null;
        }
        if (n > 1) {
            var entries = true;
            for (var i = 0; i < n; i++) {
                entries = entries && "e".equals(l[i].get("w"));
            }
            return ["phone", AppMath.SOFT, Lang.format(AppWords.s(entries ? Rez.Strings.WaitLogged : Rez.Strings.WaitSent), [n]),
                Lang.format(AppWords.s(Rez.Strings.WaitShort), [n]), n.toString()];
        }
        var it = l[0];
        var m = mark(it);
        if (!"e".equals(it.get("w"))) {
            return [m[0], m[1], title(it), AppWords.s(Rez.Strings.WaitOnly), ""];
        }
        var a = amt(it);
        return [m[0], m[1], "pen".equals(it.get("st")) ? AppWords.s(Rez.Strings.SendAsk) : Lang.format(AppWords.s(Rez.Strings.WaitLogged), [a]),
            Lang.format(AppWords.s(Rez.Strings.WaitShort), [a]), a];
    }

    // the crossed phone: what it is waiting for
    function noPhone(g as AppG, x as Numeric, y as Numeric, s as Numeric) as Void {
        var hi = AppMath.pal("high");
        g.icon("phone", x, y, s, hi);
        g.line(x - s * 0.52, y - s * 0.52, x + s * 0.52, y + s * 0.52, hi, s * 0.1);
    }

    // the words of [w] in at most [room], from [role] down: [text, role, the crossed phone after it (only the amount fits)]
    function fit(w as Array, role as Number, room as Numeric) as Array {
        for (var i = 2; i < 4; i++) {
            if (AppDraw.ww(w[i] as String, AppDraw.XT) <= room) {
                return [w[i], AppDrawApp.fitRole(w[i] as String, role, room), false];
            }
        }
        return [w[4], AppDraw.XT, true];
    }

    // the mark and the words on the middle line [cy], from the left edge [x]; returns their width
    function words(g as AppG, w as Array, t as Array, x as Numeric, cy as Numeric, draw as Boolean) as Float {
        var ic = AppDraw.capOf(AppDraw.XT) * 1.1;
        var s = t[0] as String;
        var role = t[1] as Number;
        var tw = s.length() > 0 ? 6 + AppDraw.ww(s, role) : 0;
        if (draw) {
            g.icon(w[0] as String, x + ic / 2, cy, ic, w[1] as Number);
            if (s.length() > 0) {
                g.w(x + ic + 6, cy + AppDraw.capOf(role) / 2, s, role, AppMath.INK, START);
            }
            if (t[2] == true) {
                noPhone(g, x + ic + tw + 6 + ic / 2, cy, ic);
            }
        }
        return (ic + tw + (t[2] == true ? 6 + ic : 0)).toFloat();
    }

    // the words that fit: page 1's line at most [room] wide (null: the one list's row)
    function chosen(w as Array, room as Numeric?) as Array {
        var ic = AppDraw.capOf(AppDraw.XT) * 1.1 + 6;
        return room != null ? fit(w, AppDraw.XT, room - ic) : fit(w, AppDraw.TI, rowRoom() - ic - 28);
    }

    // page 1's line, centred on [cy] in the clock's place, at most [room] wide
    function top(g as AppG, w as Array, cy as Numeric, room as Numeric) as Void {
        var t = chosen(w, room);
        words(g, w, t, -words(g, w, t, 0, cy, false) / 2, cy, true);
    }

    function rowRoom() as Numeric {
        return AppFontTable.RECT ? 2 * AppScreens.hw() - 16 : 2 * AppScreens.edgeX(-150);
    }

    // the one list's row for it in the title's place, so that the others keep theirs: round, centred; rectangles, from the left
    function row(g as AppG, w as Array, on as Boolean) as Void {
        var rect = AppFontTable.RECT;
        var cTI = AppDraw.capOf(AppDraw.TI);
        var cy = rect ? -AppScreens.hh() + 14 + cTI / 2 : -136;
        var t = chosen(w, null);
        var cw = words(g, w, t, 0, cy, false) + 28;
        var h = cTI + 20;
        var l = rect ? -AppScreens.hw() + 8 : -cw / 2;
        if (on) {
            g.r(l, cy - h / 2, cw, h, h / 2, AppMath.CARD2, 1.0, 0);
        }
        words(g, w, t, l + 14, cy, true);
    }

    // a tap at ([x], [y]) on page 1's line or the one list's row
    function hit(x as Numeric, y as Numeric, page as Boolean) as Boolean {
        if (!AppFontTable.RECT) {
            return y < (page ? -118 : -110);
        }
        return y < -AppScreens.hh() + (page ? 62 : 34 + AppDraw.capOf(AppDraw.TI))
            && (!page || AppMath.abs(x) < AppScreens.hw() - 68);
    }

    // ---- two or more (S.waitList) ----------------------------------------------------------------------------------
    // each: the mark, its colour, its words, the short ones, its time
    function rows(now as Number) as Array<Array> {
        var l = items(now);
        var out = [] as Array<Array>;
        for (var i = 0; i < l.size(); i++) {
            var it = l[i];
            var m = mark(it);
            var t = at(it);
            var name = "";
            var short = "";
            if ("e".equals(it.get("w"))) {
                name = what(it);
                short = amt(it);
            } else if ("m".equals(it.get("w"))) {
                var side = it.get("side") as String;
                name = said(it, false);
                short = AppMute.pick(side, Rez.Strings.Mute, Rez.Strings.SideLows, Rez.Strings.SideHighs);
            } else {
                name = AppWords.s(Rez.Strings.Undo) + (it.get("k") != null ? " " + amt(it) : "");
                short = AppWords.s(Rez.Strings.Undo);
            }
            out.add([m[0], m[1], name, short, when(t != null ? t : confirmed(it), now)]);
        }
        return out;
    }

    // a mute's words: Mute lows (with its length: [long]), Unmute · Lows, Lows: remind less
    function said(it as Dictionary, long as Boolean) as String {
        var act = it.get("do") as String;
        var side = it.get("side") as String;
        if (act.equals("mute")) {
            return long ? AppMute.sendTitle(act, side, (it.get("min") as String).toNumber() as Number)
                : AppMute.pick(side, Rez.Strings.MuteAlerts, Rez.Strings.MuteLowsT, Rez.Strings.MuteHighsT);
        }
        if (act.equals("unmute")) {
            var s = AppWords.s(Rez.Strings.Unmute);
            return side.equals("all") ? s : s + " · " + AppMute.pick(side, Rez.Strings.Mute, Rez.Strings.SideLows, Rez.Strings.SideHighs);
        }
        return AppMute.remindTitle(act, side);
    }

    // the first row on screen with [sel] selected of [n]: four at once, the selected one never the last while more follow
    function first(sel as Number, n as Number) as Number {
        var most = n > 4 ? n - 4 : 0;
        return sel < 1 ? 0 : sel - 1 > most ? most : sel - 1;
    }

    function list(g as AppG, rs as Array<Array>, sel as Number) as Void {
        var L = AppLists.at();
        var ys = AppLists.ys();
        var rect = AppFontTable.RECT;
        var h = L[5] as Numeric;
        var t = AppWords.s(Rez.Strings.WaitOnly);
        if (rect) {
            g.w(L[0], L[1], t, AppDrawApp.fitRole(t, AppDraw.TI, 2 * AppScreens.hw() - 36), AppMath.SOFT, L[2]);
        } else {
            AppScreens.fitW(g, -132, t, AppDraw.TI, AppMath.SOFT);
        }
        if (rs.size() == 0) {
            AppScreens.para(g, 0, AppWords.s(Rez.Strings.WaitNone), AppDraw.SM, AppMath.SOFT);
            return;
        }
        var i0 = first(sel, rs.size());
        for (var i = 0; i < 4 && i0 + i < rs.size(); i++) {
            var r = rs[i0 + i];
            AppLists.row(g, r[0] as String, r[1] as Number, r[2] as String, r[3] as String, r[4] as String, null, ys[i] as Numeric, i0 + i == sel);
        }
        // a chevron where more are above or below; the rectangles have no room there: both beside the title
        var ux = rect ? AppScreens.hw() - 62 : 0;
        var uy = rect ? -AppScreens.hh() + 17 + AppDraw.capOf(AppDraw.TI) / 2 : (ys[0] as Numeric) - h / 2 - 3;
        var dx = rect ? AppScreens.hw() - 28 : 0;
        var dy = rect ? uy - 7 : (ys[3] as Numeric) + h / 2 + 3;
        if (i0 > 0) {
            g.l([ux - 10, uy, ux, uy - 7, ux + 10, uy], AppMath.SOFT, 1.0, 3, null);
        }
        if (i0 + 4 < rs.size()) {
            g.l([dx - 10, dy, dx, dy + 7, dx + 10, dy], AppMath.SOFT, 1.0, 3, null);
        }
        AppScreens.btnHint(g, 60, AppMath.INK);
    }

    // ---- one of them (S.waits) --------------------------------------------------------------------------------------
    // whether Send now can work: the phone's key is here, and it isn't waiting for another one or for an update
    function can(it as Dictionary) as Boolean {
        return Outbox.key() != null && "new".equals(it.get("st"));
    }

    // whether Undo is offered: not for an undo, which only goes
    function undoes(it as Dictionary) as Boolean {
        return !"u".equals(it.get("w"));
    }

    // what makes it go, or what the person can do meanwhile; [silent]: the phone is connected and didn't answer
    function foot(it as Dictionary, silent as Boolean) as String {
        var w = it.get("w");
        if ("v".equals(it.get("st"))) {
            return AppWords.s("app".equals(Link.update()) ? Rez.Strings.UpdateApp : Rez.Strings.UpdatePhone);
        }
        if (!can(it)) {
            return AppWords.s("e".equals(w) ? Rez.Strings.WaitLogThere : Rez.Strings.WaitDoThere);
        }
        if (silent) {
            return AppWords.s(Rez.Strings.WaitNoAnswer);
        }
        if ("u".equals(w) || it.get("b") != null) {
            // of what may have arrived before it was taken back (Outbox.back), or of what the phone logged
            return AppWords.s(it.get("b") != null ? Rez.Strings.WaitMaybe : Rez.Strings.WaitStillLogged);
        }
        if ("mute".equals(it.get("do"))) {
            return AppMute.pick(it.get("side") as String, Rez.Strings.WaitAlertsRing, Rez.Strings.WaitLowsRing, Rez.Strings.WaitHighsRing);
        }
        return AppWords.s(Rez.Strings.WaitGoes);
    }

    // since when it waits: "Waiting for 12 min"; what silences has an end too: "Waits 11:02 to 11:12"
    function since(it as Dictionary, now as Number) as String {
        var c = confirmed(it);
        var most = Outbox.patience(it);
        if (most != null) {
            return Lang.format(AppWords.s(Rez.Strings.WaitUntil), [AppInput.hm(c), AppInput.hm(c + most)]);
        }
        var m = (now - c) / 60;
        if (c == 0 || m < 1) {
            return AppWords.s(Rez.Strings.SendWait);
        }
        return Lang.format(AppWords.s(Rez.Strings.WaitFor), [m < 60 ? m + " min" : Durations.short(now - c, " ")]);
    }

    // what it is: [its words, the short ones, their colour]
    function name(it as Dictionary, now as Number) as Array {
        if ("m".equals(it.get("w"))) {
            var act = it.get("do") as String;
            return [said(it, true), act.equals("mute") ? AppMute.pick(it.get("side") as String, Rez.Strings.Mute, Rez.Strings.MuteLowsT, Rez.Strings.MuteHighsT)
                : AppMute.sendTitle(act, it.get("side") as String, 0), AppMath.pal("note")];
        }
        var t = at(it);
        if (it.get("k") == null || t == null) {
            return [AppInput.hm(confirmed(it)), "", AppMath.SOFT];
        }
        return [what(it) + " · " + when(t, now), amt(it) + " · " + when(t, now), AppMath.pal(it.get("k") as String)];
    }

    // the words of [name] that fit under the title, and their baseline
    function under(n as Array) as Array {
        var y = -96 + AppDraw.capOf(AppDraw.TI);
        var long = (n[1] as String).length() == 0 || AppDraw.ww(n[0] as String, AppDraw.XT) <= 2 * AppScreens.edgeX(y - AppDraw.capOf(AppDraw.TI)) - 4;
        return [n[long ? 0 : 1], y];
    }

    function page(g as AppG, it as Dictionary, now as Number, sel as Number, silent as Boolean) as Void {
        var TI = AppDraw.TI;
        var XT = AppDraw.XT;
        noPhone(g, 0, -160, 24);
        AppScreens.fitW(g, -110, title(it), AppDraw.ME, AppMath.INK);
        var n = name(it, now);
        var l = under(n);
        var yL = l[1] as Numeric;
        AppScreens.fitW(g, yL, l[0] as String, TI, n[2] as Number);
        AppScreens.fitW(g, yL + 9 + AppDraw.capOf(XT), since(it, now), XT, AppMath.SOFT);
        var last = undoes(it) ? 1 : 0;
        for (var i = 0; i <= last; i++) {
            var y = AppMute.BTN[i] as Number;
            var on = i == sel;
            var off = i == 0 && !can(it);
            var s = AppWords.s(i == 0 ? Rez.Strings.SendNow : Rez.Strings.Undo);
            g.r(-130, y - 26, 260, 52, 26, on && !off ? AppMath.INK : AppMath.CARD2, 1.0, 0);
            if (on && off) {
                g.r(-130, y - 26, 260, 52, 26, AppMath.SOFT, 1.0, 2);
            }
            g.w(0, y + AppDraw.capOf(AppDraw.SM) / 2, s, AppDrawApp.fitRole(s, AppDraw.SM, 230), off ? AppMath.DIM : on ? AppMath.ON : AppMath.INK, MIDDLE);
        }
        var fy = (AppMute.BTN[last] as Number) + 32 + AppDraw.capOf(XT);
        var h = AppDraw.lh(XT) * 0.85;
        AppScreens.lines(g, fy, AppDrawApp.wrap(foot(it, silent), XT, 2 * AppScreens.edgeX(fy + h) - 8), XT, h, AppMath.SOFT);
        AppScreens.btnHint(g, 60, AppMath.INK);
    }

    // the button a tap at [y] is on (0 Send now, 1 Undo), -1 none
    function button(it as Dictionary, y as Float) as Number {
        return AppMute.hit(AppMute.BTN, undoes(it) ? 2 : 1, y, 26);
    }

    // whether the phone was there and still didn't answer: Garmin Connect has the watch, and Sukrara said nothing
    function silent() as Boolean {
        return System.getDeviceSettings().phoneConnected;
    }
}

// The list of what waits (S.waitList): UP / DOWN move the selection, START or a tap opens one, BACK goes back.
class WaitListDelegate extends TapDelegate {
    var view as AppView;

    function initialize(v as AppView) {
        TapDelegate.initialize();
        view = v;
    }

    function onNextPage() as Boolean {
        return move(1);
    }

    function onPreviousPage() as Boolean {
        return move(-1);
    }

    function move(by as Number) as Boolean {
        var n = AppWait.items(Time.now().value()).size();
        if (n > 0) {
            view.sel = (view.sel + by + n) % n;
            view.refresh();
        }
        return true;
    }

    function select() as Void {
        open(view.sel);
    }

    function open(i as Number) as Void {
        var l = AppWait.items(Time.now().value());
        if (i >= 0 && i < l.size()) {
            view.sel = i;
            AppNav.wait(l[i], 1, view.under + 1);
        }
    }

    function onTap(e as WatchUi.ClickEvent) as Boolean {
        var y = (e.getCoordinates()[1] - AppDraw.oy) / AppDraw.s;
        var n = AppWait.items(Time.now().value()).size();
        var i = AppMute.hit(AppLists.ys(), n < 4 ? n : 4, y, 29);
        if (i >= 0) {
            open(AppWait.first(view.sel, n) + i);
        }
        return true;
    }
}
