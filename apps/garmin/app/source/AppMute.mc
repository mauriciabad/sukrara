// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;
import Toybox.Timer;
import Toybox.WatchUi;

// Mute and Remind less (SPEC §7), ported from app.js S.muteLengths, S.muteDone, S.muted, S.remindDone: each screen
// pushes its display list from the flow's state (MuteView). [side] is the payload's: all (Mute all), low or high.
module AppMute {
    const START = -1;
    const MIDDLE = 0;

    const BTN = [4, 60];

    // the lengths offered: a side's mute always ends (contracts/alerts SPEC), Mute all may last until turned off (0)
    function mins(side as String) as Array<Number> {
        return side.equals("all") ? [15, 30, 60, 120, 0] : [15, 30, 60, 120];
    }

    function length(min as Number) as String {
        var ids = {15 => Rez.Strings.Min15, 30 => Rez.Strings.Min30, 60 => Rez.Strings.Min60, 120 => Rez.Strings.Min120};
        var id = ids.get(min);
        return AppWords.s(id != null ? id as ResourceId : Rez.Strings.UntilOff);
    }

    function pick(side as String, all as ResourceId, low as ResourceId, high as ResourceId) as String {
        return AppWords.s(side.equals("low") ? low : side.equals("high") ? high : all);
    }

    // "Alerts muted" / "Lows muted" / "Highs muted"
    function title(side as String) as String {
        return pick(side, Rez.Strings.AlertsMuted, Rez.Strings.LowsMuted, Rez.Strings.HighsMuted);
    }

    // the done screen's line: "for 30 min · until 21:11", or "until you unmute"
    function doneLine(min as Number, at as Number) as String {
        if (min == 0) {
            return AppWords.s(Rez.Strings.UntilYou);
        }
        return Lang.format(AppWords.s(Rez.Strings.ForUntil), [length(min), AppInput.hm(at + min * 60)]);
    }

    // the muted screen's line from the time left ([left] s, or "never"): "1h 20m left · until 22:01"
    function leftLine(left, now as Number) as String {
        if (!(left instanceof Number)) {
            return AppWords.s(Rez.Strings.UntilYou);
        }
        return Lang.format(AppWords.s(Rez.Strings.LeftUntil), [Durations.short(left, " "), AppInput.hm(now + left)]);
    }

    // what a write says while it goes: "Mute lows · 30 min", "Unmute", "Remind less"
    function sendTitle(act as String, side as String, min as Number) as String {
        if (act.equals("mute")) {
            return pick(side, Rez.Strings.Mute, Rez.Strings.MuteLowsT, Rez.Strings.MuteHighsT) + " · " + length(min);
        }
        return AppWords.s(act.equals("unmute") ? Rez.Strings.Unmute : act.equals("less") ? Rez.Strings.RemindLess : Rez.Strings.RemindUsual);
    }

    // Remind less / as usual done: "Lows: remind less"
    function remindTitle(act as String, side as String) as String {
        var low = side.equals("low");
        if (act.equals("less")) {
            return AppWords.s(low ? Rez.Strings.LowsLess : Rez.Strings.HighsLess);
        }
        return AppWords.s(low ? Rez.Strings.LowsUsual : Rez.Strings.HighsUsual);
    }

    // the lengths' rows ([n] of them, the taps too): [their y, the pitch]; they share the room under the title and its
    // line (app.js S.muteLengths)
    function rowsAt(n as Number) as Array {
        var y0 = -128 + 10 + AppDraw.capOf(AppDraw.XT) + 12;
        var room = (AppFontTable.RECT ? AppScreens.hh() - 8 : 168) - y0;
        var pitch = AppDraw.lh(AppDraw.SM) + 6;
        var q = room / (n < 5 ? n : 5);
        pitch = q < pitch ? q : pitch;
        var ys = [];
        for (var i = 0; i < n; i++) {
            ys.add(y0 + pitch / 2 + i * pitch);
        }
        return [ys, pitch];
    }

