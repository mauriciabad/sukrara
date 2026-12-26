// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.content.Context
import android.content.SharedPreferences
import app.mauri.sukrara.graph.PaneLook

/** What stands on a place. */
enum class Show(
    val key: String,
    val says: String,
    /** Drawn by this app with Sukrara's renderer; null = something else. */
    val look: PaneLook? = null,
) {
    CARD("card", "The whole card", PaneLook.CARD),
    TRACE("trace", "Large number, last 3 hours", PaneLook.TRACE),
    COLOUR("colour", "On the range's colour", PaneLook.COLOUR),
    NUMBER("number", "Only the number", PaneLook.NUMBER),

    /** Sukrara's own widget, drawn by Sukrara. */
    WIDGET("widget", "Sukrara's widget"),

    /** A, B, C… every 10 seconds, with the time: what the car keeps, before any glucose. */
    LETTERS("letters", "Letters, no glucose"),
    ;

    companion object {
        fun of(key: String?): Show? = entries.firstOrNull { it.key == key }
    }
}

/** Where: beside the map, or behind the wheel. */
enum class Place(
    val key: String,
    val shows: List<Show>,
    val first: Show,
) {
    // the owner's picks and defaults, 26 December 2026 (#419, #420)
    CENTRE("centre", listOf(Show.CARD, Show.TRACE), Show.CARD),
    WHEEL("wheel", listOf(Show.TRACE, Show.NUMBER, Show.LETTERS), Show.TRACE),
    ;

    /** What the one button in the car goes through: the letters are a test, chosen on the phone. */
    val inCar: List<Show> get() = shows - Show.LETTERS
}

/** The choices, kept on the phone. Main thread only. */
object Choices {
    private lateinit var store: SharedPreferences
    private val listeners = LinkedHashSet<() -> Unit>()

    fun init(context: Context) {
        if (!::store.isInitialized) store = context.applicationContext.getSharedPreferences("choices", Context.MODE_PRIVATE)
    }

    fun listen(l: () -> Unit) {
        listeners += l
    }

    fun forget(l: () -> Unit) {
        listeners -= l
    }

    private fun changed() = listeners.toList().forEach { it() }

    fun show(place: Place): Show = Show.of(store.getString(place.key, null))?.takeIf { it in place.shows } ?: place.first

    fun choose(
        place: Place,
        show: Show,
    ) {
        if (show !in place.shows) return
        store.edit().putString(place.key, show.key).apply()
        changed()
    }

    /** The one button in the car: the next one; from the letters to the first. */
    fun next(place: Place) = choose(place, place.inCar.let { it[(it.indexOf(show(place)) + 1) % it.size] })

    /** Made-up readings, marked as such, until the person asks for real ones. */
    var real: Boolean
        get() = store.getBoolean("real", false)
        set(v) {
            store.edit().putBoolean("real", v).apply()
            changed()
        }

    /** Behind the wheel: say to Android Auto that this app is guiding, so that it stands down the other one. Only to try. */
    var guides: Boolean
        get() = store.getBoolean("guides", false)
        set(v) {
            store.edit().putBoolean("guides", v).apply()
            changed()
        }
}
