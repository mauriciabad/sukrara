// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * The bench's switches, only from adb (DUMP):
 *   --es centre|wheel card|trace|colour|number|widget|letters    --ei v 68 --ef rate -1.4 --ei age 6    --ez live false
 *   --ez real true    --ez guides true
 */
class CommandReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        Choices.init(context)
        for (place in Place.entries) Show.of(intent.getStringExtra(place.key))?.let { Choices.choose(place, it) }
        if (intent.hasExtra("real")) Choices.real = intent.getBooleanExtra("real", false)
        if (intent.hasExtra("guides")) Choices.guides = intent.getBooleanExtra("guides", false)
        if (listOf("v", "rate", "age", "live").any(intent::hasExtra)) {
            val d = Readings.demo
            Readings.demo =
                Demo(
                    intent.getIntExtra("v", d.mgdl),
                    intent.getFloatExtra("rate", d.rate.toFloat()).toDouble(),
                    intent.getIntExtra("age", d.ageMin),
                    intent.getBooleanExtra("live", d.live),
                )
        }
        Log.i(TAG, "centre ${Choices.show(Place.CENTRE)}, wheel ${Choices.show(Place.WHEEL)}, real ${Choices.real}, guides ${Choices.guides}, ${Readings.demo}")
    }
}
