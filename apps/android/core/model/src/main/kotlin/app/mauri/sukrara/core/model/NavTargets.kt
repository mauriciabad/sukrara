// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

/**
 * Intent actions that open a place of the app from outside a screen (notifications, widgets), so the modules that
 * post them don't depend on the module that shows them. Intents set the app's package explicitly.
 */
object NavTargets {
    /**
     * Boolean extra of every intent of Sukrara's own that opens the app from something a person has just tapped: a notification, a
     * widget, the tile's dialog, a button. It answers what rings also in a car, whose tap on the music's card opens Sukrara as its icon
     * does (`OpenedByPersonActivity`). Never on one that Sukrara sends by itself.
     */
    const val EXTRA_BY_PERSON = "app.mauri.sukrara.extra.BY_PERSON"

    /** The quick "Add treatment" dialog over any app (activity declares this action). */
    const val ACTION_QUICK_TREATMENT = "app.mauri.sukrara.action.QUICK_TREATMENT"

    /** String extra of [ACTION_QUICK_TREATMENT]: edit this stored entry (home's list) instead of adding new ones. */
    const val EXTRA_TREATMENT_ID = "app.mauri.sukrara.extra.TREATMENT_ID"

    /** Long extra of [ACTION_QUICK_TREATMENT]: *When* starts at this time (epoch ms; a pen read's injection), not now. */
    const val EXTRA_AT = "app.mauri.sukrara.extra.AT"

    /** Boolean extra of [ACTION_QUICK_TREATMENT]: opened from inside the app (home), so no *Open Sukrara*. */
    const val EXTRA_FROM_APP = "app.mauri.sukrara.extra.FROM_APP"

    /**
     * Boolean extra of [ACTION_QUICK_TREATMENT]: opened to log a treatment (home's *Eat carbs* / *Take insulin*), so the
     * quick actions dialog opens on *Treatment* whatever waits on *Set*.
     */
    const val EXTRA_TREATMENT = "app.mauri.sukrara.extra.TREATMENT"

    /**
     * String extra of [ACTION_QUICK_TREATMENT] and [ACTION_MUTE_ALERT]: opened from this alert's *Treatment* / *Mute*
     * (the kind's wire name), an answer to the alert on this phone like its other actions (#39).
     */
    const val EXTRA_ALERT_KIND = "app.mauri.sukrara.extra.ALERT_KIND"

    /**
     * The alert's lengths sheet over the lock screen ([EXTRA_ALERT_KIND]): *Mute* of the glucose notification while it
     * is a Live Update, where Android drops the direct reply that offers the lengths as chips (docs/36 §8.5).
     */
    const val ACTION_MUTE_ALERT = "app.mauri.sukrara.action.MUTE_ALERT"

    /**
     * An alarm's own page over the lock screen (#368): what the full-screen intent of an alert that rings *Like an alarm*
     * opens, by the name of the page ([ALARM_ACTIVITY], not exported). [EXTRA_ALARM_TITLE]: that alert's headline, shown
     * until the alerts say what is up.
     */
    const val ACTION_ALARM = "app.mauri.sukrara.action.ALARM"
    const val ALARM_ACTIVITY = "app.mauri.sukrara.AlarmActivity"
    const val EXTRA_ALARM_TITLE = "app.mauri.sukrara.extra.ALARM_TITLE"

    /**
     * The new-sensor / sensor setup flow. Intents for it target [SENSOR_SETUP_ACTIVITY] explicitly (not exported:
     * only Sukrara's own PendingIntents reach it); the main activity ignores the action from any other app.
     */
    const val ACTION_SENSOR_SETUP = "app.mauri.sukrara.action.SENSOR_SETUP"

    /** The non-exported trampoline (`:app`) that opens the new-sensor flow: `Intent.setClassName(packageName, this)`. */
    const val SENSOR_SETUP_ACTIVITY = "app.mauri.sukrara.SensorSetupActivity"

