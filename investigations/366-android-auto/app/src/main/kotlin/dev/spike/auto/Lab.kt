// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.app.Application
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.AppComponentFactory
import androidx.core.content.edit

const val TAG = "AutoLab"

/** The experiments, each switched on its own (README; `on` / `off` over adb, a switch on the phone's screen). */
enum class Exp(
    val title: String,
    val does: String,
) {
    ICON_CAR("1a Icon: a car app", "The car app's icon and name are the value: another component is switched on at every change."),
    ICON_MEDIA("1b Icon: a media app", "The same, for the media card's app (3 or 4)."),
    CAR_WEATHER("2a Car app: weather", "Value, insulin and chart in the weather category."),
    CAR_IOT("2b Car app: IoT", "The same app in the IoT category."),
    CAR_POI("2c Car app: POI", "The same app in the points of interest category."),
    CAR_NAV("2d Car app: navigation", "The same app as if it were a navigation app. Google Play would refuse it."),
    CAR_DASH("2e Car app: Google's own category", "The category of the Google app's dashboard service. Undocumented: does the car take it from others?"),
    MEDIA_OWN("3 Media: our own", "A media app that plays nothing; its cover, title and subtitle carry the glucose."),
    MEDIA_MIRROR("4 Media: the mirror", "The other player's cover, title and buttons, with the glucose drawn on the cover."),
    NOTE_PLAIN("5a Notification: plain", "What any phone app posts."),
    NOTE_CAR("5b Notification: for the car", "Extended for the car (CarAppExtender)."),
    NOTE_CHAT("5c Notification: a conversation", "Glucose as a person who writes a message."),
    NOTE_LIVE("5d Notification: ongoing", "Ongoing and promoted (a Live Update)."),
    NOTE_NAV("5e Notification: navigation", "Ongoing in the navigation category, which the taskbar shows for navigation apps."),
    ;

    val key get() = name.lowercase()
}

/** How the car app lays itself out. AUTO: the freest one its category allows. */
enum class CarLook { AUTO, FULL, MAP, PANE, GRID, MESSAGE, SECTIONS }

/** Where the mirror writes the glucose besides the cover. */
enum class CardText { NONE, TITLE, SUBTITLE }

/** The switches, kept across restarts, and the components they turn on. Main thread only. */
object Lab {
    private lateinit var prefs: SharedPreferences

    /** The car is connected ([androidx.car.app.connection.CarConnection]); [LabService] keeps it. */
    var car = false

    var on: Set<Exp>
        get() = prefs.getStringSet("on", emptySet())!!.mapNotNull { k -> Exp.entries.find { it.name == k } }.toSet()
        set(v) = prefs.edit { putStringSet("on", v.map { it.name }.toSet()) }
    var source: Source
        get() = pick("source", Source.DEMO)
        set(v) = put("source", v)
    var look: CarLook
        get() = pick("look", CarLook.AUTO)
        set(v) = put("look", v)
    var art: Draw.Art
        get() = pick("art", Draw.Art.BAND)
        set(v) = put("art", v)

    /** The cover's size, "640x640"; only the looks CARD and TEST follow another shape. */
    var artSize: Pair<Int, Int>
        get() = prefs.getString("artSize", "640x640")!!.split("x").map { it.toInt() }.let { it[0] to it[1] }
        set(v) = prefs.edit { putString("artSize", "${v.first}x${v.second}") }
    var ground: Draw.Ground
        get() = pick("ground", Draw.Ground.COVER)
        set(v) = put("ground", v)
    var text: CardText
        get() = pick("text", CardText.SUBTITLE)
        set(v) = put("text", v)

    /** Seconds between two made-up readings. */
    var every: Int
        get() = prefs.getInt("every", 6)
        set(v) = prefs.edit { putInt("every", v.coerceIn(1, 3600)) }

    /** Only the media session, without the service that car media apps have: what every phone player offers. */
    var bare: Boolean
        get() = flag("bare", false)
        set(v) = keep("bare", v)

    /** Album art as a bitmap in the metadata instead of a content:// address. */
    var artBitmap: Boolean
        get() = flag("artBitmap", false)
        set(v) = keep("artBitmap", v)

    /** Our own card really plays (silence), instead of only saying so. */
    var sound: Boolean
        get() = flag("sound", false)
        set(v) = keep("sound", v)

    /** Every reading rings and pops up again, instead of updating quietly. */
    var alert: Boolean
        get() = flag("alert", false)
        set(v) = keep("alert", v)

    /** The conversation in a silent channel. */
    var quiet: Boolean
        get() = flag("quiet", false)
        set(v) = keep("quiet", v)

    /** The conversation's one message keeps its time and text; only its sender (the value) changes. */
    var sameMessage: Boolean
        get() = flag("sameMessage", false)
        set(v) = keep("sameMessage", v)

    /** The icon carries the value only while the car is connected. */
    var carOnly: Boolean
        get() = flag("carOnly", true)
        set(v) = keep("carOnly", v)

    fun init(context: Context) {
        prefs = context.getSharedPreferences("lab", Context.MODE_PRIVATE)
    }

