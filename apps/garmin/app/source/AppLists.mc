// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Lang;
import Toybox.Time;
import Toybox.WatchUi;

// The one list (S.actions, SPEC §5): the three kinds in the phone's order (log.order), each with its last entry and how
// long ago, then Mute alerts (or Muted + the time left).
module AppLists {
    // the time since, as the list says it (app.js ago())
    function ago(m as Number) as String {
        if (m < 1) {
            return AppWords.now();
        }
        if (m < 60) {
            return m + "m";
        }
        if (m < 360) {
            return (m / 60) + "h" + (m % 60 != 0 ? " " + (m % 60) + "m" : "");
        }
        return ((m + 30) / 60) + "h";
    }

    // the rows: [kind, "mute" or "muted", label, icon, colour, sub, sub colour]
    function rows(d as AppData) as Array<Array> {
        var out = [] as Array<Array>;
        var p = Link.payload();
        var log = p != null ? p.get("log") : null;
        if (log instanceof Dictionary) {
            var names = {"rapid" => Rez.Strings.KRapid, "long" => Rez.Strings.KLong, "carbs" => Rez.Strings.KCarbs};
            for (var i = 0; i < d.order.size(); i++) {
                var k = d.order[i] as String;
                var id = names.get(k);
                if (id == null) {
                    continue;
                }
                var sub = null;
                for (var j = d.trk.size() - 1; j >= 0; j--) {
                    if (k.equals(d.trk[j])) {
                        sub = AppMath.amt(k, d.tra[j] as Numeric) + " · " + ago((d.trm[j] as Float).toNumber());
                        break;
                    }
                }
                out.add([k, AppWords.s(id as ResourceId), k, AppMath.pal(k), sub, null]);
            }
        }
        // Muted (all) or Lows / Highs muted (a side), with the time left: Unmute / Change time
        var x = Link.inputs(d.now);
        if (x != null && "muted".equals(x.status)) {
            var lf = x.left;
            var s = x.side;
            out.add(["muted", s instanceof String ? AppMute.title(s) : AppWords.muted(), "bellOff", AppMath.pal("note"),
                lf instanceof Number ? Durations.short(lf, " ") : null, AppMath.pal("note")]);
        } else {
            out.add(["mute", AppWords.s(Rez.Strings.MuteAlerts), "bellOff", AppMath.SOFT, null, null]);
        }
        return out;
    }

    // the rows' y (4) (the taps too), and the list's geometry: [title x, title y, title anchor, rows' x0, x1, the
    // selected row's height]; round (app.js S.actions) or the rectangles' full-width rows (R.actions), from the fonts
    function ys() as Array {
        if (!AppFontTable.RECT) {
            return [-74, -12, 44, 100];
        }
        var h = AppScreens.hh();
        var y0 = -h + 30 + AppDraw.lh(AppDraw.TI) + 32;
        var st = (h - 40 - y0) / 3;
        return [y0, y0 + st, y0 + 2 * st, y0 + 3 * st];
    }

    function at() as Array {
        if (!AppFontTable.RECT) {
            return [0, -136, 0, -166, 166, 64];
        }
        var w = AppScreens.hw();
        var h = AppScreens.hh();
        var y = ys();
        var rh = (y[1] as Numeric) - (y[0] as Numeric) - 4;
        return [-w + 18, -h + 14 + AppDraw.capOf(AppDraw.TI), -1, -w + 8, w - 8, rh < 64 ? rh : 64];
    }

    // a row's room for its name beside its detail [sub], and the name that fits there
    function room(sub as String?) as Float {
        var L = at();
        return (L[4] as Numeric) - 16 - (sub != null ? AppDraw.ww(sub, AppDraw.XT) + 12 : 0) - ((L[3] as Numeric) + 62.0);
    }

    function label(name as String, short as String?, sub as String?) as String {
        return short != null && AppDraw.ww(name, AppDraw.XT) > room(sub) ? short : name;
    }