    // ---- the lengths (S.muteLengths): [sel] the selected one ----------------------------------------------------
    function lengths(g as AppG, side as String, sel as Number) as Void {
        AppScreens.fitW(g, -128, pick(side, Rez.Strings.MuteAllT, Rez.Strings.MuteLowsT, Rez.Strings.MuteHighsT), AppDraw.SM, AppMath.INK);
        AppScreens.fitW(g, -128 + 10 + AppDraw.capOf(AppDraw.XT), AppWords.s(side.equals("all") ? Rez.Strings.MuteAllSub : Rez.Strings.MuteSideSub), AppDraw.XT, AppMath.SOFT);
        var ms = mins(side);
        var R = rowsAt(ms.size());
        var ys = R[0] as Array;
        var pitch = R[1] as Float;
        for (var i = 0; i < ms.size(); i++) {
            var y = ys[i] as Float;
            var on = i == sel;
            if (on) {
                g.r(-150, y - pitch / 2 + 1, 300, pitch - 2, (pitch - 2) / 2, AppMath.CARD2, 1.0, 0);
            }
            AppScreens.fitW(g, y + AppDraw.capOf(AppDraw.SM) / 2, length(ms[i]), AppDraw.SM, on ? AppMath.INK : AppMath.SOFT);
        }
        AppScreens.btnHint(g, 60, AppMath.INK);
    }

    // ---- muted (S.muteDone, S.remindDone): the bell in its colour, the title, the line, Undo with its countdown ----
    function done(g as AppG, icon as String, col as Number, title as String, line as String?, left as Float) as Void {
        g.c(0, -56, 46, col, 0.24, 0);
        g.icon(icon, 0, -56, 44, col);
        AppScreens.fitW(g, 28, title, AppDraw.ME, AppMath.INK);
        if (line != null) {
            AppScreens.fitW(g, 38 + AppDraw.capOf(AppDraw.TI) + 6, line, AppDraw.TI, AppMath.SOFT);
        }
        if (left > 0) {
            AppLog.undo(g, 96, left);
            AppScreens.btnHint(g, 60, AppMath.INK);
        }
    }

    // ---- while muted (S.muted): Unmute / Change time, [sel] the selected one (filled) ---------------------------
    function muted(g as AppG, side as String, line as String, sel as Number) as Void {
        var note = AppMath.pal("note");
        g.icon("bellOff", 0, -118, 30, note);
        AppScreens.fitW(g, -70, title(side), AppDraw.ME, AppMath.INK);
        AppScreens.fitW(g, -62 + AppDraw.capOf(AppDraw.TI) + 6, line, AppDraw.TI, AppMath.SOFT);
        var items = [AppWords.s(Rez.Strings.Unmute), AppWords.s(Rez.Strings.ChangeTime)];
        for (var i = 0; i < 2; i++) {
            var y = BTN[i] as Number;
            var on = i == sel;
            g.r(-130, y - 26, 260, 52, 26, on ? note : AppMath.CARD2, 1.0, 0);
            g.w(0, y + AppDraw.capOf(AppDraw.SM) / 2, items[i], AppDrawApp.fitRole(items[i], AppDraw.SM, 230), on ? AppMath.ON : AppMath.INK, MIDDLE);
        }
        // the foot: xtiny, on two lines where one is wider than the screen there
        if (side.equals("all")) {
            var XT = AppDraw.XT;
            var fy = 98 + AppDraw.capOf(XT);
            AppScreens.lines(g, fy, AppDrawApp.wrap(AppWords.s(Rez.Strings.MutedAllSub), XT, 2 * AppScreens.edgeX(fy + AppDraw.lh(XT)) - 8), XT,
                AppDraw.lh(XT) * 0.85, AppMath.SOFT);
        }
        AppScreens.btnHint(g, 60, AppMath.INK);
    }

