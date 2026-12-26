// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Application;
import Toybox.Attention;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.Notifications;
import Toybox.System;
import Toybox.Time;
import Toybox.Timer;
import Toybox.WatchUi;

// Sukrara, the watch app (docs/47, apps/garmin/README.md): its glance (AppGlance), its views (AppView), its background
// on the shared link (AppService: Sukrara's push to this app's id, the 5-minute fetch of /sukrara/app) and the
// complications it publishes (Slots). Loaded by the background and the glance too, hence the annotations.
(:background :glance)
class SukraraApp extends Application.AppBase {
    var _from as Number? = null; // the complication it was opened from
    var _fg as Boolean = false; // the app's own process (the background's never calls getInitialView)
    var _note as Dictionary? = null; // the notification's action it was opened with, until taken

    function initialize() {
        AppBase.initialize();
    }

    function onStart(state as Dictionary?) as Void {
        Trace.log("onStart " + state);
        var c = state != null ? state.get(:launchedFromComplication) : null;
        _from = c instanceof Number ? c : null;
        // opened from Garmin's notification (Core Topics › Notifications: the action's data in onStart's state): taken
        // in getInitialView, once, whether or not the same also comes through onNote
        var n = state != null ? state.get(:launchedFromNotification) : null;
        _note = n instanceof Dictionary ? n : null;
    }

    // where it opens (SPEC §5, §10): holding the Log complication → the one list; the glance, the app list and the
    // other complications → page 1; not set up (nothing from the phone yet) → the setup page (§4.3). A notification's
    // action arrives in onStart's state and through onNote (take).
    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        start();
        // the phone's messages while the app is open, and those left waiting for it (pushes Garmin didn't hand the
        // background, #217): each taken as the background's push would be; and the phone asked at once when what's kept
        // is older than a reading (the setup page asks by itself)
        if (Communications has :registerForPhoneAppMessages) {
            Communications.registerForPhoneAppMessages(new Lang.Method(AppNav, :pushed));
        }
        var at = Slots.readAt(Link.payload());
        if (at != null && Time.now().value() - at >= Slots.OLD_S) {
            AppNav.fetch();
        }
        Outbox.flush(new Lang.Method(AppNav, :flushed));
        var acted = _note != null;
        // the notification's action it was opened with, then the ones Garmin queued (the same one once more: skipped)
        if (_note != null) {
            take(_note as Dictionary);
        }
        if (Toybox has :Notifications && Notifications has :registerForNotificationMessages) {
            Notifications.registerForNotificationMessages(method(:onNote));
        }
        _note = null;
        _fg = true;
        AppNav.begin();
        if (_from == Slots.LOG && Link.payload() != null) {
            var v = new AppView("list");
            return [v, new ListDelegate(v)];
        }
        AppNav.asks = !acted;
        return AppNav.pages();
    }

    // Garmin's notification (AppService Alerts.notify): an action opens the app with it (SPEC §7). Treatment → the
    // amount on the side's kind; Remind less / as usual and Mute 30 min → sent, said, closed; the notification itself
    // → the app's alert screen.
    function onNote(msg as Notifications.NotificationMessage) as Void {
        if (msg.type != 2) { // NOTIFICATION_MESSAGE_TYPE_SELECTED (API 5.1)
            return;
        }
        var act = msg.action;
        if (!(act instanceof Dictionary)) {
            return;
        }
        // the one onStart already brought (a Mute sent twice would say so twice)
        var n = _note;
        _note = null;
        if (n != null && act.get("a") == n.get("a") && ("" + act.get("k")).equals("" + n.get("k"))
            && ("" + act.get("side")).equals("" + n.get("side"))) {
            return;
        }
        take(act);
    }

    function take(act as Dictionary) as Void {
        var a = act.get("a");
        var side = act.get("side");
        var low = "low".equals(side);
        if (a == 0 && act.get("k") instanceof String) {
            AppNav.show(act.get("k") as String, false);
        } else if (a == Alerts.TREAT) {
            AppNav.treat(Ring.treatment(side));
        } else if (a == Alerts.LESS && side instanceof String) {
            AppNav.sendAndClose(Outbox.mute("less", side, 0), low ? Rez.Strings.LowsLess : Rez.Strings.HighsLess);
        } else if (a == Alerts.USUAL && side instanceof String) {
            AppNav.sendAndClose(Outbox.mute("usual", side, 0), low ? Rez.Strings.LowsUsual : Rez.Strings.HighsUsual);
        } else if (a == Alerts.MUTE30 && side instanceof String) {
            AppNav.sendAndClose(Outbox.mute("mute", side, 30), low ? Rez.Strings.LowsMuted30 : Rez.Strings.HighsMuted30);
        }
    }

    // the app's own start: the link registered, the next run at the reading's expiry (whatever stood before)
    function start() as Void {
        Trace.reg("app start");
        LinkBackground.register();
        Expiry.schedule(Time.now().value(), Slots.readAt(Link.payload()));
        Trace.reg("app start registered");
    }

    // the glance list (most people see the app here first): registers the background too, so the link runs without
    // the app ever being opened, and again when its next run is missing or was missed (LinkBackground.stale); the
    // background's own run moves it to the reading's expiry
    (:glance)
    function getGlanceView() as [WatchUi.GlanceView] or [WatchUi.GlanceView, WatchUi.GlanceViewDelegate] or Null {
        Trace.reg("glance start");
        LinkBackground.register();
        Trace.reg("glance registered");
        return [new AppGlance()];
    }

    function onStop(state as Dictionary?) as Void {
        Trace.log("onStop app " + _fg);
        if (_fg) {
            AppNav.end();
        }
    }

    function getServiceDelegate() as [System.ServiceDelegate] {
        Trace.reg("background start");
        return [new AppService()];
    }

    // a background run's result, through Garmin (the glance's or the app's process): what came, the payload already
    // kept by the background (AppService.hand); the same run also waits in storage (Link.pickUp at every draw),
    // whichever comes first. The glance redraws from its copy; the app's views from the payload.
    function onBackgroundData(data as Application.PersistableType) as Void {
        var now = Time.now().value();
        Trace.log("onBackgroundData app " + _fg + " " + data);
        if (Link.take(data, now, false)) {
            if (!_fg) {
                WatchUi.requestUpdate();
                return;
            }
            if (AppNav.current != null) {
                (AppNav.current as AppView).refresh();
            }
            if (AppNav.alert != null) {
                (AppNav.alert as AlertView).refresh();
            }
            AppNav.check(true);
        }
    }
}

