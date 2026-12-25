// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import app.mauri.sukrara.graph.CoverShape

/** What a picture carries. */
enum class Face {
    /** The cover with the glucose on it (`GlucoseCover`). */
    Glucose,

    /** The song's own cover, or a dark picture without a number when it has none. Never left out: see [Faces.bitmap]. */
    Plain,
}

/**
 * The two pictures of a song's data (docs/58 "Two screens, two pictures").
 *
 * [address] is opened by Android Auto for its card on the centre screen, where Sukrara can replace and remove it. [bitmap] goes to
 * screens that the car draws itself, as the one behind the wheel: nobody can take it back there, so a glucose on it has a title of its
 * own ([WheelNumber]). A missing bitmap could make Android Auto send the car the address's picture instead, so there always is one.
 */
data class Faces(
    val address: Face,
    val bitmap: Face,
)

/** What Android Auto does with the two pictures. A fact of Android Auto, found on the bench and in a car; not a setting. */
enum class PictureWay {
    /** The card takes the address, the car's own screens the bitmap: seen on the bench and in a real car. */
    Apart,

    /** The car's own screens get the card's picture too: then no number at all, in any car. */
    Together,
}

/**
 * What is known of Android Auto. A release build has no other way to it than this file; a debug build's `CAR` command tries the rest on
 * the bench.
 */
data class CarFacts(
    val way: PictureWay = PictureWay.Apart,
    /** Another form of the address's picture than the settings make of it; null = theirs. */
    val shape: CoverShape? = null,
    /** A card that holds an old number out of sight is replaced (docs/58 "A card that was swiped away"). Only the bench turns it off. */
    val replaces: Boolean = true,
) {
    /** A glucose value may stand somewhere in this car. */
    val shows: Boolean get() = CarFaces.of(way, wheel = false).address == Face.Glucose
}

/** Where a glucose value may go. Pure: the one place that decides it. */
object CarFaces {
    /** [wheel] = there is a number for the car's own screens, with a title that they never had ([WheelRule]). */
    fun of(
        way: PictureWay,
        wheel: Boolean,
    ): Faces =
        when (way) {
            PictureWay.Apart -> Faces(Face.Glucose, if (wheel) Face.Glucose else Face.Plain)

            // the card's picture gets old under one title, and the car would keep it
            PictureWay.Together -> Faces(Face.Plain, Face.Plain)
        }
}

/** An old value never looks current. */
object PictureAge {
    /** How late a picture may be replaced after its own next step, s. */
    const val GRACE_S = 30L

    /**
     * The picture that is up should have changed at [nextStepS] (`nextCardChangeAt`: its time, the strike, *no readings*) and
     * nothing replaced it: the card goes away.
     */
    fun overdue(
        nextStepS: Long?,
        nowS: Long,
    ): Boolean = nextStepS != null && nowS > nextStepS + GRACE_S
}
