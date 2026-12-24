// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.probe

import android.content.Intent
import android.content.res.Configuration
import android.util.Log
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.model.Action
import androidx.car.app.model.MessageTemplate
import androidx.car.app.validation.HostValidator

/** Opened once in the car: the screen's size and density, day or night, and which car it is, without a permission. */
class ProbeCar : CarAppService() {
    override fun createHostValidator() = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession() =
        object : Session() {
            override fun onCreateScreen(intent: Intent): Screen = Seen(carContext)

            override fun onCarConfigurationChanged(newConfiguration: Configuration) {
                report(carContext, "changed")
            }
        }

    private class Seen(
        car: CarContext,
    ) : Screen(car) {
        private val text = report(car, "opened")

        init {
            runCatching {
                car
                    .getCarService(CarHardwareManager::class.java)
                    .carInfo
                    .fetchModel(car.mainExecutor) { m -> Log.i(TAG, "car model: $m") }
            }.onFailure { Log.w(TAG, "car model: $it") }
        }

        override fun onGetTemplate() =
            MessageTemplate
                .Builder(text)
                .setTitle("Screen probe")
                .setHeaderAction(Action.APP_ICON)
                .build()
    }

    companion object {
        fun report(
            car: CarContext,
            why: String,
        ): String {
            val m = car.resources.displayMetrics
            val c = car.resources.configuration
            val dp = "${c.screenWidthDp}x${c.screenHeightDp} dp"
            val all = "${m.widthPixels}x${m.heightPixels} px, $dp, ${m.densityDpi} dpi, dark=${car.isDarkMode}, api ${car.carAppApiLevel}"
            Log.i(TAG, "car screen ($why): $all host=${car.hostInfo} config=$c")
            return all
        }
    }
}
