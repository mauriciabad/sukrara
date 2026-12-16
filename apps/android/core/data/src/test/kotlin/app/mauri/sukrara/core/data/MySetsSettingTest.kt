// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** *My infusion sets* as stored (`pump.sets`, #315). */
class MySetsSettingTest {
    private val sets = listOf(MySet("minimed-extended", 6), MySet("own-1a2b3c4d", 4, "The blue one", "grip"))

    @Test
    fun theListKeepsItsOrderAndItsCustomSets() {
        val text = MySetsSetting.encode(sets)
        assertEquals("""[{"id":"minimed-extended","days":6},{"id":"own-1a2b3c4d","days":4,"name":"The blue one","look":"grip"}]""", text)
        assertEquals(sets, MySetsSetting.decode(text))
        assertEquals("", MySetsSetting.encode(emptyList()))
    }

    @Test
    fun whatIsNoSetIsLeftOut() {
        assertEquals(emptyList<MySet>(), MySetsSetting.decode(""))
        // what an earlier version kept there
        assertEquals(emptyList<MySet>(), MySetsSetting.decode("set3,extended"))
        assertEquals(
            listOf(MySet("minimed-extended", 7), MySet("own-1a2b3c4d", 3, "Blue", "round")),
            MySetsSetting.decode(
                """[{"id":"minimed-extended","days":99,"name":"Mine"},{"id":"weird","days":3},{"id":"own-5e6f7a8b","days":3},
                {"id":"own-1a2b3c4d","days":3,"name":" Blue ","look":"nope"},{"id":"minimed-extended","days":2},{"id":"own-9","name":"No days"}]""",
            ),
        )
    }

    @Test
    fun twoQuickTapsBothLand() =
        runTest {
            val settings = InMemorySettingsRepository()
            for (s in sets) launch { MySetsSetting.update(settings) { it + s } }
            testScheduler.advanceUntilIdle()
            assertEquals(sets, MySetsSetting.flow(settings).first().sets)
        }
}
