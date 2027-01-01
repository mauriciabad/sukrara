// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

/** The person's choices on Settings › Android Auto (schema section `car`, docs/58). */
data class CarChoices(
    /** *Glucose in the car*. */
    val on: Boolean = false,
    /** *Look*, as the schema stores it (`:core:graph`'s `CoverLook.key`). */
    val look: String = LOOK,
    val size: CoverSize = CoverSize.DEFAULT,
    /** *Axis labels*, as chosen: they show only on the whole cover. */
    val axisLabels: Boolean = false,
    /** *Metrics shown* on the cover; null = Same as the app. */
    val metrics: Int? = null,
    /** *Sukrara's card*, for when no music app is open. Off: it can cost the headphones' *play* button its music app (docs/58). */
    val ownCard: Boolean = false,
    /** Opening Sukrara in Android Auto. Independent of passive display on a music cover. */
    val screen: Boolean = true,
    val large: Boolean = false,
    /** Preferred area for the car app. Editions without the full view always use the compact pane. */
    val fullArea: Boolean = true,
    /** Share the top row with the host's corner button. Off keeps the full host inset. */
    val useHeaderSpace: Boolean = true,
) {
    companion object {
        const val LOOK = "mini"

        /** *Metrics shown*: Same as the app. */
        const val SAME_AS_APP = "same"
    }
}

/** *Size on the cover* (setting `car.size`): the car's screen can't be asked, so the person says it. */
enum class CoverSize(
    /** The stored value. */
    val key: String,
) {
    /** *Fits wide screens*: in the middle, where Android Auto's older card neither cuts it nor writes over it, but for a tall screen's. */
    ANY("any"),

    /** *Whole cover*: larger, for a car that shows the cover square and whole. */
    WHOLE("whole"),
    ;

    companion object {
        val DEFAULT = ANY

        fun of(key: String?): CoverSize = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