// The routes into the app that don't start on page 1, and the app's own alert (SPEC §7): while the app is open, a
// kind that starts to ring opens the alert screen with a vibration and the backlight (the background then leaves
// Garmin's notification out: one buzz); opened while one rings, the app shows it first.
module AppNav {
    const SEEN = "sukRungApp"; // the kinds the app last showed
    const FG = "sukFg"; // when the app was last seen open (watch clock): the background's notification waits
    const FG_S = 45;
    var _exit as Timer.Timer? = null;
    var _sent as String? = null; // the id of what a notification's action sent, until its answer is said
    var _said as ResourceId? = null; // what is said once the phone did it
    var _beat as Timer.Timer? = null;
    var _later as Timer.Timer? = null;
    var current as AppView? = null; // the view on screen (a new payload rebuilds it)
    var alert as AlertView? = null; // the alert screen while it's open
    var asks as Boolean = false; // opened on page 1, by nothing else to do: the phone's question comes up (ask), or Not logged

    // the app opened: the beat (the open flag, a new alert) every 10 s; what rings now shown once the first view is up
    function begin() as Void {
        _beat = new Timer.Timer();
        (_beat as Timer.Timer).start(new Lang.Method(AppNav, :beat), 10000, true);
        _later = new Timer.Timer();
        (_later as Timer.Timer).start(new Lang.Method(AppNav, :opened), 300, false);
        open(Time.now().value());
    }

    function end() as Void {
        if (_beat != null) {
            (_beat as Timer.Timer).stop();
            _beat = null;
            Application.Storage.deleteValue(FG);
        }
    }

    function opened() as Void {
        _later = null;
        check(false);
        if (asks && alert == null) {
            ask();
        }
    }

    // The phone's question about an entry it got while nobody looked at the app (Already logged by your pen?), or one left with
    // BACK: the glance says The phone has a question, so opening the app asks it, each time until it is answered.
    function ask() as Void {
        var it = Outbox.asked();
        if (it != null) {
            var v = new LogView(it.get("k") as String, 1);
            v.ask(it);
            WatchUi.pushView(v, new LogDelegate(v), WatchUi.SLIDE_UP);
        } else {
            lost();
        }
    }