    // after the answer to the action [id]: null = the phone did it, else what the watch says instead: it waits in the outbox
    // (the background sends it, within Outbox.MUTE_LATE_S), or the phone didn't take it and nothing changed
    function failed(id as String) as ResourceId? {
        if (Outbox.find(Outbox.items(), id) != null) {
            return Rez.Strings.SendWait;
        }
        var r = Outbox.said(id);
        return "done".equals(r) || "known".equals(r) ? null : Rez.Strings.NotSentShort;
    }

    // which row a tap at [y] hits, on the lengths ([n] rows) or the muted screen's buttons; -1 none
    function hit(ys as Array, n as Number, y as Float, half as Number) as Number {
        for (var i = 0; i < n && i < ys.size(); i++) {
            if (y > (ys[i] as Numeric) - half && y < (ys[i] as Numeric) + half) {
                return i;
            }
        }
        return -1;
    }
}

// The mute flows on one view (SPEC §7, §12): the lengths → sending → muted (Undo 10 s); while muted, Unmute / Change
// time; Remind less / as usual from an alert → sending → done (Undo 10 s: the other one). What the phone answers decides
// the screen: done (known) → the done screen; no answer → Not muted yet (SPEC §6.1: Send now, Undo), where one that waits opens too
// (AppNav.wait).
class MuteView extends WatchUi.View {
    const UNDO_MS = 10000;
    const WAIT_MS = 8000;
    const SAID_MS = 3000;

    var side as String; // all, low, high
    var state as String; // lengths, muted, sending, waits, done, said
    var all as Number = 0; // the views to pop when nothing waits any more: the list of what waits too (AppNav.pops)
    var item as Dictionary? = null; // the outbox's item that waits
    var silent as Boolean = false; // the phone is there and didn't answer
    var brief as Boolean = false; // the waiting page closes by itself: it came after muting, and nobody has touched it
    var closed as Boolean = false; // popped: an answer that comes after it isn't for it any more
    var act as String = "mute"; // mute, unmute, less, usual
    var min as Number = 30;
    var sel as Number = 1;
    var undoing as Boolean = false;
    var depth as Number = 1; // the views to pop when the flow ends
    var at as Number = 0; // when it was sent (watch clock): the done screen's "until"
    var saidText as String = "";
    var _from as String? = null; // the state BACK on the lengths returns to (Change time: muted)
    var _id as String? = null;
    var _t0 as Number = 0;
    var _spin as Number = 0;
    var _timer as Timer.Timer? = null;
    var _go as Boolean = false;

    // [st] lengths / muted, or sending with [a] less / usual (an alert's Remind less: sent at once)
    function initialize(s as String, st as String, a as String, d as Number) {
        View.initialize();
        side = s;
        state = st;
        act = a;
        depth = d;
        _go = st.equals("sending");
        sel = st.equals("muted") ? 0 : 1;
    }

    function onShow() as Void {
        if (_go) {
            _go = false;
            send();
        } else if (_timer == null) {
            startTimer(state.equals("lengths") || state.equals("muted") ? 10000 : state.equals("waits") ? 1000 : 100);
        }
    }

    function onHide() as Void {
        stopTimer();
    }

    function rows() as Number {
        return state.equals("muted") ? 2 : AppMute.mins(side).size();
    }

    function move(by as Number) as Void {
        if (state.equals("lengths") || state.equals("muted")) {
            var n = rows();
            sel = (sel + by + n) % n;
            WatchUi.requestUpdate();
        } else if (state.equals("waits")) {
            sel = 1 - sel;
            brief = false;
            WatchUi.requestUpdate();
        }
    }

    // START or a tap on row [i]
    function choose(i as Number) as Void {
        if (state.equals("lengths")) {
            act = "mute";
            min = AppMute.mins(side)[i];
            send();
        } else if (state.equals("muted")) {
            if (i == 0) {
                act = "unmute";
                min = 0;
                send();
            } else {
                _from = "muted";
                state = "lengths";
                sel = 1;
                WatchUi.requestUpdate();
            }
        } else if (state.equals("waits")) {
            brief = false;
            if (i == 1) {
                takeBack();
            } else if (AppWait.can(item as Dictionary)) {
                go();
            }
        } else if (state.equals("done")) {
            undo();
        } else if (state.equals("said")) {
            close();
        }
    }

