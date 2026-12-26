// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Lang;
import Toybox.Math;
import Toybox.WatchUi;

// app.js's parts that the glance and the app share, ported function by function: value(), ring(), lastStack(),
// drawSlot(), pill(), the glance (S.glance).
(:glance)
module AppParts {
    const START = -1;
    const MIDDLE = 0;
    const END = 1;
    const BANDS = ["veryLow", "low", "tight", "target", "high", "veryHigh"];

    // the width of a value [str] at [fs] with its arrow when [arrow] (app.js valueWidth())
    function width(str as String, arrow as Boolean, fs as Numeric) as Float {
        var cap = fs * 0.668;
        return (AppMath.bw(str, fs) + (arrow ? fs * 0.1 + cap * 0.78 : 0)).toFloat();
    }

    // the value and its arrow as one group (app.js value()); returns [x0, x1, top]. [col] null = its colour
    function value(g as AppG, d as AppData, x as Numeric, y as Numeric, fs as Numeric, anchor as Number, arrow as Boolean, col as Number?) as Array<Float> {
        var str = AppMath.fmtG(d.g as Number, d.unit);
        var vw = AppMath.bw(str, fs);
        var cap = fs * 0.668;
        var box = cap * 0.78;
        var gap = fs * 0.1;
        var showArrow = arrow && d.rate != null;
        var w = vw + (showArrow ? gap + box : 0);
        var x0 = anchor == START ? x : anchor == END ? x - w : x - w / 2;
        var c = col != null ? col : d.valColour();
        g.n(x0, y, str, fs, c, START);
        // old: struck through and a hollow ring for the arrow, in the value's own colour (grey, or the ink on a block)
        var old = d.age >= 5;
        if (old) {
            g.line(x0 - 4, y - cap / 2, x0 + vw + 4, y - cap / 2, c, fs * 0.05 > 3 ? fs * 0.05 : 3);
        }
        if (showArrow) {
            var ax = x0 + vw + gap + box / 2;
            if (old) {
                g.c(ax, y - cap / 2, box * 0.28, c, 1.0, box * 0.1);
            } else {
                g.arrow(ax, y - cap / 2, box, d.deg, d.doubled, c);
            }
        }
        return [x0.toFloat(), (x0 + w).toFloat(), (y - cap).toFloat()];
    }

    // a metric's ring (the card's): a time-in-range one's segments clockwise from 12 in the rings' order, its number
    // inside; another metric only its number in the empty ring
    function ring(g as AppG, d as AppData, cx as Numeric, cy as Numeric, r as Numeric, sw as Numeric, m as Dictionary, nfs as Numeric) as Void {
        var dim = m.get("dim") == true;
        g.c(cx, cy, r, AppMath.GRID, 1.0, sw);
        var b = m.get("b");
        if ("tir".equals(m.get("k")) && b instanceof Array) {
            var tot = 0;
            for (var i = 0; i < d.ro.size(); i++) {
                tot += b[d.ro[i] as Number] as Number;
            }
            var a = 0.0;
            for (var i = 0; tot > 0 && i < d.ro.size(); i++) {
                var k = d.ro[i] as Number;
                var v = b[k] as Number;
                if (v == 0) {
                    continue;
                }
                var span = v * 360.0 / tot;
                if (span > 4) {
                    g.a(cx, cy, r, a + 2, a + span - 2, dim ? AppMath.DIM : AppMath.pal(BANDS[k]), 1.0, sw, false);
                }
                a += span;
            }
        }
        g.t(cx, cy + nfs * 0.34, number(d, m), nfs, 700, dim ? AppMath.SOFT : AppMath.INK, MIDDLE);
    }

    // a metric's number as the card shows it: tir %, gmi %, avg in the unit, cv %
    function number(d as AppData, m as Dictionary) as String {
        var v = m.get("v");
        if (v == null) {
            return "--";
        }
        var k = m.get("k");
        if ("avg".equals(k)) {
            return AppMath.fmtG(v as Numeric, d.unit);
        }
        if ("gmi".equals(k)) {
            return (v as Numeric).toFloat().format("%.1f");
        }
        return (v as Numeric).toNumber().toString();
    }