    // What the phone didn't log while nobody looked: the glance says Not logged, the app what, over page 1 until a press
    function lost() as Void {
        var l = Outbox.lost();
        if (l.size() > 0) {
            var v = new LogView((l[l.size() - 1] as Array)[0] as String, 1);
            v.notLogged();
            WatchUi.pushView(v, new LogDelegate(v), WatchUi.SLIDE_UP);
        }
    }

    // what waited went out (the app opened, or the phone came near), and page 1 is still up: what the phone said to it, now (before
    // the first view is up, opened says it: never twice, one screen over the other); the views say what still waits
    function flushed() as Void {
        if (_later == null && current != null) {
            (current as AppView).refresh();
        }
        if (_later == null && asks && alert == null && current != null && (current as AppView).kind.equals("pages")) {
            lost();
        }
    }

    function beat() as Void {
        var now = Time.now().value();
        Link.pickUp(now);
        open(now);
        check(true);
    }

    function open(now as Number) as Void {
        var fg = Application.Storage.getValue(FG);
        if (!(fg instanceof Number) || now - fg > FG_S / 2) {
            Application.Storage.setValue(FG, now);
        }
    }

    // the kinds that ring and weren't shown yet: the first one on the alert screen; [buzz] = the app was already open
    function check(buzz as Boolean) as Void {
        var items = Ring.now(Link.payload(), Time.now().value(), Link.skew);
        var seen = Application.Storage.getValue(SEEN);
        var fresh = Ring.fresh(items, seen instanceof Array ? seen : [] as Array);
        Application.Storage.setValue(SEEN, Ring.kinds(items));
        if (fresh.size() > 0) {
            show(fresh[0].get("k") as String, buzz);
        }
    }

    // the alert screen on the kind [k] (over whatever is open; the open one switches to it)
    function show(k as String, buzz as Boolean) as Void {
        if (alert != null) {
            (alert as AlertView).kind = k;
            (alert as AlertView).sel = 0;
            (alert as AlertView).refresh();
        } else {
            var v = new AlertView(k);
            alert = v;
            WatchUi.pushView(v, new AlertDelegate(v), WatchUi.SLIDE_UP);
        }
        if (buzz) {
            ring(k);
        }
    }

    // a new alert: the backlight and a vibration (longer for very low and extremely high)
    function ring(k as String) as Void {
        if (Attention has :vibrate) {
            var on = AppAlert.very(k) ? 700 : 450;
            Attention.vibrate([new Attention.VibeProfile(100, on), new Attention.VibeProfile(0, 250),
                new Attention.VibeProfile(100, on)]);
        }
        if (Attention has :backlight) {
            try {
                Attention.backlight(true);
            } catch (e) {
                // the watch keeps its own limit
            }
        }
    }

    // the fetch, now (waiting for the phone, SPEC §4.3): the answer as the background's would be taken
    function fetch() as Void {
        Communications.makeWebRequest(LinkBackground.FETCH_URL, null, {
            :method => Communications.HTTP_REQUEST_METHOD_GET,
            :responseType => Communications.HTTP_RESPONSE_CONTENT_TYPE_JSON
        }, new Lang.Method(AppNav, :fetched));
    }

    function fetched(code as Number, data as Dictionary or String or Null) as Void {
        Trace.log("app fetched " + code);
        if (code == 200) {
            got({"k" => "fetch", "c" => code, "d" => data});
        }
    }

    // a phone message while the app is open, or one left waiting (getInitialView): Garmin calls this once per message
    function pushed(msg as Communications.PhoneAppMessage) as Void {
        Trace.log("app push");
        got({"k" => "push", "d" => msg.data});
    }

    // what the app got itself, taken as the background's run would be (AppService.hand): kept (an older one isn't),
    // the glance's copy, the lead and key, the next run at its expiry, the complications, then the views
    function got(data as Dictionary) as Void {
        var now = Time.now().value();
        var p = data.get("d");
        if (Link.take(data, now, false)) {
            GlanceCopy.save(p as Dictionary, Link.skew);
            Outbox.received(p as Dictionary, now);
            Expiry.schedule(now, Slots.readAt(Link.payload()));
            Slots.publish(now);
            // a message came, so the phone is near: what waits goes now, not with the background's next run
            if (!Outbox.busy() && Outbox.next(now) != null) {
                Outbox.flush(new Lang.Method(AppNav, :flushed));
            }
            // still starting (the messages left waiting): the first view shows it, and what rings (opened)
            if (_beat == null) {
                return;
            }
            if (current != null) {
                (current as AppView).refresh();
            }
            if (alert != null) {
                (alert as AlertView).refresh();
            }
            check(true);
        }
    }

