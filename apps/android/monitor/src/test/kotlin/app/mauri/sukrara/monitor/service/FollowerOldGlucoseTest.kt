// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.service

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

/**
 * With *Their settings*, her alert is up here when Android ends Sukrara and starts it again (#399): it goes on with the glucose of
 * now, without a sound, through the real hub and the real alert runtime.
 */
class FollowerOldGlucoseTest {
    private val minute = Duration.ofMinutes(1)

    private fun following(test: suspend FollowingPhone.() -> Unit) =
        runTest { FollowingPhone(this, AlertSource.WEARER).apply { start() }.test() }

    /** Her alert for a glucose of [mgdl] rings here, and a minute goes by. */
    private suspend fun FollowingPhone.rings(
        kind: AlertKind = AlertKind.LOW,
        mgdl: Int = 60,
    ) {
        reading(mgdl)
        hears(kind, mgdl = mgdl, id = "a")
        assertEquals("${kind.wire} $mgdl", says)
        passes(minute)
    }

    /** The timeline *A very low rising back into range* (`trend.txt`), where it was found: 50, then a restart, 51, 52, 53, 54. */
    @Test
    fun `after a restart it goes on with the glucose of now, and nothing rings`() =
        following {
            rings(AlertKind.VERY_LOW, 50)
            restarts()
            assertEquals("very_low 50", says)
            for (mgdl in 51..54) {
                reading(mgdl)
                assertEquals("very_low $mgdl", says)
                passes(minute)
                restarts()
                assertEquals("very_low $mgdl", says)
            }
            assertEquals(1, rang.size)
        }

    /** A start posts it once: nothing on the phone sounds or flickers. */
    @Test
    fun `a start posts it once`() =
        following {
            rings()
            val before = posts.size
            restarts()
            assertEquals(listOf(AlertKind.LOW to true), posts.drop(before).map { it.kind to it.silent })
        }

    @Test
    fun `with nothing coming it turns late, then old, and a start takes it once it is too old`() =
        following {
            rings()
            restarts()
            minutes(1)
            assertEquals("low 60 late", says)
            minutes(4)
            assertEquals("low 60 old", says)
            minutes(9)
            restarts()
            assertEquals("15 min old", "low 60 old", says)
            passes(Duration.ofSeconds(1))
            restarts()
            assertEquals(null, says)
            assertEquals(1, rang.size)
            // she is still low: it is there again, without sound (#395), and rings with her phone's next one
            reading(58)
            assertEquals("low 58", says)
            assertEquals(1, rang.size)
            hears(AlertKind.LOW, mgdl = 58)
            assertEquals("low 58", says)
            assertEquals(2, rang.size)
        }

    /** The process that only the alarm starts has no service, no hub and no new readings. */
    @Test
    fun `it turns old also in the processes that the alarm starts`() =
        following {
            rings()
            ends()
            repeat(5) {
                passes(minute)
                alarmAlone()
            }
            assertEquals("low 60 old", says)
            repeat(15) {
                passes(minute)
                alarmAlone()
            }
            assertEquals("No data's alarm finds it too old", null, says)
            assertEquals(listOf(AlertKind.LOW, AlertKind.NO_DATA), rang.map { it.first })
        }

    /** Her alert may come before its reading, and then her phone is gone. */
    @Test
    fun `it turns old without any reading here`() =
        following {
            hears(AlertKind.LOW, mgdl = 60, id = "a", read = now)
            assertEquals("low 60", says)
            passes(minute)
            restarts()
            assertEquals("low 60", says)
            minutes(5)
            assertEquals("low 60 old", says)
        }

    @Test
    fun `what is over, muted or swiped away stays away`() {
        fun away(
            name: String,
            goes: suspend FollowingPhone.() -> Unit,
        ) = following {
            rings()
            goes()
            passes(minute)
            for (mgdl in listOf(59, 58)) {
                restarts()
                reading(mgdl)
                assertTrue("$name: $says", says.let { it == null || it == "low muted" })
                passes(minute)
            }
            assertEquals(name, 1, rang.size)
        }
        away("over") { hears(AlertKind.LOW, AlertEvent.State.CLEAR, id = "a") }
        away("muted") { mutes(AlertKind.LOW, 30) }
        away("all muted") { mutes(null, 30) }
        away("swiped") { swipes(AlertKind.LOW) }
        away("swiped as nothing runs") {
            ends()
            swipes(AlertKind.LOW, alone = true)
        }
    }

    /** What her phone says of it after the restart finds the notification. */
    @Test
    fun `her answer and its end reach it`() =
        following {
            reading(50)
            hears(AlertKind.VERY_LOW, mgdl = 50, id = "a", esc = 5)
            assertEquals("very_low 50 no response", says)
            passes(minute)
            restarts()
            assertEquals("very_low 50 no response", says)
            hears(AlertKind.VERY_LOW, AlertEvent.State.ANSWERED, id = "a")
            assertEquals("very_low 50", says)
            restarts()
            hears(AlertKind.VERY_LOW, AlertEvent.State.CLEAR, id = "a")
            assertEquals(null, says)
            assertEquals(1, rang.size)
        }

    /** The note *High alerts muted* has the same place on the phone as her low. */
    @Test
    fun `a note of the other side's Mute never takes its place`() =
        following {
            rings()
            mutes(AlertKind.HIGH, 60)
            restarts()
            assertEquals("low 60", says)
        }

    @Test
    fun `a Mute after the restart takes it away`() =
        following {
            rings()
            restarts()
            mutes(AlertKind.LOW, 30)
            assertEquals("low muted", says)
        }
}