    // the last treatment in a ring's room (app.js lastStack): the kind's mark over the time since ("35m"); from 1 h on
    // two lines ("1h" / "5m") with the mark left of the first; words in [role]
    function lastStack(g as AppG, cx as Numeric, cy as Numeric, size as Numeric, k as String, m as Number, role as Number) as Void {
        var parts = AppMath.timeSince(m);
        var col = AppMath.pal(k);
        var cap = AppDraw.capOf(role);
        var ms = size * 0.3 < cap * 0.8 ? size * 0.3 : cap * 0.8;
        var gap = cap * 0.3;
        var two = parts.size() == 2;
        var y0 = cy - (two ? 2 * cap + gap : ms + gap + cap) / 2;
        // the mark's centre: over the time, or left of its first line (the two centred together, 3 apart)
        var mx = two ? cx - AppDraw.ww(parts[0], role) / 2 - 1.5 : cx;
        var my = y0 + (two ? cap : ms) / 2;
        var h = ms / 2;
        if (k.equals("carbs")) {
            g.c(mx, my, ms * 0.4, col, 1.0, 0);
        } else {
            var q = ms * 0.42;
            var tri = [mx - h, my - q, mx + h, my - q, mx, my + q];
            if (k.equals("long")) {
                g.l(tri.addAll([mx - h, my - q]), col, 1.0, 2, null);
            } else {
                g.p(tri, col, 1.0);
            }
        }
        g.w(two ? mx + h + 3 : cx, y0 + (two ? 0 : ms + gap) + cap, parts[0], role, AppMath.INK, two ? START : MIDDLE);
        if (two) {
            g.w(cx, y0 + 2 * cap + gap, parts[1], role, AppMath.SOFT, MIDDLE);
        }
    }

    // a drop (active insulin's mark) centred on [x], [y], [s] tall (app.js drop)
    const DROP = [0, -50, 22, -18, 32, 2, 31, 20, 22, 33, 8, 40, -8, 40, -22, 33, -31, 20, -32, 2, -22, -18];

    function drop(g as AppG, x as Numeric, y as Numeric, s as Numeric, col as Number) as Void {
        var pts = [] as Array;
        for (var i = 0; i < DROP.size(); i += 2) {
            pts.add(x + DROP[i] * s / 100.0);
            pts.add(y + DROP[i + 1] * s / 100.0);
        }
        g.p(pts, col, 1.0);
    }

    // the pump's active insulin in a ring's room (app.js iobStack): its drop over the amount ("2.4u"); old: the amount
    // struck, grey, over its age ("15m")
    function iobStack(g as AppG, cx as Numeric, cy as Numeric, size as Numeric, text as String, old as Boolean, ago as Number, role as Number) as Void {
        var cap = AppDraw.capOf(role);
        var ms = size * 0.3 < cap * 0.8 ? size * 0.3 : cap * 0.8;
        var gap = cap * 0.3;
        var s = text + "u";
        if (!old) {
            var y0 = cy - (ms + gap + cap) / 2;
            drop(g, cx, y0 + ms / 2, ms, AppMath.pal("rapid"));
            g.w(cx, y0 + ms + gap + cap, s, role, AppMath.INK, MIDDLE);
            return;
        }
        var y1 = cy - (2 * cap + gap) / 2;
        var h0 = AppDraw.ww(s, role) / 2;
        g.w(cx, y1 + cap, s, role, AppMath.SOFT, MIDDLE);
        g.line(cx - h0 - 1, y1 + cap / 2, cx + h0 + 1, y1 + cap / 2, AppMath.SOFT, 2);
        var parts = AppMath.timeSince(ago);
        g.w(cx, y1 + 2 * cap + gap, parts.size() > 1 ? parts[0] + parts[1] : parts[0], role, AppMath.SOFT, MIDDLE);
    }

    // the pump's state's colour (app.js modeCol)
    function modeCol(k as String) as Number {
        return k.equals("stopped") || k.equals("pauseOver") ? AppMath.pal("low") : k.equals("more") ? 0xFFD045
            : k.equals("less") ? AppMath.pal("long") : k.equals("sleep") ? 0x9FA8DA : AppMath.SOFT;
    }

