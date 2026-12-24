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
 * screens that the car draws itself, as the one behind the wheel: nobody can take it back there. A missing bitmap could make
 * Android Auto send the car the address's picture instead, so there always is one.
 */
data class Faces(
    val address: Face,
    val bitmap: Face,
)

/** What Android Auto does with the two pictures. A fact of Android Auto, found on the bench; not a setting. */
enum class PictureWay {
    /** The card takes the address, the car's own screens the bitmap. */
    Apart,

    /** The car's own screens get the card's picture too, or nobody knows: the strict one, until the bench has shown [Apart]. */
    Together,
}

/** What the person saw behind the wheel in the parked check, for the car connected now. */
enum class WheelCheck {
    /** Not checked, or the car can't be told apart from another. */
    Unchecked,

    /** Each letter replaced the one before, and the last one went away with the phone. */
    Works,

    /** A letter stayed. */
    Stays,

    /** This car shows no cover there. */
    NoCover,
}

/**
 * What is known of Android Auto and of the car connected now. The defaults are the strict ones, and a release build has no other
 * way to them than this file; a debug build's `CAR` command tries the rest on the bench.
 */
data class CarFacts(
    val way: PictureWay = PictureWay.Together,
    val wheel: WheelCheck = WheelCheck.Unchecked,
    /** Another form of the address's picture than the settings make of it; null = theirs. */
    val shape: CoverShape? = null,
    /**
     * A picture whose address the car hasn't opened within [PictureAge.GRACE_S] counts as one that never came, and the card closes.
     * Off until the bench has shown that Android Auto opens covers also while the card isn't on its screen: else the card would
     * close and come back, to the front, at every reading.
     */
    val unopenedCloses: Boolean = false,
) {
    val faces: Faces get() = CarFaces.of(way, wheel)

    /** A glucose value may stand somewhere in this car. */
    val shows: Boolean get() = faces.address == Face.Glucose || faces.bitmap == Face.Glucose
}

/** Where a glucose value may go. Pure: the one place that decides it. */
object CarFaces {
    fun of(
        way: PictureWay,
        check: WheelCheck,
    ): Faces =
        when (way) {
            PictureWay.Apart -> {
                Faces(Face.Glucose, if (check == WheelCheck.Works) Face.Glucose else Face.Plain)
            }

            // one picture for both: no number at all in a car that wasn't checked
            PictureWay.Together -> {
                when (check) {
                    WheelCheck.Works, WheelCheck.NoCover -> Faces(Face.Glucose, Face.Glucose)
                    WheelCheck.Unchecked, WheelCheck.Stays -> Faces(Face.Plain, Face.Plain)
                }
            }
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