    fun set(
        e: Exp,
        v: Boolean,
    ) {
        var s = if (v) on + e else on - e
        // one media card at a time: they share the session
        if (v && e == Exp.MEDIA_OWN) s = s - Exp.MEDIA_MIRROR
        if (v && e == Exp.MEDIA_MIRROR) s = s - Exp.MEDIA_OWN
        on = s
    }

    fun has(e: Exp) = e in on

    val media get() = has(Exp.MEDIA_OWN) || has(Exp.MEDIA_MIRROR) || has(Exp.ICON_MEDIA)

    /** Turns on exactly the components the switches ask for, in one call (one PACKAGE_CHANGED). */
    fun components(context: Context) {
        val icon = iconName(context)
        val want =
            buildSet {
                if (has(Exp.CAR_WEATHER)) add("car.Weather")
                if (has(Exp.CAR_IOT)) add("car.Iot")
                if (has(Exp.CAR_POI)) add("car.Poi")
                if (has(Exp.CAR_NAV)) add("car.Nav")
                if (has(Exp.CAR_DASH)) add("car.Dash")
                if (has(Exp.ICON_CAR)) add("icon.car.$icon")
                if (media && !bare) add(if (has(Exp.ICON_MEDIA)) "icon.media.$icon" else "media.Card")
            }
        val have = prefs.getStringSet("components", emptySet())!!
        if (want == have) return
        val changes =
            (have - want).map { it to PackageManager.COMPONENT_ENABLED_STATE_DEFAULT } +
                (want - have).map { it to PackageManager.COMPONENT_ENABLED_STATE_ENABLED }
        val pm = context.packageManager

        fun setting(
            name: String,
            state: Int,
        ) = PackageManager.ComponentEnabledSetting(ComponentName(context, "$ROOT.$name"), state, PackageManager.DONT_KILL_APP)
        runCatching { pm.setComponentEnabledSettings(changes.map { (n, st) -> setting(n, st) }) }.onFailure {
            // an icon from an install with another iconStep is gone: change the rest one by one
            for ((n, st) in changes) runCatching { pm.setComponentEnabledSettings(listOf(setting(n, st))) }
        }
        prefs.edit { putStringSet("components", want) }
        Log.i(TAG, "components: -${have - want} +${want - have}")
    }

    /** The icon component's picture, for the phone's screen. */
    fun icon(context: Context): android.graphics.drawable.Drawable? {
        val name = iconName(context).lowercase().removePrefix("v").removeSuffix("_none")
        val id = context.resources.getIdentifier("ic_$name", "drawable", ROOT).takeIf { it != 0 } ?: R.drawable.ic_idle
        return context.getDrawable(id)
    }

    /** The drawn icon nearest to the value: V120_FLAT, OLD without a current reading, IDLE without a car. */
    private fun iconName(context: Context): String {
        if (carOnly && !car) return "IDLE"
        val s = Hub.snap
        if (s.old) return "OLD"
        val r = context.resources
        val lo = r.getInteger(R.integer.icon_min)
        val hi = r.getInteger(R.integer.icon_max)
        val step = r.getInteger(R.integer.icon_step)
        val v = lo + (s.now!!.mgdl.coerceIn(lo, hi) - lo + step / 2) / step * step
        return "V${v.coerceAtMost(lo + (hi - lo) / step * step)}_${s.trend?.name ?: "NONE"}"
    }

    private fun flag(
        key: String,
        default: Boolean,
    ) = prefs.getBoolean(key, default)

    private fun keep(
        key: String,
        v: Boolean,
    ) = prefs.edit { putBoolean(key, v) }

    private inline fun <reified T : Enum<T>> pick(
        key: String,
        default: T,
    ): T = enumValues<T>().find { it.name == prefs.getString(key, null) } ?: default

    private fun put(
        key: String,
        v: Enum<*>,
    ) = prefs.edit { putString(key, v.name) }

    /** Where the classes are; the application's id has a suffix in the plain flavour. */
    const val ROOT = "dev.spike.auto"
}

/**
 * Makes the hundreds of icon components and the four categories from two classes: the manifest names a component, this
 * answers with the class behind it.
 */
class LabFactory : AppComponentFactory() {
    override fun instantiateServiceCompat(
        cl: ClassLoader,
        className: String,
        intent: Intent?,
    ): Service =
        when {
            className.startsWith("${Lab.ROOT}.car.") || className.startsWith("${Lab.ROOT}.icon.car.") -> {
                GlucoseCarService().also { it.component = className.removePrefix("${Lab.ROOT}.") }
            }

            className.startsWith("${Lab.ROOT}.media.") || className.startsWith("${Lab.ROOT}.icon.media.") -> {
                CardService()
            }

            else -> {
                super.instantiateServiceCompat(cl, className, intent)
            }
        }
}

class LabApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Lab.init(this)
        Hub.init(this)
        Notes.init(this)
        Cards.init(this)
        // the surfaces that live outside a bound service follow the readings from here
        Hub.listen {
            Lab.components(this)
            Cards.refresh()
            Notes.refresh(this)
            GlucoseWidget.refresh(this)
        }
    }
}