    // a row centred on [y] (app.js listRow): the mark, its name in small (fitted down where the detail needs the room; [short] where
    // even xtiny doesn't fit) and its detail [sub] in xtiny at the right; the selected one on a card
    function row(g as AppG, icon as String, col as Number, name as String, short as String?, sub as String?, subCol as Number?, y as Numeric, on as Boolean) as Void {
        var L = at();
        var x0 = L[3] as Numeric;
        var x1 = L[4] as Numeric;
        var rh = L[5] as Numeric;
        var XT = AppDraw.XT;
        if (on) {
            g.r(x0, y - rh / 2, x1 - x0, rh, rh / 2 < 32 ? rh / 2 : 32, AppMath.CARD2, 1.0, 0);
        }
        g.icon(icon, x0 + 38, y, on ? 26 : 22, col);
        var said = label(name, short, sub);
        var lf = AppDrawApp.fitRole(said, AppDraw.SM, room(sub));
        g.w(x0 + 62, y + AppDraw.capOf(lf) / 2, said, lf, on ? AppMath.INK : AppMath.SOFT, -1);
        if (sub != null) {
            g.w(x1 - 16, y + AppDraw.capOf(XT) / 2, sub, XT, subCol != null ? subCol : AppMath.SOFT, 1);
        }
    }

    // the one list (app.js S.actions): the title in tiny, or what waits for the phone in its place ([wait], selected by the number
    // after the last row's: UP from the first), then the rows
    function actions(g as AppG, d as AppData, sel as Number, wait as Array?) as Void {
        var items = rows(d);
        var L = at();
        if (wait != null) {
            AppWait.row(g, wait, sel == items.size());
        } else {
            g.w(L[0], L[1], AppWords.s(Rez.Strings.AppName), AppDraw.TI, AppMath.SOFT, L[2]);
        }
        var ys = ys();
        if (items.size() == 1) {
            AppScreens.para(g, (ys[1] as Numeric) - 84, AppWords.s(Rez.Strings.LogOff), AppDraw.XT, AppMath.SOFT);
        }
        var y0 = items.size() == 1 ? 3 : 0;
        for (var i = 0; i < items.size() && i < 4; i++) {
            var it = items[i];
            row(g, it[2] as String, it[3] as Number, it[1] as String, null, it[4] as String?, it[5] as Number?, ys[i + y0] as Numeric, i == sel);
        }
        AppScreens.btnHint(g, 60, AppMath.INK);
    }
}

// UP / DOWN move the selection, START opens it, BACK goes back.
class ListDelegate extends TapDelegate {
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

    // round the rows and, before the first, what waits for the phone (its number comes after the last row's)
    function move(by as Number) as Boolean {
        var now = Time.now().value();
        var n = AppLists.rows(AppInput.build(now, false)).size() + (AppWait.items(now).size() > 0 ? 1 : 0);
        view.sel = (view.sel + by + n) % n;
        view.refresh();
        return true;
    }

    // START: a kind → its amount (SPEC §6); Mute alerts → the lengths, Muted → Unmute / Change time (§7); what waits → it (§6.1)
    function select() as Void {
        open(view.sel);
    }

    function open(i as Number) as Void {
        var rows = AppLists.rows(AppInput.build(Time.now().value(), false));
        if (i == rows.size()) {
            AppNav.waits(2);
            return;
        }
        if (i < 0 || i > rows.size()) {
            return;
        }
        var k = rows[i][0] as String;
        if (k.equals("mute") || k.equals("muted")) {
            AppNav.mute(k.equals("muted"));
        } else {
            var v = new LogView(k, 2);
            WatchUi.pushView(v, new LogDelegate(v), WatchUi.SLIDE_LEFT);
        }
    }

    // a tap on a row opens it
    function onTap(e as WatchUi.ClickEvent) as Boolean {
        var y = (e.getCoordinates()[1] - AppDraw.oy) / AppDraw.s;
        var now = Time.now().value();
        var n = AppLists.rows(AppInput.build(now, false)).size();
        if (AppWait.items(now).size() > 0 && AppWait.hit(0, y, false)) {
            AppNav.waits(2);
            return true;
        }
        var all = AppLists.ys();
        var ys = n == 1 ? [all[3]] : all;
        for (var i = 0; i < ys.size() && i < n; i++) {
            if (y > ys[i] - 30 && y < ys[i] + 28) {
                view.sel = i;
                view.refresh();
                open(i);
                return true;
            }
        }
        return false;
    }
}