    // a short tap that confirms a done action (muted, remind less)
    function confirm() as Void {
        if (Attention has :vibrate) {
            Attention.vibrate([new Attention.VibeProfile(60, 60)]);
        }
    }

    function pages() as [AppView, AppDelegate] {
        var v = new AppView("pages");
        return [v, new AppDelegate(v)];
    }

    function list(how as WatchUi.SlideType) as Void {
        var v = new AppView("list");
        WatchUi.pushView(v, new ListDelegate(v), how);
    }

    // what waits for the phone (SPEC §6.1): the one there is, else the list of them. [depth]: the views to pop when it is done with
    function waits(depth as Number) as Void {
        var l = AppWait.items(Time.now().value());
        if (l.size() == 1) {
            wait(l[0], depth, depth);
        } else if (l.size() > 1) {
            var v = new AppView("waits");
            v.under = depth;
            WatchUi.pushView(v, new WaitListDelegate(v), WatchUi.SLIDE_LEFT);
            Outbox.flush(v.method(:refresh));
        }
    }

    // the page of one of them, [it] (the phone's question where it has one), tried again at once: with the phone near it goes while
    // the person looks. [depth]: the views to pop when it is done with; [all]: when nothing waits any more
    function wait(it as Dictionary, depth as Number, all as Number) as Void {
        if ("m".equals(it.get("w"))) {
            var m = new MuteView(it.get("side") as String, "waits", it.get("do") as String, depth);
            m.all = all;
            m.wait(it, false);
            WatchUi.pushView(m, new MuteDelegate(m), WatchUi.SLIDE_LEFT);
            Outbox.flush(m.method(:answered));
            return;
        }
        var k = it.get("k");
        var v = new LogView(k instanceof String ? k : "carbs", depth);
        v.all = all;
        if ("pen".equals(it.get("st"))) {
            v.ask(it);
        } else {
            v.wait(it, false);
        }
        WatchUi.pushView(v, new LogDelegate(v), WatchUi.SLIDE_LEFT);
        Outbox.flush(v.method(:answered));
    }

    // the views a flow pops as it ends: the list of what waits too once it is empty
    function pops(depth as Number, all as Number) as Number {
        return all > depth && AppWait.items(Time.now().value()).size() == 0 ? all : depth;
    }

    // an alert's Treatment: the amount on that side's kind (SPEC §7), over the pages; without one, the one list
    function treat(kind as String?) as Void {
        if (kind == null) {
            list(WatchUi.SLIDE_IMMEDIATE);
            return;
        }
        var v = new LogView(kind, 1);
        WatchUi.pushView(v, new LogDelegate(v), WatchUi.SLIDE_IMMEDIATE);
    }

    // the list's Mute alerts (Mute all's lengths) or Muted (Unmute / Change time, for the side that is muted): SPEC §7.
    // Done, the flow goes back to page 1 (the pill says it).
    function mute(muted as Boolean) as Void {
        var x = Link.inputs(Time.now().value());
        var s = x != null ? x.side : null;
        var v = new MuteView(muted && s instanceof String ? s : "all", muted ? "muted" : "lengths", "mute", 2);
        WatchUi.pushView(v, new MuteDelegate(v), WatchUi.SLIDE_LEFT);
    }

    // a notification's Remind less / as usual / Mute: into the outbox and sent at once. Once the phone answered (or after
    // 8 s) the watch says what became of it, never before (#429: it said "muted" at once, whatever the phone did), and the
    // app closes
    function sendAndClose(item as Dictionary, said as ResourceId) as Void {
        _sent = item.get("id") as String;
        _said = said;
        Outbox.add(item);
        _exit = new Timer.Timer();
        (_exit as Timer.Timer).start(new Lang.Method(AppNav, :told), 8000, false);
        Outbox.flush(new Lang.Method(AppNav, :told));
    }

    function told() as Void {
        var id = _sent;
        if (id == null) {
            return;
        }
        _sent = null;
        var failed = AppMute.failed(id);
        if (WatchUi has :showToast) {
            WatchUi.showToast(failed != null ? failed : (_said as ResourceId), null);
        }
        if (failed == null) {
            confirm();
        }
        (_exit as Timer.Timer).stop();
        (_exit as Timer.Timer).start(new Lang.Method(AppNav, :close), 2000, false);
    }

    function close() as Void {
        System.exit();
    }
}