    // the pump's state in a ring's room (app.js modeStack): a square in its colour over its word or value; a word too
    // wide for the room on two lines at its first space, the square left of the first
    function modeStack(g as AppG, cx as Numeric, cy as Numeric, size as Numeric, k as String, w as String, role as Number) as Void {
        var cap = AppDraw.capOf(role);
        var ms = (size * 0.3 < cap * 0.8 ? size * 0.3 : cap * 0.8) * 0.8;
        var gap = cap * 0.3;
        var col = modeCol(k);
        var sp = w.find(" ");
        if (sp == null || sp == 0 || AppDraw.ww(w, role) <= size + 8) {
            var y0 = cy - (ms + gap + cap) / 2;
            g.r(cx - ms / 2, y0, ms, ms, ms * 0.25, col, 1.0, 0);
            g.w(cx, y0 + ms + gap + cap, w, role, col, MIDDLE);
            return;
        }
        var a = w.substring(0, sp) as String;
        var y1 = cy - (2 * cap + gap) / 2;
        var mx = cx - AppDraw.ww(a, role) / 2 - 1.5;
        g.r(mx - ms / 2, y1 + cap / 2 - ms / 2, ms, ms, ms * 0.25, col, 1.0, 0);
        g.w(mx + ms / 2 + 3, y1 + cap, a, role, col, START);
        g.w(cx, y1 + 2 * cap + gap, w.substring(sp + 1, w.length()) as String, role, col, MIDDLE);
    }

    // a place's width (app.js placeW): a ring's room [w], or the pump's words where they are wider
    function placeW(s as Array, w as Numeric, role as Number) as Float {
        var t = 0.0;
        if ("iob".equals(s[0])) {
            t = AppDraw.ww((s[1] as String) + "u", role) + 2;
        } else if ("mode".equals(s[0])) {
            var m = s[2] as String;
            var sp = m.find(" ");
            t = AppDraw.ww(m, role);
            if (sp != null && sp > 0 && t > w + 8) {
                var a = AppDraw.ww(m.substring(0, sp) as String, role) + AppDraw.capOf(role) * 0.64 + 3;
                var b = AppDraw.ww(m.substring(sp + 1, m.length()) as String, role);
                t = a > b ? a : b;
            }
            t += 2;
        }
        return (t > w ? t : w).toFloat();
    }

    function drawSlot(g as AppG, d as AppData, s as Array, cx as Numeric, cy as Numeric, r as Numeric, sw as Numeric, nfs as Numeric, role as Number) as Void {
        if ("last".equals(s[0])) {
            lastStack(g, cx, cy, 2 * r + sw, s[1] as String, s[2] as Number, role);
        } else if ("iob".equals(s[0])) {
            iobStack(g, cx, cy, 2 * r + sw, s[1] as String, s[2] as Boolean, s[3] as Number, role);
        } else if ("mode".equals(s[0])) {
            modeStack(g, cx, cy, 2 * r + sw, s[1] as String, s[2] as String, role);
        } else {
            ring(g, d, cx, cy, r, sw, s[1] as Dictionary, nfs);
        }
    }

    // Sukrara's pill (app.js pill()): [p] = [kind, text, filled, icon], its words in [role], [tall] caps high; returns
    // its width
    function pillWidth(text as String, role as Number) as Float {
        return AppDraw.capOf(role) * 2.75 + AppDraw.ww(text, role);
    }

    function pill(g as AppG, x as Numeric, y as Numeric, p as Array, role as Number, tall as Float, anchor as Number) as Float {
        var fs = AppDraw.capOf(role);
        var h = fs * tall;
        var iw = fs * 1.05;
        var padL = fs * 0.6;
        var text = p[1] as String;
        var w = pillWidth(text, role);
        var x0 = anchor == START ? x : anchor == END ? x - w : x - w / 2;
        var col = AppMath.pal(p[0] as String);
        var filled = p[2] as Boolean;
        g.r(x0, y - h / 2, w, h, h / 2, col, filled ? 1.0 : 0.24, 0);
        if (GlanceFontTable.MIP && !filled) {
            // MIP: the tonal pill's tint is a dither; its edge an outline in the kind's colour
            g.r(x0, y - h / 2, w, h, h / 2, col, 1.0, 2);
        }
        var fg = filled ? AppMath.ON : col;
        g.icon(p[3] as String, x0 + padL + iw / 2, y, iw, fg);
        g.w(x0 + padL + iw + fs * 0.4, y + fs / 2, text, role, fg, START);
        return w.toFloat();
    }