    function back() as Boolean {
        if (state.equals("lengths") && _from != null) {
            state = _from as String;
            _from = null;
            sel = 1;
            WatchUi.requestUpdate();
            return true;
        }
        if (state.equals("lengths") || state.equals("muted") || state.equals("waits") && !brief) {
            stopTimer();
            closed = true;
            WatchUi.popView(WatchUi.SLIDE_RIGHT);
            return true;
        }
        close();
        return true;
    }

    // into the outbox and sent at once
    function send() as Void {
        var it = Outbox.mute(act, side, min);
        _id = it.get("id") as String;
        Outbox.add(it);
        item = null;
        at = Time.now().value();
        go();
    }

    // the outbox's item goes now
    function go() as Void {
        state = "sending";
        _t0 = System.getTimer();
        startTimer(100);
        Outbox.flush(method(:answered));
        WatchUi.requestUpdate();
    }

    // the outbox went as far as it could: what became of this action
    function answered() as Void {
        if (closed || _id == null || !(state.equals("sending") || state.equals("waits"))) {
            return;
        }
        silent = AppWait.silent();
        look();
    }

    // it waits for the phone (SPEC §6.1): [it] after no answer ([just]: it closes by itself after 10 s), or opened from page 1 or the
    // one list
    function wait(it as Dictionary, just as Boolean) as Void {
        _id = it.get("id") as String;
        item = it;
        act = it.get("do") as String;
        side = it.get("side") as String;
        min = (it.get("min") as String).toNumber() as Number;
        if (!state.equals("waits") || _t0 == 0) {
            sel = 0;
        }
        brief = just;
        state = "waits";
        _t0 = System.getTimer();
        startTimer(1000);
    }

    // Undo while it waits: gone for good when the phone can't have it yet; one that was on its way is followed by its opposite; one
    // that the phone has just done is Muted, with its own Undo
    function takeBack() as Void {
        var r = Outbox.back(_id as String);
        if (r[0] == Outbox.LEFT) {
            look();
        } else if (r[0] == Outbox.GOES) {
            _id = r[1] as String;
            act = act.equals("mute") ? "unmute" : "usual";
            undoing = true;
            item = Outbox.find(Outbox.items(), _id);
            go();
        } else {
            say(AppWords.s(r[0] == Outbox.MAYBE ? Rez.Strings.WaitMaybeDone : Rez.Strings.Undone));
        }
    }

    // where this one is now: still in the outbox (Not muted yet), or what became of it
    function look() as Void {
        var it = Outbox.find(Outbox.items(), _id);
        if (it != null) {
            if (state.equals("waits")) {
                item = it;
            } else {
                wait(it, item == null);
            }
            WatchUi.requestUpdate();
            return;
        }
        if (undoing && item != null && Outbox.said(_id as String) == null) {
            // no answer to it, and gone: the background wrote the outbox as it was just before (LogView.undone). It goes again
            Outbox.add(item as Dictionary);
            go();
            return;
        }
        var failed = AppMute.failed(_id as String);
        if (failed != null) {
            say(AppWords.s(failed));
        } else if (undoing) {
            say(AppWords.s(act.equals("unmute") ? unmuted() : Rez.Strings.Undone));
        } else if (act.equals("unmute")) {
            say(AppWords.s(unmuted()));
        } else {
            state = "done";
            at = Time.now().value(); // its length counts from when the phone did it
            _t0 = System.getTimer();
            startTimer(100);
            AppNav.confirm();
        }
        WatchUi.requestUpdate();
    }

    function unmuted() as ResourceId {
        return side.equals("low") ? Rez.Strings.LowsUnmuted : side.equals("high") ? Rez.Strings.HighsUnmuted : Rez.Strings.Unmuted;
    }

