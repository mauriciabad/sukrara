// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every timeline of contracts/alerts/scenarios, on every platform the engine is compiled for. */
class ScenariosTest {
    @Test
    fun everyTimeline() {
        val all = AlertScenarios.load()
        val failed =
            all.mapNotNull { sc ->
                val errors = AlertScenarios.run(sc)
                if (errors.isEmpty()) null else "${sc.file}: ${sc.title}\n" + errors.joinToString("\n")
            }
        println("scenarios: ${all.size} run, ${failed.size} failed")
        assertTrue(all.size > 300, "only ${all.size} scenarios")
        assertEquals(emptyList(), failed)
    }
}