    /** Boolean extra of [ACTION_SENSOR_SETUP]: a sensor was tapped (NFC) while Sukrara wasn't in front. */
    const val EXTRA_FROM_SENSOR_TAP = "app.mauri.sukrara.extra.FROM_SENSOR_TAP"

    /** Settings › Insulin pens › one pen ([EXTRA_PEN_SERIAL]); without the extra, the pens page. */
    const val ACTION_PEN_PAGE = "app.mauri.sukrara.action.PEN_PAGE"
    const val EXTRA_PEN_SERIAL = "app.mauri.sukrara.extra.PEN_SERIAL"

    /** Boolean extra of [ACTION_PEN_PAGE]: that pen's last big read in *Doses read* (*Review*, *Undo this read*). */
    const val EXTRA_PEN_REVIEW = "app.mauri.sukrara.extra.PEN_REVIEW"

    /**
     * *Report a problem* / *Suggest an idea* (#312): pages of [HELP_ACTIVITY] (not exported, in its own process), so they
     * open from anywhere and whatever fails in the app. [EXTRA_REPORT_PLACE]: a `ReportPlace`'s name, where the person
     * came from.
     */
    const val ACTION_REPORT = "app.mauri.sukrara.action.REPORT"
    const val ACTION_IDEA = "app.mauri.sukrara.action.IDEA"
    const val HELP_ACTIVITY = "app.mauri.sukrara.help.HelpActivity"
    const val EXTRA_REPORT_PLACE = "app.mauri.sukrara.extra.REPORT_PLACE"

    /** Boolean extra of [ACTION_REPORT]: about the last crash. */
    const val EXTRA_REPORT_CRASH = "app.mauri.sukrara.extra.REPORT_CRASH"

    /** Settings, and Settings › Help and feedback (App info's link, the icon's shortcut). */
    const val ACTION_SETTINGS = "app.mauri.sukrara.action.SETTINGS"
    const val ACTION_HELP = "app.mauri.sukrara.action.HELP"

    /** Settings › About (the update notification's tap, #188): MainActivity opens it. */
    const val ACTION_ABOUT_PAGE = "app.mauri.sukrara.action.ABOUT_PAGE"

    /**
     * The non-exported activity (`:app`) with *Add infusion set* over the quick actions dialog, which stays open under it:
     * `Intent.setClassName(packageName, this)`. It returns nothing: the set that is new in her list is the one added.
     */
    const val ADD_SET_ACTIVITY = "app.mauri.sukrara.AddSetActivity"

    /** Settings › Infusion set (the set's reminder and the reservoir prompt's tap): MainActivity opens it. */
    const val ACTION_INFUSION_SET = "app.mauri.sukrara.action.INFUSION_SET"

    /** The glucose (*Open Sukrara* on an alarm's page, #368), wherever Sukrara was left: MainActivity opens it. */
    const val ACTION_GLUCOSE = "app.mauri.sukrara.action.GLUCOSE"

    /** The Pump page (the new-time-zone prompt's tap): MainActivity opens it. */
    const val ACTION_PUMP_PAGE = "app.mauri.sukrara.action.PUMP_PAGE"

    /**
     * The page of a make of watch in Share with apps ([EXTRA_WATCH]: `Garmin` or `Pebble`; *Not logged from your watch*'s tap):
     * MainActivity opens it. Not a link of the website's: those are for what the watches and their apps open.
     */
    const val ACTION_WATCH_PAGE = "app.mauri.sukrara.action.WATCH_PAGE"
    const val EXTRA_WATCH = "app.mauri.sukrara.extra.WATCH"

    /**
     * *Update Sukrara* from a notification (a follower's *No data* alarm, docs/48 "When versions differ"): MainActivity
     * does what home's *Update* does (the GitHub version: About and its updater; Google Play: Sukrara's listing).
     */
    const val ACTION_UPDATE_SUKRARA = "app.mauri.sukrara.action.UPDATE_SUKRARA"
}