    // the warm-up's pie: a ring and the share done filled from 12 (app.js noValue)
    function pie(g as AppG, cx as Numeric, cy as Numeric, r as Numeric, sw as Numeric, warm as Float) as Void {
        g.c(cx, cy, r, AppMath.SOFT, 1.0, sw);
        var ri = r * 0.72;
        var pts = [cx, cy];
        var n = (warm * 24).toNumber() + 1;
        for (var i = 0; i <= n; i++) {
            var q = AppMath.P(ri, warm * 360.0 * i / n);
            pts.add(cx + q[0]);
            pts.add(cy + q[1]);
        }
        if (warm > 0) {
            g.p(pts, AppMath.SOFT, 1.0);
        }
    }

    function sendingText(snd as String) as String {
        return AppWords.s(snd.equals("ask") ? Rez.Strings.SendAsk : snd.equals("wait") ? Rez.Strings.SendWait
            : snd.equals("update") ? Rez.Strings.SendUpdate : snd.equals("lost") ? Rez.Strings.NotLogged : Rez.Strings.SendSent);
    }

    // ---- the glance (S.glance): its own area right of Sukrara's icon, x −83 … 165, y −51.5 … 51.5 -------------
    function glance(g as AppG, d as AppData) as Void {
        var x0 = -83;
        var x1 = x0 + AppDraw.gw;
        var GL = AppDraw.GL;
        var gc = AppDraw.capOf(GL);
        // waiting for the phone (SPEC §4.3): it never sent anything; selecting it opens the app's waiting page. Every
        // word in the glance's font, on one line where it fits the content's width, else the title's two halves; the
        // lines centred on its middle
        // a payload of another version: the app to update alone (the face and the app's page show the glucose), on one
        // line or the two halves
        if (d.sent && d.update != null) {
            var us = "app".equals(d.update) ? [AppWords.s(Rez.Strings.UpdateApp)] : [AppWords.s(Rez.Strings.UpdatePhone)];
            if (AppDraw.ww(us[0], GL) > x1 - x0 && !"app".equals(d.update)) {
                us = [AppWords.s(Rez.Strings.UpdatePhone1), AppWords.s(Rez.Strings.UpdatePhone2)];
            }
            var ulh = AppDraw.lh(GL);
            for (var i = 0; i < us.size(); i++) {
                g.w(x0, -(us.size() - 1) * ulh / 2 + gc / 2 + i * ulh, us[i], GL, AppMath.INK, START);
            }
            return;
        }
        if (!d.sent || d.g == null && !d.sensorState.equals("warmup")) {
            var ls = [AppWords.s(d.sent ? Rez.Strings.NoReadings : Rez.Strings.SetupTitle)];
            if (!d.sent && AppDraw.ww(ls[0], GL) > x1 - x0) {
                ls = [AppWords.s(Rez.Strings.SetupTitle1), AppWords.s(Rez.Strings.SetupTitle2)];
            }
            var lh = AppDraw.lh(GL);
            for (var i = 0; i < ls.size(); i++) {
                g.w(x0, -(ls.size() - 1) * lh / 2 + gc / 2 + i * lh, ls[i], GL, AppMath.SOFT, START);
            }
            return;
        }
        if (d.noValue()) {
            if (d.sensorState.equals("warmup")) {
                pie(g, x0 + 14, -14, 14, 2.2, d.warm);
                g.w(x0 + 36, -14 + gc / 2, AppWords.s(Rez.Strings.WWarming), GL, AppMath.INK, START);
                g.w(x0, 14 + gc + 4, Lang.format(AppWords.s(Rez.Strings.WReadyAt), [d.readyAt]), GL, AppMath.SOFT, START);
            } else {
                g.w(x0, -18, AppWords.s(Rez.Strings.WNoSince), GL, AppMath.SOFT, START);
                g.t(x0, 30, d.readAt, 38, 600, AppMath.INK, START);
            }
            return;
        }
        var snd = Sending.state(d.now);
        var late = d.age >= 1.5;
        var fs = d.pill != null || late || snd != null ? 54 : 58;
        // the same two places as page 1 (main, then the last treatment or the second metric), from the right edge;
        // decided with the widest value (288 and its arrow) at the smallest size, so they never change with the
        // reading; the value then takes the largest size that fits beside them (app.js S.glance, SPEC §14.1)
        var rr = 23;
        var sw = 5;
        var w = 2 * rr + sw;
        var n = d.slots.size() < 2 ? d.slots.size() : 2;
        // each place's width: a ring's, or the pump's words where they are wider
        var pw = [w.toFloat(), w.toFloat()] as Array<Float>;
        for (var i = 0; i < n; i++) {
            pw[i] = placeW(d.slots[i] as Array, w, GL);
        }
        var need = pw[0] + pw[1] + 6 + 10;
        var floor = fs - 12;
        if (x1 - (x0 + width("288", true, floor)) < need) {
            n = n < 1 ? n : 1;
            need = pw[0] + 10;
        }
        var str = AppMath.fmtG(d.g as Number, d.unit);
        while (fs > floor && x1 - (x0 + width(str, d.rate != null, fs)) < need) {
            fs -= 2;
        }
        // the places that fit beside the value, from the right edge; [left]: the last one's left edge
        var room = x1 - (x0 + width(str, d.rate != null, fs) + 10);
        var left = x1.toFloat();
        var m = 0;
        for (; m < n && room >= pw[m]; m++) {
            left -= pw[m] + 6;
            room -= pw[m] + 6;
        }
        left += 6;
        // the row under the value: the reading's time when late, Sukrara's pill (1.5 caps tall), then the outbox's line
        // (Waiting for the phone, Sent, The phone has a question, Not logged) where it fits after the rest
        var s = snd != null ? sendingText(snd) : null;
        var ws = s != null ? AppDraw.ww(s, GL) : 0.0;
        // Not logged is there until the app has said it: the time and the pill give way where they don't fit beside it
        var lost = "lost".equals(snd);
        var most = lost ? x1 - ws - 10 : 9999;
        var ax = x0.toFloat();
        var wt = late ? AppDraw.ww(d.readAt, GL) : 0.0;
        var tx = late && ax + wt <= most ? ax : null;
        if (tx != null) {
            ax += wt + 10;
        }
        var wp = d.pill != null ? pillWidth((d.pill as Array)[1] as String, GL) : 0.0;
        var px = d.pill != null && ax + wp <= most ? ax : null;
        if (px != null) {
            ax += wp + 10;
        }
        // the places stay on the content's middle while the row ends left of them (SPEC §3; the owner, 2026-11-23:
        // centred), else they rise beside the value, centred on it
        var mid = ax + (lost ? ws : -10) <= left - 10;
        if (s != null && ax + ws > (mid ? left - 10 : x1)) {
            s = null;
        }
        var row = tx != null || px != null || s != null;
        // the block (the value's caps, 8, the row) centred on the content's middle
        var rowH = gc * 1.5;
        var cap = fs * 0.668;
        var vy = row ? (cap - 8 - rowH) / 2 : cap / 2;
        var cy = vy + 8 + rowH / 2;
        var sy = row && !mid ? vy - cap / 2 : 0;
        value(g, d, x0, vy, fs, START, true, null);
        var x = x1;
        for (var i = 0; i < m; i++) {
            drawSlot(g, d, d.slots[i] as Array, x - pw[i] / 2.0, sy, rr, sw, 23, GL);
            x -= pw[i] + 6;
        }
        if (tx != null) {
            g.w(tx, cy + gc / 2, d.readAt, GL, AppMath.SOFT, START);
        }
        if (px != null) {
            pill(g, px, cy, d.pill as Array, GL, 1.5, START);
        }
        if (s != null) {
            g.w(ax, cy + gc / 2, s, GL, lost || snd.equals("ask") || snd.equals("update") ? AppMath.pal("high") : AppMath.SOFT, START);
        }
    }
}
