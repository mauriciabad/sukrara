// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.sensor.brand.BrandClock
import app.mauri.sukrara.sensor.brand.BrandNews
import app.mauri.sukrara.sensor.brand.BrandRadio
import app.mauri.sukrara.sensor.brand.BrandSensor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** The one sensor of another brand ([BrandSensor]) for Swift, on a queue of its own. [secrets]: where its pairing is kept. */
class OtherSensorLink(secrets: Secrets, radio: BrandRadio, clock: BrandClock, news: BrandNews) {
    val link =
        BrandSensor(SwiftSecrets(secrets), radio, clock, news, CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)))

    /** `SensorProfile.id` of those it can read. */
    val profiles: List<String> get() = BrandSensor.profiles
}