    function say(text as String) as Void {
        saidText = text;
        state = "said";
        _t0 = System.getTimer();
        WatchUi.requestUpdate();
    }

    // Undo (10 s after done): the other action, sent at once
    function undo() as Void {
        undoing = true;
        act = act.equals("mute") ? "unmute" : act.equals("less") ? "usual" : "less";
        min = 0;
        send();
    }

    function tick() as Void {
        var t = System.getTimer() - _t0;
        if (state.equals("sending")) {
            _spin = (_spin + 30) % 360;
            if (t > WAIT_MS) {
                answered(); // no answer: it waits in the outbox
            }
        } else if (state.equals("waits") && !(brief && t > UNDO_MS)) {
            look(); // the background sends it too
        } else if (state.equals("waits") || state.equals("done") && t > UNDO_MS || state.equals("said") && t > SAID_MS) {
            close();
            return;
        }
        WatchUi.requestUpdate();
    }

    function startTimer(ms as Number) as Void {
        stopTimer();
        _timer = new Timer.Timer();
        (_timer as Timer.Timer).start(method(:tick), ms, true);
    }

    function stopTimer() as Void {
        if (_timer != null) {
            (_timer as Timer.Timer).stop();
            _timer = null;
        }
    }

    function close() as Void {
        stopTimer();
        closed = true;
        var n = AppNav.pops(depth, all);
        for (var i = 0; i < n; i++) {
            WatchUi.popView(WatchUi.SLIDE_RIGHT);
        }
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();
        AppView.setup();
        var g = new AppG();
        var now = Time.now().value();
        if (state.equals("lengths")) {
            AppMute.lengths(g, side, sel);
        } else if (state.equals("muted")) {
            var x = Link.inputs(now);
            AppMute.muted(g, side, AppMute.leftLine(x != null ? x.left : null, now), sel);
        } else if (state.equals("waits")) {
            AppWait.page(g, item as Dictionary, now, sel, silent);
        } else if (state.equals("sending")) {
            var col = act.equals("mute") || act.equals("unmute") ? AppMath.pal("note") : AppMath.pal(side);
            AppLog.sendingAs(g, col, AppMute.sendTitle(act, side, min), _spin);
        } else if (state.equals("done")) {
            var left = 1.0 - (System.getTimer() - _t0).toFloat() / UNDO_MS;
            left = left < 0 ? 0.0 : left;
            if (act.equals("mute")) {
                AppMute.done(g, "bellOff", AppMath.pal("note"), AppMute.title(side), AppMute.doneLine(min, at), left);
            } else {
                AppMute.done(g, act.equals("less") ? "bellPause" : "bell", AppMath.pal(side), AppMute.remindTitle(act, side), null, left);
            }
        } else {
            AppLog.said(g, saidText);
        }
        AppDraw.paint(dc, g);
    }
}

class MuteDelegate extends TapDelegate {
    var view as MuteView;

    function initialize(v as MuteView) {
        TapDelegate.initialize();
        view = v;
    }

    function onNextPage() as Boolean {
        view.move(1);
        return true;
    }

    function onPreviousPage() as Boolean {
        view.move(-1);
        return true;
    }

    function select() as Void {
        view.choose(view.sel);
    }

    function onBack() as Boolean {
        return view.back();
    }

    function onTap(e as WatchUi.ClickEvent) as Boolean {
        var y = (e.getCoordinates()[1] - AppDraw.oy) / AppDraw.s;
        var st = view.state;
        var i = st.equals("lengths") ? AppMute.hit(AppMute.rowsAt(view.rows())[0] as Array, view.rows(), y, 27)
            : st.equals("muted") || st.equals("waits") ? AppMute.hit(AppMute.BTN, 2, y, 26)
            : st.equals("done") && y > 86 && y < 140 ? 0 : st.equals("said") ? 0 : -1;
        if (i >= 0) {
            view.sel = i;
            view.choose(i);
        }
        return true;
    }
}
